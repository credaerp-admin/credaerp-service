package com.saitech.pos.dao;

import com.saitech.pos.model.Vendor;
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

public class VendorDAO {
    private static final Logger logger = LoggerFactory.getLogger(VendorDAO.class);

    public List<Vendor> getAllVendors() {
        List<Vendor> vendors = new ArrayList<>();
        String sql = "SELECT id, name, legal_name, contact_person, phone, email, address, gst_no, state_code, gst_registration_type, registration_no, is_registered, opening_balance, outstanding_balance, credit_limit, created_at FROM vendor " +
                     "WHERE tenant_id = ? ORDER BY name";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    vendors.add(mapResultSetToVendor(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in VendorDAO", e);
        }
        return vendors;
    }

    public List<Vendor> searchVendors(String query) {
        return searchVendors(query, 20);
    }

    public List<Vendor> searchVendors(String query, int limit) {
        List<Vendor> vendors = new ArrayList<>();
        String sql = "SELECT id, name, legal_name, contact_person, phone, email, address, gst_no, state_code, gst_registration_type, registration_no, is_registered, opening_balance, outstanding_balance, credit_limit, created_at FROM vendor " +
                "WHERE (name ILIKE ? OR contact_person ILIKE ? OR phone ILIKE ? OR email ILIKE ?) AND tenant_id = ? " +
                "ORDER BY name LIMIT ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + query + "%");
            ps.setString(2, "%" + query + "%");
            ps.setString(3, "%" + query + "%");
            ps.setString(4, "%" + query + "%");
            ps.setInt(5, TenantContext.getCurrentTenantId());
            ps.setInt(6, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    vendors.add(mapResultSetToVendor(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in VendorDAO", e);
        }
        return vendors;
    }

    public List<Vendor> getVendorsPage(String query, int offset, int limit) {
        List<Vendor> vendors = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT id, name, legal_name, contact_person, phone, email, address, gst_no, state_code, gst_registration_type, registration_no, is_registered, opening_balance, outstanding_balance, credit_limit, created_at FROM vendor WHERE tenant_id = ? ");
        if (query != null && !query.trim().isEmpty()) {
            sql.append("AND (name ILIKE ? OR contact_person ILIKE ? OR phone ILIKE ? OR email ILIKE ?) ");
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
                ps.setString(idx++, q);
            }
            ps.setInt(idx++, limit);
            ps.setInt(idx++, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    vendors.add(mapResultSetToVendor(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching paginated vendors", e);
        }
        return vendors;
    }

    public int getVendorCount(String query) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM vendor WHERE tenant_id = ? ");
        if (query != null && !query.trim().isEmpty()) {
            sql.append("AND (name ILIKE ? OR contact_person ILIKE ? OR phone ILIKE ? OR email ILIKE ?) ");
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
                ps.setString(idx++, q);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting vendors", e);
        }
        return 0;
    }

    public Vendor getVendorById(int id) {
        String sql = "SELECT id, name, legal_name, contact_person, phone, email, address, gst_no, state_code, gst_registration_type, registration_no, is_registered, opening_balance, outstanding_balance, credit_limit, created_at FROM vendor " +
                "WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToVendor(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in VendorDAO", e);
        }
        return null;
    }

    public Vendor findByGstin(String gstin) {
        if (gstin == null || gstin.trim().isEmpty()) {
            return null;
        }
        String sql = "SELECT id, name, legal_name, contact_person, phone, email, address, gst_no, state_code, gst_registration_type, registration_no, is_registered, opening_balance, outstanding_balance, credit_limit, created_at FROM vendor " +
                "WHERE UPPER(gst_no) = UPPER(?) AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, gstin.trim());
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToVendor(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error finding vendor by GSTIN", e);
        }
        return null;
    }

    public boolean saveVendor(Vendor vendor) {
        if (vendor.getId() == 0) {
            return insertVendor(vendor);
        } else {
            return updateVendor(vendor);
        }
    }

    private boolean insertVendor(Vendor vendor) {
        String normalizedGstin = GstComplianceUtil.normalizeGstin(vendor.getGstNo());
        String stateCode = GstComplianceUtil.resolvePlaceOfSupplyStateCode(vendor.getStateCode(), normalizedGstin, "");
        String registrationType = GstComplianceUtil.resolveRegistrationType(vendor.getGstRegistrationType(), normalizedGstin);
        boolean isRegistered = List.of(GstComplianceUtil.REGISTRATION_REGISTERED, GstComplianceUtil.REGISTRATION_COMPOSITION, GstComplianceUtil.REGISTRATION_SEZ).contains(registrationType);
        vendor.setRegistered(isRegistered);
        String sql = "INSERT INTO vendor (name, legal_name, contact_person, phone, email, address, gst_no, state_code, gst_registration_type, registration_no, is_registered, opening_balance, credit_limit, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, vendor.getName());
            ps.setString(2, GstComplianceUtil.resolveLegalName(vendor.getLegalName(), vendor.getName()));
            ps.setString(3, vendor.getContactPerson());
            ps.setString(4, vendor.getPhone());
            ps.setString(5, vendor.getEmail());
            ps.setString(6, vendor.getAddress());
            ps.setString(7, normalizedGstin);
            ps.setString(8, stateCode);
            ps.setString(9, registrationType);
            ps.setString(10, vendor.getRegistrationNo());
            ps.setBoolean(11, isRegistered);
            ps.setBigDecimal(12, vendor.getOpeningBalance());
            ps.setBigDecimal(13, vendor.getCreditLimit());
            ps.setInt(14, TenantContext.getCurrentTenantId());

            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        vendor.setId(keys.getInt(1));
                    }
                }
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in VendorDAO", e);
        }
        return false;
    }

    private boolean updateVendor(Vendor vendor) {
        String normalizedGstin = GstComplianceUtil.normalizeGstin(vendor.getGstNo());
        String stateCode = GstComplianceUtil.resolvePlaceOfSupplyStateCode(vendor.getStateCode(), normalizedGstin, "");
        String registrationType = GstComplianceUtil.resolveRegistrationType(vendor.getGstRegistrationType(), normalizedGstin);
        boolean isRegistered = List.of(GstComplianceUtil.REGISTRATION_REGISTERED, GstComplianceUtil.REGISTRATION_COMPOSITION, GstComplianceUtil.REGISTRATION_SEZ).contains(registrationType);
        vendor.setRegistered(isRegistered);
        String sql = "UPDATE vendor SET name=?, legal_name=?, contact_person=?, phone=?, email=?, address=?, gst_no=?, state_code=?, gst_registration_type=?, registration_no=?, is_registered=?, credit_limit=? " +
                "WHERE id=? AND tenant_id=?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, vendor.getName());
            ps.setString(2, GstComplianceUtil.resolveLegalName(vendor.getLegalName(), vendor.getName()));
            ps.setString(3, vendor.getContactPerson());
            ps.setString(4, vendor.getPhone());
            ps.setString(5, vendor.getEmail());
            ps.setString(6, vendor.getAddress());
            ps.setString(7, normalizedGstin);
            ps.setString(8, stateCode);
            ps.setString(9, registrationType);
            ps.setString(10, vendor.getRegistrationNo());
            ps.setBoolean(11, isRegistered);
            ps.setBigDecimal(12, vendor.getCreditLimit());
            ps.setInt(13, vendor.getId());
            ps.setInt(14, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Database error in VendorDAO", e);
        }
        return false;
    }

    public boolean updateOutstandingBalance(int vendorId, java.math.BigDecimal amount) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return updateOutstandingBalance(conn, vendorId, amount);
        } catch (SQLException e) {
            logger.error("Error updating vendor outstanding balance", e);
            return false;
        }
    }

    public boolean updateOutstandingBalance(Connection conn, int vendorId, java.math.BigDecimal amount) throws SQLException {
        String sql = "UPDATE vendor SET outstanding_balance = outstanding_balance + ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, amount);
            ps.setInt(2, vendorId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        }
    }

    public boolean syncOutstandingBalance(Connection conn, int vendorId) throws SQLException {
        // Primary source: Vendor Ledger running balance
        String ledgerQuery = "SELECT running_balance FROM vendor_ledger WHERE vendor_id = ? AND tenant_id = ? " +
                             "ORDER BY transaction_date DESC, id DESC LIMIT 1";
        
        BigDecimal total = null;
        try (PreparedStatement ps = conn.prepareStatement(ledgerQuery)) {
            ps.setInt(1, vendorId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    total = JdbcUtil.safeGetBigDecimal(rs, 1);
                }
            }
        }
        
        // Fallback: If ledger is empty, use the invoice-wise calculation (Legacy)
        if (total == null) {
            String legacyQuery = "SELECT COALESCE(opening_balance, 0) + " +
                           "COALESCE((SELECT SUM(balance_amount) FROM purchase_invoice WHERE vendor_id = ? AND tenant_id = ?), 0) - " +
                           "COALESCE((SELECT SUM(net_amount) FROM purchase_return WHERE vendor_id = ? AND (LOWER(claim_status) IN ('settled', 'closed', 'processed')) AND COALESCE(financial_impact_applied, FALSE) = TRUE AND tenant_id = ?), 0) " +
                           "FROM vendor WHERE id = ? AND tenant_id = ?";
            
            try (PreparedStatement ps = conn.prepareStatement(legacyQuery)) {
                ps.setInt(1, vendorId);
                ps.setInt(2, TenantContext.getCurrentTenantId());
                ps.setInt(3, vendorId);
                ps.setInt(4, TenantContext.getCurrentTenantId());
                ps.setInt(5, vendorId);
                ps.setInt(6, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        total = JdbcUtil.safeGetBigDecimal(rs, 1);
                    }
                }
            }
        }
        
        String update = "UPDATE vendor SET outstanding_balance = ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(update)) {
            ps.setBigDecimal(1, total != null ? total : BigDecimal.ZERO);
            ps.setInt(2, vendorId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        }
    }

    public boolean deleteVendor(int id) {
        String sql = "DELETE FROM vendor WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Database error in VendorDAO", e);
        }
        return false;
    }

    private Vendor mapResultSetToVendor(ResultSet rs) throws SQLException {
        Vendor vendor = new Vendor();
        vendor.setId(JdbcUtil.safeGetInt(rs, "id"));
        vendor.setName(JdbcUtil.safeGetString(rs, "name"));
        vendor.setLegalName(JdbcUtil.safeGetString(rs, "legal_name"));
        vendor.setContactPerson(JdbcUtil.safeGetString(rs, "contact_person"));
        vendor.setPhone(JdbcUtil.safeGetString(rs, "phone"));
        vendor.setEmail(JdbcUtil.safeGetString(rs, "email"));
        vendor.setAddress(JdbcUtil.safeGetString(rs, "address"));
        vendor.setGstNo(JdbcUtil.safeGetString(rs, "gst_no"));
        vendor.setStateCode(JdbcUtil.safeGetString(rs, "state_code"));
        vendor.setGstRegistrationType(JdbcUtil.safeGetString(rs, "gst_registration_type"));
        vendor.setRegistrationNo(JdbcUtil.safeGetString(rs, "registration_no"));
        vendor.setRegistered(JdbcUtil.safeGetBoolean(rs, "is_registered"));
        vendor.setOpeningBalance(JdbcUtil.safeGetBigDecimal(rs, "opening_balance"));
        vendor.setOutstandingBalance(JdbcUtil.safeGetBigDecimal(rs, "outstanding_balance"));
        vendor.setCreditLimit(JdbcUtil.safeGetBigDecimal(rs, "credit_limit"));
        vendor.setCreatedAt(JdbcUtil.safeGetString(rs, "created_at"));
        return vendor;
    }
}
