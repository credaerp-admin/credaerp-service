package com.saitech.pos.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

public class VendorLedgerEntryTest {

    @Test
    public void testBuilderDefaults() {
        VendorLedgerEntry entry = VendorLedgerEntry.builder()
                .vendorId(5)
                .transactionType("PURCHASE_RETURN")
                .referenceId(10)
                .referenceNo("PR-001")
                .debitAmount(new BigDecimal("100.00"))
                .notes("Test return")
                .build();

        assertNotNull(entry);
        assertEquals(5, entry.getVendorId());
        assertEquals("PURCHASE_RETURN", entry.getTransactionType());
        assertNotNull(entry.getTransactionDate(), "transactionDate should have default");
        assertEquals(new BigDecimal("100.00"), entry.getDebitAmount());
        assertEquals(BigDecimal.ZERO, entry.getCreditAmount(), "creditAmount should default to ZERO");
        assertEquals(BigDecimal.ZERO, entry.getRunningBalance(), "runningBalance should default to ZERO");
        assertNotNull(entry.getCreatedAt(), "createdAt should default to now");
    }

    @Test
    public void testCustomerLedgerEntryBuilderDefaults() {
        CustomerLedgerEntry entry = CustomerLedgerEntry.builder()
                .customerId(3)
                .transactionType("SALE")
                .referenceId(15)
                .referenceNo("INV-001")
                .debitAmount(new BigDecimal("250.00"))
                .build();

        assertNotNull(entry);
        assertEquals(3, entry.getCustomerId());
        assertEquals("SALE", entry.getTransactionType());
        assertNotNull(entry.getTransactionDate(), "transactionDate should have default");
        assertEquals(new BigDecimal("250.00"), entry.getDebitAmount());
        assertEquals(BigDecimal.ZERO, entry.getCreditAmount(), "creditAmount should default to ZERO");
        assertEquals(BigDecimal.ZERO, entry.getRunningBalance(), "runningBalance should default to ZERO");
        assertNotNull(entry.getCreatedAt(), "createdAt should default to now");
    }
}
