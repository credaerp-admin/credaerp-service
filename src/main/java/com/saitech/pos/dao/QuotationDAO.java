package com.saitech.pos.dao;

import com.saitech.pos.model.Quotation;
import com.saitech.pos.model.QuotationItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class QuotationDAO {
    private static final Logger logger = LoggerFactory.getLogger(QuotationDAO.class);

    public int createQuotation(Quotation quote) {
        if (quote == null || quote.getItems() == null || quote.getItems().isEmpty()) {
            throw new IllegalArgumentException("Quotation must have at least one item.");
        }

        String sqlHeader = "INSERT INTO quotation (" +
                "quotation_no, quotation_type, customer_id, customer_name, customer_phone, customer_address, customer_gstin, " +
                "quotation_date, valid_until_date, total_amount, discount_amount, taxable_amount, cgst_amount, sgst_amount, " +
                "igst_amount, tax_amount, net_amount, status, notes, created_by, tenant_id, created_at, updated_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())";

        String sqlItem = "INSERT INTO quotation_item (" +
                "quotation_id, item_id, variant_id, item_name, barcode, sku, hsn_code, quantity, mrp, rate, " +
                "discount_percent, discount_amount, taxable_value, tax_percent, cgst_amount, sgst_amount, igst_amount, " +
                "tax_amount, net_amount, tenant_id, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())";

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean autoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int tenantId = TenantContext.getCurrentTenantId();
                int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1;

                String type = quote.getQuotationType() != null ? quote.getQuotationType().toUpperCase() : "QUOTATION";
                String prefix = "PROFORMA".equals(type) ? "PI-" : "QT-";
                String quotationNo = generateQuotationNo(conn, prefix, type);
                quote.setQuotationNo(quotationNo);

                int quoteId;
                try (PreparedStatement ps = conn.prepareStatement(sqlHeader, Statement.RETURN_GENERATED_KEYS)) {
                    int p = 1;
                    ps.setString(p++, quotationNo);
                    ps.setString(p++, type);
                    ps.setObject(p++, quote.getCustomerId() > 0 ? quote.getCustomerId() : null);
                    ps.setString(p++, quote.getCustomerName());
                    ps.setString(p++, quote.getCustomerPhone());
                    ps.setString(p++, quote.getCustomerAddress());
                    ps.setString(p++, quote.getCustomerGstin());
                    ps.setTimestamp(p++, Timestamp.valueOf(quote.getQuotationDate() != null ? quote.getQuotationDate() : LocalDateTime.now()));
                    ps.setObject(p++, quote.getValidUntilDate() != null ? Date.valueOf(quote.getValidUntilDate()) : null);
                    ps.setBigDecimal(p++, quote.getTotalAmount() != null ? quote.getTotalAmount() : BigDecimal.ZERO);
                    ps.setBigDecimal(p++, quote.getDiscountAmount() != null ? quote.getDiscountAmount() : BigDecimal.ZERO);
                    ps.setBigDecimal(p++, quote.getTaxableAmount() != null ? quote.getTaxableAmount() : BigDecimal.ZERO);
                    ps.setBigDecimal(p++, quote.getCgstAmount() != null ? quote.getCgstAmount() : BigDecimal.ZERO);
                    ps.setBigDecimal(p++, quote.getSgstAmount() != null ? quote.getSgstAmount() : BigDecimal.ZERO);
                    ps.setBigDecimal(p++, quote.getIgstAmount() != null ? quote.getIgstAmount() : BigDecimal.ZERO);
                    ps.setBigDecimal(p++, quote.getTaxAmount() != null ? quote.getTaxAmount() : BigDecimal.ZERO);
                    ps.setBigDecimal(p++, quote.getNetAmount() != null ? quote.getNetAmount() : BigDecimal.ZERO);
                    ps.setString(p++, quote.getStatus() != null ? quote.getStatus() : "ACTIVE");
                    ps.setString(p++, quote.getNotes());
                    ps.setInt(p++, userId);
                    ps.setInt(p++, tenantId);

                    ps.executeUpdate();
                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) {
                            quoteId = rs.getInt(1);
                        } else {
                            throw new SQLException("Failed to retrieve generated quotation id");
                        }
                    }
                }

                try (PreparedStatement psItem = conn.prepareStatement(sqlItem)) {
                    for (QuotationItem item : quote.getItems()) {
                        int ip = 1;
                        psItem.setInt(ip++, quoteId);
                        psItem.setInt(ip++, item.getItemId());
                        psItem.setObject(ip++, item.getVariantId() != null && item.getVariantId() > 0 ? item.getVariantId() : null);
                        psItem.setString(ip++, item.getItemName());
                        psItem.setString(ip++, item.getBarcode());
                        psItem.setString(ip++, item.getSku());
                        psItem.setString(ip++, item.getHsnCode());
                        psItem.setInt(ip++, item.getQuantity() > 0 ? item.getQuantity() : 1);
                        psItem.setBigDecimal(ip++, item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
                        psItem.setBigDecimal(ip++, item.getRate() != null ? item.getRate() : BigDecimal.ZERO);
                        psItem.setBigDecimal(ip++, item.getDiscountPercent() != null ? item.getDiscountPercent() : BigDecimal.ZERO);
                        psItem.setBigDecimal(ip++, item.getDiscountAmount() != null ? item.getDiscountAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(ip++, item.getTaxableValue() != null ? item.getTaxableValue() : BigDecimal.ZERO);
                        psItem.setBigDecimal(ip++, item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO);
                        psItem.setBigDecimal(ip++, item.getCgstAmount() != null ? item.getCgstAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(ip++, item.getSgstAmount() != null ? item.getSgstAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(ip++, item.getIgstAmount() != null ? item.getIgstAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(ip++, item.getTaxAmount() != null ? item.getTaxAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(ip++, item.getNetAmount() != null ? item.getNetAmount() : BigDecimal.ZERO);
                        psItem.setInt(ip++, tenantId);
                        psItem.addBatch();
                    }
                    psItem.executeBatch();
                }

                conn.commit();
                quote.setId(quoteId);
                return quoteId;
            } catch (Exception e) {
                conn.rollback();
                logger.error("Failed to save quotation transaction", e);
                throw e;
            } finally {
                conn.setAutoCommit(autoCommit);
            }
        } catch (SQLException e) {
            logger.error("Database connection error while saving quotation", e);
            return 0;
        }
    }

    public Quotation getQuotationById(int id) {
        String sql = "SELECT * FROM quotation WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Quotation quote = mapResultSetToQuotation(rs);
                    quote.setItems(getItemsByQuotationId(conn, id));
                    return quote;
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving quotation by id: {}", id, e);
        }
        return null;
    }

    public List<Quotation> getRecentQuotations(int limit) {
        List<Quotation> list = new ArrayList<>();
        String sql = "SELECT * FROM quotation WHERE tenant_id = ? ORDER BY quotation_date DESC LIMIT ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setInt(2, limit > 0 ? limit : 50);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapResultSetToQuotation(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving recent quotations", e);
        }
        return list;
    }

    public boolean markAsConverted(int quotationId, int salesInvoiceId) {
        String sql = "UPDATE quotation SET status = 'CONVERTED', converted_sales_invoice_id = ?, updated_at = NOW() WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, salesInvoiceId);
            ps.setInt(2, quotationId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Error marking quotation {} as converted", quotationId, e);
            return false;
        }
    }

    public List<QuotationItem> getItemsByQuotationId(Connection conn, int quotationId) throws SQLException {
        List<QuotationItem> items = new ArrayList<>();
        String sql = "SELECT * FROM quotation_item WHERE quotation_id = ? AND tenant_id = ? ORDER BY id";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, quotationId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    QuotationItem item = QuotationItem.builder()
                            .id(rs.getInt("id"))
                            .quotationId(rs.getInt("quotation_id"))
                            .itemId(rs.getInt("item_id"))
                            .variantId(rs.getObject("variant_id") != null ? rs.getInt("variant_id") : null)
                            .itemName(rs.getString("item_name"))
                            .barcode(rs.getString("barcode"))
                            .sku(rs.getString("sku"))
                            .hsnCode(rs.getString("hsn_code"))
                            .quantity(rs.getInt("quantity"))
                            .mrp(rs.getBigDecimal("mrp"))
                            .rate(rs.getBigDecimal("rate"))
                            .discountPercent(rs.getBigDecimal("discount_percent"))
                            .discountAmount(rs.getBigDecimal("discount_amount"))
                            .taxableValue(rs.getBigDecimal("taxable_value"))
                            .taxPercent(rs.getBigDecimal("tax_percent"))
                            .cgstAmount(rs.getBigDecimal("cgst_amount"))
                            .sgstAmount(rs.getBigDecimal("sgst_amount"))
                            .igstAmount(rs.getBigDecimal("igst_amount"))
                            .taxAmount(rs.getBigDecimal("tax_amount"))
                            .netAmount(rs.getBigDecimal("net_amount"))
                            .tenantId(rs.getInt("tenant_id"))
                            .createdAt(JdbcUtil.safeGetLocalDateTime(rs, "created_at"))
                            .build();
                    items.add(item);
                }
            }
        }
        return items;
    }

    private Quotation mapResultSetToQuotation(ResultSet rs) throws SQLException {
        return Quotation.builder()
                .id(rs.getInt("id"))
                .quotationNo(rs.getString("quotation_no"))
                .quotationType(rs.getString("quotation_type"))
                .customerId(rs.getInt("customer_id"))
                .customerName(rs.getString("customer_name"))
                .customerPhone(rs.getString("customer_phone"))
                .customerAddress(rs.getString("customer_address"))
                .customerGstin(rs.getString("customer_gstin"))
                .quotationDate(JdbcUtil.safeGetLocalDateTime(rs, "quotation_date"))
                .validUntilDate(rs.getDate("valid_until_date") != null ? rs.getDate("valid_until_date").toLocalDate() : null)
                .totalAmount(rs.getBigDecimal("total_amount"))
                .discountAmount(rs.getBigDecimal("discount_amount"))
                .taxableAmount(rs.getBigDecimal("taxable_amount"))
                .cgstAmount(rs.getBigDecimal("cgst_amount"))
                .sgstAmount(rs.getBigDecimal("sgst_amount"))
                .igstAmount(rs.getBigDecimal("igst_amount"))
                .taxAmount(rs.getBigDecimal("tax_amount"))
                .netAmount(rs.getBigDecimal("net_amount"))
                .status(rs.getString("status"))
                .convertedSalesInvoiceId(rs.getObject("converted_sales_invoice_id") != null ? rs.getInt("converted_sales_invoice_id") : null)
                .notes(rs.getString("notes"))
                .createdBy(rs.getInt("created_by"))
                .tenantId(rs.getInt("tenant_id"))
                .createdAt(JdbcUtil.safeGetLocalDateTime(rs, "created_at"))
                .updatedAt(JdbcUtil.safeGetLocalDateTime(rs, "updated_at"))
                .build();
    }

    private String generateQuotationNo(Connection conn, String prefix, String counterType) throws SQLException {
        LocalDateTime now = LocalDateTime.now();
        int year = now.getYear();
        int month = now.getMonthValue();
        String fy = month < 4 ? String.format("%02d%02d", (year - 1) % 100, year % 100)
                              : String.format("%02d%02d", year % 100, (year + 1) % 100);
        int tenantId = TenantContext.getCurrentTenantId();

        String upsertSql = "INSERT INTO invoice_counter (counter_type, financial_year, last_number, prefix, tenant_id) " +
                "VALUES (?, ?, 1, ?, ?) " +
                "ON CONFLICT (counter_type, financial_year, tenant_id) " +
                "DO UPDATE SET last_number = invoice_counter.last_number + 1 " +
                "RETURNING last_number";

        try (PreparedStatement ps = conn.prepareStatement(upsertSql)) {
            ps.setString(1, counterType);
            ps.setString(2, fy);
            ps.setString(3, prefix);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int nextNum = rs.getInt("last_number");
                    return prefix + fy + "/" + String.format("%04d", nextNum);
                }
            }
        }
        return prefix + System.currentTimeMillis();
    }
}
