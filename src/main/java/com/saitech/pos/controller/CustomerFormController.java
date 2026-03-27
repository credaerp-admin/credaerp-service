package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.model.Customer;
import com.saitech.pos.util.AppExecutor;
import javafx.fxml.FXML;
import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.stage.Stage;

public class CustomerFormController {

    @FXML
    private Label formTitle;
    @FXML
    private TextField nameField;
    @FXML
    private TextField phoneField;
    @FXML
    private TextField emailField;
    @FXML
    private TextField doctorNameField;
    @FXML
    private TextField addressField;
    @FXML
    private TextField pincodeField;
    @FXML
    private TextField gstNoField;
    @FXML
    private Button customerFormCancelBtn;
    @FXML
    private Button customerFormSaveBtn;

    private CustomerDAO customerDAO = new CustomerDAO();
    private boolean saveClicked = false;
    private Customer currentCustomer;

    @FXML
    public void initialize() {
    }

    public void setCustomer(Customer customer) {
        this.currentCustomer = customer;
        if (customer != null) {
            if (formTitle != null)
                formTitle.setText("Edit Patient Details");
            nameField.setText(customer.getName());
            phoneField.setText(customer.getPhone());
            emailField.setText(customer.getEmail());
            doctorNameField.setText(customer.getDoctorName());
            addressField.setText(customer.getAddress());
            pincodeField.setText(customer.getPincode());
            gstNoField.setText(customer.getGstNo());
        }
    }

    public void setInitialPhone(String phone) {
        if (phoneField != null) {
            phoneField.setText(phone);
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    public Customer getSavedCustomer() {
        return currentCustomer;
    }

    @FXML
    private void handleSave() {
        if (!isInputValid()) {
            return;
        }

        Customer customerToSave = currentCustomer != null ? currentCustomer : new Customer();
        customerToSave.setName(trimmedText(nameField));
        customerToSave.setPhone(trimmedText(phoneField));
        customerToSave.setEmail(trimmedText(emailField));
        customerToSave.setDoctorName(trimmedText(doctorNameField));
        customerToSave.setAddress(trimmedText(addressField));
        customerToSave.setPincode(trimmedText(pincodeField));
        customerToSave.setGstNo(trimmedText(gstNoField));

        setFormBusy(true);
        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return customerDAO.saveCustomer(customerToSave);
            }

            @Override
            protected void succeeded() {
                setFormBusy(false);
                if (Boolean.TRUE.equals(getValue())) {
                    currentCustomer = customerToSave;
                    saveClicked = true;
                    closeStage();
                } else {
                    showAlert("Error", "Could not save patient record. Mobile number might already exist.");
                }
            }

            @Override
            protected void failed() {
                setFormBusy(false);
                showAlert("Error", "Could not save patient record: " + getException().getMessage());
            }
        };
        AppExecutor.runTask(saveTask);
    }

    @FXML
    private void handleCancel() {
        closeStage();
    }

    private boolean isInputValid() {
        String errmsg = "";
        if (trimmedText(nameField).isEmpty())
            errmsg += "Patient Name is required.\n";
        if (trimmedText(phoneField).isEmpty())
            errmsg += "Mobile Number is required.\n";

        if (errmsg.isEmpty())
            return true;
        showAlert("Validation Error", errmsg);
        return false;
    }

    private String trimmedText(TextField field) {
        return field != null && field.getText() != null ? field.getText().trim() : "";
    }

    private void setFormBusy(boolean busy) {
        if (nameField != null) nameField.setDisable(busy);
        if (phoneField != null) phoneField.setDisable(busy);
        if (emailField != null) emailField.setDisable(busy);
        if (doctorNameField != null) doctorNameField.setDisable(busy);
        if (addressField != null) addressField.setDisable(busy);
        if (pincodeField != null) pincodeField.setDisable(busy);
        if (gstNoField != null) gstNoField.setDisable(busy);
        if (customerFormSaveBtn != null) customerFormSaveBtn.setDisable(busy);
        if (customerFormCancelBtn != null) customerFormCancelBtn.setDisable(busy);
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }

    private void closeStage() {
        ((Stage) nameField.getScene().getWindow()).close();
    }
}
