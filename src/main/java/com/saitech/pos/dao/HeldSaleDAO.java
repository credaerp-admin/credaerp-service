package com.saitech.pos.dao;

import com.saitech.pos.model.HeldSale;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.PharmacyQuantityUtil;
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

import static com.saitech.pos.util.SalePaymentUtil.zero;

public class HeldSaleDAO {
    private static final Logger logger = LoggerFactory.getLogger(HeldSaleDAO.class);

    public String saveHeldSale(HeldSale heldSale) {
        if (heldSale == null || heldSale.getItems() == null || heldSale.getItems().isEmpty()) {
            throw new IllegalArgumentException("Cannot hold an empty bill.");
        }

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {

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

            String itemSql = "INSERT INTO held_sale_item (held_sale_id, item_id, batch_id, item_name, generic_name, batch_no, hsn_code, expiry_date, quantity, " +
                    "loose_quantity, unit_ratio, is_loose, free_quantity, mrp, " +
                    "item_price, discount_percent, discount_amount, taxable_value, tax_percent, cgst_amount, sgst_amount, tax_amount, net_amount, purchase_rate, tenant_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            try (PreparedStatement psItem = conn.prepareStatement(itemSql)) {
                for (SaleItem item : heldSale.getItems()) {
                    BigDecimal stockMultiplier = PharmacyQuantityUtil.effectiveStockMultiplier(
                            item.getPackSize(), item.getUnitRatio(), item.getNetContent(), null);
                    item.setUnitRatio(stockMultiplier);
                    psItem.setInt(1, heldSaleId);
                    psItem.setInt(2, item.getItemId());
                    psItem.setObject(3, item.getBatchId() > 0 ? item.getBatchId() : null);
                    psItem.setString(4, item.getItemName());
                    psItem.setString(5, item.getGenericName());
                    psItem.setString(6, item.getBatchNo());
                    psItem.setString(7, item.getHsnCode());
                    psItem.setDate(8, item.getExpiryDate() != null ? Date.valueOf(item.getExpiryDate()) : null);
                    psItem.setInt(9, item.getQuantity());
                    psItem.setInt(10, item.getLooseQuantity());
                    psItem.setBigDecimal(11, stockMultiplier);
                    psItem.setBoolean(12, item.isLoose());
                    psItem.setInt(13, item.getFreeQuantity());
                    psItem.setBigDecimal(14, zero(item.getMrp()));
                    psItem.setBigDecimal(15, zero(item.getItemPrice()));
                    psItem.setBigDecimal(16, zero(item.getDiscountPercent()));
                    psItem.setBigDecimal(17, zero(item.getDiscountAmount()));
                    psItem.setBigDecimal(18, zero(item.getTaxableValue()));
                    psItem.setBigDecimal(19, zero(item.getTaxPercent()));
                    psItem.setBigDecimal(20, zero(item.getCgstAmount()));
                    psItem.setBigDecimal(21, zero(item.getSgstAmount()));
                    psItem.setBigDecimal(22, zero(item.getTaxAmount()));
                    psItem.setBigDecimal(23, zero(item.getNetAmount()));
                    psItem.setBigDecimal(24, zero(item.getPurchaseRate()));
                    psItem.setInt(25, tenantId);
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
                try {
                    conn.rollback();
                } catch (SQLException ex) {
                    logger.warn("Rollback failed for held sale", ex);
                }
                logger.error("Error saving held sale", e);
                throw new IllegalStateException("Could not hold the current bill.", e);
            } finally {
                try {
                    conn.setAutoCommit(previousAutoCommit);
                } catch (SQLException ex) {
                    logger.warn("Could not restore auto-commit after saveHeldSale", ex);
                }
            }
        } catch (SQLException e) {
            logger.error("Error saving held sale", e);
            throw new IllegalStateException("Could not hold the current bill.", e);
        }
    }

