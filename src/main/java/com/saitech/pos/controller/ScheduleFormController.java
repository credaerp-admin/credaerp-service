package com.saitech.pos.controller;

import com.saitech.pos.dao.ScheduleDAO;
import com.saitech.pos.model.Schedule;
import com.saitech.pos.util.AppExecutor;
import javafx.concurrent.Task;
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

        setBusy(true);
        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return scheduleDAO.save(schedule);
            }
        };
        saveTask.setOnSucceeded(e -> {
            setBusy(false);
            if (Boolean.TRUE.equals(saveTask.getValue())) {
                saveClicked = true;
                closeStage();
            } else {
                showAlert("Error", "Could not save schedule.");
            }
        });
        saveTask.setOnFailed(e -> {
            setBusy(false);
            showAlert("Error", "Could not save schedule.");
        });
        AppExecutor.runTask(saveTask);
    }

    @FXML
    private void handleCancel() {
        closeStage();
    }

    private void closeStage() {
        ((Stage) nameField.getScene().getWindow()).close();
    }

    private void setBusy(boolean busy) {
        if (nameField.getScene() != null && nameField.getScene().getRoot() != null) {
            nameField.getScene().getRoot().setDisable(busy);
        }
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }
}
