package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.saitech.pos.controller.POSController;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ItemVariantDAO;
import com.saitech.pos.dao.QuotationDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.model.Quotation;
import com.saitech.pos.model.QuotationItem;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.User;
import com.saitech.pos.model.VariantResolution;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.Gs1BarcodeUtil;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.PharmacyQuantityUtil;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.SalePaymentUtil;
import com.saitech.pos.util.SessionManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Manages independent per-device mobile POS billing sessions when operating in
 * headless mode (desktop POS Billing screen closed) or multi-device mode (2+ phones connected).
 * <p>
 * Each {@code deviceId} owns an isolated {@link RemoteCartSession} so concurrent mobile
 * staff never collide on carts, customer context, or error notifications while still
 * sharing the desktop's active shift, logged-in user, PromotionEngine, GST calculation,
 * and background invoice printing.
 */
public class RemoteBillingSessionService {

    private static final Logger logger = LoggerFactory.getLogger(RemoteBillingSessionService.class);
    private static final int MAX_CACHED_INVOICES = 200;

    private static volatile RemoteBillingSessionService instance;

    public static RemoteBillingSessionService getInstance() {
        RemoteBillingSessionService current = instance;
        if (current == null) {
            synchronized (RemoteBillingSessionService.class) {
                current = instance;
                if (current == null) {
                    current = new RemoteBillingSessionService();
                    instance = current;
                }
            }
        }
        return current;
    }

    /**
     * Per-device isolated cart state.
     */
    public static class RemoteCartSession {
        private final String deviceId;
        private volatile String deviceName;
        private final List<SaleItem> billItems = new ArrayList<>();
        private Customer selectedCustomer;
        private BigDecimal cashDiscount = BigDecimal.ZERO;
        private String lastPromotionSummary = "";
        private BigDecimal lastPromoSavings = BigDecimal.ZERO;
        private POSController.CartTotalsSummary lastTotals = new POSController.CartTotalsSummary(
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        RemoteCartSession(String deviceId, String deviceName) {
            this.deviceId = deviceId;
            this.deviceName = deviceName != null && !deviceName.isBlank() ? deviceName : deviceId;
        }

        public String getDeviceId() {
            return deviceId;
        }

        public String getDeviceName() {
            return deviceName;
        }

        public synchronized List<SaleItem> getBillItemsSnapshot() {
            return new ArrayList<>(billItems);
        }

        public synchronized POSController.CartTotalsSummary getLastTotals() {
            return lastTotals;
        }
    }

    public interface Transport {
        void sendToDevice(String deviceId, String json);
    }

    public interface PrintBridge {
        void printInvoice(SaleInvoice invoice);
        File generateInvoicePdf(SaleInvoice invoice);
        File generateQuotationPdf(Quotation quotation);
    }

    private final ItemDAO itemDAO;
    private final ItemVariantDAO variantDAO;
    private final CustomerDAO customerDAO;
    private final DayClosureDAO dayClosureDAO;
    private final SaleDAO saleDAO;
    private final QuotationDAO quotationDAO;
    private final SaleService saleService;
    private final PromotionEngine promotionEngine;
    private final TaxCalculationService taxCalculationService;
    private final Supplier<User> currentUserSupplier;
    private final Supplier<CompanySettings> companySettingsSupplier;
    private final Transport transport;
    private final PrintBridge printBridge;
    private final Executor executor;

