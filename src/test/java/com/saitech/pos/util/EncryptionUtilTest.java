package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class EncryptionUtilTest {

    @Test
    public void testEncryptDecryptRoundTrip() {
        String plainText = "Hello_CredaERP_Enterprise_2026";
        String encrypted = EncryptionUtil.encrypt(plainText);
        assertNotNull(encrypted);
        assertNotEquals(plainText, encrypted);
        
        String decrypted = EncryptionUtil.decrypt(encrypted);
        assertEquals(plainText, decrypted);
    }

    @Test
    public void testDecryptInvalidReturnsNull() {
        assertNull(EncryptionUtil.decrypt("invalid_base64_or_ciphertext"));
    }
}
