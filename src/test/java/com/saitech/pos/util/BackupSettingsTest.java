package com.saitech.pos.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class BackupSettingsTest {

    @AfterEach
    void resetDefaults() {
        BackupSettings.setBackupDirectory("");
        BackupSettings.setAutoBackupEnabled(true);
        BackupSettings.setBackupSchedule("Daily");
        BackupSettings.setBackupHour(2);
        BackupSettings.setBackupMinute(0);
        BackupSettings.setBackupOnExitEnabled(false);
    }

    @Test
    void storesAndLoadsBackupPreferences() {
        BackupSettings.setBackupDirectory("/tmp/arogya-backups");
        BackupSettings.setAutoBackupEnabled(true);
        BackupSettings.setBackupSchedule("Weekly");
        BackupSettings.setBackupHour(23);
        BackupSettings.setBackupMinute(45);
        BackupSettings.setBackupOnExitEnabled(true);

        assertEquals("/tmp/arogya-backups", BackupSettings.getBackupDirectory());
        assertEquals("Weekly", BackupSettings.getBackupSchedule());
        assertEquals(23, BackupSettings.getBackupHour());
        assertEquals(45, BackupSettings.getBackupMinute());
        assertEquals(true, BackupSettings.isBackupOnExitEnabled());
    }

    @Test
    void computeNextRunDelayUsesConfiguredTimeWindow() {
        BackupSettings.setAutoBackupEnabled(true);
        BackupSettings.setBackupSchedule("Daily");
        BackupSettings.setBackupHour(3);
        BackupSettings.setBackupMinute(15);

        Clock clock = Clock.fixed(Instant.parse("2026-03-21T20:00:00Z"), ZoneId.of("UTC"));
        Duration delay = BackupSettings.computeNextRunDelay(clock);

        assertNotNull(delay);
        assertEquals(Duration.ofHours(7).plusMinutes(15), delay);
    }

    @Test
    void autoBackupDisablesWhenScheduleIsNever() {
        BackupSettings.setAutoBackupEnabled(true);
        BackupSettings.setBackupSchedule("Never");

        assertFalse(BackupSettings.isAutoBackupEnabled());
        assertEquals(null, BackupSettings.computeNextRunDelay());
    }
}
