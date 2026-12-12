package com.saitech.pos.controller;

import com.saitech.pos.model.InvoiceLineItem;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.util.PharmacyQuantityUtil;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies pack size override propagation across Manual & Smart Procurement.
 */
class ProcurementPackSizeTest {

    @Test
    void purchaseItem_withOverriddenPackSize_computesTotalPiecesCorrectly() {
        PurchaseItem pi = new PurchaseItem();
        pi.setPackSize(new BigDecimal("15"));
        pi.setUnitRatio(new BigDecimal("15"));
        pi.setQuantity(2);
        pi.setLooseQuantity(3);
        pi.setFreeQuantity(0);

        assertEquals(33, pi.getTotalPieces());
    }

    @Test
    void effectiveStockMultiplier_prefersUpdatedPackSizeOverStaleNetContent() {
        BigDecimal resolved = PharmacyQuantityUtil.effectiveStockMultiplier(
                new BigDecimal("15"),
                new BigDecimal("15"),
                "10's",
                null
        );
        assertEquals(0, new BigDecimal("15").compareTo(resolved));
    }

    @Test
    void invoiceLineItem_storesUpdatedEffectivePackSizeAndSplitsPacks() {
        InvoiceLineItem line = new InvoiceLineItem();
        line.setQuantity(35);
        line.setEffectivePackSize(new BigDecimal("15"));
        line.setPackSize(new BigDecimal("15"));

        int mult = Math.max(1, line.getEffectivePackSize().intValue());
        int packs = line.getQuantity() / mult;
        int loose = line.getQuantity() % mult;

        assertEquals(2, packs);
        assertEquals(5, loose);
    }

    @Test
    void smartScan_keepsEditedPackSizeWhenLinkingOrCreatingItem() {
        assertEquals(new BigDecimal("15"), InvoiceReviewController.resolveProcurementPackSizeOverride(
                new BigDecimal("15"), new BigDecimal("10")));
        assertEquals(BigDecimal.ONE, InvoiceReviewController.resolveProcurementPackSizeOverride(
                BigDecimal.ONE, new BigDecimal("10"), true));

        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("TABLETS");
        line.setEffectivePackSize(new BigDecimal("15"));
        line.setMrp(new BigDecimal("125.00"));

        Item created = InvoiceReviewController.buildAutoCreatedItemFromLine(line, true);
        assertEquals(new BigDecimal("15"), created.getEffectivePackSize());
        assertEquals(new BigDecimal("125.00"), created.getMrp());
    }
}
