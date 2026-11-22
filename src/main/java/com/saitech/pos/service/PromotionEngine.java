package com.saitech.pos.service;

import com.saitech.pos.dao.PromotionDAO;
import com.saitech.pos.model.PromotionOffer;
import com.saitech.pos.model.SaleItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

public class PromotionEngine {
    private static final Logger logger = LoggerFactory.getLogger(PromotionEngine.class);
    private static final PromotionEngine INSTANCE = new PromotionEngine();

    private final PromotionDAO promotionDAO = new PromotionDAO();
    private List<PromotionOffer> cachedOffers = null;
    private LocalDate cacheDate = null;

    private PromotionEngine() {}

    public static PromotionEngine getInstance() {
        return INSTANCE;
    }

    public synchronized void invalidateCache() {
        this.cachedOffers = null;
        this.cacheDate = null;
    }

    private synchronized List<PromotionOffer> getActiveOffers() {
        LocalDate today = LocalDate.now();
        if (cachedOffers == null || !today.equals(cacheDate)) {
            cachedOffers = promotionDAO.getActiveOffers(today);
            cacheDate = today;
        }
        return cachedOffers;
    }

    public static class PromotionResult {
        private final Set<String> appliedOfferNames = new LinkedHashSet<>();
        private int totalFreeQuantity = 0;
        private BigDecimal totalOfferSavings = BigDecimal.ZERO;

        public Set<String> getAppliedOfferNames() {
            return appliedOfferNames;
        }

        public int getTotalFreeQuantity() {
            return totalFreeQuantity;
        }

        public BigDecimal getTotalOfferSavings() {
            return totalOfferSavings;
        }
    }

    /**
     * Evaluates and applies active promotional offers to the list of bill items.
     * Resets previous scheme discounts and free quantities before reapplying,
     * ensuring idempotent cart state after any quantity or item edit.
     */
    public PromotionResult applyPromotions(List<SaleItem> billItems) {
        PromotionResult result = new PromotionResult();
        if (billItems == null || billItems.isEmpty()) {
            return result;
        }

        LocalDate today = LocalDate.now();
        LocalTime now = LocalTime.now();

        List<PromotionOffer> activeOffers = getActiveOffers().stream()
                .filter(o -> o.isCurrentlyValid(today, now))
                .toList();

        if (activeOffers.isEmpty()) {
            // Reset any prior scheme free qty or scheme discounts
            for (SaleItem item : billItems) {
                item.setFreeQuantity(0);
                item.setSchemeDiscountPercent(BigDecimal.ZERO);
            }
            return result;
        }

        for (SaleItem item : billItems) {
            // Reset to prevent cumulative application
            item.setFreeQuantity(0);
            item.setSchemeDiscountPercent(BigDecimal.ZERO);

            for (PromotionOffer offer : activeOffers) {
                if (matchesItem(offer, item)) {
                    applyOfferToItem(offer, item, result);
                    break; // Apply best matching rule
                }
            }
        }

        return result;
    }

    private boolean matchesItem(PromotionOffer offer, SaleItem item) {
        if (offer.getAppliesTo() == null) return false;

        switch (offer.getAppliesTo()) {
            case ALL_ITEMS:
                return true;
            case SPECIFIC_ITEM:
            case CUSTOM_ITEMS:
                return offer.getTargetIds() != null && offer.getTargetIds().contains(item.getItemId());
            case CATEGORY:
                // Category matching if category ID available
                return false;
            case BRAND:
                // Brand matching if brand ID available
                return false;
            default:
                return false;
        }
    }

    private void applyOfferToItem(PromotionOffer offer, SaleItem item, PromotionResult result) {
        int purchasedQty = item.getQuantity();
        if (purchasedQty <= 0) return;

        switch (offer.getOfferType()) {
            case BOGO: {
                // Buy 1 Get 1 Free: For every 1 pack, get 1 free
                int freeUnits = purchasedQty;
                item.setFreeQuantity(freeUnits);
                result.appliedOfferNames.add(offer.getName());
                result.totalFreeQuantity += freeUnits;
                BigDecimal savings = item.getMrp().multiply(BigDecimal.valueOf(freeUnits));
                result.totalOfferSavings = result.totalOfferSavings.add(savings);
                break;
            }
            case BUY_X_GET_Y_FREE: {
                int buyX = Math.max(1, offer.getBuyQuantity());
                int getY = Math.max(1, offer.getGetQuantity());
                int sets = purchasedQty / buyX;
                if (sets > 0) {
                    int freeUnits = sets * getY;
                    item.setFreeQuantity(freeUnits);
                    result.appliedOfferNames.add(offer.getName());
                    result.totalFreeQuantity += freeUnits;
                    BigDecimal savings = item.getMrp().multiply(BigDecimal.valueOf(freeUnits));
                    result.totalOfferSavings = result.totalOfferSavings.add(savings);
                }
                break;
            }
            case BUY_X_GET_DISCOUNT_PERCENT: {
                int buyX = Math.max(1, offer.getBuyQuantity());
                if (purchasedQty >= buyX) {
                    BigDecimal discPct = offer.getDiscountPercent();
                    if (discPct != null && discPct.compareTo(BigDecimal.ZERO) > 0) {
                        item.setSchemeDiscountPercent(discPct);
                        result.appliedOfferNames.add(offer.getName());
                    }
                }
                break;
            }
            case FLAT_DISCOUNT: {
                // Handled via scheme flat or percent
                break;
            }
        }
    }
}
