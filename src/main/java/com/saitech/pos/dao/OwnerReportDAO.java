package com.saitech.pos.dao;

import com.saitech.pos.model.OwnerReportJob;
import com.saitech.pos.model.OwnerReportDeliveryStatus;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Durable outbox DAO. All state transitions are idempotent and tenant scoped. */
public class OwnerReportDAO {
    public OwnerReportDeliveryStatus latestStatus() throws SQLException {
        String sql="SELECT status,business_date,sent_at,retry_count,last_error FROM owner_report_job WHERE tenant_id=? ORDER BY id DESC LIMIT 1";
        try(Connection c=DatabaseUtil.getConnection();PreparedStatement p=c.prepareStatement(sql)){
            p.setInt(1,TenantContext.getCurrentTenantId());try(ResultSet r=p.executeQuery()){
                if(!r.next())return new OwnerReportDeliveryStatus(null,null,null,0,null);
                Timestamp sent=r.getTimestamp("sent_at");return new OwnerReportDeliveryStatus(r.getString("status"),r.getDate("business_date").toLocalDate(),sent==null?null:sent.toLocalDateTime(),r.getInt("retry_count"),r.getString("last_error"));
            }
        }
    }
    public long enqueue(Connection conn, LocalDate date, LocalDateTime start, LocalDateTime end,
                        Integer closureId, String source, String recipient, boolean provisional) throws SQLException {
        String sql = "INSERT INTO owner_report_job (tenant_id,business_date,period_start,period_end,closure_id,trigger_source,recipient,provisional) "
                + "VALUES (?,?,?,?,?,?,?,?) ON CONFLICT (tenant_id,business_date,report_version,recipient,provisional) "
                + "DO UPDATE SET closure_id=COALESCE(EXCLUDED.closure_id,owner_report_job.closure_id), period_end=EXCLUDED.period_end, "
                + "trigger_source=EXCLUDED.trigger_source, "
                + "status=CASE WHEN EXCLUDED.trigger_source='CLOSURE' THEN 'PENDING' WHEN owner_report_job.status='SENT' THEN owner_report_job.status ELSE 'PENDING' END, "
                + "next_retry_at=CURRENT_TIMESTAMP, updated_at=CURRENT_TIMESTAMP "
                + "RETURNING id";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId()); ps.setDate(2, Date.valueOf(date));
            ps.setTimestamp(3, Timestamp.valueOf(start)); ps.setTimestamp(4, Timestamp.valueOf(end));
            if (closureId == null) ps.setNull(5, Types.INTEGER); else ps.setInt(5, closureId);
            ps.setString(6, source); ps.setString(7, recipient); ps.setBoolean(8, provisional);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); return rs.getLong(1); }
        }
    }

    public long enqueue(LocalDate date, LocalDateTime start, LocalDateTime end, Integer closureId,
                        String source, String recipient, boolean provisional) throws SQLException {
        try (Connection c = DatabaseUtil.getConnection()) {
            long id = enqueue(c, date, start, end, closureId, source, recipient, provisional);
            if (!c.getAutoCommit()) {
                c.commit();
            }
            return id;
        }
    }

    public boolean hasAnyReport(LocalDate date) {
        String sql = "SELECT 1 FROM owner_report_job WHERE tenant_id=? AND business_date=? AND status IN ('PENDING','READY','GENERATING','SENDING','SENT') LIMIT 1";
        try (Connection c = DatabaseUtil.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, TenantContext.getCurrentTenantId());
            p.setDate(2, Date.valueOf(date));
            try (ResultSet rs = p.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            return false;
        }
    }

    public boolean hasReport(LocalDate date, boolean provisional) {
        String sql = "SELECT 1 FROM owner_report_job WHERE tenant_id=? AND business_date=? AND provisional=? AND status IN ('PENDING','READY','GENERATING','SENDING','SENT') LIMIT 1";
        try (Connection c = DatabaseUtil.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            p.setInt(1, TenantContext.getCurrentTenantId());
            p.setDate(2, Date.valueOf(date));
            p.setBoolean(3, provisional);
            try (ResultSet rs = p.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            return false;
        }
    }

    public OwnerReportJob getLatestJobForClosure(int closureId) {
        String sql = "SELECT * FROM owner_report_job WHERE tenant_id=? AND closure_id=? ORDER BY id DESC LIMIT 1";
        try (Connection c = DatabaseUtil.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setInt(2, closureId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return map(rs);
                }
            }
        } catch (SQLException e) {
            return null;
        }
        return null;
    }

    public List<OwnerReportJob> claimDue(int limit) throws SQLException {
        List<OwnerReportJob> jobs = new ArrayList<>();
        try (Connection c = DatabaseUtil.getConnection()) {
            c.setAutoCommit(false);
            try (PreparedStatement recover = c.prepareStatement(
                    "UPDATE owner_report_job SET status='RETRY_WAIT', next_retry_at=CURRENT_TIMESTAMP, last_error='Recovered after application interruption', updated_at=CURRENT_TIMESTAMP "
                    + "WHERE tenant_id=? AND status IN ('GENERATING','SENDING') AND updated_at < CURRENT_TIMESTAMP - INTERVAL '2 minutes'")) {
                recover.setInt(1, TenantContext.getCurrentTenantId()); recover.executeUpdate();
            }
            String sql = "SELECT * FROM owner_report_job WHERE tenant_id=? AND status IN ('PENDING','READY','RETRY_WAIT') "
                    + "AND (next_retry_at IS NULL OR next_retry_at <= CURRENT_TIMESTAMP) ORDER BY business_date,id "
                    + "FOR UPDATE SKIP LOCKED LIMIT ?";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId()); ps.setInt(2, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) { OwnerReportJob j = map(rs); jobs.add(j); mark(c, j.id(), "GENERATING", null, null); }
                }
            }
            c.commit();
        }
        return jobs;
    }

    public void markGenerated(long id, String hash) throws SQLException {
        try (Connection c=DatabaseUtil.getConnection(); PreparedStatement ps=c.prepareStatement(
                "UPDATE owner_report_job SET status='READY',generated_at=CURRENT_TIMESTAMP,report_hash=?,last_error=NULL,updated_at=CURRENT_TIMESTAMP WHERE id=? AND tenant_id=?")) {
            ps.setString(1,hash);ps.setLong(2,id);ps.setInt(3,TenantContext.getCurrentTenantId());ps.executeUpdate();
        }
    }
    public void markSending(long id) throws SQLException { updateStatus(id, "SENDING", null, null, null); }
    public void markSent(long id) throws SQLException { updateStatus(id, "SENT", null, null, "sent_at=CURRENT_TIMESTAMP"); }
    public void markRetry(long id, int retry, LocalDateTime next, String error) throws SQLException {
        try (Connection c=DatabaseUtil.getConnection(); PreparedStatement ps=c.prepareStatement(
                "UPDATE owner_report_job SET status='RETRY_WAIT',last_error=?,retry_count=?,next_retry_at=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND tenant_id=?")) {
            ps.setString(1,error); ps.setInt(2,retry); ps.setTimestamp(3,Timestamp.valueOf(next));
            ps.setLong(4,id); ps.setInt(5,TenantContext.getCurrentTenantId()); ps.executeUpdate();
        }
    }
    public void markFailed(long id, String error) throws SQLException { updateStatus(id, "FAILED", error, null, null); }

    public void retryAllFailed() throws SQLException {
        int tenantId = TenantContext.getCurrentTenantId();
        String deleteAttempts = "DELETE FROM owner_report_attempt WHERE job_id IN ("
                + "SELECT id FROM owner_report_job WHERE tenant_id=? AND status IN ('FAILED', 'RETRY_WAIT'))";
        String sql = "UPDATE owner_report_job SET status='PENDING', retry_count=0, next_retry_at=CURRENT_TIMESTAMP, updated_at=CURRENT_TIMESTAMP "
                + "WHERE tenant_id=? AND status IN ('FAILED', 'RETRY_WAIT')";
        try (Connection c = DatabaseUtil.getConnection()) {
            boolean prev = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                try (PreparedStatement psDel = c.prepareStatement(deleteAttempts)) {
                    psDel.setInt(1, tenantId);
                    psDel.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setInt(1, tenantId);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(prev);
            }
        }
    }

    private void updateStatus(long id, String status, String error, String hash, String extra) throws SQLException {
        StringBuilder sql = new StringBuilder("UPDATE owner_report_job SET status=?, last_error=?, updated_at=CURRENT_TIMESTAMP");
        if (hash != null) sql.append(", report_hash=?");
        if ("sent_at=CURRENT_TIMESTAMP".equals(extra)) sql.append(", sent_at=CURRENT_TIMESTAMP");
        if (extra != null && extra.startsWith("retry_count")) sql.append(", retry_count=?, next_retry_at=?");
        sql.append(" WHERE id=? AND tenant_id=?");
        try (Connection c = DatabaseUtil.getConnection(); PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int i=1; ps.setString(i++, status); ps.setString(i++, error);
            if (hash != null) ps.setString(i++, hash);
            ps.setLong(i++, id); ps.setInt(i, TenantContext.getCurrentTenantId()); ps.executeUpdate();
        }
    }

    private void mark(Connection c, long id, String status, String error, String hash) throws SQLException {
        try (PreparedStatement ps=c.prepareStatement("UPDATE owner_report_job SET status=?,last_error=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND tenant_id=?")) {
            ps.setString(1,status); ps.setString(2,error); ps.setLong(3,id); ps.setInt(4,TenantContext.getCurrentTenantId()); ps.executeUpdate();
        }
    }

    private OwnerReportJob map(ResultSet r) throws SQLException {
        Date d=r.getDate("business_date"); Timestamp ns=r.getTimestamp("next_retry_at");
        int closure=r.getInt("closure_id");
        return new OwnerReportJob(r.getLong("id"),r.getInt("tenant_id"),d.toLocalDate(),
                r.getTimestamp("period_start").toLocalDateTime(),r.getTimestamp("period_end").toLocalDateTime(),
                r.wasNull()?null:closure,r.getString("report_version"),r.getString("trigger_source"),
                r.getString("status"),r.getString("recipient"),r.getBoolean("provisional"),r.getInt("retry_count"),
                ns==null?null:ns.toLocalDateTime(),r.getString("last_error"));
    }

    public void recordAttempt(long jobId, int attempt, String outcome, String code, String diagnostic) throws SQLException {
        String sql = "INSERT INTO owner_report_attempt(job_id,attempt_no,outcome,error_code,diagnostic,completed_at) VALUES(?,?,?,?,?,CURRENT_TIMESTAMP) "
                + "ON CONFLICT (job_id, attempt_no) DO UPDATE SET "
                + "outcome = EXCLUDED.outcome, error_code = EXCLUDED.error_code, diagnostic = EXCLUDED.diagnostic, completed_at = CURRENT_TIMESTAMP";
        try (Connection c=DatabaseUtil.getConnection(); PreparedStatement ps=c.prepareStatement(sql)) {
            ps.setLong(1,jobId);ps.setInt(2,attempt);ps.setString(3,outcome);ps.setString(4,code);ps.setString(5,diagnostic);ps.executeUpdate();
        }
    }

    public void addArtifact(long jobId, String type, String path, long size, String sha, int retentionDays) throws SQLException {
        try (Connection c=DatabaseUtil.getConnection(); PreparedStatement ps=c.prepareStatement(
                "INSERT INTO owner_report_artifact(job_id,artifact_type,file_path,byte_size,sha256,retention_until) VALUES(?,?,?,?,?,CURRENT_TIMESTAMP + (? * INTERVAL '1 day'))")) {
            ps.setLong(1,jobId);ps.setString(2,type);ps.setString(3,path);ps.setLong(4,size);ps.setString(5,sha);ps.setInt(6,retentionDays);ps.executeUpdate();
        }
    }
}
