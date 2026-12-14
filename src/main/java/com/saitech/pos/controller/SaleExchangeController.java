package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ItemVariantDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.*;
import com.saitech.pos.service.SaleExchangeService;
import com.saitech.pos.service.TaxCalculationService;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.UiUtil;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class SaleExchangeController {
    private static final Logger logger = LoggerFactory.getLogger(SaleExchangeController.class);

    @FXML private TextField invoiceSearchField;
    @FXML private TableView<SaleItem> originalItemsTable;
    @FXML private TableColumn<SaleItem, String> itemNameCol;
    @FXML private TableColumn<SaleItem, Integer> qtyCol;
    @FXML private TableColumn<SaleItem, BigDecimal> mrpCol;

    @FXML private TableView<SaleItem> returnItemsTable;
    @FXML private TableColumn<SaleItem, String> retItemNameCol;
    @FXML private TableColumn<SaleItem, Integer> retQtyCol;
    @FXML private TableColumn<SaleItem, BigDecimal> retNetCol;

    @FXML private TextField newItemSearchField;
    @FXML private TableView<SaleItem> newItemsTable;
    @FXML private TableColumn<SaleItem, String> newItemNameCol;
    @FXML private TableColumn<SaleItem, Integer> newQtyCol;
    @FXML private TableColumn<SaleItem, BigDecimal> newNetCol;

    @FXML private Label returnTotalLabel;
    @FXML private Label newTotalLabel;
    @FXML private Label balanceLabel;
    @FXML private Button processExchangeBtn;

    private final SaleDAO saleDAO = new SaleDAO();
    private final ItemDAO itemDAO = new ItemDAO();
    private final ItemVariantDAO itemVariantDAO = new ItemVariantDAO();
    private final CustomerDAO customerDAO = new CustomerDAO();
    private final TaxCalculationService taxCalculationService = new TaxCalculationService();
    private final SaleExchangeService exchangeService = new SaleExchangeService();
    private SaleInvoice originalInvoice;
    private Customer originalCustomer;

    private final ObservableList<SaleItem> originalItems = FXCollections.observableArrayList();
    private final ObservableList<SaleItem> returnItems = FXCollections.observableArrayList();
    private final ObservableList<SaleItem> newItems = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.SALE_RETURN)) return;
        itemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        qtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        mrpCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());
        originalItemsTable.setItems(originalItems);

        retItemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        retQtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        retNetCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        retNetCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());
        returnItemsTable.setItems(returnItems);

        newItemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        newQtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        newNetCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        newNetCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());
        newItemsTable.setItems(newItems);

        if (!FeatureFlags.isPharmacy()) {
            addVariantColumn(originalItemsTable, 1);
            addVariantColumn(returnItemsTable, 1);
            addVariantColumn(newItemsTable, 1);
        }

        setupItemSearch();
        updateTotals();
    }

    private void addVariantColumn(TableView<SaleItem> table, int index) {
        TableColumn<SaleItem, String> variantCol = new TableColumn<>("Variant");
        variantCol.setCellValueFactory(new PropertyValueFactory<>("variantName"));
        variantCol.setPrefWidth(110);
        table.getColumns().add(index, variantCol);
    }

    @FXML
    private void handleSearchInvoice() {
        String query = invoiceSearchField.getText().trim();
        if (query.isEmpty()) return;

        SaleInvoice invoice = saleDAO.getInvoiceByNo(query);
        if (invoice == null) {
            AlertUtil.showWarning("Not Found", "Invoice not found.");
            return;
        }
        if ("Cancelled".equalsIgnoreCase(invoice.getStatus())) {
            AlertUtil.showWarning("Invalid Invoice", "Cancelled invoices cannot be exchanged.");
            return;
        }
        if ("Returned".equalsIgnoreCase(invoice.getStatus())) {
            AlertUtil.showWarning("Invalid Invoice", "This invoice has already been fully returned.");
            return;
        }

        originalInvoice = invoice;
        originalCustomer = invoice.getCustomerId() > 0 ? customerDAO.getCustomerById(invoice.getCustomerId()) : null;
        List<SaleItem> available = new ArrayList<>();
        if (invoice.getItems() != null) {
            for (SaleItem item : invoice.getItems()) {
                int alreadyReturned = saleDAO.getAlreadyReturnedQuantity(item.getId());
                if (alreadyReturned < item.getTotalPieces()) {
                    available.add(item);
                }
            }
        }
        originalItems.setAll(available);
        returnItems.clear();
        newItems.clear();
        updateTotals();
    }

    @FXML
    private void handleAddReturnItem() {
        SaleItem selected = originalItemsTable.getSelectionModel().getSelectedItem();
        if (selected != null && !returnItems.contains(selected)) {
            returnItems.add(selected);
            updateTotals();
        }
    }

    @FXML
    private void handleRemoveReturnItem() {
        SaleItem selected = returnItemsTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            returnItems.remove(selected);
            updateTotals();
        }
    }

    @FXML
    private void handleRemoveNewItem() {
        SaleItem selected = newItemsTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            newItems.remove(selected);
            updateTotals();
        }
    }

    private void setupItemSearch() {
        newItemSearchField.setOnAction(e -> {
            String query = newItemSearchField.getText().trim();
            if (query.isEmpty()) return;

            if (!FeatureFlags.isPharmacy()) {
                VariantResolution res = itemDAO.findVariantByBarcode(query);
                if (res != null && res.getItem() != null) {
                    addExchangeItem(res.getItem(), res.getVariant());
                    newItemSearchField.clear();
                    return;
                }
            }

            List<Item> items = itemDAO.searchItems(query);
            if (items.isEmpty()) {
                AlertUtil.showWarning("Not Found", "No matching item found for: " + query);
                return;
            }
            Item item = items.get(0);
            List<ItemVariant> variants = !FeatureFlags.isPharmacy()
                    ? itemVariantDAO.getVariantsByItemId(item.getId())
                    : List.of();
            if (variants != null && !variants.isEmpty()) {
                openVariantPickerForExchange(item, variants);
            } else {
                addExchangeItem(item, null);
            }
            newItemSearchField.clear();
        });
    }

    private void openVariantPickerForExchange(Item item, List<ItemVariant> variants) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/variant_selector.fxml"));
            Parent page = loader.load();
            VariantSelectorController controller = loader.getController();
            controller.init(item, variants);

            Stage stage = new Stage();
            stage.setTitle("Select Exchange Variant — " + item.getName());
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.initOwner(newItemSearchField.getScene().getWindow());
            stage.setScene(UiUtil.createStyledScene(getClass(), page));
            stage.showAndWait();

            ItemVariant selected = controller.getSelectedVariant();
            if (selected != null) {
                addExchangeItem(item, selected);
            }
        } catch (Exception ex) {
            logger.error("Failed to open variant selector in SaleExchange", ex);
            AlertUtil.showError("Error", "Could not open variant selector: " + ex.getMessage());
        }
    }

    private void addExchangeItem(Item item, ItemVariant variant) {
        if (variant != null && variant.getCurrentStock() <= 0) {
            AlertUtil.showWarning("Out of Stock", "Variant " + variant.getDisplayLabel() + " is out of stock.");
            return;
        }
        if (variant == null && item.getCurrentStock() <= 0) {
            AlertUtil.showWarning("Out of Stock", item.getName() + " is out of stock.");
            return;
        }

        boolean isWholesale = originalCustomer != null
                && "WHOLESALE".equalsIgnoreCase(originalCustomer.getCustomerType());

        BigDecimal unitPrice = resolveEffectiveRate(item, variant, isWholesale);
        if (POSController.isUnpricedSaleBlocked(unitPrice, FeatureFlags.isPharmacy())) {
            AlertUtil.showWarning("Price Not Set",
                    POSController.buildUnpricedItemBlockMessage(item, variant, isWholesale));
            return;
        }
        BigDecimal mrp = variant != null && variant.getMrp() != null && variant.getMrp().compareTo(BigDecimal.ZERO) > 0
                ? variant.getMrp()
                : (item.getMrp() != null && item.getMrp().compareTo(BigDecimal.ZERO) > 0 ? item.getMrp() : unitPrice);

        SaleItem saleItem = new SaleItem();
        saleItem.setItemId(item.getId());
        saleItem.setItemName(item.getName());
        saleItem.setHsnCode(item.getHsnCode());
        saleItem.setManufacturerName(item.getManufacturerName());
        saleItem.setQuantity(1);
        saleItem.setUnitRatio(item.getEffectivePackSize() != null ? item.getEffectivePackSize() : BigDecimal.ONE);
        saleItem.setTagMrp(mrp);
        saleItem.setMrp(unitPrice);
        saleItem.setItemPrice(unitPrice);
        if (variant != null) {
            saleItem.setVariantId(variant.getId());
            saleItem.setVariantName(variant.getDisplayLabel());
            saleItem.setBatchNo(variant.getSku());
            saleItem.setAvailableQuantity(variant.getCurrentStock());
        } else {
            saleItem.setAvailableQuantity(item.getCurrentStock());
        }

        // Resolve GST (supports dynamic Apparel GST slab when enabled)
        CompanySettings settings = CompanySettingsDAO.getCachedSettings();
        BigDecimal taxPct = item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO;
        if (!FeatureFlags.isPharmacy() && settings != null && settings.isApparelGstSlabEnabled()) {
            BigDecimal threshold = settings.getApparelSlabThreshold() != null
                    ? settings.getApparelSlabThreshold() : new BigDecimal("2500.00");
            BigDecimal lowerPct = settings.getApparelLowerTaxPercent() != null
                    ? settings.getApparelLowerTaxPercent() : new BigDecimal("5.00");
            BigDecimal higherPct = settings.getApparelHigherTaxPercent() != null
                    ? settings.getApparelHigherTaxPercent() : new BigDecimal("12.00");
            taxPct = unitPrice.compareTo(threshold) > 0 ? higherPct : lowerPct;
        }
        boolean isInterstate = originalInvoice != null
                && originalInvoice.getIgstAmount() != null
                && originalInvoice.getIgstAmount().compareTo(BigDecimal.ZERO) > 0;
        BigDecimal cessPct = item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO;

        TaxCalculationService.TaxBreakdown breakdown = taxCalculationService.calculate(
                unitPrice, taxPct, isInterstate, true, cessPct);
        saleItem.setTaxPercent(taxPct);
        saleItem.setCessPercent(cessPct);
        saleItem.setTaxableValue(breakdown.getTaxableValue());
        saleItem.setCgstAmount(breakdown.getCgst());
        saleItem.setSgstAmount(breakdown.getSgst());
        saleItem.setIgstAmount(breakdown.getIgst());
        saleItem.setTaxAmount(breakdown.getTotalTax());
        saleItem.setCessAmount(breakdown.getCessAmount());
        saleItem.setNetAmount(breakdown.getNetAmount());
        saleItem.setInterstate(isInterstate);

        newItems.add(saleItem);
        updateTotals();
    }

    static BigDecimal resolveEffectiveRate(Item item, ItemVariant variant, boolean isWholesale) {
        if (item == null) {
            return BigDecimal.ZERO;
        }
        if (isWholesale) {
            if (variant != null && variant.getWholesaleRate() != null && variant.getWholesaleRate().compareTo(BigDecimal.ZERO) > 0) {
                return variant.getWholesaleRate();
            }
            if (item.getWholesaleRate() != null && item.getWholesaleRate().compareTo(BigDecimal.ZERO) > 0) {
                return item.getWholesaleRate();
            }
        }
        if (variant != null) {
            if (variant.getSellingPrice() != null && variant.getSellingPrice().compareTo(BigDecimal.ZERO) > 0) {
                return variant.getSellingPrice();
            }
            if (variant.getMrp() != null && variant.getMrp().compareTo(BigDecimal.ZERO) > 0) {
                return variant.getMrp();
            }
        }
        if (item.getSellingRate() != null && item.getSellingRate().compareTo(BigDecimal.ZERO) > 0) {
            return item.getSellingRate();
        }
        return item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
    }

    private void updateTotals() {
        boolean isInterstate = originalInvoice != null
                && originalInvoice.getIgstAmount() != null
                && originalInvoice.getIgstAmount().compareTo(BigDecimal.ZERO) > 0;
        if (!newItems.isEmpty()) {
            try {
                com.saitech.pos.service.PromotionEngine.getInstance().applyPromotions(newItems);
                POSController.recalculateCartLines(newItems, BigDecimal.ZERO, isInterstate, taxCalculationService);
                if (newItemsTable != null) {
                    newItemsTable.refresh();
                }
            } catch (Exception ex) {
                logger.warn("Could not evaluate promotions on exchange items", ex);
            }
        }

        BigDecimal returnTotal = returnItems.stream()
                .map(i -> i.getNetAmount() != null ? i.getNetAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal newTotal = newItems.stream()
                .map(i -> i.getNetAmount() != null ? i.getNetAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal balance = newTotal.subtract(returnTotal);

        returnTotalLabel.setText("₹ " + returnTotal.toPlainString());
        newTotalLabel.setText("₹ " + newTotal.toPlainString());

        if (balance.compareTo(BigDecimal.ZERO) >= 0) {
            balanceLabel.setText("Collect: ₹ " + balance.toPlainString());
        } else {
            balanceLabel.setText("Refund: ₹ " + balance.abs().toPlainString());
        }
    }

    static SaleReturn buildExchangeReturn(SaleInvoice originalInvoice, List<SaleItem> selectedReturnItems) {
        List<SaleReturnItem> mappedItems = new ArrayList<>();
        for (SaleItem si : selectedReturnItems) {
            mappedItems.add(SalesReturnController.buildReturnItem(
                    si, si.getQuantity(), si.getFreeQuantity(), si.getLooseQuantity()));
        }

        BigDecimal totalNet = mappedItems.stream()
                .map(ri -> ri.getNetAmount() != null ? ri.getNetAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalTax = mappedItems.stream()
                .map(ri -> ri.getTaxAmount() != null ? ri.getTaxAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCgst = mappedItems.stream()
                .map(ri -> ri.getCgstAmount() != null ? ri.getCgstAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalSgst = mappedItems.stream()
                .map(ri -> ri.getSgstAmount() != null ? ri.getSgstAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalIgst = mappedItems.stream()
                .map(ri -> ri.getIgstAmount() != null ? ri.getIgstAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCess = mappedItems.stream()
                .map(ri -> ri.getCessAmount() != null ? ri.getCessAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        SaleReturn returnTx = new SaleReturn();
        returnTx.setSalesId(originalInvoice.getId());
        returnTx.setSalesInvoiceNo(originalInvoice.getInvoiceNo());
        returnTx.setCustomerId(originalInvoice.getCustomerId());
        returnTx.setCustomerPhone(originalInvoice.getCustomerPhone());
        returnTx.setReturnDate(LocalDateTime.now());
        returnTx.setReturnNo("RET-EX-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));
        returnTx.setReason("Product Exchange");
        returnTx.setRefundMode("CREDIT_NOTE");
        returnTx.setItems(mappedItems);
        returnTx.setTotalAmount(totalNet.subtract(totalTax).subtract(totalCess));
        returnTx.setTaxAmount(totalTax);
        returnTx.setCgstAmount(totalCgst);
        returnTx.setSgstAmount(totalSgst);
        returnTx.setIgstAmount(totalIgst);
        returnTx.setNetAmount(totalNet);
        returnTx.setRefundAmount(totalNet);
        return returnTx;
    }

    static SaleInvoice buildExchangeNewInvoice(SaleInvoice originalInvoice, List<SaleItem> issuedItems) {
        BigDecimal totalNet = issuedItems.stream()
                .map(si -> si.getNetAmount() != null ? si.getNetAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalDiscount = issuedItems.stream()
                .map(si -> si.getDiscountAmount() != null ? si.getDiscountAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal promoDiscount = issuedItems.stream()
                .map(si -> si.getPromotionDiscountAmount() != null ? si.getPromotionDiscountAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        String promoSummary = issuedItems.stream()
                .map(SaleItem::getPromotionName)
                .filter(n -> n != null && !n.isBlank())
                .distinct()
                .collect(java.util.stream.Collectors.joining(", "));
        BigDecimal totalTaxable = issuedItems.stream()
                .map(si -> si.getTaxableValue() != null ? si.getTaxableValue() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalTax = issuedItems.stream()
                .map(si -> si.getTaxAmount() != null ? si.getTaxAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCgst = issuedItems.stream()
                .map(si -> si.getCgstAmount() != null ? si.getCgstAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalSgst = issuedItems.stream()
                .map(si -> si.getSgstAmount() != null ? si.getSgstAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalIgst = issuedItems.stream()
                .map(si -> si.getIgstAmount() != null ? si.getIgstAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        SaleInvoice newTx = new SaleInvoice();
        if (originalInvoice != null) {
            newTx.setCustomerId(originalInvoice.getCustomerId());
            newTx.setCustomerName(originalInvoice.getCustomerName());
            newTx.setCustomerPhone(originalInvoice.getCustomerPhone());
            newTx.setSupplyType(originalInvoice.getSupplyType());
            newTx.setPlaceOfSupplyStateCode(originalInvoice.getPlaceOfSupplyStateCode());
            // An exchange is still the same retail/wholesale transaction
            // presentation. Preserve the original snapshots so a Smart
            // exchange is not printed as a normal invoice and analytics do
            // not silently move a wholesale exchange into retail.
            newTx.setBillingMode(originalInvoice.getBillingMode());
            newTx.setSalesChannel(originalInvoice.getSalesChannel());
        }
        newTx.setInvoiceDate(LocalDateTime.now());
        newTx.setItems(new ArrayList<>(issuedItems));
        newTx.setTotalAmount(totalNet.add(totalDiscount));
        newTx.setDiscountAmount(totalDiscount);
        newTx.setPromoDiscountTotal(promoDiscount);
        if (!promoSummary.isBlank()) {
            newTx.setAppliedPromotionsSummary(promoSummary);
        }
        newTx.setTaxableAmount(totalTaxable);
        newTx.setTaxAmount(totalTax);
        newTx.setCgstAmount(totalCgst);
        newTx.setSgstAmount(totalSgst);
        newTx.setIgstAmount(totalIgst);
        newTx.setNetAmount(totalNet);
        newTx.setPaidAmount(totalNet);
        newTx.setBalanceAmount(BigDecimal.ZERO);
        newTx.setPaymentMode("Cash");
        newTx.setPaymentStatus("Paid");
        newTx.setStatus("Completed");
        newTx.setCreatedBy(SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1);
        return newTx;
    }

    @FXML
    private void handleProcessExchange() {
        if (originalInvoice == null) {
            AlertUtil.showError("Error", "Please search and load an original invoice first.");
            return;
        }
        if (returnItems.isEmpty() || newItems.isEmpty()) {
            AlertUtil.showError("Error", "Must select items to return and items to issue.");
            return;
        }

        processExchangeBtn.setDisable(true);
        Task<SaleExchangeService.ExchangeResult> task = new Task<>() {
            @Override
            protected SaleExchangeService.ExchangeResult call() throws Exception {
                SaleReturn returnTx = buildExchangeReturn(originalInvoice, new ArrayList<>(returnItems));
                SaleInvoice newTx = buildExchangeNewInvoice(originalInvoice, new ArrayList<>(newItems));
                return exchangeService.processExchange(returnTx, newTx);
            }
        };

        task.setOnSucceeded(e -> {
            processExchangeBtn.setDisable(false);
            SaleExchangeService.ExchangeResult res = task.getValue();
            AlertUtil.showInfo("Success",
                    "Exchange completed successfully!\nReturn No: " + res.saleReturn.getReturnNo() +
                    "\nNew Invoice No: " + res.saleInvoice.getInvoiceNo());
            ((Stage) processExchangeBtn.getScene().getWindow()).close();
        });

        task.setOnFailed(e -> {
            processExchangeBtn.setDisable(false);
            Throwable ex = task.getException();
            logger.error("Exchange failed", ex);
            AlertUtil.showError("Error", "Exchange failed: " + (ex != null ? ex.getMessage() : "Unknown error"));
        });

        AppExecutor.runTask(task);
    }
}
