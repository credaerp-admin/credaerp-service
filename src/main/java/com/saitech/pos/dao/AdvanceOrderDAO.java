package com.saitech.pos.dao;

import com.saitech.pos.model.AdvanceOrder;
import com.saitech.pos.model.AdvanceOrderItem;
import com.saitech.pos.model.AdvanceOrderProcurementReceipt;
import com.saitech.pos.model.AdvanceOrderRefund;
import com.saitech.pos.model.CustomerLedgerEntry;
import com.saitech.pos.service.GeneralLedgerService;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.PharmacyQuantityUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Data Access Object for the Advance Orders module.
 *
 * <p>All writes that touch multiple tables are performed inside a single
 * JDBC transaction so that partial failures can be safely rolled back.</p>
 *
 * <p>Stock reservation logic:
 * <ul>
 *   <li>An item is considered "in stock" when {@code item.current_stock >= requested quantity}.</li>
 *   <li>When reserved, {@code advance_order_item.reserved_quantity} is set; the live
 *       {@code item.current_stock} is {@em not} decremented — it only decrements on POS sale
 *       finalisation. Effective available stock = current_stock − SUM(active reserved or procured quantity).</li>
 *   <li>When an order is cancelled or expired, reserved_quantity is released (zeroed out).</li>
 *   <li>When procurement is received, the received quantity is also treated as reserved for the
 *       linked advance order so walk-in POS cannot consume it first.</li>
 * </ul>
 * </p>
 */
public class AdvanceOrderDAO {

    private static final Logger logger = LoggerFactory.getLogger(AdvanceOrderDAO.class);
    private final CustomerLedgerDAO customerLedgerDAO = new CustomerLedgerDAO();
    private final AdvanceOrderRefundDAO refundDAO = new AdvanceOrderRefundDAO();
    private final AuditDAO auditDAO = new AuditDAO();

    // ─── Status constants ───────────────────────────────────────────────────
    public static final String STATUS_PENDING              = "PENDING";
    public static final String STATUS_STOCK_AVAILABLE      = "STOCK_AVAILABLE";
    public static final String STATUS_PROCUREMENT_NEEDED   = "PROCUREMENT_NEEDED";
    public static final String STATUS_AWAITING_PROCUREMENT = "AWAITING_PROCUREMENT";
    public static final String STATUS_PARTIALLY_READY      = "PARTIALLY_READY";
    public static final String STATUS_READY_FOR_PICKUP     = "READY_FOR_PICKUP";
    public static final String STATUS_CONVERTED            = "CONVERTED";
    public static final String STATUS_PARTIALLY_CONVERTED  = "PARTIALLY_CONVERTED";
    public static final String STATUS_CANCELLED            = "CANCELLED";
    public static final String STATUS_EXPIRED              = "EXPIRED";

    public static final String ITEM_STATUS_PENDING               = "PENDING";
    public static final String ITEM_STATUS_IN_STOCK              = "IN_STOCK";
    public static final String ITEM_STATUS_RESERVED              = "RESERVED";
    public static final String ITEM_STATUS_PROCUREMENT_NEEDED    = "PROCUREMENT_NEEDED";
    public static final String ITEM_STATUS_AWAITING_PROCUREMENT  = "AWAITING_PROCUREMENT";
    public static final String ITEM_STATUS_PROCURED              = "PROCURED";
    public static final String ITEM_STATUS_CONVERTED             = "CONVERTED";
    public static final String ITEM_STATUS_CANCELLED             = "CANCELLED";

