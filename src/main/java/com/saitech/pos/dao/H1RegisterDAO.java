package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * DAO for Schedule H1 Register Report.
 * Reads from immutable compliance registers captured at sale time.
 */
public class H1RegisterDAO {
    private static final Logger logger = LoggerFactory.getLogger(H1RegisterDAO.class);

    /**
     * Get Schedule H1 dispensing records for a date range.
     * Uses the immutable H1 register instead of reconstructing from invoices.
     */
    public List<Map<String, Object>> getH1Records(LocalDateTime startDate, LocalDateTime endDate) {
        return getH1RecordsPage(startDate, endDate, 0, Integer.MAX_VALUE);
    }

    public int getH1RecordsCount(LocalDateTime startDate, LocalDateTime endDate) {
        String sql = "SELECT COUNT(*) FROM h1_dispensing_register WHERE dispensed_at BETWEEN ? AND ? AND record_status = 'Active' AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate));
            ps.setTimestamp(2, Timestamp.valueOf(endDate));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting H1 records", e);
        }
        return 0;
    }

    public List<Map<String, Object>> getH1RecordsPage(LocalDateTime startDate, LocalDateTime endDate, int offset, int limit) {
        List<Map<String, Object>> records = new ArrayList<>();
        
        String sql = "SELECT " +
                "    h1.dispensed_at AS invoice_date, " +
                "    si.invoice_no, " +
                "    h1.item_name, " +
                "    'H1' AS schedule_name, " +
                "    h1.batch_no, " +
                "    h1.quantity, " +
                "    h1.customer_name, " +
                "    h1.customer_phone, " +
                "    h1.customer_address, " +
                "    h1.doctor_name, " +
                "    i.net_content, " +
                "    u.full_name AS dispensed_by " +
                "FROM h1_dispensing_register h1 " +
                "LEFT JOIN sales_invoice si ON h1.sale_invoice_id = si.id AND si.tenant_id = h1.tenant_id " +
                "LEFT JOIN item i ON h1.item_id = i.id AND i.tenant_id = h1.tenant_id " +
                "LEFT JOIN app_user u ON h1.dispensed_by = u.id AND u.tenant_id = h1.tenant_id " +
                "WHERE h1.dispensed_at BETWEEN ? AND ? " +
                "  AND h1.record_status = 'Active' " +
                "  AND h1.tenant_id = ? " +
                "ORDER BY h1.dispensed_at DESC LIMIT ? OFFSET ?";

        try (Connection conn = DatabaseUtil.getConnection();
            PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate));
            ps.setTimestamp(2, Timestamp.valueOf(endDate));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, limit);
            ps.setInt(5, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> record = new HashMap<>();
                    record.put("invoice_date", JdbcUtil.safeGetLocalDateTime(rs, "invoice_date"));
                    record.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
                    record.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    record.put("schedule_name", JdbcUtil.safeGetString(rs, "schedule_name"));
                    record.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    record.put("quantity", JdbcUtil.safeGetInt(rs, "quantity"));
                    record.put("customer_name", JdbcUtil.safeGetString(rs, "customer_name"));
                    record.put("customer_phone", JdbcUtil.safeGetString(rs, "customer_phone"));
                    record.put("customer_address", JdbcUtil.safeGetString(rs, "customer_address"));
                    record.put("doctor_name", JdbcUtil.safeGetString(rs, "doctor_name"));
                    record.put("net_content", JdbcUtil.safeGetString(rs, "net_content"));
                    record.put("dispensed_by", JdbcUtil.safeGetString(rs, "dispensed_by"));
                    records.add(record);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching H1 register records", e);
        }
        return records;
    }

    /**
     * Get Narcotics (Schedule X) dispensing records for a date range.
     */
    public List<Map<String, Object>> getNarcoticsRecords(LocalDateTime startDate, LocalDateTime endDate) {
        return getNarcoticsRecordsPage(startDate, endDate, 0, Integer.MAX_VALUE);
    }

    public int getNarcoticsRecordsCount(LocalDateTime startDate, LocalDateTime endDate) {
        String sql = "SELECT COUNT(*) FROM narcotics_register WHERE dispensed_at BETWEEN ? AND ? AND record_status = 'Active' AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate));
            ps.setTimestamp(2, Timestamp.valueOf(endDate));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting narcotics records", e);
        }
        return 0;
    }

    public List<Map<String, Object>> getNarcoticsRecordsPage(LocalDateTime startDate, LocalDateTime endDate, int offset, int limit) {
        List<Map<String, Object>> records = new ArrayList<>();

        String sql = "SELECT " +
                "    nr.dispensed_at, " +
                "    nr.item_name, " +
                "    nr.batch_no, " +
                "    nr.quantity, " +
                "    nr.customer_name, " +
                "    nr.customer_address, " +
                "    nr.doctor_name, " +
                "    nr.doctor_registration_no, " +
                "    nr.prescription_date, " +
                "    i.net_content, " +
                "    u.full_name AS dispensed_by, " +
                "    si.invoice_no " +
                "FROM narcotics_register nr " +
                "LEFT JOIN item i ON nr.item_id = i.id AND i.tenant_id = nr.tenant_id " +
                "LEFT JOIN app_user u ON nr.dispensed_by = u.id AND u.tenant_id = nr.tenant_id " +
                "LEFT JOIN sales_invoice si ON nr.sale_invoice_id = si.id AND si.tenant_id = nr.tenant_id " +
                "WHERE nr.dispensed_at BETWEEN ? AND ? AND nr.tenant_id = ? AND nr.record_status = 'Active' " +
                "ORDER BY nr.dispensed_at DESC LIMIT ? OFFSET ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate));
            ps.setTimestamp(2, Timestamp.valueOf(endDate));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, limit);
            ps.setInt(5, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> record = new HashMap<>();
                    record.put("dispensed_at", JdbcUtil.safeGetLocalDateTime(rs, "dispensed_at"));
                    record.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    record.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    record.put("quantity", JdbcUtil.safeGetInt(rs, "quantity"));
                    record.put("customer_name", JdbcUtil.safeGetString(rs, "customer_name"));
                    record.put("customer_address", JdbcUtil.safeGetString(rs, "customer_address"));
                    record.put("doctor_name", JdbcUtil.safeGetString(rs, "doctor_name"));
                    record.put("doctor_registration_no", JdbcUtil.safeGetString(rs, "doctor_registration_no"));
                    record.put("prescription_date", JdbcUtil.safeGetLocalDate(rs, "prescription_date"));
                    record.put("dispensed_by", JdbcUtil.safeGetString(rs, "dispensed_by"));
                    record.put("net_content", JdbcUtil.safeGetString(rs, "net_content"));
                    record.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
                    records.add(record);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching narcotics register records", e);
        }
        return records;
    }
}
