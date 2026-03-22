package com.saitech.pos.controller;

import com.saitech.pos.model.Vendor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class VendorPaymentControllerTest {

    @Test
    void findVendorMatchSupportsExactAndPrefixLookup() {
        Vendor alpha = new Vendor();
        alpha.setId(1);
        alpha.setName("Alpha Pharma");

        Vendor beta = new Vendor();
        beta.setId(2);
        beta.setName("Beta Distributors");

        List<Vendor> vendors = List.of(alpha, beta);

        assertEquals(alpha, VendorPaymentController.findVendorMatch(vendors, "Alpha Pharma"));
        assertEquals(alpha, VendorPaymentController.findVendorMatch(vendors, "alpha"));
        assertEquals(beta, VendorPaymentController.findVendorMatch(vendors, "beta dist"));
    }

    @Test
    void findVendorMatchReturnsNullWhenTypedValueDoesNotMatchAnyVendor() {
        Vendor alpha = new Vendor();
        alpha.setId(1);
        alpha.setName("Alpha Pharma");

        assertNull(VendorPaymentController.findVendorMatch(List.of(alpha), "Gamma Supplier"));
        assertNull(VendorPaymentController.findVendorMatch(List.of(alpha), ""));
        assertNull(VendorPaymentController.findVendorMatch(List.of(alpha), null));
    }
}
