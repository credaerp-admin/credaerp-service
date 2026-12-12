package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.model.Customer;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Scene;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.animation.PauseTransition;
import javafx.util.Duration;
import javafx.scene.control.Label;
import javafx.scene.control.Button;
import javafx.scene.control.ProgressIndicator;
import com.saitech.pos.util.AppExecutor;
import javafx.application.Platform;

import java.net.URL;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

public class CustomerSelectController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(CustomerSelectController.class);
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::execute;

    @FXML
    private TextField searchField;
    @FXML
    private TableView<Customer> customerTable;
    @FXML
    private TableColumn<Customer, Integer> idCol;
    @FXML
    private TableColumn<Customer, String> nameCol;
    @FXML
    private TableColumn<Customer, String> contactCol;
    @FXML
    private TableColumn<Customer, String> emailCol;
    @FXML
    private TableColumn<Customer, java.math.BigDecimal> creditCol;
    @FXML
    private ProgressIndicator loadingIndicator;
    @FXML
    private Button prevPageBtn;
    @FXML
    private Button nextPageBtn;
    @FXML
    private Label headerLabel;
    @FXML
    private Label paginationLabel;
    @FXML
    private Button customerSelectEditBtn, customerSelectNewBtn;
    @FXML
    private Button walkInBtn;

    private int currentPage = 0;
    private static final int ITEMS_PER_PAGE = 50; // Smaller page for selection dialog
    private int totalCustomers = 0;
    private PauseTransition searchDebounce;
    private final AtomicLong customerLoadRequestVersion = new AtomicLong();

    private CustomerDAO customerDAO = new CustomerDAO();
    private ObservableList<Customer> customerList = FXCollections.observableArrayList();
    private Customer selectedCustomer;
    private Integer pendingSelectionCustomerId;
    private boolean allowWalkIn = true;

    public void setAllowWalkIn(boolean allowWalkIn) {
        this.allowWalkIn = allowWalkIn;
        if (walkInBtn != null) {
            walkInBtn.setVisible(allowWalkIn);
            walkInBtn.setManaged(allowWalkIn);
        }
    }

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        
        searchDebounce = new PauseTransition(Duration.millis(300));
        searchDebounce.setOnFinished(e -> {
            currentPage = 0;
            loadCustomers();
        });

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            searchDebounce.playFromStart();
        });

        customerTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            selectedCustomer = newVal;
        });
        customerTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && customerTable.getSelectionModel().getSelectedItem() != null) {
                handleSelect();
            }
        });

        // Auto-focus search field
        Platform.runLater(() -> {
            if (searchField != null) {
                searchField.requestFocus();
            }
        });
        
        loadCustomers();
        applyTerminology();
    }

    private void applyTerminology() {
        String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
        if (headerLabel != null) headerLabel.setText("Select " + term);
        if (customerSelectEditBtn != null) customerSelectEditBtn.setText("✏️ Edit " + term);
        if (customerSelectNewBtn != null) customerSelectNewBtn.setText("➕ New " + term);
        if (nameCol != null) nameCol.setText(term + " Name");
        if (searchField != null) searchField.setPromptText("Search " + term.toLowerCase() + " by name, phone or email...");
    }

    private void setupTable() {
        idCol.setCellValueFactory(new PropertyValueFactory<>("id"));
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        contactCol.setCellValueFactory(new PropertyValueFactory<>("phone"));
        emailCol.setCellValueFactory(new PropertyValueFactory<>("email"));
        creditCol.setCellValueFactory(new PropertyValueFactory<>("creditBalance"));

        // Format credit column with colors
        creditCol.setCellFactory(column -> new TableCell<Customer, java.math.BigDecimal>() {
            @Override
            protected void updateItem(java.math.BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(String.format("Rs. %,.2f", item));
                    if (item.compareTo(java.math.BigDecimal.ZERO) > 0) {
                        setStyle("-fx-text-fill: #dc2626; -fx-font-weight: bold;");
                    } else if (item.compareTo(java.math.BigDecimal.ZERO) < 0) {
                        setStyle("-fx-text-fill: #16a34a; -fx-font-weight: bold;");
                    } else {
                        setStyle("");
                    }
                }
            }
        });
    }

    private void loadCustomers() {
        loadingIndicator.setVisible(true);
        customerTable.setOpacity(0.5);
        customerTable.setPlaceholder(new Label("Loading " + com.saitech.pos.util.FeatureFlags.getCustomerTerm().toLowerCase() + "s..."));
        
        final String query = searchField.getText() != null ? searchField.getText().trim() : "";
        final int offset = currentPage * ITEMS_PER_PAGE;
        final long requestVersion = customerLoadRequestVersion.incrementAndGet();

        record CustomerPage(List<Customer> customers, int totalCount) {}

        javafx.concurrent.Task<CustomerPage> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected CustomerPage call() throws Exception {
                CompletableFuture<Integer> totalCountFuture = CompletableFuture.supplyAsync(
                        () -> customerDAO.getCustomerCount(query),
                        BACKGROUND_EXECUTOR);
                CompletableFuture<List<Customer>> customersFuture = CompletableFuture.supplyAsync(
                        () -> customerDAO.getCustomersPage(query, offset, ITEMS_PER_PAGE),
                        BACKGROUND_EXECUTOR);
                return new CustomerPage(customersFuture.join(), totalCountFuture.join());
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
                    String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm().toLowerCase();
                    customerTable.setPlaceholder(new Label(query.isEmpty() ? "No " + term + "s found." : "No results for '" + query + "'"));
                }
                applyPendingSelection();
                updatePaginationUI();
                loadingIndicator.setVisible(false);
                customerTable.setOpacity(1.0);
            }

            @Override
            protected void failed() {
                if (requestVersion != customerLoadRequestVersion.get()) {
                    return;
                }
                logger.error("Failed to load customers for selection", getException());
                loadingIndicator.setVisible(false);
                customerTable.setOpacity(1.0);
                customerTable.setPlaceholder(new Label("Error loading " + com.saitech.pos.util.FeatureFlags.getCustomerTerm().toLowerCase() + "s."));
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void updatePaginationUI() {
        int start = totalCustomers == 0 ? 0 : currentPage * ITEMS_PER_PAGE + 1;
        int end = Math.min((currentPage + 1) * ITEMS_PER_PAGE, totalCustomers);
        paginationLabel.setText(String.format("Showing %d-%d of %d", start, end, totalCustomers));
        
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
    private void handleNewCustomer() {
        showCustomerForm(null);
    }

    @FXML
    private void handleEditCustomer() {
        Customer selected = customerTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            showCustomerForm(selected);
        } else {
            // Optional: Show alert if no customer selected
        }
    }

    @FXML
    private void handleSelect() {
        selectedCustomer = customerTable.getSelectionModel().getSelectedItem();
        if (selectedCustomer != null) {
            closeStage();
        }
    }

    static Customer createWalkInCustomer() {
        Customer walkIn = new Customer();
        walkIn.setId(0);
        walkIn.setName("Walk-in Customer");
        walkIn.setPhone("N/A");
        walkIn.setCustomerType("RETAIL");
        return walkIn;
    }

    @FXML
    private void handleWalkIn() {
        if (!allowWalkIn) {
            return;
        }
        selectedCustomer = createWalkInCustomer();
        closeStage();
    }

    @FXML
    private void handleCancel() {
        selectedCustomer = null;
        closeStage();
    }

    private void closeStage() {
        ((Stage) searchField.getScene().getWindow()).close();
    }

    private void showCustomerForm(Customer customer) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/customer_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
            dialogStage.setTitle(customer == null ? "Register New " + term : "Edit " + term + " Details");
            dialogStage.setResizable(true);
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);
            com.saitech.pos.util.UiUtil.configureResponsiveModal(
                    dialogStage, customerTable.getScene().getWindow(), 670, 680);

            CustomerFormController controller = loader.getController();
            controller.setCustomer(customer);

            // Pre-fill phone if search query looks like a number
            String currentSearch = searchField.getText();
            if (customer == null && currentSearch != null && currentSearch.matches("\\d+")) {
                controller.setInitialPhone(currentSearch);
            }

            dialogStage.showAndWait();

            if (controller.isSaveClicked()) {
                Customer saved = controller.getSavedCustomer();
                if (saved != null) {
                    pendingSelectionCustomerId = saved.getId();
                    searchField.setText(saved.getPhone() != null && !saved.getPhone().isBlank() ? saved.getPhone() : saved.getName());
                    currentPage = 0;
                }
                loadCustomers();
            }
        } catch (Exception e) {
            logger.error("Error opening customer form from selection screen", e);
        }
    }

    public Customer getSelectedCustomer() {
        return selectedCustomer;
    }

    private void applyPendingSelection() {
        if (pendingSelectionCustomerId == null) {
            return;
        }
        for (Customer customer : customerTable.getItems()) {
            if (customer.getId() == pendingSelectionCustomerId) {
                customerTable.getSelectionModel().select(customer);
                customerTable.scrollTo(customer);
                selectedCustomer = customer;
                pendingSelectionCustomerId = null;
                return;
            }
        }
    }
}
