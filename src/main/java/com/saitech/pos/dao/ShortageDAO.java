package com.saitech.pos.dao;

import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ShortageDAO {
    private static final Logger logger = LoggerFactory.getLogger(ShortageDAO.class);

    public void addToShortage(int itemId, int requestedQty) {
        addToShortage(itemId, requestedQty, null);
    }

    public void addToShortage(int itemId, int requestedQty, Integer vendorId) {
        if (vendorId == null || vendorId <= 0) {
            vendorId = resolvePreferredVendorId(itemId);
        }
        String sql = "INSERT INTO shortage (item_id, requested_qty, tenant_id, vendor_id) VALUES (?, ?, ?, ?)";
        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, requestedQty);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            if (vendorId != null && vendorId > 0) {
                ps.setInt(4, vendorId);
            } else {
                ps.setNull(4, java.sql.Types.INTEGER);
            }
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Database error in ShortageDAO", e);
        }
    }

    public Integer resolvePreferredVendorId(int itemId) {
        return resolvePreferredVendorId(itemId, TenantContext.getCurrentTenantId());
    }

    public Integer resolvePreferredVendorId(int itemId, int tenantId) {
        if (itemId <= 0) {
            return null;
        }

        String recentPurchaseSql = "SELECT p.vendor_id FROM purchase_item pi " +
                "JOIN purchase_invoice p ON pi.purchase_id = p.id AND p.tenant_id = pi.tenant_id " +
                "WHERE pi.item_id = ? AND pi.tenant_id = ? AND p.vendor_id IS NOT NULL " +
                "ORDER BY p.invoice_date DESC, p.id DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn != null ? conn.prepareStatement(recentPurchaseSql) : null) {
            if (ps != null) {
                ps.setInt(1, itemId);
                ps.setInt(2, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs != null && rs.next()) {
                        int vendorId = rs.getInt(1);
                        if (vendorId > 0) {
                            return vendorId;
                        }
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("Could not resolve preferred vendor from purchases for item {}: {}", itemId, e.getMessage());
        }

        String batchSql = "SELECT vendor_id FROM item_batch " +
                "WHERE item_id = ? AND tenant_id = ? AND vendor_id IS NOT NULL " +
                "ORDER BY created_at DESC NULLS LAST, id DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn != null ? conn.prepareStatement(batchSql) : null) {
            if (ps != null) {
                ps.setInt(1, itemId);
                ps.setInt(2, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs != null && rs.next()) {
                        int vendorId = rs.getInt(1);
                        if (vendorId > 0) {
                            return vendorId;
                        }
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("Could not resolve preferred vendor from batches for item {}: {}", itemId, e.getMessage());
        }
        return null;
    }

    public void updateVendor(int shortageId, Integer vendorId) {
        String sql = "UPDATE shortage SET vendor_id = ? WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (vendorId != null && vendorId > 0) {
                ps.setInt(1, vendorId);
            } else {
                ps.setNull(1, java.sql.Types.INTEGER);
            }
            ps.setInt(2, shortageId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error updating shortage vendor", e);
        }
    }

    public List<Shortage> getShortagesByStatus(String status) {
        List<Shortage> list = new ArrayList<>();
        String sql = "SELECT s.*, i.name as item_name, v.name as vendor_name FROM shortage s " +
                "JOIN item i ON s.item_id = i.id AND i.tenant_id = s.tenant_id " +
                "LEFT JOIN vendor v ON s.vendor_id = v.id AND v.tenant_id = s.tenant_id " +
                "WHERE s.status = ? AND s.tenant_id = ? ORDER BY s.created_at DESC";
        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapShortage(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in ShortageDAO", e);
        }
        return list;
    }

    public void updateRequestedQty(int id, int newQty) {
        String sql = "UPDATE shortage SET requested_qty = ?, " +
                "status = CASE " +
                "  WHEN status IN ('Ordered', 'Partially Fulfilled', 'Fulfilled') AND COALESCE(fulfilled_qty, 0) >= ? THEN 'Fulfilled' " +
                "  WHEN status = 'Fulfilled' AND COALESCE(fulfilled_qty, 0) < ? THEN 'Partially Fulfilled' " +
                "  ELSE status END, " +
                "fulfilled_at = CASE " +
                "  WHEN status IN ('Ordered', 'Partially Fulfilled', 'Fulfilled') AND COALESCE(fulfilled_qty, 0) >= ? THEN COALESCE(fulfilled_at, CURRENT_TIMESTAMP) " +
                "  WHEN status = 'Fulfilled' AND COALESCE(fulfilled_qty, 0) < ? THEN NULL " +
                "  ELSE fulfilled_at END " +
                "WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, newQty);
            ps.setInt(2, newQty);
            ps.setInt(3, newQty);
            ps.setInt(4, newQty);
            ps.setInt(5, newQty);
            ps.setInt(6, id);
            ps.setInt(7, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error updating shortage qty", e);
        }
    }

    public List<Shortage> getPendingShortages() {
        return getShortagesByStatus("Pending");
    }

    public List<Shortage> getOrderedShortages() {
        return getShortagesByStatus("Ordered");
    }

    public List<Shortage> getShortagesByOrderRef(String orderRef) {
        List<Shortage> list = new ArrayList<>();
        if (orderRef == null || orderRef.trim().isEmpty()) return list;
        String sql = "SELECT s.*, i.name as item_name, v.name as vendor_name FROM shortage s " +
                "JOIN item i ON s.item_id = i.id AND i.tenant_id = s.tenant_id " +
                "LEFT JOIN vendor v ON s.vendor_id = v.id AND v.tenant_id = s.tenant_id " +
                "WHERE s.order_ref = ? AND s.tenant_id = ? ORDER BY s.id";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, orderRef);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapShortage(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching shortages by order ref: {}", orderRef, e);
        }
        return list;
    }

    public List<Shortage> getProcurementHistory() {
        List<Shortage> list = new ArrayList<>();
        String sql = "SELECT s.*, i.name as item_name, v.name as vendor_name FROM shortage s " +
                "JOIN item i ON s.item_id = i.id AND i.tenant_id = s.tenant_id " +
                "LEFT JOIN vendor v ON s.vendor_id = v.id AND v.tenant_id = s.tenant_id " +
                "WHERE s.tenant_id = ? AND s.status IN ('Ordered', 'Partially Fulfilled', 'Fulfilled') " +
                "ORDER BY COALESCE(s.ordered_at, s.created_at) DESC, s.id DESC";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapShortage(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database error retrieving procurement history", e);
        }
        return list;
    }

    public List<Shortage> getProcurementHistoryPage(String query, int offset, int limit) {
        List<Shortage> list = new ArrayList<>();
        if (limit <= 0) {
            return list;
        }

        StringBuilder sql = new StringBuilder(
                "SELECT s.*, i.name as item_name, v.name as vendor_name FROM shortage s " +
                "JOIN item i ON s.item_id = i.id AND i.tenant_id = s.tenant_id " +
                "LEFT JOIN vendor v ON s.vendor_id = v.id AND v.tenant_id = s.tenant_id " +
                "WHERE s.tenant_id = ? AND s.status IN ('Ordered', 'Partially Fulfilled', 'Fulfilled') ");

        boolean hasQuery = query != null && !query.trim().isEmpty();
        if (hasQuery) {
            sql.append("AND (s.order_ref ILIKE ? OR i.name ILIKE ? OR COALESCE(v.name, '') ILIKE ?) ");
        }
        sql.append("ORDER BY COALESCE(s.ordered_at, s.created_at) DESC, s.id DESC LIMIT ? OFFSET ?");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int paramIndex = 1;
            ps.setInt(paramIndex++, TenantContext.getCurrentTenantId());
            if (hasQuery) {
                String pattern = "%" + query.trim() + "%";
                ps.setString(paramIndex++, pattern);
                ps.setString(paramIndex++, pattern);
                ps.setString(paramIndex++, pattern);
            }
            ps.setInt(paramIndex++, limit);
            ps.setInt(paramIndex, Math.max(0, offset));

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapShortage(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database error retrieving procurement history page", e);
        }
        return list;
    }

    public int getProcurementHistoryCount(String query) {
        StringBuilder sql = new StringBuilder(
                "SELECT COUNT(*) FROM shortage s " +
                "JOIN item i ON s.item_id = i.id AND i.tenant_id = s.tenant_id " +
                "LEFT JOIN vendor v ON s.vendor_id = v.id AND v.tenant_id = s.tenant_id " +
                "WHERE s.tenant_id = ? AND s.status IN ('Ordered', 'Partially Fulfilled', 'Fulfilled') ");

        boolean hasQuery = query != null && !query.trim().isEmpty();
        if (hasQuery) {
            sql.append("AND (s.order_ref ILIKE ? OR i.name ILIKE ? OR COALESCE(v.name, '') ILIKE ?)");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int paramIndex = 1;
            ps.setInt(paramIndex++, TenantContext.getCurrentTenantId());
            if (hasQuery) {
                String pattern = "%" + query.trim() + "%";
                ps.setString(paramIndex++, pattern);
                ps.setString(paramIndex++, pattern);
                ps.setString(paramIndex, pattern);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            logger.error("Database error retrieving procurement history count", e);
            return 0;
        }
    }

    public String markShortagesOrdered(List<Shortage> shortages, int vendorId) {
        if (shortages == null || shortages.isEmpty()) {
            return null;
        }

        String orderRef = generateOrderRef();
        String sql = "UPDATE shortage SET status = 'Ordered', vendor_id = ?, order_ref = ?, ordered_at = ?, " +
                "fulfilled_at = NULL, fulfilled_purchase_invoice_id = NULL " +
                "WHERE id = ? AND tenant_id = ? AND status = 'Pending'";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                Timestamp orderedAt = Timestamp.valueOf(LocalDateTime.now());
                int tenantId = TenantContext.getCurrentTenantId();
                for (Shortage shortage : shortages) {
                    ps.setInt(1, vendorId);
                    ps.setString(2, orderRef);
                    ps.setTimestamp(3, orderedAt);
                    ps.setInt(4, shortage.getId());
                    ps.setInt(5, tenantId);
                    ps.addBatch();
                }
                int[] updateCounts = ps.executeBatch();
                boolean allUpdated = true;
                for (int count : updateCounts) {
                    if (count == 0) {
                        allUpdated = false;
                        break;
                    }
                }
                if (!allUpdated || updateCounts.length != shortages.size()) {
                    conn.rollback();
                    return null;
                }
                conn.commit();
                return orderRef;
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(prev);
            }
        } catch (SQLException e) {
            logger.error("Database error while marking shortages ordered", e);
            return null;
        }
    }
    
    public boolean revertShortageToPending(int shortageId) {
        // Fetch current shortage state
        int requestedQty = 0;
        int fulfilledQty = 0;
        String currentStatus = null;
        int itemId = 0;

        String fetchSql = "SELECT item_id, requested_qty, fulfilled_qty, status FROM shortage WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(fetchSql)) {
            ps.setInt(1, shortageId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    itemId = rs.getInt("item_id");
                    requestedQty = rs.getInt("requested_qty");
                    fulfilledQty = rs.getInt("fulfilled_qty");
                    currentStatus = rs.getString("status");
                } else {
                    return false;
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching shortage to revert", e);
            return false;
        }

        if ("Fulfilled".equalsIgnoreCase(currentStatus)) {
            logger.warn("Cannot revert an already fulfilled shortage order.");
            return false; // UI should also block this
        }

        if ("Partially Fulfilled".equalsIgnoreCase(currentStatus) || fulfilledQty > 0) {
            // Split the shortage:
            // 1. Mark the current one as Fulfilled with requested_qty = fulfilled_qty
            // 2. Create a new Pending shortage ticket for the remainder
            int remainingQty = requestedQty - fulfilledQty;
            if (remainingQty <= 0) return false;

            try (Connection conn = DatabaseUtil.getConnection()) {
                boolean prev = conn.getAutoCommit();
                conn.setAutoCommit(false);
                try {
                    String updateSql = "UPDATE shortage SET status = 'Fulfilled', requested_qty = ? WHERE id = ? AND tenant_id = ?";
                    try (PreparedStatement ps1 = conn.prepareStatement(updateSql)) {
                        ps1.setInt(1, fulfilledQty);
                        ps1.setInt(2, shortageId);
                        ps1.setInt(3, TenantContext.getCurrentTenantId());
                        ps1.executeUpdate();
                    }

                    String insertSql = "INSERT INTO shortage (item_id, requested_qty, status, tenant_id) VALUES (?, ?, 'Pending', ?)";
                    try (PreparedStatement ps2 = conn.prepareStatement(insertSql)) {
                        ps2.setInt(1, itemId);
                        ps2.setInt(2, remainingQty);
                        ps2.setInt(3, TenantContext.getCurrentTenantId());
                        ps2.executeUpdate();
                    }

                    conn.commit();
                    return true;
                } catch (Exception e) {
                    conn.rollback();
                    logger.error("Error splitting shortage during revert", e);
                    return false;
                } finally {
                    conn.setAutoCommit(prev);
                }
            } catch (SQLException e) {
                logger.error("Database connection error during revert split", e);
                return false;
            }
        } else {
            // Normal revert (e.g. from Ordered to Pending) - retain vendor_id so user doesn't lose it
            String sql = "UPDATE shortage SET status = 'Pending', order_ref = NULL, ordered_at = NULL " +
                    "WHERE id = ? AND tenant_id = ?";
            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, shortageId);
                ps.setInt(2, TenantContext.getCurrentTenantId());
                return ps.executeUpdate() > 0;
            } catch (SQLException e) {
                logger.error("Error reverting shortage to pending", e);
                return false;
            }
        }
    }

    public void updateStatus(int id, String status) {
        updateStatus(id, status, null);
    }

    public void updateStatus(int id, String status, Integer vendorId) {
        String sql = "UPDATE shortage SET status = ?, vendor_id = ?, " +
                "order_ref = CASE WHEN ? IN ('Pending', 'Cleared') THEN NULL ELSE order_ref END, " +
                "ordered_at = CASE WHEN ? IN ('Pending', 'Cleared') THEN NULL ELSE ordered_at END, " +
                "fulfilled_at = CASE WHEN ? IN ('Pending', 'Ordered', 'Cleared') THEN NULL ELSE fulfilled_at END, " +
                "fulfilled_purchase_invoice_id = CASE WHEN ? IN ('Pending', 'Ordered', 'Cleared') THEN NULL ELSE fulfilled_purchase_invoice_id END " +
                "WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            if (vendorId != null) ps.setInt(2, vendorId); else ps.setNull(2, java.sql.Types.INTEGER);
            ps.setString(3, status);
            ps.setString(4, status);
            ps.setString(5, status);
            ps.setString(6, status);
            ps.setInt(7, id);
            ps.setInt(8, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Database error in ShortageDAO", e);
        }
    }

    public List<FulfillmentAllocation> fulfillShortagesFromPurchase(Connection conn, int vendorId, int purchaseInvoiceId,
                                                                     List<PurchaseItem> purchaseItems) throws SQLException {
        return fulfillShortagesFromPurchase(conn, vendorId, purchaseInvoiceId, purchaseItems, null);
    }

    /**
     * Allocates receipt quantities only to the explicitly selected PO. A
     * direct purchase is deliberately not allowed to silently close a PO.
     * Actual receipts remain unrestricted; unmatched and excess lines are
     * recorded as variances for later review.
     */
    public List<FulfillmentAllocation> fulfillShortagesFromPurchase(Connection conn, int vendorId, int purchaseInvoiceId,
                                                                     List<PurchaseItem> purchaseItems, String purchaseOrderRef) throws SQLException {
        if (conn == null || purchaseItems == null || purchaseItems.isEmpty()) {
            return List.of();
        }
        if (purchaseOrderRef == null || purchaseOrderRef.isBlank()) {
            return List.of();
        }

        int tenantId = TenantContext.getCurrentTenantId();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        List<FulfillmentAllocation> allocations = new ArrayList<>();
        String selectSql = "SELECT s.*, i.name as item_name, v.name as vendor_name FROM shortage s " +
                "JOIN item i ON s.item_id = i.id AND i.tenant_id = s.tenant_id " +
                "LEFT JOIN vendor v ON s.vendor_id = v.id AND v.tenant_id = s.tenant_id " +
                "WHERE s.item_id = ? AND s.tenant_id = ? AND s.order_ref = ? AND s.status IN ('Ordered', 'Partially Fulfilled') " +
                "AND (s.variant_id IS NULL OR s.variant_id = ?) " +
                "AND (s.vendor_id IS NULL OR s.vendor_id = ?) " +
                "ORDER BY CASE s.status WHEN 'Ordered' THEN 0 WHEN 'Partially Fulfilled' THEN 1 ELSE 2 END, s.created_at ASC FOR UPDATE";
        String updateSql = "UPDATE shortage SET fulfilled_qty = ?, status = ?, fulfilled_at = ?, fulfilled_purchase_invoice_id = ?, " +
                "vendor_id = COALESCE(vendor_id, ?) WHERE id = ? AND tenant_id = ?";

        String varianceSql = "INSERT INTO procurement_receipt_variance " +
                "(tenant_id, purchase_invoice_id, purchase_item_id, purchase_order_ref, shortage_id, item_id, variant_id, " +
                "ordered_quantity, received_quantity, allocated_quantity, variance_type, notes) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement selectPs = conn.prepareStatement(selectSql);
             PreparedStatement updatePs = conn.prepareStatement(updateSql);
             PreparedStatement variancePs = conn.prepareStatement(varianceSql)) {
            for (PurchaseItem purchaseItem : purchaseItems) {
                // Use net quantity units (pieces/tablets) — same unit the shortage ticket was
                // created with (advance_order_item.quantity = net pieces, not strips).
                // getTotalPieces() = (quantity + freeQuantity) × unitRatio + looseQuantity
                // e.g. Januvia 100: 1 strip × 7 tablets/strip = 7 net pieces ✅
                int receivedQty = purchaseItem.getTotalPieces();
                if (purchaseItem.getItemId() <= 0 || receivedQty <= 0) {
                    continue;
                }

                selectPs.setInt(1, purchaseItem.getItemId());
                selectPs.setInt(2, tenantId);
                selectPs.setString(3, purchaseOrderRef);
                if (purchaseItem.getVariantId() != null && purchaseItem.getVariantId() > 0) {
                    selectPs.setInt(4, purchaseItem.getVariantId());
                } else {
                    selectPs.setNull(4, java.sql.Types.INTEGER);
                }
                selectPs.setInt(5, vendorId);

                List<Shortage> candidates = new ArrayList<>();
                try (ResultSet rs = selectPs.executeQuery()) {
                    while (rs.next()) {
                        candidates.add(mapShortage(rs));
                    }
                }

                List<FulfillmentStep> plan = planFulfillment(candidates, receivedQty);
                if (plan.isEmpty()) {
                    insertReceiptVariance(variancePs, tenantId, purchaseInvoiceId, purchaseItem, purchaseOrderRef,
                            null, 0, receivedQty, 0, "UNORDERED_ITEM", "Received line did not match this PO.");
                    continue;
                }
                int allocatedTotal = 0;
                for (FulfillmentStep step : plan) {
                    updatePs.setInt(1, step.newFulfilledQty());
                    updatePs.setString(2, step.newStatus());
                    updatePs.setTimestamp(3, now);
                    updatePs.setInt(4, purchaseInvoiceId);
                    updatePs.setInt(5, vendorId);
                    updatePs.setInt(6, step.shortageId());
                    updatePs.setInt(7, tenantId);
                    updatePs.addBatch();
                    allocatedTotal += step.allocatedQty();
                    insertReceiptVariance(variancePs, tenantId, purchaseInvoiceId, purchaseItem, purchaseOrderRef,
                            candidates.stream().filter(s -> s.getId() == step.shortageId()).findFirst().orElse(null),
                            candidates.stream().filter(s -> s.getId() == step.shortageId()).mapToInt(Shortage::getRequestedQty).findFirst().orElse(0),
                            receivedQty, step.allocatedQty(),
                            step.allocatedQty() < receivedQty ? "PARTIAL_OR_EXCESS" : "MATCHED", null);
                    allocations.add(new FulfillmentAllocation(
                            step.shortageId(),
                            purchaseItem.getItemId(),
                            purchaseItem.getBatchId(),
                            purchaseItem.getBatchNo(),
                            purchaseItem.getExpiryDate(),
                            step.allocatedQty(),
                            vendorId > 0 ? vendorId : null,
                            purchaseInvoiceId));
                }
                if (allocatedTotal < receivedQty) {
                    insertReceiptVariance(variancePs, tenantId, purchaseInvoiceId, purchaseItem, purchaseOrderRef,
                            null, 0, receivedQty, allocatedTotal, "EXCESS_RECEIPT", "Received quantity exceeded open PO quantity.");
                }
            }
            updatePs.executeBatch();
            variancePs.executeBatch();
        }
        return allocations;
    }

    private void insertReceiptVariance(PreparedStatement ps, int tenantId, int invoiceId, PurchaseItem purchaseItem,
                                       String orderRef, Shortage shortage, int orderedQty, int receivedQty,
                                       int allocatedQty, String type, String notes) throws SQLException {
        ps.setInt(1, tenantId);
        ps.setInt(2, invoiceId);
        if (purchaseItem.getId() > 0) ps.setInt(3, purchaseItem.getId()); else ps.setNull(3, java.sql.Types.INTEGER);
        ps.setString(4, orderRef);
        if (shortage != null) ps.setInt(5, shortage.getId()); else ps.setNull(5, java.sql.Types.INTEGER);
        ps.setInt(6, purchaseItem.getItemId());
        if (purchaseItem.getVariantId() != null && purchaseItem.getVariantId() > 0) ps.setInt(7, purchaseItem.getVariantId()); else ps.setNull(7, java.sql.Types.INTEGER);
        ps.setInt(8, Math.max(0, orderedQty));
        ps.setInt(9, Math.max(0, receivedQty));
        ps.setInt(10, Math.max(0, allocatedQty));
        ps.setString(11, type);
        ps.setString(12, notes);
        ps.addBatch();
    }

    static List<FulfillmentStep> planFulfillment(List<Shortage> shortages, int receivedQty) {
        List<FulfillmentStep> plan = new ArrayList<>();
        if (shortages == null || shortages.isEmpty() || receivedQty <= 0) {
            return plan;
        }

        int remaining = receivedQty;
        List<Shortage> ordered = new ArrayList<>(shortages);
        ordered.sort(Comparator
                .comparingInt(ShortageDAO::statusPriority)
                .thenComparing(Shortage::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingInt(Shortage::getId));

        for (Shortage shortage : ordered) {
            if (remaining <= 0) {
                break;
            }

            int requestedQty = Math.max(0, shortage.getRequestedQty());
            int fulfilledQty = Math.max(0, shortage.getFulfilledQty());
            int outstandingQty = Math.max(0, requestedQty - fulfilledQty);
            if (outstandingQty == 0) {
                continue;
            }

            int allocatedQty = Math.min(remaining, outstandingQty);
            int newFulfilledQty = fulfilledQty + allocatedQty;
            String newStatus = newFulfilledQty >= requestedQty ? "Fulfilled" : "Partially Fulfilled";
            plan.add(new FulfillmentStep(shortage.getId(), allocatedQty, newFulfilledQty, newStatus));
            remaining -= allocatedQty;
        }

        return plan;
    }

    private static int statusPriority(Shortage shortage) {
        if (shortage == null || shortage.getStatus() == null) {
            return 9;
        }
        return switch (shortage.getStatus()) {
            case "Ordered" -> 0;
            case "Partially Fulfilled" -> 1;
            case "Pending" -> 2;
            default -> 9;
        };
    }

    private Shortage mapShortage(ResultSet rs) throws SQLException {
        Shortage item = new Shortage();
        item.setId(JdbcUtil.safeGetInt(rs, "id"));
        item.setItemId(JdbcUtil.safeGetInt(rs, "item_id"));
        item.setVariantId(JdbcUtil.safeGetInt(rs, "variant_id"));
        if (item.getVariantId() != null && item.getVariantId() == 0) item.setVariantId(null);
        item.setItemName(JdbcUtil.safeGetString(rs, "item_name"));
        item.setVendorId(JdbcUtil.safeGetInt(rs, "vendor_id"));
        item.setVendorName(JdbcUtil.safeGetString(rs, "vendor_name"));
        item.setRequestedQty(JdbcUtil.safeGetInt(rs, "requested_qty"));
        item.setFulfilledQty(JdbcUtil.safeGetInt(rs, "fulfilled_qty"));
        item.setOrderRef(JdbcUtil.safeGetString(rs, "order_ref"));
        item.setOrderedAt(JdbcUtil.safeGetLocalDateTime(rs, "ordered_at"));
        item.setFulfilledAt(JdbcUtil.safeGetLocalDateTime(rs, "fulfilled_at"));
        item.setFulfilledPurchaseInvoiceId(JdbcUtil.safeGetInt(rs, "fulfilled_purchase_invoice_id"));
        if (item.getFulfilledPurchaseInvoiceId() != null && item.getFulfilledPurchaseInvoiceId() == 0) item.setFulfilledPurchaseInvoiceId(null);
        item.setStatus(JdbcUtil.safeGetString(rs, "status"));
        item.setCreatedAt(JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
        return item;
    }

    private String generateOrderRef() {
        return "PO-" + LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"));
    }

    record FulfillmentStep(int shortageId, int allocatedQty, int newFulfilledQty, String newStatus) {
    }

    public record FulfillmentAllocation(
            int shortageId,
            int itemId,
            int batchId,
            String batchNo,
            LocalDate expiryDate,
            int allocatedQty,
            Integer vendorId,
            int purchaseInvoiceId) {
    }

}
