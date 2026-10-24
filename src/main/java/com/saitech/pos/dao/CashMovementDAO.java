package com.saitech.pos.dao;

import com.saitech.pos.model.CashMovement;
import com.saitech.pos.service.GeneralLedgerService;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Data Access Object for Cash Movement & Drawer Withdrawal Tracking.
 * Handles database persistence, audit tracking, and atomic double-entry GL voucher posting.
 */
public class CashMovementDAO {
    private static final Logger logger = LoggerFactory.getLogger(CashMovementDAO.class);
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

    public record CashMovementSummary(BigDecimal totalCashWithdrawn, BigDecimal totalCashIn, int withdrawalCount, int depositCount) {
        public BigDecimal getNetCashMovement() {
            return totalCashIn.subtract(totalCashWithdrawn);
        }
    }

    /**
     * Records a cash withdrawal or deposit transaction atomically with its GL voucher.
     */
    public boolean recordCashMovement(CashMovement movement) throws SQLException {
        if (movement == null || movement.getAmount() == null || movement.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("A valid positive amount is required for cash movement.");
        }

        int tenantId = TenantContext.getCurrentTenantId();
        movement.setTenantId(tenantId);
        if (movement.getMovementDate() == null) {
            movement.setMovementDate(DayClosureDAO.getBusinessDate());
        }
        if (movement.getPerformedBy() == null || movement.getPerformedBy() <= 0) {
            try {
                movement.setPerformedBy(SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1);
            } catch (Exception e) {
                movement.setPerformedBy(1);
            }
        }

        String sql = "INSERT INTO cash_movement (tenant_id, movement_no, movement_type, category, amount, recipient_name, " +
                "reason, performed_by, movement_date, terminal_id, day_closure_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
                conn.setAutoCommit(false);

                // Use placeholder movement_no initially, then assign format based on generated id
                String tempNo = "TMP-" + System.currentTimeMillis();
                try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, tenantId);
                    ps.setString(2, tempNo);
                    ps.setString(3, movement.getMovementType());
                    ps.setString(4, movement.getCategory());
                    ps.setBigDecimal(5, movement.getAmount());
                    ps.setString(6, movement.getRecipientName());
                    ps.setString(7, movement.getReason());
                    ps.setInt(8, movement.getPerformedBy());
                    ps.setDate(9, Date.valueOf(movement.getMovementDate()));
                    ps.setString(10, movement.getTerminalId());
                    if (movement.getDayClosureId() != null && movement.getDayClosureId() > 0) {
                        ps.setInt(11, movement.getDayClosureId());
                    } else {
                        ps.setNull(11, Types.INTEGER);
                    }

                    if (ps.executeUpdate() == 0) {
                        conn.rollback();
                        throw new SQLException("Failed to insert cash movement record.");
                    }

