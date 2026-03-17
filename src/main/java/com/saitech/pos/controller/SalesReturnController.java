package com.saitech.pos.controller;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.geometry.Insets;
import javafx.util.Callback;
import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

public class SalesReturnController implements Initializable {

    @FXML
    private TextField invoiceSearchField;
    @FXML
    private TableView<SaleItem> originalItemsTable;
    @FXML
    private TableColumn<SaleItem, String> itemNameCol;
    @FXML
    private TableColumn<SaleItem, String> batchCol;
    @FXML
    private TableColumn<SaleItem, Integer> qtyCol;
    @FXML
    private TableColumn<SaleItem, BigDecimal> mrpCol;
    @FXML
    private TableColumn<SaleItem, Void> actionCol;

    @FXML
    private TableView<SaleReturnItem> returnItemsTable;
    @FXML
    private TableColumn<SaleReturnItem, String> retItemNameCol;
    @FXML
    private TableColumn<SaleReturnItem, String> retBatchCol;
    @FXML
    private TableColumn<SaleReturnItem, Integer> retQtyCol;
    @FXML
    private TableColumn<SaleReturnItem, BigDecimal> retMrpCol;
    @FXML
    private TableColumn<SaleReturnItem, BigDecimal> retNetCol;
    @FXML
    private TableColumn<SaleReturnItem, Void> retActionCol;

    @FXML
    private Label returnTotalLabel;
    @FXML
    private TextArea reasonField;
    @FXML
    private ProgressIndicator returnProgress;
    @FXML
    private Button processReturnBtn; // Added ID in FXML or need to handle disability manually

