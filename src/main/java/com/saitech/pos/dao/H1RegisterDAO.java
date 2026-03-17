package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * DAO for Schedule H1 Register Report.
 * Properly queries using drug_schedule_id JOIN instead of name-based filtering.
 */
public class H1RegisterDAO {
    private static final Logger logger = LoggerFactory.getLogger(H1RegisterDAO.class);

    /**
     * Get Schedule H1 dispensing records for a date range.
     * Joins sales_item → item → drug_schedule to properly filter by schedule.
     */
    public List<Map<String, Object>> getH1Records(LocalDateTime startDate, LocalDateTime endDate) {
        List<Map<String, Object>> records = new ArrayList<>();
        
        String sql = "SELECT " +
                "    si.invoice_date, " +
                "    si.invoice_no, " +
                "    i.name AS item_name, " +
                "    ds.name AS schedule_name, " +
                "    sit.batch_no, " +
                "    sit.quantity, " +
                "    sit.net_amount, " +
                "    c.name AS customer_name, " +
                "    c.phone AS customer_phone, " +
                "    c.address AS customer_address, " +
                "    si.doctor_name, " +
                "    u.full_name AS dispensed_by " +
                "FROM sales_item sit " +
                "JOIN sales_invoice si ON sit.sales_id = si.id " +
                "JOIN item i ON sit.item_id = i.id " +
                "JOIN drug_schedule ds ON i.drug_schedule_id = ds.id " +
                "LEFT JOIN customer c ON si.customer_id = c.id " +
                "LEFT JOIN app_user u ON si.created_by = u.id " +
                "WHERE ds.name = 'H1' " +
                "  AND si.invoice_date BETWEEN ? AND ? " +
                "  AND (si.status IS NULL OR si.status != 'Cancelled') " +
                "  AND si.tenant_id = ? AND sit.tenant_id = ? AND i.tenant_id = ? AND ds.tenant_id = ? " +
                "ORDER BY si.invoice_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate));
            ps.setTimestamp(2, Timestamp.valueOf(endDate));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, TenantContext.getCurrentTenantId());
            ps.setInt(5, TenantContext.getCurrentTenantId());
            ps.setInt(6, TenantContext.getCurrentTenantId());

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> record = new HashMap<>();
                record.put("invoice_date", rs.getTimestamp("invoice_date").toLocalDateTime());
                record.put("invoice_no", rs.getString("invoice_no"));
                record.put("item_name", rs.getString("item_name"));
                record.put("schedule_name", rs.getString("schedule_name"));
                record.put("batch_no", rs.getString("batch_no"));
                record.put("quantity", rs.getInt("quantity"));
                record.put("net_amount", rs.getBigDecimal("net_amount"));
                record.put("customer_name", rs.getString("customer_name"));
                record.put("customer_phone", rs.getString("customer_phone"));
                record.put("customer_address", rs.getString("customer_address"));
                record.put("doctor_name", rs.getString("doctor_name"));
                record.put("dispensed_by", rs.getString("dispensed_by"));
                records.add(record);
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
                "    u.full_name AS dispensed_by, " +
                "    si.invoice_no " +
                "FROM narcotics_register nr " +
                "LEFT JOIN app_user u ON nr.dispensed_by = u.id " +
                "LEFT JOIN sales_invoice si ON nr.sale_invoice_id = si.id " +
                "WHERE nr.dispensed_at BETWEEN ? AND ? AND nr.tenant_id = ? " +
                "ORDER BY nr.dispensed_at DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate));
            ps.setTimestamp(2, Timestamp.valueOf(endDate));
            ps.setInt(3, TenantContext.getCurrentTenantId());

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> record = new HashMap<>();
                record.put("dispensed_at", rs.getTimestamp("dispensed_at").toLocalDateTime());
                record.put("item_name", rs.getString("item_name"));
                record.put("batch_no", rs.getString("batch_no"));
                record.put("quantity", rs.getInt("quantity"));
                record.put("customer_name", rs.getString("customer_name"));
                record.put("customer_address", rs.getString("customer_address"));
                record.put("doctor_name", rs.getString("doctor_name"));
                record.put("doctor_registration_no", rs.getString("doctor_registration_no"));
                record.put("prescription_date", rs.getDate("prescription_date") != null ?
                        rs.getDate("prescription_date").toLocalDate() : null);
                record.put("dispensed_by", rs.getString("dispensed_by"));
                record.put("invoice_no", rs.getString("invoice_no"));
                records.add(record);
            }
        } catch (SQLException e) {
            logger.error("Error fetching narcotics register records", e);
        }
        return records;
    }
}
