package com.saitech.pos.controller;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.PrinterUtil;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.stream.Collectors;

public class InvoiceHistoryController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(InvoiceHistoryController.class);

    @FXML
    private TextField searchField;
    @FXML
    private DatePicker startDate;
    @FXML
    private DatePicker endDate;
    @FXML
    private TableView<SaleInvoice> invoiceTable;
    @FXML
    private TableColumn<SaleInvoice, String> invoiceNoCol;
    @FXML
    private TableColumn<SaleInvoice, LocalDateTime> dateCol;
    @FXML
    private TableColumn<SaleInvoice, String> customerCol;
    @FXML
    private TableColumn<SaleInvoice, Double> amountCol;
    @FXML
    private TableColumn<SaleInvoice, String> statusCol;
    @FXML
    private ProgressIndicator historyProgress;

    private SaleDAO saleDAO = new SaleDAO();
    private ObservableList<SaleInvoice> invoiceList = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        startDate.setValue(LocalDate.now().minusDays(30));
        endDate.setValue(LocalDate.now());
        loadInvoices();
        logger.info("InvoiceHistoryController initialized.");

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            filterInvoices(newVal);
        });
    }

    private void setupTable() {
        invoiceNoCol.setCellValueFactory(new PropertyValueFactory<>("invoiceNo"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("invoiceDate"));
        customerCol.setCellValueFactory(new PropertyValueFactory<>("customerName"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        statusCol.setCellValueFactory(new PropertyValueFactory<>("status"));

        dateCol.setCellFactory(column -> new TableCell<SaleInvoice, LocalDateTime>() {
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
    }

    private void loadInvoices() {
        setUIBusy(true);
        LocalDateTime start = startDate.getValue().atStartOfDay();
        LocalDateTime end = endDate.getValue().atTime(LocalTime.MAX);
        
        javafx.concurrent.Task<List<SaleInvoice>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<SaleInvoice> call() throws Exception {
                return saleDAO.getInvoicesByDateRange(start, end);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                invoiceList.setAll(getValue());
                invoiceTable.setItems(invoiceList);
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Failed to load invoices", getException());
                showAlert("Error", "Could not load invoice history.");
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    public void handleSearch() {
        loadInvoices();
    }

    private void filterInvoices(String query) {
        if (query == null || query.isEmpty()) {
            invoiceTable.setItems(invoiceList);
            return;
        }

        String lowerQuery = query.toLowerCase();
        ObservableList<SaleInvoice> filteredList = invoiceList.stream()
                .filter(i -> i.getInvoiceNo().toLowerCase().contains(lowerQuery) ||
                        (i.getCustomerName() != null && i.getCustomerName().toLowerCase().contains(lowerQuery)))
                .collect(Collectors.toCollection(FXCollections::observableArrayList));
        invoiceTable.setItems(filteredList);
    }

    @FXML
    private void handleReprint() {
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            setUIBusy(true);
            javafx.concurrent.Task<SaleInvoice> fetchTask = new javafx.concurrent.Task<>() {
                @Override
                protected SaleInvoice call() throws Exception {
                    return saleDAO.getInvoiceById(selected.getId());
                }

                @Override
                protected void succeeded() {
                    setUIBusy(false);
                    PrinterUtil.printInvoice(getValue());
                }

                @Override
                protected void failed() {
                    setUIBusy(false);
                    logger.error("Failed to fetch invoice for reprint", getException());
                    showAlert("Error", "Could not load invoice data for printing.");
                }
            };
            AppExecutor.runTask(fetchTask);
        } else {
            showAlert("No Selection", "Please select an invoice to reprint.");
        }
    }

    @FXML
    private void handleCancel() {
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select an invoice to cancel.");
            return;
        }

        if ("Cancelled".equals(selected.getStatus())) {
            showAlert("Action Prevented", "This invoice is already cancelled.");
            return;
        }

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Confirm Cancellation");
        alert.setHeaderText("Cancel Invoice " + selected.getInvoiceNo() + "?");
        alert.setContentText("This will reverse item stocks and mark the invoice as cancelled. Continue?");

        Optional<ButtonType> result = alert.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            setUIBusy(true);
            javafx.concurrent.Task<Boolean> cancelTask = new javafx.concurrent.Task<>() {
                @Override
                protected Boolean call() throws Exception {
                    return saleDAO.cancelInvoice(selected.getId());
                }

                @Override
                protected void succeeded() {
                    setUIBusy(false);
                    if (getValue()) {
                        loadInvoices();
                        showAlert("Success", "Invoice cancelled successfully.");
                    } else {
                        showAlert("Error", "Could not cancel the invoice.");
                    }
                }

                @Override
                protected void failed() {
                    setUIBusy(false);
                    logger.error("Error during invoice cancellation", getException());
                    showAlert("Error", "An unexpected error occurred during cancellation.");
                }
            };
            AppExecutor.runTask(cancelTask);
        }
    }

    private POSMainController parentController;

    public void setParentController(POSMainController parentController) {
        this.parentController = parentController;
    }

    @FXML
    private void handleReturn() {
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            if (parentController != null) {
                parentController.switchToReturnTab(selected.getInvoiceNo());
            } else {
                showAlert("Feature Ready", "Select this invoice in the 'Sales Return' tab to process a return.");
            }
        } else {
            showAlert("No Selection", "Please select an invoice for return.");
        }
    }

    private void setUIBusy(boolean busy) {
        if (historyProgress != null) historyProgress.setVisible(busy);
        invoiceTable.setDisable(busy);
        searchField.setDisable(busy);
    }

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }
}
