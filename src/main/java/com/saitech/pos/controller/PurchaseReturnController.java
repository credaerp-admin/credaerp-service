package com.saitech.pos.controller;

import com.saitech.pos.dao.DayClosureDAO;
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
    private TableColumn<PurchaseItemWrapper, String> purchasedQtyCol;
    @FXML
    private TableColumn<PurchaseItemWrapper, String> stockCol;
    @FXML
    private TableColumn<PurchaseItemWrapper, String> returnQtyCol;
    @FXML
    private TableColumn<PurchaseItemWrapper, Integer> returnFreeQtyCol;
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
    private DayClosureDAO dayClosureDAO = new DayClosureDAO();
    private PurchaseInvoice currentInvoice;
    private ObservableList<PurchaseItemWrapper> tableItems = FXCollections.observableArrayList();

    @FXML private javafx.scene.layout.VBox rootPane;

    @FXML
    public void initialize() {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(com.saitech.pos.util.Permission.PURCHASE_RETURN, rootPane)) return;
        setupTable();
    }

    private void setupTable() {
        boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
        itemNameCol.setText(com.saitech.pos.util.FeatureFlags.getItemTerm() + " Name");
        itemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        batchNoCol.setVisible(isPharma);
        batchNoCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        if (!isPharma && itemsTable != null) {
            TableColumn<PurchaseItemWrapper, String> variantCol = new TableColumn<>("Variant / SKU");
            variantCol.setPrefWidth(130);
            variantCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
            int nameIdx = itemsTable.getColumns().indexOf(itemNameCol);
            itemsTable.getColumns().add(nameIdx >= 0 ? nameIdx + 1 : 1, variantCol);
        }
        purchasedQtyCol.setCellValueFactory(new PropertyValueFactory<>("availableDisplay"));
        stockCol.setCellValueFactory(new PropertyValueFactory<>("physicalStockDisplay"));
        rateCol.setCellValueFactory(new PropertyValueFactory<>("rate"));
        
        returnQtyCol.setCellValueFactory(new PropertyValueFactory<>("returnQtyInputDisplay"));
        returnQtyCol.setCellFactory(TextFieldTableCell.forTableColumn());
        returnQtyCol.setOnEditCommit(event -> {
            PurchaseItemWrapper item = event.getRowValue();
            String[] warning = item.applyReturnQtyInput(event.getNewValue());
            if (warning != null) {
                showAlert(warning[0], warning[1]);
            }
            itemsTable.refresh();
            updateTotal();
        });

        returnFreeQtyCol.setVisible(isPharma);
        returnFreeQtyCol.setCellValueFactory(new PropertyValueFactory<>("returnFreeQty"));
        returnFreeQtyCol.setCellFactory(TextFieldTableCell.forTableColumn(new IntegerStringConverter()));
        returnFreeQtyCol.setOnEditCommit(event -> {
            PurchaseItemWrapper item = event.getRowValue();
            int freeQty = event.getNewValue() != null ? event.getNewValue() : 0;
            if (freeQty < 0) freeQty = 0;
            int maxEligibleFree = item.getEligibleFreeQty();
            int currentStockUnits = item.getPhysicalStock() - item.stockUnitsFor(item.getReturnQty(), item.getReturnLooseQty());
            int maxAllowed = Math.min(maxEligibleFree, item.maxWholeQuantityForStockUnits(currentStockUnits));

            if (freeQty > maxAllowed) {
                freeQty = maxAllowed;
                showAlert("Limit Exceeded", "Free return cannot exceed eligible free quantity (" + maxEligibleFree + ") or physical stock (" + currentStockUnits + " stock units)");
            }
            item.setReturnFreeQty(freeQty);
            itemsTable.refresh();
        });

        netAmountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        netAmountCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());
        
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
            if (item.getAvailableQuantity() > 0 || item.getAvailableBaseUnits() > 0 || item.getEligibleFreeQty() > 0) {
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
        totalReturnAmountLabel.setText(String.format("Total Return: Rs. %,.2f", total));
    }

    @FXML
    private void handleSaveReturn() {
        if (!dayClosureDAO.hasActiveShift()) {
            MainController.showShiftRequiredAndOpenDayClosure(dayClosureDAO.getTransactionBlockMessage());
            return;
        }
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
        BigDecimal totalCgst = BigDecimal.ZERO;
        BigDecimal totalSgst = BigDecimal.ZERO;
        BigDecimal totalIgst = BigDecimal.ZERO;

        for (PurchaseItemWrapper wrapper : tableItems) {
            if (wrapper.hasReturnQuantity()) {
                PurchaseReturnItem ri = new PurchaseReturnItem();
                ri.setItemId(wrapper.getItemId());
                ri.setPurchaseItemId(wrapper.getPurchaseItemId());
                ri.setBatchId(wrapper.getBatchId());
                ri.setVariantId(wrapper.getVariantId());
                ri.setBatchNo(wrapper.getBatchNo());
                ri.setQuantity(wrapper.getReturnQty());
                ri.setLooseQuantity(wrapper.getReturnLooseQty());
                ri.setFreeQuantity(wrapper.getReturnFreeQty());
                ri.setUnitRatio(wrapper.getUnitRatio());
                ri.setRate(wrapper.getRate());
                ri.setDiscountAmount(wrapper.getDiscountAmount());
                ri.setTaxableValue(wrapper.getTaxableValue());
                ri.setTaxAmount(wrapper.getTaxAmount());
                ri.setCgstAmount(wrapper.getCgstAmount());
                ri.setSgstAmount(wrapper.getSgstAmount());
                ri.setIgstAmount(wrapper.getIgstAmount());
                ri.setNetAmount(wrapper.getNetAmount());
                ri.setCessAmount(wrapper.getCessAmount());
                returnItems.add(ri);
                totalReturn = totalReturn.add(wrapper.getNetAmount());
                totalTax = totalTax.add(wrapper.getTaxAmount());
                totalCgst = totalCgst.add(wrapper.getCgstAmount());
                totalSgst = totalSgst.add(wrapper.getSgstAmount());
                totalIgst = totalIgst.add(wrapper.getIgstAmount());
            }
        }

        if (returnItems.isEmpty()) {
            showAlert("Error", "Please enter return quantity for at least one item.");
            return;
        }

        // Check if it's a full return
        int totalOriginalQty = currentInvoice.getItems().stream().mapToInt(PurchaseItem::getTotalPieces).sum();
        int totalReturnQty = returnItems.stream().mapToInt(PurchaseReturnItem::getTotalPieces).sum();
        boolean isFullReturn = totalReturnQty == totalOriginalQty;

        setUIBusy(true);

        final BigDecimal finalSumItemsNet = totalReturn;
        final BigDecimal finalTotalTax = totalTax;
        final BigDecimal finalTotalCgst = totalCgst;
        final BigDecimal finalTotalSgst = totalSgst;
        final BigDecimal finalTotalIgst = totalIgst;
        final boolean finalIsFull = isFullReturn;
        final PurchaseInvoice invoice = currentInvoice;
        final String auditReason = reasonField.getText().trim();

        Task<Integer> saveTask = new Task<>() {
            @Override
            protected Integer call() throws Exception {
                PurchaseReturn pReturn = new PurchaseReturn();
                pReturn.setReturnNo("RTN-" + System.currentTimeMillis());
                pReturn.setPurchaseId(invoice.getId());
                pReturn.setVendorId(invoice.getVendorId());
                pReturn.setReturnDate(LocalDateTime.now());
                pReturn.setTaxAmount(finalTotalTax);
                pReturn.setCgstAmount(finalTotalCgst);
                pReturn.setSgstAmount(finalTotalSgst);
                pReturn.setIgstAmount(finalTotalIgst);
                
                if (finalIsFull) {
                    // Full Return: Total must exactly match original invoice net
                    pReturn.setNetAmount(invoice.getNetAmount());
                    pReturn.setRoundOff(invoice.getNetAmount().subtract(finalSumItemsNet));
                } else {
                    // Partial Return: Scale roundOff proportionally to preserve exact financial closure over lifecycle
                    BigDecimal originalRoundOff = invoice.getRoundOff() != null ? invoice.getRoundOff() : BigDecimal.ZERO;
                    int totalOriginalQty = invoice.getItems().stream().mapToInt(PurchaseItem::getTotalPieces).sum();
                    int totalReturnQty = returnItems.stream().mapToInt(PurchaseReturnItem::getTotalPieces).sum();
                    
                    BigDecimal propRoundOff = BigDecimal.ZERO;
                    if (totalOriginalQty > 0) {
                        propRoundOff = originalRoundOff.multiply(BigDecimal.valueOf(totalReturnQty))
                                .divide(BigDecimal.valueOf(totalOriginalQty), 2, java.math.RoundingMode.HALF_UP);
                    }
                    
                    pReturn.setRoundOff(propRoundOff);
                    pReturn.setNetAmount(finalSumItemsNet.add(propRoundOff));
                }
                pReturn.setTotalAmount(finalSumItemsNet);
                pReturn.setDocumentType("Purchase Return");
                pReturn.setIssueType("Physical Return");
                pReturn.setClaimStatus("Processed");
                pReturn.setReason(auditReason);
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
        if (itemsTable != null) itemsTable.setDisable(busy);
        if (reasonField != null) reasonField.setDisable(busy);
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
        private int batchId;
        private Integer variantId;
        private String itemName;
        private String batchNo;
        private int purchasedQty;
        private int availableQty;
        private int availableBaseUnits;
        private int freeQuantity;
        private int eligibleFreeQty;
        private int physicalStock;
        private int returnQty;
        private int returnLooseQty;
        private int returnFreeQty;
        private BigDecimal rate;
        private BigDecimal taxPercent;
        private BigDecimal discountAmount;
        private BigDecimal taxableValue;
        private BigDecimal taxAmount;
        private BigDecimal cgstAmount;
        private BigDecimal sgstAmount;
        private BigDecimal igstAmount;
        private BigDecimal netAmount;
        private BigDecimal cessAmount = BigDecimal.ZERO;
        private BigDecimal unitRatio;
        
        private final PurchaseItem originalItem;

        public PurchaseItemWrapper(PurchaseItem item) {
            this.originalItem = item;
            this.purchaseItemId = item.getId();
            this.itemId = item.getItemId();
            this.batchId = item.getBatchId();
            this.variantId = item.getVariantId();
            this.itemName = item.getItemName();
            this.batchNo = item.getBatchNo();
            this.purchasedQty = item.getQuantity();
            this.availableQty = item.getAvailableQuantity();
            this.unitRatio = item.getUnitRatio() != null && item.getUnitRatio().compareTo(BigDecimal.ZERO) > 0
                    ? item.getUnitRatio()
                    : BigDecimal.ONE;
            int ratioInt = effectiveRatioInt();
            this.availableBaseUnits = item.getAvailableBaseUnits() > 0
                    ? item.getAvailableBaseUnits()
                    : Math.max(0, item.getAvailableQuantity()) * ratioInt;
            this.freeQuantity = item.getFreeQuantity();
            this.eligibleFreeQty = item.getEligibleFreeQty();
            this.physicalStock = item.getPhysicalStock();
            this.returnQty = 0;
            this.returnLooseQty = 0;
            this.returnFreeQty = 0;
            this.rate = item.getPurchaseRate();
            this.taxPercent = item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO;
            this.discountAmount = BigDecimal.ZERO;
            this.taxableValue = BigDecimal.ZERO;
            this.taxAmount = BigDecimal.ZERO;
            this.cgstAmount = BigDecimal.ZERO;
            this.sgstAmount = BigDecimal.ZERO;
            this.igstAmount = BigDecimal.ZERO;
            this.netAmount = BigDecimal.ZERO;
        }

        public boolean isDecimalMeasurement() {
            return com.saitech.pos.util.PharmacyQuantityUtil.isDecimalMeasurementRatio(unitRatio);
        }

        private int effectiveRatioInt() {
            return unitRatio != null && unitRatio.compareTo(BigDecimal.ZERO) > 0
                    ? Math.max(1, unitRatio.intValue())
                    : 1;
        }

        private BigDecimal getReturnPacksDecimal() {
            if (!isDecimalMeasurement() && returnLooseQty == 0) {
                return BigDecimal.valueOf(Math.max(returnQty, 0));
            }
            return com.saitech.pos.util.PharmacyQuantityUtil.toPacksDecimal(returnQty, returnLooseQty, unitRatio);
        }

        private BigDecimal getOriginalPacksDecimal() {
            if (!isDecimalMeasurement() && originalItem.getLooseQuantity() == 0) {
                return BigDecimal.valueOf(Math.max(originalItem.getQuantity(), 1));
            }
            BigDecimal packs = com.saitech.pos.util.PharmacyQuantityUtil.toPacksDecimal(
                    originalItem.getQuantity(), originalItem.getLooseQuantity(), unitRatio);
            return packs.compareTo(BigDecimal.ZERO) > 0 ? packs : BigDecimal.ONE;
        }

        private String formatBaseUnitsForDisplay(int baseUnits) {
            return com.saitech.pos.util.PharmacyQuantityUtil.formatBaseUnitsAsPacks(baseUnits, unitRatio);
        }

        public String getAvailableDisplay() {
            if (isDecimalMeasurement()) {
                return formatBaseUnitsForDisplay(availableBaseUnits);
            }
            return String.valueOf(availableQty);
        }

        public String getPhysicalStockDisplay() {
            if (isDecimalMeasurement()) {
                return formatBaseUnitsForDisplay(physicalStock);
            }
            return String.valueOf(physicalStock);
        }

        public String getReturnQtyInputDisplay() {
            if (isDecimalMeasurement() || returnLooseQty > 0) {
                int returnBase = Math.max(returnQty, 0) * effectiveRatioInt() + Math.max(returnLooseQty, 0);
                return formatBaseUnitsForDisplay(returnBase);
            }
            return String.valueOf(returnQty);
        }

        /**
         * Parses and clamps edited return quantity text from the table cell.
         * Supports decimal inputs (e.g. {@code 0.50}, {@code 10.25}) for weight/length/volume lines
         * and whole integer pack counts for discrete items.
         *
         * @return {@code null} if accepted without clamping, or {@code [alertTitle, alertMessage]}
         */
        public String[] applyReturnQtyInput(String rawInput) {
            String trimmed = rawInput != null ? rawInput.trim() : "";
            String[] warning = null;

            if (isDecimalMeasurement()) {
                int requestedBase = com.saitech.pos.util.PharmacyQuantityUtil.parsePacksInputToBaseUnits(trimmed, unitRatio);
                int currentStockUnits = Math.max(0, physicalStock - stockUnitsFor(returnFreeQty, 0));
                int maxEligibleBase = Math.max(0, availableBaseUnits);
                int maxAllowedBase = Math.min(maxEligibleBase, currentStockUnits);

                if (requestedBase > maxAllowedBase) {
                    requestedBase = maxAllowedBase;
                    if (maxEligibleBase <= currentStockUnits) {
                        warning = new String[]{
                                "Limit Exceeded",
                                "Return quantity cannot exceed remaining eligible quantity (" + formatBaseUnitsForDisplay(maxEligibleBase) + ")"
                        };
                    } else {
                        warning = new String[]{
                                "Stock Shortage",
                                "Return quantity cannot exceed current physical stock (" + formatBaseUnitsForDisplay(currentStockUnits) + ")"
                        };
                    }
                }
                int ratioInt = effectiveRatioInt();
                this.returnQty = requestedBase / ratioInt;
                this.returnLooseQty = requestedBase % ratioInt;
            } else {
                int qty = 0;
                if (!trimmed.isEmpty()) {
                    try {
                        qty = Integer.parseInt(trimmed);
                    } catch (NumberFormatException ignored) {
                        qty = 0;
                    }
                }
                if (qty < 0) {
                    qty = 0;
                }
                int maxEligible = Math.max(0, availableQty);
                int currentStockUnits = Math.max(0, physicalStock - stockUnitsFor(returnFreeQty, 0));
                int stockCapWhole = maxWholeQuantityForStockUnits(currentStockUnits);
                int maxAllowed = Math.min(maxEligible, stockCapWhole);

                if (qty > maxAllowed) {
                    qty = maxAllowed;
                    if (maxEligible <= stockCapWhole) {
                        warning = new String[]{
                                "Limit Exceeded",
                                "Return quantity cannot exceed remaining eligible quantity (" + maxEligible + ")"
                        };
                    } else {
                        warning = new String[]{
                                "Stock Shortage",
                                "Return quantity cannot exceed current physical stock (" + currentStockUnits + " stock units)"
                        };
                    }
                }
                this.returnQty = qty;
                this.returnLooseQty = 0;
            }

            calculateNetAmount();
            return warning;
        }

        public void calculateNetAmount() {
            BigDecimal qty = getReturnPacksDecimal();
            if (qty.compareTo(BigDecimal.ZERO) <= 0) {
                this.taxableValue = BigDecimal.ZERO;
                this.taxAmount = BigDecimal.ZERO;
                this.cgstAmount = BigDecimal.ZERO;
                this.sgstAmount = BigDecimal.ZERO;
                this.igstAmount = BigDecimal.ZERO;
                this.cessAmount = BigDecimal.ZERO;
                this.discountAmount = BigDecimal.ZERO;
                this.netAmount = BigDecimal.ZERO;
                return;
            }

            BigDecimal originalQty = getOriginalPacksDecimal();
            
            // Prioritize proportional scaling if original totals are available
            if (originalItem.getNetAmount() != null && originalItem.getNetAmount().compareTo(BigDecimal.ZERO) > 0) {
                this.discountAmount = scale(originalItem.getDiscountAmount(), qty, originalQty);
                this.taxAmount = scale(originalItem.getTaxAmount(), qty, originalQty);
                this.cgstAmount = scale(originalItem.getCgstAmount(), qty, originalQty);
                this.sgstAmount = scale(originalItem.getSgstAmount(), qty, originalQty);
                this.igstAmount = scale(originalItem.getIgstAmount(), qty, originalQty);
                this.cessAmount = scale(originalItem.getCessAmount(), qty, originalQty);
                this.netAmount = scale(originalItem.getNetAmount(), qty, originalQty);
                this.taxableValue = this.netAmount.subtract(this.taxAmount).subtract(this.cessAmount)
                        .setScale(2, java.math.RoundingMode.HALF_UP);
            } else {
                // Fallback to rate-based calculation (ensures tests pass when netAmount isn't set)
                BigDecimal currentRate = (rate != null) ? rate : BigDecimal.ZERO;
                BigDecimal baseAmount = currentRate.multiply(qty).setScale(2, java.math.RoundingMode.HALF_UP);
                this.discountAmount = scale(originalItem.getDiscountAmount(), qty, originalQty);
                this.taxableValue = baseAmount.subtract(this.discountAmount);
                
                BigDecimal currentTaxRate = (taxPercent != null) ? taxPercent : BigDecimal.ZERO;
                
                com.saitech.pos.service.TaxCalculationService taxCalc = new com.saitech.pos.service.TaxCalculationService();
                com.saitech.pos.service.TaxCalculationService.TaxBreakdown breakdown = taxCalc.calculate(
                        this.taxableValue, 
                        currentTaxRate, 
                        originalItem.isInterstate() || (originalItem.getIgstAmount() != null && originalItem.getIgstAmount().compareTo(BigDecimal.ZERO) > 0), 
                        false,
                        originalItem.getCessPercent() != null ? originalItem.getCessPercent() : BigDecimal.ZERO
                );
                
                this.taxAmount = breakdown.getTotalTax();
                this.cgstAmount = breakdown.getCgst();
                this.sgstAmount = breakdown.getSgst();
                this.igstAmount = breakdown.getIgst();
                this.cessAmount = breakdown.getCessAmount();
                this.netAmount = breakdown.getNetAmount();
            }
        }

        public BigDecimal getUnitRatio() { return unitRatio; }

        private BigDecimal scale(BigDecimal amount, BigDecimal qty, BigDecimal originalQty) {
            if (amount == null) return BigDecimal.ZERO;
            return amount.multiply(qty).divide(originalQty, 2, java.math.RoundingMode.HALF_UP);
        }

        // Getters and Setters for PropertyValueFactory
        public int getPurchaseItemId() { return purchaseItemId; }
        public int getItemId() { return itemId; }
        public int getBatchId() { return batchId; }
        public Integer getVariantId() { return variantId; }
        public String getItemName() { return itemName; }
        public String getBatchNo() { return batchNo; }
        public int getPurchasedQty() { return purchasedQty; }
        public int getAvailableQty() { return availableQty; }
        public int getAvailableBaseUnits() { return availableBaseUnits; }
        public int getFreeQuantity() { return freeQuantity; }
        public int getEligibleFreeQty() { return eligibleFreeQty; }
        public int getPhysicalStock() { return physicalStock; }
        public int getReturnQty() { return returnQty; }
        public void setReturnQty(int returnQty) { this.returnQty = returnQty; }
        public int getReturnLooseQty() { return returnLooseQty; }
        public void setReturnLooseQty(int returnLooseQty) { this.returnLooseQty = returnLooseQty; }
        public int getReturnFreeQty() { return returnFreeQty; }
        public void setReturnFreeQty(int returnFreeQty) { this.returnFreeQty = returnFreeQty; }
        public boolean hasReturnQuantity() { return returnQty > 0 || returnLooseQty > 0 || returnFreeQty > 0; }
        public BigDecimal getRate() { return rate; }
        public BigDecimal getTaxPercent() { return taxPercent; }
        public BigDecimal getDiscountAmount() { return discountAmount; }
        public BigDecimal getTaxableValue() { return taxableValue; }
        public BigDecimal getTaxAmount() { return taxAmount; }
        public BigDecimal getCgstAmount() { return cgstAmount; }
        public BigDecimal getSgstAmount() { return sgstAmount; }
        public BigDecimal getIgstAmount() { return igstAmount; }
        public BigDecimal getNetAmount() { return netAmount; }
        public BigDecimal getCessAmount() { return cessAmount; }

        int stockUnitsFor(int wholeQuantity) {
            return stockUnitsFor(wholeQuantity, 0);
        }

        int stockUnitsFor(int wholeQuantity, int looseQuantity) {
            return com.saitech.pos.util.PharmacyQuantityUtil.computeStockUnits(
                    Math.max(wholeQuantity, 0), 0, Math.max(looseQuantity, 0), unitRatio, null, null);
        }

        int maxWholeQuantityForStockUnits(int stockUnits) {
            if (stockUnits <= 0) {
                return 0;
            }
            BigDecimal ratio = unitRatio != null && unitRatio.compareTo(BigDecimal.ZERO) > 0 ? unitRatio : BigDecimal.ONE;
            return BigDecimal.valueOf(stockUnits)
                    .divide(ratio, 0, java.math.RoundingMode.FLOOR)
                    .intValue();
        }
    }
}
