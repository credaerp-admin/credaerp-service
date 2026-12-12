package com.saitech.pos.service;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.PromotionDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.PromotionOffer;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.util.PharmacyQuantityUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class PromotionEngine {
    private static final Logger logger = LoggerFactory.getLogger(PromotionEngine.class);
    private static final PromotionEngine INSTANCE = new PromotionEngine();

    private final PromotionDAO promotionDAO = new PromotionDAO();
    private final Map<Integer, TenantOfferCache> cacheByTenant = new ConcurrentHashMap<>();

    private record TenantOfferCache(LocalDate date, List<PromotionOffer> offers) {}

    private PromotionEngine() {}

    public static PromotionEngine getInstance() {
        return INSTANCE;
    }

    public void invalidateCache() {
        cacheByTenant.clear();
    }

    public void invalidateTenantCache(int tenantId) {
        cacheByTenant.remove(tenantId);
    }

    private List<PromotionOffer> getActiveOffers(LocalDate forDate) {
        LocalDate targetDate = forDate != null ? forDate : LocalDate.now();
        int tenantId = TenantContext.getCurrentTenantId();
        TenantOfferCache cached = cacheByTenant.get(tenantId);
        if (cached == null || !targetDate.equals(cached.date())) {
            List<PromotionOffer> loaded = promotionDAO.getActiveOffers(targetDate);
            cached = new TenantOfferCache(targetDate, loaded != null ? loaded : List.of());
            cacheByTenant.put(tenantId, cached);
        }
        return cached.offers();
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

        public String getFormattedSummary() {
            return appliedOfferNames.isEmpty() ? "" : String.join(", ", appliedOfferNames);
        }
    }

    /**
     * Evaluates active promotional offers using current date and time.
     */
    public PromotionResult applyPromotions(List<SaleItem> billItems) {
        return applyPromotions(billItems, LocalDate.now(), LocalTime.now());
    }

    /**
     * Evaluates active promotional offers against a specific invoice effective date/time
     * (supports backdated POS billing as well as deterministic testing).
     */
    public PromotionResult applyPromotions(List<SaleItem> billItems, LocalDate effectiveDate, LocalTime effectiveTime) {
        LocalDate evalDate = effectiveDate != null ? effectiveDate : LocalDate.now();
        LocalTime evalTime = effectiveTime != null ? effectiveTime : LocalTime.now();
        List<PromotionOffer> candidateOffers = billItems == null || billItems.isEmpty()
                ? List.of()
                : getActiveOffers(evalDate);
        return applyPromotions(billItems, candidateOffers, evalDate, evalTime);
    }

    /**
     * Pure/deterministic evaluation overload accepting explicit offers and timestamp.
     */
    public PromotionResult applyPromotions(List<SaleItem> billItems,
                                           List<PromotionOffer> offers,
                                           LocalDate effectiveDate,
                                           LocalTime effectiveTime) {
        PromotionResult result = new PromotionResult();
        if (billItems == null || billItems.isEmpty()) {
            return result;
        }

        LocalDate evalDate = effectiveDate != null ? effectiveDate : LocalDate.now();
        LocalTime evalTime = effectiveTime != null ? effectiveTime : LocalTime.now();

        // Reset all prior scheme/promo values so repeated cart edits remain strictly idempotent
        for (SaleItem item : billItems) {
            item.setFreeQuantity(0);
            item.setSchemeDiscountPercent(BigDecimal.ZERO);
            item.setFlatDiscount(BigDecimal.ZERO);
            item.setPromotionOfferId(null);
            item.setPromotionName(null);
            item.setPromotionDiscountAmount(BigDecimal.ZERO);
        }

        if (offers == null || offers.isEmpty()) {
            return result;
        }

        BigDecimal grossBillAmount = computeGrossTotal(billItems);
        List<PromotionOffer> activeOffers = offers.stream()
                .filter(Objects::nonNull)
                .filter(o -> o.isCurrentlyValid(evalDate, evalTime))
                .filter(o -> o.getMinBillAmount() == null
                        || o.getMinBillAmount().compareTo(BigDecimal.ZERO) <= 0
                        || grossBillAmount.compareTo(o.getMinBillAmount()) >= 0)
                .sorted(Comparator.comparingInt(PromotionOffer::getPriority).reversed()
                        .thenComparingInt(PromotionOffer::getId))
                .toList();

        if (activeOffers.isEmpty()) {
            return result;
        }

        Map<Integer, Item> itemCache = new HashMap<>();
        Set<SaleItem> lockedItems = Collections.newSetFromMap(new IdentityHashMap<>());

        for (PromotionOffer offer : activeOffers) {
            if (offer.getOfferType() == PromotionOffer.OfferType.FLAT_DISCOUNT
                    && (offer.getAppliesTo() == PromotionOffer.AppliesTo.ALL_ITEMS
                    || (offer.getMinBillAmount() != null && offer.getMinBillAmount().compareTo(BigDecimal.ZERO) > 0))) {
                List<SaleItem> eligible = new ArrayList<>();
                for (SaleItem item : billItems) {
                    if (!offer.isStackable() && lockedItems.contains(item)) continue;
                    if (matchesItem(offer, item, itemCache)) {
                        eligible.add(item);
                    }
                }
                if (!eligible.isEmpty() && applyFlatCartOffer(offer, eligible, result)) {
                    if (!offer.isStackable()) {
                        lockedItems.addAll(eligible);
                    }
                }
                continue;
            }

            // Group matching items by parent itemId so multiple Size/Color variants of the same item aggregate
            Map<Integer, List<SaleItem>> groupedByItemId = new LinkedHashMap<>();
            for (SaleItem item : billItems) {
                if (!offer.isStackable() && lockedItems.contains(item)) continue;
                if (matchesItem(offer, item, itemCache)) {
                    groupedByItemId.computeIfAbsent(item.getItemId(), k -> new ArrayList<>()).add(item);
                }
            }

            for (List<SaleItem> group : groupedByItemId.values()) {
                if (applyOfferToGroup(offer, group, result) && !offer.isStackable()) {
                    lockedItems.addAll(group);
                }
            }
        }

        return result;
    }

    private BigDecimal computeGrossTotal(List<SaleItem> billItems) {
        BigDecimal total = BigDecimal.ZERO;
        for (SaleItem item : billItems) {
            total = total.add(computeLineGross(item));
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal computeEffectivePacks(SaleItem item) {
        if (item == null) return BigDecimal.ZERO;
        return PharmacyQuantityUtil.computeEffectivePackCount(
                item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio());
    }

    private static BigDecimal computeLineGross(SaleItem item) {
        if (item == null || item.getMrp() == null) return BigDecimal.ZERO;
        return item.getMrp().multiply(computeEffectivePacks(item));
    }

    private boolean matchesItem(PromotionOffer offer, SaleItem item, Map<Integer, Item> itemCache) {
        if (offer.getAppliesTo() == null) return false;

        switch (offer.getAppliesTo()) {
            case ALL_ITEMS:
                return true;
            case SPECIFIC_ITEM:
            case CUSTOM_ITEMS:
                return offer.getTargetIds() != null && offer.getTargetIds().contains(item.getItemId());
            case CATEGORY: {
                if (offer.getTargetIds() == null || offer.getTargetIds().isEmpty()) return false;
                Item dbItem = resolveItemCached(item.getItemId(), itemCache);
                return dbItem != null && dbItem.getCategoryId() > 0 && offer.getTargetIds().contains(dbItem.getCategoryId());
            }
            case BRAND: {
                if (offer.getTargetIds() == null || offer.getTargetIds().isEmpty()) return false;
                Item dbItem = resolveItemCached(item.getItemId(), itemCache);
                return dbItem != null && dbItem.getBrandId() > 0 && offer.getTargetIds().contains(dbItem.getBrandId());
            }
            default:
                return false;
        }
    }

    private Item resolveItemCached(int itemId, Map<Integer, Item> cache) {
        if (itemId <= 0) return null;
        if (cache.containsKey(itemId)) return cache.get(itemId);
        try {
            Item loaded = new ItemDAO().getItemById(itemId);
            cache.put(itemId, loaded);
            return loaded;
        } catch (Exception e) {
            cache.put(itemId, null);
            return null;
        }
    }

    private boolean applyFlatCartOffer(PromotionOffer offer, List<SaleItem> eligibleItems, PromotionResult result) {
        BigDecimal flatAmt = offer.getFlatDiscountAmount();
        if (flatAmt == null || flatAmt.compareTo(BigDecimal.ZERO) <= 0) return false;

        BigDecimal eligibleGross = BigDecimal.ZERO;
        for (SaleItem item : eligibleItems) {
            eligibleGross = eligibleGross.add(computeLineGross(item));
        }
        if (eligibleGross.compareTo(BigDecimal.ZERO) <= 0) return false;

        BigDecimal totalDiscountToAllocate = flatAmt.min(eligibleGross).setScale(2, RoundingMode.HALF_UP);
        if (totalDiscountToAllocate.compareTo(BigDecimal.ZERO) <= 0) return false;

        allocateFlatDiscountProportionally(offer, eligibleItems, eligibleGross, totalDiscountToAllocate, result);
        return true;
    }

    private void allocateFlatDiscountProportionally(PromotionOffer offer,
                                                    List<SaleItem> items,
                                                    BigDecimal groupGross,
                                                    BigDecimal totalDiscount,
                                                    PromotionResult result) {
        BigDecimal remaining = totalDiscount;
        for (int i = 0; i < items.size(); i++) {
            SaleItem item = items.get(i);
            BigDecimal lineGross = computeLineGross(item);
            if (lineGross.compareTo(BigDecimal.ZERO) <= 0) continue;

            BigDecimal lineShare;
            if (i == items.size() - 1) {
                lineShare = remaining.min(lineGross).setScale(2, RoundingMode.HALF_UP);
            } else {
                lineShare = totalDiscount.multiply(lineGross)
                        .divide(groupGross, 2, RoundingMode.HALF_UP)
                        .min(lineGross)
                        .min(remaining);
            }
            remaining = remaining.subtract(lineShare);

            if (lineShare.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal existingFlat = item.getFlatDiscount() != null ? item.getFlatDiscount() : BigDecimal.ZERO;
                BigDecimal newFlat = existingFlat.add(lineShare).min(lineGross).setScale(2, RoundingMode.HALF_UP);
                BigDecimal added = newFlat.subtract(existingFlat);
                item.setFlatDiscount(newFlat);
                recordAttribution(item, offer, added);
                result.totalOfferSavings = result.totalOfferSavings.add(added);
            }
        }
        result.appliedOfferNames.add(offer.getName());
    }

    boolean applyOfferToGroup(PromotionOffer offer, List<SaleItem> group, PromotionResult result) {
        if (group == null || group.isEmpty()) return false;
        int totalIntegerPacks = group.stream().mapToInt(SaleItem::getQuantity).sum();
        BigDecimal totalEffectivePacks = group.stream()
                .map(PromotionEngine::computeEffectivePacks)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (totalEffectivePacks.compareTo(BigDecimal.ZERO) <= 0) return false;

        switch (offer.getOfferType()) {
            case BOGO: {
                if (totalIntegerPacks <= 0) return false;
                boolean anyApplied = false;
                for (SaleItem item : group) {
                    int freeUnits = Math.max(0, item.getQuantity());
                    if (freeUnits > 0) {
                        int existingFree = Math.max(0, item.getFreeQuantity());
                        item.setFreeQuantity(existingFree + freeUnits);
                        result.totalFreeQuantity += freeUnits;
                        BigDecimal unitRate = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
                        BigDecimal savings = unitRate.multiply(BigDecimal.valueOf(freeUnits));
                        result.totalOfferSavings = result.totalOfferSavings.add(savings);
                        recordAttribution(item, offer, savings);
                        anyApplied = true;
                    }
                }
                if (anyApplied) {
                    result.appliedOfferNames.add(offer.getName());
                }
                return anyApplied;
            }
            case BUY_X_GET_Y_FREE: {
                int buyX = Math.max(1, offer.getBuyQuantity());
                int getY = Math.max(1, offer.getGetQuantity());
                int sets = totalIntegerPacks / buyX;
                if (sets <= 0) return false;
                int freeUnits = sets * getY;
                assignFreeUnitsStockAware(offer, group, freeUnits, result);
                result.appliedOfferNames.add(offer.getName());
                return true;
            }
            case BUY_X_GET_DISCOUNT_PERCENT: {
                int buyX = Math.max(1, offer.getBuyQuantity());
                if (totalEffectivePacks.compareTo(BigDecimal.valueOf(buyX)) < 0) {
                    return false;
                }
                BigDecimal discPct = offer.getDiscountPercent();
                if (discPct == null || discPct.compareTo(BigDecimal.ZERO) <= 0) {
                    return false;
                }
                boolean anyApplied = false;
                for (SaleItem item : group) {
                    BigDecimal currentScheme = item.getSchemeDiscountPercent() != null
                            ? item.getSchemeDiscountPercent() : BigDecimal.ZERO;
                    BigDecimal effectivePct = currentScheme.max(discPct);
                    item.setSchemeDiscountPercent(effectivePct);
                    BigDecimal lineGross = computeLineGross(item);
                    BigDecimal pctSavings = lineGross.multiply(discPct)
                            .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                    recordAttribution(item, offer, pctSavings);
                    result.totalOfferSavings = result.totalOfferSavings.add(pctSavings);
                    anyApplied = true;
                }
                if (anyApplied) {
                    result.appliedOfferNames.add(offer.getName());
                }
                return anyApplied;
            }
            case FLAT_DISCOUNT: {
                BigDecimal flatAmt = offer.getFlatDiscountAmount();
                if (flatAmt == null || flatAmt.compareTo(BigDecimal.ZERO) <= 0) {
                    return false;
                }
                int buyX = Math.max(1, offer.getBuyQuantity());
                BigDecimal groupGross = group.stream()
                        .map(PromotionEngine::computeLineGross)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                if (groupGross.compareTo(BigDecimal.ZERO) <= 0) return false;

                BigDecimal totalDiscount;
                if (buyX > 1) {
                    int sets = totalEffectivePacks.divide(BigDecimal.valueOf(buyX), 0, RoundingMode.DOWN).intValue();
                    if (sets <= 0) return false;
                    totalDiscount = flatAmt.multiply(BigDecimal.valueOf(sets));
                } else {
                    totalDiscount = flatAmt.multiply(totalEffectivePacks);
                }
                totalDiscount = totalDiscount.min(groupGross).setScale(2, RoundingMode.HALF_UP);
                if (totalDiscount.compareTo(BigDecimal.ZERO) <= 0) return false;

                allocateFlatDiscountProportionally(offer, group, groupGross, totalDiscount, result);
                return true;
            }
            default:
                return false;
        }
    }

    private void assignFreeUnitsStockAware(PromotionOffer offer,
                                           List<SaleItem> group,
                                           int freeUnitsToAssign,
                                           PromotionResult result) {
        if (freeUnitsToAssign <= 0 || group.isEmpty()) return;

        int remaining = freeUnitsToAssign;
        // Pass 1 (from last variant to first): assign within available stock headroom when known
        for (int i = group.size() - 1; i >= 0 && remaining > 0; i--) {
            SaleItem row = group.get(i);
            int avail = row.getAvailableQuantity();
            if (avail > 0 && avail < Integer.MAX_VALUE) {
                int ratio = Math.max(1, row.getUnitRatio() != null ? row.getUnitRatio().intValue() : 1);
                int usedPieces = row.getTotalPieces();
                int headroomPacks = Math.max(0, (avail - usedPieces) / ratio);
                if (headroomPacks > 0) {
                    int assign = Math.min(remaining, headroomPacks);
                    applyFreeToRow(offer, row, assign, result);
                    remaining -= assign;
                }
            } else {
                // Non-batch / unlimited stock row can absorb all remaining free units
                applyFreeToRow(offer, row, remaining, result);
                remaining = 0;
            }
        }
        // Pass 2: if total batch/variant stock across rows is lower than freeUnits, place residual on last row
        // so POS validateCurrentBillStock() catches and alerts the cashier cleanly.
        if (remaining > 0) {
            applyFreeToRow(offer, group.get(group.size() - 1), remaining, result);
        }
    }

    private void applyFreeToRow(PromotionOffer offer, SaleItem row, int freeUnits, PromotionResult result) {
        int existingFree = Math.max(0, row.getFreeQuantity());
        row.setFreeQuantity(existingFree + freeUnits);
        result.totalFreeQuantity += freeUnits;
        BigDecimal unitRate = row.getMrp() != null ? row.getMrp() : BigDecimal.ZERO;
        BigDecimal savings = unitRate.multiply(BigDecimal.valueOf(freeUnits));
        result.totalOfferSavings = result.totalOfferSavings.add(savings);
        recordAttribution(row, offer, savings);
    }

    private void recordAttribution(SaleItem item, PromotionOffer offer, BigDecimal savingsAdded) {
        if (offer.getId() > 0 && item.getPromotionOfferId() == null) {
            item.setPromotionOfferId(offer.getId());
        }
        if (offer.getName() != null && !offer.getName().isBlank()) {
            if (item.getPromotionName() == null || item.getPromotionName().isBlank()) {
                item.setPromotionName(offer.getName());
            } else if (!item.getPromotionName().contains(offer.getName())) {
                item.setPromotionName(item.getPromotionName() + " + " + offer.getName());
            }
        }
        if (savingsAdded != null && savingsAdded.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal prev = item.getPromotionDiscountAmount() != null
                    ? item.getPromotionDiscountAmount() : BigDecimal.ZERO;
            item.setPromotionDiscountAmount(prev.add(savingsAdded).setScale(2, RoundingMode.HALF_UP));
        }
    }
}
