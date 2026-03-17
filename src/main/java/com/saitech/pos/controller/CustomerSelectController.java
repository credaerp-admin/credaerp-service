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

import java.net.URL;
import java.util.List;
import java.util.ResourceBundle;

public class CustomerSelectController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(CustomerSelectController.class);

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

    private CustomerDAO customerDAO = new CustomerDAO();
    private ObservableList<Customer> customerList = FXCollections.observableArrayList();
    private Customer selectedCustomer;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        loadCustomers();

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal.length() >= 2) {
                searchCustomers(newVal);
            } else {
                loadCustomers();
            }
        });

        customerTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            selectedCustomer = newVal;
        });

        // Auto-focus search field
        searchField.requestFocus();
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
                        setStyle("-fx-text-fill: green; -fx-font-weight: bold;");
                    } else if (item.compareTo(java.math.BigDecimal.ZERO) < 0) {
                        setStyle("-fx-text-fill: red; -fx-font-weight: bold;");
                    } else {
                        setStyle("");
                    }
                }
            }
        });
    }

    private void loadCustomers() {
        List<Customer> customers = customerDAO.getAllCustomers();
        customerList.setAll(customers);
        customerTable.setItems(customerList);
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
            dialogStage.setTitle(customer == null ? "Register New Patient" : "Edit Patient Details");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(customerTable.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);

            CustomerFormController controller = loader.getController();
            controller.setCustomer(customer);

            // Pre-fill phone if search query looks like a number
            String currentSearch = searchField.getText();
            if (customer == null && currentSearch != null && currentSearch.matches("\\d+")) {
                controller.setInitialPhone(currentSearch);
            }

            dialogStage.showAndWait();

            if (controller.isSaveClicked()) {
                loadCustomers();
                Customer saved = controller.getSavedCustomer();
                if (saved != null) {
                    customerTable.getSelectionModel().select(saved);
                    selectedCustomer = saved;
                }
            }
        } catch (Exception e) {
            logger.error("Error opening customer form from selection screen", e);
        }
    }

    private void searchCustomers(String query) {
        List<Customer> customers = customerDAO.searchCustomers(query);
        customerList.setAll(customers);
        customerTable.setItems(customerList);
    }

    public Customer getSelectedCustomer() {
        return selectedCustomer;
    }
}