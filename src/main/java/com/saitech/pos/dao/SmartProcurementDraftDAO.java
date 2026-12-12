package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.ResultSet;
import java.util.UUID;
import java.util.List;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SmartProcurementDraftDAO {
    private static final Logger logger = LoggerFactory.getLogger(SmartProcurementDraftDAO.class);
    public record DraftSnapshot(UUID id, String status, String sourceStoragePath, String payload) {}
    public record EvidenceRecord(UUID id, String sourceStoragePath) {}

    public void save(UUID draftId, String status, String sourceFilePath, String payload) {
        save(draftId, status, sourceFilePath, null, null, null, payload);
    }

    public void save(UUID draftId, String status, String sourceFilePath, String sourceStoragePath,
                     String sourceDocumentHash, String payload) {
        save(draftId, status, sourceFilePath, sourceStoragePath, sourceDocumentHash, null, payload);
    }

    public void save(UUID draftId, String status, String sourceFilePath, String sourceStoragePath,
                     String sourceDocumentHash, String requestKey, String payload) {
        String sql = "INSERT INTO smart_procurement_draft "
                + "(id, tenant_id, created_by, status, source_file_path, source_storage_path, source_document_hash, request_key, payload) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb) "
                + "ON CONFLICT (id) DO UPDATE SET status = EXCLUDED.status, source_file_path = EXCLUDED.source_file_path, "
                + "source_storage_path = COALESCE(EXCLUDED.source_storage_path, smart_procurement_draft.source_storage_path), "
                + "source_document_hash = COALESCE(EXCLUDED.source_document_hash, smart_procurement_draft.source_document_hash), "
                + "payload = EXCLUDED.payload, version = smart_procurement_draft.version + 1, updated_at = CURRENT_TIMESTAMP "
                + "WHERE smart_procurement_draft.tenant_id = EXCLUDED.tenant_id";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, draftId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0;
            if (userId > 0) ps.setInt(3, userId); else ps.setNull(3, java.sql.Types.INTEGER);
            ps.setString(4, status == null ? "REVIEW" : status);
            ps.setString(5, sourceFilePath);
            ps.setString(6, sourceStoragePath);
            ps.setString(7, sourceDocumentHash);
            ps.setString(8, requestKey);
            ps.setString(9, payload);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not persist Smart Scan draft", e);
        }
    }

    public DraftSnapshot find(UUID draftId) {
        String sql = "SELECT id, status, source_storage_path, payload FROM smart_procurement_draft "
                + "WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, draftId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new DraftSnapshot((UUID) rs.getObject(1), rs.getString(2), rs.getString(3), rs.getString(4));
            }
        } catch (SQLException e) {
            logger.warn("Could not load Smart Scan draft {}: {}", draftId, e.getMessage());
        }
        return null;
    }

    /** Load a non-terminal draft only when it belongs to the reconnecting device. */
    public DraftSnapshot findForDevice(UUID draftId, String deviceId) {
        if (draftId == null || deviceId == null || deviceId.isBlank()) return null;
        String sql = "SELECT id, status, source_storage_path, payload FROM smart_procurement_draft "
                + "WHERE id = ? AND tenant_id = ? AND split_part(request_key, ':', 1) = ? "
                + "AND status NOT IN ('COMMITTED', 'DISCARDED')";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, draftId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.setString(3, deviceId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new DraftSnapshot((UUID) rs.getObject(1), rs.getString(2), rs.getString(3), rs.getString(4));
            }
        } catch (SQLException e) {
            logger.warn("Could not authorize Smart Scan draft {} for device {}: {}", draftId, deviceId, e.getMessage());
        }
        return null;
    }

    public DraftSnapshot findByRequestKey(String requestKey) {
        if (requestKey == null || requestKey.isBlank()) return null;
        String sql = "SELECT id, status, source_storage_path, payload FROM smart_procurement_draft "
                + "WHERE tenant_id = ? AND request_key = ?";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, requestKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new DraftSnapshot((UUID) rs.getObject(1), rs.getString(2), rs.getString(3), rs.getString(4));
            }
        } catch (SQLException e) {
            logger.warn("Could not load Smart Scan request {}: {}", requestKey, e.getMessage());
        }
        return null;
    }

    /**
     * Returns the most recently updated non-terminal draft created by a mobile
     * device. The request key is scoped as {@code deviceId:requestId}; keeping
     * the lookup tenant-scoped prevents a reconnect from restoring another
     * tenant's procurement work.
     */
    public DraftSnapshot findLatestOpenForDevice(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) return null;
        String sql = "SELECT id, status, source_storage_path, payload FROM smart_procurement_draft "
                + "WHERE tenant_id = ? AND split_part(request_key, ':', 1) = ? "
                + "AND status NOT IN ('COMMITTED', 'DISCARDED') "
                + "ORDER BY updated_at DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, deviceId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return new DraftSnapshot((UUID) rs.getObject(1), rs.getString(2), rs.getString(3), rs.getString(4));
            }
        } catch (SQLException e) {
            logger.warn("Could not restore mobile procurement draft for device {}: {}", deviceId, e.getMessage());
        }
        return null;
    }

    public List<EvidenceRecord> findDiscardedEvidenceBefore(LocalDateTime cutoff) {
        String sql = "SELECT id, source_storage_path FROM smart_procurement_draft "
                + "WHERE tenant_id = ? AND status = 'DISCARDED' AND updated_at < ? "
                + "AND source_storage_path IS NOT NULL";
        List<EvidenceRecord> records = new java.util.ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setTimestamp(2, java.sql.Timestamp.valueOf(cutoff));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) records.add(new EvidenceRecord((UUID) rs.getObject(1), rs.getString(2)));
            }
        } catch (SQLException e) {
            logger.warn("Could not list expired procurement evidence: {}", e.getMessage());
        }
        return records;
    }

    public void clearSourceStoragePath(UUID draftId) {
        String sql = "UPDATE smart_procurement_draft SET source_storage_path = NULL, updated_at = CURRENT_TIMESTAMP "
                + "WHERE id = ? AND tenant_id = ? AND status = 'DISCARDED'";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, draftId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.warn("Could not clear expired procurement evidence reference {}: {}", draftId, e.getMessage());
        }
    }

    public void updateStatus(UUID draftId, String status) {
        String sql = "UPDATE smart_procurement_draft SET status = ?, updated_at = CURRENT_TIMESTAMP "
                + "WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setObject(2, draftId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.warn("Could not update Smart Scan draft {} status to {}: {}", draftId, status, e.getMessage());
        }
    }
}
