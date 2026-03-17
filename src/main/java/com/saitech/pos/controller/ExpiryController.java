package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.SessionManager;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.Stage;

import java.time.LocalDate;
import java.util.Optional;

public class ExpiryController {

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

    private ItemDAO itemDAO = new ItemDAO();
    private ObservableList<ItemBatch> expiredBatches = FXCollections.observableArrayList();

    @FXML
    public void initialize() {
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
                    setText(date.toString());
                    setTextFill(javafx.scene.paint.Color.RED);
                    setStyle("-fx-font-weight: bold;");
                }
            }
        });

        expiryTable.setItems(expiredBatches);
    }

    private void loadExpiredBatches() {
        expiredBatches.clear();
        // Get items already expired (days = 0)
        expiredBatches.addAll(itemDAO.getExpiringSoonBatches(0));
        totalExpiredLabel.setText("Total Expired Items: " + expiredBatches.size());
    }

    @FXML
    private void handleRemoveExpired() {
        if (expiredBatches.isEmpty()) {
            showAlert("No Items", "No expired items to remove.");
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
        boolean success = itemDAO.removeExpiredStock(expiredBatches, userId);

        if (success) {
            showAlert("Success", "Successfully removed " + expiredBatches.size() + " expired batches from inventory.");
            loadExpiredBatches();
        } else {
            showAlert("Error", "Failed to remove expired stock. Please check logs.");
        }
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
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
