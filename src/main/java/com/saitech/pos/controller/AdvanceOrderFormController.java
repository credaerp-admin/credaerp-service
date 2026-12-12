package com.saitech.pos.controller;

import com.saitech.pos.dao.AdvanceOrderDAO;
import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ItemVariantDAO;
import com.saitech.pos.model.AdvanceOrder;
import com.saitech.pos.model.AdvanceOrderItem;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.UiUtil;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.animation.PauseTransition;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

/**
 * Controller for the "New Advance Order" form modal.
 * Handles medicine row addition with live stock indicators, customer search,
 * and saving the order via AdvanceOrderDAO.
 */
public class AdvanceOrderFormController implements Initializable {

    private static final Logger logger = LoggerFactory.getLogger(AdvanceOrderFormController.class);
    private static final int MAX_SEARCH_RESULTS = 20;

    // ── FXML ────────────────────────────────────────────────────────────────
    @FXML private Label titleLabel;
    @FXML private Label formSubHeaderLabel;
    @FXML private VBox prescriptionCard;
    @FXML private Label itemsSectionIconLabel;
    @FXML private Label itemsSectionTitleLabel;
    @FXML private Label itemColHeaderLabel;
    @FXML private Label packOrVariantColHeaderLabel;
    @FXML private Label qtyColHeaderLabel;
    @FXML private ComboBox<Customer> customerCombo;
    @FXML private TextField customerNameField;
    @FXML private TextField customerPhoneField;
    @FXML private TextField doctorNameField;
    @FXML private TextField prescriptionNoField;
    @FXML private DatePicker requiredByDatePicker;
    @FXML private ComboBox<String> gstRegTypeCombo;
    @FXML private TextField gstinField;
    @FXML private TextField stateCodeField;
    @FXML private TextField advanceAmountField;
    @FXML private ComboBox<String> paymentModeCombo;
    @FXML private TextArea notesArea;
    @FXML private VBox medicineRowsContainer;
    @FXML private Button addRowBtn;
    @FXML private Button saveBtn;
    @FXML private Button cancelFormBtn;
    @FXML private Label statusLabel;
    @FXML private Label estimatedTotalLabel;

    // ── DAOs ────────────────────────────────────────────────────────────────
    private final AdvanceOrderDAO advanceOrderDAO = new AdvanceOrderDAO();
    private final CustomerDAO     customerDAO     = new CustomerDAO();
    private final ItemDAO         itemDAO         = new ItemDAO();
    private final ItemVariantDAO  variantDAO      = new ItemVariantDAO();

    // ── State ────────────────────────────────────────────────────────────────
    private final ObservableList<Customer> customerOptions = FXCollections.observableArrayList();
    private final PauseTransition customerSearchDebounce = new PauseTransition(Duration.millis(300));
    private final List<MedicineRow> medicineRows = new ArrayList<>();
    private Runnable onSaved;

