package com.saitech.pos.dao;

import com.saitech.pos.model.HeldSale;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SalePaymentUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class HeldSaleDAO {
    private static final Logger logger = LoggerFactory.getLogger(HeldSaleDAO.class);

    public String saveHeldSale(HeldSale heldSale) {
        if (heldSale == null || heldSale.getItems() == null || heldSale.getItems().isEmpty()) {
            throw new IllegalArgumentException("Cannot hold an empty bill.");
        }

        Connection conn = null;
        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false);

            int tenantId = TenantContext.getCurrentTenantId();
            String holdNo = heldSale.getHoldNo();
            if (holdNo == null || holdNo.isBlank()) {
                holdNo = generateHoldNo();
            }

            String saleSql = "INSERT INTO held_sale (hold_no, customer_id, customer_name, customer_phone, doctor_name, payment_mode, " +
                    "applied_credit_note_no, applied_credit_amount, item_count, total_amount, notes, created_by, tenant_id, held_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            int heldSaleId;
            try (PreparedStatement ps = conn.prepareStatement(saleSql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, holdNo);
                ps.setObject(2, heldSale.getCustomerId() > 0 ? heldSale.getCustomerId() : null);
                ps.setString(3, heldSale.getCustomerName());
                ps.setString(4, heldSale.getCustomerPhone());
                ps.setString(5, heldSale.getDoctorName());
                ps.setString(6, heldSale.getPaymentMode() != null ? heldSale.getPaymentMode() : "Cash");
                ps.setString(7, heldSale.getAppliedCreditNoteNo());
                ps.setBigDecimal(8, zero(heldSale.getAppliedCreditAmount()));
                ps.setInt(9, heldSale.getItemCount());
                ps.setBigDecimal(10, zero(heldSale.getTotalAmount()));
                ps.setString(11, heldSale.getNotes());
                ps.setObject(12, SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null);
                ps.setInt(13, tenantId);
                ps.setTimestamp(14, Timestamp.valueOf(LocalDateTime.now()));
                ps.executeUpdate();

                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (!rs.next()) {
                        throw new SQLException("Failed to create held sale header.");
                    }
                    heldSaleId = rs.getInt(1);
                }
            }

            String itemSql = "INSERT INTO held_sale_item (held_sale_id, item_id, item_name, generic_name, batch_no, hsn_code, expiry_date, quantity, mrp, " +
                    "item_price, discount_percent, discount_amount, taxable_value, tax_percent, cgst_amount, sgst_amount, tax_amount, net_amount, purchase_rate, tenant_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            try (PreparedStatement psItem = conn.prepareStatement(itemSql)) {
                for (SaleItem item : heldSale.getItems()) {
                    psItem.setInt(1, heldSaleId);
                    psItem.setInt(2, item.getItemId());
                    psItem.setString(3, item.getItemName());
                    psItem.setString(4, item.getGenericName());
                    psItem.setString(5, item.getBatchNo());
                    psItem.setString(6, item.getHsnCode());
                    psItem.setDate(7, item.getExpiryDate() != null ? Date.valueOf(item.getExpiryDate()) : null);
                    psItem.setInt(8, item.getQuantity());
                    psItem.setBigDecimal(9, zero(item.getMrp()));
                    psItem.setBigDecimal(10, zero(item.getItemPrice()));
                    psItem.setBigDecimal(11, zero(item.getDiscountPercent()));
                    psItem.setBigDecimal(12, zero(item.getDiscountAmount()));
                    psItem.setBigDecimal(13, zero(item.getTaxableValue()));
                    psItem.setBigDecimal(14, zero(item.getTaxPercent()));
                    psItem.setBigDecimal(15, zero(item.getCgstAmount()));
                    psItem.setBigDecimal(16, zero(item.getSgstAmount()));
                    psItem.setBigDecimal(17, zero(item.getTaxAmount()));
                    psItem.setBigDecimal(18, zero(item.getNetAmount()));
                    psItem.setBigDecimal(19, zero(item.getPurchaseRate()));
                    psItem.setInt(20, tenantId);
                    psItem.addBatch();
                }
                psItem.executeBatch();
            }

            saveHeldSalePayments(conn, heldSaleId, SalePaymentUtil.normalize(heldSale.getPayments()), tenantId);

            conn.commit();
            heldSale.setId(heldSaleId);
            heldSale.setHoldNo(holdNo);
            return holdNo;
        } catch (SQLException e) {
            rollbackQuietly(conn);
            logger.error("Error saving held sale", e);
            throw new IllegalStateException("Could not hold the current bill.", e);
        } finally {
            closeQuietly(conn);
        }
    }

    public List<HeldSale> getHeldSales() {
        List<HeldSale> heldSales = new ArrayList<>();
        String sql = "SELECT * FROM held_sale WHERE tenant_id = ? ORDER BY held_at DESC";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    heldSales.add(mapHeader(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading held sales", e);
        }
        return heldSales;
    }

    public HeldSale resumeHeldSale(int heldSaleId) {
        Connection conn = null;
        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false);

            HeldSale heldSale = getHeldSaleById(conn, heldSaleId);
            if (heldSale == null) {
                return null;
            }

            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM held_sale WHERE id = ? AND tenant_id = ?")) {
                ps.setInt(1, heldSaleId);
                ps.setInt(2, TenantContext.getCurrentTenantId());
                if (ps.executeUpdate() == 0) {
                    throw new SQLException("Held sale no longer exists.");
                }
            }

            conn.commit();
            return heldSale;
        } catch (SQLException e) {
            rollbackQuietly(conn);
            logger.error("Error resuming held sale {}", heldSaleId, e);
            throw new IllegalStateException("Could not resume the selected held bill.", e);
        } finally {
            closeQuietly(conn);
        }
    }

    private HeldSale getHeldSaleById(Connection conn, int heldSaleId) throws SQLException {
        String saleSql = "SELECT * FROM held_sale WHERE id = ? AND tenant_id = ?";
        HeldSale heldSale = null;
        try (PreparedStatement ps = conn.prepareStatement(saleSql)) {
            ps.setInt(1, heldSaleId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    heldSale = mapHeader(rs);
                }
            }
        }
        if (heldSale == null) {
            return null;
        }

        String itemSql = "SELECT * FROM held_sale_item WHERE held_sale_id = ? ORDER BY id";
        try (PreparedStatement ps = conn.prepareStatement(itemSql)) {
            ps.setInt(1, heldSaleId);
            try (ResultSet rs = ps.executeQuery()) {
                List<SaleItem> items = new ArrayList<>();
                while (rs.next()) {
                    SaleItem item = new SaleItem();
                    item.setItemId(rs.getInt("item_id"));
                    item.setItemName(rs.getString("item_name"));
                    item.setGenericName(rs.getString("generic_name"));
                    item.setBatchNo(rs.getString("batch_no"));
                    item.setHsnCode(rs.getString("hsn_code"));
                    Date expiryDate = rs.getDate("expiry_date");
                    item.setExpiryDate(expiryDate != null ? expiryDate.toLocalDate() : null);
                    item.setQuantity(rs.getInt("quantity"));
                    item.setMrp(zero(rs.getBigDecimal("mrp")));
                    item.setItemPrice(zero(rs.getBigDecimal("item_price")));
                    item.setDiscountPercent(zero(rs.getBigDecimal("discount_percent")));
                    item.setDiscountAmount(zero(rs.getBigDecimal("discount_amount")));
                    item.setTaxableValue(zero(rs.getBigDecimal("taxable_value")));
                    item.setTaxPercent(zero(rs.getBigDecimal("tax_percent")));
                    item.setCgstAmount(zero(rs.getBigDecimal("cgst_amount")));
                    item.setSgstAmount(zero(rs.getBigDecimal("sgst_amount")));
                    item.setTaxAmount(zero(rs.getBigDecimal("tax_amount")));
                    item.setNetAmount(zero(rs.getBigDecimal("net_amount")));
                    item.setPurchaseRate(zero(rs.getBigDecimal("purchase_rate")));
                    items.add(item);
                }
                heldSale.setItems(items);
            }
        }

        heldSale.setPayments(getHeldSalePayments(conn, heldSaleId));

        return heldSale;
    }

    private void saveHeldSalePayments(Connection conn, int heldSaleId, List<SalePayment> payments, int tenantId) throws SQLException {
        if (payments == null || payments.isEmpty()) {
            return;
        }
        String paymentSql = "INSERT INTO held_sale_payment (held_sale_id, line_no, payment_mode, amount, transaction_id, terminal_id, payment_response, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(paymentSql)) {
            int lineNo = 1;
            for (SalePayment payment : payments) {
                ps.setInt(1, heldSaleId);
                ps.setInt(2, lineNo++);
                ps.setString(3, payment.getPaymentMode());
                ps.setBigDecimal(4, zero(payment.getAmount()));
                ps.setString(5, payment.getTransactionId());
                ps.setString(6, payment.getTerminalId());
                ps.setString(7, payment.getPaymentResponse());
                ps.setInt(8, tenantId);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private List<SalePayment> getHeldSalePayments(Connection conn, int heldSaleId) throws SQLException {
        List<SalePayment> payments = new ArrayList<>();
        String sql = "SELECT payment_mode, amount, transaction_id, terminal_id, payment_response " +
                "FROM held_sale_payment WHERE held_sale_id = ? AND tenant_id = ? ORDER BY line_no, id";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, heldSaleId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    payments.add(new SalePayment(
                            rs.getString("payment_mode"),
                            zero(rs.getBigDecimal("amount")),
                            rs.getString("transaction_id"),
                            rs.getString("terminal_id"),
                            rs.getString("payment_response")));
                }
            }
        }
        return payments;
    }

    private HeldSale mapHeader(ResultSet rs) throws SQLException {
        HeldSale heldSale = new HeldSale();
        heldSale.setId(rs.getInt("id"));
        heldSale.setHoldNo(rs.getString("hold_no"));
        heldSale.setCustomerId(rs.getInt("customer_id"));
        heldSale.setCustomerName(rs.getString("customer_name"));
        heldSale.setCustomerPhone(rs.getString("customer_phone"));
        heldSale.setDoctorName(rs.getString("doctor_name"));
        heldSale.setPaymentMode(rs.getString("payment_mode"));
        heldSale.setAppliedCreditNoteNo(rs.getString("applied_credit_note_no"));
        heldSale.setAppliedCreditAmount(zero(rs.getBigDecimal("applied_credit_amount")));
        heldSale.setItemCount(rs.getInt("item_count"));
        heldSale.setTotalAmount(zero(rs.getBigDecimal("total_amount")));
        heldSale.setNotes(rs.getString("notes"));
        heldSale.setCreatedBy(rs.getInt("created_by"));
        Timestamp heldAt = rs.getTimestamp("held_at");
        heldSale.setHeldAt(heldAt != null ? heldAt.toLocalDateTime() : null);
        return heldSale;
    }

    private String generateHoldNo() {
        return "HLD-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"));
    }

    private BigDecimal zero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private void rollbackQuietly(Connection conn) {
        if (conn == null) {
            return;
        }
        try {
            conn.rollback();
        } catch (SQLException e) {
            logger.warn("Rollback failed for held sale", e);
        }
    }

    private void closeQuietly(Connection conn) {
        if (conn == null) {
            return;
        }
        try {
            conn.close();
        } catch (SQLException e) {
            logger.warn("Error closing held sale connection", e);
        }
    }
}
