package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.Vendor;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import javafx.concurrent.Task;
import javafx.application.Platform;
import org.controlsfx.control.textfield.TextFields;
import javafx.beans.property.SimpleStringProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.geometry.Insets;
import javafx.geometry.Pos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.ResourceBundle;

public class PurchaseController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(PurchaseController.class);

    @FXML
    private ComboBox<Vendor> vendorComboBox;
    @FXML
    private TextField invoiceNoField;
    @FXML
    private DatePicker invoiceDatePicker;
    @FXML
    private Label subtotalLabel;
    @FXML
    private Label taxLabel;
    @FXML
    private Label netTotalLabel;
    @FXML
    private ProgressIndicator purchaseProgress;
    @FXML
    private Button savePurchaseBtn;

    @FXML
    private TextField itemSearchField;
    @FXML
    private TextField batchField;
    @FXML
    private DatePicker expiryDatePicker;
    @FXML
    private TextField qtyField;
    @FXML
    private TextField freeQtyField;
    @FXML
    private TextField rateField;
    @FXML
    private TextField mrpField;
    @FXML
    private TextField discountPercentField;
    @FXML
    private TextField taxField;

    @FXML
    public TableView<PurchaseItem> purchaseTable;
    @FXML
    private TableColumn<PurchaseItem, String> itemNameCol;
    @FXML
    private TableColumn<PurchaseItem, String> batchCol;
    @FXML
    private TableColumn<PurchaseItem, String> expiryCol;
    @FXML
    private TableColumn<PurchaseItem, Integer> qtyCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> rateCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> mrpCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> taxAmtCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> netCol;
    @FXML
    private TableColumn<PurchaseItem, Integer> freeQtyCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> discCol;
    @FXML
    private TableColumn<PurchaseItem, Void> actionCol;
    @FXML
    private TabPane procurementTabPane;

    private ItemDAO itemDAO = new ItemDAO();
    private VendorDAO vendorDAO = new VendorDAO();
    private PurchaseDAO purchaseDAO = new PurchaseDAO();
    public ObservableList<PurchaseItem> purchaseItems = FXCollections.observableArrayList();
    private Item selectedItem = null;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        loadVendors();
        setupAutoCompletion();
        setupVendorComboBox();

        // Initialize with a new purchase
        newPurchase();
    }

    // Procurement Handlers
    @FXML
    private void handlePurchaseOrder() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/shortage.fxml"));
            VBox page = loader.load();
            Stage stage = new Stage();
            stage.setTitle("Shortage / Purchase Order Planning");
            stage.initModality(Modality.WINDOW_MODAL);
            stage.initOwner(purchaseTable.getScene().getWindow());
            stage.setScene(new Scene(page));
            stage.show();
        } catch (Exception e) {
            logger.error("Error opening Shortage UI", e);
            showAlert("Error", "Could not open Shortage management: " + e.getMessage());
        }
    }

    @FXML
    private void handlePurchaseReturn() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/purchase_return.fxml"));
            Parent page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Purchase Return / Debit Note");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(purchaseTable.getScene().getWindow());
            Scene scene = new Scene(page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Purchase Return", e);
            showAlert("Error", "Could not open Purchase Return: " + e.getMessage());
        }
    }

    @FXML
    private void handleDebitNote() {
        handlePurchaseReturn();
    }

    @FXML
    private void handleInvoiceRegister() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/purchase_invoice_history.fxml"));
            Parent page = loader.load();
            contentAreaLoad(page);
        } catch (Exception e) {
            logger.error("Error opening Invoice Register", e);
            showAlert("Error", "Could not open Invoice Register: " + e.getMessage());
        }
    }

    @FXML
    private void handleReturnRegister() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/purchase_return_history.fxml"));
            Parent page = loader.load();
            contentAreaLoad(page);
        } catch (Exception e) {
            logger.error("Error opening Return Register", e);
            showAlert("Error", "Could not open Return Register: " + e.getMessage());
        }
    }

    @FXML
    private void handleOrderRegister() {
        handleInvoiceRegister();
    }

    @FXML
    private void handleVendorPayment() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/vendor_payment.fxml"));
            Parent page = loader.load();
            Stage stage = new Stage();
            stage.setTitle("Vendor Payment");
            stage.initModality(Modality.WINDOW_MODAL);
            stage.initOwner(purchaseTable.getScene().getWindow());
            stage.setScene(new Scene(page));
            stage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Vendor Payment", e);
            showAlert("Error", "Could not open Vendor Payment: " + e.getMessage());
        }
    }

    @FXML
    private void handleVendorMaster() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/vendor.fxml"));
            Parent page = loader.load();
            contentAreaLoad(page);
        } catch (Exception e) {
            logger.error("Error opening Vendor Master", e);
            showAlert("Error", "Could not open Vendor Master: " + e.getMessage());
        }
    }

    private void contentAreaLoad(Parent page) {
        // Find the StackPane that holds the content. 
        // In this application's architecture (MainController), the content is in 'contentArea'
        // But here we are already inside a view. We need to find the parent container or 
        // use a modal if it's simpler. However, the requirement is "functional".
        // Let's use a Modal for now to be safe, as we don't have direct access to MainController's StackPane.

        Stage stage = new Stage();
        stage.initModality(Modality.WINDOW_MODAL);
        stage.initOwner(purchaseTable.getScene().getWindow());
        Scene scene = new Scene(page);
        stage.setScene(scene);
        stage.show();
    }

    private void setupTable() {
        purchaseTable.setItems(purchaseItems);

        // Table Columns Mapping
        itemNameCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getItemName() != null ?
                        cellData.getValue().getItemName() : ""));
        
        itemNameCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    PurchaseItem pi = getTableView().getItems().get(getIndex());
                    VBox vBox = new VBox(2);
                    vBox.setAlignment(Pos.CENTER_LEFT);
                    vBox.setPadding(new Insets(2, 5, 2, 5));
                    Label nameLbl = new Label(pi.getItemName());
                    nameLbl.setStyle("-fx-font-weight: bold;");
                    Label genericLbl = new Label(pi.getGenericName());
                    genericLbl.setStyle("-fx-font-size: 10px; -fx-text-fill: gray; -fx-font-style: italic;");
                    
                    if (pi.getGenericName() != null && !pi.getGenericName().isEmpty()) {
                        vBox.getChildren().addAll(nameLbl, genericLbl);
                    } else {
                        vBox.getChildren().add(nameLbl);
                    }
                    setGraphic(vBox);
                }
            }
        });

        batchCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));

        expiryCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getExpiryDate() != null ?
                        cellData.getValue().getExpiryDate().toString() : ""));

        qtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        freeQtyCol.setCellValueFactory(new PropertyValueFactory<>("freeQuantity"));
        rateCol.setCellValueFactory(new PropertyValueFactory<>("purchaseRate"));
        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        discCol.setCellValueFactory(new PropertyValueFactory<>("discountPercent"));
        taxAmtCol.setCellValueFactory(new PropertyValueFactory<>("taxAmount"));
        netCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));

        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button deleteBtn = new Button("✖");
            {
                deleteBtn.setStyle(
                        "-fx-background-color: #EF4444; -fx-text-fill: white; -fx-padding: 3 8; -fx-cursor: hand;");
                deleteBtn.setOnAction(evt -> {
                    PurchaseItem item = getTableView().getItems().get(getIndex());
                    purchaseItems.remove(item);
                    updateTotals();
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : deleteBtn);
            }
        });
    }

    private void loadVendors() {
        Task<java.util.List<Vendor>> loadTask = new Task<>() {
            @Override
            protected java.util.List<Vendor> call() throws Exception {
                return vendorDAO.getAllVendors();
            }

            @Override
            protected void succeeded() {
                vendorComboBox.setItems(FXCollections.observableArrayList(getValue()));
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void setupVendorComboBox() {
        vendorComboBox.setConverter(new StringConverter<Vendor>() {
            @Override
            public String toString(Vendor v) {
                return v == null ? "" : v.getName();
            }

            @Override
            public Vendor fromString(String string) {
                return null;
            }
        });
    }

    private void setupAutoCompletion() {
        invoiceDatePicker.setValue(LocalDate.now());

        // Basic auto-complete logic
        org.controlsfx.control.textfield.AutoCompletionBinding<String> binding = TextFields
                .bindAutoCompletion(itemSearchField, param -> {
                    return itemDAO.searchItems(param.getUserText()).stream()
                            .map(item -> item.getName() + 
                                (item.getGenericName() != null && !item.getGenericName().isEmpty() ? " [" + item.getGenericName() + "]" : "") + 
                                " (" + item.getBarcode() + ")")
                            .collect(java.util.stream.Collectors.toList());
                });

        // Trigger item selection when a suggestion is clicked
        binding.setOnAutoCompleted(event -> handleItemSelection());

        // Also trigger when user presses Enter
        itemSearchField.setOnAction(event -> handleItemSelection());
    }

    @FXML
    private void handleNewVendor() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/vendor_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Add New Vendor");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(vendorComboBox.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets()
                    .add(Objects.requireNonNull(getClass().getResource("/css/style.css")).toExternalForm());
            dialogStage.setScene(scene);

            VendorFormController controller = loader.getController();
            dialogStage.showAndWait();

            if (controller.isSaveClicked()) {
                loadVendors();
            }
        } catch (Exception e) {
            logger.error("Error opening Vendor Form", e);
            showAlert("Error", "Could not open form: " + e.getMessage());
        }
    }

    private void handleItemSelection() {
        String input = itemSearchField.getText();
        if (input == null || input.isEmpty())
            return;

        setUIBusy(true);

        Task<Item> lookupTask = new Task<>() {
            private java.util.List<Item> multipleItemsResult = null;

            @Override
            protected Item call() throws Exception {
                // Try barcode first
                if (input.contains("(") && input.endsWith(")")) {
                    String barcode = input.substring(input.lastIndexOf("(") + 1, input.lastIndexOf(")"));
                    Item item = itemDAO.findByBarcode(barcode);
                    if (item != null) return item;
                }

                Item item = itemDAO.findByBarcode(input);
                if (item != null) return item;

                java.util.List<Item> items = itemDAO.searchItems(input);
                if (items.isEmpty()) return null;
                if (items.size() == 1) return items.get(0);

                multipleItemsResult = items;
                return null;
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                Item item = getValue();
                if (item != null) {
                    onItemSelected(item);
                } else if (multipleItemsResult != null) {
                    showItemSelectionDialog(multipleItemsResult);
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error looking up item", getException());
            }
        };
        AppExecutor.runTask(lookupTask);
    }

    private void onItemSelected(Item item) {
        this.selectedItem = item;
        itemSearchField.setText(item.getName() + " (" + item.getBarcode() + ")");
        rateField.setText(item.getPurchaseRate() != null ? item.getPurchaseRate().toString() : "0.00");
        mrpField.setText(item.getMrp() != null ? item.getMrp().toString() : "0.00");
        taxField.setText(item.getTaxPercentage() != null ? item.getTaxPercentage().toString() : "0");
        batchField.requestFocus();
    }

    private void showItemSelectionDialog(java.util.List<Item> items) {
        ChoiceDialog<Item> dialog = new ChoiceDialog<>(items.get(0), items);
        dialog.setTitle("Select Item");
        dialog.setHeaderText("Multiple items found");
        dialog.setContentText("Choose the item:");

        Optional<Item> result = dialog.showAndWait();
        result.ifPresent(this::onItemSelected);
    }

    @FXML
    public void addPurchaseItem() {
        try {
            // Validate inputs
            if (selectedItem == null) {
                showAlert("Validation Error", "Please select an item first");
                return;
            }

            if (batchField.getText().trim().isEmpty()) {
                showAlert("Validation Error", "Please enter batch number");
                return;
            }

            if (expiryDatePicker.getValue() == null) {
                showAlert("Validation Error", "Please select expiry date");
                return;
            }

            if (qtyField.getText().trim().isEmpty()) {
                showAlert("Validation Error", "Please enter quantity");
                return;
            }

            if (rateField.getText().trim().isEmpty()) {
                showAlert("Validation Error", "Please enter purchase rate");
                return;
            }

            PurchaseItem pi = new PurchaseItem();
            pi.setItemId(selectedItem.getId());
            pi.setItemName(selectedItem.getName());
            pi.setGenericName(selectedItem.getGenericName());
            pi.setBatchNo(batchField.getText().trim());
            pi.setExpiryDate(expiryDatePicker.getValue());
            pi.setQuantity(Integer.parseInt(qtyField.getText().trim()));
            pi.setFreeQuantity(parseSafeInt(freeQtyField.getText()));
            pi.setPurchaseRate(new BigDecimal(rateField.getText().trim()));

            if (!mrpField.getText().trim().isEmpty()) {
                pi.setMrp(new BigDecimal(mrpField.getText().trim()));
            } else {
                pi.setMrp(pi.getPurchaseRate());
            }

            pi.setTaxPercent(new BigDecimal(taxField.getText().trim().isEmpty() ? "0" : taxField.getText().trim()));
            pi.setDiscountPercent(parseSafeBigDecimal(discountPercentField.getText()));

            // Calculation: base = qty × rate (free qty doesn't affect cost)
            BigDecimal baseAmount = pi.getPurchaseRate().multiply(new BigDecimal(pi.getQuantity()));
            // Discount
            BigDecimal discAmt = baseAmount.multiply(pi.getDiscountPercent()).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            pi.setDiscountAmount(discAmt);
            BigDecimal afterDiscount = baseAmount.subtract(discAmt);
            // Tax on discounted amount
            BigDecimal taxAmt = afterDiscount.multiply(pi.getTaxPercent()).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            pi.setTaxAmount(taxAmt);

            BigDecimal net = afterDiscount.add(taxAmt);
            pi.setNetAmount(net);

            purchaseItems.add(pi);
            updateTotals();

            // Clear form
            clearItemForm();

        } catch (NumberFormatException e) {
            showAlert("Validation Error", "Please enter valid numbers in quantity, rate and MRP fields");
        } catch (Exception e) {
            logger.error("Error adding purchase item", e);
            showAlert("Error", "Error adding item: " + e.getMessage());
        }
    }

    private void clearItemForm() {
        itemSearchField.clear();
        batchField.clear();
        expiryDatePicker.setValue(null);
        qtyField.clear();
        freeQtyField.clear();
        rateField.clear();
        mrpField.clear();
        discountPercentField.clear();
        taxField.clear();
        selectedItem = null;
        itemSearchField.requestFocus();
    }

    private int parseSafeInt(String text) {
        if (text == null || text.trim().isEmpty()) return 0;
        try { return Integer.parseInt(text.trim()); } catch (NumberFormatException e) { return 0; }
    }

    private BigDecimal parseSafeBigDecimal(String text) {
        if (text == null || text.trim().isEmpty()) return BigDecimal.ZERO;
        try { return new BigDecimal(text.trim()); } catch (NumberFormatException e) { return BigDecimal.ZERO; }
    }

    private void updateTotals() {
        BigDecimal subTotal = purchaseItems.stream()
                .map(pi -> pi.getPurchaseRate().multiply(new BigDecimal(pi.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalDiscount = purchaseItems.stream()
                .map(pi -> pi.getDiscountAmount() != null ? pi.getDiscountAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalTax = purchaseItems.stream()
                .map(PurchaseItem::getTaxAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal netTotal = subTotal.subtract(totalDiscount).add(totalTax);

        subtotalLabel.setText("Rs. " + subTotal.setScale(2, RoundingMode.HALF_UP).toString());
        taxLabel.setText("Rs. " + totalTax.setScale(2, RoundingMode.HALF_UP).toString());
        netTotalLabel.setText("Rs. " + netTotal.setScale(2, RoundingMode.HALF_UP).toString());
    }

    @FXML
    private void savePurchase() {
        if (purchaseItems.isEmpty()) {
            showAlert("Validation Error", "No items in purchase invoice.");
            return;
        }

        if (vendorComboBox.getValue() == null) {
            showAlert("Validation Error", "Please select a vendor.");
            return;
        }

        setUIBusy(true);

        Task<Integer> saveTask = new Task<>() {
            @Override
            protected Integer call() throws Exception {
                com.saitech.pos.model.PurchaseInvoice invoice = new com.saitech.pos.model.PurchaseInvoice();
                invoice.setInvoiceNo(invoiceNoField.getText());
                invoice.setInvoiceDate(invoiceDatePicker.getValue());
                invoice.setPaymentMode("Cash");
                invoice.setPaymentStatus("Paid");

                Vendor selectedVendor = vendorComboBox.getValue();
                invoice.setVendorId(selectedVendor.getId());
                invoice.setVendorName(selectedVendor.getName());
                invoice.setItems(new java.util.ArrayList<>(purchaseItems));

                BigDecimal total = purchaseItems.stream()
                        .map(pi -> pi.getPurchaseRate().multiply(new BigDecimal(pi.getQuantity())))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal totalDiscount = purchaseItems.stream()
                        .map(pi -> pi.getDiscountAmount() != null ? pi.getDiscountAmount() : BigDecimal.ZERO)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal totalTax = purchaseItems.stream()
                        .map(PurchaseItem::getTaxAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

                invoice.setTotalAmount(total);
                invoice.setTaxAmount(totalTax);
                invoice.setDiscountPercent(BigDecimal.ZERO);
                invoice.setDiscountAmount(totalDiscount);
                invoice.setNetAmount(total.subtract(totalDiscount).add(totalTax));

                return purchaseDAO.savePurchase(invoice);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                int result = getValue();
                if (result > 0) {
                    showAlert("Success", "Purchase Invoice saved & stock updated!");
                    newPurchase();
                } else {
                    showAlert("Error", "Error occurred while saving Purchase Invoice.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error saving purchase", getException());
                showAlert("Error", "Failed to save purchase: " + getException().getMessage());
            }
        };
        AppExecutor.runTask(saveTask);
    }

    private void setUIBusy(boolean busy) {
        if (purchaseProgress != null) purchaseProgress.setVisible(busy);
        if (savePurchaseBtn != null) savePurchaseBtn.setDisable(busy);
        itemSearchField.setDisable(busy);
    }

    @FXML
    private void newPurchase() {
        purchaseItems.clear();
        updateTotals();
        invoiceNoField.setText("");
        vendorComboBox.getSelectionModel().clearSelection();
        invoiceDatePicker.setValue(LocalDate.now());
        clearItemForm();
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}