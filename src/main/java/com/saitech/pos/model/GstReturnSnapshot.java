package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GstReturnSnapshot {
    private int id;
    private int tenantId;
    private String gstin;
    private String period; // MMYYYY
    private String type; // GSTR1, GSTR3B
    private String jsonData;
    private String status; // DRAFT, FILED
    private LocalDateTime createdAt;
}
