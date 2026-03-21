package com.saitech.pos.controller;

import com.saitech.pos.dao.PurchaseReturnDAO;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.PurchaseReturnItem;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;

public class PurchaseReturnHistoryController implements Initializable {

    @FXML private TextField searchField;
    @FXML private DatePicker startDate;
    @FXML private DatePicker endDate;
    @FXML private TableView<PurchaseReturn> returnTable;
    @FXML private TableColumn<PurchaseReturn, String> returnNoCol;
    @FXML private TableColumn<PurchaseReturn, LocalDateTime> dateCol;
    @FXML private TableColumn<PurchaseReturn, String> vendorCol;
    @FXML private TableColumn<PurchaseReturn, BigDecimal> amountCol;
    @FXML private TableColumn<PurchaseReturn, String> reasonCol;

    private PurchaseReturnDAO returnDAO = new PurchaseReturnDAO();
    private ObservableList<PurchaseReturn> returns = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        handleSearch();
    }

    private void setupTable() {
        returnNoCol.setCellValueFactory(new PropertyValueFactory<>("returnNo"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("returnDate"));
        vendorCol.setCellValueFactory(new PropertyValueFactory<>("vendorName"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        reasonCol.setCellValueFactory(new PropertyValueFactory<>("reason"));

        dateCol.setCellFactory(column -> new TableCell<PurchaseReturn, LocalDateTime>() {
            @Override
            protected void updateItem(LocalDateTime item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")));
                }
            }
        });

        returnTable.setItems(returns);

        // Double-click to view details
        returnTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && returnTable.getSelectionModel().getSelectedItem() != null) {
                handleViewDetails();
            }
        });
    }

    @FXML
    private void handleSearch() {
        List<PurchaseReturn> result = returnDAO.getReturnsByCriteria(
                searchField.getText(),
                startDate.getValue(),
                endDate.getValue()
        );
        returns.setAll(result);
    }

    @FXML
    private void handleReset() {
        searchField.clear();
        startDate.setValue(null);
        endDate.setValue(null);
        handleSearch();
    }

    @FXML
    private void handleViewDetails() {
        PurchaseReturn selected = returnTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Selection Required", "Please select a return record to view details.");
            return;
        }

        List<PurchaseReturnItem> items = returnDAO.getReturnItems(selected.getId());
        
        StringBuilder sb = new StringBuilder("Items in Return: " + selected.getReturnNo() + "\n\n");
        for (PurchaseReturnItem item : items) {
            sb.append(item.getItemName()).append(" (Batch: ").append(item.getBatchNo())
              .append(") - Qty: ").append(item.getQuantity())
              .append(", Rate: ").append(item.getRate()).append("\n");
        }
        
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Return Details");
        alert.setHeaderText("Return No: " + selected.getReturnNo());
        alert.setContentText(sb.toString());
        alert.showAndWait();
    }

    @FXML
    private void handlePrint() {
        PurchaseReturn selected = returnTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Selection Required", "Please select a return record to print.");
            return;
        }

        // Ensure items are loaded
        if (selected.getItems() == null || selected.getItems().isEmpty()) {
            selected.setItems(returnDAO.getReturnItems(selected.getId()));
        }

        com.saitech.pos.util.PrinterUtil.printPurchaseReturn(selected);
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
