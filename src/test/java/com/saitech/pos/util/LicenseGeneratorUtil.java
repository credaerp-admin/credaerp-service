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
 * Vendor-side offline license generator.
 * This stays out of the client runtime jar.
 */
public class LicenseGeneratorUtil {
    private static final String PRIVATE_KEY_PROPERTY = "pos.license.privateKey";
    private static final String PRIVATE_KEY_ENV = "CREDAERP_LICENSE_PRIVATE_KEY";

    public static void main(String[] args) throws Exception {
        System.setProperty("pos.license.allowFallback", "true");
        String pharmacyName = "BOSE MEDS PHARMACY";
        String hardwareFingerprint = /*"94d69d562ed6da996ed35f85b5507125"*/"adc9ac2fcd5c7fe9d92cb839f109a067";
        LocalDate expiryDate = LocalDate.now().plusDays(365);
        String licenseType = "PREMIUM";
        int maxUsers = 1;
        String productProfile = "CREDARX";

        String payload = pharmacyName + "|" + hardwareFingerprint + "|" +
                expiryDate.format(DateTimeFormatter.ISO_LOCAL_DATE) + "|" +
                licenseType + "|" + maxUsers + "|" + productProfile;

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
        
        // Return hardcoded private key as fallback so it runs easily in IntelliJ.
        if (Boolean.getBoolean("pos.license.allowFallback")) {
            return "MIIEuwIBADANBgkqhkiG9w0BAQEFAASCBKUwggShAgEAAoIBAQCSR8L32ofI1n/pv8F7Hf7V+cTQuPsCWh" +
                   "PzZmO8/eg94hdQxjuJYoFUN9PH9qejCzMo6aEINKY+/Vg9MiNeW47KtdvGy/IMKYWsqIctp3S8YU4lTC" +
                   "MLvQZ/6VzkM6WxRYw6Fq4cgOIuIlEU0NUeISO/9dzaakkrX9A/UiYI/gC2OpOs4/8fbO9EqRL+EQHzHU" +
                   "mwGUqpoSxMa6SNhqJ90i8m/3LCOu8U4ZhGw+n6khsrqIA/V4qm/uDdVumTrH/a/EQ1pyO+cxQ96ukMKS" +
                   "CxqLhfdvHhCtFzIlCb8fd3+Bi0YhXw37jZbs3f4wW3+DXj8XnJNVGijA5wOxQCJIbVLYAjAgMBAAECgg" +
                   "EANgRr+ezn4YFcQOw/vYApH8kZJd55SrgK0AIKaLr2bQu1gm2BhM0sZvYqrZfm9a1oGf6UKZyPm4kgcZ" +
                   "C3QNvckfywCOw9GMKoi0a8jF5fHEVufxVrh6Uo5kk9tUNhN2IwUy8W4o2xeEnR2Tb4zCR+uB9JjBpdpL" +
                   "fABfIG+6EYkDHocdezGSCYmcMp13nMt+d2wRAuG0SSSN1sXjs8P5lDkdhTiQdd63Bt6dO3c8n/KlTwMc" +
                   "dyj2UqNgU2dNLU2eIaTiQ6ESFVOnhlHT75TP0YnBz8o6qp7SMl1hs8y+rxI6C4iG9dv3uADO4IseA9CL" +
                   "9qw9Y/57rLTc9sCSSNm1E0+QKBgQDD/kBqSqPGB/fePn2Qy0DeJOOpFLXGi9+cNaezYicAHPaQhDwPtb" +
                   "juauaA4UiK6OJ+HKQn26dDrxna8xNiEwfFxs5Ugyfp0RocChhD0++Mhb7jnX5ZgyJmIhhPloEQdf4cLG" +
                   "wTTT5mu/Wu+bI9P0bzjegaaKFDXiAq25wF6vjvVQKBgQC/EREDHrrR8WkZeKdbxRzdhw2R+WzbT++XSd" +
                   "aCQDiZqkBXMIqT5jHiRN3k6Oi4wsRfrjKVbDIDWi+YxtBLhhCQ679ISz26T2QzOlGzWPmQdNGoQ12cp/" +
                   "ZSZyMGvkZERKzmMkDT4ZVP5VCIjm3s9GCxzNA/w1GncqzeYEXPu8UBlwKBgQC1SRi1+GIyCy7HQBAO/S" +
                   "H8GC0IOSLGCp0DtVFwCErAvQmHtPiFI3Zx+SlKbpcV/cF6Gu3v/Clj3rPQpOP55FZdJr20yDgD+yjmZK" +
                   "P7IS7DUPa3PPcgvr3zsHfCLhkla65myuQQmnMsvZDLjyTBqCTtpQXaX4tCb+7bFZTkmGo3nQKBgH+Pe1" +
                   "Yj7AJCNDLHNKS2IqFbixnL9nstEP5mU4o+KgudeLs9Myeu5dr0s1gij0za65QdjrPnujQ2v9Q119a0ON" +
                   "coLVqssRdz7aet5eHhIyzocRjvcM4n7PHy3ZWg7vShDPXa0yEiWDcxF+UzgfxS40ORQ+9uDVPH4dXNXI" +
                   "5mBA8dAn8duLrINAbXWhpX+5ZDCw/J6+EFPmFxM6YBiGj+iaLpuCyBEo0DRqrfAjTPEIIxwGXhQBtG4Q" +
                   "bFOw6Urj34tBAP78cfSqj65UAIw+O1qfJ7bDZZrceEXXYRRucrDpVTaFWfABohoAhSEeO6CU/qb/k/qE" +
                   "kWfHEBpSMLUbjNyf9I";
        }
        return null;
    }
}