                    try (ResultSet rs = ps.getGeneratedKeys()) {
                        if (rs.next()) {
                            movement.setId(rs.getLong(1));
                        }
                    }
                }

                // Generate permanent movement number e.g. CW-20261020-0001 or CI-20261020-0001
                String prefix = movement.isCashOut() ? "CW-" : "CI-";
                String movementNo = prefix + movement.getMovementDate().format(DATE_FMT) + "-" + String.format("%04d", movement.getId());
                movement.setMovementNo(movementNo);

                String updateNoSql = "UPDATE cash_movement SET movement_no = ? WHERE id = ? AND tenant_id = ?";
                try (PreparedStatement updatePs = conn.prepareStatement(updateNoSql)) {
                    updatePs.setString(1, movementNo);
                    updatePs.setLong(2, movement.getId());
                    updatePs.setInt(3, tenantId);
                    updatePs.executeUpdate();
                }

                // Atomically post double-entry GL voucher
                GeneralLedgerService.tryPostCashMovementVoucher(conn, movement);

                // Audit write inside the SAME transaction
                String auditAction = movement.isCashOut() ? "CASH_WITHDRAWAL" : "CASH_DEPOSIT";
                String auditDesc = String.format("%s: Rs. %s | Category: %s%s%s | Ref: %s",
                        movement.isCashOut() ? "Cash Withdrawn" : "Cash Deposited",
                        movement.getAmount().toPlainString(),
                        movement.getCategoryDisplayName(),
                        movement.getRecipientName() != null && !movement.getRecipientName().isBlank() ? " | Recipient: " + movement.getRecipientName() : "",
                        movement.getReason() != null && !movement.getReason().isBlank() ? " | Reason: " + movement.getReason() : "",
                        movementNo);

                new AuditDAO().log(conn, "cash_movement", (int) movement.getId(), auditAction, auditDesc,
                        movement.getPerformedBy(), movement.getPerformedByName());

                conn.commit();
                logger.info("Cash movement recorded successfully: {} | Type: {} | Category: {} | Amount: Rs. {}",
                        movementNo, movement.getMovementType(), movement.getCategory(), movement.getAmount());
                return true;
            } catch (SQLException e) {
                conn.rollback();
                logger.error("Failed to record cash movement for tenant {}", tenantId, e);
                throw e;
            } finally {
                conn.setAutoCommit(originalAutoCommit);
            }
        }
    }

    /**
     * Retrieves all cash movements for a given date.
     */
    public List<CashMovement> getCashMovementsForDate(LocalDate date) {
        List<CashMovement> list = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT cm.*, u.full_name as performed_by_name " +
                "FROM cash_movement cm " +
                "LEFT JOIN app_user u ON cm.performed_by = u.id " +
                "WHERE cm.tenant_id = ? AND cm.movement_date = ? " +
                "ORDER BY cm.created_at DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(date != null ? date : DayClosureDAO.getBusinessDate()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching cash movements for date {}", date, e);
        }
        return list;
    }

    /**
     * Retrieves cash movements between timestamps (used for active shift / day closure).
     */
    public List<CashMovement> getCashMovementsBetween(Timestamp start, Timestamp end) {
        List<CashMovement> list = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT cm.*, u.full_name as performed_by_name " +
                "FROM cash_movement cm " +
                "LEFT JOIN app_user u ON cm.performed_by = u.id " +
                "WHERE cm.tenant_id = ? AND cm.created_at >= ? AND cm.created_at <= ? " +
                "ORDER BY cm.created_at DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setTimestamp(2, start);
            ps.setTimestamp(3, end);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching cash movements between {} and {}", start, end, e);
        }
        return list;
    }

    /**
     * Summarizes cash withdrawals and deposits between timestamps.
     */
    public CashMovementSummary getCashMovementSummary(Timestamp start, Timestamp end) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT " +
                "COALESCE(SUM(CASE WHEN movement_type = 'CASH_OUT' THEN amount ELSE 0 END), 0) as total_out, " +
                "COALESCE(SUM(CASE WHEN movement_type = 'CASH_IN' THEN amount ELSE 0 END), 0) as total_in, " +
                "COUNT(CASE WHEN movement_type = 'CASH_OUT' THEN 1 END) as count_out, " +
                "COUNT(CASE WHEN movement_type = 'CASH_IN' THEN 1 END) as count_in " +
                "FROM cash_movement " +
                "WHERE tenant_id = ? AND created_at >= ? AND created_at <= ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setTimestamp(2, start);
            ps.setTimestamp(3, end);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal totalOut = JdbcUtil.safeGetBigDecimal(rs, "total_out");
                    BigDecimal totalIn = JdbcUtil.safeGetBigDecimal(rs, "total_in");
                    int countOut = rs.getInt("count_out");
                    int countIn = rs.getInt("count_in");
                    return new CashMovementSummary(totalOut, totalIn, countOut, countIn);
                }
            }
        } catch (SQLException e) {
            logger.error("Error summarizing cash movements between {} and {}", start, end, e);
        }
        return new CashMovementSummary(BigDecimal.ZERO, BigDecimal.ZERO, 0, 0);
    }

    /**
     * Retrieves cash movements for a specific day closure or unlinked movements on the date.
     */
    public List<CashMovement> getCashMovementsForClosure(int closureId, LocalDate date) {
        List<CashMovement> list = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT cm.*, u.full_name as performed_by_name " +
                "FROM cash_movement cm " +
                "LEFT JOIN app_user u ON cm.performed_by = u.id " +
                "WHERE cm.tenant_id = ? AND (" +
                "    (cm.day_closure_id IS NOT NULL AND cm.day_closure_id = ?) " +
                "    OR (cm.day_closure_id IS NULL AND cm.movement_date = ?)" +
                ") " +
                "ORDER BY cm.created_at DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, closureId > 0 ? closureId : -1);
            ps.setDate(3, Date.valueOf(date != null ? date : DayClosureDAO.getBusinessDate()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching cash movements for closure {} date {}", closureId, date, e);
        }
        return list;
    }

    /**
     * Links all unlinked cash movements for the given date to a DayClosure.
     */
    public void linkMovementsToClosure(Connection conn, int closureId, LocalDate date) throws SQLException {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "UPDATE cash_movement SET day_closure_id = ? " +
                "WHERE tenant_id = ? AND movement_date = ? AND day_closure_id IS NULL";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.setDate(3, Date.valueOf(date != null ? date : DayClosureDAO.getBusinessDate()));
            int updated = ps.executeUpdate();
            logger.debug("Linked {} cash movements to day closure {}", updated, closureId);
        }
    }

    /**
     * Links all unlinked cash movements in the shift window to a closed DayClosure.
     */
    public void linkMovementsToClosure(Connection conn, int closureId, Timestamp start, Timestamp end) throws SQLException {
        if (start != null) {
            linkMovementsToClosure(conn, closureId, start.toLocalDateTime().toLocalDate());
            return;
        }
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "UPDATE cash_movement SET day_closure_id = ? " +
                "WHERE tenant_id = ? AND created_at >= ? AND created_at <= ? AND day_closure_id IS NULL";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.setTimestamp(3, start);
            ps.setTimestamp(4, end);
            int updated = ps.executeUpdate();
            logger.debug("Linked {} cash movements to day closure {}", updated, closureId);
        }
    }

    private CashMovement mapRow(ResultSet rs) throws SQLException {
        CashMovement m = new CashMovement();
        m.setId(rs.getLong("id"));
        m.setTenantId(rs.getInt("tenant_id"));
        m.setMovementNo(JdbcUtil.safeGetString(rs, "movement_no"));
        m.setMovementType(JdbcUtil.safeGetString(rs, "movement_type"));
        m.setCategory(JdbcUtil.safeGetString(rs, "category"));
        m.setAmount(JdbcUtil.safeGetBigDecimal(rs, "amount"));
        m.setRecipientName(JdbcUtil.safeGetString(rs, "recipient_name"));
        m.setReason(JdbcUtil.safeGetString(rs, "reason"));
        m.setPerformedBy(rs.getObject("performed_by") != null ? rs.getInt("performed_by") : null);
        m.setPerformedByName(JdbcUtil.safeGetString(rs, "performed_by_name"));
        Date d = rs.getDate("movement_date");
        if (d != null) m.setMovementDate(d.toLocalDate());
        Timestamp ts = rs.getTimestamp("created_at");
        if (ts != null) m.setCreatedAt(ts.toLocalDateTime());
        m.setTerminalId(JdbcUtil.safeGetString(rs, "terminal_id"));
        m.setDayClosureId(rs.getObject("day_closure_id") != null ? rs.getInt("day_closure_id") : null);
        return m;
    }

    /**
     * Backfills any cash movements that do not yet have an entry in audit_log.
     * Ensures all previous and existing movements appear immediately in Audit Trail.
     */
    public void syncUnloggedMovementsToAudit() {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "INSERT INTO audit_log (table_name, record_id, action, description, user_id, username, tenant_id, created_at) " +
                "SELECT " +
                "    'cash_movement', " +
                "    CAST(cm.id AS INTEGER), " +
                "    CASE WHEN cm.movement_type = 'CASH_OUT' THEN 'CASH_WITHDRAWAL' ELSE 'CASH_DEPOSIT' END, " +
                "    CONCAT( " +
                "        CASE WHEN cm.movement_type = 'CASH_OUT' THEN 'Cash Withdrawn: Rs. ' ELSE 'Cash Deposited: Rs. ' END, " +
                "        cm.amount::text, " +
                "        ' | Category: ', cm.category, " +
                "        CASE WHEN cm.recipient_name IS NOT NULL AND TRIM(cm.recipient_name) <> '' THEN ' | Recipient: ' || cm.recipient_name ELSE '' END, " +
                "        CASE WHEN cm.reason IS NOT NULL AND TRIM(cm.reason) <> '' THEN ' | Reason: ' || cm.reason ELSE '' END, " +
                "        ' | Ref: ', cm.movement_no " +
                "    ), " +
                "    cm.performed_by, " +
                "    COALESCE(u.username, 'SYSTEM'), " +
                "    cm.tenant_id, " +
                "    cm.created_at " +
                "FROM cash_movement cm " +
                "LEFT JOIN app_user u ON cm.performed_by = u.id " +
                "WHERE cm.tenant_id = ? " +
                "  AND NOT EXISTS ( " +
                "      SELECT 1 FROM audit_log a " +
                "      WHERE a.table_name = 'cash_movement' " +
                "        AND a.record_id = CAST(cm.id AS INTEGER) " +
                "        AND a.tenant_id = cm.tenant_id " +
                "  )";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            int synced = ps.executeUpdate();
            if (synced > 0) {
                logger.info("Synced {} unlogged cash movements to audit trail for tenant {}", synced, tenantId);
            }
        } catch (SQLException e) {
            logger.warn("Could not sync unlogged cash movements to audit: {}", e.getMessage());
        }
    }
}
