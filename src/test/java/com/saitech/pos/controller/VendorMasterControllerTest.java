package com.saitech.pos.controller;

import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Vendor;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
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
        vendorMasterController = loadFXML("/fxml/vendor.fxml", null);
        
        searchField = lookup("#searchField");
        vendorTable = lookup("#vendorTable");

        // Inject mock DAO
        Field daoField = VendorMasterController.class.getDeclaredField("vendorDAO");
        daoField.setAccessible(true);
        daoField.set(vendorMasterController, vendorDAO);
    }

    @Test
    public void testVendorLoading() {
        Vendor v1 = new Vendor(); v1.setName("Pharma Corp");
        Vendor v2 = new Vendor(); v2.setName("Med Distributors");
        
        when(vendorDAO.getAllVendors()).thenReturn(Arrays.asList(v1, v2));
        
        vendorMasterController.initialize(null, null);
        
        assertEquals(2, vendorTable.getItems().size());
        assertEquals("Pharma Corp", vendorTable.getItems().get(0).getName());
    }
}
