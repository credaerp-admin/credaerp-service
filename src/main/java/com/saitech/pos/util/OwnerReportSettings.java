package com.saitech.pos.util;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** SMTP/report settings. Secrets are read only from system properties/env vars. */
public final class OwnerReportSettings {
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private OwnerReportSettings() {}

    private static String value(String key, String fallback) {
        String v = System.getProperty(key);
        if (v == null || v.isBlank()) v = System.getenv(key.toUpperCase().replace('.', '_'));
        return v == null || v.isBlank() ? fallback : v.trim();
    }
    private static int integer(String key, int fallback) {
        try { return Integer.parseInt(value(key, String.valueOf(fallback))); }
        catch (NumberFormatException e) { return fallback; }
    }
    private static com.saitech.pos.model.OwnerReportConfiguration db() {
        try { return new com.saitech.pos.dao.OwnerReportSettingsDAO().get(); }
        catch (RuntimeException e) { return new com.saitech.pos.model.OwnerReportConfiguration(); }
    }
    private static String text(String v) { return v == null ? "" : v; }
    public static boolean enabled() { var c=db(); return Boolean.parseBoolean(value("owner.report.enabled", String.valueOf(c.isEnabled()))); }
    public static String host() { return value("owner.report.smtp.host", text(db().getSmtpHost())); }
    public static int port() { return integer("owner.report.smtp.port", db().getSmtpPort()); }
    public static String username() { return value("owner.report.smtp.username", text(db().getSmtpUsername())); }
    public static String password() { return value("owner.report.smtp.password", text(db().getSmtpPassword())); }
    public static String from() { String from=text(db().getSmtpFrom()); return value("owner.report.smtp.from", from.isBlank() ? username() : from); }
    public static String senderName() { return value("owner.report.smtp.senderName", "CredaERP"); }
    public static String recipientOverride() { return value("owner.report.recipient", text(db().getRecipient())); }
    public static int reportHour() { return Math.max(0, Math.min(23, integer("owner.report.hour", db().getReportHour()))); }
    public static int reportMinute() { return Math.max(0, Math.min(59, integer("owner.report.minute", db().getReportMinute()))); }
    public static Path artifactDirectory() { return Path.of(value("owner.report.artifact.dir", Constants.getAppHome() + "/owner-reports")); }
    public static int retentionDays() { return Math.max(1, integer("owner.report.retention.days", 30)); }
    public static int maxAttachmentMb() { return Math.max(1, integer("owner.report.max.attachment.mb", 20)); }
    public static Duration retryDelay(int retry) { return Duration.ofMinutes(Math.min(60, Math.max(1, 1 << Math.min(retry, 6)))); }
    public static List<String> recipients(String companyEmail) {
        String configured = recipientOverride();
        if (configured.isBlank()) configured = companyEmail == null ? "" : companyEmail;
        return Arrays.stream(configured.split(","))
                .map(String::trim).filter(s -> !s.isBlank()).filter(s -> EMAIL.matcher(s).matches()).distinct().toList();
    }
}
