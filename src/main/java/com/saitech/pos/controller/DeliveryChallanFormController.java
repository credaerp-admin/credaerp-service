package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.DeliveryChallanDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ItemVariantDAO;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.DeliveryChallan;
import com.saitech.pos.model.DeliveryChallanItem;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.PrinterUtil;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import javafx.util.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;

/**
 * Controller for the Delivery Challan create/edit dialog (delivery_challan_form.fxml).
 *
 * <p>Supports:
 * <ul>
 *   <li>Creating a new challan with auto-generated challan number</li>
 *   <li>Viewing/editing an existing DRAFT challan</li>
 *   <li>Adding items via search dialog</li>
 *   <li>Save as DRAFT or directly DISPATCH</li>
 *   <li>Print via {@link PrinterUtil#printDeliveryChallan}</li>
 * </ul>
 */
public class DeliveryChallanFormController implements Initializable {

    private static final Logger logger = LoggerFactory.getLogger(DeliveryChallanFormController.class);
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // ── FXML ──────────────────────────────────────────────────────────────

    @FXML private Label     titleLabel;
    @FXML private Label     challanNoLabel;
    @FXML private ComboBox<String> statusCombo;

    // Challan Details
    @FXML private DatePicker       challanDatePicker;
    @FXML private ComboBox<String> challanTypeCombo;

    // Customer
    @FXML private TextField customerNameField;
    @FXML private TextField customerGstinField;
    @FXML private TextArea  shipToAddressArea;

    // Transport
    @FXML private TextField transporterField;
    @FXML private TextField vehicleNoField;
    @FXML private TextField lrNoField;
    @FXML private TextField dispatchThroughField;

    // Items table
    @FXML private TableView<DeliveryChallanItem>       itemTable;
    @FXML private TableColumn<DeliveryChallanItem, String> colItemName;
    @FXML private TableColumn<DeliveryChallanItem, String> colBarcode;
    @FXML private TableColumn<DeliveryChallanItem, String> colHsn;
    @FXML private TableColumn<DeliveryChallanItem, String> colQty;
    @FXML private TableColumn<DeliveryChallanItem, String> colUnit;
    @FXML private TableColumn<DeliveryChallanItem, String> colRate;
    @FXML private TableColumn<DeliveryChallanItem, String> colAmount;
    @FXML private TableColumn<DeliveryChallanItem, Void>   colItemActions;

    @FXML private Label totalQtyLabel;
    @FXML private Label totalValueLabel;
    @FXML private TextArea notesArea;
    @FXML private Label errorLabel;

    // Footer buttons
    @FXML private Button cancelBtn;
    @FXML private Button saveDraftBtn;
    @FXML private Button saveDispatchBtn;
    @FXML private Button printBtn;

    // ── State ─────────────────────────────────────────────────────────────

    private final DeliveryChallanDAO dao         = new DeliveryChallanDAO();
    private final ItemDAO            itemDAO      = new ItemDAO();
    private final ItemVariantDAO     variantDAO   = new ItemVariantDAO();
    private final CustomerDAO        customerDAO  = new CustomerDAO();

    private final ObservableList<DeliveryChallanItem> itemRows = FXCollections.observableArrayList();

    private DeliveryChallan existingChallan;
    private boolean         isNew;
    private Integer         selectedCustomerId;
    private boolean         selectedCustomerWholesale;
    private String          generatedChallanNo;

