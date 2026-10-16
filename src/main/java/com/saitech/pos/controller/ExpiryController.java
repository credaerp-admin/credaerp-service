package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.SessionManager;
import javafx.concurrent.Task;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class ExpiryController {
    private static final Logger logger = LoggerFactory.getLogger(ExpiryController.class);

    @FXML
    private TableView<ItemBatch> expiryTable;
    @FXML
    private TableColumn<ItemBatch, String> itemNameCol;
    @FXML
    private TableColumn<ItemBatch, String> batchNoCol;
    @FXML
    private TableColumn<ItemBatch, LocalDate> expiryDateCol;
    @FXML
    private TableColumn<ItemBatch, Integer> quantityCol;
    @FXML
    private Label totalExpiredLabel;

    private final ItemDAO itemDAO = new ItemDAO();
    private final ObservableList<ItemBatch> expiredBatches = FXCollections.observableArrayList();
    private long loadRequestVersion = 0;

    @FXML
    public void initialize() {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.EXPIRY_MANAGEMENT)) return;
        setupTable();
        loadExpiredBatches();
    }

    private void setupTable() {
        itemNameCol.setCellValueFactory(new PropertyValueFactory<>("itemName"));
        batchNoCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        expiryDateCol.setCellValueFactory(new PropertyValueFactory<>("expiryDate"));
        quantityCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));
        
        // Style cells for expired items
        expiryDateCol.setCellFactory(column -> new TableCell<ItemBatch, LocalDate>() {
            @Override
            protected void updateItem(LocalDate date, boolean empty) {
                super.updateItem(date, empty);
                if (empty || date == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(date.format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")));
                    setTextFill(javafx.scene.paint.Color.RED);
                    setStyle("-fx-font-weight: bold;");
                }
            }
        });

        expiryTable.setItems(expiredBatches);
    }

    private void loadExpiredBatches() {
        long requestVersion = ++loadRequestVersion;
        setBusyState(true, "Loading expired stock...");

        Task<List<ItemBatch>> loadTask = new Task<>() {
            @Override
            protected List<ItemBatch> call() {
                return itemDAO.getExpiringSoonBatches(0);
            }
        };

        loadTask.setOnSucceeded(event -> {
            if (requestVersion != loadRequestVersion) {
                return;
            }
            expiredBatches.setAll(loadTask.getValue());
            totalExpiredLabel.setText("Total Expired Items: " + expiredBatches.size());
            setBusyState(false, expiredBatches.isEmpty() ? "No expired batches found." : null);
        });

        loadTask.setOnFailed(event -> {
            if (requestVersion != loadRequestVersion) {
                return;
            }
            logger.error("Failed to load expired batches", loadTask.getException());
            expiredBatches.clear();
            totalExpiredLabel.setText("Total Expired Items: 0");
            setBusyState(false, "Failed to load expired stock.");
            showAlert(Alert.AlertType.ERROR, "Load Failed", "Could not load expired stock.");
        });

        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleRemoveExpired() {
        if (expiredBatches.isEmpty()) {
            showAlert(Alert.AlertType.INFORMATION, "No Items", "No expired items to remove.");
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Confirm Removal");
        confirm.setHeaderText("Remove All Expired Stock");
        confirm.setContentText("This will set the quantity of all expired batches to 0 and update master stock. Continue?");

        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            processRemoval();
        }
    }

    private void processRemoval() {
        int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0;
        List<ItemBatch> batchesToRemove = new ArrayList<>(expiredBatches);
        setBusyState(true, "Removing expired stock...");

        Task<Boolean> removalTask = new Task<>() {
            @Override
            protected Boolean call() {
                return itemDAO.removeExpiredStock(batchesToRemove, userId);
            }
        };

        removalTask.setOnSucceeded(event -> {
            setBusyState(false, null);
            if (Boolean.TRUE.equals(removalTask.getValue())) {
                showAlert(Alert.AlertType.INFORMATION, "Success",
                        "Successfully removed " + batchesToRemove.size() + " expired batches from inventory.");
                loadExpiredBatches();
            } else {
                showAlert(Alert.AlertType.ERROR, "Error", "Failed to remove expired stock. Please check logs.");
            }
        });

        removalTask.setOnFailed(event -> {
            logger.error("Failed to remove expired stock", removalTask.getException());
            setBusyState(false, null);
            showAlert(Alert.AlertType.ERROR, "Error", "Failed to remove expired stock. Please check logs.");
        });

        AppExecutor.runTask(removalTask);
    }

    private void setBusyState(boolean busy, String placeholderText) {
        expiryTable.setDisable(busy);
        expiryTable.setOpacity(busy ? 0.6 : 1.0);
        if (placeholderText != null && !placeholderText.isBlank()) {
            expiryTable.setPlaceholder(new Label(placeholderText));
        } else if (expiredBatches.isEmpty()) {
            expiryTable.setPlaceholder(new Label("No expired batches found."));
        }
    }

    private void showAlert(Alert.AlertType type, String title, String content) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }

    @FXML
    private void handleClose() {
        ((Stage) expiryTable.getScene().getWindow()).close();
    }
}
