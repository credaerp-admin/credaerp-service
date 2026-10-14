package com.saitech.pos.controller;

import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.TableFormatUtil;
import com.saitech.pos.model.ColumnType;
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
import javafx.animation.PauseTransition;
import javafx.util.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.io.File;
import javafx.stage.FileChooser;
import com.saitech.pos.util.MigrationExporter;

public class VendorMasterController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(VendorMasterController.class);
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::execute;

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
    @FXML
    private ProgressIndicator loadingIndicator;
    @FXML
    private Label paginationLabel;
    @FXML
    private Button prevPageBtn;
    @FXML
    private Button nextPageBtn;

    private int currentPage = 0;
    private static final int ITEMS_PER_PAGE = 10; // Global rule: 10 records per page
    private int totalVendors = 0;
    private PauseTransition searchDebounce;
    private final AtomicLong vendorLoadRequestVersion = new AtomicLong();

    private VendorDAO vendorDAO = new VendorDAO();
    private ObservableList<Vendor> vendorList = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.MASTER_DATA_EDIT, null)) return;
        setupTable();
        
        searchDebounce = new PauseTransition(Duration.millis(300));
        searchDebounce.setOnFinished(e -> {
            currentPage = 0;
            loadVendors();
        });

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            searchDebounce.playFromStart();
        });

        loadVendors();
    }

    private void setupTable() {
        idCol.setCellValueFactory(new PropertyValueFactory<>("id"));
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        contactPersonCol.setCellValueFactory(new PropertyValueFactory<>("contactPerson"));  // Updated
        phoneCol.setCellValueFactory(new PropertyValueFactory<>("phone"));                  // New
        emailCol.setCellValueFactory(new PropertyValueFactory<>("email"));
        gstCol.setCellValueFactory(new PropertyValueFactory<>("gstNo"));
        addressCol.setCellValueFactory(new PropertyValueFactory<>("address"));

        // Apply wrapping and formatting
        TableFormatUtil.setupRichCellFactory(nameCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(contactPersonCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(phoneCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(emailCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(gstCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(addressCol, ColumnType.TEXT);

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
        loadingIndicator.setVisible(true);
        vendorTable.setOpacity(0.5);
        vendorTable.setPlaceholder(new Label("Loading vendors..."));
        
        final String query = searchField.getText() != null ? searchField.getText().trim() : "";
        final int offset = currentPage * ITEMS_PER_PAGE;
        final long requestVersion = vendorLoadRequestVersion.incrementAndGet();

        record VendorPage(List<Vendor> vendors, int totalCount) {}

        javafx.concurrent.Task<VendorPage> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected VendorPage call() throws Exception {
                CompletableFuture<Integer> totalCountFuture = CompletableFuture.supplyAsync(
                        () -> vendorDAO.getVendorCount(query),
                        BACKGROUND_EXECUTOR);
                CompletableFuture<List<Vendor>> vendorsFuture = CompletableFuture.supplyAsync(
                        () -> vendorDAO.getVendorsPage(query, offset, ITEMS_PER_PAGE),
                        BACKGROUND_EXECUTOR);
                return new VendorPage(vendorsFuture.join(), totalCountFuture.join());
            }

            @Override
            protected void succeeded() {
                if (requestVersion != vendorLoadRequestVersion.get()) {
                    return;
                }
                VendorPage page = getValue();
                totalVendors = page.totalCount();
                vendorList.setAll(page.vendors());
                vendorTable.setItems(vendorList);
                if (page.vendors().isEmpty()) {
                    vendorTable.setPlaceholder(new Label(query.isEmpty() ? "No vendors found." : "No results for '" + query + "'"));
                }
                updatePaginationUI();
                loadingIndicator.setVisible(false);
                vendorTable.setOpacity(1.0);
            }

            @Override
            protected void failed() {
                if (requestVersion != vendorLoadRequestVersion.get()) {
                    return;
                }
                logger.error("Failed to load vendors", getException());
                loadingIndicator.setVisible(false);
                vendorTable.setOpacity(1.0);
                vendorTable.setPlaceholder(new Label("Error loading vendors."));
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void updatePaginationUI() {
        int start = totalVendors == 0 ? 0 : currentPage * ITEMS_PER_PAGE + 1;
        int end = Math.min((currentPage + 1) * ITEMS_PER_PAGE, totalVendors);
        paginationLabel.setText(String.format("Showing %d-%d of %d items", start, end, totalVendors));
        
        prevPageBtn.setDisable(currentPage == 0);
        nextPageBtn.setDisable(end >= totalVendors);
    }

    @FXML
    private void handlePreviousPage() {
        if (currentPage > 0) {
            currentPage--;
            loadVendors();
        }
    }

    @FXML
    private void handleNextPage() {
        if ((currentPage + 1) * ITEMS_PER_PAGE < totalVendors) {
            currentPage++;
            loadVendors();
        }
    }

    @FXML
    public void handleSearch() {
        currentPage = 0;
        loadVendors();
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

    @FXML
    private void handleExportCSV() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Vendors to CSV");
        fileChooser.setInitialFileName("vendor_export.csv");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = fileChooser.showSaveDialog(vendorTable.getScene().getWindow());

        if (file != null) {
            loadingIndicator.setVisible(true);
            javafx.concurrent.Task<Void> exportTask = new javafx.concurrent.Task<>() {
                @Override
                protected Void call() throws Exception {
                    MigrationExporter.exportVendors(file);
                    return null;
                }

                @Override
                protected void succeeded() {
                    loadingIndicator.setVisible(false);
                    showAlert("Export Successful", "Vendor records exported successfully.");
                }

                @Override
                protected void failed() {
                    loadingIndicator.setVisible(false);
                    showAlert("Export Failed", "Error exporting vendors: " + getException().getMessage());
                    logger.error("Error exporting vendors", getException());
                }
            };
            AppExecutor.runTask(exportTask);
        }
    }
}
