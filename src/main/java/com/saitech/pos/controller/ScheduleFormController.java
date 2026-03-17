package com.saitech.pos.controller;

import com.saitech.pos.dao.ScheduleDAO;
import com.saitech.pos.model.Schedule;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.scene.control.CheckBox;
import javafx.stage.Stage;

public class ScheduleFormController {

    @FXML
    private TextField nameField;
    @FXML
    private TextArea descriptionArea;
    @FXML
    private CheckBox prescriptionRequiredCheckBox;

    private ScheduleDAO scheduleDAO = new ScheduleDAO();
    private Schedule schedule;
    private boolean saveClicked = false;

    public void setSchedule(Schedule schedule) {
        this.schedule = schedule;
        if (schedule != null) {
            nameField.setText(schedule.getName());
            descriptionArea.setText(schedule.getDescription());
            prescriptionRequiredCheckBox.setSelected(schedule.isPrescriptionRequired());
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Schedule name is required.");
            return;
        }

        if (schedule == null) {
            schedule = new Schedule();
        }

        schedule.setName(nameField.getText().trim().toUpperCase());
        schedule.setDescription(descriptionArea.getText().trim());
        schedule.setPrescriptionRequired(prescriptionRequiredCheckBox.isSelected());

        if (scheduleDAO.save(schedule)) {
            saveClicked = true;
            closeStage();
        } else {
            showAlert("Error", "Could not save schedule.");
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