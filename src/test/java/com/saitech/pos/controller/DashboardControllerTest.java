package com.saitech.pos.controller;

import com.saitech.pos.dao.DashboardDAO;
import com.saitech.pos.model.DashboardStats;
import com.saitech.pos.util.AppExecutor;
import javafx.scene.control.Label;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import java.lang.reflect.Field;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

public class DashboardControllerTest extends BaseControllerTest {

    @Mock
    private DashboardDAO dashboardDAO;

    @InjectMocks
    private DashboardController dashboardController;

    private Label inventoryQtyLabel;
    private Label todaySaleLabel;

    @BeforeEach
    public void setup() throws Exception {
        AppExecutor.setTestExecutor(Runnable::run);
        
        // Create controller and inject mock BEFORE loading FXML
        dashboardController = new DashboardController();
        Field daoField = DashboardController.class.getDeclaredField("dashboardDAO");
        daoField.setAccessible(true);
        daoField.set(dashboardController, dashboardDAO);

        // Load FXML with the pre-configured controller
        loadFXML("/fxml/dashboard.fxml", dashboardController);
        
        inventoryQtyLabel = find("inventoryQtyLabel");
        todaySaleLabel = find("todaySaleLabel");
    }

    @AfterEach
    public void tearDown() {
        AppExecutor.setTestExecutor(null);
    }

    @Test
    public void testStatsLoading() {
        DashboardStats stats = new DashboardStats(
            100, 5,
            BigDecimal.valueOf(5000.0),  // todaySale (ex-GST, internal)
            BigDecimal.valueOf(5000.0),  // todaySaleNet (GST-incl, shown on card)
            BigDecimal.ZERO,             // todayPurchase
            BigDecimal.ZERO,             // monthSale
            BigDecimal.ZERO,             // monthSaleNet
            BigDecimal.ZERO,             // monthPurchase
            BigDecimal.ZERO,             // cashInHand
            BigDecimal.ZERO,             // bankBalance
            0, 0,                        // totalCustomers, totalVendors
            java.util.Collections.emptyMap(),  // monthlySales
            java.util.Collections.emptyMap(),  // paymentModeSplit
            0, 0,                        // expiredItems, expiringSoonItems
            BigDecimal.ZERO,             // grossProfit
            BigDecimal.ZERO,             // expiryValueRisk
            0,                           // heldSalesCount
            BigDecimal.ZERO,             // heldSalesValue
            0, 0                         // advanceOrdersActive, advanceOrdersReady
        );
        
        when(dashboardDAO.getDashboardStats()).thenReturn(stats);
        
        // Use Platform.runLater via initialize() or handle the one from setup()
        // Here we call it to ensure our specific 'when' is picked up if setup() ran too early
        dashboardController.initialize(null, null);
        org.testfx.util.WaitForAsyncUtils.waitForFxEvents();
        
        assertEquals("100 / 5", inventoryQtyLabel.getText());
        assertEquals("Rs. 5,000.00", todaySaleLabel.getText());
    }

    @Test
    public void testNullStatsRendersEmptyValues() {
        when(dashboardDAO.getDashboardStats()).thenReturn(null);

        dashboardController.initialize(null, null);
        org.testfx.util.WaitForAsyncUtils.waitForFxEvents();

        assertEquals("0 / 0", inventoryQtyLabel.getText());
        assertEquals("Rs. 0.00", todaySaleLabel.getText());
    }
}
