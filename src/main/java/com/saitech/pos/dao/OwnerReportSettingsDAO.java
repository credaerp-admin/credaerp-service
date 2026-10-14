package com.saitech.pos.dao;

import com.saitech.pos.model.OwnerReportConfiguration;
import com.saitech.pos.util.*;
import java.sql.*;

public class OwnerReportSettingsDAO {
    public OwnerReportConfiguration get() {
        OwnerReportConfiguration c=new OwnerReportConfiguration();
        try (Connection db=DatabaseUtil.getConnection(); PreparedStatement p=db.prepareStatement("SELECT * FROM owner_report_settings WHERE tenant_id=?")) {
            p.setInt(1,TenantContext.getCurrentTenantId());
            try (ResultSet r=p.executeQuery()) {
                if (r.next()) {
                    c.setId(r.getInt("id")); c.setEnabled(r.getBoolean("enabled"));
                    c.setSmtpHost(r.getString("smtp_host")); c.setSmtpPort(r.getInt("smtp_port"));
                    c.setSmtpUsername(r.getString("smtp_username")); c.setSmtpFrom(r.getString("smtp_from"));
                    c.setRecipient(r.getString("recipient")); c.setReportHour(r.getInt("report_hour"));
                    c.setReportMinute(r.getInt("report_minute"));
                    String secret=r.getString("smtp_password_ciphertext"); c.setPasswordConfigured(secret!=null&&!secret.isBlank());
                    try { c.setSmtpPassword(SecretProtector.decrypt(secret)); } catch(Exception ignored) { c.setSmtpPassword(""); }
                }
            }
        }catch(SQLException e){throw new IllegalStateException("Unable to load owner report settings",e);}return c;
    }
    public boolean save(OwnerReportConfiguration c) {
        String secret=null;try{if(c.getSmtpPassword()!=null&&!c.getSmtpPassword().isBlank())secret=SecretProtector.encrypt(c.getSmtpPassword());}catch(Exception e){throw new IllegalStateException("Unable to protect SMTP password",e);}
        String sql="INSERT INTO owner_report_settings(tenant_id,enabled,smtp_host,smtp_port,smtp_username,smtp_password_ciphertext,smtp_from,recipient,report_hour,report_minute) VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT(tenant_id) DO UPDATE SET enabled=EXCLUDED.enabled,smtp_host=EXCLUDED.smtp_host,smtp_port=EXCLUDED.smtp_port,smtp_username=EXCLUDED.smtp_username,smtp_password_ciphertext=COALESCE(EXCLUDED.smtp_password_ciphertext,owner_report_settings.smtp_password_ciphertext),smtp_from=EXCLUDED.smtp_from,recipient=EXCLUDED.recipient,report_hour=EXCLUDED.report_hour,report_minute=EXCLUDED.report_minute,updated_at=CURRENT_TIMESTAMP";
        try(Connection db=DatabaseUtil.getConnection();PreparedStatement p=db.prepareStatement(sql)){p.setInt(1,TenantContext.getCurrentTenantId());p.setBoolean(2,c.isEnabled());p.setString(3,c.getSmtpHost());p.setInt(4,c.getSmtpPort());p.setString(5,c.getSmtpUsername());p.setString(6,secret);p.setString(7,c.getSmtpFrom());p.setString(8,c.getRecipient());p.setInt(9,c.getReportHour());p.setInt(10,c.getReportMinute());return p.executeUpdate()>0;}catch(SQLException e){throw new IllegalStateException("Unable to save owner report settings",e);}
    }
}
