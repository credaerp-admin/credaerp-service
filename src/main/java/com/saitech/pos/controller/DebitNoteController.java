package com.saitech.pos.controller;

import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.PurchaseReturnDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.PurchaseReturnItem;
import com.saitech.pos.service.TaxCalculationService;
import com.saitech.pos.util.SessionManager;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.stage.Stage;
import javafx.concurrent.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Controller for the Debit Note screen.
 * A Debit Note is issued to a vendor for price discrepancies,
 * damaged goods, short shipments, or quality issues — distinct from
 * a full Purchase Return which involves physical return of goods.
 */
public class DebitNoteController {

    private static final Logger logger = LoggerFactory.getLogger(DebitNoteController.class);

    @FXML private ComboBox<String> noteTypeCombo;
    @FXML private TextField invoiceSearchField;
    @FXML private Label vendorLabel;
    @FXML private Label invoiceDateLabel;
    @FXML private Label debitNoteNoLabel;
    @FXML private TextArea remarksField;

    @FXML private Label totalDeductionLabel;
    @FXML private Label taxDeductionLabel;
    @FXML private Label netDebitAmountLabel;
    @FXML private Label itemCountLabel;

    @FXML private TableView<DebitItemWrapper> itemsTable;
    @FXML private TableColumn<DebitItemWrapper, String> itemNameCol;
    @FXML private TableColumn<DebitItemWrapper, String> batchNoCol;
    @FXML private TableColumn<DebitItemWrapper, String> purchasedQtyCol;
    @FXML private TableColumn<DebitItemWrapper, String> debitQtyCol;
    @FXML private TableColumn<DebitItemWrapper, BigDecimal> rateCol;
    @FXML private TableColumn<DebitItemWrapper, BigDecimal> debitAmountCol;

    @FXML private ProgressIndicator debitNoteProgress;
    @FXML private Button saveDebitNoteBtn;

