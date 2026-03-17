package com.saitech.pos.controller;

import com.saitech.pos.dao.AnalyticsDAO;
import com.saitech.pos.util.AppExecutor;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

public class InventoryIntelligenceController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(InventoryIntelligenceController.class);

    @FXML private Label riskCountLabel;
    @FXML private Label reorderCountLabel;
    @FXML private TextField searchField;
    @FXML private TableView<Map<String, Object>> intelligenceTable;
    @FXML private TableColumn<Map<String, Object>, String> nameColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> stockColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> adsColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> docColumn;
    @FXML private TableColumn<Map<String, Object>, String> riskColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> suggestionColumn;

    private AnalyticsDAO analyticsDAO = new AnalyticsDAO();
    private List<Map<String, Object>> masterData;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        refreshData();
        setupSearch();
    }

    private void setupTable() {
        nameColumn.setCellValueFactory(cellData -> new SimpleStringProperty((String) cellData.getValue().get("name")));
        stockColumn.setCellValueFactory(cellData -> new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("stock")));
        adsColumn.setCellValueFactory(cellData -> new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("ads")));
        docColumn.setCellValueFactory(cellData -> new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("doc")));
        riskColumn.setCellValueFactory(cellData -> new SimpleStringProperty((String) cellData.getValue().get("risk")));
        suggestionColumn.setCellValueFactory(cellData -> new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("suggestion")));

        // Custom cell factory for risk levels
        riskColumn.setCellFactory(column -> new TableCell<Map<String, Object>, String>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    if ("CRITICAL".equals(item)) {
                        setStyle("-fx-text-fill: #ef4444; -fx-font-weight: bold;");
                    } else if ("High".equals(item)) {
                        setStyle("-fx-text-fill: #f59e0b; -fx-font-weight: bold;");
                    } else if ("Medium".equals(item)) {
                        setStyle("-fx-text-fill: #3b82f6;");
                    } else {
                        setStyle("-fx-text-fill: #10b981;");
                    }
                }
            }
        });

        // Cell factory for ADS and Suggestion to show decimals
        adsColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) setText(null);
                else setText(String.format("%.2f", item));
            }
        });
    }

    @FXML
    private void refreshData() {
        intelligenceTable.setPlaceholder(new Label("Analyzing inventory intelligence..."));
        
        javafx.concurrent.Task<List<Map<String, Object>>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<Map<String, Object>> call() throws Exception {
                return analyticsDAO.getInventoryIntelligence();
            }

            @Override
            protected void succeeded() {
                masterData = getValue();
                updateDisplay(masterData);

                long riskCount = masterData.stream()
                        .filter(m -> "CRITICAL".equals(m.get("risk")) || "High".equals(m.get("risk")))
                        .count();
                long reorderCount = masterData.stream()
                        .filter(m -> ((BigDecimal) m.get("suggestion")).compareTo(BigDecimal.ZERO) > 0)
                        .count();

                riskCountLabel.setText(String.valueOf(riskCount));
                reorderCountLabel.setText(String.valueOf(reorderCount));
                
                if (masterData.isEmpty()) {
                    intelligenceTable.setPlaceholder(new Label("No inventory data found."));
                }
            }

            @Override
            protected void failed() {
                logger.error("Error refreshing inventory intelligence", getException());
                intelligenceTable.setPlaceholder(new Label("Error loading analysis data."));
            }
        };

        AppExecutor.runTask(loadTask);
    }

    private void updateDisplay(List<Map<String, Object>> data) {
        intelligenceTable.setItems(FXCollections.observableArrayList(data));
    }

    private void setupSearch() {
        searchField.textProperty().addListener((observable, oldValue, newValue) -> {
            if (masterData == null) return;
            if (newValue == null || newValue.isEmpty()) {
                updateDisplay(masterData);
            } else {
                String search = newValue.toLowerCase();
                List<Map<String, Object>> filtered = masterData.stream()
                        .filter(m -> ((String) m.get("name")).toLowerCase().contains(search))
                        .collect(Collectors.toList());
                updateDisplay(filtered);
            }
        });
    }
}
