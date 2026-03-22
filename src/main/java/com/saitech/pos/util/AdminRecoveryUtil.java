package com.saitech.pos.util;

import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Scanner;

/**
 * STANDALONE EMERGENCY ADMIN RECOVERY TOOL
 * 
 * This tool resets the 'admin' user password or creates it if it doesn't exist.
 * It is intended for use by support staff when a client forgets their credentials.
 */
public class AdminRecoveryUtil {
    private static final Logger logger = LoggerFactory.getLogger(AdminRecoveryUtil.class);

    public static void main(String[] args) {
        try (Scanner scanner = new Scanner(System.in)) {
            System.out.println("\n========================================");
            System.out.println("   ArogyaPOS Admin Recovery Utility");
            System.out.println("========================================\n");

            System.out.println("This tool will reset the 'admin' user password.");
            System.out.print("Proceed? (y/n): ");
            
            String confirm = scanner.nextLine();
            
            if (!confirm.equalsIgnoreCase("y")) {
                System.out.println("Aborted.");
                return;
            }

            System.out.print("Enter NEW password for 'admin': ");
            String newPassword = scanner.nextLine();
            
            if (newPassword == null || newPassword.trim().isEmpty()) {
                System.out.println("Error: Password cannot be empty.");
                return;
            }

            // We need to initialize the DB connection first
            DatabaseInitializer.initialize();
            
            // Set a default tenant for the recovery tool (default is usually 1)
            TenantContext.setCurrentTenantId(1);

            UserDAO userDAO = new UserDAO();
            User admin = userDAO.getUserByUsername("admin");

            if (admin == null) {
                System.out.println("User 'admin' does not exist. Creating new admin user...");
                admin = new User();
                admin.setUsername("admin");
                admin.setPassword(newPassword);
                admin.setFullName("System Administrator");
                admin.setRole("ADMIN");
                admin.setActive(true);
                
                if (userDAO.saveUser(admin)) {
                    System.out.println("SUCCESS: Admin user created with your new password.");
                } else {
                    System.out.println("FAILED: Could not create admin user.");
                }
            } else {
                System.out.println("User 'admin' found. Resetting password...");
                if (userDAO.resetPassword(admin.getId(), newPassword)) {
                    System.out.println("SUCCESS: Admin password has been reset.");
                } else {
                    System.out.println("FAILED: Could not reset password.");
                }
            }
        } catch (Exception e) {
            System.err.println("CRITICAL ERROR: " + e.getMessage());
            logger.error("Admin recovery failed", e);
        } finally {
            DatabaseUtil.closePool();
        }
    }
}
