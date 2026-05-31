package com.saitech.pos.service;

import com.saitech.pos.dao.CustomerPaymentDAO;
import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.PurchaseReturnDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.dao.VendorPaymentDAO;
import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.VendorPayment;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class GlRetryService {
    private static final Logger logger = LoggerFactory.getLogger(GlRetryService.class);
    private static final AtomicBoolean running = new AtomicBoolean(false);

    /**
     * Starts the background daemon that periodically retries unresolved GL failures.
     */
    public static void start() {
        if (running.compareAndSet(false, true)) {
            logger.info("Starting GlRetryService daemon for automated GL posting recovery...");
            // Run every 5 minutes, starting 1 minute after application boot
            AppExecutor.scheduleAtFixedRate(GlRetryService::processPendingFailures, 1, 5, TimeUnit.MINUTES);
        }
    }

    private static void processPendingFailures() {
        try {
            int tenantId = TenantContext.getCurrentTenantId();
            if (tenantId <= 0) {
                return;
            }

            // ─────────────────────────────────────────────────────────────────
            // 1. ADVISORY LOCKING: Prevent duplicate concurrent retry daemons
            // Uses PostgreSQL session/transaction-level advisory locks to guarantee
            // mutual exclusion per tenant.
            // ─────────────────────────────────────────────────────────────────
            try (Connection conn = DatabaseUtil.getConnection()) {
                conn.setAutoCommit(false);
                String lockSql = "SELECT pg_try_advisory_xact_lock(998877, ?)";
                try (PreparedStatement lockPs = conn.prepareStatement(lockSql)) {
                    lockPs.setInt(1, tenantId);
                    try (ResultSet lockRs = lockPs.executeQuery()) {
                        if (!lockRs.next() || !lockRs.getBoolean(1)) {
                            logger.info("GL posting recovery daemon already running for tenant {}. Aborting current run.", tenantId);
                            conn.rollback();
                            return;
                        }
                    }
                }

                List<GlFailureRecord> failures = fetchPendingFailures(conn, tenantId);
                if (failures.isEmpty()) {
                    conn.rollback();
                    return;
                }

                logger.info("Found {} unresolved, non-escalated GL posting failures for tenant {}. Attempting recovery...", failures.size(), tenantId);

                SaleDAO saleDAO = new SaleDAO();
                PurchaseDAO purchaseDAO = new PurchaseDAO();
                PurchaseReturnDAO purchaseReturnDAO = new PurchaseReturnDAO();

                for (GlFailureRecord record : failures) {
                    // ─────────────────────────────────────────────────────────
                    // 2. PRE-FLIGHT CHECK: Avoid duplicate posting if manually resolved
                    // ─────────────────────────────────────────────────────────
                    if (isAlreadyPosted(conn, tenantId, record.sourceModule, record.sourceId)) {
                        GeneralLedgerService.resolveGlFailure(tenantId, record.sourceModule, record.sourceId);
                        logger.info("GL record for {}/{} is already POSTED. Automatically resolved failure log.", record.sourceModule, record.sourceId);
                        continue;
                    }

                    boolean success = false;
                    try {
                        switch (record.sourceModule) {
                            case "SALE":
                                SaleInvoice sale = saleDAO.getInvoiceById(record.sourceId);
                                if (sale != null) {
                                    GeneralLedgerService.tryPostSaleVoucher(conn, sale, record.sourceId, record.referenceNo);
                                    success = !GeneralLedgerService.hasUnresolvedGlFailure(conn, tenantId, record.sourceModule, record.sourceId);
                                }
                                break;
                            case "SALE_RETURN":
                                SaleReturn saleReturn = saleDAO.getCreditNoteByNo(record.referenceNo);
                                if (saleReturn != null) {
                                    GeneralLedgerService.tryPostSaleReturnVoucher(conn, saleReturn, record.sourceId, record.referenceNo);
                                    success = !GeneralLedgerService.hasUnresolvedGlFailure(conn, tenantId, record.sourceModule, record.sourceId);
                                }
                                break;
                            case "PURCHASE":
                                PurchaseInvoice purchase = purchaseDAO.getInvoiceById(record.sourceId);
                                if (purchase != null) {
                                    GeneralLedgerService.tryPostPurchaseVoucher(conn, purchase, record.sourceId);
                                    success = !GeneralLedgerService.hasUnresolvedGlFailure(conn, tenantId, record.sourceModule, record.sourceId);
                                }
                                break;
                            case "PURCHASE_RETURN":
                                List<PurchaseReturn> prs = purchaseReturnDAO.getReturnsByCriteria(record.referenceNo, LocalDate.of(2000, 1, 1), LocalDate.now().plusYears(10));
                                if (prs != null && !prs.isEmpty()) {
                                    PurchaseReturn pr = prs.get(0);
                                    GeneralLedgerService.tryPostPurchaseReturnVoucher(conn, pr, record.sourceId);
                                    success = !GeneralLedgerService.hasUnresolvedGlFailure(conn, tenantId, record.sourceModule, record.sourceId);
                                }
                                break;
                            case "CUSTOMER_PAYMENT":
                                success = retryCustomerPayment(conn, record.sourceId, record.referenceNo);
                                break;
                            case "VENDOR_PAYMENT":
                                success = retryVendorPayment(conn, record.sourceId, record.referenceNo);
                                break;
                            case "SALE_CANCEL":
                                SaleInvoice cancelledSale = saleDAO.getInvoiceById(record.sourceId);
                                if (cancelledSale != null) {
                                    GeneralLedgerService.tryPostSaleCancellationVoucher(conn, cancelledSale, record.sourceId, record.referenceNo);
                                    success = !GeneralLedgerService.hasUnresolvedGlFailure(conn, tenantId, record.sourceModule, record.sourceId);
                                }
                                break;
                            default:
                                logger.warn("Unknown source module in gl_posting_failure: {}", record.sourceModule);
                                break;
                        }
                    } catch (Exception ex) {
                        logger.error("Error retrying GL posting for {} ID {}", record.sourceModule, record.sourceId, ex);
                    }

                    if (success) {
                        GeneralLedgerService.resolveGlFailure(tenantId, record.sourceModule, record.sourceId);
                        logger.info("Successfully recovered GL posting for {} ID {}", record.sourceModule, record.sourceId);
                    } else {
                        // ─────────────────────────────────────────────────────
                        // 3. RETRY LIMIT & OPERATOR ESCALATION
                        // If failure persists and hits threshold (5), escalate to block closures.
                        // ─────────────────────────────────────────────────────
                        if (record.retryCount >= 4) { // Current attempt makes it 5 or more
                            escalateFailureBlocker(conn, tenantId, record.sourceModule, record.sourceId);
                            logger.error("CRITICAL: GL posting recovery failed 5+ times for {} ID {}. Escalated to administrator blocker.",
                                    record.sourceModule, record.sourceId);
                        }
                    }
                }
                conn.commit();
            } catch (SQLException ex) {
                logger.error("Database error during GL retry processing", ex);
            }
        } catch (Exception e) {
            logger.error("Unexpected error in GlRetryService", e);
        }
    }

    private static boolean isAlreadyPosted(Connection conn, int tenantId, String sourceModule, int sourceId) throws SQLException {
        String sql = "SELECT 1 FROM gl_voucher WHERE tenant_id = ? AND source_module = ? AND source_id = ? AND status = 'POSTED'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, sourceModule);
            ps.setInt(3, sourceId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static void escalateFailureBlocker(Connection conn, int tenantId, String sourceModule, int sourceId) throws SQLException {
        String sql = "UPDATE gl_posting_failure SET blocker_escalated = TRUE " +
                     "WHERE tenant_id = ? AND source_module = ? AND source_id = ? AND resolved = FALSE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, sourceModule);
            ps.setInt(3, sourceId);
            ps.executeUpdate();
        }
    }

    private static boolean retryCustomerPayment(Connection conn, int paymentId, String receiptNo) throws SQLException {
        String sql = "SELECT payment_date, amount, payment_mode FROM customer_payment WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, paymentId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    GeneralLedgerService.tryPostCustomerPaymentVoucher(conn, paymentId,
                            JdbcUtil.safeGetLocalDate(rs, "payment_date"),
                            JdbcUtil.safeGetBigDecimal(rs, "amount"),
                            receiptNo,
                            JdbcUtil.safeGetString(rs, "payment_mode"));
                    return !GeneralLedgerService.hasUnresolvedGlFailure(conn, TenantContext.getCurrentTenantId(), "CUSTOMER_PAYMENT", paymentId);
                }
            }
        }
        return false;
    }

    private static boolean retryVendorPayment(Connection conn, int paymentId, String referenceNo) throws SQLException {
        String sql = "SELECT payment_date, amount, payment_mode FROM vendor_payment WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, paymentId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    GeneralLedgerService.tryPostVendorPaymentVoucher(conn, paymentId,
                            JdbcUtil.safeGetLocalDate(rs, "payment_date"),
                            JdbcUtil.safeGetBigDecimal(rs, "amount"),
                            JdbcUtil.safeGetString(rs, "payment_mode"));
                    return !GeneralLedgerService.hasUnresolvedGlFailure(conn, TenantContext.getCurrentTenantId(), "VENDOR_PAYMENT", paymentId);
                }
            }
        }
        return false;
    }

    private static List<GlFailureRecord> fetchPendingFailures(Connection conn, int tenantId) throws SQLException {
        List<GlFailureRecord> failures = new ArrayList<>();
        String sql = "SELECT source_module, source_id, reference_no, COALESCE(retry_count, 0) AS retry_count " +
                     "FROM gl_posting_failure " +
                     "WHERE tenant_id = ? AND resolved = FALSE " +
                     "ORDER BY created_at ASC LIMIT 50";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    failures.add(new GlFailureRecord(
                            rs.getString("source_module"),
                            rs.getInt("source_id"),
                            rs.getString("reference_no"),
                            rs.getInt("retry_count")
                    ));
                }
            }
        }
        return failures;
    }

    private static class GlFailureRecord {
        final String sourceModule;
        final int sourceId;
        final String referenceNo;
        final int retryCount;

        GlFailureRecord(String sourceModule, int sourceId, String referenceNo, int retryCount) {
            this.sourceModule = sourceModule;
            this.sourceId = sourceId;
            this.referenceNo = referenceNo;
            this.retryCount = retryCount;
        }
    }
}
