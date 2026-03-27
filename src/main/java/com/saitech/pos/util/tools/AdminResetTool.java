package com.saitech.pos.util.tools;

import com.saitech.pos.util.DatabaseUtil;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.Base64;
import java.util.Scanner;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.SecureRandom;
import java.security.spec.KeySpec;

/**
 * Standalone tool to reset the 'admin' user password directly in the database.
 * This tool should be run via the provided .bat or .sh scripts for security.
 */
public class AdminResetTool {

    private static final int ITERATIONS = 100000;
    private static final int KEY_LENGTH = 256;

    public static void main(String[] args) {
        System.out.println("========================================");
        System.out.println("   ArogyaPOS Admin Password Reset Tool  ");
        System.out.println("========================================");

        Scanner scanner = new Scanner(System.in);
        System.out.print("Enter new admin password: ");
        String newPassword = scanner.nextLine().trim();

        if (newPassword.length() < 10) {
            System.err.println("Error: Password must be at least 10 characters long.");
            return;
        }

        System.out.print("Confirm new admin password: ");
        String confirmPassword = scanner.nextLine().trim();

        if (!newPassword.equals(confirmPassword)) {
            System.err.println("Error: Passwords do not match.");
            return;
        }

        try {
            System.out.println("Hashing password...");
            String passwordHash = hashPassword(newPassword);

            System.out.println("Updating database...");
            updateAdminPassword(passwordHash);

            System.out.println("SUCCESS: Admin password has been reset successfully.");
            System.out.println("You can now log in to ArogyaPOS with the new credentials.");
        } catch (Exception e) {
            System.err.println("FATAL ERROR: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static String hashPassword(String password) throws Exception {
        SecureRandom random = new SecureRandom();
        byte[] saltBytes = new byte[16];
        random.nextBytes(saltBytes);

        KeySpec spec = new PBEKeySpec(password.toCharArray(), saltBytes, ITERATIONS, KEY_LENGTH);
        SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] hashBytes = factory.generateSecret(spec).getEncoded();

        String saltBase64 = Base64.getEncoder().encodeToString(saltBytes);
        String hashBase64 = Base64.getEncoder().encodeToString(hashBytes);

        return ITERATIONS + ":" + saltBase64 + ":" + hashBase64;
    }

    private static void updateAdminPassword(String passwordHash) throws Exception {
        String sql = "UPDATE app_user SET password_hash = ? WHERE username = 'admin'";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, passwordHash);
            int affected = ps.executeUpdate();
            if (affected == 0) {
                // If 'admin' user doesn't exist, try to find any admin role user
                sql = "UPDATE app_user SET password_hash = ? WHERE role_id = (SELECT id FROM role WHERE name = 'ADMIN') LIMIT 1";
                try (PreparedStatement ps2 = conn.prepareStatement(sql)) {
                    ps2.setString(1, passwordHash);
                    if (ps2.executeUpdate() == 0) {
                        throw new Exception("No 'admin' user found in the database.");
                    }
                }
            }
        }
    }
}
