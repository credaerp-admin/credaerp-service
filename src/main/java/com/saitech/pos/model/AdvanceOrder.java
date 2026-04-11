package com.saitech.pos.model;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Represents a customer's advance medicine order in ArogyaPOS.
 *
 * Status Lifecycle:
 *   PENDING → STOCK_AVAILABLE → READY_FOR_PICKUP → CONVERTED
 *           → PROCUREMENT_NEEDED → AWAITING_PROCUREMENT → READY_FOR_PICKUP
 *           → PARTIALLY_READY (mixed stock)
 *   Any active status → CANCELLED | EXPIRED
 */
@Data
@NoArgsConstructor
public class AdvanceOrder {

    // ── Identity ────────────────────────────────────────────────────────
    private int id;
    private String orderNo;

    // ── Customer Info ────────────────────────────────────────────────────
    private int customerId;
    private String customerName;
    private String customerPhone;

    // ── Prescription / Clinical ──────────────────────────────────────────
    private String doctorName;
    private String prescriptionNo;

    // ── Order Details ─────────────────────────────────────────────────────
    private LocalDate requiredByDate;
    private String notes;
    private String status;                               // See lifecycle above

    // ── Financials ────────────────────────────────────────────────────────
    private BigDecimal estimatedTotalAmount = BigDecimal.ZERO;
    private BigDecimal advanceAmountPaid = BigDecimal.ZERO;
    private String paymentMode;

    // ── Fulfillment Link ─────────────────────────────────────────────────
    private Integer convertedSaleId;                     // FK to sales_invoice

    // ── Audit ─────────────────────────────────────────────────────────────
    private int createdBy;
    private String createdByUsername;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime refundDate;

    // ── Items (eager-loaded when needed) ─────────────────────────────────
    private List<AdvanceOrderItem> items = new ArrayList<>();

    // ── Computed display helpers ──────────────────────────────────────────

    /** Returns a human-readable status label with emoji for UI display. */
    public String getStatusDisplay() {
        if (status == null) return "⬜ Unknown";
        return switch (status) {
            case "PENDING"             -> "🟡 Pending";
            case "STOCK_AVAILABLE"     -> "🟢 Stock Available";
            case "PROCUREMENT_NEEDED"  -> "🔴 Procurement Needed";
            case "AWAITING_PROCUREMENT"-> "🔵 Awaiting Procurement";
            case "PARTIALLY_READY"     -> "🟠 Partially Ready";
            case "READY_FOR_PICKUP"    -> "✅ Ready for Pickup";
            case "CONVERTED"           -> "✔️ Converted";
            case "PARTIALLY_CONVERTED" -> "◑ Partially Converted";
            case "CANCELLED"           -> "❌ Cancelled";
            case "EXPIRED"             -> "⏰ Expired";
            default                    -> status;
        };
    }

    /** Returns the CSS style-class suffix for status badge coloring. */
    public String getStatusStyleClass() {
        if (status == null) return "ao-status-pending";
        return switch (status) {
            case "PENDING"             -> "ao-status-pending";
            case "STOCK_AVAILABLE"     -> "ao-status-ready";
            case "PROCUREMENT_NEEDED"  -> "ao-status-procurement";
            case "AWAITING_PROCUREMENT"-> "ao-status-procurement";
            case "PARTIALLY_READY"     -> "ao-status-partial";
            case "READY_FOR_PICKUP"    -> "ao-status-ready";
            case "CONVERTED",
                 "PARTIALLY_CONVERTED" -> "ao-status-converted";
            case "CANCELLED"           -> "ao-status-cancelled";
            case "EXPIRED"             -> "ao-status-expired";
            default                    -> "ao-status-pending";
        };
    }

    /** True when the order can still be acted upon. */
    public boolean isActive() {
        return status != null &&
                !status.equals("CANCELLED") &&
                !status.equals("EXPIRED") &&
                !status.equals("CONVERTED");
    }

    /** True when items can now be handed to the customer. */
    public boolean isReadyForConversion() {
        return "READY_FOR_PICKUP".equals(status) ||
               "STOCK_AVAILABLE".equals(status);
    }
}