    private SaleDAO saleDAO = new SaleDAO();
    private SaleInvoice currentInvoice;
    private ObservableList<SaleItem> originalItems = FXCollections.observableArrayList();
    private ObservableList<SaleReturnItem> returnItems = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTables();
    }

    private void setupTables() {
        itemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        batchCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        qtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));  // Using mrp instead of rate

        retItemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        retBatchCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        retQtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        retMrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));  // Using mrp
        retNetCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));

        addButtonToTable();
        addRemoveButtonToTable();
    }

    private void addButtonToTable() {
        Callback<TableColumn<SaleItem, Void>, TableCell<SaleItem, Void>> cellFactory = new Callback<TableColumn<SaleItem, Void>, TableCell<SaleItem, Void>>() {
            @Override
            public TableCell<SaleItem, Void> call(final TableColumn<SaleItem, Void> param) {
                final TableCell<SaleItem, Void> cell = new TableCell<SaleItem, Void>() {
                    private final Button btn = new Button("Add");
                    {
                        btn.setOnAction((event) -> {
                            SaleItem item = getTableView().getItems().get(getIndex());
                            addToReturn(item);
                        });
                        btn.getStyleClass().add("action-button");
                        btn.setStyle("-fx-padding: 2 5; -fx-font-size: 11px;");
                    }

                    @Override
                    public void updateItem(Void item, boolean empty) {
                        super.updateItem(item, empty);
                        if (empty)
                            setGraphic(null);
                        else
                            setGraphic(btn);
                    }
                };
                return cell;
            }
        };
        actionCol.setCellFactory(cellFactory);
    }

    private void addRemoveButtonToTable() {
        Callback<TableColumn<SaleReturnItem, Void>, TableCell<SaleReturnItem, Void>> cellFactory = new Callback<TableColumn<SaleReturnItem, Void>, TableCell<SaleReturnItem, Void>>() {
            @Override
            public TableCell<SaleReturnItem, Void> call(final TableColumn<SaleReturnItem, Void> param) {
                final TableCell<SaleReturnItem, Void> cell = new TableCell<SaleReturnItem, Void>() {
                    private final Button btn = new Button("✖");
                    {
                        btn.setOnAction((event) -> {
                            SaleReturnItem item = getTableView().getItems().get(getIndex());
                            returnItems.remove(item);
                            calculateTotal();
                        });
                        btn.getStyleClass().add("action-button");
                        btn.setStyle("-fx-background-color: -color-danger; -fx-padding: 2 5;");
                    }

                    @Override
                    public void updateItem(Void item, boolean empty) {
                        super.updateItem(item, empty);
                        if (empty)
                            setGraphic(null);
                        else
                            setGraphic(btn);
                    }
                };
                return cell;
            }
        };
        retActionCol.setCellFactory(cellFactory);
    }

    private void addToReturn(SaleItem si) {
        int alreadyReturned = saleDAO.getAlreadyReturnedQuantity(si.getId());
        int currentInReturn = 0;
        
        // Find if already in the current return list
        SaleReturnItem existingRi = null;
        for (SaleReturnItem ri : returnItems) {
            if (ri.getSalesItemId() == si.getId()) {
                existingRi = ri;
                currentInReturn = ri.getQuantity();
                break;
            }
        }

        // Validate: alreadyReturned + currentInReturn + 1 <= purchasedQty
        if (alreadyReturned + currentInReturn + 1 > si.getQuantity()) {
            showAlert("Validation Error", "Cannot return more than purchased. \n" +
                    "Purchased: " + si.getQuantity() + "\n" +
                    "Already Returned: " + alreadyReturned + "\n" +
                    "Current Selection: " + currentInReturn);
            return;
        }

        if (existingRi != null) {
            existingRi.setQuantity(existingRi.getQuantity() + 1);
            // Re-calculate based on per-unit logic
            BigDecimal qty = new BigDecimal(existingRi.getQuantity());
            BigDecimal rate = existingRi.getMrp(); // MRP is used as rate here
            BigDecimal taxPercent = existingRi.getTaxPercent();
            
            BigDecimal taxable = rate.multiply(qty);
            BigDecimal taxTotal = taxable.multiply(taxPercent).divide(new BigDecimal(100), 2, java.math.RoundingMode.HALF_UP);
            BigDecimal halfTax = taxTotal.divide(new BigDecimal(2), 2, java.math.RoundingMode.HALF_UP);
            
            existingRi.setTaxAmount(taxTotal);
            existingRi.setCgstAmount(halfTax);
            existingRi.setSgstAmount(halfTax);
            existingRi.setNetAmount(taxable.add(taxTotal));
            
            returnItemsTable.refresh();
        } else {
            SaleReturnItem ri = new SaleReturnItem();
            ri.setSalesItemId(si.getId());
            ri.setItemId(si.getItemId());
            ri.setItemName(si.getItemName());
            ri.setBatchNo(si.getBatchNo());
            ri.setQuantity(1);
            ri.setMrp(si.getMrp());
            
            // Get original tax percent (default to 12 if missing, but SaleItem usually has it)
            BigDecimal taxPercent = si.getTaxPercent() != null ? si.getTaxPercent() : new BigDecimal("12.00");
            ri.setTaxPercent(taxPercent);
            
            BigDecimal taxable = ri.getMrp();
            BigDecimal taxTotal = taxable.multiply(taxPercent).divide(new BigDecimal(100), 2, java.math.RoundingMode.HALF_UP);
            BigDecimal halfTax = taxTotal.divide(new BigDecimal(2), 2, java.math.RoundingMode.HALF_UP);
            
            ri.setTaxAmount(taxTotal);
            ri.setCgstAmount(halfTax);
            ri.setSgstAmount(halfTax);
            ri.setNetAmount(taxable.add(taxTotal));
            
            returnItems.add(ri);
            returnItemsTable.setItems(returnItems);
        }
        calculateTotal();
    }

    private void calculateTotal() {
        BigDecimal total = returnItems.stream()
                .map(SaleReturnItem::getNetAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        returnTotalLabel.setText("Rs. " + String.format("%.2f", total));
    }

    public void loadInvoice(String invoiceNo) {
        invoiceSearchField.setText(invoiceNo);
        handleSearch();
    }

    @FXML
    private void handleSearch() {
        String query = invoiceSearchField.getText();
        if (query == null || query.isEmpty())
            return;

        setUIBusy(true);
        javafx.concurrent.Task<SaleInvoice> searchTask = new javafx.concurrent.Task<>() {
            @Override
            protected SaleInvoice call() throws Exception {
                // For simplicity, we search directly for invoice NO
                List<SaleInvoice> res = saleDAO.getInvoicesByDateRange(LocalDate.now().minusYears(1).atStartOfDay(),
                        LocalDate.now().atTime(23, 59));
                for (SaleInvoice inv : res) {
                    if (inv.getInvoiceNo().equalsIgnoreCase(query)) {
                        return saleDAO.getInvoiceById(inv.getId());
                    }
                }
                return null;
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                currentInvoice = getValue();
                if (currentInvoice != null) {
                    originalItems.setAll(currentInvoice.getItems());
                    originalItemsTable.setItems(originalItems);
                } else {
                    showAlert("Invoice not found", "No invoice with number " + query + " found.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                showAlert("Error", "Failed to search for invoice.");
            }
        };
        AppExecutor.runTask(searchTask);
    }

    @FXML
    private void handleClear() {
        returnItems.clear();
        calculateTotal();
        reasonField.clear();
    }

    @FXML
    private void handleSaveReturn() {
        if (returnItems.isEmpty()) {
            showAlert("No items", "Please add items to return.");
            return;
        }

        // Calculate if it's a partial return
        int totalOriginalQty = originalItems.stream().mapToInt(SaleItem::getQuantity).sum();
        int totalReturnQty = returnItems.stream().mapToInt(SaleReturnItem::getQuantity).sum();
        boolean isPartial = totalReturnQty < totalOriginalQty;

        SaleReturn sr = new SaleReturn();
        sr.setSalesId(currentInvoice.getId());
        sr.setSalesInvoiceNo(currentInvoice.getInvoiceNo());
        String returnNo = "RET-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        sr.setReturnNo(returnNo);
        sr.setReason(reasonField.getText());
        sr.setItems(new ArrayList<>(returnItems));
        
        BigDecimal totalAmount = returnItems.stream().map(ri -> ri.getMrp().multiply(new BigDecimal(ri.getQuantity()))).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalTax = returnItems.stream().map(SaleReturnItem::getTaxAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCgst = returnItems.stream().map(SaleReturnItem::getCgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalSgst = returnItems.stream().map(SaleReturnItem::getSgstAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal netAmount = returnItems.stream().map(SaleReturnItem::getNetAmount).reduce(BigDecimal.ZERO, BigDecimal::add);

        sr.setTotalAmount(totalAmount);
        sr.setTaxAmount(totalTax);
        sr.setCgstAmount(totalCgst);
        sr.setSgstAmount(totalSgst);
        sr.setNetAmount(netAmount);

        setUIBusy(true);
        javafx.concurrent.Task<Boolean> saveTask = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() throws Exception {
                return saleDAO.saveReturn(sr, isPartial);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                if (getValue()) {
                    // Store a local copy to print
                    SaleReturn printedReturn = sr;
                    printedReturn.setReturnDate(java.time.LocalDateTime.now());
                    
                    handleClear();
                    originalItems.clear();
                    invoiceSearchField.clear();
                    showAlert("Success", "Sales return processed successfully.");
                    
                    // Print Credit Note
                    printCreditNote(printedReturn, currentInvoice.getCustomerName());
                } else {
                    showAlert("Error", "Could not process return.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                showAlert("Error", "Failed to save return.");
            }
        };
        AppExecutor.runTask(saveTask);
    }

    private void printCreditNote(SaleReturn sr, String customerName) {
        try {
            javafx.stage.Stage previewStage = new javafx.stage.Stage();
            previewStage.setTitle("Print Preview - Credit Note");
            previewStage.initModality(javafx.stage.Modality.WINDOW_MODAL);
            previewStage.initOwner(invoiceSearchField.getScene().getWindow());

            // Use comprehensive utility to create the UI layout
            VBox previewContent = (VBox) com.saitech.pos.util.PrinterUtil.createCreditNoteContent(sr, customerName);

            ScrollPane scrollPane = new ScrollPane(previewContent);
            scrollPane.setFitToWidth(true);
            scrollPane.setStyle("-fx-background-color: white;");
            scrollPane.setPrefViewportWidth(400);
            scrollPane.setPrefViewportHeight(600);

            Button printButton = new Button("🖨️ Print Credit Note");
            printButton.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
            printButton.setOnAction(e -> {
                com.saitech.pos.util.PrinterUtil.printCreditNote(sr, customerName);
                previewStage.close();
            });

            Button closeButton = new Button("Close");
            closeButton.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
            closeButton.setOnAction(e -> previewStage.close());

            HBox buttonBar = new HBox(15, printButton, closeButton);
            buttonBar.setAlignment(javafx.geometry.Pos.CENTER);
            buttonBar.setPadding(new Insets(10));
            buttonBar.setStyle("-fx-background-color: #f5f5f5;");

            VBox root = new VBox(0, scrollPane, buttonBar);
            javafx.scene.Scene scene = new javafx.scene.Scene(root, 450, 700);
            previewStage.setScene(scene);
            previewStage.showAndWait();
        } catch (Exception e) {
            e.printStackTrace();
            showAlert("Error", "Could not load Credit Note preview.");
        }
    }

    private void setUIBusy(boolean busy) {
        if (returnProgress != null) returnProgress.setVisible(busy);
        if (processReturnBtn != null) processReturnBtn.setDisable(busy);
        invoiceSearchField.setDisable(busy);
        originalItemsTable.setDisable(busy);
        returnItemsTable.setDisable(busy);
        reasonField.setDisable(busy);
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
}