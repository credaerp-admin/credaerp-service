package com.saitech.pos.service;

import com.saitech.pos.dao.ExtendedReportDAO;
import com.saitech.pos.dao.GlVoucherDAO;
import com.saitech.pos.dao.H1RegisterDAO;
import com.saitech.pos.dao.TaxReportDAO;
import com.saitech.pos.model.ReportCursor;
import com.saitech.pos.util.CsvReportRowWriter;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.ReportRowWriter;
import com.saitech.pos.util.StreamingJdbcTemplate;
import com.saitech.pos.util.TenantContext;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * Memory-safe export path for reports that can grow beyond UI table sizes.
 * Rows are fetched with JDBC cursors and written immediately to the supplied
 * writer; callers should use the existing paginated UI methods for screen data.
 */
public class StreamingReportExportService {
    private static final int DEFAULT_FETCH_SIZE = StreamingJdbcTemplate.DEFAULT_FETCH_SIZE;

    private final TaxReportDAO taxReportDAO;
    private final GlVoucherDAO glVoucherDAO;
    private final H1RegisterDAO h1RegisterDAO;

    public StreamingReportExportService() {
        this(new TaxReportDAO(), new GlVoucherDAO(), new H1RegisterDAO());
    }

    public StreamingReportExportService(TaxReportDAO taxReportDAO, GlVoucherDAO glVoucherDAO) {
        this(taxReportDAO, glVoucherDAO, new H1RegisterDAO());
    }

    public StreamingReportExportService(TaxReportDAO taxReportDAO, GlVoucherDAO glVoucherDAO, H1RegisterDAO h1RegisterDAO) {
        this.taxReportDAO = taxReportDAO;
        this.glVoucherDAO = glVoucherDAO;
        this.h1RegisterDAO = h1RegisterDAO;
    }

    public enum LargeReportWorkflow {
        GST_REPORTS,
        STOCK_LEDGER,
        PROFIT_LOSS,
        TRIAL_BALANCE,
        GL_VOUCHER_REGISTER,
        AUDIT_EXPORT,
        INVENTORY_VALUATION,
        HSN_SUMMARY,
        HSN_INWARD_SUMMARY,
        INVOICE_HISTORY_EXPORT,
        PHARMACY_INSPECTION_EXPORT
    }

    public long exportCsv(LargeReportWorkflow workflow, LocalDate start, LocalDate end, Path target) throws Exception {
        try (CsvReportRowWriter writer = new CsvReportRowWriter(target)) {
            return stream(workflow, start, end, writer, DEFAULT_FETCH_SIZE);
        }
    }

    public long stream(LargeReportWorkflow workflow, LocalDate start, LocalDate end,
                       ReportRowWriter writer, int fetchSize) throws Exception {
        return switch (workflow) {
            case GST_REPORTS -> streamGstr1(start, end, writer, fetchSize);
            case HSN_SUMMARY -> streamHsnSummary(start, end, writer, fetchSize);
            case HSN_INWARD_SUMMARY -> streamHsnInwardSummary(start, end, writer, fetchSize);
            case STOCK_LEDGER -> streamStockLedger(start, end, writer, fetchSize);
            case TRIAL_BALANCE -> streamTrialBalance(start, end, writer, fetchSize);
            case GL_VOUCHER_REGISTER -> streamGlVoucherRegister(start, end, writer, fetchSize);
            case PROFIT_LOSS -> streamProfitLoss(start, end, writer, fetchSize);
            case AUDIT_EXPORT -> streamAuditExport(start, end, writer, fetchSize);
            case INVENTORY_VALUATION -> streamInventoryValuation(writer, fetchSize);
            case INVOICE_HISTORY_EXPORT -> streamInvoiceHistory(start.atStartOfDay(), end.atTime(23, 59, 59), writer, fetchSize);
            case PHARMACY_INSPECTION_EXPORT -> streamPharmacyInspection(start, end, writer, fetchSize);
        };
    }

