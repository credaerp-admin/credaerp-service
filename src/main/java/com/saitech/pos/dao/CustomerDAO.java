package com.saitech.pos.dao;

import com.saitech.pos.model.Customer;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.GstComplianceUtil;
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

    public List<Customer> getAllCustomers() {
        List<Customer> customers = new ArrayList<>();
        String sql = "SELECT id, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, current_balance, created_at FROM customer WHERE tenant_id = ? ORDER BY name";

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
        String sql = "SELECT id, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, current_balance, created_at FROM customer WHERE (name ILIKE ? OR phone LIKE ? OR email ILIKE ?) AND tenant_id = ? ORDER BY name LIMIT ?";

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
        StringBuilder sql = new StringBuilder("SELECT id, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, current_balance, created_at FROM customer WHERE tenant_id = ? ");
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
        String sql = "SELECT id, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, current_balance, created_at FROM customer WHERE id = ? AND tenant_id = ?";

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
        String sql = "SELECT id, name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, credit_balance, loyalty_points, current_balance, created_at FROM customer WHERE phone = ? AND tenant_id = ?";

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
        String stateCode = GstComplianceUtil.resolvePlaceOfSupplyStateCode(customer.getStateCode(), normalizedGstin, "");
        String registrationType = GstComplianceUtil.resolveRegistrationType(customer.getGstRegistrationType(), normalizedGstin);
        
        String sql = "INSERT INTO customer (name, legal_name, phone, email, address, pincode, doctor_name, gst_no, state_code, gst_registration_type, credit_limit, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, customer.getName());
            ps.setString(2, GstComplianceUtil.resolveLegalName(customer.getLegalName(), customer.getName()));
            ps.setString(3, customer.getPhone());
            ps.setString(4, customer.getEmail());
            ps.setString(5, customer.getAddress());
            ps.setString(6, customer.getPincode());
            ps.setString(7, customer.getDoctorName());
            ps.setString(8, normalizedGstin);
            ps.setString(9, stateCode);
            ps.setString(10, registrationType);
            ps.setBigDecimal(11, customer.getCreditLimit() != null ? customer.getCreditLimit() : BigDecimal.ZERO);
            ps.setInt(12, TenantContext.getCurrentTenantId());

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
        String stateCode = GstComplianceUtil.resolvePlaceOfSupplyStateCode(customer.getStateCode(), normalizedGstin, "");
        String registrationType = GstComplianceUtil.resolveRegistrationType(customer.getGstRegistrationType(), normalizedGstin);

        String sql = "UPDATE customer SET name=?, legal_name=?, phone=?, email=?, address=?, pincode=?, doctor_name=?, gst_no=?, state_code=?, gst_registration_type=?, credit_limit=? " +
                "WHERE id=? AND tenant_id=?";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, customer.getName());
            ps.setString(2, GstComplianceUtil.resolveLegalName(customer.getLegalName(), customer.getName()));
            ps.setString(3, customer.getPhone());
            ps.setString(4, customer.getEmail());
            ps.setString(5, customer.getAddress());
            ps.setString(6, customer.getPincode());
            ps.setString(7, customer.getDoctorName());
            ps.setString(8, normalizedGstin);
            ps.setString(9, stateCode);
            ps.setString(10, registrationType);
            ps.setBigDecimal(11, customer.getCreditLimit() != null ? customer.getCreditLimit() : BigDecimal.ZERO);
            ps.setInt(12, customer.getId());
            ps.setInt(13, TenantContext.getCurrentTenantId());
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

    public boolean updateCreditBalance(int customerId, java.math.BigDecimal amount) {
        String sql = "UPDATE customer SET credit_balance = credit_balance + ?, current_balance = current_balance + ? " +
                "WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, amount);
            ps.setBigDecimal(2, amount);
            ps.setInt(3, customerId);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            int affected = ps.executeUpdate();
            if (affected > 0) {
                logger.info("Updated credit balance for customer {} by {}", customerId, amount);
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error updating credit balance for customer: {}", customerId, e);
        }
        return false;
    }

    public boolean syncOutstandingBalance(Connection conn, int customerId) throws SQLException {
        String query = "SELECT " +
                       "COALESCE((SELECT SUM(balance_amount) FROM sales_invoice WHERE customer_id = ? AND status <> 'Cancelled' AND tenant_id = ?), 0) - " +
                       "COALESCE((SELECT SUM(r.redeemable_amount) FROM sales_return r JOIN sales_invoice i ON r.sales_id = i.id WHERE i.customer_id = ? AND r.credit_status = 'Available' AND r.tenant_id = ?), 0) " +
                       "FROM customer WHERE id = ? AND tenant_id = ?";
        
        BigDecimal total = BigDecimal.ZERO;
        try (PreparedStatement ps = conn.prepareStatement(query)) {
            ps.setInt(1, customerId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.setInt(3, customerId);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            ps.setInt(5, customerId);
            ps.setInt(6, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    total = JdbcUtil.safeGetBigDecimal(rs, 1);
                }
            }
        }
        
        String update = "UPDATE customer SET credit_balance = ?, current_balance = ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(update)) {
            BigDecimal finalTotal = (total != null ? total : BigDecimal.ZERO);
            ps.setBigDecimal(1, finalTotal);
            ps.setBigDecimal(2, finalTotal);
            ps.setInt(3, customerId);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        }
    }

    private Customer mapResultSetToCustomer(ResultSet rs) throws SQLException {
        Customer customer = new Customer();
        customer.setId(JdbcUtil.safeGetInt(rs, "id"));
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
