package com.saitech.pos.controller;

import com.saitech.pos.dao.DashboardDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.CreditSettingsDAO;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.BackupManager;
import com.saitech.pos.util.BackupSettings;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.model.DashboardStats;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.model.Item;
import com.saitech.pos.util.TableFormatUtil;
import javafx.scene.chart.AreaChart;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.controlsfx.control.textfield.TextFields;
import org.controlsfx.control.textfield.AutoCompletionBinding;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.layout.HBox;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.animation.Timeline;
import javafx.scene.layout.VBox;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

import java.net.URL;
import java.util.ResourceBundle;
import java.util.List;
import java.util.ArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Locale;
import com.saitech.pos.util.EventBus;
import com.saitech.pos.util.CacheManager;
import com.saitech.pos.event.SaleCompletedEvent;

public class DashboardController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(DashboardController.class);
    private static final int RECENT_SALES_PREVIEW_LIMIT = 12;
    private static final int EXPIRY_PREVIEW_LIMIT = 12;
    private static final int ANALYTICS_REFRESH_COOLDOWN_MINUTES = 60;
    private static final java.time.Duration BACKUP_WARNING_THRESHOLD = java.time.Duration.ofHours(24);
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::executeDbTask;

    @FXML
    private ScrollPane dashboardRoot;
    @FXML
    private TextField quickProductSearchField;
    @FXML
    private Label inventoryQtyLabel, todaySaleLabel, todayPurchaseLabel, expiryLabel;
    @FXML
    private Label monthSaleLabel, profitLabel, valueAtRiskLabel, marginPercentLabel, costWarningLabel;
    @FXML
    private AreaChart<String, Number> salesChart;
    @FXML
    private BarChart<Number, String> topItemsChart;
    @FXML
    private BarChart<Number, String> topDoctorsChart;
    @FXML
    private Label heldSalesCountLabel, heldSalesValueLabel;
    @FXML
    private HBox overdueCreditAlertBar;
    @FXML
    private Label overdueCreditAlertLabel;
    @FXML
    private PieChart paymentPieChart;
    @FXML
    private BarChart<String, Number> hourlyVelocityChart;
    @FXML
    private BarChart<String, Number> creditAgingChart;
    @FXML
    private Button hourlyFilterTodayBtn, hourlyFilterWeekBtn, hourlyFilterMonthBtn;
    private int selectedHourlyDays = 0;

    @FXML
    private HBox footerAlertBar;
    @FXML
    private Label footerAlertLabel;

    @FXML
    private TableView<SaleInvoice> recentSalesTable;
    @FXML
    private TableColumn<SaleInvoice, String> saleInvoiceCol, saleCustomerCol, saleAmountCol, saleTimeCol;

    @FXML
    private VBox doctorsChartContainer, expiryCard, valueAtRiskCard, expiryTableCard;
    @FXML
    private Button addItemBtn, addPatientBtn;

    @FXML
    private TableView<ItemBatch> expiryTable;
    @FXML
    private TableColumn<ItemBatch, String> expiryItemCol, expiryBatchCol, expiryDateCol, expiryQtyCol;

    private DashboardDAO dashboardDAO = new DashboardDAO();
    private SaleDAO saleDAO = new SaleDAO();
    private ItemDAO itemDAO = new ItemDAO();
    private CustomerDAO customerDAO = new CustomerDAO();
    private CreditSettingsDAO creditSettingsDAO = new CreditSettingsDAO();
    private com.saitech.pos.dao.AnalyticsDAO analyticsDAO = new com.saitech.pos.dao.AnalyticsDAO();
    private Timeline refreshTimeline;
    private final AtomicBoolean refreshInProgress = new AtomicBoolean(false);

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        try {
            setupTables();
            setupCharts();
            setupQuickProductSearch();

            // Subscribe to real-time events for incremental updates
            EventBus.subscribe(SaleCompletedEvent.class, this::handleSaleCompleted);
            
            if (dashboardRoot != null && dashboardRoot.getScene() != null) {
                refreshDashboard();
            }
            registerLifecycleHooks();
            applyFeatureGuards();
        } catch (Exception e) {
            logger.error("Failed to initialize dashboard", e);
            showAlert("Error", "Failed to initialize dashboard. Please check logs.");
        }
    }

    private void setupCharts() {
        com.saitech.pos.util.UiUtil.installChartTooltips(salesChart);
        com.saitech.pos.util.UiUtil.installChartTooltips(paymentPieChart);
        com.saitech.pos.util.UiUtil.installChartTooltips(topItemsChart);
        com.saitech.pos.util.UiUtil.installChartTooltips(topDoctorsChart);
        if (hourlyVelocityChart != null) {
            com.saitech.pos.util.UiUtil.installChartTooltips(hourlyVelocityChart);
        }
        if (creditAgingChart != null) {
            com.saitech.pos.util.UiUtil.installChartTooltips(creditAgingChart);
        }
    }

    private void handleSaleCompleted(SaleCompletedEvent event) {
        DashboardData cachedData = CacheManager.get("dashboard_data");
        if (cachedData != null && cachedData.stats != null && cachedData.todaySales != null) {
            // Update stats in-memory
            BigDecimal newNet = event.getNetAmount() != null ? event.getNetAmount() : BigDecimal.ZERO;
            // The dashboard cards show GST-inclusive net sales, while the
            // taxable values are kept separately for margin calculations.
            SaleInvoice completedInvoice = event.getSaleInvoice();
            BigDecimal newTaxable = completedInvoice != null && completedInvoice.getTaxableAmount() != null
                    ? completedInvoice.getTaxableAmount()
                    : newNet;
            
            BigDecimal currentToday = cachedData.stats.getTodaySale() != null ? cachedData.stats.getTodaySale() : BigDecimal.ZERO;
            cachedData.stats.setTodaySale(currentToday.add(newTaxable));
            BigDecimal currentTodayNet = cachedData.stats.getTodaySaleNet() != null ? cachedData.stats.getTodaySaleNet() : BigDecimal.ZERO;
            cachedData.stats.setTodaySaleNet(currentTodayNet.add(newNet));
            
            BigDecimal currentMonth = cachedData.stats.getMonthSale() != null ? cachedData.stats.getMonthSale() : BigDecimal.ZERO;
            cachedData.stats.setMonthSale(currentMonth.add(newTaxable));
            BigDecimal currentMonthNet = cachedData.stats.getMonthSaleNet() != null ? cachedData.stats.getMonthSaleNet() : BigDecimal.ZERO;
            cachedData.stats.setMonthSaleNet(currentMonthNet.add(newNet));
            
            // Update recent sales list in-memory
            SaleInvoice invoice = completedInvoice;
            if (invoice != null) {
                // Create a mutable list if it's currently immutable or backed by Arrays.asList
                List<SaleInvoice> mutableSales = new ArrayList<>(cachedData.todaySales);
                mutableSales.add(0, invoice);
                if (mutableSales.size() > RECENT_SALES_PREVIEW_LIMIT) {
                    mutableSales.remove(mutableSales.size() - 1);
                }
                cachedData.todaySales = mutableSales;
            }

            // Update UI instantly without flickering
            updateUI(cachedData);
        } else {
            // Fallback to full refresh if cache is empty
            refreshDashboard();
        }
    }

    private void applyFeatureGuards() {
        boolean isPharmacy = FeatureFlags.isPharmacy();
        String customerTerm = FeatureFlags.getCustomerTerm();
        String itemTerm = FeatureFlags.getItemTerm();

        if (doctorsChartContainer != null) {
            doctorsChartContainer.setVisible(isPharmacy);
            doctorsChartContainer.setManaged(isPharmacy);
        }
        if (expiryCard != null) {
            expiryCard.setVisible(isPharmacy);
            expiryCard.setManaged(isPharmacy);
        }
        if (valueAtRiskCard != null) {
            valueAtRiskCard.setVisible(isPharmacy);
            valueAtRiskCard.setManaged(isPharmacy);
        }
        if (expiryTableCard != null) {
            expiryTableCard.setVisible(isPharmacy);
            expiryTableCard.setManaged(isPharmacy);
        }
        if (addPatientBtn != null) {
            addPatientBtn.setText("👥 Add " + customerTerm);
        }
        if (addItemBtn != null) {
            addItemBtn.setText("📦 Add " + itemTerm);
        }
        
        // Update table headers
        if (saleCustomerCol != null) saleCustomerCol.setText(customerTerm + " Name");
        if (expiryItemCol != null) expiryItemCol.setText(itemTerm + " Name");

        // Update chart labels
        if (topItemsChart != null) {
            topItemsChart.getYAxis().setLabel(itemTerm + " Name");
        }
    }

    private void setupTables() {
        try {
            // Recent Sales Table
            saleInvoiceCol.setCellValueFactory(new PropertyValueFactory<>("invoiceNo"));
            saleCustomerCol.setCellValueFactory(new PropertyValueFactory<>("customerName"));
            saleAmountCol.setCellValueFactory(cellData -> {
                BigDecimal net = cellData.getValue().getNetAmount();
                return new SimpleStringProperty(String.format("Rs. %,.2f", net != null ? net : BigDecimal.ZERO));
            });
            saleTimeCol.setCellValueFactory(cellData -> {
                LocalDateTime time = cellData.getValue().getInvoiceDate();
                return new SimpleStringProperty(time.format(DateTimeFormatter.ofPattern("HH:mm:ss")));
            });

            // Expiry Table
            expiryItemCol.setCellValueFactory(cellData -> new SimpleStringProperty(cellData.getValue().getItemName()));
            expiryBatchCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
            expiryDateCol.setCellValueFactory(cellData -> {
                java.time.LocalDate d = cellData.getValue().getExpiryDate();
                return new SimpleStringProperty(d != null ? d.format(DateTimeFormatter.ofPattern("MM/yy")) : "");
            });
            expiryDateCol.setComparator((s1, s2) -> {
                if (s1 == null && s2 == null) return 0;
                if (s1 == null) return 1;
                if (s2 == null) return -1;
                try {
                    java.time.YearMonth d1 = java.time.YearMonth.parse(s1, DateTimeFormatter.ofPattern("MM/yy"));
                    java.time.YearMonth d2 = java.time.YearMonth.parse(s2, DateTimeFormatter.ofPattern("MM/yy"));
                    return d1.compareTo(d2);
                } catch (Exception e) {
                    return s1.compareTo(s2);
                }
            });
            expiryDateCol.setSortType(TableColumn.SortType.ASCENDING);
            expiryQtyCol.setCellValueFactory(cellData -> new SimpleStringProperty(String.valueOf(cellData.getValue().getQuantity())));

            // Enforce standard layout and responsiveness
            TableFormatUtil.configureStandardTable(recentSalesTable);
            TableFormatUtil.configureStandardTable(expiryTable);

            if (!FeatureFlags.isPharmacy()) {
                TableColumn<SaleInvoice, String> phoneCol = new TableColumn<>("Phone");
                phoneCol.setCellValueFactory(cellData -> {
                    String p = cellData.getValue().getCustomerPhone();
                    return new SimpleStringProperty(p != null && !p.isBlank() ? p : "-");
                });
                phoneCol.setPrefWidth(120);
                phoneCol.setStyle("-fx-alignment: CENTER;");

                TableColumn<SaleInvoice, String> modeCol = new TableColumn<>("Payment Mode");
                modeCol.setCellValueFactory(cellData -> {
                    String m = cellData.getValue().getPaymentMode();
                    return new SimpleStringProperty(m != null && !m.isBlank() ? m : "-");
                });
                modeCol.setPrefWidth(120);
                modeCol.setStyle("-fx-alignment: CENTER;");

                TableColumn<SaleInvoice, String> statusCol = new TableColumn<>("Status");
                statusCol.setCellValueFactory(cellData -> {
                    String s = cellData.getValue().getPaymentStatus();
                    return new SimpleStringProperty(s != null && !s.isBlank() ? s : "Paid");
                });
                statusCol.setPrefWidth(100);
                statusCol.setStyle("-fx-alignment: CENTER;");

                recentSalesTable.getColumns().add(2, phoneCol);
                recentSalesTable.getColumns().add(3, modeCol);
                recentSalesTable.getColumns().add(4, statusCol);
            }

            saleAmountCol.setStyle("-fx-alignment: CENTER-RIGHT;");
            saleTimeCol.setStyle("-fx-alignment: CENTER;");
            recentSalesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
            expiryTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);

            Label emptySalesLabel = new Label("No transactions recorded today.");
            emptySalesLabel.setStyle("-fx-text-fill: -t-text-muted; -fx-font-size: 13px;");
            recentSalesTable.setPlaceholder(emptySalesLabel);
        } catch (Exception e) {
            logger.error("Error setting up dashboard tables", e);
        }
    }

    private void setupQuickProductSearch() {
        if (quickProductSearchField == null) return;
        
        javafx.util.StringConverter<Item> converter = new javafx.util.StringConverter<>() {
            @Override
            public String toString(Item item) {
                if (item == null) return "";
                String name = item.getName() != null ? item.getName() : "";
                if (FeatureFlags.isPharmacy()) {
                    String generic = item.getGenericName() != null && !item.getGenericName().isBlank()
                            ? " (" + item.getGenericName() + ")" : "";
                    return name + generic;
                }
                String brand = item.getBrandName() != null && !item.getBrandName().isBlank()
                        ? " [" + item.getBrandName() + "]" : "";
                return name + brand;
            }

            @Override
            public Item fromString(String string) {
                return null;
            }
        };

        var binding = TextFields.bindAutoCompletion(quickProductSearchField, (AutoCompletionBinding.ISuggestionRequest request) -> {
            String query = request.getUserText().trim();
            if (query.isEmpty() || query.length() < 2) {
                return new ArrayList<Item>();
            }
            return itemDAO.searchItems(query);
        }, converter);

        binding.setOnAutoCompleted(event -> {
            Item selectedItem = event.getCompletion();
            showProductDetails(selectedItem);
            // Clear field after showing details so it's ready for next search
            javafx.application.Platform.runLater(() -> quickProductSearchField.clear());
        });
    }

    private void showProductDetails(Item item) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Product Lookup");
        dialog.initOwner(dashboardRoot.getScene().getWindow());

        boolean isPharma = FeatureFlags.isPharmacy();

        // Header
        Label nameLabel = new Label(item.getName() != null ? item.getName() : "Unknown");
        nameLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: 800; -fx-text-fill: -t-text-primary;");
        
        String subText = isPharma
                ? (item.getGenericName() != null ? item.getGenericName() : "")
                : (item.getBrandName() != null && !item.getBrandName().isBlank() ? "Brand: " + item.getBrandName() : "");
        Label genericLabel = new Label(subText);
        genericLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: -t-text-muted; -fx-font-style: italic;");
        
        VBox headerBox = new VBox(2, nameLabel, genericLabel);
        headerBox.setStyle("-fx-padding: 0 0 10 0; -fx-border-color: transparent transparent #e2e8f0 transparent; -fx-border-width: 0 0 1 0;");

        // Details Grid
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(20);
        grid.setVgap(15);
        grid.setStyle("-fx-padding: 15 0 0 0;");

        // Helper to add rows
        int row = 0;
        
        // Stock Row
        Label stockTitle = new Label("Current Stock");
        stockTitle.setStyle("-fx-text-fill: -t-text-muted; -fx-font-size: 12px; -fx-font-weight: 700;");
        
        String stockDisplay = com.saitech.pos.util.PharmacyQuantityUtil.formatStockWithUnit(
                item.getCurrentStock(), item.getEffectivePackSize(), item.getUnitCode());
        Label stockValue = new Label(stockDisplay);
        
        stockValue.setStyle("-fx-font-size: 16px; -fx-font-weight: 800; -fx-text-fill: " + (item.getCurrentStock() > 0 ? "-t-success" : "-t-danger") + ";");
        grid.add(stockTitle, 0, row);
        grid.add(stockValue, 1, row++);

        if (isPharma) {
            // Pack Size Row
            Label packTitle = new Label("Pack Size");
            packTitle.setStyle("-fx-text-fill: -t-text-muted; -fx-font-size: 12px; -fx-font-weight: 700;");
            String packingDisplay = item.getPackingDisplay();
            String packDisplay;
            if (packingDisplay != null && !packingDisplay.isBlank()) {
                packDisplay = packingDisplay;
            } else if (item.getNetContent() != null && !item.getNetContent().isBlank()) {
                packDisplay = item.getNetContent();
            } else if (item.getPackSize() != null && item.getPackSize().compareTo(java.math.BigDecimal.ZERO) > 0) {
                packDisplay = item.getPackSize().stripTrailingZeros().toPlainString();
            } else {
                packDisplay = "1";
            }
            Label packValue = new Label(packDisplay);
            packValue.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: -t-text-primary;");
            grid.add(packTitle, 0, row);
            grid.add(packValue, 1, row++);
        } else {
            if (item.getSellingRate() != null && item.getSellingRate().compareTo(java.math.BigDecimal.ZERO) > 0) {
                Label spTitle = new Label("Sale Price");
                spTitle.setStyle("-fx-text-fill: -t-text-muted; -fx-font-size: 12px; -fx-font-weight: 700;");
                Label spValue = new Label("Rs. " + String.format("%,.2f", item.getSellingRate()));
                spValue.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: -t-text-primary;");
                grid.add(spTitle, 0, row);
                grid.add(spValue, 1, row++);
            }
            if (item.getWholesaleRate() != null && item.getWholesaleRate().compareTo(java.math.BigDecimal.ZERO) > 0) {
                Label wsTitle = new Label("Wholesale Rate");
                wsTitle.setStyle("-fx-text-fill: -t-text-muted; -fx-font-size: 12px; -fx-font-weight: 700;");
                Label wsValue = new Label("Rs. " + String.format("%,.2f", item.getWholesaleRate()));
                wsValue.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: -t-text-primary;");
                grid.add(wsTitle, 0, row);
                grid.add(wsValue, 1, row++);
            }
        }

        // Rack Row
        Label rackTitle = new Label("Location (Rack)");
        rackTitle.setStyle("-fx-text-fill: -t-text-muted; -fx-font-size: 12px; -fx-font-weight: 700;");
        String rackText = item.getRackName() != null && !item.getRackName().isBlank() ? item.getRackName() : "Not Assigned";
        Label rackValue = new Label(rackText);
        rackValue.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: -t-primary;");
        grid.add(rackTitle, 0, row);
        grid.add(rackValue, 1, row++);

        // Price Row
        Label priceTitle = new Label("Price (MRP)");
        priceTitle.setStyle("-fx-text-fill: -t-text-muted; -fx-font-size: 12px; -fx-font-weight: 700;");
        String mrp = item.getMrp() != null ? String.format("%.2f", item.getMrp()) : "0.00";
        Label priceValue = new Label("Rs. " + mrp);
        priceValue.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: -t-text-primary;");
        grid.add(priceTitle, 0, row);
        grid.add(priceValue, 1, row++);

        VBox content = new VBox(headerBox, grid);
        content.setPrefWidth(350);
        content.setStyle("-fx-background-color: white; -fx-padding: 20;");
        
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        
        // Hide standard close button text if possible, we just want the dialog to be closable
        dialog.show();
    }


    private void refreshDashboard() {
        if (!refreshInProgress.compareAndSet(false, true)) {
            return;
        }

        // 1. Try to render instantly from cache
        DashboardData cachedData = CacheManager.get("dashboard_data");
        if (cachedData != null && isViewAttached()) {
            updateUI(cachedData);
        } else if (inventoryQtyLabel != null) {
            // Show "Refreshing" state ONLY if no cache is available
            inventoryQtyLabel.setText("Loading...");
            todaySaleLabel.setText("...");
            todayPurchaseLabel.setText("...");
        }

        javafx.concurrent.Task<DashboardData> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected DashboardData call() throws Exception {
                // Sequential execution within a Virtual Thread is efficient and 
                // avoids preview-feature compatibility issues across Java versions.
                DashboardStats stats = dashboardDAO.getDashboardStats();
                
                DashboardData d = new DashboardData();
                d.topItems = dashboardDAO.getTopSellingItems(8);
                boolean isPharma = FeatureFlags.isPharmacy();
                d.topDoctors = isPharma
                        ? dashboardDAO.getDoctorPrescriptionStats()
                        : new HashMap<>();
                d.riskValue = isPharma ? dashboardDAO.getExpiryValueRisk() : java.math.BigDecimal.ZERO;
                d.todaySales = saleDAO.getTodaySales(RECENT_SALES_PREVIEW_LIMIT);
                d.expiringBatches = isPharma
                        ? itemDAO.getExpiringSoonBatches(90, EXPIRY_PREVIEW_LIMIT)
                        : new ArrayList<>();
                if (d.expiringBatches != null) {
                    d.expiringBatches.sort(Comparator.comparing(
                            ItemBatch::getExpiryDate,
                            Comparator.nullsLast(Comparator.naturalOrder())
                    ));
                }
                d.overdueDays = creditSettingsDAO.getOverdueDays();
                d.overdueCreditStats = customerDAO.getOverdueCreditStats(d.overdueDays);
                d.hourlySalesVelocity = saleDAO.getHourlySalesVelocity(selectedHourlyDays);
                d.creditAgingBreakdown = customerDAO.getCreditAgingBreakdown();
                d.stats = stats;
                
                return d;
            }

            @Override
            protected void succeeded() {
                try {
                    if (!isViewAttached()) {
                        return;
                    }
                    DashboardData data = getValue();
                    // 2. Cache the data for 60 seconds (60000 ms)
                    CacheManager.put("dashboard_data", data, 60000);
                    updateUI(data);
                } finally {
                    refreshInProgress.set(false);
                }
            }

            @Override
            protected void failed() {
                try {
                    logger.error("Failed to refresh dashboard stats", getException());
                    // Silently fail for auto-refresh, but log it
                } finally {
                    refreshInProgress.set(false);
                }
            }
        };

        BACKGROUND_EXECUTOR.execute(loadTask);
    }


    private void updateUI(DashboardData data) {
        DashboardData resolvedData = data != null ? data : new DashboardData();
        DashboardStats stats = resolvedData.stats != null ? resolvedData.stats : new DashboardStats();
        if (resolvedData.stats == null) {
            logger.warn("Dashboard stats were unavailable; rendering empty dashboard values.");
        }

        // Update Labels with null checks
        inventoryQtyLabel.setText((stats.getTotalItems() + " / " + stats.getLowStockItems()));
        // Show GST-inclusive amounts on both cards so they are comparable (what was billed vs what was paid)
        todaySaleLabel.setText(String.format("Rs. %,.2f",
                stats.getTodaySaleNet() != null ? stats.getTodaySaleNet() : java.math.BigDecimal.ZERO));
        // todayPurchaseLabel set below after privilege check
        expiryLabel.setText(stats.getExpiringSoonItems() + " Items");

        BigDecimal monthSale    = stats.getMonthSale()    != null ? stats.getMonthSale()    : java.math.BigDecimal.ZERO; // taxable (ex-GST) — used for margin %
        BigDecimal monthSaleNet = stats.getMonthSaleNet() != null ? stats.getMonthSaleNet() : java.math.BigDecimal.ZERO; // incl. GST — shown on card
        BigDecimal grossProfit  = stats.getGrossProfit()  != null ? stats.getGrossProfit()  : java.math.BigDecimal.ZERO;

        // Show the total billed amount (incl. GST) — what the pharmacist understands as "total sales"
        monthSaleLabel.setText(String.format("Rs. %,.2f", monthSaleNet));

        boolean isPrivileged = com.saitech.pos.util.SessionManager.hasPermission(com.saitech.pos.util.Permission.REPORTS_VIEW);
        if (isPrivileged) {
            profitLabel.setText(String.format("Rs. %,.2f", grossProfit));
            todayPurchaseLabel.setText(String.format("Rs. %,.2f",
                    stats.getTodayPurchase() != null ? stats.getTodayPurchase() : java.math.BigDecimal.ZERO));
        } else {
            profitLabel.setText("[Restricted]");
            todayPurchaseLabel.setText("[Restricted]");
        }

        if (marginPercentLabel != null) {
            if (!isPrivileged) {
                marginPercentLabel.setText("");
                if (costWarningLabel != null) {
                    costWarningLabel.setVisible(false);
                    costWarningLabel.setManaged(false);
                }
            } else if (monthSale.compareTo(BigDecimal.ZERO) > 0) {
                // Margin is calculated on taxable value (ex-GST) — correct accounting basis
                BigDecimal margin = grossProfit.multiply(new BigDecimal("100")).divide(monthSale, 1, java.math.RoundingMode.HALF_UP);
                marginPercentLabel.setText(String.format("(%,.1f%%)", margin));

                if (costWarningLabel != null) {
                    // Warn if margin exceeds expected vertical ceiling (missing purchase rates)
                    BigDecimal warnThreshold = FeatureFlags.isPharmacy() ? new BigDecimal("50") : new BigDecimal("75");
                    boolean showWarning = margin.compareTo(warnThreshold) >= 0;
                    costWarningLabel.setText(String.format("⚠️ Margin %.1f%% — check purchase rates", margin));
                    costWarningLabel.setVisible(showWarning);
                    costWarningLabel.setManaged(showWarning);
                }
            } else {
                marginPercentLabel.setText("(0.0%)");
                if (costWarningLabel != null) {
                    costWarningLabel.setVisible(false);
                    costWarningLabel.setManaged(false);
                }
            }
        }

        // Held Sales
        if (heldSalesCountLabel != null) {
            heldSalesCountLabel.setText(String.valueOf(stats.getHeldSalesCount()));
            heldSalesValueLabel.setText(String.format("(Rs. %,.2f)", 
                stats.getHeldSalesValue() != null ? stats.getHeldSalesValue() : BigDecimal.ZERO));
        }

        // Sales Chart
        salesChart.getData().clear();
        XYChart.Series<String, Number> salesSeries = new XYChart.Series<>();
        salesSeries.setName("Monthly Revenue");
        if (stats.getMonthlySales() != null) {
            // HashMap/JSON object iteration is not chronological. Sort by the
            // actual month before binding chart points for a readable timeline.
            List<Map.Entry<String, BigDecimal>> monthlyEntries =
                    new ArrayList<>(stats.getMonthlySales().entrySet());
            monthlyEntries.sort((left, right) -> parseChartMonth(left.getKey())
                    .compareTo(parseChartMonth(right.getKey())));
            monthlyEntries.forEach(entry -> salesSeries.getData().add(
                    new XYChart.Data<>(entry.getKey(), entry.getValue() != null
                            ? entry.getValue() : BigDecimal.ZERO)));
        } else {
            logger.warn("No monthly sales data received for chart.");
        }
        salesChart.getData().add(salesSeries);

        // Payment Pie
        paymentPieChart.getData().clear();
        if (stats.getPaymentModeSplit() != null) {
            stats.getPaymentModeSplit()
                    .forEach((k, v) -> paymentPieChart.getData().add(new PieChart.Data(k,
                            v != null ? v.doubleValue() : 0.0)));
        }

        // Top Items Chart (Horizontal)
        topItemsChart.getData().clear();
        XYChart.Series<Number, String> topItemsSeries = new XYChart.Series<>();
        topItemsSeries.setName("Quantity Sold");
        if (resolvedData.topItems != null) {
            resolvedData.topItems.forEach((name, qty) -> topItemsSeries.getData().add(new XYChart.Data<>(qty, name)));
        }
        topItemsChart.getData().add(topItemsSeries);

        // Top Doctors Chart (Horizontal)
        if (topDoctorsChart != null) {
            topDoctorsChart.getData().clear();
            XYChart.Series<Number, String> topDoctorsSeries = new XYChart.Series<>();
            topDoctorsSeries.setName("Prescriptions");
            if (resolvedData.topDoctors != null) {
                resolvedData.topDoctors.forEach((name, count) -> topDoctorsSeries.getData().add(new XYChart.Data<>(count, name)));
            }
            topDoctorsChart.getData().add(topDoctorsSeries);
        }

        // Hourly Sales Velocity Chart (Option A)
        if (hourlyVelocityChart != null) {
            hourlyVelocityChart.getData().clear();
            XYChart.Series<String, Number> hourlySeries = new XYChart.Series<>();
            hourlySeries.setName("Hourly Revenue");
            if (resolvedData.hourlySalesVelocity != null) {
                resolvedData.hourlySalesVelocity.forEach((hour, amount) ->
                        hourlySeries.getData().add(new XYChart.Data<>(hour, amount != null ? amount : BigDecimal.ZERO)));
            }
            hourlyVelocityChart.getData().add(hourlySeries);
        }

        // Customer Receivables Aging Chart (Option B)
        if (creditAgingChart != null) {
            creditAgingChart.getData().clear();
            XYChart.Series<String, Number> agingSeries = new XYChart.Series<>();
            agingSeries.setName("Receivables");
            if (resolvedData.creditAgingBreakdown != null) {
                resolvedData.creditAgingBreakdown.forEach((bucket, amount) ->
                        agingSeries.getData().add(new XYChart.Data<>(bucket, amount != null ? amount : BigDecimal.ZERO)));
            }
            creditAgingChart.getData().add(agingSeries);
        }

        // Value at Risk
        valueAtRiskLabel.setText(String.format("Rs. %,.2f", resolvedData.riskValue != null ? resolvedData.riskValue : BigDecimal.ZERO));

        if (overdueCreditAlertBar != null && overdueCreditAlertLabel != null) {
            CustomerDAO.OverdueCreditStats overdue = resolvedData.overdueCreditStats != null
                    ? resolvedData.overdueCreditStats : CustomerDAO.OverdueCreditStats.empty();
            boolean visible = overdue.customerCount() > 0;
            overdueCreditAlertBar.setVisible(visible);
            overdueCreditAlertBar.setManaged(visible);
            if (visible) {
                overdueCreditAlertLabel.setText(String.format(
                        "⚠️ %d customer%s have credit overdue by more than %d days: Rs. %,.2f (oldest: %d days). Open Customer Master → Pay to collect.",
                        overdue.customerCount(), overdue.customerCount() == 1 ? "" : "s",
                        resolvedData.overdueDays, overdue.amount(), overdue.oldestDays()));
            }
        }

        // Tables
        if (resolvedData.todaySales != null) {
            recentSalesTable.setItems(FXCollections.observableArrayList(resolvedData.todaySales));
        }
        if (resolvedData.expiringBatches != null) {
            expiryTable.setItems(FXCollections.observableArrayList(resolvedData.expiringBatches));
            if (expiryDateCol != null) {
                expiryDateCol.setSortType(TableColumn.SortType.ASCENDING);
                expiryTable.getSortOrder().setAll(expiryDateCol);
            }
        }

        refreshFooterAlerts();
    }

    private YearMonth parseChartMonth(String label) {
        YearMonth earliest = YearMonth.of(-999_999_999, 1);
        if (label == null || label.isBlank()) return earliest;
        try {
            return YearMonth.parse(label.trim(),
                    DateTimeFormatter.ofPattern("MMM yy", Locale.ENGLISH));
        } catch (DateTimeParseException ignored) {
            return earliest;
        }
    }

    // Helper class for bundled data
    private static class DashboardData {
        DashboardStats stats;
        Map<String, BigDecimal> topItems;
        Map<String, Integer> topDoctors;
        BigDecimal riskValue;
        List<SaleInvoice> todaySales;
        List<ItemBatch> expiringBatches;
        CustomerDAO.OverdueCreditStats overdueCreditStats;
        int overdueDays = CreditSettingsDAO.DEFAULT_OVERDUE_DAYS;
        Map<String, BigDecimal> hourlySalesVelocity;
        Map<String, BigDecimal> creditAgingBreakdown;
    }

    private void registerLifecycleHooks() {
        if (dashboardRoot == null) {
            return;
        }
        dashboardRoot.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                refreshDashboard(); // refresh when user navigates back
            }
        });
    }

    private boolean isViewAttached() {
        // Returns true only when dashboardRoot exists AND has a scene (i.e. is visible)
        return dashboardRoot != null && dashboardRoot.getScene() != null;
    }

    // Hourly Velocity Filter Handlers
    @FXML
    private void handleHourlyFilterToday() {
        setHourlyFilter(0, hourlyFilterTodayBtn);
    }

    @FXML
    private void handleHourlyFilterWeek() {
        setHourlyFilter(7, hourlyFilterWeekBtn);
    }

    @FXML
    private void handleHourlyFilterMonth() {
        setHourlyFilter(30, hourlyFilterMonthBtn);
    }

    private void setHourlyFilter(int days, Button selectedBtn) {
        this.selectedHourlyDays = days;
        if (hourlyFilterTodayBtn != null) hourlyFilterTodayBtn.setStyle("-fx-font-size: 11px; -fx-padding: 3 8; -fx-cursor: hand;");
        if (hourlyFilterWeekBtn != null) hourlyFilterWeekBtn.setStyle("-fx-font-size: 11px; -fx-padding: 3 8; -fx-cursor: hand;");
        if (hourlyFilterMonthBtn != null) hourlyFilterMonthBtn.setStyle("-fx-font-size: 11px; -fx-padding: 3 8; -fx-cursor: hand;");
        if (selectedBtn != null) selectedBtn.setStyle("-fx-font-size: 11px; -fx-padding: 3 8; -fx-font-weight: bold; -fx-cursor: hand; -fx-background-color: -color-primary; -fx-text-fill: white; -fx-background-radius: 4;");

        // Reload hourly data asynchronously without resetting the entire dashboard
        javafx.concurrent.Task<Map<String, BigDecimal>> hourlyTask = new javafx.concurrent.Task<>() {
            @Override
            protected Map<String, BigDecimal> call() {
                return saleDAO.getHourlySalesVelocity(days);
            }

            @Override
            protected void succeeded() {
                if (hourlyVelocityChart != null && isViewAttached()) {
                    hourlyVelocityChart.getData().clear();
                    XYChart.Series<String, Number> series = new XYChart.Series<>();
                    series.setName("Hourly Revenue");
                    Map<String, BigDecimal> map = getValue();
                    if (map != null) {
                        map.forEach((hour, amt) -> series.getData().add(new XYChart.Data<>(hour, amt != null ? amt : BigDecimal.ZERO)));
                    }
                    hourlyVelocityChart.getData().add(series);
                }
            }
        };
        BACKGROUND_EXECUTOR.execute(hourlyTask);
    }

    // Navigation Handlers
    @FXML
    private void handleQuickSale() {
        navigateTo("#posNavBtn");
    }

    @FXML
    private void handleQuickItem() {
        navigateTo("#inventoryNavBtn");
    }

    @FXML
    private void handleInventoryClick() {
        navigateTo("#inventoryNavBtn");
    }

    @FXML
    private void handleSalesClick() {
        navigateTo("#reportsNavBtn");
    }

    @FXML
    private void handlePurchaseClick() {
        navigateTo("#purchaseNavBtn");
    }

    @FXML
    private void handleExpiryClick() {
        navigateTo("#inventoryNavBtn");
    }

    @FXML
    private void handleCustomersClick() {
        navigateTo("#posNavBtn"); // Usually customers are managed under POS or a dedicated master
    }

    @FXML
    private void handleVendorsClick() {
        navigateTo("#purchaseNavBtn"); // Vendors are usually under Purchase
    }

    private void navigateTo(String buttonId) {
        try {
            javafx.scene.Node navBtn = inventoryQtyLabel.getScene().lookup(buttonId);
            if (navBtn instanceof Button) {
                ((Button) navBtn).fire();
            }
        } catch (Exception e) {
            logger.error("Navigation failed for {}", buttonId, e);
        }
    }

    private void refreshFooterAlerts() {
        javafx.concurrent.Task<FooterAlertState> footerTask = new javafx.concurrent.Task<>() {
            @Override
            protected FooterAlertState call() {
                return new FooterAlertState(
                        com.saitech.pos.util.LicenseManager.getLicenseInfo(),
                        com.saitech.pos.util.LicenseManager.getPendingLicense(),
                        BackupManager.getLastSuccessfulBackupTime(),
                        BackupSettings.isAutoBackupEnabled(),
                        BackupSettings.computeNextRunTime());
            }

            @Override
            protected void succeeded() {
                FooterAlertState state = getValue();
                String alertMessage = buildFooterAlertMessage(state);
                if (alertMessage != null && !alertMessage.isBlank()) {
                    footerAlertBar.setVisible(true);
                    footerAlertBar.setManaged(true);
                    footerAlertLabel.setText(alertMessage);
                } else {
                    footerAlertBar.setVisible(false);
                    footerAlertBar.setManaged(false);
                }
            }

            @Override
            protected void failed() {
                logger.warn("Unable to refresh dashboard footer alerts", getException());
            }
        };
        AppExecutor.runTask(footerTask);
    }

    private String buildFooterAlertMessage(FooterAlertState state) {
        List<String> alerts = new ArrayList<>();

        if (state.license != null) {
            if (state.pendingRenewal != null && state.pendingRenewal.getActivationDate() != null) {
                alerts.add("✅ License renewal scheduled; it will activate automatically on "
                        + state.pendingRenewal.getActivationDate() + ".");
            } else if (state.license.isExpired()) {
                alerts.add("❌ License EXPIRED on " + state.license.getExpiryDate() + ". Access will be blocked on next startup.");
            } else if (state.license.isExpiresToday()) {
                alerts.add("⚠️ License EXPIRES TODAY. Please renew to avoid interruption.");
            } else if (state.license.isExpiringSoon()) {
                alerts.add("License expires on " + state.license.getExpiryDate()
                        + " (" + state.license.getDaysRemaining() + " days remaining).");
            }
        }

        if (!state.autoBackupEnabled) {
            alerts.add("Automatic database backup is disabled. Enable daily backup in Settings > Database.");
        } else if (state.lastSuccessfulBackup == null) {
            String nextRunText = state.nextScheduledBackup != null
                    ? state.nextScheduledBackup.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))
                    : "not scheduled";
            alerts.add("No successful database backup has been recorded yet. Next automatic backup: " + nextRunText + ".");
        } else {
            java.time.Duration sinceLastBackup = java.time.Duration.between(state.lastSuccessfulBackup, LocalDateTime.now());
            if (sinceLastBackup.compareTo(BACKUP_WARNING_THRESHOLD) > 0) {
                alerts.add("Last successful database backup was "
                        + state.lastSuccessfulBackup.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))
                        + " (" + formatDuration(sinceLastBackup) + " ago).");
            }
        }

        return alerts.isEmpty() ? null : String.join("  ", alerts);
    }

    private String formatDuration(java.time.Duration duration) {
        long totalHours = Math.max(0L, duration.toHours());
        long days = totalHours / 24;
        long hours = totalHours % 24;
        if (days > 0) {
            return days + "d " + hours + "h";
        }
        return totalHours + "h";
    }

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }

    private record FooterAlertState(
            com.saitech.pos.model.LicenseInfo license,
            com.saitech.pos.model.LicenseInfo pendingRenewal,
            LocalDateTime lastSuccessfulBackup,
            boolean autoBackupEnabled,
            LocalDateTime nextScheduledBackup) {
    }
}
