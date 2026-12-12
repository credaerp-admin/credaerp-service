package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.model.Customer;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.TableFormatUtil;
import com.saitech.pos.model.ColumnType;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.net.URL;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.Executor;
import javafx.animation.PauseTransition;
import javafx.util.Duration;
import javafx.geometry.Pos;
import javafx.scene.layout.HBox;
import java.util.concurrent.atomic.AtomicLong;
import java.io.File;
import javafx.stage.FileChooser;
import com.saitech.pos.util.MigrationExporter;

public class CustomerMasterController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(CustomerMasterController.class);
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::execute;

    @FXML
    private Label headerLabel;
    @FXML
    private TextField searchField;
    @FXML
    private TableView<Customer> customerTable;
    @FXML
    private TableColumn<Customer, Integer> idCol;
    @FXML
    private TableColumn<Customer, String> nameCol;
    @FXML
    private TableColumn<Customer, String> phoneCol;
    @FXML
    private TableColumn<Customer, String> emailCol;
    @FXML
    private TableColumn<Customer, String> gstCol;
    @FXML
    private TableColumn<Customer, String> customerTypeCol;
    @FXML
    private TableColumn<Customer, java.math.BigDecimal> creditLimitCol;
    @FXML
    private TableColumn<Customer, java.math.BigDecimal> creditCol;
    @FXML
    private TableColumn<Customer, String> addressCol;
    @FXML
    private TableColumn<Customer, String> doctorCol;
    @FXML
    private TableColumn<Customer, String> dateCol;
    @FXML
    private TableColumn<Customer, Void> actionCol;
    @FXML
    private ProgressIndicator loadingIndicator;
    @FXML
    private Label paginationLabel;
    @FXML
    private Button prevPageBtn;
    @FXML
    private Button nextPageBtn;
    @FXML
    private Button newCustomerBtn;
    @FXML
    private Button receiveCustomerPaymentBtn;
    @FXML
    private Button editCustomerBtn;
    @FXML
    private Button deleteCustomerBtn;

    private int currentPage = 0;
    private static final int ITEMS_PER_PAGE = 10; // Global rule: 10 records per page
    private int totalCustomers = 0;
    private PauseTransition searchDebounce;
    private final AtomicLong customerLoadRequestVersion = new AtomicLong();

    private CustomerDAO customerDAO = new CustomerDAO();
    private ObservableList<Customer> customerList = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.MASTER_DATA_EDIT, null)) return;
        setupTable();
        
        searchDebounce = new PauseTransition(Duration.millis(300));
        searchDebounce.setOnFinished(e -> {
            currentPage = 0;
            loadCustomers();
        });

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            searchDebounce.playFromStart();
        });

        applyTerminology();
        loadCustomers();
    }

    private void applyTerminology() {
        String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
        String upperTerm = term.toUpperCase();
        
        headerLabel.setText(term + " Master");
        newCustomerBtn.setText("➕ NEW " + upperTerm);
        searchField.setPromptText("Search " + term + "s by Name, Phone, Email or ID...");
        nameCol.setText(term + " Name");
        
        // Hide doctor column if not enabled for this vertical
        if (!com.saitech.pos.util.FeatureFlags.isDoctorEnabled()) {
            doctorCol.setVisible(false);
        }
    }

    private void setupTable() {
        idCol.setCellValueFactory(new PropertyValueFactory<>("id"));
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        phoneCol.setCellValueFactory(new PropertyValueFactory<>("phone"));
        emailCol.setCellValueFactory(new PropertyValueFactory<>("email"));
        gstCol.setCellValueFactory(new PropertyValueFactory<>("gstNo"));
        boolean showPartyCols = com.saitech.pos.util.Capabilities.supportsPartyPricing();
        if (customerTypeCol != null) {
            customerTypeCol.setVisible(showPartyCols);
            customerTypeCol.setCellValueFactory(cellData -> {
                Customer c = cellData.getValue();
                String t = (c != null && "WHOLESALE".equalsIgnoreCase(c.getCustomerType()))
                        ? "Wholesale" : "Retail";
                return new javafx.beans.property.SimpleStringProperty(t);
            });
        }
        creditCol.setCellValueFactory(new PropertyValueFactory<>("creditBalance"));
        if (creditLimitCol != null) {
            creditLimitCol.setVisible(showPartyCols);
            creditLimitCol.setCellValueFactory(new PropertyValueFactory<>("creditLimit"));
            creditLimitCol.setCellFactory(column -> new TableCell<Customer, java.math.BigDecimal>() {
                @Override
                protected void updateItem(java.math.BigDecimal item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null || item.compareTo(java.math.BigDecimal.ZERO) <= 0
                            ? (empty ? null : "-")
                            : String.format("%,.2f", item));
                }
            });
        }
        addressCol.setCellValueFactory(new PropertyValueFactory<>("address"));
        doctorCol.setCellValueFactory(new PropertyValueFactory<>("doctorName"));

        // Apply wrapping and formatting
        TableFormatUtil.setupRichCellFactory(nameCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(phoneCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(emailCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(gstCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(addressCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(doctorCol, ColumnType.TEXT);
        dateCol.setCellValueFactory(new PropertyValueFactory<>("createdAt"));
        dateCol.setCellFactory(column -> new TableCell<Customer, String>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    try {
                        // Handle ISO 8601 (T) or standard SQL space formats
                        String cleanDate = item.split("[ T]")[0]; 
                        // Convert yyyy-MM-dd to dd-MMM-yyyy for better readability
                        String[] parts = cleanDate.split("-");
                        if (parts.length == 3) {
                            String year = parts[0];
                            String month = parts[1];
                            String day = parts[2];
                            String[] months = {"", "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
                            int m = Integer.parseInt(month);
                            setText(day + "-" + months[m] + "-" + year);
                        } else {
                            setText(cleanDate);
                        }
                    } catch (Exception e) {
                        setText(item);
                    }
                }
            }
        });

        // Custom formatting for Credit Balance with row selection awareness
        creditCol.setCellFactory(column -> new TableCell<Customer, java.math.BigDecimal>() {
            private final javafx.beans.InvalidationListener rowSelectionListener = obs -> updateCreditStyle(getItem());

            {
                tableRowProperty().addListener((obs, oldRow, newRow) -> {
                    if (oldRow != null) {
                        oldRow.selectedProperty().removeListener(rowSelectionListener);
                    }
                    if (newRow != null) {
                        newRow.selectedProperty().addListener(rowSelectionListener);
                        updateCreditStyle(getItem());
                    }
                });
            }

            @Override
            protected void updateItem(java.math.BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(String.format("Rs. %,.2f", item));
                    updateCreditStyle(item);
                }
            }

            private void updateCreditStyle(java.math.BigDecimal item) {
                if (isEmpty() || item == null) {
                    setStyle("");
                    return;
                }
                boolean rowSelected = getTableRow() != null && getTableRow().isSelected();
                if (rowSelected) {
                    setStyle("-fx-text-fill: white; -fx-font-weight: bold;");
                } else if (item.compareTo(java.math.BigDecimal.ZERO) > 0) {
                    setStyle("-fx-text-fill: #dc2626; -fx-font-weight: bold;");
                } else if (item.compareTo(java.math.BigDecimal.ZERO) < 0) {
                    setStyle("-fx-text-fill: #16a34a; -fx-font-weight: bold;");
                } else {
                    setStyle("");
                }
            }
        });

        // Double-click to edit patient
        customerTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && customerTable.getSelectionModel().getSelectedItem() != null) {
                handleEditCustomer();
            }
        });

        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button editBtn = new Button("Edit");
            private final Button payBtn = new Button("Pay");
            private final HBox actions = new HBox(6, editBtn, payBtn);
            {
                actions.setAlignment(Pos.CENTER);
                editBtn.getStyleClass().addAll("action-button", "primary");
                editBtn.setStyle("-fx-padding: 3 8; -fx-font-size: 11px;");
                editBtn.setOnAction(event -> {
                    Customer item = getTableView().getItems().get(getIndex());
                    customerTable.getSelectionModel().select(item);
                    handleEditCustomer();
                });

                payBtn.getStyleClass().addAll("action-button", "success");
                payBtn.setStyle("-fx-padding: 3 8; -fx-font-size: 11px;");
                payBtn.setOnAction(event -> {
                    Customer item = getTableView().getItems().get(getIndex());
                    customerTable.getSelectionModel().select(item);
                    handleReceivePayment();
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                    return;
                }
                Customer customer = getTableView().getItems().get(getIndex());
                payBtn.setDisable(customer == null
                        || customer.getCreditBalance() == null
                        || customer.getCreditBalance().compareTo(java.math.BigDecimal.ZERO) <= 0);
                setGraphic(actions);
            }
        });
    }

    private void loadCustomers() {
        setListBusy(true);
        customerTable.setPlaceholder(new Label("Loading " + com.saitech.pos.util.FeatureFlags.getCustomerTerm().toLowerCase() + "s..."));

        final String query = searchField.getText() != null ? searchField.getText().trim() : "";
        final int offset = currentPage * ITEMS_PER_PAGE;
        final long requestVersion = customerLoadRequestVersion.incrementAndGet();

        record CustomerPage(List<Customer> customers, int totalCount) {}

        javafx.concurrent.Task<CustomerPage> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected CustomerPage call() throws Exception {
                int count = customerDAO.getCustomerCount(query);
                List<Customer> list = customerDAO.getCustomersPage(query, offset, ITEMS_PER_PAGE);
                return new CustomerPage(list, count);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != customerLoadRequestVersion.get()) {
                    return;
                }
                CustomerPage page = getValue();
                totalCustomers = page.totalCount();
                customerList.setAll(page.customers());
                customerTable.setItems(customerList);
                if (page.customers().isEmpty()) {
                    String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
                    customerTable.setPlaceholder(new Label(query.isEmpty() ? "No " + term.toLowerCase() + "s found." : "No results for '" + query + "'"));
                }
                updatePaginationUI();
                setListBusy(false);
            }

            @Override
            protected void failed() {
                if (requestVersion != customerLoadRequestVersion.get()) {
                    return;
                }
                logger.error("Failed to load customers", getException());
                setListBusy(false);
                String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
                customerTable.setPlaceholder(new Label("Error loading " + term.toLowerCase() + "s."));
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void updatePaginationUI() {
        int start = totalCustomers == 0 ? 0 : currentPage * ITEMS_PER_PAGE + 1;
        int end = Math.min((currentPage + 1) * ITEMS_PER_PAGE, totalCustomers);
        paginationLabel.setText(String.format("Showing %d-%d of %d items", start, end, totalCustomers));
        
        prevPageBtn.setDisable(currentPage == 0);
        nextPageBtn.setDisable(end >= totalCustomers);
    }

    @FXML
    private void handlePreviousPage() {
        if (currentPage > 0) {
            currentPage--;
            loadCustomers();
        }
    }

    @FXML
    private void handleNextPage() {
        if ((currentPage + 1) * ITEMS_PER_PAGE < totalCustomers) {
            currentPage++;
            loadCustomers();
        }
    }

    @FXML
    public void handleSearch() {
        currentPage = 0;
        loadCustomers();
    }

    @FXML
    private void handleNewCustomer() {
        showCustomerForm(null);
    }

    @FXML
    private void handleEditCustomer() {
        Customer selected = customerTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            showCustomerForm(selected);
        } else {
            String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
            showAlert("No Selection", "Please select a " + term.toLowerCase() + " to edit.");
        }
    }

    @FXML
    private void handleDeleteCustomer() {
        Customer selected = customerTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
            showAlert("No Selection", "Please select a " + term.toLowerCase() + " to delete.");
            return;
        }
        if (selected.getCreditBalance() != null && selected.getCreditBalance().compareTo(java.math.BigDecimal.ZERO) > 0) {
            showAlert("Action Prevented", "This customer has an outstanding credit balance and cannot be deleted.");
            return;
        }

        String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Confirm Deletion");
        alert.setHeaderText("Delete " + term + " " + selected.getName() + "?");
        alert.setContentText("This will permanently remove the " + term.toLowerCase() + " only if there are no linked transactions. Continue?");

        Optional<ButtonType> result = alert.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            setListBusy(true);
            javafx.concurrent.Task<Boolean> deleteTask = new javafx.concurrent.Task<>() {
                @Override
                protected Boolean call() {
                    return customerDAO.deleteCustomer(selected.getId());
                }

                @Override
                protected void succeeded() {
                    setListBusy(false);
                    if (Boolean.TRUE.equals(getValue())) {
                        showAlert("Success", "Customer deleted successfully.");
                    } else {
                        showAlert("Delete Blocked", "Customer could not be deleted. Existing invoices or related records still reference this customer.");
                    }
                    loadCustomers();
                }

                @Override
                protected void failed() {
                    setListBusy(false);
                    logger.error("Failed to delete customer {}", selected.getId(), getException());
                    showAlert("Error", "Could not delete " + term.toLowerCase() + " record.");
                }
            };
            AppExecutor.runTask(deleteTask);
        }
    }

    @FXML
    private void handleReceivePayment() {
        Customer selected = customerTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
            showAlert("No Selection", "Please select a " + term.toLowerCase() + " to receive payment.");
            return;
        }
        if (selected.getCreditBalance() == null || selected.getCreditBalance().compareTo(java.math.BigDecimal.ZERO) <= 0) {
            showAlert("No Outstanding", "This customer has no pending credit balance.");
            return;
        }

        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/customer_payment.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Receive Customer Payment");
            UiUtil.configureModal(dialogStage, customerTable.getScene().getWindow());
            dialogStage.setScene(UiUtil.createStyledScene(getClass(), page));

            CustomerPaymentController controller = loader.getController();
            controller.setInitialSelection(selected, null);
            dialogStage.showAndWait();
            loadCustomers();
        } catch (IOException e) {
            logger.error("Error opening customer payment dialog", e);
            showAlert("System Error", "Could not open customer payment dialog.");
        }
    }


    
    @FXML
    private void handleExportCSV() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Customers to CSV");
        fileChooser.setInitialFileName("customer_export.csv");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = fileChooser.showSaveDialog(customerTable.getScene().getWindow());

        if (file != null) {
            loadingIndicator.setVisible(true);
            javafx.concurrent.Task<Void> exportTask = new javafx.concurrent.Task<>() {
                @Override
                protected Void call() throws Exception {
                    MigrationExporter.exportCustomers(file);
                    return null;
                }

                @Override
                protected void succeeded() {
                    loadingIndicator.setVisible(false);
                    showAlert("Export Successful", "Customer records exported successfully.");
                }

                @Override
                protected void failed() {
                    loadingIndicator.setVisible(false);
                    showAlert("Export Failed", "Error exporting customers: " + getException().getMessage());
                    logger.error("Error exporting customers", getException());
                }
            };
            AppExecutor.runTask(exportTask);
        }
    }

    private void showCustomerForm(Customer customer) {
        try {
            String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/customer_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle(customer == null ? "Register New " + term : "Edit " + term + " Details");
            dialogStage.setResizable(true);
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);
            com.saitech.pos.util.UiUtil.configureResponsiveModal(
                    dialogStage, customerTable.getScene().getWindow(), 670, 680);

            CustomerFormController controller = loader.getController();
            controller.setCustomer(customer);
            dialogStage.showAndWait();

            if (controller.isSaveClicked()) {
                loadCustomers();
            }
        } catch (IOException e) {
            logger.error("Error opening customer form: {}", (customer != null ? customer.getName() : "New"), e);
            String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
            showAlert("System Error", "Could not open " + term.toLowerCase() + " registration form.");
        }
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

    private void setListBusy(boolean busy) {
        if (loadingIndicator != null) loadingIndicator.setVisible(busy);
        if (customerTable != null) {
            customerTable.setDisable(busy);
            customerTable.setOpacity(busy ? 0.5 : 1.0);
        }
        // Do NOT disable searchField — it causes focus to jump away mid-typing
        if (prevPageBtn != null) prevPageBtn.setDisable(busy || currentPage == 0);
        if (nextPageBtn != null) nextPageBtn.setDisable(busy || (currentPage + 1) * ITEMS_PER_PAGE >= totalCustomers);
        if (newCustomerBtn != null) newCustomerBtn.setDisable(busy);
        if (receiveCustomerPaymentBtn != null) receiveCustomerPaymentBtn.setDisable(busy);
        if (editCustomerBtn != null) editCustomerBtn.setDisable(busy);
        if (deleteCustomerBtn != null) deleteCustomerBtn.setDisable(busy);
    }
}
