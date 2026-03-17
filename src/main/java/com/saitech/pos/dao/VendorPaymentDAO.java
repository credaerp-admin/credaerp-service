package com.saitech.pos.dao;

import com.saitech.pos.model.VendorPayment;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class VendorPaymentDAO {
    private static final Logger logger = LoggerFactory.getLogger(VendorPaymentDAO.class);
    private VendorDAO vendorDAO = new VendorDAO();

    public boolean savePayment(VendorPayment payment) {
        String sql = "INSERT INTO vendor_payment (vendor_id, payment_date, amount, payment_mode, notes, tenant_id) " +
                     "VALUES (?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, payment.getVendorId());
            ps.setDate(2, Date.valueOf(payment.getPaymentDate()));
            ps.setBigDecimal(3, payment.getAmount());
            ps.setString(4, payment.getPaymentMode());
            ps.setString(5, payment.getNotes());
            ps.setInt(6, TenantContext.getCurrentTenantId());

            int affected = ps.executeUpdate();
            if (affected > 0) {
                ResultSet rs = ps.getGeneratedKeys();
                if (rs.next()) {
                    payment.setId(rs.getInt(1));
                }
                // Update Vendor Outstanding Balance (Payment reduces debt)
                vendorDAO.updateOutstandingBalance(payment.getVendorId(), payment.getAmount().negate());
                return true;
            }
        } catch (SQLException e) {
            logger.error("Error saving vendor payment", e);
        }
        return false;
    }

    public List<VendorPayment> getPaymentsByVendor(int vendorId) {
        List<VendorPayment> payments = new ArrayList<>();
        String sql = "SELECT vp.*, v.name as vendor_name FROM vendor_payment vp " +
                     "JOIN vendor v ON vp.vendor_id = v.id " +
                     "WHERE vp.vendor_id = ? AND vp.tenant_id = ? ORDER BY vp.payment_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, vendorId);
            ps.setInt(2, TenantContext.getCurrentTenantId());

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    payments.add(mapResultSetToPayment(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching vendor payments", e);
        }
        return payments;
    }

    private VendorPayment mapResultSetToPayment(ResultSet rs) throws SQLException {
        VendorPayment vp = new VendorPayment();
        vp.setId(rs.getInt("id"));
        vp.setVendorId(rs.getInt("vendor_id"));
        vp.setVendorName(rs.getString("vendor_name"));
        vp.setPaymentDate(rs.getDate("payment_date").toLocalDate());
        vp.setAmount(rs.getBigDecimal("amount"));
        vp.setPaymentMode(rs.getString("payment_mode"));
        vp.setNotes(rs.getString("notes"));
        vp.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
        vp.setTenantId(rs.getInt("tenant_id"));
        return vp;
    }
}
