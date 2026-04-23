package com.saitech.pos.model;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class GstPortalImportBatch {
    private int id;
    private int tenantId;
    private String taxPeriod;
    private String importType;
    private String sourceFilename;
    private String sourceChecksum;
    private String status;
    private int totalRows;
    private int importedRows;
    private int errorRows;
    private String errorMessage;
    private Integer importedBy;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
}
