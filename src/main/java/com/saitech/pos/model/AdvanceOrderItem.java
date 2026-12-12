package com.saitech.pos.model;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Represents a single medicine line in an AdvanceOrder.
 *
 * Item Status Values:
 *   PENDING | IN_STOCK | RESERVED | PROCUREMENT_NEEDED
 *   AWAITING_PROCUREMENT | PROCURED | CONVERTED | CANCELLED
 */
@Data
@NoArgsConstructor
public class AdvanceOrderItem {

    // ── Identity ──────────────────────────────────────────────────────────
    private int id;
    private int advanceOrderId;

    // ── Medicine Info ─────────────────────────────────────────────────────
    private int itemId;
    private String itemName;
    private String genericName;
    private Integer variantId;
    private String variantName;

    // ── Quantities ────────────────────────────────────────────────────────
    private int quantity;                   // Ordered quantity
    private int reservedQuantity;           // Stock locked for this order
    private int procuredQuantity;           // Qty arrived via procurement

    // ── Pricing ───────────────────────────────────────────────────────────
    private BigDecimal unitMrp = BigDecimal.ZERO;

    // ── Status ────────────────────────────────────────────────────────────
    private String itemStatus;             // See lifecycle above

    // ── Procurement Link ─────────────────────────────────────────────────
    private Integer shortageId;            // FK to shortage table (if created)

    // ── Misc ──────────────────────────────────────────────────────────────
    private String notes;
    private LocalDateTime createdAt;
    private List<AdvanceOrderProcurementReceipt> procurementReceipts = new ArrayList<>();

    // ── Transient — loaded for display ───────────────────────────────────
    private transient int availableStock;  // current_stock from item table at display time
    private transient boolean stockChecked;

    // ── Display Helpers ───────────────────────────────────────────────────

    public String getItemStatusDisplay() {
        if (itemStatus == null) return "⬜ Pending";
        return switch (itemStatus) {
            case "PENDING"               -> "⬜ Pending";
            case "IN_STOCK"              -> "🟢 In Stock";
            case "RESERVED"              -> "🔒 Reserved";
            case "PROCUREMENT_NEEDED"    -> "🔴 Needs Procurement";
            case "AWAITING_PROCUREMENT"  -> "🔵 Awaiting Stock";
            case "PROCURED"              -> "📦 Procured";
            case "CONVERTED"             -> "✔️ Converted";
            case "CANCELLED"             -> "❌ Cancelled";
            default                      -> itemStatus;
        };
    }

    /** Outstanding quantity still needed (ordered minus already reserved+procured). */
    public int getOutstandingQuantity() {
        return Math.max(0, quantity - getFulfilledQuantity());
    }

    public int getFulfilledQuantity() {
        return Math.max(reservedQuantity, procuredQuantity);
    }

    public boolean isNeedsProcurement() {
        return "PROCUREMENT_NEEDED".equals(itemStatus) || "AWAITING_PROCUREMENT".equals(itemStatus);
    }

    public boolean isActive() {
        return itemStatus != null &&
                !itemStatus.equals("CANCELLED") &&
                !itemStatus.equals("CONVERTED");
    }
}
