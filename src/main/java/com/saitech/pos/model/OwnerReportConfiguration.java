package com.saitech.pos.model;

import lombok.Data;

@Data
public class OwnerReportConfiguration {
    private int id;
    private boolean enabled;
    private String smtpHost = "";
    private int smtpPort = 587;
    private String smtpUsername = "";
    private String smtpPassword = "";
    private String smtpFrom = "";
    private String recipient = "";
    private int reportHour = 6;
    private int reportMinute = 15;
    private boolean passwordConfigured;
}
