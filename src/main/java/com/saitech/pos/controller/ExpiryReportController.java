package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.AppExecutor;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.concurrent.Task;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.PropertyValueFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

public class ExpiryReportController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(ExpiryReportController.class);

    @FXML
    private Label titleLabel;
    @FXML
    private TableView<ItemBatch> expiryTable;
    @FXML
    private TableColumn<ItemBatch, String> itemNameCol;
    @FXML
    private TableColumn<ItemBatch, String> batchNoCol;
    @FXML
    private TableColumn<ItemBatch, LocalDate> expiryDateCol;
    @FXML
    private TableColumn<ItemBatch, Integer> quantityCol;
    @FXML
    private TableColumn<ItemBatch, BigDecimal> mrpCol;
    @FXML
    private TableColumn<ItemBatch, BigDecimal> purchaseRateCol;
    @FXML
    private TableColumn<ItemBatch, String> statusCol;

    @FXML
    private Label summaryLabel;
    @FXML
    private Button exportBtn;
    @FXML
    private Button closeBtn;
    @FXML
    private ProgressIndicator loadingIndicator;

    private final ItemDAO itemDAO = new ItemDAO();
    private final ObservableList<ItemBatch> batchList = FXCollections.observableArrayList();
    private boolean showExpired = false;
    private long loadRequestVersion = 0;

    private record ExpiryReportData(List<ItemBatch> items, int totalItems, BigDecimal totalValue) {}

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.EXPIRY_MANAGEMENT)) return;
        setupTable();
        setBusyState(false, "Select an expiry view.");
    }

    public void setShowExpired(boolean showExpired) {
        this.showExpired = showExpired;
        if (showExpired) {
            titleLabel.setText("Expired Items Report");
        } else {
            titleLabel.setText("Items Expiring Soon (Next 30 Days)");
        }
        loadReportDataAsync();
    }

    private void setupTable() {
        itemNameCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getItemName()));
        batchNoCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        expiryDateCol.setCellValueFactory(new PropertyValueFactory<>("expiryDate"));
        expiryDateCol.setCellFactory(column -> new TableCell<ItemBatch, LocalDate>() {
            @Override
            protected void updateItem(LocalDate date, boolean empty) {
                super.updateItem(date, empty);
                if (empty || date == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(date.format(DateTimeFormatter.ofPattern("MM/yy")));
                    if (date.isBefore(LocalDate.now())) {
                        setStyle("-fx-text-fill: #EF4444; -fx-font-weight: bold;"); // Expired - Red
                    } else if (date.isBefore(LocalDate.now().plusDays(15))) {
                        setStyle("-fx-text-fill: #F59E0B; -fx-font-weight: bold;"); // Critical - Orange
                    } else if (date.isBefore(LocalDate.now().plusDays(30))) {
                        setStyle("-fx-text-fill: #FBBF24; -fx-font-weight: bold;"); // Warning - Yellow
                    }
                }
            }
        });

        quantityCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        mrpCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());
        purchaseRateCol.setCellValueFactory(new PropertyValueFactory<>("purchaseRate"));
        purchaseRateCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());

        statusCol.setCellValueFactory(cellData -> {
            LocalDate expiry = cellData.getValue().getExpiryDate();
            String status;
            if (expiry.isBefore(LocalDate.now())) {
                status = "EXPIRED";
            } else if (expiry.isBefore(LocalDate.now().plusDays(15))) {
                status = "Critical";
            } else if (expiry.isBefore(LocalDate.now().plusDays(30))) {
                status = "Warning";
            } else {
                status = "Normal";
            }
            return new SimpleStringProperty(status);
        });
        statusCol.setCellFactory(column -> new TableCell<ItemBatch, String>() {
            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(status);
                    switch (status) {
                        case "EXPIRED":
                            setStyle("-fx-text-fill: #EF4444; -fx-font-weight: bold;");
                            break;
                        case "Critical":
                            setStyle("-fx-text-fill: #F59E0B; -fx-font-weight: bold;");
                            break;
                        case "Warning":
                            setStyle("-fx-text-fill: #FBBF24; -fx-font-weight: bold;");
                            break;
                        default:
                            setStyle("-fx-text-fill: #10B981;");
                    }
                }
            }
        });

        expiryTable.setItems(batchList);
    }

    private void loadReportDataAsync() {
        final boolean expiredMode = showExpired;
        final long requestVersion = ++loadRequestVersion;
        setBusyState(true, expiredMode ? "Loading expired items..." : "Loading expiring items...");

        Task<ExpiryReportData> loadTask = new Task<>() {
            @Override
            protected ExpiryReportData call() {
                LocalDate today = LocalDate.now();
                List<ItemBatch> source = itemDAO.getExpiringSoonBatches(expiredMode ? 0 : 30);
                List<ItemBatch> filtered = new ArrayList<>();
                BigDecimal totalValue = BigDecimal.ZERO;

                for (ItemBatch batch : source) {
                    if (batch.getExpiryDate() == null) {
                        continue;
                    }
                    boolean include = expiredMode
                            ? batch.getExpiryDate().isBefore(today)
                            : !batch.getExpiryDate().isBefore(today);
                    if (!include) {
                        continue;
                    }
                    filtered.add(batch);
                    BigDecimal mrp = batch.getMrp() != null ? batch.getMrp() : BigDecimal.ZERO;
                    BigDecimal effectivePackSize = batch.getEffectivePackSize();
                    BigDecimal packs = (effectivePackSize != null && effectivePackSize.compareTo(BigDecimal.ONE) > 0)
                            ? BigDecimal.valueOf(batch.getQuantity()).divide(effectivePackSize, 4, java.math.RoundingMode.HALF_UP)
                            : BigDecimal.valueOf(batch.getQuantity());
                    totalValue = totalValue.add(mrp.multiply(packs));
                }
                return new ExpiryReportData(filtered, filtered.size(), totalValue);
            }
        };

        loadTask.setOnSucceeded(event -> {
            if (requestVersion != loadRequestVersion) {
                return;
            }
            ExpiryReportData data = loadTask.getValue();
            batchList.setAll(data.items());
            summaryLabel.setText(String.format("Total Batches: %d | Total Value at MRP: Rs. %,.2f",
                    data.totalItems(), data.totalValue()));
            setBusyState(false, data.totalItems() == 0 ? "No batches found for this view." : null);
        });

        loadTask.setOnFailed(event -> {
            if (requestVersion != loadRequestVersion) {
                return;
            }
            logger.error("Failed to load expiry report data", loadTask.getException());
            batchList.clear();
            summaryLabel.setText("Failed to load report data.");
            setBusyState(false, "Failed to load expiry report.");
        });

        AppExecutor.runTask(loadTask);
    }

    private void setBusyState(boolean busy, String placeholderText) {
        if (loadingIndicator != null) {
            loadingIndicator.setVisible(busy);
            loadingIndicator.setManaged(busy);
        }
        expiryTable.setDisable(busy);
        expiryTable.setOpacity(busy ? 0.6 : 1.0);
        exportBtn.setDisable(busy || batchList.isEmpty());
        if (placeholderText != null && !placeholderText.isBlank()) {
            expiryTable.setPlaceholder(new Label(placeholderText));
        } else if (batchList.isEmpty()) {
            expiryTable.setPlaceholder(new Label("No batches found."));
        }
    }

    @FXML
    private void handleExport() {
        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Export Expiry Report");
        fileChooser.setInitialFileName(showExpired ? "expired_items.csv" : "expiring_soon.csv");
        fileChooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        java.io.File file = fileChooser.showSaveDialog(expiryTable.getScene().getWindow());

        if (file != null) {
            List<ItemBatch> batchesToExport = new ArrayList<>(batchList);
            setBusyState(true, "Exporting CSV...");

            Task<Void> exportTask = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    try (java.io.PrintWriter writer = new java.io.PrintWriter(file)) {
                        writer.println("Item Name,Batch No,Expiry Date,Quantity,MRP,Purchase Rate,Status");

                        for (ItemBatch batch : batchesToExport) {
                            writer.printf("%s,%s,%s,%d,%.2f,%.2f,%s%n",
                                    escapeCSV(batch.getItemName()),
                                    escapeCSV(batch.getBatchNo()),
                                    batch.getExpiryDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")),
                                    batch.getQuantity(),
                                    batch.getMrp(),
                                    batch.getPurchaseRate(),
                                    resolveStatus(batch));
                        }
                    }
                    return null;
                }
            };

            exportTask.setOnSucceeded(event -> {
                setBusyState(false, null);
                Alert alert = new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("Export Successful");
                alert.setHeaderText(null);
                alert.setContentText("Report exported to: " + file.getName());
                alert.showAndWait();
            });

            exportTask.setOnFailed(event -> {
                logger.error("Error exporting expiry report", exportTask.getException());
                setBusyState(false, null);
                Alert alert = new Alert(Alert.AlertType.ERROR);
                alert.setTitle("Export Failed");
                alert.setHeaderText(null);
                alert.setContentText("Error exporting report: " + exportTask.getException().getMessage());
                alert.showAndWait();
            });

            AppExecutor.runTask(exportTask);
        }
    }

    private String resolveStatus(ItemBatch batch) {
        LocalDate expiryDate = batch.getExpiryDate();
        if (expiryDate.isBefore(LocalDate.now())) {
            return "EXPIRED";
        } else if (expiryDate.isBefore(LocalDate.now().plusDays(15))) {
            return "Critical";
        } else if (expiryDate.isBefore(LocalDate.now().plusDays(30))) {
            return "Warning";
        }
        return "Normal";
    }

    private String escapeCSV(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    @FXML
    private void handleClose() {
        ((javafx.stage.Stage) expiryTable.getScene().getWindow()).close();
    }
}
