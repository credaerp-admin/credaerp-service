package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.StreamingJdbcTemplate;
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
        String sql = "SELECT COUNT(*) FROM h1_dispensing_register WHERE dispensed_at BETWEEN ? AND ? AND record_status = 'Active' AND drug_schedule_name = 'H1' AND tenant_id = ?";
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
                "    h1.drug_schedule_name AS schedule_name, " +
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
                "  AND h1.drug_schedule_name = 'H1' " +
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
    /**
     * Fetches records from h1_dispensing_register filtered by drug_schedule_name.
     * Use this to separate Schedule H, H1, and X entries for distinct reports.
     */
    public List<Map<String, Object>> getH1RecordsBySchedule(String scheduleName,
            LocalDateTime startDate, LocalDateTime endDate) {
        List<Map<String, Object>> records = new ArrayList<>();
        String sql = "SELECT " +
                "    h1.dispensed_at, h1.event_type, " +
                "    si.invoice_no, " +
                "    h1.item_name, h1.batch_no, " +
                "    h1.drug_schedule_name AS schedule_name, " +
                "    h1.quantity, h1.quantity_net, " +
                "    h1.patient_name, h1.customer_name, h1.customer_phone, h1.customer_address, " +
                "    h1.doctor_name, h1.doctor_registration_no, " +
                "    h1.rx_number, h1.prescription_date, " +
                "    h1.patient_age, h1.patient_gender, " +
                "    h1.audit_ref, h1.retained_until, " +
                "    h1.record_status, h1.void_reason, " +
                "    u.full_name AS dispensed_by " +
                "FROM h1_dispensing_register h1 " +
                "LEFT JOIN sales_invoice si ON h1.sale_invoice_id = si.id AND si.tenant_id = h1.tenant_id " +
                "LEFT JOIN app_user u ON h1.dispensed_by = u.id AND u.tenant_id = h1.tenant_id " +
                "WHERE h1.dispensed_at BETWEEN ? AND ? " +
                "  AND h1.drug_schedule_name = ? " +
                "  AND h1.tenant_id = ? " +
                "ORDER BY h1.dispensed_at ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate));
            ps.setTimestamp(2, Timestamp.valueOf(endDate));
            ps.setString(3, scheduleName != null ? scheduleName.toUpperCase() : "H1");
            ps.setInt(4, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> r = new HashMap<>();
                    r.put("dispensed_at",        JdbcUtil.safeGetLocalDateTime(rs, "dispensed_at"));
                    r.put("event_type",           JdbcUtil.safeGetString(rs, "event_type"));
                    r.put("invoice_no",           JdbcUtil.safeGetString(rs, "invoice_no"));
                    r.put("item_name",            JdbcUtil.safeGetString(rs, "item_name"));
                    r.put("batch_no",             JdbcUtil.safeGetString(rs, "batch_no"));
                    r.put("schedule_name",        JdbcUtil.safeGetString(rs, "schedule_name"));
                    r.put("quantity",             JdbcUtil.safeGetInt(rs, "quantity"));
                    r.put("quantity_net",         JdbcUtil.safeGetInt(rs, "quantity_net"));
                    r.put("patient_name",         JdbcUtil.safeGetString(rs, "patient_name"));
                    r.put("customer_name",        JdbcUtil.safeGetString(rs, "customer_name"));
                    r.put("customer_phone",       JdbcUtil.safeGetString(rs, "customer_phone"));
                    r.put("customer_address",     JdbcUtil.safeGetString(rs, "customer_address"));
                    r.put("doctor_name",          JdbcUtil.safeGetString(rs, "doctor_name"));
                    r.put("doctor_registration_no", JdbcUtil.safeGetString(rs, "doctor_registration_no"));
                    r.put("rx_number",            JdbcUtil.safeGetString(rs, "rx_number"));
                    r.put("prescription_date",   JdbcUtil.safeGetLocalDate(rs, "prescription_date"));
                    r.put("patient_age",          JdbcUtil.safeGetInt(rs, "patient_age"));
                    r.put("patient_gender",       JdbcUtil.safeGetString(rs, "patient_gender"));
                    r.put("audit_ref",            JdbcUtil.safeGetString(rs, "audit_ref"));
                    r.put("retained_until",       JdbcUtil.safeGetLocalDate(rs, "retained_until"));
                    r.put("record_status",        JdbcUtil.safeGetString(rs, "record_status"));
                    r.put("void_reason",          JdbcUtil.safeGetString(rs, "void_reason"));
                    r.put("dispensed_by",         JdbcUtil.safeGetString(rs, "dispensed_by"));
                    records.add(r);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching H1/Schedule records by schedule '{}'", scheduleName, e);
        }
        return records;
    }

    /**
     * Computes the running narcotics balance for a specific item up to asOfDate.
     * Required by Drugs & Cosmetics Rules, 1945 (Rule 65): the narcotics register
     * must show a running opening/closing balance for each controlled substance.
     *
     * Balance = SUM(quantity_net) ordered by dispensed_at ASC.
     * SALE entries add to balance (positive quantity_net).
     * RETURN/VOID entries subtract from balance (negative quantity_net).
     *
     * @param itemId   The item ID of the narcotic substance.
     * @param asOfDate Balance computed as of this date (inclusive).
     * @return Running net balance (units dispensed minus units returned).
     */
    public int getNarcoticsRunningBalance(int itemId, java.time.LocalDate asOfDate) {
        String sql = "SELECT COALESCE(SUM(quantity_net), 0) AS running_balance " +
                "FROM narcotics_register " +
                "WHERE item_id = ? AND tenant_id = ? " +
                "  AND dispensed_at::date <= ? " +
                "  AND record_status != 'Voided'";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.setDate(3, java.sql.Date.valueOf(asOfDate));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt("running_balance");
            }
        } catch (SQLException e) {
            logger.error("Error computing narcotics running balance for itemId={}", itemId, e);
        }
        return 0;
    }

    /**
     * Returns all mandatory legal fields for a date range — for regulatory PDF/CSV export.
     * Covers both h1_dispensing_register (H, H1) and narcotics_register (X) entries.
     * Ordered chronologically as required for inspector presentation.
     */
    public List<Map<String, Object>> getAllScheduleRecordsForExport(LocalDateTime startDate, LocalDateTime endDate) {
        List<Map<String, Object>> records = new ArrayList<>();

        // H/H1 records
        String h1Sql = "SELECT 'H1_REGISTER' AS source, h1.id, h1.dispensed_at, h1.event_type, " +
                "    si.invoice_no, h1.drug_schedule_name AS schedule_name, " +
                "    h1.item_name, h1.batch_no, h1.quantity, h1.quantity_net, " +
                "    COALESCE(h1.patient_name, h1.customer_name) AS patient_name, " +
                "    h1.customer_address AS patient_address, " +
                "    h1.customer_phone, h1.patient_age, h1.patient_gender, " +
                "    h1.doctor_name, h1.doctor_registration_no, " +
                "    CAST(NULL AS TEXT) AS doctor_address, " +
                "    h1.rx_number, h1.prescription_date, " +
                "    h1.audit_ref, h1.retained_until, h1.record_status, " +
                "    u.full_name AS dispensed_by " +
                "FROM h1_dispensing_register h1 " +
                "LEFT JOIN sales_invoice si ON h1.sale_invoice_id = si.id AND si.tenant_id = h1.tenant_id " +
                "LEFT JOIN app_user u ON h1.dispensed_by = u.id AND u.tenant_id = h1.tenant_id " +
                "WHERE h1.dispensed_at BETWEEN ? AND ? AND h1.tenant_id = ?";

        // Narcotics/X records
        String nrSql = "SELECT 'NARCOTICS_REGISTER' AS source, nr.id, nr.dispensed_at, nr.event_type, " +
                "    si.invoice_no, nr.drug_schedule_name AS schedule_name, " +
                "    nr.item_name, nr.batch_no, nr.quantity, nr.quantity_net, " +
                "    COALESCE(nr.patient_name, nr.customer_name) AS patient_name, " +
                "    nr.customer_address AS patient_address, " +
                "    CAST(NULL AS TEXT) AS customer_phone, nr.patient_age, nr.patient_gender, " +
                "    nr.doctor_name, nr.doctor_registration_no, nr.doctor_address, " +
                "    nr.rx_number, nr.prescription_date, " +
                "    nr.audit_ref, nr.retained_until, nr.record_status, " +
                "    u.full_name AS dispensed_by " +
                "FROM narcotics_register nr " +
                "LEFT JOIN sales_invoice si ON nr.sale_invoice_id = si.id AND si.tenant_id = nr.tenant_id " +
                "LEFT JOIN app_user u ON nr.dispensed_by = u.id AND u.tenant_id = nr.tenant_id " +
                "WHERE nr.dispensed_at BETWEEN ? AND ? AND nr.tenant_id = ?";

        for (String sql : new String[]{h1Sql, nrSql}) {
            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setTimestamp(1, Timestamp.valueOf(startDate));
                ps.setTimestamp(2, Timestamp.valueOf(endDate));
                ps.setInt(3, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> r = new HashMap<>();
                        r.put("source",               JdbcUtil.safeGetString(rs, "source"));
                        r.put("dispensed_at",         JdbcUtil.safeGetLocalDateTime(rs, "dispensed_at"));
                        r.put("event_type",           JdbcUtil.safeGetString(rs, "event_type"));
                        r.put("invoice_no",           JdbcUtil.safeGetString(rs, "invoice_no"));
                        r.put("schedule_name",        JdbcUtil.safeGetString(rs, "schedule_name"));
                        r.put("item_name",            JdbcUtil.safeGetString(rs, "item_name"));
                        r.put("batch_no",             JdbcUtil.safeGetString(rs, "batch_no"));
                        r.put("quantity",             JdbcUtil.safeGetInt(rs, "quantity"));
                        r.put("quantity_net",         JdbcUtil.safeGetInt(rs, "quantity_net"));
                        r.put("patient_name",         JdbcUtil.safeGetString(rs, "patient_name"));
                        r.put("patient_address",      JdbcUtil.safeGetString(rs, "patient_address"));
                        r.put("patient_age",          JdbcUtil.safeGetInt(rs, "patient_age"));
                        r.put("patient_gender",       JdbcUtil.safeGetString(rs, "patient_gender"));
                        r.put("doctor_name",          JdbcUtil.safeGetString(rs, "doctor_name"));
                        r.put("doctor_registration_no", JdbcUtil.safeGetString(rs, "doctor_registration_no"));
                        r.put("doctor_address",       JdbcUtil.safeGetString(rs, "doctor_address"));
                        r.put("rx_number",            JdbcUtil.safeGetString(rs, "rx_number"));
                        r.put("prescription_date",   JdbcUtil.safeGetLocalDate(rs, "prescription_date"));
                        r.put("audit_ref",            JdbcUtil.safeGetString(rs, "audit_ref"));
                        r.put("retained_until",       JdbcUtil.safeGetLocalDate(rs, "retained_until"));
                        r.put("record_status",        JdbcUtil.safeGetString(rs, "record_status"));
                        r.put("dispensed_by",         JdbcUtil.safeGetString(rs, "dispensed_by"));
                        records.add(r);
                    }
                }
            } catch (SQLException e) {
                logger.error("Error fetching schedule records for export", e);
            }
        }

        // Sort combined result chronologically
        records.sort((a, b) -> {
            var da = (java.time.LocalDateTime) a.get("dispensed_at");
            var db = (java.time.LocalDateTime) b.get("dispensed_at");
            if (da == null) return 1;
            if (db == null) return -1;
            return da.compareTo(db);
        });
        return records;
    }

    public long streamAllScheduleRecordsForExport(LocalDateTime startDate, LocalDateTime endDate,
                                                  StreamingJdbcTemplate.RowHandler rowHandler) throws Exception {
        String sql = "SELECT * FROM (" +
                "SELECT 'H1_REGISTER' AS source, h1.id, h1.dispensed_at, h1.event_type, " +
                "    si.invoice_no, h1.drug_schedule_name AS schedule_name, " +
                "    h1.item_name, h1.batch_no, h1.quantity, h1.quantity_net, " +
                "    COALESCE(h1.patient_name, h1.customer_name) AS patient_name, " +
                "    h1.customer_address AS patient_address, " +
                "    h1.customer_phone, h1.patient_age, h1.patient_gender, " +
                "    h1.doctor_name, h1.doctor_registration_no, " +
                "    CAST(NULL AS TEXT) AS doctor_address, " +
                "    h1.rx_number, h1.prescription_date, " +
                "    h1.audit_ref, h1.retained_until, h1.record_status, " +
                "    u.full_name AS dispensed_by " +
                "FROM h1_dispensing_register h1 " +
                "LEFT JOIN sales_invoice si ON h1.sale_invoice_id = si.id AND si.tenant_id = h1.tenant_id " +
                "LEFT JOIN app_user u ON h1.dispensed_by = u.id AND u.tenant_id = h1.tenant_id " +
                "WHERE h1.dispensed_at BETWEEN ? AND ? AND h1.tenant_id = ? " +
                "UNION ALL " +
                "SELECT 'NARCOTICS_REGISTER' AS source, nr.id, nr.dispensed_at, nr.event_type, " +
                "    si.invoice_no, nr.drug_schedule_name AS schedule_name, " +
                "    nr.item_name, nr.batch_no, nr.quantity, nr.quantity_net, " +
                "    COALESCE(nr.patient_name, nr.customer_name) AS patient_name, " +
                "    nr.customer_address AS patient_address, " +
                "    CAST(NULL AS VARCHAR) AS customer_phone, nr.patient_age, nr.patient_gender, " +
                "    nr.doctor_name, nr.doctor_registration_no, nr.doctor_address, " +
                "    nr.rx_number, nr.prescription_date, " +
                "    nr.audit_ref, nr.retained_until, nr.record_status, " +
                "    u.full_name AS dispensed_by " +
                "FROM narcotics_register nr " +
                "LEFT JOIN sales_invoice si ON nr.sale_invoice_id = si.id AND si.tenant_id = nr.tenant_id " +
                "LEFT JOIN app_user u ON nr.dispensed_by = u.id AND u.tenant_id = nr.tenant_id " +
                "WHERE nr.dispensed_at BETWEEN ? AND ? AND nr.tenant_id = ? " +
                ") x ORDER BY dispensed_at ASC, source ASC, id ASC";

        int tenantId = TenantContext.getCurrentTenantId();
        return StreamingJdbcTemplate.streamQuery(sql, ps -> {
            ps.setTimestamp(1, Timestamp.valueOf(startDate));
            ps.setTimestamp(2, Timestamp.valueOf(endDate));
            ps.setInt(3, tenantId);
            ps.setTimestamp(4, Timestamp.valueOf(startDate));
            ps.setTimestamp(5, Timestamp.valueOf(endDate));
            ps.setInt(6, tenantId);
        }, rowHandler);
    }
}
