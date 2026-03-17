package com.saitech.pos.controller;

import com.saitech.pos.dao.ShortageDAO;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.util.AppExecutor;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;

public class ShortageController implements Initializable {

    private static final Logger logger = LoggerFactory.getLogger(ShortageController.class);

    @FXML private TableView<Shortage> shortageTable;
    @FXML private TableColumn<Shortage, String> itemNameCol;
    @FXML private TableColumn<Shortage, Integer> qtyCol;
    @FXML private TableColumn<Shortage, String> dateCol;
    @FXML private TableColumn<Shortage, Void> actionCol;

    private ShortageDAO shortageDAO = new ShortageDAO();
    private ObservableList<Shortage> shortages = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        loadShortages();
    }

    private void setupTable() {
        shortageTable.setPlaceholder(new Label("No shortage items found."));
        itemNameCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getItemName()));
        qtyCol.setCellValueFactory(cell -> new SimpleIntegerProperty(cell.getValue().getRequestedQty()).asObject());
        dateCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getCreatedAt().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))));

        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button clearBtn = new Button("✖");
            {
                clearBtn.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-padding: 2 5;");
                clearBtn.setOnAction(event -> {
                    Shortage item = getTableView().getItems().get(getIndex());
                    shortageDAO.updateStatus(item.getId(), "Cleared");
                    loadShortages();
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : clearBtn);
            }
        });
    }

    private void loadShortages() {
        shortageTable.setPlaceholder(new Label("Loading pending shortages..."));
        
        javafx.concurrent.Task<List<Shortage>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<Shortage> call() throws Exception {
                return shortageDAO.getPendingShortages();
            }

            @Override
            protected void succeeded() {
                shortages.setAll(getValue());
                shortageTable.setItems(shortages);
                if (getValue().isEmpty()) {
                    shortageTable.setPlaceholder(new Label("No pending shortages found."));
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to load shortages", getException());
                shortageTable.setPlaceholder(new Label("Error loading shortages."));
            }
        };

        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleProcess() {
        if (shortages.isEmpty()) {
            showAlert("No pending shortages to process.", Alert.AlertType.INFORMATION);
            return;
        }

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Process Orders");
        alert.setHeaderText("Mark all pending shortages as 'Ordered'?");
        alert.setContentText("This will change the status of " + shortages.size() + " items.");

        alert.showAndWait().ifPresent(type -> {
            if (type == ButtonType.OK) {
                for (Shortage s : shortages) {
                    shortageDAO.updateStatus(s.getId(), "Ordered");
                }
                loadShortages();
                showAlert("Shortages marked as 'Ordered'.", Alert.AlertType.INFORMATION);
            }
        });
    }

    private void showAlert(String message, Alert.AlertType type) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(type);
            alert.setContentText(message);
            alert.showAndWait();
        });
    }

    @FXML
    private void handleClose() {
        ((Stage) shortageTable.getScene().getWindow()).close();
    }
}
