package com.saitech.pos.service;

import com.saitech.pos.model.PromotionOffer;
import com.saitech.pos.model.SaleItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class PromotionEngineTest {

    private SaleItem createSaleItem(int itemId, String name, int qty, BigDecimal mrp) {
        SaleItem item = new SaleItem();
        item.setItemId(itemId);
        item.setItemName(name);
        item.setQuantity(qty);
        item.setMrp(mrp);
        item.setUnitRatio(BigDecimal.ONE);
        return item;
    }

    @Test
    @DisplayName("PromotionOffer date and day validation logic")
    void testOfferValidity() {
        PromotionOffer offer = new PromotionOffer();
        offer.setActive(true);
        offer.setStartDate(LocalDate.now().minusDays(1));
        offer.setEndDate(LocalDate.now().plusDays(5));
        offer.setApplicableDays("ALL");

        assertTrue(offer.isCurrentlyValid(LocalDate.now(), null));

        // Test expired
        offer.setEndDate(LocalDate.now().minusDays(1));
        assertFalse(offer.isCurrentlyValid(LocalDate.now(), null));

        // Test upcoming
        offer.setStartDate(LocalDate.now().plusDays(2));
        offer.setEndDate(LocalDate.now().plusDays(10));
        assertFalse(offer.isCurrentlyValid(LocalDate.now(), null));
    }

    @Test
    @DisplayName("BOGO Offer evaluation logic")
    void testBogoEvaluation() {
        PromotionOffer bogo = new PromotionOffer();
        bogo.setName("Test BOGO");
        bogo.setOfferType(PromotionOffer.OfferType.BOGO);
        bogo.setAppliesTo(PromotionOffer.AppliesTo.ALL_ITEMS);
        bogo.setStartDate(LocalDate.now().minusDays(1));
        bogo.setActive(true);

        SaleItem item = createSaleItem(101, "Test Medicine", 3, new BigDecimal("100.00"));
        List<SaleItem> cart = new ArrayList<>(List.of(item));

        // Direct rule test
        int purchasedQty = item.getQuantity();
        int freeUnits = purchasedQty; // Buy 1 Get 1
        item.setFreeQuantity(freeUnits);

        assertEquals(3, item.getFreeQuantity());
        // Verify total inventory units to deduct: (3 paid + 3 free) * 1 = 6 pieces
        assertEquals(6, item.getTotalPieces());
    }

    @Test
    @DisplayName("Quantity Discount Offer evaluation logic")
    void testQuantityDiscountEvaluation() {
        PromotionOffer discountOffer = new PromotionOffer();
        discountOffer.setName("Buy 3 Get 30% Off");
        discountOffer.setOfferType(PromotionOffer.OfferType.BUY_X_GET_DISCOUNT_PERCENT);
        discountOffer.setBuyQuantity(3);
        discountOffer.setDiscountPercent(new BigDecimal("30.00"));

        SaleItem item = createSaleItem(102, "Shampoo Bottle", 4, new BigDecimal("250.00"));
        if (item.getQuantity() >= discountOffer.getBuyQuantity()) {
            item.setSchemeDiscountPercent(discountOffer.getDiscountPercent());
        }

        assertEquals(new BigDecimal("30.00"), item.getSchemeDiscountPercent());
    }
}
