package com.saitech.pos.controller;

import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.net.URL;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ResourceBundle;

public class ExpiryRegisterController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(ExpiryRegisterController.class);

    @FXML
    private DatePicker fromDatePicker;
    @FXML
    private DatePicker toDatePicker;
    @FXML
    private TableView<BatchItem> expiryRegisterTable;
    @FXML
    private TableColumn<BatchItem, String> itemNameCol;
    @FXML
    private TableColumn<BatchItem, String> batchNoCol;
    @FXML
    private TableColumn<BatchItem, String> manufacturerCol;
    @FXML
    private TableColumn<BatchItem, String> expiryDateCol;
    @FXML
    private TableColumn<BatchItem, Integer> quantityCol;
    @FXML
    private TableColumn<BatchItem, BigDecimal> purchaseRateCol;
    @FXML
    private TableColumn<BatchItem, BigDecimal> mrpCol;
    @FXML
    private TableColumn<BatchItem, String> valueCol;
    @FXML
    private TableColumn<BatchItem, String> statusCol;
    @FXML
    private Label summaryLabel;

    private ObservableList<BatchItem> batchList = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        // Set default dates
        fromDatePicker.setValue(LocalDate.now());
        toDatePicker.setValue(LocalDate.now().plusMonths(3));

        // Setup table columns
        setupTable();

        // Set the items to the table
        expiryRegisterTable.setItems(batchList);

        // Load initial data
        loadData();
    }

    private void setupTable() {
        itemNameCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getItemName() != null ?
                        cellData.getValue().getItemName() : ""));

        batchNoCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getBatchNo() != null ?
                        cellData.getValue().getBatchNo() : ""));

        manufacturerCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getManufacturer() != null ?
                        cellData.getValue().getManufacturer() : "N/A"));

        expiryDateCol.setCellValueFactory(cellData -> {
            LocalDate date = cellData.getValue().getExpiryDate();
            return new SimpleStringProperty(date != null ?
                    date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "");
        });

        quantityCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));

        purchaseRateCol.setCellValueFactory(new PropertyValueFactory<>("purchaseRate"));
        purchaseRateCol.setCellFactory(column -> new TableCell<BatchItem, BigDecimal>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format("Rs. %,.2f", item));
                }
            }
        });

        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        mrpCol.setCellFactory(column -> new TableCell<BatchItem, BigDecimal>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format("Rs. %,.2f", item));
                }
            }
        });

        valueCol.setCellValueFactory(cellData -> {
            BigDecimal value = BigDecimal.ZERO;
            if (cellData.getValue().getMrp() != null) {
                value = cellData.getValue().getMrp()
                        .multiply(new BigDecimal(cellData.getValue().getQuantity()));
            }
            return new SimpleStringProperty(String.format("Rs. %,.2f", value));
        });

        statusCol.setCellValueFactory(cellData -> {
            LocalDate expiry = cellData.getValue().getExpiryDate();
            String status = "Normal";
            if (expiry != null) {
                if (expiry.isBefore(LocalDate.now())) {
                    status = "EXPIRED";
                } else if (expiry.isBefore(LocalDate.now().plusDays(15))) {
                    status = "Critical";
                } else if (expiry.isBefore(LocalDate.now().plusDays(30))) {
                    status = "Warning";
                } else if (expiry.isBefore(LocalDate.now().plusMonths(3))) {
                    status = "Near Expiry";
                }
            }
            return new SimpleStringProperty(status);
        });

        statusCol.setCellFactory(column -> new TableCell<BatchItem, String>() {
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
                        case "Near Expiry":
                            setStyle("-fx-text-fill: #3B82F6; -fx-font-weight: bold;");
                            break;
                    }
                }
            }
        });
    }

    private void loadData() {
        // Clear the list first
        batchList.clear();

        // Check if dates are selected
        if (fromDatePicker.getValue() == null || toDatePicker.getValue() == null) {
            showAlert("Date Required", "Please select both from and to dates.");
            return;
        }

        // Validate date range
        if (fromDatePicker.getValue().isAfter(toDatePicker.getValue())) {
            showAlert("Invalid Date Range", "From date cannot be after to date.");
            return;
        }

        String sql = "SELECT ib.*, i.name as item_name, COALESCE(m.name, 'N/A') as manufacturer_name " +
                "FROM item_batch ib " +
                "JOIN item i ON ib.item_id = i.id " +
                "LEFT JOIN manufacturer m ON i.manufacturer_id = m.id " +
                "WHERE ib.expiry_date BETWEEN ? AND ? AND ib.tenant_id = ? AND i.tenant_id = ? " +
                "ORDER BY ib.expiry_date";

        logger.info("Generating expiry report for period: {} to {}", fromDatePicker.getValue(), toDatePicker.getValue());

        try (Connection conn = DatabaseUtil.getConnection();
            PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setDate(1, java.sql.Date.valueOf(fromDatePicker.getValue()));
            ps.setDate(2, java.sql.Date.valueOf(toDatePicker.getValue()));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, TenantContext.getCurrentTenantId());

            ResultSet rs = ps.executeQuery();

            BigDecimal totalValue = BigDecimal.ZERO;
            int totalBatches = 0;

            while (rs.next()) {
                BatchItem item = new BatchItem();
                item.setItemName(rs.getString("item_name"));
                item.setBatchNo(rs.getString("batch_no"));
                item.setManufacturer(rs.getString("manufacturer_name"));
                item.setExpiryDate(rs.getDate("expiry_date") != null ?
                        rs.getDate("expiry_date").toLocalDate() : null);
                item.setQuantity(rs.getInt("quantity"));
                item.setPurchaseRate(rs.getBigDecimal("purchase_rate"));
                item.setMrp(rs.getBigDecimal("mrp"));

                batchList.add(item);
                logger.debug("Added report item: {}, Expiry: {}", item.getItemName(), item.getExpiryDate());

                if (item.getMrp() != null) {
                    totalValue = totalValue.add(item.getMrp().multiply(new BigDecimal(item.getQuantity())));
                }
                totalBatches++;
            }

            summaryLabel.setText(String.format("Total Batches: %d | Total Value: Rs. %.2f",
                    totalBatches, totalValue));

            logger.info("Successfully loaded {} batches for expiry report", totalBatches);

            // Force table refresh
            expiryRegisterTable.refresh();

        } catch (Exception e) {
            logger.error("Error generating expiry report", e);
            showAlert("Error", "Failed to load expiry data: " + e.getMessage());
        }
    }

    @FXML
    private void handleGenerate() {
        logger.debug("Generating expiry report (background thread triggered)");

        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                // Simulate loading
                Thread.sleep(100);

                // Update UI on JavaFX thread
                Platform.runLater(() -> {
                    loadData();
                });
                return null;
            }
        });
    }

    @FXML
    private void handleExport() {
        if (batchList.isEmpty()) {
            showAlert("No Data", "Please generate a report first.");
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Expiry Register");
        fileChooser.setInitialFileName("expiry_register_" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + ".csv");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        File file = fileChooser.showSaveDialog(expiryRegisterTable.getScene().getWindow());
        if (file != null) {
            try (PrintWriter writer = new PrintWriter(file)) {
                writer.println("Item Name,Batch No,Manufacturer,Expiry Date,Quantity,Purchase Rate,MRP,Total Value,Status");

                for (BatchItem item : batchList) {
                    LocalDate expiry = item.getExpiryDate();
                    String status = "Normal";
                    if (expiry != null) {
                        if (expiry.isBefore(LocalDate.now())) {
                            status = "EXPIRED";
                        } else if (expiry.isBefore(LocalDate.now().plusDays(15))) {
                            status = "Critical";
                        } else if (expiry.isBefore(LocalDate.now().plusDays(30))) {
                            status = "Warning";
                        } else if (expiry.isBefore(LocalDate.now().plusMonths(3))) {
                            status = "Near Expiry";
                        }
                    }

                    writer.printf("\"%s\",\"%s\",\"%s\",%s,%d,%.2f,%.2f,%.2f,%s%n",
                            escapeCSV(item.getItemName() != null ? item.getItemName() : ""),
                            escapeCSV(item.getBatchNo() != null ? item.getBatchNo() : ""),
                            escapeCSV(item.getManufacturer() != null ? item.getManufacturer() : ""),
                            item.getExpiryDate() != null ?
                                    item.getExpiryDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "",
                            item.getQuantity(),
                            item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO,
                            item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO,
                            item.getMrp() != null ?
                                    item.getMrp().multiply(new BigDecimal(item.getQuantity())) : BigDecimal.ZERO,
                            status);
                }

                showAlert("Export Successful", "Report exported to: " + file.getName());

            } catch (Exception e) {
                logger.error("Failed to export expiry report to CSV", e);
                showAlert("Export Failed", "Error: " + e.getMessage());
            }
        }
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
        ((Stage) expiryRegisterTable.getScene().getWindow()).close();
    }

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }

    // Inner class for batch items
    public static class BatchItem {
        private String itemName;
        private String batchNo;
        private String manufacturer;
        private LocalDate expiryDate;
        private int quantity;
        private BigDecimal purchaseRate;
        private BigDecimal mrp;

        public String getItemName() { return itemName; }
        public void setItemName(String itemName) { this.itemName = itemName; }

        public String getBatchNo() { return batchNo; }
        public void setBatchNo(String batchNo) { this.batchNo = batchNo; }

        public String getManufacturer() { return manufacturer; }
        public void setManufacturer(String manufacturer) { this.manufacturer = manufacturer; }

        public LocalDate getExpiryDate() { return expiryDate; }
        public void setExpiryDate(LocalDate expiryDate) { this.expiryDate = expiryDate; }

        public int getQuantity() { return quantity; }
        public void setQuantity(int quantity) { this.quantity = quantity; }

        public BigDecimal getPurchaseRate() { return purchaseRate; }
        public void setPurchaseRate(BigDecimal purchaseRate) { this.purchaseRate = purchaseRate; }

        public BigDecimal getMrp() { return mrp; }
        public void setMrp(BigDecimal mrp) { this.mrp = mrp; }
    }
}
