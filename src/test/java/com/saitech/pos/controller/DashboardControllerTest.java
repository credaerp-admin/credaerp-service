package com.saitech.pos.controller;

import com.saitech.pos.dao.DashboardDAO;
import com.saitech.pos.model.DashboardStats;
import javafx.scene.control.Label;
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
        dashboardController = loadFXML("/fxml/dashboard.fxml", null);
        
        inventoryQtyLabel = getField(dashboardController, "inventoryQtyLabel");
        todaySaleLabel = getField(dashboardController, "todaySaleLabel");

        // Inject mock DAO
        Field daoField = DashboardController.class.getDeclaredField("dashboardDAO");
        daoField.setAccessible(true);
        daoField.set(dashboardController, dashboardDAO);
    }

    @Test
    public void testStatsLoading() {
        DashboardStats stats = new DashboardStats();
        stats.setTotalItems(100);
        stats.setLowStockItems(5);
        stats.setTodaySale(BigDecimal.valueOf(5000.0));
        
        when(dashboardDAO.getDashboardStats()).thenReturn(stats);
        
        dashboardController.initialize(null, null);
        
        assertEquals("100 / 5", inventoryQtyLabel.getText());
        assertEquals("Rs. 5,000.00", todaySaleLabel.getText());
    }
}
