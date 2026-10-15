package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.dao.OwnerReportDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.DayClosure;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.OwnerReportSettings;
import com.saitech.pos.util.TenantContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Background scheduler for owner reports.
 * Triggers scheduled provisional reports when shifts are unclosed past the configured time,
 * and processes any pending outbox deliveries.
 */
public final class OwnerReportScheduler {
    private static final Logger log = LoggerFactory.getLogger(OwnerReportScheduler.class);
    private static ScheduledExecutorService executor;

    private OwnerReportScheduler() {}

    public static synchronized void start() {
        Integer tenantId = TenantContext.getOptionalTenantId();
        if (tenantId == null || tenantId <= 0) {
            tenantId = Constants.APP_TENANT_ID;
        }
        start(tenantId);
    }

    public static synchronized void start(int tenantId) {
        if (executor != null && !executor.isShutdown()) return;

        boolean enabled = false;
        try {
            enabled = TenantContext.runWithTenant(tenantId, OwnerReportSettings::enabled);
        } catch (Exception e) {
            log.warn("Could not check if owner report is enabled for tenant {}: {}", tenantId, e.getMessage());
        }

        if (!enabled) {
            log.info("Owner reports disabled for tenant {}", tenantId);
            return;
        }

        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "OwnerReportScheduler");
            t.setDaemon(true);
            return t;
        });

        // Tick every 60 seconds with a 5-second initial delay to catch scheduled report times promptly
        executor.scheduleWithFixedDelay(() -> tick(tenantId), 5, 60, TimeUnit.SECONDS);
        log.info("OwnerReportScheduler started for tenant {}", tenantId);

        // Run an immediate outbox check asynchronously
        AppExecutor.executeDbTask(() -> tick(tenantId));
    }

    public static synchronized void restart() {
        stop();
        start();
    }

    private static void tick(int tenantId) {
        try {
            TenantContext.runWithTenant(tenantId, () -> {
                if (!OwnerReportSettings.enabled()) return;
                enqueueProvisionalIfNeeded();
                OwnerReportWorker.processDue(tenantId);
            });
        } catch (Exception e) {
            log.warn("Owner report scheduler tick failed: {}", e.getMessage());
        }
    }

    private static void enqueueProvisionalIfNeeded() {
        LocalDate today = DayClosureDAO.getBusinessDate();
        LocalDateTime now = LocalDateTime.now();
        int reportHour = OwnerReportSettings.reportHour();
        int reportMinute = OwnerReportSettings.reportMinute();

        DayClosureDAO dayClosureDAO = new DayClosureDAO();
        OwnerReportDAO ownerReportDAO = new OwnerReportDAO();
        CompanySettings s = new CompanySettingsDAO().loadSettings();
        List<String> recipients = OwnerReportSettings.recipients(s != null ? s.getEmail() : null);
        if (recipients.isEmpty()) return;

        // Check 1: Today's provisional report if scheduled time reached and shift unclosed
        LocalDateTime todayCutoff = (reportHour < 6)
                ? today.plusDays(1).atTime(reportHour, reportMinute)
                : today.atTime(reportHour, reportMinute);

        if (!now.isBefore(todayCutoff)) {
            if (!dayClosureDAO.isDateClosed(today) && !ownerReportDAO.hasAnyReport(today)) {
                LocalDateTime start = today.atTime(6, 0);
                LocalDateTime end = now;
                for (String r : recipients) {
                    try {
                        ownerReportDAO.enqueue(today, start, end, null, "SCHEDULED_PROVISIONAL", r, true);
                        log.info("Enqueued provisional owner report for business date {} to {}", today, r);
                    } catch (Exception e) {
                        log.warn("Could not enqueue provisional owner report for {}: {}", today, e.getMessage());
                    }
                }
            }
        }

        // Check 2: Safety-net for previous day or stale open shift if unclosed
        DayClosure stale = dayClosureDAO.findStaleShift();
        LocalDate staleTarget = stale != null ? stale.getClosureDate() : today.minusDays(1);
        LocalDateTime yesterdayCutoff = (reportHour < 6)
                ? today.atTime(reportHour, reportMinute)
                : today.minusDays(1).atTime(reportHour, reportMinute);

        if (!now.isBefore(yesterdayCutoff)) {
            if (!dayClosureDAO.isDateClosed(staleTarget) && !ownerReportDAO.hasAnyReport(staleTarget)) {
                LocalDateTime start = stale != null && stale.getOpenedAt() != null
                        ? stale.getOpenedAt() : staleTarget.atTime(6, 0);
                LocalDateTime end = staleTarget.plusDays(1).atTime(5, 59, 59);
                for (String r : recipients) {
                    try {
                        ownerReportDAO.enqueue(staleTarget, start, end, null, "SCHEDULED_SAFETY_NET", r, true);
                        log.info("Enqueued safety-net provisional owner report for date {} to {}", staleTarget, r);
                    } catch (Exception e) {
                        log.warn("Could not enqueue safety-net owner report for {}: {}", staleTarget, e.getMessage());
                    }
                }
            }
        }
    }

    public static synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
            log.info("OwnerReportScheduler stopped");
        }
    }
}
