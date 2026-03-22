package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.model.Customer;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Scene;
import javafx.scene.control.*;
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
import java.util.stream.Collectors;

public class CustomerMasterController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(CustomerMasterController.class);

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
    private TableColumn<Customer, java.math.BigDecimal> creditCol;
    @FXML
    private TableColumn<Customer, String> addressCol;
    @FXML
    private TableColumn<Customer, String> doctorCol;
    @FXML
    private TableColumn<Customer, String> dateCol;

    private CustomerDAO customerDAO = new CustomerDAO();
    private ObservableList<Customer> customerList = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        loadCustomers();

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            filterCustomers(newVal);
        });
    }

    private void setupTable() {
        idCol.setCellValueFactory(new PropertyValueFactory<>("id"));
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        phoneCol.setCellValueFactory(new PropertyValueFactory<>("phone"));
        emailCol.setCellValueFactory(new PropertyValueFactory<>("email"));
        gstCol.setCellValueFactory(new PropertyValueFactory<>("gstNo"));
        creditCol.setCellValueFactory(new PropertyValueFactory<>("creditBalance"));
        addressCol.setCellValueFactory(new PropertyValueFactory<>("address"));
        doctorCol.setCellValueFactory(new PropertyValueFactory<>("doctorName"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("createdAt"));

        // Custom formatting for Credit Balance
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
                        setStyle("-fx-text-fill: green; -fx-font-weight: bold;");
                    } else if (item.compareTo(java.math.BigDecimal.ZERO) < 0) {
                        setStyle("-fx-text-fill: red; -fx-font-weight: bold;");
                    } else {
                        setStyle("");
                    }
                }
            }
        });

        // Double-click to edit patient
        customerTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && customerTable.getSelectionModel().getSelectedItem() != null) {
                handleEditCustomer();
            }
        });
    }

    private void loadCustomers() {
        customerTable.setPlaceholder(new Label("Loading patients..."));
        javafx.concurrent.Task<List<Customer>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<Customer> call() throws Exception {
                return customerDAO.getAllCustomers();
            }

            @Override
            protected void succeeded() {
                customerList.setAll(getValue());
                customerTable.setItems(customerList);
                if (getValue().isEmpty()) {
                    customerTable.setPlaceholder(new Label("No patients found."));
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to load customers", getException());
                javafx.application.Platform.runLater(() -> {
                    customerTable.setPlaceholder(new Label("Error loading patients."));
                });
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    public void handleSearch() {
        loadCustomers();
    }

    private void filterCustomers(String query) {
        if (query == null || query.isEmpty()) {
            customerTable.setItems(customerList);
            return;
        }

        String lowerQuery = query.toLowerCase();
        ObservableList<Customer> filteredList = customerList.stream()
                .filter(c -> c.getName().toLowerCase().contains(lowerQuery) ||
                        (c.getPhone() != null && c.getPhone().contains(query)) ||
                        (c.getEmail() != null && c.getEmail().toLowerCase().contains(lowerQuery)))
                .collect(Collectors.toCollection(FXCollections::observableArrayList));
        customerTable.setItems(filteredList);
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
            showAlert("No Selection", "Please select a patient to edit.");
        }
    }

    @FXML
    private void handleDeleteCustomer() {
        Customer selected = customerTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select a patient to delete.");
            return;
        }
        if (selected.getCreditBalance() != null && selected.getCreditBalance().compareTo(java.math.BigDecimal.ZERO) > 0) {
            showAlert("Action Prevented", "This customer has an outstanding credit balance and cannot be deleted.");
            return;
        }

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Confirm Deletion");
        alert.setHeaderText("Delete Patient " + selected.getName() + "?");
        alert.setContentText("This will permanently remove the customer only if there are no linked transactions. Continue?");

        Optional<ButtonType> result = alert.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            if (customerDAO.deleteCustomer(selected.getId())) {
                showAlert("Success", "Customer deleted successfully.");
            } else {
                showAlert("Delete Blocked", "Customer could not be deleted. Existing invoices or related records still reference this customer.");
            }
            loadCustomers();
        }
    }

    @FXML
    private void handleReceivePayment() {
        Customer selected = customerTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select a patient/customer to receive payment.");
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

    private void showCustomerForm(Customer customer) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/customer_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle(customer == null ? "Register New Patient" : "Edit Patient Details");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(customerTable.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);

            CustomerFormController controller = loader.getController();
            controller.setCustomer(customer);
            dialogStage.showAndWait();

            if (controller.isSaveClicked()) {
                loadCustomers();
            }
        } catch (IOException e) {
            logger.error("Error opening customer form: {}", (customer != null ? customer.getName() : "New"), e);
            showAlert("System Error", "Could not open patient registration form.");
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
}
