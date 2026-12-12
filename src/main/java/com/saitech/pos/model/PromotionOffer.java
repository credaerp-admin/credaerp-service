package com.saitech.pos.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

public class PromotionOffer {
    public enum OfferType {
        BOGO("Buy 1 Get 1 Free"),
        BUY_X_GET_Y_FREE("Buy X Get Y Free"),
        BUY_X_GET_DISCOUNT_PERCENT("Quantity Discount (%)"),
        FLAT_DISCOUNT("Flat Discount (Rs.)");

        private final String displayName;

        OfferType(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public enum AppliesTo {
        ALL_ITEMS("All Store Items"),
        SPECIFIC_ITEM("Specific Item"),
        CATEGORY("Item Category"),
        BRAND("Brand / Manufacturer"),
        CUSTOM_ITEMS("Custom Item Bundle");

        private final String displayName;

        AppliesTo(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    private int id;
    private String name;
    private String description;
    private OfferType offerType = OfferType.BOGO;
    private AppliesTo appliesTo = AppliesTo.SPECIFIC_ITEM;
    private int buyQuantity = 1;
    private int getQuantity = 1;
    private BigDecimal discountPercent = BigDecimal.ZERO;
    private BigDecimal flatDiscountAmount = BigDecimal.ZERO;
    private BigDecimal minBillAmount = BigDecimal.ZERO;
    private LocalDate startDate;
    private LocalDate endDate;
    private LocalTime startTime;
    private LocalTime endTime;
    private String applicableDays = "ALL";
    private boolean active = true;
    private int priority = 0;
    private boolean stackable = false;
    private int tenantId = 1;

    // Target references: item IDs, category IDs, or brand IDs
    private List<Integer> targetIds = new ArrayList<>();
    private String targetDisplayNames = "";

    public PromotionOffer() {}

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public OfferType getOfferType() { return offerType; }
    public void setOfferType(OfferType offerType) { this.offerType = offerType; }

    public AppliesTo getAppliesTo() { return appliesTo; }
    public void setAppliesTo(AppliesTo appliesTo) { this.appliesTo = appliesTo; }

    public int getBuyQuantity() { return buyQuantity; }
    public void setBuyQuantity(int buyQuantity) { this.buyQuantity = buyQuantity; }

    public int getGetQuantity() { return getQuantity; }
    public void setGetQuantity(int getQuantity) { this.getQuantity = getQuantity; }

    public BigDecimal getDiscountPercent() { return discountPercent; }
    public void setDiscountPercent(BigDecimal discountPercent) { this.discountPercent = discountPercent; }

    public BigDecimal getFlatDiscountAmount() { return flatDiscountAmount; }
    public void setFlatDiscountAmount(BigDecimal flatDiscountAmount) { this.flatDiscountAmount = flatDiscountAmount; }

    public BigDecimal getMinBillAmount() { return minBillAmount; }
    public void setMinBillAmount(BigDecimal minBillAmount) { this.minBillAmount = minBillAmount; }

    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }

    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }

    public LocalTime getStartTime() { return startTime; }
    public void setStartTime(LocalTime startTime) { this.startTime = startTime; }

    public LocalTime getEndTime() { return endTime; }
    public void setEndTime(LocalTime endTime) { this.endTime = endTime; }

    public String getApplicableDays() { return applicableDays; }
    public void setApplicableDays(String applicableDays) { this.applicableDays = applicableDays; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }

    public boolean isStackable() { return stackable; }
    public void setStackable(boolean stackable) { this.stackable = stackable; }

    public int getTenantId() { return tenantId; }
    public void setTenantId(int tenantId) { this.tenantId = tenantId; }

    public List<Integer> getTargetIds() { return targetIds; }
    public void setTargetIds(List<Integer> targetIds) { this.targetIds = targetIds != null ? targetIds : new ArrayList<>(); }

    public String getTargetDisplayNames() { return targetDisplayNames; }
    public void setTargetDisplayNames(String targetDisplayNames) { this.targetDisplayNames = targetDisplayNames; }

    public String getRuleSummary() {
        StringBuilder sb = new StringBuilder();
        if (offerType != null) {
            switch (offerType) {
                case BOGO -> sb.append("Buy 1 Get 1 Free");
                case BUY_X_GET_Y_FREE -> sb.append("Buy ").append(Math.max(1, buyQuantity))
                        .append(" Get ").append(Math.max(1, getQuantity)).append(" Free");
                case BUY_X_GET_DISCOUNT_PERCENT -> sb.append("Buy ").append(Math.max(1, buyQuantity))
                        .append("+ Get ").append(discountPercent != null ? discountPercent.stripTrailingZeros().toPlainString() : "0")
                        .append("% Off");
                case FLAT_DISCOUNT -> sb.append("Flat Rs. ")
                        .append(flatDiscountAmount != null ? flatDiscountAmount.stripTrailingZeros().toPlainString() : "0")
                        .append(" Off");
            }
        }
        if (minBillAmount != null && minBillAmount.compareTo(BigDecimal.ZERO) > 0) {
            sb.append(" (Min Bill Rs. ").append(minBillAmount.stripTrailingZeros().toPlainString()).append(")");
        }
        return sb.toString();
    }

    public boolean isCurrentlyValid(LocalDate currentDate, LocalTime currentTime) {
        if (!active) return false;
        if (currentDate != null) {
            if (startDate != null && currentDate.isBefore(startDate)) return false;
            if (endDate != null && currentDate.isAfter(endDate)) return false;
        }

        if (currentTime != null && (startTime != null || endTime != null)) {
            if (startTime != null && endTime != null && !startTime.isAfter(endTime)) {
                if (currentTime.isBefore(startTime) || currentTime.isAfter(endTime)) return false;
            } else if (startTime != null && endTime != null) {
                // Overnight window (e.g., 21:00 -> 02:00)
                if (currentTime.isBefore(startTime) && currentTime.isAfter(endTime)) return false;
            } else {
                if (startTime != null && currentTime.isBefore(startTime)) return false;
                if (endTime != null && currentTime.isAfter(endTime)) return false;
            }
        }

        if (currentDate != null && applicableDays != null && !applicableDays.isBlank()
                && !"ALL".equalsIgnoreCase(applicableDays)) {
            String dayOfWeek = currentDate.getDayOfWeek().name().substring(0, 3).toUpperCase();
            if (!applicableDays.toUpperCase().contains(dayOfWeek)) {
                return false;
            }
        }

        return true;
    }
}
