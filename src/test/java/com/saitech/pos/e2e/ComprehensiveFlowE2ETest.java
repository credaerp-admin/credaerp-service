package com.saitech.pos.e2e;

import com.saitech.pos.util.DatabaseUtil;
import javafx.scene.input.KeyCode;
import javafx.scene.control.TextInputControl;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.testfx.api.FxAssert.verifyThat;
import static org.testfx.matcher.base.NodeMatchers.isVisible;

public class ComprehensiveFlowE2ETest extends BaseE2ETest {

    @Test
    void testFullBusinessLifecycle() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());
        String vendorName = "E2E Vendor " + suffix;
        String itemName = "E2E Vitamin C " + suffix;
        String customerName = "E2E Customer " + suffix;
        String customerPhone = buildPhone(suffix);
        String barcode = "E2EBC" + suffix;
        String purchaseInvoiceNo = "PUR-E2E-" + suffix;

        loginAsTestUser();

        scrollToAndClickOn("#purchaseNavBtn");
        selectTab("#procurementTabPane", "🏭 Vendors");
        clickOn("🏢 Vendor Master");
        waitForNode("#newVendorBtn", 10000);
        clickOn("#newVendorBtn");
        waitForNode("#nameField", 10000);
        clearAndWrite("#nameField", vendorName);
        clearAndWrite("#contactPersonField", "Accounts Desk");
        clearAndWrite("#phoneField", "9876543210");
        clearAndWrite("#emailField", "billing@" + suffix + ".example");
        clearAndWrite("#gstNoField", "23BBBBB1111B1Z5");
        clearAndWrite("#addressArea", "Industrial Area, Indore");
        clickOn("#saveBtn");
        waitFor(1200);
        waitForNode("#vendorTable", 10000);
        clearAndWrite("#searchField", vendorName);
        waitFor(800);
        waitForNode(vendorName, 10000);
        clickOn("✖ CLOSE");

        scrollToAndClickOn("#inventoryNavBtn");
        waitForNode("#addMedicineBtn", 10000);
        clickOn("#addMedicineBtn");
        waitForNode("#nameField", 10000);
        clearAndWrite("#nameField", itemName);
        clearAndWrite("#hsnCodeField", "3004");
        clearAndWrite("#barcodeField", barcode);
        clearAndWrite("#genericNameField", "ASCORBIC ACID");
        clearAndWrite("#manufacturerField", "E2E LABS");
        clearAndWrite("#brandField", "E2E LIFE");
        clearAndWrite("#mrpField", "250.00");
        clearAndWrite("#sellingRateField", "250.00");
        clearAndWrite("#reorderLevelField", "10");
        waitFor(1500);
        clickOn("#categoryComboBox");
        type(KeyCode.DOWN);
        type(KeyCode.ENTER);
        clickOn("#taxComboBox");
        type(KeyCode.DOWN);
        type(KeyCode.ENTER);
        clickOn("#saveButton");
        waitFor(2000);
        waitForNode("#itemTable", 10000);
        clearAndWrite("#searchField", itemName);
        waitFor(1000);
        waitForNode(itemName, 10000);

        createCustomer(customerName, customerPhone);

        scrollToAndClickOn("#purchaseNavBtn");
        waitForNode("#vendorComboBox", 10000);
        selectFirstComboBoxItem("#vendorComboBox");
        clearAndWrite("#invoiceNoField", purchaseInvoiceNo);
        clearAndWrite("#itemSearchField", barcode);
        type(KeyCode.ENTER);
        waitFor(1500);
        clearAndWrite("#batchField", "BT-" + suffix);
        setDatePicker("#expiryDatePicker", LocalDate.now().plusYears(2));
        clearAndWrite("#qtyField", "100");
        clearAndWrite("#mrpField", "250.00");
        clearAndWrite("#vendorMrpDiscountField", "40");
        BigDecimal totalPurchaseTax = new BigDecimal(readTextInput("#cgstPercentField"))
                .add(new BigDecimal(readTextInput("#sgstPercentField")));
        BigDecimal expectedPurchaseRate = new BigDecimal("250.00")
                .divide(BigDecimal.ONE.add(totalPurchaseTax.divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP)),
                        4, RoundingMode.HALF_UP)
                .multiply(new BigDecimal("0.60"))
                .setScale(2, RoundingMode.HALF_UP);
        waitForText("#rateField", expectedPurchaseRate.toPlainString(), 5000);
        clickOn("#addPurchaseItemBtn");
        waitFor(1000);
        selectComboBoxStringValue("#paymentStatusComboBox", "Partial");
        waitForNode("#partialPaymentHBox", 5000);
        clearAndWrite("#paidAmountField", "5000");
        scrollToAndClickOn("#savePurchaseBtn");
        dismissAlertIfPresent("OK", 10000);
        waitForTextContains("#netTotalLabel", "Rs. 0", 10000);
        waitForSecondaryWindowsToClose(3000);

        BigDecimal savedPurchaseRate = purchaseLineRate(purchaseInvoiceNo);
        assertEquals(expectedPurchaseRate, savedPurchaseRate);

        selectTab("#procurementTabPane", "🏭 Vendors");
        scrollToAndClickOn("💸 Vendor Payment");
        waitForNode("#invoiceComboBox", 10000);
        selectFirstComboBoxItem("#vendorComboBox");
        waitFor(1200);
        selectFirstComboBoxItem("#invoiceComboBox");
        clearAndWrite("#amountField", "1000");
        fireButton("#confirmPaymentBtn");
        dismissAlertIfPresent("OK");
        closeSecondaryWindows();

        scrollToAndClickOn("#posNavBtn");
        waitForNode("#posTabPane", 10000);
        selectTab("#posTabPane", "📝 Create Invoice");
        waitForNode("#posBillTable", 10000);
        selectCustomerInPos(customerName);
        typeAndSubmitTextField("#posSearchField", barcode);
        waitForText("#posItemCountLabel", "1", 10000);
        typeAndSubmitTextField("#posSearchField", barcode);
        waitForAmountText("#netTotalLabel", "Rs. 500.00", 10000);
        waitForText("#posItemCountLabel", "1", 5000);
        verifyThat("#posBillTable", isVisible());
        scrollToAndClickOn("#posSaveBtn");
        dismissAlertIfPresent("OK");
        waitFor(1500);

        String saleInvoiceNo = latestSalesInvoiceNo();
        assertNotNull(saleInvoiceNo);

        selectTab("#posTabPane", "📜 Invoice History");
        waitForNode("#invoiceTable", 10000);
        waitForNode(saleInvoiceNo, 10000);

        selectTab("#posTabPane", "🔄 Return Invoice");
        waitForNode("#invoiceSearchField", 10000);
        submitTextField("#invoiceSearchField", saleInvoiceNo);
        waitForNode("#originalItemsTable", 10000);
        waitForTableRowCount("#originalItemsTable", 1, 10000);
        waitForNode("#addReturnItemBtn", 10000);
        clickOn("#addReturnItemBtn");
        clearAndWrite("#reasonField", "Damaged strip");
        clickOn("#processReturnBtn");
        dismissAlertIfPresent("OK");
        dismissAlertIfPresent("Close");
        waitFor(1200);

        String returnNo = latestSalesReturnNo();
        assertNotNull(returnNo);

        selectTab("#posTabPane", "🛠️ Modify / Cancel Return");
        waitForNode("#returnTable", 10000);
        waitForTableRowCount("#returnTable", 1, 10000);

        scrollToAndClickOn("#reportsNavBtn");
        waitForNode("#btnSales", 10000);
        clickOn("#btnSales");
        clickOn("#generateReportBtn");
        waitForNode("#reportsTable", 10000);
        waitForNode(saleInvoiceNo, 10000);

        BigDecimal purchaseInvoiceNet = purchaseInvoiceNetAmount(purchaseInvoiceNo);
        BigDecimal vendorBalance = vendorOutstanding(vendorName);
        assertEquals(purchaseInvoiceNet.subtract(new BigDecimal("6000.00")).setScale(2), vendorBalance.setScale(2));
    }

    private String latestSalesInvoiceNo() throws Exception {
        return querySingleString(
                "SELECT invoice_no FROM sales_invoice WHERE tenant_id = ? ORDER BY id DESC LIMIT 1");
    }

    private void createCustomer(String customerName, String phone) {
        openCustomerMaster();
        waitForNode("#newCustomerBtn", 10000);
        clickOn("#newCustomerBtn");
        waitForNode("#nameField", 10000);
        clearAndWrite("#nameField", customerName);
        clearAndWrite("#phoneField", phone);
        clearAndWrite("#emailField", "patient." + phone + "@example.com");
        clearAndWrite("#doctorNameField", "Dr. Sen");
        clearAndWrite("#addressField", "Palasia, Indore");
        clearAndWrite("#pincodeField", "452001");
        fireButton("#customerFormSaveBtn");
        waitForSecondaryWindowsToClose(5000);
        waitForNode("#customerTable", 10000);
        clearAndWrite("#searchField", customerName);
        waitFor(800);
        waitForNode(customerName, 10000);
    }

    private void openCustomerMaster() {
        scrollToAndClickOn("#posNavBtn");
        waitForNode("#posTabPane", 10000);
        selectTab("#posTabPane", "👥 Customer Master");
        waitForNode("#customerTable", 10000);
    }

    private void selectCustomerInPos(String customerName) {
        scrollToAndClickOn("#posSelectCustomerBtn");
        waitForNode("#customerTable", 10000);
        clearAndWrite("#searchField", customerName);
        waitFor(800);
        waitForTableRowCount("#customerTable", 1, 10000);
        selectTableRow("#customerTable", 0);
        fireButton("#customerSelectContinueBtn");
        waitForSecondaryWindowsToClose(5000);
        waitForTextContains("#customerNameLabel", customerName, 10000);
    }

    private String buildPhone(String seed) {
        String digits = seed.length() > 10 ? seed.substring(seed.length() - 10) : seed;
        return ("9" + digits).substring(0, 10);
    }

    private String readTextInput(String query) {
        AtomicReference<String> value = new AtomicReference<>();
        interact(() -> value.set(lookup(query).queryAs(TextInputControl.class).getText()));
        return value.get();
    }

    private String latestSalesReturnNo() throws Exception {
        return querySingleString(
                "SELECT return_no FROM sales_return WHERE tenant_id = ? ORDER BY id DESC LIMIT 1");
    }

    private BigDecimal vendorOutstanding(String vendorName) throws Exception {
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT outstanding_balance FROM vendor WHERE name = ? AND tenant_id = ?")) {
            ps.setString(1, vendorName);
            ps.setInt(2, E2E_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getBigDecimal(1);
                }
            }
        }
        return BigDecimal.ZERO;
    }

    private BigDecimal purchaseLineRate(String invoiceNo) throws Exception {
        return querySingleBigDecimal(
                "SELECT pi.purchase_rate " +
                        "FROM purchase_item pi " +
                        "JOIN purchase_invoice p ON p.id = pi.purchase_id " +
                        "WHERE p.invoice_no = ? AND p.tenant_id = ? " +
                        "ORDER BY pi.id DESC LIMIT 1",
                invoiceNo, E2E_TENANT_ID);
    }

    private BigDecimal purchaseInvoiceNetAmount(String invoiceNo) throws Exception {
        return querySingleBigDecimal(
                "SELECT net_amount FROM purchase_invoice WHERE invoice_no = ? AND tenant_id = ? ORDER BY id DESC LIMIT 1",
                invoiceNo, E2E_TENANT_ID);
    }

    private String querySingleString(String sql) throws Exception {
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, E2E_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }
}
