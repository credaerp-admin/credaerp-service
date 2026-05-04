package com.saitech.pos.controller;

import com.saitech.pos.dao.HsnMappingDAO;
import com.saitech.pos.dao.HsnMasterDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.CSVImporter;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.HashMap;
import java.util.Map;

public class BulkImportController {

    @FXML
    private Label fileNameLabel;
    @FXML
    private Label hsnFileNameLabel;
    @FXML
    private Label coverageLabel;
    @FXML
    private VBox mappingContainer;
    @FXML
    private ComboBox<String> brandColCombo;
    @FXML
    private ComboBox<String> genericColCombo;
    @FXML
    private ComboBox<String> hsnColCombo;
    @FXML
    private ComboBox<String> categoryColCombo;
    @FXML
    private ComboBox<String> manufacturerColCombo;
    @FXML
    private ComboBox<String> mrpColCombo;
    @FXML
    private ComboBox<String> packSizeColCombo;
    @FXML
    private ComboBox<String> unitNameColCombo;
    @FXML
    private ComboBox<String> netContentColCombo;
    @FXML
    private VBox progressContainer;
    @FXML
    private ProgressBar progressBar;
    @FXML
    private Label statusLabel;
    @FXML
    private Button importButton;
    @FXML
    private Button importHsnButton;
    @FXML
    private Button autoMapHsnButton;
    @FXML
    private Button exportUnresolvedButton;

    private File selectedFile;
    private File selectedHsnFile;
    private String[] csvHeaders;
    private CSVImporter importer = new CSVImporter();
    private final HsnMasterDAO hsnMasterDAO = new HsnMasterDAO();
    private final HsnMappingDAO hsnMappingDAO = new HsnMappingDAO();

    @FXML
    private void initialize() {
        refreshCoverageAsync();
    }

    @FXML
    private void handleSelectFile() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Open Medicine CSV File");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        selectedFile = fileChooser.showOpenDialog(fileNameLabel.getScene().getWindow());