    // ═══════════════════════════════════════════════════════════════════════
    // CREATE
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Creates a new advance order with full stock-check and shortage/procurement logic in one transaction.
     *
     * @return The generated order number, or {@code null} on failure.
     */
    public String createAdvanceOrder(AdvanceOrder order) {
        if (order == null || order.getItems() == null || order.getItems().isEmpty()) {
            throw new IllegalArgumentException("Advance order must have at least one item.");
        }
        for (AdvanceOrderItem item : order.getItems()) {
            if (item == null || item.getItemId() <= 0) {
                throw new IllegalArgumentException("Advance order items must reference an item from the medicine master.");
            }
            if (item.getQuantity() <= 0) {
                throw new IllegalArgumentException("Advance order item quantity must be greater than zero.");
            }
        }

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int tenantId = TenantContext.getCurrentTenantId();
                int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0;
                String orderNo = generateOrderNo();
                BigDecimal advancePaid = order.getAdvanceAmountPaid() != null
                        ? order.getAdvanceAmountPaid()
                        : BigDecimal.ZERO;
                if (advancePaid.compareTo(BigDecimal.ZERO) < 0) {
                    throw new IllegalArgumentException("Advance payment cannot be negative.");
                }
                if (advancePaid.compareTo(BigDecimal.ZERO) > 0 && order.getCustomerId() <= 0) {
                    throw new IllegalArgumentException("A saved customer is required when taking advance payment.");
                }
                if (advancePaid.compareTo(BigDecimal.ZERO) > 0
                        && (order.getPaymentMode() == null || order.getPaymentMode().isBlank())) {
                    throw new IllegalArgumentException("Payment mode is required when taking advance payment.");
                }

                String headerSql = "INSERT INTO advance_order " +
                        "(order_no, customer_id, customer_name, customer_phone, doctor_name, " +
                        "prescription_no, required_by_date, notes, status, estimated_total_amount, advance_amount_paid, " +
                        "payment_mode, created_by, tenant_id, created_at, updated_at) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(),NOW())";

                int orderId;
                try (PreparedStatement ps = conn.prepareStatement(headerSql, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, orderNo);
                    ps.setObject(2, order.getCustomerId() > 0 ? order.getCustomerId() : null);
                    ps.setString(3, order.getCustomerName());
                    ps.setString(4, order.getCustomerPhone());
                    ps.setString(5, order.getDoctorName());
                    ps.setString(6, order.getPrescriptionNo());
                    ps.setObject(7, order.getRequiredByDate() != null ? Date.valueOf(order.getRequiredByDate()) : null);
                    ps.setString(8, order.getNotes());
                    ps.setString(9, STATUS_PENDING);
                    ps.setBigDecimal(10, order.getEstimatedTotalAmount() != null ? order.getEstimatedTotalAmount() : BigDecimal.ZERO);
                    ps.setBigDecimal(11, advancePaid);
                    ps.setString(12, order.getPaymentMode());
                    ps.setObject(13, userId > 0 ? userId : null);
                    ps.setInt(14, tenantId);
                    ps.executeUpdate();

                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("No generated key for advance_order");
                        }
                        orderId = keys.getInt(1);
                    }
                }

                if (advancePaid.compareTo(BigDecimal.ZERO) > 0) {
                    postAdvanceReceiptAccounting(conn, orderId, orderNo, order.getCustomerId(),
                            advancePaid, order.getPaymentMode(), userId, tenantId);
                }

                boolean allInStock = true;
                boolean anyInStock = false;
                List<ProcurementRequest> procurementRequests = new ArrayList<>();

                for (AdvanceOrderItem item : order.getItems()) {
                    int available = getAvailableStock(conn, item.getItemId(), item.getVariantId(), tenantId);
                    String itemStatus;
                    int reservedQty = 0;
                    Integer shortageId = null;

                    if (available >= item.getQuantity()) {
                        itemStatus = ITEM_STATUS_RESERVED;
                        reservedQty = item.getQuantity();
                        anyInStock = true;
                    } else {
                        allInStock = false;
                        itemStatus = ITEM_STATUS_AWAITING_PROCUREMENT;
                        reservedQty = Math.max(0, available);
                        if (reservedQty > 0) {
                            anyInStock = true;
                        }
                        int shortageQty = item.getQuantity() - reservedQty;
                        shortageId = createShortageTicket(conn, item.getItemId(), shortageQty, tenantId);
                        procurementRequests.add(new ProcurementRequest(item.getItemId(), shortageId));
                    }

                    insertOrderItem(conn, orderId, item, itemStatus, reservedQty, shortageId, tenantId);
                    item.setItemStatus(itemStatus);
                    item.setReservedQuantity(reservedQty);
                    item.setShortageId(shortageId);
                }

                Set<String> autoProcurementRefs = autoCreateProcurementOrders(conn, procurementRequests, tenantId);
                String headerStatus;
                if (allInStock) {
                    headerStatus = STATUS_STOCK_AVAILABLE;
                } else if (anyInStock) {
                    headerStatus = STATUS_PARTIALLY_READY;
                } else {
                    headerStatus = STATUS_AWAITING_PROCUREMENT;
                }

                updateOrderStatus(conn, orderId, headerStatus, tenantId);

                StringBuilder activity = new StringBuilder("Advance order created. Status: ")
                        .append(headerStatus)
                        .append(". Items: ")
                        .append(order.getItems().size());
                if (!autoProcurementRefs.isEmpty()) {
                    activity.append(". Auto PO: ").append(String.join(", ", autoProcurementRefs));
                }
                logActivity(conn, orderId, "ORDER_CREATED", activity.toString(), userId, tenantId);
                if (advancePaid.compareTo(BigDecimal.ZERO) > 0) {
                    logActivity(conn, orderId, "ADVANCE_RECEIPT_POSTED",
                            "Advance received: Rs. " + advancePaid + " via " + order.getPaymentMode(),
                            userId, tenantId);
                }

                conn.commit();
                order.setId(orderId);
                order.setOrderNo(orderNo);
                order.setStatus(headerStatus);
                return orderNo;

            } catch (Exception e) {
                safeRollback(conn);
                logger.error("Error creating advance order", e);
                throw new IllegalStateException("Could not create advance order: " + e.getMessage(), e);
            } finally {
                safeRestoreAutoCommit(conn, prev);
            }
        } catch (SQLException e) {
            logger.error("Connection error creating advance order", e);
            throw new IllegalStateException("Database error creating advance order.", e);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // READ — List / Paginated
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Returns a paginated list of advance orders filtered by status and/or search text.
     *
     * @param statusFilter e.g. "PENDING" or {@code null} for all
     * @param search customer name / order no substring (nullable)
     */
    public List<AdvanceOrder> getAdvanceOrders(String statusFilter, String search, int offset, int limit) {
        List<AdvanceOrder> orders = new ArrayList<>();
        List<String> statusFilters = expandStatusFilter(statusFilter);
        StringBuilder sql = new StringBuilder(
                "SELECT ao.*, u.username AS created_by_username " +
                "FROM advance_order ao " +
                "LEFT JOIN app_user u ON ao.created_by = u.id AND u.tenant_id = ao.tenant_id " +
                "WHERE ao.tenant_id = ? ");

        boolean hasStatus = !statusFilters.isEmpty();
        boolean hasSearch = search != null && !search.isBlank();

        if (hasStatus) {
            appendStatusFilterClause(sql, "ao.status", statusFilters.size());
        }
        if (hasSearch) {
            sql.append("AND (ao.customer_name ILIKE ? OR ao.order_no ILIKE ? OR ao.customer_phone ILIKE ?) ");
        }

        sql.append("ORDER BY ao.created_at DESC LIMIT ? OFFSET ?");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int p = 1;
            ps.setInt(p++, TenantContext.getCurrentTenantId());
            for (String status : statusFilters) {
                ps.setString(p++, status);
            }
            if (hasSearch) {
                String pattern = "%" + search.trim() + "%";
                ps.setString(p++, pattern);
                ps.setString(p++, pattern);
                ps.setString(p++, pattern);
            }
            ps.setInt(p++, limit);
            ps.setInt(p, Math.max(0, offset));

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    orders.add(mapHeader(rs));
                }
            }
            if (!orders.isEmpty()) {
                loadItemsForOrders(conn, orders);
            }
        } catch (SQLException e) {
            logger.error("Error listing advance orders", e);
        }
        return orders;
    }

    public int getAdvanceOrdersCount(String statusFilter, String search) {
        List<String> statusFilters = expandStatusFilter(statusFilter);
        StringBuilder sql = new StringBuilder(
                "SELECT COUNT(*) FROM advance_order WHERE tenant_id = ? ");
        boolean hasStatus = !statusFilters.isEmpty();
        boolean hasSearch = search != null && !search.isBlank();
        if (hasStatus) {
            appendStatusFilterClause(sql, "status", statusFilters.size());
        }
        if (hasSearch) {
            sql.append("AND (customer_name ILIKE ? OR order_no ILIKE ? OR customer_phone ILIKE ?) ");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int p = 1;
            ps.setInt(p++, TenantContext.getCurrentTenantId());
            for (String status : statusFilters) {
                ps.setString(p++, status);
            }
            if (hasSearch) {
                String pattern = "%" + search.trim() + "%";
                ps.setString(p++, pattern);
                ps.setString(p++, pattern);
                ps.setString(p++, pattern);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            logger.error("Error counting advance orders", e);
            return 0;
        }
    }

    /** Fetches a single advance order with all its items (full detail view). */
    public AdvanceOrder getAdvanceOrderById(int orderId) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            AdvanceOrder order = null;
            String sql = "SELECT ao.*, u.username AS created_by_username FROM advance_order ao " +
                    "LEFT JOIN app_user u ON ao.created_by = u.id AND u.tenant_id = ao.tenant_id " +
                    "WHERE ao.id = ? AND ao.tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, orderId);
                ps.setInt(2, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        order = mapHeader(rs);
                    }
                }
            }
            if (order == null) {
                return null;
            }
            order.setItems(getItemsForOrder(conn, orderId));
            return order;
        } catch (SQLException e) {
            logger.error("Error fetching advance order {}", orderId, e);
            return null;
        }
    }

    public AdvanceOrder getAdvanceOrderByNo(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) return null;
        try (Connection conn = DatabaseUtil.getConnection()) {
            AdvanceOrder order = null;
            String sql = "SELECT ao.*, u.username AS created_by_username FROM advance_order ao " +
                    "LEFT JOIN app_user u ON ao.created_by = u.id AND u.tenant_id = ao.tenant_id " +
                    "WHERE ao.order_no = ? AND ao.tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, orderNo);
                ps.setInt(2, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        order = mapHeader(rs);
                    }
                }
            }
            if (order == null) return null;
            order.setItems(getItemsForOrder(conn, order.getId()));
            return order;
        } catch (SQLException e) {
            logger.error("Error fetching advance order by no {}", orderNo, e);
            return null;
        }
    }

    /** Counts orders by status for dashboard KPI stats. */
    public int countByStatus(String status) {
        String sql = "SELECT COUNT(*) FROM advance_order WHERE tenant_id = ? AND status = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, status);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            logger.error("Error counting advance orders by status", e);
            return 0;
        }
    }

    /** Returns total count of all active (non-terminal) orders for dashboard badge. */
    public int[] getAdvanceOrderStats() {
        String sql = "SELECT " +
                "COUNT(*) FILTER (WHERE status NOT IN ('CONVERTED','CANCELLED','EXPIRED')) AS active_count, " +
                "COUNT(*) FILTER (WHERE status = 'READY_FOR_PICKUP') AS ready_count " +
                "FROM advance_order WHERE tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new int[]{rs.getInt("active_count"), rs.getInt("ready_count")};
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching advance order stats", e);
        }
        return new int[]{0, 0};
    }

    // ═══════════════════════════════════════════════════════════════════════
    // UPDATE — Status changes
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Manually promote an order to READY_FOR_PICKUP (e.g. after pharmacist confirms).
     */
    public boolean markReadyForPickup(int orderId) {
        int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0;
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int tenantId = TenantContext.getCurrentTenantId();
                String currentStatus = getOrderStatus(conn, orderId, tenantId);
                if (currentStatus == null) {
                    logger.warn("Cannot mark order {} as ready: order not found for tenant {}", orderId, tenantId);
                    return false;
                }
                if (STATUS_READY_FOR_PICKUP.equals(currentStatus)) {
                    conn.commit();
                    return true;
                }
                if (STATUS_CONVERTED.equals(currentStatus) || STATUS_CANCELLED.equals(currentStatus) || STATUS_EXPIRED.equals(currentStatus)) {
                    logger.warn("Cannot mark order {} as ready from terminal status {}", orderId, currentStatus);
                    return false;
                }
                if (!canMarkReadyForPickup(conn, orderId, tenantId)) {
                    logger.warn("Cannot mark order {} as ready: one or more items are not yet fully available.", orderId);
                    return false;
                }
                updateOrderStatus(conn, orderId, STATUS_READY_FOR_PICKUP, tenantId);
                logActivity(conn, orderId, "MARKED_READY",
                        "Order manually marked as Ready for Pickup.", userId, tenantId);
                conn.commit();
                return true;
            } catch (Exception e) {
                safeRollback(conn);
                logger.error("Error marking order {} as ready", orderId, e);
                return false;
            } finally {
                safeRestoreAutoCommit(conn, prev);
            }
        } catch (SQLException e) {
            logger.error("Connection error marking order ready", e);
            return false;
        }
    }

    /**
     * Cancels an order and releases all stock reservations.
     */
    public boolean cancelOrder(int orderId, String reason) {
        int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0;
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int tenantId = TenantContext.getCurrentTenantId();
                OrderCancellationContext order = lockOrderForCancellation(conn, orderId, tenantId);
                if (order == null || !isCancellableStatus(order.status())) {
                    logger.warn("Cannot cancel advance order {}: not found or not cancellable.", orderId);
                    return false;
                }
                BigDecimal refundableAmount = order.paidAmount().subtract(order.refundedAmount());
                if (refundableAmount.compareTo(BigDecimal.ZERO) > 0) {
                    logger.warn("Paid advance order {} requires explicit refund cancellation.", orderId);
                    return false;
                }

                releaseReservations(conn, orderId, tenantId);
                clearOutstandingShortagesForOrder(conn, orderId, tenantId);
                updateOrderStatus(conn, orderId, STATUS_CANCELLED, tenantId);

                String cancelItemsSql = "UPDATE advance_order_item SET item_status = 'CANCELLED' " +
                        "WHERE advance_order_id = ? AND item_status NOT IN ('CONVERTED') AND tenant_id = ?";
                try (PreparedStatement ps = conn.prepareStatement(cancelItemsSql)) {
                    ps.setInt(1, orderId);
                    ps.setInt(2, tenantId);
                    ps.executeUpdate();
                }

                logActivity(conn, orderId, "ORDER_CANCELLED",
                        "Order cancelled. Reason: " + (reason != null ? reason : "Not specified"),
                        userId, tenantId);
                conn.commit();
                return true;
            } catch (Exception e) {
                safeRollback(conn);
                logger.error("Error cancelling order {}", orderId, e);
                return false;
            } finally {
                safeRestoreAutoCommit(conn, prev);
            }
        } catch (SQLException e) {
            logger.error("Connection error cancelling order", e);
            return false;
        }
    }

    public boolean cancelPaidOrderWithRefund(int orderId, BigDecimal refundAmount,
                                             String refundMode, String externalReferenceNo, String reason) {
        int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0;
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int tenantId = TenantContext.getCurrentTenantId();
                OrderCancellationContext order = lockOrderForCancellation(conn, orderId, tenantId);
                if (order == null || !isCancellableStatus(order.status())) {
                    throw new IllegalStateException("Advance order is not cancellable.");
                }
                if (order.customerId() <= 0) {
                    throw new IllegalStateException("Paid advance order refund requires a linked customer.");
                }
                BigDecimal refundableAmount = order.paidAmount().subtract(order.refundedAmount());
                BigDecimal requestedRefund = refundAmount != null ? refundAmount : BigDecimal.ZERO;
                if (refundableAmount.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new IllegalStateException("Advance order has no refundable balance.");
                }
                if (requestedRefund.compareTo(refundableAmount) != 0) {
                    throw new IllegalArgumentException("Refund amount must equal the refundable advance amount Rs. "
                            + refundableAmount + ".");
                }
                if (refundMode == null || refundMode.isBlank()) {
                    throw new IllegalArgumentException("Refund mode is required.");
                }

                AdvanceOrderRefund refund = new AdvanceOrderRefund();
                refund.setAdvanceOrderId(orderId);
                refund.setCustomerId(order.customerId());
                refund.setAmount(requestedRefund);
                refund.setRefundMode(refundMode.trim());
                refund.setExternalReferenceNo(externalReferenceNo != null && !externalReferenceNo.isBlank()
                        ? externalReferenceNo.trim() : null);
                refund.setReason(reason != null && !reason.isBlank() ? reason.trim() : "Manual paid order cancellation");
                refund.setCreatedBy(userId);
                refund.setTenantId(tenantId);
                refund = refundDAO.insertRefund(conn, refund);

                // Advance order deposits are tracked separately and do not mutate the customer's
                // trade receivable ledger. GL voucher handles debiting CUSTOMER_ADVANCE.

                GeneralLedgerService.tryPostAdvanceRefundVoucher(conn, refund.getId(),
                        refund.getRefundDate().toLocalDate(), requestedRefund, refund.getRefundNo(), refundMode);

                releaseReservations(conn, orderId, tenantId);
                clearOutstandingShortagesForOrder(conn, orderId, tenantId);
                updateOrderStatus(conn, orderId, STATUS_CANCELLED, tenantId);
                updateRefundDate(conn, orderId, tenantId);

                String cancelItemsSql = "UPDATE advance_order_item SET item_status = 'CANCELLED' " +
                        "WHERE advance_order_id = ? AND item_status NOT IN ('CONVERTED') AND tenant_id = ?";
                try (PreparedStatement ps = conn.prepareStatement(cancelItemsSql)) {
                    ps.setInt(1, orderId);
                    ps.setInt(2, tenantId);
                    ps.executeUpdate();
                }

                logActivity(conn, orderId, "ADVANCE_REFUND_POSTED",
                        "Refund " + refund.getRefundNo() + " posted for Rs. " + requestedRefund
                                + " via " + refundMode + ".",
                        userId, tenantId);
                logActivity(conn, orderId, "ORDER_CANCELLED",
                        "Paid order cancelled with refund. Reason: "
                                + (reason != null && !reason.isBlank() ? reason : "Not specified"),
                        userId, tenantId);
                auditDAO.log(conn, "advance_order_refund", refund.getId(), "INSERT",
                        "Advance order " + order.orderNo() + " refunded Rs. " + requestedRefund
                                + " via " + refundMode);
                auditDAO.log(conn, "advance_order", orderId, "CANCEL_WITH_REFUND",
                        "Advance order " + order.orderNo() + " cancelled after refund " + refund.getRefundNo());

                conn.commit();
                return true;
            } catch (Exception e) {
                safeRollback(conn);
                logger.error("Error cancelling paid advance order {}", orderId, e);
                return false;
            } finally {
                safeRestoreAutoCommit(conn, prev);
            }
        } catch (SQLException e) {
            logger.error("Connection error cancelling paid advance order", e);
            return false;
        }
    }

    public BigDecimal getRefundableAmount(int orderId) {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection()) {
            OrderCancellationContext order = lockOrderForCancellation(conn, orderId, tenantId);
            if (order == null) {
                return BigDecimal.ZERO;
            }
            return order.paidAmount().subtract(order.refundedAmount()).max(BigDecimal.ZERO);
        } catch (SQLException e) {
            logger.error("Error fetching refundable amount for advance order {}", orderId, e);
            return BigDecimal.ZERO;
        }
    }

    /**
     * Marks an order as EXPIRED and releases reservations.
     */
    public boolean expireOrder(int orderId) {
        int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0;
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int tenantId = TenantContext.getCurrentTenantId();
                releaseReservations(conn, orderId, tenantId);
                clearOutstandingShortagesForOrder(conn, orderId, tenantId);
                updateOrderStatus(conn, orderId, STATUS_EXPIRED, tenantId);
                logActivity(conn, orderId, "ORDER_EXPIRED",
                        "Order expired — customer did not collect.", userId, tenantId);
                conn.commit();
                return true;
            } catch (Exception e) {
                safeRollback(conn);
                logger.error("Error expiring order {}", orderId, e);
                return false;
            } finally {
                safeRestoreAutoCommit(conn, prev);
            }
        } catch (SQLException e) {
            logger.error("Connection error expiring order", e);
            return false;
        }
    }

    /**
     * Automatically cancels unpaid advance orders older than the configured threshold.
     * Orders with any advance_amount_paid > 0 are deliberately ignored and require manual cancellation.
     */
    public void autoCancelUnpaidOrders() {
        int autoCancelDays = new AdvanceOrderSettingsDAO().getAutoCancelUnpaidDays();
        String query = "SELECT id FROM advance_order WHERE status IN ('PENDING', 'STOCK_AVAILABLE', 'PROCUREMENT_NEEDED', " +
                "'AWAITING_PROCUREMENT', 'PARTIALLY_READY', 'READY_FOR_PICKUP') " +
                "AND tenant_id = ? " +
                "AND COALESCE(advance_amount_paid, 0) <= 0 " +
                "AND created_at::date <= CURRENT_DATE - ?";
        List<Integer> idsToCancel = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(query)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setInt(2, autoCancelDays);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    idsToCancel.add(rs.getInt("id"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching unpaid orders for auto-cancellation", e);
            return;
        }

        for (Integer id : idsToCancel) {
            boolean success = cancelOrder(id, "System Auto-Cancel: " + autoCancelDays + "-day timeout without advance payment");
            if (success) {
                logger.info("Auto-cancelled unpaid advance order ID: {}", id);
            }
        }
    }

    /**
     * Called when procurement status changes — updates order items whose linked shortage is now fulfilled / awaiting.
     */
    public void syncFromProcurement(Connection conn, int tenantId) throws SQLException {
        String baseReservedExpr = "GREATEST(0, COALESCE(aoi.reserved_quantity, 0) - COALESCE(aoi.procured_quantity, 0))";
        String procuredExpr = "LEAST(COALESCE(aoi.quantity, 0), GREATEST(COALESCE(aoi.procured_quantity, 0), COALESCE(s.fulfilled_qty, 0)))";
        String totalProtectedExpr = "LEAST(COALESCE(aoi.quantity, 0), " + baseReservedExpr + " + " + procuredExpr + ")";
        String sql = "UPDATE advance_order_item aoi " +
                "SET item_status = CASE " +
                "  WHEN " + totalProtectedExpr + " >= COALESCE(aoi.quantity, 0) THEN 'PROCURED' " +
                "  WHEN COALESCE(s.status, 'Pending') IN ('Ordered', 'Partially Fulfilled', 'Fulfilled') " +
                "       THEN 'AWAITING_PROCUREMENT' " +
                "  WHEN COALESCE(s.status, 'Pending') = 'Pending' THEN 'PROCUREMENT_NEEDED' " +
                "  WHEN COALESCE(s.status, 'Pending') = 'Cleared' THEN 'PROCUREMENT_NEEDED' " +
                "  ELSE aoi.item_status END, " +
                "procured_quantity = " + procuredExpr + ", " +
                "reserved_quantity = " + totalProtectedExpr + " " +
                "FROM shortage s " +
                "WHERE aoi.shortage_id = s.id " +
                "  AND aoi.tenant_id = ? " +
                "  AND s.tenant_id = aoi.tenant_id " +
                "  AND aoi.item_status NOT IN ('CANCELLED', 'CONVERTED')";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.executeUpdate();
        }

        recomputeOrderStatuses(conn, tenantId);
    }

    public void syncFromProcurementReceipts(Connection conn,
                                            int purchaseInvoiceId,
                                            List<ShortageDAO.FulfillmentAllocation> allocations) throws SQLException {
        if (conn == null || allocations == null || allocations.isEmpty()) {
            return;
        }

        int tenantId = TenantContext.getCurrentTenantId();
        Map<Integer, OrderItemProcurementLink> linksByShortageId = loadOrderItemLinksByShortageId(conn, allocations, tenantId);
        if (linksByShortageId.isEmpty()) {
            return;
        }
        Set<Integer> affectedOrderIds = new LinkedHashSet<>();
        for (OrderItemProcurementLink link : linksByShortageId.values()) {
            if (link != null && link.orderId() > 0) {
                affectedOrderIds.add(link.orderId());
            }
        }

        String insertSql = "INSERT INTO advance_order_item_receipt " +
                "(advance_order_id, advance_order_item_id, shortage_id, purchase_invoice_id, batch_id, batch_no, " +
                "expiry_date, quantity_received, vendor_id, tenant_id, received_at) " +
                "VALUES (?,?,?,?,?,?,?,?,?,?,NOW())";

        try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
            for (ShortageDAO.FulfillmentAllocation allocation : allocations) {
                if (allocation == null || allocation.shortageId() <= 0 || allocation.allocatedQty() <= 0) {
                    continue;
                }
                OrderItemProcurementLink link = linksByShortageId.get(allocation.shortageId());
                if (link == null) {
                    continue;
                }
                ps.setInt(1, link.orderId());
                ps.setInt(2, link.orderItemId());
                ps.setInt(3, allocation.shortageId());
                ps.setInt(4, purchaseInvoiceId > 0 ? purchaseInvoiceId : allocation.purchaseInvoiceId());
                if (allocation.batchId() > 0) {
                    ps.setInt(5, allocation.batchId());
                } else {
                    ps.setNull(5, Types.INTEGER);
                }
                ps.setString(6, allocation.batchNo());
                ps.setObject(7, allocation.expiryDate() != null ? Date.valueOf(allocation.expiryDate()) : null);
                ps.setInt(8, allocation.allocatedQty());
                ps.setObject(9, allocation.vendorId(), Types.INTEGER);
                ps.setInt(10, tenantId);
                ps.addBatch();
            }
            ps.executeBatch();
        }

        syncFromProcurement(conn, tenantId);
        recomputeEstimatedTotals(conn, tenantId, affectedOrderIds);
    }

    /**
     * Marks an order as CONVERTED after the POS sale is finalised.
     *
     * @param orderId Advance order
     * @param saleInvoiceId The generated sales_invoice.id
     */
    public boolean markConverted(int orderId, int saleInvoiceId) {
        return markConvertedByReference(orderId, null, saleInvoiceId);
    }

    public boolean markConvertedByReference(Integer orderId, String orderNo, int saleInvoiceId) {
        int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0;
        String itemSql = "UPDATE advance_order_item SET item_status = 'CONVERTED' " +
                "WHERE advance_order_id = ? AND item_status NOT IN ('CANCELLED') AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                int tenantId = TenantContext.getCurrentTenantId();
                Integer resolvedOrderId = resolveAdvanceOrderId(conn, orderId, orderNo, tenantId);
                if (resolvedOrderId == null || resolvedOrderId <= 0) {
                    logger.warn("Could not resolve advance order for conversion. orderId={}, orderNo={}", orderId, orderNo);
                    return false;
                }
                if (updateConvertedOrder(conn, resolvedOrderId, saleInvoiceId, tenantId) == 0) {
                    logger.warn("Advance order {} was not updated to converted status.", resolvedOrderId);
                    return false;
                }
                try (PreparedStatement ps = conn.prepareStatement(itemSql)) {
                    ps.setInt(1, resolvedOrderId);
                    ps.setInt(2, tenantId);
                    ps.executeUpdate();
                }
                logActivity(conn, resolvedOrderId, "ORDER_CONVERTED",
                        "Order converted to sale invoice #" + saleInvoiceId, userId, tenantId);
                conn.commit();
                return true;
            } catch (Exception e) {
                safeRollback(conn);
                logger.error("Error marking order {} / {} as converted", orderId, orderNo, e);
                return false;
            } finally {
                safeRestoreAutoCommit(conn, prev);
            }
        } catch (SQLException e) {
            logger.error("Connection error marking order converted", e);
            return false;
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // INTERNAL — Helper methods
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Computes effective available stock = current_stock minus stock already reserved by active advance orders.
     */
    private int getAvailableStock(Connection conn, int itemId, Integer variantId, int tenantId) throws SQLException {
        if (variantId != null && variantId > 0) {
            String variantSql = "SELECT " +
                    "  COALESCE(iv.current_stock, 0) - " +
                    "  COALESCE((SELECT SUM(GREATEST(COALESCE(aoi.reserved_quantity, 0), COALESCE(aoi.procured_quantity, 0))) " +
                    "    FROM advance_order_item aoi " +
                    "    JOIN advance_order ao ON ao.id = aoi.advance_order_id " +
                    "    WHERE aoi.item_id = ? AND aoi.variant_id = ? AND aoi.tenant_id = ? " +
                    "      AND ao.status NOT IN ('CANCELLED','EXPIRED','CONVERTED')), 0) AS available " +
                    "FROM item_variant iv WHERE iv.id = ? AND iv.item_id = ? AND iv.tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(variantSql)) {
                ps.setInt(1, itemId);
                ps.setInt(2, variantId);
                ps.setInt(3, tenantId);
                ps.setInt(4, variantId);
                ps.setInt(5, itemId);
                ps.setInt(6, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Math.max(0, rs.getInt("available")) : 0;
                }
            }
        }
        String sql = "SELECT " +
                "  COALESCE(i.current_stock, 0) - " +
                "  COALESCE((SELECT SUM(GREATEST(COALESCE(aoi.reserved_quantity, 0), COALESCE(aoi.procured_quantity, 0))) " +
                "    FROM advance_order_item aoi " +
                "    JOIN advance_order ao ON ao.id = aoi.advance_order_id " +
                "    WHERE aoi.item_id = ? AND aoi.tenant_id = ? " +
                "      AND ao.status NOT IN ('CANCELLED','EXPIRED','CONVERTED')), 0) AS available " +
                "FROM item i WHERE i.id = ? AND i.tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, tenantId);
            ps.setInt(3, itemId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Math.max(0, rs.getInt("available")) : 0;
            }
        }
    }

    private void insertOrderItem(Connection conn, int orderId, AdvanceOrderItem item,
                                 String itemStatus, int reservedQty,
                                 Integer shortageId, int tenantId) throws SQLException {
        String sql = "INSERT INTO advance_order_item " +
                "(advance_order_id, item_id, variant_id, variant_name, item_name, generic_name, quantity, reserved_quantity, " +
                "procured_quantity, unit_mrp, item_status, shortage_id, notes, tenant_id) " +
                "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setObject(2, item.getItemId() > 0 ? item.getItemId() : null);
            ps.setObject(3, item.getVariantId() != null && item.getVariantId() > 0 ? item.getVariantId() : null);
            ps.setString(4, item.getVariantName());
            ps.setString(5, item.getItemName());
            ps.setString(6, item.getGenericName());
            ps.setInt(7, item.getQuantity());
            ps.setInt(8, reservedQty);
            ps.setInt(9, 0);
            ps.setBigDecimal(10, item.getUnitMrp() != null ? item.getUnitMrp() : BigDecimal.ZERO);
            ps.setString(11, itemStatus);
            ps.setObject(12, shortageId);
            ps.setString(13, item.getNotes());
            ps.setInt(14, tenantId);
            ps.executeUpdate();
        }
    }

    private Integer createShortageTicket(Connection conn, int itemId, int qty, int tenantId) throws SQLException {
        String sql = "INSERT INTO shortage (item_id, requested_qty, status, tenant_id) " +
                "VALUES (?, ?, 'Pending', ?) RETURNING id";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, qty);
            ps.setInt(3, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : null;
            }
        }
    }
    
    private String evaluateHeaderStatusFromItems(Connection conn, int orderId, int tenantId) throws SQLException {
        List<String> statuses = new ArrayList<>();
        String sql = "SELECT item_status FROM advance_order_item WHERE advance_order_id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    statuses.add(rs.getString("item_status"));
                }
            }
        }
        String newStatus = deriveOrderStatus(statuses);
        return newStatus != null ? newStatus : STATUS_PENDING;
    }

    public UnblockResult findBlockingOrder(int itemId) {
        int tenantId = TenantContext.getCurrentTenantId();
        String findSql = "SELECT ao.id as ao_id, ao.order_no, ao.customer_name, aoi.id as aoi_id, aoi.reserved_quantity " +
                "FROM advance_order ao " +
                "JOIN advance_order_item aoi ON ao.id = aoi.advance_order_id " +
                "WHERE aoi.item_id = ? AND aoi.reserved_quantity > 0 " +
                "AND ao.status NOT IN ('CANCELLED','EXPIRED','CONVERTED') " +
                "AND ao.advance_amount_paid <= 0 " +
                "AND ao.tenant_id = ? AND aoi.tenant_id = ? " +
                "ORDER BY ao.created_at DESC LIMIT 1";
                
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(findSql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    UnblockResult result = new UnblockResult(true, rs.getString("order_no"), rs.getString("customer_name"), rs.getInt("reserved_quantity"));
                    result.aoId = rs.getInt("ao_id");
                    result.aoiId = rs.getInt("aoi_id");
                    return result;
                }
            }
        } catch (SQLException e) {
            logger.error("DB Error in findBlockingOrder", e);
        }
        return new UnblockResult(false, null, null, 0);
    }

    public boolean unblockOrder(int itemId, int aoId, int aoiId, int reservedQty) {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                Integer shortageId = createShortageTicket(conn, itemId, reservedQty, tenantId);
                String updateAoi = "UPDATE advance_order_item SET reserved_quantity = 0, item_status = ?, shortage_id = ? WHERE id = ?";
                try (PreparedStatement ps = conn.prepareStatement(updateAoi)) {
                    ps.setString(1, ITEM_STATUS_AWAITING_PROCUREMENT);
                    ps.setObject(2, shortageId);
                    ps.setInt(3, aoiId);
                    ps.executeUpdate();
                }
                
                String headerStatus = evaluateHeaderStatusFromItems(conn, aoId, tenantId);
                updateOrderStatus(conn, aoId, headerStatus, tenantId);
                
                conn.commit();
                return true;
            } catch (Exception e) {
                conn.rollback();
                logger.error("Failed to unblock item", e);
            } finally {
                conn.setAutoCommit(prev);
            }
        } catch (SQLException e) {
            logger.error("DB Error in unblockOrder", e);
        }
        return false;
    }


    private Set<String> autoCreateProcurementOrders(Connection conn,
                                                    List<ProcurementRequest> procurementRequests,
                                                    int tenantId) throws SQLException {
        if (procurementRequests == null || procurementRequests.isEmpty()) {
            return Set.of();
        }

        Map<Integer, List<Integer>> shortageIdsByVendor = new LinkedHashMap<>();
        for (ProcurementRequest request : procurementRequests) {
            if (request == null || request.shortageId() == null || request.shortageId() <= 0) {
                continue;
            }
            Integer vendorId = resolvePreferredVendorId(conn, request.itemId(), tenantId);
            shortageIdsByVendor.computeIfAbsent(vendorId, ignored -> new ArrayList<>()).add(request.shortageId());
        }
        if (shortageIdsByVendor.isEmpty()) {
            return Set.of();
        }

        String sql = "UPDATE shortage SET status = 'Ordered', vendor_id = ?, order_ref = ?, ordered_at = ?, " +
                "fulfilled_at = NULL, fulfilled_purchase_invoice_id = NULL WHERE id = ? AND tenant_id = ?";
        Timestamp orderedAt = Timestamp.valueOf(LocalDateTime.now());
        Set<String> orderRefs = new LinkedHashSet<>();
        int sequence = 1;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (Map.Entry<Integer, List<Integer>> entry : shortageIdsByVendor.entrySet()) {
                String orderRef = generateProcurementOrderRef(sequence++);
                orderRefs.add(orderRef);
                Integer vendorId = entry.getKey();
                for (Integer shortageId : entry.getValue()) {
                    if (vendorId != null && vendorId > 0) {
                        ps.setInt(1, vendorId);
                    } else {
                        ps.setNull(1, Types.INTEGER);
                    }
                    ps.setString(2, orderRef);
                    ps.setTimestamp(3, orderedAt);
                    ps.setInt(4, shortageId);
                    ps.setInt(5, tenantId);
                    ps.addBatch();
                }
            }
            ps.executeBatch();
        }
        return orderRefs;
    }

    private Integer resolvePreferredVendorId(Connection conn, int itemId, int tenantId) throws SQLException {
        if (itemId <= 0) {
            return null;
        }

        String recentPurchaseSql = "SELECT p.vendor_id FROM purchase_item pi " +
                "JOIN purchase_invoice p ON pi.purchase_id = p.id AND p.tenant_id = pi.tenant_id " +
                "WHERE pi.item_id = ? AND pi.tenant_id = ? AND p.vendor_id IS NOT NULL " +
                "ORDER BY p.invoice_date DESC, p.id DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(recentPurchaseSql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int vendorId = rs.getInt(1);
                    return vendorId > 0 ? vendorId : null;
                }
            }
        }

        String batchSql = "SELECT vendor_id FROM item_batch " +
                "WHERE item_id = ? AND tenant_id = ? AND vendor_id IS NOT NULL " +
                "ORDER BY created_at DESC NULLS LAST, id DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(batchSql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int vendorId = rs.getInt(1);
                    return vendorId > 0 ? vendorId : null;
                }
            }
        }
        return null;
    }

    private void updateOrderStatus(Connection conn, int orderId, String status, int tenantId) throws SQLException {
        String sql = "UPDATE advance_order SET status = ?, updated_at = NOW() " +
                "WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setInt(2, orderId);
            ps.setInt(3, tenantId);
            ps.executeUpdate();
        }
    }

    private String getOrderStatus(Connection conn, int orderId, int tenantId) throws SQLException {
        String sql = "SELECT status FROM advance_order WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getString(1);
                }
            }
        }
        return null;
    }

    private boolean canMarkReadyForPickup(Connection conn, int orderId, int tenantId) throws SQLException {
        String sql = "SELECT " +
                "COALESCE(SUM(CASE WHEN item_status NOT IN ('CANCELLED', 'CONVERTED') THEN 1 ELSE 0 END), 0) AS active_item_count, " +
                "COALESCE(SUM(CASE WHEN item_status IN ('IN_STOCK', 'RESERVED', 'PROCURED') THEN 1 ELSE 0 END), 0) AS ready_item_count " +
                "FROM advance_order_item WHERE advance_order_id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return false;
                }
                int activeItems = rs.getInt("active_item_count");
                int readyItems = rs.getInt("ready_item_count");
                return activeItems > 0 && activeItems == readyItems;
            }
        }
    }

    private void postAdvanceReceiptAccounting(Connection conn, int orderId, String orderNo, int customerId,
                                              BigDecimal amount, String paymentMode, int userId, int tenantId)
            throws SQLException {
        // The customer advance deposit is tagged specifically to this advance order (held in advance_amount_paid)
        // and GL CUSTOMER_ADVANCE account 2100. It must NOT reduce the customer's trade receivable (customer_ledger),
        // because the customer may have outstanding credit dues for previously delivered goods.
        // The deposit will be credited against the sale invoice upon conversion at POS.

        GeneralLedgerService.tryPostAdvanceReceiptVoucher(conn, orderId, LocalDateTime.now().toLocalDate(),
                amount, orderNo, paymentMode);
        auditDAO.log(conn, "advance_order", orderId, "ADVANCE_RECEIPT",
                "Advance received Rs. " + amount + " via " + paymentMode
                        + (userId > 0 ? " by user " + userId : ""));
    }

    private OrderCancellationContext lockOrderForCancellation(Connection conn, int orderId, int tenantId)
            throws SQLException {
        String sql = "SELECT id, order_no, customer_id, status, COALESCE(advance_amount_paid, 0) AS paid_amount " +
                "FROM advance_order WHERE id = ? AND tenant_id = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                BigDecimal refundedAmount = refundDAO.getRefundedAmount(conn, orderId, tenantId);
                return new OrderCancellationContext(
                        JdbcUtil.safeGetInt(rs, "id"),
                        JdbcUtil.safeGetString(rs, "order_no"),
                        JdbcUtil.safeGetInt(rs, "customer_id"),
                        JdbcUtil.safeGetString(rs, "status"),
                        JdbcUtil.safeGetBigDecimal(rs, "paid_amount"),
                        refundedAmount);
            }
        }
    }

    private boolean isCancellableStatus(String status) {
        return status != null
                && !STATUS_CONVERTED.equals(status)
                && !STATUS_CANCELLED.equals(status)
                && !STATUS_EXPIRED.equals(status);
    }

    private void updateRefundDate(Connection conn, int orderId, int tenantId) throws SQLException {
        String sql = "UPDATE advance_order SET refund_date = CURRENT_TIMESTAMP, updated_at = NOW() " +
                "WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setInt(2, tenantId);
            ps.executeUpdate();
        }
    }

    private void releaseReservations(Connection conn, int orderId, int tenantId) throws SQLException {
        String sql = "UPDATE advance_order_item SET reserved_quantity = 0 " +
                "WHERE advance_order_id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setInt(2, tenantId);
            ps.executeUpdate();
        }
    }

    private void clearOutstandingShortagesForOrder(Connection conn, int orderId, int tenantId) throws SQLException {
        String sql = "UPDATE shortage s SET status = 'Cleared' " +
                "FROM advance_order_item aoi " +
                "WHERE aoi.advance_order_id = ? " +
                "  AND aoi.shortage_id = s.id " +
                "  AND s.tenant_id = ? " +
                "  AND COALESCE(s.requested_qty, 0) > COALESCE(s.fulfilled_qty, 0) " +
                "  AND s.status IN ('Pending', 'Ordered', 'Partially Fulfilled')";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setInt(2, tenantId);
            ps.executeUpdate();
        }
    }

    private void logActivity(Connection conn, int orderId, String action,
                             String description, int userId, int tenantId) throws SQLException {
        String sql = "INSERT INTO advance_order_activity_log " +
                "(advance_order_id, action, description, performed_by, tenant_id) " +
                "VALUES (?,?,?,?,?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setString(2, action);
            ps.setString(3, description);
            ps.setObject(4, userId > 0 ? userId : null);
            ps.setInt(5, tenantId);
            ps.executeUpdate();
        }
    }

    /**
     * Re-evaluates the header status for every active order based on its items' statuses.
     * Call this after procurement events change item statuses.
     */
    private void recomputeOrderStatuses(Connection conn, int tenantId) throws SQLException {
        String findSql = "SELECT DISTINCT ao.id FROM advance_order ao " +
                "JOIN advance_order_item aoi ON ao.id = aoi.advance_order_id " +
                "WHERE ao.tenant_id = ? AND ao.status NOT IN ('CONVERTED','CANCELLED','EXPIRED','READY_FOR_PICKUP')";
        List<Integer> orderIds = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(findSql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    orderIds.add(rs.getInt(1));
                }
            }
        }
        recomputeOrderStatuses(conn, tenantId, orderIds);
    }

    private void recomputeOrderStatuses(Connection conn, int tenantId, Collection<Integer> orderIds) throws SQLException {
        if (orderIds == null || orderIds.isEmpty()) {
            return;
        }

        for (int oid : orderIds) {
            List<String> itemStatuses = getItemStatusesForOrder(conn, oid, tenantId);
            String newStatus = deriveOrderStatus(itemStatuses);
            if (newStatus != null) {
                updateOrderStatus(conn, oid, newStatus, tenantId);
            }
        }
    }

    private void recomputeEstimatedTotals(Connection conn, int tenantId, Collection<Integer> orderIds) throws SQLException {
        if (orderIds == null || orderIds.isEmpty()) {
            return;
        }

        List<AdvanceOrder> ordersToUpdate = new ArrayList<>();
        for (Integer orderId : orderIds) {
            if (orderId == null || orderId <= 0) {
                continue;
            }
            List<AdvanceOrderItem> items = getItemsForOrder(conn, orderId);
            Map<Integer, BigDecimal> batchMrpById = loadBatchMrpById(conn, items, tenantId);
            // Load effective pack sizes (ratio) so we can convert unit-qty → pack count correctly
            Map<Integer, BigDecimal> packSizeByItemId = loadItemPackSizes(conn, items, tenantId);
            BigDecimal orderTotal = BigDecimal.ZERO;
            for (AdvanceOrderItem item : items) {
                if (item == null || item.getQuantity() <= 0) {
                    continue;
                }
                BigDecimal fallbackMrp = item.getUnitMrp() != null ? item.getUnitMrp() : BigDecimal.ZERO;
                // Pack size for this item (number of individual units per pack/strip)
                BigDecimal itemPackSize = packSizeByItemId.getOrDefault(item.getItemId(), BigDecimal.ONE);
                BigDecimal receivedValue = BigDecimal.ZERO;
                int receivedQty = 0;
                if (item.getProcurementReceipts() != null) {
                    for (AdvanceOrderProcurementReceipt receipt : item.getProcurementReceipts()) {
                        if (receipt == null || receipt.getQuantityReceived() <= 0) {
                            continue;
                        }
                        // batchMrp is the PACK price (e.g. ₹241.28 per strip of 15).
                        // receipt.getQuantityReceived() is in INDIVIDUAL units (e.g. 15 tablets).
                        // Use calculateTotalValue to normalise: mrp × (units / packSize).
                        BigDecimal batchMrp = receipt.getBatchId() != null && receipt.getBatchId() > 0
                                ? batchMrpById.getOrDefault(receipt.getBatchId(), fallbackMrp)
                                : fallbackMrp;
                        receivedValue = receivedValue.add(
                                PharmacyQuantityUtil.calculateTotalValue(
                                        batchMrp, 0, receipt.getQuantityReceived(), itemPackSize));
                        receivedQty += receipt.getQuantityReceived();
                    }
                }
                int effectiveReceivedQty = Math.min(item.getQuantity(), Math.max(0, receivedQty));
                int remainingQty = Math.max(0, item.getQuantity() - effectiveReceivedQty);
                BigDecimal lineTotal = receivedValue.add(
                        PharmacyQuantityUtil.calculateTotalValue(fallbackMrp, 0, remainingQty, itemPackSize));
                // Keep unit_mrp as the pack-level price (not per-tablet), consistent with how
                // the form saves it and how AdvanceOrderPrintLayout uses it.
                BigDecimal effectivePackCount = PharmacyQuantityUtil.computeEffectivePackCount(
                        0, item.getQuantity(), itemPackSize);
                BigDecimal effectiveUnitMrp = effectivePackCount.compareTo(BigDecimal.ZERO) > 0
                        ? lineTotal.divide(effectivePackCount, 2, RoundingMode.HALF_UP)
                        : fallbackMrp;
                item.setUnitMrp(effectiveUnitMrp);
                orderTotal = orderTotal.add(lineTotal);
            }

            updateOrderItemUnitMrp(conn, items, tenantId);
            AdvanceOrder order = new AdvanceOrder();
            order.setId(orderId);
            order.setEstimatedTotalAmount(orderTotal.setScale(2, RoundingMode.HALF_UP));
            ordersToUpdate.add(order);
        }

        updateOrderEstimatedTotals(conn, tenantId, ordersToUpdate);
    }

    private Map<Integer, BigDecimal> loadBatchMrpById(Connection conn,
                                                      List<AdvanceOrderItem> items,
                                                      int tenantId) throws SQLException {
        Set<Integer> batchIds = new LinkedHashSet<>();
        for (AdvanceOrderItem item : items) {
            if (item == null || item.getProcurementReceipts() == null) {
                continue;
            }
            for (AdvanceOrderProcurementReceipt receipt : item.getProcurementReceipts()) {
                if (receipt != null && receipt.getBatchId() != null && receipt.getBatchId() > 0) {
                    batchIds.add(receipt.getBatchId());
                }
            }
        }
        if (batchIds.isEmpty()) {
            return Map.of();
        }

        String sql = "SELECT id, mrp FROM item_batch WHERE tenant_id = ? AND id IN (" + buildPlaceholders(batchIds.size()) + ")";
        Map<Integer, BigDecimal> mrpByBatchId = new LinkedHashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int paramIndex = 1;
            ps.setInt(paramIndex++, tenantId);
            for (Integer batchId : batchIds) {
                ps.setInt(paramIndex++, batchId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    mrpByBatchId.put(JdbcUtil.safeGetInt(rs, "id"), JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                }
            }
        }
        return mrpByBatchId;
    }

    /**
     * Loads the effective pack size (ratio) for each item referenced in the given item list.
     * The result map (itemId → packSize) is used by {@link #recomputeEstimatedTotals} to
     * convert individual-unit quantities to pack counts before multiplying by the pack MRP.
     */
    private Map<Integer, BigDecimal> loadItemPackSizes(Connection conn,
                                                        List<AdvanceOrderItem> items,
                                                        int tenantId) throws SQLException {
        Set<Integer> itemIds = new LinkedHashSet<>();
        for (AdvanceOrderItem item : items) {
            if (item != null && item.getItemId() > 0) {
                itemIds.add(item.getItemId());
            }
        }
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        // Use GREATEST of ratio and pack_size (whichever is bigger and > 1) as the effective pack size.
        String sql = "SELECT id, GREATEST(COALESCE(ratio, 1), COALESCE(pack_size, 1)) AS eff_pack_size " +
                "FROM item WHERE tenant_id = ? AND id IN (" + buildPlaceholders(itemIds.size()) + ")";
        Map<Integer, BigDecimal> packSizeByItemId = new LinkedHashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int paramIndex = 1;
            ps.setInt(paramIndex++, tenantId);
            for (Integer id : itemIds) {
                ps.setInt(paramIndex++, id);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal ps2 = JdbcUtil.safeGetBigDecimal(rs, "eff_pack_size");
                    packSizeByItemId.put(JdbcUtil.safeGetInt(rs, "id"),
                            ps2 != null && ps2.compareTo(BigDecimal.ONE) > 0 ? ps2 : BigDecimal.ONE);
                }
            }
        }
        return packSizeByItemId;
    }

    private void updateOrderItemUnitMrp(Connection conn, List<AdvanceOrderItem> items, int tenantId) throws SQLException {
        if (items == null || items.isEmpty()) {
            return;
        }
        String sql = "UPDATE advance_order_item SET unit_mrp = ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (AdvanceOrderItem item : items) {
                if (item == null || item.getId() <= 0) {
                    continue;
                }
                ps.setBigDecimal(1, item.getUnitMrp() != null ? item.getUnitMrp() : BigDecimal.ZERO);
                ps.setInt(2, item.getId());
                ps.setInt(3, tenantId);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private void updateOrderEstimatedTotals(Connection conn,
                                            int tenantId,
                                            List<AdvanceOrder> orders) throws SQLException {
        if (orders == null || orders.isEmpty()) {
            return;
        }
        String sql = "UPDATE advance_order SET estimated_total_amount = ?, updated_at = NOW() " +
                "WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (AdvanceOrder order : orders) {
                if (order == null || order.getId() <= 0) {
                    continue;
                }
                ps.setBigDecimal(1, order.getEstimatedTotalAmount() != null
                        ? order.getEstimatedTotalAmount()
                        : BigDecimal.ZERO);
                ps.setInt(2, order.getId());
                ps.setInt(3, tenantId);
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private List<String> getItemStatusesForOrder(Connection conn, int orderId, int tenantId) throws SQLException {
        List<String> statuses = new ArrayList<>();
        String sql = "SELECT item_status FROM advance_order_item " +
                "WHERE advance_order_id = ? AND tenant_id = ? AND item_status <> 'CANCELLED'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    statuses.add(rs.getString(1));
                }
            }
        }
        return statuses;
    }

    static List<String> expandStatusFilter(String statusFilter) {
        if (statusFilter == null || statusFilter.isBlank() || "ALL".equalsIgnoreCase(statusFilter)) {
            return List.of();
        }
        if (STATUS_PENDING.equalsIgnoreCase(statusFilter)) {
            return List.of(
                    STATUS_PENDING,
                    STATUS_STOCK_AVAILABLE
            );
        }
        if ("PROCUREMENT".equalsIgnoreCase(statusFilter)) {
            return List.of(
                    STATUS_PROCUREMENT_NEEDED,
                    STATUS_AWAITING_PROCUREMENT,
                    STATUS_PARTIALLY_READY
            );
        }
        return List.of(statusFilter);
    }

    private String deriveOrderStatus(List<String> itemStatuses) {
        if (itemStatuses.isEmpty()) {
            return null;
        }
        boolean allReady = itemStatuses.stream().allMatch(s ->
                ITEM_STATUS_RESERVED.equals(s) || ITEM_STATUS_PROCURED.equals(s));
        boolean anyNeedsProcurement = itemStatuses.stream().anyMatch(s ->
                ITEM_STATUS_PROCUREMENT_NEEDED.equals(s));
        boolean anyAwaiting = itemStatuses.stream().anyMatch(s ->
                ITEM_STATUS_AWAITING_PROCUREMENT.equals(s));
        boolean anyReady = itemStatuses.stream().anyMatch(s ->
                ITEM_STATUS_PROCURED.equals(s) || ITEM_STATUS_RESERVED.equals(s));

        if (allReady) {
            return STATUS_STOCK_AVAILABLE;
        }
        if (anyNeedsProcurement) {
            return STATUS_PROCUREMENT_NEEDED;
        }
        if (anyAwaiting && anyReady) {
            return STATUS_PARTIALLY_READY;
        }
        if (anyAwaiting) {
            return STATUS_AWAITING_PROCUREMENT;
        }
        return null;
    }

    private void appendStatusFilterClause(StringBuilder sql, String column, int statusCount) {
        if (statusCount <= 0) {
            return;
        }
        if (statusCount == 1) {
            sql.append("AND ").append(column).append(" = ? ");
            return;
        }
        sql.append("AND ").append(column).append(" IN (");
        for (int i = 0; i < statusCount; i++) {
            if (i > 0) {
                sql.append(", ");
            }
            sql.append("?");
        }
        sql.append(") ");
    }

    private Integer resolveAdvanceOrderId(Connection conn, Integer orderId, String orderNo, int tenantId) throws SQLException {
        if (orderId != null && orderId > 0) {
            return orderId;
        }
        if (orderNo == null || orderNo.isBlank()) {
            return null;
        }
        String sql = "SELECT id FROM advance_order WHERE order_no = ? AND tenant_id = ? ORDER BY id DESC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, orderNo.trim());
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("id");
                }
            }
        }
        return null;
    }

    private int updateConvertedOrder(Connection conn, int orderId, int saleInvoiceId, int tenantId) throws SQLException {
        String sql = "UPDATE advance_order SET status = 'CONVERTED', converted_sale_id = ?, " +
                "updated_at = NOW() WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, saleInvoiceId);
            ps.setInt(2, orderId);
            ps.setInt(3, tenantId);
            return ps.executeUpdate();
        }
    }

    private List<AdvanceOrderItem> getItemsForOrder(Connection conn, int orderId) throws SQLException {
        List<AdvanceOrderItem> items = new ArrayList<>();
        String sql = "SELECT aoi.*, COALESCE(iv.current_stock, i.current_stock) AS live_stock " +
                "FROM advance_order_item aoi " +
                "LEFT JOIN item i ON aoi.item_id = i.id AND i.tenant_id = aoi.tenant_id " +
                "LEFT JOIN item_variant iv ON aoi.variant_id = iv.id AND iv.tenant_id = aoi.tenant_id " +
                "WHERE aoi.advance_order_id = ? ORDER BY aoi.id";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapItem(rs));
                }
            }
        }
        loadReceiptsForItems(conn, items);
        return items;
    }

    private void loadItemsForOrders(Connection conn, List<AdvanceOrder> orders) throws SQLException {
        if (orders == null || orders.isEmpty()) {
            return;
        }

        Map<Integer, AdvanceOrder> ordersById = new LinkedHashMap<>();
        List<Integer> orderIds = new ArrayList<>();
        for (AdvanceOrder o : orders) {
            if (o == null || o.getId() <= 0) {
                continue;
            }
            o.setItems(new ArrayList<>());
            ordersById.put(o.getId(), o);
            orderIds.add(o.getId());
        }
        if (orderIds.isEmpty()) {
            return;
        }

        String sql = "SELECT aoi.*, COALESCE(iv.current_stock, i.current_stock) AS live_stock " +
                "FROM advance_order_item aoi " +
                "LEFT JOIN item i ON aoi.item_id = i.id AND i.tenant_id = aoi.tenant_id " +
                "LEFT JOIN item_variant iv ON aoi.variant_id = iv.id AND iv.tenant_id = aoi.tenant_id " +
                "WHERE aoi.advance_order_id IN (" + buildPlaceholders(orderIds.size()) + ") " +
                "ORDER BY aoi.advance_order_id, aoi.id";

        List<AdvanceOrderItem> allItems = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int paramIndex = 1;
            for (Integer orderId : orderIds) {
                ps.setInt(paramIndex++, orderId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    AdvanceOrderItem item = mapItem(rs);
                    allItems.add(item);
                    AdvanceOrder order = ordersById.get(item.getAdvanceOrderId());
                    if (order != null) {
                        order.getItems().add(item);
                    }
                }
            }
        }

        if (!allItems.isEmpty()) {
            loadReceiptsForItems(conn, allItems);
        }
    }

    private void loadReceiptsForItems(Connection conn, List<AdvanceOrderItem> items) throws SQLException {
        if (items == null || items.isEmpty()) {
            return;
        }

        Map<Integer, AdvanceOrderItem> itemsById = new LinkedHashMap<>();
        List<Integer> itemIds = new ArrayList<>();
        for (AdvanceOrderItem item : items) {
            if (item == null || item.getId() <= 0) {
                continue;
            }
            item.setProcurementReceipts(new ArrayList<>());
            itemsById.put(item.getId(), item);
            itemIds.add(item.getId());
        }
        if (itemIds.isEmpty()) {
            return;
        }

        String sql = "SELECT aor.*, v.name AS vendor_name " +
                "FROM advance_order_item_receipt aor " +
                "LEFT JOIN vendor v ON aor.vendor_id = v.id AND v.tenant_id = aor.tenant_id " +
                "WHERE aor.advance_order_item_id IN (" + buildPlaceholders(itemIds.size()) + ") " +
                "ORDER BY aor.received_at ASC, aor.id ASC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int paramIndex = 1;
            for (Integer itemId : itemIds) {
                ps.setInt(paramIndex++, itemId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    AdvanceOrderProcurementReceipt receipt = mapReceipt(rs);
                    AdvanceOrderItem item = itemsById.get(receipt.getAdvanceOrderItemId());
                    if (item != null) {
                        item.getProcurementReceipts().add(receipt);
                    }
                }
            }
        }
    }

    private Map<Integer, OrderItemProcurementLink> loadOrderItemLinksByShortageId(Connection conn,
                                                                                  List<ShortageDAO.FulfillmentAllocation> allocations,
                                                                                  int tenantId) throws SQLException {
        Set<Integer> shortageIds = new LinkedHashSet<>();
        for (ShortageDAO.FulfillmentAllocation allocation : allocations) {
            if (allocation != null && allocation.shortageId() > 0) {
                shortageIds.add(allocation.shortageId());
            }
        }
        if (shortageIds.isEmpty()) {
            return Map.of();
        }

        String sql = "SELECT id, advance_order_id, shortage_id FROM advance_order_item " +
                "WHERE tenant_id = ? AND shortage_id IN (" + buildPlaceholders(shortageIds.size()) + ")";
        Map<Integer, OrderItemProcurementLink> links = new LinkedHashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int paramIndex = 1;
            ps.setInt(paramIndex++, tenantId);
            for (Integer shortageId : shortageIds) {
                ps.setInt(paramIndex++, shortageId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int shortageId = JdbcUtil.safeGetInt(rs, "shortage_id");
                    links.put(shortageId, new OrderItemProcurementLink(
                            JdbcUtil.safeGetInt(rs, "advance_order_id"),
                            JdbcUtil.safeGetInt(rs, "id")));
                }
            }
        }
        return links;
    }

    private String buildPlaceholders(int count) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append("?");
        }
        return builder.toString();
    }

    // ═══════════════════════════════════════════════════════════════════════
    // MAPPERS
    // ═══════════════════════════════════════════════════════════════════════

    private AdvanceOrder mapHeader(ResultSet rs) throws SQLException {
        AdvanceOrder o = new AdvanceOrder();
        o.setId(JdbcUtil.safeGetInt(rs, "id"));
        o.setOrderNo(JdbcUtil.safeGetString(rs, "order_no"));
        o.setCustomerId(JdbcUtil.safeGetInt(rs, "customer_id"));
        o.setCustomerName(JdbcUtil.safeGetString(rs, "customer_name"));
        o.setCustomerPhone(JdbcUtil.safeGetString(rs, "customer_phone"));
        o.setDoctorName(JdbcUtil.safeGetString(rs, "doctor_name"));
        o.setPrescriptionNo(JdbcUtil.safeGetString(rs, "prescription_no"));
        try {
            Date d = rs.getDate("required_by_date");
            if (d != null) {
                o.setRequiredByDate(d.toLocalDate());
            }
        } catch (SQLException ignored) {
        }
        o.setNotes(JdbcUtil.safeGetString(rs, "notes"));
        o.setStatus(JdbcUtil.safeGetString(rs, "status"));
        o.setEstimatedTotalAmount(JdbcUtil.safeGetBigDecimal(rs, "estimated_total_amount"));
        o.setAdvanceAmountPaid(JdbcUtil.safeGetBigDecimal(rs, "advance_amount_paid"));
        o.setPaymentMode(JdbcUtil.safeGetString(rs, "payment_mode"));
        int cvtId = JdbcUtil.safeGetInt(rs, "converted_sale_id");
        if (cvtId > 0) {
            o.setConvertedSaleId(cvtId);
        }
        o.setCreatedBy(JdbcUtil.safeGetInt(rs, "created_by"));
        try {
            o.setCreatedByUsername(JdbcUtil.safeGetString(rs, "created_by_username"));
        } catch (Exception ignored) {
        }
        o.setCreatedAt(JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
        o.setUpdatedAt(JdbcUtil.safeGetLocalDateTime(rs, "updated_at"));
        try {
            o.setRefundDate(JdbcUtil.safeGetLocalDateTime(rs, "refund_date"));
        } catch (Exception ignored) {
        }
        return o;
    }

    private AdvanceOrderItem mapItem(ResultSet rs) throws SQLException {
        AdvanceOrderItem it = new AdvanceOrderItem();
        it.setId(JdbcUtil.safeGetInt(rs, "id"));
        it.setAdvanceOrderId(JdbcUtil.safeGetInt(rs, "advance_order_id"));
        it.setItemId(JdbcUtil.safeGetInt(rs, "item_id"));
        int vid = JdbcUtil.safeGetInt(rs, "variant_id");
        if (vid > 0) {
            it.setVariantId(vid);
        }
        it.setVariantName(JdbcUtil.safeGetString(rs, "variant_name"));
        it.setItemName(JdbcUtil.safeGetString(rs, "item_name"));
        it.setGenericName(JdbcUtil.safeGetString(rs, "generic_name"));
        it.setQuantity(JdbcUtil.safeGetInt(rs, "quantity"));
        it.setReservedQuantity(JdbcUtil.safeGetInt(rs, "reserved_quantity"));
        it.setProcuredQuantity(JdbcUtil.safeGetInt(rs, "procured_quantity"));
        it.setUnitMrp(JdbcUtil.safeGetBigDecimal(rs, "unit_mrp"));
        it.setItemStatus(JdbcUtil.safeGetString(rs, "item_status"));
        int sid = JdbcUtil.safeGetInt(rs, "shortage_id");
        if (sid > 0) {
            it.setShortageId(sid);
        }
        it.setNotes(JdbcUtil.safeGetString(rs, "notes"));
        it.setCreatedAt(JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
        try {
            it.setAvailableStock(JdbcUtil.safeGetInt(rs, "live_stock"));
            it.setStockChecked(true);
        } catch (Exception ignored) {
        }
        return it;
    }

    private AdvanceOrderProcurementReceipt mapReceipt(ResultSet rs) throws SQLException {
        AdvanceOrderProcurementReceipt receipt = new AdvanceOrderProcurementReceipt();
        receipt.setId(JdbcUtil.safeGetLong(rs, "id"));
        receipt.setAdvanceOrderId(JdbcUtil.safeGetInt(rs, "advance_order_id"));
        receipt.setAdvanceOrderItemId(JdbcUtil.safeGetInt(rs, "advance_order_item_id"));
        int shortageId = JdbcUtil.safeGetInt(rs, "shortage_id");
        if (shortageId > 0) {
            receipt.setShortageId(shortageId);
        }
        int purchaseInvoiceId = JdbcUtil.safeGetInt(rs, "purchase_invoice_id");
        if (purchaseInvoiceId > 0) {
            receipt.setPurchaseInvoiceId(purchaseInvoiceId);
        }
        int batchId = JdbcUtil.safeGetInt(rs, "batch_id");
        if (batchId > 0) {
            receipt.setBatchId(batchId);
        }
        receipt.setBatchNo(JdbcUtil.safeGetString(rs, "batch_no"));
        try {
            Date expiryDate = rs.getDate("expiry_date");
            if (expiryDate != null) {
                receipt.setExpiryDate(expiryDate.toLocalDate());
            }
        } catch (SQLException ignored) {
        }
        receipt.setQuantityReceived(JdbcUtil.safeGetInt(rs, "quantity_received"));
        int vendorId = JdbcUtil.safeGetInt(rs, "vendor_id");
        if (vendorId > 0) {
            receipt.setVendorId(vendorId);
        }
        receipt.setVendorName(JdbcUtil.safeGetString(rs, "vendor_name"));
        receipt.setReceivedAt(JdbcUtil.safeGetLocalDateTime(rs, "received_at"));
        return receipt;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // UTILITY
    // ═══════════════════════════════════════════════════════════════════════

    private String generateOrderNo() {
        return "ADV-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmssSSS"));
    }

    private String generateProcurementOrderRef(int sequence) {
        String baseRef = "PO-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"));
        return sequence <= 1 ? baseRef : baseRef + "-" + sequence;
    }

    private void safeRollback(Connection conn) {
        try {
            conn.rollback();
        } catch (SQLException ex) {
            logger.warn("Rollback failed", ex);
        }
    }

    private void safeRestoreAutoCommit(Connection conn, boolean prev) {
        try {
            conn.setAutoCommit(prev);
        } catch (SQLException ex) {
            logger.warn("Could not restore autocommit", ex);
        }
    }

    private record ProcurementRequest(int itemId, Integer shortageId) {
    }

    private record OrderItemProcurementLink(int orderId, int orderItemId) {
    }

    private record OrderCancellationContext(int orderId, String orderNo, int customerId, String status,
                                            BigDecimal paidAmount, BigDecimal refundedAmount) {
    }

    public BigDecimal getPaidAmountById(int orderId) {
        String sql = "SELECT COALESCE(advance_amount_paid, 0) FROM advance_order WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getBigDecimal(1) : BigDecimal.ZERO;
            }
        } catch (SQLException e) {
            logger.error("Error fetching payment amount for advance order {}", orderId, e);
            return BigDecimal.ZERO;
        }
    }
}
