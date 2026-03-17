package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.User;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Properties;

public class FirstBrandingController {

    @FXML private TextField pharmacyNameField;
    @FXML private VBox adminSetupBox;
    @FXML private TextField adminFullNameField;
    @FXML private TextField adminUsernameField;
    @FXML private PasswordField adminPasswordField;
    @FXML private Label statusLabel;

    private CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private UserDAO userDAO = new UserDAO();

    @FXML
    public void initialize() {
        // If users already exist, hide the admin setup box
        if (!userDAO.getAllUsers().isEmpty()) {
            adminSetupBox.setVisible(false);
            adminSetupBox.setManaged(false);
        }
    }

    @FXML
    private void handleSaveBranding() {
        String pharmacyName = pharmacyNameField.getText().trim();
        if (pharmacyName.isEmpty()) {
            statusLabel.setText("Please enter your pharmacy name.");
            return;
        }

        // Create Admin if setup box is visible
        if (adminSetupBox.isVisible()) {
            String fullName = adminFullNameField.getText().trim();
            String username = adminUsernameField.getText().trim();
            String password = adminPasswordField.getText().trim();

            if (fullName.isEmpty() || username.isEmpty() || password.isEmpty()) {
                statusLabel.setText("Please fill in all administrator details.");
                return;
            }

            // Ensure roles exist
            userDAO.initializeRoles();

            User admin = new User();
            admin.setFullName(fullName);
            admin.setUsername(username);
            admin.setPassword(password); // Will be hashed by UserDAO
            admin.setRole("ADMIN");
            admin.setActive(true);

            if (!userDAO.saveUser(admin)) {
                statusLabel.setText("Failed to create administrator account. Username might already exist.");
                return;
            }
        }

        // Save Branding to Database
        CompanySettings settings = settingsDAO.getSettings();
        if (settings == null) {
            settings = new CompanySettings();
        }
        settings.setPharmacyName(pharmacyName);
        
        if (settingsDAO.saveSettings(settings)) {
            // Mark branding as configured in config.properties
            markBrandingConfigured();
            
            // Invalidate cache
            CompanySettingsDAO.invalidateCache();
            
            // Close window
            Stage stage = (Stage) pharmacyNameField.getScene().getWindow();
            stage.close();
        } else {
            statusLabel.setText("Failed to save branding. Please try again.");
        }
    }

    private void markBrandingConfigured() {
        File configDir = new File(System.getProperty("user.home") + "/ArogyaPOS");
        if (!configDir.exists()) {
            configDir.mkdirs();
        }

        File configFile = new File(configDir, "config.properties");
        Properties props = new Properties();

        // Load existing props if any
        if (configFile.exists()) {
            try (FileInputStream fis = new FileInputStream(configFile)) {
                props.load(fis);
            } catch (IOException e) {
                // Ignore
            }
        }

        props.setProperty("branding.configured", "true");

        try (FileOutputStream fos = new FileOutputStream(configFile)) {
            props.store(fos, "ArogyaPOS Configuration");
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
