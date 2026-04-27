package com.saitech.pos.e2e;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.testfx.api.FxAssert.verifyThat;
import static org.testfx.matcher.base.NodeMatchers.isVisible;

public class UserManualCoverageE2ETest extends BaseE2ETest {

    @Test
    void testTrainingModeSandboxFlowFromManual() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());
        String vendorName = "Manual Train Vendor " + suffix;
        String itemName = "Manual Train Item " + suffix;
        String customerName = "Manual Train Customer " + suffix;
        String customerPhone = uniquePhone(suffix);
        String barcode = "TRN" + suffix;
        String purchaseInvoiceNo = "MAN-TRN-" + suffix;

        loginAsTestUser();
        createVendor(vendorName, suffix);
        createItem(itemName, barcode);
        createPurchase(purchaseInvoiceNo, barcode, 10, "Paid", null);
        createCustomer(customerName, customerPhone);

        toggleTrainingMode(true);
        waitForNode("#trainingModeBadge", 10000);
        waitForText("#environmentLabel", "Environment: Training Sandbox", 10000);

        openPosCreateInvoice();
        selectCustomerInPos(customerName);
        addItemToPos(barcode, 1, "Rs. 250.00");
        scrollToAndClickOn("#posSaveBtn");
        dismissAlertIfPresent("OK", 10000);

        String trainingInvoiceNo = latestSalesInvoiceNo(E2E_TRAINING_TENANT_ID);
        assertNotNull(trainingInvoiceNo);
        assertTrue(trainingInvoiceNo.startsWith("TRN-"));
        assertEquals(1, querySingleInt("SELECT COUNT(*) FROM sales_invoice WHERE tenant_id = ?", E2E_TRAINING_TENANT_ID));
        assertEquals(0, querySingleInt("SELECT COUNT(*) FROM sales_invoice WHERE tenant_id = ?", E2E_TENANT_ID));

        toggleTrainingMode(false);
        waitForText("#environmentLabel", "Environment: Production", 10000);
        assertEquals(0, querySingleInt("SELECT COUNT(*) FROM sales_invoice WHERE tenant_id = ?", E2E_TENANT_ID));
    }

    @Test
    void testPosManualFlowsForHoldSplitCreditCollectionsAndCreditNoteRedemption() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());
        String vendorName = "Manual POS Vendor " + suffix;
        String itemName = "Manual POS Item " + suffix;
        String barcode = "POS" + suffix;
        String purchaseInvoiceNo = "MAN-POS-" + suffix;
        String customerName = "Manual Customer " + suffix;
        String customerPhone = uniquePhone(suffix);

        loginAsTestUser();
        createVendor(vendorName, suffix);
        createItem(itemName, barcode);
        createPurchase(purchaseInvoiceNo, barcode, 10, "Paid", null);
        createCustomer(customerName, customerPhone);

        openPosCreateInvoice();
        selectCustomerInPos(customerName);
        addItemToPos(barcode, 1, "Rs. 250.00");

        scrollToAndClickOn("#posHoldBillBtn");
        dismissAlertIfPresent("OK", 10000);
        waitForText("#posItemCountLabel", "0", 10000);

        scrollToAndClickOn("#posResumeBillBtn");
        waitForNode("#heldBillsTable", 10000);
        waitForTableRowCount("#heldBillsTable", 1, 10000);
        fireButton("#resumeHeldBillConfirmBtn");
        dismissAlertIfPresent("OK", 10000);
        waitForText("#posItemCountLabel", "1", 10000);

        configureSplitTender("200.00", "50.00", "", "");
        waitForTextContains("#posPaymentSummaryLabel", "Cash", 10000);
        waitForTextContains("#posPaymentSummaryLabel", "Card", 10000);

        scrollToAndClickOn("#posSaveBtn");
        dismissAlertIfPresent("OK", 10000);

        String splitInvoiceNo = latestSalesInvoiceNo(E2E_TENANT_ID);
        assertNotNull(splitInvoiceNo);
        assertEquals(2, querySingleInt(
                "SELECT COUNT(*) FROM sales_invoice_payment WHERE sales_invoice_id = (" +
                        "SELECT id FROM sales_invoice WHERE invoice_no = ? AND tenant_id = ?) AND tenant_id = ?",
                splitInvoiceNo, E2E_TENANT_ID, E2E_TENANT_ID));

        selectCustomerInPos(customerName);
        scrollToAndClickOn("#creditBtn");
        addItemToPos(barcode, 1, "Rs. 250.00");
        scrollToAndClickOn("#posSaveBtn");
        dismissAlertIfPresent("OK", 10000);

        String creditInvoiceNo = latestSalesInvoiceNo(E2E_TENANT_ID);
        assertNotNull(creditInvoiceNo);
        assertEquals(0, querySingleBigDecimal(
                "SELECT balance_amount FROM sales_invoice WHERE invoice_no = ? AND tenant_id = ?",
                creditInvoiceNo, E2E_TENANT_ID).compareTo(new BigDecimal("250.00")));

        openCustomerMaster();
        clearAndWrite("#searchField", customerName);
        waitFor(1000);
        waitForTableRowCount("#customerTable", 1, 10000);
        selectTableRow("#customerTable", 0);
        fireButton("#receiveCustomerPaymentBtn");
        waitForNode("#customerPaymentSaveBtn", 10000);
        selectFirstComboBoxItem("#customerComboBox");
        waitForTextContains("#balanceLabel", "250.00", 10000);
        selectFirstComboBoxItem("#invoiceComboBox");
        waitForText("#amountField", "250.00", 10000);
        clearAndWrite("#amountField", "250.00");
        selectComboBoxStringValue("#modeComboBox", "Cash");
        waitForNodeEnabled("#customerPaymentSaveBtn", 10000);
        fireButton("#customerPaymentSaveBtn");
        waitForCondition(() -> {
            try {
                return querySingleInt(
                        "SELECT COUNT(*) FROM customer_payment WHERE customer_id = (" +
                                "SELECT customer_id FROM sales_invoice WHERE invoice_no = ? AND tenant_id = ?) AND tenant_id = ?",
                        creditInvoiceNo, E2E_TENANT_ID, E2E_TENANT_ID) == 1;
            } catch (Exception e) {
                return false;
            }
        }, 15000, "customer payment to be saved");
        dismissAlertIfPresent("OK", 10000);
        waitForSecondaryWindowsToClose(5000);
        waitFor(1000);

        assertEquals(1, querySingleInt(
                "SELECT COUNT(*) FROM customer_payment WHERE customer_id = (" +
                        "SELECT customer_id FROM sales_invoice WHERE invoice_no = ? AND tenant_id = ?) AND tenant_id = ?",
                creditInvoiceNo, E2E_TENANT_ID, E2E_TENANT_ID));
        assertEquals(0, querySingleBigDecimal(
                "SELECT COALESCE(balance_amount, 0) FROM sales_invoice WHERE invoice_no = ? AND tenant_id = ?",
                creditInvoiceNo, E2E_TENANT_ID).compareTo(BigDecimal.ZERO));
        assertEquals(0, querySingleBigDecimal(
                "SELECT COALESCE(credit_balance, 0) FROM customer WHERE name = ? AND tenant_id = ?",
                customerName, E2E_TENANT_ID).compareTo(BigDecimal.ZERO));

        selectTab("#posTabPane", "📜 Invoice History");
        waitForNode("#invoiceTable", 10000);
        clearAndWrite("#searchField", splitInvoiceNo);
        waitFor(1000);
        waitForTableRowCount("#invoiceTable", 1, 10000);
        selectTableRow("#invoiceTable", 0);
        fireButton("#invoiceHistoryProcessReturnBtn");
        waitForNode("#originalItemsTable", 10000);
        waitForTableRowCount("#originalItemsTable", 1, 10000);
        selectTableRow("#originalItemsTable", 0);
        fireButton("#addReturnItemBtn");
        clearAndWrite("#reasonField", "Customer returned sealed strip");
        fireButton("#processReturnBtn");
        dismissAlertIfPresent("OK", 10000);
        dismissAlertIfPresent("Close", 10000);
        waitForSecondaryWindowsToClose(5000);

        String creditNoteNo = latestSalesReturnNo(E2E_TENANT_ID);
        assertNotNull(creditNoteNo);
        assertEquals("Available", querySingleString(
                "SELECT credit_status FROM sales_return WHERE return_no = ? AND tenant_id = ?",
                creditNoteNo, E2E_TENANT_ID));

        selectTab("#posTabPane", "📝 Create Invoice");
        selectCustomerInPos(customerName);
        int invoiceCountBeforeRedemption = querySingleInt(
                "SELECT COUNT(*) FROM sales_invoice WHERE tenant_id = ?",
                E2E_TENANT_ID);
        addItemToPos(barcode, 2, "Rs. 500.00");
        clearAndWrite("#creditNoteField", creditNoteNo);
        fireButton("#applyCreditNoteBtn");
        dismissAlertIfPresent("OK", 10000);
        waitForText("#customerNameLabel", customerName, 10000);
        waitForNodeEnabled("#posSaveBtn", 10000);
        fireButton("#posSaveBtn");
        waitForCondition(() -> {
            try {
                return querySingleInt(
                        "SELECT COUNT(*) FROM sales_invoice WHERE tenant_id = ?",
                        E2E_TENANT_ID) > invoiceCountBeforeRedemption;
            } catch (Exception e) {
                return false;
            }
        },
                15000,
                "credit-note redemption invoice to be saved");
        dismissAlertIfPresent("OK", 10000);

        assertEquals("Redeemed", querySingleString(
                "SELECT credit_status FROM sales_return WHERE return_no = ? AND tenant_id = ?",
                creditNoteNo, E2E_TENANT_ID));
    }

    @Test
    void testPartialCreditNoteRedemptionReissuesBalance() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());
        String vendorName = "Manual Partial Credit Vendor " + suffix;
        String itemName = "Manual Credit Source " + suffix;
        String customerName = "Manual Partial Credit Customer " + suffix;
        String customerPhone = uniquePhone(suffix);
        String barcode = "CRS" + suffix;

        loginAsTestUser();
        createVendor(vendorName, suffix);
        createItem(itemName, barcode, "50.00");
        createPurchase("MAN-PCR-" + suffix, barcode, 10, "Paid", null, "30.00", "50.00");
        createCustomer(customerName, customerPhone);

        openPosCreateInvoice();
        selectCustomerInPos(customerName);
        addItemToPos(barcode, 2, "Rs. 100.00");
        scrollToAndClickOn("#posSaveBtn");
        dismissAlertIfPresent("OK", 10000);

        String sourceInvoiceNo = latestSalesInvoiceNo(E2E_TENANT_ID);
        assertNotNull(sourceInvoiceNo);

        selectTab("#posTabPane", "📜 Invoice History");
        waitForNode("#invoiceTable", 10000);
        clearAndWrite("#searchField", sourceInvoiceNo);
        waitFor(1000);
        waitForTableRowCount("#invoiceTable", 1, 10000);
        selectTableRow("#invoiceTable", 0);
        fireButton("#invoiceHistoryProcessReturnBtn");
        waitForNode("#originalItemsTable", 10000);
        waitForTableRowCount("#originalItemsTable", 1, 10000);
        selectTableRow("#originalItemsTable", 0);
        fireButton("#addReturnItemBtn");
        fireButton("#addReturnItemBtn");
        clearAndWrite("#reasonField", "Issued full credit note for partial redemption scenario");
        fireButton("#processReturnBtn");
        dismissAlertIfPresent("OK", 10000);
        dismissAlertIfPresent("Close", 10000);
        waitForSecondaryWindowsToClose(5000);

        String originalCreditNoteNo = latestSalesReturnNo(E2E_TENANT_ID);
        assertNotNull(originalCreditNoteNo);
        assertEquals(0, querySingleBigDecimal(
                "SELECT redeemable_amount FROM sales_return WHERE return_no = ? AND tenant_id = ?",
                originalCreditNoteNo, E2E_TENANT_ID).compareTo(new BigDecimal("100.00")));

        openPosCreateInvoice();
        waitForAmountText("#netTotalLabel", "Rs. 0.00", 10000);
        selectCustomerInPos(customerName);
        addItemToPos(barcode, 1, "Rs. 50.00");
        clearAndWrite("#creditNoteField", originalCreditNoteNo);
        fireButton("#applyCreditNoteBtn");
        dismissAlertIfPresent("OK", 10000);
        waitForAmountText("#netTotalLabel", "Rs. 0.00", 10000);
        scrollToAndClickOn("#posSaveBtn");
        dismissAlertIfPresent("OK", 10000);

        String redemptionInvoiceNo = latestSalesInvoiceNo(E2E_TENANT_ID);
        assertNotNull(redemptionInvoiceNo);
        String carryForwardCreditNoteNo = querySingleString(
                "SELECT reissued_credit_note_no FROM sales_invoice WHERE invoice_no = ? AND tenant_id = ?",
                redemptionInvoiceNo, E2E_TENANT_ID);
        assertNotNull(carryForwardCreditNoteNo);
        assertTrue(carryForwardCreditNoteNo.startsWith("S-CN-") || carryForwardCreditNoteNo.startsWith("TRN-S-CN-"));

        assertEquals("Redeemed", querySingleString(
                "SELECT credit_status FROM sales_return WHERE return_no = ? AND tenant_id = ?",
                originalCreditNoteNo, E2E_TENANT_ID));
        assertEquals(0, querySingleBigDecimal(
                "SELECT redeemable_amount FROM sales_return WHERE return_no = ? AND tenant_id = ?",
                originalCreditNoteNo, E2E_TENANT_ID).compareTo(BigDecimal.ZERO));

        assertEquals("Available", querySingleString(
                "SELECT credit_status FROM sales_return WHERE return_no = ? AND tenant_id = ?",
                carryForwardCreditNoteNo, E2E_TENANT_ID));
        assertEquals(0, querySingleBigDecimal(
                "SELECT redeemable_amount FROM sales_return WHERE return_no = ? AND tenant_id = ?",
                carryForwardCreditNoteNo, E2E_TENANT_ID).compareTo(new BigDecimal("50.00")));
    }

    @Test
    void testProcurementAdjustmentsAndReportsFromManual() throws Exception {
        String suffix = String.valueOf(System.currentTimeMillis());
        String vendorName = "Manual Procurement Vendor " + suffix;
        String itemName = "Manual Procurement Item " + suffix;
        String customerName = "Manual Procurement Customer " + suffix;
        String customerPhone = uniquePhone(suffix);
        String barcode = "PRC" + suffix;
        String purchaseInvoiceNo = "MAN-PRC-" + suffix;

        loginAsTestUser();
        createVendor(vendorName, suffix);
        createItem(itemName, barcode);
        createPurchase(purchaseInvoiceNo, barcode, 10, "Partial", "500.00");
        createCustomer(customerName, customerPhone);

        openVendorPaymentAndRecord("200.00");
        assertEquals(0, querySingleBigDecimal(
                "SELECT outstanding_balance FROM vendor WHERE name = ? AND tenant_id = ?",
                vendorName, E2E_TENANT_ID).compareTo(new BigDecimal("980.00")));

        openPurchaseReturnAndSave(purchaseInvoiceNo, 1, "Damaged shipment received from vendor");
        assertEquals(1, querySingleInt(
                "SELECT COUNT(*) FROM purchase_return WHERE purchase_id = (" +
                        "SELECT id FROM purchase_invoice WHERE invoice_no = ? AND tenant_id = ?) " +
                        "AND document_type = 'Purchase Return' AND tenant_id = ?",
                purchaseInvoiceNo, E2E_TENANT_ID, E2E_TENANT_ID));

        openDebitNoteAndSave(purchaseInvoiceNo, 1, "Price discrepancy against original agreed rate");
        assertEquals(1, querySingleInt(
                "SELECT COUNT(*) FROM purchase_return WHERE purchase_id = (" +
                        "SELECT id FROM purchase_invoice WHERE invoice_no = ? AND tenant_id = ?) " +
                        "AND document_type = 'Debit Note' AND tenant_id = ?",
                purchaseInvoiceNo, E2E_TENANT_ID, E2E_TENANT_ID));

        openPurchaseReturnRegister();

        openPosCreateInvoice();
        selectCustomerInPos(customerName);
        addItemToPos(barcode, 1, "Rs. 250.00");
        scrollToAndClickOn("#posSaveBtn");
        dismissAlertIfPresent("OK", 10000);

        openAllReportsAndGenerate();

        clickOn("Clinical Analytics");
        waitForNode("#doctorTable", 10000);
        verifyThat("#doctorTable", isVisible());

        clickOn("Stock Forecasting");
        waitForNode("#intelligenceTable", 10000);
        verifyThat("#intelligenceTable", isVisible());
    }

}
