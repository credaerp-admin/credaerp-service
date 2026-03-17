package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.Item;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.lang.reflect.Field;
import java.util.Collections;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

public class POSControllerTest extends BaseControllerTest {

    @Mock
    private ItemDAO itemDAO;
    @Mock
    private CustomerDAO customerDAO;
    @Mock
    private SaleDAO saleDAO;

    @InjectMocks
    private POSController posController;

    private TextField searchField;
    private TableView<com.saitech.pos.model.SaleItem> billTable;

    @BeforeEach
    public void setup() throws Exception {
        posController = loadFXML("/fxml/pos_billing.fxml", null);
        
        searchField = getField(posController, "searchField");
        billTable = getField(posController, "billTable");

        // Inject mocks
        injectMock("itemDAO", itemDAO);
        injectMock("customerDAO", customerDAO);
        injectMock("saleDAO", saleDAO);
    }

    private void injectMock(String fieldName, Object mock) throws Exception {
        Field field = POSController.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(posController, mock);
    }

    @Test
    public void testItemSearch() {
        Item mockItem = new Item();
        mockItem.setName("Paracetamol");
        
        lenient().when(itemDAO.searchItems(anyString())).thenReturn(Collections.singletonList(mockItem));
        
        searchField.setText("Para");
        // Verify UI logic or method calls
    }
}
