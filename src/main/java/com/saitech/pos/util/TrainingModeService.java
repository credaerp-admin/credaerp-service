package com.saitech.pos.util;

import com.saitech.pos.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/** Prepares the isolated PostgreSQL training database from the live tenant snapshot. */
public class TrainingModeService {
    private static final Logger logger = LoggerFactory.getLogger(TrainingModeService.class);
    public static final int TRAINING_TENANT_OFFSET = 1_000_000;

    // Parent-to-child order is important for the foreign keys in the migrated schema.
    private static final List<String> SNAPSHOT_TABLES = List.of(
            "drug_schedule", "tax", "unit", "brand", "manufacturer", "category",
            "generic_content", "rack", "item_group", "doctor", "app_user", "customer",
            "vendor", "item", "item_variant", "item_batch", "business_profile", "company_settings",
            "license_info", "tenant_credit_settings"
    );

    public User prepareTrainingUser(User liveUser) {
        if (liveUser == null) throw new IllegalArgumentException("Live user is required to enable training mode");
        int sourceTenantId = liveUser.getTenantId() > 0 ? liveUser.getTenantId() : 1;
        int trainingTenantId = getTrainingTenantId(sourceTenantId);
        String productionUrl = Constants.DB_URL;
        String trainingUrl = Constants.DB_TRAINING_URL;

        try {
            DatabaseUtil.ensureDatabaseExists(trainingUrl);
            // Keep a direct live connection while the pooled application connection is switched.
            try (Connection source = DatabaseUtil.openDirectConnection(productionUrl)) {
                DatabaseUtil.switchDatabase(trainingUrl);
                DatabaseInitializer.initialize();
                try (Connection target = DatabaseUtil.openDirectConnection(trainingUrl)) {
                    copySnapshot(source, target, sourceTenantId, trainingTenantId);
                }
            }
            LicenseManager.invalidateCache();
            return buildTrainingUser(liveUser, trainingTenantId);
        } catch (Exception e) {
            logger.error("Unable to prepare isolated training database", e);
            try {
                DatabaseUtil.switchDatabase(productionUrl);
                DatabaseInitializer.initialize();
                LicenseManager.invalidateCache();
            } catch (Exception restoreError) {
                logger.error("Unable to restore production database after training setup failure", restoreError);
            }
            throw new IllegalStateException("Unable to prepare training sandbox", e);
        }
    }

    public static int getTrainingTenantId(int liveTenantId) {
        return (liveTenantId > 0 ? liveTenantId : 1) + TRAINING_TENANT_OFFSET;
    }

    private void copySnapshot(Connection source, Connection target, int sourceTenantId, int trainingTenantId)
            throws SQLException {
        setMaintenanceMode(source, sourceTenantId);
        setMaintenanceMode(target, trainingTenantId);
        boolean autoCommit = target.getAutoCommit();
        target.setAutoCommit(false);
        try {
            for (String table : SNAPSHOT_TABLES) copyTenantTable(source, target, table, sourceTenantId, trainingTenantId);
            target.commit();
        } catch (SQLException e) {
            target.rollback();
            throw e;
        } finally {
            target.setAutoCommit(autoCommit);
        }
    }

    private void copyTenantTable(Connection source, Connection target, String table,
                                 int sourceTenantId, int trainingTenantId) throws SQLException {
        // Configuration & licensing tables must always mirror production so an older
        // sandbox cannot retain an expired license, stale branding, or outdated settings.
        if ("business_profile".equals(table) || "license_info".equals(table) || "company_settings".equals(table)) {
            try (PreparedStatement clear = target.prepareStatement(
                    "DELETE FROM " + table + " WHERE tenant_id = ?")) {
                clear.setInt(1, trainingTenantId);
                clear.executeUpdate();
            }
        }
        String selectSql = "SELECT * FROM " + table + " WHERE tenant_id = ?";
        try (PreparedStatement select = source.prepareStatement(selectSql)) {
            select.setInt(1, sourceTenantId);
            try (ResultSet rows = select.executeQuery()) {
                ResultSetMetaData meta = rows.getMetaData();
                int columns = meta.getColumnCount();
                StringBuilder names = new StringBuilder();
                StringBuilder values = new StringBuilder();
                int tenantColumn = -1;
                for (int i = 1; i <= columns; i++) {
                    if (i > 1) { names.append(","); values.append(","); }
                    names.append(meta.getColumnName(i));
                    values.append("?");
                    if ("tenant_id".equalsIgnoreCase(meta.getColumnName(i))) tenantColumn = i;
                }
                String insertSql = "INSERT INTO " + table + " (" + names + ") VALUES (" + values + ") ON CONFLICT DO NOTHING";
                try (PreparedStatement insert = target.prepareStatement(insertSql)) {
                    while (rows.next()) {
                        for (int i = 1; i <= columns; i++) {
                            if (i == tenantColumn) insert.setInt(i, trainingTenantId);
                            else insert.setObject(i, rows.getObject(i));
                        }
                        insert.addBatch();
                    }
                    insert.executeBatch();
                }
            }
        }
    }

    private void setMaintenanceMode(Connection conn, int tenantId) throws SQLException {
        try (Statement statement = conn.createStatement()) {
            statement.execute("SELECT set_config('app.rls_maintenance', 'true', false), "
                    + "set_config('app.tenant_id', '" + tenantId + "', false)");
        }
    }

    private User buildTrainingUser(User liveUser, int trainingTenantId) {
        User trainingUser = new User();
        trainingUser.setId(liveUser.getId());
        trainingUser.setUsername(liveUser.getUsername());
        trainingUser.setPassword(liveUser.getPassword());
        trainingUser.setFullName(liveUser.getFullName());
        trainingUser.setRole(liveUser.getRole());
        trainingUser.setActive(liveUser.isActive());
        trainingUser.setCreatedAt(liveUser.getCreatedAt());
        trainingUser.setTenantId(trainingTenantId);
        return trainingUser;
    }
}
