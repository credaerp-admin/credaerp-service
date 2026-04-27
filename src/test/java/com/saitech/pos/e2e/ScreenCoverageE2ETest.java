package com.saitech.pos.e2e;

import org.junit.jupiter.api.Test;

import static org.testfx.api.FxAssert.verifyThat;
import static org.testfx.matcher.base.NodeMatchers.isVisible;

public class ScreenCoverageE2ETest extends BaseE2ETest {

    @Test
    void testMainNavigationAndOperationalScreensOpen() {
        loginAsTestUser();

        waitForNode("#inventoryCard", 10000);
        verifyThat("#inventoryCard", isVisible());

        openPosCreateInvoiceScreen();
        verifyThat("#posBillTable", isVisible());
        selectTab("#posTabPane", "📜 Invoice History");
        verifyThat("#invoiceTable", isVisible());
        selectTab("#posTabPane", "🔄 Return Invoice");
        verifyThat("#originalItemsTable", isVisible());
        selectTab("#posTabPane", "🛠️ Modify / Cancel Return");
        verifyThat("#returnTable", isVisible());
        selectTab("#posTabPane", "👥 Customer Master");
        verifyThat("#customerTable", isVisible());

        openInventoryListScreen();
        verifyThat("#itemTable", isVisible());
        selectTab("#inventoryTabPane", "⚙️ Setup");
        fireButton("#taxSetupBtn");
        waitForNode("#masterTable", 10000);
        closeWindowContaining("#masterTable");
        fireButton("#categorySetupBtn");
        waitForNode("#masterTable", 10000);
        closeWindowContaining("#masterTable");
        selectTab("#inventoryTabPane", "📈 Stock");
        fireButton("#openingStockImportBtn");
        waitForNode("#itemSearchField", 10000);
        closeWindowContaining("#itemSearchField");
        fireButton("#stockAdjustmentBtn");
        waitForNode("#stockTable", 10000);
        closeWindowContaining("#stockTable");
        fireButton("#expiryRegisterBtn");
        waitForNode("#expiryRegisterTable", 10000);
        closeWindowContaining("#expiryRegisterTable");
        fireButton("#shortageBtn");
        waitForNode("#shortageTable", 10000);
        closeWindowContaining("#shortageTable");

        openPurchaseTab("🛒 Procurement Entry");
        verifyThat("#purchaseTable", isVisible());
        selectTab("#procurementTabPane", "📋 Orders & Returns");
        fireButton("#purchaseReturnBtn");
        waitForNode("#itemsTable", 10000);
        closeWindowContaining("#itemsTable");
        fireButton("#debitNoteBtn");
        waitForNode("#debitNoteNoLabel", 10000);
        closeWindowContaining("#debitNoteNoLabel");
        fireButton("#procurementOrderBtn");
        waitForNode("#shortageTable", 10000);
        closeWindowContaining("#shortageTable");
        selectTab("#procurementTabPane", "📊 Registers");
        fireButton("#procurementInvoiceRegisterBtn");
        waitForNode("#startDate", 10000);
        closeWindowContaining("#startDate");
        fireButton("#procurementReturnRegisterBtn");
        waitForNode("#returnTable", 10000);
        closeWindowContaining("#returnTable");
        fireButton("#procurementOrderRegisterBtn");
        waitForNode("#orderTable", 10000);
        closeWindowContaining("#orderTable");
        selectTab("#procurementTabPane", "🏭 Vendors");
        fireButton("#vendorMasterBtn");
        waitForNode("#vendorTable", 10000);
        closeWindowContaining("#vendorTable");
        fireButton("#vendorPaymentBtn");
        waitForNode("#invoiceComboBox", 10000);
        closeWindowContaining("#invoiceComboBox");

        openReportsScreen();
        clickOn("#generateReportBtn");
        waitForNode("#reportsTable", 10000);
        verifyThat("#reportsTable", isVisible());

        fireButton("#clinicalNavBtn");
        waitForNode("#doctorTable", 10000);
        verifyThat("#doctorTable", isVisible());

        fireButton("#intelligenceNavBtn");
        waitForNode("#intelligenceTable", 10000);
        verifyThat("#intelligenceTable", isVisible());

        scrollToAndClickOn("#mastersNavBtn");
        waitForNode("#companySetupCard", 10000);
        clickOn("👤 User Management");
        waitForNode("#userTable", 10000);
        closeWindowContaining("#userTable");
        clickOn("🏥 Pharmacy Profile");
        waitForNode("#pharmacyNameField", 10000);
        closeWindowContaining("#pharmacyNameField");
        clickOn("💾 Backup & Restore");
        waitForNode("#backupPathField", 10000);
        closeWindowContaining("#backupPathField");
        clickOn("🖨️ Printer Settings");
        waitForNode("#printerCombo", 10000);
        closeWindowContaining("#printerCombo");
        clickOn("🎁 Loyalty Program");
        waitForNode("#pointsPer100Field", 10000);
        closeWindowContaining("#pointsPer100Field");
        clickOn("📋 Audit Logs");
        waitForNode("#logsTable", 10000);
        closeWindowContaining("#logsTable");
    }
}
