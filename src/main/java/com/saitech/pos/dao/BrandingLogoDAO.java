package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.*;

public class BrandingLogoDAO {
    public String getCustomLogoPath() {
        try (Connection c=DatabaseUtil.getConnection(); PreparedStatement p=c.prepareStatement("SELECT custom_logo_path FROM tenant_branding WHERE tenant_id=?")) {
            p.setInt(1,TenantContext.getCurrentTenantId());
            try(ResultSet r=p.executeQuery()){return r.next()?r.getString(1):null;}
        } catch(SQLException e){return null;}
    }
    public boolean saveCustomLogoPath(String path) {
        String sql="INSERT INTO tenant_branding(tenant_id,custom_logo_path) VALUES(?,?) ON CONFLICT(tenant_id) DO UPDATE SET custom_logo_path=EXCLUDED.custom_logo_path,updated_at=CURRENT_TIMESTAMP";
        try(Connection c=DatabaseUtil.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,TenantContext.getCurrentTenantId());p.setString(2,path);return p.executeUpdate()>0;}catch(SQLException e){throw new IllegalStateException("Could not save custom logo",e);}
    }
}
