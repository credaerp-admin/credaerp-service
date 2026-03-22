package com.saitech.pos.dao;

import com.saitech.pos.model.PurchaseReturn;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PurchaseReturnDAOTest {

    @Test
    void defaultsDifferentiatePhysicalReturnsFromDebitNotes() {
        PurchaseReturn physicalReturn = new PurchaseReturn();
        physicalReturn.setUpdateInventory(true);

        PurchaseReturn debitNote = new PurchaseReturn();
        debitNote.setUpdateInventory(false);

        assertEquals("Purchase Return", PurchaseReturnDAO.resolveDocumentType(physicalReturn));
        assertEquals("Physical Return", PurchaseReturnDAO.resolveIssueType(physicalReturn));
        assertEquals("Processed", PurchaseReturnDAO.resolveClaimStatus(physicalReturn));

        assertEquals("Debit Note", PurchaseReturnDAO.resolveDocumentType(debitNote));
        assertEquals("Supplier Claim", PurchaseReturnDAO.resolveIssueType(debitNote));
        assertEquals("Open", PurchaseReturnDAO.resolveClaimStatus(debitNote));
    }

    @Test
    void claimStatusProgressionIsDeterministic() {
        assertEquals("Settled", PurchaseReturnDAO.nextClaimStatus("Open"));
        assertEquals("Closed", PurchaseReturnDAO.nextClaimStatus("Settled"));
        assertEquals("Closed", PurchaseReturnDAO.nextClaimStatus("Closed"));
        assertEquals("Open", PurchaseReturnDAO.nextClaimStatus(""));
        assertTrue(PurchaseReturnDAO.nextClaimStatus("Processed").equals("Processed"));
    }
}
