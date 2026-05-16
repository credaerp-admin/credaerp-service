package com.saitech.pos.controller;

import com.saitech.pos.dao.*;
import com.saitech.pos.model.*;
import com.saitech.pos.model.ColumnType;
import com.saitech.pos.service.Gstr2bImportService;
import com.saitech.pos.service.ImsImportService;
import com.saitech.pos.util.*;
import com.saitech.pos.util.FeatureFlags;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.RoundingMode;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.print.ReportPrintDocument;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.TableCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.net.URL;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.IdentityHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Controller for Reporting and Compliance Workspace.
 * Modernized with category-driven dropdown navigation and unified ReportDefinition model.
 */
public class ReportsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(ReportsController.class);

    // --- FXML Bindings (Dropdown Header) ---
    @FXML
    private ComboBox<String> categorySelector;
    @FXML
    private ComboBox<ReportDefinition> reportSelector;
    @FXML
    private DatePicker startDatePicker;
    @FXML
    private DatePicker endDatePicker;
    @FXML
    private Button generateReportBtn;

    // --- FXML Bindings (Metadata Labels/Badges) ---
    @FXML
    private Label activeReportValueLabel;
    @FXML
    private Label reportDescriptionLabel;
    @FXML
    private Label reportContextLabel;
    @FXML
    private Label reportHintLabel;
    @FXML
    private Label workspaceBadgeLabel;
    @FXML
    private Label heroWorkspaceBadgeLabel;
    @FXML
    private Label detailReportTitleLabel;
    @FXML
    private Label detailReportDescriptionLabel;
    @FXML
    private Label activeReportContextLabel;
    @FXML
    private Label selectedPeriodValueLabel;
    @FXML
    private Label recordsValueLabel;
    @FXML
    private Label recordsCardValueLabel;
    @FXML
    private Label complianceValueLabel;
    @FXML
    private Label complianceNoteLabel;
    @FXML
    private Label reportSummaryLabel;
    @FXML
    private Label reportSummaryMetaLabel;
    @FXML
    private Label toolbarReportSummaryLabel;
    @FXML
    private VBox gstWorkspaceCard;
    @FXML
    private Label gstWorkspaceHintLabel;
    @FXML
    private Label gstWorkspacePeriodLabel;
    @FXML
    private Label gstWorkspaceStatusLabel;
    @FXML
    private Label gstOutwardCountLabel;
    @FXML
    private Label gstInwardCountLabel;
    @FXML
    private Label gstHsnCountLabel;
    @FXML
    private Label gstIssueCountLabel;

    // --- FXML Bindings (Workspace Components) ---
    @FXML
    private TextField searchField;
    @FXML
    private TableView<ObservableList<String>> reportsTable;
    @FXML
    private HBox pagination;
    @FXML
    private Label paginationLabel;
    @FXML
    private Button prevPageBtn;
    @FXML
    private Button nextPageBtn;

    // --- Pagination Constants ---
    private static final int ROWS_PER_PAGE = 10;
    private static final double REPORT_ROW_HEIGHT = 42.0;
    private static final double REPORT_TABLE_HEADER_HEIGHT = 42.0;
    private static final double REPORT_TABLE_EXTRA_HEIGHT = 20.0;
    private static final double REPORT_PAGINATION_HEIGHT = 56.0;
    
    // --- Data Lists ---
    private ObservableList<ObservableList<String>> masterData = FXCollections.observableArrayList();
    private ObservableList<ObservableList<String>> filteredData = FXCollections.observableArrayList();
    private ObservableList<ObservableList<String>> currentData = FXCollections.observableArrayList();

    // --- DAOs ---
    private final SaleDAO saleDAO = new SaleDAO();
    private final PurchaseDAO purchaseDAO = new PurchaseDAO();
    private final ItemDAO itemDAO = new ItemDAO();
    private final AnalyticsDAO analyticsDAO = new AnalyticsDAO();
    private final TaxReportDAO taxReportDAO = new TaxReportDAO();
    private final ExtendedReportDAO extendedReportDAO = new ExtendedReportDAO();
    private final CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();
    private final H1RegisterDAO h1RegisterDAO = new H1RegisterDAO();
    private final GstPortalImportDAO gstPortalImportDAO = new GstPortalImportDAO();
    private final GstComplianceDAO gstComplianceDAO = new GstComplianceDAO();
    private final GstReconciliationDAO gstReconciliationDAO = new GstReconciliationDAO();
    private final GstFiledReturnDAO gstFiledReturnDAO = new GstFiledReturnDAO();
    private final GstFilingPeriodDAO gstFilingPeriodDAO = new GstFilingPeriodDAO();
    private final GstGstr1ManualRowDAO gstGstr1ManualRowDAO = new GstGstr1ManualRowDAO();
    private final CustomerPaymentDAO customerPaymentDAO = new CustomerPaymentDAO();
    private final Gstr2bImportService gstr2bImportService = new Gstr2bImportService();
    private final ImsImportService imsImportService = new ImsImportService();
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    // Used only for action workflows (GSTR-2B reconciliation) so the UI can persist decisions.
    private final IdentityHashMap<ObservableList<String>, ReportRowMetadata> reportRowMeta = new IdentityHashMap<>();

    // --- State Variables ---
    private LocalDate activeStartDate;
    private LocalDate activeEndDate;
    private LocalDateTime startDateTime;
    private LocalDateTime endDateTime;
    private boolean activeReportFiltersPinned;
    private final Map<Integer, ColumnType> columnTypeMap = new HashMap<>();
    private final Map<Integer, String> columnTitleMap = new HashMap<>(); // Logical title tracker for totals
    private final AtomicLong serverPageRequestVersion = new AtomicLong();
    private final AtomicLong gstWorkspaceRequestVersion = new AtomicLong();
    private boolean reportGenerated = false;
    private List<ReportDefinition> allReports = new ArrayList<>();
    private ReportDefinition activeReport;
    private int currentPage = 0;
    private int totalRecordsCount = 0;
    private Map<String, BigDecimal> reportTotals = new HashMap<>();

    // --- Inner Models ---
    public record ReportDefinition(
            String id,
            String title,
            String description,
            String category,
            String workspace,
            String hint,
            boolean isExtended,
            boolean snapshot,
            ExtendedReportMeta extendedMeta
    ) {
        @Override
        public String toString() {
            return title;
        }
    }

    public record ExtendedReportMeta(
            String key,
            String title,
            String description,
            String hint,
            String workspace,
            String complianceMode,
            String complianceNote,
            boolean snapshot,
            ReportColumn[] columns
    ) {}

    public record ReportColumn(String title, String key, double width, ColumnType type) {}


    private record ReportRowMetadata(Integer id, String type, Map<String, Object> extra) {
        public ReportRowMetadata(Integer id, String type) {
            this(id, type, null);
        }
    }

    private record ReportRange(LocalDate startDate, LocalDate endDate, LocalDateTime startDateTime, LocalDateTime endDateTime) {}

    private record PrintPreviewPayload(CompanySettings settings, ObservableList<ObservableList<String>> rows) {}

    private record GstWorkspaceSnapshot(int outwardRows, int inwardInvoices, int hsnRows, int issueRows, int portal2bDocs, int imsDocs) {}

    // --- Initialization ---

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        startDatePicker.valueProperty().addListener((obs, oldVal, newVal) -> {
            updateSelectedPeriodLabel();
            refreshGstWorkspaceSummary();
        });
        endDatePicker.valueProperty().addListener((obs, oldVal, newVal) -> {
            updateSelectedPeriodLabel();
            refreshGstWorkspaceSummary();
        });
        applyQuarterPreset();

        // Enforce exactly 10 rows per page at a consistent height
        TableFormatUtil.configureStandardTable(reportsTable);
        VBox.setVgrow(reportsTable, javafx.scene.layout.Priority.ALWAYS);

        initializeReportLibrary();
        setupSelectors();
        setupSearchFilter();
        setupReportRowActions();
        setupSummaryAutoUpdates();

        // Default entry point
        loadDefaultCategory();
        
        // Ensure table is bound to currentData
        reportsTable.setItems(currentData);
        
        // Register for cache invalidation events
        com.saitech.pos.util.EventBus.subscribe(com.saitech.pos.event.SaleCompletedEvent.class, evt -> {
            com.saitech.pos.util.CacheManager.removeByPrefix("extended_report_");
        });
    }

    private void setupReportRowActions() {
        reportsTable.setRowFactory(tv -> {
            TableRow<ObservableList<String>> row = new TableRow<>();
            ContextMenu menu = new ContextMenu();

            MenuItem markMatched = new MenuItem("Mark Matched");
            markMatched.setOnAction(evt -> applyPurchaseReconOverride(row.getItem(), GstReconciliationDAO.OverrideAction.MARK_MATCHED));
            MenuItem ignore = new MenuItem("Ignore (Do Not Claim)");
            ignore.setOnAction(evt -> applyPurchaseReconOverride(row.getItem(), GstReconciliationDAO.OverrideAction.IGNORE));
            MenuItem supplierFollowup = new MenuItem("Supplier Follow-up");
            supplierFollowup.setOnAction(evt -> applyPurchaseReconOverride(row.getItem(), GstReconciliationDAO.OverrideAction.SUPPLIER_FOLLOWUP));
            MenuItem booksFix = new MenuItem("Books Fix Required");
            booksFix.setOnAction(evt -> applyPurchaseReconOverride(row.getItem(), GstReconciliationDAO.OverrideAction.BOOKS_FIX_REQUIRED));
            MenuItem clearOverride = new MenuItem("Clear Override");
            clearOverride.setOnAction(evt -> clearPurchaseReconOverride(row.getItem()));

            menu.getItems().addAll(markMatched, ignore, supplierFollowup, booksFix, new SeparatorMenuItem(), clearOverride);

            ContextMenu imsMenu = new ContextMenu();
            MenuItem imsAccepted = new MenuItem("Local IMS: Accepted");
            imsAccepted.setOnAction(evt -> applyImsLocalOverride(row.getItem(), "ACCEPTED"));
            MenuItem imsRejected = new MenuItem("Local IMS: Rejected");
            imsRejected.setOnAction(evt -> applyImsLocalOverride(row.getItem(), "REJECTED"));
            MenuItem imsPending = new MenuItem("Local IMS: Pending");
            imsPending.setOnAction(evt -> applyImsLocalOverride(row.getItem(), "PENDING"));
            MenuItem imsNotEligible = new MenuItem("Local IMS: Not Eligible");
            imsNotEligible.setOnAction(evt -> applyImsLocalOverride(row.getItem(), "NOT_ELIGIBLE"));
            MenuItem imsClear = new MenuItem("Clear Override");
            imsClear.setOnAction(evt -> clearImsLocalOverride(row.getItem()));
            imsMenu.getItems().addAll(imsAccepted, imsRejected, imsPending, imsNotEligible, new SeparatorMenuItem(), imsClear);

            row.itemProperty().addListener((obs, oldVal, newVal) -> {
                if (newVal == null) {
                    row.setContextMenu(null);
                    return;
                }
                if (activeReport != null && "GSTR2".equalsIgnoreCase(activeReport.id())) {
                    row.setContextMenu(menu);
                } else if (activeReport != null && "IMS_REVIEW".equalsIgnoreCase(activeReport.id())) {
                    row.setContextMenu(imsMenu);
                } else {
                    row.setContextMenu(null);
                }
            });

            // Double-click for drill-down
            row.setOnMouseClicked(evt -> {
                if (evt.getClickCount() == 2 && !row.isEmpty()) {
                    handleDrillDown(row.getItem());
                }
            });

            return row;
        });
    }

    private void handleDrillDown(ObservableList<String> row) {
        ReportRowMetadata meta = reportRowMeta.get(row);
        if (meta == null) {
            return;
        }

        String type = meta.type();
        Integer id = meta.id();

        if ("SALE".equals(type) && id != null) {
            showSaleInvoiceDrillDown(id);
        } else if ("PURCHASE".equals(type) && id != null) {
            showPurchaseInvoiceDrillDown(id);
        } else if ("GSTR1_SECTION".equals(type)) {
            if (meta.extra() != null && meta.extra().containsKey("section")) {
                drillDownToGstr1Section((String) meta.extra().get("section"));
            }
        } else if ("GSTR3B_TABLE".equals(type)) {
            if (meta.extra() != null && meta.extra().containsKey("table_code")) {
                drillDownTo3bTable((String) meta.extra().get("table_code"));
            }
        }
    }

    private void drillDownTo3bTable(String code) {
        if (code == null) return;
        if (code.startsWith("3.1")) {
            categorySelector.setValue("Sale");
            reportSelector.getItems().stream()
                .filter(r -> "SALES_REGISTER".equals(r.id()))
                .findFirst()
                .ifPresent(r -> {
                    reportSelector.setValue(r);
                    generateReport();
                });
        } else if (code.startsWith("4(A)")) {
            categorySelector.setValue("Procurement");
            reportSelector.getItems().stream()
                .filter(r -> "PURCHASE_REGISTER".equals(r.id()))
                .findFirst()
                .ifPresent(r -> {
                    reportSelector.setValue(r);
                    generateReport();
                });
        }
    }

    private void showSaleInvoiceDrillDown(int invoiceId) {
        AppExecutor.execute(() -> {
            SaleInvoice inv = saleDAO.getInvoiceById(invoiceId);
            List<CustomerPayment> pmts = customerPaymentDAO.getPaymentsByInvoice(invoiceId);
            Platform.runLater(() -> {
                if (inv != null) {
                    showSaleDetailsDialog(inv, pmts);
                }
            });
        });
    }

    private void showSaleDetailsDialog(SaleInvoice invoice, List<CustomerPayment> payments) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== SALES INVOICE DETAILS ===\n");
        sb.append("Invoice No     : ").append(invoice.getInvoiceNo()).append("\n");
        sb.append("Date           : ").append(invoice.getInvoiceDate() != null ? invoice.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")) : "").append("\n");
        String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
        sb.append(String.format("%-15s: ", term)).append(invoice.getCustomerName() != null ? invoice.getCustomerName() : "Walk-in").append("\n");
        if (com.saitech.pos.util.FeatureFlags.isDoctorEnabled()) {
            sb.append("Doctor         : ").append(invoice.getDoctorName() != null ? invoice.getDoctorName() : "Self").append("\n");
        }
        sb.append("Payment Mode   : ").append(invoice.getPaymentSummary()).append("\n");
        sb.append("Payment Status : ").append(invoice.getPaymentStatus()).append("\n");
        sb.append("Paid Amount    : Rs. ").append(invoice.getPaidAmount() != null ? invoice.getPaidAmount() : 0).append("\n");
        sb.append("Balance Due    : Rs. ").append(invoice.getBalanceAmount() != null ? invoice.getBalanceAmount() : 0).append("\n\n");
        
        sb.append("=== FINANCIALS ===\n");
        sb.append("Total Amount   : Rs. ").append(invoice.getTotalAmount()).append("\n");
        sb.append("Tax Amount     : Rs. ").append(invoice.getTaxAmount()).append("\n");
        sb.append("Discount       : Rs. ").append(invoice.getDiscountAmount()).append("\n");
        sb.append("Net Amount     : Rs. ").append(invoice.getNetAmount()).append("\n\n");

        sb.append("=== ITEMS (").append(invoice.getItems() != null ? invoice.getItems().size() : 0).append(") ===\n");
        sb.append(String.format("%-30s | %-12s | %-8s | %-8s | %-10s\n", 
                "Item Name", "Batch", "Qty", "Rate", "Net Amt"));
        sb.append("-".repeat(80)).append("\n");
        
        if (invoice.getItems() != null) {
            for (com.saitech.pos.model.SaleItem item : invoice.getItems()) {
                String displayName = item.getItemName();
                if (item.getVariantName() != null && !item.getVariantName().isEmpty()) {
                    displayName += " [" + item.getVariantName() + "]";
                }
                sb.append(String.format("%-30s | %-12s | %-8s | %-8s | %-10s\n",
                        displayName != null ? (displayName.length() > 28 ? displayName.substring(0, 28) + ".." : displayName) : "Unknown",
                        item.getBatchNo(),
                        item.getQuantity(),
                        item.getItemPrice(), // Rate
                        item.getNetAmount()
                ));
            }
        }
        
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Invoice Details Drill-down");
        alert.setHeaderText("Invoice: " + invoice.getInvoiceNo());
        TextArea textArea = new TextArea(sb.toString());
        textArea.setEditable(false);
        textArea.setPrefWidth(700);
        textArea.setPrefHeight(400);
        textArea.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 14px;");
        alert.getDialogPane().setContent(textArea);
        alert.getDialogPane().setMinWidth(750);
        alert.showAndWait();
    }

    private void showPurchaseInvoiceDrillDown(int invoiceId) {
        AppExecutor.execute(() -> {
            PurchaseInvoice inv = purchaseDAO.getInvoiceById(invoiceId);
            // Fetch items on background thread to avoid blocking FX thread
            List<PurchaseItem> items = inv != null ? purchaseDAO.getInvoiceItems(inv.getId()) : List.of();
            Platform.runLater(() -> {
                if (inv != null) {
                    showPurchaseDetailsDialog(inv, items);
                }
            });
        });
    }

    private void showPurchaseDetailsDialog(PurchaseInvoice selected, List<PurchaseItem> items) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== PROCUREMENT DETAILS ===\n");
        sb.append("Invoice No     : ").append(selected.getInvoiceNo()).append("\n");
        sb.append("Date           : ").append(selected.getInvoiceDate() != null ? selected.getInvoiceDate().toString() : "").append("\n");
        sb.append("Vendor         : ").append(selected.getVendorName()).append("\n");
        sb.append("GSTIN          : ").append(selected.getVendorGstin() != null ? selected.getVendorGstin() : "-").append("\n");
        sb.append("Payment Status : ").append(selected.getPaymentStatus()).append("\n\n");

        sb.append("=== FINANCIALS ===\n");
        sb.append("Total Amount   : Rs. ").append(selected.getTotalAmount()).append("\n");
        sb.append("Tax Amount     : Rs. ").append(selected.getTaxAmount()).append("\n");
        sb.append("Discount       : Rs. ").append(selected.getDiscountAmount()).append("\n");
        sb.append("Net Amount     : Rs. ").append(selected.getNetAmount()).append("\n\n");

        sb.append("=== ITEMS (").append(items != null ? items.size() : 0).append(") ===\n");
        sb.append(String.format("%-25s | %-10s | %-12s | %-10s | %-5s | %-8s | %-8s | %-9s\n", 
                "Item Name", "HSN", "Batch", "Expiry", "Qty", "Rate", "Tax%", "Net Amt"));
        sb.append("-".repeat(110)).append("\n");
        
        if (items != null) {
            for (PurchaseItem item : items) {
                sb.append(String.format("%-25s | %-10s | %-12s | %-10s | %-5s | %-8s | %-8s | %-9s\n",
                        item.getItemName() != null ? (item.getItemName().length() > 23 ? item.getItemName().substring(0, 23) + ".." : item.getItemName()) : "Unknown",
                        item.getHsnCode() != null ? item.getHsnCode() : "-",
                        item.getBatchNo() != null ? item.getBatchNo() : "-",
                        item.getExpiryDate() != null ? item.getExpiryDate().toString() : "N/A",
                        String.valueOf(item.getQuantity()),
                        item.getPurchaseRate() != null ? item.getPurchaseRate() : "0.00",
                        item.getTaxPercent() != null ? item.getTaxPercent() + "%" : "0%",
                        item.getNetAmount() != null ? item.getNetAmount() : "0.00"
                ));
            }
        }
        
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Procurement Details Drill-down");
        alert.setHeaderText("Invoice: " + selected.getInvoiceNo());
        TextArea textArea = new TextArea(sb.toString());
        textArea.setEditable(false);
        textArea.setPrefWidth(850);
        textArea.setPrefHeight(400);
        textArea.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 14px;");
        alert.getDialogPane().setContent(textArea);
        alert.getDialogPane().setMinWidth(900);
        alert.showAndWait();
    }

    private void setupSummaryAutoUpdates() {
        filteredData.addListener((javafx.collections.ListChangeListener<ObservableList<String>>) c -> {
            updateFloatingTotals();
        });
    }

    private void updateFloatingTotals() {
        if (filteredData.isEmpty()) {
            Platform.runLater(() -> reportSummaryLabel.setText("Ready"));
            return;
        }

        BigDecimal totalTaxable = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;

        for (ObservableList<String> row : filteredData) {
            for (Map.Entry<Integer, ColumnType> entry : columnTypeMap.entrySet()) {
                int idx = entry.getKey();
                ColumnType type = entry.getValue();
                
                if (idx < row.size()) {
                    String val = row.get(idx);
                    if (val == null || val.isBlank()) continue;
                    
                    try {
                        // Clean currency symbols, commas, and formatting noise (e.g., 'Rs. ', '%')
                        String cleanVal = val.replaceAll("[^0-9.\\-]", "");
                        if (cleanVal.isEmpty() || cleanVal.equals("-")) continue;
                        
                        BigDecimal amt = new BigDecimal(cleanVal);
                        if (type == ColumnType.AMOUNT) {
                            String title = columnTitleMap.getOrDefault(idx, "").toUpperCase();
                            
                            // Skip percentages, rates, and negation columns
                            if (title.contains("%") || title.contains("PERCENT") || title.contains("RATE")) {
                                continue;
                            }

                            // Skip columns that should NOT be summed into any financial bucket.
                            // DISCOUNT, ROUND-OFF, SCHEME, and MRP are cost-adjustment/pricing columns,
                            // not revenue, tax, or net receivable values. Summing them would inflate
                            // the Total bucket via the fallback path.
                            if (title.contains("DISCOUNT") || title.contains("ROUND") ||
                                title.contains("SCHEME") || title.contains("MRP")) {
                                continue;
                            }
                            
                            // Categorize based on keywords
                            if (title.contains("TAXABLE") || title.contains("DEBIT")) {
                                totalTaxable = totalTaxable.add(amt);
                            } else if (title.contains("TAX") || title.contains("GST") || title.contains("CREDIT") || title.contains("VAT")) {
                                totalTax = totalTax.add(amt);
                            } else if (title.contains("NET") || title.contains("TOTAL") || title.contains("VALUE") || 
                                       title.contains("AMOUNT") || title.contains("GROSS") || title.contains("BALANCE")) {
                                totalNet = totalNet.add(amt);
                            } else {
                                // Ultimate fallback for any unhandled AMOUNT column that isn't a rate/%
                                totalNet = totalNet.add(amt);
                            }
                        }
                    } catch (Exception ignored) {}
                }
            }
        }

        final String reportTitle = activeReport != null ? activeReport.title() : "Report";
        final int rowCount = filteredData.size();
        final String summaryText = String.format("%s | Records: %d", reportTitle, rowCount);
        Platform.runLater(() -> {
            if (reportSummaryLabel != null) reportSummaryLabel.setText(summaryText);
            if (toolbarReportSummaryLabel != null) toolbarReportSummaryLabel.setText(summaryText);
        });
    }

    private void setupSelectors() {
        if (FeatureFlags.isPharmacy()) {
            categorySelector.getItems().setAll("Sale", "Procurement", "Inventory", "GST Audit Reports", "Compliance");
        } else {
            categorySelector.getItems().setAll("Sale", "Procurement", "Inventory", "GST Audit Reports");
        }
        categorySelector.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                updateReportSelectorOptions(newVal);
            }
        });

        // Modern dual-line cell rendering for better readability in dropdown list
        reportSelector.setCellFactory(lv -> new ReportListCell());
        
        // IMPORTANT: Use a standard, simple cell for the button itself to keep the UI compact
        reportSelector.setButtonCell(new ListCell<ReportDefinition>() {
            @Override
            protected void updateItem(ReportDefinition item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.title()); // Only show the title on the button
                }
            }
        });

        reportSelector.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                activeReport = newVal;
                switchReportView();
            }
        });
    }

    /**
     * Custom cell for the reports dropdown to show Title and Description together.
     */
    private class ReportListCell extends ListCell<ReportDefinition> {
        private final VBox container = new VBox(1);
        private final Label titleLabel = new Label();
        private final Label descLabel = new Label();

        public ReportListCell() {
            titleLabel.getStyleClass().add("title-label");
            descLabel.getStyleClass().add("desc-label");
            descLabel.setWrapText(true);
            descLabel.setMaxWidth(400); // Prevent extremely long lines in popup
            container.getChildren().addAll(titleLabel, descLabel);
            container.getStyleClass().add("rich-combo-cell");
        }

        @Override
        protected void updateItem(ReportDefinition item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
            } else {
                titleLabel.setText(item.title());
                descLabel.setText(item.description());
                setGraphic(container);
                setText(null);
            }
        }
    }

    private void updateReportSelectorOptions(String category) {
        List<ReportDefinition> filtered = allReports.stream()
                .filter(r -> r.category().equalsIgnoreCase(category))
                .sorted(Comparator.comparing(ReportDefinition::title))
                .collect(Collectors.toList());
        reportSelector.getItems().setAll(filtered);
        if (!filtered.isEmpty()) {
            reportSelector.setValue(filtered.get(0));
        }
    }

    private void loadDefaultCategory() {
        categorySelector.setValue("Sale");
    }

    private void initializeReportLibrary() {
        allReports.clear();
        
        String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
        String lowerTerm = term.toLowerCase();

        // Standard Sale Reports
        allReports.add(new ReportDefinition("DAY_BOOK", "Day Book", "Daily billing and payment collection summary for reconciliation, cashier closing, and variance checks.", "Sale", "Operations workspace", "Open this during shift handover and daily closure.", false, false, null));
        allReports.add(new ReportDefinition("SALES_REGISTER", "Sales Register", "Invoice-level sales ledger for operations review.", "Sale", "Operations workspace", "Standard invoice listing.", false, false, null));
        allReports.add(new ReportDefinition("SALES_REGISTER_SLAB", "Sales Register (Slab-wise)", "Sales grouped by tax rates for GST reconciliation.", "GST Audit Reports", "Compliance workspace", "Verify tax consistency by rate.", false, false, null));
        allReports.add(new ReportDefinition("ITEM_PERFORMANCE", "Item Performance", "Item-wise sales and tax performance view to identify winners, laggards, and pricing patterns.", "Sale", "Operations workspace", "Use for assortment decisions and category level optimization.", false, false, null));
        if (FeatureFlags.isPharmacy()) {
            allReports.add(new ReportDefinition("DOCTOR_INSIGHTS", "Doctor Insights", "Prescription trend view showing doctor-linked sales contribution and prescribing volume.", "Sale", "Operations workspace", "Useful for relationship tracking and clinical demand trends.", false, false, null));
        }
        allReports.add(new ReportDefinition("PROFIT_LOSS", "Profit & Loss", "Period profitability snapshot based on realized sales margin (Sales - COGS) with discount impact.", "Sale", "Operations workspace", "Best used for owner review and margin health discussions.", false, false, null));
        allReports.add(new ReportDefinition("CREDIT_NOTES", "Credit Notes", "Sales return credit note register.", "Sale", "Operations workspace", "Track outstanding credit obligations.", false, false, null));

        // Standard Procurement Reports
        allReports.add(new ReportDefinition("PURCHASE_REGISTER", "Procurement Register", "Vendor invoice summary for stock intake review, payable checks, and procurement analysis.", "Procurement", "Operations workspace", "Useful for GRN verification, vendor follow-up, and procurement audits.", false, false, null));
        allReports.add(new ReportDefinition("RETURNS_REGISTER", "Returns Register", "Unified view of sales and purchase returns for disputes, stock correction, and audit traceability.", "Procurement", "Operations workspace", "Use during month-end reconciliation to reconcile reverse flows.", false, false, null));

        // Standard Inventory Reports
        allReports.add(new ReportDefinition("STOCK_VALUATION", "Stock Valuation", "Batch-wise cost and MRP valuation (aligned with group stock reports); items without batch rows use master rates.", "Inventory", "Operations workspace", "Helps owners and managers understand locked inventory value.", false, true, null));
        allReports.add(new ReportDefinition("MOVEMENT_ANALYSIS", "Movement Analysis", "Fast, slow, and non-moving analysis to improve cash flow and reduce dead inventory.", "Inventory", "Operations workspace", "Review weekly to tighten buying decisions and shelf rotation.", false, false, null));
        allReports.add(new ReportDefinition("REORDER_ALERTS", "Reorder Alerts", "Low-stock monitoring report to prevent stock-outs on high-demand items.", "Inventory", "Operations workspace", "Review every morning before raising purchase orders.", false, true, null));
        allReports.add(new ReportDefinition("EXPIRY_MONITORING", "Expiry Monitoring", "Batch-level expiry risk report to prevent dead stock, regulatory exposure, and quality issues.", "Inventory", "Compliance workspace", "Prioritize expired and near-expiry batches during daily stock rounds.", false, true, null));

        // GST Compliance Reports — unique audit/CA views only
        // (Filing-workflow reports like GSTR-1, GSTR-3B Tie-out, Reconciliation, Readiness,
        //  Import History, Snapshots, Tax Summary, HSN are available via GST Filing module
        //  and CA Dashboard. Removed from here to eliminate redundancy per audit.)
        allReports.add(new ReportDefinition("GSTR1", "GSTR-1 Register", "Comprehensive GSTR-1 register containing B2B, B2C, and CDNR outward supplies mapped to filing columns.", "GST Audit Reports", "Compliance workspace", "This is the primary outward supply audit trail. (Read-only view — use GST Filing module for submission) Ensure it matches GSTR-1 before filing.", false, false, null));
        allReports.add(new ReportDefinition("GSTR2", "GSTR-2B Reconciliation", "Books vs GSTR-2B inward reconciliation audit trail with vendor-wise status and mismatch flags.", "GST Audit Reports", "Compliance workspace", "Run this after importing GSTR-2B JSON to verify ITC eligibility and supplier consistency.", false, false, null));
        allReports.add(new ReportDefinition("GSTR3B_DRAFT", "GSTR-3B Draft (Books)", "Draft GSTR-3B working paper computed from books with portal reference values (where available).", "GST Audit Reports", "Compliance workspace", "Use this as the accountant draft for 3B tables and cross-check with portal/tie-out before filing.", false, false, null));
        allReports.add(new ReportDefinition("GSTR1_FILED_VS_BOOKS", "GSTR-1 Filed vs Books", "Audit view comparing imported filed GSTR-1 section totals (portal summary) against the books-prepared GSTR-1 for the same tax period.", "GST Audit Reports", "Compliance workspace", "Import filed GSTR-1 summary (CSV) using GST workspace, then review deltas before locking the month.", false, false, null));
        allReports.add(new ReportDefinition("GSTR2_SUMMARY", "GSTR-2B Summary", "Portal-style bucket totals (counts + values) for inward reconciliation across books vs GSTR-2B and IMS.", "GST Audit Reports", "Compliance workspace", "Use this for a quick month-end view of where ITC is blocked: missing on portal, missing in books, mismatches, IMS pending/rejected.", false, false, null));
        allReports.add(new ReportDefinition("GSTR2_SUPPLIER_SUMMARY", "GSTR-2B Supplier Summary", "Supplier-wise inward reconciliation summary to prioritize vendor follow-up and corrections.", "GST Audit Reports", "Compliance workspace", "Use this to focus on top suppliers driving review issues and to coordinate vendor follow-ups.", false, false, null));
        allReports.add(new ReportDefinition("IMS_REVIEW", "IMS Review", "Portal IMS inward invoice list with recipient-side actions (accepted/rejected/pending) for compliance tracking and ITC readiness.", "GST Audit Reports", "Compliance workspace", "Import IMS JSON, then review and resolve pending actions before month close.", false, false, null));

        // Standard Compliance Reports
        if (FeatureFlags.isPharmacy()) {
            allReports.add(new ReportDefinition("NARCOTICS_REGISTER", "Narcotics Register", "Controlled-drug dispensing register with " + lowerTerm + ", batch, prescriber, and invoice references.", "Compliance", "Compliance workspace", "Keep this ready for inspector visits and controlled substance audits.", false, false, null));
            allReports.add(new ReportDefinition("SCHEDULE_H1", "Schedule H1 Register", "Prescription-linked Schedule H1 sales history with " + lowerTerm + " and doctor references.", "Compliance", "Compliance workspace", "Review before inspections and for mandatory medicine sale recordkeeping.", false, false, null));
        }

        // Add Extended Reports from Catalog
        for (ExtendedReportMeta meta : getExtendedReportCatalog()) {
            if (!FeatureFlags.isPharmacy() && "hRegister".equalsIgnoreCase(meta.key())) {
                continue;
            }
            String category = determineCategory(meta);
            allReports.add(new ReportDefinition(
                meta.key(), meta.title(), meta.description(), category, meta.workspace(), meta.hint(), true, meta.snapshot(), meta
            ));
        }
    }

    private String determineCategory(ExtendedReportMeta meta) {
        String key = meta.key().toLowerCase(Locale.ROOT);
        if (key.equals("trialBalance") || key.equals("glVoucherRegister")) return "GST Audit Reports";
        if (key.equals("stockregister") || key.equals("groupwisestockvalue") || key.equals("vendorwisestock")) return "Inventory";
        if (key.equals("customerledger")) return "Sale";
        if (key.equals("vendorledger")) return "Procurement";
        if (key.equals("hregister")) return "Compliance";
        if (key.contains("purchase") || key.contains("vendor") || key.contains("order") || key.contains("freeqty")) return "Procurement";
        if (key.contains("stock") || key.contains("inventory") || key.contains("expiry")) return "Inventory";
        if (key.contains("tax") || key.contains("gst")) return "GST Audit Reports";
        if (key.contains("register") || key.contains("hregister")) return "Compliance";
        return "Sale";
    }

    private List<ExtendedReportMeta> getExtendedReportCatalog() {
        String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
        String lowerTerm = term.toLowerCase();
        return List.of(
            new ExtendedReportMeta("salesSummary", "Sales Summary", "Day-wise sales rollup for revenue review, cashier reconciliation, and management reporting.", "Review daily topline before drilling into invoice-level sales.", "Operations workspace", "Business analytics", "Aggregated from posted sales invoices excluding cancelled bills.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 0.096, ColumnType.DATE), new ReportColumn("Invoices", "invoice_count", 0.078, ColumnType.INTEGER), new ReportColumn("Gross", "gross_amount", 0.104, ColumnType.AMOUNT), new ReportColumn("Discount", "discount_amount", 0.096, ColumnType.AMOUNT), new ReportColumn("Taxable", "total_taxable", 0.096, ColumnType.AMOUNT), new ReportColumn("Tax", "total_tax", 0.087, ColumnType.AMOUNT), new ReportColumn("Net Sales", "total_net", 0.104, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("purchaseSummary", "Purchase Summary", "Detailed inward supply register showing vendor references, tax breakdown, and total values.", "Use this for vendor reconciliation and auditing inward supplies.", "Operations workspace", "Procurement control", "Detailed list from posted purchase invoices.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 0.087, ColumnType.DATE), new ReportColumn("Vendor", "vendor_name", 0.157, ColumnType.TEXT), new ReportColumn("Vendor Inv", "vendor_invoice_no", 0.104, ColumnType.TEXT), new ReportColumn("Sys No", "invoice_no", 0.087, ColumnType.TEXT), new ReportColumn("Gross", "gross_amount", 0.087, ColumnType.AMOUNT), new ReportColumn("Discount", "discount_amount", 0.078, ColumnType.AMOUNT), new ReportColumn("Taxable", "total_taxable", 0.087, ColumnType.AMOUNT), new ReportColumn("Tax", "total_tax", 0.078, ColumnType.AMOUNT), new ReportColumn("Net Amt", "total_net", 0.096, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("stockRegister", "Stock Register", "Inventory movement ledger with inward, outward, and running balance by batch.", "Use during stock disputes, verification, and audit back-tracing.", "Operations workspace", "Inventory control", "Built from the inventory ledger for traceable movement reporting.", false, new ReportColumn[]{
                new ReportColumn("Date/Time", "txn_date", 0.13, ColumnType.DATETIME), 
                new ReportColumn("Item", "item_name", 0.191, ColumnType.TEXT), 
                new ReportColumn("Net Content", "net_content", 0.087, ColumnType.TEXT), 
                new ReportColumn("Batch", "batch_no", 0.104, ColumnType.TEXT), 
                new ReportColumn("Entry Type", "entry_type", 0.122, ColumnType.TEXT), 
                new ReportColumn("Reference", "reference_no", 0.113, ColumnType.TEXT), 
                new ReportColumn("In Qty", "in_qty", 0.078, ColumnType.QTY), 
                new ReportColumn("Out Qty", "out_qty", 0.078, ColumnType.QTY), 
                new ReportColumn("Balance Qty", "balance_qty", 0.087, ColumnType.QTY)
            }),
            new ExtendedReportMeta("customerLedger", "Customer Ledger", "Receivable ledger showing billed value, receipts, return credits, and running balance by customer.", "Use this for credit follow-up and customer statement printing.", "Operations workspace", "Receivables control", "Combines invoices, customer receipts, and sales-return credits into a running balance view.", false, new ReportColumn[]{
                new ReportColumn("Date/Time", "txn_date", 0.13, ColumnType.DATETIME), new ReportColumn("Customer", "customer_name", 0.174, ColumnType.TEXT), new ReportColumn("Entry Type", "entry_type", 0.122, ColumnType.TEXT), new ReportColumn("Reference", "reference_no", 0.113, ColumnType.TEXT), new ReportColumn("Debit", "debit", 0.087, ColumnType.AMOUNT), new ReportColumn("Credit", "credit", 0.087, ColumnType.AMOUNT), new ReportColumn("Balance", "running_balance", 0.096, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("vendorLedger", "Vendor Ledger", "Payables ledger showing purchase invoices, vendor payments, return credits, and running balance by vendor.", "Use this before settlement cycles and vendor statement review.", "Operations workspace", "Payables control", "Combines purchase invoices, vendor payments, and purchase-return credits into a running balance view.", false, new ReportColumn[]{
                new ReportColumn("Date/Time", "txn_date", 0.13, ColumnType.DATETIME), new ReportColumn("Vendor", "vendor_name", 0.174, ColumnType.TEXT), new ReportColumn("Entry Type", "entry_type", 0.13, ColumnType.TEXT), new ReportColumn("Vendor Inv", "reference_no", 0.113, ColumnType.TEXT), new ReportColumn("Debit", "debit", 0.087, ColumnType.AMOUNT), new ReportColumn("Credit", "credit", 0.087, ColumnType.AMOUNT), new ReportColumn("Balance", "running_balance", 0.096, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("itemWisePurchase", "Item Wise Purchase", "SKU-level inward purchase summary with quantity, free stock, rate, tax, and net value.", "Use this for buying analysis and vendor negotiation by item.", "Operations workspace", "Procurement analytics", "Built from purchase invoice line items.", false, new ReportColumn[]{
                new ReportColumn("Item", "item_name", 0.157, ColumnType.TEXT), 
                new ReportColumn("Inv", "invoice_count", 0.043, ColumnType.INTEGER), 
                new ReportColumn("Qty", "purchased_qty", 0.07, ColumnType.QTY), 
                new ReportColumn("Rate", "avg_rate", 0.078, ColumnType.AMOUNT), 
                new ReportColumn("Tax (%)", "avg_tax_percent", 0.07, ColumnType.QTY), 
                new ReportColumn("Taxable", "total_taxable", 0.096, ColumnType.AMOUNT), 
                new ReportColumn("Tax", "total_tax", 0.087, ColumnType.AMOUNT), 
                new ReportColumn("Total Value", "total_net", 0.104, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("salesReturnSummary", "Sales Return Summary", "Detailed view of sales returns, tax reversals, and original invoice references.", "Use this for reverse-flow review and customer credit liability tracking.", "Operations workspace", "Returns control", "Derived from posted sales return documents.", false, new ReportColumn[]{
                new ReportColumn("Return No", "return_no", 0.096, ColumnType.TEXT), new ReportColumn("Ref Invoice", "ref_invoice", 0.096, ColumnType.TEXT), new ReportColumn("Date", "report_date", 0.096, ColumnType.DATE), new ReportColumn("Total Amount", "total_amount", 0.104, ColumnType.AMOUNT), new ReportColumn("Taxable", "total_taxable", 0.096, ColumnType.AMOUNT), new ReportColumn("Tax", "total_tax", 0.087, ColumnType.AMOUNT), new ReportColumn("Net Amount", "total_net", 0.096, ColumnType.AMOUNT), new ReportColumn("Credit Available", "redeemable_amount", 0.113, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("purchaseReturnSummary", "Purchase Return Summary", "Detailed view of purchase returns, original invoice references, and debit note value.", "Use this while reconciling vendor claims and inward rejections.", "Operations workspace", "Returns control", "Derived from posted purchase return documents.", false, new ReportColumn[]{
                new ReportColumn("Return No", "return_no", 0.096, ColumnType.TEXT), new ReportColumn("Ref Invoice", "ref_invoice", 0.096, ColumnType.TEXT), new ReportColumn("Date", "report_date", 0.096, ColumnType.DATE), new ReportColumn("Total Amount", "total_amount", 0.104, ColumnType.AMOUNT), new ReportColumn("Taxable", "total_taxable", 0.096, ColumnType.AMOUNT), new ReportColumn("Tax", "total_tax", 0.087, ColumnType.AMOUNT), new ReportColumn("Net Amount", "total_net", 0.096, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("itemWiseSalesReturn", "Item Wise Sales Return", "SKU-level sales return summary for return-prone items and quality complaints.", "Use this to identify repeat return patterns by item.", "Operations workspace", "Returns analytics", "Built from sales return line items.", false, new ReportColumn[]{
                new ReportColumn("Item", "item_name", 0.191, ColumnType.TEXT), new ReportColumn("Returns", "return_count", 0.078, ColumnType.INTEGER), new ReportColumn("Returned Qty", "total_qty", 0.096, ColumnType.QTY), new ReportColumn("Avg Rate", "avg_rate", 0.087, ColumnType.AMOUNT), new ReportColumn("Net Value", "total_net", 0.104, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("itemWisePurchaseReturn", "Item Wise Purchase Return", "SKU-level purchase return summary for damaged, expired, or rejected inward stock.", "Use this with vendor follow-up and debit note analysis.", "Operations workspace", "Returns analytics", "Built from purchase return line items.", false, new ReportColumn[]{
                new ReportColumn("Item", "item_name", 0.191, ColumnType.TEXT), new ReportColumn("Returns", "return_count", 0.078, ColumnType.INTEGER), new ReportColumn("Returned Qty", "total_qty", 0.096, ColumnType.QTY), new ReportColumn("Avg Rate", "avg_rate", 0.087, ColumnType.AMOUNT), new ReportColumn("Net Value", "total_net", 0.104, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("freeQty", "Free Qty", "Invoice-level free quantity report for inward schemes and bonus packs.", "Use this when validating scheme benefits against vendor invoices.", "Operations workspace", "Procurement control", "Derived from purchase line items where free quantity is recorded.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 0.096, ColumnType.DATE), new ReportColumn("Invoice No", "invoice_no", 0.113, ColumnType.TEXT), new ReportColumn("Vendor", "vendor_name", 0.157, ColumnType.TEXT), new ReportColumn("Item", "item_name", 0.191, ColumnType.TEXT), new ReportColumn("Batch", "batch_no", 0.104, ColumnType.TEXT), new ReportColumn("Purchased Qty", "purchased_qty", 0.096, ColumnType.QTY), new ReportColumn("Free Qty", "free_qty", 0.078, ColumnType.QTY)
            }),
            new ExtendedReportMeta("groupwiseStockValue", "Groupwise Stock Value", "Snapshot valuation of current inventory grouped by item group.", "Use this to review locked capital by product group.", "Operations workspace", "Inventory analytics", "Snapshot based on current stock, cost, and MRP.", true, new ReportColumn[]{
                new ReportColumn("Group", "group_name", 0.174, ColumnType.TEXT), new ReportColumn("Items", "item_count", 0.078, ColumnType.INTEGER), new ReportColumn("Stock Qty", "stock_qty", 0.096, ColumnType.QTY), new ReportColumn("Cost Value", "cost_value", 0.104, ColumnType.AMOUNT), new ReportColumn("MRP Value", "mrp_value", 0.104, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("vendorwiseStock", "Vendorwise Stock", "Snapshot of on-hand stock lots with vendor ownership, quantity, and valuation.", "Use this for vendor-wise stock statements and inward dispute resolution.", "Operations workspace", "Inventory compliance", "Vendor attribution is exact for vendor-aware lots; ambiguous legacy stock remains unassigned.", true, new ReportColumn[]{
                new ReportColumn("Vendor", "vendor_name", 0.157, ColumnType.TEXT), 
                new ReportColumn("Item", "item_name", 0.174, ColumnType.TEXT), 
                new ReportColumn("Net Content", "net_content", 0.078, ColumnType.TEXT), 
                new ReportColumn("Batch", "batch_no", 0.087, ColumnType.TEXT), 
                new ReportColumn("Expiry", "expiry_date", 0.078, ColumnType.DATE), 
                new ReportColumn("Stock Qty", "stock_qty", 0.07, ColumnType.QTY), 
                new ReportColumn("Purchase Rate", "purchase_rate", 0.087, ColumnType.AMOUNT), 
                new ReportColumn("MRP", "mrp", 0.078, ColumnType.AMOUNT), 
                new ReportColumn("Cost Value", "cost_value", 0.096, ColumnType.AMOUNT), 
                new ReportColumn("MRP Value", "mrp_value", 0.096, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("vendorWiseExpiryIssue", "Vendor Wise Expiry Issue", "Vendor-linked expiry issue register showing quantities, values, and credit note references.", "Use this while following up expiry claims and vendor credits.", "Operations workspace", "Expiry control", "Derived from recorded expiry return transactions.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 0.096, ColumnType.DATE), new ReportColumn("Vendor", "vendor_name", 0.157, ColumnType.TEXT), new ReportColumn("Item", "item_name", 0.191, ColumnType.TEXT), new ReportColumn("Batch", "batch_no", 0.104, ColumnType.TEXT), new ReportColumn("Qty", "quantity", 0.078, ColumnType.QTY), new ReportColumn("MRP", "mrp", 0.087, ColumnType.AMOUNT), new ReportColumn("Total Value", "total_value", 0.104, ColumnType.AMOUNT), new ReportColumn("Credit Note", "credit_note_no", 0.104, ColumnType.TEXT)
            }),
            new ExtendedReportMeta("purchaseOrderAdjustment", "Purchase Order Adjustment", "Open and fulfilled shortage-driven purchase order adjustments.", "Use this to reconcile ordered shortages against actual inward receipts.", "Operations workspace", "Procurement control", "Built from the shortage and PO fulfillment workflow.", false, new ReportColumn[]{
                new ReportColumn("Order Ref", "order_ref", 0.087, ColumnType.TEXT), 
                new ReportColumn("Date", "report_date", 0.078, ColumnType.DATE), 
                new ReportColumn("Item", "item_name", 0.139, ColumnType.TEXT), 
                new ReportColumn("Vendor", "vendor_name", 0.122, ColumnType.TEXT), 
                new ReportColumn("Requested", "requested_qty", 0.061, ColumnType.QTY), 
                new ReportColumn("Fulfilled", "fulfilled_qty", 0.061, ColumnType.QTY), 
                new ReportColumn("Pending", "pending_qty", 0.061, ColumnType.QTY), 
                new ReportColumn("Status", "status", 0.078, ColumnType.TEXT), 
                new ReportColumn("Purchase Invoice", "purchase_invoice_no", 0.096, ColumnType.TEXT)
            }),
            new ExtendedReportMeta("advanceOrderFulfillment", "Advance Order Fulfillment", "Advance-order procurement and conversion trail including receipt batches, expiry, and sale linkage.", "Use this to audit whether ordered item was procured, reserved, and finally billed against the " + lowerTerm + " order.", "Operations workspace", "Advance-order control", "Built from advance orders, shortage procurement, inward receipts, and final converted sales.", false, new ReportColumn[]{
                new ReportColumn("Order No", "order_no", 0.078, ColumnType.TEXT), 
                new ReportColumn("Date", "report_date", 0.078, ColumnType.DATE), 
                new ReportColumn(term, "customer_name", 0.104, ColumnType.TEXT), 
                new ReportColumn("Item", "item_name", 0.122, ColumnType.TEXT), 
                new ReportColumn("Vendor", "vendor_name", 0.104, ColumnType.TEXT), 
                new ReportColumn("Ordered", "ordered_qty", 0.061, ColumnType.QTY), 
                new ReportColumn("Reserved", "reserved_qty", 0.061, ColumnType.QTY), 
                new ReportColumn("Received", "received_qty", 0.061, ColumnType.QTY), 
                new ReportColumn("Batch", "batch_no", 0.078, ColumnType.TEXT), 
                new ReportColumn("Expiry", "expiry_date", 0.078, ColumnType.DATE), 
                new ReportColumn("Purchase Invoice", "purchase_invoice_no", 0.087, ColumnType.TEXT), 
                new ReportColumn("Sale Invoice", "sale_invoice_no", 0.087, ColumnType.TEXT), 
                new ReportColumn("Item Status", "item_status", 0.078, ColumnType.TEXT), 
                new ReportColumn("Order Status", "order_status", 0.078, ColumnType.TEXT)
            }),
            new ExtendedReportMeta("taxIntegrity", "Tax Integrity", "Self-audit report to find tax drift, invoice mismatch, and missing tax maintenance.", "Run monthly before statutory review and accountant handoff.", "Compliance workspace", "Tax control", "Highlights data integrity issues; not a statutory filing output.", false, new ReportColumn[]{
                new ReportColumn("Issue Type", "issue_type", 0.139, ColumnType.TEXT), new ReportColumn("Reference", "reference_no", 0.113, ColumnType.TEXT), new ReportColumn("Date", "issue_date", 0.096, ColumnType.DATE), new ReportColumn("Detail", "detail", 0.278, ColumnType.TEXT), new ReportColumn("Expected", "expected_value", 0.096, ColumnType.AMOUNT), new ReportColumn("Actual", "actual_value", 0.096, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("trialBalance", "Trial Balance (GL)", "Posted debits and credits by chart account for the selected period (double-entry vouchers).", "Use for month-end GL tie-out with accountant packs.", "Compliance workspace", "GST audit", "Includes only accounts with movement in the date range.", false, new ReportColumn[]{
                new ReportColumn("Code", "code", 0.087, ColumnType.TEXT),
                new ReportColumn("Account", "name", 0.191, ColumnType.TEXT),
                new ReportColumn("Type", "account_type", 0.096, ColumnType.TEXT),
                new ReportColumn("Debit", "total_debit", 0.113, ColumnType.AMOUNT),
                new ReportColumn("Credit", "total_credit", 0.113, ColumnType.AMOUNT),
                new ReportColumn("Net (Dr−Cr)", "net_balance", 0.113, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("glVoucherRegister", "GL Voucher Register", "Posted GL vouchers with line-level debits and credits for audit trail.", "Drill into source documents using source_module and source_id.", "Compliance workspace", "GST audit", "Ordered by voucher date and line number.", false, new ReportColumn[]{
                new ReportColumn("Date", "voucher_date", 0.087, ColumnType.DATE),
                new ReportColumn("Type", "voucher_type", 0.078, ColumnType.TEXT),
                new ReportColumn("Ref", "reference_no", 0.096, ColumnType.TEXT),
                new ReportColumn("Account", "account_code", 0.087, ColumnType.TEXT),
                new ReportColumn("Name", "account_name", 0.157, ColumnType.TEXT),
                new ReportColumn("Debit", "debit", 0.096, ColumnType.AMOUNT),
                new ReportColumn("Credit", "credit", 0.096, ColumnType.AMOUNT),
                new ReportColumn("Source", "source_module", 0.096, ColumnType.TEXT),
                new ReportColumn("Narration", "narration", 0.174, ColumnType.TEXT)
            }),
            new ExtendedReportMeta("hRegister", "H Register", "Schedule H sales register for prescription drugs derived from schedule-tagged item sales.", "Use this where clients require an H register in addition to H1.", "Compliance workspace", "Prescription audit", "Operational Schedule H visibility built from tagged item sales.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 0.096, ColumnType.DATE), new ReportColumn("Invoice No", "invoice_no", 0.113, ColumnType.TEXT), new ReportColumn("Item", "item_name", 0.191, ColumnType.TEXT), new ReportColumn("Batch", "batch_no", 0.104, ColumnType.TEXT), new ReportColumn(term, "customer_name", 0.157, ColumnType.TEXT), new ReportColumn("Doctor", "doctor_name", 0.157, ColumnType.TEXT), new ReportColumn("Qty", "quantity", 0.078, ColumnType.QTY)
            }),
            new ExtendedReportMeta("inventoryAging", "Inventory Aging Analysis", "Snapshot of held inventory bucketed by duration since intake.", "Identify slow-moving stock lots to improve cash flow and reduce wastage.", "Operations workspace", "Inventory control", "Buckets based on item lot creation (intake) date.", true, new ReportColumn[]{
                new ReportColumn("Item", "item_name", 0.191, ColumnType.TEXT), 
                new ReportColumn("Net Content", "net_content", 0.087, ColumnType.TEXT), 
                new ReportColumn("Batch", "batch_no", 0.104, ColumnType.TEXT), 
                new ReportColumn("Expiry", "expiry_date", 0.096, ColumnType.DATE),
                new ReportColumn("Qty", "quantity", 0.078, ColumnType.QTY),
                new ReportColumn("Cost Value", "stock_value", 0.104, ColumnType.AMOUNT),
                new ReportColumn("Age (Days)", "age_in_days", 0.087, ColumnType.INTEGER),
                new ReportColumn("Bucket", "bucket", 0.113, ColumnType.TEXT),
                new ReportColumn("Vendor", "vendor_name", 0.157, ColumnType.TEXT)
            }),
            new ExtendedReportMeta("movementAnalysisExtended", "Fast/Slow/Non-Moving Analysis", "Strategic inventory analysis comparing sales velocity against stock value to highlight cash-drain areas.", "Run this to identify dead stock and overstocked items draining capital.", "Operations workspace", "Inventory optimization", "Calculates 90-day sales velocity vs current stock lots.", true, new ReportColumn[]{
                new ReportColumn("Item Name", "Item Name", 0.191, ColumnType.TEXT),
                new ReportColumn("Net Content", "Net Content", 0.087, ColumnType.TEXT),
                new ReportColumn("Category", "Category", 0.104, ColumnType.TEXT),
                new ReportColumn("Stock Packs", "Stock Packs", 0.078, ColumnType.QTY),
                new ReportColumn("Stock Value", "Stock Value", 0.096, ColumnType.AMOUNT),
                new ReportColumn("Sold (90d)", "Sold (90d)", 0.078, ColumnType.QTY),
                new ReportColumn("Selling Days", "Selling Days", 0.078, ColumnType.INTEGER),
                new ReportColumn("Velocity", "Velocity", 0.07, ColumnType.QTY),
                new ReportColumn("Suggested Reorder", "Suggested Reorder", 0.104, ColumnType.QTY),
                new ReportColumn("Movement", "Movement", 0.096, ColumnType.TEXT),
                new ReportColumn("Health Status", "Health Status", 0.096, ColumnType.TEXT)
            }),
            new ExtendedReportMeta("variantStockReport", "Variant Stock Report", "Snapshot of on-hand inventory grouped by variant attributes (size, color).", "Use this to track apparel stock and prevent size stockouts.", "Operations workspace", "Inventory control", "Built from variant ledger.", true, new ReportColumn[]{
                new ReportColumn("Item", "item_name", 0.25, ColumnType.TEXT),
                new ReportColumn("Size", "size", 0.15, ColumnType.TEXT),
                new ReportColumn("Color", "color", 0.15, ColumnType.TEXT),
                new ReportColumn("SKU", "sku", 0.20, ColumnType.TEXT),
                new ReportColumn("Stock Qty", "stock_qty", 0.15, ColumnType.QTY)
            }),
            new ExtendedReportMeta("brandSales", "Brand Wise Sales", "Sales performance rollup by item brand.", "Review brand contribution and performance trends.", "Operations workspace", "Business analytics", "Aggregated from posted sales invoices.", false, new ReportColumn[]{
                new ReportColumn("Brand", "brand_name", 0.20, ColumnType.TEXT),
                new ReportColumn("Bills", "total_bills", 0.10, ColumnType.INTEGER),
                new ReportColumn("Qty Sold", "total_qty", 0.10, ColumnType.QTY),
                new ReportColumn("Gross", "gross_amount", 0.12, ColumnType.AMOUNT),
                new ReportColumn("Discount", "discount_amount", 0.12, ColumnType.AMOUNT),
                new ReportColumn("Taxable", "total_taxable", 0.12, ColumnType.AMOUNT),
                new ReportColumn("Tax", "total_tax", 0.12, ColumnType.AMOUNT),
                new ReportColumn("Net Sales", "total_net", 0.12, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("categorySales", "Category Wise Sales", "Sales performance rollup by item category.", "Review category-level sales contribution.", "Operations workspace", "Business analytics", "Aggregated from posted sales invoices.", false, new ReportColumn[]{
                new ReportColumn("Category", "category_name", 0.20, ColumnType.TEXT),
                new ReportColumn("Bills", "total_bills", 0.10, ColumnType.INTEGER),
                new ReportColumn("Qty Sold", "total_qty", 0.10, ColumnType.QTY),
                new ReportColumn("Gross", "gross_amount", 0.12, ColumnType.AMOUNT),
                new ReportColumn("Discount", "discount_amount", 0.12, ColumnType.AMOUNT),
                new ReportColumn("Taxable", "total_taxable", 0.12, ColumnType.AMOUNT),
                new ReportColumn("Tax", "total_tax", 0.12, ColumnType.AMOUNT),
                new ReportColumn("Net Sales", "total_net", 0.12, ColumnType.AMOUNT)
            })
        );
    }

    // --- Core Logic ---

    @FXML
    void switchReportView() {
        if (activeReport == null) return;

        serverPageRequestVersion.incrementAndGet();
        resetTableState(); // Atomically clears columns, items, type maps, and data lists

        updateReportWorkspace(activeReport);

        boolean snapshot = activeReport.snapshot();
        setDatePickersEnabled(!snapshot);
        setReportSummaryText(snapshot ? "Snapshot report - click Generate to refresh." : "Ready to generate report");

        if (activeReport.isExtended()) {
            setupExtendedReportColumns(activeReport.extendedMeta());
        } else {
            setupStandardReportColumns(activeReport.id());
        }

        // Policy is now managed by TableFormatUtil to ensure consistency
    }

    /**
     * Atomically resets all table state before a new report is configured.
     *
     * CRITICAL: columnTypeMap MUST be cleared here. Without this, stale entries from
     * the previous report corrupt column type formatting (amounts render as text) and
     * cause updateFloatingTotals() to aggregate wrong column indices.
     * reportRowMeta must also be cleared to prevent stale drill-down metadata binding
     * to new rows that happen to share the same ObservableList identity.
     */
    private void resetTableState() {
        reportsTable.getColumns().clear();
        reportsTable.getItems().clear();
        columnTypeMap.clear();      // CRITICAL — prevents type corruption on report switch
        columnTitleMap.clear();     // CRITICAL — prevents stale floating total calculation
        reportRowMeta.clear();      // CRITICAL — prevents stale drill-down metadata
        masterData.clear();
        filteredData.clear();
        currentData.clear();
        currentPage = 0;
        reportGenerated = false;
    }

    private void updateReportWorkspace(ReportDefinition report) {
        if (activeReportValueLabel != null) activeReportValueLabel.setText(report.title());
        if (reportDescriptionLabel != null) reportDescriptionLabel.setText(report.description());
        if (reportContextLabel != null) reportContextLabel.setText(report.workspace());
        if (reportHintLabel != null) {
            if ("GST Audit Reports".equals(report.category())) {
                reportHintLabel.setText("⚠️ This is an Audit View. Not for GST Portal Upload. Use GST Filing module for official returns.");
                reportHintLabel.setStyle("-fx-text-fill: #dc3545; -fx-font-weight: bold;"); 
            } else {
                reportHintLabel.setText(report.hint());
                reportHintLabel.setStyle(""); 
            }
        }
        updateGstWorkspace(report);

        boolean isExtended = report.isExtended();
        if (workspaceBadgeLabel != null) {
            workspaceBadgeLabel.setText(isExtended ? "Extended" : "Standard");
            workspaceBadgeLabel.setStyle(isExtended ? "-fx-background-color: #f3e8ff; -fx-text-fill: #9333ea;" : "-fx-background-color: #dcfce7; -fx-text-fill: #16a34a;");
        }

        if (heroWorkspaceBadgeLabel != null) heroWorkspaceBadgeLabel.setText(report.category().toUpperCase());
        if (detailReportTitleLabel != null) detailReportTitleLabel.setText(report.title());
        if (detailReportDescriptionLabel != null) detailReportDescriptionLabel.setText(report.description());
        if (activeReportContextLabel != null) activeReportContextLabel.setText(report.workspace());

        if (isExtended && report.extendedMeta() != null) {
            if (complianceValueLabel != null) complianceValueLabel.setText(report.extendedMeta().complianceMode());
            if (complianceNoteLabel != null) complianceNoteLabel.setText(report.extendedMeta().complianceNote());
        } else {
            if (complianceValueLabel != null) complianceValueLabel.setText("System Standard");
            if (complianceNoteLabel != null) complianceNoteLabel.setText("Verified against core POS accounting rules.");
        }

        if (searchField != null) {
            String prompt = isPaginatedReport(report)
                    ? "Filter current page of " + report.title().toLowerCase(Locale.ROOT)
                    : "Search within " + report.title().toLowerCase(Locale.ROOT);
            searchField.setPromptText(prompt);
        }

        updateSelectedPeriodLabel();
        updateRecordMetrics(0);

        if (reportsTable != null) reportsTable.setVisible(false);
        if (pagination != null) pagination.setVisible(false);
    }

    private void updateGstWorkspace(ReportDefinition report) {
        boolean visible = isTaxWorkspaceReport(report);
        if (gstWorkspaceCard != null) {
            gstWorkspaceCard.setVisible(visible);
            gstWorkspaceCard.setManaged(visible);
        }
        if (!visible) {
            return;
        }
        if (gstWorkspaceHintLabel != null) {
            gstWorkspaceHintLabel.setText("Use this workspace to review outward, inward, HSN, and tax integrity before accountant handoff.");
        }
        refreshGstWorkspaceSummary();
    }

    private boolean isTaxWorkspaceReport(ReportDefinition report) {
        return report != null && report.category() != null && report.category().contains("GST Compliance");
    }

    private void refreshGstWorkspaceSummary() {
        if (gstWorkspaceCard == null || !gstWorkspaceCard.isVisible()) {
            return;
        }

        ReportRange selectedRange = captureSelectedRange();
        LocalDate startDate = selectedRange.startDate();
        LocalDate endDate = selectedRange.endDate();

        if (gstWorkspacePeriodLabel != null) {
            if (startDate == null || endDate == null) {
                gstWorkspacePeriodLabel.setText("Select a period");
            } else {
                DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd MMM yyyy");
                gstWorkspacePeriodLabel.setText(startDate.format(fmt) + " - " + endDate.format(fmt));
            }
        }

        if (startDate == null || endDate == null || startDate.isAfter(endDate)) {
            applyGstWorkspaceSnapshot(null, "Select a valid date range to assess filing readiness.");
            return;
        }

        long requestVersion = gstWorkspaceRequestVersion.incrementAndGet();
        LocalDateTime startDT = selectedRange.startDateTime();
        LocalDateTime endDT = selectedRange.endDateTime();

        javafx.concurrent.Task<GstWorkspaceSnapshot> task = new javafx.concurrent.Task<>() {
            @Override
            protected GstWorkspaceSnapshot call() {
                int outwardRows = taxReportDAO.getGSTR1ReportCount(startDate, endDate);
                int inwardInvoices = purchaseDAO.getInvoiceCount("", startDT, endDT);
                int hsnRows = taxReportDAO.getHSNSummaryCount(startDate, endDate);
                int purchaseReconIssues = (int) extendedReportDAO.getPurchaseReconciliationReport(startDate, endDate).stream()
                        .filter(row -> !"READY".equalsIgnoreCase(Objects.toString(row.get("status"), "")))
                        .count();
                int issueRows = purchaseReconIssues + extendedReportDAO.getTaxIntegrityReport(startDate, endDate).size();
                int portal2bDocs = gstPortalImportDAO.countImportedPurchaseDocs(startDate, endDate);
                int imsDocs = gstPortalImportDAO.countImportedImsDocs(startDate, endDate);
                return new GstWorkspaceSnapshot(outwardRows, inwardInvoices, hsnRows, issueRows, portal2bDocs, imsDocs);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != gstWorkspaceRequestVersion.get()) {
                    return;
                }
                GstWorkspaceSnapshot snapshot = getValue();
                String statusText = buildGstWorkspaceStatus(snapshot);
                applyGstWorkspaceSnapshot(snapshot, statusText);
            }

            @Override
            protected void failed() {
                if (requestVersion != gstWorkspaceRequestVersion.get()) {
                    return;
                }
                logger.error("Failed to refresh GST workspace summary", getException());
                applyGstWorkspaceSnapshot(null, "GST workspace summary could not be refreshed.");
            }
        };
        AppExecutor.runTask(task);
    }

    private void applyGstWorkspaceSnapshot(GstWorkspaceSnapshot snapshot, String statusText) {
        int outwardRows = snapshot != null ? snapshot.outwardRows() : 0;
        int inwardInvoices = snapshot != null ? snapshot.inwardInvoices() : 0;
        int hsnRows = snapshot != null ? snapshot.hsnRows() : 0;
        int issueRows = snapshot != null ? snapshot.issueRows() : 0;

        if (gstOutwardCountLabel != null) gstOutwardCountLabel.setText(String.valueOf(outwardRows));
        if (gstInwardCountLabel != null) gstInwardCountLabel.setText(String.valueOf(inwardInvoices));
        if (gstHsnCountLabel != null) gstHsnCountLabel.setText(String.valueOf(hsnRows));
        if (gstIssueCountLabel != null) gstIssueCountLabel.setText(String.valueOf(issueRows));
        if (gstWorkspaceStatusLabel != null) gstWorkspaceStatusLabel.setText(statusText);
    }

    private String buildGstWorkspaceStatus(GstWorkspaceSnapshot snapshot) {
        if (snapshot == null) {
            return "Awaiting GST summary";
        }
        if (snapshot.outwardRows() == 0 && snapshot.inwardInvoices() == 0) {
            return "No GST activity found for the selected period.";
        }
        if (snapshot.portal2bDocs() <= 0 && snapshot.inwardInvoices() > 0) {
            return "Books-side review is ready. Import GSTR-2B JSON to compare inward invoices with the portal.";
        }
        if (snapshot.issueRows() > 0) {
            return "Portal 2B loaded: " + snapshot.portal2bDocs() + " docs | IMS: " + snapshot.imsDocs() + ". Review required for " + snapshot.issueRows() + " inward reconciliation or tax issues.";
        }
        if (snapshot.hsnRows() == 0 && snapshot.outwardRows() > 0) {
            return "HSN review needed before accountant export.";
        }
        return snapshot.portal2bDocs() > 0
                ? "Portal 2B loaded: " + snapshot.portal2bDocs() + " docs | IMS: " + snapshot.imsDocs() + ". Accountant-ready pack can be exported for this period."
                : "Accountant-ready pack can be exported for this period.";
    }

    private void setupStandardReportColumns(String id) {
        switch (id) {
            case "DAY_BOOK" -> setupDayBookColumns();
            case "GSTR1" -> setupGstr1Columns();
            case "GSTR1_FILED_VS_BOOKS" -> setupGstr1FiledVsBooksColumns();
            case "SALES_REGISTER" -> setupSalesColumns();
            case "SALES_REGISTER_SLAB" -> setupSlabSalesColumns();
            case "EXPIRY_MONITORING" -> setupInventoryColumns();
            case "HSN_SUMMARY" -> setupHsnColumns();
            case "HSN_INWARD" -> setupHsnInwardColumns();
            case "PURCHASE_REGISTER" -> setupPurchaseColumns();
            case "PROFIT_LOSS" -> setupProfitLossColumns();
            case "MOVEMENT_ANALYSIS" -> setupMovementColumns();
            case "DOCTOR_INSIGHTS" -> setupDoctorColumns();
            case "SCHEDULE_H1" -> setupH1Columns();
            case "NARCOTICS_REGISTER" -> setupNarcoticsColumns();
            case "ITEM_PERFORMANCE" -> setupItemWiseColumns();
            case "STOCK_VALUATION" -> setupStockValueColumns();
            case "GSTR2" -> setupGstr2Columns();
            case "GSTR2_SUMMARY" -> setupGstr2SummaryColumns();
            case "GSTR2_SUPPLIER_SUMMARY" -> setupGstr2SupplierSummaryColumns();
            case "IMS_REVIEW" -> setupImsReviewColumns();
            case "GSTR3B" -> setupGstr3bTieOutColumns();
            case "GSTR3B_DRAFT" -> setupGstr3bDraftColumns();
            case "GSTR3B_FILED_VS_BOOKS" -> setupGstr3bFiledVsBooksColumns();
            case "GST_PERIOD_OVERVIEW" -> setupGstPeriodOverviewColumns();
            case "GST_READINESS" -> setupGstReadinessColumns();
            case "GST_IMPORT_HISTORY" -> setupGstImportHistoryColumns();
            case "GST_SNAPSHOTS" -> setupGstSnapshotsColumns();
            case "TAX_SUMMARY" -> setupTaxSummaryColumns();
            case "RETURNS_REGISTER" -> setupReturnColumns();
            case "CREDIT_NOTES" -> setupCreditNoteColumns();
            case "REORDER_ALERTS" -> setupReorderColumns();
        }
    }

    @FXML
    void generateReport() {
        if (activeReport == null) return;

        LocalDate startDate = startDatePicker.getValue();
        LocalDate endDate = endDatePicker.getValue();

        if (!activeReport.snapshot()) {
            if (startDate == null || endDate == null) {
                showAlert("Date Range Required", "Please select both start and end dates before generating the report.");
                return;
            }
            if (startDate.isAfter(endDate)) {
                showAlert("Invalid Date Range", "The start date cannot be later than the end date.");
                return;
            }
        }

        final LocalDateTime startDT = startDate != null ? startDate.atStartOfDay() : null;
        final LocalDateTime endDT = endDate != null ? endDate.atTime(23, 59, 59) : null;

        pinActiveReportFilters(startDate, endDate);
        reportGenerated = true;
        setUIBusy(true);
        setReportSummaryText("Generating report, please wait...");

        javafx.concurrent.Task<Void> reportTask = new javafx.concurrent.Task<>() {
            @Override
            protected Void call() throws Exception {
                currentPage = 0;
                if (activeReport.isExtended()) {
                    generateExtendedReport(activeReport.extendedMeta(), startDate, endDate, startDT, endDT);
                } else if (isPaginatedReport(activeReport)) {
                    initializePaginatedReport(activeReport, startDate, endDate, startDT, endDT);
                } else {
                    generateStandardReport(activeReport.id(), startDate, endDate, startDT, endDT);
                }
                return null;
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                // CRITICAL: Use Platform.runLater to defer renderCurrentPage() so that any
                // data-setting Platform.runLater() calls queued from inside the background thread
                // (e.g., filteredData.setAll()) are guaranteed to execute first.
                // Without this deferral, renderCurrentPage() → updatePaginationUI() sees
                // filteredData.size() == 0 (race condition) and shows "Showing 0-0 of 0 items".
                Platform.runLater(() -> {
                    renderCurrentPage();
                    reportsTable.setVisible(true);
                });
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Report generation failed", getException());
                showAlert("Error", "Failed to generate report: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(reportTask);
    }

    private void generateStandardReport(String id, LocalDate startDate, LocalDate endDate, LocalDateTime startDT, LocalDateTime endDT) {
        switch (id) {
            case "EXPIRY_MONITORING" -> generateExpiryReport();
            case "DOCTOR_INSIGHTS" -> generateDoctorReport(startDate, endDate);
            case "ITEM_PERFORMANCE" -> generateItemWiseReport(startDT, endDT);
            case "STOCK_VALUATION" -> generateStockValueReport();
            case "GSTR2" -> generateGstr2Report(startDT, endDT);
            case "GSTR2_SUMMARY" -> generateGstr2SummaryReport(startDate, endDate);
            case "GSTR2_SUPPLIER_SUMMARY" -> generateGstr2SupplierSummaryReport(startDate, endDate);
            case "IMS_REVIEW" -> generateImsReviewReport(startDate, endDate);
            case "GSTR3B" -> generateGstr3bTieOutReport(startDate, endDate);
            case "GSTR3B_DRAFT" -> generateGstr3bDraftReport(startDate, endDate);
            case "GSTR3B_FILED_VS_BOOKS" -> generateGstr3bFiledVsBooksReport(startDate, endDate);
            case "GSTR1_FILED_VS_BOOKS" -> generateGstr1FiledVsBooksReport(startDate, endDate);
            case "GST_PERIOD_OVERVIEW" -> generateGstPeriodOverviewReport(startDate, endDate);
            case "GST_READINESS" -> generateGstReadinessReport(startDate, endDate);
            case "GST_IMPORT_HISTORY" -> generateGstImportHistoryReport(startDate, endDate);
            case "GST_SNAPSHOTS" -> generateGstSnapshotsReport(startDate, endDate);
            case "TAX_SUMMARY" -> generateTaxSummaryReport(startDate, endDate);
            case "CREDIT_NOTES" -> generateCreditNoteReport();
            case "REORDER_ALERTS" -> generateReorderReport();
        }
    }

    private void generateExtendedReport(ExtendedReportMeta meta, LocalDate sDate, LocalDate eDate, LocalDateTime sDT, LocalDateTime eDT) {
        String cacheKey = "extended_report_" + meta.key() + "_" + TenantContext.getCurrentTenantId() + "_" + sDate + "_" + eDate;

        // 1. Stale-While-Revalidate: Show cached data immediately if available
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cachedRecords = com.saitech.pos.util.CacheManager.get(cacheKey);
        if (cachedRecords != null) {
            ObservableList<ObservableList<String>> cachedData = mapExtendedRecordsToData(cachedRecords, meta.columns());
            Platform.runLater(() -> {
                masterData.setAll(cachedData);
                filteredData.setAll(cachedData);
                updateFloatingTotals();
                reportsTable.setVisible(true);
                setUIBusy(false);
                setReportSummaryText(String.format("%s | Records: %d (Cached)", meta.title(), cachedData.size()));
            });
        }

        // 2. Fetch fresh data in the background thread (since this is called from within the Task)
        List<Map<String, Object>> records = switch (meta.key()) {
            case "salesSummary" -> extendedReportDAO.getSalesSummary(sDate, eDate);
            case "purchaseSummary" -> extendedReportDAO.getPurchaseSummary(sDate, eDate);
            case "itemWisePurchase" -> extendedReportDAO.getItemWisePurchaseSummary(sDate, eDate);
            case "salesReturnSummary" -> extendedReportDAO.getSalesReturnSummary(sDate, eDate);
            case "purchaseReturnSummary" -> extendedReportDAO.getPurchaseReturnSummary(sDate, eDate);
            case "itemWiseSalesReturn" -> extendedReportDAO.getItemWiseSalesReturn(sDate, eDate);
            case "itemWisePurchaseReturn" -> extendedReportDAO.getItemWisePurchaseReturn(sDate, eDate);
            case "freeQty" -> extendedReportDAO.getFreeQuantitySummary(sDate, eDate);
            case "groupwiseStockValue" -> extendedReportDAO.getGroupwiseStockValue();
            case "vendorwiseStock" -> extendedReportDAO.getVendorwiseStock();
            case "variantStockReport" -> extendedReportDAO.getVariantStockReport();
            case "vendorWiseExpiryIssue" -> extendedReportDAO.getVendorWiseExpiryIssue(sDate, eDate);
            case "purchaseOrderAdjustment" -> extendedReportDAO.getPurchaseOrderAdjustments(sDate, eDate);
            case "advanceOrderFulfillment" -> extendedReportDAO.getAdvanceOrderFulfillmentReport(sDate, eDate);
            case "stockRegister" -> extendedReportDAO.getStockRegister(sDate, eDate);
            case "customerLedger" -> extendedReportDAO.getCustomerLedger(sDate, eDate);
            case "vendorLedger" -> extendedReportDAO.getVendorLedger(sDate, eDate);
            case "taxIntegrity" -> extendedReportDAO.getTaxIntegrityReport(sDate, eDate);
            case "trialBalance" -> extendedReportDAO.getTrialBalanceReport(sDate, eDate);
            case "glVoucherRegister" -> extendedReportDAO.getGlVoucherRegisterReport(sDate, eDate);
            case "hRegister" -> extendedReportDAO.getScheduleHRegister(sDate, eDate);
            case "inventoryAging" -> extendedReportDAO.getInventoryAgingReport();
            case "movementAnalysisExtended" -> extendedReportDAO.getInventoryMovementAnalysis();
            case "brandSales" -> extendedReportDAO.getBrandWiseSales(sDate, eDate);
            case "categorySales" -> extendedReportDAO.getCategoryWiseSales(sDate, eDate);
            default -> Collections.emptyList();
        };

        com.saitech.pos.util.CacheManager.put(cacheKey, records, 300000); // 5 mins TTL

        ObservableList<ObservableList<String>> data = mapExtendedRecordsToData(records, meta.columns());
        Platform.runLater(() -> {
            masterData.setAll(data);
            filteredData.setAll(data);
            // Manually trigger summary update to ensure it uses the fresh data and titles
            updateFloatingTotals();
            setUIBusy(false);
            setReportSummaryText(String.format("%s | Records: %d", meta.title(), data.size()));
        });
    }

    private void initializePaginatedReport(ReportDefinition report, LocalDate sDate, LocalDate eDate, LocalDateTime sDT, LocalDateTime eDT) {
        String id = report.id();
        if (id.equals("DAY_BOOK") || id.equals("SALES_REGISTER")) {
            totalRecordsCount = saleDAO.getInvoiceCount("", sDT, eDT);
            reportTotals = saleDAO.getInvoiceTotals("", sDT, eDT);
            // Capture into effectively-final local so the lambda can close over it
            final int count = totalRecordsCount;
            Platform.runLater(() -> setReportSummaryText(String.format(
                    "%s | Invoices: %d",
                    report.title(), count)));
        } else if (id.equals("PURCHASE_REGISTER")) {
            totalRecordsCount = purchaseDAO.getInvoiceCount("", sDT, eDT);
            reportTotals = purchaseDAO.getPurchaseInvoiceTotals("", sDT, eDT);
            final int count = totalRecordsCount;
            Platform.runLater(() -> setReportSummaryText(String.format(
                    "%s | Invoices: %d",
                    report.title(), count)));
        } else if (id.equals("MOVEMENT_ANALYSIS")) {
            totalRecordsCount = analyticsDAO.getMovementAnalysisCount();
        } else if (id.equals("SCHEDULE_H1")) {
            totalRecordsCount = h1RegisterDAO.getH1RecordsCount(sDT, eDT);
        } else if (id.equals("NARCOTICS_REGISTER")) {
            totalRecordsCount = h1RegisterDAO.getNarcoticsRecordsCount(sDT, eDT);
        } else if (id.equals("RETURNS_REGISTER")) {
            totalRecordsCount = analyticsDAO.getReturnsRegisterCount(sDate, eDate);
        } else if (id.equals("GSTR1")) {
            totalRecordsCount = taxReportDAO.getGSTR1ReportCount(sDate, eDate);
        } else if (id.equals("HSN_SUMMARY")) {
            totalRecordsCount = taxReportDAO.getHSNSummaryCount(sDate, eDate);
        } else if (id.equals("HSN_INWARD")) {
            totalRecordsCount = taxReportDAO.getHsnInwardSummaryCount(sDate, eDate);
        } else if (id.equals("PROFIT_LOSS")) {
            totalRecordsCount = analyticsDAO.getProfitLossCount(sDT, eDT);
        }
    }

    private boolean isPaginatedReport(ReportDefinition report) {
        if (report == null) return false;
        String id = report.id();
        return id.equals("DAY_BOOK") || id.equals("SALES_REGISTER") || id.equals("PURCHASE_REGISTER") || 
               id.equals("MOVEMENT_ANALYSIS") || id.equals("SCHEDULE_H1") || id.equals("NARCOTICS_REGISTER") || 
               id.equals("RETURNS_REGISTER") || id.equals("GSTR1") || id.equals("HSN_SUMMARY") || id.equals("HSN_INWARD") || id.equals("PROFIT_LOSS");
    }

    // --- Column Helpers ---

    private void addColumn(String title, int index, double ratio) {
        addColumn(title, index, ratio, ColumnType.TEXT);
    }

    private void addColumn(String title, int index, double ratio, ColumnType type) {
        // Using the new hybrid configurator to handle fixed (Date/Amount) vs flexible (Text) sizing
        reportsTable.getColumns().add(ReportTableConfigurator.buildListColumn(title, index, ratio, type, reportsTable));
        columnTypeMap.put(index, type);
        columnTitleMap.put(index, title.toUpperCase());
    }


    // --- Standard Column Setups ---

    private void setupDayBookColumns() {
        addColumn("Invoice No", 0, 0.104); addColumn("Date/Time", 1, 0.122, ColumnType.DATETIME); addColumn("Customer", 2, 0.13); addColumn("PayMode", 3, 0.087); addColumn("Tax", 4, 0.078, ColumnType.AMOUNT); addColumn("Total", 5, 0.104, ColumnType.AMOUNT);
    }
    private void setupGstr1Columns() {
        addColumn("Table", 0, 0.06);
        addColumn("Ref / Invoice", 1, 0.09);
        addColumn("Date", 2, 0.07, ColumnType.DATE);
        addColumn("GSTIN / POS", 3, 0.09);
        addColumn("Recipient", 4, 0.15);
        addColumn("POS / Nature", 5, 0.09);
        addColumn("Taxable", 6, 0.07, ColumnType.AMOUNT);
        addColumn("Rate%", 7, 0.04, ColumnType.INTEGER);
        addColumn("CGST", 8, 0.07, ColumnType.AMOUNT);
        addColumn("SGST", 9, 0.07, ColumnType.AMOUNT);
        addColumn("IGST", 10, 0.07, ColumnType.AMOUNT);
        addColumn("Tax", 11, 0.07, ColumnType.AMOUNT);
        addColumn("Inv Value", 12, 0.07, ColumnType.AMOUNT);
        addColumn("RCM", 13, 0.03);
    }
    private void setupGstr1FiledVsBooksColumns() {
        addColumn("Section", 0, 0.096);
        addColumn("Books Docs", 1, 0.078, ColumnType.INTEGER);
        addColumn("Books Taxable", 2, 0.122, ColumnType.AMOUNT);
        addColumn("Books Tax", 3, 0.113, ColumnType.AMOUNT);
        addColumn("Filed Docs", 4, 0.078, ColumnType.INTEGER);
        addColumn("Filed Taxable", 5, 0.122, ColumnType.AMOUNT);
        addColumn("Filed Tax", 6, 0.113, ColumnType.AMOUNT);
        addColumn("Delta Taxable", 7, 0.122, ColumnType.AMOUNT);
        addColumn("Delta Tax", 8, 0.113, ColumnType.AMOUNT);
        addColumn("Note", 9, 0.365);
    }
    private void setupSalesColumns() {
        addColumn("Inv No", 0, 0.096); addColumn("Date", 1, 0.078, ColumnType.DATE); addColumn("Customer", 2, 0.113); addColumn("Phone", 3, 0.087); addColumn("Doctor", 4, 0.096); addColumn("Gross", 5, 0.078, ColumnType.AMOUNT); addColumn("Disc", 6, 0.07, ColumnType.AMOUNT); addColumn("Net", 7, 0.087, ColumnType.AMOUNT);
    }
    private void setupInventoryColumns() {
        addColumn("Med Name", 0, 0.174); addColumn("Net Content", 1, 0.087); addColumn("Batch", 2, 0.087); addColumn("Qty", 3, 0.052, ColumnType.QTY); addColumn("Expiry", 4, 0.078, ColumnType.DATE); addColumn("Value", 5, 0.087, ColumnType.AMOUNT); addColumn("Status", 6, 0.087);
    }
    private void setupHsnColumns() {
        addColumn("Classification", 0, 0.08);
        addColumn("HSN", 1, 0.07);
        addColumn("Description", 2, 0.15);
        addColumn("Item Name", 3, 0.15);
        addColumn("UQC", 4, 0.05);
        addColumn("Qty", 5, 0.06, ColumnType.QTY);
        addColumn("Net Content", 6, 0.08, ColumnType.QTY);
        addColumn("Taxable", 7, 0.08, ColumnType.AMOUNT);
        addColumn("IGST", 8, 0.07, ColumnType.AMOUNT);
        addColumn("CGST", 9, 0.07, ColumnType.AMOUNT);
        addColumn("SGST", 10, 0.07, ColumnType.AMOUNT);
        addColumn("Tax", 11, 0.07, ColumnType.AMOUNT);
        addColumn("Total", 12, 0.08, ColumnType.AMOUNT);
    }
    private void setupHsnInwardColumns() {
        addColumn("HSN", 0, 0.07);
        addColumn("Description", 1, 0.15);
        addColumn("Item Name", 2, 0.15);
        addColumn("UQC", 3, 0.05);
        addColumn("Qty", 4, 0.06, ColumnType.QTY);
        addColumn("Net Content", 5, 0.08, ColumnType.QTY);
        addColumn("Taxable", 6, 0.08, ColumnType.AMOUNT);
        addColumn("IGST", 7, 0.07, ColumnType.AMOUNT);
        addColumn("CGST", 8, 0.07, ColumnType.AMOUNT);
        addColumn("SGST", 9, 0.07, ColumnType.AMOUNT);
        addColumn("Tax", 10, 0.07, ColumnType.AMOUNT);
        addColumn("Total", 11, 0.08, ColumnType.AMOUNT);
    }
    private void setupPurchaseColumns() {
        addColumn("Inv No", 0, 0.096); addColumn("Vendor", 1, 0.13); addColumn("Date", 2, 0.078, ColumnType.DATE); addColumn("Gross", 3, 0.087, ColumnType.AMOUNT); addColumn("Tax", 4, 0.078, ColumnType.AMOUNT); addColumn("Net", 5, 0.096, ColumnType.AMOUNT);
    }
    private void setupProfitLossColumns() {
        addColumn("Ref", 0, 0.07); addColumn("Type", 1, 0.07); addColumn("Date", 2, 0.122, ColumnType.DATETIME); addColumn("Rev", 3, 0.087, ColumnType.AMOUNT); addColumn("Cost", 4, 0.087, ColumnType.AMOUNT); addColumn("Profit", 5, 0.087, ColumnType.AMOUNT);
    }
    private void setupMovementColumns() {
        addColumn("Med Name", 0, 0.174); addColumn("Stock", 1, 0.07, ColumnType.QTY); addColumn("Sold", 2, 0.07, ColumnType.QTY); addColumn("AvgDaily", 3, 0.078, ColumnType.QTY); addColumn("Status", 4, 0.087);
    }
    private void setupDoctorColumns() {
        addColumn("Doctor", 0, 0.174); addColumn("RxCount", 1, 0.07, ColumnType.INTEGER); addColumn("Revenue", 2, 0.096, ColumnType.AMOUNT); addColumn("AvgRxVal", 3, 0.096, ColumnType.AMOUNT);
    }
    private void setupH1Columns() {
        addColumn("Date", 0, 0.078, ColumnType.DATETIME); addColumn("Med", 1, 0.139); addColumn("Batch", 2, 0.07); addColumn("Net Content", 3, 0.078); addColumn("Patient", 4, 0.104); addColumn("Doctor", 5, 0.104); addColumn("Qty", 6, 0.043, ColumnType.QTY);
    }
    private void setupNarcoticsColumns() {
        addColumn("Date", 0, 0.078, ColumnType.DATETIME); addColumn("Med", 1, 0.139); addColumn("Net Content", 2, 0.078); addColumn("Qty", 3, 0.043, ColumnType.QTY); addColumn("Patient", 4, 0.104); addColumn("Doctor", 5, 0.104); addColumn("RegNo", 6, 0.078);
    }
    private void setupItemWiseColumns() {
        addColumn("Item Name", 0, 0.191); 
        addColumn("Qty", 1, 0.052, ColumnType.QTY); 
        addColumn("Net Qty", 2, 0.061, ColumnType.QTY);
        addColumn("AvgRate", 3, 0.078, ColumnType.AMOUNT); 
        addColumn("Sales", 4, 0.096, ColumnType.AMOUNT); 
        addColumn("Tax", 5, 0.078, ColumnType.AMOUNT);
    }
    private void setupStockValueColumns() {
        addColumn("Item Name", 0, 0.191); addColumn("Stock", 1, 0.07, ColumnType.QTY); addColumn("Rate", 2, 0.078, ColumnType.AMOUNT); addColumn("Value(Cost)", 3, 0.104, ColumnType.AMOUNT); addColumn("Value(MRP)", 4, 0.104, ColumnType.AMOUNT);
    }
    private void setupGstr2Columns() {
        addColumn("Status", 0, 0.087);
        addColumn("Bucket", 1, 0.174);
        addColumn("Books Ref", 2, 0.122);
        addColumn("Supplier Inv", 3, 0.122);
        addColumn("Date", 4, 0.087, ColumnType.DATE);
        addColumn("Vendor", 5, 0.174);
        addColumn("GSTIN", 6, 0.122);
        addColumn("POS", 7, 0.07);
        addColumn("Taxable", 8, 0.104, ColumnType.AMOUNT);
        addColumn("Tax", 9, 0.096, ColumnType.AMOUNT);
        addColumn("Total", 10, 0.104, ColumnType.AMOUNT);
        addColumn("Tax Diff", 11, 0.12, ColumnType.TEXT);
        addColumn("Action", 12, 0.243);
    }
    private void setupGstr2SummaryColumns() {
        addColumn("Status", 0, 0.078);
        addColumn("Bucket", 1, 0.191);
        addColumn("Docs", 2, 0.07, ColumnType.INTEGER);
        addColumn("Taxable", 3, 0.104, ColumnType.AMOUNT);
        addColumn("Tax", 4, 0.104, ColumnType.AMOUNT);
        addColumn("Total", 5, 0.104, ColumnType.AMOUNT);
        addColumn("Note", 6, 0.365);
    }
    private void setupGstr2SupplierSummaryColumns() {
        addColumn("Supplier", 0, 0.191);
        addColumn("GSTIN", 1, 0.122);
        addColumn("Docs", 2, 0.07, ColumnType.INTEGER);
        addColumn("Review", 3, 0.07, ColumnType.INTEGER);
        addColumn("Ready", 4, 0.07, ColumnType.INTEGER);
        addColumn("Taxable", 5, 0.104, ColumnType.AMOUNT);
        addColumn("Tax", 6, 0.104, ColumnType.AMOUNT);
        addColumn("Total", 7, 0.104, ColumnType.AMOUNT);
        addColumn("Top Issue", 8, 0.209);
    }
    private void setupImsReviewColumns() {
        addColumn("Action", 0, 0.104);
        addColumn("ITC", 1, 0.104);
        addColumn("Supplier", 2, 0.191);
        addColumn("GSTIN", 3, 0.122);
        addColumn("Doc No", 4, 0.13);
        addColumn("Date", 5, 0.087, ColumnType.DATE);
        addColumn("POS", 6, 0.07);
        addColumn("Taxable", 7, 0.104, ColumnType.AMOUNT);
        addColumn("Tax", 8, 0.096, ColumnType.AMOUNT);
        addColumn("Total", 9, 0.104, ColumnType.AMOUNT);
        addColumn("Section", 10, 0.113);
        addColumn("Tax Period", 11, 0.087);
        addColumn("Note", 12, 0.261);
    }
    private void setupSlabSalesColumns() {
        reportsTable.getColumns().clear();
        columnTypeMap.clear();
        addColumn("Invoice No", 0, 0.13, ColumnType.TEXT);
        addColumn("Date", 1, 0.087, ColumnType.TEXT);
        addColumn("Customer", 2, 0.174, ColumnType.TEXT);
        addColumn("Tax %", 3, 0.07, ColumnType.TEXT);
        addColumn("Taxable Value", 4, 0.104, ColumnType.AMOUNT);
        addColumn("CGST", 5, 0.087, ColumnType.AMOUNT);
        addColumn("SGST", 6, 0.087, ColumnType.AMOUNT);
        addColumn("IGST", 7, 0.087, ColumnType.AMOUNT);
        addColumn("Total Tax", 8, 0.087, ColumnType.AMOUNT);
        addColumn("Net Amount", 9, 0.104, ColumnType.AMOUNT);
    }

    private ObservableList<ObservableList<String>> mapSlabSalesToReportData(List<Map<String, Object>> data) {
        ObservableList<ObservableList<String>> list = FXCollections.observableArrayList();
        reportRowMeta.clear();
        if (data == null) return list;

        for (Map<String, Object> map : data) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(Objects.toString(map.get("invoice_no"), ""));
            row.add(Objects.toString(map.get("invoice_date"), ""));
            row.add(Objects.toString(map.get("customer_name"), ""));
            row.add(formatBigDecimal(map.get("rate")) + "%");
            row.add(formatBigDecimal(map.get("taxable_value")));
            row.add(formatBigDecimal(map.get("cgst")));
            row.add(formatBigDecimal(map.get("sgst")));
            row.add(formatBigDecimal(map.get("igst")));
            row.add(formatBigDecimal(map.get("total_tax")));
            row.add(formatBigDecimal(map.get("total_value")));
            
            list.add(row);
            if (map.containsKey("id")) {
                reportRowMeta.put(row, new ReportRowMetadata((Integer) map.get("id"), "SALE"));
            }
        }
        return list;
    }
    private void setupGstr3bTieOutColumns() {
        addColumn("Metric", 0, 0.191);
        addColumn("Books", 1, 0.122, ColumnType.AMOUNT);
        addColumn("Portal", 2, 0.122, ColumnType.AMOUNT);
        addColumn("Delta", 3, 0.122, ColumnType.AMOUNT);
        addColumn("Note", 4, 0.365);
    }
    private void setupGstr3bDraftColumns() {
        addColumn("Table", 0, 0.07);
        addColumn("Metric", 1, 0.226);
        addColumn("Taxable", 2, 0.122, ColumnType.AMOUNT);
        addColumn("IGST", 3, 0.104, ColumnType.AMOUNT);
        addColumn("CGST", 4, 0.104, ColumnType.AMOUNT);
        addColumn("SGST", 5, 0.104, ColumnType.AMOUNT);
        addColumn("Tax", 6, 0.104, ColumnType.AMOUNT);
        addColumn("Note", 7, 0.365);
    }
    private void setupGstr3bFiledVsBooksColumns() {
        addColumn("Table", 0, 0.07);
        addColumn("Metric", 1, 0.226);
        addColumn("Books Taxable", 2, 0.122, ColumnType.AMOUNT);
        addColumn("Books Tax", 3, 0.113, ColumnType.AMOUNT);
        addColumn("Filed Taxable", 4, 0.122, ColumnType.AMOUNT);
        addColumn("Filed Tax", 5, 0.113, ColumnType.AMOUNT);
        addColumn("Delta Taxable", 6, 0.122, ColumnType.AMOUNT);
        addColumn("Delta Tax", 7, 0.113, ColumnType.AMOUNT);
        addColumn("Note", 8, 0.365);
    }
    private void setupGstPeriodOverviewColumns() {
        addColumn("Metric", 0, 0.226);
        addColumn("Value", 1, 0.191);
        addColumn("Note", 2, 0.452);
    }
    private void setupGstReadinessColumns() {
        addColumn("Severity", 0, 0.104);
        addColumn("Check", 1, 0.226);
        addColumn("Result", 2, 0.209);
        addColumn("Action", 3, 0.452);
    }
    private void setupGstImportHistoryColumns() {
        addColumn("Tax Period", 0, 0.083);
        addColumn("Type", 1, 0.104);
        addColumn("Status", 2, 0.096);
        addColumn("File", 3, 0.174);
        addColumn("Imported By", 4, 0.139);
        addColumn("Started", 5, 0.13, ColumnType.DATETIME);
        addColumn("Completed", 6, 0.13, ColumnType.DATETIME);
        addColumn("Imported", 7, 0.078, ColumnType.INTEGER);
        addColumn("Errors", 8, 0.07, ColumnType.INTEGER);
        addColumn("Error Msg", 9, 0.226);
    }
    private void setupGstSnapshotsColumns() {
        addColumn("Tax Period", 0, 0.083);
        addColumn("Type", 1, 0.122);
        addColumn("Created", 2, 0.139, ColumnType.DATETIME);
        addColumn("By", 3, 0.139);
        addColumn("Summary", 4, 0.452);
    }
    private void setupTaxSummaryColumns() {
        addColumn("Slab%", 0, 0.087, ColumnType.INTEGER);
        addColumn("Taxable", 1, 0.13, ColumnType.AMOUNT);
        addColumn("IGST", 2, 0.104, ColumnType.AMOUNT);
        addColumn("CGST", 3, 0.104, ColumnType.AMOUNT);
        addColumn("SGST", 4, 0.104, ColumnType.AMOUNT);
        addColumn("Tax Amt", 5, 0.13, ColumnType.AMOUNT);
        addColumn("Total", 6, 0.13, ColumnType.AMOUNT);
    }
    private void setupReturnColumns() {
        addColumn("Ret No", 0, 0.087); addColumn("Ref Inv", 1, 0.087); addColumn("Date", 2, 0.078, ColumnType.DATE); addColumn("Type", 3, 0.07); addColumn("Amount", 4, 0.096, ColumnType.AMOUNT); addColumn("Reason", 5, 0.104);
    }
    private void setupReturnHistoryColumns() {
        addColumn("Ret No", 0, 0.104); addColumn("Customer", 1, 0.157); addColumn("Amt", 2, 0.087, ColumnType.AMOUNT); addColumn("Status", 3, 0.087);
    }
    private void setupCreditNoteColumns() {
        addColumn("Ret No", 0, 0.113); 
        addColumn("Date", 1, 0.087, ColumnType.DATE);
        addColumn("Customer", 2, 0.139); 
        addColumn("Total Amt", 3, 0.096, ColumnType.AMOUNT); 
        addColumn("Available", 4, 0.096, ColumnType.AMOUNT); 
        addColumn("Status", 5, 0.087);
    }
    private void setupReorderColumns() {
        addColumn("Med Name", 0, 0.217); addColumn("Stock", 1, 0.087, ColumnType.QTY); addColumn("Min Level", 2, 0.087, ColumnType.QTY);
    }

    private void setupExtendedReportColumns(ExtendedReportMeta meta) {
        for (int i = 0; i < meta.columns().length; i++) {
            ReportColumn c = meta.columns()[i];
            addColumn(c.title(), i, c.width(), c.type());
        }
    }

    // --- Standard Generation Logic ---

    private void generateDoctorReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> docs = analyticsDAO.getDoctorPerformance(s, e);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> d : docs) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(d.get("doctor") != null ? d.get("doctor").toString() : "Unknown");
            row.add(d.get("visits").toString());
            row.add(formatAmount(d.get("revenue")));
            row.add(formatAmount(d.get("apv")));
            data.add(row);
        }
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText("Doctor Insights | Records: " + data.size()));
    }

    private void generateItemWiseReport(LocalDateTime sDT, LocalDateTime eDT) {
        List<Map<String, Object>> items = saleDAO.getItemWiseSalesSummary(sDT, eDT);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> i : items) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add((String) i.get("item_name"));
            row.add(formatQuantity(i.get("total_qty")));
            row.add(formatQuantity(i.get("net_content")));
            row.add(formatAmount(i.get("avg_rate")));
            row.add(formatAmount(i.get("total_net")));
            row.add(formatAmount(i.get("total_tax")));
            data.add(row);
        }
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText("Item Performance | Records: " + data.size()));
    }

    private void generateStockValueReport() {
        List<Map<String, Object>> valuations = extendedReportDAO.getItemWiseStockValuationReport();
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        BigDecimal totalCost = BigDecimal.ZERO;
        for (Map<String, Object> r : valuations) {
            BigDecimal costVal = r.get("cost_value") instanceof BigDecimal bd ? bd : BigDecimal.ZERO;
            String name = r.get("item_name") != null ? r.get("item_name").toString() : "";
            BigDecimal stockQty = r.get("stock_qty") instanceof BigDecimal sq ? sq : BigDecimal.ZERO;
            BigDecimal avgRate = r.get("avg_purchase_rate") instanceof BigDecimal ar ? ar : BigDecimal.ZERO;
            BigDecimal mrpVal = r.get("mrp_value") instanceof BigDecimal mv ? mv : BigDecimal.ZERO;

            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(name);
            row.add(stockQty.stripTrailingZeros().toPlainString());
            row.add(formatAmount(avgRate));
            row.add(formatAmount(costVal));
            row.add(formatAmount(mrpVal));
            data.add(row);
            totalCost = totalCost.add(costVal);
        }
        final BigDecimal costTotal = totalCost;
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText(String.format(
                "Stock Valuation (batch-based) | Cost: Rs. %,.2f | Items: %d", costTotal, data.size())));
    }

    private void updateReportData(ObservableList<ObservableList<String>> data) {
        // DESIGN: Only set the data — renderCurrentPage() is called exclusively from
        // Task.succeeded() via Platform.runLater, which is guaranteed to run AFTER this
        // Platform.runLater. This avoids double-render and stale pagination label overwrites.
        Platform.runLater(() -> {
            masterData.setAll(data);
            filteredData.setAll(data);
        });
    }

    private void generateExpiryReport() {
        List<ItemBatch> batches = itemDAO.getExpiringSoonBatches(90);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (ItemBatch b : batches) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(b.getItemName()); 
            row.add(b.getNetContent());
            row.add(b.getBatchNo()); 
            row.add(String.valueOf(b.getQuantity()));
            row.add(b.getExpiryDate().format(DateTimeFormatter.ofPattern("MM/yy")));
            row.add(formatAmount(b.getMrp().multiply(new BigDecimal(b.getQuantity()))));
            row.add(b.getExpiryDate().isBefore(LocalDate.now()) ? "EXPIRED" : "WARNING");
            data.add(row);
        }
        updateReportData(data);
    }

    private void generateGstr2Report(LocalDateTime s, LocalDateTime e) {
        List<Map<String, Object>> recs = extendedReportDAO.getPurchaseReconciliationReport(s.toLocalDate(), e.toLocalDate());
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList(buildGstr2RowsWithMeta(recs));
        updateReportData(data);
        long reviewCount = recs.stream()
                .filter(row -> !"READY".equalsIgnoreCase(Objects.toString(row.get("status"), "")))
                .count();
        Platform.runLater(() -> setReportSummaryText("GSTR-2B Reconciliation | Invoices: " + data.size() + " | Review: " + reviewCount));
    }

    private void generateGstr2SummaryReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening GSTR-2B Summary."));
            return;
        }
        if (!YearMonth.from(startDate).equals(YearMonth.from(endDate))) {
            Platform.runLater(() -> showAlert("Single Month Required", "GSTR-2B summaries are monthly. Select a date range within one calendar month."));
            return;
        }

        List<Map<String, Object>> recs = extendedReportDAO.getPurchaseReconciliationReport(startDate, endDate);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList(mapGstr2SummaryToReportData(recs));
        updateReportData(data);
        long reviewCount = recs.stream().filter(row -> !"READY".equalsIgnoreCase(Objects.toString(row.get("status"), ""))).count();
        Platform.runLater(() -> setReportSummaryText("GSTR-2B Summary | Rows: " + data.size() + " | Review invoices: " + reviewCount));
    }

    private void generateGstr2SupplierSummaryReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening GSTR-2B Supplier Summary."));
            return;
        }
        if (!YearMonth.from(startDate).equals(YearMonth.from(endDate))) {
            Platform.runLater(() -> showAlert("Single Month Required", "Supplier-wise GSTR-2B summary is monthly. Select a date range within one calendar month."));
            return;
        }

        List<Map<String, Object>> recs = extendedReportDAO.getPurchaseReconciliationReport(startDate, endDate);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList(mapGstr2SupplierSummaryToReportData(recs));
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText("GSTR-2B Supplier Summary | Suppliers: " + data.size()));
    }

    private void generateImsReviewReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening IMS Review."));
            return;
        }
        if (!YearMonth.from(startDate).equals(YearMonth.from(endDate))) {
            Platform.runLater(() -> showAlert("Single Month Required", "IMS review is monthly. Select a date range within one calendar month."));
            return;
        }

        List<Map<String, Object>> docs = gstPortalImportDAO.getImportedImsDocs(startDate, endDate);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList(buildImsRowsWithMeta(docs));
        updateReportData(data);
        long pending = docs.stream().filter(row -> "PENDING".equalsIgnoreCase(resolveImsEffectiveAction(row))).count();
        Platform.runLater(() -> setReportSummaryText("IMS Review | Docs: " + data.size() + " | Pending: " + pending));
    }

    private void generateGstr3bTieOutReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening GSTR-3B Tie-out."));
            return;
        }
        if (!YearMonth.from(startDate).equals(YearMonth.from(endDate))) {
            Platform.runLater(() -> showAlert("Single Month Required", "GSTR-3B tie-out is monthly. Select a date range within one calendar month."));
            return;
        }

        List<Map<String, Object>> rows = extendedReportDAO.getGstr3bTieOutReport(startDate, endDate);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList(mapGstr3bTieOutToReportData(rows));
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText("GSTR-3B Tie-out | Rows: " + data.size()));
    }

    private void generateGstr3bDraftReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening GSTR-3B Draft."));
            return;
        }
        String fp = YearMonth.from(startDate).format(DateTimeFormatter.ofPattern("yyyyMM"));
        List<Map<String, Object>> rows = taxReportDAO.getGstr3bReport(startDate, endDate, fp);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList(mapGstr3bDraftToReportData(rows));
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText("GSTR-3B Draft (Books) | Rows: " + data.size()));
    }

    private void generateGstr3bFiledVsBooksReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening GSTR-3B Filed vs Books."));
            return;
        }
        if (!YearMonth.from(startDate).equals(YearMonth.from(endDate))) {
            Platform.runLater(() -> showAlert("Single Month Required", "GSTR-3B filed vs books is monthly. Select a date range within one calendar month."));
            return;
        }

        String taxPeriod = YearMonth.from(startDate).toString();
        Gstr3bFiledVsBooksData data = buildGstr3bFiledVsBooksData(startDate, endDate);
        if (data == null) {
            Platform.runLater(() -> {
                masterData.clear();
                filteredData.clear();
                setReportSummaryText("No filed GSTR-3B summary imported for " + taxPeriod + ". Use GST workspace: Import Filed 3B.");
            });
            return;
        }
        List<ObservableList<String>> out = data.rows();
        updateReportData(FXCollections.observableArrayList(out));
        Platform.runLater(() -> setReportSummaryText("GSTR-3B Filed vs Books | Rows: " + out.size() + " | Filed snapshot: " + formatDT(data.filedAt())));
    }

    private record Gstr3bFiledVsBooksData(List<ObservableList<String>> rows, Object filedAt, String arn) {}

    private Gstr3bFiledVsBooksData buildGstr3bFiledVsBooksData(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || !YearMonth.from(startDate).equals(YearMonth.from(endDate))) {
            return null;
        }
        String taxPeriod = YearMonth.from(startDate).toString();
        Map<String, Object> filed = gstFiledReturnDAO.getLatestFiledReturn(taxPeriod, "GSTR3B");
        if (filed == null) {
            return null;
        }

        String payloadText = Objects.toString(filed.get("payload_text"), "{}");
        Map<String, Map<String, BigDecimal>> filedTables = new HashMap<>();
        try {
            ObjectNode root = (ObjectNode) JSON_MAPPER.readTree(payloadText);
            ObjectNode tables = root.hasNonNull("tables") && root.get("tables").isObject()
                    ? (ObjectNode) root.get("tables")
                    : JSON_MAPPER.createObjectNode();
            Iterator<String> keys = tables.fieldNames();
            while (keys.hasNext()) {
                String key = keys.next();
                if (key == null || key.isBlank()) continue;
                ObjectNode vals = tables.get(key).isObject() ? (ObjectNode) tables.get(key) : null;
                if (vals == null) continue;
                Map<String, BigDecimal> m = new HashMap<>();
                m.put("taxable_value", asBigDecimal(vals.hasNonNull("taxable_value") ? vals.get("taxable_value").asText() : null));
                m.put("total_tax", asBigDecimal(vals.hasNonNull("total_tax") ? vals.get("total_tax").asText() : null));
                filedTables.put(key.trim(), m);
            }
        } catch (Exception e) {
            return null;
        }

        List<Map<String, Object>> books = extendedReportDAO.getGstr3bDraftBooksReport(startDate, endDate);
        Set<String> seen = new HashSet<>();
        List<ObservableList<String>> out = new ArrayList<>();
        String arn = Objects.toString(filed.get("arn"), "").trim();
        String note = arn.isBlank() ? "Filed summary imported" : ("ARN: " + arn);

        for (Map<String, Object> row : books) {
            String table = Objects.toString(row.get("table_code"), "").trim();
            if (table.isBlank() || "REF".equalsIgnoreCase(table)) {
                continue;
            }
            seen.add(table);
            BigDecimal booksTaxable = asBigDecimal(row.get("taxable_value"));
            BigDecimal booksTax = asBigDecimal(row.get("total_tax"));
            Map<String, BigDecimal> filedVals = filedTables.getOrDefault(table, Map.of());
            BigDecimal filedTaxable = filedVals.getOrDefault("taxable_value", BigDecimal.ZERO);
            BigDecimal filedTax = filedVals.getOrDefault("total_tax", BigDecimal.ZERO);
            out.add(FXCollections.observableArrayList(
                    table,
                    Objects.toString(row.get("metric"), "-"),
                    formatAmount(booksTaxable),
                    formatAmount(booksTax),
                    formatAmount(filedTaxable),
                    formatAmount(filedTax),
                    formatAmount(booksTaxable.subtract(filedTaxable)),
                    formatAmount(booksTax.subtract(filedTax)),
                    note
            ));
        }

        // Filed-only rows
        List<String> filedOnlyKeys = new ArrayList<>(filedTables.keySet());
        filedOnlyKeys.sort(Comparator.naturalOrder());
        for (String table : filedOnlyKeys) {
            if (seen.contains(table)) {
                continue;
            }
            Map<String, BigDecimal> filedVals = filedTables.getOrDefault(table, Map.of());
            BigDecimal filedTaxable = filedVals.getOrDefault("taxable_value", BigDecimal.ZERO);
            BigDecimal filedTax = filedVals.getOrDefault("total_tax", BigDecimal.ZERO);
            out.add(FXCollections.observableArrayList(
                    table,
                    "Filed-only (not present in books draft)",
                    formatAmount(BigDecimal.ZERO),
                    formatAmount(BigDecimal.ZERO),
                    formatAmount(filedTaxable),
                    formatAmount(filedTax),
                    formatAmount(BigDecimal.ZERO.subtract(filedTaxable)),
                    formatAmount(BigDecimal.ZERO.subtract(filedTax)),
                    note
            ));
        }

        return new Gstr3bFiledVsBooksData(out, filed.get("filed_at"), arn);
    }

    private void generateGstr1FiledVsBooksReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening GSTR-1 Filed vs Books."));
            return;
        }
        if (!YearMonth.from(startDate).equals(YearMonth.from(endDate))) {
            Platform.runLater(() -> showAlert("Single Month Required", "GSTR-1 filed vs books is monthly. Select a date range within one calendar month."));
            return;
        }

        String taxPeriod = YearMonth.from(startDate).toString();
        Gstr1FiledVsBooksData data = buildGstr1FiledVsBooksData(startDate, endDate);
        if (data == null) {
            Platform.runLater(() -> {
                masterData.clear();
                filteredData.clear();
                setReportSummaryText("No filed GSTR-1 summary imported for " + taxPeriod + ". Use GST workspace: Import Filed 1.");
            });
            return;
        }

        List<ObservableList<String>> out = data.rows();
        updateReportData(FXCollections.observableArrayList(out));
        Platform.runLater(() -> setReportSummaryText("GSTR-1 Filed vs Books | Rows: " + out.size() + " | Filed snapshot: " + formatDT(data.filedAt())));
    }

    private record Gstr1FiledVsBooksData(List<ObservableList<String>> rows, Object filedAt, String arn) {}

    private Gstr1FiledVsBooksData buildGstr1FiledVsBooksData(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || !YearMonth.from(startDate).equals(YearMonth.from(endDate))) {
            return null;
        }
        String taxPeriod = YearMonth.from(startDate).toString();
        Map<String, Object> filed = gstFiledReturnDAO.getLatestFiledReturn(taxPeriod, "GSTR1");
        if (filed == null) {
            return null;
        }

        String payloadText = Objects.toString(filed.get("payload_text"), "{}");
        Map<String, BigDecimal> filedTaxable = new HashMap<>();
        Map<String, BigDecimal> filedTax = new HashMap<>();
        Map<String, Integer> filedDocs = new HashMap<>();
        try {
            JsonNode root = JSON_MAPPER.readTree(payloadText);
            JsonNode sections = root != null && root.hasNonNull("sections") ? root.get("sections") : null;
            if (sections != null && sections.isObject()) {
                Iterator<String> it = sections.fieldNames();
                while (it.hasNext()) {
                    String sec = it.next();
                    if (sec == null || sec.isBlank()) continue;
                    JsonNode v = sections.get(sec);
                    if (v == null || !v.isObject()) continue;
                    String key = sec.trim().toUpperCase(Locale.ROOT);
                    filedDocs.put(key, v.hasNonNull("docs") ? v.get("docs").asInt() : 0);
                    filedTaxable.put(key, asBigDecimal(v.hasNonNull("taxable_value") ? v.get("taxable_value").asText() : null));
                    filedTax.put(key, asBigDecimal(v.hasNonNull("total_tax") ? v.get("total_tax").asText() : null));
                }
            } else if (root != null && root.hasNonNull("rows") && root.get("rows").isArray()) {
                for (JsonNode r : root.get("rows")) {
                    if (r == null || !r.isObject()) continue;
                    String sec = r.hasNonNull("section") ? r.get("section").asText() : "";
                    if (sec == null || sec.isBlank()) continue;
                    String key = sec.trim().toUpperCase(Locale.ROOT);
                    filedDocs.put(key, r.hasNonNull("docs") ? r.get("docs").asInt() : 0);
                    filedTaxable.put(key, asBigDecimal(r.hasNonNull("taxable_value") ? r.get("taxable_value").asText() : null));
                    filedTax.put(key, asBigDecimal(r.hasNonNull("total_tax") ? r.get("total_tax").asText() : null));
                }
            } else {
                return null;
            }
        } catch (Exception e) {
            return null;
        }

        class BooksTotals {
            int docs;
            BigDecimal taxable = BigDecimal.ZERO;
            BigDecimal tax = BigDecimal.ZERO;
        }
        Map<String, BooksTotals> books = new HashMap<>();
        for (Map<String, Object> row : taxReportDAO.getGSTR1Report(startDate, endDate)) {
            String secRaw = Objects.toString(row.get("section"), "").trim();
            if (secRaw.isBlank()) continue;
            String sec = secRaw.toUpperCase(Locale.ROOT);
            BooksTotals t = books.computeIfAbsent(sec, k -> new BooksTotals());
            t.docs += asInt(row.get("document_count"));
            t.taxable = t.taxable.add(asBigDecimal(row.get("taxable_value")));
            t.tax = t.tax.add(asBigDecimal(row.get("total_tax")));
        }

        Set<String> sections = new HashSet<>();
        sections.addAll(books.keySet());
        sections.addAll(filedTaxable.keySet());
        List<String> ordered = new ArrayList<>(sections);
        ordered.sort(Comparator.naturalOrder());

        String arn = Objects.toString(filed.get("arn"), "").trim();
        String note = arn.isBlank() ? "Filed summary imported" : ("ARN: " + arn);
        List<ObservableList<String>> out = new ArrayList<>();
        for (String sec : ordered) {
            BooksTotals bt = books.get(sec);
            int bDocs = bt != null ? bt.docs : 0;
            BigDecimal bTaxable = bt != null ? bt.taxable : BigDecimal.ZERO;
            BigDecimal bTax = bt != null ? bt.tax : BigDecimal.ZERO;
            int fDocs = filedDocs.getOrDefault(sec, 0);
            BigDecimal fTaxable = filedTaxable.getOrDefault(sec, BigDecimal.ZERO);
            BigDecimal fTax = filedTax.getOrDefault(sec, BigDecimal.ZERO);
            out.add(FXCollections.observableArrayList(
                    sec,
                    String.valueOf(bDocs),
                    formatAmount(bTaxable),
                    formatAmount(bTax),
                    String.valueOf(fDocs),
                    formatAmount(fTaxable),
                    formatAmount(fTax),
                    formatAmount(bTaxable.subtract(fTaxable)),
                    formatAmount(bTax.subtract(fTax)),
                    note
            ));
        }
        return new Gstr1FiledVsBooksData(out, filed.get("filed_at"), arn);
    }

    private void generateGstPeriodOverviewReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening GST Period Overview."));
            return;
        }
        if (!YearMonth.from(startDate).equals(YearMonth.from(endDate))) {
            Platform.runLater(() -> showAlert("Single Month Required", "GST period overview is monthly. Select a date range within one calendar month."));
            return;
        }

        String taxPeriod = YearMonth.from(startDate).toString();
        Map<String, Object> period = gstFilingPeriodDAO.getPeriod(taxPeriod);
        if (period == null) {
            // Create the period row so the overview is stable even before any portal import.
            gstFilingPeriodDAO.upsertPeriod(taxPeriod);
            period = gstFilingPeriodDAO.getPeriod(taxPeriod);
        }

        int outwardRows = taxReportDAO.getGSTR1ReportCount(startDate, endDate);
        int inwardInvoices = purchaseDAO.getInvoiceCount("", startDate.atStartOfDay(), endDate.atTime(23, 59, 59));
        int portal2bDocs = gstPortalImportDAO.countImportedPurchaseDocs(startDate, endDate);
        int imsDocs = gstPortalImportDAO.countImportedImsDocs(startDate, endDate);
        int taxIntegrityIssues = extendedReportDAO.getTaxIntegrityReport(startDate, endDate).size();
        long reconReview = extendedReportDAO.getPurchaseReconciliationReport(startDate, endDate).stream()
                .filter(row -> !"READY".equalsIgnoreCase(Objects.toString(row.get("status"), "")))
                .count();

        int missingHsnRows = 0;
        try {
            List<Map<String, Object>> hsnRows = taxReportDAO.getHSNSummary(startDate, endDate);
            missingHsnRows = (int) hsnRows.stream()
                    .filter(r -> "UNSPECIFIED".equalsIgnoreCase(Objects.toString(r.get("hsn"), "")))
                    .count();
        } catch (Exception ignored) {
            missingHsnRows = 0;
        }

        Map<String, Object> latestFiled3b = gstFiledReturnDAO.getLatestFiledReturn(taxPeriod, "GSTR3B");
        String filed3bInfo = latestFiled3b != null
                ? ("Imported " + formatDT(latestFiled3b.get("created_at")) + (Objects.toString(latestFiled3b.get("arn"), "").isBlank() ? "" : (" | ARN " + latestFiled3b.get("arn"))))
                : "Not imported";
        Map<String, Object> latestFiled1 = gstFiledReturnDAO.getLatestFiledReturn(taxPeriod, "GSTR1");
        String filed1Info = latestFiled1 != null
                ? ("Imported " + formatDT(latestFiled1.get("created_at")) + (Objects.toString(latestFiled1.get("arn"), "").isBlank() ? "" : (" | ARN " + latestFiled1.get("arn"))))
                : "Not imported";

        List<ObservableList<String>> out = new ArrayList<>();
        out.add(FXCollections.observableArrayList("Tax Period", taxPeriod, "Monthly GST return period"));
        out.add(FXCollections.observableArrayList("Financial Year", Objects.toString(period != null ? period.get("financial_year") : "", "-"), "Derived FY for GST compliance"));

        out.add(FXCollections.observableArrayList("GSTR-1 Status", Objects.toString(period != null ? period.get("gstr1_status") : "OPEN", "OPEN"), "OPEN / EXPORTED (books prepared)"));
        out.add(FXCollections.observableArrayList("GSTR-3B Status", Objects.toString(period != null ? period.get("gstr3b_status") : "OPEN", "OPEN"), "OPEN / WORKING / FILED"));

        out.add(FXCollections.observableArrayList("Portal GSTR-2B Imported", formatDT(period != null ? period.get("portal_2b_imported_at") : null), "Import from GST Portal before reconciliation"));
        out.add(FXCollections.observableArrayList("Portal IMS Imported", formatDT(period != null ? period.get("ims_imported_at") : null), "Import IMS before taking actions"));
        out.add(FXCollections.observableArrayList("Snapshot Locked", (period != null && Boolean.TRUE.equals(period.get("snapshot_locked"))) ? "YES" : "NO", "Lock once accountant signs off"));
        out.add(FXCollections.observableArrayList("Filed 1 Summary", filed1Info, "Optional: import filed GSTR-1 summary to compare vs books"));
        out.add(FXCollections.observableArrayList("Filed 3B Summary", filed3bInfo, "Optional: import filed summary to compare vs books"));

        out.add(FXCollections.observableArrayList("Outward Lines (Books)", String.valueOf(outwardRows), "Rows contributing to GSTR-1 prep"));
        out.add(FXCollections.observableArrayList("Inward Invoices (Books)", String.valueOf(inwardInvoices), "Purchase invoices in books for the period"));
        out.add(FXCollections.observableArrayList("Portal 2B Docs", String.valueOf(portal2bDocs), "Imported docs from portal"));
        out.add(FXCollections.observableArrayList("Portal IMS Docs", String.valueOf(imsDocs), "Imported IMS docs from portal"));
        out.add(FXCollections.observableArrayList("Recon Review Invoices", String.valueOf(reconReview), "Not READY in GSTR-2B reconciliation"));
        out.add(FXCollections.observableArrayList("Tax Integrity Issues", String.valueOf(taxIntegrityIssues), "Books issues that can block filing"));
        out.add(FXCollections.observableArrayList("Missing HSN Rows", String.valueOf(missingHsnRows), "HSN not maintained in item master"));

        List<Map<String, Object>> snapshots = gstComplianceDAO.getFilingSnapshots(startDate, endDate).stream()
                .filter(r -> taxPeriod.equalsIgnoreCase(Objects.toString(r.get("tax_period"), "")))
                .collect(Collectors.toList());
        out.add(FXCollections.observableArrayList("Filing Snapshots", String.valueOf(snapshots.size()), "Export and month-close snapshots for audit"));

        updateReportData(FXCollections.observableArrayList(out));
        Platform.runLater(() -> setReportSummaryText("GST Period Overview | " + taxPeriod + " | Rows: " + out.size()));
    }

    private void generateGstReadinessReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening GST Filing Readiness."));
            return;
        }
        if (!YearMonth.from(startDate).equals(YearMonth.from(endDate))) {
            Platform.runLater(() -> showAlert("Single Month Required", "GST readiness is monthly. Select a date range within one calendar month."));
            return;
        }

        String taxPeriod = YearMonth.from(startDate).toString();
        CompanySettings cs = companySettingsDAO.getSettings();
        List<ObservableList<String>> rows = new ArrayList<>();

        String gstin = cs != null ? Objects.toString(cs.getGstin(), "") : "";
        if (gstin.isBlank()) gstin = cs != null ? Objects.toString(cs.getGstNo(), "") : "";
        String stateCode = cs != null ? Objects.toString(cs.getStateCode(), "") : "";

        if (cs == null || !cs.isGstRegistered()) {
            rows.add(FXCollections.observableArrayList("HIGH", "Company GST registration", "GST Registered: No", "Mark the company as GST registered in Settings and maintain GSTIN/State Code."));
        } else {
            rows.add(FXCollections.observableArrayList("OK", "Company GST registration", "GST Registered: Yes", "No action."));
        }

        if (!GstComplianceUtil.isValidOptionalGstin(gstin) || gstin.isBlank()) {
            rows.add(FXCollections.observableArrayList("HIGH", "Company GSTIN", gstin.isBlank() ? "Missing" : ("Invalid: " + gstin), "Update GSTIN in Settings. GSTIN must be 15 characters (state+PAN+suffix)."));
        } else {
            rows.add(FXCollections.observableArrayList("OK", "Company GSTIN", gstin, "No action."));
        }

        if (!GstComplianceUtil.isValidOptionalStateCode(stateCode) || stateCode.isBlank()) {
            rows.add(FXCollections.observableArrayList("HIGH", "Company State Code", stateCode.isBlank() ? "Missing" : ("Invalid: " + stateCode), "Update State Code (2 digits) in Settings for correct POS and intra/inter supply classification."));
        } else {
            rows.add(FXCollections.observableArrayList("OK", "Company State Code", stateCode, "No action."));
        }

        int portal2bDocs = gstPortalImportDAO.countImportedPurchaseDocs(startDate, endDate);
        int imsDocs = gstPortalImportDAO.countImportedImsDocs(startDate, endDate);
        rows.add(FXCollections.observableArrayList(portal2bDocs > 0 ? "OK" : "WARN", "Portal 2B import", String.valueOf(portal2bDocs) + " docs", portal2bDocs > 0 ? "No action." : "Import GSTR-2B JSON for this tax period for portal reconciliation."));
        rows.add(FXCollections.observableArrayList(imsDocs > 0 ? "OK" : "WARN", "Portal IMS import", String.valueOf(imsDocs) + " docs", imsDocs > 0 ? "No action." : "Import IMS JSON if you use IMS recipient action workflow."));

        List<Map<String, Object>> recon = extendedReportDAO.getPurchaseReconciliationReport(startDate, endDate);
        long reviewCount = recon.stream().filter(r -> !"READY".equalsIgnoreCase(Objects.toString(r.get("status"), ""))).count();
        rows.add(FXCollections.observableArrayList(reviewCount == 0 ? "OK" : "HIGH", "Inward reconciliation blockers", "Review rows: " + reviewCount, reviewCount == 0 ? "No action." : "Open GSTR-2B Recon and clear missing GSTIN/invoice no, mismatches, and IMS pending actions before filing."));

        List<Map<String, Object>> hsn = taxReportDAO.getHSNSummary(startDate, endDate);
        long missingHsn = hsn.stream().filter(r -> "UNSPECIFIED".equalsIgnoreCase(Objects.toString(r.get("hsn"), ""))).count();
        rows.add(FXCollections.observableArrayList(missingHsn == 0 ? "OK" : "WARN", "HSN hygiene", "Missing HSN rows: " + missingHsn, missingHsn == 0 ? "No action." : "Open HSN Summary and fix items with missing HSN before statutory exports."));

        updateReportData(FXCollections.observableArrayList(rows));
        Platform.runLater(() -> setReportSummaryText("GST Filing Readiness | Period: " + taxPeriod + " | Checks: " + rows.size()));
    }

    private void generateGstImportHistoryReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || startDate.isAfter(endDate)) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening GST Import History."));
            return;
        }
        List<Map<String, Object>> batches = gstComplianceDAO.getImportBatchHistory(startDate, endDate);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList(mapGstImportHistoryToReportData(batches));
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText("GST Import History | Batches: " + data.size()));
    }

    private void generateGstSnapshotsReport(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || startDate.isAfter(endDate)) {
            Platform.runLater(() -> showAlert("Date Range Required", "Select a valid date range before opening GST Filing Snapshots."));
            return;
        }
        List<Map<String, Object>> snaps = gstComplianceDAO.getFilingSnapshots(startDate, endDate);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList(mapGstSnapshotsToReportData(snaps));
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText("GST Filing Snapshots | Snapshots: " + data.size()));
    }

    private void generateTaxSummaryReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> recs = taxReportDAO.getGSTSummaryReport(s, e);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList(mapTaxSummaryToReportData(recs));
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText("Tax Summary | Rates: " + data.size()));
    }

    private void generateCreditNoteReport() {
        List<Map<String, Object>> recs = analyticsDAO.getOutstandingCreditNotes();
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> r : recs) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(r.get("return_no").toString());
            row.add(formatD(r.get("date")));
            row.add(r.get("customer").toString());
            row.add(formatAmount(r.get("total_amount")));
            row.add(formatAmount(r.get("amount")));
            row.add(r.get("status").toString());
            data.add(row);
        }
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText("Credit Note History | Total Records: " + data.size()));
    }

    private void generateReorderReport() {
        List<Map<String, Object>> items = analyticsDAO.getReorderList();
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> i : items) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add((String) i.get("name")); row.add(i.get("stock").toString()); row.add(i.get("reorder_level").toString());
            data.add(row);
        }
        updateReportData(data);
        Platform.runLater(() -> setReportSummaryText("Reorder Alerts | Items: " + data.size()));
    }

    // --- Pagination Logic ---

    @FXML
    public void handlePreviousPage(javafx.event.ActionEvent event) {
        if (currentPage > 0) {
            currentPage--;
            renderCurrentPage();
        }
    }

    @FXML
    public void handleNextPage(javafx.event.ActionEvent event) {
        int maxPage = (int) Math.ceil((double) totalCountForPagination() / ROWS_PER_PAGE) - 1;
        if (currentPage < maxPage) {
            currentPage++;
            renderCurrentPage();
        }
    }

    private void renderCurrentPage() {
        if (!reportGenerated) return;
        if (isPaginatedReport(activeReport)) {
            loadReportPageFromServer(currentPage);
        } else {
            int fromIndex = currentPage * ROWS_PER_PAGE;
            int toIndex = Math.min(fromIndex + ROWS_PER_PAGE, filteredData.size());
            currentData.setAll(filteredData.subList(fromIndex, toIndex));
            updatePaginationUI();
        }
    }

    private int totalCountForPagination() {
        return isPaginatedReport(activeReport) ? totalRecordsCount : filteredData.size();
    }

    private void updatePaginationUI() {
        int total = totalCountForPagination();
        int from = total == 0 ? 0 : (currentPage * ROWS_PER_PAGE) + 1;
        int to = Math.min((currentPage + 1) * ROWS_PER_PAGE, total);

        // Run synchronously on the FX thread — avoids nested Platform.runLater deferred overwrites
        // that caused stale "0-0 of 0 items" labels when called from within an already-queued runLater.
        Runnable update = () -> {
            if (paginationLabel != null)
                paginationLabel.setText(String.format("Showing %d-%d of %d items", from, to, total));
            if (prevPageBtn != null) prevPageBtn.setDisable(currentPage == 0);
            if (nextPageBtn != null) {
                int maxPage = Math.max(0, (int) Math.ceil((double) total / ROWS_PER_PAGE) - 1);
                nextPageBtn.setDisable(currentPage >= maxPage || total == 0);
            }
            // CRITICAL: Update the top "Showing X records" labels at the exact same time
            // as the bottom pagination label. Previously, updateRecordMetrics(0) was called
            // during init and never updated again upon data load completion.
            updateRecordMetrics(total);
        };
        if (javafx.application.Platform.isFxApplicationThread()) {
            update.run(); // Already on FX thread — execute immediately, no deferral
        } else {
            Platform.runLater(update); // Called from background thread — safe to queue
        }
    }

    private void loadReportPageFromServer(int pageIdx) {
        if (activeReport == null) return;
        long currentVersion = serverPageRequestVersion.incrementAndGet();
        int offset = pageIdx * ROWS_PER_PAGE;
        ReportRange reportRange = captureReportRange();
        LocalDateTime sDT = reportRange.startDateTime();
        LocalDateTime eDT = reportRange.endDateTime();
        LocalDate sD = reportRange.startDate();
        LocalDate eD = reportRange.endDate();

        javafx.concurrent.Task<List<ObservableList<String>>> pageTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<ObservableList<String>> call() {
                String id = activeReport.id();
                if (id.equals("DAY_BOOK")) return mapInvoicesToReportData(saleDAO.getInvoicesPage("", sDT, eDT, offset, ROWS_PER_PAGE));
                if (id.equals("SALES_REGISTER")) return mapSalesInvoicesToReportData(saleDAO.getInvoicesPage("", sDT, eDT, offset, ROWS_PER_PAGE));
                if (id.equals("SALES_REGISTER_SLAB")) return mapSlabSalesToReportData(taxReportDAO.getSlabWiseSalesRegister(sD, eD));
                if (id.equals("PURCHASE_REGISTER")) return mapPurchaseInvoicesToReportData(purchaseDAO.getPurchaseInvoicesPage("", sDT, eDT, offset, ROWS_PER_PAGE));
                if (id.equals("MOVEMENT_ANALYSIS")) return mapMovementToReportData(analyticsDAO.getMovementAnalysisPage(sD, eD, offset, ROWS_PER_PAGE));
                if (id.equals("RETURNS_REGISTER")) return mapGenericMapToReportData(analyticsDAO.getReturnsRegisterPage(sD, eD, offset, ROWS_PER_PAGE), new String[]{"no", "ref_invoice", "date", "type", "net", "reason"});
                if (id.equals("SCHEDULE_H1")) return mapGenericMapToReportData(h1RegisterDAO.getH1RecordsPage(sDT, eDT, offset, ROWS_PER_PAGE), new String[]{"invoice_date", "item_name", "batch_no", "net_content", "customer_name", "doctor_name", "quantity"});
                if (id.equals("NARCOTICS_REGISTER")) return mapGenericMapToReportData(h1RegisterDAO.getNarcoticsRecordsPage(sDT, eDT, offset, ROWS_PER_PAGE), new String[]{"dispensed_at", "item_name", "net_content", "quantity", "customer_name", "doctor_name", "doctor_registration_no"});
                if (id.equals("GSTR1")) return mapGstr1ToReportData(taxReportDAO.getGSTR1ReportPage(sD, eD, offset, ROWS_PER_PAGE));
                if (id.equals("HSN_SUMMARY")) return mapHsnToReportData(taxReportDAO.getHSNSummaryPage(sD, eD, offset, ROWS_PER_PAGE));
                if (id.equals("HSN_INWARD")) return mapHsnInwardToReportData(taxReportDAO.getHsnInwardSummaryPage(sD, eD, offset, ROWS_PER_PAGE));
                if (id.equals("PROFIT_LOSS")) return mapPlToReportData(analyticsDAO.getProfitLossPage(sDT, eDT, offset, ROWS_PER_PAGE));
                return Collections.emptyList();
            }

            @Override
            protected void succeeded() {
                if (currentVersion == serverPageRequestVersion.get()) {
                    currentData.setAll(getValue());
                    updatePaginationUI();
                }
            }
        };
        AppExecutor.runTask(pageTask);
    }


    // --- Mapper Helpers ---

    private List<ObservableList<String>> mapInvoicesToReportData(List<SaleInvoice> invs) {
        return invs.stream().map(i -> {
            ObservableList<String> row = FXCollections.observableArrayList(i.getInvoiceNo(), formatDT(i.getInvoiceDate()), i.getCustomerName(), i.getPaymentSummary(), formatAmount(i.getTaxAmount()), formatAmount(i.getNetAmount()));
            reportRowMeta.put(row, new ReportRowMetadata(i.getId(), "SALE", Map.of("invoiceNo", i.getInvoiceNo() != null ? i.getInvoiceNo() : "")));
            return row;
        }).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapSalesInvoicesToReportData(List<SaleInvoice> invs) {
        return invs.stream().map(i -> {
            ObservableList<String> row = FXCollections.observableArrayList(i.getInvoiceNo(), formatD(i.getInvoiceDate()), i.getCustomerName(), i.getCustomerPhone(), i.getDoctorName(), formatAmount(i.getTotalAmount()), formatAmount(i.getDiscountAmount()), formatAmount(i.getNetAmount()));
            reportRowMeta.put(row, new ReportRowMetadata(i.getId(), "SALE", Map.of("invoiceNo", i.getInvoiceNo() != null ? i.getInvoiceNo() : "")));
            return row;
        }).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapPurchaseInvoicesToReportData(List<PurchaseInvoice> invs) {
        return invs.stream().map(i -> {
            ObservableList<String> row = FXCollections.observableArrayList(i.getInvoiceNo(), i.getVendorName(), formatD(i.getInvoiceDate()), formatAmount(i.getTotalAmount()), formatAmount(i.getTaxAmount()), formatAmount(i.getNetAmount()));
            reportRowMeta.put(row, new ReportRowMetadata(i.getId(), "PURCHASE", Map.of("invoiceNo", i.getInvoiceNo() != null ? i.getInvoiceNo() : "")));
            return row;
        }).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapMovementToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList((String) m.get("name"), m.get("stock").toString(), m.get("qty_sold").toString(), m.get("ads").toString(), (String) m.get("classification"))).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapGstr1ToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> {
            ObservableList<String> row = FXCollections.observableArrayList(
                (String) m.get("section"),
                (String) m.get("invoice_no"),
                formatD((LocalDate) m.get("invoice_date")),
                (String) m.get("gstin"),
                (String) m.get("recipient_name"),
                (String) m.get("supply_nature"),
                formatAmount((BigDecimal) m.get("taxable_value")),
                m.get("rate").toString(),
                formatAmount((BigDecimal) m.get("total_cgst")),
                formatAmount((BigDecimal) m.get("total_sgst")),
                formatAmount((BigDecimal) m.get("total_igst")),
                formatAmount((BigDecimal) m.get("total_tax")),
                formatAmount((BigDecimal) m.get("total_invoice_value")),
                (Boolean) m.get("reverse_charge") ? "Y" : "N"
            );
            Integer saleId = (Integer) m.get("sales_invoice_id");
            if (saleId != null) {
                reportRowMeta.put(row, new ReportRowMetadata(saleId, "SALE"));
            }
            return row;
        }).collect(Collectors.toList());
    }

    private List<ObservableList<String>> mapGstr1SectionSummaryToReportData(List<Map<String, Object>> list) {
        class Summary {
            int docs;
            BigDecimal taxable = BigDecimal.ZERO;
            BigDecimal tax = BigDecimal.ZERO;
            BigDecimal total = BigDecimal.ZERO;
        }
        Map<String, Summary> grouped = new HashMap<>();
        for (Map<String, Object> row : list) {
            String section = Objects.toString(row.get("section"), "").trim();
            if (section.isBlank() || "DOC".equalsIgnoreCase(section)) {
                continue;
            }
            String supply = Objects.toString(row.get("supply_nature"), "-").trim();
            String rate = Objects.toString(row.get("rate"), "0").trim();
            String key = section + "||" + supply + "||" + rate;
            Summary s = grouped.computeIfAbsent(key, k -> new Summary());
            Object docCountObj = row.get("document_count");
            int docs = docCountObj instanceof Number n ? n.intValue() : 0;
            s.docs += Math.max(docs, 0);
            s.taxable = s.taxable.add(asBigDecimal(row.get("taxable_value")));
            s.tax = s.tax.add(asBigDecimal(row.get("total_tax")));
            // For B2B/B2CL, total invoice value is invoice-level; for B2CS it is also total per group.
            // For summary we prefer row_total_value / total_value when available, else fallback to total_invoice_value.
            BigDecimal totalValue = asBigDecimal(row.get("total_value"));
            if (totalValue.compareTo(BigDecimal.ZERO) == 0) {
                totalValue = asBigDecimal(row.get("total_invoice_value"));
            }
            s.total = s.total.add(totalValue);
        }

        List<Map.Entry<String, Summary>> entries = new ArrayList<>(grouped.entrySet());
        entries.sort((a, b) -> {
            String[] ak = a.getKey().split("\\|\\|", 3);
            String[] bk = b.getKey().split("\\|\\|", 3);
            int sec = sectionRank(ak[0]) - sectionRank(bk[0]);
            if (sec != 0) return sec;
            int sup = ak[1].compareToIgnoreCase(bk[1]);
            if (sup != 0) return sup;
            try {
                BigDecimal ar = new BigDecimal(ak[2]);
                BigDecimal br = new BigDecimal(bk[2]);
                return ar.compareTo(br);
            } catch (Exception ignored) {
                return ak[2].compareToIgnoreCase(bk[2]);
            }
        });

        List<ObservableList<String>> out = new ArrayList<>();
        for (Map.Entry<String, Summary> e : entries) {
            String[] parts = e.getKey().split("\\|\\|", 3);
            Summary s = e.getValue();
            out.add(FXCollections.observableArrayList(
                    parts[0],
                    parts[1],
                    parts[2],
                    String.valueOf(s.docs),
                    formatAmount(s.taxable),
                    formatAmount(s.tax),
                    formatAmount(s.total)
            ));
        }
        return out;
    }

    private int sectionRank(String section) {
        String normalized = section == null ? "" : section.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "B2B" -> 1;
            case "B2CL" -> 2;
            case "B2CS" -> 3;
            case "CDNR" -> 4;
            case "CDNUR" -> 5;
            case "NIL_RATED" -> 6;
            case "EXEMPT" -> 7;
            case "NON_GST" -> 8;
            default -> 9;
        };
    }

    private List<ObservableList<String>> mapGstr1SectionRowsForExport(List<Map<String, Object>> list, String section) {
        String target = section != null ? section.trim().toUpperCase(Locale.ROOT) : "";
        if (target.isBlank()) {
            return Collections.emptyList();
        }

        List<ObservableList<String>> out = new ArrayList<>();
        for (Map<String, Object> row : list) {
            String sec = Objects.toString(row.get("section"), "").trim().toUpperCase(Locale.ROOT);
            if (!target.equals(sec)) {
                continue;
            }

            String invoiceNo = Objects.toString(row.get("invoice_no"), "-");
            String recipient = Objects.toString(row.get("recipient_name"), "-");
            String gstin = Objects.toString(row.get("gstin"), "");
            String pos = GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), ""));
            String supply = Objects.toString(row.get("supply_nature"), "-");
            String rate = plainNumber(row.get("rate"));
            String taxable = plainNumber(row.get("taxable_value"));
            String tax = plainNumber(row.get("total_tax"));
            String invoiceValue = plainNumber(row.get("total_invoice_value"));
            String totalValue = plainNumber(row.get("total_value"));
            String docs = Objects.toString(row.get("document_count"), "0");

            if ("B2CS".equals(target)) {
                out.add(FXCollections.observableArrayList(
                        pos,
                        supply,
                        rate,
                        docs,
                        taxable,
                        tax,
                        totalValue.equals("0.00") ? plainNumber(row.get("total_invoice_value")) : totalValue
                ));
                continue;
            }

            if ("B2CL".equals(target)) {
                out.add(FXCollections.observableArrayList(
                        invoiceNo,
                        formatD(row.get("invoice_date")),
                        pos,
                        supply,
                        rate,
                        taxable,
                        tax,
                        invoiceValue
                ));
                continue;
            }

            if ("CDNUR".equals(target)) {
                out.add(FXCollections.observableArrayList(
                        recipient,
                        invoiceNo,
                        formatD(row.get("invoice_date")),
                        pos,
                        supply,
                        rate,
                        taxable,
                        tax,
                        plainNumber(row.get("total_value"))
                ));
                continue;
            }

            if ("CDNR".equals(target)) {
                out.add(FXCollections.observableArrayList(
                        gstin,
                        recipient,
                        invoiceNo,
                        formatD(row.get("invoice_date")),
                        pos,
                        supply,
                        rate,
                        taxable,
                        tax,
                        plainNumber(row.get("total_value"))
                ));
                continue;
            }

            // B2B default
            out.add(FXCollections.observableArrayList(
                    gstin,
                    recipient,
                    invoiceNo,
                    formatD(row.get("invoice_date")),
                    pos,
                    supply,
                    rate,
                    taxable,
                    tax,
                    invoiceValue
            ));
        }

        return out;
    }

    private List<ObservableList<String>> mapGstr1NonTaxableSummaryForExport(List<Map<String, Object>> list) {
        List<ObservableList<String>> out = new ArrayList<>();
        for (Map<String, Object> row : list) {
            String sec = Objects.toString(row.get("section"), "").trim().toUpperCase(Locale.ROOT);
            if (!("NIL_RATED".equals(sec) || "EXEMPT".equals(sec) || "NON_GST".equals(sec))) {
                continue;
            }
            String pos = GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), ""));
            out.add(FXCollections.observableArrayList(
                    sec,
                    pos,
                    Objects.toString(row.get("supply_nature"), "-"),
                    Objects.toString(row.get("document_count"), "0"),
                    plainNumber(row.get("taxable_value"))
            ));
        }
        return out;
    }

    private List<ObservableList<String>> mapGstr1DocSummaryForExport(List<Map<String, Object>> list) {
        List<ObservableList<String>> out = new ArrayList<>();
        for (Map<String, Object> row : list) {
            String sec = Objects.toString(row.get("section"), "").trim().toUpperCase(Locale.ROOT);
            if (!"DOC".equals(sec)) {
                continue;
            }
            String docType = Objects.toString(row.get("invoice_no"), "-");
            String range = Objects.toString(row.get("recipient_name"), "-");
            String supply = Objects.toString(row.get("supply_nature"), "");

            String from = "-";
            String to = "-";
            int arrow = range.indexOf("->");
            if (arrow >= 0) {
                from = range.substring(0, arrow).trim();
                to = range.substring(arrow + 2).trim();
            }

            int totalDocs = parseDocCount(supply, "Total");
            int cancelledDocs = parseDocCount(supply, "Cancelled");
            int net = row.get("document_count") instanceof Number n ? n.intValue() : 0;

            out.add(FXCollections.observableArrayList(
                    docType,
                    from,
                    to,
                    String.valueOf(totalDocs),
                    String.valueOf(cancelledDocs),
                    String.valueOf(net)
            ));
        }
        return out;
    }

    private int parseDocCount(String supply, String key) {
        if (supply == null) {
            return 0;
        }
        // Example: "Total 12 | Cancelled 1"
        String normalized = supply.replace("|", " ").trim();
        String[] parts = normalized.split("\\s+");
        for (int i = 0; i < parts.length - 1; i++) {
            if (key.equalsIgnoreCase(parts[i])) {
                try {
                    return Integer.parseInt(parts[i + 1].trim());
                } catch (Exception ignored) {
                    return 0;
                }
            }
        }
        return 0;
    }

    private String plainNumber(Object v) {
        if (v == null) {
            return "0.00";
        }
        BigDecimal bd = asBigDecimal(v);
        try {
            return bd.setScale(2, RoundingMode.HALF_UP).toPlainString();
        } catch (Exception ignored) {
            return "0.00";
        }
    }
    private List<ObservableList<String>> mapHsnToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList(
                (String) m.get("classification"),
                (String) m.get("hsn"),
                (String) m.get("hsn_description"),
                (String) m.get("item_name"),
                Objects.toString(m.get("uqc"), "OTH"),
                formatQuantity(m.get("unit_qty")),
                formatQuantity(m.get("total_pieces")),
                formatAmount(m.get("taxable_value")),
                formatAmount(m.get("igst")),
                formatAmount(m.get("cgst")),
                formatAmount(m.get("sgst")),
                formatAmount(m.get("total_tax")),
                formatAmount(m.get("total"))
        )).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapHsnInwardToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList(
                (String) m.get("hsn"),
                (String) m.get("hsn_description"),
                (String) m.get("item_name"),
                Objects.toString(m.get("uqc"), "OTH"),
                formatQuantity(m.get("unit_qty")),
                formatQuantity(m.get("total_pieces")),
                formatAmount(m.get("taxable_value")),
                formatAmount(m.get("igst")),
                formatAmount(m.get("cgst")),
                formatAmount(m.get("sgst")),
                formatAmount(m.get("total_tax")),
                formatAmount(m.get("total"))
        )).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapPurchaseInwardToReportData(List<PurchaseInvoice> invs) {
        return invs.stream().map(i -> FXCollections.observableArrayList(
                i.getInvoiceNo(),
                i.getVendorName(),
                formatAmount(i.getTotalAmount().subtract(i.getTaxAmount())),
                formatAmount(i.getTaxAmount()),
                formatAmount(i.getNetAmount())
        )).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapGstr2ToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> {
            ObservableList<String> row = FXCollections.observableArrayList(
                (String) m.get("status"),
                (String) m.get("bucket"),
                (String) m.get("books_invoice_no"),
                (String) m.get("supplier_invoice_no"),
                formatD((LocalDate) m.get("invoice_date")),
                (String) m.get("vendor_name"),
                (String) m.get("vendor_gstin"),
                (String) m.get("pos_state_code"),
                formatAmount((BigDecimal) m.get("taxable_value")),
                formatAmount((BigDecimal) m.get("tax_amount")),
                formatAmount((BigDecimal) m.get("total_amount")),
                formatSmartDiff((BigDecimal) m.get("tax_diff"), (BigDecimal) m.get("tax_diff_percent")),
                (String) m.get("action_needed")
            );
            Integer purchaseId = (Integer) m.get("purchase_id");
            if (purchaseId != null) {
                reportRowMeta.put(row, new ReportRowMetadata(purchaseId, "PURCHASE"));
            } else {
                reportRowMeta.put(row, new ReportRowMetadata(null, "PORTAL_DOC", m)); 
            }
            return row;
        }).collect(Collectors.toList());
    }

    private List<ObservableList<String>> mapGstr2SummaryToReportData(List<Map<String, Object>> list) {
        class Summary {
            int docs;
            BigDecimal taxable = BigDecimal.ZERO;
            BigDecimal tax = BigDecimal.ZERO;
            BigDecimal total = BigDecimal.ZERO;
        }
        Map<String, Summary> grouped = new HashMap<>();
        for (Map<String, Object> row : list) {
            String status = Objects.toString(row.get("status"), "-").trim();
            String bucket = Objects.toString(row.get("bucket"), "-").trim();
            String key = status + "||" + bucket;
            Summary s = grouped.computeIfAbsent(key, k -> new Summary());
            s.docs++;
            s.taxable = s.taxable.add(asBigDecimal(row.get("taxable_value")));
            s.tax = s.tax.add(asBigDecimal(row.get("tax_amount")));
            s.total = s.total.add(asBigDecimal(row.get("total_amount")));
        }

        List<Map.Entry<String, Summary>> entries = new ArrayList<>(grouped.entrySet());
        entries.sort((a, b) -> {
            String[] ak = a.getKey().split("\\|\\|", 2);
            String[] bk = b.getKey().split("\\|\\|", 2);
            int sCmp = Integer.compare(statusRank(ak[0]), statusRank(bk[0]));
            if (sCmp != 0) return sCmp;
            int bCmp = ak[1].compareToIgnoreCase(bk[1]);
            if (bCmp != 0) return bCmp;
            return Integer.compare(b.getValue().docs, a.getValue().docs);
        });

        List<ObservableList<String>> rows = new ArrayList<>();
        for (Map.Entry<String, Summary> entry : entries) {
            String[] parts = entry.getKey().split("\\|\\|", 2);
            String status = parts[0];
            String bucket = parts[1];
            Summary s = entry.getValue();
            rows.add(FXCollections.observableArrayList(
                    status,
                    bucket,
                    String.valueOf(s.docs),
                    formatAmount(s.taxable),
                    formatAmount(s.tax),
                    formatAmount(s.total),
                    gstr2BucketNote(bucket)
            ));
        }
        return rows;
    }

    private List<ObservableList<String>> mapGstr2SupplierSummaryToReportData(List<Map<String, Object>> list) {
        class SupplierSummary {
            String supplierName;
            String gstin;
            int docs;
            int review;
            int ready;
            BigDecimal taxable = BigDecimal.ZERO;
            BigDecimal tax = BigDecimal.ZERO;
            BigDecimal total = BigDecimal.ZERO;
            Map<String, Integer> issueCounts = new HashMap<>();
        }

        Map<String, SupplierSummary> grouped = new HashMap<>();
        for (Map<String, Object> row : list) {
            String supplierNameRaw = Objects.toString(row.get("vendor_name"), "-").trim();
            String supplierName = supplierNameRaw.isBlank() ? "-" : supplierNameRaw;
            String gstinRaw = Objects.toString(row.get("vendor_gstin"), "").trim();
            String gstin = gstinRaw.isBlank() ? "NO_GSTIN" : gstinRaw;
            String key = gstin + "||" + supplierName;

            SupplierSummary s = grouped.get(key);
            if (s == null) {
                SupplierSummary ss = new SupplierSummary();
                ss.supplierName = supplierName;
                ss.gstin = gstin;
                grouped.put(key, ss);
                s = ss;
            }
            s.docs++;
            String status = Objects.toString(row.get("status"), "").trim();
            if ("READY".equalsIgnoreCase(status)) {
                s.ready++;
            } else {
                s.review++;
                String bucket = Objects.toString(row.get("bucket"), "-").trim();
                if (!bucket.isBlank()) {
                    s.issueCounts.merge(bucket, 1, Integer::sum);
                }
            }
            s.taxable = s.taxable.add(asBigDecimal(row.get("taxable_value")));
            s.tax = s.tax.add(asBigDecimal(row.get("tax_amount")));
            s.total = s.total.add(asBigDecimal(row.get("total_amount")));
        }

        List<SupplierSummary> entries = new ArrayList<>(grouped.values());
        entries.sort((a, b) -> {
            int rCmp = Integer.compare(b.review, a.review);
            if (rCmp != 0) return rCmp;
            int tCmp = b.tax.compareTo(a.tax);
            if (tCmp != 0) return tCmp;
            return a.supplierName.compareToIgnoreCase(b.supplierName);
        });

        List<ObservableList<String>> rows = new ArrayList<>();
        for (SupplierSummary s : entries) {
            rows.add(FXCollections.observableArrayList(
                    s.supplierName,
                    s.gstin,
                    String.valueOf(s.docs),
                    String.valueOf(s.review),
                    String.valueOf(s.ready),
                    formatAmount(s.taxable),
                    formatAmount(s.tax),
                    formatAmount(s.total),
                    topIssueLabel(s.issueCounts)
            ));
        }
        return rows;
    }

    private List<ObservableList<String>> mapGstr3bDraftToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> {
            ObservableList<String> row = FXCollections.observableArrayList(
                Objects.toString(m.get("table_code"), "-"),
                Objects.toString(m.get("metric"), "-"),
                formatVal(m.get("taxable_value"), ColumnType.AMOUNT),
                formatVal(m.get("igst"), ColumnType.AMOUNT),
                formatVal(m.get("cgst"), ColumnType.AMOUNT),
                formatVal(m.get("sgst"), ColumnType.AMOUNT),
                formatVal(m.get("total_tax"), ColumnType.AMOUNT),
                Objects.toString(m.get("note"), "-")
            );
            String code = Objects.toString(m.get("table_code"), "");
            reportRowMeta.put(row, new ReportRowMetadata(null, "GSTR3B_TABLE", Map.of("table_code", code)));
            return row;
        }).collect(Collectors.toList());
    }

    private int statusRank(String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "REVIEW" -> 1;
            case "RCM" -> 2;
            case "READY" -> 3;
            default -> 4;
        };
    }

    private String gstr2BucketNote(String bucket) {
        if (bucket == null || bucket.isBlank()) return "-";
        String b = bucket.trim();
        return switch (b) {
            case "Missing on Portal" -> "Books invoice not found in imported GSTR-2B.";
            case "Missing in Books" -> "Portal invoice not found in purchase register.";
            case "Portal Taxable Mismatch" -> "Portal taxable differs from books beyond tolerance.";
            case "Portal Tax Mismatch" -> "Portal tax differs from books beyond tolerance.";
            case "Portal Total Mismatch" -> "Portal total differs from books beyond tolerance.";
            case "Pending in IMS" -> "Pending recipient action in IMS blocks ITC readiness.";
            case "Rejected in IMS" -> "Rejected in IMS; do not claim ITC until corrected.";
            case "Not Eligible in IMS" -> "Marked not eligible in IMS; verify ITC eligibility.";
            case "IMS Action Review" -> "IMS is imported but action missing; portal review needed.";
            case "Missing Supplier GSTIN" -> "Vendor GSTIN missing in books; update vendor master.";
            case "Missing Supplier Invoice" -> "Supplier invoice no missing; update for portal match.";
            case "Possible Duplicate Booking" -> "Duplicate booking risk: verify GSTIN + invoice no.";
            case "Header Net Mismatch", "Header Tax Mismatch", "Line Tax Mismatch" -> "Books-side tax integrity issue; correct before filing.";
            case "Filing Period Review" -> "Books invoice filing period differs from invoice month.";
            case "Place of Supply Review" -> "POS state code missing in books; update for compliance.";
            case "Reverse Charge Review" -> "Reverse charge purchase; handle separately in 3B.";
            default -> "-";
        };
    }

    private String topIssueLabel(Map<String, Integer> issueCounts) {
        if (issueCounts == null || issueCounts.isEmpty()) return "-";
        String best = null;
        int bestCount = 0;
        for (Map.Entry<String, Integer> e : issueCounts.entrySet()) {
            if (e.getValue() != null && e.getValue() > bestCount) {
                best = e.getKey();
                bestCount = e.getValue();
            }
        }
        return best == null ? "-" : (best + " (" + bestCount + ")");
    }

    private BigDecimal asBigDecimal(Object v) {
        if (v instanceof BigDecimal bd) return bd;
        if (v instanceof Number n) return new BigDecimal(n.toString());
        if (v instanceof String s && !s.isBlank()) {
            try {
                return new BigDecimal(s.trim());
            } catch (Exception ignored) {
                return BigDecimal.ZERO;
            }
        }
        return BigDecimal.ZERO;
    }
    private int asInt(Object v) {
        if (v instanceof Integer i) return i;
        if (v instanceof Long l) return l > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) (long) l;
        if (v instanceof Number n) return n.intValue();
        if (v instanceof String s && !s.isBlank()) {
            try {
                return Integer.parseInt(s.trim());
            } catch (Exception ignored) {
                return 0;
            }
        }
        return 0;
    }
    private List<ObservableList<String>> buildGstr2RowsWithMeta(List<Map<String, Object>> list) {
        reportRowMeta.clear();
        List<ObservableList<String>> rows = new ArrayList<>();
        for (Map<String, Object> m : list) {
            ObservableList<String> row = FXCollections.observableArrayList(
                    Objects.toString(m.get("status"), "-"),
                    Objects.toString(m.get("bucket"), "-"),
                    Objects.toString(m.get("books_invoice_no"), "-"),
                    Objects.toString(m.get("supplier_invoice_no"), "-"),
                    formatD(m.get("invoice_date")),
                    Objects.toString(m.get("vendor_name"), "-"),
                    Objects.toString(m.get("vendor_gstin"), "-"),
                    formatPosStateCode(m.get("pos_state_code"), m.get("filing_period")),
                    formatAmount(m.get("taxable_value")),
                    formatAmount(m.get("tax_amount")),
                    formatAmount(m.get("total_amount")),
                    Objects.toString(m.get("action_needed"), "-")
            );
            rows.add(row);
            reportRowMeta.put(row, new ReportRowMetadata(null, "RECON_ROW", m));
        }
        return rows;
    }
    private List<ObservableList<String>> buildImsRowsWithMeta(List<Map<String, Object>> list) {
        reportRowMeta.clear();
        List<ObservableList<String>> rows = new ArrayList<>();
        for (Map<String, Object> m : list) {
            ObservableList<String> row = FXCollections.observableArrayList(
                    formatImsEffectiveAction(m),
                    Objects.toString(m.get("itc_availability"), "-"),
                    Objects.toString(m.get("supplier_name"), "-"),
                    Objects.toString(m.get("supplier_gstin"), "-"),
                    Objects.toString(m.get("document_number"), "-"),
                    formatD(m.get("document_date")),
                    formatPosStateCode(m.get("pos_state_code"), m.get("tax_period")),
                    formatAmount(m.get("taxable_value")),
                    formatAmount(m.get("total_tax")),
                    formatAmount(m.get("total_value")),
                    Objects.toString(m.get("portal_section"), "-"),
                    Objects.toString(m.get("tax_period"), "-"),
                    formatImsOverrideNote(m)
            );
            rows.add(row);
            reportRowMeta.put(row, new ReportRowMetadata(null, "RECON_ROW", m));
        }
        return rows;
    }
    private List<ObservableList<String>> mapPortalPurchaseDocsToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList(
                Objects.toString(m.get("portal_section"), "-"),
                Objects.toString(m.get("supplier_gstin"), "-"),
                Objects.toString(m.get("supplier_name"), "-"),
                Objects.toString(m.get("document_type"), "-"),
                Objects.toString(m.get("document_number"), "-"),
                formatD(m.get("document_date")),
                formatPosStateCode(m.get("pos_state_code"), m.get("tax_period")),
                Boolean.TRUE.equals(m.get("reverse_charge")) ? "Yes" : "No",
                formatAmount(m.get("taxable_value")),
                formatAmount(m.get("total_tax")),
                formatAmount(m.get("total_value")),
                Objects.toString(m.get("itc_availability"), "-"),
                Objects.toString(m.get("tax_period"), "-")
        )).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapImsDocsToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList(
                formatImsEffectiveAction(m),
                Objects.toString(m.get("itc_availability"), "-"),
                Objects.toString(m.get("supplier_name"), "-"),
                Objects.toString(m.get("supplier_gstin"), "-"),
                Objects.toString(m.get("document_number"), "-"),
                formatD(m.get("document_date")),
                formatPosStateCode(m.get("pos_state_code"), m.get("tax_period")),
                formatAmount(m.get("taxable_value")),
                formatAmount(m.get("total_tax")),
                formatAmount(m.get("total_value")),
                Objects.toString(m.get("portal_section"), "-"),
                Objects.toString(m.get("tax_period"), "-"),
                formatImsOverrideNote(m)
        )).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapGstr3bTieOutToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList(
                Objects.toString(m.get("metric"), "-"),
                formatAmount(m.get("books_value")),
                formatAmount(m.get("portal_value")),
                formatAmount(m.get("delta")),
                Objects.toString(m.get("note"), "-")
        )).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapGstImportHistoryToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList(
                Objects.toString(m.get("tax_period"), "-"),
                Objects.toString(m.get("import_type"), "-"),
                Objects.toString(m.get("status"), "-"),
                Objects.toString(m.get("source_filename"), "-"),
                Objects.toString(m.get("imported_by"), "-"),
                formatDT(m.get("started_at")),
                formatDT(m.get("completed_at")),
                Objects.toString(m.get("imported_rows"), "0"),
                Objects.toString(m.get("error_rows"), "0"),
                Objects.toString(m.get("error_message"), "-")
        )).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapGstSnapshotsToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList(
                Objects.toString(m.get("tax_period"), "-"),
                Objects.toString(m.get("snapshot_type"), "-"),
                formatDT(m.get("created_at")),
                Objects.toString(m.get("generated_by"), "-"),
                buildSnapshotSummary(Objects.toString(m.get("payload_text"), ""))
        )).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapTaxSummaryToReportData(List<Map<String, Object>> list) {
        return list.stream().map(r -> FXCollections.observableArrayList(
                r.get("rate").toString() + "%",
                formatAmount(r.get("taxable_value")),
                formatAmount(r.get("igst")),
                formatAmount(r.get("cgst")),
                formatAmount(r.get("sgst")),
                formatAmount(r.get("total_tax")),
                formatAmount(r.get("total_value"))
        )).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapPlToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList((String) m.get("ref"), (String) m.get("type"), formatDT(m.get("date")), formatAmount(m.get("revenue")), formatAmount(m.get("cost")), formatAmount(m.get("profit")))).collect(Collectors.toList());
    }

    private ObservableList<ObservableList<String>> mapExtendedRecordsToData(List<Map<String, Object>> recs, ReportColumn[] cols) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> r : recs) {
            ObservableList<String> row = FXCollections.observableArrayList();
            for (ReportColumn c : cols) {
                Object val = r.get(c.key());
                row.add(formatVal(val, c.type()));
            }
            data.add(row);
            
            // Auto-detect IDs for drill-down support
            if (r.containsKey("purchase_id") && r.get("purchase_id") != null) {
                reportRowMeta.put(row, new ReportRowMetadata((Integer) r.get("purchase_id"), "PURCHASE"));
            } else if (r.containsKey("sales_invoice_id") && r.get("sales_invoice_id") != null) {
                reportRowMeta.put(row, new ReportRowMetadata((Integer) r.get("sales_invoice_id"), "SALE"));
            } else if (r.containsKey("id") && r.get("id") != null) {
                String type = Objects.toString(r.get("type"), "SALE");
                reportRowMeta.put(row, new ReportRowMetadata((Integer) r.get("id"), type));
            }
        }
        return data;
    }

    private List<ObservableList<String>> mapGenericMapToReportData(List<Map<String, Object>> recs, String[] keys) {
        return recs.stream().map(r -> {
            ObservableList<String> row = FXCollections.observableArrayList();
            for (String k : keys) {
                Object v = r.get(k);
                if (v instanceof LocalDateTime) row.add(formatDT((LocalDateTime) v));
                else if (v instanceof LocalDate) row.add(formatD((LocalDate) v));
                else if (v instanceof BigDecimal) row.add(formatAmount(v));
                else row.add(v != null ? v.toString() : "-");
            }
            return row;
        }).collect(Collectors.toList());
    }

    // --- Export & Print ---

    @FXML
    private void openGstr1Workspace() {
        GstFilingController.targetTabIndex = 1; // GSTR-1 Tab
        navigateToGstFiling();
    }

    @FXML
    private void openGstr2Workspace() {
        GstFilingController.targetTabIndex = 3; // Reconciliation Tab (2B Recon)
        navigateToGstFiling();
    }

    @FXML
    private void openHsnWorkspace() {
        GstFilingController.targetTabIndex = 1; // GSTR-1 Tab (HSN is a sub-table here)
        navigateToGstFiling();
    }

    @FXML
    private void importGstr2bJson() {
        ReportRange range = captureSelectedRange();
        if (range.startDate() == null || range.endDate() == null || range.startDate().isAfter(range.endDate())) {
            showAlert("Date Range Required", "Select a valid GST period before importing GSTR-2B JSON.");
            return;
        }
        if (!YearMonth.from(range.startDate()).equals(YearMonth.from(range.endDate()))) {
            showAlert("Single Month Required", "GSTR-2B import is monthly. Select a date range within one calendar month.");
            return;
        }

        String fallbackTaxPeriod = YearMonth.from(range.startDate()).toString();
        if (!ensurePeriodNotLocked(fallbackTaxPeriod, "Portal import (GSTR-2B)")) {
            return;
        }

        FileChooser fc = new FileChooser();
        fc.setTitle("Import GSTR-2B JSON");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Files", "*.json"));
        File file = fc.showOpenDialog(reportsTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        AppExecutor.runTask(new javafx.concurrent.Task<Gstr2bImportService.ImportSummary>() {
            @Override
            protected Gstr2bImportService.ImportSummary call() throws Exception {
                return gstr2bImportService.importGstr2bJson(file, fallbackTaxPeriod);
            }

            @Override
            protected void succeeded() {
                Gstr2bImportService.ImportSummary summary = getValue();
                refreshGstWorkspaceSummary();
                if (activeReport != null && "GSTR2".equalsIgnoreCase(activeReport.id())) {
                    generateReport();
                }
                showAlert("Import Successful", "Imported " + summary.importedRows() + " portal documents for " + summary.taxPeriod() + ".");
            }

            @Override
            protected void failed() {
                logger.error("Failed to import GSTR-2B JSON", getException());
                showAlert("Import Failed", "Could not import GSTR-2B JSON: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    @FXML
    private void importImsJson() {
        ReportRange range = captureSelectedRange();
        if (range.startDate() == null || range.endDate() == null || range.startDate().isAfter(range.endDate())) {
            showAlert("Date Range Required", "Select a valid GST period before importing IMS JSON.");
            return;
        }
        if (!YearMonth.from(range.startDate()).equals(YearMonth.from(range.endDate()))) {
            showAlert("Single Month Required", "IMS import is monthly. Select a date range within one calendar month.");
            return;
        }

        String fallbackTaxPeriod = YearMonth.from(range.startDate()).toString();
        if (!ensurePeriodNotLocked(fallbackTaxPeriod, "Portal import (IMS)")) {
            return;
        }

        FileChooser fc = new FileChooser();
        fc.setTitle("Import IMS JSON");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Files", "*.json"));
        File file = fc.showOpenDialog(reportsTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        AppExecutor.runTask(new javafx.concurrent.Task<ImsImportService.ImportSummary>() {
            @Override
            protected ImsImportService.ImportSummary call() throws Exception {
                return imsImportService.importImsJson(file, fallbackTaxPeriod);
            }

            @Override
            protected void succeeded() {
                ImsImportService.ImportSummary summary = getValue();
                refreshGstWorkspaceSummary();
                if (activeReport != null && "IMS_REVIEW".equalsIgnoreCase(activeReport.id())) {
                    generateReport();
                }
                if (activeReport != null && "GSTR2".equalsIgnoreCase(activeReport.id())) {
                    generateReport();
                }
                showAlert("Import Successful", "Imported " + summary.importedRows() + " IMS portal documents for " + summary.taxPeriod() + ".");
            }

            @Override
            protected void failed() {
                logger.error("Failed to import IMS JSON", getException());
                showAlert("Import Failed", "Could not import IMS JSON: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    @FXML
    private void importFiledGstr1Csv() {
        ReportRange range = captureSelectedRange();
        if (range.startDate() == null || range.endDate() == null || range.startDate().isAfter(range.endDate())) {
            showAlert("Date Range Required", "Select a valid GST period before importing filed GSTR-1 summary.");
            return;
        }
        if (!YearMonth.from(range.startDate()).equals(YearMonth.from(range.endDate()))) {
            showAlert("Single Month Required", "Filed GSTR-1 summary is monthly. Select a date range within one calendar month.");
            return;
        }

        String taxPeriod = YearMonth.from(range.startDate()).toString();
        if (!ensurePeriodNotLocked(taxPeriod, "Filed return import (GSTR-1)")) {
            return;
        }

        FileChooser fc = new FileChooser();
        fc.setTitle("Import Filed GSTR-1 Summary (CSV)");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = fc.showOpenDialog(reportsTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        TextInputDialog arnDialog = new TextInputDialog();
        arnDialog.setTitle("Filed GSTR-1 Import");
        arnDialog.setHeaderText("Optional ARN / Filing Reference");
        arnDialog.setContentText("ARN (optional):");
        Optional<String> arnInput = arnDialog.showAndWait();
        if (arnInput.isEmpty()) {
            return;
        }
        String arn = arnInput.get() != null ? arnInput.get().trim() : "";

        Integer userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null;

        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                List<List<String>> csv = readCsv(file);
                if (csv.isEmpty()) {
                    throw new IllegalArgumentException("CSV is empty.");
                }
                List<String> header = csv.get(0);
                Map<String, Integer> col = indexColumns(header);

                int idxSection = firstCol(col, List.of("section", "table", "type", "gstr1_section"));
                int idxDocs = firstCol(col, List.of("docs", "documents", "doc_count", "doccount", "count"));
                int idxTaxable = firstCol(col, List.of("taxable", "taxable_value", "taxablevalue"));
                int idxTax = firstCol(col, List.of("tax", "total_tax", "totaltax", "tax_amount"));

                if (idxSection < 0) {
                    throw new IllegalArgumentException("CSV must have a Section column (Section/Table/Type).");
                }

                ObjectNode root = JSON_MAPPER.createObjectNode();
                root.put("tax_period", taxPeriod);
                root.put("return_type", "GSTR1");
                root.put("arn", arn);
                root.put("imported_at", LocalDateTime.now().toString());
                ObjectNode sections = JSON_MAPPER.createObjectNode();

                for (int i = 1; i < csv.size(); i++) {
                    List<String> row = csv.get(i);
                    String section = safeCell(row, idxSection).trim();
                    if (section.isBlank() || "TOTAL".equalsIgnoreCase(section)) {
                        continue;
                    }
                    String key = section.trim().toUpperCase(Locale.ROOT);
                    ObjectNode v = JSON_MAPPER.createObjectNode();
                    if (idxDocs >= 0) {
                        String docsText = safeCell(row, idxDocs).trim();
                        int docs = 0;
                        try {
                            docs = docsText.isBlank() ? 0 : Integer.parseInt(docsText.replaceAll("[^0-9\\-]", ""));
                        } catch (Exception ignored) {
                            docs = 0;
                        }
                        v.put("docs", docs);
                    }
                    if (idxTaxable >= 0) v.put("taxable_value", normalizeNumberString(safeCell(row, idxTaxable)));
                    if (idxTax >= 0) v.put("total_tax", normalizeNumberString(safeCell(row, idxTax)));
                    sections.set(key, v);
                }
                root.set("sections", sections);

                gstFiledReturnDAO.saveFiledReturn(
                        taxPeriod,
                        "GSTR1",
                        arn,
                        LocalDateTime.now(),
                        "FILED",
                        root.toString(),
                        userId
                );
                gstFilingPeriodDAO.upsertPeriod(taxPeriod);
                gstFilingPeriodDAO.updateStatuses(taxPeriod, "FILED", null);
                return null;
            }

            @Override
            protected void succeeded() {
                refreshGstWorkspaceSummary();
                if (activeReport != null && "GSTR1_FILED_VS_BOOKS".equalsIgnoreCase(activeReport.id())) {
                    generateReport();
                }
                showAlert("Import Successful", "Filed GSTR-1 summary imported for " + taxPeriod + ".");
            }

            @Override
            protected void failed() {
                logger.error("Failed to import filed GSTR-1 summary", getException());
                showAlert("Import Failed", "Could not import filed GSTR-1 summary: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    @FXML
    private void importFiledGstr3bCsv() {
        ReportRange range = captureSelectedRange();
        if (range.startDate() == null || range.endDate() == null || range.startDate().isAfter(range.endDate())) {
            showAlert("Date Range Required", "Select a valid GST period before importing filed GSTR-3B summary.");
            return;
        }
        if (!YearMonth.from(range.startDate()).equals(YearMonth.from(range.endDate()))) {
            showAlert("Single Month Required", "Filed GSTR-3B summary is monthly. Select a date range within one calendar month.");
            return;
        }

        String taxPeriod = YearMonth.from(range.startDate()).toString();
        if (!ensurePeriodNotLocked(taxPeriod, "Filed return import (GSTR-3B)")) {
            return;
        }

        FileChooser fc = new FileChooser();
        fc.setTitle("Import Filed GSTR-3B Summary (CSV)");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = fc.showOpenDialog(reportsTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        TextInputDialog arnDialog = new TextInputDialog();
        arnDialog.setTitle("Filed GSTR-3B Import");
        arnDialog.setHeaderText("Optional ARN / Filing Reference");
        arnDialog.setContentText("ARN (optional):");
        Optional<String> arnInput = arnDialog.showAndWait();
        if (arnInput.isEmpty()) {
            return;
        }
        String arn = arnInput.get() != null ? arnInput.get().trim() : "";

        Integer userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null;

        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                List<List<String>> csv = readCsv(file);
                if (csv.isEmpty()) {
                    throw new IllegalArgumentException("CSV is empty.");
                }
                List<String> header = csv.get(0);
                Map<String, Integer> col = indexColumns(header);

                int idxTable = firstCol(col, List.of("table", "table_code", "tablecode", "code"));
                int idxTaxable = firstCol(col, List.of("taxable", "taxable_value", "taxablevalue"));
                int idxTax = firstCol(col, List.of("tax", "total_tax", "totaltax", "tax_amount"));
                int idxIgst = firstCol(col, List.of("igst"));
                int idxCgst = firstCol(col, List.of("cgst"));
                int idxSgst = firstCol(col, List.of("sgst"));

                if (idxTable < 0) {
                    throw new IllegalArgumentException("CSV must have a Table column (Table/Table_Code).");
                }

                ObjectNode root = JSON_MAPPER.createObjectNode();
                root.put("tax_period", taxPeriod);
                root.put("return_type", "GSTR3B");
                root.put("arn", arn);
                root.put("imported_at", LocalDateTime.now().toString());
                ObjectNode tables = JSON_MAPPER.createObjectNode();

                for (int i = 1; i < csv.size(); i++) {
                    List<String> row = csv.get(i);
                    String table = safeCell(row, idxTable).trim();
                    if (table.isBlank() || "REF".equalsIgnoreCase(table)) {
                        continue;
                    }
                    ObjectNode v = JSON_MAPPER.createObjectNode();
                    if (idxTaxable >= 0) v.put("taxable_value", normalizeNumberString(safeCell(row, idxTaxable)));
                    if (idxTax >= 0) v.put("total_tax", normalizeNumberString(safeCell(row, idxTax)));
                    if (idxIgst >= 0) v.put("igst", normalizeNumberString(safeCell(row, idxIgst)));
                    if (idxCgst >= 0) v.put("cgst", normalizeNumberString(safeCell(row, idxCgst)));
                    if (idxSgst >= 0) v.put("sgst", normalizeNumberString(safeCell(row, idxSgst)));
                    tables.set(table, v);
                }
                root.set("tables", tables);

                gstFiledReturnDAO.saveFiledReturn(
                        taxPeriod,
                        "GSTR3B",
                        arn,
                        LocalDateTime.now(),
                        "FILED",
                        root.toString(),
                        userId
                );
                gstFilingPeriodDAO.upsertPeriod(taxPeriod);
                gstFilingPeriodDAO.updateStatuses(taxPeriod, null, "FILED");
                return null;
            }

            @Override
            protected void succeeded() {
                refreshGstWorkspaceSummary();
                if (activeReport != null && "GSTR3B_FILED_VS_BOOKS".equalsIgnoreCase(activeReport.id())) {
                    generateReport();
                }
                showAlert("Import Successful", "Filed GSTR-3B summary imported for " + taxPeriod + ".");
            }

            @Override
            protected void failed() {
                logger.error("Failed to import filed GSTR-3B summary", getException());
                showAlert("Import Failed", "Could not import filed GSTR-3B summary: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    @FXML
    private void importGstr1AmendmentsCsv() {
        ReportRange range = captureSelectedRange();
        if (range.startDate() == null || range.endDate() == null || range.startDate().isAfter(range.endDate())) {
            showAlert("Date Range Required", "Select a valid GST period before importing GSTR-1 amendments.");
            return;
        }
        if (!YearMonth.from(range.startDate()).equals(YearMonth.from(range.endDate()))) {
            showAlert("Single Month Required", "GSTR-1 amendments are monthly. Select a date range within one calendar month.");
            return;
        }

        String taxPeriod = YearMonth.from(range.startDate()).toString();
        if (!ensurePeriodNotLocked(taxPeriod, "GSTR-1 amendments import")) {
            return;
        }

        List<String> sections = List.of("B2BA", "B2CLA", "B2CSA", "CDNRA", "CDNURA");
        ChoiceDialog<String> sectionDialog = new ChoiceDialog<>(sections.get(0), sections);
        sectionDialog.setTitle("Import GSTR-1 Amendments");
        sectionDialog.setHeaderText("Select amendment section");
        sectionDialog.setContentText("Section:");
        Optional<String> sectionSelected = sectionDialog.showAndWait();
        if (sectionSelected.isEmpty() || sectionSelected.get() == null || sectionSelected.get().isBlank()) {
            return;
        }
        String section = sectionSelected.get().trim().toUpperCase(Locale.ROOT);

        FileChooser fc = new FileChooser();
        fc.setTitle("Import GSTR-1 " + section + " (CSV)");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = fc.showOpenDialog(reportsTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        Integer userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null;
        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                List<List<String>> csv = readCsv(file);
                if (csv.isEmpty() || csv.size() < 2) {
                    throw new IllegalArgumentException("CSV has no data rows.");
                }
                List<String> header = csv.get(0);
                if (header == null || header.isEmpty()) {
                    throw new IllegalArgumentException("CSV header row is empty.");
                }

                List<String> payloads = new ArrayList<>();
                for (int i = 1; i < csv.size(); i++) {
                    List<String> row = csv.get(i);
                    if (row == null) {
                        continue;
                    }
                    boolean allBlank = row.stream().allMatch(v -> v == null || v.isBlank());
                    if (allBlank) {
                        continue;
                    }
                    ObjectNode payload = JSON_MAPPER.createObjectNode();
                    payload.put("tax_period", taxPeriod);
                    payload.put("section", section);
                    payload.put("source_filename", file.getName());
                    payload.put("imported_at", LocalDateTime.now().toString());
                    payload.putPOJO("columns", header);
                    List<String> values = new ArrayList<>();
                    for (int c = 0; c < header.size(); c++) {
                        values.add(safeCell(row, c));
                    }
                    payload.putPOJO("values", values);
                    payloads.add(payload.toString());
                }

                gstGstr1ManualRowDAO.replaceSectionRows(taxPeriod, section, payloads, userId);
                return null;
            }

            @Override
            protected void succeeded() {
                showAlert("Import Successful", "Imported " + section + " amendments for " + taxPeriod + ".");
            }

            @Override
            protected void failed() {
                logger.error("Failed to import GSTR-1 amendments", getException());
                showAlert("Import Failed", "Could not import GSTR-1 amendments: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    @FXML
    private void importGstr1OfflineToolSectionCsv() {
        ReportRange range = captureSelectedRange();
        if (range.startDate() == null || range.endDate() == null || range.startDate().isAfter(range.endDate())) {
            showAlert("Date Range Required", "Select a valid GST period before importing an offline-tool section.");
            return;
        }
        if (!YearMonth.from(range.startDate()).equals(YearMonth.from(range.endDate()))) {
            showAlert("Single Month Required", "Offline-tool sections are monthly. Select a date range within one calendar month.");
            return;
        }

        String taxPeriod = YearMonth.from(range.startDate()).toString();
        if (!ensurePeriodNotLocked(taxPeriod, "Offline-tool section import (GSTR-1)")) {
            return;
        }

        List<String> sections = List.of(
                "EXP", "EXPA",
                "AT", "ATA",
                "ATADJ", "ATADJA",
                "B2BA", "B2CLA", "B2CSA",
                "CDNRA", "CDNURA"
        );
        ChoiceDialog<String> sectionDialog = new ChoiceDialog<>(sections.get(0), sections);
        sectionDialog.setTitle("Import Offline Tool Section");
        sectionDialog.setHeaderText("Select GSTR-1 section to import");
        sectionDialog.setContentText("Section:");
        Optional<String> sectionSelected = sectionDialog.showAndWait();
        if (sectionSelected.isEmpty() || sectionSelected.get() == null || sectionSelected.get().isBlank()) {
            return;
        }
        String section = sectionSelected.get().trim().toUpperCase(Locale.ROOT);

        FileChooser fc = new FileChooser();
        fc.setTitle("Import GSTR-1 " + section + " (CSV)");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = fc.showOpenDialog(reportsTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        Integer userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null;
        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                List<List<String>> csv = readCsv(file);
                if (csv.isEmpty() || csv.size() < 2) {
                    throw new IllegalArgumentException("CSV has no data rows.");
                }
                List<String> header = csv.get(0);
                if (header == null || header.isEmpty()) {
                    throw new IllegalArgumentException("CSV header row is empty.");
                }

                List<String> payloads = new ArrayList<>();
                for (int i = 1; i < csv.size(); i++) {
                    List<String> row = csv.get(i);
                    if (row == null) {
                        continue;
                    }
                    boolean allBlank = row.stream().allMatch(v -> v == null || v.isBlank());
                    if (allBlank) {
                        continue;
                    }
                    ObjectNode payload = JSON_MAPPER.createObjectNode();
                    payload.put("tax_period", taxPeriod);
                    payload.put("section", section);
                    payload.put("source_filename", file.getName());
                    payload.put("imported_at", LocalDateTime.now().toString());
                    payload.putPOJO("columns", header);
                    List<String> values = new ArrayList<>();
                    for (int c = 0; c < header.size(); c++) {
                        values.add(safeCell(row, c));
                    }
                    payload.putPOJO("values", values);
                    payloads.add(payload.toString());
                }

                gstGstr1ManualRowDAO.replaceSectionRows(taxPeriod, section, payloads, userId);
                return null;
            }

            @Override
            protected void succeeded() {
                refreshGstWorkspaceSummary();
                showAlert("Import Successful", "Imported " + section + " rows for " + taxPeriod + ".");
            }

            @Override
            protected void failed() {
                logger.error("Failed to import offline-tool section {}", section, getException());
                showAlert("Import Failed", "Could not import offline-tool section: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    @FXML
    private void openImsWorkspace() {
        openTaxWorkspaceReport("IMS_REVIEW");
    }

    @FXML
    private void openGstr3bWorkspace() {
        GstFilingController.targetTabIndex = 2; // GSTR-3B Tab
        navigateToGstFiling();
    }

    @FXML
    private void openGstPeriodOverviewWorkspace() {
        navigateToGstFiling();
    }

    @FXML
    private void openTaxIntegrityWorkspace() {
        openTaxWorkspaceReport("taxIntegrity");
    }

    private void openTaxWorkspaceReport(String reportId) {
        ReportDefinition report = findReportById(reportId);
        if (report == null) {
            navigateToGstFiling();
            return;
        }
        if (categorySelector != null && !Objects.equals(categorySelector.getValue(), report.category())) {
            categorySelector.setValue(report.category());
        }
        if (reportSelector != null) {
            reportSelector.setValue(report);
        }
        generateReport();
    }

    /**
     * Navigate to the dedicated GST Filing module for reports that have been
     * consolidated there (GSTR-1, GSTR-3B, Reconciliation, HSN, etc.).
     */
    private void navigateToGstFiling() {
        try {
            javafx.scene.Node navBtn = reportsTable.getScene().lookup("#gstFilingNavBtn");
            if (navBtn instanceof Button) {
                ((Button) navBtn).fire();
            } else {
                showAlert("Navigation", "Please use the GST Filing module from the sidebar for this report.");
            }
        } catch (Exception e) {
            logger.warn("Unable to navigate to GST Filing module", e);
            showAlert("Navigation", "Please use the GST Filing module from the sidebar.");
        }
    }

    @FXML
    private void exportGstPortalUploadPack() {
        ReportRange range = captureSelectedRange();
        if (range.startDate() == null || range.endDate() == null || range.startDate().isAfter(range.endDate())) {
            showAlert("Date Range Required", "Select a valid GST period before exporting the portal upload pack.");
            return;
        }
        if (!YearMonth.from(range.startDate()).equals(YearMonth.from(range.endDate()))) {
            showAlert("Single Month Required", "Portal upload pack is monthly. Select a date range within one calendar month.");
            return;
        }
        final String taxPeriod = YearMonth.from(range.startDate()).toString();
        final Integer userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null;

        FileChooser fc = new FileChooser();
        fc.setTitle("Export GST Portal Upload Pack");
        fc.setInitialFileName("gst_portal_upload_pack_" + YearMonth.from(range.startDate()) + ".zip");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP Files", "*.zip"));
        File file = fc.showSaveDialog(reportsTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                List<GstCompliancePackExporter.CsvExport> exports = buildGstPortalUploadPack(range);
                String manifest = buildGstPortalPackManifest(range, exports);
                GstCompliancePackExporter.exportZip(file, manifest, exports);

                ObjectNode payload = JSON_MAPPER.createObjectNode();
                payload.put("tax_period", taxPeriod);
                payload.put("snapshot_type", "PORTAL_UPLOAD_PACK");
                payload.put("period_start", range.startDate().toString());
                payload.put("period_end", range.endDate().toString());
                payload.put("generated_at", LocalDateTime.now().toString());
                payload.put("target", file.getName());
                payload.put("file_count", exports.size());
                int totalRows = exports.stream().mapToInt(e -> e.rows() != null ? e.rows().size() : 0).sum();
                payload.put("total_rows", totalRows);

                // Snapshot + period status are the audit markers accountants expect.
                gstComplianceDAO.createFilingSnapshot(taxPeriod, "PORTAL_UPLOAD_PACK", payload.toString(), userId);
                gstFilingPeriodDAO.touchPortalPackExported(taxPeriod);
                return null;
            }

            @Override
            protected void succeeded() {
                showAlert("Success", "GST portal upload pack exported successfully.");
            }

            @Override
            protected void failed() {
                logger.error("Failed to export GST portal upload pack", getException());
                showAlert("Export Failed", "Could not export portal upload pack: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    @FXML
    private void exportGstr1OfflineToolPack() {
        ReportRange range = captureSelectedRange();
        if (range.startDate() == null || range.endDate() == null || range.startDate().isAfter(range.endDate())) {
            showAlert("Date Range Required", "Select a valid GST period before exporting the offline tool pack.");
            return;
        }
        if (!YearMonth.from(range.startDate()).equals(YearMonth.from(range.endDate()))) {
            showAlert("Single Month Required", "Offline tool pack is monthly. Select a date range within one calendar month.");
            return;
        }

        final String taxPeriod = YearMonth.from(range.startDate()).toString();
        final Integer userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null;

        FileChooser fc = new FileChooser();
        fc.setTitle("Export GSTR-1 Offline Tool Pack");
        fc.setInitialFileName("gstr1_offline_tool_pack_" + taxPeriod + ".zip");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP Files", "*.zip"));
        File file = fc.showSaveDialog(reportsTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                List<GstCompliancePackExporter.CsvExport> exports = buildGstr1OfflineToolPack(range);
                String manifest = buildGstr1OfflineToolManifest(range, exports);
                GstCompliancePackExporter.exportZip(file, manifest, exports);

                ObjectNode payload = JSON_MAPPER.createObjectNode();
                payload.put("tax_period", taxPeriod);
                payload.put("snapshot_type", "GSTR1_OFFLINE_TOOL_PACK");
                payload.put("period_start", range.startDate().toString());
                payload.put("period_end", range.endDate().toString());
                payload.put("generated_at", LocalDateTime.now().toString());
                payload.put("target", file.getName());
                payload.put("file_count", exports.size());
                int totalRows = exports.stream().mapToInt(e -> e.rows() != null ? e.rows().size() : 0).sum();
                payload.put("total_rows", totalRows);

                gstComplianceDAO.createFilingSnapshot(taxPeriod, "GSTR1_OFFLINE_TOOL_PACK", payload.toString(), userId);
                gstFilingPeriodDAO.touchPortalPackExported(taxPeriod);
                return null;
            }

            @Override
            protected void succeeded() {
                showAlert("Success", "GSTR-1 offline tool pack exported successfully.");
            }

            @Override
            protected void failed() {
                logger.error("Failed to export GSTR-1 offline tool pack", getException());
                showAlert("Export Failed", "Could not export offline tool pack: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }


    @FXML
    private void exportGstAccountantPack() {
        ReportRange range = captureSelectedRange();
        if (range.startDate() == null || range.endDate() == null || range.startDate().isAfter(range.endDate())) {
            showAlert("Date Range Required", "Select a valid GST period before exporting the accountant pack.");
            return;
        }
        final String taxPeriod = YearMonth.from(range.startDate()).toString();

        FileChooser fc = new FileChooser();
        fc.setTitle("Export GST Accountant Pack");
        fc.setInitialFileName("gst_accountant_pack_" + range.startDate() + "_" + range.endDate() + ".zip");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP Files", "*.zip"));
        File file = fc.showSaveDialog(reportsTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                List<GstCompliancePackExporter.CsvExport> exports = buildGstAccountantPack(range);
                int snapshotId = createMonthCloseSnapshot(range);
                String manifest = buildGstPackManifest(range, exports) + "\nSnapshot-ID: " + snapshotId + "\n";
                GstCompliancePackExporter.exportZip(file, manifest, exports);
                gstFilingPeriodDAO.touchAccountantPackExported(taxPeriod);
                return null;
            }

            @Override
            protected void succeeded() {
                showAlert("Success", "GST accountant pack exported successfully.");
                Platform.runLater(() -> {
                    if (confirm("Lock GST Period (Optional)", "Lock " + taxPeriod + " now? Recommended after accountant sign-off to prevent accidental edits.")) {
                        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
                            @Override
                            protected Void call() {
                                gstFilingPeriodDAO.setSnapshotLocked(taxPeriod, true);
                                return null;
                            }
                        });
                    }
                });
            }

            @Override
            protected void failed() {
                logger.error("Failed to export GST accountant pack", getException());
                showAlert("Export Failed", "Could not export GST accountant pack: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    private int createMonthCloseSnapshot(ReportRange range) throws Exception {
        LocalDate startDate = range.startDate();
        LocalDate endDate = range.endDate();
        String taxPeriod = YearMonth.from(startDate).toString();
        int outwardRows = taxReportDAO.getGSTR1ReportCount(startDate, endDate);
        int inwardInvoices = purchaseDAO.getInvoiceCount("", range.startDateTime(), range.endDateTime());
        int hsnRows = taxReportDAO.getHSNSummaryCount(startDate, endDate);
        int purchaseReconIssues = (int) extendedReportDAO.getPurchaseReconciliationReport(startDate, endDate).stream()
                .filter(row -> !"READY".equalsIgnoreCase(Objects.toString(row.get("status"), "")))
                .count();
        int issueRows = purchaseReconIssues + extendedReportDAO.getTaxIntegrityReport(startDate, endDate).size();
        int portal2bDocs = gstPortalImportDAO.countImportedPurchaseDocs(startDate, endDate);
        int imsDocs = gstPortalImportDAO.countImportedImsDocs(startDate, endDate);

        ObjectNode payload = JSON_MAPPER.createObjectNode();
        payload.put("tax_period", taxPeriod);
        payload.put("period_start", startDate.toString());
        payload.put("period_end", endDate.toString());
        payload.put("outward_rows", outwardRows);
        payload.put("inward_invoices", inwardInvoices);
        payload.put("hsn_rows", hsnRows);
        payload.put("issue_rows", issueRows);
        payload.put("portal_2b_docs", portal2bDocs);
        payload.put("ims_docs", imsDocs);

        Integer userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null;
        return gstComplianceDAO.createFilingSnapshot(taxPeriod, "MONTH_CLOSE", payload.toString(), userId);
    }

    @FXML
    private void exportToExcel() {
        if (activeReport == null) return;
        FileChooser fc = new FileChooser();
        fc.setTitle("Export CSV");
        fc.setInitialFileName(activeReport.id().toLowerCase() + "_" + LocalDate.now() + ".csv");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = fc.showSaveDialog(reportsTable.getScene().getWindow());
        if (file == null) return;

        final ReportDefinition report = activeReport;
        final boolean searchActive = searchField != null && searchField.getText() != null && !searchField.getText().isBlank();
        final ReportRange reportRange = captureReportRange();

        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                try (PrintWriter pw = new PrintWriter(file)) {
                    pw.println(reportsTable.getColumns().stream().map(c -> "\"" + c.getText() + "\"").collect(Collectors.joining(",")));
                    List<ObservableList<String>> rows = isPaginatedReport(report) && !searchActive
                            ? fetchAllPaginatedRows(report, reportRange)
                            : new ArrayList<>(getPrintableRows());
                    for (ObservableList<String> row : rows) {
                        pw.println(row.stream().map(c -> "\"" + (c != null ? c : "") + "\"").collect(Collectors.joining(",")));
                    }
                }
                return null;
            }
            @Override protected void succeeded() { showAlert("Success", "Report exported."); }
        });
    }

    private List<GstCompliancePackExporter.CsvExport> buildGstPortalUploadPack(ReportRange range) {
        // "Portal upload pack" aims for plain numbers + the extra GST columns (RCM, doc type, original invoice)
        // so an accountant can map these sheets into their offline-tool / portal upload workflow.
        List<GstCompliancePackExporter.CsvExport> exports = new ArrayList<>();
        String taxPeriod = YearMonth.from(range.startDate()).toString();

        List<Map<String, Object>> gstr1Rows = taxReportDAO.getGSTR1Report(range.startDate(), range.endDate());
        exports.add(buildCsvExport(
                "gstr1_b2b_portal.csv",
                List.of("GSTIN", "Recipient", "Invoice No", "Date", "POS", "Supply", "RCM", "Doc Type", "Invoice Type", "Rate%", "Taxable", "Tax", "Invoice Value"),
                mapGstr1B2bPortalRows(gstr1Rows)
        ));
        exports.add(buildCsvExport(
                "gstr1_b2cl_portal.csv",
                List.of("Invoice No", "Date", "POS", "Supply", "Rate%", "Taxable", "Tax", "Invoice Value"),
                mapGstr1B2clPortalRows(gstr1Rows)
        ));
        exports.add(buildCsvExport(
                "gstr1_b2cs_portal.csv",
                List.of("POS", "Supply", "Rate%", "Taxable", "Tax", "Total Value"),
                mapGstr1B2csPortalRows(gstr1Rows)
        ));
        exports.add(buildCsvExport(
                "gstr1_cdnr_portal.csv",
                List.of("GSTIN", "Recipient", "Credit Note No", "Date", "POS", "Supply", "RCM", "Doc Type", "Invoice Type", "Rate%", "Taxable", "Tax", "Note Value", "Orig Inv No", "Orig Inv Date"),
                mapGstr1CdnrPortalRows(gstr1Rows)
        ));
        exports.add(buildCsvExport(
                "gstr1_cdnur_portal.csv",
                List.of("Recipient", "Credit Note No", "Date", "POS", "Supply", "RCM", "Doc Type", "Invoice Type", "Rate%", "Taxable", "Tax", "Note Value", "Orig Inv No", "Orig Inv Date"),
                mapGstr1CdnurPortalRows(gstr1Rows)
        ));
        exports.add(buildCsvExport(
                "gstr1_nil_exempt_non_gst_portal.csv",
                List.of("Section", "POS", "Supply", "Docs", "Value"),
                mapGstr1NonTaxableSummaryForExport(gstr1Rows)
        ));
        exports.add(buildCsvExport(
                "gstr1_doc_summary_portal.csv",
                List.of("Document", "From", "To", "Total", "Cancelled", "Net Issued"),
                mapGstr1DocSummaryForExport(gstr1Rows)
        ));

        exports.add(buildCsvExport(
                "hsn_summary_portal.csv",
                List.of("Classification", "HSN", "Description", "Qty", "Taxable", "Tax", "Total"),
                mapHsnPortalRows(taxReportDAO.getHSNSummary(range.startDate(), range.endDate()))
        ));

        // Optional but useful: keep a section-level rollup for quick sanity checks.
        exports.add(buildCsvExport(
                "gstr1_section_summary_portal.csv",
                List.of("Section", "Supply", "Rate%", "Docs", "Taxable", "Tax", "Total"),
                mapGstr1SectionSummaryToReportData(gstr1Rows)
        ));

        exports.addAll(buildGstr1AmendmentExports(taxPeriod));

        return exports;
    }

    private List<GstCompliancePackExporter.CsvExport> buildGstr1AmendmentExports(String taxPeriod) {
        if (taxPeriod == null || taxPeriod.isBlank()) {
            return Collections.emptyList();
        }
        List<GstCompliancePackExporter.CsvExport> exports = new ArrayList<>();
        for (String sec : List.of("B2BA", "B2CLA", "B2CSA", "CDNRA", "CDNURA")) {
            List<Map<String, Object>> rows = gstGstr1ManualRowDAO.getSectionRows(taxPeriod, sec);
            if (rows == null || rows.isEmpty()) {
                continue;
            }

            // Payload format: { columns: [...], values: [...] }
            List<String> headers = null;
            List<List<String>> data = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                String payloadText = Objects.toString(r.get("payload_text"), "{}");
                try {
                    ObjectNode node = (ObjectNode) JSON_MAPPER.readTree(payloadText);
                    List<String> cols = new ArrayList<>();
                    if (node.has("columns") && node.get("columns").isArray()) {
                        for (JsonNode c : node.get("columns")) {
                            cols.add(c != null ? c.asText() : "");
                        }
                    }
                    List<String> vals = new ArrayList<>();
                    if (node.has("values") && node.get("values").isArray()) {
                        for (JsonNode v : node.get("values")) {
                            vals.add(v != null ? v.asText() : "");
                        }
                    }
                    if (headers == null && !cols.isEmpty()) {
                        headers = cols;
                    }
                    if (headers != null && vals.size() < headers.size()) {
                        // Pad to header length so CSV lines remain consistent
                        while (vals.size() < headers.size()) {
                            vals.add("");
                        }
                    }
                    if (headers != null) {
                        data.add(vals);
                    }
                } catch (Exception ignored) {
                    // Skip unreadable payload rows.
                }
            }

            if (headers == null || headers.isEmpty() || data.isEmpty()) {
                continue;
            }

            exports.add(new GstCompliancePackExporter.CsvExport(
                    "gstr1_" + sec.toLowerCase(Locale.ROOT) + "_manual.csv",
                    headers,
                    data
            ));
        }
        return exports;
    }

    private String buildGstPortalPackManifest(ReportRange range, List<GstCompliancePackExporter.CsvExport> exports) {
        String generatedBy = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getUsername() : "System";
        String period = YearMonth.from(range.startDate()).toString();
        StringBuilder manifest = new StringBuilder();
        manifest.append(com.saitech.pos.util.FeatureFlags.getBrandName()).append(" GST Portal Upload Pack").append(System.lineSeparator());
        manifest.append("Tax Period: ").append(period).append(System.lineSeparator());
        manifest.append("Period: ").append(range.startDate()).append(" to ").append(range.endDate()).append(System.lineSeparator());
        manifest.append("Generated At: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"))).append(System.lineSeparator());
        manifest.append("Generated By: ").append(generatedBy).append(System.lineSeparator());
        manifest.append(System.lineSeparator());
        manifest.append("Included Files").append(System.lineSeparator());
        for (GstCompliancePackExporter.CsvExport export : exports) {
            manifest.append("- ").append(export.fileName()).append(" : ").append(export.rows().size()).append(" rows").append(System.lineSeparator());
        }
        manifest.append(System.lineSeparator());
        manifest.append("Notes").append(System.lineSeparator());
        manifest.append("1) Amounts are exported as plain numbers (no currency symbols).").append(System.lineSeparator());
        manifest.append("2) POS is exported as State Name (State Code) where available.").append(System.lineSeparator());
        manifest.append("3) Validate GSTIN, POS, and HSN before uploading / sharing with accountant.").append(System.lineSeparator());
        manifest.append("4) Credit Notes include Original Invoice reference columns for CDNR/CDNUR.").append(System.lineSeparator());
        return manifest.toString();
    }

    private List<ObservableList<String>> mapGstr1B2bPortalRows(List<Map<String, Object>> list) {
        List<Map<String, Object>> rows = list.stream()
                .filter(r -> "B2B".equalsIgnoreCase(Objects.toString(r.get("section"), "")))
                .sorted(Comparator
                        .comparing((Map<String, Object> r) -> Objects.toString(r.get("gstin"), ""))
                        .thenComparing(r -> Objects.toString(r.get("invoice_date"), ""))
                        .thenComparing(r -> Objects.toString(r.get("invoice_no"), ""))
                        .thenComparing(r -> asBigDecimal(r.get("rate"))))
                .collect(Collectors.toList());

        List<ObservableList<String>> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            out.add(FXCollections.observableArrayList(
                    Objects.toString(row.get("gstin"), ""),
                    Objects.toString(row.get("recipient_name"), "-"),
                    Objects.toString(row.get("invoice_no"), "-"),
                    formatD(row.get("invoice_date")),
                    GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), "")),
                    Objects.toString(row.get("supply_nature"), "-"),
                    yesNo(row.get("reverse_charge")),
                    Objects.toString(row.get("document_type"), "INV"),
                    Objects.toString(row.get("invoice_type"), "REGULAR"),
                    plainRate(row.get("rate")),
                    plainNumber(row.get("taxable_value")),
                    plainNumber(row.get("total_tax")),
                    plainNumber(row.get("total_invoice_value"))
            ));
        }
        return out;
    }

    private List<ObservableList<String>> mapGstr1B2clPortalRows(List<Map<String, Object>> list) {
        List<Map<String, Object>> rows = list.stream()
                .filter(r -> "B2CL".equalsIgnoreCase(Objects.toString(r.get("section"), "")))
                .sorted(Comparator
                        .comparing((Map<String, Object> r) -> Objects.toString(r.get("invoice_date"), ""))
                        .thenComparing(r -> Objects.toString(r.get("invoice_no"), ""))
                        .thenComparing(r -> asBigDecimal(r.get("rate"))))
                .collect(Collectors.toList());

        List<ObservableList<String>> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            out.add(FXCollections.observableArrayList(
                    Objects.toString(row.get("invoice_no"), "-"),
                    formatD(row.get("invoice_date")),
                    GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), "")),
                    Objects.toString(row.get("supply_nature"), "-"),
                    plainRate(row.get("rate")),
                    plainNumber(row.get("taxable_value")),
                    plainNumber(row.get("total_tax")),
                    plainNumber(row.get("total_invoice_value"))
            ));
        }
        return out;
    }

    private List<ObservableList<String>> mapGstr1B2csPortalRows(List<Map<String, Object>> list) {
        List<Map<String, Object>> rows = list.stream()
                .filter(r -> "B2CS".equalsIgnoreCase(Objects.toString(r.get("section"), "")))
                .sorted(Comparator
                        .comparing((Map<String, Object> r) -> Objects.toString(r.get("pos_state_code"), ""))
                        .thenComparing(r -> Objects.toString(r.get("supply_nature"), ""))
                        .thenComparing(r -> asBigDecimal(r.get("rate"))))
                .collect(Collectors.toList());

        List<ObservableList<String>> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            out.add(FXCollections.observableArrayList(
                    GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), "")),
                    Objects.toString(row.get("supply_nature"), "-"),
                    plainRate(row.get("rate")),
                    plainNumber(row.get("taxable_value")),
                    plainNumber(row.get("total_tax")),
                    plainNumber(row.get("total_value"))
            ));
        }
        return out;
    }

    private List<ObservableList<String>> mapGstr1CdnrPortalRows(List<Map<String, Object>> list) {
        List<Map<String, Object>> rows = list.stream()
                .filter(r -> "CDNR".equalsIgnoreCase(Objects.toString(r.get("section"), "")))
                .sorted(Comparator
                        .comparing((Map<String, Object> r) -> Objects.toString(r.get("gstin"), ""))
                        .thenComparing(r -> Objects.toString(r.get("invoice_date"), ""))
                        .thenComparing(r -> Objects.toString(r.get("invoice_no"), "")))
                .collect(Collectors.toList());

        List<ObservableList<String>> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            out.add(FXCollections.observableArrayList(
                    Objects.toString(row.get("gstin"), ""),
                    Objects.toString(row.get("recipient_name"), "-"),
                    Objects.toString(row.get("invoice_no"), "-"),
                    formatD(row.get("invoice_date")),
                    GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), "")),
                    Objects.toString(row.get("supply_nature"), "-"),
                    yesNo(row.get("reverse_charge")),
                    Objects.toString(row.get("document_type"), "INV"),
                    Objects.toString(row.get("invoice_type"), "REGULAR"),
                    plainRate(row.get("rate")),
                    plainNumber(row.get("taxable_value")),
                    plainNumber(row.get("total_tax")),
                    plainNumber(row.get("total_value")),
                    Objects.toString(row.get("original_invoice_no"), ""),
                    formatD(row.get("original_invoice_date"))
            ));
        }
        return out;
    }

    private List<ObservableList<String>> mapGstr1CdnurPortalRows(List<Map<String, Object>> list) {
        List<Map<String, Object>> rows = list.stream()
                .filter(r -> "CDNUR".equalsIgnoreCase(Objects.toString(r.get("section"), "")))
                .sorted(Comparator
                        .comparing((Map<String, Object> r) -> Objects.toString(r.get("invoice_date"), ""))
                        .thenComparing(r -> Objects.toString(r.get("invoice_no"), "")))
                .collect(Collectors.toList());

        List<ObservableList<String>> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            out.add(FXCollections.observableArrayList(
                    Objects.toString(row.get("recipient_name"), "-"),
                    Objects.toString(row.get("invoice_no"), "-"),
                    formatD(row.get("invoice_date")),
                    GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), "")),
                    Objects.toString(row.get("supply_nature"), "-"),
                    yesNo(row.get("reverse_charge")),
                    Objects.toString(row.get("document_type"), "INV"),
                    Objects.toString(row.get("invoice_type"), "REGULAR"),
                    plainRate(row.get("rate")),
                    plainNumber(row.get("taxable_value")),
                    plainNumber(row.get("total_tax")),
                    plainNumber(row.get("total_value")),
                    Objects.toString(row.get("original_invoice_no"), ""),
                    formatD(row.get("original_invoice_date"))
            ));
        }
        return out;
    }

    private List<ObservableList<String>> mapHsnPortalRows(List<Map<String, Object>> list) {
        // Keep the portal pack numeric-safe (no commas/currency symbols).
        return list.stream()
                .map(m -> FXCollections.observableArrayList(
                        Objects.toString(m.get("classification"), "-"),
                        Objects.toString(m.get("hsn"), "-"),
                        Objects.toString(m.get("description"), "-"),
                        plainNumber(m.get("quantity")),
                        plainNumber(m.get("taxable_value")),
                        plainNumber(m.get("total_tax")),
                        plainNumber(m.get("total"))
                ))
                .collect(Collectors.toList());
    }

    private String yesNo(Object v) {
        if (v instanceof Boolean b) return b ? "Y" : "N";
        if (v instanceof Number n) return n.intValue() != 0 ? "Y" : "N";
        String s = Objects.toString(v, "").trim();
        if (s.equalsIgnoreCase("true") || s.equalsIgnoreCase("y") || s.equalsIgnoreCase("yes")) return "Y";
        if (s.equalsIgnoreCase("false") || s.equalsIgnoreCase("n") || s.equalsIgnoreCase("no")) return "N";
        return "N";
    }

    private String plainRate(Object v) {
        BigDecimal bd = asBigDecimal(v);
        if (bd.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        try {
            return bd.stripTrailingZeros().toPlainString();
        } catch (Exception ignored) {
            return Objects.toString(v, "0").trim();
        }
    }

    private static List<List<String>> readCsv(File file) throws IOException {
        String raw = Files.readString(file.toPath(), StandardCharsets.UTF_8);
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < raw.length() && raw.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cell.append(ch);
                }
                continue;
            }

            if (ch == '"') {
                inQuotes = true;
            } else if (ch == ',') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (ch == '\n') {
                row.add(cell.toString());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else if (ch == '\r') {
                // Ignore; handle CRLF by skipping \r and letting \n close the row.
            } else {
                cell.append(ch);
            }
        }

        if (inQuotes) {
            // Tolerate but do not crash; treat remaining as last cell.
            inQuotes = false;
        }

        if (!row.isEmpty() || cell.length() > 0) {
            row.add(cell.toString());
            rows.add(row);
        }

        // Trim UTF-8 BOM if present.
        if (!rows.isEmpty() && !rows.get(0).isEmpty()) {
            String first = rows.get(0).get(0);
            if (first != null && !first.isEmpty() && first.charAt(0) == '\uFEFF') {
                rows.get(0).set(0, first.substring(1));
            }
        }

        // Drop a final empty row (common when file ends with a newline).
        if (!rows.isEmpty()) {
            List<String> last = rows.get(rows.size() - 1);
            boolean allBlank = last.stream().allMatch(v -> v == null || v.isBlank());
            if (allBlank) {
                rows.remove(rows.size() - 1);
            }
        }

        return rows;
    }

    private static Map<String, Integer> indexColumns(List<String> header) {
        Map<String, Integer> out = new HashMap<>();
        if (header == null) {
            return out;
        }
        for (int i = 0; i < header.size(); i++) {
            String key = normalizeHeaderName(header.get(i));
            if (!key.isBlank() && !out.containsKey(key)) {
                out.put(key, i);
            }
        }
        return out;
    }

    private static int firstCol(Map<String, Integer> col, List<String> candidates) {
        if (col == null || candidates == null) {
            return -1;
        }
        for (String candidate : candidates) {
            String key = normalizeHeaderName(candidate);
            Integer idx = col.get(key);
            if (idx != null) {
                return idx;
            }
        }
        return -1;
    }

    private static String safeCell(List<String> row, int idx) {
        if (row == null || idx < 0 || idx >= row.size()) {
            return "";
        }
        String v = row.get(idx);
        return v == null ? "" : v;
    }

    private static String normalizeHeaderName(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        // Remove spaces, underscores, dashes etc so "Taxable Value" == "taxable_value"
        return s.replaceAll("[^a-z0-9]", "");
    }

    private static String normalizeNumberString(String raw) {
        if (raw == null) {
            return "0.00";
        }
        String s = raw.trim();
        if (s.isBlank()) {
            return "0.00";
        }

        boolean negative = false;
        if (s.startsWith("(") && s.endsWith(")")) {
            negative = true;
            s = s.substring(1, s.length() - 1).trim();
        }

        // Remove common currency markers and separators.
        s = s.replace("₹", "");
        s = s.replace("Rs.", "").replace("rs.", "");
        s = s.replace(",", "");
        s = s.replaceAll("\\s+", "");
        // Keep digits, minus and dot only.
        s = s.replaceAll("[^0-9.\\-]", "");

        if (s.isBlank() || "-".equals(s) || ".".equals(s)) {
            return "0.00";
        }

        try {
            BigDecimal bd = new BigDecimal(s);
            if (negative) {
                bd = bd.negate();
            }
            return bd.setScale(2, RoundingMode.HALF_UP).toPlainString();
        } catch (Exception ignored) {
            return "0.00";
        }
    }
    
    private String formatSmartDiff(BigDecimal diff, BigDecimal diffPct) {
        if (diff == null) return "0.00";
        String amt = formatAmount(diff);
        // Only show % if diff is material (> 1.0)
        if (diff.abs().compareTo(BigDecimal.ONE) > 0 && diffPct != null) {
            return amt + " (" + diffPct.setScale(1, RoundingMode.HALF_UP).toPlainString() + "%)";
        }
        return amt;
    }

    private List<GstCompliancePackExporter.CsvExport> buildGstAccountantPack(ReportRange range) {
        List<GstCompliancePackExporter.CsvExport> exports = new ArrayList<>();
        List<Map<String, Object>> gstr1Rows = taxReportDAO.getGSTR1Report(range.startDate(), range.endDate());
        exports.add(buildCsvExport("gstr1_outward.csv", List.of("Section", "Ref", "Date", "GSTIN/POS", "Recipient", "Supply", "Docs", "Taxable", "Rate%", "Tax", "Total"), mapGstr1ToReportData(gstr1Rows)));
        exports.add(buildCsvExport("gstr1_section_summary.csv", List.of("Section", "Supply", "Rate%", "Docs", "Taxable", "Tax", "Total"), mapGstr1SectionSummaryToReportData(gstr1Rows)));
        exports.add(buildCsvExport("gstr1_b2b.csv", List.of("GSTIN", "Recipient", "Invoice No", "Date", "POS", "Supply", "Rate%", "Taxable", "Tax", "Invoice Value"), mapGstr1SectionRowsForExport(gstr1Rows, "B2B")));
        exports.add(buildCsvExport("gstr1_b2cl.csv", List.of("Invoice No", "Date", "POS", "Supply", "Rate%", "Taxable", "Tax", "Invoice Value"), mapGstr1SectionRowsForExport(gstr1Rows, "B2CL")));
        exports.add(buildCsvExport("gstr1_b2cs.csv", List.of("POS", "Supply", "Rate%", "Docs", "Taxable", "Tax", "Total"), mapGstr1SectionRowsForExport(gstr1Rows, "B2CS")));
        exports.add(buildCsvExport("gstr1_cdnr.csv", List.of("GSTIN", "Recipient", "Credit Note No", "Date", "POS", "Supply", "Rate%", "Taxable", "Tax", "Note Value"), mapGstr1SectionRowsForExport(gstr1Rows, "CDNR")));
        exports.add(buildCsvExport("gstr1_cdnur.csv", List.of("Recipient", "Credit Note No", "Date", "POS", "Supply", "Rate%", "Taxable", "Tax", "Note Value"), mapGstr1SectionRowsForExport(gstr1Rows, "CDNUR")));
        exports.add(buildCsvExport("gstr1_nil_exempt_non_gst.csv", List.of("Section", "POS", "Supply", "Docs", "Value"), mapGstr1NonTaxableSummaryForExport(gstr1Rows)));
        exports.add(buildCsvExport("gstr1_doc_summary.csv", List.of("Document", "From", "To", "Total", "Cancelled", "Net Issued"), mapGstr1DocSummaryForExport(gstr1Rows)));

        exports.add(buildCsvExport("purchase_register_inward.csv", List.of("Inv No", "Vendor", "Taxable", "Tax", "Total"), mapPurchaseInwardToReportData(purchaseDAO.getInvoicesByDateRange(range.startDateTime(), range.endDateTime()))));
        List<Map<String, Object>> gstr2bRecs = extendedReportDAO.getPurchaseReconciliationReport(range.startDate(), range.endDate());
        exports.add(buildCsvExport("gstr2b_reconciliation.csv", List.of("Status", "Bucket", "Books Ref", "Supplier Inv", "Date", "Vendor", "GSTIN", "POS", "Taxable", "Tax", "Total", "Tax Diff", "Action"), mapGstr2ToReportData(gstr2bRecs)));
        exports.add(buildCsvExport("gstr2b_reconciliation_summary.csv", List.of("Status", "Bucket", "Docs", "Taxable", "Tax", "Total", "Note"), mapGstr2SummaryToReportData(gstr2bRecs)));
        exports.add(buildCsvExport("gstr2b_supplier_summary.csv", List.of("Supplier", "GSTIN", "Docs", "Review", "Ready", "Taxable", "Tax", "Total", "Top Issue"), mapGstr2SupplierSummaryToReportData(gstr2bRecs)));

        exports.add(buildCsvExport("gstr2b_portal_import.csv", List.of("Section", "Supplier GSTIN", "Supplier", "Doc Type", "Doc No", "Date", "POS", "RCM", "Taxable", "Tax", "Total", "ITC", "Tax Period"), mapPortalPurchaseDocsToReportData(gstPortalImportDAO.getImportedPurchaseDocs(range.startDate(), range.endDate()))));
        exports.add(buildCsvExport("ims_portal_import.csv", List.of("Action", "ITC", "Supplier", "GSTIN", "Doc No", "Date", "POS", "Taxable", "Tax", "Total", "Section", "Tax Period", "Note"), mapImsDocsToReportData(gstPortalImportDAO.getImportedImsDocs(range.startDate(), range.endDate()))));
        exports.add(buildCsvExport("gstr3b_draft_books.csv", List.of("Table", "Metric", "Taxable", "IGST", "CGST", "SGST", "Tax", "Note"), mapGstr3bDraftToReportData(extendedReportDAO.getGstr3bDraftBooksReport(range.startDate(), range.endDate()))));
        exports.add(buildCsvExport("gstr3b_tieout.csv", List.of("Metric", "Books", "Portal", "Delta", "Note"), mapGstr3bTieOutToReportData(extendedReportDAO.getGstr3bTieOutReport(range.startDate(), range.endDate()))));
        if (YearMonth.from(range.startDate()).equals(YearMonth.from(range.endDate()))) {
            Gstr1FiledVsBooksData filed1 = buildGstr1FiledVsBooksData(range.startDate(), range.endDate());
            if (filed1 != null && filed1.rows() != null && !filed1.rows().isEmpty()) {
                exports.add(buildCsvExport(
                        "gstr1_filed_vs_books.csv",
                        List.of("Section", "Books Docs", "Books Taxable", "Books Tax", "Filed Docs", "Filed Taxable", "Filed Tax", "Delta Taxable", "Delta Tax", "Note"),
                        filed1.rows()
                ));
            }
            Gstr3bFiledVsBooksData filedVsBooks = buildGstr3bFiledVsBooksData(range.startDate(), range.endDate());
            if (filedVsBooks != null && filedVsBooks.rows() != null && !filedVsBooks.rows().isEmpty()) {
                exports.add(buildCsvExport(
                        "gstr3b_filed_vs_books.csv",
                        List.of("Table", "Metric", "Books Taxable", "Books Tax", "Filed Taxable", "Filed Tax", "Delta Taxable", "Delta Tax", "Note"),
                        filedVsBooks.rows()
                ));
            }
        }

        exports.add(buildCsvExport("hsn_summary.csv", List.of("Classification", "HSN", "Description", "UQC", "Net Content", "Qty", "Taxable", "Tax", "Total"), mapHsnToReportData(taxReportDAO.getHSNSummary(range.startDate(), range.endDate()))));
        exports.add(buildCsvExport("hsn_inward.csv", List.of("HSN", "Description", "UQC", "Qty", "Taxable", "Tax", "Total"), mapHsnInwardToReportData(taxReportDAO.getHsnInwardSummary(range.startDate(), range.endDate()))));
        exports.add(buildCsvExport("tax_summary.csv", List.of("Slab%", "Taxable", "Tax Amt", "Total"), mapTaxSummaryToReportData(taxReportDAO.getGSTSummaryReport(range.startDate(), range.endDate()))));

        ReportDefinition taxIntegrityReport = findReportById("taxIntegrity");
        if (taxIntegrityReport != null && taxIntegrityReport.extendedMeta() != null) {
            ObservableList<ObservableList<String>> integrityRows = mapExtendedRecordsToData(
                    extendedReportDAO.getTaxIntegrityReport(range.startDate(), range.endDate()),
                    taxIntegrityReport.extendedMeta().columns());
            exports.add(buildCsvExport(
                    "tax_integrity_issues.csv",
                    Arrays.stream(taxIntegrityReport.extendedMeta().columns()).map(ReportColumn::title).collect(Collectors.toList()),
                    integrityRows));
        }
        return exports;
    }

    private List<GstCompliancePackExporter.CsvExport> buildGstr1OfflineToolPack(ReportRange range) {
        String taxPeriod = YearMonth.from(range.startDate()).toString();
        List<GstCompliancePackExporter.CsvExport> exports = new ArrayList<>();

        List<Map<String, Object>> gstr1Rows = taxReportDAO.getGSTR1Report(range.startDate(), range.endDate());
        exports.add(new GstCompliancePackExporter.CsvExport("b2b.csv", offlineB2bHeaders(), mapB2bOfflineRows(gstr1Rows)));
        exports.add(new GstCompliancePackExporter.CsvExport("b2cl.csv", offlineB2clHeaders(), mapB2clOfflineRows(gstr1Rows)));
        exports.add(new GstCompliancePackExporter.CsvExport("b2cs.csv", offlineB2csHeaders(), mapB2csOfflineRows(gstr1Rows)));
        exports.add(new GstCompliancePackExporter.CsvExport("cdnr.csv", offlineCdnrHeaders(), mapCdnrOfflineRows(gstr1Rows)));
        exports.add(new GstCompliancePackExporter.CsvExport("cdnur.csv", offlineCdnurHeaders(), mapCdnurOfflineRows(gstr1Rows)));

        // Manual/offline-tool sections: preserve the imported columns when available (better compatibility).
        exports.add(buildManualSectionCsvExport("exp.csv", taxPeriod, "EXP", offlineExpHeaders()));
        exports.add(buildManualSectionCsvExport("expa.csv", taxPeriod, "EXPA", offlineExpHeaders()));
        exports.add(buildManualSectionCsvExport("at.csv", taxPeriod, "AT", offlineAtHeaders()));
        exports.add(buildManualSectionCsvExport("ata.csv", taxPeriod, "ATA", offlineAtHeaders()));
        exports.add(buildManualSectionCsvExport("atadj.csv", taxPeriod, "ATADJ", offlineAtAdjHeaders()));
        exports.add(buildManualSectionCsvExport("atadja.csv", taxPeriod, "ATADJA", offlineAtAdjHeaders()));

        // Amendments: typically maintained via offline-tool/manual import (kept separate from books-calculated sections).
        exports.add(buildManualSectionCsvExport("b2ba.csv", taxPeriod, "B2BA", offlineB2bHeaders()));
        exports.add(buildManualSectionCsvExport("b2cla.csv", taxPeriod, "B2CLA", offlineB2clHeaders()));
        exports.add(buildManualSectionCsvExport("b2csa.csv", taxPeriod, "B2CSA", offlineB2csHeaders()));
        exports.add(buildManualSectionCsvExport("cdnra.csv", taxPeriod, "CDNRA", offlineCdnrHeaders()));
        exports.add(buildManualSectionCsvExport("cdnura.csv", taxPeriod, "CDNURA", offlineCdnurHeaders()));

        exports.add(new GstCompliancePackExporter.CsvExport("exemp.csv", offlineExempHeaders(), mapExempOfflineRows(range)));
        exports.add(new GstCompliancePackExporter.CsvExport("hsn.csv", offlineHsnHeaders(), mapHsnOfflineRows(taxReportDAO.getHSNSummary(range.startDate(), range.endDate()))));
        exports.add(new GstCompliancePackExporter.CsvExport("docs.csv", offlineDocsHeaders(), mapDocsOfflineRows(gstr1Rows)));

        return exports;
    }

    private String buildGstr1OfflineToolManifest(ReportRange range, List<GstCompliancePackExporter.CsvExport> exports) {
        String generatedBy = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getUsername() : "System";
        String period = YearMonth.from(range.startDate()).toString();
        StringBuilder manifest = new StringBuilder();
        manifest.append(com.saitech.pos.util.FeatureFlags.getBrandName()).append(" GSTR-1 Offline Tool Pack").append(System.lineSeparator());
        manifest.append("Tax Period: ").append(period).append(System.lineSeparator());
        manifest.append("Period: ").append(range.startDate()).append(" to ").append(range.endDate()).append(System.lineSeparator());
        manifest.append("Generated At: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"))).append(System.lineSeparator());
        manifest.append("Generated By: ").append(generatedBy).append(System.lineSeparator());
        manifest.append(System.lineSeparator());
        manifest.append("Included Files").append(System.lineSeparator());
        for (GstCompliancePackExporter.CsvExport export : exports) {
            manifest.append("- ").append(export.fileName()).append(" : ").append(export.rows().size()).append(" rows").append(System.lineSeparator());
        }
        manifest.append(System.lineSeparator());
        manifest.append("Notes").append(System.lineSeparator());
        manifest.append("1) Some offline-tool sheets (Exports, Advances, Amendments) may require additional fields not captured in retail POS.").append(System.lineSeparator());
        manifest.append("2) Use 'Import Offline Tool Section' for those sheets, then re-export to keep everything in one pack.").append(System.lineSeparator());
        return manifest.toString();
    }

    private List<String> offlineB2bHeaders() {
        return List.of(
                "GSTIN/UIN of Recipient",
                "Receiver Name",
                "Invoice Number",
                "Invoice date",
                "Invoice Value",
                "Place Of Supply",
                "Reverse Charge",
                "Applicable % of Tax Rate",
                "Invoice Type",
                "E-Commerce GSTIN",
                "Rate",
                "Taxable Value",
                "Cess Amount"
        );
    }

    private List<List<String>> mapB2bOfflineRows(List<Map<String, Object>> gstr1Rows) {
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> row : gstr1Rows) {
            if (!"B2B".equalsIgnoreCase(Objects.toString(row.get("section"), ""))) {
                continue;
            }
            out.add(List.of(
                    Objects.toString(row.get("gstin"), ""),
                    Objects.toString(row.get("recipient_name"), ""),
                    Objects.toString(row.get("invoice_no"), ""),
                    formatD(row.get("invoice_date")),
                    plainNumber(row.get("total_invoice_value")),
                    GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), "")),
                    yesNo(row.get("reverse_charge")),
                    "", // Applicable % of Tax Rate (not maintained in books)
                    offlineInvoiceType(Objects.toString(row.get("invoice_type"), "")),
                    "", // E-Commerce GSTIN
                    plainRate(row.get("rate")),
                    plainNumber(row.get("taxable_value")),
                    "0.00" // Cess not tracked
            ));
        }
        return out;
    }

    private List<String> offlineB2clHeaders() {
        return List.of(
                "Invoice Number",
                "Invoice date",
                "Invoice Value",
                "Place Of Supply",
                "Applicable % of Tax Rate",
                "Rate",
                "Taxable Value",
                "Cess Amount",
                "E-Commerce GSTIN"
        );
    }

    private List<List<String>> mapB2clOfflineRows(List<Map<String, Object>> gstr1Rows) {
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> row : gstr1Rows) {
            if (!"B2CL".equalsIgnoreCase(Objects.toString(row.get("section"), ""))) {
                continue;
            }
            out.add(List.of(
                    Objects.toString(row.get("invoice_no"), ""),
                    formatD(row.get("invoice_date")),
                    plainNumber(row.get("total_invoice_value")),
                    GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), "")),
                    "",
                    plainRate(row.get("rate")),
                    plainNumber(row.get("taxable_value")),
                    "0.00",
                    ""
            ));
        }
        return out;
    }

    private List<String> offlineB2csHeaders() {
        return List.of(
                "Type",
                "Place Of Supply",
                "Applicable % of Tax Rate",
                "Rate",
                "Taxable Value",
                "Cess Amount",
                "E-Commerce GSTIN"
        );
    }

    private List<List<String>> mapB2csOfflineRows(List<Map<String, Object>> gstr1Rows) {
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> row : gstr1Rows) {
            if (!"B2CS".equalsIgnoreCase(Objects.toString(row.get("section"), ""))) {
                continue;
            }
            out.add(List.of(
                    "OE",
                    GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), "")),
                    "",
                    plainRate(row.get("rate")),
                    plainNumber(row.get("taxable_value")),
                    "0.00",
                    ""
            ));
        }
        return out;
    }

    private List<String> offlineCdnrHeaders() {
        return List.of(
                "GSTIN/UIN of Recipient",
                "Receiver Name",
                "Note Number",
                "Note date",
                "Note Type",
                "Place Of Supply",
                "Reverse Charge",
                "Note Supply Type",
                "Note Value",
                "Applicable % of Tax Rate",
                "Rate",
                "Taxable Value",
                "Cess Amount"
        );
    }

    private List<List<String>> mapCdnrOfflineRows(List<Map<String, Object>> gstr1Rows) {
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> row : gstr1Rows) {
            if (!"CDNR".equalsIgnoreCase(Objects.toString(row.get("section"), ""))) {
                continue;
            }
            out.add(List.of(
                    Objects.toString(row.get("gstin"), ""),
                    Objects.toString(row.get("recipient_name"), ""),
                    Objects.toString(row.get("invoice_no"), ""),
                    formatD(row.get("invoice_date")),
                    "C",
                    GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), "")),
                    yesNo(row.get("reverse_charge")),
                    Objects.toString(row.get("supply_nature"), ""),
                    plainNumber(row.get("total_value")),
                    "",
                    plainRate(row.get("rate")),
                    plainNumber(row.get("taxable_value")),
                    "0.00"
            ));
        }
        return out;
    }

    private List<String> offlineCdnurHeaders() {
        return List.of(
                "UR Type",
                "Note Number",
                "Note date",
                "Note Type",
                "Place Of Supply",
                "Note Value",
                "Applicable % of Tax Rate",
                "Rate",
                "Taxable Value",
                "Cess Amount"
        );
    }

    private List<List<String>> mapCdnurOfflineRows(List<Map<String, Object>> gstr1Rows) {
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> row : gstr1Rows) {
            if (!"CDNUR".equalsIgnoreCase(Objects.toString(row.get("section"), ""))) {
                continue;
            }
            out.add(List.of(
                    "B2C",
                    Objects.toString(row.get("invoice_no"), ""),
                    formatD(row.get("invoice_date")),
                    "C",
                    GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), "")),
                    plainNumber(row.get("total_value")),
                    "",
                    plainRate(row.get("rate")),
                    plainNumber(row.get("taxable_value")),
                    "0.00"
            ));
        }
        return out;
    }

    private List<String> offlineExpHeaders() {
        return List.of(
                "Export Type",
                "Invoice Number",
                "Invoice date",
                "Invoice Value",
                "Port Code",
                "Shipping Bill Number",
                "Shipping Bill Date",
                "Rate",
                "Taxable Value"
        );
    }

    private List<String> offlineAtHeaders() {
        return List.of(
                "Place of Supply(POS)",
                "Applicable % of Tax Rate",
                "Rate",
                "Gross Advance Received",
                "Cess Amount"
        );
    }

    private List<String> offlineAtAdjHeaders() {
        return List.of(
                "Place of Supply(POS)",
                "Applicable % of Tax Rate",
                "Rate",
                "Gross Advance Adjusted",
                "Cess Amount"
        );
    }

    private record ManualSectionPayload(List<String> headers, List<List<String>> rows) {}

    private ManualSectionPayload loadManualSectionPayload(String taxPeriod, String section) {
        if (taxPeriod == null || taxPeriod.isBlank() || section == null || section.isBlank()) {
            return new ManualSectionPayload(Collections.emptyList(), Collections.emptyList());
        }
        List<Map<String, Object>> rows = gstGstr1ManualRowDAO.getSectionRows(taxPeriod, section.trim().toUpperCase(Locale.ROOT));
        if (rows == null || rows.isEmpty()) {
            return new ManualSectionPayload(Collections.emptyList(), Collections.emptyList());
        }

        List<String> headers = new ArrayList<>();
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            String payloadText = Objects.toString(r.get("payload_text"), "{}");
            try {
                JsonNode node = JSON_MAPPER.readTree(payloadText);
                if (headers.isEmpty() && node != null && node.has("columns") && node.get("columns").isArray()) {
                    List<String> cols = new ArrayList<>();
                    for (JsonNode c : node.get("columns")) {
                        cols.add(c != null ? c.asText() : "");
                    }
                    // Use non-empty columns only.
                    boolean anyNonBlank = cols.stream().anyMatch(v -> v != null && !v.isBlank());
                    if (anyNonBlank) {
                        headers.addAll(cols);
                    }
                }
                List<String> vals = new ArrayList<>();
                if (node != null && node.has("values") && node.get("values").isArray()) {
                    for (JsonNode v : node.get("values")) {
                        vals.add(v != null ? v.asText() : "");
                    }
                }
                if (vals.stream().allMatch(v -> v == null || v.isBlank())) {
                    continue;
                }
                out.add(vals);
            } catch (Exception ignored) {
            }
        }
        return new ManualSectionPayload(headers, out);
    }

    private GstCompliancePackExporter.CsvExport buildManualSectionCsvExport(String fileName,
                                                                           String taxPeriod,
                                                                           String section,
                                                                           List<String> fallbackHeaders) {
        ManualSectionPayload payload = loadManualSectionPayload(taxPeriod, section);
        List<String> headers = payload.headers() != null && !payload.headers().isEmpty()
                ? payload.headers()
                : (fallbackHeaders != null ? fallbackHeaders : Collections.emptyList());
        int expectedCols = headers != null ? headers.size() : 0;
        List<List<String>> rows = new ArrayList<>();
        if (payload.rows() != null) {
            for (List<String> r : payload.rows()) {
                List<String> vals = new ArrayList<>(r != null ? r : Collections.emptyList());
                if (expectedCols > 0) {
                    while (vals.size() < expectedCols) {
                        vals.add("");
                    }
                    if (vals.size() > expectedCols) {
                        vals = vals.subList(0, expectedCols);
                    }
                }
                rows.add(vals);
            }
        }
        return new GstCompliancePackExporter.CsvExport(fileName, headers, rows);
    }

    private List<List<String>> mapManualOfflineRows(String taxPeriod, String section, int expectedCols) {
        if (taxPeriod == null || taxPeriod.isBlank() || section == null || section.isBlank()) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> rows = gstGstr1ManualRowDAO.getSectionRows(taxPeriod, section.trim().toUpperCase(Locale.ROOT));
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            String payloadText = Objects.toString(r.get("payload_text"), "{}");
            try {
                ObjectNode node = (ObjectNode) JSON_MAPPER.readTree(payloadText);
                List<String> vals = new ArrayList<>();
                if (node.has("values") && node.get("values").isArray()) {
                    for (JsonNode v : node.get("values")) {
                        vals.add(v != null ? v.asText() : "");
                    }
                }
                while (vals.size() < expectedCols) {
                    vals.add("");
                }
                if (vals.size() > expectedCols) {
                    vals = vals.subList(0, expectedCols);
                }
                if (!vals.isEmpty()) {
                    out.add(vals);
                }
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    private List<String> offlineDocsHeaders() {
        return List.of(
                "Nature of Document",
                "Sr. No. From",
                "Sr. No. To",
                "Total Number",
                "Cancelled"
        );
    }

    private List<List<String>> mapDocsOfflineRows(List<Map<String, Object>> gstr1Rows) {
        List<ObservableList<String>> mapped = mapGstr1DocSummaryForExport(gstr1Rows);
        List<List<String>> out = new ArrayList<>();
        for (ObservableList<String> row : mapped) {
            if (row.size() < 6) {
                continue;
            }
            out.add(List.of(row.get(0), row.get(1), row.get(2), row.get(3), row.get(4)));
        }
        return out;
    }

    private List<String> offlineHsnHeaders() {
        return List.of(
                "HSN",
                "Description",
                "UQC",
                "Total Quantity",
                "Total Value",
                "Taxable Value",
                "Integrated Tax Amount",
                "Central Tax Amount",
                "State/UT Tax Amount",
                "Cess Amount"
        );
    }

    private List<List<String>> mapHsnOfflineRows(List<Map<String, Object>> list) {
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> row : list) {
            out.add(List.of(
                    Objects.toString(row.get("hsn"), ""),
                    Objects.toString(row.get("description"), ""),
                    Objects.toString(row.get("uqc"), "OTH"),
                    plainNumber(row.get("quantity")),
                    plainNumber(row.get("total")),
                    plainNumber(row.get("taxable_value")),
                    plainNumber(row.get("igst")),
                    plainNumber(row.get("cgst")),
                    plainNumber(row.get("sgst")),
                    "0.00"
            ));
        }
        return out;
    }

    private List<String> offlineExempHeaders() {
        return List.of(
                "Description",
                "Nil Rated Supplies",
                "Exempted (other than nil rated/non GST supply )",
                "Non-GST supplies"
        );
    }

    private List<List<String>> mapExempOfflineRows(ReportRange range) {
        Map<String, Map<String, BigDecimal>> bucket = new HashMap<>();
        for (Map<String, Object> r : taxReportDAO.getGstr1ExempSummary(range.startDate(), range.endDate())) {
            String nature = Objects.toString(r.get("supply_nature"), "").trim().toUpperCase(Locale.ROOT);
            String recip = Objects.toString(r.get("recipient_type"), "").trim().toUpperCase(Locale.ROOT);
            if (nature.isBlank() || recip.isBlank()) {
                continue;
            }
            bucket.computeIfAbsent(nature, k -> new HashMap<>()).put(recip + "_NIL", asBigDecimal(r.get("nil_value")));
            bucket.get(nature).put(recip + "_EXEMPT", asBigDecimal(r.get("exempt_value")));
            bucket.get(nature).put(recip + "_NON", asBigDecimal(r.get("non_gst_value")));
        }

        List<List<String>> out = new ArrayList<>();
        out.add(exempRow("Inter-State supplies to registered persons", bucket, "INTER", "REG"));
        out.add(exempRow("Inter-State supplies to unregistered persons", bucket, "INTER", "UNREG"));
        out.add(exempRow("Intra-State supplies to registered persons", bucket, "INTRA", "REG"));
        out.add(exempRow("Intra-State supplies to unregistered persons", bucket, "INTRA", "UNREG"));
        return out;
    }

    private List<String> exempRow(String label, Map<String, Map<String, BigDecimal>> bucket, String nature, String recip) {
        Map<String, BigDecimal> m = bucket.getOrDefault(nature, Map.of());
        BigDecimal nil = m.getOrDefault(recip + "_NIL", BigDecimal.ZERO);
        BigDecimal ex = m.getOrDefault(recip + "_EXEMPT", BigDecimal.ZERO);
        BigDecimal non = m.getOrDefault(recip + "_NON", BigDecimal.ZERO);
        return List.of(label, nil.setScale(2, RoundingMode.HALF_UP).toPlainString(), ex.setScale(2, RoundingMode.HALF_UP).toPlainString(), non.setScale(2, RoundingMode.HALF_UP).toPlainString());
    }

    private List<GstCompliancePackExporter.CsvExport> buildGstr1ManualOfflineExports(String taxPeriod) {
        if (taxPeriod == null || taxPeriod.isBlank()) {
            return Collections.emptyList();
        }
        List<GstCompliancePackExporter.CsvExport> exports = new ArrayList<>();
        List<String> knownSheets = List.of(
                "B2BA", "B2CLA", "B2CSA", "CDNRA", "CDNURA",
                "EXPA", "ATA", "ATADJA"
        );
        for (String sec : knownSheets) {
            GstCompliancePackExporter.CsvExport export = buildManualSectionExport(taxPeriod, sec, sec.toLowerCase(Locale.ROOT) + ".csv");
            if (export != null) {
                exports.add(export);
            }
        }
        return exports;
    }

    private GstCompliancePackExporter.CsvExport buildManualSectionExport(String taxPeriod, String section, String fileName) {
        List<Map<String, Object>> rows = gstGstr1ManualRowDAO.getSectionRows(taxPeriod, section);
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        List<String> headers = null;
        List<List<String>> data = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            String payloadText = Objects.toString(r.get("payload_text"), "{}");
            try {
                ObjectNode node = (ObjectNode) JSON_MAPPER.readTree(payloadText);
                List<String> cols = new ArrayList<>();
                if (node.has("columns") && node.get("columns").isArray()) {
                    for (JsonNode c : node.get("columns")) {
                        cols.add(c != null ? c.asText() : "");
                    }
                }
                List<String> vals = new ArrayList<>();
                if (node.has("values") && node.get("values").isArray()) {
                    for (JsonNode v : node.get("values")) {
                        vals.add(v != null ? v.asText() : "");
                    }
                }
                if (headers == null && !cols.isEmpty()) {
                    headers = cols;
                }
                if (headers != null && vals.size() < headers.size()) {
                    while (vals.size() < headers.size()) {
                        vals.add("");
                    }
                }
                if (headers != null) {
                    data.add(vals);
                }
            } catch (Exception ignored) {
            }
        }
        if (headers == null || headers.isEmpty() || data.isEmpty()) {
            return null;
        }
        return new GstCompliancePackExporter.CsvExport(fileName, headers, data);
    }

    private String offlineInvoiceType(String invoiceType) {
        String t = invoiceType == null ? "" : invoiceType.trim().toUpperCase(Locale.ROOT);
        return switch (t) {
            case "SEZWP" -> "SEZ supplies with payment";
            case "SEZWOP" -> "SEZ supplies without payment";
            case "DE" -> "Deemed Exp";
            case "EXPWP", "EXPWOP" -> "Export";
            default -> "Regular";
        };
    }

    private GstCompliancePackExporter.CsvExport buildCsvExport(String fileName, List<String> headers, List<ObservableList<String>> rows) {
        List<List<String>> normalizedRows = rows.stream()
                .map(row -> row.stream().map(cell -> cell != null ? cell : "").collect(Collectors.toList()))
                .collect(Collectors.toList());
        return new GstCompliancePackExporter.CsvExport(fileName, headers, normalizedRows);
    }

    private String buildGstPackManifest(ReportRange range, List<GstCompliancePackExporter.CsvExport> exports) {
        String generatedBy = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getUsername() : "System";
        StringBuilder manifest = new StringBuilder();
        manifest.append(com.saitech.pos.util.FeatureFlags.getBrandName()).append(" GST Accountant Pack").append(System.lineSeparator());
        manifest.append("Generated At: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"))).append(System.lineSeparator());
        manifest.append("Generated By: ").append(generatedBy).append(System.lineSeparator());
        manifest.append("Period: ").append(range.startDate()).append(" to ").append(range.endDate()).append(System.lineSeparator());
        manifest.append(System.lineSeparator());
        manifest.append("Included Files").append(System.lineSeparator());
        for (GstCompliancePackExporter.CsvExport export : exports) {
            manifest.append("- ").append(export.fileName()).append(" : ").append(export.rows().size()).append(" rows").append(System.lineSeparator());
        }
        manifest.append(System.lineSeparator());
        manifest.append("Purpose").append(System.lineSeparator());
        manifest.append("Use this pack for accountant review of outward supplies, inward purchase records, HSN disclosure, slab summary, and GST data-integrity exceptions.").append(System.lineSeparator());
        return manifest.toString();
    }

    @FXML
    private void printReport() {
        ObservableList<ObservableList<String>> printableRows = FXCollections.observableArrayList(getPrintableRows());
        if (printableRows.isEmpty()) { showAlert("No Data", "Generate report first."); return; }

        boolean searchActive = searchField != null && searchField.getText() != null && !searchField.getText().isBlank();
        if (isPaginatedReport(activeReport) && !searchActive) {
            printableRows.setAll(fetchAllPaginatedRows(activeReport, captureReportRange()));
        }

        ReportPrintDocument doc = new ReportPrintDocument(activeReport.title(), activeReport.description(), activeReport.workspace(), complianceValueLabel.getText(), complianceNoteLabel.getText(), selectedPeriodValueLabel.getText(), reportSummaryLabel.getText(), SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getUsername() : "System", LocalDateTime.now(), searchField != null ? searchField.getText() : null, reportsTable.getColumns().stream().map(TableColumn::getText).collect(Collectors.toList()), new ArrayList<>(printableRows));
        Node preview = PrinterUtil.createReportContent(doc);
        Stage s = new Stage();
        s.setTitle("Print Preview");
        s.initModality(Modality.WINDOW_MODAL);
        s.initOwner(reportsTable.getScene().getWindow());
        Button pBtn = new Button("Print");
        pBtn.setOnAction(e -> {
            PrinterUtil.printReport(doc, ok -> { if (ok) s.close(); });
        });
        
        Button cBtn = new Button("Close");
        cBtn.setOnAction(e -> s.close());

        VBox root = new VBox(10, new ScrollPane(preview), new HBox(10, pBtn, cBtn));
        s.setScene(UiUtil.createStyledScene(getClass(), root));
        s.show();
    }

    // --- Utilities ---

    private void setupSearchFilter() {
        searchField.textProperty().addListener((obs, oldV, newV) -> {
            currentPage = 0;
            if (newV == null || newV.isEmpty()) {
                filteredData.setAll(masterData);
            } else {
                String term = newV.toLowerCase();
                filteredData.setAll(masterData.stream().filter(row -> row.stream().anyMatch(cell -> cell != null && cell.toLowerCase().contains(term))).collect(Collectors.toList()));
            }
            renderCurrentPage();
        });
    }

    private void forceTableRefresh() {
        if (filteredData.isEmpty() && !masterData.isEmpty()) {
            filteredData.setAll(masterData);
        }
        refreshLocalPagination();
    }

    private void refreshLocalPagination() {
        currentPage = 0;
        renderCurrentPage();
        updateRecordMetrics(filteredData.size());
    }

    private void updateRecordMetrics(int count) {
        if (recordsValueLabel != null) recordsValueLabel.setText(String.valueOf(count));
        if (recordsCardValueLabel != null) recordsCardValueLabel.setText(String.valueOf(count));
        if (reportSummaryMetaLabel != null) {
            if (isPaginatedReport(activeReport)) {
                reportSummaryMetaLabel.setText("Showing " + currentData.size() + " of " + count + " records.");
            } else {
                reportSummaryMetaLabel.setText("Showing " + count + " records.");
            }
        }
    }

    private void setUIBusy(boolean busy) {
        if (generateReportBtn != null) {
            generateReportBtn.setDisable(busy);
            generateReportBtn.setText(busy ? "..." : "GENERATE");
        }
        if (categorySelector != null) categorySelector.setDisable(busy);
        if (reportSelector != null) reportSelector.setDisable(busy);
    }

    private void setDatePickersEnabled(boolean enabled) {
        if (startDatePicker != null) startDatePicker.setDisable(!enabled);
        if (endDatePicker != null) endDatePicker.setDisable(!enabled);
    }

    private void updateSelectedPeriodLabel() {
        if (startDatePicker == null || endDatePicker == null || selectedPeriodValueLabel == null) return;
        if (startDatePicker.getValue() == null || endDatePicker.getValue() == null) return;
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd MMM yyyy");
        selectedPeriodValueLabel.setText(startDatePicker.getValue().format(fmt) + " - " + endDatePicker.getValue().format(fmt));
    }

    private void setReportSummaryText(String text) {
        if (reportSummaryLabel != null) reportSummaryLabel.setText(text);
        if (toolbarReportSummaryLabel != null) toolbarReportSummaryLabel.setText(text);
    }

    @FXML private void applyTodayPreset() { if (startDatePicker != null) startDatePicker.setValue(LocalDate.now()); if (endDatePicker != null) endDatePicker.setValue(LocalDate.now()); }
    @FXML private void applyThisMonthPreset() { if (startDatePicker != null) startDatePicker.setValue(LocalDate.now().withDayOfMonth(1)); if (endDatePicker != null) endDatePicker.setValue(LocalDate.now()); }
    @FXML private void applyQuarterPreset() { LocalDate today = LocalDate.now(); int q = ((today.getMonthValue() - 1) / 3) * 3 + 1; if (startDatePicker != null) startDatePicker.setValue(LocalDate.of(today.getYear(), q, 1)); if (endDatePicker != null) endDatePicker.setValue(today); }

    private String formatAmount(Object v) { return String.format("Rs. %,.2f", (v instanceof BigDecimal) ? (BigDecimal) v : (v instanceof Number ? new BigDecimal(v.toString()) : BigDecimal.ZERO)); }
    private String formatQuantity(Object v) {
        if (v == null) return "0";
        if (v instanceof BigDecimal bd) {
            BigDecimal normalized = bd.stripTrailingZeros();
            return normalized.scale() <= 0 ? normalized.setScale(0).toPlainString() : normalized.toPlainString();
        }
        return v.toString();
    }
    private String formatD(Object v) {
        if (v instanceof LocalDate date) return date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        if (v instanceof LocalDateTime dateTime) return dateTime.toLocalDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        if (v instanceof Timestamp timestamp) return timestamp.toLocalDateTime().toLocalDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        if (v instanceof java.sql.Date sqlDate) return sqlDate.toLocalDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        return "-";
    }
    private String formatDT(Object v) {
        if (v instanceof LocalDateTime dateTime) return dateTime.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
        if (v instanceof Timestamp timestamp) return timestamp.toLocalDateTime().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
        if (v instanceof LocalDate date) return date.atStartOfDay().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
        if (v instanceof java.sql.Date sqlDate) return sqlDate.toLocalDate().atStartOfDay().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
        return "-";
    }
    private String buildSnapshotSummary(String payloadText) {
        if (payloadText == null || payloadText.isBlank()) {
            return "-";
        }
        try {
            ObjectNode node = (ObjectNode) JSON_MAPPER.readTree(payloadText);
            String taxPeriod = node.hasNonNull("tax_period") ? node.get("tax_period").asText() : "";
            int outward = node.hasNonNull("outward_rows") ? node.get("outward_rows").asInt() : 0;
            int inward = node.hasNonNull("inward_invoices") ? node.get("inward_invoices").asInt() : 0;
            int portal2b = node.hasNonNull("portal_2b_docs") ? node.get("portal_2b_docs").asInt() : 0;
            int ims = node.hasNonNull("ims_docs") ? node.get("ims_docs").asInt() : 0;
            int issues = node.hasNonNull("issue_rows") ? node.get("issue_rows").asInt() : 0;
            String prefix = taxPeriod.isBlank() ? "" : (taxPeriod + " | ");
            return prefix + "Outward " + outward + ", Inward " + inward + ", Portal2B " + portal2b + ", IMS " + ims + ", Issues " + issues;
        } catch (Exception ignored) {
            return payloadText.length() > 160 ? payloadText.substring(0, 160) : payloadText;
        }
    }
    private String formatPosStateCode(Object stateCode, Object filingPeriod) {
        String pos = stateCode != null ? stateCode.toString().trim() : "";
        if (!pos.isBlank()) {
            return "POS " + pos;
        }
        String period = filingPeriod != null ? filingPeriod.toString().trim() : "";
        return period.isBlank() ? "Review" : "Review (" + period + ")";
    }
    private String formatVal(Object v, ColumnType t) {
        if (v == null) return "-";
        return switch (t) {
            case DATE -> formatD(v);
            case DATETIME -> formatDT(v);
            case AMOUNT -> formatAmount(v);
            case QTY -> formatQuantity(v);
            case INTEGER -> v.toString();
            default -> v.toString();
        };
    }

    private void configureReportsViewport() {
        double tableHeight = (REPORT_ROW_HEIGHT * ROWS_PER_PAGE) + REPORT_TABLE_HEADER_HEIGHT + REPORT_TABLE_EXTRA_HEIGHT;
        reportsTable.setMinHeight(tableHeight);
        reportsTable.setPrefHeight(tableHeight);
    }

    private void pinActiveReportFilters(LocalDate startDate, LocalDate endDate) {
        activeReportFiltersPinned = true;
        activeStartDate = startDate;
        activeEndDate = endDate;
        startDateTime = startDate != null ? startDate.atStartOfDay() : null;
        endDateTime = endDate != null ? endDate.atTime(23, 59, 59) : null;
    }

    private ReportRange captureSelectedRange() {
        LocalDate startDate = startDatePicker != null ? startDatePicker.getValue() : null;
        LocalDate endDate = endDatePicker != null ? endDatePicker.getValue() : null;
        LocalDateTime selectedStart = startDate != null ? startDate.atStartOfDay() : null;
        LocalDateTime selectedEnd = endDate != null ? endDate.atTime(23, 59, 59) : null;
        return new ReportRange(startDate, endDate, selectedStart, selectedEnd);
    }

    private ReportRange captureReportRange() {
        LocalDate startDate = activeReportFiltersPinned ? activeStartDate : (startDatePicker != null ? startDatePicker.getValue() : null);
        LocalDate endDate = activeReportFiltersPinned ? activeEndDate : (endDatePicker != null ? endDatePicker.getValue() : null);
        LocalDateTime startDateTimeValue = activeReportFiltersPinned ? startDateTime : (startDate != null ? startDate.atStartOfDay() : null);
        LocalDateTime endDateTimeValue = activeReportFiltersPinned ? endDateTime : (endDate != null ? endDate.atTime(23, 59, 59) : null);
        return new ReportRange(startDate, endDate, startDateTimeValue, endDateTimeValue);
    }

    private void applyCurrentPageFilter() {
        if (searchField != null && searchField.getText() != null && !searchField.getText().isBlank()) {
            String term = searchField.getText().toLowerCase(Locale.ROOT);
            filteredData.setAll(masterData.stream().filter(row -> row.stream().anyMatch(cell -> cell != null && cell.toLowerCase(Locale.ROOT).contains(term))).collect(Collectors.toList()));
        } else {
            filteredData.setAll(masterData);
        }
        currentData.setAll(filteredData);
        reportsTable.setItems(currentData);
    }

    private ObservableList<ObservableList<String>> getPrintableRows() {
        if (filteredData != null && !filteredData.isEmpty()) return FXCollections.observableArrayList(filteredData);
        if (currentData != null && !currentData.isEmpty()) return FXCollections.observableArrayList(currentData);
        if (masterData != null && !masterData.isEmpty()) return FXCollections.observableArrayList(masterData);
        return FXCollections.observableArrayList();
    }

    private List<ObservableList<String>> fetchAllPaginatedRows(ReportDefinition report, ReportRange reportRange) {
        List<ObservableList<String>> rows = new ArrayList<>();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalRecordsCount / ROWS_PER_PAGE));
        for (int pageIdx = 0; pageIdx < totalPages; pageIdx++) {
            rows.addAll(fetchPageDataForExport(report, pageIdx, reportRange));
        }
        return rows;
    }

    private List<ObservableList<String>> fetchPageDataForExport(ReportDefinition report, int pageIdx, ReportRange reportRange) {
        if (report == null) return Collections.emptyList();

        int offset = pageIdx * ROWS_PER_PAGE;
        LocalDate sDate = reportRange.startDate();
        LocalDate eDate = reportRange.endDate();
        LocalDateTime sDT = reportRange.startDateTime();
        LocalDateTime eDT = reportRange.endDateTime();
        String id = report.id();

        if (id.equals("DAY_BOOK")) return mapInvoicesToReportData(saleDAO.getInvoicesPage("", sDT, eDT, offset, ROWS_PER_PAGE));
        if (id.equals("SALES_REGISTER")) return mapSalesInvoicesToReportData(saleDAO.getInvoicesPage("", sDT, eDT, offset, ROWS_PER_PAGE));
        if (id.equals("PURCHASE_REGISTER")) return mapPurchaseInvoicesToReportData(purchaseDAO.getPurchaseInvoicesPage("", sDT, eDT, offset, ROWS_PER_PAGE));
        if (id.equals("MOVEMENT_ANALYSIS")) return mapMovementToReportData(analyticsDAO.getMovementAnalysisPage(sDate, eDate, offset, ROWS_PER_PAGE));
        if (id.equals("RETURNS_REGISTER")) return mapGenericMapToReportData(analyticsDAO.getReturnsRegisterPage(sDate, eDate, offset, ROWS_PER_PAGE), new String[]{"no", "ref_invoice", "date", "type", "net", "reason"});
        if (id.equals("SCHEDULE_H1")) return mapGenericMapToReportData(h1RegisterDAO.getH1RecordsPage(sDT, eDT, offset, ROWS_PER_PAGE), new String[]{"invoice_date", "item_name", "batch_no", "net_content", "customer_name", "doctor_name", "quantity"});
        if (id.equals("NARCOTICS_REGISTER")) return mapGenericMapToReportData(h1RegisterDAO.getNarcoticsRecordsPage(sDT, eDT, offset, ROWS_PER_PAGE), new String[]{"dispensed_at", "item_name", "net_content", "quantity", "customer_name", "doctor_name", "doctor_registration_no"});
        if (id.equals("GSTR1")) return mapGstr1ToReportData(taxReportDAO.getGSTR1ReportPage(sDate, eDate, offset, ROWS_PER_PAGE));
        if (id.equals("HSN_SUMMARY")) return mapHsnToReportData(taxReportDAO.getHSNSummaryPage(sDate, eDate, offset, ROWS_PER_PAGE));
        if (id.equals("HSN_INWARD")) return mapHsnInwardToReportData(taxReportDAO.getHsnInwardSummaryPage(sDate, eDate, offset, ROWS_PER_PAGE));
        if (id.equals("PROFIT_LOSS")) return mapPlToReportData(analyticsDAO.getProfitLossPage(sDT, eDT, offset, ROWS_PER_PAGE));
        return Collections.emptyList();
    }

    private ReportDefinition findReportById(String reportId) {
        return allReports.stream()
                .filter(report -> report.id().equalsIgnoreCase(reportId))
                .findFirst()
                .orElse(null);
    }

    private void showAlert(String title, String content) {
        Platform.runLater(() -> {
            Alert a = new Alert(Alert.AlertType.INFORMATION, content);
            a.setTitle(title); a.setHeaderText(null);
            a.getDialogPane().setStyle("-fx-font-family: 'Inter';");
            a.showAndWait();
        });
    }

    private boolean confirm(String title, String content) {
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, content, ButtonType.OK, ButtonType.CANCEL);
        a.setTitle(title);
        a.setHeaderText(null);
        a.getDialogPane().setStyle("-fx-font-family: 'Inter';");
        Optional<ButtonType> result = a.showAndWait();
        return result.isPresent() && result.get() == ButtonType.OK;
    }

    private boolean isSnapshotLocked(String taxPeriod) {
        if (taxPeriod == null || taxPeriod.isBlank()) {
            return false;
        }
        Map<String, Object> period = gstFilingPeriodDAO.getPeriod(taxPeriod.trim());
        return period != null && Boolean.TRUE.equals(period.get("snapshot_locked"));
    }

    private boolean ensurePeriodNotLocked(String taxPeriod, String actionLabel) {
        if (!isSnapshotLocked(taxPeriod)) {
            return true;
        }
        showAlert("GST Period Locked", actionLabel + " is blocked because GST period " + taxPeriod + " is locked.");
        return false;
    }

    private void applyPurchaseReconOverride(ObservableList<String> row, GstReconciliationDAO.OverrideAction action) {
        if (row == null || action == null) {
            return;
        }
        if (activeReport == null || !"GSTR2".equalsIgnoreCase(activeReport.id())) {
            return;
        }
        ReportRowMetadata rowMeta = reportRowMeta.get(row);
        if (rowMeta == null) {
            showAlert("Unavailable", "This row cannot be overridden. Regenerate the report and try again.");
            return;
        }

        Map<String, Object> meta = rowMeta.extra();
        if (meta == null) {
             showAlert("Unavailable", "No metadata found for this row. Regenerate the report.");
             return;
        }

        String taxPeriod = Objects.toString(meta.get("filing_period"), "").trim();
        Integer purchaseId = rowMeta.id();
        Long portalDocId = null;
        
        Object portalIdObj = meta.get("portal_doc_id");
        if (portalIdObj instanceof Number n && n.longValue() > 0) {
            portalDocId = n.longValue();
        }
        String matchKey = Objects.toString(meta.get("match_key"), null);

        if (taxPeriod.isBlank()) {
            showAlert("Missing Tax Period", "This row does not have a tax period. Fix filing period and regenerate.");
            return;
        }
        if (!ensurePeriodNotLocked(taxPeriod, "Reconciliation override")) {
            return;
        }
        if (purchaseId == null && portalDocId == null && (matchKey == null || matchKey.isBlank())) {
            showAlert("Missing Reference", "This row does not have a stable reference key. Regenerate the report.");
            return;
        }

        String status;
        String bucket;
        switch (action) {
            case MARK_MATCHED -> { status = "READY"; bucket = "Matched (Manual)"; }
            case IGNORE -> { status = "READY"; bucket = "Ignored (Manual)"; }
            case SUPPLIER_FOLLOWUP -> { status = "REVIEW"; bucket = "Supplier Follow-up"; }
            case BOOKS_FIX_REQUIRED -> { status = "REVIEW"; bucket = "Books Fix Required"; }
            default -> { status = "REVIEW"; bucket = "Manual Review"; }
        }

        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("GST Reconciliation Override");
        dialog.setHeaderText(bucket);
        dialog.setContentText("Note (optional):");
        Optional<String> note = dialog.showAndWait();
        if (note.isEmpty()) {
            return;
        }
        String actionNote = note.get() != null ? note.get().trim() : null;
        final Integer purchaseIdFinal = purchaseId;
        final Long portalDocIdFinal = portalDocId;
        final String matchKeyFinal = matchKey;

        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                gstReconciliationDAO.saveOverride(
                        taxPeriod,
                        GstReconciliationDAO.ReconType.PURCHASE_2B,
                        purchaseIdFinal,
                        portalDocIdFinal,
                        matchKeyFinal,
                        status,
                        bucket,
                        action,
                        actionNote);
                return null;
            }

            @Override
            protected void succeeded() {
                refreshGstWorkspaceSummary();
                generateReport();
            }

            @Override
            protected void failed() {
                logger.error("Failed to save GST reconciliation override", getException());
                showAlert("Failed", "Could not save override: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    private void clearPurchaseReconOverride(ObservableList<String> row) {
        if (row == null) {
            return;
        }
        if (activeReport == null || !"GSTR2".equalsIgnoreCase(activeReport.id())) {
            return;
        }
        ReportRowMetadata rowMeta = reportRowMeta.get(row);
        if (rowMeta == null) {
            showAlert("Unavailable", "This row cannot be cleared. Regenerate the report and try again.");
            return;
        }
        Map<String, Object> meta = rowMeta.extra();
        if (meta == null) {
            showAlert("Unavailable", "This row cannot be cleared. Regenerate the report and try again.");
            return;
        }
        String taxPeriod = Objects.toString(meta.get("filing_period"), "").trim();
        Integer purchaseId = null;
        Long portalDocId = null;
        Object purchaseIdObj = meta.get("purchase_id");
        if (purchaseIdObj instanceof Number n && n.intValue() > 0) {
            purchaseId = n.intValue();
        }
        Object portalIdObj = meta.get("portal_doc_id");
        if (portalIdObj instanceof Number n && n.longValue() > 0) {
            portalDocId = n.longValue();
        }
        String matchKey = Objects.toString(meta.get("match_key"), null);
        final Integer purchaseIdFinal = purchaseId;
        final Long portalDocIdFinal = portalDocId;
        final String matchKeyFinal = matchKey;

        if (taxPeriod.isBlank()) {
            showAlert("Missing Tax Period", "This row does not have a tax period. Fix filing period and regenerate.");
            return;
        }
        if (!ensurePeriodNotLocked(taxPeriod, "Clear reconciliation override")) {
            return;
        }
        if (!confirm("Clear Override", "Remove the saved override for this reconciliation row?")) {
            return;
        }

        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                gstReconciliationDAO.clearOverride(
                        taxPeriod,
                        GstReconciliationDAO.ReconType.PURCHASE_2B,
                        purchaseIdFinal,
                        portalDocIdFinal,
                        matchKeyFinal);
                return null;
            }

            @Override
            protected void succeeded() {
                refreshGstWorkspaceSummary();
                generateReport();
            }

            @Override
            protected void failed() {
                logger.error("Failed to clear GST reconciliation override", getException());
                showAlert("Failed", "Could not clear override: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    private String resolveImsEffectiveAction(Map<String, Object> meta) {
        String overrideBucket = Objects.toString(meta.get("override_bucket"), "").trim();
        if (!overrideBucket.isBlank() && overrideBucket.toUpperCase(Locale.ROOT).startsWith("IMS:")) {
            return overrideBucket.substring(4).trim().toUpperCase(Locale.ROOT);
        }
        String ims = Objects.toString(meta.get("ims_action"), "").trim();
        return ims.isBlank() ? "" : ims.toUpperCase(Locale.ROOT);
    }

    private String formatImsEffectiveAction(Map<String, Object> meta) {
        String overrideBucket = Objects.toString(meta.get("override_bucket"), "").trim();
        if (!overrideBucket.isBlank() && overrideBucket.toUpperCase(Locale.ROOT).startsWith("IMS:")) {
            String action = overrideBucket.substring(4).trim();
            return action.isBlank() ? "LOCAL" : (action.toUpperCase(Locale.ROOT) + " (Local)");
        }
        String ims = Objects.toString(meta.get("ims_action"), "-").trim();
        return ims.isBlank() ? "-" : ims;
    }

    private String formatImsOverrideNote(Map<String, Object> meta) {
        String note = Objects.toString(meta.get("override_action_note"), "").trim();
        if (!note.isBlank()) {
            return note;
        }
        String actionType = Objects.toString(meta.get("override_action_type"), "").trim();
        return actionType.isBlank() ? "-" : ("Override: " + actionType);
    }

    private void applyImsLocalOverride(ObservableList<String> row, String localAction) {
        if (row == null || localAction == null || localAction.isBlank()) {
            return;
        }
        if (activeReport == null || !"IMS_REVIEW".equalsIgnoreCase(activeReport.id())) {
            return;
        }
        ReportRowMetadata rowMeta = reportRowMeta.get(row);
        if (rowMeta == null) {
            showAlert("Unavailable", "This row cannot be overridden. Regenerate the report and try again.");
            return;
        }
        Map<String, Object> meta = rowMeta.extra();
        if (meta == null) {
            showAlert("Unavailable", "This row cannot be overridden. Regenerate the report and try again.");
            return;
        }
        String taxPeriod = Objects.toString(meta.get("tax_period"), "").trim();
        long portalDocId = meta.get("portal_doc_id") instanceof Number n ? n.longValue() : 0L;
        if (taxPeriod.isBlank() || portalDocId <= 0) {
            showAlert("Missing Reference", "IMS override needs Tax Period and portal doc id present in the row. Re-import and regenerate.");
            return;
        }
        if (!ensurePeriodNotLocked(taxPeriod, "IMS override")) {
            return;
        }

        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("IMS Local Override");
        dialog.setHeaderText("IMS:" + localAction.toUpperCase(Locale.ROOT));
        dialog.setContentText("Note (optional):");
        Optional<String> note = dialog.showAndWait();
        if (note.isEmpty()) {
            return;
        }
        String actionNote = note.get() != null ? note.get().trim() : null;

        final String taxPeriodFinal = taxPeriod;
        final String bucketFinal = "IMS:" + localAction.toUpperCase(Locale.ROOT);
        final String statusFinal = "ACCEPTED".equalsIgnoreCase(localAction) ? "READY" : "REVIEW";
        final long portalDocIdFinal = portalDocId;

        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                gstReconciliationDAO.saveOverride(
                        taxPeriodFinal,
                        GstReconciliationDAO.ReconType.PURCHASE_IMS,
                        null,
                        portalDocIdFinal,
                        null,
                        statusFinal,
                        bucketFinal,
                        GstReconciliationDAO.OverrideAction.SET_IMS_ACTION,
                        actionNote);
                return null;
            }

            @Override
            protected void succeeded() {
                generateReport();
                refreshGstWorkspaceSummary();
            }

            @Override
            protected void failed() {
                logger.error("Failed to save IMS local override", getException());
                showAlert("Failed", "Could not save IMS override: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    private void clearImsLocalOverride(ObservableList<String> row) {
        if (row == null) {
            return;
        }
        if (activeReport == null || !"IMS_REVIEW".equalsIgnoreCase(activeReport.id())) {
            return;
        }
        ReportRowMetadata rowMeta = reportRowMeta.get(row);
        if (rowMeta == null) {
            showAlert("Unavailable", "This row cannot be cleared. Regenerate the report and try again.");
            return;
        }
        Map<String, Object> meta = rowMeta.extra();
        if (meta == null) {
            showAlert("Unavailable", "This row cannot be cleared. Regenerate the report and try again.");
            return;
        }
        String taxPeriod = Objects.toString(meta.get("tax_period"), "").trim();
        long portalDocId = meta.get("portal_doc_id") instanceof Number n ? n.longValue() : 0L;
        if (taxPeriod.isBlank() || portalDocId <= 0) {
            showAlert("Missing Reference", "IMS override clear needs Tax Period and portal doc id present in the row.");
            return;
        }
        if (!ensurePeriodNotLocked(taxPeriod, "Clear IMS override")) {
            return;
        }
        if (!confirm("Clear Override", "Remove the saved IMS override for this row?")) {
            return;
        }

        final String taxPeriodFinal = taxPeriod;
        final long portalDocIdFinal = portalDocId;
        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override
            protected Void call() throws Exception {
                gstReconciliationDAO.clearOverride(taxPeriodFinal, GstReconciliationDAO.ReconType.PURCHASE_IMS, null, portalDocIdFinal, null);
                return null;
            }

            @Override
            protected void succeeded() {
                generateReport();
                refreshGstWorkspaceSummary();
            }

            @Override
            protected void failed() {
                logger.error("Failed to clear IMS local override", getException());
                showAlert("Failed", "Could not clear IMS override: " + (getException() != null ? getException().getMessage() : "Unknown error"));
            }
        });
    }

    private String buildGstr1PartyKey(Map<String, Object> row) {
        String gstin = row.get("gstin") != null ? row.get("gstin").toString() : "";
        if (!gstin.isBlank() && !"URP".equalsIgnoreCase(gstin)) {
            return gstin;
        }
        String posStateCode = row.get("pos_state_code") != null ? row.get("pos_state_code").toString() : "";
        return posStateCode.isBlank() ? "-" : "Unregistered (" + posStateCode + ")";
    }
    private String formatBigDecimal(Object val) {
        if (val == null) return "0.00";
        if (val instanceof BigDecimal bd) return bd.setScale(2, RoundingMode.HALF_UP).toString();
        return val.toString();
    }

    private void drillDownToGstr1Section(String section) {
        if (section == null) return;
        categorySelector.setValue("Compliance");
        for (ReportDefinition r : allReports) {
            if ("Compliance".equalsIgnoreCase(r.category()) && section.equalsIgnoreCase(r.id())) {
                reportSelector.setValue(r);
                generateReport();
                break;
            }
        }
    }
}
