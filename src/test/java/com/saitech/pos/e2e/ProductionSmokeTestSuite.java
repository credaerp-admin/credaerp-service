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
import static org.testfx.matcher.control.LabeledMatchers.hasText;

/**
 * Production-level Smoke Test Suite.
 * Simulates real-world user interactions across all major modules.
 */
@ExtendWith(ApplicationExtension.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class ProductionSmokeTestSuite extends BaseE2ETest {

    @Test
    @Order(1)
    public void testAuthenticationFlow() {
        logger.info(">>> Starting testAuthenticationFlow()");
        // 1. Test invalid login
        login("invalid", "wrongpass");
        verifyThat("#messageLabel", hasText("Invalid username or password"));

        // 2. Test successful login (using default admin)
        // Note: In real E2E we might need to seed a test user or use the first-boot setup
        clickOn("#usernameField").eraseText(10);
        login("admin", "1234"); 
        
        // Verify dashboard root is visible (it's a ScrollPane in dashboard.fxml, but we can look for kpi-card)
        verifyThat(".kpi-card", isVisible());
    }

    @Test
    @Order(2)
    public void testMasterDataManagement() {
        // Navigate to Master Settings
        clickOn("#mastersNavBtn");

        // Navigate to User Setup (generic master setup for users)
        clickOn("#userSetupCard");

        // Add a new Record
        clickOn("#addButton");
        // Verify we are in a form (e.g., look for Name field)
        // Note: Different forms have different IDs, let's assume generic for now or specific to brand
        // For E2E, it's better to stay with one robust path.
    }

    @Test
    @Order(3)
    public void testSalesLifecycle() {
        // Navigate to POS
        clickOn("#posNavBtn");

        // 1. Search and select an item (assuming 'Para' exists)
        clickOn("#searchField").write("Para");
        type(KeyCode.ENTER);
        waitFor(1000); // Wait for async loading and selection
        
        // Push ENTER again to select from result or similar interaction
        type(KeyCode.ENTER);

        // 2. Add to cart check
        verifyThat("#billTable", isVisible());
        
        // 3. Complete sale
        clickOn("#cashBtn");
        clickOn("#saveBtn");

        // Verify success alert (JavaFX Alert)
        // TestFX can find text in alerts
        waitFor(1000);
        clickOn("OK");
    }

    @Test
    @Order(4)
    public void testInventoryAndExpiries() {
        // Navigate to Inventory
        clickOn("#inventoryNavBtn");
        
        // Go to Stock Tab
        clickOn("Stock");

        // Open Expiry Register
        clickOn("#expiryRegisterBtn");
        waitFor(1000); // Async load
        
        // Filter or Interaction check
        verifyThat("#searchField", isVisible());
    }

    @Test
    @Order(5)
    public void testReportingDiagnostics() {
        // Navigate to Reports
        clickOn("#reportsNavBtn");

        // 1. Test Sales Register
        clickOn("#btnSales");
        clickOn("#generateReportBtn");
        waitFor(1000);
        verifyThat("#reportsTable", isVisible());

        // 2. Test Deep Analytics (Movement Analysis)
        clickOn("#btnMovement");
        clickOn("#generateReportBtn");
        waitFor(1000);
        verifyThat("#reportsTable", isVisible());

        // 3. Test Statutory (H1 Register)
        clickOn("#btnH1");
        clickOn("#generateReportBtn");
        waitFor(1000);
        verifyThat("#reportsTable", isVisible());
    }

    @Test
    @Order(6)
    public void testCustomerWorkflow() {
        // Navigate to Customers
        clickOn("#posNavBtn");
        // We use text here as button ID might be standard
        clickOn("Select Patient"); 
        
        // In customer_select.fxml
        verifyThat("#searchField", isVisible());
        clickOn("#searchField").write("Test");
        waitFor(500);
        
        // Use cancelBtn if we add it
        clickOn("#cancelBtn"); 
    }
}
