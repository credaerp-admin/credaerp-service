package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.GstPeriodUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public class Gst2bImportDAO {
    private static final Logger logger = LoggerFactory.getLogger(Gst2bImportDAO.class);

    public void saveImportBatch(List<Map<String, Object>> records) {
        String sql = "INSERT INTO gst_2b_import (tenant_id, gstin, supplier_gstin, invoice_no, invoice_date, " +
                "taxable_value, cgst, sgst, igst, source_json) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            
            int tenantId = TenantContext.getCurrentTenantId();
            
            for (Map<String, Object> record : records) {
                int idx = 1;
                ps.setInt(idx++, tenantId);
                ps.setString(idx++, (String) record.get("gstin"));
                ps.setString(idx++, (String) record.get("supplier_gstin"));
                ps.setString(idx++, (String) record.get("invoice_no"));
                ps.setDate(idx++, Date.valueOf((LocalDate) record.get("invoice_date")));
                ps.setBigDecimal(idx++, (BigDecimal) record.get("taxable_value"));
                ps.setBigDecimal(idx++, (BigDecimal) record.get("cgst"));
                ps.setBigDecimal(idx++, (BigDecimal) record.get("sgst"));
                ps.setBigDecimal(idx++, (BigDecimal) record.get("igst"));
                ps.setString(idx++, (String) record.get("source_json"));
                ps.addBatch();
            }
            ps.executeBatch();
        } catch (SQLException e) {
            logger.error("Failed to save GSTR-2B import batch", e);
        }
    }

    public void deleteByPeriod(String taxPeriod) {
        String sql;
        boolean ranged = taxPeriod != null && (GstPeriodUtil.isQuarter(taxPeriod) || GstPeriodUtil.isFinancialYear(taxPeriod));
        if (ranged) {
            sql = "DELETE FROM gst_2b_import WHERE tenant_id = ? AND invoice_date >= ? AND invoice_date <= ?";
        } else {
            sql = "DELETE FROM gst_2b_import WHERE tenant_id = ? AND TO_CHAR(invoice_date, 'YYYY-MM') = ?";
        }
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            if (ranged) {
                GstPeriodUtil.DateRange range = GstPeriodUtil.parseRange(taxPeriod);
                ps.setDate(2, Date.valueOf(range.start()));
                ps.setDate(3, Date.valueOf(range.end()));
            } else {
                ps.setString(2, taxPeriod);
            }
            ps.executeUpdate();
            logger.info("Cleared existing GSTR-2B imports for period: {}", taxPeriod);
        } catch (SQLException e) {
            logger.error("Failed to clear existing GSTR-2B imports for period: {}", taxPeriod, e);
        }
    }
    public java.util.Map<String, BigDecimal> getImportTotals(String taxPeriod) {
        if (taxPeriod != null && (GstPeriodUtil.isQuarter(taxPeriod) || GstPeriodUtil.isFinancialYear(taxPeriod))) {
            GstPeriodUtil.DateRange range = GstPeriodUtil.parseRange(taxPeriod);
            return getImportTotals(range.start(), range.end());
        }
        if (taxPeriod != null && taxPeriod.length() == 6 && taxPeriod.startsWith("20")) {
            taxPeriod = taxPeriod.substring(0, 4) + "-" + taxPeriod.substring(4, 6);
        }
        java.util.Map<String, BigDecimal> totals = new java.util.HashMap<>();
        totals.put("taxable_value", BigDecimal.ZERO);
        totals.put("total_tax", BigDecimal.ZERO);
        
        // Use DISTINCT ON to match reconciliation UI logic (prevents double counting if same invoice appears multiple times in imports)
        String sql = "SELECT SUM(txval) as txval, SUM(tax) as tax FROM (" +
                "  SELECT DISTINCT ON (supplier_gstin, invoice_no) " +
                "         taxable_value as txval, (COALESCE(cgst,0) + COALESCE(sgst,0) + COALESCE(igst,0)) as tax " +
                "  FROM gst_2b_import " +
                "  WHERE tenant_id = ? AND TO_CHAR(invoice_date, 'YYYY-MM') = ? " +
                "  ORDER BY supplier_gstin, invoice_no, id DESC" +
                ") t";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, taxPeriod);
            
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal txval = rs.getBigDecimal("txval");
                    BigDecimal tax = rs.getBigDecimal("tax");
                    if (txval != null) totals.put("taxable_value", txval);
                    if (tax != null) totals.put("total_tax", tax);
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to fetch GSTR-2B import totals", e);
        }
        return totals;
    }

    public java.util.Map<String, BigDecimal> getImportTotals(LocalDate start, LocalDate end) {
        java.util.Map<String, BigDecimal> totals = new java.util.HashMap<>();
        totals.put("taxable_value", BigDecimal.ZERO);
        totals.put("total_tax", BigDecimal.ZERO);

        String sql = "SELECT SUM(txval) as txval, SUM(tax) as tax FROM (" +
                "  SELECT DISTINCT ON (supplier_gstin, invoice_no) " +
                "         taxable_value as txval, (COALESCE(cgst,0) + COALESCE(sgst,0) + COALESCE(igst,0)) as tax " +
                "  FROM gst_2b_import " +
                "  WHERE tenant_id = ? AND invoice_date >= ? AND invoice_date <= ? " +
                "  ORDER BY supplier_gstin, invoice_no, id DESC" +
                ") t";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));

            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal txval = rs.getBigDecimal("txval");
                    BigDecimal tax = rs.getBigDecimal("tax");
                    if (txval != null) totals.put("taxable_value", txval);
                    if (tax != null) totals.put("total_tax", tax);
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to fetch GSTR-2B import totals for range {} to {}", start, end, e);
        }
        return totals;
    }
}
