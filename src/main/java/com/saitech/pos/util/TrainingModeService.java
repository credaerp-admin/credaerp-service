package com.saitech.pos.util;

import com.saitech.pos.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * Builds an isolated training sandbox by seeding a shadow tenant with
 * master data and stock snapshot from the authenticated production tenant.
 */
public class TrainingModeService {
    private static final Logger logger = LoggerFactory.getLogger(TrainingModeService.class);

    public static final int TRAINING_TENANT_OFFSET = 1_000_000;
    private static final int TRAINING_ID_OFFSET = 1_000_000_000;

    public User prepareTrainingUser(User liveUser) {
        if (liveUser == null) {
            throw new IllegalArgumentException("Live user is required to enable training mode");
        }

        int sourceTenantId = liveUser.getTenantId() > 0 ? liveUser.getTenantId() : 1;
        int trainingTenantId = getTrainingTenantId(sourceTenantId);

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
                conn.setAutoCommit(false);
                if (DatabaseUtil.isPostgresUrl(Constants.DB_URL)) {
                    try (PreparedStatement ps = conn.prepareStatement("SELECT set_config('app.rls_maintenance', 'true', true)")) {
                        ps.execute();
                    }
                }
                copyLookupMasters(conn, sourceTenantId, trainingTenantId);
                copyOperationalMasters(conn, sourceTenantId, trainingTenantId);
                copyInventorySnapshot(conn, sourceTenantId, trainingTenantId);
                conn.commit();
                return buildTrainingUser(liveUser, trainingTenantId);
            } catch (SQLException e) {
                rollbackQuietly(conn, sourceTenantId);
                logger.error("Unable to prepare training sandbox for tenant {}", sourceTenantId, e);
                throw new IllegalStateException("Unable to prepare training sandbox", e);
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException autoCommitEx) {
                    logger.error("Failed to restore auto-commit", autoCommitEx);
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to obtain connection for training sandbox", e);
            throw new IllegalStateException("Database error while preparing training sandbox", e);
        }
    }

    public static int getTrainingTenantId(int liveTenantId) {
        int normalizedTenantId = liveTenantId > 0 ? liveTenantId : 1;
        return normalizedTenantId + TRAINING_TENANT_OFFSET;
    }

    private void copyLookupMasters(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        copyDrugSchedules(conn, sourceTenantId, trainingTenantId);
        copyTaxes(conn, sourceTenantId, trainingTenantId);
        copyUnits(conn, sourceTenantId, trainingTenantId);
        copyBrands(conn, sourceTenantId, trainingTenantId);
        copyManufacturers(conn, sourceTenantId, trainingTenantId);
        copyCategories(conn, sourceTenantId, trainingTenantId);
        copyGenericContents(conn, sourceTenantId, trainingTenantId);
        copyRacks(conn, sourceTenantId, trainingTenantId);
        copyItemGroups(conn, sourceTenantId, trainingTenantId);
        copyDoctors(conn, sourceTenantId, trainingTenantId);
    }

    private void copyOperationalMasters(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        copyUsers(conn, sourceTenantId, trainingTenantId);
        copyCustomers(conn, sourceTenantId, trainingTenantId);
        copyVendors(conn, sourceTenantId, trainingTenantId);
    }

    private void copyInventorySnapshot(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        copyItems(conn, sourceTenantId, trainingTenantId);
        copyItemBatches(conn, sourceTenantId, trainingTenantId);
    }

    private void copyDrugSchedules(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO drug_schedule (id, name, description, warning_message, is_active, tenant_id, created_at)
                SELECT ds.id + ?, ds.name, ds.description, ds.warning_message, ds.is_active, ?, ds.created_at
                FROM drug_schedule ds
                WHERE ds.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyTaxes(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO tax (id, name, percentage, is_default, description, is_active, tenant_id, created_at)
                SELECT t.id + ?, t.name, t.percentage, t.is_default, t.description, t.is_active, ?, t.created_at
                FROM tax t
                WHERE t.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyUnits(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO unit (id, unit_code, name, symbol, uqc_code, description, is_loose_unit, is_packing_unit, is_active, tenant_id, created_at)
                SELECT u.id + ?, u.unit_code, u.name, u.symbol, u.uqc_code, u.description, u.is_loose_unit, u.is_packing_unit, u.is_active, ?, u.created_at
                FROM unit u
                WHERE u.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyBrands(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO brand (id, name, description, is_active, tenant_id, created_at)
                SELECT b.id + ?, b.name, b.description, b.is_active, ?, b.created_at
                FROM brand b
                WHERE b.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyManufacturers(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO manufacturer (id, name, contact_person, phone, email, address, gst_no, description, is_active, tenant_id, created_at)
                SELECT m.id + ?, m.name, m.contact_person, m.phone, m.email, m.address, m.gst_no, m.description, m.is_active, ?, m.created_at
                FROM manufacturer m
                WHERE m.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyCategories(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO category (id, name, parent_id, description, is_active, tenant_id, created_at)
                SELECT c.id + ?,
                       c.name,
                       CASE WHEN c.parent_id IS NOT NULL THEN c.parent_id + ? ELSE NULL END,
                       c.description,
                       c.is_active,
                       ?,
                       c.created_at
                FROM category c
                WHERE c.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TRAINING_ID_OFFSET);
            ps.setInt(2, TRAINING_ID_OFFSET);
            ps.setInt(3, trainingTenantId);
            ps.setInt(4, sourceTenantId);
            ps.executeUpdate();
        }
    }

    private void copyGenericContents(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO generic_content (id, name, description, is_active, tenant_id, created_at)
                SELECT gc.id + ?, gc.name, gc.description, gc.is_active, ?, gc.created_at
                FROM generic_content gc
                WHERE gc.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyRacks(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO rack (id, name, location, description, is_active, tenant_id, created_at)
                SELECT r.id + ?, r.name, r.location, r.description, r.is_active, ?, r.created_at
                FROM rack r
                WHERE r.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyItemGroups(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO item_group (id, name, description, is_active, tenant_id, created_at)
                SELECT ig.id + ?, ig.name, ig.description, ig.is_active, ?, ig.created_at
                FROM item_group ig
                WHERE ig.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyDoctors(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO doctor (id, name, registration_no, specialization, phone, email, address, clinic_name, hospital, is_active, tenant_id, created_at)
                SELECT d.id + ?, d.name, d.registration_no, d.specialization, d.phone, d.email, d.address, d.clinic_name, d.hospital, d.is_active, ?, d.created_at
                FROM doctor d
                WHERE d.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyUsers(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO app_user (id, username, password_hash, full_name, role_id, email, phone, is_active, tenant_id, created_at)
                SELECT u.id + ?, u.username, u.password_hash, u.full_name, u.role_id, u.email, u.phone, u.is_active, ?, u.created_at
                FROM app_user u
                WHERE u.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyCustomers(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO customer (id, name, phone, email, address, pincode, doctor_name, gst_no, credit_limit, credit_balance, current_balance, loyalty_points, is_active, tenant_id, created_at)
                SELECT c.id + ?, c.name, c.phone, c.email, c.address, c.pincode, c.doctor_name, c.gst_no, c.credit_limit, c.credit_balance, c.current_balance, c.loyalty_points, c.is_active, ?, c.created_at
                FROM customer c
                WHERE c.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyVendors(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO vendor (id, name, contact_person, phone, email, address, gst_no, registration_no, opening_balance, outstanding_balance, credit_limit, is_active, tenant_id, created_at)
                SELECT v.id + ?, v.name, v.contact_person, v.phone, v.email, v.address, v.gst_no, v.registration_no, v.opening_balance, v.outstanding_balance, v.credit_limit, v.is_active, ?, v.created_at
                FROM vendor v
                WHERE v.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        executeCopy(conn, sql, sourceTenantId, trainingTenantId);
    }

    private void copyItems(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO item (
                    id, name, barcode, generic_name, hsn_code, brand_id, category_id, manufacturer_id, unit_id,
                    tax_id, drug_schedule_id, rack_id, item_group_id, reorder_level, current_stock, mrp, purchase_rate,
                    selling_rate, ratio, is_loose_sale, net_content, markup_percentage, note,
                    is_prescription_required, is_active, tenant_id, created_at
                )
                SELECT i.id + ?,
                       i.name,
                       i.barcode,
                       i.generic_name,
                       i.hsn_code,
                       CASE WHEN i.brand_id IS NOT NULL THEN i.brand_id + ? ELSE NULL END,
                       CASE WHEN i.category_id IS NOT NULL THEN i.category_id + ? ELSE NULL END,
                       CASE WHEN i.manufacturer_id IS NOT NULL THEN i.manufacturer_id + ? ELSE NULL END,
                       CASE WHEN i.unit_id IS NOT NULL THEN i.unit_id + ? ELSE NULL END,
                       CASE WHEN i.tax_id IS NOT NULL THEN i.tax_id + ? ELSE NULL END,
                       CASE WHEN i.drug_schedule_id IS NOT NULL THEN i.drug_schedule_id + ? ELSE NULL END,
                       CASE WHEN i.rack_id IS NOT NULL THEN i.rack_id + ? ELSE NULL END,
                       CASE WHEN i.item_group_id IS NOT NULL THEN i.item_group_id + ? ELSE NULL END,
                       i.reorder_level,
                       i.current_stock,
                       i.mrp,
                       i.purchase_rate,
                       i.selling_rate,
                       i.ratio,
                       i.is_loose_sale,
                       i.net_content,
                       i.markup_percentage,
                       i.note,
                       i.is_prescription_required,
                       i.is_active,
                       ?,
                       i.created_at
                FROM item i
                WHERE i.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TRAINING_ID_OFFSET);
            ps.setInt(2, TRAINING_ID_OFFSET);
            ps.setInt(3, TRAINING_ID_OFFSET);
            ps.setInt(4, TRAINING_ID_OFFSET);
            ps.setInt(5, TRAINING_ID_OFFSET);
            ps.setInt(6, TRAINING_ID_OFFSET);
            ps.setInt(7, TRAINING_ID_OFFSET);
            ps.setInt(8, TRAINING_ID_OFFSET);
            ps.setInt(9, TRAINING_ID_OFFSET);
            ps.setInt(10, trainingTenantId);
            ps.setInt(11, sourceTenantId);
            ps.executeUpdate();
        }
    }

    private void copyItemBatches(Connection conn, int sourceTenantId, int trainingTenantId) throws SQLException {
        String sql = """
                INSERT INTO item_batch (id, item_id, batch_no, expiry_date, quantity, purchase_rate, mrp, vendor_id, tenant_id, created_at)
                SELECT ib.id + ?, ib.item_id + ?, ib.batch_no, ib.expiry_date, ib.quantity, ib.purchase_rate, ib.mrp,
                       CASE WHEN ib.vendor_id IS NOT NULL THEN ib.vendor_id + ? ELSE NULL END,
                       ?, ib.created_at
                FROM item_batch ib
                WHERE ib.tenant_id = ?
                ON CONFLICT (id) DO NOTHING
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TRAINING_ID_OFFSET);
            ps.setInt(2, TRAINING_ID_OFFSET);
            ps.setInt(3, TRAINING_ID_OFFSET);
            ps.setInt(4, trainingTenantId);
            ps.setInt(5, sourceTenantId);
            ps.executeUpdate();
        }
    }

    private void executeCopy(Connection conn, String sql, int sourceTenantId, int trainingTenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TRAINING_ID_OFFSET);
            ps.setInt(2, trainingTenantId);
            ps.setInt(3, sourceTenantId);
            ps.executeUpdate();
        }
    }

    private User buildTrainingUser(User liveUser, int trainingTenantId) {
        User trainingUser = new User();
        trainingUser.setId(liveUser.getId() + TRAINING_ID_OFFSET);
        trainingUser.setUsername(liveUser.getUsername());
        trainingUser.setPassword(liveUser.getPassword());
        trainingUser.setFullName(liveUser.getFullName());
        trainingUser.setRole(liveUser.getRole());
        trainingUser.setActive(liveUser.isActive());
        trainingUser.setCreatedAt(liveUser.getCreatedAt());
        trainingUser.setTenantId(trainingTenantId);
        return trainingUser;
    }

    private void rollbackQuietly(Connection conn, int sourceTenantId) {
        if (conn == null) {
            return;
        }
        try {
            conn.rollback();
        } catch (SQLException rollbackError) {
            logger.warn("Rollback failed while preparing training sandbox for tenant {}", sourceTenantId, rollbackError);
        }
    }
}
