package com.saitech.pos.controller;

import com.saitech.pos.dao.AnalyticsDAO;
import com.saitech.pos.dao.InventoryIntelligencePage;
import com.saitech.pos.dao.InventoryIntelligenceSummary;
import com.saitech.pos.util.AppExecutor;
import javafx.animation.PauseTransition;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.util.Map;
import java.util.ResourceBundle;

public class InventoryIntelligenceController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(InventoryIntelligenceController.class);
    private static final int ROWS_PER_PAGE = 10; // Global rule: 10 records per page

    @FXML private Label riskCountLabel;
    @FXML private Label reorderCountLabel;
    @FXML private TextField searchField;
    @FXML private Button runAdsBtn;
    @FXML private Label paginationLabel;
    @FXML private Button prevPageBtn;
    @FXML private Button nextPageBtn;
    @FXML private TableView<Map<String, Object>> intelligenceTable;
    @FXML private TableColumn<Map<String, Object>, String> nameColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> stockColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> adsColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> docColumn;
    @FXML private TableColumn<Map<String, Object>, String> riskColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> suggestionColumn;

    private final AnalyticsDAO analyticsDAO = new AnalyticsDAO();
    private final PauseTransition searchDebounce = new PauseTransition(Duration.millis(300));
    private int currentPage = 0;
    private int totalRows = 0;
    private long loadSequence = 0;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.INVENTORY_VIEW, null)
                || !com.saitech.pos.util.LicenseManager.hasFeature(
                com.saitech.pos.model.LicenseFeature.STOCK_FORECASTING)) return;
        setupTable();
        setupSearch();
        refreshData();
    }

    private void setupTable() {
        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        if (searchField != null) {
            searchField.setPromptText(isPharmacy ? "Search medicines..." : "Search items / variants...");
        }
        if (nameColumn != null) {
            nameColumn.setText(isPharmacy ? "Medicine Name" : "Item / Variant Name");
        }
        nameColumn.setCellValueFactory(cellData -> new SimpleStringProperty((String) cellData.getValue().get("name")));
        stockColumn.setCellValueFactory(cellData -> new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("stock")));
        adsColumn.setCellValueFactory(cellData -> new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("ads")));
        docColumn.setCellValueFactory(cellData -> new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("doc")));
        riskColumn.setCellValueFactory(cellData -> new SimpleStringProperty((String) cellData.getValue().get("risk")));
        suggestionColumn.setCellValueFactory(cellData -> new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("suggestion")));

        // Custom cell factory for risk levels
        riskColumn.setCellFactory(column -> new TableCell<Map<String, Object>, String>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    if ("Out of Stock".equals(item) || "CRITICAL".equals(item)) {
                        setStyle("-fx-text-fill: #ef4444; -fx-font-weight: bold;");
                    } else if ("High".equals(item)) {
                        setStyle("-fx-text-fill: #f59e0b; -fx-font-weight: bold;");
                    } else if ("Medium".equals(item)) {
                        setStyle("-fx-text-fill: #3b82f6;");
                    } else if ("No Movement".equals(item)) {
                        setStyle("-fx-text-fill: -color-text-muted; -fx-font-style: italic;");
                    } else {
                        setStyle("-fx-text-fill: #10b981;");
                    }
                }
            }
        });

        stockColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                } else {
                    setText(formatNumber(item));
                    setTooltip(new Tooltip("Current available stock in the item's net/base quantity."));
                    setAlignment(Pos.CENTER);
                    setStyle("-fx-font-weight: bold;");
                }
            }
        });
        
        docColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                } else if (item.compareTo(new BigDecimal("999")) >= 0) {
                    setText("NA");
                    setTooltip(new Tooltip("No sales were recorded in the 90-day analysis period."));
                } else {
                    setText(String.format("%.1f days", item));
                    setTooltip(new Tooltip("Estimated days current stock will last at the recent net sales rate."));
                }
                setAlignment(Pos.CENTER);
            }
        });

        adsColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : String.format("%.2f", item));
                setTooltip(empty || item == null
                        ? null
                        : new Tooltip("Net average sales per day over the last 90 days, in the item's net/base quantity."));
                setAlignment(Pos.CENTER);
            }
        });

        suggestionColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                } else {
                    setText(formatNumber(item));
                    setTooltip(new Tooltip("Net quantity to order to reach the higher of the configured reorder level or 21 days of net demand."));
                }
                setAlignment(Pos.CENTER);
            }
        });
    }

    @FXML
    private void refreshData() {
        currentPage = 0;
        intelligenceTable.setPlaceholder(new Label("Analyzing inventory intelligence..."));
        loadPage(true);
    }

    private void setupSearch() {
        searchDebounce.setOnFinished(event -> {
            currentPage = 0;
            loadPage(false);
        });
        searchField.textProperty().addListener((observable, oldValue, newValue) -> searchDebounce.playFromStart());
    }

    private void setUiBusy(boolean busy) {
        if (runAdsBtn != null) {
            runAdsBtn.setDisable(busy);
        }
        // Do NOT disable searchField — it causes focus to jump away mid-typing
        if (intelligenceTable != null) {
            intelligenceTable.setDisable(busy);
        }
        if (prevPageBtn != null) {
            prevPageBtn.setDisable(busy || currentPage == 0);
        }
        if (nextPageBtn != null) {
            nextPageBtn.setDisable(busy || ((currentPage + 1) * ROWS_PER_PAGE >= totalRows));
        }
    }

    private void loadPage(boolean refreshSummary) {
        setUiBusy(true);
        final long requestId = ++loadSequence;
        final String query = getSearchText();
        final int offset = currentPage * ROWS_PER_PAGE;

        javafx.concurrent.Task<LoadResult> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected LoadResult call() {
                InventoryIntelligencePage page = analyticsDAO.getInventoryIntelligencePage(query, offset, ROWS_PER_PAGE);
                InventoryIntelligenceSummary summary = refreshSummary
                        ? analyticsDAO.getInventoryIntelligenceSummary()
                        : null;
                return new LoadResult(page, summary);
            }
        };

        loadTask.setOnSucceeded(event -> {
            if (requestId != loadSequence) {
                return;
            }

            LoadResult result = loadTask.getValue();
            intelligenceTable.setItems(FXCollections.observableArrayList(result.page().items()));
            totalRows = result.page().totalCount();
            updatePagination();

            if (result.summary() != null) {
                riskCountLabel.setText(String.valueOf(result.summary().riskCount()));
                reorderCountLabel.setText(String.valueOf(result.summary().reorderCount()));
            }

            if (result.page().items().isEmpty()) {
                intelligenceTable.setPlaceholder(new Label(query.isBlank()
                        ? "No inventory data found."
                        : (com.saitech.pos.util.FeatureFlags.isPharmacy()
                            ? "No medicines match the current filter."
                            : "No items match the current filter.")));
            }
            setUiBusy(false);
        });

        loadTask.setOnFailed(event -> {
            if (requestId != loadSequence) {
                return;
            }
            logger.error("Error refreshing inventory intelligence", loadTask.getException());
            intelligenceTable.setPlaceholder(new Label("Error loading analysis data."));
            setUiBusy(false);
        });

        AppExecutor.runTask(loadTask);
    }

    private void updatePagination() {
        if (paginationLabel != null) {
            if (totalRows == 0) {
                paginationLabel.setText("Showing 0-0 of 0 items");
            } else {
                int start = currentPage * ROWS_PER_PAGE + 1;
                int end = Math.min((currentPage + 1) * ROWS_PER_PAGE, totalRows);
                paginationLabel.setText(String.format("Showing %d-%d of %d items", start, end, totalRows));
            }
        }
    }

    private String getSearchText() {
        return searchField != null && searchField.getText() != null ? searchField.getText().trim() : "";
    }

    @FXML
    private void handlePreviousPage() {
        if (currentPage > 0) {
            currentPage--;
            loadPage(false);
        }
    }

    @FXML
    private void handleNextPage() {
        if ((currentPage + 1) * ROWS_PER_PAGE < totalRows) {
            currentPage++;
            loadPage(false);
        }
    }

    private String formatNumber(BigDecimal value) {
        BigDecimal normalized = value.stripTrailingZeros();
        return normalized.scale() < 0 ? normalized.setScale(0).toPlainString() : normalized.toPlainString();
    }



    private record LoadResult(InventoryIntelligencePage page,
                              InventoryIntelligenceSummary summary) {
    }
}
