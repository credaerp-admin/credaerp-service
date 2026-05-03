package com.saitech.pos.controller;

import com.saitech.pos.dao.DashboardDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.BackupManager;
import com.saitech.pos.util.BackupSettings;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.model.DashboardStats;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.model.Item;
import com.saitech.pos.util.TableFormatUtil;
import org.controlsfx.control.textfield.TextFields;
import org.controlsfx.control.textfield.AutoCompletionBinding;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.chart.*;
import javafx.scene.layout.HBox;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import java.net.URL;
import java.util.ResourceBundle;
import java.util.List;
import java.util.ArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

public class DashboardController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(DashboardController.class);
    private static final int RECENT_SALES_PREVIEW_LIMIT = 12;
    private static final int EXPIRY_PREVIEW_LIMIT = 12;
    private static final int ANALYTICS_REFRESH_COOLDOWN_MINUTES = 60;
    private static final java.time.Duration BACKUP_WARNING_THRESHOLD = java.time.Duration.ofHours(24);
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::execute;

    @FXML
    private ScrollPane dashboardRoot;
    @FXML
    private TextField quickProductSearchField;
    @FXML
    private Label inventoryQtyLabel, todaySaleLabel, todayPurchaseLabel, expiryLabel;
    @FXML
    private Label monthSaleLabel, profitLabel, valueAtRiskLabel;
    // NOTE: customersLabel and vendorsLabel removed - not defined in dashboard.fxml
    // These metrics are shown in the top bar area or can be added later if needed
    // @FXML
    // private Label customersLabel, vendorsLabel;

    @FXML
    private AreaChart<String, Number> salesChart;
    @FXML
    private BarChart<Number, String> topItemsChart;
    @FXML
    private BarChart<Number, String> topDoctorsChart;
    @FXML
    private Label heldSalesCountLabel, heldSalesValueLabel;
    @FXML
    private PieChart paymentPieChart;

    @FXML
    private HBox footerAlertBar;
    @FXML
    private Label footerAlertLabel;

    @FXML
    private TableView<SaleInvoice> recentSalesTable;
    @FXML
    private TableColumn<SaleInvoice, String> saleInvoiceCol, saleCustomerCol, saleAmountCol, saleTimeCol;

    @FXML
    private VBox doctorsChartContainer;
    @FXML
    private Button addItemBtn, addPatientBtn;

    @FXML
    private TableView<ItemBatch> expiryTable;
    @FXML
    private TableColumn<ItemBatch, String> expiryItemCol, expiryBatchCol, expiryDateCol, expiryQtyCol;

    private DashboardDAO dashboardDAO = new DashboardDAO();
    private SaleDAO saleDAO = new SaleDAO();
    private ItemDAO itemDAO = new ItemDAO();
    private com.saitech.pos.dao.AnalyticsDAO analyticsDAO = new com.saitech.pos.dao.AnalyticsDAO();
    private Timeline refreshTimeline;
    private final AtomicBoolean refreshInProgress = new AtomicBoolean(false);
    private static final AtomicBoolean analyticsRefreshInProgress = new AtomicBoolean(false);
    private static volatile LocalDateTime lastAnalyticsRefresh = null;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        try {
            setupTables();
            setupQuickProductSearch();
            setupAutoRefresh();      // create timeline once
            registerLifecycleHooks(); // stop/start on scene change
            if (dashboardRoot != null && dashboardRoot.getScene() != null) {
                startAutoRefresh();
                refreshDashboard();
            }
            applyFeatureGuards();
        } catch (Exception e) {
            logger.error("Failed to initialize dashboard", e);
            showAlert("Error", "Failed to initialize dashboard. Please check logs.");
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
            expiryDateCol.setCellValueFactory(new PropertyValueFactory<>("expiryDate"));
            expiryQtyCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));

            // Enforce standard layout and responsiveness
            TableFormatUtil.configureStandardTable(recentSalesTable);
            TableFormatUtil.configureStandardTable(expiryTable);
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
                String generic = item.getGenericName() != null && !item.getGenericName().isBlank() ? " (" + item.getGenericName() + ")" : "";
                return name + generic;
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

        // Header
        Label nameLabel = new Label(item.getName() != null ? item.getName() : "Unknown");
        nameLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: 800; -fx-text-fill: -t-text-primary;");
        
        Label genericLabel = new Label(item.getGenericName() != null ? item.getGenericName() : "");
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
        
        String stockDisplay = String.valueOf(item.getCurrentStock());
        if (item.getNetContent() != null && !item.getNetContent().isBlank()) {
            stockDisplay += " (Net: " + item.getNetContent() + ")";
        }
        Label stockValue = new Label(stockDisplay);
        
        stockValue.setStyle("-fx-font-size: 16px; -fx-font-weight: 800; -fx-text-fill: " + (item.getCurrentStock() > 0 ? "-t-success" : "-t-danger") + ";");
        grid.add(stockTitle, 0, row);
        grid.add(stockValue, 1, row++);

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
            logger.debug("Dashboard refresh already in progress, skipping duplicate refresh request.");
            return;
        }

        // Show "Refreshing" state if labels are already initialized
        if (inventoryQtyLabel != null) {
            inventoryQtyLabel.setText("Loading...");
            todaySaleLabel.setText("...");
            todayPurchaseLabel.setText("...");
        }

        requestAnalyticsRefreshIfDue();

        javafx.concurrent.Task<DashboardData> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected DashboardData call() throws Exception {
                CompletableFuture<DashboardStats> statsFuture =
                        CompletableFuture.supplyAsync(dashboardDAO::getDashboardStats, BACKGROUND_EXECUTOR);
                CompletableFuture<Map<String, BigDecimal>> topItemsFuture =
                        CompletableFuture.supplyAsync(() -> dashboardDAO.getTopSellingItems(8), BACKGROUND_EXECUTOR);
                
                CompletableFuture<Map<String, Integer>> topDoctorsFuture;
                if (FeatureFlags.isPharmacy()) {
                    topDoctorsFuture = CompletableFuture.supplyAsync(dashboardDAO::getDoctorPrescriptionStats, BACKGROUND_EXECUTOR);
                } else {
                    topDoctorsFuture = CompletableFuture.completedFuture(new HashMap<>());
                }
                
                CompletableFuture<BigDecimal> riskValueFuture =
                        CompletableFuture.supplyAsync(dashboardDAO::getExpiryValueRisk, BACKGROUND_EXECUTOR);
                CompletableFuture<List<SaleInvoice>> todaySalesFuture =
                        CompletableFuture.supplyAsync(() -> saleDAO.getTodaySales(RECENT_SALES_PREVIEW_LIMIT), BACKGROUND_EXECUTOR);
                CompletableFuture<List<ItemBatch>> expiringBatchesFuture =
                        CompletableFuture.supplyAsync(() -> itemDAO.getExpiringSoonBatches(30, EXPIRY_PREVIEW_LIMIT), BACKGROUND_EXECUTOR);

                CompletableFuture.allOf(
                        statsFuture,
                        topItemsFuture,
                        topDoctorsFuture,
                        riskValueFuture,
                        todaySalesFuture,
                        expiringBatchesFuture
                ).join();

                DashboardData data = new DashboardData();
                data.stats = statsFuture.join();
                data.topItems = topItemsFuture.join();
                data.topDoctors = topDoctorsFuture.join();
                data.riskValue = riskValueFuture.join();
                data.todaySales = todaySalesFuture.join();
                data.expiringBatches = expiringBatchesFuture.join();
                return data;
            }

            @Override
            protected void succeeded() {
                try {
                    if (!isViewAttached()) {
                        logger.debug("Skipping dashboard UI update because the dashboard view is detached.");
                        return;
                    }
                    DashboardData data = getValue();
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

        AppExecutor.runTask(loadTask);
    }

    private void requestAnalyticsRefreshIfDue() {
        LocalDateTime lastRefresh = lastAnalyticsRefresh;
        if (lastRefresh != null
                && java.time.Duration.between(lastRefresh, LocalDateTime.now()).toMinutes() < ANALYTICS_REFRESH_COOLDOWN_MINUTES) {
            logger.debug("Skipping analytics refresh (cooldown active). Last refresh: {}", lastRefresh);
            return;
        }
        if (!analyticsRefreshInProgress.compareAndSet(false, true)) {
            logger.debug("Analytics cache refresh already in progress.");
            return;
        }

        AppExecutor.execute(() -> {
            try {
                logger.info("Refreshing dashboard analytics cache in the background.");
                if (analyticsDAO.refreshAnalyticsCache()) {
                    lastAnalyticsRefresh = LocalDateTime.now();
                }
            } catch (Exception e) {
                logger.error("Failed to refresh analytics cache", e);
            } finally {
                analyticsRefreshInProgress.set(false);
            }
        });
    }

    private void updateUI(DashboardData data) {
        DashboardData resolvedData = data != null ? data : new DashboardData();
        DashboardStats stats = resolvedData.stats != null ? resolvedData.stats : new DashboardStats();
        if (resolvedData.stats == null) {
            logger.warn("Dashboard stats were unavailable; rendering empty dashboard values.");
        }

        // Update Labels with null checks
        inventoryQtyLabel.setText((stats.getTotalItems() + " / " + stats.getLowStockItems()));
        todaySaleLabel.setText(String.format("Rs. %,.2f",
                stats.getTodaySale() != null ? stats.getTodaySale() : java.math.BigDecimal.ZERO));
        todayPurchaseLabel.setText(String.format("Rs. %,.2f",
                stats.getTodayPurchase() != null ? stats.getTodayPurchase() : java.math.BigDecimal.ZERO));
        expiryLabel.setText(stats.getExpiringSoonItems() + " Items");

        monthSaleLabel.setText(String.format("Rs. %,.2f",
                stats.getMonthSale() != null ? stats.getMonthSale() : java.math.BigDecimal.ZERO));
        
        profitLabel.setText(String.format("Rs. %,.2f",
                stats.getGrossProfit() != null ? stats.getGrossProfit() : java.math.BigDecimal.ZERO));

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
            logger.info("Updating sales chart with {} data points", stats.getMonthlySales().size());
            stats.getMonthlySales().forEach((k, v) -> {
                logger.debug("Chart Data: Month={}, Total={}", k, v);
                salesSeries.getData().add(new XYChart.Data<>(k, v != null ? v : java.math.BigDecimal.ZERO));
            });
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

        // Value at Risk
        valueAtRiskLabel.setText(String.format("Rs. %,.2f", resolvedData.riskValue != null ? resolvedData.riskValue : BigDecimal.ZERO));

        // Tables
        if (resolvedData.todaySales != null) {
            recentSalesTable.setItems(FXCollections.observableArrayList(resolvedData.todaySales));
        }
        if (resolvedData.expiringBatches != null) {
            expiryTable.setItems(FXCollections.observableArrayList(resolvedData.expiringBatches));
        }

        refreshFooterAlerts();
        
        // Install tooltips for interactivity
        com.saitech.pos.util.UiUtil.installChartTooltips(salesChart);
        com.saitech.pos.util.UiUtil.installChartTooltips(paymentPieChart);
        com.saitech.pos.util.UiUtil.installChartTooltips(topItemsChart);
        com.saitech.pos.util.UiUtil.installChartTooltips(topDoctorsChart);
    }

    // Helper class for bundled data
    private static class DashboardData {
        DashboardStats stats;
        Map<String, BigDecimal> topItems;
        Map<String, Integer> topDoctors;
        BigDecimal riskValue;
        List<SaleInvoice> todaySales;
        List<ItemBatch> expiringBatches;
    }

    private void setupAutoRefresh() {
        if (refreshTimeline != null) {
            return;
        }
        refreshTimeline = new Timeline(new KeyFrame(Duration.minutes(5), event -> {
            logger.info("Auto-refreshing dashboard stats...");
            refreshDashboard();
        }));
        refreshTimeline.setCycleCount(Animation.INDEFINITE);
    }

    private void registerLifecycleHooks() {
        if (dashboardRoot == null) {
            return;
        }
        // registerLifecycleHooks() starts the timeline when scene attaches, and
        // stops it when the dashboard is navigated away from.
        dashboardRoot.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene == null) {
                stopAutoRefresh();
            } else {
                startAutoRefresh();
                refreshDashboard(); // refresh when user navigates back
            }
        });
    }

    private void startAutoRefresh() {
        if (refreshTimeline != null && refreshTimeline.getStatus() != Animation.Status.RUNNING) {
            refreshTimeline.play();
        }
    }

    private void stopAutoRefresh() {
        if (refreshTimeline != null) {
            refreshTimeline.stop();
        }
    }

    private boolean isViewAttached() {
        // Returns true only when dashboardRoot exists AND has a scene (i.e. is visible)
        return dashboardRoot != null && dashboardRoot.getScene() != null;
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
            if (state.license.isExpired()) {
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
            LocalDateTime lastSuccessfulBackup,
            boolean autoBackupEnabled,
            LocalDateTime nextScheduledBackup) {
    }
}
