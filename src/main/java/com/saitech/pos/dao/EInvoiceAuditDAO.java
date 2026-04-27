package com.saitech.pos.dao;

import com.saitech.pos.model.EInvoiceAuditLog;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

public class EInvoiceAuditDAO {
    private static final Logger logger = LoggerFactory.getLogger(EInvoiceAuditDAO.class);

    public void log(EInvoiceAuditLog auditLog) {
        String sql = "INSERT INTO einvoice_audit_log (tenant_id, invoice_id, request_json, response_json, status, error_message) " +
                     "VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setInt(2, auditLog.getInvoiceId());
            ps.setString(3, auditLog.getRequestJson());
            ps.setString(4, auditLog.getResponseJson());
            ps.setString(5, auditLog.getStatus());
            ps.setString(6, auditLog.getErrorMessage());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error logging e-invoice audit", e);
        }
    }
}
