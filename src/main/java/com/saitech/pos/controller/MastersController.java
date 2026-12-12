package com.saitech.pos.controller;

import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.UiUtil;

import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Scene;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.ResourceBundle;

public class MastersController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(MastersController.class);

    @FXML private VBox promotionsCard;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.SYSTEM_SETTINGS, null)) return;
        boolean canManagePromos = com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.PROMOTIONS_MANAGE);
        if (promotionsCard != null) {
            promotionsCard.setVisible(canManagePromos);
            promotionsCard.setManaged(canManagePromos);
        }
    }

    @FXML
    private void handleUserSetup() {
        try {
            FXMLLoader loader = createSettingsLoader("/fxml/user_management.fxml");
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("User Management - Staff Accounts & Roles");
            Window owner = UiUtil.getActiveWindow();
            UiUtil.configureModal(dialogStage, owner);
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error showing form in MasterSetupController", e);
            AlertUtil.showError("Error", "Could not open form: " + e.getMessage());
        }
    }

    @FXML
    private void handleRoleSetup() {
        try {
            FXMLLoader loader = createSettingsLoader("/fxml/role_management.fxml");
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Role Management - Permissions & Access Control");
            Window owner = UiUtil.getActiveWindow();
            UiUtil.configureModal(dialogStage, owner);
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error showing role management dialog", e);
            AlertUtil.showError("Error", "Could not open Role Management: " + e.getMessage());
        }
    }

    @FXML
    private void handleCheckForUpdates() {
        AlertUtil.showInfo("Checking for Updates", com.saitech.pos.util.FeatureFlags.getBrandName() + " is checking for the latest release. Please wait...");
        com.saitech.pos.service.AutoUpdateService.getInstance().checkForUpdates(true, null);
    }

    @FXML
    private void handleCompanySetup() {
        try {
            FXMLLoader loader = createSettingsLoader("/fxml/company_profile.fxml");
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            String profileTitle = com.saitech.pos.util.FeatureFlags.isPharmacy() ? "Pharmacy Profile" : "Business Profile";
            dialogStage.setTitle(profileTitle + " - Company Details");
            Window owner = UiUtil.getActiveWindow();
            UiUtil.configureModal(dialogStage, owner);
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Company Profile dialog", e);
            AlertUtil.showError("Error", "Could not open Company Profile: " + e.getMessage());
        }
    }

    @FXML
    private void handleDBSetup() {
        try {
            FXMLLoader loader = createSettingsLoader("/fxml/database_settings.fxml");
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Backup & Restore - Database Maintenance");
            Window owner = UiUtil.getActiveWindow();
            UiUtil.configureModal(dialogStage, owner);
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Database Settings dialog", e);
            AlertUtil.showError("Error", "Could not open Database Settings: " + e.getMessage());
        }
    }

    @FXML
    private void handlePrinterSetup() {
        try {
            FXMLLoader loader = createSettingsLoader("/fxml/printer_settings.fxml");
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Printer Settings - Bill Printing Configuration");
            Window owner = UiUtil.getActiveWindow();
            UiUtil.configureModal(dialogStage, owner);
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Printer Settings dialog", e);
            AlertUtil.showError("Error", "Could not open Printer Settings: " + e.getMessage());
        }
    }

    @FXML
    private void handleLoyaltySetup() {
        try {
            FXMLLoader loader = createSettingsLoader("/fxml/loyalty_settings.fxml");
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Loyalty Program - Points & Rewards Configuration");
            Window owner = UiUtil.getActiveWindow();
            UiUtil.configureModal(dialogStage, owner);
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Loyalty Settings dialog", e);
            AlertUtil.showError("Error", "Could not open Loyalty Settings: " + e.getMessage());
        }
    }

    @FXML
    private void handlePromotionsSetup() {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.PROMOTIONS_MANAGE, null)) {
            return;
        }
        try {
            FXMLLoader loader = createSettingsLoader("/fxml/promotions.fxml");
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Offers & Schemes Management");
            Window owner = UiUtil.getActiveWindow();
            UiUtil.configureModal(dialogStage, owner);
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Offers & Schemes dialog", e);
            AlertUtil.showError("Error", "Could not open Offers & Schemes: " + e.getMessage());
        }
    }

    @FXML
    private void handleLogSetup() {
        try {
            FXMLLoader loader = createSettingsLoader("/fxml/audit_logs.fxml");
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Audit Logs - System Activity History");
            Window owner = UiUtil.getActiveWindow();
            UiUtil.configureModal(dialogStage, owner);
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Audit Logs dialog", e);
            AlertUtil.showError("Error", "Could not open Audit Logs: " + e.getMessage());
        }
    }

    private FXMLLoader createSettingsLoader(String resource) {
        URL url = getClass().getResource(resource);
        if (url == null) throw new IllegalStateException("Settings view not found: " + resource);
        FXMLLoader loader = new FXMLLoader(url);
        loader.setClassLoader(getClass().getClassLoader());
        return loader;
    }
}
