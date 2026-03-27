package com.saitech.pos.util;

import java.io.File;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.prefs.Preferences;

public final class BackupSettings {
    private static final Preferences PREFS = Preferences.userNodeForPackage(BackupSettings.class).node("backup");

    private static final String KEY_BACKUP_DIR = "backup_dir";
    private static final String KEY_AUTO_ENABLED = "auto_enabled";
    private static final String KEY_SCHEDULE = "schedule";
    private static final String KEY_HOUR = "hour";
    private static final String KEY_MINUTE = "minute";
    private static final String KEY_BACKUP_ON_EXIT = "backup_on_exit";

    private static final String DEFAULT_DIR = System.getProperty("user.home") + File.separator + "ArogyaPOS_Backups";
    private static final String DEFAULT_SCHEDULE = "Daily";
    private static final boolean DEFAULT_AUTO_ENABLED = true;
    private static final boolean DEFAULT_BACKUP_ON_EXIT = false;
    private static final int DEFAULT_HOUR = 2;
    private static final int DEFAULT_MINUTE = 0;

    private BackupSettings() {
    }

    public static String getBackupDirectory() {
        return PREFS.get(KEY_BACKUP_DIR, DEFAULT_DIR);
    }

    public static void setBackupDirectory(String backupDirectory) {
        if (backupDirectory == null || backupDirectory.isBlank()) {
            PREFS.remove(KEY_BACKUP_DIR);
            return;
        }
        PREFS.put(KEY_BACKUP_DIR, backupDirectory.trim());
    }

    public static boolean isAutoBackupEnabled() {
        return PREFS.getBoolean(KEY_AUTO_ENABLED, DEFAULT_AUTO_ENABLED)
                && !"Never".equals(getBackupSchedule());
    }

    public static void setAutoBackupEnabled(boolean enabled) {
        PREFS.putBoolean(KEY_AUTO_ENABLED, enabled);
    }

    public static String getBackupSchedule() {
        return normalizeSchedule(PREFS.get(KEY_SCHEDULE, DEFAULT_SCHEDULE));
    }

    public static void setBackupSchedule(String schedule) {
        PREFS.put(KEY_SCHEDULE, normalizeSchedule(schedule));
    }

    public static int getBackupHour() {
        return clamp(PREFS.getInt(KEY_HOUR, DEFAULT_HOUR), 0, 23);
    }

    public static void setBackupHour(int hour) {
        PREFS.putInt(KEY_HOUR, clamp(hour, 0, 23));
    }

    public static int getBackupMinute() {
        return clamp(PREFS.getInt(KEY_MINUTE, DEFAULT_MINUTE), 0, 59);
    }

    public static void setBackupMinute(int minute) {
        PREFS.putInt(KEY_MINUTE, clamp(minute, 0, 59));
    }

    public static boolean isBackupOnExitEnabled() {
        return PREFS.getBoolean(KEY_BACKUP_ON_EXIT, DEFAULT_BACKUP_ON_EXIT);
    }

    public static void setBackupOnExitEnabled(boolean enabled) {
        PREFS.putBoolean(KEY_BACKUP_ON_EXIT, enabled);
    }

    public static Duration computeNextRunDelay() {
        return computeNextRunDelay(Clock.systemDefaultZone());
    }

    public static LocalDateTime computeNextRunTime() {
        return computeNextRunTime(Clock.systemDefaultZone());
    }

    static Duration computeNextRunDelay(Clock clock) {
        LocalDateTime nextRun = computeNextRunTime(clock);
        if (nextRun == null) {
            return null;
        }

        return Duration.between(LocalDateTime.now(clock), nextRun);
    }

    static LocalDateTime computeNextRunTime(Clock clock) {
        if (!isAutoBackupEnabled()) {
            return null;
        }

        LocalDateTime now = LocalDateTime.now(clock);
        String schedule = getBackupSchedule();
        LocalDateTime nextRun = now.withHour(getBackupHour())
                .withMinute(getBackupMinute())
                .withSecond(0)
                .withNano(0);

        if (!nextRun.isAfter(now)) {
            nextRun = shiftToNextWindow(nextRun, schedule);
        }

        return nextRun;
    }

    public static boolean isCatchUpBackupDue(LocalDateTime lastSuccessfulBackup) {
        return isCatchUpBackupDue(lastSuccessfulBackup, Clock.systemDefaultZone());
    }

    static boolean isCatchUpBackupDue(LocalDateTime lastSuccessfulBackup, Clock clock) {
        if (!isAutoBackupEnabled() || lastSuccessfulBackup == null) {
            return false;
        }

        LocalDateTime now = LocalDateTime.now(clock);
        return !shiftToNextWindow(lastSuccessfulBackup, getBackupSchedule()).isAfter(now);
    }

    private static LocalDateTime shiftToNextWindow(LocalDateTime current, String schedule) {
        return switch (schedule) {
            case "Weekly" -> current.plusWeeks(1);
            case "Monthly" -> current.plusMonths(1);
            case "Never" -> current;
            default -> current.plusDays(1);
        };
    }

    static String normalizeSchedule(String schedule) {
        if (schedule == null) {
            return DEFAULT_SCHEDULE;
        }

        return switch (schedule.trim().toLowerCase(Locale.ROOT)) {
            case "daily" -> "Daily";
            case "weekly" -> "Weekly";
            case "monthly" -> "Monthly";
            case "never" -> "Never";
            default -> DEFAULT_SCHEDULE;
        };
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
