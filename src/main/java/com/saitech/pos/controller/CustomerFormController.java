package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.model.Customer;
import javafx.fxml.FXML;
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
        if (isInputValid()) {
            if (currentCustomer == null) {
                currentCustomer = new Customer();
            }

            currentCustomer.setName(nameField.getText());
            currentCustomer.setPhone(phoneField.getText());
            currentCustomer.setEmail(emailField.getText());
            currentCustomer.setDoctorName(doctorNameField.getText());
            currentCustomer.setAddress(addressField.getText());
            currentCustomer.setPincode(pincodeField.getText());
            currentCustomer.setGstNo(gstNoField.getText());

            if (customerDAO.saveCustomer(currentCustomer)) {
                saveClicked = true;
                closeStage();
            } else {
                showAlert("Error", "Could not save patient record. Mobile number might already exist.");
            }
        }
    }

    @FXML
    private void handleCancel() {
        closeStage();
    }

    private boolean isInputValid() {
        String errmsg = "";
        if (nameField.getText().isEmpty())
            errmsg += "Patient Name is required.\n";
        if (phoneField.getText().isEmpty())
            errmsg += "Mobile Number is required.\n";

        if (errmsg.isEmpty())
            return true;
        showAlert("Validation Error", errmsg);
        return false;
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
