package com.saitech.pos.controller;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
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
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ReturnHistoryController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(ReturnHistoryController.class);

    @FXML
    private VBox rootContainer;
    @FXML
    private TextField searchField;
    @FXML
    private Button searchBtn;
    @FXML
    private TableView<SaleReturn> returnTable;
    @FXML
    private TableColumn<SaleReturn, String> returnNoCol;
    @FXML
    private TableColumn<SaleReturn, LocalDateTime> dateCol;
    @FXML
    private TableColumn<SaleReturn, String> invoiceNoCol;
    @FXML
    private TableColumn<SaleReturn, Double> amountCol;
    @FXML
    private TableColumn<SaleReturn, String> reasonCol;

    private SaleDAO saleDAO = new SaleDAO();
    private ObservableList<SaleReturn> returnList = FXCollections.observableArrayList();
    private final AtomicLong returnLoadRequestVersion = new AtomicLong();
    private int busyDepth;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        returnTable.setItems(returnList);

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

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            filterReturns(newVal);
        });
    }

    private void setupTable() {
        returnNoCol.setCellValueFactory(new PropertyValueFactory<>("returnNo"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("returnDate"));
        invoiceNoCol.setCellValueFactory(new PropertyValueFactory<>("salesInvoiceNo"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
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

        // Double-click to view details
        returnTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && returnTable.getSelectionModel().getSelectedItem() != null) {
                handleViewDetails();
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
                            .append(") - Qty: ").append(item.getQuantity())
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
        beginBusy();
        returnTable.setPlaceholder(new Label("Loading return history..."));

        Task<List<SaleReturn>> loadTask = new Task<>() {
            @Override
            protected List<SaleReturn> call() {
                return saleDAO.getAllReturns();
            }

            @Override
            protected void succeeded() {
                if (requestVersion != returnLoadRequestVersion.get()) {
                    endBusy();
                    return;
                }
                returnList.setAll(getValue());
                applyCurrentFilter();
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
        loadReturns();
        applyCurrentFilter();
    }

    private void applyCurrentFilter() {
        filterReturns(searchField != null ? searchField.getText() : "");
    }

    private void filterReturns(String query) {
        if (query == null || query.isEmpty()) {
            returnTable.setItems(returnList);
            return;
        }

        String lowerQuery = query.toLowerCase();
        ObservableList<SaleReturn> filteredList = returnList.stream()
                .filter(r -> (r.getReturnNo() != null && r.getReturnNo().toLowerCase().contains(lowerQuery)) ||
                        (r.getSalesInvoiceNo() != null && r.getSalesInvoiceNo().toLowerCase().contains(lowerQuery)))
                .collect(Collectors.toCollection(FXCollections::observableArrayList));
        returnTable.setItems(filteredList);
    }

    @FXML
    private void handlePrint() {
        SaleReturn selected = returnTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select a return record to print.", Alert.AlertType.WARNING);
            return;
        }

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
                    scrollPane.setPrefViewportWidth(400);
                    scrollPane.setPrefViewportHeight(600);

                    Button printButton = new Button("🖨️ Print Credit Note");
                    printButton.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
                    printButton.setOnAction(e -> {
                        com.saitech.pos.util.PrinterUtil.printCreditNote(selected, customerName);
                        previewStage.close();
                    });

                    Button closeButton = new Button("Close");
                    closeButton.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 20; -fx-cursor: hand;");
                    closeButton.setOnAction(e -> previewStage.close());

                    HBox buttonBar = new HBox(15, printButton, closeButton);
                    buttonBar.setAlignment(javafx.geometry.Pos.CENTER);
                    buttonBar.setPadding(new Insets(10));
                    buttonBar.setStyle("-fx-background-color: #f5f5f5;");

                    VBox root = new VBox(0, scrollPane, buttonBar);
                    javafx.scene.Scene scene = new javafx.scene.Scene(root, 450, 700);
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
        returnTable.setDisable(true);
    }

    private void endBusy() {
        busyDepth = Math.max(0, busyDepth - 1);
        if (busyDepth == 0) {
            if (searchBtn != null) {
                searchBtn.setDisable(false);
            }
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