        if (selectedFile != null) {
            fileNameLabel.setText(selectedFile.getName());
            loadHeaders();
            mappingContainer.setVisible(true);
            importButton.setDisable(false);
        }
    }

    private void loadHeaders() {
        try (BufferedReader reader = new BufferedReader(new FileReader(selectedFile))) {
            String headerLine = reader.readLine();
            if (headerLine != null) {
                // Better CSV split handling for headers
                csvHeaders = headerLine.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)");
                var options = FXCollections.observableArrayList(csvHeaders);
                
                brandColCombo.setItems(options);
                genericColCombo.setItems(options);
                hsnColCombo.setItems(options);
                categoryColCombo.setItems(options);
                manufacturerColCombo.setItems(options);
                mrpColCombo.setItems(options);
                packSizeColCombo.setItems(options);
                unitNameColCombo.setItems(options);
                netContentColCombo.setItems(options);
                autoMapCommonColumns();
            }
        } catch (Exception e) {
            showAlert("Error", "Could not read CSV headers: " + e.getMessage());
        }
    }

    @FXML
    private void handleSelectHsnFile() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Open GST HSN Directory CSV");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        selectedHsnFile = fileChooser.showOpenDialog(fileNameLabel.getScene().getWindow());
        if (selectedHsnFile != null) {
            hsnFileNameLabel.setText(selectedHsnFile.getName());
            importHsnButton.setDisable(false);
        }
    }

    @FXML
    private void handleImport() {
        if (selectedFile == null) return;
        if (brandColCombo.getValue() == null) {
            showAlert("Validation Error", "Brand Name column mapping is required.");
            return;
        }

        Map<String, String> colMap = new HashMap<>();
        colMap.put("brand_name", String.valueOf(getIndex(brandColCombo.getValue())));
        if (genericColCombo.getValue() != null) colMap.put("generic_name", String.valueOf(getIndex(genericColCombo.getValue())));
        if (hsnColCombo.getValue() != null) colMap.put("hsn_code", String.valueOf(getIndex(hsnColCombo.getValue())));
        if (categoryColCombo.getValue() != null) colMap.put("category_name", String.valueOf(getIndex(categoryColCombo.getValue())));
        if (manufacturerColCombo.getValue() != null) colMap.put("manufacturer_name", String.valueOf(getIndex(manufacturerColCombo.getValue())));
        if (mrpColCombo.getValue() != null) colMap.put("mrp", String.valueOf(getIndex(mrpColCombo.getValue())));
        if (packSizeColCombo.getValue() != null) colMap.put("pack_size_label", String.valueOf(getIndex(packSizeColCombo.getValue())));
        if (unitNameColCombo.getValue() != null) colMap.put("unit_name", String.valueOf(getIndex(unitNameColCombo.getValue())));
        if (netContentColCombo.getValue() != null) colMap.put("net_content", String.valueOf(getIndex(netContentColCombo.getValue())));

        progressContainer.setVisible(true);
        setBusyState(true, "Importing medicine reference data...");
        
        Task<Boolean> importTask = new Task<>() {
            @Override
            protected Boolean call() throws Exception {
                return importer.importMedicines(selectedFile.getAbsolutePath(), colMap, count -> {
                    Platform.runLater(() -> statusLabel.setText("Imported " + count + " records..."));
                });
            }
        };

        importTask.setOnSucceeded(e -> {
            setBusyState(false, "Medicine master import completed.");
            if (importTask.getValue()) {
                showAlert("Success", "Import Completed successfully!");
                refreshCoverageAsync();
            } else {
                showAlert("Error", "Import failed. Check logs for details.");
            }
        });

        importTask.setOnFailed(e -> {
            setBusyState(false, "Medicine master import failed.");
            showAlert("Error", "Import task failed: " + importTask.getException().getMessage());
        });

        AppExecutor.runTask(importTask);
    }

    @FXML
    private void handleImportHsnDirectory() {
        if (selectedHsnFile == null) {
            showAlert("Validation Error", "Select the GST HSN directory CSV first.");
            return;
        }

        setBusyState(true, "Importing GST HSN directory...");
        Task<HsnMasterDAO.ImportSummary> task = new Task<>() {
            @Override
            protected HsnMasterDAO.ImportSummary call() {
                return hsnMasterDAO.importFromCsv(selectedHsnFile, count ->
                        Platform.runLater(() -> statusLabel.setText("Imported " + count + " HSN rows...")));
            }
        };

        task.setOnSucceeded(e -> {
            setBusyState(false, "GST HSN directory imported.");
            HsnMasterDAO.ImportSummary summary = task.getValue();
            refreshCoverageAsync();
            showAlert("HSN Import Complete",
                    "Imported/updated: " + summary.importedCount() + "\nSkipped invalid rows: " + summary.skippedCount() +
                            "\n\nUse the GST portal HSN Excel saved as CSV for best results.");
        });
        task.setOnFailed(e -> {
            setBusyState(false, "GST HSN directory import failed.");
            showAlert("Import Error", task.getException() != null ? task.getException().getMessage() : "HSN import failed.");
        });
        AppExecutor.runTask(task);
    }

    @FXML
    private void handleAutoMapHsn() {
        setBusyState(true, "Applying best-effort HSN mapping...");
        Task<HsnMappingDAO.MappingSummary> task = new Task<>() {
            @Override
            protected HsnMappingDAO.MappingSummary call() {
                return hsnMappingDAO.applyBestEffortMappings();
            }
        };

        task.setOnSucceeded(e -> {
            setBusyState(false, "HSN auto-mapping completed.");
            HsnMappingDAO.MappingSummary summary = task.getValue();
            refreshCoverageAsync();
            showAlert("HSN Auto-Mapping Complete",
                    "Medicine master from item brand: " + summary.medicineFromItemBrand() +
                            "\nMedicine master from generic + manufacturer: " + summary.medicineFromGenericManufacturer() +
                            "\nMedicine master from generic: " + summary.medicineFromGeneric() +
                            "\nItem master from medicine brand: " + summary.itemFromMedicineBrand() +
                            "\nItem master from generic + manufacturer: " + summary.itemFromGenericManufacturer() +
                            "\nItem master from generic: " + summary.itemFromGeneric() +
                            "\n\nPending item review: " + summary.unresolvedItems() +
                            "\nPending medicine review: " + summary.unresolvedMedicine());
        });
        task.setOnFailed(e -> {
            setBusyState(false, "HSN auto-mapping failed.");
            showAlert("Mapping Error", task.getException() != null ? task.getException().getMessage() : "HSN auto-mapping failed.");
        });
        AppExecutor.runTask(task);
    }

    @FXML
    private void handleExportUnresolvedHsn() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Pending HSN Review CSV");
        fileChooser.setInitialFileName("pending_hsn_review.csv");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = fileChooser.showSaveDialog(fileNameLabel.getScene().getWindow());
        if (file == null) {
            return;
        }

        setBusyState(true, "Exporting pending HSN review...");
        Task<Integer> task = new Task<>() {
            @Override
            protected Integer call() {
                return hsnMappingDAO.exportUnresolvedReviewCsv(file);
            }
        };
        task.setOnSucceeded(e -> {
            setBusyState(false, "Pending HSN review exported.");
            showAlert("Export Complete", "Exported " + task.getValue() + " pending review rows to:\n" + file.getName());
        });
        task.setOnFailed(e -> {
            setBusyState(false, "Pending HSN review export failed.");
            showAlert("Export Error", task.getException() != null ? task.getException().getMessage() : "Could not export review CSV.");
        });
        AppExecutor.runTask(task);
    }

    private int getIndex(String header) {
        for (int i = 0; i < csvHeaders.length; i++) {
            if (csvHeaders[i].equals(header)) return i;
        }
        return -1;
    }

    private void autoMapCommonColumns() {
        autoSelectColumn(brandColCombo, "brand", "brand_name", "trade", "medicine", "item_name", "name");
        autoSelectColumn(genericColCombo, "generic", "generic_name", "composition", "salt");
        autoSelectColumn(hsnColCombo, "hsn", "hsn_code");
        autoSelectColumn(categoryColCombo, "category", "category_name", "division");
        autoSelectColumn(manufacturerColCombo, "manufacturer", "manufacturer_name", "company", "mfr");
        autoSelectColumn(mrpColCombo, "mrp", "rate");
        autoSelectColumn(packSizeColCombo, "pack_size_label", "pack size", "pack_size", "pack", "packing");
        autoSelectColumn(unitNameColCombo, "unit", "unit_name", "uom");
        autoSelectColumn(netContentColCombo, "net_content", "net content", "content");
    }

    private void autoSelectColumn(ComboBox<String> comboBox, String... aliases) {
        if (comboBox == null || comboBox.getItems() == null || comboBox.getItems().isEmpty()) {
            return;
        }
        for (String header : comboBox.getItems()) {
            String normalizedHeader = normalizeHeader(header);
            for (String alias : aliases) {
                if (normalizedHeader.equals(normalizeHeader(alias))
                        || normalizedHeader.contains(normalizeHeader(alias))) {
                    comboBox.getSelectionModel().select(header);
                    return;
                }
            }
        }
    }

    private String normalizeHeader(String value) {
        return value == null ? "" : value.trim().toLowerCase().replaceAll("[^a-z0-9]+", " ");
    }

    @FXML
    private void handleCancel() {
        Stage stage = (Stage) fileNameLabel.getScene().getWindow();
        stage.close();
    }

    private void refreshCoverageAsync() {
        Task<HsnMappingDAO.CoverageStats> task = new Task<>() {
            @Override
            protected HsnMappingDAO.CoverageStats call() {
                return hsnMappingDAO.getCoverageStats();
            }
        };
        task.setOnSucceeded(e -> coverageLabel.setText(formatCoverage(task.getValue())));
        task.setOnFailed(e -> coverageLabel.setText("HSN Coverage: unavailable"));
        AppExecutor.runTask(task);
    }

    private String formatCoverage(HsnMappingDAO.CoverageStats stats) {
        return String.format(
                "HSN Coverage | Item Master: %d/%d mapped, %d pending | Medicine Master: %d/%d mapped, %d pending | GST HSN Directory: %d codes",
                stats.itemMapped(), stats.itemTotal(), stats.itemPending(),
                stats.medicineMapped(), stats.medicineTotal(), stats.medicinePending(),
                stats.hsnMasterCount());
    }

    private void setBusyState(boolean busy, String message) {
        progressContainer.setVisible(busy);
        statusLabel.setText(message);
        importButton.setDisable(busy || selectedFile == null);
        importHsnButton.setDisable(busy || selectedHsnFile == null);
        autoMapHsnButton.setDisable(busy);
        exportUnresolvedButton.setDisable(busy);
    }

    private void showAlert(String title, String message) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(message);
            alert.showAndWait();
        });
    }
}