    private final PurchaseDAO purchaseDAO = new PurchaseDAO();
    private final PurchaseReturnDAO returnDAO = new PurchaseReturnDAO();
    private PurchaseInvoice currentInvoice;
    private final ObservableList<DebitItemWrapper> tableItems = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.PURCHASE_RETURN)) return;
        setupNoteTypes();
        setupTable();
        generateDebitNoteNo();
    }

    private void setupNoteTypes() {
        ObservableList<String> types = FXCollections.observableArrayList(
                "Price Discrepancy",
                "Damaged Goods",
                "Short Shipment",
                "Quality Issue",
                "Wrong Items Received",
                "Other"
        );
        if (com.saitech.pos.util.FeatureFlags.isPharmacy()) {
            types.add(4, "Expired Goods Received");
        }
        noteTypeCombo.setItems(types);
        noteTypeCombo.getSelectionModel().selectFirst();
    }

    private void generateDebitNoteNo() {
        debitNoteNoLabel.setText("Auto-generated on save");
        debitNoteNoLabel.setStyle("-fx-font-weight: 700; -fx-text-fill: -t-primary;");
    }

    private void setupTable() {
        itemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        batchNoCol.setVisible(com.saitech.pos.util.FeatureFlags.isPharmacy());
        batchNoCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        purchasedQtyCol.setCellValueFactory(new PropertyValueFactory<>("availableDisplay"));
        rateCol.setCellValueFactory(new PropertyValueFactory<>("rate"));

        debitQtyCol.setCellValueFactory(new PropertyValueFactory<>("debitQtyInputDisplay"));
        debitQtyCol.setCellFactory(TextFieldTableCell.forTableColumn());
        debitQtyCol.setOnEditCommit(event -> {
            DebitItemWrapper item = event.getRowValue();
            String[] warning = item.applyDebitQtyInput(event.getNewValue());
            if (warning != null) {
                showAlert(warning[0], warning[1]);
            }
            itemsTable.refresh();
            updateTotals();
        });

        debitAmountCol.setCellValueFactory(new PropertyValueFactory<>("debitAmount"));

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
        vendorLabel.setText(invoice.getVendorName());
        invoiceDateLabel.setText(invoice.getInvoiceDate().toString());
        remarksField.clear();

        tableItems.clear();
        for (PurchaseItem item : invoice.getItems()) {
            if (item.getAvailableQuantity() > 0 || item.getAvailableBaseUnits() > 0) {
                tableItems.add(new DebitItemWrapper(item));
            }
        }
        if (tableItems.isEmpty()) {
            showAlert("Fully Adjusted", "All eligible quantities for this purchase invoice have already been returned or claimed.");
        }
        itemCountLabel.setText(tableItems.size() + " items");
        updateTotals();
    }

    private void updateTotals() {
        BigDecimal totalTaxable = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;

        for (DebitItemWrapper item : tableItems) {
            if (item.hasDebitQuantity()) {
                totalTaxable = totalTaxable.add(item.getTaxableValue());
                totalTax = totalTax.add(item.getTaxAmount());
                totalNet = totalNet.add(item.getDebitAmount());
            }
        }

        totalDeductionLabel.setText("Rs. " + totalTaxable.setScale(2, RoundingMode.HALF_UP));
        taxDeductionLabel.setText("Rs. " + totalTax.setScale(2, RoundingMode.HALF_UP));
        netDebitAmountLabel.setText("Rs. " + totalNet.setScale(2, RoundingMode.HALF_UP));
    }

    @FXML
    private void handleSaveDebitNote() {
        if (currentInvoice == null) {
            showAlert("Error", "Please search and select a purchase invoice first.");
            return;
        }

        if (noteTypeCombo.getValue() == null) {
            showAlert("Error", "Please select a note type.");
            return;
        }
        if (!hasAuditRemarks(remarksField.getText())) {
            showAlert("Remarks Required", "Please capture remarks describing the debit-note discrepancy.");
            return;
        }

        List<PurchaseReturnItem> debitItems = new ArrayList<>();
        BigDecimal totalDebit = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;

        BigDecimal totalCgst = BigDecimal.ZERO;
        BigDecimal totalSgst = BigDecimal.ZERO;
        BigDecimal totalIgst = BigDecimal.ZERO;
        BigDecimal totalTaxable = BigDecimal.ZERO;

        for (DebitItemWrapper wrapper : tableItems) {
            if (wrapper.hasDebitQuantity()) {
                PurchaseReturnItem ri = new PurchaseReturnItem();
                ri.setItemId(wrapper.getItemId());
                ri.setPurchaseItemId(wrapper.getPurchaseItemId());
                ri.setBatchNo(wrapper.getBatchNo());
                ri.setQuantity(wrapper.getDebitQty());
                ri.setLooseQuantity(wrapper.getDebitLooseQty());
                ri.setUnitRatio(wrapper.getUnitRatio());
                ri.setRate(wrapper.getRate());
                ri.setNetAmount(wrapper.getDebitAmount());
                ri.setTaxAmount(wrapper.getTaxAmount());
                ri.setCgstAmount(wrapper.getCgstAmount());
                ri.setSgstAmount(wrapper.getSgstAmount());
                ri.setIgstAmount(wrapper.getIgstAmount());
                ri.setTaxableValue(wrapper.getTaxableValue());
                debitItems.add(ri);
                
                totalDebit = totalDebit.add(wrapper.getDebitAmount());
                totalTax = totalTax.add(wrapper.getTaxAmount());
                totalCgst = totalCgst.add(wrapper.getCgstAmount());
                totalSgst = totalSgst.add(wrapper.getSgstAmount());
                totalIgst = totalIgst.add(wrapper.getIgstAmount());
                totalTaxable = totalTaxable.add(wrapper.getTaxableValue());
            }
        }

        if (debitItems.isEmpty()) {
            showAlert("Error", "Please enter debit quantity for at least one item.");
            return;
        }

        setUIBusy(true);

        final BigDecimal finalTotalDebit = totalDebit;
        final BigDecimal finalTotalTax = totalTax;
        final BigDecimal finalTotalCgst = totalCgst;
        final BigDecimal finalTotalSgst = totalSgst;
        final BigDecimal finalTotalIgst = totalIgst;
        final PurchaseInvoice invoice = currentInvoice;
        final String noteType = noteTypeCombo.getValue();
        final String remarks = remarksField.getText() != null ? remarksField.getText().trim() : "";

        Task<String> saveTask = new Task<>() {
            @Override
            protected String call() throws Exception {
                PurchaseReturn debitNote = new PurchaseReturn();
                debitNote.setReturnNo(null);
                debitNote.setPurchaseId(invoice.getId());
                debitNote.setVendorId(invoice.getVendorId());
                debitNote.setReturnDate(LocalDateTime.now());
                debitNote.setTotalAmount(finalTotalDebit.subtract(finalTotalTax));
                debitNote.setNetAmount(finalTotalDebit);
                debitNote.setTaxAmount(finalTotalTax);
                debitNote.setCgstAmount(finalTotalCgst);
                debitNote.setSgstAmount(finalTotalSgst);
                debitNote.setIgstAmount(finalTotalIgst);
                debitNote.setDocumentType("Debit Note");
                debitNote.setIssueType(noteType);
                debitNote.setClaimStatus("Open");
                String reason = "[" + noteType + "] " + remarks;
                debitNote.setReason(reason);
                debitNote.setCreatedBy(SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1);
                debitNote.setItems(debitItems);
                debitNote.setUpdateInventory(false); // Debit notes are financial adjustments, not physical returns

                int result = returnDAO.saveReturn(debitNote);
                return result > 0 ? debitNote.getReturnNo() : null;
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                String savedNoteNo = getValue();
                if (savedNoteNo != null && !savedNoteNo.isBlank()) {
                    debitNoteNoLabel.setText(savedNoteNo);
                    showAlert("Success", "Debit Note issued successfully.\nStatus: Open Claim\nNote No: " + savedNoteNo);
                    handleClose();
                } else {
                    showAlert("Error", "Failed to issue debit note.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error saving debit note", getException());
                showAlert("Error", "Save failed: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(saveTask);
    }

    private void setUIBusy(boolean busy) {
        if (debitNoteProgress != null) debitNoteProgress.setVisible(busy);
        if (saveDebitNoteBtn != null) saveDebitNoteBtn.setDisable(busy);
        invoiceSearchField.setDisable(busy);
        if (itemsTable != null) itemsTable.setDisable(busy);
        if (noteTypeCombo != null) noteTypeCombo.setDisable(busy);
        if (remarksField != null) remarksField.setDisable(busy);
    }

    static boolean hasAuditRemarks(String text) {
        return text != null && !text.trim().isEmpty();
    }

    private void resetInvoiceContext(boolean clearSearchField) {
        currentInvoice = null;
        tableItems.clear();
        itemsTable.refresh();
        vendorLabel.setText("--");
        invoiceDateLabel.setText("--");
        itemCountLabel.setText("0 items");
        totalDeductionLabel.setText("Rs. 0.00");
        taxDeductionLabel.setText("Rs. 0.00");
        netDebitAmountLabel.setText("Rs. 0.00");
        remarksField.clear();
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

    // ---- Inner wrapper class for table items ----
    public static class DebitItemWrapper {
        private int purchaseItemId;
        private int itemId;
        private String itemName;
        private String batchNo;
        private int purchasedQty;
        private int availableQty;
        private int availableBaseUnits;
        private int debitQty;
        private int debitLooseQty;
        private BigDecimal unitRatio;
        private BigDecimal rate;
        private BigDecimal taxPercent;
        private BigDecimal taxAmount;
        private BigDecimal cgstAmount;
        private BigDecimal sgstAmount;
        private BigDecimal igstAmount;
        private BigDecimal taxableValue;
        private BigDecimal debitAmount;
        private BigDecimal allocatedDiscountPerUnit = BigDecimal.ZERO;

        private boolean isInterstate;
        private TaxCalculationService taxService = new TaxCalculationService();

        public DebitItemWrapper(PurchaseItem item) {
            this.purchaseItemId = item.getId();
            this.itemId = item.getItemId();
            this.itemName = item.getItemName();
            this.batchNo = item.getBatchNo();
            this.purchasedQty = item.getQuantity();
            this.unitRatio = item.getUnitRatio() != null && item.getUnitRatio().compareTo(BigDecimal.ZERO) > 0
                    ? item.getUnitRatio()
                    : BigDecimal.ONE;
            this.availableQty = item.getAvailableQuantity() > 0 ? item.getAvailableQuantity() : item.getQuantity();
            int ratioInt = effectiveRatioInt();
            this.availableBaseUnits = item.getAvailableBaseUnits() > 0
                    ? item.getAvailableBaseUnits()
                    : Math.max(0, this.availableQty) * ratioInt + Math.max(0, item.getLooseQuantity());
            this.debitQty = 0;
            this.debitLooseQty = 0;
            this.rate = item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO;
            this.taxPercent = item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO;
            this.isInterstate = item.isInterstate();
            this.taxAmount = BigDecimal.ZERO;
            this.cgstAmount = BigDecimal.ZERO;
            this.sgstAmount = BigDecimal.ZERO;
            this.igstAmount = BigDecimal.ZERO;
            this.taxableValue = BigDecimal.ZERO;
            this.debitAmount = BigDecimal.ZERO;

            // Calculate effective rate (after invoice-level discount)
            BigDecimal totalPacks = com.saitech.pos.util.PharmacyQuantityUtil.toPacksDecimal(
                    item.getQuantity(), item.getLooseQuantity(), this.unitRatio);
            if (totalPacks.compareTo(BigDecimal.ZERO) > 0
                    && item.getDiscountAmount() != null
                    && item.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) {
                this.allocatedDiscountPerUnit = item.getDiscountAmount().divide(totalPacks, 8, RoundingMode.HALF_UP);
            }
        }

        public boolean isDecimalMeasurement() {
            return com.saitech.pos.util.PharmacyQuantityUtil.isDecimalMeasurementRatio(unitRatio);
        }

        private int effectiveRatioInt() {
            return unitRatio != null && unitRatio.compareTo(BigDecimal.ZERO) > 0
                    ? Math.max(1, unitRatio.intValue())
                    : 1;
        }

        private BigDecimal getDebitPacksDecimal() {
            if (!isDecimalMeasurement() && debitLooseQty == 0) {
                return BigDecimal.valueOf(Math.max(debitQty, 0));
            }
            return com.saitech.pos.util.PharmacyQuantityUtil.toPacksDecimal(debitQty, debitLooseQty, unitRatio);
        }

        public String getAvailableDisplay() {
            if (isDecimalMeasurement()) {
                return com.saitech.pos.util.PharmacyQuantityUtil.formatBaseUnitsAsPacks(availableBaseUnits, unitRatio);
            }
            return String.valueOf(availableQty);
        }

        public String getDebitQtyInputDisplay() {
            if (isDecimalMeasurement() || debitLooseQty > 0) {
                int baseUnits = Math.max(debitQty, 0) * effectiveRatioInt() + Math.max(debitLooseQty, 0);
                return com.saitech.pos.util.PharmacyQuantityUtil.formatBaseUnitsAsPacks(baseUnits, unitRatio);
            }
            return String.valueOf(debitQty);
        }

        public String[] applyDebitQtyInput(String rawInput) {
            String trimmed = rawInput != null ? rawInput.trim() : "";
            String[] warning = null;

            if (isDecimalMeasurement()) {
                int requestedBase = com.saitech.pos.util.PharmacyQuantityUtil.parsePacksInputToBaseUnits(trimmed, unitRatio);
                int maxAllowedBase = Math.max(0, availableBaseUnits);
                if (requestedBase > maxAllowedBase) {
                    requestedBase = maxAllowedBase;
                    warning = new String[]{
                            "Limit Exceeded",
                            "Debit quantity cannot exceed remaining eligible quantity (" +
                                    com.saitech.pos.util.PharmacyQuantityUtil.formatBaseUnitsAsPacks(maxAllowedBase, unitRatio) + ")"
                    };
                }
                int ratioInt = effectiveRatioInt();
                this.debitQty = requestedBase / ratioInt;
                this.debitLooseQty = requestedBase % ratioInt;
            } else {
                int qty = 0;
                if (!trimmed.isEmpty()) {
                    try {
                        qty = Integer.parseInt(trimmed);
                    } catch (NumberFormatException ignored) {
                        qty = 0;
                    }
                }
                if (qty < 0) qty = 0;
                if (qty > availableQty) {
                    qty = availableQty;
                    warning = new String[]{
                            "Limit Exceeded",
                            "Debit quantity cannot exceed remaining eligible quantity (" + availableQty + ")"
                    };
                }
                this.debitQty = qty;
                this.debitLooseQty = 0;
            }

            calculateDebitAmount();
            return warning;
        }

        public void calculateDebitAmount() {
            BigDecimal qty = getDebitPacksDecimal();
            if (qty.compareTo(BigDecimal.ZERO) <= 0) {
                this.taxAmount = BigDecimal.ZERO;
                this.cgstAmount = BigDecimal.ZERO;
                this.sgstAmount = BigDecimal.ZERO;
                this.igstAmount = BigDecimal.ZERO;
                this.taxableValue = BigDecimal.ZERO;
                this.debitAmount = BigDecimal.ZERO;
                return;
            }
            BigDecimal currentRate = rate != null ? rate : BigDecimal.ZERO;
            BigDecimal itemGrossAmount = currentRate.multiply(qty);
            BigDecimal itemAllocatedDiscount = allocatedDiscountPerUnit.multiply(qty);
            BigDecimal baseAmount = itemGrossAmount.subtract(itemAllocatedDiscount).setScale(2, RoundingMode.HALF_UP);

            TaxCalculationService.TaxBreakdown breakdown = taxService.calculate(baseAmount, taxPercent, isInterstate, false);
            this.taxAmount = breakdown.getTotalTax();
            this.cgstAmount = breakdown.getCgst();
            this.sgstAmount = breakdown.getSgst();
            this.igstAmount = breakdown.getIgst();
            this.taxableValue = breakdown.getTaxableValue();
            this.debitAmount = breakdown.getNetAmount();
        }

        // Getters and Setters
        public int getPurchaseItemId() { return purchaseItemId; }
        public int getItemId() { return itemId; }
        public String getItemName() { return itemName; }
        public String getBatchNo() { return batchNo; }
        public int getPurchasedQty() { return purchasedQty; }
        public int getAvailableQty() { return availableQty; }
        public int getAvailableBaseUnits() { return availableBaseUnits; }
        public int getDebitQty() { return debitQty; }
        public void setDebitQty(int debitQty) { this.debitQty = debitQty; }
        public int getDebitLooseQty() { return debitLooseQty; }
        public void setDebitLooseQty(int debitLooseQty) { this.debitLooseQty = debitLooseQty; }
        public boolean hasDebitQuantity() { return debitQty > 0 || debitLooseQty > 0; }
        public BigDecimal getUnitRatio() { return unitRatio; }
        public BigDecimal getRate() { return rate; }
        public BigDecimal getTaxPercent() { return taxPercent; }
        public BigDecimal getTaxAmount() { return taxAmount; }
        public BigDecimal getCgstAmount() { return cgstAmount; }
        public BigDecimal getSgstAmount() { return sgstAmount; }
        public BigDecimal getIgstAmount() { return igstAmount; }
        public BigDecimal getTaxableValue() { return taxableValue; }
        public BigDecimal getDebitAmount() { return debitAmount; }
    }
}
