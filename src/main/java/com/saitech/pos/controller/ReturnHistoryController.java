package com.saitech.pos.controller;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
import javafx.animation.PauseTransition;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.geometry.Insets;
import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.util.Duration;

public class ReturnHistoryController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(ReturnHistoryController.class);
    private static final int ITEMS_PER_PAGE = 10; // Global rule: 10 records per page
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::execute;

    @FXML
    private VBox rootContainer;
    @FXML
    private TextField searchField;
    @FXML
    private Button searchBtn;
    @FXML
    private Label paginationLabel;
    @FXML
    private Button prevPageBtn;
    @FXML
    private Button nextPageBtn;
    @FXML
    private TableView<SaleReturn> returnTable;
    @FXML
    private TableColumn<SaleReturn, String> returnNoCol;
    @FXML
    private TableColumn<SaleReturn, LocalDateTime> dateCol;
    @FXML
    private TableColumn<SaleReturn, String> invoiceNoCol;
    @FXML
    private TableColumn<SaleReturn, BigDecimal> amountCol;
    @FXML
    private TableColumn<SaleReturn, BigDecimal> balanceCol;
    @FXML
    private TableColumn<SaleReturn, String> statusCol;
    @FXML
    private TableColumn<SaleReturn, String> reasonCol;
    @FXML
    private TableColumn<SaleReturn, Void> actionCol;

    private SaleDAO saleDAO = new SaleDAO();
    private ObservableList<SaleReturn> returnList = FXCollections.observableArrayList();
    private final AtomicLong returnLoadRequestVersion = new AtomicLong();
    private PauseTransition searchDebounce;
    private int currentPage;
    private int totalReturns;
    private int busyDepth;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        returnTable.setItems(returnList);
        searchDebounce = new PauseTransition(Duration.millis(300));
        searchDebounce.setOnFinished(event -> {
            currentPage = 0;
            loadReturns();
        });

        if (rootContainer != null) {
            rootContainer.visibleProperty().addListener((obs, wasVisible, isVisible) -> {
                if (isVisible) {
                    loadReturns();
                }
            });
            Platform.runLater(() -> {
                if (rootContainer.isVisible()) {
                    loadReturns();
                }
            });
        } else {
            loadReturns();
        }

        searchField.textProperty().addListener((obs, oldVal, newVal) -> searchDebounce.playFromStart());
    }

    private void setupTable() {
        returnNoCol.setCellValueFactory(new PropertyValueFactory<>("returnNo"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("returnDate"));
        invoiceNoCol.setCellValueFactory(new PropertyValueFactory<>("salesInvoiceNo"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        balanceCol.setCellValueFactory(new PropertyValueFactory<>("redeemableAmount"));
        statusCol.setCellValueFactory(new PropertyValueFactory<>("creditStatus"));
        reasonCol.setCellValueFactory(new PropertyValueFactory<>("reason"));

        dateCol.setCellFactory(column -> new TableCell<SaleReturn, LocalDateTime>() {
            @Override
            protected void updateItem(LocalDateTime item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")));
                }
            }
        });

        amountCol.setCellFactory(column -> new TableCell<SaleReturn, BigDecimal>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format("₹%.2f", item));
                }
            }
        });

        balanceCol.setCellFactory(column -> new TableCell<SaleReturn, BigDecimal>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format("₹%.2f", item));
                }
            }
        });

        statusCol.setCellFactory(column -> new TableCell<SaleReturn, String>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                    setGraphic(null);
                } else {
                    SaleReturn row = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                            ? getTableView().getItems().get(getIndex()) : null;
                    String status = (item != null && !item.isBlank()) ? item :
                            ((row != null && row.getRedeemableAmount() != null && row.getRedeemableAmount().compareTo(BigDecimal.ZERO) == 0)
                                    ? "Redeemed" : "Available");
                    Label badge = new Label(status);
                    badge.getStyleClass().add("badge");
                    if ("Available".equalsIgnoreCase(status)) {
                        badge.getStyleClass().add("badge-success");
                    } else if ("Redeemed".equalsIgnoreCase(status)) {
                        badge.getStyleClass().add("badge-neutral");
                    } else if ("Voided".equalsIgnoreCase(status) || "Cancelled".equalsIgnoreCase(status)) {
                        badge.getStyleClass().add("badge-danger");
                    } else {
                        badge.getStyleClass().add("badge-warning");
                    }
                    setGraphic(badge);
                    setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                    setAlignment(javafx.geometry.Pos.CENTER);
                }
            }
        });

        actionCol.setCellFactory(column -> new TableCell<SaleReturn, Void>() {
            private final Button printBtn = new Button("🖨️ Print");
            private final Button viewBtn = new Button("👁️ View");
            private final HBox container = new HBox(6, printBtn, viewBtn);
            {
                container.setAlignment(javafx.geometry.Pos.CENTER);
                printBtn.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-cursor: hand; -fx-background-radius: 4;");
                viewBtn.setStyle("-fx-background-color: #1f5f8b; -fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 3 8; -fx-cursor: hand; -fx-background-radius: 4;");

                printBtn.setOnAction(event -> {
                    SaleReturn selected = getTableView().getItems().get(getIndex());
                    if (selected != null) {
                        printCreditNote(selected);
                    }
                });
                viewBtn.setOnAction(event -> {
                    SaleReturn selected = getTableView().getItems().get(getIndex());
                    if (selected != null) {
                        viewReturnDetails(selected);
                    }
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    setGraphic(container);
                }
            }
        });

        // Double-click to view details
        returnTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && returnTable.getSelectionModel().getSelectedItem() != null) {
                viewReturnDetails(returnTable.getSelectionModel().getSelectedItem());
            }
        });
    }

    @FXML
    private void handleViewDetails() {
        SaleReturn selected = returnTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select a return record to view details.", Alert.AlertType.WARNING);
            return;
        }
        viewReturnDetails(selected);
    }

    private void viewReturnDetails(SaleReturn selected) {
        beginBusy();
        Task<List<com.saitech.pos.model.SaleReturnItem>> loadTask = new Task<>() {
            @Override
            protected List<com.saitech.pos.model.SaleReturnItem> call() {
                return saleDAO.getReturnItems(selected.getId());
            }

            @Override
            protected void succeeded() {
                endBusy();
                StringBuilder sb = new StringBuilder("Items in Return: " + selected.getReturnNo() + "\n\n");
                for (com.saitech.pos.model.SaleReturnItem item : getValue()) {
                    sb.append(item.getItemName()).append(" (Batch: ").append(item.getBatchNo())
                            .append(") - Net Qty: ").append(item.getTotalPieces()).append(" pcs")
                            .append(", Rate: ").append(item.getMrp()).append("\n");
                }
                showAlert("Return Details", sb.toString(), Alert.AlertType.INFORMATION);
            }

            @Override
            protected void failed() {
                endBusy();
                logger.error("Could not load return details for {}", selected.getReturnNo(), getException());
                showAlert("Error", "Could not load return details.", Alert.AlertType.ERROR);
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void loadReturns() {
        long requestVersion = returnLoadRequestVersion.incrementAndGet();
        final String query = searchField != null ? searchField.getText() : null;
        final int offset = currentPage * ITEMS_PER_PAGE;
        beginBusy();
        returnTable.setPlaceholder(new Label("Loading return history..."));

        record ReturnPage(List<SaleReturn> rows, int totalCount) {}

        Task<ReturnPage> loadTask = new Task<>() {
            @Override
            protected ReturnPage call() {
                CompletableFuture<List<SaleReturn>> rowsFuture = CompletableFuture.supplyAsync(
                        () -> saleDAO.getReturnsPage(query, offset, ITEMS_PER_PAGE),
                        BACKGROUND_EXECUTOR);
                CompletableFuture<Integer> countFuture = CompletableFuture.supplyAsync(
                        () -> saleDAO.getReturnCount(query),
                        BACKGROUND_EXECUTOR);
                return new ReturnPage(rowsFuture.join(), countFuture.join());
            }

            @Override
            protected void succeeded() {
                if (requestVersion != returnLoadRequestVersion.get()) {
                    endBusy();
                    return;
                }
                ReturnPage page = getValue();
                totalReturns = page.totalCount();
                returnList.setAll(page.rows());
                updatePaginationUI();
                if (returnList.isEmpty()) {
                    returnTable.setPlaceholder(new Label("No returns found."));
                }
                endBusy();
            }

            @Override
            protected void failed() {
                if (requestVersion != returnLoadRequestVersion.get()) {
                    endBusy();
                    return;
                }
                logger.error("Failed to load return history", getException());
                returnTable.setPlaceholder(new Label("Error loading return history."));
                endBusy();
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    public void handleSearch() {
        currentPage = 0;
        loadReturns();
    }

    @FXML
    private void handlePreviousPage() {
        if (currentPage > 0) {
            currentPage--;
            loadReturns();
        }
    }

    @FXML
    private void handleNextPage() {
        if ((currentPage + 1) * ITEMS_PER_PAGE < totalReturns) {
            currentPage++;
            loadReturns();
        }
    }

    private void updatePaginationUI() {
        int start = totalReturns == 0 ? 0 : (currentPage * ITEMS_PER_PAGE) + 1;
        int end = Math.min((currentPage + 1) * ITEMS_PER_PAGE, totalReturns);
        if (paginationLabel != null) {
            paginationLabel.setText(totalReturns == 0
                    ? "Showing 0-0 of 0 returns"
                    : String.format("Showing %d-%d of %d returns", start, end, totalReturns));
        }
        if (prevPageBtn != null) {
            prevPageBtn.setDisable(currentPage == 0);
        }
        if (nextPageBtn != null) {
            nextPageBtn.setDisable(end >= totalReturns);
        }
    }

    @FXML
    private void handlePrint() {
        SaleReturn selected = returnTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select a return record to print.", Alert.AlertType.WARNING);
            return;
        }
        printCreditNote(selected);
    }

    private void printCreditNote(SaleReturn selected) {
        record PrintContext(List<com.saitech.pos.model.SaleReturnItem> items,
                            com.saitech.pos.model.SaleInvoice invoice) {}

        beginBusy();
        Task<PrintContext> loadTask = new Task<>() {
            @Override
            protected PrintContext call() {
                return new PrintContext(
                        saleDAO.getReturnItems(selected.getId()),
                        saleDAO.getInvoiceById(selected.getSalesId()));
            }

            @Override
            protected void succeeded() {
                endBusy();
                PrintContext context = getValue();
                selected.setItems(context.items());
                String customerName = (context.invoice() != null && context.invoice().getCustomerName() != null)
                        ? context.invoice().getCustomerName()
                        : "Walk-in Patient";

                try {
                    javafx.stage.Stage previewStage = new javafx.stage.Stage();
                    previewStage.setTitle("Print Preview - Credit Note");
                    previewStage.initModality(javafx.stage.Modality.WINDOW_MODAL);
                    previewStage.initOwner(searchField.getScene().getWindow());

                    VBox previewContent = (VBox) com.saitech.pos.util.PrinterUtil.createCreditNoteContent(selected, customerName);

                    ScrollPane scrollPane = new ScrollPane(previewContent);
                    scrollPane.setFitToWidth(true);
                    scrollPane.setStyle("-fx-background-color: white;");
                    scrollPane.setPrefViewportWidth(820);
                    scrollPane.setPrefViewportHeight(900);

                    Button printButton = new Button("🖨️ Print Credit Note");
                    printButton.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
                    printButton.setOnAction(e -> {
                        com.saitech.pos.util.PrinterUtil.printCreditNote(selected, customerName);
                        previewStage.close();
                    });

                    Button savePdfButton = new Button("Save PDF");
                    savePdfButton.setStyle("-fx-background-color: #1f5f8b; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
                    savePdfButton.setOnAction(e -> {
                        savePdfButton.setDisable(true);
                        com.saitech.pos.util.PrinterUtil.exportCreditNoteToPdf(
                                selected,
                                customerName,
                                exported -> savePdfButton.setDisable(false));
                    });

                    Button closeButton = new Button("Close");
                    closeButton.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
                    closeButton.setOnAction(e -> previewStage.close());

                    HBox buttonBar = new HBox(15, printButton, savePdfButton, closeButton);
                    buttonBar.setAlignment(javafx.geometry.Pos.CENTER);
                    buttonBar.setPadding(new Insets(10));
                    buttonBar.setStyle("-fx-background-color: #f5f5f5;");

                    VBox root = new VBox(0, scrollPane, buttonBar);
                    javafx.scene.Scene scene = new javafx.scene.Scene(root, 900, 980);
                    UiUtil.applyAppStyles(getClass(), scene);
                    previewStage.setScene(scene);
                    previewStage.showAndWait();
                } catch (Exception e) {
                    logger.error("Could not load credit note preview for return {}", selected.getReturnNo(), e);
                    showAlert("Error", "Could not load Credit Note preview.", Alert.AlertType.ERROR);
                }
            }

            @Override
            protected void failed() {
                endBusy();
                logger.error("Could not load print data for return {}", selected.getReturnNo(), getException());
                showAlert("Error", "Could not load Credit Note preview.", Alert.AlertType.ERROR);
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void beginBusy() {
        busyDepth++;
        if (searchBtn != null) {
            searchBtn.setDisable(true);
        }
        if (prevPageBtn != null) {
            prevPageBtn.setDisable(true);
        }
        if (nextPageBtn != null) {
            nextPageBtn.setDisable(true);
        }
        returnTable.setDisable(true);
    }

    private void endBusy() {
        busyDepth = Math.max(0, busyDepth - 1);
        if (busyDepth == 0) {
            if (searchBtn != null) {
                searchBtn.setDisable(false);
            }
            updatePaginationUI();
            returnTable.setDisable(false);
        }
    }

    private void showAlert(String title, String content, Alert.AlertType type) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        UiUtil.styleAlert(getClass(), alert);
        alert.showAndWait();
    }
}
