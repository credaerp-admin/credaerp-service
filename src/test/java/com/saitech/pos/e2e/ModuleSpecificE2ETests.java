package com.saitech.pos.e2e;

import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.framework.junit5.ApplicationExtension;

import static org.testfx.api.FxAssert.verifyThat;
import static org.testfx.matcher.base.NodeMatchers.isVisible;

/**
 * Comprehensive E2E Test Suite covering all major application modules.
 * Designed for visual execution so users can monitor state transitions.
 */
@ExtendWith(ApplicationExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class ModuleSpecificE2ETests extends BaseE2ETest {

    @Test
    @Order(1)
    public void testVendorManagement() {
        login("admin", "1234");
        
        // Navigate to Purchase -> Vendors
        clickOn("#purchaseNavBtn");
        clickOn("🏭 Vendors"); // Select the Vendors tab inside Purchase module
        clickOn("🏢 Vendor Master"); // Then click the card/button inside
        
        // 1. Add New Vendor
        clickOn("#newVendorBtn");
        clickOn("#nameField").write("AutoTest Vendor Ltd");
        clickOn("#phoneField").write("9876543210");
        clickOn("#gstNoField").write("27ABCDE1234F1Z5");
        clickOn("#saveBtn");
        
        waitFor(1000);
        
        // 2. Verify and Search
        clickOn("#searchField").write("AutoTest Vendor");
        verifyThat("#vendorTable", isVisible());
    }

    @Test
    @Order(2)
    public void testPurchaseEntryFlow() {
        login("admin", "1234");
        // Navigate to Purchase Entry
        clickOn("🛒 Purchase Entry");
        
        // 1. Select Vendor
        clickOn("#vendorComboBox");
        type(KeyCode.DOWN);
        type(KeyCode.ENTER);
        
        // 2. Invoice Details
        clickOn("#invoiceNoField").write("PUR-AUTO-001");
        
        // 3. Add Items
        clickOn("#itemSearchField").write("Para");
        type(KeyCode.ENTER);
        waitFor(500);
        type(KeyCode.ENTER); // Select from autocomplete
        
        clickOn("#batchField").write("BTCH001");
        clickOn("#qtyField").write("100");
        clickOn("#rateField").write("50");
        clickOn("#mrpField").write("70");
        
        clickOn("#addPurchaseItemBtn");
        
        // 4. Save Purchase
        clickOn("#savePurchaseBtn");
        waitFor(1500);
        clickOn("OK");
    }

    @Test
    @Order(3)
    public void testStockAdjustment() {
        login("admin", "1234");
        // Navigate to Inventory -> Stock
        clickOn("#inventoryNavBtn");
        clickOn("📈 Stock");
        
        // Open Stock Adjustment
        clickOn("⚖️ Stock Adjustment"); 
        
        // 1. Search Item
        clickOn("#searchField").write("Para");
        type(KeyCode.ENTER);
        waitFor(500);
        
        // 2. Adjust physical count
        clickOn("#reasonField").write("Auto reconciliation test");
        verifyThat("#saveBtn", isVisible());
        
        clickOn("Close");
    }

    @Test
    @Order(4)
    public void testSalesReturnLifecycle() {
        login("admin", "1234");
        // Navigate to POS -> Return Invoice
        clickOn("#posNavBtn");
        clickOn("🔙 Return Invoice");
        // Note: Return Invoice tab text might have emoji if updated later, 
        // but currently it seems it doesn't.
        
        // 1. Search Invoice
        clickOn("#invoiceSearchField").write("INV-");
        type(KeyCode.ENTER);
        waitFor(1000);
        
        // 2. Verify return components
        verifyThat("#originalItemsTable", isVisible());
        clickOn("#processReturnBtn");
        
        waitFor(500);
        if (lookup("OK").query() != null) {
            clickOn("OK");
        }
    }

    @Test
    @Order(5)
    public void testAdministrativeCompliance() {
        login("admin", "1234");
        // Navigate to Settings
        clickOn("#mastersNavBtn");
        
        // Verify major cards are visible
        verifyThat("#userSetupCard", isVisible());
        verifyThat("#companySetupCard", isVisible());
        verifyThat("#auditLogsCard", isVisible());
        
        // Logout
        clickOn("#logoutBtn");
        verifyThat("#loginBtn", isVisible());
    }

    @Test
    @Order(6)
    public void testClinicalAnalytics() {
        login("admin", "1234");
        // Navigate to Clinical - Top level sidebar button
        clickOn("Clinical Analytics"); 
        
        verifyThat("#doctorTable", isVisible());
        clickOn("#refreshBtn");
        waitFor(1000);
    }

    @Test
    @Order(7)
    public void testSystemAuditTrails() {
        login("admin", "1234");
        // Navigate to Settings -> Audit Logs
        clickOn("#mastersNavBtn");
        clickOn("#auditLogsCard");
        
        verifyThat("#logsTable", isVisible());
        clickOn("#applyFiltersBtn");
        waitFor(1000);
        
        clickOn("#closeBtn");
    }

    @Test
    @Order(8)
    public void testUserAccessManagement() {
        login("admin", "1234");
        // Navigate to Settings -> User Management
        clickOn("#mastersNavBtn");
        clickOn("#userSetupCard");
        
        verifyThat("#userTable", isVisible());
        clickOn("#usernameField").write("testuser_" + System.currentTimeMillis());
        clickOn("#fullNameField").write("Test User");
        clickOn("#passwordField").write("pass123");
        
        clickOn("#cancelButton");
    }

    @Test
    @Order(9)
    public void testInventoryIntelligence() {
        login("admin", "1234");
        // Navigate to Intelligence - Top level sidebar button
        clickOn("Stock Forecasting");
        
        verifyThat("#intelligenceTable", isVisible());
        clickOn("#runAdsBtn");
        waitFor(1500);
    }

    @Test
    @Order(10)
    public void testShortageManagement() {
        login("admin", "1234");
        // Navigate to Inventory -> Stock -> Shortage
        clickOn("#inventoryNavBtn");
        clickOn("📈 Stock");
        clickOn("🗃️ Shortage");
        
        verifyThat("#shortageTable", isVisible());
        clickOn("#closeBtn");
    }

    @Test
    @Order(11)
    public void testSystemConfigurations() {
        login("admin", "1234");
        // 1. Printer Settings
        clickOn("#mastersNavBtn");
        clickOn("🖨️ Printer Settings");
        verifyThat("#saveBtn", isVisible());
        clickOn("#cancelBtn");
        
        // 2. Database Settings
        clickOn("💾 Backup & Restore");
        verifyThat("#backupNowButton", isVisible());
        clickOn("#closeBtn");
    }
}
