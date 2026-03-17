package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.ItemBatch;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;

public class ExpiryReportController implements Initializable {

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

    private ItemDAO itemDAO = new ItemDAO();
    private ObservableList<ItemBatch> batchList = FXCollections.observableArrayList();
    private boolean showExpired = false;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
    }

    public void setShowExpired(boolean showExpired) {
        this.showExpired = showExpired;
        if (showExpired) {
            titleLabel.setText("Expired Items Report");
            loadExpiredItems();
        } else {
            titleLabel.setText("Items Expiring Soon (Next 30 Days)");
            loadExpiringSoonItems();
        }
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
                    setText(date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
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
        purchaseRateCol.setCellValueFactory(new PropertyValueFactory<>("purchaseRate"));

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

    private void loadExpiredItems() {
        batchList.clear();
        List<ItemBatch> batches = itemDAO.getExpiringSoonBatches(0); // Get all batches
        for (ItemBatch batch : batches) {
            if (batch.getExpiryDate().isBefore(LocalDate.now())) {
                batchList.add(batch);
            }
        }
        updateSummary();
    }

    private void loadExpiringSoonItems() {
        batchList.clear();
        List<ItemBatch> batches = itemDAO.getExpiringSoonBatches(30);
        for (ItemBatch batch : batches) {
            if (!batch.getExpiryDate().isBefore(LocalDate.now())) {
                batchList.add(batch);
            }
        }
        updateSummary();
    }

    private void updateSummary() {
        int totalItems = batchList.size();
        BigDecimal totalValue = batchList.stream()
                .map(batch -> batch.getMrp().multiply(new BigDecimal(batch.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        summaryLabel.setText(String.format("Total Batches: %d | Total Value at MRP: Rs. %,.2f",
                totalItems, totalValue));
    }

    @FXML
    private void handleExport() {
        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Export Expiry Report");
        fileChooser.setInitialFileName(showExpired ? "expired_items.csv" : "expiring_soon.csv");
        fileChooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        java.io.File file = fileChooser.showSaveDialog(expiryTable.getScene().getWindow());

        if (file != null) {
            try (java.io.PrintWriter writer = new java.io.PrintWriter(file)) {
                writer.println("Item Name,Batch No,Expiry Date,Quantity,MRP,Purchase Rate,Status");

                for (ItemBatch batch : batchList) {
                    String status;
                    if (batch.getExpiryDate().isBefore(LocalDate.now())) {
                        status = "EXPIRED";
                    } else if (batch.getExpiryDate().isBefore(LocalDate.now().plusDays(15))) {
                        status = "Critical";
                    } else if (batch.getExpiryDate().isBefore(LocalDate.now().plusDays(30))) {
                        status = "Warning";
                    } else {
                        status = "Normal";
                    }

                    writer.printf("%s,%s,%s,%d,%.2f,%.2f,%s%n",
                            escapeCSV(batch.getItemName()),
                            escapeCSV(batch.getBatchNo()),
                            batch.getExpiryDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")),
                            batch.getQuantity(),
                            batch.getMrp(),
                            batch.getPurchaseRate(),
                            status);
                }

                Alert alert = new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("Export Successful");
                alert.setHeaderText(null);
                alert.setContentText("Report exported to: " + file.getName());
                alert.showAndWait();

            } catch (Exception e) {
                Alert alert = new Alert(Alert.AlertType.ERROR);
                alert.setTitle("Export Failed");
                alert.setHeaderText(null);
                alert.setContentText("Error exporting report: " + e.getMessage());
                alert.showAndWait();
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
        ((javafx.stage.Stage) expiryTable.getScene().getWindow()).close();
    }
}