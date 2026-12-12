package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.QueryResultCache;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class ExtendedReportDAO {
    private static final Logger logger = LoggerFactory.getLogger(ExtendedReportDAO.class);
    private final CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();

    @FunctionalInterface
    private interface ParameterBinder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    private void benchmarkQuery(String reportName, String sql, ParameterBinder binder) {
        if (!"true".equals(System.getProperty("performance.benchmark"))) {
            return;
        }
        String explainSql = "EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + sql;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(explainSql)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    logger.info("=== PERFORMANCE BENCHMARK: {} ===\n{}", reportName, rs.getString(1));
                }
            }
        } catch (Exception e) {
            logger.error("Failed to execute benchmark for " + reportName, e);
        }
    }

    public List<Map<String, Object>> getGstr3bTieOutReport(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "WITH period AS (" +
                "  SELECT ?::date AS start_date, ?::date AS end_date, ?::int AS tenant_id, ?::text AS tax_period" +
                "), outward_books_sales AS (" +
                "  SELECT COALESCE(SUM(COALESCE(si.taxable_value, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(si.tax_amount, 0)), 0) AS tax_amount " +
                "  FROM sales_item si " +
                "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "  JOIN period p ON TRUE " +
                "  WHERE sinv.invoice_date BETWEEN p.start_date AND (p.end_date + INTERVAL '1 day' - INTERVAL '1 second') " +
                "    AND si.tenant_id = p.tenant_id " +
                "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "    AND UPPER(COALESCE(si.gst_supply_category, 'TAXABLE')) = 'TAXABLE'" +
                "), outward_books_returns AS (" +
                "  SELECT COALESCE(SUM(COALESCE(sri.taxable_value, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(sri.tax_amount, 0)), 0) AS tax_amount " +
                "  FROM sales_return_item sri " +
                "  JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                "  JOIN period p ON TRUE " +
                "  WHERE sr.return_date BETWEEN p.start_date AND (p.end_date + INTERVAL '1 day' - INTERVAL '1 second') " +
                "    AND sri.tenant_id = p.tenant_id " +
                "    AND UPPER(COALESCE(sri.gst_supply_category, 'TAXABLE')) = 'TAXABLE'" +
                "), outward_books AS (" +
                "  SELECT COALESCE(obs.taxable_value, 0) - COALESCE(obr.taxable_value, 0) AS taxable_value, " +
                "         COALESCE(obs.tax_amount, 0) - COALESCE(obr.tax_amount, 0) AS tax_amount " +
                "  FROM outward_books_sales obs CROSS JOIN outward_books_returns obr" +
                "), inward_books_purchases AS (" +
                "  SELECT COALESCE(SUM(COALESCE(pi.net_amount, 0) - COALESCE(pi.tax_amount, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(pi.tax_amount, 0)), 0) AS tax_amount " +
                "  FROM purchase_item pi " +
                "  JOIN purchase_invoice pinv ON pi.purchase_id = pinv.id AND pinv.tenant_id = pi.tenant_id " +
                "  JOIN period p ON TRUE " +
                "  WHERE pinv.invoice_date BETWEEN p.start_date AND (p.end_date + INTERVAL '1 day' - INTERVAL '1 second') " +
                "    AND pi.tenant_id = p.tenant_id" +
                "), inward_books_returns AS (" +
                "  SELECT COALESCE(SUM(COALESCE(pri.taxable_value, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(pri.tax_amount, 0)), 0) AS tax_amount " +
                "  FROM purchase_return_item pri " +
                "  JOIN purchase_return pr ON pri.return_id = pr.id AND pr.tenant_id = pri.tenant_id " +
                "  JOIN period p ON TRUE " +
                "  WHERE pr.return_date BETWEEN p.start_date AND (p.end_date + INTERVAL '1 day' - INTERVAL '1 second') " +
                "    AND pri.tenant_id = p.tenant_id " +
                "    AND COALESCE(pr.financial_impact_applied, FALSE) = TRUE" +
                "), inward_books AS (" +
                "  SELECT COALESCE(ibp.taxable_value, 0) - COALESCE(ibr.taxable_value, 0) AS taxable_value, " +
                "         COALESCE(ibp.tax_amount, 0) - COALESCE(ibr.tax_amount, 0) AS tax_amount " +
                "  FROM inward_books_purchases ibp CROSS JOIN inward_books_returns ibr" +
                "), portal_2b AS (" +
                "  SELECT COALESCE(SUM(COALESCE(pd.taxable_value, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(pd.total_tax, 0)), 0) AS tax_amount " +
                "  FROM gst_portal_purchase_doc pd " +
                "  JOIN period p ON TRUE " +
                "  WHERE pd.tenant_id = p.tenant_id AND pd.source_type = 'GSTR2B' AND pd.tax_period = p.tax_period" +
                "), portal_ims_pending AS (" +
                "  SELECT COUNT(*) AS pending_count " +
                "  FROM gst_portal_purchase_doc pd " +
                "  JOIN period p ON TRUE " +
                "  WHERE pd.tenant_id = p.tenant_id AND pd.source_type = 'IMS' AND pd.tax_period = p.tax_period " +
                "    AND UPPER(COALESCE(pd.ims_action, '')) = 'PENDING'" +
                ") " +
                "SELECT * FROM (" +
                "  SELECT 'Outward taxable (Books)' AS metric, ob.taxable_value AS books_value, NULL::numeric AS portal_value, NULL::numeric AS delta, " +
                "         'Based on taxable sales net of sales returns/credit notes for the selected month.' AS note " +
                "  FROM outward_books ob " +
                "  UNION ALL " +
                "  SELECT 'Outward tax (Books)' AS metric, ob.tax_amount AS books_value, NULL::numeric AS portal_value, NULL::numeric AS delta, " +
                "         'Based on sales tax net of sales returns/credit notes for the selected month.' AS note " +
                "  FROM outward_books ob " +
                "  UNION ALL " +
                "  SELECT 'Inward taxable (Books)' AS metric, ib.taxable_value AS books_value, NULL::numeric AS portal_value, NULL::numeric AS delta, " +
                "         'Based on purchase taxable value net of purchase returns/debit notes affecting books for the selected month.' AS note " +
                "  FROM inward_books ib " +
                "  UNION ALL " +
                "  SELECT 'Inward tax (Books)' AS metric, ib.tax_amount AS books_value, NULL::numeric AS portal_value, NULL::numeric AS delta, " +
                "         'Based on purchase tax net of purchase returns/debit notes affecting books for the selected month.' AS note " +
                "  FROM inward_books ib " +
                "  UNION ALL " +
                "  SELECT 'Inward taxable (Portal 2B)' AS metric, NULL::numeric AS books_value, p2b.taxable_value AS portal_value, NULL::numeric AS delta, " +
                "         'Based on imported GSTR-2B portal taxable value for the tax period.' AS note " +
                "  FROM portal_2b p2b " +
                "  UNION ALL " +
                "  SELECT 'Inward tax (Portal 2B)' AS metric, NULL::numeric AS books_value, p2b.tax_amount AS portal_value, NULL::numeric AS delta, " +
                "         'Based on imported GSTR-2B portal tax for the tax period.' AS note " +
                "  FROM portal_2b p2b " +
                "  UNION ALL " +
                "  SELECT 'Books vs Portal 2B tax delta' AS metric, ib.tax_amount AS books_value, p2b.tax_amount AS portal_value, " +
                "         (COALESCE(ib.tax_amount, 0) - COALESCE(p2b.tax_amount, 0)) AS delta, " +
                "         'Positive means books tax is higher than portal 2B for the selected period.' AS note " +
                "  FROM inward_books ib CROSS JOIN portal_2b p2b " +
                "  UNION ALL " +
                "  SELECT 'IMS pending invoices' AS metric, NULL::numeric AS books_value, NULL::numeric AS portal_value, NULL::numeric AS delta, " +
                "         ('Pending: ' || p.pending_count::text || ' invoices in IMS for the tax period.') AS note " +
                "  FROM portal_ims_pending p" +
                ") t";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            String taxPeriod = startDate.withDayOfMonth(1).toString().substring(0, 7);
            int idx = 1;
            ps.setObject(idx++, startDate);
            ps.setObject(idx++, endDate);
            ps.setInt(idx++, tenantId);
            ps.setString(idx++, taxPeriod);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("metric", JdbcUtil.safeGetString(rs, "metric"));
                    row.put("books_value", JdbcUtil.safeGetBigDecimal(rs, "books_value"));
                    row.put("portal_value", JdbcUtil.safeGetBigDecimal(rs, "portal_value"));
                    row.put("delta", JdbcUtil.safeGetBigDecimal(rs, "delta"));
                    row.put("note", JdbcUtil.safeGetString(rs, "note"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating GSTR-3B tie-out report", e);
        }
        return rows;
    }

    /**
     * Draft GSTR-3B figures computed from books, plus limited portal reference values where available.
     * This is a working paper export for accountants, not a statutory JSON generator.
     */
    public List<Map<String, Object>> getGstr3bDraftBooksReport(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "WITH period AS (" +
                "  SELECT ?::date AS start_date, ?::date AS end_date, ?::int AS tenant_id, ?::text AS tax_period" +
                "), outward_taxable_sales AS (" +
                "  SELECT COALESCE(SUM(COALESCE(si.taxable_value, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(si.tax_amount, 0) - COALESCE(si.cgst_amount, 0) - COALESCE(si.sgst_amount, 0)), 0) AS igst, " +
                "         COALESCE(SUM(COALESCE(si.cgst_amount, 0)), 0) AS cgst, " +
                "         COALESCE(SUM(COALESCE(si.sgst_amount, 0)), 0) AS sgst, " +
                "         COALESCE(SUM(COALESCE(si.tax_amount, 0)), 0) AS total_tax " +
                "  FROM sales_item si " +
                "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "  JOIN period p ON TRUE " +
                "  WHERE sinv.invoice_date BETWEEN p.start_date AND (p.end_date + INTERVAL '1 day' - INTERVAL '1 second') " +
                "    AND si.tenant_id = p.tenant_id " +
                "    AND (sinv.status IS NULL OR sinv.status <> 'Cancelled') " +
                "    AND UPPER(COALESCE(si.gst_supply_category, 'TAXABLE')) = 'TAXABLE'" +
                "), outward_taxable_returns AS (" +
                "  SELECT COALESCE(SUM(COALESCE(sri.taxable_value, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(sri.tax_amount, 0) - COALESCE(sri.cgst_amount, 0) - COALESCE(sri.sgst_amount, 0)), 0) AS igst, " +
                "         COALESCE(SUM(COALESCE(sri.cgst_amount, 0)), 0) AS cgst, " +
                "         COALESCE(SUM(COALESCE(sri.sgst_amount, 0)), 0) AS sgst, " +
                "         COALESCE(SUM(COALESCE(sri.tax_amount, 0)), 0) AS total_tax " +
                "  FROM sales_return_item sri " +
                "  JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                "  JOIN period p ON TRUE " +
                "  WHERE sr.return_date BETWEEN p.start_date AND (p.end_date + INTERVAL '1 day' - INTERVAL '1 second') " +
                "    AND sri.tenant_id = p.tenant_id " +
                "    AND UPPER(COALESCE(sri.gst_supply_category, 'TAXABLE')) = 'TAXABLE'" +
                "), outward_taxable AS (" +
                "  SELECT COALESCE(ots.taxable_value, 0) - COALESCE(otr.taxable_value, 0) AS taxable_value, " +
                "         COALESCE(ots.igst, 0) - COALESCE(otr.igst, 0) AS igst, " +
                "         COALESCE(ots.cgst, 0) - COALESCE(otr.cgst, 0) AS cgst, " +
                "         COALESCE(ots.sgst, 0) - COALESCE(otr.sgst, 0) AS sgst, " +
                "         COALESCE(ots.total_tax, 0) - COALESCE(otr.total_tax, 0) AS total_tax " +
                "  FROM outward_taxable_sales ots CROSS JOIN outward_taxable_returns otr" +
                "), outward_non_taxable AS (" +
                "  SELECT supply_category, COALESCE(SUM(taxable_value), 0) AS taxable_value, COALESCE(SUM(total_value), 0) AS total_value " +
                "  FROM (" +
                "    SELECT UPPER(COALESCE(si.gst_supply_category, '')) AS supply_category, " +
                "           COALESCE(si.taxable_value, 0) AS taxable_value, COALESCE(si.net_amount, 0) AS total_value " +
                "    FROM sales_item si " +
                "    JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "    JOIN period p ON TRUE " +
                "    WHERE sinv.invoice_date BETWEEN p.start_date AND (p.end_date + INTERVAL '1 day' - INTERVAL '1 second') " +
                "      AND si.tenant_id = p.tenant_id " +
                "      AND (sinv.status IS NULL OR sinv.status <> 'Cancelled') " +
                "      AND UPPER(COALESCE(si.gst_supply_category, 'TAXABLE')) <> 'TAXABLE' " +
                "    UNION ALL " +
                "    SELECT UPPER(COALESCE(sri.gst_supply_category, '')) AS supply_category, " +
                "           -COALESCE(sri.taxable_value, 0) AS taxable_value, -COALESCE(sri.net_amount, 0) AS total_value " +
                "    FROM sales_return_item sri " +
                "    JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                "    JOIN period p ON TRUE " +
                "    WHERE sr.return_date BETWEEN p.start_date AND (p.end_date + INTERVAL '1 day' - INTERVAL '1 second') " +
                "      AND sri.tenant_id = p.tenant_id " +
                "      AND UPPER(COALESCE(sri.gst_supply_category, 'TAXABLE')) <> 'TAXABLE' " +
                "  ) x GROUP BY supply_category" +
                "), inward_itc_registered_purchases AS (" +
                "  SELECT COALESCE(SUM(COALESCE(pi.net_amount, 0) - COALESCE(pi.tax_amount, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(pi.tax_amount, 0) - COALESCE(pi.cgst_amount, 0) - COALESCE(pi.sgst_amount, 0)), 0) AS igst, " +
                "         COALESCE(SUM(COALESCE(pi.cgst_amount, 0)), 0) AS cgst, " +
                "         COALESCE(SUM(COALESCE(pi.sgst_amount, 0)), 0) AS sgst, " +
                "         COALESCE(SUM(COALESCE(pi.tax_amount, 0)), 0) AS total_tax " +
                "  FROM purchase_item pi " +
                "  JOIN purchase_invoice pinv ON pi.purchase_id = pinv.id AND pinv.tenant_id = pi.tenant_id " +
                "  LEFT JOIN vendor v ON pinv.vendor_id = v.id AND v.tenant_id = pinv.tenant_id " +
                "  JOIN period p ON TRUE " +
                "  WHERE pinv.invoice_date BETWEEN p.start_date AND p.end_date " +
                "    AND pi.tenant_id = p.tenant_id " +
                "    AND COALESCE(pinv.is_reverse_charge, FALSE) = FALSE " +
                "    AND COALESCE(NULLIF(TRIM(COALESCE(v.gst_no, '')), ''), '') <> ''" +
                "), inward_itc_registered_returns AS (" +
                "  SELECT COALESCE(SUM(COALESCE(pri.taxable_value, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(pri.igst_amount, 0)), 0) AS igst, " +
                "         COALESCE(SUM(COALESCE(pri.cgst_amount, 0)), 0) AS cgst, " +
                "         COALESCE(SUM(COALESCE(pri.sgst_amount, 0)), 0) AS sgst, " +
                "         COALESCE(SUM(COALESCE(pri.tax_amount, 0)), 0) AS total_tax " +
                "  FROM purchase_return_item pri " +
                "  JOIN purchase_return pr ON pri.return_id = pr.id AND pr.tenant_id = pri.tenant_id " +
                "  JOIN purchase_invoice pinv ON pr.purchase_id = pinv.id AND pinv.tenant_id = pr.tenant_id " +
                "  LEFT JOIN vendor v ON pinv.vendor_id = v.id AND v.tenant_id = pinv.tenant_id " +
                "  JOIN period p ON TRUE " +
                "  WHERE pr.return_date BETWEEN p.start_date AND p.end_date " +
                "    AND pri.tenant_id = p.tenant_id " +
                "    AND COALESCE(pr.financial_impact_applied, FALSE) = TRUE " +
                "    AND COALESCE(pinv.is_reverse_charge, FALSE) = FALSE " +
                "    AND COALESCE(NULLIF(TRIM(COALESCE(v.gst_no, '')), ''), '') <> ''" +
                "), inward_itc_registered AS (" +
                "  SELECT COALESCE(iip.taxable_value, 0) - COALESCE(iir.taxable_value, 0) AS taxable_value, " +
                "         COALESCE(iip.igst, 0) - COALESCE(iir.igst, 0) AS igst, " +
                "         COALESCE(iip.cgst, 0) - COALESCE(iir.cgst, 0) AS cgst, " +
                "         COALESCE(iip.sgst, 0) - COALESCE(iir.sgst, 0) AS sgst, " +
                "         COALESCE(iip.total_tax, 0) - COALESCE(iir.total_tax, 0) AS total_tax " +
                "  FROM inward_itc_registered_purchases iip CROSS JOIN inward_itc_registered_returns iir" +
                "), inward_rcm_purchases AS (" +
                "  SELECT COALESCE(SUM(COALESCE(pi.net_amount, 0) - COALESCE(pi.tax_amount, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(pi.tax_amount, 0) - COALESCE(pi.cgst_amount, 0) - COALESCE(pi.sgst_amount, 0)), 0) AS igst, " +
                "         COALESCE(SUM(COALESCE(pi.cgst_amount, 0)), 0) AS cgst, " +
                "         COALESCE(SUM(COALESCE(pi.sgst_amount, 0)), 0) AS sgst, " +
                "         COALESCE(SUM(COALESCE(pi.tax_amount, 0)), 0) AS total_tax " +
                "  FROM purchase_item pi " +
                "  JOIN purchase_invoice pinv ON pi.purchase_id = pinv.id AND pinv.tenant_id = pi.tenant_id " +
                "  JOIN period p ON TRUE " +
                "  WHERE pinv.invoice_date BETWEEN p.start_date AND p.end_date " +
                "    AND pi.tenant_id = p.tenant_id " +
                "    AND COALESCE(pinv.is_reverse_charge, FALSE) = TRUE" +
                "), inward_rcm_returns AS (" +
                "  SELECT COALESCE(SUM(COALESCE(pri.taxable_value, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(pri.igst_amount, 0)), 0) AS igst, " +
                "         COALESCE(SUM(COALESCE(pri.cgst_amount, 0)), 0) AS cgst, " +
                "         COALESCE(SUM(COALESCE(pri.sgst_amount, 0)), 0) AS sgst, " +
                "         COALESCE(SUM(COALESCE(pri.tax_amount, 0)), 0) AS total_tax " +
                "  FROM purchase_return_item pri " +
                "  JOIN purchase_return pr ON pri.return_id = pr.id AND pr.tenant_id = pri.tenant_id " +
                "  JOIN purchase_invoice pinv ON pr.purchase_id = pinv.id AND pinv.tenant_id = pr.tenant_id " +
                "  JOIN period p ON TRUE " +
                "  WHERE pr.return_date BETWEEN p.start_date AND p.end_date " +
                "    AND pri.tenant_id = p.tenant_id " +
                "    AND COALESCE(pr.financial_impact_applied, FALSE) = TRUE " +
                "    AND COALESCE(pinv.is_reverse_charge, FALSE) = TRUE" +
                "), inward_rcm AS (" +
                "  SELECT COALESCE(irp.taxable_value, 0) - COALESCE(irr.taxable_value, 0) AS taxable_value, " +
                "         COALESCE(irp.igst, 0) - COALESCE(irr.igst, 0) AS igst, " +
                "         COALESCE(irp.cgst, 0) - COALESCE(irr.cgst, 0) AS cgst, " +
                "         COALESCE(irp.sgst, 0) - COALESCE(irr.sgst, 0) AS sgst, " +
                "         COALESCE(irp.total_tax, 0) - COALESCE(irr.total_tax, 0) AS total_tax " +
                "  FROM inward_rcm_purchases irp CROSS JOIN inward_rcm_returns irr" +
                "), portal_2b AS (" +
                "  SELECT COALESCE(SUM(COALESCE(pd.taxable_value, 0)), 0) AS taxable_value, " +
                "         COALESCE(SUM(COALESCE(pd.total_tax, 0)), 0) AS total_tax " +
                "  FROM gst_portal_purchase_doc pd " +
                "  JOIN period p ON TRUE " +
                "  WHERE pd.tenant_id = p.tenant_id AND pd.source_type = 'GSTR2B' AND pd.tax_period = p.tax_period" +
                "), ims_pending AS (" +
                "  SELECT COUNT(*) AS pending_count " +
                "  FROM gst_portal_purchase_doc pd " +
                "  JOIN period p ON TRUE " +
                "  WHERE pd.tenant_id = p.tenant_id AND pd.source_type = 'IMS' AND pd.tax_period = p.tax_period " +
                "    AND UPPER(COALESCE(pd.ims_action, '')) = 'PENDING'" +
                ") " +
                "SELECT * FROM (" +
                "  SELECT '3.1' AS table_code, 'Outward taxable supplies' AS metric, ot.taxable_value, ot.igst, ot.cgst, ot.sgst, ot.total_tax, " +
                "         'Derived from taxable sales net of sales returns/credit notes for the month.' AS note " +
                "  FROM outward_taxable ot " +
                "  UNION ALL " +
                "  SELECT '3.1' AS table_code, 'Outward nil rated/exempt/non-GST supplies' AS metric, COALESCE(SUM(taxable_value), 0) AS taxable_value, 0::numeric AS igst, 0::numeric AS cgst, 0::numeric AS sgst, 0::numeric AS total_tax, " +
                "         'Consolidated nil rated, exempt, and non-GST outward supplies.' AS note " +
                "  FROM outward_non_taxable " +
                "  UNION ALL " +
                "  SELECT '3.1' AS table_code, 'Inward supplies liable to RCM (tax)' AS metric, ir.taxable_value, ir.igst, ir.cgst, ir.sgst, ir.total_tax, " +
                "         'Derived from reverse-charge purchases net of related return/debit-note reductions.' AS note " +
                "  FROM inward_rcm ir " +
                "  UNION ALL " +
                "  SELECT '4(A)' AS table_code, 'ITC available (All other ITC)' AS metric, ii.taxable_value, ii.igst, ii.cgst, ii.sgst, ii.total_tax, " +
                "         'Standard ITC from registered inward supplies (non-RCM) net of purchase returns.' AS note " +
                "  FROM inward_itc_registered ii " +
                "  UNION ALL " +
                "  SELECT '5' AS table_code, 'Exempt/Nil rated/Non-GST inward supplies' AS metric, 0::numeric AS taxable_value, 0::numeric AS igst, 0::numeric AS cgst, 0::numeric AS sgst, 0::numeric AS total_tax, " +
                "         'Inward supplies from composition dealers, nil rated, or exempt suppliers.' AS note " +
                "  WHERE FALSE" + // Placeholder for now
                ") t";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            String taxPeriod = startDate.withDayOfMonth(1).toString().substring(0, 7);
            int idx = 1;
            ps.setObject(idx++, startDate);
            ps.setObject(idx++, endDate);
            ps.setInt(idx++, tenantId);
            ps.setString(idx, taxPeriod);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("table_code", JdbcUtil.safeGetString(rs, "table_code"));
                    row.put("metric", JdbcUtil.safeGetString(rs, "metric"));
                    row.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
                    row.put("igst", JdbcUtil.safeGetBigDecimal(rs, "igst"));
                    row.put("cgst", JdbcUtil.safeGetBigDecimal(rs, "cgst"));
                    row.put("sgst", JdbcUtil.safeGetBigDecimal(rs, "sgst"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("note", JdbcUtil.safeGetString(rs, "note"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating GSTR-3B draft (books) report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getSalesSummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        // FIX GAP 1: Net sales returns — show NET daily revenue instead of GROSS
        String sql = "WITH daily_sales AS (" +
                "  SELECT DATE(invoice_date) AS report_date," +
                "    COUNT(*) AS invoice_count," +
                "    SUM(COALESCE(total_amount, 0)) AS gross_amount," +
                "    SUM(COALESCE(discount_amount, 0)) AS discount_amount," +
                "    SUM(COALESCE(taxable_amount, 0)) AS total_taxable," +
                "    SUM(COALESCE(tax_amount, 0)) AS total_tax," +
                "    SUM(COALESCE(net_amount, 0)) AS total_net" +
                "  FROM sales_invoice" +
                "  WHERE invoice_date BETWEEN ? AND ?" +
                "    AND tenant_id = ? AND (status IS NULL OR status != 'Cancelled')" +
                "  GROUP BY DATE(invoice_date)" +
                "), daily_returns AS (" +
                "  SELECT DATE(return_date) AS report_date," +
                "    0 AS invoice_count," +
                "    0::numeric AS gross_amount," +
                "    -SUM(COALESCE(sri.discount_amount, 0)) AS discount_amount," +
                "    -SUM(COALESCE(sri.taxable_value, 0)) AS total_taxable," +
                "    -SUM(COALESCE(sri.tax_amount, 0)) AS total_tax," +
                "    -SUM(COALESCE(sri.net_amount, 0)) AS total_net" +
                "  FROM sales_return sr JOIN sales_return_item sri ON sri.return_id = sr.id AND sri.tenant_id = sr.tenant_id" +
                "  WHERE sr.return_date BETWEEN ? AND ? AND sr.tenant_id = ?" +
                "  GROUP BY DATE(sr.return_date)" +
                ")" +
                "SELECT report_date, SUM(invoice_count) AS invoice_count," +
                "  SUM(gross_amount) AS gross_amount, SUM(discount_amount) AS discount_amount," +
                "  SUM(total_taxable) AS total_taxable, SUM(total_tax) AS total_tax," +
                "  SUM(total_net) AS total_net" +
                " FROM (SELECT * FROM daily_sales UNION ALL SELECT * FROM daily_returns) combined" +
                " GROUP BY report_date ORDER BY report_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            Timestamp startTs = Timestamp.valueOf(startDate.atStartOfDay());
            Timestamp endTs = Timestamp.valueOf(endDate.atTime(23, 59, 59));
            // Sales CTE params
            ps.setTimestamp(1, startTs);
            ps.setTimestamp(2, endTs);
            ps.setInt(3, tenantId);
            // Returns CTE params
            ps.setTimestamp(4, startTs);
            ps.setTimestamp(5, endTs);
            ps.setInt(6, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("invoice_count", JdbcUtil.safeGetInt(rs, "invoice_count"));
                    row.put("gross_amount", JdbcUtil.safeGetBigDecimal(rs, "gross_amount"));
                    row.put("discount_amount", JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    row.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating sales summary report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getPurchaseSummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        // FIX GAP 6: Show purchase invoices and purchase returns as separate rows for transparency
        String sql = "SELECT pi.invoice_date AS report_date, " +
                "v.name AS vendor_name, " +
                "pi.vendor_invoice_no, " +
                "('PUR-' || pi.id) AS invoice_no, " +
                "COALESCE(pi.total_amount, 0) AS gross_amount, " +
                "COALESCE(pi.discount_amount, 0) AS discount_amount, " +
                "(COALESCE(pi.net_amount, 0) - COALESCE(pi.tax_amount, 0)) AS total_taxable, " +
                "COALESCE(pi.tax_amount, 0) AS total_tax, " +
                "COALESCE(pi.net_amount, 0) AS total_net " +
                "FROM purchase_invoice pi " +
                "JOIN vendor v ON pi.vendor_id = v.id AND v.tenant_id = pi.tenant_id " +
                "WHERE pi.invoice_date BETWEEN ? AND ? " +
                "AND pi.tenant_id = ? " +
                "UNION ALL " +
                "SELECT pr.return_date::timestamp AS report_date, " +
                "v.name AS vendor_name, " +
                "pr.return_no AS vendor_invoice_no, " +
                "('RET-' || pr.id) AS invoice_no, " +
                "-COALESCE(pr.total_amount, 0) AS gross_amount, " +
                "0::numeric AS discount_amount, " +
                "-(COALESCE(pr.net_amount, 0) - COALESCE(pr.tax_amount, 0)) AS total_taxable, " +
                "-COALESCE(pr.tax_amount, 0) AS total_tax, " +
                "-COALESCE(pr.net_amount, 0) AS total_net " +
                "FROM purchase_return pr " +
                "JOIN vendor v ON pr.vendor_id = v.id AND v.tenant_id = pr.tenant_id " +
                "WHERE pr.return_date BETWEEN ? AND ? " +
                "AND pr.tenant_id = ? " +
                "ORDER BY report_date DESC, invoice_no DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            // Purchase invoice params
            ps.setObject(1, startDate);
            ps.setObject(2, endDate);
            ps.setInt(3, tenantId);
            // Purchase return params
            ps.setObject(4, startDate);
            ps.setObject(5, endDate);
            ps.setInt(6, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("vendor_invoice_no", JdbcUtil.safeGetString(rs, "vendor_invoice_no"));
                    row.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
                    row.put("gross_amount", JdbcUtil.safeGetBigDecimal(rs, "gross_amount"));
                    row.put("discount_amount", JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    row.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }            }
        } catch (SQLException e) {
            logger.error("Error generating purchase summary report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getItemWisePurchaseSummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        // FIX GAP 6: Net purchase returns from item-wise purchase totals
        String sql = "SELECT item_name, variant_name," +
                "  SUM(invoice_count) AS invoice_count," +
                "  SUM(purchased_qty) AS purchased_qty," +
                "  SUM(free_qty) AS free_qty," +
                "  ROUND(AVG(avg_rate)::numeric, 2) AS avg_rate," +
                "  ROUND(AVG(avg_tax_percent)::numeric, 2) AS avg_tax_percent," +
                "  SUM(total_taxable) AS total_taxable," +
                "  SUM(total_tax) AS total_tax," +
                "  SUM(total_net) AS total_net" +
                " FROM (" +
                "  SELECT COALESCE(NULLIF(TRIM(pi.item_name), ''), i.name) AS item_name," +
                "    iv.variant_name," +
                "    COUNT(DISTINCT p.id) AS invoice_count," +
                "    SUM((COALESCE(pi.quantity, 0) * COALESCE(pi.unit_ratio, 1)) + COALESCE(pi.loose_quantity, 0)) AS purchased_qty," +
                "    SUM(COALESCE(pi.free_quantity, 0) * COALESCE(pi.unit_ratio, 1)) AS free_qty," +
                "    AVG(COALESCE(pi.purchase_rate, 0)) AS avg_rate," +
                "    AVG(COALESCE(pi.tax_percent, 0)) AS avg_tax_percent," +
                "    SUM(CASE WHEN COALESCE(pi.taxable_value, 0) = 0 " +
                "             THEN GREATEST(COALESCE(pi.net_amount, 0) - COALESCE(pi.tax_amount, 0), 0) " +
                "             ELSE pi.taxable_value END) AS total_taxable," +
                "    SUM(COALESCE(pi.tax_amount, 0)) AS total_tax," +
                "    SUM(COALESCE(pi.net_amount, 0)) AS total_net" +
                "  FROM purchase_item pi" +
                "  JOIN purchase_invoice p ON pi.purchase_id = p.id AND p.tenant_id = pi.tenant_id" +
                "  LEFT JOIN item i ON pi.item_id = i.id AND i.tenant_id = pi.tenant_id" +
                "  LEFT JOIN item_variant iv ON pi.variant_id = iv.id AND iv.tenant_id = pi.tenant_id" +
                "  WHERE p.invoice_date BETWEEN ? AND ? AND pi.tenant_id = ? AND p.tenant_id = ?" +
                "  GROUP BY COALESCE(NULLIF(TRIM(pi.item_name), ''), i.name), iv.variant_name" +
                "  UNION ALL" +
                "  SELECT COALESCE(i.name, 'Unknown') AS item_name," +
                "    iv.variant_name," +
                "    0 AS invoice_count," +
                "    -SUM((COALESCE(pri.quantity, 0) * COALESCE(pri.unit_ratio, 1)) + COALESCE(pri.loose_quantity, 0)) AS purchased_qty," +
                "    0::numeric AS free_qty," +
                "    AVG(COALESCE(pri.rate, 0)) AS avg_rate," +
                "    NULL::numeric AS avg_tax_percent," +
                "    -SUM(COALESCE(pri.taxable_value, 0)) AS total_taxable," +
                "    -SUM(COALESCE(pri.tax_amount, 0)) AS total_tax," +
                "    -SUM(COALESCE(pri.net_amount, 0)) AS total_net" +
                "  FROM purchase_return_item pri" +
                "  JOIN purchase_return pr ON pri.return_id = pr.id AND pr.tenant_id = pri.tenant_id" +
                "  LEFT JOIN item i ON pri.item_id = i.id AND i.tenant_id = pri.tenant_id" +
                "  LEFT JOIN item_variant iv ON pri.variant_id = iv.id AND iv.tenant_id = pri.tenant_id" +
                "  WHERE pr.return_date BETWEEN ? AND ? AND pri.tenant_id = ? AND pr.tenant_id = ?" +
                "  GROUP BY COALESCE(i.name, 'Unknown'), iv.variant_name" +
                " ) combined" +
                " GROUP BY item_name, variant_name" +
                " ORDER BY total_net DESC, item_name ASC, variant_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            // Purchase items params
            ps.setObject(1, startDate);
            ps.setObject(2, endDate);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            // Purchase return items params
            ps.setObject(5, startDate);
            ps.setObject(6, endDate);
            ps.setInt(7, tenantId);
            ps.setInt(8, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("variant_name", JdbcUtil.safeGetString(rs, "variant_name"));
                    row.put("invoice_count", JdbcUtil.safeGetInt(rs, "invoice_count"));
                    row.put("purchased_qty", JdbcUtil.safeGetBigDecimal(rs, "purchased_qty"));
                    row.put("free_qty", JdbcUtil.safeGetBigDecimal(rs, "free_qty"));
                    row.put("avg_rate", JdbcUtil.safeGetBigDecimal(rs, "avg_rate"));
                    row.put("avg_tax_percent", JdbcUtil.safeGetBigDecimal(rs, "avg_tax_percent"));
                    row.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating item wise purchase report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getSalesReturnSummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT sr.return_no, " +
                "DATE(sr.return_date) AS report_date, " +
                "si.invoice_no AS ref_invoice, " +
                "COALESCE(sr.total_amount, 0) AS total_amount, " +
                "COALESCE((SELECT SUM(sri.taxable_value) FROM sales_return_item sri "
                + "WHERE sri.return_id = sr.id AND sri.tenant_id = sr.tenant_id), "
                + "COALESCE(sr.net_amount, 0) - COALESCE(sr.tax_amount, 0)) AS total_taxable, " +
                "COALESCE((SELECT SUM(sri.tax_amount) FROM sales_return_item sri "
                + "WHERE sri.return_id = sr.id AND sri.tenant_id = sr.tenant_id), COALESCE(sr.tax_amount, 0)) AS total_tax, " +
                "COALESCE(sr.net_amount, 0) AS total_net, " +
                "GREATEST(COALESCE(sr.net_amount, 0) - COALESCE(sr.refund_amount, 0), 0) AS redeemable_amount " +
                "FROM sales_return sr " +
                "LEFT JOIN sales_invoice si ON sr.sales_id = si.id AND si.tenant_id = sr.tenant_id " +
                "WHERE sr.return_date BETWEEN ? AND ? " +
                "AND sr.tenant_id = ? " +
                "ORDER BY sr.return_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("return_no", JdbcUtil.safeGetString(rs, "return_no"));
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("ref_invoice", JdbcUtil.safeGetString(rs, "ref_invoice"));
                    row.put("total_amount", JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
                    row.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    row.put("redeemable_amount", JdbcUtil.safeGetBigDecimal(rs, "redeemable_amount"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating sales return summary", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getPurchaseReturnSummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT pr.return_no, " +
                "DATE(pr.return_date) AS report_date, " +
                "pi.invoice_no AS ref_invoice, " +
                "COALESCE(pr.total_amount, 0) AS total_amount, " +
                "COALESCE((SELECT SUM(pri.taxable_value) FROM purchase_return_item pri "
                + "WHERE pri.return_id = pr.id AND pri.tenant_id = pr.tenant_id), "
                + "COALESCE(pr.net_amount, 0) - COALESCE(pr.tax_amount, 0)) AS total_taxable, " +
                "COALESCE((SELECT SUM(pri.tax_amount) FROM purchase_return_item pri "
                + "WHERE pri.return_id = pr.id AND pri.tenant_id = pr.tenant_id), COALESCE(pr.tax_amount, 0)) AS total_tax, " +
                "COALESCE(pr.net_amount, 0) AS total_net " +
                "FROM purchase_return pr " +
                "LEFT JOIN purchase_invoice pi ON pr.purchase_id = pi.id AND pi.tenant_id = pr.tenant_id " +
                "WHERE pr.return_date BETWEEN ? AND ? " +
                "AND pr.tenant_id = ? " +
                "AND COALESCE(pr.financial_impact_applied, FALSE) = TRUE " +
                "ORDER BY pr.return_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("return_no", JdbcUtil.safeGetString(rs, "return_no"));
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("ref_invoice", JdbcUtil.safeGetString(rs, "ref_invoice"));
                    row.put("total_amount", JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
                    row.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating purchase return summary", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getItemWiseSalesReturn(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT i.name AS item_name, " +
                "iv.variant_name, " +
                "COUNT(DISTINCT sr.id) AS return_count, " +
                "SUM((COALESCE(sri.quantity, 0) * COALESCE(sri.unit_ratio, 1)) " +
                "+ COALESCE(sri.loose_quantity, 0) + (COALESCE(sri.free_quantity, 0) * COALESCE(sri.unit_ratio, 1))) AS total_qty, " +
                "ROUND(AVG(COALESCE(sri.rate, 0))::numeric, 2) AS avg_rate, " +
                "SUM(COALESCE(sri.taxable_value, 0)) AS total_taxable, " +
                "SUM(COALESCE(sri.tax_amount, 0)) AS total_tax, " +
                "SUM(COALESCE(sri.net_amount, 0)) AS total_net " +
                "FROM sales_return_item sri " +
                "JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                "LEFT JOIN item i ON sri.item_id = i.id AND i.tenant_id = sri.tenant_id " +
                "LEFT JOIN item_variant iv ON sri.variant_id = iv.id AND iv.tenant_id = sri.tenant_id " +
                "WHERE sr.return_date BETWEEN ? AND ? " +
                "AND sri.tenant_id = ? AND sr.tenant_id = ? " +
                "GROUP BY i.name, iv.variant_name " +
                "ORDER BY total_net DESC, item_name ASC, variant_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("variant_name", JdbcUtil.safeGetString(rs, "variant_name"));
                    row.put("return_count", JdbcUtil.safeGetInt(rs, "return_count"));
                    row.put("total_qty", JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
                    row.put("avg_rate", JdbcUtil.safeGetBigDecimal(rs, "avg_rate"));
                    row.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating item wise sales return report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getItemWisePurchaseReturn(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT i.name AS item_name, " +
                "iv.variant_name, " +
                "COUNT(DISTINCT pr.id) AS return_count, " +
                "SUM((COALESCE(pri.quantity, 0) * COALESCE(pri.unit_ratio, 1)) " +
                "+ COALESCE(pri.loose_quantity, 0) + (COALESCE(pri.free_quantity, 0) * COALESCE(pri.unit_ratio, 1))) AS total_qty, " +
                "ROUND(AVG(COALESCE(pri.rate, 0))::numeric, 2) AS avg_rate, " +
                "SUM(COALESCE(pri.taxable_value, 0)) AS total_taxable, " +
                "SUM(COALESCE(pri.tax_amount, 0)) AS total_tax, " +
                "SUM(COALESCE(pri.net_amount, 0)) AS total_net " +
                "FROM purchase_return_item pri " +
                "JOIN purchase_return pr ON pri.return_id = pr.id AND pr.tenant_id = pri.tenant_id " +
                "LEFT JOIN item i ON pri.item_id = i.id AND i.tenant_id = pri.tenant_id " +
                "LEFT JOIN item_variant iv ON pri.variant_id = iv.id AND iv.tenant_id = pri.tenant_id " +
                "WHERE pr.return_date BETWEEN ? AND ? " +
                "AND pri.tenant_id = ? AND pr.tenant_id = ? " +
                "GROUP BY i.name, iv.variant_name " +
                "ORDER BY total_net DESC, item_name ASC, variant_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("variant_name", JdbcUtil.safeGetString(rs, "variant_name"));
                    row.put("return_count", JdbcUtil.safeGetInt(rs, "return_count"));
                    row.put("total_qty", JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
                    row.put("avg_rate", JdbcUtil.safeGetBigDecimal(rs, "avg_rate"));
                    row.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating item wise purchase return report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getFreeQuantitySummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT fq.report_date, fq.invoice_no, fq.vendor_name, fq.item_name, fq.batch_no, " +
                "SUM(fq.purchased_qty) AS purchased_qty, " +
                "SUM(fq.free_qty) AS free_qty " +
                "FROM (" +
                "   SELECT p.invoice_date AS report_date, p.invoice_no, COALESCE(v.name, 'Unknown') AS vendor_name, " +
                "          COALESCE(NULLIF(TRIM(pi.item_name), ''), NULLIF(TRIM(i.name), ''), 'Unknown Item') AS item_name, " +
                "          COALESCE(pi.batch_no, '-') AS batch_no, " +
                "          COALESCE(pi.quantity, 0) + COALESCE(pi.loose_quantity, 0) AS purchased_qty, " +
                "          COALESCE(pi.free_quantity, 0) AS free_qty " +
                "   FROM purchase_item pi " +
                "   JOIN purchase_invoice p ON pi.purchase_id = p.id AND p.tenant_id = pi.tenant_id " +
                "   LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "   LEFT JOIN item i ON pi.item_id = i.id AND i.tenant_id = pi.tenant_id " +
                "   WHERE p.invoice_date BETWEEN ? AND ? " +
                "   AND pi.tenant_id = ? AND p.tenant_id = ? " +
                "   AND COALESCE(pi.free_quantity, 0) > 0 " +
                ") fq " +
                "GROUP BY fq.report_date, fq.invoice_no, fq.vendor_name, fq.item_name, fq.batch_no " +
                "ORDER BY fq.report_date DESC, fq.invoice_no DESC, fq.item_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setObject(1, startDate);
            ps.setObject(2, endDate);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("purchased_qty", JdbcUtil.safeGetBigDecimal(rs, "purchased_qty"));
                    row.put("free_qty", JdbcUtil.safeGetBigDecimal(rs, "free_qty"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating free quantity report", e);
        }
        return rows;
    }

    private static final String WHOLE_CONTAINER_SQL =
            "(((COALESCE(i.net_content, '') ~* '(?i)(?:\\d|\\m)(ml|l|litre|liter|mg|mcg|g|gm|kg|mg/ml|ml/dose|%)\\M' " +
            "   OR (COALESCE(i.net_content, '') || ' ' || COALESCE(i.name, '')) ~* '(?i)\\m(syrup|syp|solution|soln|suspension|susp|drops?|bottle|btl|vial|amp(?:oule)?|inj(?:ection)?|tube|cream|ointment|gel|lotion|spray|puff|respule|nebule|soap|shampoo|wash|oil|powder|jar)\\M') " +
            "  AND (COALESCE(i.net_content, '') || ' ' || COALESCE(i.name, '')) !~* '(?i)\\m(tab|cap|pill|pc|tablet|capsule|strip)\\M|[0-9]+(?:\\.[0-9]+)?\\s*''s') " +
            " OR COALESCE(i.net_content, '') ~* '(?i)(?:\\d|\\m)(mtr|meter|metre|cm|yd|yard|roll|thaan|pair|set|suit)\\M')";

    public static final String EFFECTIVE_PACK_SIZE_SQL =
            "(CASE " +
            "  WHEN i.pack_size IS NOT NULL AND i.pack_size >= 100 THEN i.pack_size " +
            "  WHEN i.ratio IS NOT NULL AND i.ratio >= 100 THEN i.ratio " +
            "  WHEN " + WHOLE_CONTAINER_SQL + " THEN 1.0 " +
            "  WHEN i.pack_size IS NOT NULL AND i.pack_size > 1 THEN i.pack_size " +
            "  WHEN i.ratio IS NOT NULL AND i.ratio > 1 THEN i.ratio " +
            "  WHEN i.net_content ~* '(?i)[0-9]+\\s*[xX*]\\s*([0-9]+(?:\\.[0-9]+)?)' " +
            "    THEN NULLIF((substring(i.net_content from '(?i)[0-9]+\\s*[xX*]\\s*([0-9]+(?:\\.[0-9]+)?)'))::numeric, 0) " +
            "  WHEN i.net_content ~* '(?i)(?:strip of\\s+)?([0-9]+(?:\\.[0-9]+)?)\\s*(?:tab|cap|pill|pc|tablet|capsule|strip|''s)' " +
            "    THEN NULLIF((substring(i.net_content from '(?i)(?:strip of\\s+)?([0-9]+(?:\\.[0-9]+)?)\\s*(?:tab|cap|pill|pc|tablet|capsule|strip|''s)'))::numeric, 0) " +
            "  WHEN i.net_content ~* '^[0-9]+(?:\\.[0-9]+)?' AND i.net_content ~* '(?i)(tab|cap|pill|strip|pc)' " +
            "    THEN NULLIF((substring(i.net_content from '^[0-9]+(?:\\.[0-9]+)?'))::numeric, 0) " +
            "  ELSE 1.0 " +
            "END)";

    public List<Map<String, Object>> getGroupwiseStockValue() {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT COALESCE(NULLIF(TRIM(g.name), ''), NULLIF(TRIM(c.name), ''), " +
                "NULLIF(TRIM(b.name), ''), 'Ungrouped') AS group_name, " +
                "COUNT(DISTINCT i.id) AS item_count, " +
                "SUM(COALESCE(ib.quantity, 0)) AS stock_qty, " +
                "SUM((COALESCE(ib.quantity, 0)::numeric / " + EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(ib.purchase_rate, 0)) AS cost_value, " +
                "SUM((COALESCE(ib.quantity, 0)::numeric / " + EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(NULLIF(ib.mrp, 0), NULLIF(i.mrp, 0), NULLIF(i.selling_rate, 0), 0)) AS mrp_value " +
                "FROM item i " +
                "JOIN item_batch ib ON i.id = ib.item_id AND i.tenant_id = ib.tenant_id " +
                "LEFT JOIN item_group g ON i.item_group_id = g.id AND g.tenant_id = i.tenant_id " +
                "LEFT JOIN category c ON i.category_id = c.id AND c.tenant_id = i.tenant_id " +
                "LEFT JOIN brand b ON i.brand_id = b.id AND b.tenant_id = i.tenant_id " +
                "WHERE i.tenant_id = ? AND COALESCE(ib.quantity, 0) > 0 " +
                "GROUP BY COALESCE(NULLIF(TRIM(g.name), ''), NULLIF(TRIM(c.name), ''), " +
                "NULLIF(TRIM(b.name), ''), 'Ungrouped') " +
                "ORDER BY cost_value DESC, group_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("group_name", JdbcUtil.safeGetString(rs, "group_name"));
                    row.put("item_count", JdbcUtil.safeGetInt(rs, "item_count"));
                    row.put("stock_qty", JdbcUtil.safeGetBigDecimal(rs, "stock_qty"));
                    row.put("cost_value", JdbcUtil.safeGetBigDecimal(rs, "cost_value"));
                    row.put("mrp_value", JdbcUtil.safeGetBigDecimal(rs, "mrp_value"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating groupwise stock value report", e);
        }
        return rows;
    }

    /**
     * Item-level stock valuation: batch quantities × batch rates (Tally/Marg-style).
     * Items with stock on the master only (no positive batch rows) use item master purchase/MRP rates.
     *
     * IMPORTANT: Throughout this application, item_batch.quantity stores BASE UNITS (tablets, capsules).
     * Rates (purchase_rate, mrp) are PER PACK (strip/box). The effective pack size is derived from
     * item.pack_size → item.ratio → net_content parsing → 1.
     *
     * The report shows:
     *   STOCK  = quantity in PACKS/STRIPS  (not raw tablets)
     *   RATE   = per-pack purchase rate    (what was paid per strip)
     *   COST   = STOCK × RATE = total purchase cost
     *   MRP    = STOCK × MRP  = total MRP value
     */
    static String buildStockValuationSql() {
        final String PS_EXPR = EFFECTIVE_PACK_SIZE_SQL;
        return "WITH batch_lines AS (" +
                "  SELECT i.id AS item_id, i.name AS item_name, " + PS_EXPR + " AS pack_size_eff, " +
                "         SUM(ib.quantity)::bigint AS stock_qty_raw, " +
                "         SUM(ib.quantity::numeric / " + PS_EXPR + ") AS stock_packs, " +
                "         SUM((ib.quantity::numeric / " + PS_EXPR + ") * COALESCE(ib.purchase_rate, 0)) AS cost_value, " +
                "         SUM((ib.quantity::numeric / " + PS_EXPR + ") * COALESCE(NULLIF(ib.mrp, 0), NULLIF(i.mrp, 0), NULLIF(i.selling_rate, 0), 0)) AS mrp_value, " +
                "         CASE WHEN SUM(ib.quantity::numeric / " + PS_EXPR + ") > 0 " +
                "              THEN SUM((ib.quantity::numeric / " + PS_EXPR + ") * COALESCE(ib.purchase_rate, 0)) / SUM(ib.quantity::numeric / " + PS_EXPR + ")" +
                "              ELSE 0 END AS avg_purchase_rate " +
                "  FROM item i " +
                "  JOIN item_batch ib ON i.id = ib.item_id AND i.tenant_id = ib.tenant_id " +
                "  WHERE i.tenant_id = ? AND COALESCE(ib.quantity, 0) > 0 " +
                "  GROUP BY i.id, i.name, i.pack_size, i.ratio, i.net_content " +
                "), variant_lines AS (" +
                "  SELECT i.id AS item_id, i.name AS item_name, " + PS_EXPR + " AS pack_size_eff, " +
                "         SUM(iv.current_stock)::bigint AS stock_qty_raw, " +
                "         SUM(iv.current_stock::numeric / " + PS_EXPR + ") AS stock_packs, " +
                "         SUM((iv.current_stock::numeric / " + PS_EXPR + ") * COALESCE(NULLIF(iv.purchase_rate, 0), i.purchase_rate, 0)) AS cost_value, " +
                "         SUM((iv.current_stock::numeric / " + PS_EXPR + ") * COALESCE(NULLIF(iv.mrp, 0), NULLIF(iv.selling_rate, 0), NULLIF(i.mrp, 0), NULLIF(i.selling_rate, 0), 0)) AS mrp_value, " +
                "         CASE WHEN SUM(iv.current_stock::numeric / " + PS_EXPR + ") > 0 " +
                "              THEN SUM((iv.current_stock::numeric / " + PS_EXPR + ") * COALESCE(NULLIF(iv.purchase_rate, 0), i.purchase_rate, 0)) / SUM(iv.current_stock::numeric / " + PS_EXPR + ")" +
                "              ELSE 0 END AS avg_purchase_rate " +
                "  FROM item i " +
                "  JOIN item_variant iv ON i.id = iv.item_id AND i.tenant_id = iv.tenant_id " +
                "  WHERE i.tenant_id = ? AND COALESCE(iv.is_active, true) = true AND COALESCE(iv.current_stock, 0) > 0 " +
                "    AND NOT EXISTS (" +
                "      SELECT 1 FROM item_batch ib2 WHERE ib2.item_id = i.id AND ib2.tenant_id = i.tenant_id AND COALESCE(ib2.quantity, 0) > 0" +
                "    ) " +
                "  GROUP BY i.id, i.name, i.pack_size, i.ratio, i.net_content " +
                "), master_only AS (" +
                "  SELECT i.id AS item_id, i.name AS item_name, " + PS_EXPR + " AS pack_size_eff, " +
                "         i.current_stock::bigint AS stock_qty_raw, " +
                "         COALESCE(i.current_stock, 0)::numeric / " + PS_EXPR + " AS stock_packs, " +
                "         (COALESCE(i.current_stock, 0)::numeric / " + PS_EXPR + ") * COALESCE(i.purchase_rate, 0) AS cost_value, " +
                "         (COALESCE(i.current_stock, 0)::numeric / " + PS_EXPR + ") * COALESCE(NULLIF(i.mrp, 0), NULLIF(i.selling_rate, 0), 0) AS mrp_value, " +
                "         COALESCE(i.purchase_rate, 0) AS avg_purchase_rate " +
                "  FROM item i " +
                "  WHERE i.tenant_id = ? AND COALESCE(i.current_stock, 0) > 0 " +
                "    AND NOT EXISTS (" +
                "      SELECT 1 FROM item_batch ib2 WHERE ib2.item_id = i.id AND ib2.tenant_id = i.tenant_id AND COALESCE(ib2.quantity, 0) > 0" +
                "    ) " +
                "    AND NOT EXISTS (" +
                "      SELECT 1 FROM item_variant iv2 WHERE iv2.item_id = i.id AND iv2.tenant_id = i.tenant_id AND COALESCE(iv2.is_active, true) = true AND COALESCE(iv2.current_stock, 0) > 0" +
                "    )" +
                ") " +
                "SELECT item_id, item_name, stock_qty_raw, stock_packs, avg_purchase_rate, cost_value, mrp_value FROM batch_lines WHERE stock_qty_raw > 0 " +
                "UNION ALL " +
                "SELECT item_id, item_name, stock_qty_raw, stock_packs, avg_purchase_rate, cost_value, mrp_value FROM variant_lines WHERE stock_qty_raw > 0 " +
                "UNION ALL " +
                "SELECT item_id, item_name, stock_qty_raw, stock_packs, avg_purchase_rate, cost_value, mrp_value FROM master_only WHERE stock_qty_raw > 0 " +
                "ORDER BY item_name";
    }

    public List<Map<String, Object>> getItemWiseStockValuationReport() {
        List<Map<String, Object>> rows = new ArrayList<>();
        String valuationMethod = companySettingsDAO.getSettings().getValuationMethod();
        String sql = buildStockValuationSql();

        benchmarkQuery("Stock Valuation (" + valuationMethod + ")", sql, ps -> {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
        });

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_id", JdbcUtil.safeGetInt(rs, "item_id"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    // stock_qty = NET quantity (tablets/units), stock_packs = PACK-equivalent quantity (strips/boxes)
                    BigDecimal stockQtyRaw = JdbcUtil.safeGetBigDecimal(rs, "stock_qty_raw");
                    BigDecimal stockPacks = JdbcUtil.safeGetBigDecimal(rs, "stock_packs");
                    row.put("stock_qty", stockQtyRaw);
                    row.put("stock_packs", stockPacks);
                    row.put("stock_qty_raw", stockQtyRaw);
                    row.put("cost_value", JdbcUtil.safeGetBigDecimal(rs, "cost_value"));
                    row.put("mrp_value", JdbcUtil.safeGetBigDecimal(rs, "mrp_value"));
                    row.put("avg_purchase_rate", JdbcUtil.safeGetBigDecimal(rs, "avg_purchase_rate"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating item-wise stock valuation report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getVendorwiseStock() {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT COALESCE(v.name, 'Unassigned Legacy Stock') AS vendor_name, " +
                "COALESCE(i.name, 'Unknown Item') AS item_name, " +
                "i.net_content, " +
                "COALESCE(ib.batch_no, '-') AS batch_no, " +
                "ib.expiry_date AS expiry_date, " +
                "COALESCE(ib.quantity, 0)::bigint AS stock_qty, " +
                "COALESCE(ib.purchase_rate, 0) AS purchase_rate, " +
                "COALESCE(NULLIF(ib.mrp, 0), NULLIF(i.mrp, 0), NULLIF(i.selling_rate, 0), 0) AS mrp, " +
                "((COALESCE(ib.quantity, 0)::numeric / " + EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(ib.purchase_rate, 0)) AS cost_value, " +
                "((COALESCE(ib.quantity, 0)::numeric / " + EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(NULLIF(ib.mrp, 0), NULLIF(i.mrp, 0), NULLIF(i.selling_rate, 0), 0)) AS mrp_value " +
                "FROM item_batch ib " +
                "JOIN item i ON ib.item_id = i.id AND i.tenant_id = ib.tenant_id " +
                "LEFT JOIN vendor v ON ib.vendor_id = v.id AND v.tenant_id = v.tenant_id " +
                "WHERE ib.tenant_id = ? AND COALESCE(ib.quantity, 0) > 0 " +
                "ORDER BY vendor_name ASC, item_name ASC, ib.expiry_date ASC, batch_no ASC, ib.id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("net_content", JdbcUtil.safeGetString(rs, "net_content"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("expiry_date", JdbcUtil.safeGetLocalDate(rs, "expiry_date"));
                    row.put("stock_qty", JdbcUtil.safeGetBigDecimal(rs, "stock_qty"));
                    row.put("purchase_rate", JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"));
                    row.put("mrp", JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    row.put("cost_value", JdbcUtil.safeGetBigDecimal(rs, "cost_value"));
                    row.put("mrp_value", JdbcUtil.safeGetBigDecimal(rs, "mrp_value"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating vendorwise stock report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getVariantStockReport() {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT i.name AS item_name, " +
                "COALESCE(iv.size, '-') AS size, " +
                "COALESCE(iv.color, '-') AS color, " +
                "COALESCE(iv.sku, '-') AS sku, " +
                "COALESCE(iv.current_stock, 0) AS stock_qty " +
                "FROM item_variant iv " +
                "JOIN item i ON iv.item_id = i.id AND i.tenant_id = iv.tenant_id " +
                "WHERE iv.tenant_id = ? AND COALESCE(iv.current_stock, 0) > 0 " +
                "ORDER BY i.name ASC, iv.size ASC, iv.color ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("size", JdbcUtil.safeGetString(rs, "size"));
                    row.put("color", JdbcUtil.safeGetString(rs, "color"));
                    row.put("sku", JdbcUtil.safeGetString(rs, "sku"));
                    row.put("stock_qty", JdbcUtil.safeGetBigDecimal(rs, "stock_qty"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating variant stock report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getVendorWiseExpiryIssue(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT DATE(er.return_date) AS report_date, COALESCE(v.name, 'Unknown') AS vendor_name, " +
                "COALESCE(i.name, 'Unknown Item') AS item_name, COALESCE(ib.batch_no, '-') AS batch_no, " +
                "COALESCE(er.quantity, 0) AS quantity, COALESCE(er.mrp, 0) AS mrp, " +
                "COALESCE(er.total_value, 0) AS total_value, COALESCE(er.credit_note_no, '-') AS credit_note_no " +
                "FROM expiry_return er " +
                "LEFT JOIN vendor v ON er.vendor_id = v.id AND v.tenant_id = er.tenant_id " +
                "LEFT JOIN item i ON er.item_id = i.id AND i.tenant_id = er.tenant_id " +
                "LEFT JOIN item_batch ib ON er.batch_id = ib.id AND ib.tenant_id = er.tenant_id " +
                "WHERE er.return_date BETWEEN ? AND ? " +
                "AND er.tenant_id = ? " +
                "ORDER BY report_date DESC, vendor_name ASC, item_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("quantity", JdbcUtil.safeGetBigDecimal(rs, "quantity"));
                    row.put("mrp", JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    row.put("total_value", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                    row.put("credit_note_no", JdbcUtil.safeGetString(rs, "credit_note_no"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating vendor wise expiry issue report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getPurchaseOrderAdjustments(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT COALESCE(s.order_ref, 'Direct') AS order_ref, " +
                "COALESCE(DATE(s.ordered_at), DATE(s.created_at)) AS report_date, " +
                "COALESCE(i.name, 'Unknown Item') AS item_name, " +
                "COALESCE(v.name, 'No Vendor') AS vendor_name, " +
                "COALESCE(s.requested_qty, 0) AS requested_qty, " +
                "COALESCE(s.fulfilled_qty, 0) AS fulfilled_qty, " +
                "GREATEST(COALESCE(s.requested_qty, 0) - COALESCE(s.fulfilled_qty, 0), 0) AS pending_qty, " +
                "COALESCE(s.status, 'Pending') AS status, " +
                "COALESCE(pi.invoice_no, '-') AS purchase_invoice_no " +
                "FROM shortage s " +
                "LEFT JOIN item i ON s.item_id = i.id AND i.tenant_id = s.tenant_id " +
                "LEFT JOIN vendor v ON s.vendor_id = v.id AND v.tenant_id = s.tenant_id " +
                "LEFT JOIN purchase_invoice pi ON s.fulfilled_purchase_invoice_id = pi.id AND pi.tenant_id = s.tenant_id " +
                "WHERE COALESCE(s.ordered_at, s.created_at) BETWEEN ? AND ? " +
                "AND s.tenant_id = ? " +
                "ORDER BY report_date DESC, order_ref DESC, item_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("order_ref", JdbcUtil.safeGetString(rs, "order_ref"));
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("requested_qty", JdbcUtil.safeGetBigDecimal(rs, "requested_qty"));
                    row.put("fulfilled_qty", JdbcUtil.safeGetBigDecimal(rs, "fulfilled_qty"));
                    row.put("pending_qty", JdbcUtil.safeGetBigDecimal(rs, "pending_qty"));
                    row.put("status", JdbcUtil.safeGetString(rs, "status"));
                    row.put("purchase_invoice_no", JdbcUtil.safeGetString(rs, "purchase_invoice_no"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating purchase order adjustment report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getAdvanceOrderFulfillmentReport(LocalDate startDate, LocalDate endDate) {
        String cacheKey = "tenant_" + TenantContext.getCurrentTenantId() + "_ao_fulfillment_" + startDate + "_" + endDate;
        List<Map<String, Object>> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) return cached;

        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT ao.order_no, " +
                "COALESCE(aor.received_at::date, DATE(ao.created_at)) AS report_date, " +
                "COALESCE(NULLIF(TRIM(ao.customer_name), ''), 'Walk-in') AS customer_name, " +
                "COALESCE(NULLIF(TRIM(aoi.item_name), ''), i.name, 'Unknown Item') AS item_name, " +
                "COALESCE(v.name, 'No Vendor') AS vendor_name, " +
                "COALESCE(aoi.quantity, 0) AS ordered_qty, " +
                "COALESCE(aoi.reserved_quantity, 0) AS reserved_qty, " +
                "COALESCE(aor.quantity_received, 0) AS received_qty, " +
                "COALESCE(aor.batch_no, '-') AS batch_no, " +
                "aor.expiry_date, " +
                "COALESCE(pi.invoice_no, '-') AS purchase_invoice_no, " +
                "COALESCE(si.invoice_no, '-') AS sale_invoice_no, " +
                "COALESCE(aoi.item_status, 'PENDING') AS item_status, " +
                "COALESCE(ao.status, 'PENDING') AS order_status, " +
                "COALESCE(ao.advance_amount_paid, 0) AS advance_amount_paid, " +
                "COALESCE(ao.estimated_total_amount, 0) AS estimated_total_amount, " +
                "ao.payment_mode " +
                "FROM advance_order_item aoi " +
                "JOIN advance_order ao ON aoi.advance_order_id = ao.id AND ao.tenant_id = aoi.tenant_id " +
                "LEFT JOIN item i ON aoi.item_id = i.id AND i.tenant_id = aoi.tenant_id " +
                "LEFT JOIN shortage s ON aoi.shortage_id = s.id AND s.tenant_id = aoi.tenant_id " +
                "LEFT JOIN advance_order_item_receipt aor ON aor.advance_order_item_id = aoi.id AND aor.tenant_id = aoi.tenant_id " +
                "LEFT JOIN vendor v ON COALESCE(aor.vendor_id, s.vendor_id) = v.id AND v.tenant_id = aoi.tenant_id " +
                "LEFT JOIN purchase_invoice pi ON aor.purchase_invoice_id = pi.id AND pi.tenant_id = aoi.tenant_id " +
                "LEFT JOIN sales_invoice si ON ao.converted_sale_id = si.id AND si.tenant_id = ao.tenant_id " +
                "WHERE ((aor.received_at IS NOT NULL AND aor.received_at >= ? AND aor.received_at < ?) OR (aor.received_at IS NULL AND ao.created_at >= ? AND ao.created_at < ?)) " +
                "AND aoi.tenant_id = ? AND ao.tenant_id = ? " +
                "ORDER BY report_date DESC, ao.order_no DESC, item_name ASC, batch_no ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            Timestamp startTs = Timestamp.valueOf(startDate.atStartOfDay());
            Timestamp endTs = Timestamp.valueOf(endDate.plusDays(1).atStartOfDay());
            ps.setTimestamp(1, startTs);
            ps.setTimestamp(2, endTs);
            ps.setTimestamp(3, startTs);
            ps.setTimestamp(4, endTs);
            ps.setInt(5, tenantId);
            ps.setInt(6, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("order_no", JdbcUtil.safeGetString(rs, "order_no"));
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("customer_name", JdbcUtil.safeGetString(rs, "customer_name"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("ordered_qty", JdbcUtil.safeGetBigDecimal(rs, "ordered_qty"));
                    row.put("reserved_qty", JdbcUtil.safeGetBigDecimal(rs, "reserved_qty"));
                    row.put("received_qty", JdbcUtil.safeGetBigDecimal(rs, "received_qty"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    java.sql.Date expiryDate = rs.getDate("expiry_date");
                    row.put("expiry_date", expiryDate != null ? expiryDate.toLocalDate() : null);
                    row.put("purchase_invoice_no", JdbcUtil.safeGetString(rs, "purchase_invoice_no"));
                    row.put("sale_invoice_no", JdbcUtil.safeGetString(rs, "sale_invoice_no"));
                    row.put("item_status", JdbcUtil.safeGetString(rs, "item_status"));
                    row.put("order_status", JdbcUtil.safeGetString(rs, "order_status"));
                    row.put("advance_amount_paid", JdbcUtil.safeGetBigDecimal(rs, "advance_amount_paid"));
                    row.put("estimated_total", JdbcUtil.safeGetBigDecimal(rs, "estimated_total_amount"));
                    row.put("payment_mode", JdbcUtil.safeGetString(rs, "payment_mode"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating advance order fulfillment report", e);
        }
        
        if (!rows.isEmpty()) {
            QueryResultCache.getInstance().put(cacheKey, rows, 300); // 5 mins
        }
        return rows;
    }

    public List<Map<String, Object>> getScheduleHRegister(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT DATE(sinv.invoice_date) AS report_date, sinv.invoice_no, i.name AS item_name, " +
                "COALESCE(si.batch_no, '-') AS batch_no, COALESCE(c.name, 'Walk-in') AS customer_name, " +
                "COALESCE(sinv.doctor_name, '-') AS doctor_name, " +
                "SUM((COALESCE(si.quantity, 0) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0)) AS quantity " +
                "FROM sales_item si " +
                "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                "JOIN drug_schedule ds ON i.drug_schedule_id = ds.id AND ds.tenant_id = i.tenant_id " +
                "LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "AND si.tenant_id = ? AND sinv.tenant_id = ? " +
                "AND ds.name = 'H' " +
                "AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "GROUP BY DATE(sinv.invoice_date), sinv.invoice_no, i.name, si.batch_no, c.name, sinv.doctor_name " +
                "ORDER BY report_date DESC, sinv.invoice_no DESC, i.name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("customer_name", JdbcUtil.safeGetString(rs, "customer_name"));
                    row.put("doctor_name", JdbcUtil.safeGetString(rs, "doctor_name"));
                    row.put("quantity", JdbcUtil.safeGetBigDecimal(rs, "quantity"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating Schedule H register", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getTaxIntegrityReport(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT issue_type, reference_no, issue_date, detail, expected_value, actual_value FROM (" +
                "SELECT 'Invoice Net Mismatch' AS issue_type, sinv.invoice_no AS reference_no, DATE(sinv.invoice_date) AS issue_date, " +
                "  'Header net differs from summed line net' AS detail, " +
                "  SUM(COALESCE(si.net_amount, 0)) AS expected_value, COALESCE(sinv.net_amount, 0) AS actual_value " +
                "FROM sales_invoice sinv " +
                "JOIN sales_item si ON si.sales_id = sinv.id AND si.tenant_id = sinv.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "  AND sinv.tenant_id = ? " +
                "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "GROUP BY sinv.id, sinv.invoice_no, DATE(sinv.invoice_date), sinv.net_amount " +
                "HAVING ABS(SUM(COALESCE(si.net_amount, 0)) - COALESCE(sinv.net_amount, 0)) > 1 " +
                "UNION ALL " +
                "SELECT 'Invoice Tax Mismatch' AS issue_type, sinv.invoice_no AS reference_no, DATE(sinv.invoice_date) AS issue_date, " +
                "  'Header tax differs from summed line tax' AS detail, " +
                "  SUM(COALESCE(si.tax_amount, 0)) AS expected_value, COALESCE(sinv.tax_amount, 0) AS actual_value " +
                "FROM sales_invoice sinv " +
                "JOIN sales_item si ON si.sales_id = sinv.id AND si.tenant_id = sinv.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "  AND sinv.tenant_id = ? " +
                "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "GROUP BY sinv.id, sinv.invoice_no, DATE(sinv.invoice_date), sinv.tax_amount " +
                "HAVING ABS(SUM(COALESCE(si.tax_amount, 0)) - COALESCE(sinv.tax_amount, 0)) > 1 " +
                "UNION ALL " +
                "SELECT 'Missing HSN' AS issue_type, sinv.invoice_no AS reference_no, DATE(sinv.invoice_date) AS issue_date, " +
                "  COALESCE(i.name, 'Unknown Item') AS detail, " +
                "  NULL::numeric AS expected_value, NULL::numeric AS actual_value " +
                "FROM sales_item si " +
                "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "LEFT JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "  AND si.tenant_id = ? " +
                "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "  AND COALESCE(NULLIF(TRIM(si.hsn_code), ''), NULLIF(TRIM(i.hsn_code), '')) IS NULL " +
                "UNION ALL " +
                "SELECT 'Line Tax Mismatch' AS issue_type, sinv.invoice_no AS reference_no, DATE(sinv.invoice_date) AS issue_date, " +
                "  COALESCE(i.name, 'Unknown Item') || ' @ line tax mismatch' AS detail, " +
                "  ROUND((COALESCE(si.taxable_value, 0) * COALESCE(si.tax_percent, 0)) / 100.0, 2) AS expected_value, " +
                "  COALESCE(si.tax_amount, 0) AS actual_value " +
                "FROM sales_item si " +
                "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "LEFT JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "  AND si.tenant_id = ? " +
                "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "  AND ABS(ROUND((COALESCE(si.taxable_value, 0) * COALESCE(si.tax_percent, 0)) / 100.0, 2) - COALESCE(si.tax_amount, 0)) > 0.50 " +
                ") integrity_issues " +
                "ORDER BY issue_date DESC, reference_no DESC, issue_type ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            int idx = 1;
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("issue_type", JdbcUtil.safeGetString(rs, "issue_type"));
                    row.put("reference_no", JdbcUtil.safeGetString(rs, "reference_no"));
                    row.put("issue_date", JdbcUtil.safeGetLocalDate(rs, "issue_date"));
                    row.put("detail", JdbcUtil.safeGetString(rs, "detail"));
                    row.put("expected_value", JdbcUtil.safeGetBigDecimal(rs, "expected_value"));
                    row.put("actual_value", JdbcUtil.safeGetBigDecimal(rs, "actual_value"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating tax integrity report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getPurchaseReconciliationReport(LocalDate startDate, LocalDate endDate) {
        String cacheKey = "tenant_" + TenantContext.getCurrentTenantId() + "_purchase_recon_" + startDate + "_" + endDate;
        List<Map<String, Object>> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) return cached;

        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "WITH line_summary AS (" +
                "  SELECT p.id AS purchase_id, " +
                "    COALESCE(SUM(COALESCE(pi.net_amount, 0) - COALESCE(pi.tax_amount, 0)), 0) AS taxable_value, " +
                "    COALESCE(SUM(COALESCE(pi.tax_amount, 0)), 0) AS line_tax_amount, " +
                "    COALESCE(SUM(COALESCE(pi.net_amount, 0)), 0) AS line_total_amount, " +
                "    COUNT(*) FILTER (" +
                "      WHERE ABS(ROUND((((COALESCE(pi.net_amount, 0) - COALESCE(pi.tax_amount, 0)) * COALESCE(pi.tax_percent, 0)) / 100.0)::numeric, 2) - COALESCE(pi.tax_amount, 0)) > 0.50" +
                "    ) AS line_tax_issue_count " +
                "  FROM purchase_invoice p " +
                "  JOIN purchase_item pi ON pi.purchase_id = p.id AND pi.tenant_id = p.tenant_id " +
                "  WHERE p.invoice_date BETWEEN ? AND ? " +
                "    AND p.tenant_id = ? AND pi.tenant_id = ? " +
                "  GROUP BY p.id" +
                "), duplicate_docs AS (" +
                "  SELECT COALESCE(NULLIF(UPPER(TRIM(v.gst_no)), ''), 'NO_GSTIN') AS vendor_gstin_key, " +
                "    COALESCE(NULLIF(REGEXP_REPLACE(REGEXP_REPLACE(UPPER(TRIM(COALESCE(p.vendor_invoice_no, p.invoice_no))), '[^A-Z0-9]', '', 'g'), '^0+', ''), ''), 'NO_VENDOR_INV') AS supplier_invoice_key, " +
                "    COUNT(*) AS duplicate_count " +
                "  FROM purchase_invoice p " +
                "  LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "  WHERE p.invoice_date BETWEEN ? AND ? " +
                "    AND p.tenant_id = ? " +
                "  GROUP BY COALESCE(NULLIF(UPPER(TRIM(v.gst_no)), ''), 'NO_GSTIN'), " +
                "    COALESCE(NULLIF(REGEXP_REPLACE(REGEXP_REPLACE(UPPER(TRIM(COALESCE(p.vendor_invoice_no, p.invoice_no))), '[^A-Z0-9]', '', 'g'), '^0+', ''), ''), 'NO_VENDOR_INV') " +
                "  HAVING COUNT(*) > 1" +
                "), portal_docs AS (" +
                "  SELECT pd.id, pd.tax_period, COALESCE(NULLIF(pd.portal_section, ''), 'GSTR2B') AS portal_section, " +
                "    COALESCE(NULLIF(pd.supplier_name, ''), 'Portal Supplier') AS supplier_name, " +
                "    COALESCE(NULLIF(pd.supplier_gstin, ''), '') AS supplier_gstin, " +
                "    COALESCE(NULLIF(pd.document_number, ''), '') AS document_number, pd.document_date, " +
                "    COALESCE(NULLIF(pd.pos_state_code, ''), '') AS pos_state_code, COALESCE(pd.is_reverse_charge, FALSE) AS reverse_charge, " +
                "    COALESCE(pd.taxable_value, 0) AS taxable_value, COALESCE(pd.total_tax, 0) AS total_tax, COALESCE(pd.total_value, 0) AS total_value, " +
                "    COALESCE(NULLIF(UPPER(TRIM(pd.supplier_gstin)), ''), 'NO_GSTIN') AS supplier_gstin_key, " +
                "    COALESCE(NULLIF(REGEXP_REPLACE(REGEXP_REPLACE(UPPER(TRIM(pd.document_number)), '[^A-Z0-9]', '', 'g'), '^0+', ''), ''), 'NO_SUPPLIER_INV') AS supplier_invoice_key " +
                "  FROM gst_portal_purchase_doc pd " +
                "  WHERE pd.tenant_id = ? " +
                "    AND pd.source_type = 'GSTR2B' " +
                "    AND pd.tax_period BETWEEN ? AND ?" +
                "), ims_override AS (" +
                "  SELECT DISTINCT ON (r.portal_purchase_doc_id) r.portal_purchase_doc_id, COALESCE(NULLIF(r.reason_code, ''), '') AS override_bucket " +
                "  FROM gst_reconciliation_result r " +
                "  WHERE r.tenant_id = ? AND r.tax_period BETWEEN ? AND ? AND r.recon_type = 'PURCHASE_IMS' AND r.portal_purchase_doc_id IS NOT NULL " +
                "  ORDER BY r.portal_purchase_doc_id, r.created_at DESC" +
                "), ims_docs AS (" +
                "  SELECT pd.id, pd.tax_period, COALESCE(NULLIF(pd.portal_section, ''), 'IMS') AS portal_section, " +
                "    COALESCE(NULLIF(pd.supplier_name, ''), 'Portal Supplier') AS supplier_name, " +
                "    COALESCE(NULLIF(pd.supplier_gstin, ''), '') AS supplier_gstin, " +
                "    COALESCE(NULLIF(pd.document_number, ''), '') AS document_number, pd.document_date, " +
                "    COALESCE(NULLIF(pd.pos_state_code, ''), '') AS pos_state_code, COALESCE(pd.is_reverse_charge, FALSE) AS reverse_charge, " +
                "    COALESCE(pd.taxable_value, 0) AS taxable_value, COALESCE(pd.total_tax, 0) AS total_tax, COALESCE(pd.total_value, 0) AS total_value, " +
                "    CASE " +
                "      WHEN UPPER(COALESCE(io.override_bucket, '')) LIKE 'IMS:%' THEN UPPER(TRIM(SUBSTRING(io.override_bucket FROM 5))) " +
                "      ELSE UPPER(COALESCE(NULLIF(pd.ims_action, ''), '')) END AS effective_ims_action, " +
                "    COALESCE(NULLIF(UPPER(TRIM(pd.supplier_gstin)), ''), 'NO_GSTIN') AS supplier_gstin_key, " +
                "    COALESCE(NULLIF(REGEXP_REPLACE(REGEXP_REPLACE(UPPER(TRIM(pd.document_number)), '[^A-Z0-9]', '', 'g'), '^0+', ''), ''), 'NO_SUPPLIER_INV') AS supplier_invoice_key " +
                "  FROM gst_portal_purchase_doc pd " +
                "  LEFT JOIN ims_override io ON io.portal_purchase_doc_id = pd.id " +
                "  WHERE pd.tenant_id = ? " +
                "    AND pd.source_type = 'IMS' " +
                "    AND pd.tax_period BETWEEN ? AND ?" +
                "), portal_available AS (" +
                "  SELECT EXISTS(SELECT 1 FROM portal_docs) AS has_portal_docs" +
                "), ims_available AS (" +
                "  SELECT EXISTS(SELECT 1 FROM ims_docs) AS has_ims_docs" +
                "), purchase_override AS (" +
                "  SELECT DISTINCT ON (r.purchase_invoice_id) r.id AS override_id, r.purchase_invoice_id, r.status AS override_status, " +
                "    COALESCE(NULLIF(r.reason_code, ''), '') AS override_bucket, COALESCE(NULLIF(r.action_required, ''), '') AS override_action_required " +
                "  FROM gst_reconciliation_result r " +
                "  WHERE r.tenant_id = ? AND r.tax_period BETWEEN ? AND ? AND r.recon_type = 'PURCHASE_2B' AND r.purchase_invoice_id IS NOT NULL " +
                "  ORDER BY r.purchase_invoice_id, r.created_at DESC" +
                "), portal_override AS (" +
                "  SELECT DISTINCT ON (r.portal_purchase_doc_id) r.id AS override_id, r.portal_purchase_doc_id, r.status AS override_status, " +
                "    COALESCE(NULLIF(r.reason_code, ''), '') AS override_bucket, COALESCE(NULLIF(r.action_required, ''), '') AS override_action_required " +
                "  FROM gst_reconciliation_result r " +
                "  WHERE r.tenant_id = ? AND r.tax_period BETWEEN ? AND ? AND r.recon_type = 'PURCHASE_2B' AND r.portal_purchase_doc_id IS NOT NULL " +
                "  ORDER BY r.portal_purchase_doc_id, r.created_at DESC" +
                "), override_action AS (" +
                "  SELECT DISTINCT ON (a.reconciliation_result_id) a.reconciliation_result_id, a.action_type, a.action_note " +
                "  FROM gst_reconciliation_action a " +
                "  WHERE a.tenant_id = ? " +
                "  ORDER BY a.reconciliation_result_id, a.created_at DESC" +
                "), books_reconciliation AS (" +
                "  SELECT p.id AS purchase_id, p.invoice_no AS books_invoice_no, COALESCE(p.vendor_invoice_no, p.invoice_no) AS supplier_invoice_no, " +
                "    DATE(p.invoice_date) AS invoice_date, COALESCE(v.name, 'Unknown Vendor') AS vendor_name, " +
                "    COALESCE(NULLIF(v.gst_no, ''), '') AS vendor_gstin, COALESCE(NULLIF(p.place_of_supply_state_code, ''), '') AS pos_state_code, " +
                "    COALESCE(NULLIF(p.filing_period, ''), TO_CHAR(p.invoice_date, 'YYYY-MM')) AS filing_period, COALESCE(p.is_reverse_charge, FALSE) AS reverse_charge, " +
                "    COALESCE(ls.taxable_value, 0) AS taxable_value, COALESCE(p.tax_amount, 0) AS header_tax_amount, COALESCE(p.net_amount, 0) AS header_total_amount, " +
                "    COALESCE(ls.line_tax_amount, 0) AS line_tax_amount, COALESCE(ls.line_total_amount, 0) AS line_total_amount, " +
                "    COALESCE(ls.line_tax_issue_count, 0) AS line_tax_issue_count, " +
                "    COALESCE(NULLIF(UPPER(TRIM(v.gst_no)), ''), 'NO_GSTIN') AS vendor_gstin_key, " +
                "    COALESCE(NULLIF(REGEXP_REPLACE(UPPER(TRIM(COALESCE(p.vendor_invoice_no, p.invoice_no))), '[^A-Z0-9]', '', 'g'), ''), 'NO_VENDOR_INV') AS supplier_invoice_key, " +
                "    (COALESCE(NULLIF(UPPER(TRIM(v.gst_no)), ''), 'NO_GSTIN') || '|' || COALESCE(NULLIF(REGEXP_REPLACE(UPPER(TRIM(COALESCE(p.vendor_invoice_no, p.invoice_no))), '[^A-Z0-9]', '', 'g'), ''), 'NO_VENDOR_INV') || '|' || COALESCE(NULLIF(p.filing_period, ''), TO_CHAR(p.invoice_date, 'YYYY-MM'))) AS match_key, " +
                "    CASE " +
                "      WHEN COALESCE(NULLIF(v.gst_no, ''), '') = '' THEN 'Missing Supplier GSTIN' " +
                "      WHEN COALESCE(NULLIF(TRIM(COALESCE(p.vendor_invoice_no, p.invoice_no)), ''), '') = '' THEN 'Missing Supplier Invoice' " +
                "      WHEN dd.duplicate_count IS NOT NULL THEN 'Possible Duplicate Booking' " +
                "      WHEN COALESCE(NULLIF(p.filing_period, ''), TO_CHAR(p.invoice_date, 'YYYY-MM')) <> TO_CHAR(p.invoice_date, 'YYYY-MM') THEN 'Filing Period Review' " +
                "      WHEN ABS(COALESCE(ls.line_total_amount, 0) - COALESCE(p.net_amount, 0)) > 1 THEN 'Header Net Mismatch' " +
                "      WHEN ABS(COALESCE(ls.line_tax_amount, 0) - COALESCE(p.tax_amount, 0)) > 1 THEN 'Header Tax Mismatch' " +
                "      WHEN COALESCE(ls.line_tax_issue_count, 0) > 0 THEN 'Line Tax Mismatch' " +
                "      WHEN COALESCE(NULLIF(p.place_of_supply_state_code, ''), '') = '' THEN 'Place of Supply Review' " +
                "      WHEN COALESCE(p.is_reverse_charge, FALSE) THEN 'Reverse Charge Review' " +
                "      ELSE 'Books Ready' " +
                "    END AS books_bucket, " +
                "    CASE " +
                "      WHEN COALESCE(NULLIF(v.gst_no, ''), '') = '' THEN 'Collect supplier GSTIN and update vendor master before matching with GSTR-2B.' " +
                "      WHEN COALESCE(NULLIF(TRIM(COALESCE(p.vendor_invoice_no, p.invoice_no)), ''), '') = '' THEN 'Update supplier invoice number exactly as vendor document for portal match.' " +
                "      WHEN dd.duplicate_count IS NOT NULL THEN 'Verify duplicate booking against vendor GSTIN and supplier invoice number.' " +
                "      WHEN COALESCE(NULLIF(p.filing_period, ''), TO_CHAR(p.invoice_date, 'YYYY-MM')) <> TO_CHAR(p.invoice_date, 'YYYY-MM') THEN 'Correct tax period so the invoice appears in the right monthly reconciliation bucket.' " +
                "      WHEN ABS(COALESCE(ls.line_total_amount, 0) - COALESCE(p.net_amount, 0)) > 1 THEN 'Reconcile purchase header total with item lines before accountant handoff.' " +
                "      WHEN ABS(COALESCE(ls.line_tax_amount, 0) - COALESCE(p.tax_amount, 0)) > 1 THEN 'Reconcile purchase header tax with item-wise tax before claiming ITC.' " +
                "      WHEN COALESCE(ls.line_tax_issue_count, 0) > 0 THEN 'Check item-wise tax calculation, tax percent, and landed cost assumptions.' " +
                "      WHEN COALESCE(NULLIF(p.place_of_supply_state_code, ''), '') = '' THEN 'Update place of supply for deterministic inward matching and ITC review.' " +
                "      WHEN COALESCE(p.is_reverse_charge, FALSE) THEN 'Review reverse charge separately because it is not a regular GSTR-2B ITC claim.' " +
                "      ELSE 'Books are ready for supplier-side and GSTR-2B reconciliation.' " +
                "    END AS books_action " +
                "  FROM purchase_invoice p " +
                "  LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "  LEFT JOIN line_summary ls ON ls.purchase_id = p.id " +
                "  LEFT JOIN duplicate_docs dd ON dd.vendor_gstin_key = COALESCE(NULLIF(UPPER(TRIM(v.gst_no)), ''), 'NO_GSTIN') " +
                "    AND dd.supplier_invoice_key = COALESCE(NULLIF(REGEXP_REPLACE(UPPER(TRIM(COALESCE(p.vendor_invoice_no, p.invoice_no))), '[^A-Z0-9]', '', 'g'), ''), 'NO_VENDOR_INV') " +
                "  WHERE p.invoice_date BETWEEN ? AND ? " +
                "    AND p.tenant_id = ?" +
                "), ranked_portal_matches AS (" +
                "  SELECT br.purchase_id, pd.id AS portal_doc_id, pd.taxable_value AS portal_taxable_value, pd.total_tax AS portal_tax_amount, pd.total_value AS portal_total_value, " +
                "    ROW_NUMBER() OVER (PARTITION BY br.purchase_id ORDER BY ABS(COALESCE(pd.total_tax, 0) - COALESCE(br.header_tax_amount, 0)), ABS(COALESCE(pd.taxable_value, 0) - COALESCE(br.taxable_value, 0)), pd.document_date DESC NULLS LAST, pd.id DESC) AS rn " +
                "  FROM books_reconciliation br " +
                "  JOIN portal_docs pd ON pd.tax_period = br.filing_period " +
                "    AND pd.supplier_gstin_key = br.vendor_gstin_key " +
                "    AND pd.supplier_invoice_key = br.supplier_invoice_key" +
                "), matched_portal AS (" +
                "  SELECT purchase_id, portal_doc_id, portal_taxable_value, portal_tax_amount, portal_total_value " +
                "  FROM ranked_portal_matches WHERE rn = 1" +
                "), ranked_ims_matches AS (" +
                "  SELECT br.purchase_id, id.effective_ims_action AS ims_action, " +
                "    ROW_NUMBER() OVER (PARTITION BY br.purchase_id ORDER BY id.document_date DESC NULLS LAST, id.id DESC) AS rn " +
                "  FROM books_reconciliation br " +
                "  JOIN ims_docs id ON id.tax_period = br.filing_period " +
                "    AND id.supplier_gstin_key = br.vendor_gstin_key " +
                "    AND id.supplier_invoice_key = br.supplier_invoice_key" +
                "), matched_ims AS (" +
                "  SELECT purchase_id, ims_action FROM ranked_ims_matches WHERE rn = 1" +
                "), books_result AS (" +
                "  SELECT br.purchase_id, mp.portal_doc_id, br.match_key, " +
                "    CASE " +
                "      WHEN br.books_bucket = 'Reverse Charge Review' THEN 'RCM' " +
                "      WHEN br.books_bucket <> 'Books Ready' THEN 'REVIEW' " +
                "      WHEN ia.has_ims_docs AND COALESCE(mi.ims_action, '') <> '' AND UPPER(mi.ims_action) <> 'ACCEPTED' THEN 'REVIEW' " +
                "      WHEN ia.has_ims_docs AND COALESCE(mi.ims_action, '') = '' THEN 'REVIEW' " +
                "      WHEN NOT pa.has_portal_docs THEN 'READY' " +
                "      WHEN mp.portal_doc_id IS NULL THEN 'REVIEW' " +
                "      WHEN ABS(COALESCE(mp.portal_taxable_value, 0) - COALESCE(br.taxable_value, 0)) > 1 THEN 'REVIEW' " +
                "      WHEN ABS(COALESCE(mp.portal_tax_amount, 0) - COALESCE(br.header_tax_amount, 0)) > 1 THEN 'REVIEW' " +
                "      WHEN ABS(COALESCE(mp.portal_total_value, 0) - COALESCE(br.header_total_amount, 0)) > 1 THEN 'REVIEW' " +
                "      ELSE 'READY' END AS status, " +
                "    CASE " +
                "      WHEN br.books_bucket <> 'Books Ready' THEN br.books_bucket " +
                "      WHEN ia.has_ims_docs AND COALESCE(mi.ims_action, '') = '' THEN 'IMS Action Review' " +
                "      WHEN ia.has_ims_docs AND UPPER(mi.ims_action) = 'PENDING' THEN 'Pending in IMS' " +
                "      WHEN ia.has_ims_docs AND UPPER(mi.ims_action) = 'REJECTED' THEN 'Rejected in IMS' " +
                "      WHEN ia.has_ims_docs AND UPPER(mi.ims_action) = 'NOT_ELIGIBLE' THEN 'Not Eligible in IMS' " +
                "      WHEN NOT pa.has_portal_docs THEN 'Books Ready' " +
                "      WHEN mp.portal_doc_id IS NULL THEN 'Missing on Portal' " +
                "      WHEN ABS(COALESCE(mp.portal_taxable_value, 0) - COALESCE(br.taxable_value, 0)) > 1 THEN 'Portal Taxable Mismatch' " +
                "      WHEN ABS(COALESCE(mp.portal_tax_amount, 0) - COALESCE(br.header_tax_amount, 0)) > 1 THEN 'Portal Tax Mismatch' " +
                "      WHEN ABS(COALESCE(mp.portal_total_value, 0) - COALESCE(br.header_total_amount, 0)) > 1 THEN 'Portal Total Mismatch' " +
                "      ELSE 'Matched' END AS recon_bucket, " +
                "    br.books_invoice_no, br.supplier_invoice_no, br.invoice_date, br.vendor_name, br.vendor_gstin, br.pos_state_code, br.filing_period, " +
                "    br.taxable_value, br.header_tax_amount, br.header_total_amount, br.line_tax_amount, br.line_total_amount, " +
                "    (COALESCE(br.header_tax_amount, 0) - COALESCE(mp.portal_tax_amount, 0)) AS tax_diff, " +
                "    CASE WHEN COALESCE(mp.portal_tax_amount, 0) = 0 THEN 0 ELSE ((COALESCE(br.header_tax_amount, 0) - COALESCE(mp.portal_tax_amount, 0)) / NULLIF(mp.portal_tax_amount, 0)) * 100 END AS tax_diff_percent, " +
                "    CASE " +
                "      WHEN br.books_bucket <> 'Books Ready' THEN br.books_action " +
                "      WHEN ia.has_ims_docs AND COALESCE(mi.ims_action, '') = '' THEN 'IMS is imported, but the action is missing for this invoice. Review and set recipient action on portal.' " +
                "      WHEN ia.has_ims_docs AND UPPER(mi.ims_action) = 'PENDING' THEN 'Invoice is pending in IMS. Complete recipient action before claiming ITC.' " +
                "      WHEN ia.has_ims_docs AND UPPER(mi.ims_action) = 'REJECTED' THEN 'Invoice is rejected in IMS. Do not claim ITC; verify vendor invoice and portal posting.' " +
                "      WHEN ia.has_ims_docs AND UPPER(mi.ims_action) = 'NOT_ELIGIBLE' THEN 'Invoice is marked not eligible in IMS. Review ITC eligibility and blocked categories.' " +
                "      WHEN NOT pa.has_portal_docs THEN 'Books are ready. Import GSTR-2B JSON to complete portal reconciliation.' " +
                "      WHEN mp.portal_doc_id IS NULL THEN 'This purchase invoice is in books but absent in the imported GSTR-2B. Follow up with the supplier or check filing period.' " +
                "      WHEN ABS(COALESCE(mp.portal_taxable_value, 0) - COALESCE(br.taxable_value, 0)) > 1 THEN 'Portal taxable value differs from books. Review purchase lines, discounts, and supplier filing.' " +
                "      WHEN ABS(COALESCE(mp.portal_tax_amount, 0) - COALESCE(br.header_tax_amount, 0)) > 1 THEN 'Portal tax amount differs from books. Review tax breakup before claiming ITC.' " +
                "      WHEN ABS(COALESCE(mp.portal_total_value, 0) - COALESCE(br.header_total_amount, 0)) > 1 THEN 'Portal total value differs from books. Verify landed cost and supplier invoice totals.' " +
                "      ELSE 'Books and imported GSTR-2B are aligned for this supplier invoice.' END AS action_needed " +
                "  FROM books_reconciliation br " +
                "  CROSS JOIN portal_available pa " +
                "  CROSS JOIN ims_available ia " +
                "  LEFT JOIN matched_portal mp ON mp.purchase_id = br.purchase_id" +
                "  LEFT JOIN matched_ims mi ON mi.purchase_id = br.purchase_id" +
                "  LEFT JOIN purchase_override po ON po.purchase_invoice_id = br.purchase_id" +
                "  LEFT JOIN override_action oa ON oa.reconciliation_result_id = po.override_id" +
                "), portal_only AS (" +
                "  SELECT NULL::int AS purchase_id, pd.id AS portal_doc_id, (pd.supplier_gstin_key || '|' || pd.supplier_invoice_key || '|' || pd.tax_period) AS match_key, " +
                "    'REVIEW' AS status, 'Missing in Books' AS recon_bucket, '-' AS books_invoice_no, pd.document_number AS supplier_invoice_no, " +
                "    pd.document_date AS invoice_date, pd.supplier_name AS vendor_name, pd.supplier_gstin AS vendor_gstin, pd.pos_state_code, pd.tax_period AS filing_period, " +
                "    pd.taxable_value, pd.total_tax AS header_tax_amount, pd.total_value AS header_total_amount, pd.total_tax AS line_tax_amount, pd.total_value AS line_total_amount, " +
                "    -pd.total_tax AS tax_diff, -100.0 AS tax_diff_percent, " +
                "    'This invoice is present in imported GSTR-2B but not found in the purchase register for the selected tax period.' AS action_needed " +
                "  FROM portal_docs pd " +
                "  LEFT JOIN books_reconciliation br ON br.filing_period = pd.tax_period " +
                "    AND br.vendor_gstin_key = pd.supplier_gstin_key " +
                "    AND br.supplier_invoice_key = pd.supplier_invoice_key " +
                "  WHERE br.purchase_id IS NULL" +
                ") " +
                "SELECT * FROM (" +
                "  SELECT br.purchase_id, br.portal_doc_id, br.match_key, " +
                "    COALESCE(NULLIF(po.override_status, ''), br.status) AS status, " +
                "    CASE WHEN po.override_bucket <> '' THEN po.override_bucket ELSE br.recon_bucket END AS recon_bucket, " +
                "    books_invoice_no, supplier_invoice_no, invoice_date, vendor_name, vendor_gstin, pos_state_code, filing_period, " +
                "    taxable_value, header_tax_amount, header_total_amount, line_tax_amount, line_total_amount, tax_diff, tax_diff_percent, " +
                "    CASE " +
                "      WHEN po.override_id IS NOT NULL THEN " +
                "        COALESCE(NULLIF('Override: ' || COALESCE(oa.action_type, ''), 'Override: '), 'Override') " +
                "        || CASE WHEN COALESCE(NULLIF(oa.action_note, ''), '') <> '' THEN (': ' || oa.action_note) ELSE '' END " +
                "      ELSE action_needed END AS action_needed " +
                "  FROM books_result br " +
                "  LEFT JOIN purchase_override po ON po.purchase_invoice_id = br.purchase_id " +
                "  LEFT JOIN override_action oa ON oa.reconciliation_result_id = po.override_id " +
                "  UNION ALL " +
                "  SELECT pol.purchase_id, pol.portal_doc_id, pol.match_key, " +
                "    COALESCE(NULLIF(pov.override_status, ''), pol.status) AS status, " +
                "    CASE WHEN pov.override_bucket <> '' THEN pov.override_bucket ELSE pol.recon_bucket END AS recon_bucket, " +
                "    pol.books_invoice_no, pol.supplier_invoice_no, pol.invoice_date, pol.vendor_name, pol.vendor_gstin, pol.pos_state_code, pol.filing_period, " +
                "    taxable_value, header_tax_amount, header_total_amount, line_tax_amount, line_total_amount, tax_diff, tax_diff_percent, " +
                "    CASE " +
                "      WHEN pov.override_id IS NOT NULL THEN " +
                "        COALESCE(NULLIF('Override: ' || COALESCE(oap.action_type, ''), 'Override: '), 'Override') " +
                "        || CASE WHEN COALESCE(NULLIF(oap.action_note, ''), '') <> '' THEN (': ' || oap.action_note) ELSE '' END " +
                "      ELSE action_needed END AS action_needed " +
                "  FROM portal_only pol " +
                "  LEFT JOIN portal_override pov ON pov.portal_purchase_doc_id = pol.portal_doc_id " +
                "  LEFT JOIN override_action oap ON oap.reconciliation_result_id = pov.override_id " +
                ") combined_recon " +
                "ORDER BY CASE status WHEN 'REVIEW' THEN 1 WHEN 'RCM' THEN 2 ELSE 3 END, invoice_date DESC NULLS LAST, books_invoice_no DESC, supplier_invoice_no DESC";

	        try (Connection conn = DatabaseUtil.getConnection();
	             PreparedStatement ps = conn.prepareStatement(sql)) {
	            int tenantId = TenantContext.getCurrentTenantId();
	            String startPeriod = startDate.withDayOfMonth(1).toString().substring(0, 7);
	            String endPeriod = endDate.withDayOfMonth(1).toString().substring(0, 7);
	            int idx = 1;
	            // line_summary: start/end date, tenant twice (purchase_invoice + purchase_item)
	            ps.setObject(idx++, startDate);
	            ps.setObject(idx++, endDate);
	            ps.setInt(idx++, tenantId);
	            ps.setInt(idx++, tenantId);
	            // duplicate_docs: start/end date, tenant
	            ps.setObject(idx++, startDate);
	            ps.setObject(idx++, endDate);
	            ps.setInt(idx++, tenantId);
	            // portal_docs: tenant, start/end tax period
	            ps.setInt(idx++, tenantId);
	            ps.setString(idx++, startPeriod);
	            ps.setString(idx++, endPeriod);
	            // ims_override: tenant, start/end tax period
	            ps.setInt(idx++, tenantId);
	            ps.setString(idx++, startPeriod);
	            ps.setString(idx++, endPeriod);
	            // ims_docs: tenant, start/end tax period
	            ps.setInt(idx++, tenantId);
	            ps.setString(idx++, startPeriod);
	            ps.setString(idx++, endPeriod);
	            // purchase_override: tenant, start/end tax period
	            ps.setInt(idx++, tenantId);
	            ps.setString(idx++, startPeriod);
	            ps.setString(idx++, endPeriod);
	            // portal_override: tenant, start/end tax period
	            ps.setInt(idx++, tenantId);
	            ps.setString(idx++, startPeriod);
	            ps.setString(idx++, endPeriod);
	            // override_action: tenant
	            ps.setInt(idx++, tenantId);
	            // books_reconciliation: start/end date, tenant
	            ps.setObject(idx++, startDate);
	            ps.setObject(idx++, endDate);
	            ps.setInt(idx++, tenantId);

	            try (ResultSet rs = ps.executeQuery()) {
	                while (rs.next()) {
	                    Map<String, Object> row = new LinkedHashMap<>();
	                    row.put("purchase_id", JdbcUtil.safeGetInt(rs, "purchase_id"));
	                    row.put("portal_doc_id", JdbcUtil.safeGetLong(rs, "portal_doc_id"));
                    row.put("match_key", JdbcUtil.safeGetString(rs, "match_key"));
                    row.put("status", JdbcUtil.safeGetString(rs, "status"));
                    row.put("bucket", JdbcUtil.safeGetString(rs, "recon_bucket"));
                    row.put("books_invoice_no", JdbcUtil.safeGetString(rs, "books_invoice_no"));
                    row.put("supplier_invoice_no", JdbcUtil.safeGetString(rs, "supplier_invoice_no"));
                    row.put("invoice_date", JdbcUtil.safeGetLocalDate(rs, "invoice_date"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("vendor_gstin", JdbcUtil.safeGetString(rs, "vendor_gstin"));
                    row.put("pos_state_code", JdbcUtil.safeGetString(rs, "pos_state_code"));
                    row.put("filing_period", JdbcUtil.safeGetString(rs, "filing_period"));
                    row.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
                    row.put("tax_amount", JdbcUtil.safeGetBigDecimal(rs, "header_tax_amount"));
                    row.put("total_amount", JdbcUtil.safeGetBigDecimal(rs, "header_total_amount"));
                    row.put("line_tax_amount", JdbcUtil.safeGetBigDecimal(rs, "line_tax_amount"));
                    row.put("line_total_amount", JdbcUtil.safeGetBigDecimal(rs, "line_total_amount"));
                    row.put("tax_diff", JdbcUtil.safeGetBigDecimal(rs, "tax_diff"));
                    row.put("tax_diff_percent", JdbcUtil.safeGetBigDecimal(rs, "tax_diff_percent"));
                    row.put("action_needed", JdbcUtil.safeGetString(rs, "action_needed"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating purchase reconciliation report", e);
        }
        
        if (!rows.isEmpty()) {
            QueryResultCache.getInstance().put(cacheKey, rows, 300); // 5 mins
        }
        return rows;
    }

    public List<Map<String, Object>> getVariantWiseStockSummary() {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT i.name AS item_name, " +
                "iv.variant_name, " +
                "COALESCE(iv.current_stock, 0) AS variant_stock, " +
                "COALESCE(i.current_stock, 0) AS total_item_stock, " +
                "COALESCE(iv.mrp, i.mrp) AS mrp, " +
                "COALESCE(iv.purchase_rate, i.purchase_rate) AS purchase_rate " +
                "FROM item i " +
                "JOIN item_variant iv ON i.id = iv.item_id AND i.tenant_id = iv.tenant_id " +
                "WHERE i.tenant_id = ? AND i.is_active = true " +
                "ORDER BY i.name ASC, iv.variant_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("variant_name", JdbcUtil.safeGetString(rs, "variant_name"));
                    row.put("variant_stock", JdbcUtil.safeGetBigDecimal(rs, "variant_stock"));
                    row.put("total_item_stock", JdbcUtil.safeGetBigDecimal(rs, "total_item_stock"));
                    row.put("mrp", JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    row.put("purchase_rate", JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating variant wise stock summary", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getStockRegister(LocalDate startDate, LocalDate endDate) {
        Map<String, BigDecimal> openingBalances = loadOpeningStockBalances(startDate.atStartOfDay());
        List<Map<String, Object>> movements = loadStockMovements(startDate.atStartOfDay(), endDate.atTime(23, 59, 59));
        List<Map<String, Object>> rows = new ArrayList<>();

        Map<String, BigDecimal> runningBalances = new HashMap<>(openingBalances);
        List<String> openingKeys = new ArrayList<>(openingBalances.keySet());
        openingKeys.sort(Comparator.naturalOrder());

        for (String key : openingKeys) {
            BigDecimal openingQty = openingBalances.get(key);
            if (openingQty == null || openingQty.compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            String[] keyParts = splitLedgerKey(key);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("txn_date", startDate.atStartOfDay());
            row.put("item_name", keyParts[0]);
            row.put("net_content", "-");
            row.put("batch_no", keyParts[1]);
            row.put("variant_name", keyParts[2]);
            row.put("entry_type", "Opening Balance");
            row.put("reference_no", "OPENING");
            row.put("in_qty", BigDecimal.ZERO);
            row.put("out_qty", BigDecimal.ZERO);
            row.put("balance_qty", openingQty);
            rows.add(row);
        }

        for (Map<String, Object> movement : movements) {
            String balanceKey = buildLedgerKey(
                    Objects.toString(movement.get("item_name"), ""),
                    Objects.toString(movement.get("batch_no"), ""),
                    Objects.toString(movement.get("variant_name"), ""));
            BigDecimal changeQty = toBigDecimal(movement.get("quantity_change"));
            BigDecimal currentBalance = runningBalances.getOrDefault(balanceKey, BigDecimal.ZERO).add(changeQty);
            runningBalances.put(balanceKey, currentBalance);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("txn_date", movement.get("txn_date"));
            row.put("item_name", movement.get("item_name"));
            row.put("net_content", movement.get("net_content"));
            row.put("batch_no", movement.get("batch_no"));
            row.put("variant_name", movement.get("variant_name"));
            row.put("entry_type", movement.get("entry_type"));
            row.put("reference_no", movement.get("reference_no"));
            row.put("in_qty", changeQty.compareTo(BigDecimal.ZERO) > 0 ? changeQty : BigDecimal.ZERO);
            row.put("out_qty", changeQty.compareTo(BigDecimal.ZERO) < 0 ? changeQty.abs() : BigDecimal.ZERO);
            row.put("balance_qty", currentBalance);
            rows.add(row);
        }
        return rows;
    }

    public List<Map<String, Object>> getCustomerLedger(LocalDate startDate, LocalDate endDate) {
        Map<Integer, String> customerNames = new HashMap<>();
        Map<Integer, BigDecimal> openingBalances = loadCustomerOpeningBalances(startDate, customerNames);
        List<Map<String, Object>> transactions = loadCustomerLedgerTransactions(startDate, endDate);
        return buildRunningLedger(
                openingBalances,
                transactions,
                "customer_id",
                "customer_name",
                "running_balance",
                "Opening Balance",
                startDate.atStartOfDay(),
                customerNames);
    }

    public List<Map<String, Object>> getVendorLedger(LocalDate startDate, LocalDate endDate) {
        Map<Integer, BigDecimal> openingBalances = loadVendorOpeningBalances(startDate);
        List<Map<String, Object>> transactions = loadVendorLedgerTransactions(startDate, endDate);
        return buildRunningLedger(
                openingBalances,
                transactions,
                "vendor_id",
                "vendor_name",
                "running_balance",
                "Opening Balance",
                startDate.atStartOfDay());
    }

    public List<Map<String, Object>> getInventoryAgingReport() {
        List<Map<String, Object>> rows = new ArrayList<>();
    String sql = "SELECT " +
                "    i.name AS item_name, " +
                "    i.net_content, " +
                "    ib.batch_no, " +
                "    ib.expiry_date, " +
                "    ib.quantity::bigint AS quantity, " +
                "    ib.purchase_rate, " +
                "    ((ib.quantity::numeric / " + EFFECTIVE_PACK_SIZE_SQL + ") * ib.purchase_rate) AS stock_value, " +
                "    EXTRACT(DAY FROM (CURRENT_TIMESTAMP - ib.created_at)) AS age_in_days, " +
                "    CASE " +
                "        WHEN EXTRACT(DAY FROM (CURRENT_TIMESTAMP - ib.created_at)) <= 30 THEN '0-30 Days' " +
                "        WHEN EXTRACT(DAY FROM (CURRENT_TIMESTAMP - ib.created_at)) <= 60 THEN '31-60 Days' " +
                "        WHEN EXTRACT(DAY FROM (CURRENT_TIMESTAMP - ib.created_at)) <= 90 THEN '61-90 Days' " +
                "        WHEN EXTRACT(DAY FROM (CURRENT_TIMESTAMP - ib.created_at)) <= 180 THEN '91-180 Days' " +
                "        ELSE '> 180 Days' " +
                "    END AS bucket, " +
                "    v.name AS vendor_name, " +
                "    ib.item_id " +
                "FROM item_batch ib " +
                "JOIN item i ON ib.item_id = i.id " +
                "LEFT JOIN vendor v ON ib.vendor_id = v.id " +
                "WHERE ib.quantity > 0 AND ib.tenant_id = ? " +
                "ORDER BY age_in_days DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("net_content", JdbcUtil.safeGetString(rs, "net_content"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("expiry_date", JdbcUtil.safeGetLocalDate(rs, "expiry_date"));
                    row.put("quantity", JdbcUtil.safeGetBigDecimal(rs, "quantity"));
                    row.put("purchase_rate", JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"));
                    row.put("stock_value", JdbcUtil.safeGetBigDecimal(rs, "stock_value"));
                    row.put("age_in_days", JdbcUtil.safeGetBigDecimal(rs, "age_in_days"));
                    row.put("bucket", JdbcUtil.safeGetString(rs, "bucket"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("id", JdbcUtil.safeGetInt(rs, "item_id"));
                    row.put("type", "ITEM");
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating inventory aging report", e);
        }
        return rows;
    }

    /**
     * Fast/Slow/Non-Moving Analysis
     * Categorizes items using net quantity movement (sales less returns)
     * over the last 90 days. Stock, reorder levels, sold quantity, velocity,
     * and suggested reorder use the application's base/net quantity unit.
     */
    public List<Map<String, Object>> getInventoryMovementAnalysis() {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql =
            "WITH MovementByDay AS (" +
            "    SELECT si.item_id, s.invoice_date::date AS movement_date, " +
            "           (((COALESCE(si.quantity, 0) + COALESCE(si.free_quantity, 0)) * COALESCE(si.unit_ratio, i.ratio, 1)) " +
            "             + COALESCE(si.loose_quantity, 0))::numeric AS net_qty " +
            "    FROM sales_item si " +
            "    JOIN sales_invoice s ON si.sales_id = s.id AND si.tenant_id = s.tenant_id " +
            "    JOIN item i ON i.id = si.item_id AND i.tenant_id = si.tenant_id " +
            "    WHERE s.invoice_date >= CURRENT_DATE - INTERVAL '89 days' " +
            "      AND s.tenant_id = ? " +
            "      AND COALESCE(s.status, '') <> 'Cancelled' " +
            "    UNION ALL " +
            "    SELECT sri.item_id, sr.return_date::date AS movement_date, " +
            "           -((((COALESCE(sri.quantity, 0) + COALESCE(sri.free_quantity, 0)) * COALESCE(sri.unit_ratio, si.unit_ratio, i.ratio, 1)) " +
            "             + COALESCE(sri.loose_quantity, 0))::numeric) AS net_qty " +
            "    FROM sales_return_item sri " +
            "    JOIN sales_return sr ON sri.return_id = sr.id AND sri.tenant_id = sr.tenant_id " +
            "    LEFT JOIN sales_item si ON si.id = sri.sales_item_id AND si.tenant_id = sri.tenant_id " +
            "    JOIN item i ON i.id = sri.item_id AND i.tenant_id = sri.tenant_id " +
            "    WHERE sr.return_date >= CURRENT_DATE - INTERVAL '89 days' " +
            "      AND sr.tenant_id = ? " +
            "), NetMovementByDay AS (" +
            "    SELECT item_id, movement_date, SUM(net_qty) AS net_qty " +
            "    FROM MovementByDay " +
            "    GROUP BY item_id, movement_date " +
            "), SalesVelocity AS (" +
            "    SELECT item_id, GREATEST(SUM(net_qty), 0) AS sold_qty_90d, " +
            "           COUNT(*) FILTER (WHERE net_qty > 0) AS selling_days_90d " +
            "    FROM NetMovementByDay " +
            "    GROUP BY item_id " +
            "), " +
            "CurrentStock AS (" +
            "    SELECT " +
            "        i.id AS item_id, " +
            "        i.name AS item_name, " +
            "        i.net_content, " +
            "        c.name AS category_name, " +
            "        COALESCE(i.reorder_level, 0)::numeric AS reorder_level, " +
            "        COALESCE(SUM(ib.quantity), 0) AS total_stock_net_qty, " +
            "        COALESCE(SUM((ib.quantity::numeric / " + EFFECTIVE_PACK_SIZE_SQL + ") * ib.purchase_rate), 0) AS total_stock_value, " +
            "        MIN(ib.created_at) AS oldest_stock_date " +
            "    FROM item i " +
            "    LEFT JOIN item_batch ib ON i.id = ib.item_id AND i.tenant_id = ib.tenant_id " +
            "    LEFT JOIN category c ON i.category_id = c.id " +
            "    WHERE i.tenant_id = ? AND i.is_active = true " +
            "    GROUP BY i.id, i.name, i.net_content, c.name, i.reorder_level, i.pack_size, i.ratio " +
            ") " +
            "SELECT " +
            "    cs.*, " +
            "    COALESCE(sv.sold_qty_90d, 0) AS sold_qty, " +
            "    COALESCE(sv.selling_days_90d, 0) AS selling_days, " +
            "    ROUND(COALESCE(sv.sold_qty_90d, 0) / 90.0, 2) AS velocity, " +
            "    CASE " +
            "        WHEN COALESCE(sv.sold_qty_90d, 0) / 90.0 >= 1 THEN 'FAST MOVING' " +
            "        WHEN COALESCE(sv.sold_qty_90d, 0) > 0 THEN 'SLOW MOVING' " +
            "        ELSE 'NON-MOVING' " +
            "    END AS movement_type, " +
            "    CASE " +
            "        WHEN COALESCE(sv.sold_qty_90d, 0) = 0 AND cs.total_stock_value > 5000 THEN 'CASH DRAIN' " +
            "        WHEN cs.total_stock_net_qty > GREATEST(cs.reorder_level, CEIL((COALESCE(sv.sold_qty_90d, 0) / 90.0) * 21)) " +
            "             AND COALESCE(sv.sold_qty_90d, 0) > 0 THEN 'OVERSTOCKED' " +
            "        ELSE 'HEALTHY' " +
            "    END AS status_flag, " +
            "    GREATEST(CEIL(GREATEST(COALESCE(sv.sold_qty_90d, 0) / 90.0, 0) * 21), cs.reorder_level) AS target_stock_net_qty " +
            "FROM CurrentStock cs " +
            "LEFT JOIN SalesVelocity sv ON cs.item_id = sv.item_id " +
            "ORDER BY cs.total_stock_value DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("Item Name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("Net Content", JdbcUtil.safeGetString(rs, "net_content"));
                    row.put("Category", JdbcUtil.safeGetString(rs, "category_name"));
                    row.put("Stock Net Qty", JdbcUtil.safeGetBigDecimal(rs, "total_stock_net_qty"));
                    row.put("Stock Value", JdbcUtil.safeGetBigDecimal(rs, "total_stock_value"));
                    row.put("Sold (90d)", JdbcUtil.safeGetBigDecimal(rs, "sold_qty"));
                    row.put("Selling Days", JdbcUtil.safeGetInt(rs, "selling_days"));
                    row.put("Velocity", JdbcUtil.safeGetBigDecimal(rs, "velocity"));
                    
                    BigDecimal targetStock = JdbcUtil.safeGetBigDecimal(rs, "target_stock_net_qty");
                    BigDecimal stockNetQty = JdbcUtil.safeGetBigDecimal(rs, "total_stock_net_qty");
                    row.put("Suggested Reorder", targetStock.subtract(stockNetQty).max(BigDecimal.ZERO).setScale(0, RoundingMode.CEILING));

                    row.put("Movement", JdbcUtil.safeGetString(rs, "movement_type"));
                    row.put("Health Status", JdbcUtil.safeGetString(rs, "status_flag"));
                    row.put("id", JdbcUtil.safeGetInt(rs, "item_id"));
                    row.put("type", "ITEM");
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating movement analysis report", e);
        }
        return rows;
    }
    private static final String SALES_ITEM_QTY_SQL =
            "SUM(CASE " +
            "  WHEN " + WHOLE_CONTAINER_SQL + " THEN COALESCE(si.quantity, 0) + COALESCE(si.loose_quantity, 0) " +
            "  ELSE (COALESCE(si.quantity, 0) * " +
            "    CASE " +
            "      WHEN COALESCE(si.unit_ratio, 1) > 1 THEN si.unit_ratio " +
            "      ELSE " + EFFECTIVE_PACK_SIZE_SQL + " " +
            "    END) + COALESCE(si.loose_quantity, 0) " +
            "END) AS total_qty, ";

    public List<Map<String, Object>> getBrandWiseSales(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT b.name AS brand_name, " +
                "COUNT(DISTINCT si.sales_id) AS total_bills, " +
                SALES_ITEM_QTY_SQL +
                "SUM(COALESCE(si.taxable_value, 0)) AS total_taxable, " +
                "SUM(COALESCE(si.tax_amount, 0)) AS total_tax, " +
                "SUM(COALESCE(si.net_amount, 0) + COALESCE(si.discount_amount, 0)) AS gross_amount, " +
                "SUM(COALESCE(si.discount_amount, 0)) AS discount_amount, " +
                "SUM(COALESCE(si.net_amount, 0)) AS total_net " +
                "FROM sales_item si " +
                "JOIN sales_invoice s ON si.sales_id = s.id AND si.tenant_id = s.tenant_id " +
                "JOIN item i ON si.item_id = i.id AND si.tenant_id = i.tenant_id " +
                "JOIN brand b ON i.brand_id = b.id AND i.tenant_id = b.tenant_id " +
                "WHERE s.invoice_date BETWEEN ? AND ? " +
                "AND s.tenant_id = ? " +
                "GROUP BY b.id, b.name " +
                "ORDER BY total_net DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("brand_name", JdbcUtil.safeGetString(rs, "brand_name"));
                    row.put("total_bills", JdbcUtil.safeGetLong(rs, "total_bills"));
                    row.put("total_qty", JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
                    row.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("gross_amount", JdbcUtil.safeGetBigDecimal(rs, "gross_amount"));
                    row.put("discount_amount", JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating brand wise sales report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getCategoryWiseSales(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT c.name AS category_name, " +
                "COUNT(DISTINCT si.sales_id) AS total_bills, " +
                SALES_ITEM_QTY_SQL +
                "SUM(COALESCE(si.taxable_value, 0)) AS total_taxable, " +
                "SUM(COALESCE(si.tax_amount, 0)) AS total_tax, " +
                "SUM(COALESCE(si.net_amount, 0) + COALESCE(si.discount_amount, 0)) AS gross_amount, " +
                "SUM(COALESCE(si.discount_amount, 0)) AS discount_amount, " +
                "SUM(COALESCE(si.net_amount, 0)) AS total_net " +
                "FROM sales_item si " +
                "JOIN sales_invoice s ON si.sales_id = s.id AND si.tenant_id = s.tenant_id " +
                "JOIN item i ON si.item_id = i.id AND si.tenant_id = i.tenant_id " +
                "JOIN category c ON i.category_id = c.id AND i.tenant_id = c.tenant_id " +
                "WHERE s.invoice_date BETWEEN ? AND ? " +
                "AND s.tenant_id = ? " +
                "GROUP BY c.id, c.name " +
                "ORDER BY total_net DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("category_name", JdbcUtil.safeGetString(rs, "category_name"));
                    row.put("total_bills", JdbcUtil.safeGetLong(rs, "total_bills"));
                    row.put("total_qty", JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
                    row.put("gross_amount", JdbcUtil.safeGetBigDecimal(rs, "gross_amount"));
                    row.put("discount_amount", JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    row.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating category wise sales report", e);
        }
        return rows;
    }

    private Map<String, BigDecimal> loadOpeningStockBalances(LocalDateTime reportStart) {
        Map<String, BigDecimal> openingBalances = new HashMap<>();
        String sql = "SELECT i.name AS item_name, COALESCE(l.batch_no, '-') AS batch_no, " +
                "iv.variant_name, " +
                "SUM(COALESCE(l.quantity_change, 0)) AS opening_qty " +
                "FROM (" +
                "  SELECT item_id, variant_id, batch_no, quantity_change, created_at, tenant_id FROM inventory_ledger " +
                "  UNION ALL " +
                "  SELECT item_id, variant_id, batch_no, quantity_change, created_at, tenant_id FROM inventory_ledger_archive" +
                ") l " +
                "JOIN item i ON l.item_id = i.id AND i.tenant_id = l.tenant_id " +
                "LEFT JOIN item_variant iv ON l.variant_id = iv.id AND iv.tenant_id = l.tenant_id " +
                "WHERE l.created_at < ? AND l.tenant_id = ? " +
                "GROUP BY i.name, COALESCE(l.batch_no, '-'), iv.variant_name";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(reportStart));
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String key = buildLedgerKey(
                            JdbcUtil.safeGetString(rs, "item_name"),
                            JdbcUtil.safeGetString(rs, "batch_no"),
                            JdbcUtil.safeGetString(rs, "variant_name"));
                    openingBalances.put(key, JdbcUtil.safeGetBigDecimal(rs, "opening_qty"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading opening stock balances", e);
        }
        return openingBalances;
    }

    private List<Map<String, Object>> loadStockMovements(LocalDateTime start, LocalDateTime end) {
        List<Map<String, Object>> movements = new ArrayList<>();
        String sql = "SELECT l.created_at AS txn_date, i.name AS item_name, i.net_content, COALESCE(l.batch_no, '-') AS batch_no, " +
                "iv.variant_name, " +
                "COALESCE(l.transaction_type, 'UNKNOWN') AS entry_type, COALESCE(l.reference_no, '-') AS reference_no, " +
                "COALESCE(l.quantity_change, 0) AS quantity_change " +
                "FROM (" +
                "  SELECT id, item_id, variant_id, batch_no, quantity_change, created_at, tenant_id, transaction_type, reference_no FROM inventory_ledger " +
                "  UNION ALL " +
                "  SELECT id, item_id, variant_id, batch_no, quantity_change, created_at, tenant_id, transaction_type, reference_no FROM inventory_ledger_archive" +
                ") l " +
                "JOIN item i ON l.item_id = i.id AND i.tenant_id = l.tenant_id " +
                "LEFT JOIN item_variant iv ON l.variant_id = iv.id AND iv.tenant_id = l.tenant_id " +
                "WHERE l.created_at BETWEEN ? AND ? " +
                "AND l.tenant_id = ? " +
                "ORDER BY l.created_at ASC, i.name ASC, batch_no ASC, l.id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start));
            ps.setTimestamp(2, Timestamp.valueOf(end));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("txn_date", JdbcUtil.safeGetLocalDateTime(rs, "txn_date"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("net_content", JdbcUtil.safeGetString(rs, "net_content"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("variant_name", JdbcUtil.safeGetString(rs, "variant_name"));
                    row.put("entry_type", JdbcUtil.safeGetString(rs, "entry_type"));
                    row.put("reference_no", JdbcUtil.safeGetString(rs, "reference_no"));
                    row.put("quantity_change", JdbcUtil.safeGetBigDecimal(rs, "quantity_change"));
                    movements.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading stock register movements", e);
        }
        return movements;
    }

    private Map<Integer, BigDecimal> loadCustomerOpeningBalances(LocalDate startDate, Map<Integer, String> customerNames) {
        Map<Integer, BigDecimal> balances = new HashMap<>();
        // SSOT Fix: Compute opening balance directly from the immutable customer_ledger
        // plus any legacy customer.opening_balance that was not seeded into customer_ledger.
        String sql = "SELECT c.id AS customer_id, c.name AS customer_name, " +
                "CASE WHEN EXISTS (" +
                "    SELECT 1 FROM customer_ledger cl0 " +
                "    WHERE cl0.customer_id = c.id AND cl0.tenant_id = c.tenant_id " +
                "      AND UPPER(cl0.transaction_type) = 'OPENING_BALANCE'" +
                ") THEN 0::numeric ELSE COALESCE(c.opening_balance, 0) END " +
                "+ COALESCE((SELECT SUM(COALESCE(cl.debit_amount, 0) - COALESCE(cl.credit_amount, 0)) " +
                "            FROM customer_ledger cl " +
                "            WHERE cl.customer_id = c.id AND cl.tenant_id = c.tenant_id " +
                "              AND cl.transaction_date < ?), 0) AS opening_balance " +
                "FROM customer c WHERE c.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, startDate);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int cid = JdbcUtil.safeGetInt(rs, "customer_id");
                    balances.put(cid, JdbcUtil.safeGetBigDecimal(rs, "opening_balance"));
                    if (customerNames != null) {
                        customerNames.put(cid, JdbcUtil.safeGetString(rs, "customer_name"));
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading customer opening balances", e);
        }
        return balances;
    }

    private List<Map<String, Object>> loadCustomerLedgerTransactions(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        // SSOT Fix: Read directly from customer_ledger (which stores every SALE debit,
        // billing PAYMENT credit, subsequent customer_payment RECEIPT credit,
        // ADVANCE_ADJUSTMENT, LOYALTY_REDEMPTION, SALE_RETURN, and SALE_CANCEL reversal).
        String sql = "SELECT c.id AS customer_id, c.name AS customer_name, " +
                "COALESCE(cl.created_at, cl.transaction_date::timestamp) AS txn_date, " +
                "CASE UPPER(COALESCE(cl.transaction_type, '')) " +
                "  WHEN 'SALE' THEN 'Sale Invoice' " +
                "  WHEN 'PAYMENT' THEN CASE " +
                "    WHEN COALESCE(cl.reference_no, '') LIKE 'CPR-%' THEN 'Customer Receipt' " +
                "    ELSE 'Invoice Payment' END " +
                "  WHEN 'SALE_RETURN' THEN 'Sales Return Credit' " +
                "  WHEN 'SALE_CANCEL' THEN 'Sale Cancellation' " +
                "  WHEN 'ADVANCE_ADJUSTMENT' THEN 'Advance Applied' " +
                "  WHEN 'LOYALTY_REDEMPTION' THEN 'Loyalty Redeemed' " +
                "  WHEN 'OPENING_BALANCE' THEN 'Opening Balance' " +
                "  WHEN 'ADJUSTMENT' THEN 'Balance Adjustment' " +
                "  ELSE COALESCE(cl.transaction_type, 'Entry') END AS entry_type, " +
                "COALESCE(NULLIF(cl.reference_no, ''), CONCAT('CL-', cl.id)) AS reference_no, " +
                "COALESCE(cl.debit_amount, 0) AS debit, " +
                "COALESCE(cl.credit_amount, 0) AS credit, " +
                "CASE UPPER(COALESCE(cl.transaction_type, '')) WHEN 'SALE' THEN 1 ELSE 2 END AS sort_order, " +
                "cl.id AS seq_id " +
                "FROM customer_ledger cl " +
                "JOIN customer c ON cl.customer_id = c.id AND c.tenant_id = cl.tenant_id " +
                "WHERE cl.tenant_id = ? AND cl.transaction_date >= ? AND cl.transaction_date <= ? " +
                "ORDER BY c.name ASC, cl.transaction_date ASC, cl.id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setObject(2, startDate);
            ps.setObject(3, endDate);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("customer_id", JdbcUtil.safeGetInt(rs, "customer_id"));
                    row.put("customer_name", JdbcUtil.safeGetString(rs, "customer_name"));
                    row.put("txn_date", JdbcUtil.safeGetLocalDateTime(rs, "txn_date"));
                    row.put("entry_type", JdbcUtil.safeGetString(rs, "entry_type"));
                    row.put("reference_no", JdbcUtil.safeGetString(rs, "reference_no"));
                    row.put("debit", JdbcUtil.safeGetBigDecimal(rs, "debit"));
                    row.put("credit", JdbcUtil.safeGetBigDecimal(rs, "credit"));
                    row.put("sort_order", JdbcUtil.safeGetInt(rs, "sort_order"));
                    row.put("seq_id", JdbcUtil.safeGetInt(rs, "seq_id"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading customer ledger transactions", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getCustomerReceiptsReport(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT cp.payment_date, cp.receipt_no, c.name AS customer_name, " +
                "COALESCE(si.invoice_no, 'Account Balance (FIFO)') AS invoice_no, " +
                "cp.payment_mode, cp.amount, COALESCE(cp.notes, '') AS notes " +
                "FROM customer_payment cp " +
                "JOIN customer c ON cp.customer_id = c.id AND c.tenant_id = cp.tenant_id " +
                "LEFT JOIN sales_invoice si ON cp.sales_invoice_id = si.id AND si.tenant_id = cp.tenant_id " +
                "WHERE cp.tenant_id = ? AND cp.payment_date >= ? AND cp.payment_date <= ? " +
                "ORDER BY cp.payment_date DESC, cp.id DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setObject(2, startDate);
            ps.setObject(3, endDate);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("payment_date", JdbcUtil.safeGetLocalDate(rs, "payment_date"));
                    row.put("receipt_no", JdbcUtil.safeGetString(rs, "receipt_no"));
                    row.put("customer_name", JdbcUtil.safeGetString(rs, "customer_name"));
                    row.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
                    row.put("payment_mode", JdbcUtil.safeGetString(rs, "payment_mode"));
                    row.put("amount", JdbcUtil.safeGetBigDecimal(rs, "amount"));
                    row.put("notes", JdbcUtil.safeGetString(rs, "notes"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading customer receipts report", e);
        }
        return rows;
    }

    private Map<Integer, BigDecimal> loadVendorOpeningBalances(LocalDate startDate) {
        Map<Integer, BigDecimal> balances = new HashMap<>();
        String sql = "SELECT v.id AS vendor_id, COALESCE(v.opening_balance, 0) " +
                "+ COALESCE((SELECT SUM(pi.net_amount) FROM purchase_invoice pi " +
                "            WHERE pi.vendor_id = v.id AND pi.invoice_date < ? AND pi.tenant_id = v.tenant_id), 0) " +
                "- COALESCE((SELECT SUM(pi.paid_amount) FROM purchase_invoice pi " +
                "            WHERE pi.vendor_id = v.id AND pi.invoice_date < ? AND pi.tenant_id = v.tenant_id), 0) " +
                "- COALESCE((SELECT SUM(vp.amount) FROM vendor_payment vp " +
                "            WHERE vp.vendor_id = v.id AND vp.payment_date < ? AND vp.tenant_id = v.tenant_id), 0) " +
                "- COALESCE((SELECT SUM(pr.net_amount) FROM purchase_return pr " +
                "            WHERE pr.vendor_id = v.id AND pr.return_date < ? AND pr.tenant_id = v.tenant_id), 0) AS opening_balance " +
                "FROM vendor v WHERE v.tenant_id = ? AND v.created_at < ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            Timestamp startTs = Timestamp.valueOf(startDate.atStartOfDay());
            ps.setObject(1, startDate);
            ps.setObject(2, startDate);
            ps.setObject(3, startDate);
            ps.setTimestamp(4, startTs);
            ps.setInt(5, TenantContext.getCurrentTenantId());
            ps.setTimestamp(6, startTs);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    balances.put(JdbcUtil.safeGetInt(rs, "vendor_id"), JdbcUtil.safeGetBigDecimal(rs, "opening_balance"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading vendor opening balances", e);
        }
        return balances;
    }

    private List<Map<String, Object>> loadVendorLedgerTransactions(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT vendor_id, vendor_name, txn_date, entry_type, reference_no, debit, credit, sort_order FROM (" +
                "SELECT v.id AS vendor_id, v.name AS vendor_name, pi.invoice_date::timestamp AS txn_date, " +
                "  'Purchase Invoice' AS entry_type, pi.invoice_no AS reference_no, " +
                "  COALESCE(pi.net_amount, 0) AS debit, 0::numeric AS credit, 1 AS sort_order " +
                "FROM purchase_invoice pi " +
                "JOIN vendor v ON pi.vendor_id = v.id AND v.tenant_id = pi.tenant_id " +
                "WHERE pi.invoice_date BETWEEN ? AND ? " +
                "  AND pi.tenant_id = ? " +
                "UNION ALL " +
                "SELECT v.id AS vendor_id, v.name AS vendor_name, vp.payment_date::timestamp AS txn_date, " +
                "  'Vendor Payment' AS entry_type, COALESCE(pi.invoice_no, CONCAT('VP-', vp.id)) AS reference_no, " +
                "  0::numeric AS debit, COALESCE(vp.amount, 0) AS credit, 2 AS sort_order " +
                "FROM vendor_payment vp " +
                "JOIN vendor v ON vp.vendor_id = v.id AND v.tenant_id = vp.tenant_id " +
                "LEFT JOIN purchase_invoice pi ON vp.purchase_invoice_id = pi.id AND pi.tenant_id = vp.tenant_id " +
                "WHERE vp.payment_date BETWEEN ? AND ? " +
                "  AND vp.tenant_id = ? " +
                "UNION ALL " +
                "SELECT v.id AS vendor_id, v.name AS vendor_name, pr.return_date AS txn_date, " +
                "  'Purchase Return' AS entry_type, pr.return_no AS reference_no, " +
                "  0::numeric AS debit, COALESCE(pr.net_amount, 0) AS credit, 3 AS sort_order " +
                "FROM purchase_return pr " +
                "JOIN vendor v ON pr.vendor_id = v.id AND v.tenant_id = pr.tenant_id " +
                "WHERE pr.return_date BETWEEN ? AND ? " +
                "  AND pr.tenant_id = ? " +
                "UNION ALL " +
                "SELECT v.id AS vendor_id, v.name AS vendor_name, pi.invoice_date::timestamp AS txn_date, " +
                "  'Purchase Payment' AS entry_type, pi.invoice_no AS reference_no, " +
                "  0::numeric AS debit, COALESCE(pi.paid_amount, 0) AS credit, 4 AS sort_order " +
                "FROM purchase_invoice pi " +
                "JOIN vendor v ON pi.vendor_id = v.id AND v.tenant_id = pi.tenant_id " +
                "WHERE pi.invoice_date BETWEEN ? AND ? " +
                "  AND COALESCE(pi.paid_amount, 0) > 0 " +
                "  AND pi.tenant_id = ? " +
                ") ledger_txn ORDER BY vendor_name ASC, txn_date ASC, sort_order ASC, reference_no ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            int idx = 1;
            ps.setObject(idx++, startDate);
            ps.setObject(idx++, endDate);
            ps.setInt(idx++, tenantId);
            ps.setObject(idx++, startDate);
            ps.setObject(idx++, endDate);
            ps.setInt(idx++, tenantId);
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);
            ps.setObject(idx++, startDate);
            ps.setObject(idx++, endDate);
            ps.setInt(idx++, tenantId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("vendor_id", JdbcUtil.safeGetInt(rs, "vendor_id"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("txn_date", JdbcUtil.safeGetLocalDateTime(rs, "txn_date"));
                    row.put("entry_type", JdbcUtil.safeGetString(rs, "entry_type"));
                    row.put("reference_no", JdbcUtil.safeGetString(rs, "reference_no"));
                    row.put("debit", JdbcUtil.safeGetBigDecimal(rs, "debit"));
                    row.put("credit", JdbcUtil.safeGetBigDecimal(rs, "credit"));
                    row.put("sort_order", JdbcUtil.safeGetInt(rs, "sort_order"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading vendor ledger transactions", e);
        }
        return rows;
    }

    private List<Map<String, Object>> buildRunningLedger(Map<Integer, BigDecimal> openingBalances,
                                                         List<Map<String, Object>> transactions,
                                                         String idKey,
                                                         String nameKey,
                                                         String balanceKey,
                                                         String openingLabel,
                                                         LocalDateTime openingTimestamp) {
        return buildRunningLedger(openingBalances, transactions, idKey, nameKey, balanceKey, openingLabel, openingTimestamp, null);
    }

    private List<Map<String, Object>> buildRunningLedger(Map<Integer, BigDecimal> openingBalances,
                                                         List<Map<String, Object>> transactions,
                                                         String idKey,
                                                         String nameKey,
                                                         String balanceKey,
                                                         String openingLabel,
                                                         LocalDateTime openingTimestamp,
                                                         Map<Integer, String> entityNames) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<Integer, BigDecimal> runningBalances = new HashMap<>(openingBalances);
        Map<Integer, Boolean> openingAdded = new HashMap<>();

        for (Map<String, Object> txn : transactions) {
            int entityId = ((Number) txn.get(idKey)).intValue();
            BigDecimal openingBalance = openingBalances.getOrDefault(entityId, BigDecimal.ZERO);
            
            // Add opening row only once per entity if it's non-zero
            if (!openingAdded.getOrDefault(entityId, false) && openingBalance.compareTo(BigDecimal.ZERO) != 0) {
                Map<String, Object> openRow = buildOpeningLedgerRow(nameKey, txn.get(nameKey), balanceKey, openingBalance, openingLabel, openingTimestamp);
                openRow.put(idKey, entityId);
                rows.add(openRow);
                openingAdded.put(entityId, true);
            }
            
            BigDecimal debit = toBigDecimal(txn.get("debit"));
            BigDecimal credit = toBigDecimal(txn.get("credit"));
            BigDecimal currentRunningBalance = runningBalances.getOrDefault(entityId, BigDecimal.ZERO);
            BigDecimal newBalance = currentRunningBalance.add(debit).subtract(credit);
            
            runningBalances.put(entityId, newBalance);
            txn.put(balanceKey, newBalance);
            rows.add(txn);
        }

        // Add opening rows for entities that had a balance but NO transactions in the period
        for (Integer entityId : openingBalances.keySet()) {
            if (openingAdded.getOrDefault(entityId, false)) {
                continue;
            }
            BigDecimal balance = openingBalances.get(entityId);
            if (balance != null && balance.compareTo(BigDecimal.ZERO) != 0) {
                String entityName = entityNames != null ? entityNames.get(entityId) : null;
                if (entityName == null || entityName.isBlank()) {
                    entityName = resolveEntityName(transactions, idKey, nameKey, entityId);
                }
                if (entityName != null && !entityName.isBlank()) {
                    Map<String, Object> openRow = buildOpeningLedgerRow(nameKey, entityName, balanceKey, balance, openingLabel, openingTimestamp);
                    openRow.put(idKey, entityId);
                    rows.add(openRow);
                }
            }
        }

        rows.sort(Comparator
                .comparing((Map<String, Object> row) -> Objects.toString(row.get(nameKey), ""))
                .thenComparing(row -> (LocalDateTime) row.get("txn_date"))
                .thenComparingInt(row -> row.get("sort_order") instanceof Number n ? n.intValue() : 0)
                .thenComparingInt(row -> row.get("seq_id") instanceof Number n ? n.intValue() : 0)
                .thenComparing(row -> Objects.toString(row.get("entry_type"), ""))
                .thenComparing(row -> Objects.toString(row.get("reference_no"), "")));
        return rows;
    }

    private Map<String, Object> buildOpeningLedgerRow(String nameKey,
                                                      Object entityName,
                                                      String balanceKey,
                                                      BigDecimal balance,
                                                      String openingLabel,
                                                      LocalDateTime openingTimestamp) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put(nameKey, entityName);
        row.put("txn_date", openingTimestamp);
        row.put("entry_type", openingLabel);
        row.put("reference_no", "OPENING");
        row.put("debit", BigDecimal.ZERO);
        row.put("credit", BigDecimal.ZERO);
        row.put("sort_order", 0);
        row.put("seq_id", 0);
        row.put(balanceKey, balance);
        return row;
    }

    private String resolveEntityName(List<Map<String, Object>> transactions, String idKey, String nameKey, int entityId) {
        for (Map<String, Object> txn : transactions) {
            if (((Number) txn.get(idKey)).intValue() == entityId) {
                return Objects.toString(txn.get(nameKey), "");
            }
        }
        return "";
    }

    private String buildLedgerKey(String itemName, String batchNo, String variantName) {
        return itemName + "||" + batchNo + "||" + (variantName == null ? "-" : variantName);
    }

    private String[] splitLedgerKey(String key) {
        String[] parts = key.split("\\|\\|", 3);
        if (parts.length == 3) {
            return parts;
        }
        if (parts.length == 2) {
            return new String[]{parts[0], parts[1], "-"};
        }
        return new String[]{key, "-", "-"};
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return BigDecimal.valueOf(((Number) value).doubleValue()).setScale(2, RoundingMode.HALF_UP);
        }
        if (value == null) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    public List<Map<String, Object>> getPartyGstLedger(int customerId, LocalDate start, LocalDate end) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT invoice_no as doc_no, invoice_date as doc_date, 'SALE' as type, " +
                "taxable_amount, cgst_amount, sgst_amount, igst_amount, net_amount " +
                "FROM sales_invoice WHERE customer_id = ? AND tenant_id = ? AND invoice_date >= ? AND invoice_date <= ? " +
                "UNION ALL " +
                "SELECT sr.return_no as doc_no, sr.return_date as doc_date, 'RETURN' as type, " +
                "-COALESCE(SUM(sri.taxable_value), 0) AS taxable_amount, " +
                "-COALESCE(SUM(sri.cgst_amount), 0) AS cgst_amount, " +
                "-COALESCE(SUM(sri.sgst_amount), 0) AS sgst_amount, " +
                "-COALESCE(SUM(sri.igst_amount), 0) AS igst_amount, " +
                "-COALESCE(SUM(sri.net_amount), 0) AS net_amount " +
                "FROM sales_return sr JOIN sales_return_item sri ON sri.return_id = sr.id AND sri.tenant_id = sr.tenant_id " +
                "JOIN sales_invoice si ON sr.sales_id = si.id AND sr.tenant_id = si.tenant_id " +
                "WHERE si.customer_id = ? AND sr.tenant_id = ? AND sr.return_date >= ? AND sr.return_date <= ? " +
                "GROUP BY sr.return_no, sr.return_date " +
                "ORDER BY doc_date, doc_no";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            int idx = 1;
            ps.setInt(idx++, customerId); ps.setInt(idx++, tenantId); ps.setDate(idx++, java.sql.Date.valueOf(start)); ps.setDate(idx++, java.sql.Date.valueOf(end));
            ps.setInt(idx++, customerId); ps.setInt(idx++, tenantId); ps.setDate(idx++, java.sql.Date.valueOf(start)); ps.setDate(idx++, java.sql.Date.valueOf(end));
            
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new HashMap<>();
                    row.put("doc_no", rs.getString("doc_no"));
                    row.put("doc_date", rs.getDate("doc_date").toLocalDate());
                    row.put("type", rs.getString("type"));
                    row.put("taxable", rs.getBigDecimal("taxable_amount"));
                    row.put("cgst", rs.getBigDecimal("cgst_amount"));
                    row.put("sgst", rs.getBigDecimal("sgst_amount"));
                    row.put("igst", rs.getBigDecimal("igst_amount"));
                    row.put("net", rs.getBigDecimal("net_amount"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating party GST ledger", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getStateWiseSales(LocalDate start, LocalDate end) {
        List<Map<String, Object>> rows = new ArrayList<>();
        // FIX GAP 2: Net sales returns from state-wise figures so they reconcile with GSTR-1
        String sql = "SELECT pos_state_code," +
                "  SUM(inv_count) AS inv_count, SUM(taxable) AS taxable," +
                "  SUM(igst) AS igst, SUM(cgst) AS cgst, SUM(sgst) AS sgst" +
                " FROM (" +
                "  SELECT pos_state_code, COUNT(*) AS inv_count," +
                "    SUM(COALESCE(taxable_amount, 0)) AS taxable," +
                "    SUM(COALESCE(igst_amount, 0)) AS igst," +
                "    SUM(COALESCE(cgst_amount, 0)) AS cgst," +
                "    SUM(COALESCE(sgst_amount, 0)) AS sgst" +
                "  FROM sales_invoice" +
                "  WHERE tenant_id = ? AND invoice_date >= ? AND invoice_date <= ?" +
                "    AND (status IS NULL OR status != 'Cancelled')" +
                "  GROUP BY pos_state_code" +
                "  UNION ALL" +
                "  SELECT sinv.pos_state_code, 0 AS inv_count," +
                "    -SUM(COALESCE(sri.taxable_value, 0)) AS taxable," +
                "    -SUM(COALESCE(sri.igst_amount, 0)) AS igst," +
                "    -SUM(COALESCE(sri.cgst_amount, 0)) AS cgst," +
                "    -SUM(COALESCE(sri.sgst_amount, 0)) AS sgst" +
                "  FROM sales_return sr" +
                "  JOIN sales_return_item sri ON sr.id = sri.return_id AND sr.tenant_id = sri.tenant_id" +
                "  JOIN sales_invoice sinv ON sr.sales_id = sinv.id AND sinv.tenant_id = sr.tenant_id" +
                "  WHERE sr.tenant_id = ? AND sr.return_date >= ? AND sr.return_date <= ?" +
                "  GROUP BY sinv.pos_state_code" +
                " ) combined" +
                " GROUP BY pos_state_code ORDER BY taxable DESC";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            // Sales invoice params
            ps.setInt(1, tenantId);
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
            // Sales return params
            ps.setInt(4, tenantId);
            ps.setDate(5, java.sql.Date.valueOf(start));
            ps.setDate(6, java.sql.Date.valueOf(end));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new HashMap<>();
                    row.put("state_code", rs.getString("pos_state_code"));
                    row.put("inv_count", rs.getInt("inv_count"));
                    row.put("taxable", rs.getBigDecimal("taxable"));
                    row.put("igst", rs.getBigDecimal("igst"));
                    row.put("cgst", rs.getBigDecimal("cgst"));
                    row.put("sgst", rs.getBigDecimal("sgst"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating state-wise sales report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getAuditTrailReport(LocalDate start, LocalDate end) {
        List<Map<String, Object>> rows = new ArrayList<>();
        // ── Archival-Safe Query ───────────────────────────────────────────────────────
        // YearEndDAO moves rows from audit_log → audit_log_archive during year-end close.
        // UNION ALL across both tables ensures historical audit records are never omitted,
        // satisfying Companies Act 2013 §128 ("true and fair" complete books) and the
        // SHA-256 hash-chain audit completeness requirement.
        String branchSql = "SELECT created_at AS timestamp, username AS user, action, " +
                "table_name AS entity, record_id AS entity_id, " +
                "old_values AS old_value, new_values AS new_value " +
                "FROM %s " +
                "WHERE tenant_id = ? AND created_at >= ? AND created_at <= ?";
        String sql = "(" + String.format(branchSql, "audit_log") + ") " +
                     "UNION ALL " +
                     "(" + String.format(branchSql, "audit_log_archive") + ") " +
                     "ORDER BY timestamp DESC";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            java.sql.Timestamp tsStart = java.sql.Timestamp.valueOf(start.atStartOfDay());
            java.sql.Timestamp tsEnd   = java.sql.Timestamp.valueOf(end.atTime(23, 59, 59));
            // Bind for audit_log branch
            ps.setInt(1, tenantId);
            ps.setTimestamp(2, tsStart);
            ps.setTimestamp(3, tsEnd);
            // Bind for audit_log_archive branch
            ps.setInt(4, tenantId);
            ps.setTimestamp(5, tsStart);
            ps.setTimestamp(6, tsEnd);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new HashMap<>();
                    row.put("timestamp", rs.getTimestamp("timestamp").toLocalDateTime());
                    row.put("user", rs.getString("user"));
                    row.put("action", rs.getString("action"));
                    row.put("entity", rs.getString("entity"));
                    row.put("entity_id", rs.getString("entity_id"));
                    row.put("old_value", rs.getString("old_value"));
                    row.put("new_value", rs.getString("new_value"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating audit trail report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getPromotionPerformanceReport(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "WITH promo_lines AS (" +
                "  SELECT " +
                "    COALESCE(NULLIF(TRIM(si.promotion_name), ''), po.name, 'Scheme / Bundle Offer') AS offer_name, " +
                "    COALESCE(po.offer_type, CASE WHEN COALESCE(si.free_quantity, 0) > 0 THEN 'FREE_QTY_SCHEME' " +
                "      WHEN COALESCE(si.flat_discount, 0) > 0 THEN 'FLAT_DISCOUNT' ELSE 'SCHEME_DISCOUNT' END) AS offer_type, " +
                "    sinv.id AS invoice_id, " +
                "    CASE WHEN COALESCE(si.unit_ratio, 1) >= 100 " +
                "      THEN ((COALESCE(si.quantity, 0) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0))::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0) " +
                "      ELSE COALESCE(si.quantity, 0) + (COALESCE(si.loose_quantity, 0)::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0)) END AS paid_qty, " +
                "    COALESCE(si.free_quantity, 0) AS free_qty, " +
                "    COALESCE(si.free_quantity, 0) * COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), " +
                "      (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), " +
                "      (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), 0) AS free_stock_cost, " +
                "    COALESCE(NULLIF(si.promotion_discount_amount, 0), " +
                "      CASE WHEN COALESCE(si.scheme_discount_percent, 0) > 0 OR COALESCE(si.flat_discount, 0) > 0 THEN COALESCE(si.discount_amount, 0) ELSE 0 END, 0) AS promo_savings, " +
                "    COALESCE(si.net_amount, 0) AS net_amount " +
                "  FROM sales_item si " +
                "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "  LEFT JOIN promotion_offer po ON si.promotion_offer_id = po.id AND po.tenant_id = si.tenant_id " +
                "  WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "    AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "    AND (si.promotion_offer_id IS NOT NULL OR COALESCE(si.scheme_discount_percent, 0) > 0 " +
                "         OR COALESCE(si.flat_discount, 0) > 0 OR COALESCE(si.free_quantity, 0) > 0 " +
                "         OR COALESCE(si.promotion_discount_amount, 0) > 0) " +
                ") " +
                "SELECT offer_name, offer_type, COUNT(DISTINCT invoice_id) AS bill_count, " +
                "  ROUND(SUM(paid_qty), 2) AS paid_qty, SUM(free_qty) AS free_qty, " +
                "  ROUND(SUM(free_stock_cost), 2) AS free_stock_cost, " +
                "  ROUND(SUM(promo_savings), 2) AS promo_savings, " +
                "  ROUND(SUM(net_amount), 2) AS net_revenue " +
                "FROM promo_lines " +
                "GROUP BY offer_name, offer_type " +
                "ORDER BY net_revenue DESC, promo_savings DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("offer_name", JdbcUtil.safeGetString(rs, "offer_name"));
                    row.put("offer_type", JdbcUtil.safeGetString(rs, "offer_type"));
                    row.put("bill_count", JdbcUtil.safeGetInt(rs, "bill_count"));
                    row.put("paid_qty", JdbcUtil.safeGetBigDecimal(rs, "paid_qty"));
                    row.put("free_qty", JdbcUtil.safeGetBigDecimal(rs, "free_qty"));
                    row.put("free_stock_cost", JdbcUtil.safeGetBigDecimal(rs, "free_stock_cost"));
                    row.put("promo_savings", JdbcUtil.safeGetBigDecimal(rs, "promo_savings"));
                    row.put("net_revenue", JdbcUtil.safeGetBigDecimal(rs, "net_revenue"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating promotion performance report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getSalesDiscountAndFreeReport(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT " +
                "  DATE(sinv.invoice_date) AS report_date, " +
                "  sinv.invoice_no, " +
                "  COALESCE(NULLIF(TRIM(c.name), ''), 'Walk-in') AS customer_name, " +
                "  COALESCE(NULLIF(TRIM(i.name), ''), 'Item') AS item_name, " +
                "  COALESCE(NULLIF(TRIM(si.promotion_name), ''), CASE WHEN COALESCE(si.free_quantity, 0) > 0 OR COALESCE(si.scheme_discount_percent, 0) > 0 OR COALESCE(si.flat_discount, 0) > 0 THEN 'Offer / Scheme' ELSE 'Manual / Cash Disc' END) AS offer_name, " +
                "  ROUND(CASE WHEN COALESCE(si.unit_ratio, 1) >= 100 " +
                "    THEN ((COALESCE(si.quantity, 0) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0))::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0) " +
                "    ELSE COALESCE(si.quantity, 0) + (COALESCE(si.loose_quantity, 0)::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0)) END, 2) AS paid_qty, " +
                "  COALESCE(si.free_quantity, 0) AS free_qty, " +
                "  COALESCE(si.scheme_discount_percent, 0) AS scheme_pct, " +
                "  ROUND(COALESCE(si.discount_amount, 0), 2) AS discount_amount, " +
                "  ROUND(COALESCE(si.net_amount, 0), 2) AS net_amount " +
                "FROM sales_item si " +
                "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                "LEFT JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "  AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "  AND (COALESCE(si.discount_amount, 0) > 0 OR COALESCE(si.free_quantity, 0) > 0 OR COALESCE(si.scheme_discount_percent, 0) > 0 OR COALESCE(si.flat_discount, 0) > 0) " +
                "ORDER BY sinv.invoice_date DESC, sinv.invoice_no DESC, si.id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
                    row.put("customer_name", JdbcUtil.safeGetString(rs, "customer_name"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("offer_name", JdbcUtil.safeGetString(rs, "offer_name"));
                    row.put("paid_qty", JdbcUtil.safeGetBigDecimal(rs, "paid_qty"));
                    row.put("free_qty", JdbcUtil.safeGetBigDecimal(rs, "free_qty"));
                    row.put("scheme_pct", JdbcUtil.safeGetBigDecimal(rs, "scheme_pct"));
                    row.put("discount_amount", JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    row.put("net_amount", JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating sales discount and freebie audit report", e);
        }
        return rows;
    }
}
