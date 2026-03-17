package com.saitech.pos.controller;

import com.saitech.pos.dao.DoctorDAO;
import com.saitech.pos.model.Doctor;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;

public class DoctorFormController {

    @FXML
    private TextField nameField;
    @FXML
    private TextField specializationField;
    @FXML
    private TextField registrationNoField;
    @FXML
    private TextField phoneField;
    @FXML
    private TextField emailField;
    @FXML
    private TextArea addressArea;
    @FXML
    private TextField clinicNameField;

    private DoctorDAO doctorDAO = new DoctorDAO();
    private Doctor doctor;
    private boolean saveClicked = false;

    public void setDoctor(Doctor doctor) {
        this.doctor = doctor;
        if (doctor != null) {
            nameField.setText(doctor.getName());
            specializationField.setText(doctor.getSpecialization());
            registrationNoField.setText(doctor.getRegistrationNo());
            phoneField.setText(doctor.getPhone());
            emailField.setText(doctor.getEmail());
            addressArea.setText(doctor.getAddress());
            clinicNameField.setText(doctor.getClinicName());
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Doctor name is required.");
            return;
        }

        if (doctor == null) {
            doctor = new Doctor();
        }

        doctor.setName(nameField.getText().trim().toUpperCase());
        doctor.setSpecialization(specializationField.getText().trim());
        doctor.setRegistrationNo(registrationNoField.getText().trim());
        doctor.setPhone(phoneField.getText().trim());
        doctor.setEmail(emailField.getText().trim());
        doctor.setAddress(addressArea.getText().trim());
        doctor.setClinicName(clinicNameField.getText().trim());

        if (doctorDAO.save(doctor)) {
            saveClicked = true;
            closeStage();
        } else {
            showAlert("Error", "Could not save doctor.");
        }
    }

    @FXML
    private void handleCancel() {
        closeStage();
    }

    private void closeStage() {
        ((Stage) nameField.getScene().getWindow()).close();
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }
}