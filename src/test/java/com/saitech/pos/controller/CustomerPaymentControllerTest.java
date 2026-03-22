package com.saitech.pos.controller;

import com.saitech.pos.model.Customer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CustomerPaymentControllerTest {

    @Test
    void findCustomerMatchSupportsExactAndPrefixLookup() {
        Customer alpha = new Customer();
        alpha.setId(1);
        alpha.setName("Amit Roy");

        Customer beta = new Customer();
        beta.setId(2);
        beta.setName("Bina Sen");

        List<Customer> customers = List.of(alpha, beta);

        assertEquals(alpha, CustomerPaymentController.findCustomerMatch(customers, "Amit Roy"));
        assertEquals(alpha, CustomerPaymentController.findCustomerMatch(customers, "amit"));
        assertEquals(beta, CustomerPaymentController.findCustomerMatch(customers, "bina s"));
    }

    @Test
    void findCustomerMatchReturnsNullWhenTypedValueDoesNotMatchAnyCustomer() {
        Customer alpha = new Customer();
        alpha.setId(1);
        alpha.setName("Amit Roy");

        assertNull(CustomerPaymentController.findCustomerMatch(List.of(alpha), "Chandan Das"));
        assertNull(CustomerPaymentController.findCustomerMatch(List.of(alpha), ""));
        assertNull(CustomerPaymentController.findCustomerMatch(List.of(alpha), null));
    }
}
