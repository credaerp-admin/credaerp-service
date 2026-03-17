package com.saitech.pos.model;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class AuditLog {
    private long id;
    private String tableName;
    private int recordId;
    private String action;
    private String oldValues;
    private String newValues;
    private String description;
    private int userId;
    private String username;
    private LocalDateTime createdAt;
}