    public long streamInvoiceHistoryPage(LocalDateTime start, LocalDateTime end, ReportCursor cursor,
                                         int limit, ReportRowWriter writer) throws Exception {
        ReportCursor safeCursor = cursor != null ? cursor : ReportCursor.beginning();
        writer.writeHeader(List.of("ID", "Invoice No", "Date", "Customer", "Status", "Tax", "Net"));
        String sql = "SELECT s.id, s.invoice_no, s.invoice_date, COALESCE(c.name, 'Walk-in') AS customer_name, " +
                "COALESCE(s.status, 'Active') AS status, COALESCE(s.tax_amount, 0) AS tax_amount, COALESCE(s.net_amount, 0) AS net_amount " +
                "FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id " +
                "WHERE s.tenant_id = ? AND s.invoice_date BETWEEN ? AND ? " +
                "  AND (?::timestamp IS NULL OR s.invoice_date < ? OR (s.invoice_date = ? AND s.id < ?)) " +
                "ORDER BY s.invoice_date DESC, s.id DESC LIMIT ?";
        return StreamingJdbcTemplate.streamQuery(sql, ps -> {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setTimestamp(2, Timestamp.valueOf(start));
            ps.setTimestamp(3, Timestamp.valueOf(end));
            Timestamp lastSeenAt = safeCursor.lastSeenAt() != null ? Timestamp.valueOf(safeCursor.lastSeenAt()) : null;
            ps.setTimestamp(4, lastSeenAt);
            ps.setTimestamp(5, lastSeenAt);
            ps.setTimestamp(6, lastSeenAt);
            ps.setLong(7, safeCursor.lastSeenId());
            ps.setInt(8, limit);
        }, rs -> writer.writeRow(List.of(
                Objects.toString(rs.getLong("id")),
                JdbcUtil.safeGetString(rs, "invoice_no"),
                Objects.toString(rs.getTimestamp("invoice_date"), ""),
                JdbcUtil.safeGetString(rs, "customer_name"),
                JdbcUtil.safeGetString(rs, "status"),
                money(JdbcUtil.safeGetBigDecimal(rs, "tax_amount")),
                money(JdbcUtil.safeGetBigDecimal(rs, "net_amount"))
        )), new StreamingJdbcTemplate.StreamOptions(Math.min(limit, DEFAULT_FETCH_SIZE), 0));
    }

