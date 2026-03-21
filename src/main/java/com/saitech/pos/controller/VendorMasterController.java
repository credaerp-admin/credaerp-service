package com.saitech.pos.controller;

import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.net.URL;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

public class VendorMasterController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(VendorMasterController.class);

    @FXML
    private TextField searchField;
    @FXML
    private TableView<Vendor> vendorTable;
    @FXML
    private TableColumn<Vendor, Integer> idCol;
    @FXML
    private TableColumn<Vendor, String> nameCol;
    @FXML
    private TableColumn<Vendor, String> contactPersonCol;  // Changed from contactCol
    @FXML
    private TableColumn<Vendor, String> phoneCol;          // Added new column
    @FXML
    private TableColumn<Vendor, String> emailCol;
    @FXML
    private TableColumn<Vendor, String> gstCol;
    @FXML
    private TableColumn<Vendor, String> addressCol;
    @FXML
    private TableColumn<Vendor, Void> actionCol;

    private VendorDAO vendorDAO = new VendorDAO();
    private ObservableList<Vendor> vendorList = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        loadVendors();

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            filterVendors(newVal);
        });
    }

    private void setupTable() {
        idCol.setCellValueFactory(new PropertyValueFactory<>("id"));
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        contactPersonCol.setCellValueFactory(new PropertyValueFactory<>("contactPerson"));  // Updated
        phoneCol.setCellValueFactory(new PropertyValueFactory<>("phone"));                  // New
        emailCol.setCellValueFactory(new PropertyValueFactory<>("email"));
        gstCol.setCellValueFactory(new PropertyValueFactory<>("gstNo"));
        addressCol.setCellValueFactory(new PropertyValueFactory<>("address"));

        // Double-click to edit vendor
        vendorTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && vendorTable.getSelectionModel().getSelectedItem() != null) {
                handleEditVendor();
            }
        });

        // Add action column buttons if needed
        setupActionColumn();
    }

    private void setupActionColumn() {
        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button editBtn = new Button("✎");
            private final Button deleteBtn = new Button("✖");
            private final HBox buttons = new HBox(5, editBtn, deleteBtn);

            {
                editBtn.setStyle("-fx-background-color: #3498db; -fx-text-fill: white; -fx-padding: 3 8; -fx-cursor: hand;");
                deleteBtn.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-padding: 3 8; -fx-cursor: hand;");

                editBtn.setOnAction(event -> {
                    Vendor vendor = getTableView().getItems().get(getIndex());
                    showVendorForm(vendor);
                });

                deleteBtn.setOnAction(event -> {
                    Vendor vendor = getTableView().getItems().get(getIndex());
                    handleDeleteVendor(vendor);
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : buttons);
            }
        });
    }

    private void loadVendors() {
        vendorTable.setPlaceholder(new Label("Loading vendors..."));
        javafx.concurrent.Task<List<Vendor>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<Vendor> call() throws Exception {
                return vendorDAO.getAllVendors();
            }

            @Override
            protected void succeeded() {
                vendorList.setAll(getValue());
                // Fix: Apply filter after loading if there's text in the search campo
                if (searchField.getText() != null && !searchField.getText().isEmpty()) {
                    filterVendors(searchField.getText());
                } else {
                    vendorTable.setItems(vendorList);
                }
                
                if (getValue().isEmpty()) {
                    vendorTable.setPlaceholder(new Label("No vendors found."));
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to load vendors", getException());
                javafx.application.Platform.runLater(() -> {
                    vendorTable.setPlaceholder(new Label("Error loading vendors."));
                });
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    public void handleSearch() {
        loadVendors();
    }

    @FXML
    public void handleClose() {
        ((Stage) vendorTable.getScene().getWindow()).close();
    }

    private void filterVendors(String query) {
        if (query == null || query.isEmpty()) {
            vendorTable.setItems(vendorList);
            return;
        }

        String lowerQuery = query.toLowerCase();
        ObservableList<Vendor> filteredList = vendorList.stream()
                .filter(v -> v.getName().toLowerCase().contains(lowerQuery) ||
                        (v.getContactPerson() != null && v.getContactPerson().toLowerCase().contains(lowerQuery)) ||
                        (v.getPhone() != null && v.getPhone().contains(query)) ||
                        (v.getEmail() != null && v.getEmail().toLowerCase().contains(lowerQuery)) ||
                        (v.getGstNo() != null && v.getGstNo().toLowerCase().contains(lowerQuery)))
                .collect(Collectors.toCollection(FXCollections::observableArrayList));
        vendorTable.setItems(filteredList);
    }

    @FXML
    private void handleNewVendor() {
        showVendorForm(null);
    }

    @FXML
    private void handleEditVendor() {
        Vendor selected = vendorTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            showVendorForm(selected);
        } else {
            showAlert("No Selection", "Please select a vendor to edit.");
        }
    }

    private void showVendorForm(Vendor vendor) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/vendor_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle(vendor == null ? "Add New Vendor" : "Edit Vendor Details");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(vendorTable.getScene().getWindow());
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);

            VendorFormController controller = loader.getController();
            controller.setVendor(vendor);

            dialogStage.showAndWait();
            loadVendors();
        } catch (IOException e) {
            logger.error("Error opening vendor form: {}", (vendor != null ? vendor.getName() : "New"), e);
            showAlert("Loading Error", "Could not load vendor form. Please check logs.");
        }
    }

    @FXML
    private void handleDeleteVendor() {
        Vendor selected = vendorTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            handleDeleteVendor(selected);
        } else {
            showAlert("No Selection", "Please select a vendor to delete.");
        }
    }

    private void handleDeleteVendor(Vendor vendor) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Confirm Deletion");
        alert.setHeaderText("Delete Vendor");
        alert.setContentText("Are you sure you want to delete vendor: " + vendor.getName() + "?");

        Optional<ButtonType> result = alert.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            boolean deleted = vendorDAO.deleteVendor(vendor.getId());
            if (deleted) {
                showAlert("Success", "Vendor deleted successfully.");
                loadVendors();
            } else {
                showAlert("Error", "Could not delete vendor. It may have related records.");
            }
        }
    }

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }
}
