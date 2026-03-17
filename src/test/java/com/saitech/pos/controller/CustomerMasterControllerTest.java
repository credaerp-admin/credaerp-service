package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.model.Customer;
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

public class CustomerMasterControllerTest extends BaseControllerTest {

    @Mock
    private CustomerDAO customerDAO;

    @InjectMocks
    private CustomerMasterController customerMasterController;

    private TextField searchField;
    private TableView<Customer> customerTable;

    @BeforeEach
    public void setup() throws Exception {
        customerMasterController = loadFXML("/fxml/customer.fxml", null);
        
        searchField = lookup("#searchField");
        customerTable = lookup("#customerTable");

        // Inject mock DAO
        Field daoField = CustomerMasterController.class.getDeclaredField("customerDAO");
        daoField.setAccessible(true);
        daoField.set(customerMasterController, customerDAO);
    }

    @Test
    public void testCustomerLoading() {
        Customer c1 = new Customer(); c1.setName("Alice");
        Customer c2 = new Customer(); c2.setName("Bob");
        
        when(customerDAO.getAllCustomers()).thenReturn(Arrays.asList(c1, c2));
        
        customerMasterController.initialize(null, null);
        
        assertEquals(2, customerTable.getItems().size());
        assertEquals("Alice", customerTable.getItems().get(0).getName());
    }
}
