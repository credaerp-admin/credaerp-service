package com.saitech.pos.dao;

import com.saitech.pos.model.User;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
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
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

public class YearEndDAO {
    private static final Logger logger = LoggerFactory.getLogger(YearEndDAO.class);
    private final ConnectionProvider connectionProvider;
    private final IntSupplier tenantIdSupplier;
    private final Supplier<User> currentUserSupplier;
    private final Supplier<LocalDateTime> nowSupplier;

    public YearEndDAO() {
        this(DatabaseUtil::getConnection, TenantContext::getCurrentTenantId, SessionManager::getCurrentUser, LocalDateTime::now);
    }

    YearEndDAO(ConnectionProvider connectionProvider,
               IntSupplier tenantIdSupplier,
               Supplier<User> currentUserSupplier,
               Supplier<LocalDateTime> nowSupplier) {
        this.connectionProvider = connectionProvider;
        this.tenantIdSupplier = tenantIdSupplier;
        this.currentUserSupplier = currentUserSupplier;
        this.nowSupplier = nowSupplier;
    }

    public YearEndResult closeFinancialYear(LocalDate closureDate) {
        try (Connection conn = connectionProvider.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
                conn.setAutoCommit(false);

                int tenantId = tenantIdSupplier.getAsInt();
                String financialYearLabel = buildFinancialYearLabel(closureDate);
                int closureId = insertClosure(conn, closureDate, financialYearLabel, tenantId);

                insertSnapshotItems(conn, closureId, tenantId);
                YearEndResult result = loadClosureSummary(conn, closureId, financialYearLabel);
                updateClosureSummary(conn, result, closureId, tenantId);
                insertAuditLog(conn, closureId, result, closureDate, tenantId);

                conn.commit();
                return result;
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackError) {
                    logger.warn("Rollback failed during year-end closure", rollbackError);
                }
                if ("23505".equals(e.getSQLState())) {
                    throw new IllegalStateException("Year-end has already been closed for " + closureDate + ".", e);
                }
                logger.error("Error closing financial year for {}", closureDate, e);
                throw new IllegalStateException("Could not complete year-end closure.", e);
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException autoCommitEx) {
                    logger.error("Failed to restore auto-commit", autoCommitEx);
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to obtain database connection for year-end closure", e);
            throw new IllegalStateException("Database connection failure.", e);
        }
    }

    private int insertClosure(Connection conn, LocalDate closureDate, String financialYearLabel, int tenantId) throws SQLException {
        String sql = "INSERT INTO financial_year_closure " +
                "(closure_date, financial_year_label, item_count, total_quantity, total_cost_value, total_mrp_value, closed_by, tenant_id) " +
                "VALUES (?, ?, 0, 0, 0, 0, ?, ?) RETURNING id";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(closureDate));
            ps.setString(2, financialYearLabel);
            User currentUser = currentUserSupplier.get();
            if (currentUser != null) {
                ps.setInt(3, currentUser.getId());
            } else {
                ps.setNull(3, java.sql.Types.INTEGER);
            }
            ps.setInt(4, tenantId);

            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Failed to create year-end closure header.");
                }
                return rs.getInt(1);
            }
        }
    }

    private void insertSnapshotItems(Connection conn, int closureId, int tenantId) throws SQLException {
        String sql = "INSERT INTO financial_year_closure_item " +
                "(closure_id, item_id, item_name, barcode, quantity, purchase_rate, selling_rate, mrp, cost_value, mrp_value, tenant_id) " +
                "SELECT ?, i.id, i.name, i.barcode, i.current_stock, COALESCE(i.purchase_rate, 0), COALESCE(i.selling_rate, 0), " +
                "COALESCE(i.mrp, 0), ROUND(COALESCE(i.purchase_rate, 0) * i.current_stock, 2), " +
                "ROUND(COALESCE(i.mrp, 0) * i.current_stock, 2), ? " +
                "FROM item i WHERE i.tenant_id = ? AND i.is_active = true AND i.current_stock > 0";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, closureId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.executeUpdate();
        }
    }

    private YearEndResult loadClosureSummary(Connection conn, int closureId, String financialYearLabel) throws SQLException {
        String sql = "SELECT COUNT(*) AS item_count, COALESCE(SUM(quantity), 0) AS total_quantity, " +
                "COALESCE(SUM(cost_value), 0) AS total_cost_value, COALESCE(SUM(mrp_value), 0) AS total_mrp_value " +
                "FROM financial_year_closure_item WHERE closure_id = ?";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, closureId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new YearEndResult(closureId, financialYearLabel, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO);
                }

                return new YearEndResult(
                        closureId,
                        financialYearLabel,
                        JdbcUtil.safeGetInt(rs, "item_count"),
                        JdbcUtil.safeGetInt(rs, "total_quantity"),
                        JdbcUtil.safeGetBigDecimal(rs, "total_cost_value"),
                        JdbcUtil.safeGetBigDecimal(rs, "total_mrp_value"));
            }
        }
    }

    private void updateClosureSummary(Connection conn, YearEndResult result, int closureId, int tenantId) throws SQLException {
        String sql = "UPDATE financial_year_closure SET item_count = ?, total_quantity = ?, total_cost_value = ?, total_mrp_value = ? " +
                "WHERE id = ? AND tenant_id = ?";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, result.itemCount());
            ps.setInt(2, result.totalQuantity());
            ps.setBigDecimal(3, result.totalCostValue());
            ps.setBigDecimal(4, result.totalMrpValue());
            ps.setInt(5, closureId);
            ps.setInt(6, tenantId);
            ps.executeUpdate();
        }
    }

    private void insertAuditLog(Connection conn, int closureId, YearEndResult result, LocalDate closureDate, int tenantId) throws SQLException {
        String sql = "INSERT INTO audit_log (table_name, record_id, action, description, user_id, username, tenant_id, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            User currentUser = currentUserSupplier.get();
            ps.setString(1, "financial_year_closure");
            ps.setInt(2, closureId);
            ps.setString(3, "INSERT");
            ps.setString(4, String.format(
                    "Year-end closure completed for %s with %d stocked items and %d units.",
                    closureDate, result.itemCount(), result.totalQuantity()));
            if (currentUser != null) {
                ps.setInt(5, currentUser.getId());
                ps.setString(6, currentUser.getUsername());
            } else {
                ps.setNull(5, java.sql.Types.INTEGER);
                ps.setString(6, "SYSTEM");
            }
            ps.setInt(7, tenantId);
            ps.setTimestamp(8, Timestamp.valueOf(nowSupplier.get()));
            ps.executeUpdate();
        }
    }

    private String buildFinancialYearLabel(LocalDate closureDate) {
        int startYear = closureDate.getMonthValue() >= 4 ? closureDate.getYear() : closureDate.getYear() - 1;
        return String.format("FY %d-%d", startYear, startYear + 1);
    }

    private void rollbackQuietly(Connection conn) {
        if (conn == null) {
            return;
        }
        try {
            conn.rollback();
        } catch (SQLException rollbackError) {
            logger.warn("Rollback failed during year-end closure", rollbackError);
        }
    }

    private void closeQuietly(Connection conn) {
        if (conn == null) {
            return;
        }
        try {
            conn.close();
        } catch (SQLException closeError) {
            logger.warn("Error closing connection after year-end closure", closeError);
        }
    }

    public record YearEndResult(
            int closureId,
            String financialYearLabel,
            int itemCount,
            int totalQuantity,
            BigDecimal totalCostValue,
            BigDecimal totalMrpValue) {
    }

    @FunctionalInterface
    interface ConnectionProvider {
        Connection getConnection() throws SQLException;
    }
}
