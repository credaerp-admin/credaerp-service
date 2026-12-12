package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.AdvanceOrderSettingsDAO;
import com.saitech.pos.dao.CreditSettingsDAO;
import com.saitech.pos.dao.OwnerReportSettingsDAO;
import com.saitech.pos.dao.OwnerReportDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.OwnerReportConfiguration;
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
import javafx.scene.layout.VBox;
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
    private javafx.scene.control.Label drugLicenseLabel;
    @FXML
    private TextField drugLicenseNoField;
    @FXML
    private javafx.scene.control.Label fssaiLabel;
    @FXML
    private TextField fssaiNoField;
    @FXML
    private TextField cinNoField;
    @FXML
    private TextField panNoField;
    @FXML
    private javafx.scene.control.Label udyamNoLabel;
    @FXML
    private TextField udyamNoField;
    @FXML
    private javafx.scene.control.Label tradeLicenseLabel;
    @FXML
    private TextField tradeLicenseNoField;
    @FXML
    private TextArea footerMessageField;
    @FXML
    private CheckBox whatsappEnabledCheck;
    @FXML
    private CheckBox dayClosureEnforcedCheck;
    @FXML
    private CheckBox showGstOnBillCheck;

    // Apparel Dynamic GST Slab
    @FXML
    private VBox apparelSlabBox;
    @FXML
    private CheckBox apparelGstSlabEnabledCheck;
    @FXML
    private TextField apparelSlabThresholdField;
    @FXML
    private TextField apparelLowerTaxPercentField;
    @FXML
    private TextField apparelHigherTaxPercentField;
    @FXML
    private CheckBox showLicenseOnBillCheck;
    @FXML
    private ComboBox<String> gstFilingSchemeCombo;
    @FXML
    private TextField annualTurnoverField;
    @FXML
    private TextField creditOverdueDaysField;
    @FXML
    private TextField advanceOrderAutoCancelDaysField;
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
    @FXML private TitledPane ownerReportSettingsPane;
    @FXML private CheckBox ownerReportEnabledCheck;
    @FXML private TextField ownerReportSmtpHostField;
    @FXML private TextField ownerReportSmtpPortField;
    @FXML private TextField ownerReportSmtpUsernameField;
    @FXML private PasswordField ownerReportSmtpPasswordField;
    @FXML private TextField ownerReportSmtpFromField;
    @FXML private TextField ownerReportRecipientField;
    @FXML private Spinner<Integer> ownerReportHourSpinner;
    @FXML private Spinner<Integer> ownerReportMinuteSpinner;
    @FXML private ComboBox<String> ownerReportProviderCombo;
    @FXML private Button ownerReportTestButton;
    @FXML private javafx.scene.control.Label ownerReportStatusLabel;

    private CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private AdvanceOrderSettingsDAO advanceOrderSettingsDAO = new AdvanceOrderSettingsDAO();
    private CreditSettingsDAO creditSettingsDAO = new CreditSettingsDAO();
    private OwnerReportSettingsDAO ownerReportSettingsDAO = new OwnerReportSettingsDAO();
    private OwnerReportDAO ownerReportDAO = new OwnerReportDAO();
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
        if (ownerReportHourSpinner != null) ownerReportHourSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(0,23,6));
        if (ownerReportMinuteSpinner != null) ownerReportMinuteSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(0,59,15));

        // Gate Apparel Dynamic GST Slab box strictly to Clothing & Fashion (not Jewellery/Electronics)
        if (apparelSlabBox != null) {
            boolean showApparel = FeatureFlags.getVertical() == com.saitech.pos.model.BusinessVertical.CLOTHING;
            apparelSlabBox.setVisible(showApparel);
            apparelSlabBox.setManaged(showApparel);
        }
        boolean isPharma = FeatureFlags.isPharmacy();
        for (javafx.scene.Node n : new javafx.scene.Node[]{
                drugLicenseLabel, drugLicenseNoField, fssaiLabel, fssaiNoField, showLicenseOnBillCheck}) {
            if (n != null) {
                n.setVisible(isPharma);
                n.setManaged(isPharma);
            }
        }
        for (javafx.scene.Node n : new javafx.scene.Node[]{
                udyamNoLabel, udyamNoField, tradeLicenseLabel, tradeLicenseNoField}) {
            if (n != null) {
                n.setVisible(!isPharma);
                n.setManaged(!isPharma);
            }
        }
        if (ownerReportProviderCombo != null) {
            ownerReportProviderCombo.getItems().add("Gmail");
            ownerReportProviderCombo.setValue("Gmail");
            ownerReportProviderCombo.setOnAction(e -> applyOwnerReportProviderPreset());
            applyOwnerReportProviderPreset();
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
                populateOwnerReportSettings(ownerReportSettingsDAO.get());
                refreshOwnerReportStatus();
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
        setTextSafely(udyamNoField, settings.getUdyamNo());
        setTextSafely(tradeLicenseNoField, settings.getTradeLicenseNo());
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
        if (dayClosureEnforcedCheck != null) {
            dayClosureEnforcedCheck.setSelected(settings.isDayClosureEnforced());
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
        if (advanceOrderAutoCancelDaysField != null) {
            advanceOrderAutoCancelDaysField.setText(String.valueOf(advanceOrderSettingsDAO.getAutoCancelUnpaidDays()));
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

        if (apparelGstSlabEnabledCheck != null) {
            apparelGstSlabEnabledCheck.setSelected(settings.isApparelGstSlabEnabled());
        }
        setTextSafely(apparelSlabThresholdField, settings.getApparelSlabThreshold() != null
                ? settings.getApparelSlabThreshold().toPlainString() : "2500.00");
        setTextSafely(apparelLowerTaxPercentField, settings.getApparelLowerTaxPercent() != null
                ? settings.getApparelLowerTaxPercent().toPlainString() : "5.00");
        setTextSafely(apparelHigherTaxPercentField, settings.getApparelHigherTaxPercent() != null
                ? settings.getApparelHigherTaxPercent().toPlainString() : "18.00");
    }

    private void populateOwnerReportSettings(OwnerReportConfiguration c) {
        if (ownerReportEnabledCheck != null) ownerReportEnabledCheck.setSelected(c.isEnabled());
        String smtpHost = c.getSmtpHost();
        if (smtpHost == null || smtpHost.isBlank()) smtpHost = "smtp.gmail.com";
        setTextSafely(ownerReportSmtpHostField, smtpHost);
        setTextSafely(ownerReportSmtpPortField,String.valueOf(c.getSmtpPort() > 0 ? c.getSmtpPort() : 587));
        setTextSafely(ownerReportSmtpUsernameField,c.getSmtpUsername()); setTextSafely(ownerReportSmtpFromField,c.getSmtpFrom());
        setTextSafely(ownerReportRecipientField,c.getRecipient());
        if (ownerReportSmtpPasswordField != null) ownerReportSmtpPasswordField.setPromptText(c.isPasswordConfigured()?"Password is configured — leave blank to keep it":"SMTP password");
        if(ownerReportHourSpinner!=null)ownerReportHourSpinner.getValueFactory().setValue(c.getReportHour());
        if(ownerReportMinuteSpinner!=null)ownerReportMinuteSpinner.getValueFactory().setValue(c.getReportMinute());
        if (ownerReportProviderCombo != null) ownerReportProviderCombo.setValue("Gmail");
    }

    private void applyOwnerReportProviderPreset() {
        if (ownerReportSmtpHostField != null) ownerReportSmtpHostField.setText("smtp.gmail.com");
        if (ownerReportSmtpPortField != null) ownerReportSmtpPortField.setText("587");
    }

    @FXML
    private void handleOwnerReportSetupGuide() {
        Alert guide = new Alert(Alert.AlertType.INFORMATION);
        guide.setTitle("Gmail Daily Report Setup");
        guide.setHeaderText("How to set up the automatic owner report");
        guide.setContentText(
                "1. Create or choose the Gmail account that will send the report.\n\n" +
                "2. Turn on 2-Step Verification for that Google account.\n\n" +
                "3. Open Google Account → Security → App passwords.\n" +
                "   If App passwords is not available, Google does not allow this account to use SMTP passwords.\n\n" +
                "4. Create an App Password named CredaERP and copy the 16-character password.\n" +
                "   Use that App Password here—not the normal Gmail password.\n\n" +
                "Sample values:\n" +
                "SMTP Host: smtp.gmail.com\n" +
                "SMTP Port: 587\n" +
                "SMTP Username: yourshop@gmail.com\n" +
                "SMTP Password: the Google App Password\n" +
                "From Address: yourshop@gmail.com\n" +
                "Owner Recipient: owner@gmail.com\n" +
                "Send Time: 06:15\n\n" +
                "5. Click Send Test Email. Only enable automatic delivery after the test succeeds.\n\n" +
                "Note: Never share your App Password. If you change the Gmail password, create a new App Password.");
        guide.getDialogPane().setMinWidth(560);
        guide.showAndWait();
    }

    private void refreshOwnerReportStatus() {
        AppExecutor.executeDbTask(() -> {
            try { var status=ownerReportDAO.latestStatus(); javafx.application.Platform.runLater(() -> { if(ownerReportStatusLabel!=null)ownerReportStatusLabel.setText(status.displayText()); }); }
            catch(Exception e){ javafx.application.Platform.runLater(() -> { if(ownerReportStatusLabel!=null)ownerReportStatusLabel.setText("Delivery status unavailable"); }); }
        });
    }

    @FXML
    private void handleTestOwnerReportEmail() {
        if (getTextSafely(ownerReportRecipientField).isBlank()) { showAlert("Test Email", "Enter an owner recipient email address first."); return; }
        OwnerReportConfiguration config=buildOwnerReportConfiguration();
        if (config.getSmtpHost().isBlank() || config.getSmtpUsername().isBlank() || config.getSmtpFrom().isBlank()) { showAlert("Test Email", "Complete the SMTP host, username, and From Address first."); return; }
        ownerReportTestButton.setDisable(true);
        AppExecutor.executeDbTask(() -> {
            try {
                ownerReportSettingsDAO.save(config);
                com.saitech.pos.service.OwnerReportScheduler.restart();
                new com.saitech.pos.service.SmtpEmailTransport().send("owner-report-test-"+System.currentTimeMillis(), config.getRecipient().split(",")[0].trim(), "CredaERP test email", "This is a test email from CredaERP. Automatic owner reports are configured.", java.util.List.of());
                try { new com.saitech.pos.dao.OwnerReportDAO().retryAllFailed(); } catch(Throwable ignored) {}
                javafx.application.Platform.runLater(() -> { ownerReportTestButton.setDisable(false); showAlert("Test Email", "Test email sent successfully."); refreshOwnerReportStatus(); });
            } catch(Exception e) { javafx.application.Platform.runLater(() -> { ownerReportTestButton.setDisable(false); showAlert("Test Email Failed", e.getMessage()); }); }
        });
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
        if (udyamNoField != null) udyamNoField.setDisable(busy);
        if (tradeLicenseNoField != null) tradeLicenseNoField.setDisable(busy);
        if (footerMessageField != null) footerMessageField.setDisable(busy);
        if (showGstOnBillCheck != null) showGstOnBillCheck.setDisable(busy);
        if (showLicenseOnBillCheck != null) showLicenseOnBillCheck.setDisable(busy);
        if (whatsappEnabledCheck != null) whatsappEnabledCheck.setDisable(busy);
        if (dayClosureEnforcedCheck != null) dayClosureEnforcedCheck.setDisable(busy);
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
        if (ownerReportEnabledCheck != null) ownerReportEnabledCheck.setDisable(busy);
        if (ownerReportSmtpHostField != null) ownerReportSmtpHostField.setDisable(busy);
        if (ownerReportSmtpPortField != null) ownerReportSmtpPortField.setDisable(busy);
        if (ownerReportSmtpUsernameField != null) ownerReportSmtpUsernameField.setDisable(busy);
        if (ownerReportSmtpPasswordField != null) ownerReportSmtpPasswordField.setDisable(busy);
        if (ownerReportSmtpFromField != null) ownerReportSmtpFromField.setDisable(busy);
        if (ownerReportRecipientField != null) ownerReportRecipientField.setDisable(busy);
        if (ownerReportHourSpinner != null) ownerReportHourSpinner.setDisable(busy);
        if (ownerReportMinuteSpinner != null) ownerReportMinuteSpinner.setDisable(busy);
        if (ownerReportProviderCombo != null) ownerReportProviderCombo.setDisable(busy);
        if (ownerReportTestButton != null) ownerReportTestButton.setDisable(busy);
        if (creditOverdueDaysField != null) creditOverdueDaysField.setDisable(busy);
        // Apparel GST slab fields (must also be disabled during admin lockout)
        if (apparelGstSlabEnabledCheck != null) apparelGstSlabEnabledCheck.setDisable(busy);
        if (apparelSlabThresholdField != null) apparelSlabThresholdField.setDisable(busy);
        if (apparelLowerTaxPercentField != null) apparelLowerTaxPercentField.setDisable(busy);
        if (apparelHigherTaxPercentField != null) apparelHigherTaxPercentField.setDisable(busy);
        if (gstFilingSchemeCombo != null) gstFilingSchemeCombo.setDisable(busy);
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
            showAlert("Validation Error",
                    FeatureFlags.isPharmacy() ? "Pharmacy name is required." : "Business name is required.");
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
        if (advanceOrderAutoCancelDaysField != null) {
            try {
                int days = Integer.parseInt(getTextSafely(advanceOrderAutoCancelDaysField));
                if (days < 1 || days > 3650) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                showAlert("Validation Error", "Advance order auto-cancel days must be a whole number between 1 and 3650.");
                return;
            }
        }

        CompanySettings snapshot = buildSettingsSnapshot();
        final int overdueDays = creditOverdueDaysField != null
                ? Integer.parseInt(getTextSafely(creditOverdueDaysField)) : CreditSettingsDAO.DEFAULT_OVERDUE_DAYS;
        final int advanceOrderAutoCancelDays = advanceOrderAutoCancelDaysField != null
                ? Integer.parseInt(getTextSafely(advanceOrderAutoCancelDaysField))
                : AdvanceOrderSettingsDAO.DEFAULT_AUTO_CANCEL_UNPAID_DAYS;
        setFormBusy(true);
        OwnerReportConfiguration ownerReport = buildOwnerReportConfiguration();

        javafx.concurrent.Task<Boolean> saveTask = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() {
                boolean settingsSaved = settingsDAO.saveSettings(snapshot);
                if (!settingsSaved) return false;
                if (!creditSettingsDAO.saveOverdueDays(overdueDays)) return false;
                if (!advanceOrderSettingsDAO.saveAutoCancelUnpaidDays(advanceOrderAutoCancelDays)) return false;
                return ownerReportSettingsDAO.save(ownerReport);
            }

            @Override
            protected void succeeded() {
                setFormBusy(false);
                if (Boolean.TRUE.equals(getValue())) {
                    settings = snapshot;
                    CompanySettingsDAO.invalidateCache();
                    com.saitech.pos.service.OwnerReportScheduler.restart();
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

    private OwnerReportConfiguration buildOwnerReportConfiguration() {
        OwnerReportConfiguration c=ownerReportSettingsDAO.get();
        c.setEnabled(ownerReportEnabledCheck!=null&&ownerReportEnabledCheck.isSelected());
        c.setSmtpHost(getTextSafely(ownerReportSmtpHostField)); c.setSmtpUsername(getTextSafely(ownerReportSmtpUsernameField));
        c.setSmtpFrom(getTextSafely(ownerReportSmtpFromField)); c.setRecipient(getTextSafely(ownerReportRecipientField));
        String password=ownerReportSmtpPasswordField!=null?ownerReportSmtpPasswordField.getText():""; if(password!=null&&!password.isBlank())c.setSmtpPassword(password);
        try{c.setSmtpPort(Integer.parseInt(getTextSafely(ownerReportSmtpPortField)));}catch(Exception ignored){}
        if(ownerReportHourSpinner!=null)c.setReportHour(ownerReportHourSpinner.getValue()); if(ownerReportMinuteSpinner!=null)c.setReportMinute(ownerReportMinuteSpinner.getValue());
        return c;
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
        snapshot.setUdyamNo(getTextSafely(udyamNoField));
        snapshot.setTradeLicenseNo(getTextSafely(tradeLicenseNoField));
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
        snapshot.setDayClosureEnforced(dayClosureEnforcedCheck != null && dayClosureEnforcedCheck.isSelected());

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

        snapshot.setApparelGstSlabEnabled(apparelGstSlabEnabledCheck != null && apparelGstSlabEnabledCheck.isSelected());
        if (apparelSlabThresholdField != null) {
            String val = getTextSafely(apparelSlabThresholdField).replaceAll("[^0-9.]", "");
            try {
                snapshot.setApparelSlabThreshold(val.isEmpty() ? new java.math.BigDecimal("2500.00") : new java.math.BigDecimal(val));
            } catch (Exception e) {
                snapshot.setApparelSlabThreshold(new java.math.BigDecimal("2500.00"));
            }
        }
        if (apparelLowerTaxPercentField != null) {
            String val = getTextSafely(apparelLowerTaxPercentField).replaceAll("[^0-9.]", "");
            try {
                snapshot.setApparelLowerTaxPercent(val.isEmpty() ? new java.math.BigDecimal("5.00") : new java.math.BigDecimal(val));
            } catch (Exception e) {
                snapshot.setApparelLowerTaxPercent(new java.math.BigDecimal("5.00"));
            }
        }
        if (apparelHigherTaxPercentField != null) {
            String val = getTextSafely(apparelHigherTaxPercentField).replaceAll("[^0-9.]", "");
            try {
                snapshot.setApparelHigherTaxPercent(val.isEmpty() ? new java.math.BigDecimal("18.00") : new java.math.BigDecimal(val));
            } catch (Exception e) {
                snapshot.setApparelHigherTaxPercent(new java.math.BigDecimal("18.00"));
            }
        }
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
