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
        // Sub-query: for every customer with current_balance > 0, find the date of
        // their oldest ledger debit entry (SALE, OPENING_BALANCE, ADJUSTMENT, etc.)
        // that is at least graceDays calendar days old.
        String sql = "SELECT COUNT(*) AS customer_count, "
                + "COALESCE(SUM(c.current_balance), 0) AS amount, "
                + "COALESCE(MAX(CURRENT_DATE - oldest_debit.oldest_date), 0) AS oldest_days "
                + "FROM customer c "
                + "JOIN ( "
                + "  SELECT customer_id, MIN(transaction_date) AS oldest_date "
                + "  FROM customer_ledger "
                + "  WHERE tenant_id = ? AND debit_amount > 0 "
                + "  AND transaction_date <= CURRENT_DATE - ? "
                + "  GROUP BY customer_id "
                + ") oldest_debit ON oldest_debit.customer_id = c.id "
                + "WHERE c.tenant_id = ? AND c.current_balance > 0";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, Math.max(0, graceDays));
            ps.setInt(3, tenantId);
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

    public List<Customer> getAllCustomers() {
        List<Customer> customers = new ArrayList<>();
        String sql = "SELECT id, salutation, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, current_balance, created_at FROM customer WHERE tenant_id = ? ORDER BY name";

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
        String sql = "SELECT id, salutation, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, current_balance, created_at FROM customer WHERE (name ILIKE ? OR phone LIKE ? OR email ILIKE ?) AND tenant_id = ? ORDER BY name LIMIT ?";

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
        StringBuilder sql = new StringBuilder("SELECT id, salutation, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, current_balance, created_at FROM customer WHERE tenant_id = ? ");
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
        String sql = "SELECT id, salutation, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, current_balance, created_at FROM customer WHERE id = ? AND tenant_id = ?";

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
        String sql = "SELECT id, salutation, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, current_balance, created_at FROM customer WHERE phone = ? AND tenant_id = ?";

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
        
        String sql = "INSERT INTO customer (salutation, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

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
            ps.setInt(13, TenantContext.getCurrentTenantId());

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

        String sql = "UPDATE customer SET salutation=?, name=?, legal_name=?, phone=?, email=?, address=?, pincode=?, doctor_name=?, gst_no=?, state_code=?, gst_registration_type=?, credit_limit=? " +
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
            ps.setInt(13, customer.getId());
            ps.setInt(14, TenantContext.getCurrentTenantId());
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

        String sql = "SELECT " +
                "  CASE " +
                "    WHEN days_old <= 15 THEN '0-15 Days' " +
                "    WHEN days_old <= 30 THEN '16-30 Days' " +
                "    WHEN days_old <= 60 THEN '31-60 Days' " +
                "    ELSE '60+ Days' " +
                "  END AS age_bucket, " +
                "  COALESCE(SUM(current_balance), 0) AS bucket_total " +
                "FROM ( " +
                "  SELECT c.id, c.current_balance, " +
                "    COALESCE(CURRENT_DATE - MIN(l.transaction_date), 0) AS days_old " +
                "  FROM customer c " +
                "  JOIN customer_ledger l ON l.customer_id = c.id AND l.tenant_id = c.tenant_id " +
                "  WHERE c.tenant_id = ? AND c.current_balance > 0 AND l.debit_amount > 0 " +
                "  GROUP BY c.id, c.current_balance " +
                ") sub " +
                "GROUP BY age_bucket";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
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
        return customer;
    }
}
