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

    // RSA PRIVATE KEY (Matching the one in LicenseManager)
    private static final String RSA_PRIVATE_KEY = 
        "MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQDv9C0RAIIQF2cEjJsknrrx76hqY6e" +
        "+z77rZG5/cwOKI15Hf4S61Klbq043JrRyuXwxtlmqjJXW2QXNlQ6KPw8JAIZPJkwEpcnlWTzcyMdus2" +
        "dyqX776L3W34gmUrZAovNnNGIdpjYm/vRBhnNrmoVXtkBWkSfPSEtIlwfXvE7O8SeFrkB3gxYoh3WZg" +
        "PHFoYwPucxheSwcrD7zXf6Udya9xbwdizaHkrRsws54U+8eaXZY/9dyYCwk2TXEHYAfT7CRJzQk2yae" +
        "ymXlViZSNUB5IPcCzvhEFFtBJpCi5CkB5grr5Z5yyDJSYp2Oi9DRtf+Up2Gk+oEfVFZz9oHulsX7AgM" +
        "BAAECggEABbRSVfMjJGrKAiutjINRgmrmIBFabYjWyxXKIrGDRgdtOFnpt99SX2GFLH55D7klILFrFE" +
        "jfTwo9vxNqExNIsjgW+U65w+qFEDS846rKQvF05h7ta+Ouj6sku3R/7K1zB+MQ6g+HfgnVmLEvkUFNJ" +
        "jao9OXigmT/lSwx/Yj2fqjlM+gMdO8AXFENi6lOXKIY3gw4efZqVNq1vGjP+S97rQ2tz3JGVOI3b7jE" +
        "Dxv1DXJFcWPUa1FIbl+v019I3giVIyw3HkamaWAZ29DCUP7N2Wwh6j8GyBbjEbFtjIKaK/X0ebeBsSr" +
        "/bMyLk6XVAER2iDLrMG6nYQoQ3LhaN112AQKBgQD+MVzESHW9VCMqnuOax+gldVX6m+sTWQCT9gZfjk" +
        "R12VpFD/T7SuKTcytdhnQMJpSOUJ8Cn54uxeJRq6csYigD0ThbDxR2Yd2QyBOncqsvaE+Dy3okHQVFj" +
        "rrUFFi+bUVdxZLMAh8GszQCZlzsC1eUO+JZFJQA9iQbU/OetPpCewKBgQDxqOX27b6XtZjlUOdG5fzZ" +
        "7VqIIRhmcK+DsvuK+nTulfvrM7GLO0iPEzDyHZRGo9B89Me5B7cvtQuPyw10tqw/W3rLh9j6gN3Xbav" +
        "2iJkLcRvUGUWLA58pUbkWnFJzsIpCEke+8LY30HsdQuYpHOK5c3qJKeUNhUuF7DekgPnygQKBgGPDCc" +
        "57RcJVmCutClT/6itxXpopwVvpjWGEqEGue03pTRVXyuUpIb2O8NEW6MqwBZPJLm8AKDvhLA6zmLvBl" +
        "kTRQxXx2C0SAbxF2fjY9zh27uYh4MD1ptEC0G5VwfKSviusVA2/M2AUyu+6LvPxC6FA03f0rJWoBMm4" +
        "7B84lhOrAoGBAMyTZto7OXXEzcKTUra6S+tQ+6ryGW3fRzX+duOYUxUG81SRVmO/tBUq8eyFDdkfJIg" +
        "j0E/bMEC6yybXhnSfkAGyt6lFP3IRVbvhpAn4aVc+UYikPDMKxdp8zGtPup0lfmWghAwoSpnFa/PBho" +
        "aXZXgJQlqLlNR1WxHsfs5MQUwBAoGAGYcKCnB12qBvDxav0yQmLJGcr/apyszdvCBU9+pyCEZZgxBGT" +
        "ude9I9oB2a4vAbvyYhuwmcGku7Ob0ZeD/7nr7wEThJupkcafABeYZext26AFfMtYjDPhjk6bdKmVCfn" +
        "xLcHHEBcD4Xu7l8tiwvEQ1OzQO0jn/HjZgY8RCeFjBk=";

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
        byte[] privateBytes = Base64.getDecoder().decode(RSA_PRIVATE_KEY);
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(privateBytes);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        PrivateKey privateKey = keyFactory.generatePrivate(keySpec);

        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(privateKey);
        sig.update(data.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(sig.sign());
    }
}
