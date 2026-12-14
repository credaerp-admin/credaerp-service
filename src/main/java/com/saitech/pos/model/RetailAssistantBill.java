package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Business-neutral provisional sale captured by an Assistant device.
 *
 * <p>This is not an invoice and must never directly post inventory, GST, or
 * accounting entries. The desktop converts it through the existing sale flow
 * after owner review.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RetailAssistantBill {
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_CLAIMED = "CLAIMED";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_CANCELLED = "CANCELLED";
    public static final String STATUS_RETRY = "RETRY";

    @Builder.Default
    private UUID requestId = UUID.randomUUID();
    private int tenantId;
    private UUID cloudTenantKey;
    private String deviceId;
    private String assistantUserId;
    private String assistantEmail;
    private String customerName;
    private String customerPhone;
    @Builder.Default
    private String status = STATUS_PENDING;
    @Builder.Default
    private BigDecimal subtotal = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal discountAmount = BigDecimal.ZERO;
    /** Fixed discount for the whole basket; line discounts remain on each line. */
    @Builder.Default
    private BigDecimal basketDiscountAmount = BigDecimal.ZERO;
    @Builder.Default
    private BigDecimal netAmount = BigDecimal.ZERO;
    private String notes;
    private String localInvoiceNo;
    private Integer localInvoiceId;
    private String lastError;
    private boolean cloudAcknowledged;
    private LocalDateTime capturedAt;
    private LocalDateTime claimedAt;
    private LocalDateTime processedAt;

    @Builder.Default
    private List<RetailAssistantBillLine> lines = new ArrayList<>();
}
