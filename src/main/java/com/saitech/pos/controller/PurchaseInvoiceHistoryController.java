package com.saitech.pos.controller;

import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.util.List;
import java.util.ResourceBundle;

public class PurchaseInvoiceHistoryController implements Initializable {

    @FXML private TextField searchField;
    @FXML private DatePicker startDate;
    @FXML private DatePicker endDate;
    @FXML private TableView<PurchaseInvoice> purchaseTable;
    @FXML private TableColumn<PurchaseInvoice, String> invoiceNoCol;
    @FXML private TableColumn<PurchaseInvoice, LocalDate> dateCol;
    @FXML private TableColumn<PurchaseInvoice, String> vendorCol;
    @FXML private TableColumn<PurchaseInvoice, BigDecimal> amountCol;
    @FXML private TableColumn<PurchaseInvoice, String> statusCol;

    private PurchaseDAO purchaseDAO = new PurchaseDAO();
    private ObservableList<PurchaseInvoice> purchaseInvoices = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        handleSearch();
    }

    private void setupTable() {
        invoiceNoCol.setCellValueFactory(new PropertyValueFactory<>("invoiceNo"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("invoiceDate"));
        vendorCol.setCellValueFactory(new PropertyValueFactory<>("vendorName"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        statusCol.setCellValueFactory(new PropertyValueFactory<>("paymentStatus"));

        purchaseTable.setItems(purchaseInvoices);
    }

    @FXML
    private void handleSearch() {
        List<PurchaseInvoice> invoices = purchaseDAO.getInvoicesByCriteria(
                searchField.getText(),
                startDate.getValue(),
                endDate.getValue()
        );
        purchaseInvoices.setAll(invoices);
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
        PurchaseInvoice selected = purchaseTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Selection Required", "Please select a purchase invoice to view details.");
            return;
        }

        List<PurchaseItem> items = purchaseDAO.getItemsByPurchaseId(selected.getId());
        
        // Simple details alert for now
        StringBuilder sb = new StringBuilder("Items in Invoice: " + selected.getInvoiceNo() + "\n\n");
        for (PurchaseItem item : items) {
            sb.append(item.getItemName()).append(" (Batch: ").append(item.getBatchNo())
              .append(") - Qty: ").append(item.getQuantity())
              .append(", Rate: ").append(item.getPurchaseRate()).append("\n");
        }
        
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Purchase Details");
        alert.setHeaderText("Invoice: " + selected.getInvoiceNo());
        alert.setContentText(sb.toString());
        alert.showAndWait();
    }

    @FXML
    private void handlePrint() {
        PurchaseInvoice selected = purchaseTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Selection Required", "Please select a purchase invoice to print.");
            return;
        }
        
        // Ensure items are loaded
        if (selected.getItems() == null || selected.getItems().isEmpty()) {
            selected.setItems(purchaseDAO.getItemsByPurchaseId(selected.getId()));
        }
        
        com.saitech.pos.util.PrinterUtil.printPurchaseInvoice(selected);
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
