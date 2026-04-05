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

        scrollToAndClickOn("#posNavBtn");
        waitForNode("#posTabPane", 10000);
        selectTab("#posTabPane", "📝 Create Invoice");
        waitForNode("#posBillTable", 10000);
        verifyThat("#posBillTable", isVisible());
        selectTab("#posTabPane", "📜 Invoice History");
        verifyThat("#invoiceTable", isVisible());
        selectTab("#posTabPane", "🔄 Return Invoice");
        verifyThat("#originalItemsTable", isVisible());
        selectTab("#posTabPane", "🛠️ Modify / Cancel Return");
        verifyThat("#returnTable", isVisible());
        selectTab("#posTabPane", "👥 Customer Master");
        verifyThat("#customerTable", isVisible());

        scrollToAndClickOn("#inventoryNavBtn");
        waitForNode("#inventoryTabPane", 10000);
        selectTab("#inventoryTabPane", "📦 Inventory List");
        verifyThat("#itemTable", isVisible());
        selectTab("#inventoryTabPane", "⚙️ Setup");
        clickOn("📊 Tax Setup");
        waitForNode("#masterTable", 10000);
        closeWindowContaining("#masterTable");
        clickOn("📁 Category Setup");
        waitForNode("#masterTable", 10000);
        closeWindowContaining("#masterTable");
        selectTab("#inventoryTabPane", "📈 Stock");
        clickOn("📥 Opening Stock / Import");
        waitForNode("#itemSearchField", 10000);
        closeWindowContaining("#itemSearchField");
        clickOn("⚖️ Stock Adjustment");
        waitForNode("#stockTable", 10000);
        closeWindowContaining("#stockTable");
        clickOn("📊 Expiry Register");
        waitForNode("#expiryRegisterTable", 10000);
        closeWindowContaining("#expiryRegisterTable");
        clickOn("🗃️ Shortage");
        waitForNode("#shortageTable", 10000);
        closeWindowContaining("#shortageTable");

        scrollToAndClickOn("#purchaseNavBtn");
        waitForNode("#procurementTabPane", 10000);
        selectTab("#procurementTabPane", "🛒 Procurement Entry");
        verifyThat("#purchaseTable", isVisible());
        selectTab("#procurementTabPane", "📋 Orders & Returns");
        clickOn("🔙 Purchase Return");
        waitForNode("#itemsTable", 10000);
        closeWindowContaining("#itemsTable");
        clickOn("📝 Debit Note");
        waitForNode("#debitNoteNoLabel", 10000);
        closeWindowContaining("#debitNoteNoLabel");
        clickOn("📦 Procurement Order");
        waitForNode("#shortageTable", 10000);
        closeWindowContaining("#shortageTable");
        selectTab("#procurementTabPane", "📊 Registers");
        clickOn("📜 Procurement Invoice Register");
        waitForNode("#startDate", 10000);
        closeTopSecondaryWindow();
        clickOn("📉 Return Register");
        waitForNode("#returnTable", 10000);
        closeTopSecondaryWindow();
        clickOn("📑 Procurement Register");
        waitForNode("#orderTable", 10000);
        closeTopSecondaryWindow();
        selectTab("#procurementTabPane", "🏭 Vendors");
        clickOn("🏢 Vendor Master");
        waitForNode("#vendorTable", 10000);
        closeWindowContaining("#vendorTable");
        clickOn("💸 Vendor Payment");
        waitForNode("#invoiceComboBox", 10000);
        closeWindowContaining("#invoiceComboBox");

        scrollToAndClickOn("#reportsNavBtn");
        waitForNode("#generateReportBtn", 10000);
        clickOn("#generateReportBtn");
        waitForNode("#reportsTable", 10000);
        verifyThat("#reportsTable", isVisible());

        clickOn("Clinical Analytics");
        waitForNode("#doctorTable", 10000);
        verifyThat("#doctorTable", isVisible());

        clickOn("Stock Forecasting");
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
