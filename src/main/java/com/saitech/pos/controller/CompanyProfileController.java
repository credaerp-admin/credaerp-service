package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.CreditSettingsDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.SessionManager;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.PasswordField;
import javafx.scene.control.RadioButton;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleGroup;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.ResourceBundle;

public class CompanyProfileController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(CompanyProfileController.class);

    @FXML
    private TextField pharmacyNameField;
    @FXML
    private TextField addressLine1Field;
    @FXML
    private TextField addressLine2Field;
    @FXML
    private TextField cityField;
    @FXML
    private TextField stateField;
    @FXML
    private TextField pincodeField;
    @FXML
    private TextField phoneField;
    @FXML
    private TextField mobileField;
    @FXML
    private TextField emailField;
    @FXML
    private TextField websiteField;
    @FXML
    private TextField invoicePrefixField;
    @FXML
    private TextField purchasePrefixField;
    @FXML
    private TextField returnPrefixField;
    @FXML
    private TextField gstNoField;
    @FXML
    private TextField stateCodeField;
    @FXML
    private CheckBox eInvoiceEnabledCheck;
    @FXML
    private TextField drugLicenseNoField;
    @FXML
    private TextField fssaiNoField;
    @FXML
    private TextField cinNoField;
    @FXML
    private TextField panNoField;
    @FXML
    private TextArea footerMessageField;
    @FXML
    private CheckBox whatsappEnabledCheck;
    @FXML
    private CheckBox showGstOnBillCheck;
    @FXML
    private CheckBox showLicenseOnBillCheck;
    @FXML
    private ComboBox<String> gstFilingSchemeCombo;
    @FXML
    private TextField annualTurnoverField;
    @FXML
    private TextField creditOverdueDaysField;
    @FXML
    private Button saveBtn;
    @FXML
    private Button closeBtn;

    // Integrated Payment Settings
    @FXML
    private TitledPane pedSettingsPane;
    @FXML
    private CheckBox pedEnabledCheck;
    @FXML
    private ComboBox<String> pedProviderCombo;
    @FXML
    private RadioButton cloudModeRadio;
    @FXML
    private RadioButton localModeRadio;
    @FXML
    private ToggleGroup connectionModeGroup;
    @FXML
    private TextField phonepeTerminalIdField;
    @FXML
    private TextField pedIpField;
    @FXML
    private TextField pedConfigField;

    // PhonePe Cloud API Settings
    @FXML
    private TextField phonepeMerchantIdField;
    @FXML
    private PasswordField phonepeSaltKeyField;
    @FXML
    private Spinner<Integer> phonepeSaltIndexSpinner;
    @FXML
    private PasswordField geminiApiKeyField;
    @FXML
    private TextField geminiModelField;

    private CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private CreditSettingsDAO creditSettingsDAO = new CreditSettingsDAO();
    private CompanySettings settings;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!SessionManager.isAdmin()) {
            AlertUtil.showError("Access Denied", "Administrator privileges are required to view or edit company settings.");
            setFormBusy(true); // Disable all controls
            return;
        }

        if (pedProviderCombo != null) {
            pedProviderCombo.getItems().addAll("Manual", "PhonePe", "MSwipe", "PineLabs");
        }
        if (phonepeSaltIndexSpinner != null) {
            phonepeSaltIndexSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 10, 1));
        }
        if (gstFilingSchemeCombo != null) {
            gstFilingSchemeCombo.getItems().addAll(
                "MONTHLY — Regular (Turnover > ₹5 Crore)",
                "QRMP — Quarterly Return Monthly Payment (Turnover ≤ ₹5 Crore)",
                "COMPOSITION — Composition Scheme (Turnover ≤ ₹1.5 Crore)"
            );
        }
        applyPedFeatureAvailability();
        loadSettings();
    }

    private void applyPedFeatureAvailability() {
        if (FeatureFlags.isIntegratedPaymentEnabled()) {
            if (pedSettingsPane != null) {
                pedSettingsPane.setDisable(false);
                pedSettingsPane.setText("Integrated Payments (PED)");
            }
            return;
        }
        if (pedSettingsPane != null) {
            pedSettingsPane.setExpanded(false);
            pedSettingsPane.setDisable(true);
            pedSettingsPane.setText("Integrated Payments (PED) (Coming Soon)");
        }
    }

    private void loadSettings() {
        setFormBusy(true);
        javafx.concurrent.Task<CompanySettings> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected CompanySettings call() {
                return settingsDAO.getSettings();
            }

            @Override
            protected void succeeded() {
                settings = getValue();
                populateSettings(settings);
                setFormBusy(false);
            }

            @Override
            protected void failed() {
                settings = new CompanySettings();
                populateSettings(settings);
                setFormBusy(false);
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void populateSettings(CompanySettings settings) {
        if (settings == null) {
            return;
        }

        setTextSafely(pharmacyNameField, settings.getPharmacyName());
        setTextSafely(addressLine1Field, settings.getAddress());
        setTextSafely(addressLine2Field, settings.getAddressLine2());
        setTextSafely(cityField, settings.getCity());
        setTextSafely(stateField, settings.getState());
        setTextSafely(pincodeField, settings.getPincode());
        setTextSafely(phoneField, settings.getPhone());
        setTextSafely(mobileField, settings.getMobile());
        setTextSafely(emailField, settings.getEmail());
        setTextSafely(websiteField, settings.getWebsite());
        setTextSafely(invoicePrefixField, settings.getInvoicePrefix());
        setTextSafely(purchasePrefixField, settings.getPurchasePrefix());
        setTextSafely(returnPrefixField, settings.getReturnPrefix());
        setTextSafely(gstNoField, settings.getGstNo());
        setTextSafely(stateCodeField, settings.getStateCode());
        if (eInvoiceEnabledCheck != null) {
            eInvoiceEnabledCheck.setSelected(settings.isEInvoiceEnabled());
        }
        setTextSafely(drugLicenseNoField, settings.getDrugLicenseNo());
        setTextSafely(fssaiNoField, settings.getFssaiNo());
        setTextSafely(cinNoField, settings.getCinNo());
        setTextSafely(panNoField, settings.getPanNo());
        setTextSafely(footerMessageField, settings.getFooterMessage());
        if (showGstOnBillCheck != null) {
            showGstOnBillCheck.setSelected(settings.isPrintGst());
        }
        if (showLicenseOnBillCheck != null) {
            showLicenseOnBillCheck.setSelected(settings.isPrintLicense());
        }
        if (whatsappEnabledCheck != null) {
            whatsappEnabledCheck.setSelected(settings.isWhatsappEnabled());
        }
        if (gstFilingSchemeCombo != null) {
            String scheme = settings.getGstFilingScheme() != null ? settings.getGstFilingScheme().toUpperCase() : "MONTHLY";
            String target = gstFilingSchemeCombo.getItems().stream()
                    .filter(i -> i.startsWith(scheme))
                    .findFirst().orElse(gstFilingSchemeCombo.getItems().get(0));
            gstFilingSchemeCombo.setValue(target);
        }
        if (annualTurnoverField != null) {
            java.math.BigDecimal t = settings.getAnnualAggregateTurnover();
            annualTurnoverField.setText(t != null && t.compareTo(java.math.BigDecimal.ZERO) > 0 ? t.toPlainString() : "");
        }
        if (creditOverdueDaysField != null) {
            creditOverdueDaysField.setText(String.valueOf(creditSettingsDAO.getOverdueDays()));
        }

        if (pedEnabledCheck != null) pedEnabledCheck.setSelected(settings.isPedEnabled());
        if (pedProviderCombo != null) pedProviderCombo.setValue(settings.getPedProvider());

        if (cloudModeRadio != null && localModeRadio != null) {
            if ("LOCAL".equalsIgnoreCase(settings.getPedConnectionMode())) {
                localModeRadio.setSelected(true);
            } else {
                cloudModeRadio.setSelected(true);
            }
        }

        setTextSafely(phonepeTerminalIdField, settings.getPhonepeTerminalId());
        setTextSafely(pedIpField, settings.getPedIpAddress());
        setTextSafely(pedConfigField, settings.getPedConfig());
        setTextSafely(phonepeMerchantIdField, settings.getPhonepeMerchantId());
        setTextSafely(phonepeSaltKeyField, settings.getPhonepeSaltKey());
        setTextSafely(geminiApiKeyField, settings.getGeminiApiKey());
        String savedModel = settings.getGeminiModel();
        setTextSafely(geminiModelField,
                (savedModel != null && !savedModel.isBlank()) ? savedModel : "gemini-3.6-flash");
        if (phonepeSaltIndexSpinner != null) {
            int saltIndex = settings.getPhonepeSaltIndex() > 0 ? settings.getPhonepeSaltIndex() : 1;
            phonepeSaltIndexSpinner.getValueFactory().setValue(saltIndex);
        }
    }

    private void setFormBusy(boolean busy) {
        if (pharmacyNameField != null) pharmacyNameField.setDisable(busy);
        if (addressLine1Field != null) addressLine1Field.setDisable(busy);
        if (addressLine2Field != null) addressLine2Field.setDisable(busy);
        if (cityField != null) cityField.setDisable(busy);
        if (stateField != null) stateField.setDisable(busy);
        if (pincodeField != null) pincodeField.setDisable(busy);
        if (phoneField != null) phoneField.setDisable(busy);
        if (mobileField != null) mobileField.setDisable(busy);
        if (emailField != null) emailField.setDisable(busy);
        if (websiteField != null) websiteField.setDisable(busy);
        if (invoicePrefixField != null) invoicePrefixField.setDisable(busy);
        if (purchasePrefixField != null) purchasePrefixField.setDisable(busy);
        if (returnPrefixField != null) returnPrefixField.setDisable(busy);
        if (gstNoField != null) gstNoField.setDisable(busy);
        if (stateCodeField != null) stateCodeField.setDisable(busy);
        if (eInvoiceEnabledCheck != null) eInvoiceEnabledCheck.setDisable(busy);
        if (drugLicenseNoField != null) drugLicenseNoField.setDisable(busy);
        if (fssaiNoField != null) fssaiNoField.setDisable(busy);
        if (cinNoField != null) cinNoField.setDisable(busy);
        if (panNoField != null) panNoField.setDisable(busy);
        if (footerMessageField != null) footerMessageField.setDisable(busy);
        if (showGstOnBillCheck != null) showGstOnBillCheck.setDisable(busy);
        if (showLicenseOnBillCheck != null) showLicenseOnBillCheck.setDisable(busy);
        if (whatsappEnabledCheck != null) whatsappEnabledCheck.setDisable(busy);
        boolean pedBusy = busy || !FeatureFlags.isIntegratedPaymentEnabled();
        if (pedEnabledCheck != null) pedEnabledCheck.setDisable(pedBusy);
        if (pedProviderCombo != null) pedProviderCombo.setDisable(pedBusy);
        if (cloudModeRadio != null) cloudModeRadio.setDisable(pedBusy);
        if (localModeRadio != null) localModeRadio.setDisable(pedBusy);
        if (phonepeTerminalIdField != null) phonepeTerminalIdField.setDisable(pedBusy);
        if (pedIpField != null) pedIpField.setDisable(pedBusy);
        if (pedConfigField != null) pedConfigField.setDisable(pedBusy);
        if (phonepeMerchantIdField != null) phonepeMerchantIdField.setDisable(pedBusy);
        if (phonepeSaltKeyField != null) phonepeSaltKeyField.setDisable(pedBusy);
        if (phonepeSaltIndexSpinner != null) phonepeSaltIndexSpinner.setDisable(pedBusy);
        if (geminiApiKeyField != null) geminiApiKeyField.setDisable(busy);
        if (geminiModelField != null) geminiModelField.setDisable(busy);
        if (creditOverdueDaysField != null) creditOverdueDaysField.setDisable(busy);
        if (saveBtn != null) saveBtn.setDisable(busy);
        if (closeBtn != null) closeBtn.setDisable(busy);
    }

    private void setTextSafely(TextField field, String value) {
        if (field != null) {
            field.setText(value != null ? value : "");
        }
    }

    private void setTextSafely(TextArea area, String value) {
        if (area != null) {
            area.setText(value != null ? value : "");
        }
    }

    private String getTextSafely(TextField field) {
        return field != null && field.getText() != null ? field.getText().trim() : "";
    }

    private String getTextSafely(TextArea area) {
        return area != null && area.getText() != null ? area.getText().trim() : "";
    }

    @FXML
    private void handleSave() {
        // Validate required fields
        if (getTextSafely(pharmacyNameField).isEmpty()) {
            showAlert("Validation Error", "Pharmacy name is required.");
            return;
        }
        if (creditOverdueDaysField != null) {
            try {
                int days = Integer.parseInt(getTextSafely(creditOverdueDaysField));
                if (days < 1 || days > 3650) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                showAlert("Validation Error", "Customer credit overdue days must be a whole number between 1 and 3650.");
                return;
            }
        }

        CompanySettings snapshot = buildSettingsSnapshot();
        final int overdueDays = creditOverdueDaysField != null
                ? Integer.parseInt(getTextSafely(creditOverdueDaysField)) : CreditSettingsDAO.DEFAULT_OVERDUE_DAYS;
        setFormBusy(true);

        javafx.concurrent.Task<Boolean> saveTask = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() {
                boolean settingsSaved = settingsDAO.saveSettings(snapshot);
                if (!settingsSaved) return false;
                return creditSettingsDAO.saveOverdueDays(overdueDays);
            }

            @Override
            protected void succeeded() {
                setFormBusy(false);
                if (Boolean.TRUE.equals(getValue())) {
                    settings = snapshot;
                    CompanySettingsDAO.invalidateCache();
                    showAlert("Success", "Company profile saved successfully.");
                } else {
                    showAlert("Error", "Failed to save company profile.");
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to save company profile", getException());
                setFormBusy(false);
                showAlert("Error", "Failed to save company profile: " + getException().getMessage());
            }
        };
        AppExecutor.runTask(saveTask);
    }

    @FXML
    private void handleCancel() {
        loadSettings();
    }

    @FXML
    private void handleClose() {
        Stage stage = (Stage) pharmacyNameField.getScene().getWindow();
        if (stage != null) {
            stage.close();
        }
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }

    private CompanySettings buildSettingsSnapshot() {
        CompanySettings snapshot = settings != null ? settings.copy() : new CompanySettings();

        snapshot.setPharmacyName(getTextSafely(pharmacyNameField));
        snapshot.setAddress(getTextSafely(addressLine1Field));
        snapshot.setAddressLine2(getTextSafely(addressLine2Field));
        snapshot.setCity(getTextSafely(cityField));
        snapshot.setState(getTextSafely(stateField));
        snapshot.setPincode(getTextSafely(pincodeField));
        snapshot.setPhone(getTextSafely(phoneField));
        snapshot.setMobile(getTextSafely(mobileField));
        snapshot.setEmail(getTextSafely(emailField));
        snapshot.setWebsite(getTextSafely(websiteField));
        snapshot.setInvoicePrefix(getTextSafely(invoicePrefixField));
        snapshot.setPurchasePrefix(getTextSafely(purchasePrefixField));
        snapshot.setReturnPrefix(getTextSafely(returnPrefixField));
        snapshot.setGstNo(getTextSafely(gstNoField));
        snapshot.setDrugLicenseNo(getTextSafely(drugLicenseNoField));
        snapshot.setFssaiNo(getTextSafely(fssaiNoField));
        snapshot.setCinNo(getTextSafely(cinNoField));
        snapshot.setPanNo(getTextSafely(panNoField));
        snapshot.setFooterMessage(getTextSafely(footerMessageField));

        snapshot.setGstin(snapshot.getGstNo());
        snapshot.setStateCode(getTextSafely(stateCodeField));
        snapshot.setDlNo1(snapshot.getDrugLicenseNo());
        snapshot.setFssai(snapshot.getFssaiNo());
        snapshot.setReceiptFooter(snapshot.getFooterMessage());

        snapshot.setGstRegistered(!getTextSafely(gstNoField).isEmpty());
        snapshot.setEInvoiceEnabled(eInvoiceEnabledCheck != null && eInvoiceEnabledCheck.isSelected());
        snapshot.setPrintGst(showGstOnBillCheck != null && showGstOnBillCheck.isSelected());
        snapshot.setShowGstOnBill(showGstOnBillCheck != null && showGstOnBillCheck.isSelected());
        snapshot.setPrintLicense(showLicenseOnBillCheck != null && showLicenseOnBillCheck.isSelected());
        snapshot.setShowLicenseOnBill(showLicenseOnBillCheck != null && showLicenseOnBillCheck.isSelected());
        snapshot.setWhatsappEnabled(whatsappEnabledCheck != null && whatsappEnabledCheck.isSelected());

        // GST Filing Scheme — extract the code prefix (MONTHLY / QRMP / COMPOSITION)
        if (gstFilingSchemeCombo != null && gstFilingSchemeCombo.getValue() != null) {
            String raw = gstFilingSchemeCombo.getValue();
            String code = raw.contains("—") ? raw.substring(0, raw.indexOf("—")).trim() : raw.trim();
            snapshot.setGstFilingScheme(code);
            // Sync compositionScheme flag for backward compatibility
            snapshot.setCompositionScheme("COMPOSITION".equalsIgnoreCase(code));
        }
        if (annualTurnoverField != null) {
            String txt = getTextSafely(annualTurnoverField).replaceAll("[^0-9.]", "");
            try {
                snapshot.setAnnualAggregateTurnover(txt.isEmpty() ? java.math.BigDecimal.ZERO : new java.math.BigDecimal(txt));
            } catch (NumberFormatException ignored) {
                snapshot.setAnnualAggregateTurnover(java.math.BigDecimal.ZERO);
            }
        }

        applyPedSettingsToSnapshot(snapshot);
        snapshot.setGeminiApiKey(getTextSafely(geminiApiKeyField));
        snapshot.setGeminiModel(getTextSafely(geminiModelField));
        return snapshot;
    }

    private void applyPedSettingsToSnapshot(CompanySettings snapshot) {
        if (!FeatureFlags.isIntegratedPaymentEnabled()) {
            snapshot.setPedEnabled(false);
            if (settings != null) {
                snapshot.setPedProvider(settings.getPedProvider());
                snapshot.setPedConnectionMode(settings.getPedConnectionMode());
                snapshot.setPhonepeTerminalId(settings.getPhonepeTerminalId());
                snapshot.setPedIpAddress(settings.getPedIpAddress());
                snapshot.setPedConfig(settings.getPedConfig());
                snapshot.setPhonepeMerchantId(settings.getPhonepeMerchantId());
                snapshot.setPhonepeSaltKey(settings.getPhonepeSaltKey());
                snapshot.setPhonepeSaltIndex(settings.getPhonepeSaltIndex() > 0 ? settings.getPhonepeSaltIndex() : 1);
            }
            return;
        }

        snapshot.setPedEnabled(pedEnabledCheck != null && pedEnabledCheck.isSelected());
        snapshot.setPedProvider(pedProviderCombo != null && pedProviderCombo.getValue() != null
                ? pedProviderCombo.getValue()
                : "Manual");
        if (cloudModeRadio != null && cloudModeRadio.isSelected()) {
            snapshot.setPedConnectionMode("CLOUD");
        } else if (localModeRadio != null && localModeRadio.isSelected()) {
            snapshot.setPedConnectionMode("LOCAL");
        }

        snapshot.setPhonepeTerminalId(getTextSafely(phonepeTerminalIdField));
        snapshot.setPedIpAddress(getTextSafely(pedIpField));
        snapshot.setPedConfig(getTextSafely(pedConfigField));
        snapshot.setPhonepeMerchantId(getTextSafely(phonepeMerchantIdField));
        snapshot.setPhonepeSaltKey(getTextSafely(phonepeSaltKeyField));
        if (phonepeSaltIndexSpinner != null && phonepeSaltIndexSpinner.getValue() != null) {
            snapshot.setPhonepeSaltIndex(phonepeSaltIndexSpinner.getValue());
        } else {
            snapshot.setPhonepeSaltIndex(1);
        }
    }
}
