package com.saitech.pos.dao;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AnalyticsIntelligenceRulesTest {

    @Test
    void inventoryRiskTreatsZeroStockAsOutOfStock() {
        String risk = AnalyticsDAO.classifyInventoryRisk(
                BigDecimal.ZERO,
                new BigDecimal("2.5"),
                new BigDecimal("5"),
                BigDecimal.ZERO
        );

        assertEquals("Out of Stock", risk);
    }

    @Test
    void reorderSuggestionHonoursReorderLevelWhenAdsIsZero() {
        BigDecimal suggestion = AnalyticsDAO.calculateSuggestedReorder(
                new BigDecimal("2"),
                BigDecimal.ZERO,
                new BigDecimal("10")
        );

        assertEquals(new BigDecimal("8"), suggestion);
    }

    @Test
    void reorderSuggestionUsesProjectedDemandWhenHigherThanMinLevel() {
        BigDecimal suggestion = AnalyticsDAO.calculateSuggestedReorder(
                new BigDecimal("20"),
                new BigDecimal("10"),
                new BigDecimal("15")
        );

        assertEquals(new BigDecimal("190"), suggestion);
    }
}