    private long streamGstr1(LocalDate start, LocalDate end, ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("Section", "Invoice No", "Date", "GSTIN", "Recipient", "POS", "Supply", "Rate",
                "Taxable", "CGST", "SGST", "IGST", "Tax", "Total", "Docs"));
        return taxReportDAO.streamGSTR1Report(start, end, fetchSize, rs -> writer.writeRow(List.of(
                JdbcUtil.safeGetString(rs, "section"),
                JdbcUtil.safeGetString(rs, "invoice_no"),
                Objects.toString(rs.getDate("invoice_date"), ""),
                JdbcUtil.safeGetString(rs, "gstin"),
                JdbcUtil.safeGetString(rs, "recipient_name"),
                JdbcUtil.safeGetString(rs, "pos_state_code"),
                JdbcUtil.safeGetString(rs, "supply_nature"),
                plain(JdbcUtil.safeGetBigDecimal(rs, "rate")),
                money(JdbcUtil.safeGetBigDecimal(rs, "taxable_value")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_cgst")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_sgst")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_igst")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_tax")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_value")),
                Objects.toString(rs.getInt("document_count"))
        )));
    }

    private long streamHsnSummary(LocalDate start, LocalDate end, ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("Classification", "HSN", "Item", "UQC", "Qty", "Pieces", "Taxable", "CGST", "SGST", "IGST", "Tax", "Total"));
        return taxReportDAO.streamHSNSummary(start, end, fetchSize, rs -> writer.writeRow(List.of(
                JdbcUtil.safeGetString(rs, "classification"),
                normalizeHsn(JdbcUtil.safeGetString(rs, "hsn_code")),
                JdbcUtil.safeGetString(rs, "item_name"),
                JdbcUtil.safeGetString(rs, "uqc"),
                plain(JdbcUtil.safeGetBigDecimal(rs, "unit_qty")),
                plain(JdbcUtil.safeGetBigDecimal(rs, "total_pieces")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_taxable")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_cgst")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_sgst")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_igst")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_tax")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_value"))
        )));
    }

    private long streamHsnInwardSummary(LocalDate start, LocalDate end, ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("HSN", "Item", "UQC", "Qty", "Pieces", "Taxable", "CGST", "SGST", "IGST", "Tax", "Total"));
        return taxReportDAO.streamHsnInwardSummary(start, end, fetchSize, rs -> writer.writeRow(List.of(
                normalizeHsn(JdbcUtil.safeGetString(rs, "hsn_code")),
                JdbcUtil.safeGetString(rs, "item_name"),
                JdbcUtil.safeGetString(rs, "uqc"),
                plain(JdbcUtil.safeGetBigDecimal(rs, "unit_qty")),
                plain(JdbcUtil.safeGetBigDecimal(rs, "total_pieces")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_taxable")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_cgst")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_sgst")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_igst")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_tax")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_value"))
        )));
    }

    private long streamStockLedger(LocalDate start, LocalDate end, ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("Date", "Item", "Batch", "Variant", "Type", "Reference", "Qty Change", "Unit Cost", "Value", "Source"));
        String sql = "SELECT l.created_at, i.name AS item_name, COALESCE(l.batch_no, ib.batch_no, '-') AS batch_no, " +
                "COALESCE(v.variant_name, '-') AS variant_name, l.transaction_type, l.reference_no, l.quantity_change, " +
                "COALESCE(l.unit_cost, 0) AS unit_cost, COALESCE(l.total_value, 0) AS total_value, l.partition_source " +
                "FROM v_unified_inventory_ledger l " +
                "JOIN item i ON l.item_id = i.id AND i.tenant_id = l.tenant_id " +
                "LEFT JOIN item_batch ib ON l.batch_id = ib.id AND ib.tenant_id = l.tenant_id " +
                "LEFT JOIN item_variant v ON l.variant_id = v.id AND v.tenant_id = l.tenant_id " +
                "WHERE l.tenant_id = ? AND l.created_at >= ? AND l.created_at <= ? " +
                "ORDER BY l.created_at, l.id";
        return StreamingJdbcTemplate.streamQuery(sql, ps -> {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setTimestamp(2, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(3, Timestamp.valueOf(end.atTime(23, 59, 59)));
        }, rs -> writer.writeRow(List.of(
                Objects.toString(rs.getTimestamp("created_at"), ""),
                JdbcUtil.safeGetString(rs, "item_name"),
                JdbcUtil.safeGetString(rs, "batch_no"),
                JdbcUtil.safeGetString(rs, "variant_name"),
                JdbcUtil.safeGetString(rs, "transaction_type"),
                JdbcUtil.safeGetString(rs, "reference_no"),
                plain(JdbcUtil.safeGetBigDecimal(rs, "quantity_change")),
                money(JdbcUtil.safeGetBigDecimal(rs, "unit_cost")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_value")),
                JdbcUtil.safeGetString(rs, "partition_source")
        )), new StreamingJdbcTemplate.StreamOptions(fetchSize, 0));
    }

    private long streamTrialBalance(LocalDate start, LocalDate end, ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("Code", "Account", "Type", "Debit", "Credit", "Net"));
        return glVoucherDAO.streamTrialBalance(TenantContext.getCurrentTenantId(), start, end, fetchSize, rs -> writer.writeRow(List.of(
                JdbcUtil.safeGetString(rs, "code"),
                JdbcUtil.safeGetString(rs, "name"),
                JdbcUtil.safeGetString(rs, "account_type"),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_debit")),
                money(JdbcUtil.safeGetBigDecimal(rs, "total_credit")),
                money(JdbcUtil.safeGetBigDecimal(rs, "net_balance"))
        )));
    }

    private long streamProfitLoss(LocalDate start, LocalDate end, ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("Type", "Account", "Amount"));
        return glVoucherDAO.streamTrialBalance(TenantContext.getCurrentTenantId(), start, end, fetchSize, rs -> {
            String type = JdbcUtil.safeGetString(rs, "account_type");
            BigDecimal net = JdbcUtil.safeGetBigDecimal(rs, "net_balance");
            if ("Revenue".equalsIgnoreCase(type) || "Income".equalsIgnoreCase(type)) {
                writer.writeRow(List.of("Income", JdbcUtil.safeGetString(rs, "name"), money(net.negate())));
            } else if ("Expense".equalsIgnoreCase(type)) {
                writer.writeRow(List.of("Expense", JdbcUtil.safeGetString(rs, "name"), money(net)));
            }
        });
    }

    private long streamGlVoucherRegister(LocalDate start, LocalDate end, ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("Voucher ID", "Date", "Type", "Source", "Reference", "Narration", "Account Code", "Account", "Debit", "Credit", "Line"));
        return glVoucherDAO.streamVoucherRegister(TenantContext.getCurrentTenantId(), start, end, fetchSize, rs -> writer.writeRow(List.of(
                Objects.toString(rs.getInt("id")),
                Objects.toString(rs.getDate("voucher_date"), ""),
                JdbcUtil.safeGetString(rs, "voucher_type"),
                JdbcUtil.safeGetString(rs, "source_module"),
                JdbcUtil.safeGetString(rs, "reference_no"),
                JdbcUtil.safeGetString(rs, "narration"),
                JdbcUtil.safeGetString(rs, "account_code"),
                JdbcUtil.safeGetString(rs, "account_name"),
                money(JdbcUtil.safeGetBigDecimal(rs, "debit")),
                money(JdbcUtil.safeGetBigDecimal(rs, "credit")),
                Objects.toString(rs.getInt("line_no"))
        )));
    }

    private long streamAuditExport(LocalDate start, LocalDate end, ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("Timestamp", "User", "Action", "Entity", "Entity ID", "Old Value", "New Value"));
        String branchSql = "SELECT created_at AS timestamp, username AS user, action, table_name AS entity, " +
                "record_id AS entity_id, old_values AS old_value, new_values AS new_value FROM %s " +
                "WHERE tenant_id = ? AND created_at >= ? AND created_at <= ?";
        String sql = "(" + String.format(branchSql, "audit_log") + ") UNION ALL (" +
                String.format(branchSql, "audit_log_archive") + ") ORDER BY timestamp DESC";
        return StreamingJdbcTemplate.streamQuery(sql, ps -> {
            Timestamp from = Timestamp.valueOf(start.atStartOfDay());
            Timestamp to = Timestamp.valueOf(end.atTime(23, 59, 59));
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setTimestamp(2, from);
            ps.setTimestamp(3, to);
            ps.setInt(4, tenantId);
            ps.setTimestamp(5, from);
            ps.setTimestamp(6, to);
        }, rs -> writer.writeRow(List.of(
                Objects.toString(rs.getTimestamp("timestamp"), ""),
                JdbcUtil.safeGetString(rs, "user"),
                JdbcUtil.safeGetString(rs, "action"),
                JdbcUtil.safeGetString(rs, "entity"),
                JdbcUtil.safeGetString(rs, "entity_id"),
                JdbcUtil.safeGetString(rs, "old_value"),
                JdbcUtil.safeGetString(rs, "new_value")
        )), new StreamingJdbcTemplate.StreamOptions(fetchSize, 0));
    }

    private long streamInventoryValuation(ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("Item", "Stock", "Avg Purchase Rate", "Cost Value", "MRP Value"));
        final String PS_EXPR = ExtendedReportDAO.EFFECTIVE_PACK_SIZE_SQL;
        String sql = "WITH batch_lines AS (" +
                " SELECT i.id AS item_id, i.name AS item_name, " +
                "        SUM(ib.quantity)::bigint AS stock_qty_raw, " +
                "        SUM(ib.quantity::numeric / " + PS_EXPR + ") AS stock_packs, " +
                "        SUM((COALESCE(ib.quantity, 0)::numeric / " + PS_EXPR + ") * COALESCE(ib.purchase_rate, 0)) AS cost_value, " +
                "        SUM((COALESCE(ib.quantity, 0)::numeric / " + PS_EXPR + ") * COALESCE(NULLIF(ib.mrp, 0), NULLIF(i.mrp, 0), NULLIF(i.selling_rate, 0), 0)) AS mrp_value, " +
                "        CASE WHEN SUM(ib.quantity::numeric / " + PS_EXPR + ") > 0 " +
                "             THEN SUM((ib.quantity::numeric / " + PS_EXPR + ") * COALESCE(ib.purchase_rate, 0)) / SUM(ib.quantity::numeric / " + PS_EXPR + ")" +
                "             ELSE 0 END AS avg_purchase_rate " +
                " FROM item i JOIN item_batch ib ON i.id = ib.item_id AND i.tenant_id = ib.tenant_id " +
                " WHERE i.tenant_id = ? AND COALESCE(ib.quantity, 0) > 0 " +
                " GROUP BY i.id, i.name, i.pack_size, i.ratio, i.net_content" +
                "), master_only AS (" +
                " SELECT i.id AS item_id, i.name AS item_name, " +
                "        i.current_stock::bigint AS stock_qty_raw, " +
                "        COALESCE(i.current_stock, 0)::numeric / " + PS_EXPR + " AS stock_packs, " +
                "        (COALESCE(i.current_stock, 0)::numeric / " + PS_EXPR + ") * COALESCE(i.purchase_rate, 0) AS cost_value, " +
                "        (COALESCE(i.current_stock, 0)::numeric / " + PS_EXPR + ") * COALESCE(NULLIF(i.mrp, 0), NULLIF(i.selling_rate, 0), 0) AS mrp_value, " +
                "        COALESCE(i.purchase_rate, 0) AS avg_purchase_rate " +
                " FROM item i WHERE i.tenant_id = ? AND COALESCE(i.current_stock, 0) > 0 " +
                "   AND NOT EXISTS (SELECT 1 FROM item_batch ib2 WHERE ib2.item_id = i.id AND ib2.tenant_id = i.tenant_id AND COALESCE(ib2.quantity, 0) > 0)" +
                ") SELECT item_id, item_name, stock_qty_raw, stock_packs, avg_purchase_rate, cost_value, mrp_value FROM batch_lines WHERE stock_qty_raw > 0 " +
                "UNION ALL SELECT item_id, item_name, stock_qty_raw, stock_packs, avg_purchase_rate, cost_value, mrp_value FROM master_only WHERE stock_qty_raw > 0 " +
                "ORDER BY item_name";
        return StreamingJdbcTemplate.streamQuery(sql, ps -> {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
        }, rs -> {
            writer.writeRow(List.of(
                    JdbcUtil.safeGetString(rs, "item_name"),
                    plain(JdbcUtil.safeGetBigDecimal(rs, "stock_qty_raw")),
                    money(JdbcUtil.safeGetBigDecimal(rs, "avg_purchase_rate")),
                    money(JdbcUtil.safeGetBigDecimal(rs, "cost_value")),
                    money(JdbcUtil.safeGetBigDecimal(rs, "mrp_value"))
            ));
        }, new StreamingJdbcTemplate.StreamOptions(fetchSize, 0));
    }

    private long streamInvoiceHistory(LocalDateTime start, LocalDateTime end, ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("ID", "Invoice No", "Date", "Customer", "Status", "Tax", "Net"));
        String sql = "SELECT s.id, s.invoice_no, s.invoice_date, COALESCE(c.name, 'Walk-in') AS customer_name, " +
                "COALESCE(s.status, 'Active') AS status, COALESCE(s.tax_amount, 0) AS tax_amount, COALESCE(s.net_amount, 0) AS net_amount " +
                "FROM sales_invoice s LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id " +
                "WHERE s.tenant_id = ? AND s.invoice_date BETWEEN ? AND ? ORDER BY s.invoice_date DESC, s.id DESC";
        return StreamingJdbcTemplate.streamQuery(sql, ps -> {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setTimestamp(2, Timestamp.valueOf(start));
            ps.setTimestamp(3, Timestamp.valueOf(end));
        }, rs -> writer.writeRow(List.of(
                Objects.toString(rs.getLong("id")),
                JdbcUtil.safeGetString(rs, "invoice_no"),
                Objects.toString(rs.getTimestamp("invoice_date"), ""),
                JdbcUtil.safeGetString(rs, "customer_name"),
                JdbcUtil.safeGetString(rs, "status"),
                money(JdbcUtil.safeGetBigDecimal(rs, "tax_amount")),
                money(JdbcUtil.safeGetBigDecimal(rs, "net_amount"))
        )), new StreamingJdbcTemplate.StreamOptions(fetchSize, 0));
    }

    private long streamPharmacyInspection(LocalDate start, LocalDate end, ReportRowWriter writer, int fetchSize) throws Exception {
        writer.writeHeader(List.of("Source", "Dispensed At", "Event", "Invoice", "Schedule", "Item", "Batch",
                "Qty", "Net Qty", "Patient", "Address", "Age", "Gender", "Doctor", "Doctor Reg",
                "Doctor Address", "RX", "Prescription Date", "Audit Ref", "Retained Until", "Status", "Dispensed By"));
        return h1RegisterDAO.streamAllScheduleRecordsForExport(
                start.atStartOfDay(),
                end.atTime(23, 59, 59),
                rs -> writer.writeRow(List.of(
                        JdbcUtil.safeGetString(rs, "source"),
                        Objects.toString(rs.getTimestamp("dispensed_at"), ""),
                        JdbcUtil.safeGetString(rs, "event_type"),
                        JdbcUtil.safeGetString(rs, "invoice_no"),
                        JdbcUtil.safeGetString(rs, "schedule_name"),
                        JdbcUtil.safeGetString(rs, "item_name"),
                        JdbcUtil.safeGetString(rs, "batch_no"),
                        Objects.toString(rs.getInt("quantity")),
                        Objects.toString(rs.getInt("quantity_net")),
                        JdbcUtil.safeGetString(rs, "patient_name"),
                        JdbcUtil.safeGetString(rs, "patient_address"),
                        Objects.toString(rs.getInt("patient_age")),
                        JdbcUtil.safeGetString(rs, "patient_gender"),
                        JdbcUtil.safeGetString(rs, "doctor_name"),
                        JdbcUtil.safeGetString(rs, "doctor_registration_no"),
                        JdbcUtil.safeGetString(rs, "doctor_address"),
                        JdbcUtil.safeGetString(rs, "rx_number"),
                        Objects.toString(rs.getDate("prescription_date"), ""),
                        JdbcUtil.safeGetString(rs, "audit_ref"),
                        Objects.toString(rs.getDate("retained_until"), ""),
                        JdbcUtil.safeGetString(rs, "record_status"),
                        JdbcUtil.safeGetString(rs, "dispensed_by")
                ))
        );
    }

    private static String normalizeHsn(String value) {
        String normalized = value == null ? "" : value.replaceAll("[^0-9]", "");
        return normalized.isBlank() ? "UNSPECIFIED" : normalized;
    }

    private static String money(BigDecimal value) {
        BigDecimal safe = value != null ? value : BigDecimal.ZERO;
        return safe.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String plain(BigDecimal value) {
        BigDecimal safe = value != null ? value : BigDecimal.ZERO;
        return safe.stripTrailingZeros().toPlainString();
    }
}
