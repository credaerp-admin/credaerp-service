package com.saitech.pos.util;

import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.User;
import com.saitech.pos.util.CredentialPolicy.ValidationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Properties;

public class FirstBootSetup {
    private static final Logger logger = LoggerFactory.getLogger(FirstBootSetup.class);
    
    public static void runFirstBootCheck() {
        File firstBootFile = new File(System.getProperty("user.home") + "/ArogyaPOS/first_boot.properties");
        
        if (!firstBootFile.exists()) {
            return; // Normal execution, setup already happened
        }

        logger.info("First boot properties file detected. Processing dynamic admin setup...");
        if (!FileSecurityUtil.ensureOwnerOnlyFile(firstBootFile)) {
            logger.error("Refusing to process insecure first boot file at {}", firstBootFile.getAbsolutePath());
            FileSecurityUtil.bestEffortSecureDelete(firstBootFile);
            return;
        }

        try (FileInputStream fis = new FileInputStream(firstBootFile)) {
            Properties props = new Properties();
            props.load(fis);
            
            String username = props.getProperty("admin.user");
            String password = props.getProperty("admin.password");
            
            if (username == null || username.trim().isEmpty() || password == null || password.trim().isEmpty()) {
                logger.error("first_boot.properties is structurally invalid. Missing username or password.");
                return;
            }
            
            UserDAO userDAO = new UserDAO();
            
            // Check if ANY users exist to ensure we don't accidentally overwrite an active system
            if (userDAO.hasAnyUsers()) {
                logger.warn("Users already exist in the database. Discarding first boot request to prevent security issues.");
                deleteSecurely(firstBootFile);
                return;
            }
            
            // Ensure roles exist before inserting a user
            userDAO.initializeRoles();
            
            // Aggressively remove any trailing/leading whitespace or invisible characters 
            // (\r, \n) that shell scripts might have accidentally appended.
            String cleanUser = username.replaceAll("\\s+", "");
            String cleanPass = password.replaceAll("\\s+", "");
            ValidationResult usernameValidation = CredentialPolicy.validateUsername(cleanUser);
            ValidationResult passwordValidation =
                    CredentialPolicy.validatePassword(cleanPass, cleanUser, "System Administrator");
            if (!usernameValidation.isValid() || !passwordValidation.isValid()) {
                logger.error("first_boot.properties contains invalid administrator credentials. usernameError={}, passwordError={}",
                        usernameValidation.getMessage(), passwordValidation.getMessage());
                FileSecurityUtil.bestEffortSecureDelete(firstBootFile);
                return;
            }

            // Create the first admin
            User admin = new User();
            admin.setUsername(cleanUser);
            admin.setPassword(cleanPass);
            admin.setFullName("System Administrator");
            admin.setRole("ADMIN");
            admin.setActive(true);
            
            boolean saved = userDAO.saveUser(admin);
            if (saved) {
                logger.info("Successfully provisioned dynamic admin user for first boot.");
                deleteSecurely(firstBootFile);
            } else {
                logger.error("Failed to provision dynamic admin user.");
                FileSecurityUtil.bestEffortSecureDelete(firstBootFile);
            }
            
        } catch (IOException e) {
            logger.error("Error reading first_boot.properties", e);
        }
    }
    
    private static void deleteSecurely(File file) {
        if (file.exists()) {
            boolean deleted = FileSecurityUtil.bestEffortSecureDelete(file);
            if (deleted) {
                logger.info("first_boot.properties securely deleted.");
            } else {
                logger.error("Failed to delete first_boot.properties. Please delete it manually to ensure security!");
            }
        }
    }
}
