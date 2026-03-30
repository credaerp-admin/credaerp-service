package com.saitech.pos.controller;

import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.AppExecutor;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.testfx.util.WaitForAsyncUtils;
import java.lang.reflect.Field;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

public class VendorMasterControllerTest extends BaseControllerTest {

    @Mock
    private VendorDAO vendorDAO;

    @InjectMocks
    private VendorMasterController vendorMasterController;

    private TextField searchField;
    private TableView<Vendor> vendorTable;

    @BeforeEach
    public void setup() throws Exception {
        AppExecutor.setTestExecutor(Runnable::run);
        
        // Create controller and inject mock BEFORE loading FXML
        vendorMasterController = new VendorMasterController();
        Field daoField = VendorMasterController.class.getDeclaredField("vendorDAO");
        daoField.setAccessible(true);
        daoField.set(vendorMasterController, vendorDAO);

        // Load FXML with the pre-configured controller
        loadFXML("/fxml/vendor.fxml", vendorMasterController);
        
        searchField = find("#searchField");
        vendorTable = find("#vendorTable");
    }

    @AfterEach
    public void tearDown() {
        AppExecutor.setTestExecutor(null);
    }

    @Test
    public void testVendorLoading() {
        Vendor v1 = new Vendor(); v1.setName("Pharma Corp");
        Vendor v2 = new Vendor(); v2.setName("Med Distributors");
        
        // Mock the pagination methods that loadVendors() actually calls
        when(vendorDAO.getVendorCount("")).thenReturn(2);
        when(vendorDAO.getVendorsPage("", 0, 100)).thenReturn(Arrays.asList(v1, v2));
        
        // Manually trigger search/load after mocking behavior to populate table
        interact(vendorMasterController::handleSearch);
        WaitForAsyncUtils.waitForFxEvents();
        
        assertEquals(2, vendorTable.getItems().size());
        assertEquals("Pharma Corp", vendorTable.getItems().get(0).getName());
    }
}
