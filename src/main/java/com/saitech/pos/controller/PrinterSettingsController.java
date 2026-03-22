package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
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
import java.util.ResourceBundle;

public class PrinterSettingsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(PrinterSettingsController.class);

    @FXML
    private ComboBox<String> printerCombo;
    @FXML
    private ComboBox<String> paperSizeCombo;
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

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        loadPrinters();
        setupPaperSizes();
        loadSettings();
    }

    private void loadPrinters() {
        logger.info("Refreshing printer list");
        printerCombo.getItems().clear();
        javafx.collections.ObservableSet<Printer> printers = Printer.getAllPrinters();
        
        if (printers.isEmpty()) {
            logger.warn("No system printers detected");
            printerCombo.setPromptText("No printers found. Check Mac System Settings.");
        } else {
            printers.forEach(printer -> {
                logger.debug("Found printer: {}", printer.getName());
                printerCombo.getItems().add(printer.getName());
            });
        }

        Printer defaultPrinter = Printer.getDefaultPrinter();
        if (defaultPrinter != null) {
            printerCombo.setValue(defaultPrinter.getName());
        }
    }

    @FXML
    private void handleRefreshPrinters(javafx.event.ActionEvent event) {
        Button btn = (Button) event.getSource();
        String oldText = btn.getText();
        btn.setText("⏳");
        btn.setDisable(true);
        
        loadPrinters();
        
        // Brief delay for visual feedback
        javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(javafx.util.Duration.millis(500));
        pause.setOnFinished(e -> {
            btn.setText(oldText);
            btn.setDisable(false);
        });
        pause.play();
    }

    private void setupPaperSizes() {
        paperSizeCombo.setItems(FXCollections.observableArrayList(
                "Thermal 58mm", "Thermal 80mm", "A4", "Letter", "Receipt 3\""
        ));
        paperSizeCombo.setValue("Thermal 80mm");
    }

    private void loadSettings() {
        CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
        CompanySettings cs = settingsDAO.getSettings();
        if (cs == null) {
            logger.warn("Company settings unavailable while loading printer settings. Using defaults.");
            cs = new CompanySettings();
        }

        // Printer selection
        if (cs.getDefaultPrinterName() != null) {
            printerCombo.setValue(cs.getDefaultPrinterName());
        }

        // Paper size
        if (cs.getPaperSize() != null) {
            paperSizeCombo.setValue(cs.getPaperSize());
        }

        // Print Options
        fontSizeField.setText(String.valueOf(cs.getPrintFontSize() > 0 ? cs.getPrintFontSize() : 11));
        printLogoCheck.setSelected(cs.isPrintLogo());
        printGstCheck.setSelected(cs.isPrintGst());
        printLicenseCheck.setSelected(cs.isPrintLicense());
        printDoctorCheck.setSelected(cs.isPrintDoctor());
        silentPrintCheck.setSelected(cs.isSilentPrint());

        // Printer Type
        if ("A4".equals(cs.getPaperSize()) || "Letter".equals(cs.getPaperSize())) {
            normalPrinterRadio.setSelected(true);
        } else {
            thermalPrinterRadio.setSelected(true);
        }

        // Branding
        headerTextArea.setText(cs.getPharmacyName() + "\n" + cs.getFullAddress());
        footerTextArea.setText(cs.getReceiptFooter() != null ? 
            cs.getReceiptFooter() : 
            "Thank you! Visit Again\n** Schedule H drugs require prescription **");
    }

    @FXML
    private void handleTestPrint() {
        try {
            String selectedPrinter = printerCombo.getValue();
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

            // Send to printer
            boolean success = PrinterUtil.printTestPage(testContent.toString());
            if (success) {
                showAlert("Test Print", "Test page sent to printer.");
            } else {
                showAlert("Print Failed", "Test page could not be printed. Check printer selection, system printers, or print dialog cancellation.");
            }

        } catch (Exception e) {
            logger.error("Test print failed", e);
            showAlert("Error", "Test print failed: " + e.getMessage());
        }
    }

    @FXML
    private void handleSave() {
        try {
            CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
            CompanySettings cs = settingsDAO.getSettings();
            if (cs == null) {
                cs = new CompanySettings();
            }

            cs.setDefaultPrinterName(printerCombo.getValue());
            cs.setPaperSize(paperSizeCombo.getValue());
            cs.setPrintFontSize(Integer.parseInt(fontSizeField.getText()));
            cs.setPrintLogo(printLogoCheck.isSelected());
            cs.setPrintGst(printGstCheck.isSelected());
            cs.setPrintLicense(printLicenseCheck.isSelected());
            cs.setPrintDoctor(printDoctorCheck.isSelected());
            cs.setSilentPrint(silentPrintCheck.isSelected());
            cs.setReceiptFooter(footerTextArea.getText());

            if (settingsDAO.saveSettings(cs)) {
                CompanySettingsDAO.invalidateCache();
                showAlert("Success", "Printer settings saved successfully.");
            } else {
                showAlert("Error", "Failed to save settings to database.");
            }
        } catch (NumberFormatException e) {
            showAlert("Error", "Invalid font size.");
        } catch (Exception e) {
            showAlert("Error", "Save failed: " + e.getMessage());
        }
    }

    @FXML
    private void handleClose() {
        ((Stage) printerCombo.getScene().getWindow()).close();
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
