package com.saitech.pos.controller;

import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.CSVImporter;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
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
    private VBox progressContainer;
    @FXML
    private ProgressBar progressBar;
    @FXML
    private Label statusLabel;
    @FXML
    private Button importButton;

    private File selectedFile;
    private String[] csvHeaders;
    private CSVImporter importer = new CSVImporter();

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
            }
        } catch (Exception e) {
            showAlert("Error", "Could not read CSV headers: " + e.getMessage());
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

        progressContainer.setVisible(true);
        importButton.setDisable(true);
        
        Task<Boolean> importTask = new Task<>() {
            @Override
            protected Boolean call() throws Exception {
                updateMessage("Importing data...");
                return importer.importMedicines(selectedFile.getAbsolutePath(), colMap, count -> {
                    Platform.runLater(() -> statusLabel.setText("Imported " + count + " records..."));
                });
            }
        };

        importTask.setOnSucceeded(e -> {
            if (importTask.getValue()) {
                showAlert("Success", "Import Completed successfully!");
                handleCancel();
            } else {
                showAlert("Error", "Import failed. Check logs for details.");
            }
        });

        importTask.setOnFailed(e -> {
            showAlert("Error", "Import task failed: " + importTask.getException().getMessage());
        });

        AppExecutor.runTask(importTask);
    }

    private int getIndex(String header) {
        for (int i = 0; i < csvHeaders.length; i++) {
            if (csvHeaders[i].equals(header)) return i;
        }
        return -1;
    }

    @FXML
    private void handleCancel() {
        Stage stage = (Stage) fileNameLabel.getScene().getWindow();
        stage.close();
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
