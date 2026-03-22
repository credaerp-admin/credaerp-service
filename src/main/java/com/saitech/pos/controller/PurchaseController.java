package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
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
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import javafx.concurrent.Task;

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
import java.util.Optional;
import java.util.ResourceBundle;

public class PurchaseController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(PurchaseController.class);

    @FXML
    private ComboBox<Vendor> vendorComboBox;
    @FXML
    private ComboBox<String> paymentModeComboBox;
    @FXML
    private ComboBox<String> paymentStatusComboBox;
    @FXML
    private TextField invoiceNoField;
    @FXML
    private DatePicker invoiceDatePicker;
    @FXML
    private Label subtotalLabel;
    @FXML
    private Label taxLabel;
    @FXML
    private ProgressIndicator purchaseProgress;
    @FXML
    private Label netTotalLabel;
    @FXML
    private HBox partialPaymentHBox;
    @FXML
    private TextField paidAmountField;
    @FXML
    private Label balanceAmountLabel;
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
    private TextField vendorMrpDiscountField;
    @FXML
    private TextField cgstPercentField;
    @FXML
    private TextField sgstPercentField;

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
    private TableColumn<PurchaseItem, BigDecimal> cgstCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> sgstCol;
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
        
        paymentModeComboBox.setItems(FXCollections.observableArrayList("Cash", "Card", "UPI", "Bank Transfer", "Credit"));
        paymentModeComboBox.getSelectionModel().selectFirst();
        
        paymentStatusComboBox.setItems(FXCollections.observableArrayList("Paid", "Pending", "Partial"));
        paymentStatusComboBox.getSelectionModel().selectFirst();
        
        paymentStatusComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            togglePartialPaymentFields(newVal);
        });

        paidAmountField.textProperty().addListener((obs, oldVal, newVal) -> {
            calculateBalance();
        });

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
            stage.setTitle("Shortage / Procurement Planning");
            stage.initModality(Modality.WINDOW_MODAL);
            stage.initOwner(purchaseTable.getScene().getWindow());
            stage.setScene(UiUtil.createStyledScene(getClass(), page));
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
            dialogStage.setTitle("Procurement Return / Debit Note");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(purchaseTable.getScene().getWindow());
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Purchase Return", e);
            showAlert("Error", "Could not open Procurement Return: " + e.getMessage());
        }
    }

    @FXML
    private void handleDebitNote() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/debit_note.fxml"));
            Parent page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Debit Note");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(purchaseTable.getScene().getWindow());
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Debit Note", e);
            showAlert("Error", "Could not open Debit Note: " + e.getMessage());
        }
    }

    @FXML
    private void handleInvoiceRegister() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/purchase_invoice_history.fxml"));
            Parent page = loader.load();
            contentAreaLoad("Procurement Invoice Register", page);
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
            contentAreaLoad("Procurement Adjustment Register", page);
        } catch (Exception e) {
            logger.error("Error opening Return Register", e);
            showAlert("Error", "Could not open Return Register: " + e.getMessage());
        }
    }

    @FXML
    private void handleOrderRegister() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/purchase_order_history.fxml"));
            Parent page = loader.load();
            contentAreaLoad("Procurement Order Register", page);
        } catch (Exception e) {
            logger.error("Error opening Order Register", e);
            showAlert("Error", "Could not open Order Register: " + e.getMessage());
        }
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
            stage.setScene(UiUtil.createStyledScene(getClass(), page));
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
            contentAreaLoad("Vendor Master", page);
        } catch (Exception e) {
            logger.error("Error opening Vendor Master", e);
            showAlert("Error", "Could not open Vendor Master: " + e.getMessage());
        }
    }

    private void contentAreaLoad(String title, Parent page) {
        Stage stage = new Stage();
        stage.initModality(Modality.WINDOW_MODAL);
        stage.initOwner(purchaseTable.getScene().getWindow());
        stage.setTitle(title);
        Scene scene = UiUtil.createStyledScene(getClass(), page);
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

        batchCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty(cellData.getValue().getBatchNo()));

        expiryCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getExpiryDate() != null ?
                        cellData.getValue().getExpiryDate().toString() : ""));

        qtyCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getQuantity()));
        freeQtyCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getFreeQuantity()));
        rateCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getPurchaseRate()));
        mrpCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getMrp()));
        discCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getDiscountPercent()));
        cgstCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getCgstAmount()));
        sgstCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getSgstAmount()));
        netCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getNetAmount()));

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
                            .map(item -> {
                                StringBuilder sb = new StringBuilder(item.getName());
                                String generic = item.getGenericName();
                                if (generic != null && !generic.trim().isEmpty()) {
                                    sb.append(" [").append(generic.trim()).append("]");
                                }
                                String barcode = item.getBarcode();
                                if (barcode != null && !barcode.trim().isEmpty()) {
                                    sb.append(" (").append(barcode.trim()).append(")");
                                }
                                return sb.toString();
                            })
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
            Scene scene = UiUtil.createStyledScene(getClass(), page);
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
        String halfTax = item.getTaxPercentage() != null ? item.getTaxPercentage().divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP).toString() : "0";
        cgstPercentField.setText(halfTax);
        sgstPercentField.setText(halfTax);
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

            int quantity = parseRequiredPositiveInt(qtyField.getText(), "Quantity");
            int freeQuantity = parseOptionalNonNegativeInt(freeQtyField.getText(), "Free quantity");
            BigDecimal mrp = mrpField.getText().trim().isEmpty()
                    ? BigDecimal.ZERO
                    : parseOptionalNonNegativeBigDecimal(mrpField.getText(), "MRP");
            BigDecimal vendorMrpDiscount = parseOptionalPercent(vendorMrpDiscountField.getText(), "Vendor MRP discount");
            BigDecimal purchaseRate = resolvePurchaseRate(rateField.getText(), mrp, vendorMrpDiscount);
            if (mrp.compareTo(BigDecimal.ZERO) <= 0) {
                mrp = purchaseRate;
            }
            BigDecimal discountPercent = parseOptionalPercent(discountPercentField.getText(), "Discount percent");
            BigDecimal cgstPct = parseOptionalNonNegativeBigDecimal(cgstPercentField.getText(), "CGST percent");
            BigDecimal sgstPct = parseOptionalNonNegativeBigDecimal(sgstPercentField.getText(), "SGST percent");

            if (expiryDatePicker.getValue().isBefore(invoiceDatePicker.getValue())) {
                showAlert("Validation Error", "Expiry date cannot be earlier than the invoice date.");
                return;
            }

            PurchaseItem pi = new PurchaseItem();
            pi.setItemId(selectedItem.getId());
            pi.setItemName(selectedItem.getName());
            pi.setGenericName(selectedItem.getGenericName());
            pi.setBatchNo(batchField.getText().trim());
            pi.setExpiryDate(expiryDatePicker.getValue());
            pi.setQuantity(quantity);
            pi.setFreeQuantity(freeQuantity);
            pi.setPurchaseRate(purchaseRate);
            pi.setMrp(mrp);
            pi.setTaxPercent(cgstPct.add(sgstPct));
            pi.setDiscountPercent(discountPercent);

            // Calculation: base = qty × rate (free qty doesn't affect cost)
            BigDecimal baseAmount = pi.getPurchaseRate().multiply(new BigDecimal(pi.getQuantity()));
            // Discount
            BigDecimal discAmt = baseAmount.multiply(pi.getDiscountPercent()).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            pi.setDiscountAmount(discAmt);
            BigDecimal afterDiscount = baseAmount.subtract(discAmt);
            
            // Tax on discounted amount
            BigDecimal cgstAmt = afterDiscount.multiply(cgstPct).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            BigDecimal sgstAmt = afterDiscount.multiply(sgstPct).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
            
            pi.setCgstAmount(cgstAmt);
            pi.setSgstAmount(sgstAmt);
            BigDecimal taxAmt = cgstAmt.add(sgstAmt);
            pi.setTaxAmount(taxAmt);

            BigDecimal net = afterDiscount.add(taxAmt);
            pi.setNetAmount(net);

            purchaseItems.add(pi);
            updateTotals();

            // Clear form
            clearItemForm();

        } catch (IllegalArgumentException e) {
            showAlert("Validation Error", e.getMessage());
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
        vendorMrpDiscountField.clear();
        discountPercentField.clear();
        cgstPercentField.clear();
        sgstPercentField.clear();
        selectedItem = null;
        itemSearchField.requestFocus();
    }

    private int parseSafeInt(String text) {
        if (text == null || text.trim().isEmpty()) return 0;
        try { return Integer.parseInt(text.trim()); } catch (NumberFormatException e) { return 0; }
    }

    static int parseRequiredPositiveInt(String text, String fieldName) {
        try {
            int value = Integer.parseInt(text.trim());
            if (value <= 0) {
                throw new IllegalArgumentException(fieldName + " must be greater than zero.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldName + " must be a valid whole number.");
        }
    }

    static int parseOptionalNonNegativeInt(String text, String fieldName) {
        if (text == null || text.trim().isEmpty()) {
            return 0;
        }
        try {
            int value = Integer.parseInt(text.trim());
            if (value < 0) {
                throw new IllegalArgumentException(fieldName + " cannot be negative.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldName + " must be a valid whole number.");
        }
    }

    static BigDecimal parseRequiredPositiveBigDecimal(String text, String fieldName) {
        try {
            BigDecimal value = new BigDecimal(text.trim());
            if (value.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException(fieldName + " must be greater than zero.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldName + " must be a valid number.");
        }
    }

    static BigDecimal parseOptionalNonNegativeBigDecimal(String text, String fieldName) {
        if (text == null || text.trim().isEmpty()) {
            return BigDecimal.ZERO;
        }
        try {
            BigDecimal value = new BigDecimal(text.trim());
            if (value.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException(fieldName + " cannot be negative.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldName + " must be a valid number.");
        }
    }

    static BigDecimal parseOptionalPercent(String text, String fieldName) {
        BigDecimal value = parseOptionalNonNegativeBigDecimal(text, fieldName);
        if (value.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException(fieldName + " cannot exceed 100.");
        }
        return value;
    }

    static BigDecimal calculatePurchaseRateFromMrp(BigDecimal mrp, BigDecimal vendorDiscountPercent) {
        if (mrp == null || mrp.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("MRP must be greater than zero.");
        }
        BigDecimal discount = vendorDiscountPercent == null ? BigDecimal.ZERO : vendorDiscountPercent;
        if (discount.compareTo(BigDecimal.ZERO) < 0 || discount.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException("Vendor MRP discount cannot exceed 100.");
        }
        BigDecimal multiplier = new BigDecimal("100").subtract(discount)
                .divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
        return mrp.multiply(multiplier).setScale(2, RoundingMode.HALF_UP);
    }

    static BigDecimal resolvePurchaseRate(String rateText, BigDecimal mrp, BigDecimal vendorDiscountPercent) {
        if (rateText != null && !rateText.trim().isEmpty()) {
            return parseRequiredPositiveBigDecimal(rateText, "Purchase rate");
        }
        if (mrp != null && mrp.compareTo(BigDecimal.ZERO) > 0) {
            return calculatePurchaseRateFromMrp(mrp, vendorDiscountPercent);
        }
        throw new IllegalArgumentException("Please enter purchase rate or provide MRP with vendor discount.");
    }

    @FXML
    private void handleCalculateRateFromMrp() {
        try {
            BigDecimal mrp = parseRequiredPositiveBigDecimal(mrpField.getText(), "MRP");
            BigDecimal vendorDiscount = parseOptionalPercent(vendorMrpDiscountField.getText(), "Vendor MRP discount");
            BigDecimal derivedRate = calculatePurchaseRateFromMrp(mrp, vendorDiscount);
            rateField.setText(derivedRate.toPlainString());
        } catch (IllegalArgumentException e) {
            showAlert("Validation Error", e.getMessage());
        }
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
        calculateBalance(); // Recalculate balance when totals update
    }

    private void togglePartialPaymentFields(String status) {
        boolean isPartial = "Partial".equals(status);
        if (partialPaymentHBox != null) {
            partialPaymentHBox.setVisible(isPartial);
            partialPaymentHBox.setManaged(isPartial);
        }
        
        BigDecimal netTotal = getNetTotal();
        if ("Paid".equals(status)) {
            paidAmountField.setText(netTotal.toPlainString());
        } else if ("Pending".equals(status)) {
            paidAmountField.setText("0.00");
        } else if (isPartial && parseSafeBigDecimal(paidAmountField.getText()).compareTo(netTotal) >= 0) {
            paidAmountField.clear();
        }
        calculateBalance();
    }

    private void calculateBalance() {
        try {
            BigDecimal netTotal = getNetTotal();
            BigDecimal paid = parseSafeBigDecimal(paidAmountField.getText());
            BigDecimal balance = netTotal.subtract(paid);
            balanceAmountLabel.setText(String.format("Rs. %.2f", balance));
        } catch (Exception e) {
            balanceAmountLabel.setText("Rs. 0.00");
        }
    }

    private BigDecimal getNetTotal() {
        try {
            String text = netTotalLabel.getText().replace("Rs. ", "").replace(",", "");
            return new BigDecimal(text);
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    @FXML
    public void savePurchase() {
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
                invoice.setPaymentMode(paymentModeComboBox.getValue() != null ? paymentModeComboBox.getValue() : "Cash");
                invoice.setPaymentStatus(paymentStatusComboBox.getValue() != null ? paymentStatusComboBox.getValue() : "Paid");
                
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
                
                if (total.compareTo(BigDecimal.ZERO) > 0) {
                    invoice.setDiscountPercent(totalDiscount.multiply(new BigDecimal("100")).divide(total, 2, RoundingMode.HALF_UP));
                } else {
                    invoice.setDiscountPercent(BigDecimal.ZERO);
                }
                
                invoice.setDiscountAmount(totalDiscount);
                BigDecimal netAmount = total.subtract(totalDiscount).add(totalTax);
                invoice.setNetAmount(netAmount);

                BigDecimal paidAmount = parseSafeBigDecimal(paidAmountField.getText());
                String paymentStatus = invoice.getPaymentStatus();
                if ("Paid".equals(paymentStatus)) {
                    paidAmount = netAmount;
                } else if ("Pending".equals(paymentStatus)) {
                    paidAmount = BigDecimal.ZERO;
                }

                if (paidAmount.compareTo(BigDecimal.ZERO) < 0 || paidAmount.compareTo(netAmount) > 0) {
                    throw new IllegalArgumentException("Paid amount must be between 0 and the net amount.");
                }
                if ("Partial".equals(paymentStatus)
                        && (paidAmount.compareTo(BigDecimal.ZERO) <= 0 || paidAmount.compareTo(netAmount) >= 0)) {
                    throw new IllegalArgumentException("Partial payment requires a paid amount greater than 0 and less than the net amount.");
                }

                invoice.setPaidAmount(paidAmount);
                invoice.setBalanceAmount(netAmount.subtract(paidAmount));

                return purchaseDAO.savePurchase(invoice);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                int result = getValue();
                if (result > 0) {
                    showAlert("Success", "Procurement invoice saved and stock updated.");
                    newPurchase();
                } else {
                    showAlert("Error", "Error occurred while saving procurement invoice.");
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
        if (paymentModeComboBox != null) paymentModeComboBox.getSelectionModel().selectFirst();
        if (paymentStatusComboBox != null) paymentStatusComboBox.getSelectionModel().selectFirst();
        if (paidAmountField != null) paidAmountField.setText("");
        if (balanceAmountLabel != null) balanceAmountLabel.setText("Rs. 0.00");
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
