package com.saitech.pos.dao;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.DatabaseInitializer;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class CompanySettingsDAOTest {

    private CompanySettingsDAO dao;
    
    @BeforeAll
    public static void setupSchema() {
        DatabaseInitializer.initialize();
    }

    @BeforeEach
    public void setup() {
        dao = new CompanySettingsDAO();
        TenantContext.setCurrentTenantId(1);
    }

    @Test
    public void testGetSettings() {
        CompanySettings settings = dao.getSettings();
        assertNotNull(settings);
        // Default printer settings should be initialized if not present
        assertNotNull(settings.getPharmacyName());
    }

    @Test
    public void testUpdatePrinterSettings() {
        CompanySettings s = dao.loadSettings();
        
        s.setDefaultPrinterName("Test_Printer_DAOTest");
        s.setPaperSize("A4");
        s.setPrintFontSize(14);
        s.setSilentPrint(true);
        s.setPrintLogo(false);
        s.setPrintGst(false);
        s.setPrintLicense(false);
        s.setPrintDoctor(false);

        boolean saved = dao.saveSettings(s);
        assertTrue(saved, "Settings should be saved successfully");

        // Verify after cache invalidation
        CompanySettingsDAO.invalidateCache();
        CompanySettings updated = dao.loadSettings();

        assertEquals("Test_Printer_DAOTest", updated.getDefaultPrinterName());
        assertEquals("A4", updated.getPaperSize());
        assertEquals(14, updated.getPrintFontSize());
        assertTrue(updated.isSilentPrint());
        assertFalse(updated.isPrintLogo());
        assertFalse(updated.isPrintGst());
        assertFalse(updated.isPrintLicense());
        assertFalse(updated.isPrintDoctor());
    }
}
