package com.saitech.pos.dao;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.EncryptionUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

public class CompanySettingsDAO {
    private static final String ENCRYPTED_GEMINI_KEY_PREFIX = "ENCv1:";
    private static final Logger logger = LoggerFactory.getLogger(CompanySettingsDAO.class);
    // Tenant-aware static cache
    private static final Map<Integer, CompanySettings> tenantCache = new ConcurrentHashMap<>();
    private static final Map<Integer, Long> cacheExpiryMap = new ConcurrentHashMap<>();
    private static final long CACHE_TTL_MS = java.util.concurrent.TimeUnit.MINUTES.toMillis(5);

    /**
     * Get company settings (cached for performance — used on every invoice print)
     * H2 Audit Fix: Explicit static access with TTL to prevent redundant DB hits.
     */
    public static CompanySettings getCachedSettings() {
        int tenantId = TenantContext.getCurrentTenantId();
        long now = System.currentTimeMillis();
        
        CompanySettings cached = tenantCache.get(tenantId);
        Long expiry = cacheExpiryMap.get(tenantId);
        
        if (cached != null && expiry != null && now < expiry) {
            return cached;
        }
        
        // Refresh cache
        CompanySettings fresh = new CompanySettingsDAO().loadSettings();
        tenantCache.put(tenantId, fresh);
        cacheExpiryMap.put(tenantId, now + CACHE_TTL_MS);
        return fresh;
    }

    /**
     * Get company settings (cached for performance — used on every invoice print)
     */
    public CompanySettings getSettings() {
        return getCachedSettings();
    }

