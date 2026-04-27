package com.saitech.pos.controller;

import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.GstComplianceUtil;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcurementWorkflowRulesTest {

    @Test
    void purchaseReturnRequiresAuditReason() {
        assertFalse(PurchaseReturnController.hasAuditReason(null));
        assertFalse(PurchaseReturnController.hasAuditReason("   "));
        assertTrue(PurchaseReturnController.hasAuditReason("Damaged stock received from supplier"));
    }

    @Test
    void debitNoteRequiresRemarks() {
        assertFalse(DebitNoteController.hasAuditRemarks(null));
        assertFalse(DebitNoteController.hasAuditRemarks(""));
        assertTrue(DebitNoteController.hasAuditRemarks("Short shipment against invoice"));
    }

    @Test
    void openingBalanceEditIsOnlyAllowedForNewVendors() {
        Vendor existingVendor = new Vendor();
        existingVendor.setId(42);

        assertTrue(VendorFormController.shouldAllowOpeningBalanceEdit(null));
        assertFalse(VendorFormController.shouldAllowOpeningBalanceEdit(existingVendor));
    }

    @Test
    void vendorFormAcceptsOnlyValidOptionalComplianceFields() {
        assertTrue(VendorFormController.isOptionalEmailValid(null));
        assertTrue(VendorFormController.isOptionalEmailValid("accounts@supplier.in"));
        assertFalse(VendorFormController.isOptionalEmailValid("bad-email"));

        assertTrue(GstComplianceUtil.isValidOptionalGstin(null));
        assertTrue(GstComplianceUtil.isValidOptionalGstin("27ABCDE1234F1Z5"));
        assertFalse(GstComplianceUtil.isValidOptionalGstin("GST-INVALID"));
    }

    @Test
    void vendorFormParsesOnlyNonNegativeAmounts() {
        assertEquals(new BigDecimal("0"), VendorFormController.parseNonNegativeAmount("", "Opening balance"));
        assertEquals(new BigDecimal("1250.50"), VendorFormController.parseNonNegativeAmount("1250.50", "Credit limit"));
        assertThrows(IllegalArgumentException.class,
                () -> VendorFormController.parseNonNegativeAmount("-1", "Opening balance"));
        assertThrows(IllegalArgumentException.class,
                () -> VendorFormController.parseNonNegativeAmount("abc", "Credit limit"));
    }
}
