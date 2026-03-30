package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.model.Customer;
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

public class CustomerMasterControllerTest extends BaseControllerTest {

    @Mock
    private CustomerDAO customerDAO;

    @InjectMocks
    private CustomerMasterController customerMasterController;

    private TextField searchField;
    private TableView<Customer> customerTable;

    @BeforeEach
    public void setup() throws Exception {
        AppExecutor.setTestExecutor(Runnable::run);

        customerMasterController = new CustomerMasterController();
        Field daoField = CustomerMasterController.class.getDeclaredField("customerDAO");
        daoField.setAccessible(true);
        daoField.set(customerMasterController, customerDAO);

        loadFXML("/fxml/customer.fxml", customerMasterController);

        searchField = find("#searchField");
        customerTable = find("#customerTable");
    }

    @AfterEach
    public void tearDown() {
        AppExecutor.setTestExecutor(null);
    }

    @Test
    public void testCustomerLoading() {
        Customer c1 = new Customer(); c1.setName("Alice");
        Customer c2 = new Customer(); c2.setName("Bob");

        when(customerDAO.getCustomerCount("")).thenReturn(2);
        when(customerDAO.getCustomersPage("", 0, 100)).thenReturn(Arrays.asList(c1, c2));

        interact(customerMasterController::handleSearch);
        WaitForAsyncUtils.waitForFxEvents();

        assertEquals(2, customerTable.getItems().size());
        assertEquals("Alice", customerTable.getItems().get(0).getName());
    }
}