    private final ConcurrentHashMap<String, RemoteCartSession> sessions = new ConcurrentHashMap<>();
    private final Map<String, SaleInvoice> savedInvoicesByNo = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, SaleInvoice> eldest) {
                    return size() > MAX_CACHED_INVOICES;
                }
            });

    private RemoteBillingSessionService() {
        this(
                new ItemDAO(),
                new ItemVariantDAO(),
                new CustomerDAO(),
                new DayClosureDAO(),
                new SaleDAO(),
                new QuotationDAO(),
                new SaleService(),
                PromotionEngine.getInstance(),
                new TaxCalculationService(),
                SessionManager::getCurrentUser,
                CompanySettingsDAO::getCachedSettings,
                (deviceId, json) -> {
                    ScannerWebSocketServer ws = ScannerManager.getInstance().getWsServer();
                    if (ws != null) {
                        ws.sendToDevice(deviceId, json);
                    }
                },
                new PrintBridge() {
                    @Override
                    public void printInvoice(SaleInvoice invoice) {
                        PrinterUtil.printInvoice(invoice);
                    }

                    @Override
                    public File generateInvoicePdf(SaleInvoice invoice) {
                        return PrinterUtil.generateInvoicePdfTempFile(invoice);
                    }

                    @Override
                    public File generateQuotationPdf(Quotation quotation) {
                        return PrinterUtil.generateQuotationPdfTempFile(quotation);
                    }
                },
                Executors.newCachedThreadPool(r -> {
                    Thread t = new Thread(r, "remote-pos-worker");
                    t.setDaemon(true);
                    return t;
                })
        );
    }

    /**
     * Testable constructor allowing full dependency injection without live DB or JavaFX toolkit.
     */
    public RemoteBillingSessionService(
            ItemDAO itemDAO,
            ItemVariantDAO variantDAO,
            CustomerDAO customerDAO,
            DayClosureDAO dayClosureDAO,
            SaleDAO saleDAO,
            QuotationDAO quotationDAO,
            SaleService saleService,
            PromotionEngine promotionEngine,
            TaxCalculationService taxCalculationService,
            Supplier<User> currentUserSupplier,
            Supplier<CompanySettings> companySettingsSupplier,
            Transport transport,
            PrintBridge printBridge,
            Executor executor) {
        this.itemDAO = itemDAO;
        this.variantDAO = variantDAO;
        this.customerDAO = customerDAO;
        this.dayClosureDAO = dayClosureDAO;
        this.saleDAO = saleDAO;
        this.quotationDAO = quotationDAO;
        this.saleService = saleService;
        this.promotionEngine = promotionEngine;
        this.taxCalculationService = taxCalculationService;
        this.currentUserSupplier = currentUserSupplier;
        this.companySettingsSupplier = companySettingsSupplier;
        this.transport = transport;
        this.printBridge = printBridge;
        this.executor = executor;
    }

    public boolean hasActiveCart(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        RemoteCartSession session = sessions.get(deviceId);
        if (session == null) {
            return false;
        }
        synchronized (session) {
            return !session.billItems.isEmpty();
        }
    }

    public RemoteCartSession getSession(String deviceId) {
        return deviceId == null ? null : sessions.get(deviceId);
    }

    public void clearSession(String deviceId) {
        if (deviceId != null) {
            sessions.remove(deviceId);
        }
    }

    public boolean handlesInvoice(String invoiceNo) {
        return invoiceNo != null && savedInvoicesByNo.containsKey(invoiceNo);
    }

    public void handleScan(String deviceId, String deviceName, JsonNode node) {
        executor.execute(() -> processScan(deviceId, deviceName, node));
    }

    public void handleUpdateQty(String deviceId, String deviceName, JsonNode node) {
        executor.execute(() -> processUpdateQty(deviceId, deviceName, node));
    }

    public void handleRemoveItem(String deviceId, String deviceName, JsonNode node) {
        executor.execute(() -> processRemoveItem(deviceId, deviceName, node));
    }

    public void handleClearCart(String deviceId, String deviceName) {
        executor.execute(() -> processClearCart(deviceId, deviceName));
    }

    public void handleUpdateDiscount(String deviceId, String deviceName, JsonNode node) {
        executor.execute(() -> processUpdateDiscount(deviceId, deviceName, node));
    }

    public void handleUpdateAllDiscounts(String deviceId, String deviceName, JsonNode node) {
        executor.execute(() -> processUpdateAllDiscounts(deviceId, deviceName, node));
    }

    public void handleCheckout(String deviceId, String deviceName, JsonNode node) {
        executor.execute(() -> processCheckout(deviceId, deviceName, node));
    }

    public void handleSaveQuotation(String deviceId, String deviceName, JsonNode node) {
        executor.execute(() -> processSaveQuotation(deviceId, deviceName, node));
    }

    /**
     * Handles {@code BILL_ACTION} for invoices generated by headless/multi-device sessions.
     *
     * @return {@code true} if the invoice belongs to this service and was handled, {@code false} otherwise.
     */
    public boolean handleBillAction(String deviceId, String invoiceNo, String action) {
        if (invoiceNo == null || invoiceNo.isBlank()) {
            return false;
        }
        SaleInvoice invoice = savedInvoicesByNo.get(invoiceNo);
        if (invoice == null) {
            return false;
        }
        if ("PRINT".equalsIgnoreCase(action)) {
            executor.execute(() -> {
                try {
                    logger.info("Background silent print for mobile invoice {} (device={})", invoiceNo, deviceId);
                    printBridge.printInvoice(invoice);
                } catch (Exception e) {
                    logger.error("Failed silent print for mobile invoice {}: {}", invoiceNo, e.getMessage(), e);
                    sendError(deviceId, null, "Print failed for " + invoiceNo + ": " + e.getMessage());
                }
            });
        }
        return true;
    }

    private RemoteCartSession getOrCreateSession(String deviceId, String deviceName) {
        RemoteCartSession session = sessions.computeIfAbsent(deviceId, id -> new RemoteCartSession(id, deviceName));
        if (deviceName != null && !deviceName.isBlank()) {
            session.deviceName = deviceName;
        }
        return session;
    }

    private void processScan(String deviceId, String deviceName, JsonNode node) {
        String barcode = node.path("barcode").asText("").trim();
        if (barcode.isEmpty()) {
            return;
        }
        int looseQty = Math.max(0, node.path("looseQty").asInt(0));
        boolean isLooseMode = looseQty > 0;
        int qty = isLooseMode ? 0 : Math.max(1, node.path("qty").asInt(1));
        Integer variantId = node.has("variantId") && node.path("variantId").asInt(0) > 0
                ? node.path("variantId").asInt()
                : null;
        String batchNo = node.has("batchNo") && !node.path("batchNo").asText("").isBlank()
                ? node.path("batchNo").asText("").trim()
                : null;

        if (!dayClosureDAO.hasActiveShift()) {
            transport.sendToDevice(deviceId, ScannerWebSocketServer.buildMessage("SHIFT_CLOSED", null));
            return;
        }

        Gs1BarcodeUtil.Parsed gs1 = Gs1BarcodeUtil.parse(barcode).orElse(null);
        VariantResolution resolution = resolveBarcode(barcode, gs1, variantId);
        Item item = resolution != null ? resolution.getItem() : null;
        ItemVariant variant = resolution != null ? resolution.getVariant() : null;
        List<ItemVariant> availableVariants = resolution != null
                ? resolution.getAvailableVariants()
                : List.of();

        if (item == null) {
            logger.warn("Headless remote scan: item not found for barcode={}, device={}", barcode, deviceId);
            transport.sendToDevice(deviceId, ScannerWebSocketServer.buildMessage("ITEM_NOT_FOUND", m -> {
                m.put("barcode", barcode);
                m.put("message", "Item not found: " + barcode);
            }));
            return;
        }

        RemoteCartSession session = getOrCreateSession(deviceId, deviceName);
        synchronized (session) {
            if (variant != null) {
                handleVariantScan(session, barcode, item, variant, qty);
                return;
            }
            if (!availableVariants.isEmpty()) {
                List<ItemVariant> sellableVariants = availableVariants.stream()
                        .filter(v -> v.isActive() && v.getCurrentStock() != null && v.getCurrentStock() > 0)
                        .toList();
                if (sellableVariants.isEmpty()) {
                    sendError(deviceId, barcode, "Product is out of stock: " + item.getName());
                    return;
                }
                sendVariantSelectionRequired(deviceId, barcode, item, sellableVariants);
                return;
            }
            handleStandardItemScan(session, barcode, item, gs1, batchNo, isLooseMode, qty, looseQty);
        }
    }

    private VariantResolution resolveBarcode(String barcode, Gs1BarcodeUtil.Parsed gs1, Integer variantId) {
        if (variantId != null && variantId > 0) {
            ItemVariant v = variantDAO.getVariantById(variantId);
            if (v != null) {
                Item it = itemDAO.getItemById(v.getItemId());
                if (it != null) {
                    return new VariantResolution(it, v);
                }
            }
        }
        VariantResolution res = gs1 == null ? itemDAO.findVariantByBarcode(barcode) : null;
        if (res != null) {
            return res;
        }
        String lookup = gs1 != null ? gs1.gtin() : barcode;
        Item item = itemDAO.findByBarcode(lookup);
        if (item == null && gs1 != null) {
            item = itemDAO.findByBarcode(lookup.replaceFirst("^0+", ""));
        }
        if (item == null) {
            return null;
        }
        if (Capabilities.supportsVariants()) {
            List<ItemVariant> variants = variantDAO.findByItemId(item.getId());
            if (variants != null && !variants.isEmpty()) {
                return new VariantResolution(item, null, variants);
            }
        }
        return new VariantResolution(item, null);
    }

    private void handleVariantScan(RemoteCartSession session,
                                   String barcode,
                                   Item item,
                                   ItemVariant variant,
                                   int qty) {
        int variantStock = Math.max(0, variant.getCurrentStock() != null ? variant.getCurrentStock() : 0);
        long alreadyInCart = session.billItems.stream()
                .filter(si -> si.getItemId() == item.getId()
                        && si.getVariantId() != null
                        && si.getVariantId().equals(variant.getId()))
                .mapToLong(si -> (long) si.getTotalPieces())
                .sum();
        long requestedStock = alreadyInCart + (long) Math.max(1, qty);
        if (variantStock <= 0 || requestedStock > variantStock) {
            String message = variantStock <= 0
                    ? "Variant out of stock: " + item.getName() + " [" + variant.getDisplayLabel() + "]"
                    : "Insufficient stock for " + item.getName() + " [" + variant.getDisplayLabel() + "]. Available: " + variantStock;
            sendError(session.deviceId, barcode, message);
            return;
        }

        boolean isWholesaleCust = isWholesaleCustomer(session.selectedCustomer);
        BigDecimal billingRate = POSController.resolveEffectiveBillingRate(item, variant, null, isWholesaleCust);
        if (POSController.isUnpricedSaleBlocked(billingRate, FeatureFlags.isPharmacy())) {
            sendError(session.deviceId, barcode, POSController.buildUnpricedItemBlockMessage(item, variant, isWholesaleCust));
            return;
        }

        Optional<SaleItem> existingOpt = session.billItems.stream()
                .filter(si -> si.getItemId() == item.getId()
                        && si.getVariantId() != null
                        && si.getVariantId().equals(variant.getId()))
                .findFirst();

        SaleItem target;
        if (existingOpt.isPresent()) {
            target = existingOpt.get();
            target.setQuantity(target.getQuantity() + Math.max(1, qty));
        } else {
            target = new SaleItem();
            target.setItemId(item.getId());
            target.setBarcode(variant.getBarcode() != null ? variant.getBarcode() : item.getBarcode());
            target.setVariantId(variant.getId());
            target.setVariantName(variant.getDisplayLabel());
            target.setItemName(item.getName() + " [" + variant.getDisplayLabel() + "]");
            target.setBatchNo(variant.getSku() != null ? variant.getSku() : "");
            target.setTagMrp(POSController.resolveTagMrp(item, variant, null));
            target.setMrp(billingRate);
            target.setPurchaseRate(variant.getPurchaseRate() != null ? variant.getPurchaseRate() : BigDecimal.ZERO);
            target.setAvailableQuantity(variantStock);
            target.setGenericName(item.getGenericName());
            target.setRackName(item.getRackName());
            target.setManufacturerName(item.getManufacturerName());
            target.setNetContent(item.getPackingDisplay());
            target.setHsnCode(item.getHsnCode());
            target.setGstSupplyCategory(item.getTaxType() != null
                    ? item.getTaxType() : GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);
            target.setUnitRatio(BigDecimal.ONE);
            target.setQuantity(Math.max(1, qty));
            target.setLooseQuantity(0);
            target.setLoose(false);
            target.setDiscountPercent(BigDecimal.ZERO);
            target.setTaxPercent(item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO);
            target.setCessPercent(item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO);
            target.setPrescriptionRequired(item.isPrescriptionRequired());
            target.setDrugScheduleName(item.getDrugScheduleName());
            session.billItems.add(target);
        }

        recalculateSession(session);
        sendItemFound(session.deviceId, barcode, item, target, qty);
        sendCartState(session);
    }

    private void handleStandardItemScan(RemoteCartSession session,
                                        String barcode,
                                        Item item,
                                        Gs1BarcodeUtil.Parsed gs1,
                                        String requestedBatchNo,
                                        boolean isLooseMode,
                                        int qty,
                                        int looseQty) {
        List<ItemBatch> batches = itemDAO.getBatchesForSale(item.getId(), null);
        List<ItemBatch> sellable = POSController.filterSellableBatches(batches, LocalDate.now());

        ItemBatch scannedBatch = gs1 == null ? null : sellable.stream()
                .filter(candidate -> gs1.batch().equalsIgnoreCase(candidate.getBatchNo()))
                .findFirst().orElse(null);
        ItemBatch requestedBatch = requestedBatchNo == null ? null : sellable.stream()
                .filter(candidate -> requestedBatchNo.equalsIgnoreCase(candidate.getBatchNo()))
                .findFirst().orElse(null);

        if (requestedBatchNo != null && requestedBatch == null) {
            sendError(session.deviceId, barcode,
                    "Batch " + requestedBatchNo + " was not found or is not available for " + item.getName());
            return;
        }
        if (gs1 != null && scannedBatch == null) {
            sendError(session.deviceId, barcode,
                    "Scanned batch " + gs1.batch() + " was not found or is not sellable for " + item.getName());
            return;
        }

        ItemBatch batch = requestedBatch != null
                ? requestedBatch
                : (gs1 != null ? scannedBatch : (sellable.isEmpty() ? null : sellable.get(0)));

        long availableStock;
        long alreadyInCart;
        if (batch != null) {
            availableStock = sellable.stream()
                    .filter(b -> (b.getId() > 0 && b.getId() == batch.getId())
                            || Objects.equals(b.getBatchNo(), batch.getBatchNo()))
                    .mapToLong(b -> Math.max(0, b.getQuantity()))
                    .sum();
            alreadyInCart = session.billItems.stream()
                    .filter(si -> si.getItemId() == item.getId() && sameBatchSelection(si, batch))
                    .mapToLong(si -> (long) si.getTotalPieces())
                    .sum();
        } else {
            availableStock = !batches.isEmpty()
                    ? sellable.stream().mapToLong(b -> Math.max(0, b.getQuantity())).sum()
                    : Math.max(0, item.getCurrentStock());
            alreadyInCart = session.billItems.stream()
                    .filter(si -> si.getItemId() == item.getId())
                    .mapToLong(si -> (long) si.getTotalPieces())
                    .sum();
        }

        int packCount = Math.max(1, item.getEffectivePackSize().setScale(0, RoundingMode.HALF_UP).intValue());
        long requestedStock = isLooseMode
                ? alreadyInCart + looseQty
                : alreadyInCart + (long) Math.max(1, qty) * packCount;

        if (availableStock <= 0 || requestedStock > availableStock) {
            String message = availableStock <= 0
                    ? "Product is out of stock: " + item.getName()
                    : "Insufficient stock for " + item.getName()
                    + ". Available: " + availableStock
                    + (batch != null ? " in batch " + batch.getBatchNo() : "");
            sendError(session.deviceId, barcode, message);
            return;
        }

        boolean isWholesaleCust = isWholesaleCustomer(session.selectedCustomer);
        BigDecimal billingRate = POSController.resolveEffectiveBillingRate(item, null, batch, isWholesaleCust);
        if (POSController.isUnpricedSaleBlocked(billingRate, FeatureFlags.isPharmacy())) {
            sendError(session.deviceId, barcode, POSController.buildUnpricedItemBlockMessage(item, null, isWholesaleCust));
            return;
        }

        Optional<SaleItem> existingOpt = session.billItems.stream()
                .filter(si -> si.getItemId() == item.getId()
                        && (batch == null || sameBatchSelection(si, batch)))
                .findFirst();

        BigDecimal effPack = (batch != null && batch.getEffectivePackSize().compareTo(BigDecimal.ONE) > 0)
                ? batch.getEffectivePackSize()
                : item.getEffectivePackSize();

        SaleItem target;
        if (existingOpt.isPresent()) {
            target = existingOpt.get();
            target.setUnitRatio(effPack);
            target.setNetContent(item.getPackingDisplay());
            target.setLoose(item.isLooseSale() && item.isLooseSaleEligible());
            target.setTagMrp(POSController.resolveTagMrp(item, null, batch));
            target.setMrp(billingRate);
            if (isLooseMode) {
                target.setLooseQuantity(target.getLooseQuantity() + looseQty);
                target.setQuantity(0);
            } else {
                target.setQuantity(target.getQuantity() + Math.max(1, qty));
            }
        } else {
            target = new SaleItem();
            target.setItemId(item.getId());
            target.setBarcode(barcode);
            target.setItemName(item.getName());
            target.setGenericName(item.getGenericName());
            target.setHsnCode(item.getHsnCode());
            target.setRackName(item.getRackName());
            target.setManufacturerName(item.getManufacturerName());
            target.setNetContent(item.getPackingDisplay());
            target.setGstSupplyCategory(item.getTaxType() != null
                    ? item.getTaxType() : GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);
            target.setTagMrp(POSController.resolveTagMrp(item, null, batch));
            target.setMrp(billingRate);
            if (batch != null) {
                target.setBatchId(batch.getId());
                target.setBatchNo(batch.getBatchNo());
                target.setExpiryDate(batch.getExpiryDate());
                target.setPurchaseRate(batch.getPurchaseRate() != null ? batch.getPurchaseRate() : BigDecimal.ZERO);
                target.setVendorName(batch.getVendorName());
                target.setAvailableQuantity(batch.getQuantity());
            } else {
                target.setPurchaseRate(item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO);
                target.setAvailableQuantity((int) Math.min(Integer.MAX_VALUE, Math.max(0, availableStock)));
            }
            target.setUnitRatio(effPack);
            target.setQuantity(isLooseMode ? 0 : Math.max(1, qty));
            target.setLooseQuantity(isLooseMode ? looseQty : 0);
            target.setLoose(item.isLooseSale() && item.isLooseSaleEligible());
            target.setDiscountPercent(BigDecimal.ZERO);
            target.setTaxPercent(item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO);
            target.setCessPercent(item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO);
            target.setItemPrice(BigDecimal.ZERO);
            target.setCgstAmount(BigDecimal.ZERO);
            target.setSgstAmount(BigDecimal.ZERO);
            target.setTaxableValue(BigDecimal.ZERO);
            target.setTaxAmount(BigDecimal.ZERO);
            target.setPrescriptionRequired(item.isPrescriptionRequired());
            target.setDrugScheduleName(item.getDrugScheduleName());
            session.billItems.add(target);
        }

        recalculateSession(session);
        sendItemFound(session.deviceId, barcode, item, target, isLooseMode ? looseQty : qty);
        sendCartState(session);
    }

    private void processUpdateQty(String deviceId, String deviceName, JsonNode node) {
        String barcode = node.path("barcode").asText("").trim();
        boolean totalUnits = node.has("totalUnits");
        int qty = totalUnits ? node.path("totalUnits").asInt(0) : node.path("qty").asInt(1);
        if (barcode.isEmpty() || qty <= 0) {
            return;
        }
        RemoteCartSession session = getOrCreateSession(deviceId, deviceName);
        synchronized (session) {
            Optional<SaleItem> opt = findCartItemByBarcode(session, barcode);
            if (opt.isEmpty()) {
                return;
            }
            SaleItem si = opt.get();
            int avail = si.getAvailableQuantity();
            long requestedPieces = totalUnits
                    ? qty
                    : (long) qty * Math.max(1, si.getUnitRatio() != null
                            ? si.getUnitRatio().setScale(0, RoundingMode.HALF_UP).intValue() : 1);
            if (avail > 0 && avail < Integer.MAX_VALUE && requestedPieces > avail) {
                sendError(deviceId, barcode,
                        "Insufficient stock for " + si.getItemName() + ". Available: " + avail);
                sendCartState(session);
                return;
            }
            if (totalUnits) {
                int packSize = Math.max(1, si.getUnitRatio() != null
                        ? si.getUnitRatio().setScale(0, RoundingMode.HALF_UP).intValue() : 1);
                if (packSize > 1 && si.allowsLooseSale()) {
                    si.setQuantity(qty / packSize);
                    si.setLooseQuantity(qty % packSize);
                } else {
                    si.setQuantity(qty);
                    si.setLooseQuantity(0);
                }
            } else {
                si.setQuantity(qty);
                si.setLooseQuantity(0);
            }
            recalculateSession(session);
            sendCartState(session);
        }
    }

    private void processRemoveItem(String deviceId, String deviceName, JsonNode node) {
        String barcode = node.path("barcode").asText("").trim();
        if (barcode.isEmpty()) {
            return;
        }
        RemoteCartSession session = getOrCreateSession(deviceId, deviceName);
        synchronized (session) {
            boolean removed = session.billItems.removeIf(si -> matchesBarcode(si, barcode));
            if (removed) {
                recalculateSession(session);
            }
            sendCartState(session);
        }
    }

    private void processClearCart(String deviceId, String deviceName) {
        RemoteCartSession session = getOrCreateSession(deviceId, deviceName);
        synchronized (session) {
            session.billItems.clear();
            session.cashDiscount = BigDecimal.ZERO;
            session.selectedCustomer = null;
            session.lastPromotionSummary = "";
            session.lastPromoSavings = BigDecimal.ZERO;
            session.lastTotals = new POSController.CartTotalsSummary(
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
            sendCartState(session);
        }
    }

    private void processUpdateDiscount(String deviceId, String deviceName, JsonNode node) {
        String barcode = node.path("barcode").asText("").trim();
        if (barcode.isEmpty()) {
            return;
        }
        BigDecimal disc = clampPercent(BigDecimal.valueOf(node.path("discountPercent").asDouble(0.0)));
        RemoteCartSession session = getOrCreateSession(deviceId, deviceName);
        synchronized (session) {
            session.billItems.stream()
                    .filter(si -> matchesBarcode(si, barcode))
                    .forEach(si -> si.setDiscountPercent(disc));
            recalculateSession(session);
            sendCartState(session);
        }
    }

    private void processUpdateAllDiscounts(String deviceId, String deviceName, JsonNode node) {
        BigDecimal disc = clampPercent(BigDecimal.valueOf(node.path("discountPercent").asDouble(0.0)));
        RemoteCartSession session = getOrCreateSession(deviceId, deviceName);
        synchronized (session) {
            session.billItems.forEach(si -> si.setDiscountPercent(disc));
            recalculateSession(session);
            sendCartState(session);
        }
    }

    private void processCheckout(String deviceId, String deviceName, JsonNode node) {
        if (!dayClosureDAO.hasActiveShift()) {
            transport.sendToDevice(deviceId, ScannerWebSocketServer.buildMessage("SHIFT_CLOSED", null));
            return;
        }

        RemoteCartSession session = getOrCreateSession(deviceId, deviceName);
        synchronized (session) {
            if (session.billItems.isEmpty()) {
                sendError(deviceId, null, "Cart is empty — add items before checkout.");
                return;
            }

            String mode = node.path("paymentMode").asText("Cash");
            String customerPhone = node.has("customerPhone") ? node.path("customerPhone").asText("") : "";
            String customerName = node.has("customerName") ? node.path("customerName").asText("") : "";
            String doctorName = node.has("doctorName") ? node.path("doctorName").asText("") : "";
            if (doctorName == null || doctorName.isBlank()) {
                doctorName = "Self";
            } else {
                doctorName = doctorName.trim();
            }
            if (node.has("discountAmount") && !node.path("discountAmount").isNull()) {
                double d = Math.max(0.0, node.path("discountAmount").asDouble(0.0));
                session.cashDiscount = BigDecimal.valueOf(d).setScale(2, RoundingMode.HALF_UP);
            }
            String creditNoteNo = node.has("creditNoteNo") ? node.path("creditNoteNo").asText("").trim() : "";

            Customer customer = resolveOrCreateCustomer(customerPhone, customerName);
            session.selectedCustomer = customer;

            // Recalculate with active customer context & promotions
            recalculateSession(session);
            POSController.CartTotalsSummary totals = session.lastTotals;

            BigDecimal netBeforeCredit = totals.totalNet();
            BigDecimal appliedCredit = BigDecimal.ZERO;
            SaleReturn appliedCreditNote = null;
            if (!creditNoteNo.isEmpty()) {
                SaleReturn note = saleDAO.getCreditNoteByNo(creditNoteNo);
                if (note == null || note.getRedeemableAmount().compareTo(BigDecimal.ZERO) <= 0) {
                    sendError(deviceId, null, "Invalid or already redeemed Credit Note: " + creditNoteNo);
                    return;
                }
                appliedCreditNote = note;
                appliedCredit = note.getRedeemableAmount().min(netBeforeCredit);
            }

            BigDecimal netAfterCredit = netBeforeCredit.subtract(appliedCredit).max(BigDecimal.ZERO);
            BigDecimal roundedNet = netAfterCredit.setScale(0, RoundingMode.HALF_UP);
            BigDecimal roundOff = roundedNet.subtract(netAfterCredit);

            String normalizedMode = normalizePaymentMode(mode);
            List<SalePayment> payments = new ArrayList<>();
            if (appliedCredit.compareTo(BigDecimal.ZERO) > 0) {
                payments.add(new SalePayment("Credit Note", appliedCredit, null, null, null));
            }
            BigDecimal remaining = roundedNet;
            if (remaining.compareTo(BigDecimal.ZERO) > 0) {
                payments.add(new SalePayment(normalizedMode, remaining, null, null, null));
            } else if (payments.isEmpty()) {
                payments.add(new SalePayment(normalizedMode, BigDecimal.ZERO, null, null, null));
            }

            String walkInRestriction = POSController.validateWalkInCheckoutRestrictions(customer, payments);
            if (walkInRestriction != null) {
                sendError(deviceId, null, walkInRestriction);
                return;
            }

            User activeUser = currentUserSupplier.get();
            SaleInvoice invoice = new SaleInvoice();
            invoice.setInvoiceDate(LocalDateTime.now());
            invoice.setCustomerId(customer != null ? customer.getId() : 0);
            invoice.setCustomerName(customer != null ? customer.getName() : "Walk-in Customer");
            invoice.setCustomerPhone(customer != null ? customer.getPhone() : null);
            invoice.setCustomerAddress(customer != null ? customer.getAddress() : null);
            invoice.setCustomerGstin(customer != null ? customer.getGstNo() : null);
            // Remote checkout uses the normal invoice layout; store the
            // customer channel separately for wholesale pricing/analytics.
            invoice.setBillingMode("NORMAL");
            invoice.setSalesChannel(resolveSalesChannel(customer));
            if (customer != null && customer.getCreditPeriodDays() > 0) {
                invoice.setCreditDueDate(LocalDate.now().plusDays(customer.getCreditPeriodDays()));
            }
            invoice.setDoctorName(doctorName);
            invoice.setCreatedByUsername(activeUser != null ? activeUser.getUsername() : null);
            invoice.setCreatedBy(activeUser != null ? activeUser.getId() : 0);
            invoice.setReferenceId("MPOS-" + System.currentTimeMillis());

            if (appliedCreditNote != null && appliedCredit.compareTo(BigDecimal.ZERO) > 0) {
                invoice.setAppliedCreditNoteNo(appliedCreditNote.getReturnNo());
                invoice.setAppliedCreditAmount(appliedCredit);
            }

            BigDecimal totalCess = session.billItems.stream()
                    .map(si -> si.getCessAmount() != null ? si.getCessAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal totalTax = totals.totalCgst().add(totals.totalSgst()).add(totals.totalIgst());
            BigDecimal totalDisc = totals.totalGrossMrp().subtract(totals.totalNet()).max(BigDecimal.ZERO);

            invoice.setTotalAmount(totals.totalGrossMrp());
            invoice.setDiscountAmount(totalDisc);
            invoice.setAppliedPromotionsSummary(session.lastPromotionSummary);
            invoice.setPromoDiscountTotal(session.lastPromoSavings);
            invoice.setTaxableAmount(totals.totalTaxable());
            invoice.setCgstAmount(totals.totalCgst());
            invoice.setSgstAmount(totals.totalSgst());
            invoice.setIgstAmount(totals.totalIgst());
            invoice.setTaxAmount(totalTax);
            invoice.setNetAmount(roundedNet);
            invoice.setRoundOff(roundOff);
            invoice.setPaymentMode(SalePaymentUtil.summaryMode(payments, normalizedMode));
            invoice.setPaymentStatus(SalePaymentUtil.determinePaymentStatus(payments, roundedNet));

            String resolvedDeviceName = session.deviceName != null && !session.deviceName.isBlank()
                    ? session.deviceName : deviceId;
            invoice.setNotes("Generated from Mobile POS (Device: " + resolvedDeviceName + ")"
                    + (appliedCredit.compareTo(BigDecimal.ZERO) > 0 ? " | Credit Applied: Rs. " + appliedCredit : ""));

            invoice.setPayments(payments);
            invoice.setItems(new ArrayList<>(session.billItems));

            BigDecimal paidAmt = SalePaymentUtil.normalize(payments).stream()
                    .filter(p -> !"Credit".equalsIgnoreCase(p.getPaymentMode()))
                    .map(SalePayment::getAmount)
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            invoice.setPaidAmount(paidAmt);
            invoice.setBalanceAmount(roundedNet.subtract(paidAmt).max(BigDecimal.ZERO));

            int invoiceId = saleService.processSale(invoice, false);
            if (invoiceId <= 0) {
                sendError(deviceId, null, "Failed to save bill. Please check stock and try again.");
                return;
            }

            savedInvoicesByNo.put(invoice.getInvoiceNo(), invoice);

            String receiptText = buildReceiptText(invoice);
            String whatsappMsg = buildWhatsappBillMessage(invoice);
            String pdfBase64 = encodePdfBase64(printBridge.generateInvoicePdf(invoice));

            // Clear cart before notifying client
            session.billItems.clear();
            session.cashDiscount = BigDecimal.ZERO;
            session.selectedCustomer = null;
            session.lastPromotionSummary = "";
            session.lastPromoSavings = BigDecimal.ZERO;
            session.lastTotals = new POSController.CartTotalsSummary(
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

            transport.sendToDevice(deviceId, ScannerWebSocketServer.buildMessage("BILL_GENERATED", m -> {
                m.put("invoiceNo", invoice.getInvoiceNo());
                m.put("grandTotal", invoice.getNetAmount() != null ? invoice.getNetAmount().doubleValue() : 0.0);
                m.put("generatedAt", Instant.now().toString());
                m.put("receiptText", receiptText);
                if (invoice.getCustomerName() != null) m.put("customerName", invoice.getCustomerName());
                if (invoice.getCustomerPhone() != null) m.put("customerPhone", invoice.getCustomerPhone());
                if (whatsappMsg != null) m.put("whatsappMessage", whatsappMsg);
                if (pdfBase64 != null) m.put("pdfBase64", pdfBase64);
            }));
        }
    }

    private void processSaveQuotation(String deviceId, String deviceName, JsonNode node) {
        RemoteCartSession session = getOrCreateSession(deviceId, deviceName);
        synchronized (session) {
            if (session.billItems.isEmpty()) {
                sendError(deviceId, null, "Cart is empty — add items before creating a quotation.");
                return;
            }

            String docType = node.path("quotationType").asText("QUOTATION");
            boolean isProforma = "PROFORMA".equalsIgnoreCase(docType);
            String customerPhone = node.has("customerPhone") ? node.path("customerPhone").asText("").trim() : "";
            String customerName = node.has("customerName") ? node.path("customerName").asText("").trim() : "";
            String customerGstin = node.has("customerGstin") ? node.path("customerGstin").asText("").trim() : "";
            String notes = node.has("notes") ? node.path("notes").asText("").trim() : "";

            Customer cust = session.selectedCustomer;
            String finalCustName = !customerName.isBlank() ? customerName
                    : (cust != null ? cust.getName() : "Walk-in Customer");
            String finalCustPhone = !customerPhone.isBlank() ? customerPhone
                    : (cust != null ? cust.getPhone() : "");
            String finalCustGstin = !customerGstin.isBlank() ? customerGstin
                    : (cust != null ? cust.getGstNo() : "");
            String finalNotes = !notes.isBlank() ? notes : "Valid for 15 days";

            Quotation quote = Quotation.builder()
                    .quotationType(docType)
                    .customerId(cust != null ? cust.getId() : 0)
                    .customerName(finalCustName)
                    .customerPhone(finalCustPhone)
                    .customerAddress(cust != null ? cust.getAddress() : "")
                    .customerGstin(finalCustGstin)
                    .quotationDate(LocalDateTime.now())
                    .validUntilDate(LocalDate.now().plusDays(15))
                    .status("ACTIVE")
                    .notes(finalNotes)
                    .build();

            BigDecimal totalGross = BigDecimal.ZERO;
            BigDecimal totalDisc = BigDecimal.ZERO;
            BigDecimal totalTaxable = BigDecimal.ZERO;
            BigDecimal totalCgst = BigDecimal.ZERO;
            BigDecimal totalSgst = BigDecimal.ZERO;
            BigDecimal totalIgst = BigDecimal.ZERO;
            BigDecimal totalTax = BigDecimal.ZERO;
            BigDecimal totalNet = BigDecimal.ZERO;

            List<QuotationItem> qItems = new ArrayList<>();
            for (SaleItem si : session.billItems) {
                QuotationItem qi = QuotationItem.builder()
                        .itemId(si.getItemId())
                        .variantId(si.getVariantId())
                        .itemName(si.getItemName())
                        .barcode(si.getBarcode())
                        .sku(si.getBatchNo())
                        .hsnCode(si.getHsnCode())
                        .quantity(Math.max(1, si.getQuantity()))
                        .mrp(si.getMrp())
                        .rate(si.getItemPrice() != null && si.getItemPrice().compareTo(BigDecimal.ZERO) > 0
                                ? si.getItemPrice() : si.getMrp())
                        .discountPercent(si.getDiscountPercent())
                        .discountAmount(si.getDiscountAmount())
                        .taxableValue(si.getTaxableValue())
                        .taxPercent(si.getTaxPercent())
                        .cgstAmount(si.getCgstAmount())
                        .sgstAmount(si.getSgstAmount())
                        .igstAmount(si.getIgstAmount())
                        .taxAmount(si.getTaxAmount())
                        .netAmount(si.getNetAmount())
                        .build();
                qItems.add(qi);

                totalGross = totalGross.add(si.getMrp().multiply(BigDecimal.valueOf(qi.getQuantity())));
                totalDisc = totalDisc.add(si.getDiscountAmount() != null ? si.getDiscountAmount() : BigDecimal.ZERO);
                totalTaxable = totalTaxable.add(si.getTaxableValue() != null ? si.getTaxableValue() : BigDecimal.ZERO);
                totalCgst = totalCgst.add(si.getCgstAmount() != null ? si.getCgstAmount() : BigDecimal.ZERO);
                totalSgst = totalSgst.add(si.getSgstAmount() != null ? si.getSgstAmount() : BigDecimal.ZERO);
                totalIgst = totalIgst.add(si.getIgstAmount() != null ? si.getIgstAmount() : BigDecimal.ZERO);
                totalTax = totalTax.add(si.getTaxAmount() != null ? si.getTaxAmount() : BigDecimal.ZERO);
                totalNet = totalNet.add(si.getNetAmount() != null ? si.getNetAmount() : BigDecimal.ZERO);
            }

            quote.setItems(qItems);
            quote.setTotalAmount(totalGross);
            quote.setDiscountAmount(totalDisc);
            quote.setTaxableAmount(totalTaxable);
            quote.setCgstAmount(totalCgst);
            quote.setSgstAmount(totalSgst);
            quote.setIgstAmount(totalIgst);
            quote.setTaxAmount(totalTax);
            quote.setNetAmount(totalNet);

            int quoteId = quotationDAO.createQuotation(quote);
            if (quoteId <= 0) {
                sendError(deviceId, null, "Failed to save quotation.");
                return;
            }

            CompanySettings cs = companySettingsSupplier.get();
            String businessName = cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()
                    ? cs.getPharmacyName() : "Our Store";
            String recipientName = quote.getCustomerName() != null && !quote.getCustomerName().isBlank()
                    ? quote.getCustomerName() : "Customer";
            String whatsappMessage = "Dear " + recipientName
                    + ",\n\nThank you for your enquiry at *" + businessName
                    + "*. Please find your " + (isProforma ? "Proforma Invoice" : "Quotation")
                    + " attached.\n\nTotal Amount: Rs. " + String.format("%.2f", quote.getNetAmount().doubleValue())
                    + "\nQuote No: " + quote.getQuotationNo()
                    + "\nValid Until: " + (quote.getValidUntilDate() != null ? quote.getValidUntilDate().toString() : "N/A")
                    + "\n\nRegards,\n" + businessName;
            String pdfBase64 = encodePdfBase64(printBridge.generateQuotationPdf(quote));

            transport.sendToDevice(deviceId, ScannerWebSocketServer.buildMessage("QUOTATION_SAVED", m -> {
                m.put("quotationNo", quote.getQuotationNo());
                m.put("quotationType", quote.getQuotationType());
                m.put("grandTotal", quote.getNetAmount().doubleValue());
                m.put("generatedAt", Instant.now().toString());
                m.put("receiptText", "");
                if (quote.getCustomerName() != null) m.put("customerName", quote.getCustomerName());
                if (quote.getCustomerPhone() != null) m.put("customerPhone", quote.getCustomerPhone());
                m.put("whatsappMessage", whatsappMessage);
                if (pdfBase64 != null) m.put("pdfBase64", pdfBase64);
            }));
        }
    }

    private void recalculateSession(RemoteCartSession session) {
        if (promotionEngine != null) {
            PromotionEngine.PromotionResult promoResult = promotionEngine.applyPromotions(
                    session.billItems, LocalDate.now(), LocalTime.now());
            session.lastPromotionSummary = promoResult != null && promoResult.getFormattedSummary() != null
                    ? promoResult.getFormattedSummary() : "";
            session.lastPromoSavings = promoResult != null && promoResult.getTotalOfferSavings() != null
                    ? promoResult.getTotalOfferSavings() : BigDecimal.ZERO;
        }
        boolean interstate = isInterstate(session.selectedCustomer);
        session.lastTotals = POSController.recalculateCartLines(
                session.billItems, session.cashDiscount, interstate, taxCalculationService);
    }

    private boolean isInterstate(Customer customer) {
        if (customer == null) {
            return false;
        }
        CompanySettings cs = companySettingsSupplier.get();
        String storeState = cs != null ? GstComplianceUtil.normalizeStateCode(cs.getStateCode()) : "";
        String custState = GstComplianceUtil.normalizeStateCode(customer.getStateCode());
        if (custState.isBlank()) {
            custState = GstComplianceUtil.extractStateCodeFromGstin(customer.getGstNo());
        }
        return !storeState.isBlank() && !custState.isBlank() && !storeState.equalsIgnoreCase(custState);
    }

    private Customer resolveOrCreateCustomer(String phone, String name) {
        if (phone != null && !phone.isBlank()) {
            Customer existing = customerDAO.getCustomerByPhone(phone.trim());
            if (existing != null) {
                if (name != null && !name.isBlank() && !name.trim().equalsIgnoreCase(existing.getName())) {
                    existing.setName(name.trim());
                    customerDAO.saveCustomer(existing);
                }
                return existing;
            }
            Customer newCust = new Customer();
            newCust.setPhone(phone.trim());
            newCust.setName(name != null && !name.isBlank() ? name.trim() : "Walk-in Customer");
            customerDAO.saveCustomer(newCust);
            return newCust;
        }
        Customer walkIn = new Customer();
        walkIn.setId(0);
        walkIn.setName(name != null && !name.isBlank() ? name.trim() : "Walk-in Customer");
        return walkIn;
    }

    static String resolveSalesChannel(Customer customer) {
        return isWholesaleCustomer(customer) ? "WHOLESALE" : "RETAIL";
    }

    private static boolean isWholesaleCustomer(Customer customer) {
        return customer != null
                && "WHOLESALE".equalsIgnoreCase(customer.getCustomerType())
                && Capabilities.supportsPartyPricing();
    }

    private static String normalizePaymentMode(String mode) {
        if (mode == null) {
            return "Cash";
        }
        return switch (mode.trim().toLowerCase()) {
            case "card" -> "Card";
            case "upi" -> "UPI";
            case "credit" -> "Credit";
            case "credit note", "credit_note" -> "Credit Note";
            default -> "Cash";
        };
    }

    private static BigDecimal clampPercent(BigDecimal val) {
        if (val == null || val.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (val.compareTo(BigDecimal.valueOf(100)) > 0) {
            return BigDecimal.valueOf(100);
        }
        return val.setScale(2, RoundingMode.HALF_UP);
    }

    private static boolean sameBatchSelection(SaleItem si, ItemBatch batch) {
        if (si.getBatchId() > 0 && batch.getId() > 0) {
            return si.getBatchId() == batch.getId();
        }
        return Objects.equals(si.getBatchNo(), batch.getBatchNo());
    }

    private static Optional<SaleItem> findCartItemByBarcode(RemoteCartSession session, String barcode) {
        return session.billItems.stream()
                .filter(si -> matchesBarcode(si, barcode))
                .findFirst();
    }

    private static boolean matchesBarcode(SaleItem si, String barcode) {
        if (si.getBarcode() != null && si.getBarcode().equalsIgnoreCase(barcode)) {
            return true;
        }
        return si.getBatchNo() != null && si.getBatchNo().equalsIgnoreCase(barcode);
    }

    private void sendVariantSelectionRequired(String deviceId, String barcode, Item item, List<ItemVariant> variants) {
        transport.sendToDevice(deviceId, ScannerWebSocketServer.buildMessage("VARIANT_SELECTION_REQUIRED", m -> {
            m.put("barcode", barcode);
            var itemNode = m.putObject("item");
            itemNode.put("id", item.getId());
            itemNode.put("name", item.getName());
            itemNode.put("barcode", item.getBarcode() != null ? item.getBarcode() : "");
            itemNode.put("mrp", item.getMrp() != null ? item.getMrp().toPlainString() : "0");
            itemNode.put("sellingRate", item.getSellingRate() != null ? item.getSellingRate().toPlainString() : "0");
            itemNode.put("taxPercent", item.getTaxPercentage() != null ? item.getTaxPercentage().toPlainString() : "0");
            itemNode.put("unitCode", item.getUnitCode() != null ? item.getUnitCode() : "");
            itemNode.put("category", item.getCategoryName() != null ? item.getCategoryName() : "");
            itemNode.put("availableNetQty", Math.max(0, item.getCurrentStock()));
            itemNode.put("packSize", Math.max(1, item.getEffectivePackSize().setScale(0, RoundingMode.HALF_UP).intValue()));
            itemNode.put("allowLooseSale", item.isLooseSale() && item.isLooseSaleEligible());
            itemNode.put("packingDisplay", item.getPackingDisplay() != null ? item.getPackingDisplay() : "");
            var varArr = m.putArray("variants");
            for (ItemVariant v : variants) {
                var vn = varArr.addObject();
                vn.put("id", v.getId());
                vn.put("variantName", v.getDisplayLabel());
                vn.put("sku", v.getSku() != null ? v.getSku() : "");
                vn.put("size", v.getSize() != null ? v.getSize() : "");
                vn.put("color", v.getColor() != null ? v.getColor() : "");
                vn.put("barcode", v.getBarcode() != null ? v.getBarcode() : "");
                vn.put("mrp", v.getMrp() != null ? v.getMrp().toPlainString() : "0");
                vn.put("sellingPrice", v.getSellingRate() != null ? v.getSellingRate().toPlainString() : "0");
                vn.put("currentStock", v.getCurrentStock() != null ? v.getCurrentStock() : 0);
            }
        }));
    }

    private void sendItemFound(String deviceId, String barcode, Item item, SaleItem target, int qty) {
        String packDisplay = item.getPackingDisplay() != null ? item.getPackingDisplay() : "";
        transport.sendToDevice(deviceId, ScannerWebSocketServer.buildMessage("ITEM_FOUND", m -> {
            m.put("barcode", barcode);
            m.put("itemName", item.getName());
            m.put("packSize", packDisplay);
            m.put("packCount", Math.max(1, item.getEffectivePackSize().setScale(0, RoundingMode.HALF_UP).intValue()));
            m.put("allowLooseSale", item.isLooseSale() && item.isLooseSaleEligible());
            m.put("mrp", item.getMrp() != null ? item.getMrp().toPlainString() : "0");
            m.put("lineTotal", target != null && target.getNetAmount() != null
                    ? target.getNetAmount().toPlainString() : "0");
            m.put("qty", qty);
        }));
    }

    private void sendCartState(RemoteCartSession session) {
        List<Map<String, Object>> cartData = session.billItems.stream().map(si -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("barcode", si.getBarcode() != null ? si.getBarcode()
                    : (si.getBatchNo() != null ? si.getBatchNo() : ""));
            m.put("name", si.getItemName() != null ? si.getItemName() : "");
            m.put("qty", si.getQuantity());
            m.put("netQty", si.getTotalPieces());
            m.put("packSize", si.getUnitRatio());
            m.put("allowLooseSale", si.allowsLooseSale());
            m.put("mrp", si.getMrp());
            m.put("tagMrp", si.getTagMrp() != null ? si.getTagMrp() : si.getMrp());
            m.put("lineTotal", si.getNetAmount());
            m.put("discountPercent", si.getDiscountPercent());
            m.put("variantName", si.getVariantName() != null ? si.getVariantName() : "");
            m.put("variantId", si.getVariantId() != null ? si.getVariantId() : 0);
            m.put("freeQty", si.getFreeQuantity());
            m.put("schemeDiscountPercent", si.getSchemeDiscountPercent());
            return m;
        }).toList();

        double total = session.billItems.stream()
                .mapToDouble(si -> si.getNetAmount() != null ? si.getNetAmount().doubleValue() : 0.0)
                .sum();

        transport.sendToDevice(session.deviceId, buildCartStateJson(cartData, total));
    }

    private static String buildCartStateJson(List<Map<String, Object>> cartItems, double grandTotal) {
        return ScannerWebSocketServer.buildMessage("CART_STATE", root -> {
            var arr = root.putArray("items");
            for (Map<String, Object> item : cartItems) {
                var n = arr.addObject();
                item.forEach((k, v) -> {
                    if (v instanceof String s) n.put(k, s);
                    else if (v instanceof Integer i) n.put(k, i);
                    else if (v instanceof Double d) n.put(k, d);
                    else if (v instanceof Boolean b) n.put(k, b);
                    else if (v instanceof BigDecimal b) n.put(k, b.toPlainString());
                    else n.put(k, String.valueOf(v));
                });
            }
            root.put("grandTotal", grandTotal);
            root.put("isPharmacy", FeatureFlags.isPharmacy());
        });
    }

    private void sendError(String deviceId, String barcode, String message) {
        transport.sendToDevice(deviceId, ScannerWebSocketServer.buildMessage("ERROR", m -> {
            if (barcode != null) {
                m.put("barcode", barcode);
            }
            m.put("message", message);
        }));
    }

    private String buildReceiptText(SaleInvoice invoice) {
        CompanySettings cs = companySettingsSupplier.get();
        String shopName = cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()
                ? cs.getPharmacyName() : "CredaERP Store";
        StringBuilder sb = new StringBuilder();
        sb.append(shopName).append('\n');
        sb.append("Invoice: ").append(invoice.getInvoiceNo()).append('\n');
        if (invoice.getCustomerName() != null && !invoice.getCustomerName().isBlank()) {
            sb.append("Customer: ").append(invoice.getCustomerName()).append('\n');
        }
        sb.append("--------------------------------\n");
        if (invoice.getItems() != null) {
            for (SaleItem si : invoice.getItems()) {
                sb.append(si.getItemName()).append(" x").append(si.getQuantity())
                        .append("  Rs. ").append(si.getNetAmount() != null ? si.getNetAmount().setScale(2, RoundingMode.HALF_UP) : "0.00")
                        .append('\n');
            }
        }
        sb.append("--------------------------------\n");
        sb.append("Net Total: Rs. ")
                .append(invoice.getNetAmount() != null ? invoice.getNetAmount().setScale(2, RoundingMode.HALF_UP) : "0.00");
        return sb.toString();
    }

    private String buildWhatsappBillMessage(SaleInvoice invoice) {
        CompanySettings cs = companySettingsSupplier.get();
        String businessName = cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()
                ? cs.getPharmacyName() : "Our Store";
        String recipientName = invoice.getCustomerName() != null && !invoice.getCustomerName().isBlank()
                ? invoice.getCustomerName() : "Customer";
        String netStr = invoice.getNetAmount() != null
                ? invoice.getNetAmount().setScale(2, RoundingMode.HALF_UP).toPlainString()
                : "0.00";
        return "Dear " + recipientName
                + ",\n\nThank you for shopping at *" + businessName
                + "*!\nInvoice No: " + invoice.getInvoiceNo()
                + "\nTotal Paid: Rs. " + netStr
                + "\n\nPlease find your bill PDF attached.";
    }

    private String encodePdfBase64(File pdfFile) {
        if (pdfFile == null || !pdfFile.exists()) {
            return null;
        }
        try {
            return Base64.getEncoder().encodeToString(Files.readAllBytes(pdfFile.toPath()));
        } catch (Exception e) {
            logger.warn("Could not encode PDF to Base64: {}", e.getMessage());
            return null;
        }
    }
}
