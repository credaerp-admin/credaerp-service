package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Delivery Challan — a non-fiscal dispatch document used in B2B clothing trade
 * to accompany goods sent for approval, job work, or returns.
 * GST is settled on the final tax invoice raised against the challan.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryChallan {

    private int id;
    private String challanNo;

    @Builder.Default
    private LocalDate challanDate = LocalDate.now();

    /** APPROVAL | RETURN | JOB_WORK | OTHER */
    @Builder.Default
    private String challanType = "APPROVAL";

    private Integer customerId;
    private String customerName;
    private String customerGstin;
    private String shipToAddress;

    private String transporterName;
    private String vehicleNo;
    private String lrNo;
    private String dispatchThrough;

    /** DRAFT | DISPATCHED | PARTIALLY_INVOICED | INVOICED | RETURNED | CANCELLED */
    @Builder.Default
    private String status = "DRAFT";

    private Integer saleId;
    private String gstTreatment;
    private String placeOfSupply;

    @Builder.Default
    private BigDecimal totalQty = BigDecimal.ZERO;

    @Builder.Default
    private BigDecimal totalValue = BigDecimal.ZERO;

    private String notes;
    private String createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime printedAt;

    @Builder.Default
    private List<DeliveryChallanItem> items = new ArrayList<>();
}
