package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import com.saitech.pos.model.ProductProfile;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Base64;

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

    @Test
    public void testProductScopedLicenseRejectsOtherProduct() throws Exception {
        String previousProduct = System.getProperty("creda.product");
        System.setProperty("creda.product", "CREDARX");
        System.setProperty("pos.license.allowFallback", "true");
        try {
            String retailKey = createSignedKey(ProductProfile.CREDARetail);
            String rxKey = createSignedKey(ProductProfile.CREDARX);
            Method decode = LicenseManager.class.getDeclaredMethod("decodeLicenseKey", String.class);
            decode.setAccessible(true);

            assertNull(decode.invoke(null, retailKey),
                    "A CredaRetail license must not decode in a CredaRx installation");
            assertNotNull(decode.invoke(null, rxKey),
                    "A CredaRx license should decode in a CredaRx installation");
        } finally {
            if (previousProduct == null) {
                System.clearProperty("creda.product");
            } else {
                System.setProperty("creda.product", previousProduct);
            }
            System.clearProperty("pos.license.allowFallback");
        }
    }

    private static String createSignedKey(ProductProfile product) throws Exception {
        String payload = "Test Store|fingerprint|" +
                LocalDate.now().plusDays(30).format(DateTimeFormatter.ISO_LOCAL_DATE) +
                "|PREMIUM|1|" + product.name();
        Method sign = LicenseGeneratorUtil.class.getDeclaredMethod("signRsa", String.class);
        sign.setAccessible(true);
        String signature = (String) sign.invoke(null, payload);
        return Base64.getEncoder().encodeToString(
                (payload + "|SIG|" + signature).getBytes(StandardCharsets.UTF_8));
    }
}
