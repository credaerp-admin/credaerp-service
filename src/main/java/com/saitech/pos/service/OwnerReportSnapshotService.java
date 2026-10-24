package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.OwnerReportDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.OwnerReportJob;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.OwnerReportSettings;
import com.saitech.pos.util.print.OwnerReportPdfExporter;
import com.saitech.pos.util.print.OwnerReportPdfExporter.SnapshotData;
import com.saitech.pos.util.print.OwnerReportPdfExporter.TenderRow;
import com.saitech.pos.util.print.OwnerReportPdfExporter.TopItemRow;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Creates executive-level, date-bounded owner shift snapshot artifacts outside the UI thread.
 */
public class OwnerReportSnapshotService {
    private static final Logger log = LoggerFactory.getLogger(OwnerReportSnapshotService.class);
    private final OwnerReportDAO dao = new OwnerReportDAO();

    public GeneratedSnapshot generate(OwnerReportJob job) throws Exception {
        Files.createDirectories(OwnerReportSettings.artifactDirectory());
        Path dir = OwnerReportSettings.artifactDirectory()
                .resolve("tenant-" + job.tenantId())
                .resolve(job.businessDate().toString());
        Files.createDirectories(dir);

        SnapshotData snapshot;
        try (Connection c = DatabaseUtil.getConnection()) {
            snapshot = buildSnapshotData(c, job);
        }

        CompanySettings settings = CompanySettingsDAO.getCachedSettings();
        String status = job.provisional() ? "PROVISIONAL" : "FINAL";
        Path pdf = dir.resolve("owner-snapshot-" + job.businessDate() + "-" + job.id() + ".pdf");

        // Render with executive PDF exporter
        OwnerReportPdfExporter.export(snapshot, settings, pdf.toFile());

        String hash = sha256(pdf);
        dao.addArtifact(job.id(), "PDF", pdf.toString(), Files.size(pdf), hash, OwnerReportSettings.retentionDays());
        dao.markGenerated(job.id(), hash);

        return new GeneratedSnapshot(job, pdf, hash, status);
    }

    private SnapshotData buildSnapshotData(Connection c, OwnerReportJob job) throws SQLException {
        int t = job.tenantId();
        Timestamp start = Timestamp.valueOf(job.periodStart());
        Timestamp end = Timestamp.valueOf(job.periodEnd());

        // 1. Sales Summary
        int salesCount = 0;
        BigDecimal netSales = BigDecimal.ZERO;
        BigDecimal cgst = BigDecimal.ZERO;
        BigDecimal sgst = BigDecimal.ZERO;
        BigDecimal igst = BigDecimal.ZERO;
        String salesSql = "SELECT COUNT(*), COALESCE(SUM(net_amount),0), "
                + "COALESCE(SUM(cgst_amount),0), COALESCE(SUM(sgst_amount),0), COALESCE(SUM(igst_amount),0) "
                + "FROM sales_invoice "
                + "WHERE tenant_id=? AND invoice_date BETWEEN ? AND ? AND COALESCE(status,'Active') <> 'Cancelled'";
        try (PreparedStatement p = c.prepareStatement(salesSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) {
                    salesCount = rs.getInt(1);
                    netSales = rs.getBigDecimal(2);
                    cgst = rs.getBigDecimal(3);
                    sgst = rs.getBigDecimal(4);
                    igst = rs.getBigDecimal(5);
                }
            }
        }
        BigDecimal totalTax = cgst.add(sgst).add(igst);

