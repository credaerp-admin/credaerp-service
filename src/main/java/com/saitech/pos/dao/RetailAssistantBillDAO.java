package com.saitech.pos.dao;

import com.saitech.pos.model.RetailAssistantBill;
import com.saitech.pos.model.RetailAssistantBillLine;
import com.saitech.pos.service.RetailAssistantBillValidator;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Local durable mirror of Assistant provisional bills received from the cloud.
 *
 * <p>All methods use the logged-in desktop tenant. The cloud tenant key is
 * treated as an identity assertion and is never used to widen the SQL scope.
 * Invoice creation is intentionally outside this DAO and must be performed by
 * the existing SaleService in a separate owner-approved transaction.</p>
 */
public class RetailAssistantBillDAO {
    private static final Logger logger = LoggerFactory.getLogger(RetailAssistantBillDAO.class);

    public boolean upsertImported(RetailAssistantBill bill, UUID cloudTenantKey) {
        List<String> errors = RetailAssistantBillValidator.validate(bill);
        if (!errors.isEmpty()) throw new IllegalArgumentException(String.join("; ", errors));
        if (cloudTenantKey == null) throw new IllegalArgumentException("Cloud tenant key is required");

        int tenantId = TenantContext.getCurrentTenantId();
        UUID activeCloudTenantKey = new RetailAssistantCloudIdentityDAO().getOrCreateActiveKey();
        if (!activeCloudTenantKey.equals(cloudTenantKey)) {
            throw new SecurityException("Cloud tenant identity does not match the active desktop tenant");
        }
        bill.setCloudTenantKey(activeCloudTenantKey);
        String headerSql = """
                INSERT INTO retail_assistant_bill
                    (request_id, tenant_id, cloud_tenant_key, device_id, assistant_user_id, assistant_email,
                     customer_name, customer_phone, status, subtotal, discount_amount,
                     basket_discount_amount, net_amount, notes, captured_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (tenant_id, request_id) DO UPDATE SET
                    cloud_tenant_key = EXCLUDED.cloud_tenant_key,
                    device_id = EXCLUDED.device_id,
                    assistant_user_id = EXCLUDED.assistant_user_id,
                    assistant_email = EXCLUDED.assistant_email,
                    customer_name = EXCLUDED.customer_name,
                    customer_phone = EXCLUDED.customer_phone,
                    subtotal = EXCLUDED.subtotal,
                    discount_amount = EXCLUDED.discount_amount,
                    basket_discount_amount = EXCLUDED.basket_discount_amount,
                    net_amount = EXCLUDED.net_amount,
                    notes = EXCLUDED.notes,
                    updated_at = CURRENT_TIMESTAMP
                WHERE retail_assistant_bill.status IN ('PENDING', 'RETRY')
                RETURNING id, status
                """;
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                long billId;
                String status;
                try (PreparedStatement ps = conn.prepareStatement(headerSql)) {
                    int p = 1;
                    ps.setObject(p++, bill.getRequestId());
                    ps.setInt(p++, tenantId);
                    ps.setObject(p++, cloudTenantKey);
                    ps.setString(p++, bill.getDeviceId());
                    ps.setString(p++, bill.getAssistantUserId());
                    ps.setString(p++, bill.getAssistantEmail());
                    ps.setString(p++, bill.getCustomerName());
                    ps.setString(p++, bill.getCustomerPhone());
                    ps.setString(p++, RetailAssistantBill.STATUS_PENDING);
                    ps.setBigDecimal(p++, value(bill.getSubtotal()));
                    ps.setBigDecimal(p++, value(bill.getDiscountAmount()));
                    ps.setBigDecimal(p++, value(bill.getBasketDiscountAmount()));
                    ps.setBigDecimal(p++, value(bill.getNetAmount()));
                    ps.setString(p++, bill.getNotes());
                    ps.setTimestamp(p++, timestamp(bill.getCapturedAt()));
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            conn.rollback();
                            return false;
                        }
                        billId = rs.getLong("id");
                        status = rs.getString("status");
                    }
                }

                if (RetailAssistantBill.STATUS_COMPLETED.equals(status)
                        || RetailAssistantBill.STATUS_PROCESSING.equals(status)
                        || RetailAssistantBill.STATUS_CLAIMED.equals(status)) {
                    conn.commit();
                    return true;
                }

                try (PreparedStatement delete = conn.prepareStatement(
                        "DELETE FROM retail_assistant_bill_line WHERE bill_id = ? AND tenant_id = ?")) {
                    delete.setLong(1, billId);
                    delete.setInt(2, tenantId);
                    delete.executeUpdate();
                }
                insertLines(conn, billId, tenantId, bill.getLines());
                conn.commit();
                return true;
            } catch (Exception e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(previousAutoCommit);
            }
        } catch (SQLException e) {
            logger.error("Could not import assistant provisional bill {}", bill.getRequestId(), e);
            return false;
        }
    }

    public List<RetailAssistantBill> findPending(int limit) {
        int tenantId = TenantContext.getCurrentTenantId();
        int safeLimit = Math.max(1, Math.min(limit, 500));
        String sql = "SELECT * FROM retail_assistant_bill WHERE tenant_id = ? "
                + "AND status IN ('PENDING','RETRY','CLAIMED','PROCESSING') ORDER BY captured_at, id LIMIT ?";
        List<RetailAssistantBill> result = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    RetailAssistantBill bill = mapBill(rs);
                    bill.setLines(loadLines(conn, bill.getRequestId(), tenantId));
                    result.add(bill);
                }
            }
        } catch (SQLException e) {
            logger.error("Could not load pending assistant provisional bills", e);
        }
        return result;
    }

    /** Loads the owner-visible local history, including completed and rejected bills. */
    public List<RetailAssistantBill> findHistory(int limit) {
        int tenantId = TenantContext.getCurrentTenantId();
        int safeLimit = Math.max(1, Math.min(limit, 5000));
        String sql = "SELECT * FROM retail_assistant_bill WHERE tenant_id = ? ORDER BY captured_at DESC, id DESC LIMIT ?";
        List<RetailAssistantBill> result = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    RetailAssistantBill bill = mapBill(rs);
                    bill.setLines(loadLines(conn, bill.getRequestId(), tenantId));
                    result.add(bill);
                }
            }
        } catch (SQLException e) {
            logger.error("Could not load assistant bill history", e);
        }
        return result;
    }

    public record AssistantPerformance(String assistantUserId, String assistantEmail,
                                       String deviceId, long billCount, long completedCount,
                                       BigDecimal totalValue) {}

    /** Aggregates all locally mirrored assistant bills for the owner performance view. */
    public List<AssistantPerformance> findPerformance() {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT COALESCE(NULLIF(assistant_user_id, ''), 'Unknown') AS assistant_user_id, "
                + "COALESCE(NULLIF(MAX(assistant_email), ''), 'Email unavailable') AS assistant_email, "
                + "COALESCE(NULLIF(MAX(device_id), ''), 'Unknown device') AS device_id, "
                + "COUNT(*) AS bill_count, SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END) AS completed_count, "
                + "COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN net_amount ELSE 0 END), 0) AS total_value "
                + "FROM retail_assistant_bill WHERE tenant_id = ? GROUP BY COALESCE(NULLIF(assistant_user_id, ''), 'Unknown') "
                + "ORDER BY total_value DESC, bill_count DESC";
        List<AssistantPerformance> result = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(new AssistantPerformance(rs.getString("assistant_user_id"),
                        rs.getString("assistant_email"), rs.getString("device_id"), rs.getLong("bill_count"),
                        rs.getLong("completed_count"), rs.getBigDecimal("total_value")));
            }
        } catch (SQLException e) {
            logger.error("Could not load assistant performance", e);
        }
        return result;
    }

    /** Loads one request using the active desktop tenant only. */
    public RetailAssistantBill findByRequestId(UUID requestId) {
        if (requestId == null) return null;
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT * FROM retail_assistant_bill WHERE tenant_id = ? AND request_id = ?";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setObject(2, requestId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                RetailAssistantBill bill = mapBill(rs);
                bill.setLines(loadLines(conn, requestId, tenantId));
                return bill;
            }
        } catch (SQLException e) {
            logger.error("Could not load assistant provisional bill {}", requestId, e);
            return null;
        }
    }

    public List<RetailAssistantBill> findCompletedNeedingCloudAck(int limit) {
        int tenantId = TenantContext.getCurrentTenantId();
        int safeLimit = Math.max(1, Math.min(limit, 500));
        String sql = "SELECT * FROM retail_assistant_bill WHERE tenant_id = ? AND status = 'COMPLETED' "
                + "AND cloud_acknowledged = FALSE ORDER BY processed_at, id LIMIT ?";
        List<RetailAssistantBill> result = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) result.add(mapBill(rs));
            }
        } catch (SQLException e) {
            logger.error("Could not load completed assistant bills awaiting cloud acknowledgement", e);
        }
        return result;
    }

    /** Claims one bill only if it is still pending/retry, preventing two owners/workers from processing it. */
    public boolean claim(UUID requestId, LocalDateTime claimedAt) {
        String sql = "UPDATE retail_assistant_bill SET status = 'CLAIMED', claimed_at = ?, updated_at = CURRENT_TIMESTAMP "
                + "WHERE tenant_id = ? AND request_id = ? AND status IN ('PENDING','RETRY','CLAIMED','PROCESSING')";
        return execute(sql, claimedAt, TenantContext.getCurrentTenantId(), requestId);
    }

    public boolean markProcessing(UUID requestId) {
        return execute("UPDATE retail_assistant_bill SET status = 'PROCESSING', updated_at = CURRENT_TIMESTAMP "
                + "WHERE tenant_id = ? AND request_id = ? AND status = 'CLAIMED'",
                TenantContext.getCurrentTenantId(), requestId);
    }

    public boolean markCompleted(UUID requestId, int invoiceId, String invoiceNo) {
        String sql = "UPDATE retail_assistant_bill SET status = 'COMPLETED', local_invoice_id = ?, "
                + "local_invoice_no = ?, processed_at = CURRENT_TIMESTAMP, last_error = NULL, updated_at = CURRENT_TIMESTAMP "
                + "WHERE tenant_id = ? AND request_id = ? AND (status IN ('CLAIMED','PROCESSING') "
                + "OR (status = 'COMPLETED' AND local_invoice_id = ? AND local_invoice_no = ?))";
        return execute(sql, invoiceId, invoiceNo, TenantContext.getCurrentTenantId(), requestId, invoiceId, invoiceNo);
    }

    public boolean markCloudAcknowledged(UUID requestId) {
        return execute("UPDATE retail_assistant_bill SET cloud_acknowledged = TRUE, updated_at = CURRENT_TIMESTAMP "
                        + "WHERE tenant_id = ? AND request_id = ? AND status = 'COMPLETED'",
                TenantContext.getCurrentTenantId(), requestId);
    }

    public boolean markRetry(UUID requestId, String error) {
        String sql = "UPDATE retail_assistant_bill SET status = 'RETRY', last_error = ?, updated_at = CURRENT_TIMESTAMP "
                + "WHERE tenant_id = ? AND request_id = ? AND status IN ('CLAIMED','PROCESSING','RETRY')";
        return execute(sql, error, TenantContext.getCurrentTenantId(), requestId);
    }

    public boolean markRejected(UUID requestId, String error) {
        String sql = "UPDATE retail_assistant_bill SET status = 'REJECTED', last_error = ?, updated_at = CURRENT_TIMESTAMP "
                + "WHERE tenant_id = ? AND request_id = ? AND status IN ('CLAIMED','PROCESSING','PENDING','RETRY','REJECTED')";
        return execute(sql, error, TenantContext.getCurrentTenantId(), requestId);
    }

    private boolean execute(String sql, Object... values) {
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            int p = 1;
            for (Object value : values) {
                if (value instanceof LocalDateTime time) ps.setTimestamp(p++, timestamp(time));
                else if (value instanceof UUID uuid) ps.setObject(p++, uuid);
                else if (value instanceof Integer integer) ps.setInt(p++, integer);
                else ps.setObject(p++, value);
            }
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Could not update assistant bill state", e);
            return false;
        }
    }

    private void insertLines(Connection conn, long billId, int tenantId, List<RetailAssistantBillLine> lines) throws SQLException {
        String sql = "INSERT INTO retail_assistant_bill_line (bill_id, tenant_id, item_id, variant_id, barcode, item_name, quantity, mrp, entered_sale_price, discount_percent, discount_amount, net_amount) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (RetailAssistantBillLine line : lines) {
                int p = 1;
                ps.setLong(p++, billId);
                ps.setInt(p++, tenantId);
                if (line.getItemId() > 0) ps.setLong(p++, line.getItemId()); else ps.setObject(p++, null);
                if (line.getVariantId() != null && line.getVariantId() > 0) ps.setInt(p++, line.getVariantId()); else ps.setObject(p++, null);
                ps.setString(p++, line.getBarcode());
                ps.setString(p++, line.getItemName());
                ps.setBigDecimal(p++, value(line.getQuantity()));
                ps.setBigDecimal(p++, value(line.getMrp()));
                ps.setBigDecimal(p++, value(line.getEnteredSalePrice()));
                ps.setBigDecimal(p++, value(line.getDiscountPercent()));
                // The cloud payload intentionally carries the line inputs as
                // the source of truth. Persist the derived fields locally so
                // a missing/legacy zero cannot fail conversion validation.
                ps.setBigDecimal(p++, lineDiscount(line));
                ps.setBigDecimal(p++, lineNet(line));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private List<RetailAssistantBillLine> loadLines(Connection conn, UUID requestId, int tenantId) throws SQLException {
        // Resolve through the tenant-scoped header to prevent a line lookup from
        // becoming an accidental cross-tenant read.
        String sql = "SELECT l.* FROM retail_assistant_bill_line l JOIN retail_assistant_bill b ON b.id = l.bill_id AND b.tenant_id = l.tenant_id WHERE b.request_id = ? AND b.tenant_id = ? ORDER BY l.id";
        List<RetailAssistantBillLine> lines = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, requestId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    // Older imported rows stored absent derived values as
                    // zero. Recompute them from the immutable assistant
                    // inputs whenever the desktop loads the queue.
                    lines.add(RetailAssistantBillLine.builder()
                            .itemId(rs.getLong("item_id"))
                            .variantId((Integer) rs.getObject("variant_id"))
                            .barcode(rs.getString("barcode"))
                            .itemName(rs.getString("item_name"))
                            .quantity(rs.getBigDecimal("quantity"))
                            .mrp(rs.getBigDecimal("mrp"))
                            .enteredSalePrice(rs.getBigDecimal("entered_sale_price"))
                            .discountPercent(rs.getBigDecimal("discount_percent"))
                            .discountAmount(lineDiscount(rs.getBigDecimal("quantity"), rs.getBigDecimal("entered_sale_price"), rs.getBigDecimal("discount_percent")))
                            .netAmount(lineNet(rs.getBigDecimal("quantity"), rs.getBigDecimal("entered_sale_price"), rs.getBigDecimal("discount_percent")))
                            .build());
                }
            }
        }
        return lines;
    }

    private RetailAssistantBill mapBill(ResultSet rs) throws SQLException {
        return RetailAssistantBill.builder()
                .requestId((UUID) rs.getObject("request_id"))
                .tenantId(rs.getInt("tenant_id"))
                .cloudTenantKey((UUID) rs.getObject("cloud_tenant_key"))
                .deviceId(rs.getString("device_id"))
                .assistantUserId(rs.getString("assistant_user_id"))
                .assistantEmail(rs.getString("assistant_email"))
                .customerName(rs.getString("customer_name"))
                .customerPhone(rs.getString("customer_phone"))
                .status(rs.getString("status"))
                .subtotal(rs.getBigDecimal("subtotal"))
                .discountAmount(rs.getBigDecimal("discount_amount"))
                .basketDiscountAmount(rs.getBigDecimal("basket_discount_amount"))
                .netAmount(rs.getBigDecimal("net_amount"))
                .notes(rs.getString("notes"))
                .localInvoiceId((Integer) rs.getObject("local_invoice_id"))
                .localInvoiceNo(rs.getString("local_invoice_no"))
                .lastError(rs.getString("last_error"))
                .cloudAcknowledged(rs.getBoolean("cloud_acknowledged"))
                .capturedAt(rs.getTimestamp("captured_at").toLocalDateTime())
                .claimedAt(toLocalDateTime(rs.getTimestamp("claimed_at")))
                .processedAt(toLocalDateTime(rs.getTimestamp("processed_at")))
                .build();
    }

    private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private static Timestamp timestamp(LocalDateTime value) {
        return Timestamp.valueOf(value == null ? LocalDateTime.now() : value);
    }

    private static BigDecimal value(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static BigDecimal lineDiscount(RetailAssistantBillLine line) {
        return lineDiscount(line.getQuantity(), line.getEnteredSalePrice(), line.getDiscountPercent());
    }

    private static BigDecimal lineNet(RetailAssistantBillLine line) {
        return lineNet(line.getQuantity(), line.getEnteredSalePrice(), line.getDiscountPercent());
    }

    private static BigDecimal lineDiscount(BigDecimal quantity, BigDecimal price, BigDecimal percent) {
        BigDecimal gross = value(quantity).multiply(value(price)).setScale(2, RoundingMode.HALF_UP);
        return gross.multiply(value(percent)).divide(BigDecimal.valueOf(100), 8, RoundingMode.HALF_UP)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal lineNet(BigDecimal quantity, BigDecimal price, BigDecimal percent) {
        BigDecimal gross = value(quantity).multiply(value(price)).setScale(2, RoundingMode.HALF_UP);
        return gross.subtract(lineDiscount(quantity, price, percent)).setScale(2, RoundingMode.HALF_UP);
    }
}
