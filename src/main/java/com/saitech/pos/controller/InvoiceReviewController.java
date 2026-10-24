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

public class InvoiceReviewController {
    private static final Logger logger = LoggerFactory.getLogger(InvoiceReviewController.class);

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

    @FXML
    public void initialize() {
        loadInitialData();
        setupInvoiceListView();
        setupItemsTable();
        setupItemResolutionWorkspace();
        setupVendorComboBox();
        
        taxAmountField.textProperty().addListener((obs, oldV, newV) -> {
            if (selectedInvoice != null && newV != null && !newV.isEmpty()) {
                try {
                    selectedInvoice.setTaxAmount(new BigDecimal(newV.replaceAll("[^0-9.]", "")));
                } catch(NumberFormatException e) { /* ignore */ }
            }
        });
        
        grandTotalField.textProperty().addListener((obs, oldV, newV) -> {
            if (selectedInvoice != null && newV != null && !newV.isEmpty()) {
                try {
                    selectedInvoice.setGrandTotal(new BigDecimal(newV.replaceAll("[^0-9.]", "")));
                } catch(NumberFormatException e) { /* ignore */ }
            }
        });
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
        TableColumn<InvoiceLineItem, String> nameCol = new TableColumn<>("Extracted Name");
        nameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        nameCol.setPrefWidth(220);
        nameCol.setEditable(false);

        TableColumn<InvoiceLineItem, String> batchCol = new TableColumn<>("Batch");
        batchCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        batchCol.setCellFactory(TextFieldTableCell.forTableColumn());
        batchCol.setOnEditCommit(event -> {
            event.getRowValue().setBatchNo(event.getNewValue());
            recalculateInvoiceTotals();
        });
        batchCol.setPrefWidth(85);

        TableColumn<InvoiceLineItem, String> expCol = new TableColumn<>("Expiry");
        expCol.setCellValueFactory(new PropertyValueFactory<>("expiryDate"));
        expCol.setCellFactory(TextFieldTableCell.forTableColumn());
        expCol.setOnEditCommit(event -> {
            event.getRowValue().setExpiryDate(event.getNewValue());
            recalculateInvoiceTotals();
        });
        expCol.setPrefWidth(75);

        TableColumn<InvoiceLineItem, Integer> qtyCol = new TableColumn<>("Net Qty");
        qtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        qtyCol.setCellFactory(TextFieldTableCell.forTableColumn(new IntegerStringConverter()));
        qtyCol.setOnEditCommit(event -> {
            event.getRowValue().setQuantity(event.getNewValue() != null ? event.getNewValue() : 0);
            recalculateInvoiceTotals();
        });
        qtyCol.setPrefWidth(70);

        TableColumn<InvoiceLineItem, Integer> freeQtyCol = new TableColumn<>("Free Qty");
        freeQtyCol.setCellValueFactory(new PropertyValueFactory<>("freeQuantity"));
        freeQtyCol.setCellFactory(TextFieldTableCell.forTableColumn(new IntegerStringConverter()));
        freeQtyCol.setOnEditCommit(event -> {
            event.getRowValue().setFreeQuantity(event.getNewValue() != null ? event.getNewValue() : 0);
            recalculateInvoiceTotals();
        });
        freeQtyCol.setPrefWidth(70);

        TableColumn<InvoiceLineItem, BigDecimal> packSizeCol = new TableColumn<>("Pack Size");
        packSizeCol.setCellValueFactory(new PropertyValueFactory<>("effectivePackSize"));
        packSizeCol.setCellFactory(TextFieldTableCell.forTableColumn(new BigDecimalStringConverter()));
        packSizeCol.setEditable(false);
        packSizeCol.setPrefWidth(70);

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
        rateCol.setCellFactory(TextFieldTableCell.forTableColumn(new BigDecimalStringConverter()));
        rateCol.setOnEditCommit(event -> {
            event.getRowValue().setPurchaseRate(event.getNewValue() != null ? event.getNewValue() : BigDecimal.ZERO);
            recalculateInvoiceTotals();
        });
        rateCol.setPrefWidth(75);

        TableColumn<InvoiceLineItem, BigDecimal> mrpCol = new TableColumn<>("MRP");
        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        mrpCol.setCellFactory(TextFieldTableCell.forTableColumn(new BigDecimalStringConverter()));
        mrpCol.setOnEditCommit(event -> {
            event.getRowValue().setMrp(event.getNewValue() != null ? event.getNewValue() : BigDecimal.ZERO);
            recalculateInvoiceTotals();
        });
        mrpCol.setPrefWidth(75);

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
            return new SimpleStringProperty(name != null ? name : "⚠ UNLINKED — Add in Inventory first");
        });
        linkCol.setPrefWidth(180);
        linkCol.setEditable(false);

        TableColumn<InvoiceLineItem, String> statusCol = new TableColumn<>("Status");
        statusCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getStatus()));
        statusCol.setPrefWidth(80);

        itemsTable.getColumns().addAll(
                nameCol, batchCol, expCol, packSizeCol, qtyCol, freeQtyCol, ptrCol, discCol, rateCol, mrpCol, taxCol, linkCol, statusCol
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
        
        // Parse date
        try {
            if (invoice.getInvoiceDate() != null) {
                String dStr = invoice.getInvoiceDate().replaceAll("[/\\-]", "-");
                String[] parts = dStr.split("-");
                if (parts.length == 3) {
                    // Try parsing DD-MM-YYYY or YYYY-MM-DD
                    if (parts[0].length() == 4) {
                        invoiceDatePicker.setValue(LocalDate.parse(dStr));
                    } else {
                        // format to YYYY-MM-DD
                        int day = Integer.parseInt(parts[0]);
                        int month = Integer.parseInt(parts[1]);
                        int year = Integer.parseInt(parts[2]);
                        if (year < 100) year += 2000;
                        invoiceDatePicker.setValue(LocalDate.of(year, month, day));
                    }
                }
            }
        } catch (Exception e) {
            invoiceDatePicker.setValue(LocalDate.now());
        }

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
        selectedItem.setStatus("MATCHED");
        
        // Copy standard HSN code if missing from invoice
        if (selectedItem.getHsnCode() == null || selectedItem.getHsnCode().trim().isEmpty()) {
            selectedItem.setHsnCode(matched.getHsnCode());
        }
        
        // Copy standard database tax details
        selectedItem.setTaxPercent(matched.getTaxPercentage());
        BigDecimal half = matched.getTaxPercentage().divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
        selectedItem.setCgstPercent(half);
        selectedItem.setSgstPercent(half);

        selectedItem.setEffectivePackSize(matched.getEffectivePackSize());

        itemsTable.refresh();
        selectItem(selectedItem); // update badge
        recalculateInvoiceTotals();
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
            dialogStage.initModality(javafx.stage.Modality.WINDOW_MODAL);
            dialogStage.initOwner(vendorSearchComboBox.getScene().getWindow());
            dialogStage.setScene(com.saitech.pos.util.UiUtil.createStyledScene(getClass(), page));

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

    private void recalculateInvoiceTotals() {
        if (selectedInvoice == null) return;
        
        // Perform local tax calculation
        BigDecimal subTotal = BigDecimal.ZERO;
        BigDecimal taxTotal = BigDecimal.ZERO;
        
        boolean isInterstate = false;
        // Check if vendor state is different from company settings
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
        } catch (Exception e) {
            // ignore
        }

        for (InvoiceLineItem item : selectedInvoice.getItems()) {
            BigDecimal qty = BigDecimal.valueOf(item.getQuantity());
            BigDecimal multiplier = item.getEffectivePackSize() != null ? item.getEffectivePackSize() : BigDecimal.ONE;
            
            BigDecimal packs = qty.divide(multiplier, 8, RoundingMode.HALF_UP);
            BigDecimal rate = item.getPurchaseRate();
            if ((rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) && item.getPtr() != null && item.getPtr().compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal disc = item.getDiscountPercent() != null ? item.getDiscountPercent() : BigDecimal.ZERO;
                rate = item.getPtr().multiply(new BigDecimal("100").subtract(disc)).divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
                item.setPurchaseRate(rate.setScale(2, RoundingMode.HALF_UP));
            } else if (rate == null) {
                rate = BigDecimal.ZERO;
            }
            BigDecimal grossLine = rate.multiply(packs);
            
            // Calculate taxes
            BigDecimal taxPercent = item.getTaxPercent();
            TaxCalculationService.TaxBreakdown breakdown = taxCalculationService.calculate(
                    grossLine, taxPercent, isInterstate, false, item.getCessPercent()
            );
            
            subTotal = subTotal.add(breakdown.getTaxableValue());
            taxTotal = taxTotal.add(breakdown.getTotalTax());
        }

        BigDecimal grandTotal = subTotal.add(taxTotal);
        
        selectedInvoice.setSubTotal(subTotal);
        if (selectedInvoice.getTaxAmount() == null || selectedInvoice.getTaxAmount().compareTo(BigDecimal.ZERO) == 0) {
            selectedInvoice.setTaxAmount(taxTotal);
        }
        if (selectedInvoice.getGrandTotal() == null || selectedInvoice.getGrandTotal().compareTo(BigDecimal.ZERO) == 0) {
            selectedInvoice.setGrandTotal(grandTotal);
        }

        // Update labels
        if (!taxAmountField.isFocused()) {
            taxAmountField.setText(selectedInvoice.getTaxAmount() != null ? String.format("%.2f", selectedInvoice.getTaxAmount()) : "");
        }
        if (!grandTotalField.isFocused()) {
            grandTotalField.setText(selectedInvoice.getGrandTotal() != null ? String.format("%.2f", selectedInvoice.getGrandTotal()) : "");
        }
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

        // Verify all invoices have a matched vendor and all items are linked
        List<String> unresolvedErrors = new ArrayList<>();
        for (InvoiceExtractedData inv : invoices) {
            String invLabel = inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : new java.io.File(inv.getFilePath()).getName();
            if (inv.getMatchedVendorId() <= 0) {
                unresolvedErrors.add("Invoice [" + invLabel + "]: Vendor not resolved. Match to existing vendor or add new vendor.");
            }
            if (inv.getItems().isEmpty()) {
                unresolvedErrors.add("Invoice [" + invLabel + "]: Contains no line items.");
            }
            // Check for unlinked items
            List<String> unlinkedItems = new ArrayList<>();
            for (InvoiceLineItem line : inv.getItems()) {
                if (line.getMatchedItemId() <= 0 || "NEW".equals(line.getStatus()) || "UNRESOLVED".equals(line.getStatus())) {
                    unlinkedItems.add("  • " + line.getItemName());
                }
            }
            if (!unlinkedItems.isEmpty()) {
                unresolvedErrors.add("Invoice [" + invLabel + "]: " + unlinkedItems.size() + " item(s) not linked to inventory:\n" +
                        String.join("\n", unlinkedItems) + "\n" +
                        "→ Please link each item to an existing product, or add the item in Inventory first.");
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
                processAndCommitInvoices();
            }
        });
    }

    private void syncCurrentInvoiceFromUI() {
        if (selectedInvoice == null) return;
        // Sync invoice number from text field
        String editedInvoiceNo = invoiceNoField.getText();
        if (editedInvoiceNo != null && !editedInvoiceNo.trim().isEmpty()) {
            selectedInvoice.setInvoiceNumber(editedInvoiceNo.trim());
        }
        // Sync invoice date from date picker
        if (invoiceDatePicker.getValue() != null) {
            selectedInvoice.setInvoiceDate(invoiceDatePicker.getValue().toString());
        }
    }

    private void processAndCommitInvoices() {
        int committedCount = 0;
        
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false); // transaction boundary
            
            try {
                // Sync current UI edits before committing
                syncCurrentInvoiceFromUI();
                
                for (InvoiceExtractedData inv : invoices) {

                    // 2. Build and save PurchaseInvoice
                    PurchaseInvoice pinv = new PurchaseInvoice();
                    pinv.setInvoiceNo(inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : "SCAN-" + System.currentTimeMillis());
                    pinv.setVendorInvoiceNo(inv.getInvoiceNumber());
                    
                    // Parse the stored invoice date from the model (synced from UI)
                    LocalDate invDate = LocalDate.now();
                    try {
                        if (inv.getInvoiceDate() != null) {
                            invDate = LocalDate.parse(inv.getInvoiceDate());
                        }
                    } catch (Exception e) {
                        // fallback to today
                    }
                    pinv.setInvoiceDate(invDate);
                    pinv.setVendorId(inv.getMatchedVendorId());
                    pinv.setVendorName(inv.getMatchedVendorName());
                    pinv.setPaymentMode("Cash"); // default
                    pinv.setPaymentStatus("Paid"); // default
                    
                    // Map items
                    List<PurchaseItem> pitems = new ArrayList<>();
                    BigDecimal baseTotal = BigDecimal.ZERO;
                    BigDecimal taxTotal = BigDecimal.ZERO;
                    BigDecimal cgstTotal = BigDecimal.ZERO;
                    BigDecimal sgstTotal = BigDecimal.ZERO;
                    BigDecimal igstTotal = BigDecimal.ZERO;

                    // Fetch POS configuration to check interstate
                    CompanySettings compSettings = CompanySettingsDAO.getCachedSettings();
                    String compStateCode = compSettings.getStateCode() != null ? compSettings.getStateCode() : "19";
                    Vendor selectedVendor = vendorDAO.getVendorById(inv.getMatchedVendorId());
                    boolean isInterstate = selectedVendor != null && selectedVendor.getStateCode() != null && !compStateCode.equals(selectedVendor.getStateCode());

                    for (InvoiceLineItem line : inv.getItems()) {
                        PurchaseItem pi = new PurchaseItem();
                        pi.setItemId(line.getMatchedItemId());
                        pi.setItemName(line.getMatchedItemName());
                        pi.setBatchNo(line.getBatchNo());
                        
                        // Parse expiry
                        LocalDate expDate = parseExpiryDate(line.getExpiryDate());
                        pi.setExpiryDate(expDate);
                        
                        BigDecimal multiplier = BigDecimal.ONE;
                        // Authoritative tax values from matched DB item (overrides Gemini extraction which may miss tax cols)
                        BigDecimal effectiveTaxPercent = line.getTaxPercent() != null ? line.getTaxPercent() : BigDecimal.ZERO;
                        BigDecimal effectiveCessPercent = line.getCessPercent() != null ? line.getCessPercent() : BigDecimal.ZERO;
                        String effectiveHsnCode = line.getHsnCode();
                        String effectiveGenericName = null;

                        if (line.getMatchedItemId() > 0) {
                            try {
                                Item matchedItem = itemDAO.getItemById(line.getMatchedItemId());
                                if (matchedItem != null) {
                                    multiplier = matchedItem.getStockMultiplier();
                                    // Always use DB item's tax percentage as the authoritative source.
                                    // Gemini OCR often fails to read the GST% column correctly.
                                    if (matchedItem.getTaxPercentage() != null && matchedItem.getTaxPercentage().compareTo(BigDecimal.ZERO) > 0) {
                                        effectiveTaxPercent = matchedItem.getTaxPercentage();
                                    }
                                    // Use DB cess percent if available
                                    if (matchedItem.getCessPercent() != null && matchedItem.getCessPercent().compareTo(BigDecimal.ZERO) > 0) {
                                        effectiveCessPercent = matchedItem.getCessPercent();
                                    }
                                    // Fill HSN from DB if missing from extracted data
                                    if (effectiveHsnCode == null || effectiveHsnCode.trim().isEmpty()) {
                                        effectiveHsnCode = matchedItem.getHsnCode();
                                    }
                                    effectiveGenericName = matchedItem.getGenericName();
                                }
                            } catch (Exception e) {
                                // ignore - use extracted values
                            }
                        }

                        int multiplierInt = multiplier.intValue();
                        int packs = line.getQuantity() / multiplierInt;
                        int loose = line.getQuantity() % multiplierInt;
                        int freePacks = line.getFreeQuantity() / multiplierInt;

                        pi.setQuantity(packs);
                        pi.setLooseQuantity(loose);
                        pi.setFreeQuantity(freePacks);
                        pi.setUnitRatio(multiplier);
                        BigDecimal effectivePtr = (line.getPtr() != null && line.getPtr().compareTo(BigDecimal.ZERO) > 0)
                                ? line.getPtr()
                                : (line.getPurchaseRate() != null ? line.getPurchaseRate() : BigDecimal.ZERO);
                        BigDecimal effectiveDisc = line.getDiscountPercent() != null ? line.getDiscountPercent() : BigDecimal.ZERO;
                        BigDecimal effectivePurRate = line.getPurchaseRate();
                        if ((effectivePurRate == null || effectivePurRate.compareTo(BigDecimal.ZERO) <= 0 || effectivePurRate.compareTo(effectivePtr) == 0) && effectiveDisc.compareTo(BigDecimal.ZERO) > 0) {
                            effectivePurRate = effectivePtr.multiply(new BigDecimal("100").subtract(effectiveDisc)).divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
                        } else if (effectivePurRate == null || effectivePurRate.compareTo(BigDecimal.ZERO) <= 0) {
                            effectivePurRate = effectivePtr;
                        }

                        pi.setPtr(effectivePtr);
                        pi.setDiscountPercent(effectiveDisc);
                        pi.setPurchaseRate(effectivePurRate);
                        pi.setMrp(line.getMrp());
                        pi.setTaxPercent(effectiveTaxPercent);
                        pi.setInterstate(isInterstate);
                        pi.setHsnCode(effectiveHsnCode);
                        pi.setGenericName(effectiveGenericName);
                        pi.setItcEligibility(itcEligibilityComboBox.getValue() != null ? itcEligibilityComboBox.getValue() : "ELIGIBLE");
                        
                        // Calculate line tax based on effective pack quantity (packs + loose / ratio)
                        BigDecimal qtyBigDecimal = BigDecimal.valueOf(line.getQuantity());
                        BigDecimal packsBigDecimal = qtyBigDecimal.divide(multiplier, 8, RoundingMode.HALF_UP);
                        BigDecimal grossLine = effectivePurRate.multiply(packsBigDecimal);
                        TaxCalculationService.TaxBreakdown breakdown = taxCalculationService.calculate(
                                grossLine, effectiveTaxPercent, isInterstate, false, effectiveCessPercent
                        );
                        
                        pi.setPurchaseRate(packsBigDecimal.compareTo(BigDecimal.ZERO) > 0 ? breakdown.getTaxableValue().divide(packsBigDecimal, 4, RoundingMode.HALF_UP) : effectivePurRate);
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
                                pi.setLandedCost(breakdown.getNetAmount().divide(totalPacks, 4, RoundingMode.HALF_UP));
                            } else {
                                pi.setLandedCost(breakdown.getTaxableValue().divide(totalPacks, 4, RoundingMode.HALF_UP));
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
                    BigDecimal finalNet = (inv.getGrandTotal() != null && inv.getGrandTotal().compareTo(BigDecimal.ZERO) > 0) ? inv.getGrandTotal() : baseTotal.add(taxTotal);
                    BigDecimal finalSub = baseTotal;
                    BigDecimal roundOff = finalNet.subtract(baseTotal.add(finalTax));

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
                    pinv.setNetAmount(finalNet);
                    pinv.setOtherCharges(BigDecimal.ZERO);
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
                
                // Invalidate dashboard and query caches so CA Dashboard / GST Filing
                // reflect the new purchases immediately (without waiting for cache TTL expiry).
                // The manual PurchaseDAO.savePurchase(invoice) wrapper does this automatically,
                // but Smart Scan calls the inner savePurchase(conn, invoice) directly.
                com.saitech.pos.util.DashboardCache.invalidate(com.saitech.pos.util.TenantContext.getCurrentTenantId());
                com.saitech.pos.util.QueryResultCache.getInstance().invalidateTenant(com.saitech.pos.util.TenantContext.getCurrentTenantId());
                
                // pg_notify for event-driven dashboard refresh.
                // Must commit after NOTIFY since conn is in manual-commit mode.
                try (java.sql.Statement notifyStmt = conn.createStatement()) {
                    notifyStmt.execute("NOTIFY dashboard_refresh");
                    conn.commit();
                } catch (Exception notifyEx) {
                    logger.warn("pg_notify failed after smart scan commit: {}", notifyEx.getMessage());
                }
                
                showAlert("Success", String.format("Stock committed successfully!\n- %d Purchase Invoice(s) Saved", committedCount));
                
                // Close window
                handleClose(null);

                
            } catch (Exception e) {
                conn.rollback(); // rollback transaction
                logger.error("Failed to commit invoices transaction", e);
                showAlert("Error", "Failed to commit invoices: " + e.getMessage());
            }
        } catch (Exception e) {
            logger.error("Database connection failure on commit", e);
            showAlert("Error", "Database error: " + e.getMessage());
        }
    }

    private LocalDate parseExpiryDate(String expStr) {
        if (expStr == null || expStr.trim().isEmpty()) {
            return LocalDate.now().plusYears(2); // fallback
        }
        
        try {
            String clean = expStr.trim().replaceAll("[/\\-]", "-");
            String[] parts = clean.split("-");
            if (parts.length == 2) {
                // MM-YY format
                int month = Integer.parseInt(parts[0]);
                int year = Integer.parseInt(parts[1]);
                if (year < 100) year += 2000;
                
                // Get last day of that month
                LocalDate firstDay = LocalDate.of(year, month, 1);
                return firstDay.plusMonths(1).minusDays(1);
            } else if (parts.length == 3) {
                // DD-MM-YYYY format
                int day = Integer.parseInt(parts[0]);
                int month = Integer.parseInt(parts[1]);
                int year = Integer.parseInt(parts[2]);
                if (year < 100) year += 2000;
                return LocalDate.of(year, month, day);
            }
        } catch (Exception e) {
            // ignore and fallback
        }
        return LocalDate.now().plusYears(2);
    }

    private void updateOverallSummary() {
        overallSummaryLabel.setText(String.format("Summary: %d bills loaded.", invoices.size()));
    }

    @FXML
    private void handleClose(ActionEvent event) {
        Stage stage = (Stage) closeBtn.getScene().getWindow();
        stage.close();
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }
}
