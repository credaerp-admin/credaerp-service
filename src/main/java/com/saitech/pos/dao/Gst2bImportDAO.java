package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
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
}
