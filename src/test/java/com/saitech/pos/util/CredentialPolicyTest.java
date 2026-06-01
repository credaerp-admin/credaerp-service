package com.saitech.pos.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CredentialPolicyTest {

    @Test
    void acceptsSimplePassword() {
        var result1 = CredentialPolicy.validatePassword("weak", "admin", "System Administrator");
        assertTrue(result1.isValid());
        var result2 = CredentialPolicy.validatePassword("1", "admin", "System Administrator");
        assertTrue(result2.isValid());
    }

    @Test
    void rejectsEmptyPassword() {
        var result1 = CredentialPolicy.validatePassword("", "admin", "System Administrator");
        assertFalse(result1.isValid());
        var result2 = CredentialPolicy.validatePassword(null, "admin", "System Administrator");
        assertFalse(result2.isValid());
    }

    @Test
    void generatedTemporaryPasswordMatchesPolicy() {
        String generated = CredentialPolicy.generateTemporaryPassword();
        var result = CredentialPolicy.validatePassword(generated, "owner", "Pharmacy Owner");
        assertTrue(result.isValid());
    }
}
