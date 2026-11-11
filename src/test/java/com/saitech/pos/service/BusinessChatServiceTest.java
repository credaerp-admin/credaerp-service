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

    @Test
    void recognizesAdvanceOrdersIntent() {
        assertTrue(service.isAdvanceOrderQuestion("Advanced orders"));
        assertTrue(service.isAdvanceOrderQuestion("advanced orders"));
        assertTrue(service.isAdvanceOrderQuestion("advance order"));
        assertTrue(service.isAdvanceOrderQuestion("advance orders"));
        assertTrue(service.isAdvanceOrderQuestion("pre-orders"));
        assertTrue(service.isAdvanceOrderQuestion("customer orders"));
        assertTrue(service.isAdvanceOrderQuestion("advance booking"));
        assertTrue(service.isAdvanceOrderQuestion("advanced booking list"));
    }

    @Test
    void canonicalizesAdvanceOrderPhrases() {
        org.junit.jupiter.api.Assertions.assertEquals("advance orders",
                BusinessChatService.canonicalizeNaturalQuestion("Show me advanced orders"));
        org.junit.jupiter.api.Assertions.assertEquals("advance orders",
                BusinessChatService.canonicalizeNaturalQuestion("How many advance bookings do we have?"));
    }

    @Test
    void recognizesSubstituteQuestion() {
        assertTrue(service.isSubstituteQuestion("Paracetamol substitute"));
        assertTrue(service.isSubstituteQuestion("substitute of Dolo 650"));
        assertTrue(service.isSubstituteQuestion("alternative medicine for Azithromycin"));
        assertTrue(service.isSubstituteQuestion("same composition as Calpol"));
        assertTrue(service.isSubstituteQuestion("is there any generic substitute?"));
        assertTrue(service.isSubstituteQuestion("vikalp medicine"));
    }

    @Test
    void canonicalizesSubstitutePhrases() {
        String canon = BusinessChatService.canonicalizeNaturalQuestion("Do we have any alternative for Crocin?");
        assertTrue(canon != null && canon.contains("substitute"));
    }

    @Test
    void extractsExpiryDaysCorrectly() {
        org.junit.jupiter.api.Assertions.assertEquals(90, BusinessChatService.extractExpiryDays("⚠️ Near expiry"));
        org.junit.jupiter.api.Assertions.assertEquals(90, BusinessChatService.extractExpiryDays("expiry in next 90 days"));
        org.junit.jupiter.api.Assertions.assertEquals(30, BusinessChatService.extractExpiryDays("expiry in next 30 days"));
        org.junit.jupiter.api.Assertions.assertEquals(60, BusinessChatService.extractExpiryDays("60 days expiry"));
        org.junit.jupiter.api.Assertions.assertEquals(180, BusinessChatService.extractExpiryDays("expiry in 6 months"));
    }

    @Test
    void extractsExpiryTermsDistinguishingGeneralFromMedicineSpecific() {
        // General store-wide queries must NOT extract a product filter
        org.junit.jupiter.api.Assertions.assertEquals("", BusinessChatService.extractExpiryProductTerm("⚠️ Near expiry"));
        org.junit.jupiter.api.Assertions.assertEquals("", BusinessChatService.extractExpiryProductTerm("expiry in next 90 days"));
        org.junit.jupiter.api.Assertions.assertEquals("", BusinessChatService.extractExpiryProductTerm("near expiry"));
        org.junit.jupiter.api.Assertions.assertEquals("", BusinessChatService.extractExpiryProductTerm("expiry in next 30 days"));
        org.junit.jupiter.api.Assertions.assertEquals("", BusinessChatService.extractExpiryProductTerm("which medicines are expiring"));
        org.junit.jupiter.api.Assertions.assertEquals("", BusinessChatService.extractExpiryProductTerm("meyad sesh medicine list"));
        org.junit.jupiter.api.Assertions.assertEquals("", service.extractProductTerm("⚠️ Near expiry"));
        org.junit.jupiter.api.Assertions.assertEquals("", service.extractProductTerm("expiry in next 90 days"));

        // Medicine-specific queries must extract the clean medicine name
        org.junit.jupiter.api.Assertions.assertEquals("paracetamol", BusinessChatService.extractExpiryProductTerm("Paracetamol expiry"));
        org.junit.jupiter.api.Assertions.assertEquals("dolo 650", BusinessChatService.extractExpiryProductTerm("expiry of Dolo 650 in next 90 days"));
        org.junit.jupiter.api.Assertions.assertEquals("azithromycin 500", BusinessChatService.extractExpiryProductTerm("when will Azithromycin 500 expire"));
    }
}