        // 2. Returns Summary
        int returnsCount = 0;
        BigDecimal returnsVal = BigDecimal.ZERO;
        BigDecimal refundVal = BigDecimal.ZERO;
        String retSql = "SELECT COUNT(*), COALESCE(SUM(net_amount),0), COALESCE(SUM(refund_amount),0) "
                + "FROM sales_return WHERE tenant_id=? AND return_date BETWEEN ? AND ?";
        try (PreparedStatement p = c.prepareStatement(retSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) {
                    returnsCount = rs.getInt(1);
                    returnsVal = rs.getBigDecimal(2);
                    refundVal = rs.getBigDecimal(3);
                }
            }
        }

        // 3. Customer Collections (Credit bill recoveries in cash/upi)
        int custColCount = 0;
        BigDecimal custColAmt = BigDecimal.ZERO;
        String cpSql = "SELECT COUNT(*), COALESCE(SUM(amount),0) FROM customer_payment "
                + "WHERE tenant_id=? AND payment_date BETWEEN ?::date AND ?::date";
        try (PreparedStatement p = c.prepareStatement(cpSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) {
                    custColCount = rs.getInt(1);
                    custColAmt = rs.getBigDecimal(2);
                }
            }
        }

        // 4. Procurement & Inward Bills
        int poCount = 0;
        BigDecimal poAmt = BigDecimal.ZERO;
        String poSql = "SELECT COUNT(*), COALESCE(SUM(total_amount),0) FROM purchase_invoice "
                + "WHERE tenant_id=? AND invoice_date BETWEEN ?::date AND ?::date";
        try (PreparedStatement p = c.prepareStatement(poSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) {
                    poCount = rs.getInt(1);
                    poAmt = rs.getBigDecimal(2);
                }
            }
        }

        BigDecimal vendorPayments = BigDecimal.ZERO;
        String vpSql = "SELECT COALESCE(SUM(amount),0) FROM vendor_payment "
                + "WHERE tenant_id=? AND payment_date BETWEEN ?::date AND ?::date";
        try (PreparedStatement p = c.prepareStatement(vpSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) {
                    vendorPayments = rs.getBigDecimal(1);
                }
            }
        }

        // 4b. Purchase Orders (PO) Placed in Period
        int poOrdersPlacedCount = 0;
        int poItemsCount = 0;
        int poTotalUnits = 0;
        int poVendorsCount = 0;
        String poPlacedSql = "SELECT COUNT(DISTINCT order_ref), COUNT(*), COALESCE(SUM(requested_qty), 0), COUNT(DISTINCT vendor_id) "
                + "FROM shortage "
                + "WHERE tenant_id=? AND ordered_at BETWEEN ? AND ?";
        try (PreparedStatement p = c.prepareStatement(poPlacedSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) {
                    poOrdersPlacedCount = rs.getInt(1);
                    poItemsCount = rs.getInt(2);
                    poTotalUnits = rs.getInt(3);
                    poVendorsCount = rs.getInt(4);
                }
            }
        } catch (SQLException e) {
            log.warn("Could not query placed purchase orders: {}", e.getMessage());
        }

        // 4c. Shortage Book Metrics
        int newShortagesLoggedCount = 0;
        String newShortageSql = "SELECT COUNT(*) FROM shortage WHERE tenant_id=? AND created_at BETWEEN ? AND ?";
        try (PreparedStatement p = c.prepareStatement(newShortageSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) newShortagesLoggedCount = rs.getInt(1);
            }
        } catch (SQLException e) {
            log.warn("Could not query new shortages logged: {}", e.getMessage());
        }

        int pendingShortagesCount = 0;
        String pendingShortageSql = "SELECT COUNT(*) FROM shortage WHERE tenant_id=? AND status='Pending'";
        try (PreparedStatement p = c.prepareStatement(pendingShortageSql)) {
            p.setInt(1, t);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) pendingShortagesCount = rs.getInt(1);
            }
        } catch (SQLException e) {
            log.warn("Could not query pending shortages: {}", e.getMessage());
        }

        int fulfilledShortagesCount = 0;
        String fulfilledShortageSql = "SELECT COUNT(*) FROM shortage WHERE tenant_id=? AND fulfilled_at BETWEEN ? AND ?";
        try (PreparedStatement p = c.prepareStatement(fulfilledShortageSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) fulfilledShortagesCount = rs.getInt(1);
            }
        } catch (SQLException e) {
            log.warn("Could not query fulfilled shortages: {}", e.getMessage());
        }

        // 4d. Advance Orders / Customer Pre-Orders
        int advanceOrdersCount = 0;
        int advanceOrdersAwaitingProcurement = 0;
        String advOrderSql = "SELECT COUNT(*), "
                + "COUNT(CASE WHEN status IN ('PROCUREMENT_NEEDED', 'AWAITING_PROCUREMENT') THEN 1 END) "
                + "FROM advance_order "
                + "WHERE tenant_id=? AND created_at BETWEEN ? AND ?";
        try (PreparedStatement p = c.prepareStatement(advOrderSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) {
                    advanceOrdersCount = rs.getInt(1);
                    advanceOrdersAwaitingProcurement = rs.getInt(2);
                }
            }
        } catch (SQLException e) {
            log.debug("Advance orders query note: {}", e.getMessage());
        }

        // 5. Payment Tender Breakdown
        List<TenderRow> rawTenders = new ArrayList<>();
        BigDecimal totalTendersSum = BigDecimal.ZERO;
        String tenderSql = "SELECT COALESCE(p.payment_mode, inv.payment_mode, 'Other') AS mode, "
                + "COUNT(DISTINCT inv.id) AS txns, "
                + "SUM(COALESCE(p.amount, inv.net_amount)) AS total "
                + "FROM sales_invoice inv "
                + "LEFT JOIN sales_invoice_payment p ON p.sales_invoice_id=inv.id AND p.tenant_id=inv.tenant_id "
                + "WHERE inv.tenant_id=? AND inv.invoice_date BETWEEN ? AND ? AND COALESCE(inv.status,'Active') <> 'Cancelled' "
                + "GROUP BY 1 ORDER BY 3 DESC";
        try (PreparedStatement p = c.prepareStatement(tenderSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) {
                    String mode = rs.getString(1);
                    int count = rs.getInt(2);
                    BigDecimal amt = rs.getBigDecimal(3);
                    totalTendersSum = totalTendersSum.add(amt != null ? amt : BigDecimal.ZERO);
                    rawTenders.add(new TenderRow(mode, count, amt, 0.0));
                }
            }
        }

        // Calculate % share
        List<TenderRow> finalTenders = new ArrayList<>();
        for (TenderRow tr : rawTenders) {
            double pct = 0.0;
            if (totalTendersSum.compareTo(BigDecimal.ZERO) > 0 && tr.amount() != null) {
                pct = tr.amount().divide(totalTendersSum, 4, RoundingMode.HALF_UP).doubleValue() * 100.0;
            }
            finalTenders.add(new TenderRow(tr.mode(), tr.txnCount(), tr.amount(), pct));
        }

        // 6. Top Selling Products (Concise Top 5 Snapshot)
        List<TopItemRow> topItems = new ArrayList<>();
        int distinctItemsSold = 0;
        String topItemsSql = "SELECT COALESCE(i.name, 'Unknown item'), "
                + "SUM(COALESCE(si.net_quantity_units, "
                + "    ((COALESCE(si.quantity, 0) + COALESCE(si.free_quantity, 0)) * "
                + "     COALESCE(NULLIF(si.pack_size, 0), NULLIF(si.unit_ratio, 0), NULLIF(i.pack_size, 0), NULLIF(i.ratio, 0), 1)) "
                + "     + COALESCE(si.loose_quantity, 0))), "
                + "SUM(si.net_amount) "
                + "FROM sales_item si "
                + "JOIN sales_invoice inv ON inv.id=si.sales_id AND inv.tenant_id=si.tenant_id "
                + "LEFT JOIN item i ON i.id=si.item_id AND i.tenant_id=si.tenant_id "
                + "WHERE si.tenant_id=? AND inv.invoice_date BETWEEN ? AND ? AND COALESCE(inv.status,'Active') <> 'Cancelled' "
                + "GROUP BY 1 ORDER BY 3 DESC LIMIT 5";
        try (PreparedStatement p = c.prepareStatement(topItemsSql)) {
            p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) {
                    topItems.add(new TopItemRow(rs.getString(1), rs.getBigDecimal(2), rs.getBigDecimal(3)));
                    distinctItemsSold++;
                }
            }
        }

        // 7. Drawer & Shift Closure Reconciliation
        boolean hasDrawerData = false;
        BigDecimal openingBal = BigDecimal.ZERO;
        BigDecimal systemCash = BigDecimal.ZERO;
        BigDecimal cashWithdrawn = BigDecimal.ZERO;
        BigDecimal cashIn = BigDecimal.ZERO;
        BigDecimal countedCash = BigDecimal.ZERO;
        BigDecimal shortExcess = BigDecimal.ZERO;
        String drawerNotes = "";
        String operatorName = "";

        if (job.closureId() != null && job.closureId() > 0) {
            String dcSql = "SELECT dc.opening_balance, dc.system_cash, dc.actual_cash_counted, "
                    + "dc.cash_short_excess, dc.notes, u.full_name, "
                    + "COALESCE(dc.cash_withdrawn, 0) as cash_withdrawn, COALESCE(dc.cash_in, 0) as cash_in "
                    + "FROM day_closure dc "
                    + "LEFT JOIN app_user u ON u.id = dc.closed_by "
                    + "WHERE dc.id=? AND dc.tenant_id=?";
            try (PreparedStatement p = c.prepareStatement(dcSql)) {
                p.setInt(1, job.closureId()); p.setInt(2, t);
                try (ResultSet rs = p.executeQuery()) {
                    if (rs.next()) {
                        hasDrawerData = true;
                        openingBal = rs.getBigDecimal("opening_balance");
                        systemCash = rs.getBigDecimal("system_cash");
                        cashWithdrawn = rs.getBigDecimal("cash_withdrawn");
                        cashIn = rs.getBigDecimal("cash_in");
                        countedCash = rs.getBigDecimal("actual_cash_counted");
                        shortExcess = rs.getBigDecimal("cash_short_excess");
                        drawerNotes = rs.getString("notes");
                        operatorName = rs.getString("full_name");
                    }
                }
            }
        } else {
            // Check if open shift exists
            String dcSql = "SELECT dc.opening_balance, dc.system_cash, dc.notes, u.full_name, "
                    + "COALESCE(dc.cash_withdrawn, 0) as cash_withdrawn, COALESCE(dc.cash_in, 0) as cash_in "
                    + "FROM day_closure dc "
                    + "LEFT JOIN app_user u ON u.id = dc.closed_by "
                    + "WHERE dc.tenant_id=? AND dc.closure_date=? AND dc.status='OPEN' LIMIT 1";
            try (PreparedStatement p = c.prepareStatement(dcSql)) {
                p.setInt(1, t); p.setDate(2, Date.valueOf(job.businessDate()));
                try (ResultSet rs = p.executeQuery()) {
                    if (rs.next()) {
                        hasDrawerData = true;
                        openingBal = rs.getBigDecimal("opening_balance");
                        systemCash = rs.getBigDecimal("system_cash");
                        cashWithdrawn = rs.getBigDecimal("cash_withdrawn");
                        cashIn = rs.getBigDecimal("cash_in");
                        countedCash = openingBal.add(systemCash).subtract(cashWithdrawn).add(cashIn);
                        shortExcess = BigDecimal.ZERO;
                        drawerNotes = rs.getString("notes");
                        operatorName = rs.getString("full_name");
                    }
                }
            }
        }

        // Also check if any cash movements occurred in the period that weren't captured in closed dc
        if (cashWithdrawn.compareTo(BigDecimal.ZERO) == 0 && cashIn.compareTo(BigDecimal.ZERO) == 0) {
            String cmSql = "SELECT "
                    + "COALESCE(SUM(CASE WHEN movement_type = 'CASH_OUT' THEN amount ELSE 0 END), 0) as total_out, "
                    + "COALESCE(SUM(CASE WHEN movement_type = 'CASH_IN' THEN amount ELSE 0 END), 0) as total_in "
                    + "FROM cash_movement WHERE tenant_id = ? AND created_at BETWEEN ? AND ?";
            try (PreparedStatement p = c.prepareStatement(cmSql)) {
                p.setInt(1, t); p.setTimestamp(2, start); p.setTimestamp(3, end);
                try (ResultSet rs = p.executeQuery()) {
                    if (rs.next()) {
                        cashWithdrawn = rs.getBigDecimal("total_out");
                        cashIn = rs.getBigDecimal("total_in");
                    }
                }
            }
        }

        // 8. Operational Health
        int lowStock = 0;
        try (PreparedStatement p = c.prepareStatement(
                "SELECT COUNT(*) FROM item WHERE tenant_id=? AND is_active=true AND COALESCE(current_stock,0)<=COALESCE(reorder_level,0)")) {
            p.setInt(1, t);
            try (ResultSet rs = p.executeQuery()) { if (rs.next()) lowStock = rs.getInt(1); }
        }

        int expiringBatches = 0;
        try (PreparedStatement p = c.prepareStatement(
                "SELECT COUNT(*) FROM item_batch WHERE tenant_id=? AND quantity>0 AND expiry_date<=CURRENT_DATE+INTERVAL '90 days'")) {
            p.setInt(1, t);
            try (ResultSet rs = p.executeQuery()) { if (rs.next()) expiringBatches = rs.getInt(1); }
        }

        int glErrors = 0;
        try (PreparedStatement p = c.prepareStatement(
                "SELECT COUNT(*) FROM gl_posting_failure WHERE tenant_id=? AND resolved=false")) {
            p.setInt(1, t);
            try (ResultSet rs = p.executeQuery()) { if (rs.next()) glErrors = rs.getInt(1); }
        }

        return new SnapshotData(
                job.provisional(),
                job.businessDate(),
                job.periodStart(),
                job.periodEnd(),
                operatorName,
                LocalDateTime.now(),
                salesCount,
                netSales,
                totalTax,
                cgst,
                sgst,
                igst,
                returnsCount,
                returnsVal,
                refundVal,
                totalTendersSum,
                custColCount,
                custColAmt,
                poCount,
                poAmt,
                vendorPayments,
                hasDrawerData,
                openingBal,
                systemCash,
                cashWithdrawn,
                cashIn,
                countedCash,
                shortExcess,
                drawerNotes,
                finalTenders,
                topItems,
                distinctItemsSold,
                lowStock,
                expiringBatches,
                glErrors,
                poOrdersPlacedCount,
                poItemsCount,
                poTotalUnits,
                poVendorsCount,
                newShortagesLoggedCount,
                pendingShortagesCount,
                fulfilledShortagesCount,
                advanceOrdersCount,
                advanceOrdersAwaitingProcurement
        );
    }

    private static String sha256(Path p) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(p)) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) d.update(b, 0, n);
        }
        StringBuilder s = new StringBuilder();
        for (byte b : d.digest()) s.append(String.format("%02x", b));
        return s.toString();
    }

    public record GeneratedSnapshot(OwnerReportJob job, Path pdf, String hash, String status) {}
}
