package com.saitech.pos.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CredentialPolicyTest {

    @Test
    void acceptsStrongPassword() {
        var result = CredentialPolicy.validatePassword("StrongPass123", "admin", "System Administrator");
        assertTrue(result.isValid());
    }

    @Test
    void rejectsWeakPassword() {
        var result = CredentialPolicy.validatePassword("weak", "admin", "System Administrator");
        assertFalse(result.isValid());
    }

    @Test
    void generatedTemporaryPasswordMatchesPolicy() {
        String generated = CredentialPolicy.generateTemporaryPassword();
        var result = CredentialPolicy.validatePassword(generated, "owner", "Pharmacy Owner");
        assertTrue(result.isValid());
    }
}
