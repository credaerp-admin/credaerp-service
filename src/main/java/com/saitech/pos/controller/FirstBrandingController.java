package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.User;
import com.saitech.pos.util.CredentialPolicy;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.dao.BusinessProfileDAO;
import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.model.BusinessProfile;
import com.saitech.pos.model.ProductProfile;
import javafx.collections.FXCollections;
import javafx.scene.control.ComboBox;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


public class FirstBrandingController {
    private static final Logger logger = LoggerFactory.getLogger(FirstBrandingController.class);

    @FXML private TextField pharmacyNameField;
    @FXML private VBox adminSetupBox;
    @FXML private TextField adminFullNameField;
    @FXML private TextField adminUsernameField;
    @FXML private PasswordField adminPasswordField;
    @FXML private ComboBox<BusinessVertical> verticalComboBox;
    @FXML private ComboBox<ProductProfile> productProfileComboBox;
    @FXML private Label statusLabel;

    private CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private UserDAO userDAO = new UserDAO();

    @FXML
    public void initialize() {
        verticalComboBox.setItems(FXCollections.observableArrayList(BusinessVertical.values()));
        productProfileComboBox.setItems(FXCollections.observableArrayList(ProductProfile.values()));

        // Packaged installers identify their product through the same property
        // used by FeatureFlags. Keep the selector available for shared/developer
        // builds, but make a product installer a single-purpose experience.
        String packagedProduct = System.getProperty("creda.product");
        String packagedVertical = System.getProperty("creda.vertical");
        boolean packagedProductBuild = isSupportedPackagedProduct(packagedProduct);
        boolean verticalLockedBySystemProperty = packagedVertical != null && !packagedVertical.isBlank();
        ProductProfile initialProduct = packagedProductBuild
                ? ProductProfile.fromString(packagedProduct)
                : ProductProfile.CREDARX; // Preserve the historic first-run Pharmacy default.
        productProfileComboBox.setValue(initialProduct);
        configureVerticalSelector(initialProduct, packagedVertical);
        productProfileComboBox.valueProperty().addListener((obs, oldProduct, newProduct) -> {
            if (newProduct != null) {
                configureVerticalSelector(newProduct, System.getProperty("creda.vertical"));
            }
        });

        if (packagedProductBuild) {
            productProfileComboBox.setVisible(false);
            productProfileComboBox.setManaged(false);
        }
        if (verticalLockedBySystemProperty) {
            verticalComboBox.setVisible(false);
            verticalComboBox.setManaged(false);
        }
        
        // If users already exist, hide the admin setup box
        if (userDAO.hasAnyUsers()) {
            adminSetupBox.setVisible(false);
            adminSetupBox.setManaged(false);
        }

        // Fix ComboBox text visibility for selected item
        verticalComboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(BusinessVertical item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(verticalComboBox.getPromptText());
                } else {
                    setText(item.toString());
                    setStyle("-fx-text-fill: white;");
                }
            }
        });

        // Also fix dropdown list cell visibility
        verticalComboBox.setCellFactory(lv -> new ListCell<BusinessVertical>() {
            @Override
            protected void updateItem(BusinessVertical item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.toString());
                    // Use a slightly different dark color for items to distinguish them from the root background
                    setStyle("-fx-text-fill: white; -fx-background-color: #1a1a2e; -fx-padding: 10; -fx-font-size: 14px;");
                }
            }
        });

        productProfileComboBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(ProductProfile item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? productProfileComboBox.getPromptText() : item.getDisplayName());
                setStyle("-fx-text-fill: white;");
            }
        });
        productProfileComboBox.setCellFactory(lv -> new ListCell<ProductProfile>() {
            @Override
            protected void updateItem(ProductProfile item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.getDisplayName());
                setStyle("-fx-text-fill: white; -fx-background-color: #1a1a2e; -fx-padding: 10; -fx-font-size: 14px;");
            }
        });
    }

    private static boolean isSupportedPackagedProduct(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        ProductProfile product = ProductProfile.fromString(value);
        return product == ProductProfile.CREDARX || product == ProductProfile.CREDARetail;
    }

    private void configureVerticalSelector(ProductProfile product, String packagedVertical) {
        if (packagedVertical != null && !packagedVertical.isBlank()) {
            BusinessVertical forced = BusinessVertical.fromString(packagedVertical);
            verticalComboBox.setItems(FXCollections.observableArrayList(BusinessVertical.values()));
            verticalComboBox.setValue(forced);
            verticalComboBox.setVisible(false);
            verticalComboBox.setManaged(false);
            return;
        }
        if (product == ProductProfile.CREDARetail) {
            verticalComboBox.setItems(FXCollections.observableArrayList(
                    BusinessVertical.CLOTHING,
                    BusinessVertical.JEWELLERY,
                    BusinessVertical.FOOTWEAR,
                    BusinessVertical.GENERAL));
            verticalComboBox.setValue(BusinessVertical.CLOTHING);
            verticalComboBox.setVisible(true);
            verticalComboBox.setManaged(true);
        } else {
            verticalComboBox.setItems(FXCollections.observableArrayList(BusinessVertical.values()));
            verticalComboBox.setValue(product != null ? product.getDefaultVertical() : BusinessVertical.PHARMACY);
            verticalComboBox.setVisible(false);
            verticalComboBox.setManaged(false);
        }
    }

    static BusinessVertical resolveSelectedVertical(ProductProfile selectedProduct,
                                                    BusinessVertical comboValue,
                                                    boolean verticalSelectorVisible,
                                                    String packagedVerticalProperty) {
        if (packagedVerticalProperty != null && !packagedVerticalProperty.isBlank()) {
            return BusinessVertical.fromString(packagedVerticalProperty);
        }
        if (verticalSelectorVisible && comboValue != null) {
            return comboValue;
        }
        return selectedProduct != null ? selectedProduct.getDefaultVertical() : comboValue;
    }

    @FXML
    private void handleSaveBranding() {
        String pharmacyName = pharmacyNameField.getText().trim();
        if (pharmacyName.isEmpty()) {
            statusLabel.setText("Please enter your business name.");
            return;
        }

        ProductProfile selectedProduct = productProfileComboBox.getValue();
        BusinessVertical selectedVertical = resolveSelectedVertical(
                selectedProduct,
                verticalComboBox.getValue(),
                verticalComboBox.isVisible(),
                System.getProperty("creda.vertical"));
        if (selectedVertical == null) {
            statusLabel.setText("Please select a product profile.");
            return;
        }
        if (selectedProduct == null) {
            statusLabel.setText("Please select a product profile.");
            return;
        }

        // Create Admin only when the database is still empty. This makes a
        // partially completed first-run setup safe to resume after restart.
        if (adminSetupBox.isVisible() && !userDAO.hasAnyUsers()) {
            String fullName = adminFullNameField.getText().trim();
            String username = adminUsernameField.getText().trim();
            String password = adminPasswordField.getText().trim();

            if (fullName.isEmpty() || username.isEmpty() || password.isEmpty()) {
                statusLabel.setText("Please fill in all administrator details.");
                return;
            }
            CredentialPolicy.ValidationResult usernameValidation = CredentialPolicy.validateUsername(username);
            if (!usernameValidation.isValid()) {
                statusLabel.setText(usernameValidation.getMessage());
                return;
            }
            CredentialPolicy.ValidationResult passwordValidation =
                    CredentialPolicy.validatePassword(password, username, fullName);
            if (!passwordValidation.isValid()) {
                statusLabel.setText(passwordValidation.getMessage());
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
        settings.setBusinessVertical(selectedVertical.name());
        settings.setApparelGstSlabEnabled(selectedVertical == BusinessVertical.CLOTHING);
        
        if (settingsDAO.saveSettings(settings)) {
            // Save or update the Business Profile. Reusing an existing row
            // prevents duplicate-profile errors when setup is resumed.
            BusinessProfileDAO profileDAO = new BusinessProfileDAO();
            BusinessProfile profile = profileDAO.getProfile();
            if (profile == null) {
                profile = new BusinessProfile();
            }
            profile.setBusinessName(pharmacyName);
            profile.setVertical(selectedVertical);
            profile.setProductProfile(selectedProduct);
            profile.setActive(true);
            if (!profileDAO.save(profile)) {
                statusLabel.setText("Branding was saved, but the business profile could not be completed. Please retry.");
                return;
            }
            
            // Invalidate cache and update context
            CompanySettingsDAO.invalidateCache();
            TenantContext.setCurrentProfile(profile);
            com.saitech.pos.util.FeatureFlags.init(profile);
            
            // Close window
            Stage stage = (Stage) pharmacyNameField.getScene().getWindow();
            stage.close();
        } else {
            statusLabel.setText("Failed to save branding. Please try again.");
        }
    }

}
