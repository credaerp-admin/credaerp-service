package com.saitech.pos.controller;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
import javafx.animation.PauseTransition;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.application.Platform;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.geometry.Insets;
import javafx.geometry.Rectangle2D;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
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
    private TableColumn<SaleReturn, String> mobileCol;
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
        mobileCol.setCellValueFactory(cell -> {
            String phone = cell.getValue().getCustomerPhone();
            return new SimpleStringProperty(phone == null || phone.isBlank() ? "—" : phone);
        });
        amountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        amountCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());
        balanceCol.setCellValueFactory(new PropertyValueFactory<>("redeemableAmount"));
        balanceCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());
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
        Task<List<SaleReturnItem>> loadTask = new Task<>() {
            @Override
            protected List<SaleReturnItem> call() {
                return saleDAO.getReturnItems(selected.getId());
            }

            @Override
            protected void succeeded() {
                endBusy();
                List<SaleReturnItem> items = getValue();
                showReturnDetailsDialog(selected, items);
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

    private void showReturnDetailsDialog(SaleReturn selected, List<SaleReturnItem> items) {
        if (selected == null) {
            return;
        }

        Stage dialogStage = new Stage();
        dialogStage.setTitle("Sale Return Details - " + selected.getReturnNo());
        dialogStage.initModality(Modality.WINDOW_MODAL);
        Window owner = (searchField != null && searchField.getScene() != null)
                ? searchField.getScene().getWindow()
                : UiUtil.getActiveWindow();
        if (owner != null) {
            dialogStage.initOwner(owner);
        }

        // Header Card
        VBox headerCard = new VBox(8);
        headerCard.setStyle("-fx-background-color: #f8fafc; -fx-padding: 14 16; -fx-background-radius: 8; -fx-border-color: #e2e8f0; -fx-border-radius: 8; -fx-border-width: 1;");

        HBox titleRow = new HBox(12);
        titleRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        Label titleLabel = new Label("Return: " + selected.getReturnNo());
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #1e293b;");

        String status = selected.getCreditStatus() != null ? selected.getCreditStatus().toUpperCase() : "AVAILABLE";
        Label statusBadge = new Label(status);
        if ("REDEEMED".equalsIgnoreCase(status)) {
            statusBadge.setStyle("-fx-background-color: #fee2e2; -fx-text-fill: #991b1b; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 12; -fx-font-size: 11px;");
        } else {
            statusBadge.setStyle("-fx-background-color: #dcfce7; -fx-text-fill: #166534; -fx-font-weight: bold; -fx-padding: 3 8; -fx-background-radius: 12; -fx-font-size: 11px;");
        }

        Region titleSpacer = new Region();
        HBox.setHgrow(titleSpacer, Priority.ALWAYS);

        DateTimeFormatter dtf = DateTimeFormatter.ofPattern("dd/MM/yyyy hh:mm a");
        Label dateLabel = new Label(selected.getReturnDate() != null
                ? selected.getReturnDate().format(dtf)
                : "—");
        dateLabel.setStyle("-fx-text-fill: #64748b; -fx-font-size: 12px;");
        titleRow.getChildren().addAll(titleLabel, statusBadge, titleSpacer, dateLabel);

        // Details Grid
        GridPane grid = new GridPane();
        grid.setHgap(24);
        grid.setVgap(6);

        Label invLbl = new Label("Original Invoice:");
        invLbl.setStyle("-fx-text-fill: #64748b; -fx-font-size: 12px;");
        Label invVal = new Label(selected.getSalesInvoiceNo() != null ? selected.getSalesInvoiceNo() : "—");
        invVal.setStyle("-fx-text-fill: #1e293b; -fx-font-weight: bold; -fx-font-size: 12px;");

        Label phoneLbl = new Label("Customer Phone:");
        phoneLbl.setStyle("-fx-text-fill: #64748b; -fx-font-size: 12px;");
        Label phoneVal = new Label(selected.getCustomerPhone() != null && !selected.getCustomerPhone().isBlank()
                ? selected.getCustomerPhone()
                : "Walk-in");
        phoneVal.setStyle("-fx-text-fill: #1e293b; -fx-font-weight: bold; -fx-font-size: 12px;");

        Label modeLbl = new Label("Refund Mode:");
        modeLbl.setStyle("-fx-text-fill: #64748b; -fx-font-size: 12px;");
        Label modeVal = new Label(selected.getRefundMode() != null ? selected.getRefundMode() : "Credit Note");
        modeVal.setStyle("-fx-text-fill: #1e293b; -fx-font-weight: bold; -fx-font-size: 12px;");

        Label reasonLbl = new Label("Reason:");
        reasonLbl.setStyle("-fx-text-fill: #64748b; -fx-font-size: 12px;");
        Label reasonVal = new Label(selected.getReason() != null && !selected.getReason().isBlank()
                ? selected.getReason()
                : "—");
        reasonVal.setStyle("-fx-text-fill: #1e293b; -fx-font-size: 12px;");

        grid.add(invLbl, 0, 0); grid.add(invVal, 1, 0);
        grid.add(phoneLbl, 2, 0); grid.add(phoneVal, 3, 0);
        grid.add(modeLbl, 0, 1); grid.add(modeVal, 1, 1);
        grid.add(reasonLbl, 2, 1); grid.add(reasonVal, 3, 1);

        headerCard.getChildren().addAll(titleRow, grid);

        // Table for items
        TableView<SaleReturnItem> itemsTable = new TableView<>();
        itemsTable.setPlaceholder(new Label("No items in this return."));
        VBox.setVgrow(itemsTable, Priority.ALWAYS);

        TableColumn<SaleReturnItem, Number> idxCol = new TableColumn<>("#");
        idxCol.setPrefWidth(40);
        idxCol.setResizable(false);
        idxCol.setCellValueFactory(column -> new SimpleIntegerProperty(itemsTable.getItems().indexOf(column.getValue()) + 1));
        idxCol.setStyle("-fx-alignment: CENTER;");

        TableColumn<SaleReturnItem, String> itemCol = new TableColumn<>("Item Name");
        itemCol.setPrefWidth(260);
        itemCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getItemName() != null ? cell.getValue().getItemName() : "—"));
        itemCol.setCellFactory(col -> new TableCell<>() {
            private final Label lbl = new Label();
            {
                lbl.setWrapText(true);
                lbl.setStyle("-fx-font-weight: bold; -fx-text-fill: #1e293b;");
            }
            @Override
            protected void updateItem(String val, boolean empty) {
                super.updateItem(val, empty);
                if (empty || val == null) {
                    setGraphic(null);
                } else {
                    lbl.setText(val);
                    setGraphic(lbl);
                }
            }
        });

        TableColumn<SaleReturnItem, String> batchCol = new TableColumn<>("Batch");
        batchCol.setPrefWidth(100);
        batchCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getBatchNo() != null ? cell.getValue().getBatchNo() : "—"));
        batchCol.setStyle("-fx-alignment: CENTER;");

        DateTimeFormatter expFormat = DateTimeFormatter.ofPattern("MM/yy");
        TableColumn<SaleReturnItem, String> expCol = new TableColumn<>("Expiry");
        expCol.setPrefWidth(85);
        expCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getExpiryDate() != null
                        ? cell.getValue().getExpiryDate().format(expFormat)
                        : "—"));
        expCol.setStyle("-fx-alignment: CENTER;");

        TableColumn<SaleReturnItem, String> qtyCol = new TableColumn<>("Return Qty");
        qtyCol.setPrefWidth(95);
        qtyCol.setCellValueFactory(cell -> {
            SaleReturnItem item = cell.getValue();
            int pieces = item.getTotalPieces();
            if (pieces > 0) {
                return new SimpleStringProperty(pieces + " pcs");
            } else if (item.getQuantity() > 0) {
                return new SimpleStringProperty(item.getQuantity() + " pack");
            }
            return new SimpleStringProperty("0");
        });
        qtyCol.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<SaleReturnItem, String> rateCol = new TableColumn<>("Rate (MRP)");
        rateCol.setPrefWidth(95);
        rateCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getMrp() != null ? String.format("₹%.2f", cell.getValue().getMrp()) : "₹0.00"));
        rateCol.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<SaleReturnItem, String> amtCol = new TableColumn<>("Amount");
        amtCol.setPrefWidth(105);
        amtCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getNetAmount() != null ? String.format("₹%.2f", cell.getValue().getNetAmount()) : "₹0.00"));
        amtCol.setStyle("-fx-alignment: CENTER-RIGHT; -fx-font-weight: bold;");

        itemsTable.getColumns().addAll(List.of(idxCol, itemCol, batchCol, expCol, qtyCol, rateCol, amtCol));
        if (items != null) {
            itemsTable.setItems(FXCollections.observableArrayList(items));
        }

        // Summary Card at bottom
        HBox summaryCard = new HBox(20);
        summaryCard.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        summaryCard.setPadding(new Insets(10, 16, 10, 16));
        summaryCard.setStyle("-fx-background-color: #f1f5f9; -fx-background-radius: 6;");

        int totalPcs = items != null ? items.stream().mapToInt(SaleReturnItem::getTotalPieces).sum() : 0;
        Label countLabel = new Label((items != null ? items.size() : 0) + " Item(s), " + totalPcs + " Pcs");
        countLabel.setStyle("-fx-text-fill: #475569; -fx-font-size: 13px;");

        Region sumSpacer = new Region();
        HBox.setHgrow(sumSpacer, Priority.ALWAYS);

        Label netLabel = new Label("Total Return Amount: ");
        netLabel.setStyle("-fx-font-size: 13px; -fx-text-fill: #334155;");

        Label netValLabel = new Label(String.format("₹%.2f", selected.getNetAmount() != null ? selected.getNetAmount() : BigDecimal.ZERO));
        netValLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #0f766e;");

        summaryCard.getChildren().addAll(countLabel, sumSpacer, netLabel, netValLabel);

        // Action Buttons
        Button printBtn = new Button("🖨️ Print Credit Note");
        printBtn.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 13px; -fx-font-weight: bold; -fx-padding: 8 18; -fx-cursor: hand; -fx-background-radius: 4;");
        printBtn.setOnAction(e -> printCreditNote(selected));

        Button closeBtn = new Button("Close");
        closeBtn.setStyle("-fx-background-color: #64748b; -fx-text-fill: white; -fx-font-size: 13px; -fx-font-weight: bold; -fx-padding: 8 18; -fx-cursor: hand; -fx-background-radius: 4;");
        closeBtn.setOnAction(e -> dialogStage.close());

        HBox buttonBar = new HBox(12, printBtn, closeBtn);
        buttonBar.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        buttonBar.setPadding(new Insets(8, 0, 0, 0));

        VBox layout = new VBox(12, headerCard, itemsTable, summaryCard, buttonBar);
        layout.setPadding(new Insets(16));
        layout.setStyle("-fx-background-color: #ffffff;");

        Screen screen = UiUtil.getScreenForWindow(dialogStage.getOwner());
        Rectangle2D bounds = screen.getVisualBounds();
        double targetWidth = Math.min(840, bounds.getWidth() * 0.90);
        double targetHeight = Math.min(560, bounds.getHeight() * 0.82);

        Scene scene = new Scene(layout, targetWidth, targetHeight);
        UiUtil.applyAppStyles(getClass(), scene);
        dialogStage.setScene(scene);
        dialogStage.setMinWidth(650);
        dialogStage.setMinHeight(400);
        dialogStage.showAndWait();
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
                    ? "Showing 0–0 of 0 returns"
                    : String.format("Showing %d–%d of %d returns", start, end, totalReturns));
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
        record PrintContext(List<SaleReturnItem> items,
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
                String customerPhone = (context.invoice() != null && context.invoice().getCustomerPhone() != null)
                        ? context.invoice().getCustomerPhone()
                        : selected.getCustomerPhone();

                try {
                    Stage previewStage = new Stage();
                    previewStage.setTitle("Print Preview - Credit Note " + selected.getReturnNo());
                    previewStage.initModality(Modality.WINDOW_MODAL);
                    Window ownerWindow = (searchField != null && searchField.getScene() != null)
                            ? searchField.getScene().getWindow()
                            : UiUtil.getActiveWindow();
                    if (ownerWindow != null) {
                        previewStage.initOwner(ownerWindow);
                    }

                    VBox previewContent = (VBox) com.saitech.pos.util.PrinterUtil.createCreditNoteContent(selected, customerName);

                    ScrollPane scrollPane = new ScrollPane(previewContent);
                    scrollPane.setFitToWidth(true);
                    scrollPane.setStyle("-fx-background-color: white;");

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

                    Button whatsappButton = new Button("Send to WhatsApp");
                    whatsappButton.setStyle("-fx-background-color: #25D366; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
                    whatsappButton.setOnAction(e -> com.saitech.pos.util.WhatsAppUtil.sendCreditNoteViaWhatsApp(
                            selected,
                            customerName,
                            customerPhone));

                    Button closeButton = new Button("Close");
                    closeButton.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
                    closeButton.setOnAction(e -> previewStage.close());

                    HBox buttonBar = new HBox(15, printButton, savePdfButton, whatsappButton, closeButton);
                    buttonBar.setAlignment(javafx.geometry.Pos.CENTER);
                    buttonBar.setPadding(new Insets(10));
                    buttonBar.setStyle("-fx-background-color: #f5f5f5;");

                    UiUtil.showResponsivePreviewModal(
                            previewStage,
                            ownerWindow,
                            scrollPane,
                            buttonBar,
                            "Print Preview - Credit Note " + selected.getReturnNo());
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
