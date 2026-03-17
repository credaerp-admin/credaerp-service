package com.saitech.pos.controller;

import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.dao.VendorPaymentDAO;
import com.saitech.pos.model.Vendor;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.util.ResourceBundle;

public class VendorPaymentController implements Initializable {

    @FXML private ComboBox<Vendor> vendorComboBox;
    @FXML private DatePicker paymentDate;
    @FXML private TextField amountField;
    @FXML private ComboBox<String> modeComboBox;
    @FXML private TextArea notesField;

    private VendorDAO vendorDAO = new VendorDAO();
    private VendorPaymentDAO vendorPaymentDAO = new VendorPaymentDAO();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        loadVendors();
        modeComboBox.setItems(FXCollections.observableArrayList("Cash", "Bank Transfer", "UPI", "Cheque"));
        modeComboBox.setValue("Cash");
        paymentDate.setValue(LocalDate.now());
    }

    private void loadVendors() {
        vendorComboBox.setItems(FXCollections.observableArrayList(vendorDAO.getAllVendors()));
    }

    @FXML
    private void handleSavePayment() {
        Vendor selected = vendorComboBox.getValue();
        if (selected == null) {
            showAlert("Required", "Please select a vendor.");
            return;
        }

        String amountStr = amountField.getText();
        if (amountStr == null || amountStr.isEmpty()) {
            showAlert("Required", "Please enter an amount.");
            return;
        }

        try {
            BigDecimal amount = new BigDecimal(amountStr);
            
            com.saitech.pos.model.VendorPayment payment = new com.saitech.pos.model.VendorPayment();
            payment.setVendorId(selected.getId());
            payment.setPaymentDate(paymentDate.getValue());
            payment.setAmount(amount);
            payment.setPaymentMode(modeComboBox.getValue());
            payment.setNotes(notesField.getText());
            
            if (vendorPaymentDAO.savePayment(payment)) {
                showAlert("Success", "Payment of Rs. " + amount + " recorded for " + selected.getName());
                handleCancel();
            } else {
                showAlert("Error", "Failed to save payment to database.");
            }
        } catch (NumberFormatException e) {
            showAlert("Error", "Please enter a valid numeric amount.");
        }
    }

    @FXML
    private void handleCancel() {
        ((Stage) vendorComboBox.getScene().getWindow()).close();
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
