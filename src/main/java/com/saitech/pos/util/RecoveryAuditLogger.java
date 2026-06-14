package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;

/**
 * RecoveryAuditLogger — append-only, fire-and-forget DR audit sink.
 *
 * <p>Writes to {@code recovery_audit_log}. Every call is isolated in its own
 * connection so a failed business transaction cannot suppress a DR log entry,
 * and a DR logging failure cannot roll back a business transaction.</p>
 *
 * <p>Severity levels: {@code INFO | WARN | CRITICAL}</p>
 */
public final class RecoveryAuditLogger {

    private static final Logger logger = LoggerFactory.getLogger(RecoveryAuditLogger.class);

    private RecoveryAuditLogger() {}

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    public static void log(String eventType, String severity, String detail, Map<String, Object> payloadJson) {
        log(eventType, severity, "SYSTEM", detail, payloadJson);
    }

    public static void log(String eventType, String severity, String actor,
                           String detail, Map<String, Object> payloadJson) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            write(conn, eventType, severity, actor, detail, payloadJson);
        } catch (SQLException e) {
            // Last-resort: dump to application log so the event is never lost
            logger.error("[DR-AUDIT-SINK-FAILED] event={} severity={} actor={} detail={} payload={}",
                    eventType, severity, actor, detail, payloadJson, e);
        }
    }

    // -------------------------------------------------------------------------
    // Connection-scoped variant — reuses an existing open connection
    // (call this from inside transactions to share the same tx boundary)
    // -------------------------------------------------------------------------

    public static void logWithConnection(Connection conn, String eventType, String severity,
                                         String actor, String detail, Map<String, Object> payloadJson) {
        try {
            write(conn, eventType, severity, actor, detail, payloadJson);
        } catch (SQLException e) {
            logger.error("[DR-AUDIT] Failed to write audit row (event={}): {}", eventType, e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Internal write
    // -------------------------------------------------------------------------

    private static void write(Connection conn, String eventType, String severity,
                               String actor, String detail, Map<String, Object> payloadJson)
            throws SQLException {
        // recovery_audit_log is tenant-bound (enforce_tenant_binding trigger).
        // This logger is called at startup before any user session exists, so
        // app.tenant_id is NULL.  We must supply it as a transaction-local
        // setting here.  We save/restore autoCommit to avoid interfering with
        // a caller that may already be inside a transaction.
        boolean prevAutoCommit = conn.getAutoCommit();
        boolean ownTx = prevAutoCommit; // we only manage the tx if not already in one
        try {
            if (ownTx) conn.setAutoCommit(false);

            try (PreparedStatement setCtx = conn.prepareStatement(
                    "SET LOCAL app.tenant_id = '1'")) {
                setCtx.execute();
            }

            String sql = """
                    INSERT INTO recovery_audit_log
                        (event_type, severity, actor, tenant_id, detail, payload_json, occurred_at)
                    VALUES (?, ?, ?, 1, ?, ?::jsonb, CURRENT_TIMESTAMP)
                    """;
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, truncate(eventType, 50));
                ps.setString(2, truncate(severity, 10));
                ps.setString(3, truncate(actor, 100));
                ps.setString(4, detail);
                ps.setString(5, payloadJson == null ? null : toJson(payloadJson));
                ps.executeUpdate();
            }

            if (ownTx) conn.commit();
        } catch (SQLException ex) {
            if (ownTx) {
                try { conn.rollback(); } catch (SQLException ignore) {}
            }
            throw ex;
        } finally {
            if (ownTx) conn.setAutoCommit(prevAutoCommit);
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String toJson(Map<String, Object> map) {
        if (map == null || map.isEmpty()) return null;
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(",");
            first = false;
            sb.append('"').append(e.getKey().replace("\"", "\\\"")).append("\":");
            Object v = e.getValue();
            if (v == null)                     sb.append("null");
            else if (v instanceof Number)      sb.append(v);
            else if (v instanceof Boolean)     sb.append(v);
            else                               sb.append('"').append(v.toString().replace("\"", "\\\"")).append('"');
        }
        sb.append("}");
        return sb.toString();
    }
}