    // ═══════════════════════════════════════════════════════════════════════
    // INITIALIZE
    // ═══════════════════════════════════════════════════════════════════════

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.SALES)
                || !com.saitech.pos.util.LicenseManager.hasFeature(
                com.saitech.pos.model.LicenseFeature.ADVANCE_ORDERS)) return;
        applyVerticalFeatureGuards();
        setupCustomerCombo();
        setupPaymentModeCombo();
        if (gstRegTypeCombo != null) {
            gstRegTypeCombo.getItems().addAll("Unregistered", "Consumer", "Regular", "Composition");
            gstRegTypeCombo.setValue("Consumer");
        }
        requiredByDatePicker.setValue(LocalDate.now().plusDays(3));
        if (stateCodeField != null) {
            stateCodeField.setText(com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings().getStateCode());
        }
        addMedicineRow(); // start with one row
    }

    private void applyVerticalFeatureGuards() {
        boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
        if (!isPharma) {
            if (formSubHeaderLabel != null) {
                formSubHeaderLabel.setText("Register customer's future item booking / pre-order");
            }
            if (prescriptionCard != null) {
                prescriptionCard.setVisible(false);
                prescriptionCard.setManaged(false);
            }
            if (itemsSectionIconLabel != null) itemsSectionIconLabel.setText("🛍️");
            if (itemsSectionTitleLabel != null) itemsSectionTitleLabel.setText("Items Ordered *");
            if (itemColHeaderLabel != null) itemColHeaderLabel.setText("Item Name / Barcode");
            if (packOrVariantColHeaderLabel != null) {
                packOrVariantColHeaderLabel.setText("Variant (Size / Color)");
                packOrVariantColHeaderLabel.setPrefWidth(145);
            }
            if (qtyColHeaderLabel != null) qtyColHeaderLabel.setText("Qty");
            if (addRowBtn != null) addRowBtn.setText("＋ Add Another Item");
            if (notesArea != null) notesArea.setPromptText("Size, color preferences, alteration notes, etc.");
        }
    }

    public void setOnSaved(Runnable onSaved) {
        this.onSaved = onSaved;
    }

    // ── Customer Combo ────────────────────────────────────────────────────

    private void setupCustomerCombo() {
        if (customerCombo == null) return;
        customerCombo.setEditable(true);
        customerCombo.setItems(customerOptions);
        customerCombo.setConverter(new StringConverter<>() {
            @Override public String toString(Customer c) {
                return c == null ? "" : c.getName() + (c.getPhone() != null && !c.getPhone().isBlank()
                        ? " • " + c.getPhone() : "");
            }
            @Override public Customer fromString(String s) {
                if (s == null || s.trim().isEmpty()) return null;
                for (Customer c : customerOptions) {
                    if (toString(c).equals(s)) {
                        return c;
                    }
                }
                return null;
            }
        });

        customerCombo.getEditor().textProperty().addListener((obs, o, n) -> {
            Customer current = customerCombo.getValue();
            if (current != null && customerCombo.getConverter().toString(current).equals(n)) {
                return; // Prevent searching if the text change is just the combobox auto-filling the selected item
            }
            customerSearchDebounce.setOnFinished(e -> searchCustomers(n));
            customerSearchDebounce.playFromStart();
        });

        customerCombo.valueProperty().addListener((obs, o, n) -> {
            if (n != null) {
                customerNameField.setText(n.getName());
                customerPhoneField.setText(n.getPhone() != null ? n.getPhone() : "");
                if (gstRegTypeCombo != null) gstRegTypeCombo.setValue(n.getGstRegistrationType() != null ? n.getGstRegistrationType() : "Consumer");
                if (gstinField != null) gstinField.setText(n.getGstNo() != null ? n.getGstNo() : "");
                if (stateCodeField != null) stateCodeField.setText(n.getStateCode() != null ? n.getStateCode() : "");
            }
        });

        // Load initial top customers
        AppExecutor.runTask(new javafx.concurrent.Task<List<Customer>>() {
            @Override protected List<Customer> call() {
                return customerDAO.getCustomersPage("", 0, MAX_SEARCH_RESULTS);
            }
            @Override protected void succeeded() {
                customerOptions.setAll(getValue() != null ? getValue() : List.of());
            }
        });
    }

    private void searchCustomers(String query) {
        if (query == null || query.length() < 2) return;
        AppExecutor.runTask(new javafx.concurrent.Task<List<Customer>>() {
            @Override protected List<Customer> call() {
                return customerDAO.getCustomersPage(query, 0, MAX_SEARCH_RESULTS);
            }
            @Override protected void succeeded() {
                Customer selected = customerCombo.getValue();
                customerOptions.setAll(getValue() != null ? getValue() : List.of());
                if (selected != null && !customerOptions.contains(selected)) customerOptions.add(0, selected);
                if (!customerCombo.isShowing() && customerCombo.getEditor().isFocused()) customerCombo.show();
            }
        });
    }

    private void setupPaymentModeCombo() {
        if (paymentModeCombo == null) return;
        paymentModeCombo.setItems(FXCollections.observableArrayList(
                "Cash", "UPI", "Card", "Net Banking", "Cheque"));
        paymentModeCombo.setValue("Cash");
    }

    // ═══════════════════════════════════════════════════════════════════════
    // MEDICINE ROWS
    // ═══════════════════════════════════════════════════════════════════════

    @FXML
    private void handleAddRow() {
        addMedicineRow();
    }

    private void addMedicineRow() {
        MedicineRow row = new MedicineRow(medicineRows.size());
        medicineRows.add(row);
        if (medicineRowsContainer != null)
            medicineRowsContainer.getChildren().add(row.buildUI());
    }

    private void removeRow(MedicineRow row) {
        medicineRows.remove(row);
        if (medicineRowsContainer != null && row.getContainer() != null)
            medicineRowsContainer.getChildren().remove(row.getContainer());
        updateEstimatedTotal();
    }

    private void updateEstimatedTotal() {
        if (estimatedTotalLabel == null) return;
        BigDecimal total = BigDecimal.ZERO;
        boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
        boolean wholesaleCustomer = isWholesaleCustomerSelected();
        for (MedicineRow row : medicineRows) {
            if (row.isValid()) {
                if (isPharma) {
                    BigDecimal mrp = row.selectedItem.getMrp() != null ? row.selectedItem.getMrp() : BigDecimal.ZERO;
                    BigDecimal ratio = row.selectedItem.getEffectivePackSize();
                    total = total.add(com.saitech.pos.util.PharmacyQuantityUtil.calculateTotalValue(mrp, 0, row.parseQty(), ratio));
                } else {
                    BigDecimal rate = POSController.resolveEffectiveBillingRate(
                            row.selectedItem, row.selectedVariant, null, wholesaleCustomer);
                    total = total.add(rate.multiply(BigDecimal.valueOf(row.parseQty())));
                }
            }
        }
        estimatedTotalLabel.setText("Rs. " + String.format("%,.2f", total));
    }

    static boolean isWholesaleCustomer(Customer customer) {
        return customer != null && "WHOLESALE".equalsIgnoreCase(customer.getCustomerType());
    }

    private boolean isWholesaleCustomerSelected() {
        return !com.saitech.pos.util.FeatureFlags.isPharmacy()
                && isWholesaleCustomer(customerCombo != null ? customerCombo.getValue() : null);
    }

    static String formatItemDisplayText(Item item) {
        if (item == null) {
            return "";
        }
        String name = item.getName() != null ? item.getName().trim() : "";
        String genericName = item.getGenericName() != null ? item.getGenericName().trim() : "";
        return genericName.isEmpty() ? name : name + " (" + genericName + ")";
    }

    static Item findItemMatch(List<Item> items, String text) {
        if (items == null || items.isEmpty() || text == null || text.trim().isEmpty()) {
            return null;
        }

        String trimmed = text.trim();
        String needle = trimmed.toLowerCase(java.util.Locale.ROOT);
        Item prefixMatch = null;

        for (Item item : items) {
            if (item == null) {
                continue;
            }
            String name = item.getName() != null ? item.getName().trim() : "";
            String genericName = item.getGenericName() != null ? item.getGenericName().trim() : "";
            String barcode = item.getBarcode() != null ? item.getBarcode().trim() : "";
            String display = formatItemDisplayText(item);

            if (display.equalsIgnoreCase(trimmed)
                    || name.equalsIgnoreCase(trimmed)
                    || (!barcode.isEmpty() && barcode.equalsIgnoreCase(trimmed))) {
                return item;
            }

            if (prefixMatch == null
                    && (display.toLowerCase(java.util.Locale.ROOT).startsWith(needle)
                    || name.toLowerCase(java.util.Locale.ROOT).startsWith(needle)
                    || (!genericName.isEmpty() && genericName.toLowerCase(java.util.Locale.ROOT).startsWith(needle))
                    || (!barcode.isEmpty() && barcode.toLowerCase(java.util.Locale.ROOT).startsWith(needle)))) {
                prefixMatch = item;
            }
        }

        return prefixMatch;
    }

    /**
     * Inner class representing one medicine line in the form.
     */
    private class MedicineRow {
        private final int index;
        private HBox container;
        private ComboBox<Item> medicineCombo;
        private ComboBox<ItemVariant> variantCombo;
        private Label packSizeLabel;
        private TextField qtyField;
        private Label stockLabel;
        private final ObservableList<Item> itemOptions = FXCollections.observableArrayList();
        private final ObservableList<ItemVariant> variantOptions = FXCollections.observableArrayList();
        private final PauseTransition itemDebounce = new PauseTransition(Duration.millis(300));
        private Item selectedItem;
        private ItemVariant selectedVariant;
        private boolean isUpdatingSelection = false;
        private String lastSearchQuery = "";
        private javafx.concurrent.Task<List<Item>> currentSearchTask;

        MedicineRow(int index) { this.index = index; }

        HBox getContainer() { return container; }

        HBox buildUI() {
            boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
            container = new HBox(8);
            container.setAlignment(Pos.CENTER_LEFT);
            container.setPadding(new Insets(4, 0, 4, 0));

            // Row number label
            Label numLabel = new Label((index + 1) + ".");
            numLabel.setPrefWidth(22);
            numLabel.setStyle("-fx-font-weight:700; -fx-text-fill:-t-text-muted;");

            // Item / Medicine ComboBox
            medicineCombo = new ComboBox<>(itemOptions);
            medicineCombo.getStyleClass().add("premium-combo");
            medicineCombo.setEditable(true);
            medicineCombo.setPrefWidth(320);
            medicineCombo.setPromptText(isPharma
                    ? "Search medicine name or barcode..."
                    : "Search item name, style code, or barcode...");
            medicineCombo.setConverter(new StringConverter<>() {
                @Override public String toString(Item i) {
                    return formatItemDisplayText(i);
                }
                @Override public Item fromString(String s) {
                    return findItemMatch(itemOptions, s);
                }
            });
            medicineCombo.setCellFactory(listView -> new ListCell<>() {
                @Override
                protected void updateItem(Item item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : formatItemDisplayText(item));
                }
            });

            medicineCombo.getEditor().textProperty().addListener((obs, o, n) -> {
                if (isUpdatingSelection) return;

                String trimmed = n == null ? "" : n.trim();
                if (selectedItem != null && formatItemDisplayText(selectedItem).equalsIgnoreCase(trimmed)) {
                    return;
                }
                if (selectedItem != null) {
                    medicineCombo.getSelectionModel().clearSelection();
                }
                if (trimmed.isEmpty()) {
                    itemOptions.clear();
                    lastSearchQuery = "";
                } else {
                    itemDebounce.setOnFinished(e -> searchItems(trimmed));
                    itemDebounce.playFromStart();
                }
            });

            medicineCombo.getEditor().focusedProperty().addListener((obs, wasFocused, isFocused) -> {
                if (isFocused) {
                    return;
                }
                String typedText = medicineCombo.getEditor().getText();
                Item current = medicineCombo.getValue();
                if (typedText == null || typedText.trim().isEmpty()) {
                    medicineCombo.setValue(null);
                    syncEditorText("");
                    return;
                }
                if (current != null && formatItemDisplayText(current).equalsIgnoreCase(typedText.trim())) {
                    return;
                }

                Item match = findItemMatch(itemOptions, typedText);
                if (match != null) {
                    medicineCombo.setValue(match);
                    syncEditorText(formatItemDisplayText(match));
                } else if (current != null) {
                    syncEditorText(formatItemDisplayText(current));
                }
            });

            medicineCombo.valueProperty().addListener((obs, o, n) -> {
                isUpdatingSelection = true;
                try {
                    selectedItem = n;
                    selectedVariant = null;
                    variantOptions.clear();
                    if (variantCombo != null) {
                        variantCombo.setValue(null);
                    }
                    if (n != null && !itemOptions.contains(n)) {
                        itemOptions.add(0, n);
                    }
                    syncEditorText(formatItemDisplayText(n));
                    if (n != null) {
                        if (isPharma) {
                            qtyField.setText(String.valueOf(n.getEffectivePackSize().intValue()));
                            packSizeLabel.setText(String.valueOf(n.getEffectivePackSize().intValue()));
                        } else {
                            qtyField.setText("1");
                            loadVariantsForItem(n);
                        }
                    } else if (packSizeLabel != null) {
                        packSizeLabel.setText("1");
                    }
                    checkStockForRow(n);
                    updateEstimatedTotal();
                } finally {
                    isUpdatingSelection = false;
                }
            });

            // Pack Size Label (Pharmacy) OR Variant ComboBox (Retail)
            packSizeLabel = new Label("1");
            packSizeLabel.setPrefWidth(60);
            packSizeLabel.setStyle("-fx-alignment:CENTER; -fx-font-weight:700; -fx-text-fill:-t-text-muted;");

            variantCombo = new ComboBox<>(variantOptions);
            variantCombo.getStyleClass().add("premium-combo");
            variantCombo.setPrefWidth(145);
            variantCombo.setPromptText("Variant...");
            variantCombo.setConverter(new StringConverter<>() {
                @Override public String toString(ItemVariant v) {
                    return v == null ? "" : v.getDisplayLabel();
                }
                @Override public ItemVariant fromString(String s) { return null; }
            });
            variantCombo.valueProperty().addListener((obs, o, n) -> {
                selectedVariant = n;
                checkStockForRow(selectedItem);
                updateEstimatedTotal();
            });

            // Quantity field
            qtyField = new TextField("1");
            qtyField.getStyleClass().add("premium-text-field");
            qtyField.setPrefWidth(60);
            qtyField.setPromptText(isPharma ? "Net Qty" : "Qty");
            qtyField.setStyle("-fx-alignment:CENTER;");
            qtyField.textProperty().addListener((obs, o, n) -> {
                if (!n.matches("\\d*")) qtyField.setText(n.replaceAll("[^\\d]", ""));
                if (selectedItem != null) checkStockForRow(selectedItem);
                updateEstimatedTotal();
            });

            // Stock status indicator
            stockLabel = new Label("—");
            stockLabel.setPrefWidth(160);
            stockLabel.setStyle("-fx-font-size:11px; -fx-font-weight:700; -fx-text-fill:-t-text-muted;");

            // Remove row button
            Button removeBtn = new Button("✕");
            removeBtn.setStyle("-fx-background-color:transparent; -fx-text-fill:-t-danger; " +
                    "-fx-font-weight:800; -fx-cursor:hand; -fx-padding:4 6;");
            removeBtn.setOnAction(e -> removeRow(this));

            if (isPharma) {
                container.getChildren().addAll(numLabel, medicineCombo, packSizeLabel, qtyField, stockLabel, removeBtn);
            } else {
                container.getChildren().addAll(numLabel, medicineCombo, variantCombo, qtyField, stockLabel, removeBtn);
            }
            HBox.setHgrow(medicineCombo, Priority.ALWAYS);
            return container;
        }

        private void loadVariantsForItem(Item item) {
            if (item == null || variantCombo == null) return;
            AppExecutor.runTask(new javafx.concurrent.Task<List<ItemVariant>>() {
                @Override protected List<ItemVariant> call() {
                    return variantDAO.getVariantsByItem(item.getId());
                }
                @Override protected void succeeded() {
                    if (selectedItem == null || selectedItem.getId() != item.getId()) return;
                    List<ItemVariant> variants = getValue() != null ? getValue() : List.of();
                    variantOptions.setAll(variants);
                    variantCombo.setDisable(variants.isEmpty());
                    if (variants.isEmpty()) {
                        variantCombo.setPromptText("No variants");
                    } else {
                        variantCombo.setPromptText("Select Size/Color");
                        variantCombo.getSelectionModel().selectFirst();
                    }
                    checkStockForRow(selectedItem);
                    updateEstimatedTotal();
                }
            });
        }

        private void syncEditorText(String text) {
            if (medicineCombo == null) {
                return;
            }
            isUpdatingSelection = true;
            try {
                medicineCombo.getEditor().setText(text != null ? text : "");
            } finally {
                isUpdatingSelection = false;
            }
        }

        private void searchItems(String query) {
            String q = (query == null) ? "" : query.trim().toLowerCase();
            if (q.length() < 2 || q.equals(lastSearchQuery)) return;
            
            lastSearchQuery = q;
            if (currentSearchTask != null && currentSearchTask.isRunning()) {
                currentSearchTask.cancel();
            }

            currentSearchTask = new javafx.concurrent.Task<List<Item>>() {
                @Override protected List<Item> call() {
                    return itemDAO.searchItems(query);
                }
                @Override protected void succeeded() {
                    if (isCancelled()) return;
                    List<Item> results = getValue() != null ? getValue() : new ArrayList<>();
                    
                    // Only update if the results are actually different to reduce blinking
                    if (!results.equals(itemOptions)) {
                        Item sel = medicineCombo.getValue();
                        itemOptions.setAll(results);
                        if (sel != null && !itemOptions.contains(sel)) itemOptions.add(0, sel);
                    }

                    if (!medicineCombo.isShowing() && medicineCombo.getEditor().isFocused() && !itemOptions.isEmpty()) {
                        medicineCombo.show();
                    }
                }
            };
            AppExecutor.runTask(currentSearchTask);
        }

        private void checkStockForRow(Item item) {
            if (item == null) {
                stockLabel.setText("—");
                stockLabel.setStyle("-fx-font-size:11px; -fx-text-fill:-t-text-muted;");
                return;
            }
            int requestedQty = parseQty();
            int currentStock;
            if (!com.saitech.pos.util.FeatureFlags.isPharmacy() && selectedVariant != null) {
                currentStock = selectedVariant.getCurrentStock() != null ? selectedVariant.getCurrentStock() : 0;
            } else if (!com.saitech.pos.util.FeatureFlags.isPharmacy() && !variantOptions.isEmpty()) {
                currentStock = variantOptions.stream()
                        .mapToInt(v -> v.getCurrentStock() != null ? v.getCurrentStock() : 0)
                        .sum();
            } else {
                currentStock = item.getCurrentStock();
            }
            if (currentStock >= requestedQty) {
                stockLabel.setText("🟢 In Stock (" + currentStock + ")");
                stockLabel.setStyle("-fx-font-size:11px; -fx-font-weight:800; -fx-text-fill:-t-success;");
            } else if (currentStock > 0) {
                stockLabel.setText("🟠 Low Stock (" + currentStock + " available)");
                stockLabel.setStyle("-fx-font-size:11px; -fx-font-weight:800; -fx-text-fill:-t-warning;");
            } else {
                stockLabel.setText("🔴 Out of Stock — Will Procure");
                stockLabel.setStyle("-fx-font-size:11px; -fx-font-weight:800; -fx-text-fill:-t-danger;");
            }
        }

        int parseQty() {
            try { return Math.max(1, Integer.parseInt(qtyField.getText().trim())); }
            catch (NumberFormatException e) { return 1; }
        }

        AdvanceOrderItem toModel() {
            AdvanceOrderItem aoi = new AdvanceOrderItem();
            if (selectedItem != null) {
                aoi.setItemId(selectedItem.getId());
                aoi.setItemName(selectedItem.getName());
                aoi.setGenericName(selectedItem.getGenericName());
                if (selectedVariant != null) {
                    aoi.setVariantId(selectedVariant.getId());
                    aoi.setVariantName(selectedVariant.getDisplayLabel());
                }
                if (com.saitech.pos.util.FeatureFlags.isPharmacy()) {
                    aoi.setUnitMrp(selectedItem.getMrp() != null ? selectedItem.getMrp() : BigDecimal.ZERO);
                } else {
                    aoi.setUnitMrp(POSController.resolveEffectiveBillingRate(
                            selectedItem, selectedVariant, null, isWholesaleCustomerSelected()));
                }
            }
            aoi.setQuantity(parseQty());
            return aoi;
        }

        boolean isValid() {
            return selectedItem != null && parseQty() > 0;
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // SAVE
    // ═══════════════════════════════════════════════════════════════════════

    @FXML
    private void handleSave() {
        if (!validate()) return;

        AdvanceOrder order = buildOrderFromForm();
        if (order.getItems().isEmpty()) {
            showStatus("⚠️ Please add at least one valid " + com.saitech.pos.util.FeatureFlags.getItemTerm().toLowerCase() + ".", "error");
            return;
        }

        saveBtn.setDisable(true);
        showStatus("⏳ Saving advance order...", "info");

        String gstRegType = gstRegTypeCombo != null ? gstRegTypeCombo.getValue() : "Consumer";
        String gstin = gstinField != null ? gstinField.getText().trim() : "";
        String stateCode = stateCodeField != null ? stateCodeField.getText().trim() : "";

        AppExecutor.runTask(new javafx.concurrent.Task<String>() {
            @Override protected String call() {
                // Auto-create customer if they typed a name but didn't select from DB
                if (order.getCustomerId() <= 0 && order.getCustomerName() != null && !order.getCustomerName().isEmpty()) {
                    Customer newCust = new Customer();
                    newCust.setName(order.getCustomerName());
                    newCust.setPhone(order.getCustomerPhone() != null ? order.getCustomerPhone() : "");
                    newCust.setGstRegistrationType(gstRegType);
                    newCust.setGstNo(gstin);
                    newCust.setStateCode(stateCode);
                    try {
                        if (customerDAO.saveCustomer(newCust)) {
                            order.setCustomerId(newCust.getId());
                        }
                    } catch(Exception e) { /* ignore */ }
                }
                return advanceOrderDAO.createAdvanceOrder(order);
            }
            @Override protected void succeeded() {
                String orderNo = getValue();
                if (orderNo != null) {
                    AlertUtil.showInfo("Order Saved",
                            "Advance Order " + orderNo + " has been created successfully.\n" +
                            "Out-of-stock items have been automatically added to the procurement queue.");
                    
                    AppExecutor.runTask(new javafx.concurrent.Task<AdvanceOrder>() {
                        @Override protected AdvanceOrder call() {
                            return advanceOrderDAO.getAdvanceOrderByNo(orderNo);
                        }
                        @Override protected void succeeded() {
                            if (getValue() != null) {
                                showPrintPreview(getValue());
                            }
                        }
                    });
                    
                    if (onSaved != null) onSaved.run();
                    closeForm();
                } else {
                    showStatus("❌ Failed to save order. Please try again.", "error");
                    saveBtn.setDisable(false);
                }
            }
            @Override protected void failed() {
                logger.error("Error saving advance order", getException());
                showStatus("❌ Error: " + getException().getMessage(), "error");
                saveBtn.setDisable(false);
            }
        });
    }

    private boolean validate() {
        String name = customerNameField != null ? customerNameField.getText().trim() : "";
        if (name.isBlank()) {
            showStatus("⚠️ Please enter a customer name.", "error");
            return false;
        }
        if (medicineRows.isEmpty()) {
            showStatus("⚠️ Please add at least one " + com.saitech.pos.util.FeatureFlags.getItemTerm().toLowerCase() + ".", "error");
            return false;
        }
        if (advanceAmountField != null) {
            String amountText = advanceAmountField.getText() != null ? advanceAmountField.getText().trim() : "";
            if (!amountText.isEmpty()) {
                try {
                    BigDecimal advanceAmount = new BigDecimal(amountText);
                    if (advanceAmount.compareTo(BigDecimal.ZERO) < 0) {
                        showStatus("⚠️ Advance payment cannot be negative.", "error");
                        return false;
                    }
                } catch (NumberFormatException e) {
                    showStatus("⚠️ Enter a valid advance payment amount.", "error");
                    return false;
                }
            }
        }
        return true;
    }

    private AdvanceOrder buildOrderFromForm() {
        AdvanceOrder order = new AdvanceOrder();
        Customer selected = customerCombo != null ? customerCombo.getValue() : null;
        if (selected != null) order.setCustomerId(selected.getId());
        order.setCustomerName(customerNameField != null ? customerNameField.getText().trim() : "");
        order.setCustomerPhone(customerPhoneField != null ? customerPhoneField.getText().trim() : "");
        order.setDoctorName(doctorNameField != null ? doctorNameField.getText().trim() : "");
        order.setPrescriptionNo(prescriptionNoField != null ? prescriptionNoField.getText().trim() : "");
        order.setRequiredByDate(requiredByDatePicker != null ? requiredByDatePicker.getValue() : null);
        order.setNotes(notesArea != null ? notesArea.getText().trim() : "");
        order.setPaymentMode(paymentModeCombo != null ? paymentModeCombo.getValue() : "Cash");

        try {
            String amtStr = advanceAmountField != null ? advanceAmountField.getText().trim() : "0";
            order.setAdvanceAmountPaid(new BigDecimal(amtStr.isBlank() ? "0" : amtStr));
        } catch (NumberFormatException ignored) {
            order.setAdvanceAmountPaid(BigDecimal.ZERO);
        }

        BigDecimal estTotal = BigDecimal.ZERO;
        List<AdvanceOrderItem> items = new ArrayList<>();
        boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
        boolean wholesaleCustomer = isWholesaleCustomerSelected();
        for (MedicineRow row : medicineRows) {
            if (row.isValid()) {
                items.add(row.toModel());
                if (isPharma) {
                    BigDecimal mrp = row.selectedItem.getMrp() != null ? row.selectedItem.getMrp() : BigDecimal.ZERO;
                    BigDecimal ratio = row.selectedItem.getEffectivePackSize();
                    estTotal = estTotal.add(com.saitech.pos.util.PharmacyQuantityUtil.calculateTotalValue(mrp, 0, row.parseQty(), ratio));
                } else {
                    BigDecimal rate = POSController.resolveEffectiveBillingRate(
                            row.selectedItem, row.selectedVariant, null, wholesaleCustomer);
                    estTotal = estTotal.add(rate.multiply(BigDecimal.valueOf(row.parseQty())));
                }
            }
        }
        order.setEstimatedTotalAmount(estTotal);
        order.setItems(items);
        return order;
    }

    @FXML
    private void handleCancel() {
        closeForm();
    }

    private void closeForm() {
        Stage stage = (Stage) (saveBtn != null ? saveBtn.getScene().getWindow() :
                cancelFormBtn != null ? cancelFormBtn.getScene().getWindow() : null);
        if (stage != null) stage.close();
    }

    private void showStatus(String message, String type) {
        if (statusLabel == null) return;
        statusLabel.setText(message);
        statusLabel.setStyle(switch (type) {
            case "error" -> "-fx-text-fill:#ef4444; -fx-font-weight:700;";
            case "info"  -> "-fx-text-fill:#1066c2; -fx-font-weight:700;";
            default      -> "-fx-text-fill:#10b981; -fx-font-weight:700;";
        });
        statusLabel.setVisible(true);
    }
    
    private void showPrintPreview(AdvanceOrder order) {
        try {
            Stage previewStage = new Stage();
            previewStage.setTitle("Print Preview - Advance Order " + order.getOrderNo());
            previewStage.initModality(Modality.WINDOW_MODAL);
            previewStage.initOwner(saveBtn.getScene().getWindow());

            javafx.scene.layout.VBox previewContent = (javafx.scene.layout.VBox) PrinterUtil.createAdvanceOrderContent(order);

            ScrollPane scrollPane = new ScrollPane(previewContent);
            scrollPane.setFitToWidth(true);
            scrollPane.setStyle("-fx-background-color: white;");

            javafx.scene.control.Button printButton = new javafx.scene.control.Button("🖨️ Print");
            printButton.setStyle(
                    "-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            printButton.setOnAction(e -> {
                PrinterUtil.printAdvanceOrder(order);
                previewStage.close();
            });

            javafx.scene.control.Button savePdfButton = new javafx.scene.control.Button("Save PDF");
            savePdfButton.setStyle(
                    "-fx-background-color: #1f5f8b; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            savePdfButton.setOnAction(e -> {
                savePdfButton.setDisable(true);
                PrinterUtil.exportAdvanceOrderToPdf(order, exported -> savePdfButton.setDisable(false));
            });

            javafx.scene.control.Button whatsappButton = new javafx.scene.control.Button("Send to WhatsApp");
            whatsappButton.setStyle(
                    "-fx-background-color: #25D366; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            whatsappButton.setOnAction(e -> com.saitech.pos.util.WhatsAppUtil.sendAdvanceOrderViaWhatsApp(order));

            javafx.scene.control.Button closeButton = new javafx.scene.control.Button("Close");
            closeButton.setStyle(
                    "-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            closeButton.setOnAction(e -> previewStage.close());

            javafx.scene.layout.HBox buttonBar = new javafx.scene.layout.HBox(20, printButton, savePdfButton, whatsappButton, closeButton);
            buttonBar.setAlignment(Pos.CENTER);
            buttonBar.setPadding(new Insets(15));
            buttonBar.setStyle("-fx-background-color: #f5f5f5;");

            javafx.stage.Window ownerWindow = saveBtn != null && saveBtn.getScene() != null ? saveBtn.getScene().getWindow() : null;
            UiUtil.showResponsivePreviewModal(previewStage, ownerWindow, scrollPane, buttonBar,
                    "Print Preview - Advance Order " + order.getOrderNo());
            previewStage.show();
        } catch (Exception e) {
            logger.error("Error showing print preview for Advance Order", e);
            showStatus("❌ Error showing print preview", "error");
        }
    }
}
