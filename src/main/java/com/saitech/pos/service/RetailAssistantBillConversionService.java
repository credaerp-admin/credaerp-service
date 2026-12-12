package com.saitech.pos.service;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ItemVariantDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.model.RetailAssistantBill;
import com.saitech.pos.model.RetailAssistantBillLine;
import com.saitech.pos.model.HeldSale;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.SalePaymentUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Converts one retail provisional bill into the existing official sale flow.
 *
 * <p>The assistant snapshot is treated as an untrusted request. The current
 * local item master, current MRP, tenant, customer and payment decision are
 * revalidated before {@link SaleService} is called.</p>
 */
public class RetailAssistantBillConversionService {
    private final ItemDAO itemDAO;
    private final ItemVariantDAO variantDAO;
    private final CustomerDAO customerDAO;
    private final SaleService saleService;
    private final TaxCalculationService taxService;

    public RetailAssistantBillConversionService() {
        this(new ItemDAO(), new ItemVariantDAO(), new CustomerDAO(), new SaleService(), new TaxCalculationService());
    }

    RetailAssistantBillConversionService(ItemDAO itemDAO, ItemVariantDAO variantDAO,
                                         CustomerDAO customerDAO, SaleService saleService,
                                         TaxCalculationService taxService) {
        this.itemDAO = itemDAO;
        this.variantDAO = variantDAO;
        this.customerDAO = customerDAO;
        this.saleService = saleService;
        this.taxService = taxService;
    }

