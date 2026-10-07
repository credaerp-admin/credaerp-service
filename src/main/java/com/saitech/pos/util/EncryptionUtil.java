package com.saitech.pos.util;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

public class EncryptionUtil {
    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int TAG_LENGTH_BIT = 128;
    private static final int IV_LENGTH_BYTE = 12;
    
    // Key derivation pepper loaded dynamically from Environment or Keystore file, with fallback.
    private static final String DEFAULT_PEPPER = "CredaERP_Enterprise_Hardened_Key_2026";
    private static final String PEPPER = loadPepper();

    private static String loadPepper() {
        // 1. Try environment variable
        String envPepper = System.getenv("CREDAERP_PEPPER");
        if (envPepper != null && !envPepper.trim().isEmpty()) {
            return envPepper.trim();
        }

        // 2. Try ~/CredaERP/keystore file
        String userHome = System.getProperty("user.home");
        if (userHome != null) {
            java.io.File keystoreFile = new java.io.File(userHome + "/CredaERP/keystore");
            if (keystoreFile.exists() && keystoreFile.isFile()) {
                try {
                    byte[] bytes = java.nio.file.Files.readAllBytes(keystoreFile.toPath());
                    String filePepper = new String(bytes, StandardCharsets.UTF_8).trim();
                    if (!filePepper.isEmpty()) {
                        return filePepper;
                    }
                } catch (Exception e) {
                    System.err.println("Warning: Failed to read pepper from keystore file: " + e.getMessage());
                }
            }
        }

        // 3. Fallback to default pepper
        return DEFAULT_PEPPER;
    }

    public static String encrypt(String plainText) {
        try {
            byte[] iv = new byte[IV_LENGTH_BYTE];
            new SecureRandom().nextBytes(iv);
            
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec spec = new GCMParameterSpec(TAG_LENGTH_BIT, iv);
            cipher.init(Cipher.ENCRYPT_MODE, getSecretKey(), spec);
            
            byte[] cipherText = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + cipherText.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(cipherText, 0, combined, iv.length, cipherText.length);
            
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new RuntimeException("Encryption failed", e);
        }
    }

    public static String decrypt(String cipherTextBase64) {
        try {
            byte[] combined = Base64.getDecoder().decode(cipherTextBase64);
            byte[] iv = new byte[IV_LENGTH_BYTE];
            System.arraycopy(combined, 0, iv, 0, iv.length);
            
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec spec = new GCMParameterSpec(TAG_LENGTH_BIT, iv);
            cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), spec);
            
            byte[] plainText = cipher.doFinal(combined, iv.length, combined.length - iv.length);
            return new String(plainText, StandardCharsets.UTF_8);
        } catch (Exception e) {
            // If it's not encrypted or key mismatch, this will fail.
            // Caller should handle this for legacy plaintext support.
            return null;
        }
    }

    private static SecretKeySpec getSecretKey() {
        byte[] key = new byte[16]; // AES-128
        byte[] pepperBytes = PEPPER.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(pepperBytes, 0, key, 0, Math.min(pepperBytes.length, key.length));
        return new SecretKeySpec(key, "AES");
    }
}
