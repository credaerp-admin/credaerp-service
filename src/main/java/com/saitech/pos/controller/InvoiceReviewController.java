package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.*;
import com.saitech.pos.service.ProductResolutionService;
import com.saitech.pos.service.TaxCalculationService;
import com.saitech.pos.util.DatabaseUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.VBox;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import javafx.util.converter.BigDecimalStringConverter;
import javafx.util.converter.IntegerStringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saitech.pos.dao.SmartProcurementDraftDAO;

public class InvoiceReviewController {
    private static final Logger logger = LoggerFactory.getLogger(InvoiceReviewController.class);
    private static final BigDecimal MAX_NORMAL_ROUND_OFF = new BigDecimal("0.50");

    @FXML private ListView<InvoiceExtractedData> invoiceListView;
    @FXML private VBox workspaceContainer;
    
    // Invoice details fields
    @FXML private ComboBox<Vendor> vendorSearchComboBox;
    @FXML private Label vendorStatusBadge;
    @FXML private Label extractedGstinLabel;
    @FXML private TextField invoiceNoField;
    @FXML private DatePicker invoiceDatePicker;
    @FXML private TextField taxAmountField;
    @FXML private TextField grandTotalField;
    @FXML private TextField eWayBillNoField;
    @FXML private TextField otherChargesField;
    @FXML private TextField otherChargesReasonField;
    @FXML private ComboBox<String> itcEligibilityComboBox;
    
    // Line items table
    @FXML private TableView<InvoiceLineItem> itemsTable;
    
    // Item Resolution Workspace
    @FXML private Label selectedExtNameLabel;
    @FXML private Label itemStatusBadge;
    @FXML private Label linkedItemLabel;
    @FXML private TextField itemSearchField;
    @FXML private ListView<Item> searchResultsListView;
    @FXML private Button linkProductBtn;
    @FXML private Button createNewItemBtn;
    @FXML private Button autoCreateAllBtn;
    
    @FXML private ComboBox<String> paymentModeComboBox;
    @FXML private ComboBox<String> paymentStatusComboBox;
    @FXML private HBox partialPaymentHBox;
    @FXML private TextField paidAmountField;
    
    // Footer details
    @FXML private Label overallSummaryLabel;
    @FXML private Button commitAllBtn;
    @FXML private Button closeBtn;

    private final ObservableList<InvoiceExtractedData> invoices = FXCollections.observableArrayList();
    private InvoiceExtractedData selectedInvoice;
    private InvoiceLineItem selectedItem;
    
    private final VendorDAO vendorDAO = new VendorDAO();
    private final ItemDAO itemDAO = new ItemDAO();
    private final PurchaseDAO purchaseDAO = new PurchaseDAO();
    private final ProductResolutionService productResolutionService = new ProductResolutionService();
    private final TaxCalculationService taxCalculationService = new TaxCalculationService();
    
    private final List<Vendor> allVendors = new ArrayList<>();
    private final List<Tax> allTaxes = new ArrayList<>();
    private final Map<BigDecimal, Tax> taxPercentMap = new HashMap<>();
    private final SmartProcurementDraftDAO smartProcurementDraftDAO = new SmartProcurementDraftDAO();
    private final ObjectMapper smartProcurementObjectMapper = new ObjectMapper();
    private UUID smartProcurementDraftId;

    @FXML
    public void initialize() {
        loadInitialData();
        setupInvoiceListView();
        setupItemsTable();
        setupItemResolutionWorkspace();
        setupVendorComboBox();

        taxAmountField.textProperty().addListener((obs, oldV, newV) -> {
            if (selectedInvoice != null && newV != null && taxAmountField.isFocused()) {
                try {
                    selectedInvoice.setTaxAmount(newV.isBlank() ? BigDecimal.ZERO : new BigDecimal(newV.replaceAll("[^0-9.]", "")));
                    recalculateInvoiceTotals();
                } catch (NumberFormatException ignored) {}
            }
        });
        
        grandTotalField.textProperty().addListener((obs, oldV, newV) -> {
            if (selectedInvoice != null && newV != null && grandTotalField.isFocused()) {
                try {
                    selectedInvoice.setGrandTotal(newV.isBlank() ? BigDecimal.ZERO : new BigDecimal(newV.replaceAll("[^0-9.]", "")));
                    recalculateInvoiceTotals();
                } catch (NumberFormatException ignored) {}
            }
        });

        if (otherChargesField != null) {
            otherChargesField.textProperty().addListener((obs, oldV, newV) -> {
                if (selectedInvoice != null && newV != null && otherChargesField.isFocused()) {
                    try {
                        selectedInvoice.setOtherCharges(newV.isBlank() ? BigDecimal.ZERO : new BigDecimal(newV.replaceAll("[^0-9.]", "")));
                        recalculateInvoiceTotals();
                    } catch (NumberFormatException ignored) {}
                }
            });
        }
        if (otherChargesReasonField != null) {
            otherChargesReasonField.textProperty().addListener((obs, oldV, newV) -> {
                if (selectedInvoice != null && otherChargesReasonField.isFocused()) {
                    selectedInvoice.setOtherChargesReason(newV != null ? newV.trim() : null);
                }
            });
        }
        if (eWayBillNoField != null) {
            eWayBillNoField.textProperty().addListener((obs, oldV, newV) -> {
                if (selectedInvoice != null && eWayBillNoField.isFocused()) {
                    selectedInvoice.setEWayBillNo(newV != null ? newV.trim() : null);
                }
            });
        }
        setupItcEligibilityComboBox();
        setupPaymentWorkflow();
    }

    public void setInvoices(List<InvoiceExtractedData> dataList) {
        invoices.clear();
        for (InvoiceExtractedData invoice : dataList) {
            if (invoice.getMatchedVendorId() <= 0) {
                Vendor fuzzyMatch = fuzzySearchVendor(invoice.getVendorName(), invoice.getVendorGstin());
                if (fuzzyMatch != null) {
                    invoice.setMatchedVendorId(fuzzyMatch.getId());
                    invoice.setMatchedVendorName(fuzzyMatch.getName());
                    invoice.setStatus("READY");
                } else {
                    invoice.setStatus("NEW_VENDOR");
                }
            }

            invoices.add(invoice);
        }
        if (!invoices.isEmpty()) {
            invoiceListView.getSelectionModel().select(0);
        }
        updateOverallSummary();
        persistSmartProcurementDraft("REVIEW");
    }

    private void persistSmartProcurementDraft(String status) {
        if (invoices.isEmpty()) return;
        try {
            if (smartProcurementDraftId == null) smartProcurementDraftId = UUID.randomUUID();
            String payload = smartProcurementObjectMapper.writeValueAsString(invoices);
            smartProcurementDraftDAO.save(smartProcurementDraftId, status,
                    invoices.get(0).getFilePath(), payload);
        } catch (Exception e) {
            logger.warn("Could not persist Smart Scan draft {}: {}", smartProcurementDraftId, e.getMessage());
        }
    }

    private void loadInitialData() {
        try {
            allVendors.addAll(vendorDAO.getAllVendors());
            
            // Load tax codes for auto-resolving tax percent
            List<Tax> taxes = new com.saitech.pos.dao.TaxDAO().getAll();
            if (taxes != null) {
                allTaxes.addAll(taxes);
                for (Tax t : taxes) {
                    taxPercentMap.put(t.getPercentage(), t);
                }
            }
        } catch (Exception e) {
            logger.error("Failed to load initial data in InvoiceReviewController", e);
        }
    }

