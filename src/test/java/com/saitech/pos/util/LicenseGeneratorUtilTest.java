package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import java.lang.reflect.Method;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import static org.junit.jupiter.api.Assertions.*;

public class LicenseGeneratorUtilTest {
    @Test
    public void testSignRsaWithSuppliedPrivateKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        System.setProperty("pos.license.privateKey",
                Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded()));

        String data = "test_payload";
        Method method = LicenseGeneratorUtil.class.getDeclaredMethod("signRsa", String.class);
        method.setAccessible(true);
        try {
            String signature = (String) method.invoke(null, data);
            assertNotNull(signature);
            assertFalse(signature.isEmpty());
        } finally {
            System.clearProperty("pos.license.privateKey");
        }
    }

    @Test
    public void testSignRsaWithoutPrivateKeyFails() throws Exception {
        System.clearProperty("pos.license.privateKey");
        Method method = LicenseGeneratorUtil.class.getDeclaredMethod("signRsa", String.class);
        method.setAccessible(true);

        Exception thrown = assertThrows(Exception.class, () -> method.invoke(null, "payload"));
        assertNotNull(thrown);
    }
}