    /**
     * Force reload settings from database
     */
    public CompanySettings loadSettings() {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection()) {
            CompanySettings directHit = loadSettingsForTenant(conn, tenantId);
            if (directHit != null) {
                return directHit;
            }

            if (SessionManager.isTrainingMode()) {
                int liveTenantId = SessionManager.getBaseTenantId();
                if (liveTenantId != tenantId) {
                    CompanySettings trainingFallback = loadSettingsForTenant(conn, liveTenantId);
                    if (trainingFallback != null) {
                        logger.info("Training mode fallback: using company settings from live tenant {}", liveTenantId);
                        return trainingFallback;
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

    /** Return true when persisted company branding exists for the current tenant. */
    public boolean hasSettings() {
        String sql = "SELECT 1 FROM company_settings WHERE tenant_id = ? LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            logger.debug("Could not check company settings existence: {}", e.getMessage());
            return false;
        }
    }

    private CompanySettings loadSettingsForTenant(Connection conn, int tenantId) throws SQLException {
        String sql = "SELECT * FROM company_settings WHERE tenant_id = ? ORDER BY id LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSet(rs);
                }
            }
        }
        return null;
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
                "phone, mobile, email, website, dl_no_1, dl_no_2, gstin, fssai, pan_no, state_code, " +
                "invoice_prefix, purchase_prefix, return_prefix, financial_year_start, " +
                "receipt_footer, is_gst_registered, " +
                "default_printer_name, paper_size, print_font_size, is_silent_print, " +
                "print_logo, print_gst, print_license, print_doctor, " +
                "ped_enabled, ped_provider, ped_connection_mode, ped_ip_address, ped_config, " +
                "phonepe_merchant_id, phonepe_terminal_id, phonepe_salt_key, phonepe_salt_index, " +
                "address_line_2, cin_no, footer_message, gst_no, drug_license_no, fssai_no, " +
                "loyalty_enabled, loyalty_points_per_100, loyalty_min_redeem_points, loyalty_value_per_point, e_invoice_enabled, valuation_method, is_composition_scheme, gst_filing_scheme, annual_aggregate_turnover, gemini_api_key, gemini_model, whatsapp_enabled, print_orientation, day_closure_enforced, apparel_gst_slab_enabled, apparel_slab_threshold, apparel_lower_tax_percent, apparel_higher_tax_percent, udyam_no, trade_license_no, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            setParameters(ps, s);
            ps.setString(50, s.getValuationMethod());
            ps.setBoolean(51, s.isCompositionScheme());
            ps.setString(52, s.getGstFilingScheme() != null ? s.getGstFilingScheme() : "MONTHLY");
            ps.setBigDecimal(53, s.getAnnualAggregateTurnover() != null ? s.getAnnualAggregateTurnover() : java.math.BigDecimal.ZERO);
            ps.setString(54, protectGeminiApiKey(s.getGeminiApiKey()));
            ps.setString(55, s.getGeminiModel());
            ps.setBoolean(56, s.isWhatsappEnabled());
            ps.setString(57, normalizePrintOrientation(s.getPrintOrientation()));
            ps.setBoolean(58, s.isDayClosureEnforced());
            ps.setBoolean(59, s.isApparelGstSlabEnabled());
            ps.setBigDecimal(60, s.getApparelSlabThreshold() != null ? s.getApparelSlabThreshold() : new java.math.BigDecimal("2500.00"));
            ps.setBigDecimal(61, s.getApparelLowerTaxPercent() != null ? s.getApparelLowerTaxPercent() : new java.math.BigDecimal("5.00"));
            ps.setBigDecimal(62, s.getApparelHigherTaxPercent() != null ? s.getApparelHigherTaxPercent() : new java.math.BigDecimal("12.00"));
            ps.setString(63, s.getUdyamNo());
            ps.setString(64, s.getTradeLicenseNo());
            ps.setInt(65, TenantContext.getCurrentTenantId());
            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) s.setId(keys.getInt(1));
                }
                tenantCache.put(TenantContext.getCurrentTenantId(), s);
                cacheExpiryMap.put(TenantContext.getCurrentTenantId(), System.currentTimeMillis() + CACHE_TTL_MS);
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in CompanySettingsDAO", e);
        }
        return false;
    }

    private boolean updateSettings(CompanySettings s) {
        String sql = "UPDATE company_settings SET pharmacy_name=?, address=?, city=?, state=?, pincode=?, " +
                "phone=?, mobile=?, email=?, website=?, dl_no_1=?, dl_no_2=?, gstin=?, fssai=?, pan_no=?, state_code=?, " +
                "invoice_prefix=?, purchase_prefix=?, return_prefix=?, financial_year_start=?, " +
                "receipt_footer=?, is_gst_registered=?, " +
                "default_printer_name=?, paper_size=?, print_font_size=?, is_silent_print=?, " +
                "print_logo=?, print_gst=?, print_license=?, print_doctor=?, " +
                "ped_enabled=?, ped_provider=?, ped_connection_mode=?, ped_ip_address=?, ped_config=?, " +
                "phonepe_merchant_id=?, phonepe_terminal_id=?, phonepe_salt_key=?, phonepe_salt_index=?, " +
                "address_line_2=?, cin_no=?, footer_message=?, gst_no=?, drug_license_no=?, fssai_no=?, " +
                "loyalty_enabled=?, loyalty_points_per_100=?, loyalty_min_redeem_points=?, loyalty_value_per_point=?, e_invoice_enabled=?, valuation_method=?, is_composition_scheme=?, gst_filing_scheme=?, annual_aggregate_turnover=?, gemini_api_key=?, gemini_model=?, whatsapp_enabled=?, print_orientation=?, day_closure_enforced=?, " +
                "apparel_gst_slab_enabled=?, apparel_slab_threshold=?, apparel_lower_tax_percent=?, apparel_higher_tax_percent=?, " +
                "udyam_no=?, trade_license_no=?, " +
                "updated_at=CURRENT_TIMESTAMP " +
                "WHERE id=? AND tenant_id=?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            setParameters(ps, s);
            ps.setString(50, s.getValuationMethod());
            ps.setBoolean(51, s.isCompositionScheme());
            ps.setString(52, s.getGstFilingScheme() != null ? s.getGstFilingScheme() : "MONTHLY");
            ps.setBigDecimal(53, s.getAnnualAggregateTurnover() != null ? s.getAnnualAggregateTurnover() : java.math.BigDecimal.ZERO);
            ps.setString(54, protectGeminiApiKey(s.getGeminiApiKey()));
            ps.setString(55, s.getGeminiModel());
            ps.setBoolean(56, s.isWhatsappEnabled());
            ps.setString(57, normalizePrintOrientation(s.getPrintOrientation()));
            ps.setBoolean(58, s.isDayClosureEnforced());
            ps.setBoolean(59, s.isApparelGstSlabEnabled());
            ps.setBigDecimal(60, s.getApparelSlabThreshold() != null ? s.getApparelSlabThreshold() : new java.math.BigDecimal("2500.00"));
            ps.setBigDecimal(61, s.getApparelLowerTaxPercent() != null ? s.getApparelLowerTaxPercent() : new java.math.BigDecimal("5.00"));
            ps.setBigDecimal(62, s.getApparelHigherTaxPercent() != null ? s.getApparelHigherTaxPercent() : new java.math.BigDecimal("12.00"));
            ps.setString(63, s.getUdyamNo());
            ps.setString(64, s.getTradeLicenseNo());
            ps.setInt(65, s.getId());
            ps.setInt(66, TenantContext.getCurrentTenantId());
            boolean result = ps.executeUpdate() > 0;
            if (result) {
                tenantCache.put(TenantContext.getCurrentTenantId(), s);
                cacheExpiryMap.put(TenantContext.getCurrentTenantId(), System.currentTimeMillis() + CACHE_TTL_MS);
            }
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
        ps.setString(7, s.getMobile());
        ps.setString(8, s.getEmail());
        ps.setString(9, s.getWebsite());
        ps.setString(10, s.getDlNo1());
        ps.setString(11, s.getDlNo2());
        ps.setString(12, s.getGstin());
        ps.setString(13, s.getFssai());
        ps.setString(14, s.getPanNo());
        ps.setString(15, s.getStateCode());
        ps.setString(16, s.getInvoicePrefix());
        ps.setString(17, s.getPurchasePrefix());
        ps.setString(18, s.getReturnPrefix());
        ps.setInt(19, s.getFinancialYearStart());
        ps.setString(20, s.getReceiptFooter());
        ps.setBoolean(21, s.isGstRegistered());
        
        // Printer Settings
        ps.setString(22, s.getDefaultPrinterName());
        ps.setString(23, s.getPaperSize());
        ps.setInt(24, s.getPrintFontSize());
        ps.setBoolean(25, s.isSilentPrint());
        ps.setBoolean(26, s.isPrintLogo());
        ps.setBoolean(27, s.isPrintGst());
        ps.setBoolean(28, s.isPrintLicense());
        ps.setBoolean(29, s.isPrintDoctor());
        
        // Integrated Payment
        ps.setBoolean(30, s.isPedEnabled());
        ps.setString(31, s.getPedProvider());
        ps.setString(32, s.getPedConnectionMode());
        ps.setString(33, s.getPedIpAddress());
        ps.setString(34, s.getPedConfig());
        ps.setString(35, s.getPhonepeMerchantId());
        ps.setString(36, s.getPhonepeTerminalId());
        ps.setString(37, s.getPhonepeSaltKey());
        ps.setInt(38, s.getPhonepeSaltIndex());
        
        // New Fields
        ps.setString(39, s.getAddressLine2());
        ps.setString(40, s.getCinNo());
        ps.setString(41, s.getFooterMessage());
        ps.setString(42, s.getGstNo());
        ps.setString(43, s.getDrugLicenseNo());
        ps.setString(44, s.getFssaiNo());
        ps.setBoolean(45, s.isLoyaltyEnabled());
        ps.setInt(46, s.getLoyaltyPointsPer100());
        ps.setInt(47, s.getLoyaltyMinimumRedeemPoints());
        ps.setBigDecimal(48, s.getLoyaltyValuePerPoint());
        ps.setBoolean(49, s.isEInvoiceEnabled());
    }

    private CompanySettings mapResultSet(ResultSet rs) throws SQLException {
        CompanySettings s = new CompanySettings();
        s.setId(JdbcUtil.safeGetInt(rs, "id"));
        s.setPharmacyName(JdbcUtil.safeGetString(rs, "pharmacy_name"));
        s.setAddress(JdbcUtil.safeGetString(rs, "address"));
        s.setCity(JdbcUtil.safeGetString(rs, "city"));
        s.setState(JdbcUtil.safeGetString(rs, "state"));
        s.setPincode(JdbcUtil.safeGetString(rs, "pincode"));
        s.setPhone(JdbcUtil.safeGetString(rs, "phone"));
        s.setEmail(JdbcUtil.safeGetString(rs, "email"));
        s.setWebsite(JdbcUtil.safeGetString(rs, "website"));
        s.setDlNo1(JdbcUtil.safeGetString(rs, "dl_no_1"));
        s.setDlNo2(JdbcUtil.safeGetString(rs, "dl_no_2"));
        s.setGstin(JdbcUtil.safeGetString(rs, "gstin"));
        s.setFssai(JdbcUtil.safeGetString(rs, "fssai"));
        s.setPanNo(JdbcUtil.safeGetString(rs, "pan_no"));
        s.setStateCode(JdbcUtil.safeGetString(rs, "state_code"));
        s.setInvoicePrefix(JdbcUtil.safeGetString(rs, "invoice_prefix"));
        s.setPurchasePrefix(JdbcUtil.safeGetString(rs, "purchase_prefix"));
        s.setReturnPrefix(JdbcUtil.safeGetString(rs, "return_prefix"));
        s.setFinancialYearStart(JdbcUtil.safeGetInt(rs, "financial_year_start"));
        s.setReceiptFooter(JdbcUtil.safeGetString(rs, "receipt_footer"));
        s.setGstRegistered(JdbcUtil.safeGetBoolean(rs, "is_gst_registered"));
        
        // Printer Settings
        s.setDefaultPrinterName(JdbcUtil.safeGetString(rs, "default_printer_name"));
        s.setPaperSize(JdbcUtil.safeGetString(rs, "paper_size"));
        s.setPrintOrientation(normalizePrintOrientation(JdbcUtil.safeGetString(rs, "print_orientation")));
        s.setPrintFontSize(JdbcUtil.safeGetInt(rs, "print_font_size"));
        s.setSilentPrint(JdbcUtil.safeGetBoolean(rs, "is_silent_print"));
        s.setPrintLogo(JdbcUtil.safeGetBoolean(rs, "print_logo"));
        s.setPrintGst(JdbcUtil.safeGetBoolean(rs, "print_gst"));
        s.setPrintLicense(JdbcUtil.safeGetBoolean(rs, "print_license"));
        s.setPrintDoctor(JdbcUtil.safeGetBoolean(rs, "print_doctor"));
        
        // Integrated Payment Settings
        s.setPedEnabled(JdbcUtil.safeGetBoolean(rs, "ped_enabled"));
        s.setPedProvider(JdbcUtil.safeGetString(rs, "ped_provider"));
        s.setPedConnectionMode(JdbcUtil.safeGetString(rs, "ped_connection_mode"));
        s.setPedIpAddress(JdbcUtil.safeGetString(rs, "ped_ip_address"));
        s.setPedConfig(JdbcUtil.safeGetString(rs, "ped_config"));
        s.setPhonepeMerchantId(JdbcUtil.safeGetString(rs, "phonepe_merchant_id"));
        s.setPhonepeTerminalId(JdbcUtil.safeGetString(rs, "phonepe_terminal_id"));
        s.setPhonepeSaltKey(JdbcUtil.safeGetString(rs, "phonepe_salt_key"));
        s.setPhonepeSaltIndex(JdbcUtil.safeGetInt(rs, "phonepe_salt_index"));
        s.setMobile(JdbcUtil.safeGetString(rs, "mobile"));
        s.setAddressLine2(JdbcUtil.safeGetString(rs, "address_line_2"));
        s.setCinNo(JdbcUtil.safeGetString(rs, "cin_no"));
        s.setFooterMessage(JdbcUtil.safeGetString(rs, "footer_message"));
        s.setGstNo(JdbcUtil.safeGetString(rs, "gst_no"));
        s.setDrugLicenseNo(JdbcUtil.safeGetString(rs, "drug_license_no"));
        s.setFssaiNo(JdbcUtil.safeGetString(rs, "fssai_no"));
        s.setLoyaltyEnabled(JdbcUtil.safeGetBoolean(rs, "loyalty_enabled"));
        s.setLoyaltyPointsPer100(JdbcUtil.safeGetInt(rs, "loyalty_points_per_100"));
        s.setLoyaltyMinimumRedeemPoints(JdbcUtil.safeGetInt(rs, "loyalty_min_redeem_points"));
        s.setLoyaltyValuePerPoint(JdbcUtil.safeGetBigDecimal(rs, "loyalty_value_per_point"));
        s.setEInvoiceEnabled(JdbcUtil.safeGetBoolean(rs, "e_invoice_enabled"));
        s.setValuationMethod(JdbcUtil.safeGetString(rs, "valuation_method"));
        s.setCompositionScheme(JdbcUtil.safeGetBoolean(rs, "is_composition_scheme"));
        s.setGstFilingScheme(JdbcUtil.safeGetString(rs, "gst_filing_scheme") != null
                ? JdbcUtil.safeGetString(rs, "gst_filing_scheme") : "MONTHLY");
        s.setAnnualAggregateTurnover(rs.getBigDecimal("annual_aggregate_turnover") != null
                ? rs.getBigDecimal("annual_aggregate_turnover") : java.math.BigDecimal.ZERO);
        s.setGeminiApiKey(revealGeminiApiKey(JdbcUtil.safeGetString(rs, "gemini_api_key")));
        s.setGeminiModel(JdbcUtil.safeGetString(rs, "gemini_model"));
        try {
            s.setWhatsappEnabled(rs.getBoolean("whatsapp_enabled"));
        } catch (java.sql.SQLException e) {
            s.setWhatsappEnabled(true);
        }
        try {
            s.setDayClosureEnforced(rs.getBoolean("day_closure_enforced"));
        } catch (java.sql.SQLException e) {
            s.setDayClosureEnforced(false);
        }
        try {
            s.setApparelGstSlabEnabled(rs.getBoolean("apparel_gst_slab_enabled"));
        } catch (java.sql.SQLException e) {
            s.setApparelGstSlabEnabled(true);
        }
        try {
            java.math.BigDecimal thresh = rs.getBigDecimal("apparel_slab_threshold");
            s.setApparelSlabThreshold(thresh != null ? thresh : new java.math.BigDecimal("2500.00"));
        } catch (java.sql.SQLException e) {
            s.setApparelSlabThreshold(new java.math.BigDecimal("2500.00"));
        }
        try {
            java.math.BigDecimal lower = rs.getBigDecimal("apparel_lower_tax_percent");
            s.setApparelLowerTaxPercent(lower != null ? lower : new java.math.BigDecimal("5.00"));
        } catch (java.sql.SQLException e) {
            s.setApparelLowerTaxPercent(new java.math.BigDecimal("5.00"));
        }
        try {
            java.math.BigDecimal higher = rs.getBigDecimal("apparel_higher_tax_percent");
            s.setApparelHigherTaxPercent(higher != null ? higher : new java.math.BigDecimal("12.00"));
        } catch (java.sql.SQLException e) {
            s.setApparelHigherTaxPercent(new java.math.BigDecimal("12.00"));
        }
        s.setUdyamNo(JdbcUtil.safeGetString(rs, "udyam_no"));
        s.setTradeLicenseNo(JdbcUtil.safeGetString(rs, "trade_license_no"));
        if (s.getValuationMethod() == null || s.getValuationMethod().isBlank()) {
            s.setValuationMethod("WEIGHTED_AVERAGE");
        }
        return s;
    }

    private static String normalizePrintOrientation(String value) {
        if ("LANDSCAPE".equalsIgnoreCase(value)) return "LANDSCAPE";
        if ("PORTRAIT".equalsIgnoreCase(value)) return "PORTRAIT";
        return "AUTO";
    }

    private static String protectGeminiApiKey(String apiKey) {
        if (apiKey == null || apiKey.isBlank() || apiKey.startsWith(ENCRYPTED_GEMINI_KEY_PREFIX)) {
            return apiKey;
        }
        return ENCRYPTED_GEMINI_KEY_PREFIX + EncryptionUtil.encrypt(apiKey);
    }

    private static String revealGeminiApiKey(String storedValue) {
        if (storedValue == null || storedValue.isBlank()
                || !storedValue.startsWith(ENCRYPTED_GEMINI_KEY_PREFIX)) {
            return storedValue;
        }
        String decrypted = EncryptionUtil.decrypt(
                storedValue.substring(ENCRYPTED_GEMINI_KEY_PREFIX.length()));
        if (decrypted == null) {
            logger.warn("Gemini API key could not be decrypted; re-enter it in Company Profile settings");
            return "";
        }
        return decrypted;
    }

    /**
     * Invalidate cache (call after settings update)
     */
    public static void invalidateCache() {
        tenantCache.clear();
        cacheExpiryMap.clear();
    }

    private CompanySettings getDefaultSettings() {
        CompanySettings s = new CompanySettings();
        s.setPharmacyName(com.saitech.pos.util.FeatureFlags.getBrandName());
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
        s.setLoyaltyEnabled(true);
        s.setLoyaltyPointsPer100(1);
        s.setLoyaltyMinimumRedeemPoints(100);
        s.setLoyaltyValuePerPoint(java.math.BigDecimal.ONE);
        s.setDayClosureEnforced(false);
        return s;
    }
}
