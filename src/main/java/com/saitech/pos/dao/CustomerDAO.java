package com.saitech.pos.dao;

import com.saitech.pos.model.Customer;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class CustomerDAO {
    private static final Logger logger = LoggerFactory.getLogger(CustomerDAO.class);

    public record OverdueCreditStats(int customerCount, BigDecimal amount, int oldestDays) {
        public static OverdueCreditStats empty() {
            return new OverdueCreditStats(0, BigDecimal.ZERO, 0);
        }
    }

    /**
     * Returns customers with any outstanding due (credit_balance > 0) where the
     * oldest outstanding ledger debit entry is at least graceDays calendar days old.
     *
     * Uses customer.current_balance as the SSOT for the total owed amount — this
     * covers ALL sources (sales invoices, opening-balance entries, manual adjustments).
     * Age is derived from the oldest DEBIT entry in customer_ledger that still
     * contributes to the running balance (i.e., the customer has not fully paid).
     */
    public OverdueCreditStats getOverdueCreditStats(int graceDays) {
        // Compute oldest UNPAID invoice date per customer with current_balance > 0.
        // Using open sales_invoice (balance_amount > 0) avoids false overdue alerts
        // caused by historical paid-off invoices in customer_ledger.
        String sql = "WITH open_oldest AS ("
                + "  SELECT customer_id, MIN(invoice_date::date) AS oldest_open_date "
                + "  FROM sales_invoice "
                + "  WHERE tenant_id = ? AND balance_amount > 0 "
                + "    AND UPPER(COALESCE(status, '')) NOT IN ('CANCELLED', 'VOID') "
                + "  GROUP BY customer_id"
                + "), ledger_oldest AS ("
                + "  SELECT customer_id, MIN(transaction_date) AS oldest_ledger_date "
                + "  FROM customer_ledger "
                + "  WHERE tenant_id = ? AND debit_amount > 0 "
                + "  GROUP BY customer_id"
                + ") "
                + "SELECT COUNT(*) AS customer_count, "
                + "COALESCE(SUM(c.current_balance), 0) AS amount, "
                + "COALESCE(MAX(CURRENT_DATE - COALESCE(oo.oldest_open_date, lo.oldest_ledger_date, c.created_at::date)), 0) AS oldest_days "
                + "FROM customer c "
                + "LEFT JOIN open_oldest oo ON oo.customer_id = c.id "
                + "LEFT JOIN ledger_oldest lo ON lo.customer_id = c.id "
                + "WHERE c.tenant_id = ? AND c.current_balance > 0 "
                + "  AND COALESCE(oo.oldest_open_date, lo.oldest_ledger_date, c.created_at::date) <= CURRENT_DATE - ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.setInt(4, Math.max(0, graceDays));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new OverdueCreditStats(rs.getInt("customer_count"),
                            JdbcUtil.safeGetBigDecimal(rs, "amount"), rs.getInt("oldest_days"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading overdue customer credit statistics", e);
        }
        return OverdueCreditStats.empty();
    }

    private static final String CUSTOMER_SELECT_COLUMNS =
            "id, salutation, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, " +
            "state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, " +
            "current_balance, customer_type, credit_period_days, created_at";

    public List<Customer> getAllCustomers() {
        List<Customer> customers = new ArrayList<>();
        String sql = "SELECT " + CUSTOMER_SELECT_COLUMNS + " FROM customer WHERE tenant_id = ? ORDER BY name";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    customers.add(mapResultSetToCustomer(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in CustomerDAO", e);
        }
        return customers;
    }

    public List<Customer> searchCustomers(String query) {
        return searchCustomers(query, 50);
    }

    public List<Customer> searchCustomers(String query, int limit) {
        List<Customer> customers = new ArrayList<>();
        String sql = "SELECT " + CUSTOMER_SELECT_COLUMNS + " FROM customer WHERE (name ILIKE ? OR phone LIKE ? OR email ILIKE ?) AND tenant_id = ? ORDER BY name LIMIT ?";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + query + "%");
            ps.setString(2, "%" + query + "%");
            ps.setString(3, "%" + query + "%");
            ps.setInt(4, TenantContext.getCurrentTenantId());
            ps.setInt(5, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    customers.add(mapResultSetToCustomer(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in CustomerDAO", e);
        }
        return customers;
    }

    public List<Customer> getCustomersPage(String query, int offset, int limit) {
        List<Customer> customers = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT " + CUSTOMER_SELECT_COLUMNS + " FROM customer WHERE tenant_id = ? ");
        if (query != null && !query.trim().isEmpty()) {
            sql.append("AND (name ILIKE ? OR phone LIKE ? OR email ILIKE ?) ");
        }
        sql.append("ORDER BY name LIMIT ? OFFSET ?");

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            if (query != null && !query.trim().isEmpty()) {
                String q = "%" + query.trim() + "%";
                ps.setString(idx++, q);
                ps.setString(idx++, q);
                ps.setString(idx++, q);
            }
            ps.setInt(idx++, limit);
            ps.setInt(idx++, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    customers.add(mapResultSetToCustomer(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching paginated customers", e);
        }
        return customers;
    }

    public int getCustomerCount(String query) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM customer WHERE tenant_id = ? ");
        if (query != null && !query.trim().isEmpty()) {
            sql.append("AND (name ILIKE ? OR phone LIKE ? OR email ILIKE ?) ");
        }

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            if (query != null && !query.trim().isEmpty()) {
                String q = "%" + query.trim() + "%";
                ps.setString(idx++, q);
                ps.setString(idx++, q);
                ps.setString(idx++, q);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting customers", e);
        }
        return 0;
    }

    public Customer getCustomerById(int id) {
        String sql = "SELECT " + CUSTOMER_SELECT_COLUMNS + " FROM customer WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToCustomer(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in CustomerDAO", e);
        }
        return null;
    }

    public Customer getCustomerByPhone(String phone) {
        String sql = "SELECT " + CUSTOMER_SELECT_COLUMNS + " FROM customer WHERE phone = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, phone);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToCustomer(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in CustomerDAO", e);
        }
        return null;
    }

    /**
     * Finds a customer by digits-only phone identity. This lets assistant bills
     * match existing records even when one side contains +91, spaces or dashes.
     */
    public Customer getCustomerByNormalizedPhone(String phone) {
        String normalized = GstComplianceUtil.cleanPhoneNumber(phone);
        if (normalized.isBlank()) return null;
        String sql = "SELECT " + CUSTOMER_SELECT_COLUMNS
                + " FROM customer WHERE tenant_id = ? "
                + "AND RIGHT(regexp_replace(COALESCE(phone, ''), '[^0-9]', '', 'g'), 10) = ? "
                + "ORDER BY id LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, normalized);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return mapResultSetToCustomer(rs);
            }
        } catch (SQLException e) {
            logger.error("Database error in normalized customer phone lookup", e);
        }
        return null;
    }

    public boolean saveCustomer(Customer customer) {
        if (customer.getId() == 0) {
            return insertCustomer(customer);
        } else {
            return updateCustomer(customer);
        }
    }

    private boolean insertCustomer(Customer customer) {
        if (customer == null || customer.getName() == null || customer.getName().trim().isEmpty()) {
            logger.warn("Validation failed: Customer name cannot be null or empty.");
            return false;
        }
        String normalizedGstin = GstComplianceUtil.normalizeGstin(customer.getGstNo());
        String stateCode = GstComplianceUtil.resolvePlaceOfSupplyStateCode(customer.getStateCode(), normalizedGstin, CompanySettingsDAO.getCachedSettings().getStateCode());
        String registrationType = GstComplianceUtil.resolveRegistrationType(customer.getGstRegistrationType(), normalizedGstin);
        
        String sql = "INSERT INTO customer (salutation, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, customer_type, credit_period_days, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, customer.getSalutation());
            ps.setString(2, customer.getName());
            ps.setString(3, GstComplianceUtil.resolveLegalName(customer.getLegalName(), customer.getName()));
            ps.setString(4, customer.getPhone());
            ps.setString(5, customer.getEmail());
            ps.setString(6, customer.getAddress());
            ps.setString(7, customer.getPincode());
            ps.setString(8, customer.getDoctorName());
            ps.setString(9, normalizedGstin);
            ps.setString(10, stateCode);
            ps.setString(11, registrationType);
            ps.setBigDecimal(12, customer.getCreditLimit() != null ? customer.getCreditLimit() : BigDecimal.ZERO);
            ps.setString(13, customer.getCustomerType() != null ? customer.getCustomerType().toUpperCase() : "RETAIL");
            ps.setInt(14, customer.getCreditPeriodDays());
            ps.setInt(15, TenantContext.getCurrentTenantId());

            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        customer.setId(keys.getInt(1));
                    }
                }
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in CustomerDAO", e);
        }
        return false;
    }

    private boolean updateCustomer(Customer customer) {
        if (customer == null || customer.getId() <= 0 || customer.getName() == null || customer.getName().trim().isEmpty()) {
            logger.warn("Validation failed for update: Customer ID > 0 and name are required.");
            return false;
        }
        String normalizedGstin = GstComplianceUtil.normalizeGstin(customer.getGstNo());
        String stateCode = GstComplianceUtil.resolvePlaceOfSupplyStateCode(customer.getStateCode(), normalizedGstin, CompanySettingsDAO.getCachedSettings().getStateCode());
        String registrationType = GstComplianceUtil.resolveRegistrationType(customer.getGstRegistrationType(), normalizedGstin);

        String sql = "UPDATE customer SET salutation=?, name=?, legal_name=?, phone=?, email=?, address=?, pincode=?, doctor_name=?, gst_no=?, state_code=?, gst_registration_type=?, credit_limit=?, customer_type=?, credit_period_days=? " +
                "WHERE id=? AND tenant_id=?";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, customer.getSalutation());
            ps.setString(2, customer.getName());
            ps.setString(3, GstComplianceUtil.resolveLegalName(customer.getLegalName(), customer.getName()));
            ps.setString(4, customer.getPhone());
            ps.setString(5, customer.getEmail());
            ps.setString(6, customer.getAddress());
            ps.setString(7, customer.getPincode());
            ps.setString(8, customer.getDoctorName());
            ps.setString(9, normalizedGstin);
            ps.setString(10, stateCode);
            ps.setString(11, registrationType);
            ps.setBigDecimal(12, customer.getCreditLimit() != null ? customer.getCreditLimit() : BigDecimal.ZERO);
            ps.setString(13, customer.getCustomerType() != null ? customer.getCustomerType().toUpperCase() : "RETAIL");
            ps.setInt(14, customer.getCreditPeriodDays());
            ps.setInt(15, customer.getId());
            ps.setInt(16, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Database error in CustomerDAO", e);
        }
        return false;
    }

    public boolean deleteCustomer(int id) {
        String sql = "DELETE FROM customer WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Database error in CustomerDAO", e);
        }
        return false;
    }

    /**
     * Calculates customer credit aging breakdown across buckets:
     * - "0-15 Days"
     * - "16-30 Days"
     * - "31-60 Days"
     * - "60+ Days"
     * Returns a linked map of Bucket -> Total Outstanding Amount.
     */
    public java.util.Map<String, BigDecimal> getCreditAgingBreakdown() {
        java.util.Map<String, BigDecimal> agingMap = new java.util.LinkedHashMap<>();
        agingMap.put("0-15 Days", BigDecimal.ZERO);
        agingMap.put("16-30 Days", BigDecimal.ZERO);
        agingMap.put("31-60 Days", BigDecimal.ZERO);
        agingMap.put("60+ Days", BigDecimal.ZERO);

        String sql = "WITH open_inv AS ( " +
                "  SELECT si.customer_id, " +
                "    (CURRENT_DATE - si.invoice_date::date) AS days_old, " +
                "    si.balance_amount AS amt " +
                "  FROM sales_invoice si " +
                "  WHERE si.tenant_id = ? AND si.balance_amount > 0 " +
                "    AND UPPER(COALESCE(si.status, '')) NOT IN ('CANCELLED', 'VOID') " +
                "), open_inv_sum AS ( " +
                "  SELECT customer_id, COALESCE(SUM(amt), 0) AS inv_total FROM open_inv GROUP BY customer_id " +
                "), unlinked AS ( " +
                "  SELECT c.id AS customer_id, " +
                "    GREATEST(COALESCE(c.current_balance, 0) - COALESCE(ois.inv_total, 0), 0) AS amt, " +
                "    COALESCE(CURRENT_DATE - COALESCE((SELECT MIN(cl.transaction_date) FROM customer_ledger cl WHERE cl.customer_id = c.id AND cl.tenant_id = c.tenant_id AND cl.debit_amount > 0), c.created_at::date), 0) AS days_old " +
                "  FROM customer c " +
                "  LEFT JOIN open_inv_sum ois ON ois.customer_id = c.id " +
                "  WHERE c.tenant_id = ? AND c.current_balance > 0 " +
                "), combined AS ( " +
                "  SELECT oi.days_old, oi.amt FROM open_inv oi " +
                "  JOIN customer c ON c.id = oi.customer_id AND c.tenant_id = ? AND c.current_balance > 0 " +
                "  UNION ALL " +
                "  SELECT days_old, amt FROM unlinked WHERE amt > 0 " +
                ") " +
                "SELECT " +
                "  CASE " +
                "    WHEN days_old <= 15 THEN '0-15 Days' " +
                "    WHEN days_old <= 30 THEN '16-30 Days' " +
                "    WHEN days_old <= 60 THEN '31-60 Days' " +
                "    ELSE '60+ Days' " +
                "  END AS age_bucket, " +
                "  COALESCE(SUM(amt), 0) AS bucket_total " +
                "FROM combined " +
                "GROUP BY age_bucket";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String bucket = rs.getString("age_bucket");
                    BigDecimal total = JdbcUtil.safeGetBigDecimal(rs, "bucket_total");
                    if (bucket != null && agingMap.containsKey(bucket)) {
                        agingMap.put(bucket, total != null ? total : BigDecimal.ZERO);
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving credit aging breakdown", e);
        }
        return agingMap;
    }

    private Customer mapResultSetToCustomer(ResultSet rs) throws SQLException {
        Customer customer = new Customer();
        customer.setId(JdbcUtil.safeGetInt(rs, "id"));
        customer.setSalutation(JdbcUtil.safeGetString(rs, "salutation"));
        customer.setName(JdbcUtil.safeGetString(rs, "name"));
        customer.setLegalName(JdbcUtil.safeGetString(rs, "legal_name"));
        customer.setPhone(JdbcUtil.safeGetString(rs, "phone"));
        customer.setEmail(JdbcUtil.safeGetString(rs, "email"));
        customer.setAddress(JdbcUtil.safeGetString(rs, "address"));
        customer.setPincode(JdbcUtil.safeGetString(rs, "pincode"));
        customer.setDoctorName(JdbcUtil.safeGetString(rs, "doctor_name"));
        customer.setGstNo(JdbcUtil.safeGetString(rs, "gst_no"));
        customer.setStateCode(JdbcUtil.safeGetString(rs, "state_code"));
        customer.setGstRegistrationType(JdbcUtil.safeGetString(rs, "gst_registration_type"));
        customer.setCreditLimit(JdbcUtil.safeGetBigDecimal(rs, "credit_limit"));
        customer.setCreditBalance(JdbcUtil.safeGetBigDecimal(rs, "credit_balance"));
        customer.setLoyaltyPoints(JdbcUtil.safeGetInt(rs, "loyalty_points"));
        customer.setCurrentBalance(JdbcUtil.safeGetBigDecimal(rs, "current_balance"));
        customer.setCreatedAt(JdbcUtil.safeGetString(rs, "created_at"));
        try {
            String cType = rs.getString("customer_type");
            customer.setCustomerType(cType != null ? cType : "RETAIL");
        } catch (SQLException ignored) {
            customer.setCustomerType("RETAIL");
        }
        try {
            customer.setCreditPeriodDays(rs.getInt("credit_period_days"));
        } catch (SQLException ignored) {
            customer.setCreditPeriodDays(0);
        }
        return customer;
    }
}
