package com.saitech.pos.dao;

import com.saitech.pos.model.GstItcLedger;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class GstItcLedgerDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstItcLedgerDAO.class);

    public boolean recordItcEntry(Connection conn, GstItcLedger entry) throws SQLException {
        String sql = "INSERT INTO gst_itc_ledger (tenant_id, purchase_invoice_id, purchase_item_id, tax_period, " +
                "itc_eligibility, taxable_value, cgst_amount, sgst_amount, igst_amount, cess_amount, tax_amount, source_type) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, entry.getPurchaseInvoiceId());
            if (entry.getPurchaseItemId() != null && entry.getPurchaseItemId() > 0) {
                ps.setInt(3, entry.getPurchaseItemId());
            } else {
                ps.setNull(3, java.sql.Types.INTEGER);
            }
            ps.setString(4, entry.getTaxPeriod() != null ? entry.getTaxPeriod() : "");
            ps.setString(5, entry.getItcEligibility() != null ? entry.getItcEligibility() : "ELIGIBLE");
            ps.setBigDecimal(6, entry.getTaxableValue() != null ? entry.getTaxableValue() : BigDecimal.ZERO);
            ps.setBigDecimal(7, entry.getCgstAmount() != null ? entry.getCgstAmount() : BigDecimal.ZERO);
            ps.setBigDecimal(8, entry.getSgstAmount() != null ? entry.getSgstAmount() : BigDecimal.ZERO);
            ps.setBigDecimal(9, entry.getIgstAmount() != null ? entry.getIgstAmount() : BigDecimal.ZERO);
            ps.setBigDecimal(10, entry.getCessAmount() != null ? entry.getCessAmount() : BigDecimal.ZERO);
            ps.setBigDecimal(11, entry.getTaxAmount() != null ? entry.getTaxAmount() : BigDecimal.ZERO);
            ps.setString(12, entry.getSourceType() != null ? entry.getSourceType() : "BOOKS");
            return ps.executeUpdate() > 0;
        }
    }

    public void clearLedgerForInvoice(Connection conn, int purchaseInvoiceId) throws SQLException {
        String sql = "DELETE FROM gst_itc_ledger WHERE purchase_invoice_id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, purchaseInvoiceId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        }
    }

    public Map<String, BigDecimal> getItcSummaryForPeriod(String taxPeriod) {
        Map<String, BigDecimal> summary = new HashMap<>();
        String sql = "SELECT itc_eligibility, " +
                "COALESCE(SUM(taxable_value), 0) AS taxable_value, " +
                "COALESCE(SUM(cgst_amount), 0) AS cgst_amount, " +
                "COALESCE(SUM(sgst_amount), 0) AS sgst_amount, " +
                "COALESCE(SUM(igst_amount), 0) AS igst_amount, " +
                "COALESCE(SUM(cess_amount), 0) AS cess_amount, " +
                "COALESCE(SUM(tax_amount), 0) AS tax_amount " +
                "FROM gst_itc_ledger WHERE tenant_id = ? AND tax_period = ? " +
                "GROUP BY itc_eligibility";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, taxPeriod);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String elig = rs.getString("itc_eligibility");
                    summary.put(elig + "_TAXABLE", rs.getBigDecimal("taxable_value"));
                    summary.put(elig + "_CGST", rs.getBigDecimal("cgst_amount"));
                    summary.put(elig + "_SGST", rs.getBigDecimal("sgst_amount"));
                    summary.put(elig + "_IGST", rs.getBigDecimal("igst_amount"));
                    summary.put(elig + "_CESS", rs.getBigDecimal("cess_amount"));
                    summary.put(elig + "_TAX", rs.getBigDecimal("tax_amount"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching ITC ledger summary for period: {}", taxPeriod, e);
        }
        return summary;
    }
}
