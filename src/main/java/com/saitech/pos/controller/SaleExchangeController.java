package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.*;
import com.saitech.pos.service.SaleExchangeService;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.AlertUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class SaleExchangeController {
    private static final Logger logger = LoggerFactory.getLogger(SaleExchangeController.class);

    @FXML private TextField invoiceSearchField;
    @FXML private TableView<SaleItem> originalItemsTable;
    @FXML private TableColumn<SaleItem, String> itemNameCol;
    @FXML private TableColumn<SaleItem, Integer> qtyCol;
    @FXML private TableColumn<SaleItem, BigDecimal> mrpCol;

    @FXML private TableView<SaleItem> returnItemsTable;
    @FXML private TableColumn<SaleItem, String> retItemNameCol;
    @FXML private TableColumn<SaleItem, Integer> retQtyCol;
    @FXML private TableColumn<SaleItem, BigDecimal> retNetCol;

    @FXML private TextField newItemSearchField;
    @FXML private TableView<SaleItem> newItemsTable;
    @FXML private TableColumn<SaleItem, String> newItemNameCol;
    @FXML private TableColumn<SaleItem, Integer> newQtyCol;
    @FXML private TableColumn<SaleItem, BigDecimal> newNetCol;

    @FXML private Label returnTotalLabel;
    @FXML private Label newTotalLabel;
    @FXML private Label balanceLabel;
    @FXML private Button processExchangeBtn;

    private SaleDAO saleDAO = new SaleDAO();
    private ItemDAO itemDAO = new ItemDAO();
    private SaleExchangeService exchangeService = new SaleExchangeService();
    private SaleInvoice originalInvoice;

    private ObservableList<SaleItem> originalItems = FXCollections.observableArrayList();
    private ObservableList<SaleItem> returnItems = FXCollections.observableArrayList();
    private ObservableList<SaleItem> newItems = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.SALE_RETURN)) return;
        // Setup Original Items Table
        itemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        qtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        originalItemsTable.setItems(originalItems);

        // Setup Return Items Table
        retItemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        retQtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        retNetCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        returnItemsTable.setItems(returnItems);

        // Setup New Items Table
        newItemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        newQtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        newNetCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        newItemsTable.setItems(newItems);

        setupItemSearch();
        updateTotals();
    }

    @FXML
    private void handleSearchInvoice() {
        String query = invoiceSearchField.getText().trim();
        if (query.isEmpty()) return;

        SaleInvoice invoice = saleDAO.getInvoiceByNo(query);
        if (invoice != null) {
            originalInvoice = invoice;
            originalItems.setAll(invoice.getItems());
            returnItems.clear();
            newItems.clear();
            updateTotals();
        } else {
            AlertUtil.showWarning("Not Found", "Invoice not found.");
        }
    }

    @FXML
    private void handleAddReturnItem() {
        SaleItem selected = originalItemsTable.getSelectionModel().getSelectedItem();
        if (selected != null && !returnItems.contains(selected)) {
            // For simplicity, returning full quantity of selected row
            returnItems.add(selected);
            updateTotals();
        }
    }

    @FXML
    private void handleRemoveReturnItem() {
        SaleItem selected = returnItemsTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            returnItems.remove(selected);
            updateTotals();
        }
    }

    private void setupItemSearch() {
        newItemSearchField.setOnAction(e -> {
            String query = newItemSearchField.getText().trim();
            if (query.isEmpty()) return;
            // Dummy search for now - in real implementation this would use ItemSearchController logic
            java.util.List<Item> items = itemDAO.searchItems(query);
            if (!items.isEmpty()) {
                Item item = items.get(0);
                SaleItem saleItem = new SaleItem();
                saleItem.setItemId(item.getId());
                saleItem.setItemName(item.getName());
                saleItem.setQuantity(1);
                saleItem.setMrp(item.getMrp());
                saleItem.setItemPrice(item.getSellingRate());
                saleItem.setNetAmount(item.getSellingRate());
                newItems.add(saleItem);
                updateTotals();
                newItemSearchField.clear();
            }
        });
    }

    private void updateTotals() {
        BigDecimal returnTotal = returnItems.stream()
                .map(SaleItem::getNetAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal newTotal = newItems.stream()
                .map(SaleItem::getNetAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal balance = newTotal.subtract(returnTotal);

        returnTotalLabel.setText("₹ " + returnTotal.toPlainString());
        newTotalLabel.setText("₹ " + newTotal.toPlainString());
        
        if (balance.compareTo(BigDecimal.ZERO) >= 0) {
            balanceLabel.setText("Collect: ₹ " + balance.toPlainString());
        } else {
            balanceLabel.setText("Refund: ₹ " + balance.abs().toPlainString());
        }
    }

    @FXML
    private void handleProcessExchange() {
        if (returnItems.isEmpty() || newItems.isEmpty()) {
            AlertUtil.showError("Error", "Must select items to return and items to issue.");
            return;
        }

        try {
            SaleReturn returnTx = new SaleReturn();
            returnTx.setSalesInvoiceNo(originalInvoice.getInvoiceNo());
            returnTx.setSalesId(originalInvoice.getId());
            returnTx.setCustomerId(originalInvoice.getCustomerId());
            // Need to map SaleItem to SaleReturnItem...
            // Omitted for brevity, assuming SaleReturn mapping is similar
            
            SaleInvoice newTx = new SaleInvoice();
            newTx.setCustomerId(originalInvoice.getCustomerId());
            newTx.setItems(newItems);
            newTx.setInvoiceDate(LocalDateTime.now());
            // Map totals...
            
            exchangeService.processExchange(returnTx, newTx);
            AlertUtil.showInfo("Success", "Exchange completed successfully!");
            ((Stage) processExchangeBtn.getScene().getWindow()).close();
            
        } catch (Exception e) {
            logger.error("Exchange failed", e);
            AlertUtil.showError("Error", "Exchange failed: " + e.getMessage());
        }
    }
}
