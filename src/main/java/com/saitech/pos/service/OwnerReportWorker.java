package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.OwnerReportDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.OwnerReportJob;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.OwnerReportSettings;
import com.saitech.pos.util.TenantContext;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Processes the PostgreSQL outbox. SMTP failures never affect POS transactions. */
public final class OwnerReportWorker {
    private static final Logger log = LoggerFactory.getLogger(OwnerReportWorker.class);
    private static final AtomicBoolean running = new AtomicBoolean(false);
    private static final OwnerReportDAO dao = new OwnerReportDAO();

    private OwnerReportWorker() {}

    public static boolean isRunning() {
        return running.get();
    }

    public static void processDueSynchronously() {
        Integer tenantId = TenantContext.getOptionalTenantId();
        if (tenantId == null || tenantId <= 0) {
            tenantId = Constants.APP_TENANT_ID;
        }
        processDueSynchronously(tenantId);
    }

    public static void processDueSynchronously(int tenantId) {
        int waitCount = 0;
        while (!running.compareAndSet(false, true)) {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (++waitCount > 100) {
                log.warn("Timed out waiting for inflight OwnerReportWorker for tenant {}", tenantId);
                return;
            }
        }
        try {
            TenantContext.runWithTenantCallable(tenantId, () -> {
                if (!OwnerReportSettings.enabled()) return null;
                List<OwnerReportJob> batch;
                while (!(batch = dao.claimDue(5)).isEmpty()) {
                    for (OwnerReportJob job : batch) {
                        process(job);
                    }
                }
                return null;
            });
        } catch (Exception e) {
            log.warn("Owner report synchronous processing failed for tenant {}: {}", tenantId, e.getMessage());
        } finally {
            running.set(false);
        }
    }

    public static void processDue() {
        Integer tenantId = TenantContext.getOptionalTenantId();
        if (tenantId == null || tenantId <= 0) {
            tenantId = Constants.APP_TENANT_ID;
        }
        processDue(tenantId);
    }

    public static void processDue(int tenantId) {
        if (!running.compareAndSet(false, true)) return;
        try {
            TenantContext.runWithTenantCallable(tenantId, () -> {
                if (!OwnerReportSettings.enabled()) return null;
                List<OwnerReportJob> batch;
                while (!(batch = dao.claimDue(5)).isEmpty()) {
                    for (OwnerReportJob job : batch) {
                        process(job);
                    }
                }
                return null;
            });
        } catch (Exception e) {
            log.warn("Owner report outbox poll failed for tenant {}: {}", tenantId, e.getMessage());
        } finally {
            running.set(false);
        }
    }

    private static void process(OwnerReportJob job) {
        int attempt = job.retryCount() + 1;
        try {
            OwnerReportSnapshotService.GeneratedSnapshot g = TenantContext.runWithTenantCallable(job.tenantId(),
                    () -> new OwnerReportSnapshotService().generate(job));
            dao.markSending(job.id());
            String subject = (job.provisional() ? "PROVISIONAL" : "FINAL") + " Owner Operations Report — " + job.businessDate();
            String body = "Your daily operations report for " + job.businessDate() + " is attached as a PDF.\n\nStatus: " + g.status()
                    + "\n\nIt includes sales, purchase orders (PO), shortage tracking, inward bills, tender-wise collections, returns, expiry alerts, and low/out-of-stock items.";
            new SmtpEmailTransport().send("owner-report-" + job.tenantId() + "-" + job.businessDate() + "-" + job.provisional(),
                    job.recipient(), subject, body, List.of(g.pdf()));
            dao.recordAttempt(job.id(), attempt, "SENT", null, "SMTP accepted message");
            dao.markSent(job.id());
            log.info("Owner report successfully sent to {} for date {} (provisional={})", job.recipient(), job.businessDate(), job.provisional());
        } catch (SmtpEmailTransport.PermanentEmailException e) {
            fail(job, attempt, "PERMANENT", e);
        } catch (Exception e) {
            fail(job, attempt, "RETRYABLE", e);
        }
    }

    private static void fail(OwnerReportJob j, int attempt, String code, Exception e) {
        log.error("Owner report delivery failed for job={} date={} recipient={} attempt={} code={}: {}",
                j.id(), j.businessDate(), j.recipient(), attempt, code, e.getMessage(), e);
        try {
            String msg = safe(e.getMessage());
            dao.recordAttempt(j.id(), attempt, "FAILED", code, msg);
            if ("PERMANENT".equals(code) || attempt >= 12) {
                dao.markFailed(j.id(), msg);
            } else {
                dao.markRetry(j.id(), attempt, LocalDateTime.now().plus(OwnerReportSettings.retryDelay(attempt)), msg);
            }
        } catch (Exception x) {
            log.error("Could not persist owner report failure job={}", j.id(), x);
        }
    }

    private static String safe(String s) {
        if (s == null) return "unknown error";
        return s.length() > 500 ? s.substring(0, 500) : s;
    }
}
