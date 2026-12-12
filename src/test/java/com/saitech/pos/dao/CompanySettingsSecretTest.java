package com.saitech.pos.dao;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanySettingsSecretTest {

    @Test
    void geminiKeyRoundTripsEncryptedAndReadsLegacyPlaintext() throws Exception {
        Method protect = CompanySettingsDAO.class.getDeclaredMethod("protectGeminiApiKey", String.class);
        Method reveal = CompanySettingsDAO.class.getDeclaredMethod("revealGeminiApiKey", String.class);
        protect.setAccessible(true);
        reveal.setAccessible(true);

        String plainKey = "AIza-test-key";
        String stored = (String) protect.invoke(null, plainKey);

        assertTrue(stored.startsWith("ENCv1:"));
        assertNotEquals(plainKey, stored);
        assertEquals(plainKey, reveal.invoke(null, stored));
        assertEquals(plainKey, reveal.invoke(null, plainKey));
        assertEquals("", protect.invoke(null, ""));
    }
}
