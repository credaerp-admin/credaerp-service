package com.saitech.pos.controller;

import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.PurchaseReturnDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.PurchaseReturnItem;
import com.saitech.pos.util.SessionManager;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.stage.Stage;
import javafx.util.converter.IntegerStringConverter;
import javafx.concurrent.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class PurchaseReturnController {

    @FXML
    private TextField invoiceSearchField;
    @FXML
    private Label vendorLabel;
    @FXML
    private Label invoiceDateLabel;
    @FXML
    private TableView<PurchaseItemWrapper> itemsTable;
    @FXML
    private TableColumn<PurchaseItemWrapper, String> itemNameCol;
    @FXML
    private TableColumn<PurchaseItemWrapper, String> batchNoCol;
    @FXML
    private TableColumn<PurchaseItemWrapper, Integer> purchasedQtyCol;
    @FXML
    private TableColumn<PurchaseItemWrapper, Integer> returnQtyCol;
    @FXML
    private TableColumn<PurchaseItemWrapper, BigDecimal> rateCol;
    @FXML
    private TableColumn<PurchaseItemWrapper, BigDecimal> netAmountCol;
    
    @FXML
    private TextArea reasonField;
    @FXML
    private Label totalReturnAmountLabel;
    @FXML
    private ProgressIndicator returnProgress;
    @FXML
    private Button saveReturnBtn;

    private static final Logger logger = LoggerFactory.getLogger(PurchaseReturnController.class);

    private PurchaseDAO purchaseDAO = new PurchaseDAO();
    private PurchaseReturnDAO returnDAO = new PurchaseReturnDAO();
    private PurchaseInvoice currentInvoice;
    private ObservableList<PurchaseItemWrapper> tableItems = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        setupTable();
    }

    private void setupTable() {
        itemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        batchNoCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        purchasedQtyCol.setCellValueFactory(new PropertyValueFactory<>("availableQty"));
        rateCol.setCellValueFactory(new PropertyValueFactory<>("rate"));
        
        returnQtyCol.setCellValueFactory(new PropertyValueFactory<>("returnQty"));
        returnQtyCol.setCellFactory(TextFieldTableCell.forTableColumn(new IntegerStringConverter()));
        returnQtyCol.setOnEditCommit(event -> {
            PurchaseItemWrapper item = event.getRowValue();
            int qty = event.getNewValue() != null ? event.getNewValue() : 0;
            if (qty < 0) qty = 0;
            if (qty > item.getAvailableQty()) {
                qty = item.getAvailableQty();
                showAlert("Limit Exceeded", "Return quantity cannot exceed remaining eligible quantity (" + item.getAvailableQty() + ")");
            }
            item.setReturnQty(qty);
            item.calculateNetAmount();
            itemsTable.refresh();
            updateTotal();
        });

        netAmountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        
        itemsTable.setItems(tableItems);
        itemsTable.setEditable(true);
    }

    @FXML
    private void handleSearchInvoice() {
        String invoiceNo = invoiceSearchField.getText().trim();
        if (invoiceNo.isEmpty()) {
            resetInvoiceContext(false);
            return;
        }

        setUIBusy(true);

        Task<PurchaseInvoice> searchTask = new Task<>() {
            @Override
            protected PurchaseInvoice call() throws Exception {
                return purchaseDAO.getInvoiceByNo(invoiceNo);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                PurchaseInvoice invoice = getValue();
                if (invoice != null) {
                    loadInvoice(invoice);
                } else {
                    resetInvoiceContext(false);
                    showAlert("Not Found", "No purchase invoice found with number: " + invoiceNo);
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                resetInvoiceContext(false);
                logger.error("Error searching invoice", getException());
                showAlert("Error", "Search failed: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(searchTask);
    }

    private void loadInvoice(PurchaseInvoice invoice) {
        this.currentInvoice = invoice;
        vendorLabel.setText("Vendor: " + invoice.getVendorName());
        invoiceDateLabel.setText("Date: " + invoice.getInvoiceDate().toString());
        reasonField.clear();
        
        tableItems.clear();
        for (PurchaseItem item : invoice.getItems()) {
            if (item.getAvailableQuantity() > 0) {
                tableItems.add(new PurchaseItemWrapper(item));
            }
        }
        if (tableItems.isEmpty()) {
            showAlert("Fully Adjusted", "All eligible quantities for this purchase invoice have already been returned or claimed.");
        }
        updateTotal();
    }

    private void updateTotal() {
        BigDecimal total = tableItems.stream()
                .map(PurchaseItemWrapper::getNetAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        totalReturnAmountLabel.setText("Total Return: Rs. " + String.format("%.2f", total));
    }

    @FXML
    private void handleSaveReturn() {
        if (currentInvoice == null) {
            showAlert("Error", "Please select a purchase invoice first.");
            return;
        }
        if (!hasAuditReason(reasonField.getText())) {
            showAlert("Reason Required", "Please capture a return reason for supplier audit and stock traceability.");
            return;
        }

        List<PurchaseReturnItem> returnItems = new ArrayList<>();
        BigDecimal totalReturn = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;

        for (PurchaseItemWrapper wrapper : tableItems) {
            if (wrapper.getReturnQty() > 0) {
                PurchaseReturnItem ri = new PurchaseReturnItem();
                ri.setItemId(wrapper.getItemId());
                ri.setPurchaseItemId(wrapper.getPurchaseItemId());
                ri.setBatchNo(wrapper.getBatchNo());
                ri.setQuantity(wrapper.getReturnQty());
                ri.setRate(wrapper.getRate());
                ri.setNetAmount(wrapper.getNetAmount());
                ri.setTaxAmount(wrapper.getTaxAmount());
                returnItems.add(ri);
                totalReturn = totalReturn.add(wrapper.getNetAmount());
                totalTax = totalTax.add(wrapper.getTaxAmount());
            }
        }

        if (returnItems.isEmpty()) {
            showAlert("Error", "Please enter return quantity for at least one item.");
            return;
        }

        setUIBusy(true);

        final BigDecimal finalTotalReturn = totalReturn;
        final BigDecimal finalTotalTax = totalTax;

        Task<Integer> saveTask = new Task<>() {
            @Override
            protected Integer call() throws Exception {
                PurchaseReturn pReturn = new PurchaseReturn();
                pReturn.setReturnNo("RTN-" + System.currentTimeMillis());
                pReturn.setPurchaseId(currentInvoice.getId());
                pReturn.setVendorId(currentInvoice.getVendorId());
                pReturn.setReturnDate(LocalDateTime.now());
                pReturn.setTotalAmount(finalTotalReturn.subtract(finalTotalTax));
                pReturn.setNetAmount(finalTotalReturn);
                pReturn.setTaxAmount(finalTotalTax);
                pReturn.setDocumentType("Purchase Return");
                pReturn.setIssueType("Physical Return");
                pReturn.setClaimStatus("Processed");
                pReturn.setReason(reasonField.getText());
                pReturn.setCreatedBy(SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1);
                pReturn.setItems(returnItems);

                return returnDAO.saveReturn(pReturn);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                int result = getValue();
                if (result > 0) {
                    showAlert("Success", "Purchase Return saved successfully.");
                    handleClose();
                } else {
                    showAlert("Error", "Failed to save purchase return.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error saving return", getException());
                showAlert("Error", "Save failed: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(saveTask);
    }

    private void setUIBusy(boolean busy) {
        if (returnProgress != null) returnProgress.setVisible(busy);
        if (saveReturnBtn != null) saveReturnBtn.setDisable(busy);
        invoiceSearchField.setDisable(busy);
    }

    static boolean hasAuditReason(String text) {
        return text != null && !text.trim().isEmpty();
    }

    private void resetInvoiceContext(boolean clearSearchField) {
        currentInvoice = null;
        tableItems.clear();
        itemsTable.refresh();
        vendorLabel.setText("Vendor: --");
        invoiceDateLabel.setText("Date: --");
        totalReturnAmountLabel.setText("Total Return: Rs. 0.00");
        reasonField.clear();
        if (clearSearchField) {
            invoiceSearchField.clear();
        }
    }

    @FXML
    private void handleClose() {
        ((Stage) invoiceSearchField.getScene().getWindow()).close();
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

    public static class PurchaseItemWrapper {
        private int purchaseItemId;
        private int itemId;
        private String itemName;
        private String batchNo;
        private int purchasedQty;
        private int availableQty;
        private int returnQty;
        private BigDecimal rate;
        private BigDecimal taxPercent;
        private BigDecimal taxAmount;
        private BigDecimal netAmount;

        public PurchaseItemWrapper(PurchaseItem item) {
            this.purchaseItemId = item.getId();
            this.itemId = item.getItemId();
            this.itemName = item.getItemName();
            this.batchNo = item.getBatchNo();
            this.purchasedQty = item.getQuantity();
            this.availableQty = item.getAvailableQuantity() > 0 ? item.getAvailableQuantity() : item.getQuantity();
            this.returnQty = 0;
            this.rate = item.getPurchaseRate();
            this.taxPercent = item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO;
            this.taxAmount = BigDecimal.ZERO;
            this.netAmount = BigDecimal.ZERO;
        }

        public void calculateNetAmount() {
            BigDecimal qty = new BigDecimal(returnQty);
            BigDecimal baseAmount = rate.multiply(qty);
            this.taxAmount = baseAmount.multiply(taxPercent).divide(new BigDecimal(100), 2, java.math.RoundingMode.HALF_UP);
            this.netAmount = baseAmount.add(this.taxAmount);
        }

        // Getters and Setters for PropertyValueFactory
        public int getPurchaseItemId() { return purchaseItemId; }
        public int getItemId() { return itemId; }
        public String getItemName() { return itemName; }
        public String getBatchNo() { return batchNo; }
        public int getPurchasedQty() { return purchasedQty; }
        public int getAvailableQty() { return availableQty; }
        public int getReturnQty() { return returnQty; }
        public void setReturnQty(int returnQty) { this.returnQty = returnQty; }
        public BigDecimal getRate() { return rate; }
        public BigDecimal getTaxPercent() { return taxPercent; }
        public BigDecimal getTaxAmount() { return taxAmount; }
        public BigDecimal getNetAmount() { return netAmount; }
    }
}
