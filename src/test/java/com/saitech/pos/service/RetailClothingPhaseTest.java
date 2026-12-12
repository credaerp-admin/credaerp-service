package com.saitech.pos.service;

import com.saitech.pos.model.PromotionOffer;
import com.saitech.pos.model.SaleItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetailClothingPhaseTest {

    @Test
    void promotionEngineAggregatesAcrossMultipleVariantsOfSameItem() {
        PromotionOffer offer = new PromotionOffer();
        offer.setId(1);
        offer.setName("Buy 2 Get 1 Free T-Shirts");
        offer.setOfferType(PromotionOffer.OfferType.BUY_X_GET_Y_FREE);
        offer.setAppliesTo(PromotionOffer.AppliesTo.SPECIFIC_ITEM);
        offer.setTargetIds(List.of(101));
        offer.setBuyQuantity(2);
        offer.setGetQuantity(1);
        offer.setActive(true);

        SaleItem redMedium = new SaleItem();
        redMedium.setItemId(101);
        redMedium.setVariantId(1001);
        redMedium.setVariantName("M / Red");
        redMedium.setQuantity(1);
        redMedium.setMrp(new BigDecimal("699.00"));

        SaleItem blueLarge = new SaleItem();
        blueLarge.setItemId(101);
        blueLarge.setVariantId(1002);
        blueLarge.setVariantName("L / Blue");
        blueLarge.setQuantity(1);
        blueLarge.setMrp(new BigDecimal("699.00"));

        PromotionEngine engine = PromotionEngine.getInstance();
        PromotionEngine.PromotionResult result = new PromotionEngine.PromotionResult();

        // Simulate active offer group evaluation via package-private helper
        boolean applied = engine.applyOfferToGroup(offer, List.of(redMedium, blueLarge), result);

        assertTrue(applied);
        assertEquals(1, result.getTotalFreeQuantity());
        assertEquals(0, redMedium.getFreeQuantity());
        assertEquals(1, blueLarge.getFreeQuantity());
        assertEquals(new BigDecimal("699.00"), result.getTotalOfferSavings());
    }

    @Test
    void geminiVisionClientUsesSeparatePromptsForPharmacyAndRetailApparel() {
        String pharmacyPrompt = GeminiVisionClient.buildInvoicePrompt(true);
        assertTrue(pharmacyPrompt.contains("PHARMACY business"));
        assertTrue(pharmacyPrompt.contains("batchNo"));
        assertTrue(pharmacyPrompt.contains("expiryDate"));

        String retailPrompt = GeminiVisionClient.buildInvoicePrompt(false);
        assertTrue(retailPrompt.contains("GARMENT / RETAIL WHOLESALE"));
        assertTrue(retailPrompt.contains("styleCode"));
        assertTrue(retailPrompt.contains("Do NOT invent batch numbers or expiry dates"));
        assertFalse(retailPrompt.contains("PHARMACY business"));
    }

    @Test
    void pharmacyInvoicePromptCapturesOnlyExplicitSaltComposition() {
        String pharmacyPrompt = GeminiVisionClient.buildInvoicePrompt(true);
        assertTrue(pharmacyPrompt.contains("capture the salt/active ingredient or full composition exactly as printed"));
        assertTrue(pharmacyPrompt.contains("do not infer it from the brand or product name"));
    }
}
