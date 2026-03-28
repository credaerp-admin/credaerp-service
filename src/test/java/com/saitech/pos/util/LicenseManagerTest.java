package com.saitech.pos.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class LicenseManagerTest {

    @Test
    public void testHardwareFingerprint() {
        String fp = LicenseManager.getHardwareFingerprint();
        assertNotNull(fp);
        assertEquals(32, fp.length());
    }

    @Test
    public void testGenerateLicenseKeyUnsupported() {
        assertThrows(UnsupportedOperationException.class, () ->
                LicenseManager.generateLicenseKey("Pharmacy", "fingerprint",
                        java.time.LocalDate.now().plusDays(10), "STANDARD", 5));
    }

    @Test
    public void testActivateLicenseRejectsMalformedKey() {
        assertNull(LicenseManager.activateLicense("not-a-valid-license"));
    }
}
