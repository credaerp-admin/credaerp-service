package com.saitech.pos.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BusinessChatServiceTest {

    private final BusinessChatService service = new BusinessChatService();

    @Test
    void recognizesNaturalLanguageInventoryCountQuestion() {
        assertTrue(service.isInventorySummaryQuestion("How many items are in inventory?"));
        assertTrue(service.isInventorySummaryQuestion("What is the total number of medicines in stock?"));
        assertTrue(service.isInventorySummaryQuestion("inventory te koto item ache"));
    }

    @Test
    void keepsProductSpecificInventoryQuestionOnProductPath() {
        assertFalse(service.isInventorySummaryQuestion("How many Januvia items are in inventory?"));
    }

    @Test
    void mapsNaturalLanguageToReviewedReadOnlyIntents() {
        assertTrue(BusinessChatService.canonicalizeNaturalQuestion("How much money did we make from sales today?").contains("sales"));
        assertTrue(BusinessChatService.canonicalizeNaturalQuestion("Which medicines are running out?").equals("low stock items"));
        assertTrue(BusinessChatService.canonicalizeNaturalQuestion("Show me customers who still owe us").equals("customer pending amount"));
    }

    @Test
    void extractsProductTermsCleanly() {
        org.junit.jupiter.api.Assertions.assertEquals("benadryl", service.extractProductTerm("benadryl"));
        org.junit.jupiter.api.Assertions.assertEquals("benadryl", service.extractProductTerm("benadryl ache?"));
        org.junit.jupiter.api.Assertions.assertEquals("benadryl", service.extractProductTerm("benadryl stock"));
        org.junit.jupiter.api.Assertions.assertEquals("benadryl", service.extractProductTerm("benadryl price"));
        org.junit.jupiter.api.Assertions.assertEquals("benadryl", service.extractProductTerm("benadryl dam koto?"));
        org.junit.jupiter.api.Assertions.assertEquals("benadryl", service.extractProductTerm("benadryl kothay ache"));
        org.junit.jupiter.api.Assertions.assertEquals("DOLO 650", service.extractProductTerm("DOLO 650"));
    }
}
