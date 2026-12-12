package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.UiUtil;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.print.Printer;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;

public class PrinterSettingsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(PrinterSettingsController.class);
    private final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private final AtomicLong printerLoadRequestVersion = new AtomicLong();
    private final AtomicLong settingsLoadRequestVersion = new AtomicLong();

    @FXML
    private ComboBox<String> printerCombo;
    @FXML
    private ComboBox<String> paperSizeCombo;
    @FXML
    private ComboBox<String> orientationCombo;
    @FXML
    private TextField fontSizeField;
    @FXML
    private CheckBox printLogoCheck;
    @FXML
    private CheckBox printGstCheck;
    @FXML
    private CheckBox printLicenseCheck;
    @FXML
    private CheckBox printDoctorCheck;
    @FXML
    private TextArea headerTextArea;
    @FXML
    private TextArea footerTextArea;
    @FXML
    private CheckBox silentPrintCheck;
    @FXML
    private RadioButton thermalPrinterRadio;
    @FXML
    private RadioButton normalPrinterRadio;
    @FXML
    private ToggleGroup printerTypeGroup;
    @FXML
    private Button testPrintBtn;
    @FXML
    private Button saveBtn;
    @FXML
    private Button cancelBtn;

    private record PrinterSnapshot(List<String> printerNames, String defaultPrinterName) {}
    private CompanySettings currentSettings = new CompanySettings();
    private String preferredPrinterName;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupPaperSizes();
        if (headerTextArea != null) {
            headerTextArea.setEditable(false);
            headerTextArea.setFocusTraversable(false);
            headerTextArea.setTooltip(new Tooltip("Receipt header is derived from Company Profile."));
        }
        if (printDoctorCheck != null && !com.saitech.pos.util.FeatureFlags.isPharmacy()) {
            printDoctorCheck.setVisible(false);
            printDoctorCheck.setManaged(false);
        }
        if (printLicenseCheck != null && !com.saitech.pos.util.FeatureFlags.isPharmacy()) {
            printLicenseCheck.setVisible(false);
            printLicenseCheck.setManaged(false);
        }
        setFormBusy(true);
        loadSettings();
        loadPrinters();
    }

    private void loadPrinters() {
        loadPrinters(null);
    }

    private void loadPrinters(Button refreshButton) {
        logger.info("Refreshing printer list");
        long requestVersion = printerLoadRequestVersion.incrementAndGet();
        printerCombo.getItems().clear();
        printerCombo.setDisable(true);
        printerCombo.setPromptText("Loading printers...");

        String originalButtonText = refreshButton != null ? refreshButton.getText() : null;
        if (refreshButton != null) {
            refreshButton.setText("⏳");
            refreshButton.setDisable(true);
        }

        javafx.concurrent.Task<PrinterSnapshot> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected PrinterSnapshot call() {
                javafx.collections.ObservableSet<Printer> printers = Printer.getAllPrinters();
                List<String> printerNames = printers.stream()
                        .map(Printer::getName)
                        .sorted()
                        .toList();
                Printer defaultPrinter = Printer.getDefaultPrinter();
                return new PrinterSnapshot(
                        printerNames,
                        defaultPrinter != null ? defaultPrinter.getName() : null);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != printerLoadRequestVersion.get()) {
                    return;
                }

                PrinterSnapshot snapshot = getValue();
                printerCombo.getItems().setAll(snapshot.printerNames());
                if (snapshot.printerNames().isEmpty()) {
                    logger.warn("No system printers detected");
                    printerCombo.setPromptText("No printers found. Check Mac System Settings.");
                } else {
                    snapshot.printerNames().forEach(name -> logger.debug("Found printer: {}", name));
                    printerCombo.setPromptText("Select printer");
                }

                String printerToSelect = choosePrinterSelection(
                        snapshot.printerNames(),
                        printerCombo.getValue(),
                        preferredPrinterName,
                        snapshot.defaultPrinterName());
                if (printerToSelect != null) {
                    printerCombo.setValue(printerToSelect);
                }

                printerCombo.setDisable(isFormBusy());
                restoreRefreshButton(refreshButton, originalButtonText);
            }

            @Override
            protected void failed() {
                if (requestVersion != printerLoadRequestVersion.get()) {
                    return;
                }

                logger.error("Failed to refresh printer list", getException());
                printerCombo.setPromptText("Failed to load printers");
                printerCombo.setDisable(isFormBusy());
                restoreRefreshButton(refreshButton, originalButtonText);
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleRefreshPrinters(javafx.event.ActionEvent event) {
        loadPrinters((Button) event.getSource());
    }

    private void setupPaperSizes() {
        paperSizeCombo.setItems(FXCollections.observableArrayList(
                "Thermal 58mm", "Thermal 80mm", "A5", "A4", "Letter", "Receipt 3\""
        ));
        paperSizeCombo.setValue("Thermal 80mm");
        orientationCombo.setItems(FXCollections.observableArrayList(
                "Automatic (match document)", "Horizontal (Landscape)", "Vertical (Portrait)"
        ));
        orientationCombo.setValue("Automatic (match document)");
    }

    private void loadSettings() {
        long requestVersion = settingsLoadRequestVersion.incrementAndGet();
        javafx.concurrent.Task<CompanySettings> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected CompanySettings call() {
                CompanySettings cs = settingsDAO.getSettings();
                if (cs == null) {
                    logger.warn("Company settings unavailable while loading printer settings. Using defaults.");
                    return new CompanySettings();
                }
                return cs;
            }

            @Override
            protected void succeeded() {
                if (requestVersion != settingsLoadRequestVersion.get()) {
                    return;
                }
                currentSettings = getValue();
                preferredPrinterName = normalizePrinterName(currentSettings.getDefaultPrinterName());
                populateSettings(currentSettings);
                setFormBusy(false);
            }

            @Override
            protected void failed() {
                if (requestVersion != settingsLoadRequestVersion.get()) {
                    return;
                }
                logger.error("Failed to load printer settings", getException());
                currentSettings = new CompanySettings();
                preferredPrinterName = normalizePrinterName(currentSettings.getDefaultPrinterName());
                populateSettings(currentSettings);
                setFormBusy(false);
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleTestPrint() {
        try {
            CompanySettings snapshot = buildSettingsSnapshot();
            String selectedPrinter = snapshot.getDefaultPrinterName();
            if (selectedPrinter == null) {
                showAlert("No Printer", "Please select a printer first.");
                return;
            }

            // Create test print content
            StringBuilder testContent = new StringBuilder();
            testContent.append("=== TEST PRINT ===\n\n");
            testContent.append("Printer: ").append(selectedPrinter).append("\n");
            testContent.append("Paper Size: ").append(paperSizeCombo.getValue()).append("\n");
            testContent.append("Font Size: ").append(fontSizeField.getText()).append("\n\n");
            testContent.append("If you can read this,\n");
            testContent.append("your printer is working!\n\n");
            testContent.append("=== END TEST ===");

            setFormBusy(true);
            testPrintBtn.setText("Printing...");
            PrinterUtil.printTestPage(testContent.toString(), snapshot, success -> {
                setFormBusy(false);
                testPrintBtn.setText("Test Print");
                if (success) {
                    showAlert("Test Print", "Test page sent to printer.");
                } else {
                    showAlert("Print Failed", "Test page could not be printed. Check printer selection, system printers, or print dialog cancellation.");
                }
            });

        } catch (Exception e) {
            logger.error("Test print failed", e);
            showAlert("Error", "Test print failed: " + e.getMessage());
        }
    }

    @FXML
    private void handleSave() {
        try {
            CompanySettings snapshot = buildSettingsSnapshot();
            setFormBusy(true);

            javafx.concurrent.Task<Boolean> saveTask = new javafx.concurrent.Task<>() {
                @Override
                protected Boolean call() {
                    return settingsDAO.saveSettings(snapshot);
                }

                @Override
                protected void succeeded() {
                    setFormBusy(false);
                    if (Boolean.TRUE.equals(getValue())) {
                        currentSettings = snapshot;
                        preferredPrinterName = normalizePrinterName(snapshot.getDefaultPrinterName());
                        CompanySettingsDAO.invalidateCache();
                        showAlert("Success", "Printer settings saved successfully.");
                    } else {
                        showAlert("Error", "Failed to save settings to database.");
                    }
                }

                @Override
                protected void failed() {
                    logger.error("Failed to save printer settings", getException());
                    setFormBusy(false);
                    showAlert("Error", "Save failed: " + getException().getMessage());
                }
            };
            AppExecutor.runTask(saveTask);
        } catch (NumberFormatException e) {
            showAlert("Error", "Invalid font size.");
        }
    }

    @FXML
    private void handleClose() {
        ((Stage) printerCombo.getScene().getWindow()).close();
    }

    private void populateSettings(CompanySettings cs) {
        String savedPrinter = normalizePrinterName(cs.getDefaultPrinterName());
        if (savedPrinter != null) {
            printerCombo.setValue(savedPrinter);
        }

        if (cs.getPaperSize() != null) {
            paperSizeCombo.setValue(cs.getPaperSize());
        }

        fontSizeField.setText(String.valueOf(cs.getPrintFontSize() > 0 ? cs.getPrintFontSize() : 11));
        printLogoCheck.setSelected(cs.isPrintLogo());
        printGstCheck.setSelected(cs.isPrintGst());
        printLicenseCheck.setSelected(cs.isPrintLicense());
        printDoctorCheck.setSelected(cs.isPrintDoctor());
        silentPrintCheck.setSelected(cs.isSilentPrint());

        if ("A4".equals(cs.getPaperSize()) || "A5".equals(cs.getPaperSize()) || "Letter".equals(cs.getPaperSize())) {
            normalPrinterRadio.setSelected(true);
        } else {
            thermalPrinterRadio.setSelected(true);
        }
        orientationCombo.setValue(orientationLabel(cs.getPrintOrientation()));

        String pharmacyName = cs.getPharmacyName() != null ? cs.getPharmacyName() : "";
        String fullAddress = cs.getFullAddress() != null ? cs.getFullAddress() : "";
        StringBuilder header = new StringBuilder(pharmacyName);
        if (!fullAddress.isBlank()) {
            if (header.length() > 0) {
                header.append('\n');
            }
            header.append(fullAddress);
        }
        headerTextArea.setText(header.toString());
        footerTextArea.setText(cs.getReceiptFooter() != null
                ? cs.getReceiptFooter()
                : (com.saitech.pos.util.FeatureFlags.isPharmacy()
                        ? "Thank you! Visit Again\n** Schedule H drugs require prescription **"
                        : "Thank you for shopping with us! Visit Again"));
    }

    private CompanySettings buildSettingsSnapshot() {
        CompanySettings snapshot = currentSettings != null ? currentSettings.copy() : new CompanySettings();
        snapshot.setDefaultPrinterName(normalizePrinterName(printerCombo.getValue()));
        snapshot.setPaperSize(paperSizeCombo.getValue());
        snapshot.setPrintOrientation(orientationValue(orientationCombo.getValue()));
        snapshot.setPrintFontSize(Integer.parseInt(fontSizeField.getText().trim()));
        snapshot.setPrintLogo(printLogoCheck.isSelected());
        snapshot.setPrintGst(printGstCheck.isSelected());
        snapshot.setPrintLicense(printLicenseCheck.isSelected());
        snapshot.setPrintDoctor(printDoctorCheck.isSelected());
        snapshot.setSilentPrint(silentPrintCheck.isSelected());
        snapshot.setReceiptFooter(footerTextArea.getText() != null ? footerTextArea.getText().trim() : "");
        return snapshot;
    }

    private String orientationValue(String label) {
        if ("Horizontal (Landscape)".equals(label)) return "LANDSCAPE";
        if ("Vertical (Portrait)".equals(label)) return "PORTRAIT";
        return "AUTO";
    }

    private String orientationLabel(String value) {
        if ("LANDSCAPE".equalsIgnoreCase(value)) return "Horizontal (Landscape)";
        if ("PORTRAIT".equalsIgnoreCase(value)) return "Vertical (Portrait)";
        return "Automatic (match document)";
    }

    private String choosePrinterSelection(List<String> printerNames, String... candidates) {
        for (String candidate : candidates) {
            String normalized = normalizePrinterName(candidate);
            if (normalized != null && printerNames.contains(normalized)) {
                return normalized;
            }
        }
        return null;
    }

    private String normalizePrinterName(String printerName) {
        return printerName != null && !printerName.isBlank() ? printerName.trim() : null;
    }

    private void setFormBusy(boolean busy) {
        if (paperSizeCombo != null) paperSizeCombo.setDisable(busy);
        if (orientationCombo != null) orientationCombo.setDisable(busy);
        if (fontSizeField != null) fontSizeField.setDisable(busy);
        if (printLogoCheck != null) printLogoCheck.setDisable(busy);
        if (printGstCheck != null) printGstCheck.setDisable(busy);
        if (printLicenseCheck != null) printLicenseCheck.setDisable(busy);
        if (printDoctorCheck != null) printDoctorCheck.setDisable(busy);
        if (headerTextArea != null) headerTextArea.setDisable(busy);
        if (footerTextArea != null) footerTextArea.setDisable(busy);
        if (silentPrintCheck != null) silentPrintCheck.setDisable(busy);
        if (thermalPrinterRadio != null) thermalPrinterRadio.setDisable(busy);
        if (normalPrinterRadio != null) normalPrinterRadio.setDisable(busy);
        if (testPrintBtn != null) testPrintBtn.setDisable(busy);
        if (saveBtn != null) saveBtn.setDisable(busy);
        if (cancelBtn != null) cancelBtn.setDisable(busy);
        if (printerCombo != null) {
            printerCombo.setDisable(busy || printerCombo.getItems().isEmpty());
        }
    }

    private boolean isFormBusy() {
        return saveBtn != null && saveBtn.isDisable();
    }

    private void restoreRefreshButton(Button refreshButton, String originalButtonText) {
        if (refreshButton == null) {
            return;
        }
        refreshButton.setText(originalButtonText);
        refreshButton.setDisable(false);
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        UiUtil.styleAlert(getClass(), alert);
        alert.showAndWait();
    }
}
