package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.EncryptionUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/** Local, tenant-scoped persistence for the Firebase refresh session. */
public final class RetailAssistantFirebaseSessionDAO {
    public record Session(String email, String refreshToken) {}

    public Session load(UUID cloudTenantKey) {
        String sql = "SELECT firebase_email, encrypted_refresh_token FROM retail_assistant_firebase_session "
                + "WHERE tenant_id = ? AND cloud_tenant_key = ?";
        try (Connection c = DatabaseUtil.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setObject(2, cloudTenantKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String token = EncryptionUtil.decrypt(rs.getString(2));
                return token == null || token.isBlank() ? null : new Session(rs.getString(1), token);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not load Firebase session", e);
        }
    }

    public void save(UUID cloudTenantKey, String email, String refreshToken) {
        String sql = "INSERT INTO retail_assistant_firebase_session "
                + "(tenant_id, firebase_email, encrypted_refresh_token, cloud_tenant_key) VALUES (?, ?, ?, ?) "
                + "ON CONFLICT (tenant_id) DO UPDATE SET firebase_email=EXCLUDED.firebase_email, "
                + "encrypted_refresh_token=EXCLUDED.encrypted_refresh_token, cloud_tenant_key=EXCLUDED.cloud_tenant_key, "
                + "updated_at=CURRENT_TIMESTAMP";
        try (Connection c = DatabaseUtil.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, email);
            ps.setString(3, EncryptionUtil.encrypt(refreshToken));
            ps.setObject(4, cloudTenantKey);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not save Firebase session", e);
        }
    }

    public void clear(UUID cloudTenantKey) {
        try (Connection c = DatabaseUtil.getConnection(); PreparedStatement ps = c.prepareStatement(
                "DELETE FROM retail_assistant_firebase_session WHERE tenant_id = ? AND cloud_tenant_key = ?")) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setObject(2, cloudTenantKey);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not clear Firebase session", e);
        }
    }
}
