package com.saitech.pos.controller;

import com.saitech.pos.model.Item;
import com.saitech.pos.model.Customer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AdvanceOrderFormControllerTest {

    @Test
    void findItemMatchSupportsDisplayNamePlainNameAndPrefixLookup() {
        Item paracetamol = new Item();
        paracetamol.setId(1);
        paracetamol.setName("Paracetamol 500");
        paracetamol.setGenericName("Acetaminophen");
        paracetamol.setBarcode("89010001");

        Item amoxicillin = new Item();
        amoxicillin.setId(2);
        amoxicillin.setName("Amoxicillin 250");
        amoxicillin.setGenericName("Amoxicillin");
        amoxicillin.setBarcode("89010002");

        List<Item> items = List.of(paracetamol, amoxicillin);

        assertEquals(paracetamol, AdvanceOrderFormController.findItemMatch(items, "Paracetamol 500 (Acetaminophen)"));
        assertEquals(paracetamol, AdvanceOrderFormController.findItemMatch(items, "Paracetamol 500"));
        assertEquals(paracetamol, AdvanceOrderFormController.findItemMatch(items, "89010001"));
        assertEquals(amoxicillin, AdvanceOrderFormController.findItemMatch(items, "amox"));
    }

    @Test
    void findItemMatchReturnsNullForBlankOrUnknownInput() {
        Item item = new Item();
        item.setId(1);
        item.setName("Cetirizine");

        assertNull(AdvanceOrderFormController.findItemMatch(List.of(item), null));
        assertNull(AdvanceOrderFormController.findItemMatch(List.of(item), ""));
        assertNull(AdvanceOrderFormController.findItemMatch(List.of(item), "Unknown Item"));
    }

    @Test
    void wholesaleCustomerDetectionIsCaseInsensitiveAndRetailByDefault() {
        Customer wholesale = new Customer();
        wholesale.setCustomerType("wholesale");
        Customer retail = new Customer();
        retail.setCustomerType("RETAIL");

        org.junit.jupiter.api.Assertions.assertTrue(AdvanceOrderFormController.isWholesaleCustomer(wholesale));
        org.junit.jupiter.api.Assertions.assertFalse(AdvanceOrderFormController.isWholesaleCustomer(retail));
        org.junit.jupiter.api.Assertions.assertFalse(AdvanceOrderFormController.isWholesaleCustomer(null));
    }
}
