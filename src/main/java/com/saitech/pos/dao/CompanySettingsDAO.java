package com.saitech.pos.dao;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;

import java.sql.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

public class CompanySettingsDAO {
    private static final Logger logger = LoggerFactory.getLogger(CompanySettingsDAO.class);
    // Tenant-aware static cache
    private static final Map<Integer, CompanySettings> tenantCache = new ConcurrentHashMap<>();

    /**
     * Get company settings (cached for performance — used on every invoice print)
     */
    public CompanySettings getSettings() {
        int tenantId = TenantContext.getCurrentTenantId();
        return tenantCache.computeIfAbsent(tenantId, k -> loadSettings());
    }

    /**
     * Force reload settings from database
     */
    public CompanySettings loadSettings() {
        int tenantId = TenantContext.getCurrentTenantId();
        // 1. Try Loading for Current Tenant
        String sql = "SELECT * FROM company_settings WHERE tenant_id = ? ORDER BY id LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSet(rs);
                }
            }

            // 2. FALLBACK: If TenantContext is 0 (bootstrap), try to find ANY saved settings
            if (tenantId == 0) {
                String fallbackSql = "SELECT * FROM company_settings ORDER BY id LIMIT 1";
                try (PreparedStatement fps = conn.prepareStatement(fallbackSql);
                     ResultSet frs = fps.executeQuery()) {
                    if (frs.next()) {
                        logger.info("Bootstrap: Found company settings from fallback (ignoring tenant_id=0)");
                        return mapResultSet(frs);
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading company settings", e);
        }

        // 3. Return defaults if no settings found anywhere
        // Do not cache defaults to allow for later initialization
        return getDefaultSettings();
    }

    /**
     * Save/update company settings
     */
    public boolean saveSettings(CompanySettings settings) {
        if (settings.getId() == 0) {
            return insertSettings(settings);
        } else {
            return updateSettings(settings);
        }
    }

    private boolean insertSettings(CompanySettings s) {
        String sql = "INSERT INTO company_settings (pharmacy_name, address, city, state, pincode, " +
                "phone, email, website, dl_no_1, dl_no_2, gstin, fssai, pan_no, state_code, " +
                "invoice_prefix, purchase_prefix, return_prefix, financial_year_start, " +
                "receipt_footer, is_gst_registered, " +
                "default_printer_name, paper_size, print_font_size, is_silent_print, " +
                "print_logo, print_gst, print_license, print_doctor, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            setParameters(ps, s);
            ps.setInt(29, TenantContext.getCurrentTenantId());
            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) s.setId(keys.getInt(1));
                }
                tenantCache.put(TenantContext.getCurrentTenantId(), s);
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in CompanySettingsDAO", e);
        }
        return false;
    }

    private boolean updateSettings(CompanySettings s) {
        String sql = "UPDATE company_settings SET pharmacy_name=?, address=?, city=?, state=?, pincode=?, " +
                "phone=?, email=?, website=?, dl_no_1=?, dl_no_2=?, gstin=?, fssai=?, pan_no=?, state_code=?, " +
                "invoice_prefix=?, purchase_prefix=?, return_prefix=?, financial_year_start=?, " +
                "receipt_footer=?, is_gst_registered=?, " +
                "default_printer_name=?, paper_size=?, print_font_size=?, is_silent_print=?, " +
                "print_logo=?, print_gst=?, print_license=?, print_doctor=?, " +
                "updated_at=CURRENT_TIMESTAMP " +
                "WHERE id=? AND tenant_id=?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            setParameters(ps, s);
            ps.setInt(29, s.getId());
            ps.setInt(30, TenantContext.getCurrentTenantId());
            boolean result = ps.executeUpdate() > 0;
            if (result) tenantCache.put(TenantContext.getCurrentTenantId(), s);
            return result;
        } catch (SQLException e) {
            logger.error("Database error in CompanySettingsDAO", e);
        }
        return false;
    }

    private void setParameters(PreparedStatement ps, CompanySettings s) throws SQLException {
        ps.setString(1, s.getPharmacyName());
        ps.setString(2, s.getAddress());
        ps.setString(3, s.getCity());
        ps.setString(4, s.getState());
        ps.setString(5, s.getPincode());
        ps.setString(6, s.getPhone());
        ps.setString(7, s.getEmail());
        ps.setString(8, s.getWebsite());
        ps.setString(9, s.getDlNo1());
        ps.setString(10, s.getDlNo2());
        ps.setString(11, s.getGstin());
        ps.setString(12, s.getFssai());
        ps.setString(13, s.getPanNo());
        ps.setString(14, s.getStateCode());
        ps.setString(15, s.getInvoicePrefix());
        ps.setString(16, s.getPurchasePrefix());
        ps.setString(17, s.getReturnPrefix());
        ps.setInt(18, s.getFinancialYearStart());
        ps.setString(19, s.getReceiptFooter());
        ps.setBoolean(20, s.isGstRegistered());
        
        // Printer Settings
        ps.setString(21, s.getDefaultPrinterName());
        ps.setString(22, s.getPaperSize());
        ps.setInt(23, s.getPrintFontSize());
        ps.setBoolean(24, s.isSilentPrint());
        ps.setBoolean(25, s.isPrintLogo());
        ps.setBoolean(26, s.isPrintGst());
        ps.setBoolean(27, s.isPrintLicense());
        ps.setBoolean(28, s.isPrintDoctor());
    }

    private CompanySettings mapResultSet(ResultSet rs) throws SQLException {
        CompanySettings s = new CompanySettings();
        s.setId(rs.getInt("id"));
        s.setPharmacyName(rs.getString("pharmacy_name"));
        s.setAddress(rs.getString("address"));
        s.setCity(rs.getString("city"));
        s.setState(rs.getString("state"));
        s.setPincode(rs.getString("pincode"));
        s.setPhone(rs.getString("phone"));
        s.setEmail(rs.getString("email"));
        s.setWebsite(rs.getString("website"));
        s.setDlNo1(rs.getString("dl_no_1"));
        s.setDlNo2(rs.getString("dl_no_2"));
        s.setGstin(rs.getString("gstin"));
        s.setFssai(rs.getString("fssai"));
        s.setPanNo(rs.getString("pan_no"));
        s.setStateCode(rs.getString("state_code"));
        s.setInvoicePrefix(rs.getString("invoice_prefix"));
        s.setPurchasePrefix(rs.getString("purchase_prefix"));
        s.setReturnPrefix(rs.getString("return_prefix"));
        s.setFinancialYearStart(rs.getInt("financial_year_start"));
        s.setReceiptFooter(rs.getString("receipt_footer"));
        s.setGstRegistered(rs.getBoolean("is_gst_registered"));
        
        // Printer Settings
        s.setDefaultPrinterName(rs.getString("default_printer_name"));
        s.setPaperSize(rs.getString("paper_size"));
        s.setPrintFontSize(rs.getInt("print_font_size"));
        s.setSilentPrint(rs.getBoolean("is_silent_print"));
        s.setPrintLogo(rs.getBoolean("print_logo"));
        s.setPrintGst(rs.getBoolean("print_gst"));
        s.setPrintLicense(rs.getBoolean("print_license"));
        s.setPrintDoctor(rs.getBoolean("print_doctor"));
        return s;
    }

    /**
     * Invalidate cache (call after settings update)
     */
    public static void invalidateCache() {
        tenantCache.clear();
    }

    private CompanySettings getDefaultSettings() {
        CompanySettings s = new CompanySettings();
        s.setPharmacyName("ArogyaPOS Pharmacy");
        s.setAddress("123, Health Street, Sector 5");
        s.setCity("Kolkata");
        s.setState("West Bengal");
        s.setPincode("700001");
        s.setPhone("+91 98765 43210");
        s.setDlNo1("DL No: 20/WB/KOL/2026");
        s.setGstin("GSTIN: 19ABCDE1234F1Z5");
        s.setFssai("FSSAI: 12818019000000");
        s.setStateCode("19");
        s.setInvoicePrefix("SALE-");
        s.setPurchasePrefix("PUR-");
        s.setReturnPrefix("RET-");
        s.setFinancialYearStart(4);
        s.setReceiptFooter("Thank you for your visit! Get Well Soon!");
        s.setGstRegistered(true);
        return s;
    }
}
