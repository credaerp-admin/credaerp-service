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
import java.util.ArrayList;
import java.util.ResourceBundle;

public class SalesReturnController implements Initializable {

    @FXML
    private TextField invoiceSearchField;
    @FXML
    private Button searchInvoiceBtn;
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
    @FXML
    private Button addSelectedReturnItemBtn;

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
        enableRowDoubleClickAdd();
        bindSelectionActions();
    }

    private void bindSelectionActions() {
        if (addSelectedReturnItemBtn != null) {
            addSelectedReturnItemBtn.disableProperty().bind(originalItemsTable.getSelectionModel()
                    .selectedItemProperty().isNull());
        }
    }

    private void enableRowDoubleClickAdd() {
        originalItemsTable.setRowFactory(tableView -> {
            TableRow<SaleItem> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    addToReturn(row.getItem());
                }
            });
            return row;
        });
    }

    private void addButtonToTable() {
        Callback<TableColumn<SaleItem, Void>, TableCell<SaleItem, Void>> cellFactory = new Callback<TableColumn<SaleItem, Void>, TableCell<SaleItem, Void>>() {
            @Override
            public TableCell<SaleItem, Void> call(final TableColumn<SaleItem, Void> param) {
                final TableCell<SaleItem, Void> cell = new TableCell<SaleItem, Void>() {
                    private final Button btn = new Button("Add");
                    {
                        btn.setId("addReturnItemBtn");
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
                        btn.setId("removeReturnItemBtn");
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

        int newQty = currentInReturn + 1;
        SaleReturnItem recalculatedItem = buildReturnItem(si, newQty);

        if (existingRi != null) {
            existingRi.setQuantity(recalculatedItem.getQuantity());
            existingRi.setMrp(recalculatedItem.getMrp());
            existingRi.setTaxPercent(recalculatedItem.getTaxPercent());
            existingRi.setTaxAmount(recalculatedItem.getTaxAmount());
            existingRi.setCgstAmount(recalculatedItem.getCgstAmount());
            existingRi.setSgstAmount(recalculatedItem.getSgstAmount());
            existingRi.setNetAmount(recalculatedItem.getNetAmount());
            returnItemsTable.refresh();
        } else {
            returnItems.add(recalculatedItem);
            returnItemsTable.setItems(returnItems);
        }
        calculateTotal();
    }

    static SaleReturnItem buildReturnItem(SaleItem originalItem, int quantity) {
        if (originalItem == null) {
            throw new IllegalArgumentException("Original sale item is required.");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("Return quantity must be greater than zero.");
        }

        BigDecimal originalQty = BigDecimal.valueOf(Math.max(originalItem.getQuantity(), 1));
        SaleReturnItem returnItem = new SaleReturnItem();
        returnItem.setSalesItemId(originalItem.getId());
        returnItem.setItemId(originalItem.getItemId());
        returnItem.setItemName(originalItem.getItemName());
        returnItem.setBatchNo(originalItem.getBatchNo());
        returnItem.setQuantity(quantity);
        returnItem.setMrp(zero(originalItem.getMrp()));
        returnItem.setTaxPercent(zero(originalItem.getTaxPercent()));
        BigDecimal cgstAmount = scaleLineComponent(originalItem.getCgstAmount(), quantity, originalQty);
        BigDecimal sgstAmount = scaleLineComponent(originalItem.getSgstAmount(), quantity, originalQty);
        returnItem.setCgstAmount(cgstAmount);
        returnItem.setSgstAmount(sgstAmount);
        returnItem.setTaxAmount(cgstAmount.add(sgstAmount));
        returnItem.setNetAmount(scaleLineComponent(originalItem.getNetAmount(), quantity, originalQty));
        return returnItem;
    }

    private static BigDecimal scaleLineComponent(BigDecimal lineAmount, int quantity, BigDecimal originalQty) {
        return zero(lineAmount)
                .multiply(BigDecimal.valueOf(quantity))
                .divide(originalQty, 2, java.math.RoundingMode.HALF_UP);
    }

    private static BigDecimal zero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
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
        String query = invoiceSearchField.getText() != null ? invoiceSearchField.getText().trim() : "";
        if (query.isEmpty())
            return;
        invoiceSearchField.setText(query);

        setUIBusy(true);
        javafx.concurrent.Task<SaleInvoice> searchTask = new javafx.concurrent.Task<>() {
            @Override
            protected SaleInvoice call() throws Exception {
                return saleDAO.getInvoiceByNo(query);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                currentInvoice = getValue();
                if (currentInvoice != null) {
                    if ("Cancelled".equalsIgnoreCase(currentInvoice.getStatus())) {
                        currentInvoice = null;
                        originalItems.clear();
                        returnItems.clear();
                        showAlert("Invalid Invoice", "Cancelled invoices cannot be returned.");
                        return;
                    }
                    if ("Returned".equalsIgnoreCase(currentInvoice.getStatus())) {
                        currentInvoice = null;
                        originalItems.clear();
                        returnItems.clear();
                        showAlert("Invalid Invoice", "This invoice has already been fully returned.");
                        return;
                    }
                    originalItems.setAll(currentInvoice.getItems());
                    originalItemsTable.setItems(originalItems);
                    returnItems.clear();
                    returnItemsTable.setItems(returnItems);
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
        currentInvoice = null;
        originalItems.clear();
        returnItems.clear();
        originalItemsTable.setItems(originalItems);
        returnItemsTable.setItems(returnItems);
        calculateTotal();
        reasonField.clear();
    }

    @FXML
    private void handleAddSelectedItem() {
        SaleItem selectedItem = originalItemsTable != null ? originalItemsTable.getSelectionModel().getSelectedItem() : null;
        if (selectedItem == null) {
            showAlert("No item selected", "Please select an item to return.");
            return;
        }
        addToReturn(selectedItem);
    }

    @FXML
    private void handleSaveReturn() {
        if (currentInvoice == null) {
            showAlert("No invoice selected", "Please search and select a valid invoice first.");
            return;
        }
        if (returnItems.isEmpty()) {
            showAlert("No items", "Please add items to return.");
            return;
        }
        if (reasonField.getText() == null || reasonField.getText().trim().isEmpty()) {
            showAlert("Reason required", "Please capture a return reason for audit and customer service tracking.");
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
        sr.setReason(reasonField.getText().trim());
        sr.setItems(new ArrayList<>(returnItems));
        
        BigDecimal totalAmount = returnItems.stream()
                .map(ri -> ri.getNetAmount().subtract(ri.getTaxAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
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
                    String customerName = currentInvoice != null ? currentInvoice.getCustomerName() : "Walk-in Customer";
                    
                    handleClear();
                    invoiceSearchField.clear();
                    showAlert("Success", "Sales return processed successfully.");
                    
                    if (printedReturn.getRedeemableAmount() != null
                            && printedReturn.getRedeemableAmount().compareTo(BigDecimal.ZERO) > 0) {
                        printCreditNote(printedReturn, customerName);
                    }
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
        if (searchInvoiceBtn != null) searchInvoiceBtn.setDisable(busy);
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