    private void setupInvoiceListView() {
        invoiceListView.setItems(invoices);
        invoiceListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(InvoiceExtractedData item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    String fileName = item.getFilePath() != null ? new java.io.File(item.getFilePath()).getName() : "Invoice";
                    String text = String.format("%s\n(Inv: %s)", fileName, item.getInvoiceNumber() != null ? item.getInvoiceNumber() : "N/A");
                    setText(text);
                    
                    // Simple styling based on status
                    if ("READY".equals(item.getStatus())) {
                        setStyle("-fx-border-color: #10b981; -fx-border-width: 0 0 0 4; -fx-padding: 5;");
                    } else if ("NEW_VENDOR".equals(item.getStatus())) {
                        setStyle("-fx-border-color: #eab308; -fx-border-width: 0 0 0 4; -fx-padding: 5;");
                    } else {
                        setStyle("-fx-border-color: #ef4444; -fx-border-width: 0 0 0 4; -fx-padding: 5;");
                    }
                }
            }
        });

        invoiceListView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                selectInvoice(newVal);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void setupItemsTable() {
        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();

        TableColumn<InvoiceLineItem, String> nameCol = new TableColumn<>("Extracted Name");
        nameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        nameCol.setPrefWidth(220);
        nameCol.setEditable(false);

        TableColumn<InvoiceLineItem, String> manufacturerCol = new TableColumn<>("Manufacturer");
        manufacturerCol.setCellValueFactory(new PropertyValueFactory<>("manufacturerName"));
        manufacturerCol.setCellFactory(TextFieldTableCell.forTableColumn());
        manufacturerCol.setOnEditCommit(event -> event.getRowValue().setManufacturerName(event.getNewValue()));
        manufacturerCol.setPrefWidth(130);

        TableColumn<InvoiceLineItem, String> sizeCol = new TableColumn<>("Size");
        sizeCol.setCellValueFactory(new PropertyValueFactory<>("size"));
        sizeCol.setCellFactory(TextFieldTableCell.forTableColumn());
        sizeCol.setOnEditCommit(event -> event.getRowValue().setSize(event.getNewValue()));
        sizeCol.setPrefWidth(65);
        sizeCol.setVisible(!isPharmacy);

        TableColumn<InvoiceLineItem, String> colorCol = new TableColumn<>("Color");
        colorCol.setCellValueFactory(new PropertyValueFactory<>("color"));
        colorCol.setCellFactory(TextFieldTableCell.forTableColumn());
        colorCol.setOnEditCommit(event -> event.getRowValue().setColor(event.getNewValue()));
        colorCol.setPrefWidth(80);
        colorCol.setVisible(!isPharmacy);

        TableColumn<InvoiceLineItem, String> batchCol = new TableColumn<>("Batch");
        batchCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        batchCol.setCellFactory(TextFieldTableCell.forTableColumn());
        batchCol.setOnEditCommit(event -> {
            event.getRowValue().setBatchNo(event.getNewValue());
            recalculateInvoiceTotals();
        });
        batchCol.setPrefWidth(85);
        batchCol.setVisible(isPharmacy);

        TableColumn<InvoiceLineItem, String> expCol = new TableColumn<>("Expiry");
        expCol.setCellValueFactory(new PropertyValueFactory<>("expiryDate"));
        expCol.setCellFactory(TextFieldTableCell.forTableColumn());
        expCol.setOnEditCommit(event -> {
            event.getRowValue().setExpiryDate(event.getNewValue());
            recalculateInvoiceTotals();
        });
        expCol.setPrefWidth(75);
        expCol.setVisible(isPharmacy);

        TableColumn<InvoiceLineItem, String> uomCol = new TableColumn<>("UOM");
        uomCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getUom() != null && !cell.getValue().getUom().isBlank() ? cell.getValue().getUom() : "PCS"));
        uomCol.setCellFactory(TextFieldTableCell.forTableColumn());
        uomCol.setOnEditCommit(event -> {
            String uom = event.getNewValue() != null ? event.getNewValue().trim().toUpperCase() : "PCS";
            InvoiceLineItem line = event.getRowValue();
            line.setUom(uom);
            BigDecimal mult = com.saitech.pos.util.PharmacyQuantityUtil.subUnitMultiplierForUom(uom);
            if (mult.compareTo(BigDecimal.ONE) > 0) {
                line.setEffectivePackSize(mult);
                line.setPackSize(mult);
            }
            line.setPackSizeOverridden(false);
            recalculateInvoiceTotals();
        });
        uomCol.setPrefWidth(60);
        uomCol.setVisible(!isPharmacy);

        TableColumn<InvoiceLineItem, BigDecimal> qtyCol = new TableColumn<>("Net Qty");
        qtyCol.setCellValueFactory(cell -> new javafx.beans.property.SimpleObjectProperty<>(
                cell.getValue().getEffectiveDecimalQuantity()));
        qtyCol.setCellFactory(TextFieldTableCell.forTableColumn(new BigDecimalStringConverter()));
        qtyCol.setOnEditCommit(event -> {
            BigDecimal val = event.getNewValue();
            event.getRowValue().setDecimalQuantity(val != null && val.compareTo(BigDecimal.ZERO) >= 0 ? val : BigDecimal.ZERO);
            recalculateInvoiceTotals();
        });
        qtyCol.setPrefWidth(75);

        TableColumn<InvoiceLineItem, Integer> freeQtyCol = new TableColumn<>("Free Qty");
        freeQtyCol.setCellValueFactory(new PropertyValueFactory<>("freeQuantity"));
        freeQtyCol.setCellFactory(TextFieldTableCell.forTableColumn(new IntegerStringConverter()));
        freeQtyCol.setOnEditCommit(event -> {
            event.getRowValue().setFreeQuantity(event.getNewValue() != null ? event.getNewValue() : 0);
            recalculateInvoiceTotals();
        });
        freeQtyCol.setPrefWidth(70);

        TableColumn<InvoiceLineItem, BigDecimal> packSizeCol = new TableColumn<>("Pack/Unit Mult");
        packSizeCol.setCellValueFactory(new PropertyValueFactory<>("effectivePackSize"));
        packSizeCol.setCellFactory(TextFieldTableCell.forTableColumn(new BigDecimalStringConverter()));
        packSizeCol.setEditable(true);
        packSizeCol.setOnEditCommit(event -> {
            BigDecimal val = event.getNewValue();
            if (val == null || val.compareTo(BigDecimal.ONE) < 0) {
                showAlert("Invalid Pack Size", "Pack Size must be 1 or greater.");
                event.getTableView().refresh();
                return;
            }
            event.getRowValue().setEffectivePackSize(val);
            event.getRowValue().setPackSize(val);
            event.getRowValue().setPackSizeOverridden(true);
            recalculateInvoiceTotals();
        });
        packSizeCol.setPrefWidth(80);

        TableColumn<InvoiceLineItem, BigDecimal> ptrCol = new TableColumn<>("PTR");
        ptrCol.setCellValueFactory(new PropertyValueFactory<>("ptr"));
        ptrCol.setCellFactory(TextFieldTableCell.forTableColumn(new BigDecimalStringConverter()));
        ptrCol.setOnEditCommit(event -> {
            BigDecimal val = event.getNewValue() != null ? event.getNewValue() : BigDecimal.ZERO;
            event.getRowValue().setPtr(val);
            BigDecimal disc = event.getRowValue().getDiscountPercent() != null ? event.getRowValue().getDiscountPercent() : BigDecimal.ZERO;
            if (val.compareTo(BigDecimal.ZERO) > 0 && disc.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal multiplier = new BigDecimal("100").subtract(disc).divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
                event.getRowValue().setPurchaseRate(val.multiply(multiplier).setScale(2, RoundingMode.HALF_UP));
            } else if (val.compareTo(BigDecimal.ZERO) > 0) {
                event.getRowValue().setPurchaseRate(val);
            }
            recalculateInvoiceTotals();
        });
        ptrCol.setPrefWidth(70);

        TableColumn<InvoiceLineItem, BigDecimal> discCol = new TableColumn<>("Disc %");
        discCol.setCellValueFactory(new PropertyValueFactory<>("discountPercent"));
        discCol.setCellFactory(TextFieldTableCell.forTableColumn(new BigDecimalStringConverter()));
        discCol.setOnEditCommit(event -> {
            BigDecimal disc = event.getNewValue() != null ? event.getNewValue() : BigDecimal.ZERO;
            event.getRowValue().setDiscountPercent(disc);
            BigDecimal ptr = event.getRowValue().getPtr();
            if (ptr != null && ptr.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal multiplier = new BigDecimal("100").subtract(disc).divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
                event.getRowValue().setPurchaseRate(ptr.multiply(multiplier).setScale(2, RoundingMode.HALF_UP));
            }
            recalculateInvoiceTotals();
        });
        discCol.setPrefWidth(60);

        TableColumn<InvoiceLineItem, BigDecimal> rateCol = new TableColumn<>("Pur. Rate");
        rateCol.setCellValueFactory(new PropertyValueFactory<>("purchaseRate"));
        rateCol.setCellFactory(TextFieldTableCell.forTableColumn(com.saitech.pos.util.UiUtil.twoDecimalStringConverter()));
        rateCol.setOnEditCommit(event -> {
            event.getRowValue().setPurchaseRate(event.getNewValue() != null ? event.getNewValue() : BigDecimal.ZERO);
            recalculateInvoiceTotals();
        });
        rateCol.setPrefWidth(75);

        TableColumn<InvoiceLineItem, BigDecimal> mrpCol = new TableColumn<>("MRP");
        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        mrpCol.setCellFactory(TextFieldTableCell.forTableColumn(com.saitech.pos.util.UiUtil.twoDecimalStringConverter()));
        mrpCol.setOnEditCommit(event -> {
            event.getRowValue().setMrp(event.getNewValue() != null ? event.getNewValue() : BigDecimal.ZERO);
            recalculateInvoiceTotals();
        });
        mrpCol.setPrefWidth(75);

        TableColumn<InvoiceLineItem, BigDecimal> saleCol = new TableColumn<>("Sale Price");
        saleCol.setCellValueFactory(new PropertyValueFactory<>("sellingRate"));
        saleCol.setCellFactory(TextFieldTableCell.forTableColumn(com.saitech.pos.util.UiUtil.twoDecimalStringConverter()));
        saleCol.setOnEditCommit(event -> {
            event.getRowValue().setSellingRate(event.getNewValue() != null ? event.getNewValue() : BigDecimal.ZERO);
        });
        saleCol.setPrefWidth(80);
        saleCol.setVisible(!com.saitech.pos.util.FeatureFlags.isPharmacy());

        TableColumn<InvoiceLineItem, BigDecimal> wholesaleCol = new TableColumn<>("Wholesale");
        wholesaleCol.setCellValueFactory(new PropertyValueFactory<>("wholesaleRate"));
        wholesaleCol.setCellFactory(TextFieldTableCell.forTableColumn(com.saitech.pos.util.UiUtil.twoDecimalStringConverter()));
        wholesaleCol.setOnEditCommit(event -> {
            event.getRowValue().setWholesaleRate(event.getNewValue() != null ? event.getNewValue() : BigDecimal.ZERO);
        });
        wholesaleCol.setPrefWidth(80);
        wholesaleCol.setVisible(!com.saitech.pos.util.FeatureFlags.isPharmacy()
                && com.saitech.pos.util.Capabilities.supportsPartyPricing());

        TableColumn<InvoiceLineItem, BigDecimal> taxCol = new TableColumn<>("GST %");
        taxCol.setCellValueFactory(new PropertyValueFactory<>("taxPercent"));
        taxCol.setCellFactory(TextFieldTableCell.forTableColumn(new BigDecimalStringConverter()));
        taxCol.setOnEditCommit(event -> {
            BigDecimal val = event.getNewValue() != null ? event.getNewValue() : BigDecimal.ZERO;
            event.getRowValue().setTaxPercent(val);
            BigDecimal half = val.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
            event.getRowValue().setCgstPercent(half);
            event.getRowValue().setSgstPercent(half);
            recalculateInvoiceTotals();
        });
        taxCol.setPrefWidth(65);

        TableColumn<InvoiceLineItem, String> linkCol = new TableColumn<>("Linked Product");
        linkCol.setCellValueFactory(cell -> {
            String name = cell.getValue().getMatchedItemName();
            if (name == null) return new SimpleStringProperty("⚠ UNLINKED — Click + Create Item or Link");
            String vName = cell.getValue().getMatchedVariantName();
            return new SimpleStringProperty(vName != null && !vName.isBlank() ? name + " [" + vName + "]" : name);
        });
        linkCol.setPrefWidth(190);
        linkCol.setEditable(false);

        TableColumn<InvoiceLineItem, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getStatus()));
        statusCol.setPrefWidth(80);

        itemsTable.getColumns().addAll(
                nameCol, manufacturerCol, sizeCol, colorCol, batchCol, expCol, uomCol, packSizeCol, qtyCol, freeQtyCol, ptrCol, discCol, rateCol, mrpCol, saleCol, wholesaleCol, taxCol, linkCol, statusCol
        ); itemsTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                selectItem(newVal);
            }
        });
    }

    private void setupItemResolutionWorkspace() {
        searchResultsListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Item item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    javafx.scene.layout.VBox cellBox = new javafx.scene.layout.VBox(2);
                    cellBox.setPadding(new javafx.geometry.Insets(4, 6, 4, 6));
                    
                    Label nameLabel = new Label(item.getName());
                    nameLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #1e293b;");
                    nameLabel.setWrapText(true);
                    nameLabel.setMaxWidth(Double.MAX_VALUE);
                    
                    String details = String.format("MRP: ₹%.2f  |  Stock: %d  |  GST: %s%%",
                            item.getMrp() != null ? item.getMrp() : java.math.BigDecimal.ZERO,
                            item.getCurrentStock(),
                            item.getTaxPercentage() != null ? item.getTaxPercentage().stripTrailingZeros().toPlainString() : "0");
                    if (item.getHsnCode() != null && !item.getHsnCode().isEmpty()) {
                        details += "  |  HSN: " + item.getHsnCode();
                    }
                    Label detailsLabel = new Label(details);
                    detailsLabel.setStyle("-fx-font-size: 10px; -fx-text-fill: #64748b;");
                    
                    cellBox.getChildren().addAll(nameLabel, detailsLabel);
                    setGraphic(cellBox);
                    setText(null);
                }
            }
        });

        // Search trigger
        itemSearchField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && newVal.trim().length() > 2) {
                executeItemSearch(newVal.trim());
            }
        });
    }

    private void setupItcEligibilityComboBox() {
        if (itcEligibilityComboBox != null) {
            itcEligibilityComboBox.setItems(FXCollections.observableArrayList("ELIGIBLE", "BLOCKED", "REVERSED"));
            itcEligibilityComboBox.setValue("ELIGIBLE");
        }
    }

    private void setupPaymentWorkflow() {
        paymentModeComboBox.setItems(FXCollections.observableArrayList("Cash", "Card", "UPI", "Bank Transfer", "Credit"));
        paymentStatusComboBox.setItems(FXCollections.observableArrayList("Pending", "Paid", "Partially Paid"));
        
        paymentStatusComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            boolean isPartial = "Partially Paid".equals(newVal);
            partialPaymentHBox.setVisible(isPartial);
            partialPaymentHBox.setManaged(isPartial);
            if (selectedInvoice != null && newVal != null) {
                selectedInvoice.setPaymentStatus(newVal);
            }
        });

        paymentModeComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (selectedInvoice != null && newVal != null) {
                selectedInvoice.setPaymentMode(newVal);
            }
        });

        paidAmountField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (selectedInvoice != null && newVal != null && !newVal.isEmpty()) {
                try {
                    selectedInvoice.setPaidAmount(new BigDecimal(newVal));
                } catch (NumberFormatException e) {
                    // Ignore invalid input
                }
            }
        });
    }

    private void setupVendorComboBox() {
        vendorSearchComboBox.setItems(FXCollections.observableArrayList(allVendors));
        vendorSearchComboBox.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Vendor v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || v == null) {
                    setText(null);
                } else {
                    setText(v.getName() + " (GSTIN: " + (v.getGstNo() != null ? v.getGstNo() : "N/A") + ")");
                }
            }
        });
        
        vendorSearchComboBox.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(Vendor v) {
                return v == null ? "" : v.getName() + " (GSTIN: " + (v.getGstNo() != null ? v.getGstNo() : "N/A") + ")";
            }

            @Override
            public Vendor fromString(String string) {
                return null;
            }
        });

        // Custom string converter to search/select
        vendorSearchComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && selectedInvoice != null) {
                selectedInvoice.setMatchedVendorId(newVal.getId());
                selectedInvoice.setMatchedVendorName(newVal.getName());
                selectedInvoice.setVendorName(newVal.getName());
                selectedInvoice.setVendorGstin(newVal.getGstNo());
                selectedInvoice.setVendorAddress(newVal.getAddress());
                
                selectedInvoice.setStatus("READY");
                updateInvoiceStatusBadge();
                invoiceListView.refresh();
            }
        });
    }

    private void selectInvoice(InvoiceExtractedData invoice) {
        // Sync any edits from the previous invoice back to its model
        syncCurrentInvoiceFromUI();
        
        this.selectedInvoice = invoice;
        
        // Populate fields
        invoiceNoField.setText(invoice.getInvoiceNumber());
        extractedGstinLabel.setText("Extracted GSTIN: " + (invoice.getVendorGstin() != null ? invoice.getVendorGstin() : "None"));
        if (eWayBillNoField != null) {
            eWayBillNoField.setText(invoice.getEWayBillNo() != null ? invoice.getEWayBillNo() : "");
        }
        if (otherChargesField != null) {
            otherChargesField.setText(invoice.getOtherCharges() != null && invoice.getOtherCharges().compareTo(BigDecimal.ZERO) > 0
                    ? String.format("%.2f", invoice.getOtherCharges()) : "");
        }
        if (otherChargesReasonField != null) {
            otherChargesReasonField.setText(invoice.getOtherChargesReason() != null ? invoice.getOtherChargesReason() : "");
        }
        invoiceDatePicker.setValue(parseFlexibleInvoiceDate(invoice.getInvoiceDate()));

        // Set matching vendor
        if (invoice.getMatchedVendorId() > 0) {
            for (Vendor v : allVendors) {
                if (v.getId() == invoice.getMatchedVendorId()) {
                    vendorSearchComboBox.getSelectionModel().select(v);
                    break;
                }
            }
        } else {
            // Check if fuzzy match is possible
            vendorSearchComboBox.getSelectionModel().clearSelection();
            Vendor fuzzyMatch = fuzzySearchVendor(invoice.getVendorName(), invoice.getVendorGstin());
            if (fuzzyMatch != null) {
                vendorSearchComboBox.getSelectionModel().select(fuzzyMatch);
                invoice.setMatchedVendorId(fuzzyMatch.getId());
                invoice.setMatchedVendorName(fuzzyMatch.getName());
            } else {
                invoice.setStatus("NEW_VENDOR");
            }
        }

        updateInvoiceStatusBadge();

        // Run fuzzy resolution for items
        productResolutionService.resolveItems(invoice.getItems());

        // Bind table
        itemsTable.setItems(FXCollections.observableArrayList(invoice.getItems()));
        if (!invoice.getItems().isEmpty()) {
            itemsTable.getSelectionModel().select(0);
        } else {
            clearItemResolutionPane();
        }

        // Payment Workflow bindings
        paymentModeComboBox.getSelectionModel().select(invoice.getPaymentMode() != null ? invoice.getPaymentMode() : "Cash");
        paymentStatusComboBox.getSelectionModel().select(invoice.getPaymentStatus() != null ? invoice.getPaymentStatus() : "Paid");
        paidAmountField.setText(invoice.getPaidAmount() != null ? invoice.getPaidAmount().toString() : "0");

        recalculateInvoiceTotals();
    }

    private void updateInvoiceStatusBadge() {
        if (selectedInvoice == null) return;
        
        if (selectedInvoice.getMatchedVendorId() > 0) {
            vendorStatusBadge.setText("MATCHED");
            vendorStatusBadge.setStyle("-fx-background-color: #10b981; -fx-text-fill: white; -fx-background-radius: 3; -fx-padding: 2 6;");
        } else {
            vendorStatusBadge.setText("NEW VENDOR");
            vendorStatusBadge.setStyle("-fx-background-color: #eab308; -fx-text-fill: white; -fx-background-radius: 3; -fx-padding: 2 6;");
        }
    }

    private Vendor fuzzySearchVendor(String name, String gstin) {
        if (gstin != null && !gstin.trim().isEmpty()) {
            String cleanGstin = gstin.trim().replaceAll("[^a-zA-Z0-9]", "");
            for (Vendor v : allVendors) {
                if (v.getGstNo() != null) {
                    String cleanVGstin = v.getGstNo().trim().replaceAll("[^a-zA-Z0-9]", "");
                    if (cleanVGstin.equalsIgnoreCase(cleanGstin)) {
                        return v;
                    }
                }
            }
        }
        if (name != null && !name.trim().isEmpty()) {
            String cleanName = name.trim().toLowerCase();
            // 1. Try exact case-insensitive match
            for (Vendor v : allVendors) {
                if (v.getName() != null && v.getName().trim().equalsIgnoreCase(cleanName)) {
                    return v;
                }
            }
            // 2. Try contains/starts-with match
            for (Vendor v : allVendors) {
                if (v.getName() != null) {
                    String vName = v.getName().trim().toLowerCase();
                    if (vName.contains(cleanName) || cleanName.contains(vName)) {
                        return v;
                    }
                }
            }
            // 3. Fallback to similarity
            for (Vendor v : allVendors) {
                if (v.getName() != null && ProductResolutionService.getSimilarity(name, v.getName()) >= 0.75) {
                    return v;
                }
            }
        }
        return null;
    }

    private void selectItem(InvoiceLineItem lineItem) {
        this.selectedItem = lineItem;
        
        selectedExtNameLabel.setText(lineItem.getItemName());
        itemStatusBadge.setText(lineItem.getStatus());
        
        // Badge color
        if ("MATCHED".equals(lineItem.getStatus())) {
            itemStatusBadge.setStyle("-fx-background-color: #10b981; -fx-text-fill: white; -fx-background-radius: 4; -fx-padding: 2 6;");
            linkedItemLabel.setText(lineItem.getMatchedItemName());
            linkedItemLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #10b981;");
        } else if ("FUZZY".equals(lineItem.getStatus())) {
            itemStatusBadge.setStyle("-fx-background-color: #eab308; -fx-text-fill: white; -fx-background-radius: 4; -fx-padding: 2 6;");
            linkedItemLabel.setText(lineItem.getMatchedItemName() + " (Confirm?)");
            linkedItemLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #eab308;");
        } else {
            itemStatusBadge.setStyle("-fx-background-color: #ef4444; -fx-text-fill: white; -fx-background-radius: 4; -fx-padding: 2 6;");
            linkedItemLabel.setText("⚠ Not in Inventory — Please link to existing item or add in Inventory first");
            linkedItemLabel.setStyle("-fx-font-size: 12px; -fx-font-weight: bold; -fx-text-fill: #ef4444;");
        }

        // Trigger search
        itemSearchField.setText(lineItem.getItemName());
        executeItemSearch(lineItem.getItemName());
        if ("FUZZY".equals(lineItem.getStatus()) && lineItem.getMatchedItemId() > 0) {
            boolean candidateVisible = searchResultsListView.getItems().stream()
                    .anyMatch(item -> item.getId() == lineItem.getMatchedItemId());
            if (!candidateVisible) {
                Item suggestedMatch = itemDAO.getItemById(lineItem.getMatchedItemId());
                if (suggestedMatch != null) {
                    searchResultsListView.getItems().add(0, suggestedMatch);
                }
            }
        }
    }

    private void clearItemResolutionPane() {
        selectedExtNameLabel.setText("(No item selected)");
        itemStatusBadge.setText("UNRESOLVED");
        itemStatusBadge.setStyle("-fx-background-color: #64748b; -fx-text-fill: white; -fx-background-radius: 4; -fx-padding: 2 6;");
        linkedItemLabel.setText("Not Linked");
        linkedItemLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #64748b;");
        searchResultsListView.getItems().clear();
        itemSearchField.clear();
    }

    private void executeItemSearch(String query) {
        List<Item> results = itemDAO.searchItems(query);
        searchResultsListView.setItems(FXCollections.observableArrayList(results));
    }

    @FXML
    private void handleSearchItems(ActionEvent event) {
        String q = itemSearchField.getText();
        if (q != null && !q.trim().isEmpty()) {
            executeItemSearch(q.trim());
        }
    }

    @FXML
    private void handleLinkProduct(ActionEvent event) {
        if (selectedItem == null) return;
        Item matched = searchResultsListView.getSelectionModel().getSelectedItem();
        if (matched == null) {
            showAlert("Selection Error", "Please select a product from search results to link.");
            return;
        }

        selectedItem.setMatchedItemId(matched.getId());
        selectedItem.setMatchedItemName(matched.getName());
        selectedItem.setMatchedVariantId(0);
        selectedItem.setMatchedVariantName(null);
        selectedItem.setStatus("MATCHED");

        if (!com.saitech.pos.util.FeatureFlags.isPharmacy()) {
            List<ItemVariant> variants = new com.saitech.pos.dao.ItemVariantDAO().getVariantsByItemId(matched.getId());
            if (variants != null && !variants.isEmpty()) {
                ItemVariant autoVar = variants.stream().filter(v ->
                        (selectedItem.getSize() != null && selectedItem.getSize().equalsIgnoreCase(v.getSize())) &&
                        (selectedItem.getColor() == null || selectedItem.getColor().isBlank() || selectedItem.getColor().equalsIgnoreCase(v.getColor()))
                ).findFirst().orElse(null);

                if (autoVar == null) {
                    ChoiceDialog<ItemVariant> dialog = new ChoiceDialog<>(variants.get(0), variants);
                    dialog.setTitle("Select Size / Color Variant");
                    dialog.setHeaderText("Link extracted line to a variant of " + matched.getName());
                    dialog.setContentText("Variant:");
                    autoVar = dialog.showAndWait().orElse(null);
                }
                if (autoVar != null) {
                    selectedItem.setMatchedVariantId(autoVar.getId());
                    selectedItem.setMatchedVariantName(autoVar.getDisplayLabel());
                }
            }
        }
        
        // Copy standard HSN code if missing from invoice
        if (selectedItem.getHsnCode() == null || selectedItem.getHsnCode().trim().isEmpty()) {
            selectedItem.setHsnCode(matched.getHsnCode());
        }
        
        // Copy standard database tax details (unless apparel dynamic GST already extracted)
        CompanySettings compSettings = CompanySettingsDAO.getCachedSettings();
        boolean keepExtractedTax = !com.saitech.pos.util.FeatureFlags.isPharmacy()
                && compSettings != null && compSettings.isApparelGstSlabEnabled()
                && selectedItem.getTaxPercent() != null && selectedItem.getTaxPercent().compareTo(BigDecimal.ZERO) > 0;
        if (!keepExtractedTax && (selectedItem.getTaxPercent() == null
                || selectedItem.getTaxPercent().compareTo(BigDecimal.ZERO) <= 0)) {
            selectedItem.setTaxPercent(matched.getTaxPercentage());
            BigDecimal half = matched.getTaxPercentage().divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
            selectedItem.setCgstPercent(half);
            selectedItem.setSgstPercent(half);
        }

        selectedItem.setEffectivePackSize(resolveProcurementPackSizeOverride(
                selectedItem.getEffectivePackSize(), matched.getEffectivePackSize(), selectedItem.isPackSizeOverridden()));
        selectedItem.setPackSize(selectedItem.getEffectivePackSize());

        itemsTable.refresh();
        selectItem(selectedItem); // update badge
        recalculateInvoiceTotals();
    }

    @FXML
    private void handleCreateNewItem(ActionEvent event) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.MASTER_DATA_EDIT, null)) {
            return;
        }
        if (selectedItem == null) {
            showAlert("Selection Required", "Please select a line item from the table first.");
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/item_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
            dialogStage.setTitle(isPharmacy ? "Create New Medicine" : "Create New Product");
            dialogStage.setScene(com.saitech.pos.util.UiUtil.createStyledScene(getClass(), page));
            com.saitech.pos.util.UiUtil.configureResponsiveModal(dialogStage, createNewItemBtn.getScene().getWindow(), 880, 660);

            ItemFormController controller = loader.getController();
            Item prefill = buildItemFromLine(selectedItem);
            controller.setItem(prefill);

            dialogStage.showAndWait();

            if (controller.isSaveClicked() && controller.getCurrentItem() != null) {
                Item saved = controller.getCurrentItem();
                Item reloaded = saved.getId() > 0 ? itemDAO.getItemById(saved.getId()) : saved;
                if (reloaded == null) {
                    reloaded = saved;
                }
                linkLineToCreatedItem(selectedItem, reloaded);
                // Auto-link any sibling lines on the same invoice with matching extracted name
                if (selectedInvoice != null && selectedItem.getItemName() != null) {
                    for (InvoiceLineItem sibling : selectedInvoice.getItems()) {
                        if (sibling != selectedItem && sibling.getMatchedItemId() <= 0
                                && sibling.getItemName() != null
                                && sameAutoCreateIdentity(selectedItem, sibling)) {
                            linkLineToCreatedItem(sibling, reloaded);
                        }
                    }
                }
                itemsTable.refresh();
                selectItem(selectedItem);
                recalculateInvoiceTotals();
            }
        } catch (Exception e) {
            logger.error("Error creating new item from Smart Scan", e);
            showAlert("Error", "Could not open Item Form: " + e.getMessage());
        }
    }

    @FXML
    private void handleAutoCreateAllMissingItems(ActionEvent event) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.MASTER_DATA_EDIT, null)) {
            return;
        }
        if (selectedInvoice == null || selectedInvoice.getItems().isEmpty()) {
            showAlert("No Items", "No scanned invoice items loaded.");
            return;
        }
        List<InvoiceLineItem> missing = new ArrayList<>();
        long fuzzyMatches = selectedInvoice.getItems().stream()
                .filter(line -> "FUZZY".equals(line.getStatus()))
                .count();
        for (InvoiceLineItem line : selectedInvoice.getItems()) {
            if (!"FUZZY".equals(line.getStatus())
                    && (line.getMatchedItemId() <= 0 || "NEW".equals(line.getStatus())
                    || "UNRESOLVED".equals(line.getStatus()))) {
                missing.add(line);
            }
        }
        if (missing.isEmpty()) {
            if (fuzzyMatches > 0) {
                showAlert("Manual Review Required",
                        "Suggested inventory matches are waiting for your verification. Confirm them before creating any new items.");
            } else {
                showAlert("All Linked", "All items on this invoice are already linked to inventory.");
            }
            return;
        }

        if (com.saitech.pos.util.FeatureFlags.isPharmacy()
                && missing.stream().anyMatch(line -> line.getMrp() == null || line.getMrp().compareTo(BigDecimal.ZERO) <= 0)) {
            showAlert("Manual Review Required",
                    "One or more new medicines have no printed MRP. Enter and verify the MRP from the invoice before creating them.");
            return;
        }

        try {
            com.saitech.pos.dao.UnitDAO unitDAO = new com.saitech.pos.dao.UnitDAO();
            unitDAO.ensureDefaultUnits();
            List<Unit> units = unitDAO.getAll();

            com.saitech.pos.dao.CategoryDAO categoryDAO = new com.saitech.pos.dao.CategoryDAO();
            List<Category> categories = categoryDAO.getParentCategories();
            Category defaultCat = resolveDefaultAutoCreateCategory(categories,
                    com.saitech.pos.util.FeatureFlags.isPharmacy());
            if (defaultCat == null) {
                showAlert("Setup Required", com.saitech.pos.util.FeatureFlags.isPharmacy()
                        ? "No suitable pharmacy parent category found. Create an Allopathic, Pharmacy, Medicine, or Pharmaceuticals category before batch-creating medicines."
                        : "No parent categories found in master data. Please create at least one category first.");
                return;
            }

            if (allTaxes.isEmpty()) {
                allTaxes.addAll(new com.saitech.pos.dao.TaxDAO().getAll());
            }
            Tax fallbackTax = allTaxes.stream().filter(Tax::isDefault).findFirst()
                    .orElse(allTaxes.isEmpty() ? null : allTaxes.get(0));
            com.saitech.pos.dao.ItemVariantDAO variantDAO = new com.saitech.pos.dao.ItemVariantDAO();

            Map<String, Item> createdByIdentity = new HashMap<>();
            int createdCount = 0;
            int linkedCount = 0;

            for (InvoiceLineItem line : missing) {
                String rawName = line.getItemName() != null ? line.getItemName().trim().toUpperCase() : "";
                if (rawName.isEmpty()) {
                    continue;
                }
                String identityKey = autoCreateIdentityKey(line);
                Item targetItem = createdByIdentity.get(identityKey);
                if (targetItem == null) {
                    Item existing = line.getBarcode() != null && !line.getBarcode().isBlank()
                            ? itemDAO.findByBarcode(line.getBarcode().trim()) : null;
                    // When the invoice carries an unknown barcode, never reuse
                    // an exact-name item. Barcode identity wins over name-only
                    // matching so a new pack/strength/manufacturer is not
                    // silently merged into existing stock.
                    if (existing == null && (line.getBarcode() == null || line.getBarcode().isBlank())) {
                        existing = itemDAO.findExactByName(rawName);
                    }
                    if (existing != null) {
                        targetItem = existing;
                    } else {
                        targetItem = buildItemFromLine(line);
                        targetItem.setName(rawName);
                        if (targetItem.getBarcode() == null || targetItem.getBarcode().isBlank()) {
                            targetItem.setBarcode(generateAutoBarcode());
                        }
                        targetItem.setCategoryId(defaultCat.getId());
                        targetItem.setCategoryName(defaultCat.getName());

                        Tax matchedTax = matchTaxForPercent(line.getTaxPercent(), fallbackTax);
                        if (matchedTax != null) {
                            targetItem.setTaxId(matchedTax.getId());
                            targetItem.setTaxName(matchedTax.getName());
                            targetItem.setTaxPercentage(matchedTax.getPercentage());
                            targetItem.setTaxType(com.saitech.pos.util.GstComplianceUtil.resolveSupplyCategory(matchedTax.getTaxType()));
                        }

                        Unit matchedUnit = matchUnitForUom(units, line.getUom());
                        if (matchedUnit != null) {
                            targetItem.setUnitId(matchedUnit.getId());
                            targetItem.setUnitCode(matchedUnit.getUnitCode());
                        }

                        BigDecimal subMult = com.saitech.pos.util.PharmacyQuantityUtil.subUnitMultiplierForUom(
                                matchedUnit != null ? matchedUnit.getUnitCode() : line.getUom());
                        if (subMult.compareTo(BigDecimal.ONE) > 0) {
                            targetItem.setRatio(subMult);
                            targetItem.setPackSize(subMult);
                            targetItem.setLooseSale(true);
                        } else {
                            targetItem.setRatio(BigDecimal.ONE);
                            targetItem.setPackSize(BigDecimal.ONE);
                        }
                        resolveAutoCreateMasterReferences(targetItem);
                        targetItem.setActive(true);

                        if (!itemDAO.saveItem(targetItem)) {
                            throw new IllegalStateException("Failed to auto-create inventory item: " + rawName);
                        }
                        createdCount++;
                    }
                    if (targetItem != null) {
                        createdByIdentity.put(identityKey, targetItem);
                    }
                }

                if (targetItem != null) {
                    linkLineToCreatedItem(line, targetItem);
                    // Create or link variant if line extracted size/color
                    if (com.saitech.pos.util.Capabilities.supportsVariants()
                            && ((line.getSize() != null && !line.getSize().isBlank())
                            || (line.getColor() != null && !line.getColor().isBlank()))) {
                        ItemVariant v = ensureLineVariant(variantDAO, targetItem, line);
                        if (v != null && v.getId() != null && v.getId() > 0) {
                            line.setMatchedVariantId(v.getId());
                            line.setMatchedVariantName(v.getDisplayLabel());
                        }
                    }
                    linkedCount++;
                }
            }

            itemsTable.refresh();
            if (selectedItem != null) {
                selectItem(selectedItem);
            }
            recalculateInvoiceTotals();
            String result = String.format("Created %d new item(s) in Inventory and linked %d invoice row(s).",
                    createdCount, linkedCount);
            if (fuzzyMatches > 0) {
                result += String.format(" %d suggested match(es) were left for manual verification.", fuzzyMatches);
            }
            showAlert("Batch Creation Complete", result);
        } catch (Exception e) {
            logger.error("Failed batch auto-create for missing items", e);
            showAlert("Auto-Create Error", "Failed to auto-create items: " + e.getMessage());
        }
    }

    private Item buildItemFromLine(InvoiceLineItem line) {
        return buildAutoCreatedItemFromLine(line, com.saitech.pos.util.FeatureFlags.isPharmacy());
    }

    /**
     * Unknown barcodes are identity signals. Two lines with the same printed
     * name but different barcodes must not be collapsed into one auto-created
     * catalog item. Name-only grouping remains available when neither line has
     * a barcode, which preserves the existing duplicate-line convenience.
     */
    static String autoCreateIdentityKey(InvoiceLineItem line) {
        String name = line == null || line.getItemName() == null
                ? "" : line.getItemName().trim().toUpperCase(java.util.Locale.ROOT);
        String barcode = line == null || line.getBarcode() == null
                ? "" : line.getBarcode().trim().toUpperCase(java.util.Locale.ROOT);
        return name + "|BARCODE=" + barcode;
    }

    static boolean sameAutoCreateIdentity(InvoiceLineItem first, InvoiceLineItem second) {
        return autoCreateIdentityKey(first).equals(autoCreateIdentityKey(second));
    }

    static Item buildAutoCreatedItemFromLine(InvoiceLineItem line, boolean isPharmacy) {
        Item item = new Item();
        item.setName(line.getItemName() != null ? line.getItemName().trim().toUpperCase() : "");
        item.setBarcode(cleanOptional(line.getBarcode()));
        item.setGenericName(cleanOptional(line.getGenericName()));
        item.setBrandName(cleanOptional(line.getBrandName()));
        item.setManufacturerName(cleanOptional(line.getManufacturerName()));
        item.setNetContent(cleanOptional(line.getNetContent()));
        item.setDrugScheduleName(cleanOptional(line.getDrugScheduleName()));
        item.setPrescriptionRequired(line.isPrescriptionRequired()
                || (line.getDrugScheduleName() != null && !line.getDrugScheduleName().isBlank()));
        item.setHsnCode(line.getHsnCode() != null ? line.getHsnCode().trim() : "");
        BigDecimal pur = line.getPurchaseRate() != null && line.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0
                ? line.getPurchaseRate()
                : (line.getPtr() != null ? line.getPtr() : BigDecimal.ZERO);
        item.setPurchaseRate(pur);

        BigDecimal extractedMrp = (line.getMrp() != null && line.getMrp().compareTo(BigDecimal.ZERO) > 0)
                ? line.getMrp()
                : BigDecimal.ZERO;
        if (isPharmacy) {
            item.setMrp(extractedMrp);
            item.setSellingRate(extractedMrp);
            item.setWholesaleRate(extractedMrp);
        } else {
            // Retail / wholesale clothing bills quote cost rate only; never masquerade cost as MRP/sale/wholesale.
            item.setMrp(extractedMrp);
            BigDecimal explicitSale = (line.getSellingRate() != null && line.getSellingRate().compareTo(BigDecimal.ZERO) > 0)
                    ? line.getSellingRate()
                    : extractedMrp;
            BigDecimal explicitWholesale = (line.getWholesaleRate() != null && line.getWholesaleRate().compareTo(BigDecimal.ZERO) > 0)
                    ? line.getWholesaleRate()
                    : BigDecimal.ZERO;
            item.setSellingRate(explicitSale);
            item.setWholesaleRate(explicitWholesale);
        }

        item.setTaxPercentage(line.getTaxPercent());
        item.setCessPercent(line.getCessPercent() != null ? line.getCessPercent() : BigDecimal.ZERO);
        item.setUnitCode(line.getUom() != null && !line.getUom().isBlank() ? line.getUom().trim().toUpperCase() : "PCS");
        item.setColor(line.getColor());
        item.setSize(line.getSize());
        item.setStyleCode(line.getStyleCode());
        BigDecimal mult = line.getEffectivePackSize() != null
                && line.getEffectivePackSize().compareTo(BigDecimal.ZERO) > 0
                ? line.getEffectivePackSize()
                : com.saitech.pos.util.PharmacyQuantityUtil.subUnitMultiplierForUom(item.getUnitCode());
        item.setRatio(mult);
        item.setPackSize(mult);
        item.setLooseSale(com.saitech.pos.util.PharmacyQuantityUtil.isDecimalUom(item.getUnitCode()));
        return item;
    }

    static String resolveEffectiveGenericName(String extractedGenericName, String matchedGenericName) {
        return matchedGenericName != null && !matchedGenericName.isBlank()
                ? matchedGenericName.trim()
                : cleanOptional(extractedGenericName);
    }

    private static String cleanOptional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void resolveAutoCreateMasterReferences(Item item) {
        if (item.getManufacturerName() != null && !item.getManufacturerName().isBlank()) {
            com.saitech.pos.dao.ManufacturerDAO dao = new com.saitech.pos.dao.ManufacturerDAO();
            com.saitech.pos.model.Manufacturer manufacturer = dao.findByName(item.getManufacturerName().trim().toUpperCase());
            if (manufacturer == null) {
                manufacturer = new com.saitech.pos.model.Manufacturer();
                manufacturer.setName(item.getManufacturerName().trim().toUpperCase());
                dao.save(manufacturer);
                manufacturer = dao.findByName(item.getManufacturerName().trim().toUpperCase());
            }
            if (manufacturer != null) {
                item.setManufacturerId(manufacturer.getId());
                item.setManufacturerName(manufacturer.getName());
            }
        }
        if (item.getBrandName() != null && !item.getBrandName().isBlank()) {
            com.saitech.pos.dao.BrandDAO dao = new com.saitech.pos.dao.BrandDAO();
            com.saitech.pos.model.Brand brand = dao.findByName(item.getBrandName().trim().toUpperCase());
            if (brand == null) {
                brand = new com.saitech.pos.model.Brand();
                brand.setName(item.getBrandName().trim().toUpperCase());
                dao.save(brand);
                brand = dao.findByName(item.getBrandName().trim().toUpperCase());
            }
            if (brand != null) {
                item.setBrandId(brand.getId());
                item.setBrandName(brand.getName());
            }
        }
    }

    static BigDecimal resolveCommitMrp(InvoiceLineItem line, BigDecimal effectivePurRate, boolean isPharmacy) {
        if (line != null && line.getMrp() != null && line.getMrp().compareTo(BigDecimal.ZERO) > 0) {
            return line.getMrp();
        }
        return BigDecimal.ZERO;
    }

    /** Validates Smart Scan lines before opening the purchase commit transaction. */
    static List<String> smartScanCommitErrors(InvoiceLineItem line, boolean isPharmacy) {
        List<String> errors = new ArrayList<>();
        if (line == null) {
            errors.add("Line item is missing.");
            return errors;
        }
        BigDecimal quantity = line.getEffectiveDecimalQuantity();
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            errors.add("Quantity must be positive.");
        }
        BigDecimal purchaseRate = line.getPurchaseRate() != null
                && line.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0
                ? line.getPurchaseRate() : line.getPtr();
        if (purchaseRate == null || purchaseRate.compareTo(BigDecimal.ZERO) <= 0) {
            errors.add("Positive purchase rate or PTR is required.");
        }
        boolean newMaster = line.getMatchedItemId() <= 0;
        if (isPharmacy && newMaster) {
            if (line.getMrp() == null || line.getMrp().compareTo(BigDecimal.ZERO) <= 0) {
                errors.add("Positive MRP is required for a new medicine.");
            }
            if (line.getManufacturerName() == null || line.getManufacturerName().isBlank()) {
                errors.add("Manufacturer is required for a new medicine.");
            }
            if (line.getTaxPercent() == null || line.getTaxPercent().compareTo(BigDecimal.ZERO) <= 0) {
                errors.add("GST percentage is required for a new medicine.");
            }
        }
        return errors;
    }

    static BigDecimal resolveProcurementPackSizeOverride(BigDecimal editedPackSize, BigDecimal matchedPackSize) {
        return resolveProcurementPackSizeOverride(editedPackSize, matchedPackSize,
                editedPackSize != null && editedPackSize.compareTo(BigDecimal.ONE) > 0);
    }

    static BigDecimal resolveProcurementPackSizeOverride(BigDecimal editedPackSize, BigDecimal matchedPackSize,
                                                         boolean explicitlyEdited) {
        if (explicitlyEdited && editedPackSize != null && editedPackSize.compareTo(BigDecimal.ONE) >= 0) {
            return editedPackSize;
        }
        if (matchedPackSize != null && matchedPackSize.compareTo(BigDecimal.ZERO) > 0) {
            return matchedPackSize;
        }
        return BigDecimal.ONE;
    }

    private void linkLineToCreatedItem(InvoiceLineItem line, Item created) {
        line.setMatchedItemId(created.getId());
        line.setMatchedItemName(created.getName());
        line.setStatus("MATCHED");
        BigDecimal mult = resolveProcurementPackSizeOverride(
                line.getEffectivePackSize(), created.getEffectivePackSize(), line.isPackSizeOverridden());
        line.setEffectivePackSize(mult);
        line.setPackSize(mult);
        if ((line.getHsnCode() == null || line.getHsnCode().isBlank()) && created.getHsnCode() != null) {
            line.setHsnCode(created.getHsnCode());
        }
    }

    static Category resolveDefaultAutoCreateCategory(List<Category> categories, boolean isPharmacy) {
        if (categories == null || categories.isEmpty()) return null;
        if (isPharmacy) {
            return categories.stream()
                    .filter(c -> c.getParentId() == null && c.getName() != null)
                    .filter(c -> {
                        String name = c.getName().trim();
                        return name.equalsIgnoreCase("Allopathic")
                                || name.equalsIgnoreCase("Pharmacy")
                                || name.equalsIgnoreCase("Medicine")
                                || name.equalsIgnoreCase("Medicines")
                                || name.equalsIgnoreCase("Pharmaceuticals");
                    })
                    .findFirst()
                    .orElse(null);
        }
        return categories.stream()
                .filter(c -> c.getParentId() == null && c.getName() != null
                        && (c.getName().toLowerCase().contains("fabric")
                        || c.getName().equalsIgnoreCase("General")
                        || c.getName().toLowerCase().contains("men")))
                .findFirst()
                .orElseGet(() -> categories.stream().filter(c -> c.getParentId() == null).findFirst().orElse(null));
    }

    private Tax matchTaxForPercent(BigDecimal targetPct, Tax fallback) {
        if (targetPct != null && targetPct.compareTo(BigDecimal.ZERO) > 0) {
            Tax exact = allTaxes.stream()
                    .filter(t -> t.getPercentage() != null && t.getPercentage().compareTo(targetPct) == 0)
                    .findFirst().orElse(null);
            if (exact != null) return exact;
        }
        return fallback;
    }

    private Unit matchUnitForUom(List<Unit> units, String uom) {
        if (units == null || units.isEmpty()) return null;
        String target = (uom != null && !uom.isBlank()) ? uom.trim().toUpperCase() : "PCS";
        for (Unit u : units) {
            if ((u.getUnitCode() != null && u.getUnitCode().equalsIgnoreCase(target))
                    || (u.getSymbol() != null && u.getSymbol().equalsIgnoreCase(target))) {
                return u;
            }
        }
        return units.stream().filter(u -> "PCS".equalsIgnoreCase(u.getUnitCode())).findFirst().orElse(units.get(0));
    }

    private ItemVariant ensureLineVariant(com.saitech.pos.dao.ItemVariantDAO variantDAO, Item item, InvoiceLineItem line) {
        String color = line.getColor() != null ? line.getColor().trim() : "";
        String size = line.getSize() != null ? line.getSize().trim() : "";
        List<ItemVariant> existing = variantDAO.getVariantsByItemId(item.getId());
        if (existing != null) {
            for (ItemVariant v : existing) {
                boolean sameColor = color.equalsIgnoreCase(v.getColor() != null ? v.getColor().trim() : "");
                boolean sameSize = size.equalsIgnoreCase(v.getSize() != null ? v.getSize().trim() : "");
                if (sameColor && sameSize) {
                    return v;
                }
            }
        }
        ItemVariant variant = new ItemVariant();
        variant.setItemId(item.getId());
        variant.setColor(color);
        variant.setSize(size);
        String label = (size + " " + color).trim();
        variant.setVariantName(label.isEmpty() ? "STANDARD" : label);
        variant.setSku(item.getBarcode() + "-" + (label.isEmpty() ? "STD" : label.replaceAll("\\s+", "-")));
        variant.setBarcode(generateAutoBarcode());
        variant.setMrp(item.getMrp());
        variant.setSellingRate(item.getSellingRate());
        variant.setWholesaleRate(item.getWholesaleRate());
        variant.setPurchaseRate(item.getPurchaseRate());
        variant.setActive(true);
        variantDAO.saveVariant(variant);
        return variant;
    }

    private static String generateAutoBarcode() {
        long num = 890000000000L + (long) (Math.random() * 999999999L);
        return String.valueOf(num);
    }

    @FXML
    private void handleMarkAsNew(ActionEvent event) {
        if (selectedItem == null) return;
        selectedItem.setMatchedItemId(0);
        selectedItem.setMatchedItemName(null);
        selectedItem.setStatus("NEW");

        itemsTable.refresh();
        selectItem(selectedItem); // update badge
        recalculateInvoiceTotals();
    }

    @FXML
    private void handleCreateNewVendor(ActionEvent event) {
        if (selectedInvoice == null) return;

        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/vendor_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Add New Vendor");
            dialogStage.setScene(com.saitech.pos.util.UiUtil.createStyledScene(getClass(), page));
            com.saitech.pos.util.UiUtil.configureResponsiveModal(dialogStage, vendorSearchComboBox.getScene().getWindow(), 750, 650);

            VendorFormController controller = loader.getController();
            
            Vendor v = new Vendor();
            v.setName(selectedInvoice.getVendorName() != null ? selectedInvoice.getVendorName().trim().toUpperCase() : "");
            v.setLegalName(selectedInvoice.getVendorName() != null ? selectedInvoice.getVendorName().trim().toUpperCase() : "");
            v.setGstNo(selectedInvoice.getVendorGstin() != null ? selectedInvoice.getVendorGstin().trim().toUpperCase() : "");
            v.setAddress(selectedInvoice.getVendorAddress() != null ? selectedInvoice.getVendorAddress().trim().toUpperCase() : "");
            v.setPhone(selectedInvoice.getVendorPhone() != null ? com.saitech.pos.util.GstComplianceUtil.cleanPhoneNumber(selectedInvoice.getVendorPhone()) : "");
            v.setOpeningBalance(BigDecimal.ZERO);
            v.setCreditLimit(BigDecimal.ZERO);
            v.setOutstandingBalance(BigDecimal.ZERO);
            
            if (v.getGstNo() != null && v.getGstNo().length() >= 2) {
                v.setStateCode(v.getGstNo().substring(0, 2));
            } else {
                v.setStateCode("19"); // Default West Bengal state code
            }
            
            controller.setVendor(v);

            dialogStage.showAndWait();

            if (controller.isSaveClicked() && controller.getVendor() != null) {
                Vendor savedVendor = controller.getVendor();
                allVendors.clear();
                allVendors.addAll(vendorDAO.getAllVendors());
                vendorSearchComboBox.setItems(FXCollections.observableArrayList(allVendors));
                
                for (Vendor listVendor : allVendors) {
                    if (listVendor.getName().equalsIgnoreCase(savedVendor.getName()) || 
                        (listVendor.getGstNo() != null && !listVendor.getGstNo().isEmpty() && listVendor.getGstNo().equalsIgnoreCase(savedVendor.getGstNo()))) {
                        vendorSearchComboBox.getSelectionModel().select(listVendor);
                        selectedInvoice.setMatchedVendorId(listVendor.getId());
                        selectedInvoice.setMatchedVendorName(listVendor.getName());
                        selectedInvoice.setStatus("READY");
                        updateInvoiceStatusBadge();
                        invoiceListView.refresh();
                        break;
                    }
                }
            }
        } catch (Exception e) {
            logger.error("Error opening new vendor form", e);
            showAlert("Error", "Could not open vendor form: " + e.getMessage());
        }
    }

    public record LineStockSplit(int packs, int looseUnits, int freePacks, int netBaseUnits, BigDecimal billingPacks) {}

    /**
     * Converts extracted line quantity + UOM multiplier into (packs, looseUnits, netBaseUnits, billingPacks).
     * For continuous weight/length UOMs (KGS/MTR/LTR with multiplier >= 100), decimalQuantity is in UOM packs
     * (e.g. 100.75 KGS * 1000 = 100,750 grams -> 100 packs + 750 loose; 0.50 KGS -> 0 packs + 500 loose).
     * For discrete/strip items where net base units are already provided, splits integer qty by multiplier.
     */
    static LineStockSplit resolveStockSplit(InvoiceLineItem line, BigDecimal multiplier) {
        BigDecimal safeMult = (multiplier != null && multiplier.compareTo(BigDecimal.ONE) > 0) ? multiplier : BigDecimal.ONE;
        int multInt = Math.max(1, safeMult.intValue());
        BigDecimal effQty = line.getEffectiveDecimalQuantity();
        boolean decimalMeasurement = com.saitech.pos.util.PharmacyQuantityUtil.isDecimalUom(line.getUom())
                || (safeMult.compareTo(BigDecimal.valueOf(100)) >= 0);

        int netBaseUnits;
        int packs;
        int loose;
        BigDecimal billingPacks;

        if (decimalMeasurement && safeMult.compareTo(BigDecimal.ONE) > 0) {
            netBaseUnits = effQty.multiply(safeMult).setScale(0, RoundingMode.HALF_UP).intValue();
            packs = netBaseUnits / multInt;
            loose = netBaseUnits % multInt;
            billingPacks = effQty;
        } else {
            netBaseUnits = effQty.setScale(0, RoundingMode.HALF_UP).intValue();
            packs = netBaseUnits / multInt;
            loose = netBaseUnits % multInt;
            billingPacks = BigDecimal.valueOf(netBaseUnits).divide(safeMult, 8, RoundingMode.HALF_UP);
        }

        int freePacks = line.getFreeQuantity() / multInt;
        return new LineStockSplit(packs, loose, freePacks, netBaseUnits, billingPacks);
    }

    private void recalculateInvoiceTotals() {
        if (selectedInvoice == null) return;
        
        BigDecimal subTotal = BigDecimal.ZERO;
        BigDecimal taxTotal = BigDecimal.ZERO;
        
        boolean isInterstate = false;
        try {
            CompanySettings companySettings = CompanySettingsDAO.getCachedSettings();
            String compStateCode = companySettings.getStateCode() != null ? companySettings.getStateCode() : "19";
            
            Vendor selectedVendor = vendorSearchComboBox.getSelectionModel().getSelectedItem();
            if (selectedVendor != null && selectedVendor.getStateCode() != null) {
                isInterstate = !compStateCode.equals(selectedVendor.getStateCode());
            } else if (selectedInvoice.getVendorGstin() != null && selectedInvoice.getVendorGstin().length() >= 2) {
                String stateCode = selectedInvoice.getVendorGstin().substring(0, 2);
                isInterstate = !compStateCode.equals(stateCode);
            }
        } catch (Exception ignored) {}

        for (InvoiceLineItem item : selectedInvoice.getItems()) {
            BigDecimal multiplier = item.getEffectivePackSize() != null ? item.getEffectivePackSize() : BigDecimal.ONE;
            LineStockSplit split = resolveStockSplit(item, multiplier);
            BigDecimal packs = split.billingPacks();

            BigDecimal rate = resolveEffectivePurchaseRate(item);
            if (item.getPurchaseRate() == null || item.getPurchaseRate().compareTo(BigDecimal.ZERO) <= 0) {
                item.setPurchaseRate(rate.setScale(2, RoundingMode.HALF_UP));
            }
            BigDecimal grossLine = rate.multiply(packs);
            
            BigDecimal taxPercent = item.getTaxPercent();
            TaxCalculationService.TaxBreakdown breakdown = taxCalculationService.calculate(
                    grossLine, taxPercent, isInterstate, false, item.getCessPercent()
            );
            
            subTotal = subTotal.add(breakdown.getTaxableValue());
            taxTotal = taxTotal.add(breakdown.getTotalTax());
        }

        BigDecimal otherChg = selectedInvoice.getOtherCharges() != null ? selectedInvoice.getOtherCharges() : BigDecimal.ZERO;
        selectedInvoice.setSubTotal(subTotal);
        if (selectedInvoice.getTaxAmount() == null || selectedInvoice.getTaxAmount().compareTo(BigDecimal.ZERO) == 0) {
            selectedInvoice.setTaxAmount(taxTotal);
        }
        BigDecimal effectiveTax = selectedInvoice.getTaxAmount() != null ? selectedInvoice.getTaxAmount() : taxTotal;
        BigDecimal unroundedTotal = subTotal.add(effectiveTax).add(otherChg);

        if (selectedInvoice.getGrandTotal() == null || selectedInvoice.getGrandTotal().compareTo(BigDecimal.ZERO) == 0) {
            selectedInvoice.setGrandTotal(unroundedTotal.setScale(0, RoundingMode.HALF_UP));
        }
        BigDecimal roundOff = selectedInvoice.getGrandTotal().subtract(unroundedTotal).setScale(2, RoundingMode.HALF_UP);
        selectedInvoice.setRoundOff(roundOff);

        if (!taxAmountField.isFocused()) {
            taxAmountField.setText(selectedInvoice.getTaxAmount() != null ? String.format("%.2f", selectedInvoice.getTaxAmount()) : "");
        }
        if (!grandTotalField.isFocused()) {
            grandTotalField.setText(selectedInvoice.getGrandTotal() != null ? String.format("%.2f", selectedInvoice.getGrandTotal()) : "");
        }
    }

    private BigDecimal calculateInvoiceDifference(InvoiceExtractedData invoice) {
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal calculatedTax = BigDecimal.ZERO;
        CompanySettings companySettings = CompanySettingsDAO.getCachedSettings();

        for (InvoiceLineItem item : invoice.getItems()) {
            BigDecimal multiplier = item.getEffectivePackSize() != null
                    && item.getEffectivePackSize().compareTo(BigDecimal.ZERO) > 0
                    ? item.getEffectivePackSize()
                    : (item.getPackSize() != null && item.getPackSize().compareTo(BigDecimal.ZERO) > 0
                        ? item.getPackSize()
                        : com.saitech.pos.util.PharmacyQuantityUtil.subUnitMultiplierForUom(item.getUom()));
            BigDecimal taxPercent = item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO;
            BigDecimal cessPercent = item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO;

            if (item.getMatchedItemId() > 0) {
                Item matchedItem = itemDAO.getItemById(item.getMatchedItemId());
                if (matchedItem != null) {
                    if (item.getEffectivePackSize() == null
                            || item.getEffectivePackSize().compareTo(BigDecimal.ONE) <= 0) {
                        BigDecimal inventoryMultiplier = matchedItem.getStockMultiplier();
                        if (inventoryMultiplier != null && inventoryMultiplier.compareTo(BigDecimal.ONE) > 0) {
                            multiplier = inventoryMultiplier;
                        }
                    }
                    boolean keepApparelExtractedTax = !com.saitech.pos.util.FeatureFlags.isPharmacy()
                            && companySettings != null && companySettings.isApparelGstSlabEnabled()
                            && taxPercent.compareTo(BigDecimal.ZERO) > 0;
                    if (!keepApparelExtractedTax && taxPercent.compareTo(BigDecimal.ZERO) <= 0
                            && matchedItem.getTaxPercentage() != null
                            && matchedItem.getTaxPercentage().compareTo(BigDecimal.ZERO) > 0) {
                        taxPercent = matchedItem.getTaxPercentage();
                    }
                    if (matchedItem.getCessPercent() != null
                            && matchedItem.getCessPercent().compareTo(BigDecimal.ZERO) > 0) {
                        cessPercent = matchedItem.getCessPercent();
                    }
                }
            }

            BigDecimal rate = resolveEffectivePurchaseRate(item);
            BigDecimal grossLine = rate.multiply(resolveStockSplit(item, multiplier).billingPacks());
            TaxCalculationService.TaxBreakdown breakdown = taxCalculationService.calculate(
                    grossLine,
                    taxPercent,
                    false,
                    false,
                    cessPercent);
            subtotal = subtotal.add(breakdown.getTaxableValue());
            calculatedTax = calculatedTax.add(breakdown.getTotalTax());
        }

        BigDecimal tax = invoice.getTaxAmount() != null
                && invoice.getTaxAmount().compareTo(BigDecimal.ZERO) > 0
                ? invoice.getTaxAmount() : calculatedTax;
        BigDecimal otherCharges = invoice.getOtherCharges() != null
                ? invoice.getOtherCharges() : BigDecimal.ZERO;
        BigDecimal unroundedTotal = subtotal.add(tax).add(otherCharges);
        BigDecimal invoiceTotal = invoice.getGrandTotal() != null
                && invoice.getGrandTotal().compareTo(BigDecimal.ZERO) > 0
                ? invoice.getGrandTotal() : unroundedTotal.setScale(0, RoundingMode.HALF_UP);
        return invoiceTotal.subtract(unroundedTotal).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal resolveEffectivePurchaseRate(InvoiceLineItem line) {
        BigDecimal ptr = line.getPtr() != null && line.getPtr().compareTo(BigDecimal.ZERO) > 0
                ? line.getPtr()
                : (line.getPurchaseRate() != null ? line.getPurchaseRate() : BigDecimal.ZERO);
        BigDecimal discount = line.getDiscountPercent() != null
                ? line.getDiscountPercent() : BigDecimal.ZERO;
        BigDecimal rate = line.getPurchaseRate();
        if ((rate == null || rate.compareTo(BigDecimal.ZERO) <= 0 || rate.compareTo(ptr) == 0)
                && discount.compareTo(BigDecimal.ZERO) > 0) {
            return ptr.multiply(new BigDecimal("100").subtract(discount))
                    .divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
        }
        return rate == null || rate.compareTo(BigDecimal.ZERO) <= 0 ? ptr : rate;
    }

    @FXML
    private void handleDeleteInvoice(ActionEvent event) {
        if (selectedInvoice == null) return;
        
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Confirm Delete");
        alert.setHeaderText("Delete Invoice Scan");
        alert.setContentText("Are you sure you want to discard this scanned invoice?");
        alert.showAndWait().ifPresent(btn -> {
            if (btn == ButtonType.OK) {
                invoices.remove(selectedInvoice);
                selectedInvoice = null;
                if (!invoices.isEmpty()) {
                    invoiceListView.getSelectionModel().select(0);
                } else {
                    clearItemResolutionPane();
                    itemsTable.getItems().clear();
                    invoiceNoField.clear();
                    extractedGstinLabel.setText("Extracted GSTIN: None");
                    taxAmountField.setText("");
                    grandTotalField.setText("");
                    if (eWayBillNoField != null) eWayBillNoField.clear();
                    if (otherChargesField != null) otherChargesField.clear();
                    if (otherChargesReasonField != null) otherChargesReasonField.clear();
                }
                updateOverallSummary();
            }
        });
    }

    @FXML
    private void handleCommitAll(ActionEvent event) {
        if (invoices.isEmpty()) {
            showAlert("Commit Error", "No invoices loaded to commit.");
            return;
        }

        syncCurrentInvoiceFromUI();
        recalculateInvoiceTotals();

        // Verify all invoices have a matched vendor and all items are linked
        List<String> unresolvedErrors = new ArrayList<>();
        for (InvoiceExtractedData inv : invoices) {
            String invLabel = inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : new java.io.File(inv.getFilePath()).getName();
            BigDecimal invoiceDifference = calculateInvoiceDifference(inv);
            if (invoiceDifference.abs().compareTo(MAX_NORMAL_ROUND_OFF) > 0) {
                unresolvedErrors.add("Invoice [" + invLabel + "]: Totals differ by ₹"
                        + String.format("%.2f", invoiceDifference)
                        + ", which is too large to be round-off. Check item quantities, pack/unit multiplier, purchase rates, tax, charges, and grand total.");
            }
            if (inv.getMatchedVendorId() <= 0) {
                unresolvedErrors.add("Invoice [" + invLabel + "]: Vendor not resolved. Match to existing vendor or add new vendor.");
            }
            if (inv.getInvoiceNumber() != null && !inv.getInvoiceNumber().isBlank()
                    && purchaseDAO.existsByVendorInvoiceNo(inv.getInvoiceNumber(), inv.getMatchedVendorId())) {
                unresolvedErrors.add("Invoice [" + invLabel + "]: This vendor invoice was already imported.");
            }
            if (inv.getItems().isEmpty()) {
                unresolvedErrors.add("Invoice [" + invLabel + "]: Contains no line items.");
            }
            List<String> unlinkedItems = new ArrayList<>();
            for (InvoiceLineItem line : inv.getItems()) {
                if (com.saitech.pos.util.Capabilities.requiresBatchTracking()
                        && (line.getBatchNo() == null || line.getBatchNo().isBlank())) {
                    unresolvedErrors.add("Invoice [" + invLabel + "] / " + line.getItemName()
                            + ": Batch number is required for this business type.");
                }
                if (com.saitech.pos.util.Capabilities.requiresExpiryTracking()
                        && parseExpiryDate(line.getExpiryDate()) == null) {
                    unresolvedErrors.add("Invoice [" + invLabel + "] / " + line.getItemName()
                            + ": Valid expiry date is required for this business type.");
                }
                if (line.getMatchedItemId() <= 0 || "NEW".equals(line.getStatus())
                        || "UNRESOLVED".equals(line.getStatus()) || "FUZZY".equals(line.getStatus())) {
                    unlinkedItems.add("  • " + line.getItemName());
                }
                for (String lineError : smartScanCommitErrors(line, com.saitech.pos.util.FeatureFlags.isPharmacy())) {
                    unresolvedErrors.add("Invoice [" + invLabel + "] / " + line.getItemName() + ": " + lineError);
                }
            }
            if (!unlinkedItems.isEmpty()) {
                unresolvedErrors.add("Invoice [" + invLabel + "]: " + unlinkedItems.size() + " item(s) not linked to inventory:\n" +
                        String.join("\n", unlinkedItems) + "\n" +
                        "→ Select an item and click '+ Create Item', or click 'Auto-Create All Missing Items'.");
            }
        }
        if (!unresolvedErrors.isEmpty()) {
            Alert errAlert = new Alert(Alert.AlertType.WARNING);
            errAlert.setTitle("Cannot Commit — Unresolved Items");
            errAlert.setHeaderText("Please resolve the following before committing:");
            errAlert.setContentText(String.join("\n\n", unresolvedErrors));
            errAlert.getDialogPane().setMinWidth(520);
            errAlert.getDialogPane().setMinHeight(300);
            errAlert.showAndWait();
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Confirm Commit");
        confirm.setHeaderText("Commit Scanned Invoices");
        confirm.setContentText("Are you sure you want to commit all " + invoices.size() + " invoices to stock?");
        confirm.showAndWait().ifPresent(btn -> {
            if (btn == ButtonType.OK) {
                syncCurrentInvoiceFromUI();
                if (commitAllBtn != null) {
                    commitAllBtn.setDisable(true);
                }
                com.saitech.pos.util.AppExecutor.execute(this::processAndCommitInvoices);
            }
        });
    }

    private void syncCurrentInvoiceFromUI() {
        if (selectedInvoice == null) return;
        String editedInvoiceNo = invoiceNoField.getText();
        if (editedInvoiceNo != null && !editedInvoiceNo.trim().isEmpty()) {
            selectedInvoice.setInvoiceNumber(editedInvoiceNo.trim());
        }
        if (invoiceDatePicker.getValue() != null) {
            selectedInvoice.setInvoiceDate(invoiceDatePicker.getValue().toString());
        }
        if (eWayBillNoField != null) {
            selectedInvoice.setEWayBillNo(eWayBillNoField.getText() != null ? eWayBillNoField.getText().trim() : null);
        }
        if (otherChargesField != null && otherChargesField.getText() != null) {
            try {
                String clean = otherChargesField.getText().replaceAll("[^0-9.]", "");
                selectedInvoice.setOtherCharges(clean.isEmpty() ? BigDecimal.ZERO : new BigDecimal(clean));
            } catch (NumberFormatException ignored) {}
        }
        if (otherChargesReasonField != null) {
            selectedInvoice.setOtherChargesReason(otherChargesReasonField.getText() != null ? otherChargesReasonField.getText().trim() : null);
        }
    }

    private void processAndCommitInvoices() {
        persistSmartProcurementDraft("COMMITTING");
        int committedCount = 0;
        
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false); // transaction boundary
            
            try {
                for (InvoiceExtractedData inv : invoices) {

                    PurchaseInvoice pinv = new PurchaseInvoice();
                    pinv.setInvoiceNo(inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : "SCAN-" + System.currentTimeMillis());
                    pinv.setVendorInvoiceNo(inv.getInvoiceNumber());
                    pinv.setInvoiceDate(parseFlexibleInvoiceDate(inv.getInvoiceDate()));
                    pinv.setVendorId(inv.getMatchedVendorId());
                    pinv.setVendorName(inv.getMatchedVendorName());
                    if (inv.getEWayBillNo() != null && !inv.getEWayBillNo().isBlank()) {
                        pinv.setNotes("e-Way Bill No: " + inv.getEWayBillNo().trim());
                    }
                    
                    // Map items
                    List<PurchaseItem> pitems = new ArrayList<>();
                    BigDecimal baseTotal = BigDecimal.ZERO;
                    BigDecimal taxTotal = BigDecimal.ZERO;
                    BigDecimal cgstTotal = BigDecimal.ZERO;
                    BigDecimal sgstTotal = BigDecimal.ZERO;
                    BigDecimal igstTotal = BigDecimal.ZERO;

                    CompanySettings compSettings = CompanySettingsDAO.getCachedSettings();
                    String compStateCode = compSettings.getStateCode() != null ? compSettings.getStateCode() : "19";
                    Vendor selectedVendor = vendorDAO.getVendorById(inv.getMatchedVendorId());
                    boolean isInterstate = selectedVendor != null && selectedVendor.getStateCode() != null && !compStateCode.equals(selectedVendor.getStateCode());

                    for (InvoiceLineItem line : inv.getItems()) {
                        PurchaseItem pi = new PurchaseItem();
                        pi.setItemId(line.getMatchedItemId());
                        if (line.getMatchedVariantId() > 0) {
                            pi.setVariantId(line.getMatchedVariantId());
                            String vLabel = line.getMatchedVariantName() != null ? " [" + line.getMatchedVariantName() + "]" : "";
                            pi.setItemName(line.getMatchedItemName() + vLabel);
                        } else {
                            pi.setItemName(line.getMatchedItemName());
                        }
                        pi.setBatchNo(line.getBatchNo());
                        
                        LocalDate expDate = parseExpiryDate(line.getExpiryDate());
                        pi.setExpiryDate(expDate);
                        
                        BigDecimal multiplier = (line.getEffectivePackSize() != null && line.getEffectivePackSize().compareTo(BigDecimal.ZERO) > 0)
                                ? line.getEffectivePackSize()
                                : (line.getPackSize() != null && line.getPackSize().compareTo(BigDecimal.ZERO) > 0
                                    ? line.getPackSize()
                                    : com.saitech.pos.util.PharmacyQuantityUtil.subUnitMultiplierForUom(line.getUom()));
                        BigDecimal effectiveTaxPercent = line.getTaxPercent() != null ? line.getTaxPercent() : BigDecimal.ZERO;
                        BigDecimal effectiveCessPercent = line.getCessPercent() != null ? line.getCessPercent() : BigDecimal.ZERO;
                        String effectiveHsnCode = line.getHsnCode();
                        String effectiveGenericName = line.getGenericName();

                        if (line.getMatchedItemId() > 0) {
                            try {
                                Item matchedItem = itemDAO.getItemById(line.getMatchedItemId());
                                if (matchedItem != null) {
                                    if (line.getEffectivePackSize() == null || line.getEffectivePackSize().compareTo(BigDecimal.ONE) <= 0) {
                                        BigDecimal dbMult = matchedItem.getStockMultiplier();
                                        if (dbMult != null && dbMult.compareTo(BigDecimal.ONE) > 0) {
                                            multiplier = dbMult;
                                        }
                                    }
                                    boolean keepApparelExtractedTax = !com.saitech.pos.util.FeatureFlags.isPharmacy()
                                            && compSettings != null && compSettings.isApparelGstSlabEnabled()
                                            && effectiveTaxPercent.compareTo(BigDecimal.ZERO) > 0;
                                    if (!keepApparelExtractedTax && effectiveTaxPercent.compareTo(BigDecimal.ZERO) <= 0
                                            && matchedItem.getTaxPercentage() != null
                                            && matchedItem.getTaxPercentage().compareTo(BigDecimal.ZERO) > 0) {
                                        effectiveTaxPercent = matchedItem.getTaxPercentage();
                                    }
                                    if (matchedItem.getCessPercent() != null && matchedItem.getCessPercent().compareTo(BigDecimal.ZERO) > 0) {
                                        effectiveCessPercent = matchedItem.getCessPercent();
                                    }
                                    if (effectiveHsnCode == null || effectiveHsnCode.trim().isEmpty()) {
                                        effectiveHsnCode = matchedItem.getHsnCode();
                                    }
                                    // Keep the invoice-extracted salt when the
                                    // matched master has no generic/composition.
                                    // An empty master value must not erase useful
                                    // evidence from the scanned bill.
                                    effectiveGenericName = resolveEffectiveGenericName(
                                            effectiveGenericName, matchedItem.getGenericName());
                                }
                            } catch (Exception ignored) {}
                        }

                        LineStockSplit split = resolveStockSplit(line, multiplier);
                        pi.setQuantity(split.packs());
                        pi.setLooseQuantity(split.looseUnits());
                        pi.setFreeQuantity(split.freePacks());
                        pi.setPackSize(multiplier);
                        pi.setUnitRatio(multiplier);
                        pi.setNetQuantityUnits(new BigDecimal(split.netBaseUnits()));

                        BigDecimal effectivePtr = (line.getPtr() != null && line.getPtr().compareTo(BigDecimal.ZERO) > 0)
                                ? line.getPtr()
                                : (line.getPurchaseRate() != null ? line.getPurchaseRate() : BigDecimal.ZERO);
                        BigDecimal effectiveDisc = line.getDiscountPercent() != null ? line.getDiscountPercent() : BigDecimal.ZERO;
                        BigDecimal effectivePurRate = resolveEffectivePurchaseRate(line);

                        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
                        pi.setPtr(effectivePtr);
                        pi.setDiscountPercent(effectiveDisc);
                        pi.setPurchaseRate(effectivePurRate);
                        pi.setMrp(resolveCommitMrp(line, effectivePurRate, isPharmacy));
                        if (line.getSellingRate() != null && line.getSellingRate().compareTo(BigDecimal.ZERO) > 0) {
                            pi.setSellingRate(line.getSellingRate());
                        }
                        if (line.getWholesaleRate() != null && line.getWholesaleRate().compareTo(BigDecimal.ZERO) > 0) {
                            pi.setWholesaleRate(line.getWholesaleRate());
                        }
                        pi.setTaxPercent(effectiveTaxPercent);
                        pi.setInterstate(isInterstate);
                        pi.setHsnCode(effectiveHsnCode);
                        pi.setGenericName(effectiveGenericName);
                        BigDecimal procurementPackSize = resolveProcurementPackSizeOverride(
                                line.getEffectivePackSize(), line.getEffectivePackSize(), line.isPackSizeOverridden());
                        pi.setPackSize(procurementPackSize);
                        pi.setUnitRatio(procurementPackSize);
                        pi.setItcEligibility(itcEligibilityComboBox.getValue() != null ? itcEligibilityComboBox.getValue() : "ELIGIBLE");
                        
                        BigDecimal packsBigDecimal = split.billingPacks();
                        BigDecimal grossLine = effectivePurRate.multiply(packsBigDecimal);
                        TaxCalculationService.TaxBreakdown breakdown = taxCalculationService.calculate(
                                grossLine, effectiveTaxPercent, isInterstate, false, effectiveCessPercent
                        );
                        
                        pi.setPurchaseRate(packsBigDecimal.compareTo(BigDecimal.ZERO) > 0 ? breakdown.getTaxableValue().divide(packsBigDecimal, 2, RoundingMode.HALF_UP) : com.saitech.pos.util.UiUtil.roundAmount(effectivePurRate));
                        BigDecimal discountPerPack = effectivePtr.subtract(effectivePurRate);
                        pi.setDiscountAmount(discountPerPack.compareTo(BigDecimal.ZERO) > 0 ? discountPerPack.multiply(packsBigDecimal).setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO);
                        pi.setCgstAmount(breakdown.getCgst());
                        pi.setSgstAmount(breakdown.getSgst());
                        pi.setIgstAmount(breakdown.getIgst());
                        pi.setTaxAmount(breakdown.getTotalTax());
                        pi.setNetAmount(breakdown.getNetAmount());
                        
                        BigDecimal totalPacks = packsBigDecimal.add(BigDecimal.valueOf(line.getFreeQuantity()).divide(multiplier, 8, RoundingMode.HALF_UP));
                        if (totalPacks.compareTo(BigDecimal.ZERO) > 0) {
                            if ("INELIGIBLE".equalsIgnoreCase(pi.getItcEligibility()) || "BLOCKED".equalsIgnoreCase(pi.getItcEligibility())) {
                                pi.setLandedCost(breakdown.getNetAmount().divide(totalPacks, 2, RoundingMode.HALF_UP));
                            } else {
                                pi.setLandedCost(breakdown.getTaxableValue().divide(totalPacks, 2, RoundingMode.HALF_UP));
                            }
                        } else {
                            pi.setLandedCost(BigDecimal.ZERO);
                        }

                        baseTotal = baseTotal.add(breakdown.getTaxableValue());
                        taxTotal = taxTotal.add(breakdown.getTotalTax());
                        cgstTotal = cgstTotal.add(breakdown.getCgst());
                        sgstTotal = sgstTotal.add(breakdown.getSgst());
                        igstTotal = igstTotal.add(breakdown.getIgst());
                        
                        pitems.add(pi);
                    }
                    
                    BigDecimal finalTax = (inv.getTaxAmount() != null && inv.getTaxAmount().compareTo(BigDecimal.ZERO) > 0) ? inv.getTaxAmount() : taxTotal;
                    BigDecimal otherCharges = inv.getOtherCharges() != null ? inv.getOtherCharges() : BigDecimal.ZERO;
                    BigDecimal unroundedTotal = baseTotal.add(finalTax).add(otherCharges);
                    BigDecimal finalNet = (inv.getGrandTotal() != null && inv.getGrandTotal().compareTo(BigDecimal.ZERO) > 0)
                            ? inv.getGrandTotal()
                            : unroundedTotal.setScale(0, RoundingMode.HALF_UP);
                    BigDecimal finalSub = baseTotal;
                    BigDecimal roundOff = finalNet.subtract(unroundedTotal).setScale(2, RoundingMode.HALF_UP);

                    BigDecimal cgstVal = cgstTotal;
                    BigDecimal sgstVal = sgstTotal;
                    BigDecimal igstVal = igstTotal;
                    if (finalTax.compareTo(taxTotal) != 0) {
                        if (isInterstate) {
                            igstVal = finalTax;
                            cgstVal = BigDecimal.ZERO;
                            sgstVal = BigDecimal.ZERO;
                        } else {
                            cgstVal = finalTax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
                            sgstVal = cgstVal;
                            igstVal = BigDecimal.ZERO;
                        }
                    }

                    pinv.setItems(pitems);
                    pinv.setTotalAmount(finalSub);
                    pinv.setTaxAmount(finalTax);
                    pinv.setCgstAmount(cgstVal);
                    pinv.setSgstAmount(sgstVal);
                    pinv.setIgstAmount(igstVal);
                    pinv.setDiscountAmount(BigDecimal.ZERO);
                    pinv.setOtherCharges(otherCharges);
                    pinv.setOtherChargesReason(inv.getOtherChargesReason());
                    pinv.setNetAmount(finalNet);
                    pinv.setRoundOff(roundOff);
                    
                    pinv.setPaymentMode(inv.getPaymentMode());
                    pinv.setPaymentStatus(inv.getPaymentStatus());
                    
                    BigDecimal paid = inv.getPaidAmount();
                    if ("Paid".equals(inv.getPaymentStatus())) {
                        paid = finalNet;
                    } else if ("Pending".equals(inv.getPaymentStatus())) {
                        paid = BigDecimal.ZERO;
                    }
                    pinv.setPaidAmount(paid);
                    pinv.setBalanceAmount(finalNet.subtract(paid));
                    
                    // Save purchase within current transaction
                    int result = purchaseDAO.savePurchase(conn, pinv);
                    if (result <= 0) {
                        throw new Exception("Failed to commit purchase invoice " + inv.getInvoiceNumber());
                    }
                    committedCount++;
                }
                
                conn.commit(); // commit all
                
                com.saitech.pos.util.DashboardCache.invalidate(com.saitech.pos.util.TenantContext.getCurrentTenantId());
                com.saitech.pos.util.QueryResultCache.getInstance().invalidateTenant(com.saitech.pos.util.TenantContext.getCurrentTenantId());
                ItemDAO.invalidateItemCaches();
                
                try (java.sql.Statement notifyStmt = conn.createStatement()) {
                    notifyStmt.execute("NOTIFY dashboard_refresh");
                    conn.commit();
                } catch (Exception notifyEx) {
                    logger.warn("pg_notify failed after smart scan commit: {}", notifyEx.getMessage());
                }
                
                if (smartProcurementDraftId != null) {
                    smartProcurementDraftDAO.updateStatus(smartProcurementDraftId, "COMMITTED");
                    smartProcurementDraftId = null;
                }
                int savedInvoices = committedCount;
                javafx.application.Platform.runLater(() -> {
                    showAlert("Success", String.format("Stock committed successfully!\n- %d Purchase Invoice(s) Saved", savedInvoices));
                    handleClose(null);
                });
                
            } catch (Exception e) {
                conn.rollback(); // rollback transaction
                if (smartProcurementDraftId != null) {
                    smartProcurementDraftDAO.updateStatus(smartProcurementDraftId, "REVIEW");
                }
                logger.error("Failed to commit invoices transaction", e);
                showAlert("Error", "Failed to commit invoices: " + e.getMessage());
                javafx.application.Platform.runLater(() -> {
                    if (commitAllBtn != null) commitAllBtn.setDisable(false);
                });
            }
        } catch (Exception e) {
            if (smartProcurementDraftId != null) {
                smartProcurementDraftDAO.updateStatus(smartProcurementDraftId, "REVIEW");
            }
            logger.error("Database connection failure on commit", e);
            showAlert("Error", "Database error: " + e.getMessage());
            javafx.application.Platform.runLater(() -> {
                if (commitAllBtn != null) commitAllBtn.setDisable(false);
            });
        }
    }

    static LocalDate parseFlexibleInvoiceDate(String dateStr) {
        if (dateStr == null || dateStr.trim().isEmpty()) {
            return LocalDate.now();
        }
        String trimmed = dateStr.trim();
        java.time.format.DateTimeFormatter[] formatters = {
                java.time.format.DateTimeFormatter.ISO_LOCAL_DATE,
                new java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-yy").toFormatter(java.util.Locale.ENGLISH),
                new java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("d-MMM-yyyy").toFormatter(java.util.Locale.ENGLISH),
                new java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern("dd-MMM-yyyy").toFormatter(java.util.Locale.ENGLISH),
                java.time.format.DateTimeFormatter.ofPattern("d/M/yyyy"),
                java.time.format.DateTimeFormatter.ofPattern("d-M-yyyy"),
                java.time.format.DateTimeFormatter.ofPattern("d/M/yy"),
                java.time.format.DateTimeFormatter.ofPattern("d-M-yy")
        };
        for (java.time.format.DateTimeFormatter fmt : formatters) {
            try {
                return LocalDate.parse(trimmed, fmt);
            } catch (Exception ignored) {}
        }
        return LocalDate.now();
    }

    private LocalDate parseExpiryDate(String expStr) {
        if (expStr == null || expStr.trim().isEmpty()) return null;
        
        try {
            String clean = expStr.trim().replaceAll("[/\\-]", "-");
            String[] parts = clean.split("-");
            if (parts.length == 2) {
                int month = Integer.parseInt(parts[0]);
                int year = Integer.parseInt(parts[1]);
                if (year < 100) year += 2000;
                
                LocalDate firstDay = LocalDate.of(year, month, 1);
                return firstDay.plusMonths(1).minusDays(1);
            } else if (parts.length == 3) {
                int day = Integer.parseInt(parts[0]);
                int month = Integer.parseInt(parts[1]);
                int year = Integer.parseInt(parts[2]);
                if (year < 100) year += 2000;
                return LocalDate.of(year, month, day);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void updateOverallSummary() {
        overallSummaryLabel.setText(String.format("Summary: %d bills loaded.", invoices.size()));
    }

    @FXML
    private void handleClose(ActionEvent event) {
        discardSmartProcurementDraft();
        Stage stage = (Stage) closeBtn.getScene().getWindow();
        stage.close();
    }

    private void discardSmartProcurementDraft() {
        if (smartProcurementDraftId != null) {
            smartProcurementDraftDAO.updateStatus(smartProcurementDraftId, "DISCARDED");
            smartProcurementDraftId = null;
        }
    }

    private void showAlert(String title, String content) {
        if (!javafx.application.Platform.isFxApplicationThread()) {
            javafx.application.Platform.runLater(() -> showAlert(title, content));
            return;
        }
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }
}