    public List<HeldSale> getHeldSales() {
        List<HeldSale> heldSales = new ArrayList<>();
        String sql = "SELECT id, hold_no, customer_id, customer_name, customer_phone, doctor_name, payment_mode, applied_credit_note_no, applied_credit_amount, item_count, total_amount, notes, created_by, held_at FROM held_sale WHERE tenant_id = ? ORDER BY held_at DESC";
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
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {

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
                try {
                    conn.rollback();
                } catch (SQLException ex) {
                    logger.warn("Rollback failed for held sale resume {}", heldSaleId, ex);
                }
                logger.error("Error resuming held sale {}", heldSaleId, e);
                throw new IllegalStateException("Could not resume the selected held bill.", e);
            } finally {
                try {
                    conn.setAutoCommit(previousAutoCommit);
                } catch (SQLException ex) {
                    logger.warn("Could not restore auto-commit after resumeHeldSale", ex);
                }
            }
        } catch (SQLException e) {
            logger.error("Error resuming held sale {}", heldSaleId, e);
            throw new IllegalStateException("Could not resume the selected held bill.", e);
        }
    }

    private HeldSale getHeldSaleById(Connection conn, int heldSaleId) throws SQLException {
        String saleSql = "SELECT id, hold_no, customer_id, customer_name, customer_phone, doctor_name, payment_mode, applied_credit_note_no, applied_credit_amount, item_count, total_amount, notes, created_by, held_at FROM held_sale WHERE id = ? AND tenant_id = ?";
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

        String itemSql = "SELECT id, item_id, batch_id, item_name, generic_name, batch_no, hsn_code, expiry_date, quantity, loose_quantity, unit_ratio, is_loose, free_quantity, mrp, item_price, discount_percent, discount_amount, taxable_value, tax_percent, cgst_amount, sgst_amount, tax_amount, net_amount, purchase_rate FROM held_sale_item WHERE held_sale_id = ? AND tenant_id = ? ORDER BY id";
        try (PreparedStatement ps = conn.prepareStatement(itemSql)) {
            ps.setInt(1, heldSaleId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                List<SaleItem> items = new ArrayList<>();
                while (rs.next()) {
                    SaleItem item = new SaleItem();
                    item.setItemId(JdbcUtil.safeGetInt(rs, "item_id"));
                    item.setBatchId(JdbcUtil.safeGetInt(rs, "batch_id"));
                    item.setItemName(JdbcUtil.safeGetString(rs, "item_name"));
                    item.setGenericName(JdbcUtil.safeGetString(rs, "generic_name"));
                    item.setBatchNo(JdbcUtil.safeGetString(rs, "batch_no"));
                    item.setHsnCode(JdbcUtil.safeGetString(rs, "hsn_code"));
                    item.setExpiryDate(JdbcUtil.safeGetLocalDate(rs, "expiry_date"));
                    item.setQuantity(JdbcUtil.safeGetInt(rs, "quantity"));
                    item.setLooseQuantity(JdbcUtil.safeGetInt(rs, "loose_quantity"));
                    item.setUnitRatio(JdbcUtil.safeGetBigDecimal(rs, "unit_ratio"));
                    item.setLoose(JdbcUtil.safeGetBoolean(rs, "is_loose"));
                    item.setFreeQuantity(JdbcUtil.safeGetInt(rs, "free_quantity"));
                    item.setMrp(JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    item.setItemPrice(JdbcUtil.safeGetBigDecimal(rs, "item_price"));
                    item.setDiscountPercent(JdbcUtil.safeGetBigDecimal(rs, "discount_percent"));
                    item.setDiscountAmount(JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    item.setTaxableValue(JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
                    item.setTaxPercent(JdbcUtil.safeGetBigDecimal(rs, "tax_percent"));
                    item.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
                    item.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
                    item.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                    item.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    item.setPurchaseRate(JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"));
                    items.add(item);
                }
                heldSale.setItems(items);
            }
        }

        heldSale.setPayments(getHeldSalePayments(conn, heldSaleId));

        return heldSale;
    }

    /**
     * Cleans up held sales older than 24 hours.
     * Due to ON DELETE CASCADE, this automatically clears held_sale_items and held_sale_payments.
     * Note: Held sales do NOT reserve inventory in CredaERP, so no stock ledger release is necessary.
     */
    public void cleanupExpiredHeldSales() {
        String sql = "DELETE FROM held_sale WHERE held_at < CURRENT_TIMESTAMP - INTERVAL '24 hours'";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int deleted = ps.executeUpdate();
            if (deleted > 0) {
                logger.info("Cleaned up {} expired held sales older than 24 hours.", deleted);
            }
        } catch (SQLException e) {
            logger.error("Error cleaning up expired held sales", e);
        }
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
                            JdbcUtil.safeGetString(rs, "payment_mode"),
                            JdbcUtil.safeGetBigDecimal(rs, "amount"),
                            JdbcUtil.safeGetString(rs, "transaction_id"),
                            JdbcUtil.safeGetString(rs, "terminal_id"),
                            JdbcUtil.safeGetString(rs, "payment_response")));
                }
            }
        }
        return payments;
    }

    private HeldSale mapHeader(ResultSet rs) throws SQLException {
        HeldSale heldSale = new HeldSale();
        heldSale.setId(JdbcUtil.safeGetInt(rs, "id"));
        heldSale.setHoldNo(JdbcUtil.safeGetString(rs, "hold_no"));
        heldSale.setCustomerId(JdbcUtil.safeGetInt(rs, "customer_id"));
        heldSale.setCustomerName(JdbcUtil.safeGetString(rs, "customer_name"));
        heldSale.setCustomerPhone(JdbcUtil.safeGetString(rs, "customer_phone"));
        heldSale.setDoctorName(JdbcUtil.safeGetString(rs, "doctor_name"));
        heldSale.setPaymentMode(JdbcUtil.safeGetString(rs, "payment_mode"));
        heldSale.setAppliedCreditNoteNo(JdbcUtil.safeGetString(rs, "applied_credit_note_no"));
        heldSale.setAppliedCreditAmount(JdbcUtil.safeGetBigDecimal(rs, "applied_credit_amount"));
        heldSale.setItemCount(JdbcUtil.safeGetInt(rs, "item_count"));
        heldSale.setTotalAmount(JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
        heldSale.setNotes(JdbcUtil.safeGetString(rs, "notes"));
        heldSale.setCreatedBy(JdbcUtil.safeGetInt(rs, "created_by"));
        heldSale.setHeldAt(JdbcUtil.safeGetLocalDateTime(rs, "held_at"));
        return heldSale;
    }

    private String generateHoldNo() {
        return "HLD-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"));
    }



    // Transaction and connection lifecycle are handled by try-with-resources.
}
