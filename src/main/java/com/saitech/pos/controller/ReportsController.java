package com.saitech.pos.controller;

import com.saitech.pos.dao.*;
import com.saitech.pos.model.*;
import com.saitech.pos.util.*;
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

import java.io.File;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.net.URL;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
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
    private static final double REPORT_ROW_HEIGHT = 36.0;
    private static final double REPORT_TABLE_HEADER_HEIGHT = 38.0;
    private static final double REPORT_TABLE_EXTRA_HEIGHT = 18.0;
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

    // --- State Variables ---
    private LocalDate activeStartDate;
    private LocalDate activeEndDate;
    private LocalDateTime startDateTime;
    private LocalDateTime endDateTime;
    private boolean activeReportFiltersPinned;
    private int totalRecordsCount = 0;
    private int currentPage = 0;
    private Map<String, BigDecimal> reportTotals = new HashMap<>();
    private final AtomicLong serverPageRequestVersion = new AtomicLong();
    private boolean reportGenerated = false;
    private List<ReportDefinition> allReports = new ArrayList<>();
    private ReportDefinition activeReport;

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

    public record ReportColumn(String title, String key, int width, ColumnType type) {}

    public enum ColumnType {
        TEXT, DATE, DATETIME, AMOUNT, QTY, INTEGER
    }

    private record ReportRange(LocalDate startDate, LocalDate endDate, LocalDateTime startDateTime, LocalDateTime endDateTime) {}

    private record PrintPreviewPayload(CompanySettings settings, ObservableList<ObservableList<String>> rows) {}

    // --- Initialization ---

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        startDatePicker.valueProperty().addListener((obs, oldVal, newVal) -> updateSelectedPeriodLabel());
        endDatePicker.valueProperty().addListener((obs, oldVal, newVal) -> updateSelectedPeriodLabel());
        applyQuarterPreset();

        // Enforce exactly 10 rows per page at a consistent height
        reportsTable.setFixedCellSize(REPORT_ROW_HEIGHT);
        reportsTable.setItems(currentData);
        // Fill the available horizontal space (better UX than leaving empty right-side gaps)
        reportsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        configureReportsViewport();

        initializeReportLibrary();
        setupSelectors();
        setupSearchFilter();

        // Default entry point
        loadDefaultCategory();
    }

    private void setupSelectors() {
        categorySelector.getItems().setAll("Sale", "Procurement", "Inventory", "Tax", "Compliance");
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
        
        // Standard Sale Reports
        allReports.add(new ReportDefinition("DAY_BOOK", "Day Book", "Daily billing and payment collection summary for reconciliation, cashier closing, and variance checks.", "Sale", "Operations workspace", "Open this during shift handover and daily closure.", false, false, null));
        allReports.add(new ReportDefinition("SALES_REGISTER", "Sales Register", "Invoice-level sales ledger for customer service, cashier review, and revenue analysis.", "Sale", "Operations workspace", "Use this for daily sales review, dispute handling, and payment checks.", false, false, null));
        allReports.add(new ReportDefinition("ITEM_PERFORMANCE", "Item Performance", "Item-wise sales and tax performance view to identify winners, laggards, and pricing patterns.", "Sale", "Operations workspace", "Use for assortment decisions and category level optimization.", false, false, null));
        allReports.add(new ReportDefinition("DOCTOR_INSIGHTS", "Doctor Insights", "Prescription trend view showing doctor-linked sales contribution and prescribing volume.", "Sale", "Operations workspace", "Useful for relationship tracking and clinical demand trends.", false, false, null));
        allReports.add(new ReportDefinition("PROFIT_LOSS", "Profit & Loss", "Period profitability snapshot based on sales, purchases, discounts, and estimated margin view.", "Sale", "Operations workspace", "Best used for owner review and margin health discussions.", false, false, null));
        allReports.add(new ReportDefinition("CREDIT_NOTES", "Credit Notes", "Sales return credit note register.", "Sale", "Operations workspace", "Track outstanding credit obligations.", false, false, null));

        // Standard Procurement Reports
        allReports.add(new ReportDefinition("PURCHASE_REGISTER", "Procurement Register", "Vendor invoice summary for stock intake review, payable checks, and procurement analysis.", "Procurement", "Operations workspace", "Useful for GRN verification, vendor follow-up, and procurement audits.", false, false, null));
        allReports.add(new ReportDefinition("RETURNS_REGISTER", "Returns Register", "Unified view of sales and purchase returns for disputes, stock correction, and audit traceability.", "Procurement", "Operations workspace", "Use during month-end reconciliation to reconcile reverse flows.", false, false, null));

        // Standard Inventory Reports
        allReports.add(new ReportDefinition("STOCK_VALUATION", "Stock Valuation", "Cost and MRP-based inventory valuation for working-capital and stock health review.", "Inventory", "Operations workspace", "Helps owners and managers understand locked inventory value.", false, true, null));
        allReports.add(new ReportDefinition("MOVEMENT_ANALYSIS", "Movement Analysis", "Fast, slow, and non-moving analysis to improve cash flow and reduce dead inventory.", "Inventory", "Operations workspace", "Review weekly to tighten buying decisions and shelf rotation.", false, false, null));
        allReports.add(new ReportDefinition("REORDER_ALERTS", "Reorder Alerts", "Low-stock monitoring report to prevent stock-outs on high-demand medicines.", "Inventory", "Operations workspace", "Review every morning before raising purchase orders.", false, true, null));
        allReports.add(new ReportDefinition("EXPIRY_MONITORING", "Expiry Monitoring", "Batch-level expiry risk report to prevent dead stock, regulatory exposure, and patient safety issues.", "Inventory", "Compliance workspace", "Prioritize expired and near-expiry batches during daily stock rounds.", false, true, null));

        // Standard Tax Reports
        allReports.add(new ReportDefinition("GSTR1", "GSTR-1", "Tax invoice wise outward supply summary for filing, review, and GST return reconciliation.", "Tax", "Compliance workspace", "Best used before GSTR-1 submission and monthly accountant review.", false, false, null));
        allReports.add(new ReportDefinition("GSTR2", "GSTR-2", "Input tax and purchase-side register to cross-check inward supply records and vendor compliance.", "Tax", "Compliance workspace", "Use this when validating purchase credits against vendor invoices.", false, false, null));
        allReports.add(new ReportDefinition("TAX_SUMMARY", "Tax Summary", "Consolidated GST slab level tax view for finance review and quick accounting validation.", "Tax", "Compliance workspace", "Useful for tax slab balancing before export to accounting teams.", false, false, null));
        allReports.add(new ReportDefinition("HSN_SUMMARY", "HSN Summary", "HSN-wise taxable value and tax breakup for statutory disclosures and auditor review.", "Tax", "Compliance workspace", "Review this before statutory filing and annual compliance audits.", false, false, null));

        // Standard Compliance Reports
        allReports.add(new ReportDefinition("NARCOTICS_REGISTER", "Narcotics Register", "Controlled-drug dispensing register with patient, batch, prescriber, and invoice references.", "Compliance", "Compliance workspace", "Keep this ready for inspector visits and controlled substance audits.", false, false, null));
        allReports.add(new ReportDefinition("SCHEDULE_H1", "Schedule H1 Register", "Prescription-linked Schedule H1 sales history with patient and doctor references.", "Compliance", "Compliance workspace", "Review before inspections and for mandatory medicine sale recordkeeping.", false, false, null));

        // Add Extended Reports from Catalog
        for (ExtendedReportMeta meta : getExtendedReportCatalog()) {
            String category = determineCategory(meta);
            allReports.add(new ReportDefinition(
                meta.key(), meta.title(), meta.description(), category, meta.workspace(), meta.hint(), true, meta.snapshot(), meta
            ));
        }
    }

    private String determineCategory(ExtendedReportMeta meta) {
        String key = meta.key().toLowerCase(Locale.ROOT);
        if (key.equals("stockregister") || key.equals("groupwisestockvalue") || key.equals("vendorwisestock")) return "Inventory";
        if (key.equals("customerledger")) return "Sale";
        if (key.equals("vendorledger")) return "Procurement";
        if (key.equals("hregister")) return "Compliance";
        if (key.contains("purchase") || key.contains("vendor") || key.contains("order") || key.contains("freeqty")) return "Procurement";
        if (key.contains("stock") || key.contains("inventory") || key.contains("expiry")) return "Inventory";
        if (key.contains("tax") || key.contains("gst")) return "Tax";
        if (key.contains("register") || key.contains("hregister")) return "Compliance";
        return "Sale";
    }

    private List<ExtendedReportMeta> getExtendedReportCatalog() {
        return List.of(
            new ExtendedReportMeta("salesSummary", "Sales Summary", "Day-wise sales rollup for revenue review, cashier reconciliation, and management reporting.", "Review daily topline before drilling into invoice-level sales.", "Operations workspace", "Business analytics", "Aggregated from posted sales invoices excluding cancelled bills.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 110, ColumnType.DATE), new ReportColumn("Invoices", "invoice_count", 90, ColumnType.INTEGER), new ReportColumn("Gross", "gross_amount", 120, ColumnType.AMOUNT), new ReportColumn("Discount", "discount_amount", 110, ColumnType.AMOUNT), new ReportColumn("Taxable", "taxable_amount", 110, ColumnType.AMOUNT), new ReportColumn("Tax", "tax_amount", 100, ColumnType.AMOUNT), new ReportColumn("Net Sales", "net_amount", 120, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("purchaseSummary", "Purchase Summary", "Day-wise inward supply rollup for procurement review and payable tracking.", "Use before vendor settlement and inward reconciliation.", "Operations workspace", "Procurement control", "Aggregated from posted purchase invoices.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 110, ColumnType.DATE), new ReportColumn("Invoices", "invoice_count", 90, ColumnType.INTEGER), new ReportColumn("Gross", "gross_amount", 120, ColumnType.AMOUNT), new ReportColumn("Discount", "discount_amount", 110, ColumnType.AMOUNT), new ReportColumn("Taxable", "taxable_amount", 110, ColumnType.AMOUNT), new ReportColumn("Tax", "tax_amount", 100, ColumnType.AMOUNT), new ReportColumn("Net Purchase", "net_amount", 120, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("stockRegister", "Stock Register", "Inventory movement ledger with inward, outward, and running balance by batch.", "Use during stock disputes, verification, and audit back-tracing.", "Operations workspace", "Inventory control", "Built from the inventory ledger for traceable movement reporting.", false, new ReportColumn[]{
                new ReportColumn("Date/Time", "txn_date", 150, ColumnType.DATETIME), new ReportColumn("Item", "item_name", 220, ColumnType.TEXT), new ReportColumn("Batch", "batch_no", 120, ColumnType.TEXT), new ReportColumn("Entry Type", "entry_type", 140, ColumnType.TEXT), new ReportColumn("Reference", "reference_no", 130, ColumnType.TEXT), new ReportColumn("In Qty", "in_qty", 90, ColumnType.QTY), new ReportColumn("Out Qty", "out_qty", 90, ColumnType.QTY), new ReportColumn("Balance Qty", "balance_qty", 100, ColumnType.QTY)
            }),
            new ExtendedReportMeta("customerLedger", "Customer Ledger", "Receivable ledger showing billed value, receipts, return credits, and running balance by customer.", "Use this for credit follow-up and customer statement printing.", "Operations workspace", "Receivables control", "Combines invoices, customer receipts, and sales-return credits into a running balance view.", false, new ReportColumn[]{
                new ReportColumn("Date/Time", "txn_date", 150, ColumnType.DATETIME), new ReportColumn("Customer", "customer_name", 200, ColumnType.TEXT), new ReportColumn("Entry Type", "entry_type", 140, ColumnType.TEXT), new ReportColumn("Reference", "reference_no", 130, ColumnType.TEXT), new ReportColumn("Debit", "debit", 100, ColumnType.AMOUNT), new ReportColumn("Credit", "credit", 100, ColumnType.AMOUNT), new ReportColumn("Balance", "running_balance", 110, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("vendorLedger", "Vendor Ledger", "Payables ledger showing purchase invoices, vendor payments, return credits, and running balance by vendor.", "Use this before settlement cycles and vendor statement review.", "Operations workspace", "Payables control", "Combines purchase invoices, vendor payments, and purchase-return credits into a running balance view.", false, new ReportColumn[]{
                new ReportColumn("Date/Time", "txn_date", 150, ColumnType.DATETIME), new ReportColumn("Vendor", "vendor_name", 200, ColumnType.TEXT), new ReportColumn("Entry Type", "entry_type", 150, ColumnType.TEXT), new ReportColumn("Reference", "reference_no", 130, ColumnType.TEXT), new ReportColumn("Debit", "debit", 100, ColumnType.AMOUNT), new ReportColumn("Credit", "credit", 100, ColumnType.AMOUNT), new ReportColumn("Balance", "running_balance", 110, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("itemWisePurchase", "Item Wise Purchase", "SKU-level inward purchase summary with quantity, free stock, rate, tax, and net value.", "Use this for buying analysis and vendor negotiation by item.", "Operations workspace", "Procurement analytics", "Built from purchase invoice line items.", false, new ReportColumn[]{
                new ReportColumn("Item", "item_name", 220, ColumnType.TEXT), new ReportColumn("Invoices", "invoice_count", 90, ColumnType.INTEGER), new ReportColumn("Purchased Qty", "purchased_qty", 110, ColumnType.QTY), new ReportColumn("Free Qty", "free_qty", 90, ColumnType.QTY), new ReportColumn("Avg Rate", "avg_rate", 100, ColumnType.AMOUNT), new ReportColumn("Tax %", "avg_tax_percent", 90, ColumnType.QTY), new ReportColumn("Net Value", "total_net", 120, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("salesReturnSummary", "Sales Return Summary", "Day-wise summary of sales returns, tax reversals, and credit availability.", "Use this for reverse-flow review and customer credit liability tracking.", "Operations workspace", "Returns control", "Derived from posted sales return documents.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 110, ColumnType.DATE), new ReportColumn("Returns", "return_count", 90, ColumnType.INTEGER), new ReportColumn("Total Amount", "total_amount", 120, ColumnType.AMOUNT), new ReportColumn("Tax Amount", "tax_amount", 110, ColumnType.AMOUNT), new ReportColumn("Net Amount", "net_amount", 110, ColumnType.AMOUNT), new ReportColumn("Credit Available", "redeemable_amount", 130, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("purchaseReturnSummary", "Purchase Return Summary", "Day-wise summary of purchase returns and debit note value.", "Use this while reconciling vendor claims and inward rejections.", "Operations workspace", "Returns control", "Derived from posted purchase return documents.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 110, ColumnType.DATE), new ReportColumn("Returns", "return_count", 90, ColumnType.INTEGER), new ReportColumn("Total Amount", "total_amount", 120, ColumnType.AMOUNT), new ReportColumn("Tax Amount", "tax_amount", 110, ColumnType.AMOUNT), new ReportColumn("Net Amount", "net_amount", 110, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("itemWiseSalesReturn", "Item Wise Sales Return", "SKU-level sales return summary for return-prone items and quality complaints.", "Use this to identify repeat return patterns by item.", "Operations workspace", "Returns analytics", "Built from sales return line items.", false, new ReportColumn[]{
                new ReportColumn("Item", "item_name", 220, ColumnType.TEXT), new ReportColumn("Returns", "return_count", 90, ColumnType.INTEGER), new ReportColumn("Returned Qty", "total_qty", 110, ColumnType.QTY), new ReportColumn("Avg Rate", "avg_rate", 100, ColumnType.AMOUNT), new ReportColumn("Net Value", "total_net", 120, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("itemWisePurchaseReturn", "Item Wise Purchase Return", "SKU-level purchase return summary for damaged, expired, or rejected inward stock.", "Use this with vendor follow-up and debit note analysis.", "Operations workspace", "Returns analytics", "Built from purchase return line items.", false, new ReportColumn[]{
                new ReportColumn("Item", "item_name", 220, ColumnType.TEXT), new ReportColumn("Returns", "return_count", 90, ColumnType.INTEGER), new ReportColumn("Returned Qty", "total_qty", 110, ColumnType.QTY), new ReportColumn("Avg Rate", "avg_rate", 100, ColumnType.AMOUNT), new ReportColumn("Net Value", "total_net", 120, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("freeQty", "Free Qty", "Invoice-level free quantity report for inward schemes and bonus packs.", "Use this when validating scheme benefits against vendor invoices.", "Operations workspace", "Procurement control", "Derived from purchase line items where free quantity is recorded.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 110, ColumnType.DATE), new ReportColumn("Invoice No", "invoice_no", 130, ColumnType.TEXT), new ReportColumn("Vendor", "vendor_name", 180, ColumnType.TEXT), new ReportColumn("Item", "item_name", 220, ColumnType.TEXT), new ReportColumn("Batch", "batch_no", 120, ColumnType.TEXT), new ReportColumn("Purchased Qty", "purchased_qty", 110, ColumnType.QTY), new ReportColumn("Free Qty", "free_qty", 90, ColumnType.QTY)
            }),
            new ExtendedReportMeta("groupwiseStockValue", "Groupwise Stock Value", "Snapshot valuation of current inventory grouped by item group.", "Use this to review locked capital by product group.", "Operations workspace", "Inventory analytics", "Snapshot based on current stock, cost, and MRP.", true, new ReportColumn[]{
                new ReportColumn("Group", "group_name", 200, ColumnType.TEXT), new ReportColumn("Items", "item_count", 90, ColumnType.INTEGER), new ReportColumn("Stock Qty", "stock_qty", 110, ColumnType.QTY), new ReportColumn("Cost Value", "cost_value", 120, ColumnType.AMOUNT), new ReportColumn("MRP Value", "mrp_value", 120, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("vendorwiseStock", "Vendorwise Stock", "Snapshot of on-hand stock lots with vendor ownership, quantity, and valuation.", "Use this for vendor-wise stock statements and inward dispute resolution.", "Operations workspace", "Inventory compliance", "Vendor attribution is exact for vendor-aware lots; ambiguous legacy stock remains unassigned.", true, new ReportColumn[]{
                new ReportColumn("Vendor", "vendor_name", 200, ColumnType.TEXT), new ReportColumn("Item", "item_name", 220, ColumnType.TEXT), new ReportColumn("Batch", "batch_no", 120, ColumnType.TEXT), new ReportColumn("Expiry", "expiry_date", 110, ColumnType.DATE), new ReportColumn("Stock Qty", "stock_qty", 100, ColumnType.QTY), new ReportColumn("Purchase Rate", "purchase_rate", 110, ColumnType.AMOUNT), new ReportColumn("MRP", "mrp", 100, ColumnType.AMOUNT), new ReportColumn("Cost Value", "cost_value", 120, ColumnType.AMOUNT), new ReportColumn("MRP Value", "mrp_value", 120, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("vendorWiseExpiryIssue", "Vendor Wise Expiry Issue", "Vendor-linked expiry issue register showing quantities, values, and credit note references.", "Use this while following up expiry claims and vendor credits.", "Operations workspace", "Expiry control", "Derived from recorded expiry return transactions.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 110, ColumnType.DATE), new ReportColumn("Vendor", "vendor_name", 180, ColumnType.TEXT), new ReportColumn("Item", "item_name", 220, ColumnType.TEXT), new ReportColumn("Batch", "batch_no", 120, ColumnType.TEXT), new ReportColumn("Qty", "quantity", 90, ColumnType.QTY), new ReportColumn("MRP", "mrp", 100, ColumnType.AMOUNT), new ReportColumn("Total Value", "total_value", 120, ColumnType.AMOUNT), new ReportColumn("Credit Note", "credit_note_no", 120, ColumnType.TEXT)
            }),
            new ExtendedReportMeta("purchaseOrderAdjustment", "Purchase Order Adjustment", "Open and fulfilled shortage-driven purchase order adjustments.", "Use this to reconcile ordered shortages against actual inward receipts.", "Operations workspace", "Procurement control", "Built from the shortage and PO fulfillment workflow.", false, new ReportColumn[]{
                new ReportColumn("Order Ref", "order_ref", 130, ColumnType.TEXT), new ReportColumn("Date", "report_date", 110, ColumnType.DATE), new ReportColumn("Item", "item_name", 220, ColumnType.TEXT), new ReportColumn("Vendor", "vendor_name", 180, ColumnType.TEXT), new ReportColumn("Requested", "requested_qty", 90, ColumnType.QTY), new ReportColumn("Fulfilled", "fulfilled_qty", 90, ColumnType.QTY), new ReportColumn("Pending", "pending_qty", 90, ColumnType.QTY), new ReportColumn("Status", "status", 110, ColumnType.TEXT), new ReportColumn("Purchase Invoice", "purchase_invoice_no", 130, ColumnType.TEXT)
            }),
            new ExtendedReportMeta("advanceOrderFulfillment", "Advance Order Fulfillment", "Advance-order procurement and conversion trail including receipt batches, expiry, and sale linkage.", "Use this to audit whether ordered medicine was procured, reserved, and finally billed against the customer order.", "Operations workspace", "Advance-order control", "Built from advance orders, shortage procurement, inward receipts, and final converted sales.", false, new ReportColumn[]{
                new ReportColumn("Order No", "order_no", 120, ColumnType.TEXT), new ReportColumn("Date", "report_date", 100, ColumnType.DATE), new ReportColumn("Customer", "customer_name", 160, ColumnType.TEXT), new ReportColumn("Item", "item_name", 200, ColumnType.TEXT), new ReportColumn("Vendor", "vendor_name", 160, ColumnType.TEXT), new ReportColumn("Ordered", "ordered_qty", 80, ColumnType.QTY), new ReportColumn("Reserved", "reserved_qty", 80, ColumnType.QTY), new ReportColumn("Received", "received_qty", 80, ColumnType.QTY), new ReportColumn("Batch", "batch_no", 100, ColumnType.TEXT), new ReportColumn("Expiry", "expiry_date", 100, ColumnType.DATE), new ReportColumn("Purchase Invoice", "purchase_invoice_no", 125, ColumnType.TEXT), new ReportColumn("Sale Invoice", "sale_invoice_no", 115, ColumnType.TEXT), new ReportColumn("Item Status", "item_status", 110, ColumnType.TEXT), new ReportColumn("Order Status", "order_status", 110, ColumnType.TEXT)
            }),
            new ExtendedReportMeta("taxIntegrity", "Tax Integrity", "Self-audit report to find tax drift, invoice mismatch, and missing tax maintenance.", "Run monthly before statutory review and accountant handoff.", "Compliance workspace", "Tax control", "Highlights data integrity issues; not a statutory filing output.", false, new ReportColumn[]{
                new ReportColumn("Issue Type", "issue_type", 160, ColumnType.TEXT), new ReportColumn("Reference", "reference_no", 130, ColumnType.TEXT), new ReportColumn("Date", "issue_date", 110, ColumnType.DATE), new ReportColumn("Detail", "detail", 320, ColumnType.TEXT), new ReportColumn("Expected", "expected_value", 110, ColumnType.AMOUNT), new ReportColumn("Actual", "actual_value", 110, ColumnType.AMOUNT)
            }),
            new ExtendedReportMeta("hRegister", "H Register", "Schedule H sales register for prescription drugs derived from schedule-tagged item sales.", "Use this where clients require an H register in addition to H1.", "Compliance workspace", "Prescription audit", "Operational Schedule H visibility built from tagged item sales.", false, new ReportColumn[]{
                new ReportColumn("Date", "report_date", 110, ColumnType.DATE), new ReportColumn("Invoice No", "invoice_no", 130, ColumnType.TEXT), new ReportColumn("Item", "item_name", 220, ColumnType.TEXT), new ReportColumn("Batch", "batch_no", 120, ColumnType.TEXT), new ReportColumn("Customer", "customer_name", 180, ColumnType.TEXT), new ReportColumn("Doctor", "doctor_name", 180, ColumnType.TEXT), new ReportColumn("Qty", "quantity", 90, ColumnType.QTY)
            })
        );
    }

    // --- Core Logic ---

    @FXML
    void switchReportView() {
        if (activeReport == null) return;

        serverPageRequestVersion.incrementAndGet();
        reportsTable.getColumns().clear();
        reportsTable.getItems().clear();
        masterData.clear();
        filteredData.clear();
        currentData.clear();
        reportGenerated = false;
        
        updateReportWorkspace(activeReport);

        boolean snapshot = activeReport.snapshot();
        setDatePickersEnabled(!snapshot);
        setReportSummaryText(snapshot ? "Snapshot report - click Generate to refresh." : "Ready to generate report");

        if (activeReport.isExtended()) {
            setupExtendedReportColumns(activeReport.extendedMeta());
        } else {
            setupStandardReportColumns(activeReport.id());
        }
    }

    private void updateReportWorkspace(ReportDefinition report) {
        if (activeReportValueLabel != null) activeReportValueLabel.setText(report.title());
        if (reportDescriptionLabel != null) reportDescriptionLabel.setText(report.description());
        if (reportContextLabel != null) reportContextLabel.setText(report.workspace());
        if (reportHintLabel != null) reportHintLabel.setText(report.hint());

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

    private void setupStandardReportColumns(String id) {
        switch (id) {
            case "DAY_BOOK" -> setupDayBookColumns();
            case "GSTR1" -> setupGstr1Columns();
            case "SALES_REGISTER" -> setupSalesColumns();
            case "EXPIRY_MONITORING" -> setupInventoryColumns();
            case "HSN_SUMMARY" -> setupHsnColumns();
            case "PURCHASE_REGISTER" -> setupPurchaseColumns();
            case "PROFIT_LOSS" -> setupProfitLossColumns();
            case "MOVEMENT_ANALYSIS" -> setupMovementColumns();
            case "DOCTOR_INSIGHTS" -> setupDoctorColumns();
            case "SCHEDULE_H1" -> setupH1Columns();
            case "NARCOTICS_REGISTER" -> setupNarcoticsColumns();
            case "ITEM_PERFORMANCE" -> setupItemWiseColumns();
            case "STOCK_VALUATION" -> setupStockValueColumns();
            case "GSTR2" -> setupGstr2Columns();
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
                showAlert("Date Range Required", "Please select both start and end dates.");
                return;
            }
            if (startDate.isAfter(endDate)) {
                showAlert("Invalid Date Range", "Start date cannot be after end date.");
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
                renderCurrentPage();
                reportsTable.setVisible(true);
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
            case "TAX_SUMMARY" -> generateTaxSummaryReport(startDate, endDate);
            case "CREDIT_NOTES" -> generateCreditNoteReport();
            case "REORDER_ALERTS" -> generateReorderReport();
        }
    }

    private void generateExtendedReport(ExtendedReportMeta meta, LocalDate sDate, LocalDate eDate, LocalDateTime sDT, LocalDateTime eDT) {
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
            case "vendorWiseExpiryIssue" -> extendedReportDAO.getVendorWiseExpiryIssue(sDate, eDate);
            case "purchaseOrderAdjustment" -> extendedReportDAO.getPurchaseOrderAdjustments(sDate, eDate);
            case "advanceOrderFulfillment" -> extendedReportDAO.getAdvanceOrderFulfillmentReport(sDate, eDate);
            case "stockRegister" -> extendedReportDAO.getStockRegister(sDate, eDate);
            case "customerLedger" -> extendedReportDAO.getCustomerLedger(sDate, eDate);
            case "vendorLedger" -> extendedReportDAO.getVendorLedger(sDate, eDate);
            case "taxIntegrity" -> extendedReportDAO.getTaxIntegrityReport(sDate, eDate);
            case "hRegister" -> extendedReportDAO.getScheduleHRegister(sDate, eDate);
            default -> Collections.emptyList();
        };

        ObservableList<ObservableList<String>> data = mapExtendedRecordsToData(records, meta.columns());
        Platform.runLater(() -> {
            masterData.setAll(data);
            filteredData.setAll(data);
            setReportSummaryText(String.format("%s | Rows: %d", meta.title(), records.size()));
        });
    }

    private void initializePaginatedReport(ReportDefinition report, LocalDate sDate, LocalDate eDate, LocalDateTime sDT, LocalDateTime eDT) {
        String id = report.id();
        if (id.equals("DAY_BOOK") || id.equals("SALES_REGISTER")) {
            totalRecordsCount = saleDAO.getInvoiceCount("", sDT, eDT);
            reportTotals = saleDAO.getInvoiceTotals("", sDT, eDT);
            Platform.runLater(() -> setReportSummaryText(String.format("Net Total: Rs. %,.2f | Invoices: %d", reportTotals.get("total_net"), totalRecordsCount)));
        } else if (id.equals("PURCHASE_REGISTER")) {
            totalRecordsCount = purchaseDAO.getInvoiceCount("", sDT, eDT);
            reportTotals = purchaseDAO.getPurchaseInvoiceTotals("", sDT, eDT);
            Platform.runLater(() -> setReportSummaryText(String.format("Net Total: Rs. %,.2f | Invoices: %d", reportTotals.get("total_net"), totalRecordsCount)));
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
        } else if (id.equals("PROFIT_LOSS")) {
            totalRecordsCount = analyticsDAO.getProfitLossCount(sDT, eDT);
        }
    }

    private boolean isPaginatedReport(ReportDefinition report) {
        if (report == null) return false;
        String id = report.id();
        return id.equals("DAY_BOOK") || id.equals("SALES_REGISTER") || id.equals("PURCHASE_REGISTER") || 
               id.equals("MOVEMENT_ANALYSIS") || id.equals("SCHEDULE_H1") || id.equals("NARCOTICS_REGISTER") || 
               id.equals("RETURNS_REGISTER") || id.equals("GSTR1") || id.equals("HSN_SUMMARY") || id.equals("PROFIT_LOSS");
    }

    // --- Column Helpers ---

    private void addColumn(String title, int index, int width) {
        addColumn(title, index, width, ColumnType.TEXT);
    }

    private void addColumn(String title, int index, int width, ColumnType type) {
        TableColumn<ObservableList<String>, String> col = new TableColumn<>(title);
        col.setMinWidth(width);
        col.setPrefWidth(width);
        col.setCellValueFactory(param -> {
            ObservableList<String> rowData = param.getValue();
            return new SimpleStringProperty((rowData != null && rowData.size() > index) ? rowData.get(index) : "");
        });
        
        col.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    if (isBadgeColumn(title)) {
                        setStyle(resolveBadgeStyle(item));
                        setAlignment(javafx.geometry.Pos.CENTER);
                    } else {
                        setStyle("");
                        if (type == ColumnType.AMOUNT || type == ColumnType.QTY || type == ColumnType.INTEGER) {
                            setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
                        } else if (type == ColumnType.DATE || type == ColumnType.DATETIME) {
                            setAlignment(javafx.geometry.Pos.CENTER);
                        } else {
                            setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                        }
                    }
                }
            }
        });
        reportsTable.getColumns().add(col);
    }

    private boolean isBadgeColumn(String title) {
        return List.of("Status", "Type", "PayMode", "Classification").stream().anyMatch(title::equalsIgnoreCase);
    }

    private String resolveBadgeStyle(String value) {
        String val = value.toUpperCase();
        if (val.contains("EXPIRED") || val.contains("RISK")) return "-fx-background-color: #fee2e2; -fx-text-fill: #991b1b; -fx-background-radius: 4; -fx-padding: 2 6;";
        if (val.contains("WARNING") || val.contains("CRITICAL")) return "-fx-background-color: #ffedd5; -fx-text-fill: #9a3412; -fx-background-radius: 4; -fx-padding: 2 6;";
        if (val.contains("SALE") || val.contains("CASH")) return "-fx-background-color: #dcfce7; -fx-text-fill: #166534; -fx-background-radius: 4; -fx-padding: 2 6;";
        return "-fx-background-color: #f3f4f6; -fx-text-fill: #374151; -fx-background-radius: 4; -fx-padding: 2 6;";
    }

    // --- Standard Column Setups ---

    private void setupDayBookColumns() {
        addColumn("Invoice No", 0, 120); addColumn("Date/Time", 1, 140, ColumnType.DATETIME); addColumn("Customer", 2, 150); addColumn("PayMode", 3, 100); addColumn("Tax", 4, 90, ColumnType.AMOUNT); addColumn("Total", 5, 120, ColumnType.AMOUNT);
    }
    private void setupGstr1Columns() {
        addColumn("Inv No", 0, 110); addColumn("Date", 1, 90, ColumnType.DATE); addColumn("GSTIN", 2, 120); addColumn("Taxable", 3, 100, ColumnType.AMOUNT); addColumn("Rate%", 4, 70, ColumnType.INTEGER); addColumn("CGST", 5, 80, ColumnType.AMOUNT); addColumn("SGST", 6, 80, ColumnType.AMOUNT); addColumn("Net", 7, 110, ColumnType.AMOUNT);
    }
    private void setupSalesColumns() {
        addColumn("Inv No", 0, 110); addColumn("Date", 1, 90, ColumnType.DATE); addColumn("Customer", 2, 130); addColumn("Phone", 3, 100); addColumn("Doctor", 4, 110); addColumn("Gross", 5, 90, ColumnType.AMOUNT); addColumn("Disc", 6, 80, ColumnType.AMOUNT); addColumn("Net", 7, 100, ColumnType.AMOUNT);
    }
    private void setupInventoryColumns() {
        addColumn("Med Name", 0, 200); addColumn("Batch", 1, 100); addColumn("Qty", 2, 60, ColumnType.QTY); addColumn("Expiry", 3, 90, ColumnType.DATE); addColumn("Value", 4, 100, ColumnType.AMOUNT); addColumn("Status", 5, 100);
    }
    private void setupHsnColumns() {
        addColumn("HSN", 0, 90); addColumn("Description", 1, 200); addColumn("Qty", 2, 70, ColumnType.QTY); addColumn("Taxable", 3, 100, ColumnType.AMOUNT); addColumn("Tax", 4, 90, ColumnType.AMOUNT); addColumn("Total", 5, 110, ColumnType.AMOUNT);
    }
    private void setupPurchaseColumns() {
        addColumn("Inv No", 0, 110); addColumn("Vendor", 1, 150); addColumn("Date", 2, 90, ColumnType.DATE); addColumn("Gross", 3, 100, ColumnType.AMOUNT); addColumn("Tax", 4, 90, ColumnType.AMOUNT); addColumn("Net", 5, 110, ColumnType.AMOUNT);
    }
    private void setupProfitLossColumns() {
        addColumn("Ref", 0, 120); addColumn("Type", 1, 80); addColumn("Date", 2, 100, ColumnType.DATE); addColumn("Rev", 3, 100, ColumnType.AMOUNT); addColumn("Cost", 4, 100, ColumnType.AMOUNT); addColumn("Profit", 5, 100, ColumnType.AMOUNT);
    }
    private void setupMovementColumns() {
        addColumn("Med Name", 0, 200); addColumn("Stock", 1, 80, ColumnType.QTY); addColumn("Sold", 2, 80, ColumnType.QTY); addColumn("AvgDaily", 3, 90, ColumnType.QTY); addColumn("Status", 4, 100);
    }
    private void setupDoctorColumns() {
        addColumn("Doctor", 0, 200); addColumn("RxCount", 1, 80, ColumnType.INTEGER); addColumn("Revenue", 2, 110, ColumnType.AMOUNT); addColumn("AvgRxVal", 3, 110, ColumnType.AMOUNT);
    }
    private void setupH1Columns() {
        addColumn("Date", 0, 90, ColumnType.DATETIME); addColumn("Med", 1, 180); addColumn("Batch", 2, 90); addColumn("Patient", 3, 130); addColumn("Doctor", 4, 130); addColumn("Qty", 5, 50, ColumnType.QTY);
    }
    private void setupNarcoticsColumns() {
        addColumn("Date", 0, 90, ColumnType.DATETIME); addColumn("Med", 1, 180); addColumn("Qty", 2, 50, ColumnType.QTY); addColumn("Patient", 3, 130); addColumn("Doctor", 4, 130); addColumn("RegNo", 5, 100);
    }
    private void setupItemWiseColumns() {
        addColumn("Item Name", 0, 220); addColumn("Qty", 1, 80, ColumnType.QTY); addColumn("AvgRate", 2, 90, ColumnType.AMOUNT); addColumn("Sales", 3, 110, ColumnType.AMOUNT); addColumn("Tax", 4, 90, ColumnType.AMOUNT);
    }
    private void setupStockValueColumns() {
        addColumn("Item Name", 0, 220); addColumn("Stock", 1, 80, ColumnType.QTY); addColumn("Rate", 2, 90, ColumnType.AMOUNT); addColumn("Value(Cost)", 3, 120, ColumnType.AMOUNT); addColumn("Value(MRP)", 4, 120, ColumnType.AMOUNT);
    }
    private void setupGstr2Columns() {
        addColumn("Inv No", 0, 110); addColumn("Vendor", 1, 150); addColumn("Taxable", 2, 100, ColumnType.AMOUNT); addColumn("Tax", 3, 90, ColumnType.AMOUNT); addColumn("Total", 4, 110, ColumnType.AMOUNT);
    }
    private void setupTaxSummaryColumns() {
        addColumn("Slab%", 0, 100, ColumnType.INTEGER); addColumn("Taxable", 1, 150, ColumnType.AMOUNT); addColumn("Tax Amt", 2, 150, ColumnType.AMOUNT); addColumn("Total", 3, 150, ColumnType.AMOUNT);
    }
    private void setupReturnColumns() {
        addColumn("Ret No", 0, 120); addColumn("Date", 1, 90, ColumnType.DATE); addColumn("Type", 2, 80); addColumn("Amount", 3, 110, ColumnType.AMOUNT); addColumn("Reason", 4, 200);
    }
    private void setupReturnHistoryColumns() {
        addColumn("Ret No", 0, 120); addColumn("Customer", 1, 180); addColumn("Amt", 2, 100, ColumnType.AMOUNT); addColumn("Status", 3, 100);
    }
    private void setupCreditNoteColumns() {
        addColumn("Ret No", 0, 130); 
        addColumn("Date", 1, 100, ColumnType.DATE);
        addColumn("Customer", 2, 160); 
        addColumn("Total Amt", 3, 110, ColumnType.AMOUNT); 
        addColumn("Available", 4, 110, ColumnType.AMOUNT); 
        addColumn("Status", 5, 100);
    }
    private void setupReorderColumns() {
        addColumn("Med Name", 0, 250); addColumn("Stock", 1, 100, ColumnType.QTY); addColumn("Min Level", 2, 100, ColumnType.QTY);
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
        Platform.runLater(() -> {
            masterData.setAll(data);
            filteredData.setAll(data);
            setReportSummaryText("Doctor Insights | Records: " + data.size());
        });
    }

    private void generateItemWiseReport(LocalDateTime sDT, LocalDateTime eDT) {
        List<Map<String, Object>> items = saleDAO.getItemWiseSalesSummary(sDT, eDT);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> i : items) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add((String) i.get("item_name"));
            row.add(formatQuantity(i.get("total_qty")));
            row.add(formatAmount(i.get("avg_rate")));
            row.add(formatAmount(i.get("total_net")));
            row.add(formatAmount(i.get("total_tax")));
            data.add(row);
        }
        Platform.runLater(() -> {
            masterData.setAll(data);
            filteredData.setAll(data);
            setReportSummaryText("Item Performance | Records: " + data.size());
        });
    }

    private void generateStockValueReport() {
        List<Item> items = itemDAO.getItemsForStockValuation();
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        BigDecimal totalCost = BigDecimal.ZERO;
        for (Item it : items) {
            if (it.getCurrentStock() <= 0) continue;
            BigDecimal purchaseRate = it.getPurchaseRate() != null ? it.getPurchaseRate() : BigDecimal.ZERO;
            BigDecimal mrp = it.getMrp() != null ? it.getMrp() : BigDecimal.ZERO;
            BigDecimal unitRatio = it.getUnitRatio() != null && it.getUnitRatio().compareTo(BigDecimal.ZERO) > 0
                    ? it.getUnitRatio()
                    : BigDecimal.ONE;
            BigDecimal stockQty = new BigDecimal(it.getCurrentStock());
            BigDecimal costVal = purchaseRate.multiply(stockQty).divide(unitRatio, 2, RoundingMode.HALF_UP);
            BigDecimal mrpVal = mrp.multiply(stockQty).divide(unitRatio, 2, RoundingMode.HALF_UP);
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(it.getName());
            row.add(String.valueOf(it.getCurrentStock()));
            row.add(formatAmount(purchaseRate));
            row.add(formatAmount(costVal));
            row.add(formatAmount(mrpVal));
            data.add(row);
            totalCost = totalCost.add(costVal);
        }
        final BigDecimal costTotal = totalCost;
        Platform.runLater(() -> {
            masterData.setAll(data);
            filteredData.setAll(data);
            setReportSummaryText("Total Stock Value (Cost): " + formatAmount(costTotal));
        });
    }

    private void generateExpiryReport() {
        List<ItemBatch> batches = itemDAO.getExpiringSoonBatches(90);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (ItemBatch b : batches) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(b.getItemName()); row.add(b.getBatchNo()); row.add(String.valueOf(b.getQuantity()));
            row.add(b.getExpiryDate().format(DateTimeFormatter.ofPattern("MM/yy")));
            row.add(formatAmount(b.getMrp().multiply(new BigDecimal(b.getQuantity()))));
            row.add(b.getExpiryDate().isBefore(LocalDate.now()) ? "EXPIRED" : "WARNING");
            data.add(row);
        }
        Platform.runLater(() -> masterData.setAll(data));
    }

    private void generateGstr2Report(LocalDateTime s, LocalDateTime e) {
        List<PurchaseInvoice> invs = purchaseDAO.getInvoicesByDateRange(s, e);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (PurchaseInvoice i : invs) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(i.getInvoiceNo()); row.add(i.getVendorName());
            row.add(formatAmount(i.getTotalAmount().subtract(i.getTaxAmount())));
            row.add(formatAmount(i.getTaxAmount())); row.add(formatAmount(i.getNetAmount()));
            data.add(row);
        }
        Platform.runLater(() -> {
            masterData.setAll(data);
            filteredData.setAll(data);
            setReportSummaryText("GSTR-2 Summary | Invoices: " + data.size());
        });
    }

    private void generateTaxSummaryReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> recs = analyticsDAO.getTaxWiseSalesSummary(s, e);
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> r : recs) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(r.get("tax_percent").toString() + "%");
            row.add(formatAmount(r.get("taxable_value")));
            row.add(formatAmount(r.get("tax_amount")));
            row.add(formatAmount(r.get("total")));
            data.add(row);
        }
        Platform.runLater(() -> {
            masterData.setAll(data);
            filteredData.setAll(data);
            setReportSummaryText("Tax Summary | Slabs: " + data.size());
        });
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
        Platform.runLater(() -> {
            masterData.setAll(data);
            filteredData.setAll(data);
            setReportSummaryText("Credit Note History | Total Records: " + data.size());
        });
    }

    private void generateReorderReport() {
        List<Map<String, Object>> items = analyticsDAO.getReorderList();
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> i : items) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add((String) i.get("name")); row.add(i.get("stock").toString()); row.add(i.get("reorder_level").toString());
            data.add(row);
        }
        Platform.runLater(() -> {
            masterData.setAll(data);
            filteredData.setAll(data);
            setReportSummaryText("Reorder Alerts | Items: " + data.size());
        });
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
        
        Platform.runLater(() -> {
            paginationLabel.setText(String.format("Showing %d-%d of %d items", from, to, total));
            prevPageBtn.setDisable(currentPage == 0);
            int maxPage = (int) Math.ceil((double) total / ROWS_PER_PAGE) - 1;
            nextPageBtn.setDisable(currentPage >= maxPage || total == 0);
        });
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
                if (id.equals("PURCHASE_REGISTER")) return mapPurchaseInvoicesToReportData(purchaseDAO.getPurchaseInvoicesPage("", sDT, eDT, offset, ROWS_PER_PAGE));
                if (id.equals("MOVEMENT_ANALYSIS")) return mapMovementToReportData(analyticsDAO.getMovementAnalysisPage(sD, eD, offset, ROWS_PER_PAGE));
                if (id.equals("RETURNS_REGISTER")) return mapGenericMapToReportData(analyticsDAO.getReturnsRegisterPage(sD, eD, offset, ROWS_PER_PAGE), new String[]{"no", "date", "type", "net", "reason"});
                if (id.equals("SCHEDULE_H1")) return mapGenericMapToReportData(h1RegisterDAO.getH1RecordsPage(sDT, eDT, offset, ROWS_PER_PAGE), new String[]{"invoice_date", "item_name", "batch_no", "customer_name", "doctor_name", "quantity"});
                if (id.equals("NARCOTICS_REGISTER")) return mapGenericMapToReportData(h1RegisterDAO.getNarcoticsRecordsPage(sDT, eDT, offset, ROWS_PER_PAGE), new String[]{"dispensed_at", "item_name", "quantity", "customer_name", "doctor_name", "doctor_registration_no"});
                if (id.equals("GSTR1")) return mapGstr1ToReportData(taxReportDAO.getGSTR1ReportPage(sD, eD, offset, ROWS_PER_PAGE));
                if (id.equals("HSN_SUMMARY")) return mapHsnToReportData(taxReportDAO.getHSNSummaryPage(sD, eD, offset, ROWS_PER_PAGE));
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
        return invs.stream().map(i -> FXCollections.observableArrayList(i.getInvoiceNo(), formatDT(i.getInvoiceDate()), i.getCustomerName(), i.getPaymentSummary(), formatAmount(i.getTaxAmount()), formatAmount(i.getNetAmount()))).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapSalesInvoicesToReportData(List<SaleInvoice> invs) {
        return invs.stream().map(i -> FXCollections.observableArrayList(i.getInvoiceNo(), formatD(i.getInvoiceDate()), i.getCustomerName(), i.getCustomerPhone(), i.getDoctorName(), formatAmount(i.getTotalAmount()), formatAmount(i.getDiscountAmount()), formatAmount(i.getNetAmount()))).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapPurchaseInvoicesToReportData(List<PurchaseInvoice> invs) {
        return invs.stream().map(i -> FXCollections.observableArrayList(i.getInvoiceNo(), i.getVendorName(), formatD(i.getInvoiceDate()), formatAmount(i.getTotalAmount()), formatAmount(i.getTaxAmount()), formatAmount(i.getNetAmount()))).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapMovementToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList((String) m.get("name"), m.get("stock").toString(), m.get("qty_sold").toString(), m.get("ads").toString(), (String) m.get("classification"))).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapGstr1ToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList((String) m.get("invoice_no"), formatD(m.get("invoice_date")), (String) m.get("gstin"), formatAmount(m.get("taxable_value")), m.get("rate").toString(), formatAmount(m.get("total_cgst")), formatAmount(m.get("total_sgst")), formatAmount(m.get("total_invoice_value")))).collect(Collectors.toList());
    }
    private List<ObservableList<String>> mapHsnToReportData(List<Map<String, Object>> list) {
        return list.stream().map(m -> FXCollections.observableArrayList((String) m.get("hsn"), (String) m.get("description"), m.get("quantity").toString(), formatAmount(m.get("taxable_value")), formatAmount(m.get("total")), formatAmount(m.get("total")))).collect(Collectors.toList());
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
    private String formatQuantity(Object v) { return (v != null) ? v.toString() : "0"; }
    private String formatD(Object v) {
        if (v instanceof LocalDate date) return date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        if (v instanceof LocalDateTime dateTime) return dateTime.toLocalDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        if (v instanceof Timestamp timestamp) return timestamp.toLocalDateTime().toLocalDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        return "-";
    }
    private String formatDT(Object v) {
        if (v instanceof LocalDateTime dateTime) return dateTime.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
        if (v instanceof Timestamp timestamp) return timestamp.toLocalDateTime().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
        if (v instanceof LocalDate date) return date.atStartOfDay().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
        return "-";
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
        reportsTable.setMaxHeight(tableHeight);
    }

    private void pinActiveReportFilters(LocalDate startDate, LocalDate endDate) {
        activeReportFiltersPinned = true;
        activeStartDate = startDate;
        activeEndDate = endDate;
        startDateTime = startDate != null ? startDate.atStartOfDay() : null;
        endDateTime = endDate != null ? endDate.atTime(23, 59, 59) : null;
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
        if (id.equals("RETURNS_REGISTER")) return mapGenericMapToReportData(analyticsDAO.getReturnsRegisterPage(sDate, eDate, offset, ROWS_PER_PAGE), new String[]{"no", "date", "type", "net", "reason"});
        if (id.equals("SCHEDULE_H1")) return mapGenericMapToReportData(h1RegisterDAO.getH1RecordsPage(sDT, eDT, offset, ROWS_PER_PAGE), new String[]{"invoice_date", "item_name", "batch_no", "customer_name", "doctor_name", "quantity"});
        if (id.equals("NARCOTICS_REGISTER")) return mapGenericMapToReportData(h1RegisterDAO.getNarcoticsRecordsPage(sDT, eDT, offset, ROWS_PER_PAGE), new String[]{"dispensed_at", "item_name", "quantity", "customer_name", "doctor_name", "doctor_registration_no"});
        if (id.equals("GSTR1")) return mapGstr1ToReportData(taxReportDAO.getGSTR1ReportPage(sDate, eDate, offset, ROWS_PER_PAGE));
        if (id.equals("HSN_SUMMARY")) return mapHsnToReportData(taxReportDAO.getHSNSummaryPage(sDate, eDate, offset, ROWS_PER_PAGE));
        if (id.equals("PROFIT_LOSS")) return mapPlToReportData(analyticsDAO.getProfitLossPage(sDT, eDT, offset, ROWS_PER_PAGE));
        return Collections.emptyList();
    }

    private void showAlert(String title, String content) {
        Platform.runLater(() -> {
            Alert a = new Alert(Alert.AlertType.INFORMATION, content);
            a.setTitle(title); a.setHeaderText(null);
            a.getDialogPane().setStyle("-fx-font-family: 'Inter';");
            a.showAndWait();
        });
    }
}