    /**
     * Prepares the assistant bill as a normal POS held bill. No invoice is
     * posted here; the owner must finish the existing POS checkout flow.
     */
    public HeldSale preparePosHeldSale(RetailAssistantBill bill) {
        if (FeatureFlags.isPharmacy()) throw new IllegalStateException("Retail assistant conversion is disabled for pharmacy deployments");
        List<String> errors = RetailAssistantBillValidator.validate(bill);
        if (!errors.isEmpty()) throw new IllegalArgumentException(String.join("; ", errors));

        Customer customer = resolveCustomer(bill, new RetailAssistantConversionDecision(
                RetailAssistantConversionDecision.AUTO_CUSTOMER_ID, List.of(), BigDecimal.ZERO, BigDecimal.ZERO, ""));
        List<SaleItem> items = new ArrayList<>();
        BigDecimal totalNet = BigDecimal.ZERO;
        boolean interstate = isInterstate(customer);
        for (RetailAssistantBillLine line : bill.getLines()) {
            int quantity = line.getQuantity().intValueExact();
            Item item = line.getItemId() > 0 ? itemDAO.getItemById((int) line.getItemId()) : null;
            ItemVariant variant = line.getVariantId() != null && line.getVariantId() > 0 ? variantDAO.getVariantById(line.getVariantId()) : null;
            if (item == null && !blank(line.getBarcode())) {
                ItemVariant byBarcode = variantDAO.getVariantByBarcode(line.getBarcode());
                if (byBarcode != null) { variant = byBarcode; item = itemDAO.getItemById(byBarcode.getItemId()); }
            }
            if (item == null && !blank(line.getBarcode())) item = itemDAO.findByBarcode(line.getBarcode());
            if (item == null) throw new IllegalArgumentException("Product is no longer active: " + line.getBarcode());
            validateBarcode(line, item, variant);
            BigDecimal currentTagMrp = positive(variant != null ? variant.getMrp() : item.getMrp());
            BigDecimal enteredPrice = positive(line.getEnteredSalePrice());
            BigDecimal discountPercent = positive(line.getDiscountPercent());
            BigDecimal gross = enteredPrice.multiply(BigDecimal.valueOf(quantity));
            BigDecimal discount = gross.multiply(discountPercent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            BigDecimal discountedGross = gross.subtract(discount).max(BigDecimal.ZERO);
            SaleItem saleItem = new SaleItem();
            saleItem.setItemId(item.getId()); saleItem.setVariantId(variant != null ? variant.getId() : null);
            saleItem.setBarcode(line.getBarcode());
            saleItem.setItemName(variant == null || blank(variant.getDisplayLabel()) ? item.getName() : item.getName() + " [" + variant.getDisplayLabel() + "]");
            saleItem.setVariantName(variant != null ? variant.getDisplayLabel() : null);
            saleItem.setHsnCode(item.getHsnCode()); saleItem.setQuantity(quantity); saleItem.setLooseQuantity(0);
            saleItem.setFreeQuantity(0); saleItem.setUnitRatio(BigDecimal.ONE); saleItem.setPackSize(BigDecimal.ONE);
            saleItem.setMrp(enteredPrice); saleItem.setTagMrp(currentTagMrp); saleItem.setDiscountPercent(discountPercent);
            saleItem.setDiscountAmount(discount); saleItem.setTaxPercent(positive(item.getTaxPercentage()));
            saleItem.setCessPercent(positive(item.getCessPercent()));
            saleItem.setGstSupplyCategory(item.getTaxType() != null ? item.getTaxType() : GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);
            saleItem.setPurchaseRate(positive(variant != null ? variant.getPurchaseRate() : item.getPurchaseRate()));
            saleItem.setAvailableQuantity(variant != null && variant.getCurrentStock() != null ? variant.getCurrentStock() : item.getCurrentStock());
            boolean taxable = GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE.equals(GstComplianceUtil.resolveSupplyCategory(saleItem.getGstSupplyCategory()));
            BigDecimal taxPercent = taxable ? saleItem.getTaxPercent() : BigDecimal.ZERO;
            BigDecimal cessPercent = taxable ? saleItem.getCessPercent() : BigDecimal.ZERO;
            TaxCalculationService.TaxBreakdown tax = taxService.calculate(discountedGross, taxPercent, interstate, true, cessPercent);
            saleItem.setItemPrice(tax.getTaxableValue()); saleItem.setTaxableValue(tax.getTaxableValue());
            saleItem.setCgstAmount(tax.getCgst()); saleItem.setSgstAmount(tax.getSgst()); saleItem.setIgstAmount(tax.getIgst());
            saleItem.setTaxAmount(tax.getTotalTax()); saleItem.setCessAmount(tax.getCessAmount()); saleItem.setNetAmount(tax.getNetAmount());
            items.add(saleItem); totalNet = totalNet.add(tax.getNetAmount());
        }
        HeldSale held = new HeldSale();
        held.setCustomerId(customer.getId()); held.setCustomerName(customer.getName()); held.setCustomerPhone(customer.getPhone());
        held.setPaymentMode("Cash"); held.setPayments(List.of()); held.setItems(items); held.setItemCount(items.size());
        BigDecimal basketDiscount = positive(bill.getBasketDiscountAmount());
        if (basketDiscount.compareTo(totalNet) > 0) {
            throw new IllegalArgumentException("Whole bill discount cannot exceed the bill total");
        }
        held.setTotalAmount(totalNet.subtract(basketDiscount).setScale(2, RoundingMode.HALF_UP));
        held.setNotes("RETAIL_ASSISTANT_REQUEST:" + bill.getRequestId()
                + "|BASKET_DISCOUNT:" + basketDiscount.setScale(2, RoundingMode.HALF_UP).toPlainString());
        return held;
    }

    public SaleInvoice convert(RetailAssistantBill bill, RetailAssistantConversionDecision decision) {
        if (FeatureFlags.isPharmacy()) {
            throw new IllegalStateException("Retail assistant conversion is disabled for pharmacy deployments");
        }
        List<String> errors = RetailAssistantBillValidator.validate(bill);
        if (!errors.isEmpty()) throw new IllegalArgumentException(String.join("; ", errors));
        if (decision == null) throw new IllegalArgumentException("Owner conversion decision is required");
        if (decision.customerId() < 0 && decision.customerId() != RetailAssistantConversionDecision.AUTO_CUSTOMER_ID) {
            throw new IllegalArgumentException("Customer identity is invalid");
        }

        Customer customer = resolveCustomer(bill, decision);
        if (customer.getId() == 0) {
            // The existing POS represents a walk-in sale with customer id 0.
            // Preserve the assistant's optional details on the official
            // invoice without creating a shared/global customer record.
        }

        boolean interstate = isInterstate(customer);
        List<SaleItem> items = new ArrayList<>();
        BigDecimal totalAmount = BigDecimal.ZERO;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalTaxable = BigDecimal.ZERO;
        BigDecimal totalCgst = BigDecimal.ZERO;
        BigDecimal totalSgst = BigDecimal.ZERO;
        BigDecimal totalIgst = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;

        for (RetailAssistantBillLine line : bill.getLines()) {
            if (line.getQuantity() == null || line.getQuantity().stripTrailingZeros().scale() > 0) {
                throw new IllegalArgumentException("Retail assistant quantities must be whole units");
            }
            int quantity = line.getQuantity().intValueExact();
            if (quantity <= 0) throw new IllegalArgumentException("Quantity must be greater than zero");

            Item item = line.getItemId() > 0 ? itemDAO.getItemById((int) line.getItemId()) : null;
            ItemVariant variant = line.getVariantId() != null && line.getVariantId() > 0
                    ? variantDAO.getVariantById(line.getVariantId()) : null;
            if (item == null && !blank(line.getBarcode())) {
                ItemVariant byBarcode = variantDAO.getVariantByBarcode(line.getBarcode());
                if (byBarcode != null) {
                    variant = byBarcode;
                    item = itemDAO.getItemById(byBarcode.getItemId());
                }
            }
            if (item == null && !blank(line.getBarcode())) item = itemDAO.findByBarcode(line.getBarcode());
            if (item == null) throw new IllegalArgumentException("Product is no longer active: " + line.getBarcode());
            if (variant != null && (variant.getItemId() == null || variant.getItemId() != item.getId())) {
                throw new SecurityException("Product variant does not belong to the resolved product");
            }
            validateBarcode(line, item, variant);

            BigDecimal currentTagMrp = positive(variant != null ? variant.getMrp() : item.getMrp());
            if (currentTagMrp.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Current product MRP is missing for " + item.getName());
            }
            BigDecimal enteredPrice = positive(line.getEnteredSalePrice());
            BigDecimal discountPercent = positive(line.getDiscountPercent());
            BigDecimal gross = enteredPrice.multiply(BigDecimal.valueOf(quantity));
            BigDecimal discount = gross.multiply(discountPercent)
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            BigDecimal discountedGross = gross.subtract(discount).max(BigDecimal.ZERO);

            SaleItem saleItem = new SaleItem();
            saleItem.setItemId(item.getId());
            saleItem.setVariantId(variant != null ? variant.getId() : null);
            saleItem.setBarcode(line.getBarcode());
            saleItem.setItemName(variant == null || blank(variant.getDisplayLabel())
                    ? item.getName() : item.getName() + " [" + variant.getDisplayLabel() + "]");
            saleItem.setVariantName(variant != null ? variant.getDisplayLabel() : null);
            saleItem.setHsnCode(item.getHsnCode());
            saleItem.setQuantity(quantity);
            saleItem.setLooseQuantity(0);
            saleItem.setFreeQuantity(0);
            saleItem.setUnitRatio(BigDecimal.ONE);
            saleItem.setPackSize(BigDecimal.ONE);
            saleItem.setMrp(enteredPrice);
            saleItem.setTagMrp(currentTagMrp);
            saleItem.setDiscountPercent(discountPercent);
            saleItem.setDiscountAmount(discount);
            saleItem.setTaxPercent(positive(item.getTaxPercentage()));
            saleItem.setCessPercent(positive(item.getCessPercent()));
            saleItem.setGstSupplyCategory(item.getTaxType() != null
                    ? item.getTaxType() : GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);
            saleItem.setPurchaseRate(positive(variant != null ? variant.getPurchaseRate() : item.getPurchaseRate()));
            saleItem.setAvailableQuantity(variant != null && variant.getCurrentStock() != null
                    ? variant.getCurrentStock() : item.getCurrentStock());
            saleItem.setInterstate(interstate);

            boolean taxable = GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE.equals(
                    GstComplianceUtil.resolveSupplyCategory(saleItem.getGstSupplyCategory()));
            BigDecimal taxPercent = taxable ? saleItem.getTaxPercent() : BigDecimal.ZERO;
            BigDecimal cessPercent = taxable ? saleItem.getCessPercent() : BigDecimal.ZERO;
            TaxCalculationService.TaxBreakdown tax = taxService.calculate(
                    discountedGross, taxPercent, interstate, true, cessPercent);
            saleItem.setItemPrice(tax.getTaxableValue());
            saleItem.setTaxableValue(tax.getTaxableValue());
            saleItem.setCgstAmount(tax.getCgst());
            saleItem.setSgstAmount(tax.getSgst());
            saleItem.setIgstAmount(tax.getIgst());
            saleItem.setTaxAmount(tax.getTotalTax());
            saleItem.setCessAmount(tax.getCessAmount());
            saleItem.setNetAmount(tax.getNetAmount());
            items.add(saleItem);

            totalAmount = totalAmount.add(gross);
            totalDiscount = totalDiscount.add(discount);
            totalTaxable = totalTaxable.add(tax.getTaxableValue());
            totalCgst = totalCgst.add(tax.getCgst());
            totalSgst = totalSgst.add(tax.getSgst());
            totalIgst = totalIgst.add(tax.getIgst());
            totalTax = totalTax.add(tax.getTotalTax());
            totalNet = totalNet.add(tax.getNetAmount());
        }

        List<SalePayment> payments = SalePaymentUtil.normalize(decision.payments());
        if (payments.isEmpty()) throw new IllegalArgumentException("Select a payment mode before conversion");
        if (SalePaymentUtil.total(payments).setScale(2, RoundingMode.HALF_UP)
                .compareTo(totalNet.setScale(2, RoundingMode.HALF_UP)) != 0) {
            throw new IllegalArgumentException("Payment total must equal the official bill total");
        }

        SaleInvoice invoice = new SaleInvoice();
        LocalDateTime now = LocalDateTime.now();
        invoice.setInvoiceDate(now);
        invoice.setAssistantRequestId(bill.getRequestId());
        invoice.setCustomerId(customer.getId());
        invoice.setCustomerName(customer.getName());
        invoice.setCustomerPhone(customer.getPhone());
        invoice.setCustomerAddress(customer.getAddress());
        invoice.setCustomerGstin(customer.getGstNo());
        invoice.setDocumentType("INV");
        invoice.setSupplyType(blank(customer.getGstNo()) ? "B2C" : "B2B");
        invoice.setPlaceOfSupplyStateCode(resolveCustomerState(customer));
        invoice.setBillingMode("NORMAL");
        invoice.setSalesChannel("RETAIL");
        invoice.setTotalAmount(totalAmount);
        invoice.setDiscountAmount(totalDiscount);
        invoice.setTaxableAmount(totalTaxable);
        invoice.setCgstAmount(totalCgst);
        invoice.setSgstAmount(totalSgst);
        invoice.setIgstAmount(totalIgst);
        invoice.setTaxAmount(totalTax);
        invoice.setNetAmount(totalNet.setScale(2, RoundingMode.HALF_UP));
        invoice.setRoundOff(invoice.getNetAmount().subtract(totalNet));
        invoice.setPayments(payments);
        invoice.setPaymentMode(SalePaymentUtil.summaryMode(payments, null));
        invoice.setPaymentStatus(SalePaymentUtil.determinePaymentStatus(payments, invoice.getNetAmount()));
        invoice.setPaidAmount(SalePaymentUtil.total(payments).subtract(
                SalePaymentUtil.amountForMode(payments, "Credit")).max(BigDecimal.ZERO));
        invoice.setBalanceAmount(SalePaymentUtil.amountForMode(payments, "Credit"));
        invoice.setCashReceived(positive(decision.cashReceived()));
        invoice.setChangeDue(positive(decision.changeDue()));
        invoice.setNotes("Converted from retail assistant provisional bill " + bill.getRequestId()
                + (blank(decision.notes()) ? "" : " | " + decision.notes().trim()));
        invoice.setCreatedBy(SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0);
        invoice.setCreatedByUsername(SessionManager.getCurrentUser() != null
                ? SessionManager.getCurrentUser().getUsername() : null);
        invoice.setItems(items);

        int invoiceId = saleService.processSale(invoice, false);
        if (invoiceId <= 0) throw new IllegalStateException("Official invoice could not be created");
        return invoice;
    }

    private Customer resolveCustomer(RetailAssistantBill bill, RetailAssistantConversionDecision decision) {
        if (decision.customerId() > 0) {
            Customer selected = customerDAO.getCustomerById(decision.customerId());
            if (selected == null) throw new IllegalArgumentException("Selected customer does not exist in this store");
            if (selected.getId() != decision.customerId()) {
                throw new SecurityException("Customer does not belong to the active tenant");
            }
            return selected;
        }

        if (decision.customerId() != RetailAssistantConversionDecision.AUTO_CUSTOMER_ID) {
            Customer walkIn = new Customer();
            walkIn.setId(0);
            walkIn.setName(blank(bill.getCustomerName()) ? "Walk-in Customer" : bill.getCustomerName().trim());
            walkIn.setPhone(blank(bill.getCustomerPhone()) ? "" : bill.getCustomerPhone().trim());
            walkIn.setCustomerType("RETAIL");
            return walkIn;
        }

        String phone = GstComplianceUtil.cleanPhoneNumber(bill.getCustomerPhone());
        if (!phone.isBlank()) {
            Customer existing = customerDAO.getCustomerByNormalizedPhone(phone);
            if (existing != null) return existing;

            String name = blank(bill.getCustomerName()) ? "Customer " + phone.substring(Math.max(0, phone.length() - 4))
                    : bill.getCustomerName().trim();
            Customer created = new Customer();
            created.setName(name);
            created.setPhone(phone);
            created.setCustomerType("RETAIL");
            if (!customerDAO.saveCustomer(created) || created.getId() <= 0) {
                throw new IllegalStateException("Customer could not be created for mobile " + phone);
            }
            return created;
        }

        Customer walkIn = new Customer();
        walkIn.setId(0);
        walkIn.setName(blank(bill.getCustomerName()) ? "Walk-in Customer" : bill.getCustomerName().trim());
        walkIn.setPhone("");
        walkIn.setCustomerType("RETAIL");
        return walkIn;
    }

    private void validateBarcode(RetailAssistantBillLine line, Item item, ItemVariant variant) {
        String supplied = normalized(line.getBarcode());
        String expected = normalized(variant != null && !blank(variant.getBarcode())
                ? variant.getBarcode() : item.getBarcode());
        if (supplied.isBlank() || expected.isBlank() || !supplied.equals(expected)) {
            throw new IllegalArgumentException("Barcode no longer matches the current product master: " + line.getBarcode());
        }
        BigDecimal currentMrp = positive(variant != null ? variant.getMrp() : item.getMrp());
        if (positive(line.getMrp()).compareTo(currentMrp) != 0) {
            throw new IllegalArgumentException("MRP changed since the provisional bill was created for " + item.getName());
        }
        if (positive(line.getEnteredSalePrice()).compareTo(currentMrp) > 0) {
            throw new IllegalArgumentException("Selling price cannot exceed current MRP for " + item.getName());
        }
    }

    private boolean isInterstate(Customer customer) {
        String company = GstComplianceUtil.normalizeStateCode(
                CompanySettingsState.state(CompanySettingsState.settings()));
        String customerState = resolveCustomerState(customer);
        return !company.isBlank() && !customerState.isBlank() && !company.equalsIgnoreCase(customerState);
    }

    private String resolveCustomerState(Customer customer) {
        String state = GstComplianceUtil.normalizeStateCode(customer.getStateCode());
        return state.isBlank() ? GstComplianceUtil.extractStateCodeFromGstin(customer.getGstNo()) : state;
    }

    private static BigDecimal positive(BigDecimal value) {
        return value == null || value.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : value;
    }

    private static String normalized(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /** Small indirection keeps the conversion service easy to unit-test without UI state. */
    private static final class CompanySettingsState {
        private static CompanySettings settings() {
            return com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        }

        private static String state(CompanySettings settings) {
            return settings == null ? "" : settings.getStateCode();
        }
    }
}