    // ── Init ──────────────────────────────────────────────────────────────

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        setupCombos();
        setupItemTable();
        itemTable.setItems(itemRows);
    }

    /**
     * Called by {@link DeliveryChallanController} before showAndWait().
     */
    public void initForm(DeliveryChallan challan, boolean isNew) {
        this.isNew = isNew;
        this.existingChallan = challan;

        if (isNew) {
            titleLabel.setText("🚛 New Delivery Challan");
            challanDatePicker.setValue(LocalDate.now());
            challanTypeCombo.getSelectionModel().selectFirst();
            statusCombo.getSelectionModel().select("DRAFT");
            statusCombo.setDisable(true);
            // Generate challan number async
            AppExecutor.runTask(new javafx.concurrent.Task<String>() {
                @Override protected String call() throws Exception { return dao.getNextChallanNo(); }
                @Override protected void succeeded() {
                    generatedChallanNo = getValue();
                    challanNoLabel.setText("Challan No: " + generatedChallanNo);
                }
                @Override protected void failed() {
                    challanNoLabel.setText("Challan No: (error — will retry on save)");
                }
            });
        } else {
            // Populate form from existing challan
            titleLabel.setText("🚛 Challan — " + challan.getChallanNo());
            challanNoLabel.setText("Challan No: " + challan.getChallanNo());
            generatedChallanNo = challan.getChallanNo();
            challanDatePicker.setValue(challan.getChallanDate() != null ? challan.getChallanDate() : LocalDate.now());
            challanTypeCombo.setValue(challan.getChallanType());
            statusCombo.setValue(challan.getStatus());
            customerNameField.setText(nvl(challan.getCustomerName()));
            customerGstinField.setText(nvl(challan.getCustomerGstin()));
            shipToAddressArea.setText(nvl(challan.getShipToAddress()));
            transporterField.setText(nvl(challan.getTransporterName()));
            vehicleNoField.setText(nvl(challan.getVehicleNo()));
            lrNoField.setText(nvl(challan.getLrNo()));
            dispatchThroughField.setText(nvl(challan.getDispatchThrough()));
            notesArea.setText(nvl(challan.getNotes()));
            selectedCustomerId = challan.getCustomerId();
            if (challan.getItems() != null) itemRows.setAll(challan.getItems());
            recalcTotals();

            boolean isDraft = "DRAFT".equals(challan.getStatus());
            setEditable(isDraft);
        }
    }

    private void setupCombos() {
        challanTypeCombo.setItems(FXCollections.observableArrayList(
                "APPROVAL", "RETURN", "JOB_WORK", "OTHER"));
        challanTypeCombo.getSelectionModel().selectFirst();

        statusCombo.setItems(FXCollections.observableArrayList(
                "DRAFT", "DISPATCHED", "PARTIALLY_INVOICED", "INVOICED", "RETURNED", "CANCELLED"));
        statusCombo.getSelectionModel().selectFirst();
    }

    private void setupItemTable() {
        colItemName.setCellValueFactory(c -> {
            DeliveryChallanItem it = c.getValue();
            String label = nvl(it.getItemName());
            if (it.getVariantName() != null && !it.getVariantName().isBlank())
                label += " [" + it.getVariantName() + "]";
            return new SimpleStringProperty(label);
        });
        colBarcode.setCellValueFactory(c -> new SimpleStringProperty(nvl(c.getValue().getBarcode())));
        colHsn.setCellValueFactory(c -> new SimpleStringProperty(nvl(c.getValue().getHsnCode())));
        colQty.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getQty() != null ? c.getValue().getQty().toPlainString() : "0"));
        colUnit.setCellValueFactory(c -> new SimpleStringProperty(nvl(c.getValue().getUnitCode(), "PCS")));
        colRate.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getRate() != null ? "₹" + c.getValue().getRate().setScale(2, RoundingMode.HALF_UP) : "₹0.00"));
        colAmount.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getAmount() != null ? "₹" + c.getValue().getAmount().setScale(2, RoundingMode.HALF_UP) : "₹0.00"));

        // Delete button column
        colItemActions.setCellFactory(col -> new TableCell<>() {
            private final Button del = new Button("✕");
            {
                del.setStyle("-fx-background-color:#fee2e2; -fx-text-fill:#991b1b; "
                        + "-fx-font-weight:800; -fx-padding:3 8; -fx-background-radius:6; -fx-cursor:hand;");
                del.setOnAction(e -> {
                    itemRows.remove(getIndex());
                    recalcTotals();
                });
            }
            @Override protected void updateItem(Void v, boolean empty) {
                super.updateItem(v, empty);
                setGraphic(empty ? null : del);
                setAlignment(Pos.CENTER);
            }
        });
    }

    // ── Handlers ──────────────────────────────────────────────────────────

    @FXML private void handleSelectCustomer() {
        // Simple text-entry dialog — a full searchable dialog could be added later
        TextInputDialog dlg = new TextInputDialog(customerNameField.getText());
        dlg.setTitle("Select Customer");
        dlg.setHeaderText("Type customer name to search:");
        dlg.setContentText("Customer:");
        Optional<String> result = dlg.showAndWait();
        result.ifPresent(name -> {
            List<Customer> matches = customerDAO.searchCustomers(name, 10);
            if (matches.isEmpty()) {
                customerNameField.setText(name);
                selectedCustomerId = null;
                selectedCustomerWholesale = false;
            } else if (matches.size() == 1) {
                applyCustomerSelection(matches.get(0));
            } else {
                // Show choice dialog
                ChoiceDialog<String> choice = new ChoiceDialog<>(
                        matches.get(0).getName(),
                        matches.stream().map(Customer::getName).toList());
                choice.setTitle("Multiple matches");
                choice.setHeaderText("Select the correct customer:");
                choice.showAndWait().ifPresent(chosen ->
                        matches.stream().filter(c -> c.getName().equals(chosen)).findFirst()
                                .ifPresent(this::applyCustomerSelection));
            }
        });
    }

    private void applyCustomerSelection(Customer c) {
        customerNameField.setText(c.getName());
        customerGstinField.setText(nvl(c.getGstNo()));
        selectedCustomerId = c.getId();
        String cType = c.getCustomerType();
        selectedCustomerWholesale = cType != null && (
                "WHOLESALE".equalsIgnoreCase(cType)
                || "B2B".equalsIgnoreCase(cType)
                || "DISTRIBUTOR".equalsIgnoreCase(cType));
        if (shipToAddressArea.getText() == null || shipToAddressArea.getText().isBlank()) {
            shipToAddressArea.setText(nvl(c.getAddress()));
        }
    }

    @FXML private void handleAddItem() {
        TextInputDialog dlg = new TextInputDialog();
        dlg.setTitle("Add Item");
        dlg.setHeaderText("Search item by name or barcode:");
        dlg.setContentText("Item:");
        Optional<String> res = dlg.showAndWait();
        res.ifPresent(query -> {
            if (query.isBlank()) return;
            List<Item> items = itemDAO.searchItems(query);
            if (items.isEmpty()) {
                AlertUtil.showError("Not Found", "No items matched: " + query);
                return;
            }
            Item chosen = items.get(0);
            if (items.size() > 1) {
                ChoiceDialog<String> cd = new ChoiceDialog<>(
                        items.get(0).getName(),
                        items.stream().map(Item::getName).toList());
                cd.setTitle("Select Item");
                cd.setHeaderText("Multiple items found — pick one:");
                Optional<String> pick = cd.showAndWait();
                if (pick.isEmpty()) return;
                chosen = items.stream().filter(i -> i.getName().equals(pick.get())).findFirst().orElse(items.get(0));
            }

            // Optional Size / Color variant selection for Clothing items
            final Item finalItem = chosen;
            ItemVariant chosenVariant = null;
            List<ItemVariant> variants = variantDAO.getVariantsByItemId(finalItem.getId()).stream()
                    .filter(ItemVariant::isActive)
                    .toList();
            if (!variants.isEmpty()) {
                List<String> labels = variants.stream()
                        .map(v -> v.getDisplayLabel() + " (Stock: " +
                                com.saitech.pos.util.PharmacyQuantityUtil.formatStockWithUnit(
                                        v.getCurrentStock() != null ? v.getCurrentStock() : 0,
                                        finalItem.getEffectivePackSize(),
                                        finalItem.getUnitCode()) + ")")
                        .toList();
                ChoiceDialog<String> vd = new ChoiceDialog<>(labels.get(0), labels);
                vd.setTitle("Select Variant");
                vd.setHeaderText("Select Size / Color for " + finalItem.getName() + ":");
                Optional<String> vPick = vd.showAndWait();
                if (vPick.isEmpty()) return;
                int idx = labels.indexOf(vPick.get());
                if (idx >= 0) chosenVariant = variants.get(idx);
            }

            // Ask for quantity
            final ItemVariant finalVariant = chosenVariant;
            String itemLabel = finalVariant != null
                    ? finalItem.getName() + " (" + finalVariant.getDisplayLabel() + ")"
                    : finalItem.getName();
            TextInputDialog qtyDlg = new TextInputDialog("1");
            qtyDlg.setTitle("Quantity");
            qtyDlg.setHeaderText("Enter quantity for: " + itemLabel);
            qtyDlg.setContentText("Qty:");
            qtyDlg.showAndWait().ifPresent(qtyStr -> {
                try {
                    BigDecimal qty = new BigDecimal(qtyStr.trim());
                    if (qty.compareTo(BigDecimal.ZERO) <= 0) {
                        AlertUtil.showWarning("Invalid Quantity", "Quantity must be greater than zero.");
                        return;
                    }
                    BigDecimal rate = resolveChallanRate(finalItem, finalVariant);
                    if (POSController.isUnpricedSaleBlocked(rate, com.saitech.pos.util.FeatureFlags.isPharmacy())) {
                        AlertUtil.showWarning("Price Not Set",
                                POSController.buildUnpricedItemBlockMessage(finalItem, finalVariant, selectedCustomerWholesale));
                        return;
                    }
                    BigDecimal amount = qty.multiply(rate).setScale(2, RoundingMode.HALF_UP);
                    String barcode = (finalVariant != null && finalVariant.getBarcode() != null && !finalVariant.getBarcode().isBlank())
                            ? finalVariant.getBarcode()
                            : finalItem.getBarcode();
                    DeliveryChallanItem dcItem = DeliveryChallanItem.builder()
                            .itemId(finalItem.getId())
                            .variantId(finalVariant != null ? finalVariant.getId() : null)
                            .itemName(finalItem.getName())
                            .variantName(finalVariant != null ? finalVariant.getDisplayLabel() : null)
                            .barcode(barcode)
                            .hsnCode(finalItem.getHsnCode())
                            .qty(qty)
                            .unitCode(finalItem.getUnitCode() != null ? finalItem.getUnitCode() : "PCS")
                            .rate(rate)
                            .amount(amount)
                            .taxPercent(finalItem.getTaxPercentage() != null ? finalItem.getTaxPercentage() : BigDecimal.ZERO)
                            .build();
                    itemRows.add(dcItem);
                    recalcTotals();
                } catch (NumberFormatException e) {
                    AlertUtil.showError("Invalid", "Please enter a valid number for quantity.");
                }
            });
        });
    }

    private BigDecimal resolveChallanRate(Item item, ItemVariant variant) {
        if (selectedCustomerWholesale) {
            if (variant != null && variant.getWholesaleRate() != null
                    && variant.getWholesaleRate().compareTo(BigDecimal.ZERO) > 0) {
                return variant.getWholesaleRate();
            }
            if (item.getWholesaleRate() != null
                    && item.getWholesaleRate().compareTo(BigDecimal.ZERO) > 0) {
                return item.getWholesaleRate();
            }
        }
        if (variant != null && variant.getSellingRate() != null
                && variant.getSellingRate().compareTo(BigDecimal.ZERO) > 0) {
            return variant.getSellingRate();
        }
        if (item.getSellingRate() != null && item.getSellingRate().compareTo(BigDecimal.ZERO) > 0) {
            return item.getSellingRate();
        }
        return item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
    }

    @FXML private void handleSaveDraft() { doSave("DRAFT"); }
    @FXML private void handleSaveDispatch() { doSave("DISPATCHED"); }

    @FXML private void handlePrint() {
        DeliveryChallan dc = buildChallanFromForm("DRAFT");
        if (dc == null) return;
        PrinterUtil.printDeliveryChallan(dc);
    }

    @FXML private void handleCancel() {
        closeStage();
    }

    // ── Save logic ────────────────────────────────────────────────────────

    private void doSave(String targetStatus) {
        clearError();
        if (customerNameField.getText() == null || customerNameField.getText().isBlank()) {
            showError("Customer name is required.");
            return;
        }
        if (itemRows.isEmpty()) {
            showError("Add at least one item before saving.");
            return;
        }

        DeliveryChallan dc = buildChallanFromForm(targetStatus);
        if (dc == null) return;

        setButtonsDisabled(true);
        AppExecutor.runTask(new javafx.concurrent.Task<Integer>() {
            @Override protected Integer call() throws Exception {
                if (isNew || existingChallan == null) {
                    if (dc.getChallanNo() == null || dc.getChallanNo().isBlank()) {
                        dc.setChallanNo(dao.getNextChallanNo());
                    }
                    return dao.saveChallan(dc);
                } else {
                    // For existing challans we re-save with updated status
                    // A full update would be added in a later iteration
                    return dao.saveChallan(dc);
                }
            }
            @Override protected void succeeded() {
                setButtonsDisabled(false);
                int id = getValue();
                if (id > 0) {
                    AlertUtil.showInfo("Saved",
                            "Challan " + dc.getChallanNo() + " saved as " + targetStatus + ".");
                    closeStage();
                } else {
                    showError("Save failed — please try again.");
                }
            }
            @Override protected void failed() {
                setButtonsDisabled(false);
                showError("Error: " + getException().getMessage());
                logger.error("Error saving DeliveryChallan", getException());
            }
        });
    }

    private DeliveryChallan buildChallanFromForm(String status) {
        try {
            recalcTotals();
            BigDecimal totalQty = itemRows.stream()
                    .map(i -> i.getQty() != null ? i.getQty() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal totalValue = itemRows.stream()
                    .map(i -> i.getAmount() != null ? i.getAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            return DeliveryChallan.builder()
                    .challanNo(generatedChallanNo != null ? generatedChallanNo : "")
                    .challanDate(challanDatePicker.getValue() != null ? challanDatePicker.getValue() : LocalDate.now())
                    .challanType(challanTypeCombo.getValue() != null ? challanTypeCombo.getValue() : "APPROVAL")
                    .customerId(selectedCustomerId)
                    .customerName(nvl(customerNameField.getText()))
                    .customerGstin(nvl(customerGstinField.getText()))
                    .shipToAddress(nvl(shipToAddressArea.getText()))
                    .transporterName(nvl(transporterField.getText()))
                    .vehicleNo(nvl(vehicleNoField.getText()))
                    .lrNo(nvl(lrNoField.getText()))
                    .dispatchThrough(nvl(dispatchThroughField.getText()))
                    .status(status)
                    .totalQty(totalQty)
                    .totalValue(totalValue)
                    .notes(nvl(notesArea.getText()))
                    .items(new ArrayList<>(itemRows))
                    .build();
        } catch (Exception ex) {
            showError("Form error: " + ex.getMessage());
            return null;
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private void recalcTotals() {
        BigDecimal totalQty = itemRows.stream()
                .map(i -> i.getQty() != null ? i.getQty() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalValue = itemRows.stream()
                .map(i -> i.getAmount() != null ? i.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Platform.runLater(() -> {
            totalQtyLabel.setText("Total Qty: " + totalQty.toPlainString());
            totalValueLabel.setText("Total Value: ₹" + totalValue.setScale(2, RoundingMode.HALF_UP));
        });
    }

    private void setEditable(boolean editable) {
        customerNameField.setEditable(editable);
        customerGstinField.setEditable(editable);
        shipToAddressArea.setEditable(editable);
        transporterField.setEditable(editable);
        vehicleNoField.setEditable(editable);
        lrNoField.setEditable(editable);
        dispatchThroughField.setEditable(editable);
        notesArea.setEditable(editable);
        challanDatePicker.setDisable(!editable);
        challanTypeCombo.setDisable(!editable);
        saveDraftBtn.setVisible(editable);
        saveDraftBtn.setManaged(editable);
        saveDispatchBtn.setVisible(editable);
        saveDispatchBtn.setManaged(editable);
    }

    private void setButtonsDisabled(boolean disabled) {
        saveDraftBtn.setDisable(disabled);
        saveDispatchBtn.setDisable(disabled);
        printBtn.setDisable(disabled);
    }

    private void closeStage() {
        Stage stage = (Stage) cancelBtn.getScene().getWindow();
        stage.close();
    }

    private void showError(String msg) {
        Platform.runLater(() -> { if (errorLabel != null) errorLabel.setText(msg); });
    }

    private void clearError() {
        Platform.runLater(() -> { if (errorLabel != null) errorLabel.setText(""); });
    }

    private static String nvl(String s) { return s != null ? s : ""; }
    private static String nvl(String s, String def) { return (s != null && !s.isBlank()) ? s : def; }
}
