package com.saitech.pos.test;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;

public class TestPassword {
    public static void main(String[] args) {
        if (args.length == 0 || args[0] == null || args[0].isBlank()) {
            System.out.println("Usage: TestPassword <password>");
            return;
        }
        String password = args[0];
        String hashed = hashPassword(password);
        System.out.println("Hashed: " + hashed);
    }

    private static String hashPassword(String password) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(password.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }
}
