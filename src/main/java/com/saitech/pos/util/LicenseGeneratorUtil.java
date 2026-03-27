package com.saitech.pos.util;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Base64;

/**
 * OFFLINE LICENSE GENERATOR TOOL (Move this file out of the source code before deployment!)
 * 
 * Usage:
 * 1. Set the client's pharmacy name, hardware fingerprint, expiry date, etc.
 * 2. Run this utility to generate a scam-proof RSA-signed license key.
 */
public class LicenseGeneratorUtil {
    private static final String PRIVATE_KEY_PROPERTY = "pos.license.privateKey";
    private static final String PRIVATE_KEY_ENV = "AROGYAPOS_LICENSE_PRIVATE_KEY";

    public static void main(String[] args) throws Exception {
        // --- CUSTOMIZE THESE FIELDS FOR THE CLIENT ---
        String pharmacyName = "Bose Meds Pharmacy";
        String hardwareFingerprint = "9c0c523db9d4dcfe4b77633edb80221d";
        LocalDate expiryDate = LocalDate.now().plusYears(1);
        String licenseType = "PREMIUM";
        int maxUsers = 5;
        // ----------------------------------------------

        String payload = pharmacyName + "|" + hardwareFingerprint + "|" +
                         expiryDate.format(DateTimeFormatter.ISO_LOCAL_DATE) + "|" +
                         licenseType + "|" + maxUsers;

        String signature = signRsa(payload);
        String combined = payload + "|SIG|" + signature;
        String licenseKey = Base64.getEncoder().encodeToString(combined.getBytes(StandardCharsets.UTF_8));

        System.out.println("\n--- GENERATED LICENSE KEY ---");
        System.out.println(licenseKey);
        System.out.println("------------------------------\n");
    }

    private static String signRsa(String data) throws Exception {
        String privateKeyValue = resolvePrivateKey();
        byte[] privateBytes = Base64.getDecoder().decode(privateKeyValue);
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(privateBytes);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        PrivateKey privateKey = keyFactory.generatePrivate(keySpec);

        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(privateKey);
        sig.update(data.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(sig.sign());
    }

    private static String resolvePrivateKey() {
        String systemValue = System.getProperty(PRIVATE_KEY_PROPERTY);
        if (systemValue != null && !systemValue.isBlank()) {
            return systemValue.trim();
        }
        String envValue = System.getenv(PRIVATE_KEY_ENV);
        if (envValue != null && !envValue.isBlank()) {
            return envValue.trim();
        }
        throw new IllegalStateException(
                "License private key not supplied. Set -D" + PRIVATE_KEY_PROPERTY
                        + "=<base64-pkcs8-key> or environment variable " + PRIVATE_KEY_ENV + ".");
    }
}
