package com.saitech.pos.controller;

import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.concurrent.Task;
import com.saitech.pos.util.AppExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public class MasterSetupController<T> implements Initializable {

    @FXML
    private Label titleLabel;
    @FXML
    private TextField searchField;
    @FXML
    private TableView<T> masterTable;
    @FXML
    private TableColumn<T, Integer> idCol;
    @FXML
    private TableColumn<T, String> nameCol;
    @FXML
    private TableColumn<T, String> descriptionCol;
    @FXML
    private TableColumn<T, Void> actionCol;
    @FXML
    private ProgressIndicator masterProgress;

    private static final Logger logger = LoggerFactory.getLogger(MasterSetupController.class);

    private String entityName;
    private Supplier<List<T>> getAllFunction;
    private Function<String, List<T>> searchFunction;
    private Consumer<T> saveFunction;
    private Consumer<Integer> deleteFunction;
    private String formFxml;
    private Class<?> controllerClass; // Add this to store the controller class

    private ObservableList<T> masterList = FXCollections.observableArrayList();

    public void setConfig(String entityName,
                          Supplier<List<T>> getAllFunction,
                          Function<String, List<T>> searchFunction,
                          Consumer<T> saveFunction,
                          Consumer<Integer> deleteFunction,
                          String formFxml,
                          Class<?> controllerClass) { // Add controller class parameter
        this.entityName = entityName;
        this.getAllFunction = getAllFunction;
        this.searchFunction = searchFunction;
        this.saveFunction = saveFunction;
        this.deleteFunction = deleteFunction;
        this.formFxml = formFxml;
        this.controllerClass = controllerClass;
    }

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (entityName != null) {
            titleLabel.setText(entityName + " Master");
        }
        setupTable();
        loadData();

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && newVal.length() >= 2) {
                searchData(newVal);
            } else {
                loadData();
            }
        });
    }

    private void setupTable() {
        idCol.setCellValueFactory(new PropertyValueFactory<>("id"));

        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        nameCol.setCellFactory(TextFieldTableCell.forTableColumn());
        nameCol.setOnEditCommit(event -> {
            T item = event.getRowValue();
            if (saveFunction != null) {
                setUIBusy(true);
                Task<Void> saveTask = new Task<>() {
                    @Override
                    protected Void call() throws Exception {
                        saveFunction.accept(item);
                        return null;
                    }

                    @Override
                    protected void succeeded() {
                        setUIBusy(false);
                        loadData();
                    }

                    @Override
                    protected void failed() {
                        setUIBusy(false);
                        logger.error("Error saving record", getException());
                        showAlert("Error", "Save failed: " + getException().getMessage());
                    }
                };
                AppExecutor.runTask(saveTask);
            }
        });

        descriptionCol.setCellValueFactory(cellData -> {
            try {
                Object desc = cellData.getValue().getClass()
                        .getMethod("getDescription").invoke(cellData.getValue());
                return new SimpleStringProperty(desc != null ? desc.toString() : "");
            } catch (Exception e) {
                return new SimpleStringProperty("");
            }
        });
        descriptionCol.setCellFactory(TextFieldTableCell.forTableColumn());
        descriptionCol.setOnEditCommit(event -> {
            T item = event.getRowValue();
            try {
                item.getClass().getMethod("setDescription", String.class)
                        .invoke(item, event.getNewValue());
                if (saveFunction != null) {
                    setUIBusy(true);
                    Task<Void> saveTask = new Task<>() {
                        @Override
                        protected Void call() throws Exception {
                            saveFunction.accept(item);
                            return null;
                        }

                        @Override
                        protected void succeeded() {
                            setUIBusy(false);
                            loadData();
                        }

                        @Override
                        protected void failed() {
                            setUIBusy(false);
                            logger.error("Error saving record", getException());
                            showAlert("Error", "Save failed: " + getException().getMessage());
                        }
                    };
                    AppExecutor.runTask(saveTask);
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        });

        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button editBtn = new Button("✎");
            private final Button deleteBtn = new Button("✖");
            private final HBox buttons = new HBox(5, editBtn, deleteBtn);

            {
                editBtn.setStyle("-fx-background-color: #3498db; -fx-text-fill: white; -fx-padding: 3 8; -fx-cursor: hand;");
                editBtn.setOnAction(event -> {
                    T item = getTableView().getItems().get(getIndex());
                    showForm(item);
                });

                deleteBtn.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-padding: 3 8; -fx-cursor: hand;");
                deleteBtn.setOnAction(event -> {
                    T item = getTableView().getItems().get(getIndex());
                    confirmDelete(item);
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : buttons);
            }
        });

        masterTable.setEditable(true);
        masterTable.setItems(masterList);
    }

    private void loadData() {
        if (getAllFunction != null) {
            masterTable.setPlaceholder(new Label("Loading " + entityName + " data..."));
            javafx.concurrent.Task<List<T>> loadTask = new javafx.concurrent.Task<>() {
                @Override
                protected List<T> call() throws Exception {
                    return getAllFunction.get();
                }
            };

            loadTask.setOnSucceeded(e -> {
                List<T> data = loadTask.getValue();
                masterList.setAll(data);
                masterTable.setItems(masterList);
                if (data.isEmpty()) {
                    masterTable.setPlaceholder(new Label("No records found for " + entityName));
                }
            });

            loadTask.setOnFailed(e -> {
                masterTable.setPlaceholder(new Label("Failed to load data."));
            });

            AppExecutor.runTask(loadTask);
        }
    }

    private void searchData(String query) {
        if (searchFunction != null) {
            // No need for placeholder here as it's a quick search usually
            javafx.concurrent.Task<List<T>> searchTask = new javafx.concurrent.Task<>() {
                @Override
                protected List<T> call() throws Exception {
                    return searchFunction.apply(query);
                }
            };

            searchTask.setOnSucceeded(e -> {
                List<T> data = searchTask.getValue();
                masterList.setAll(data);
                masterTable.setItems(masterList);
            });

            AppExecutor.runTask(searchTask);
        }
    }

    @FXML
    private void handleAdd() {
        showForm(null);
    }

    private void showForm(T entity) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource(formFxml != null ? formFxml : "/fxml/master_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle((entity == null ? "Add New " : "Edit ") + entityName);
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(masterTable.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);

            // Get the controller
            Object controller = loader.getController();

            // Handle different controller types using reflection or instanceof checks
            if (controllerClass != null) {
                // For BrandFormController
                if (controller instanceof BrandFormController) {
                    BrandFormController brandController = (BrandFormController) controller;
                    brandController.setBrand((com.saitech.pos.model.Brand) entity);
                }
                // For UnitFormController
                else if (controller instanceof UnitFormController) {
                    UnitFormController unitController = (UnitFormController) controller;
                    unitController.setUnit((com.saitech.pos.model.Unit) entity);
                }
                // For CategoryFormController
                else if (controller instanceof CategoryFormController) {
                    CategoryFormController categoryController = (CategoryFormController) controller;
                    categoryController.setCategory((com.saitech.pos.model.Category) entity);
                }
                // For ManufacturerFormController
                else if (controller instanceof ManufacturerFormController) {
                    ManufacturerFormController mfrController = (ManufacturerFormController) controller;
                    mfrController.setManufacturer((com.saitech.pos.model.Manufacturer) entity);
                }
                // For DoctorFormController
                else if (controller instanceof DoctorFormController) {
                    DoctorFormController doctorController = (DoctorFormController) controller;
                    doctorController.setDoctor((com.saitech.pos.model.Doctor) entity);
                }
                // For RackFormController
                else if (controller instanceof RackFormController) {
                    RackFormController rackController = (RackFormController) controller;
                    rackController.setRack((com.saitech.pos.model.Rack) entity);
                }
                // For GroupFormController
                else if (controller instanceof GroupFormController) {
                    GroupFormController groupController = (GroupFormController) controller;
                    groupController.setGroup((com.saitech.pos.model.ItemGroup) entity);
                }
                // For ScheduleFormController
                else if (controller instanceof ScheduleFormController) {
                    ScheduleFormController scheduleController = (ScheduleFormController) controller;
                    scheduleController.setSchedule((com.saitech.pos.model.Schedule) entity);
                }
                // For TaxFormController
                else if (controller instanceof TaxFormController) {
                    TaxFormController taxController = (TaxFormController) controller;
                    taxController.setTax((com.saitech.pos.model.Tax) entity);
                }
                // For GenericContentFormController
                else if (controller instanceof GenericContentFormController) {
                    GenericContentFormController contentController = (GenericContentFormController) controller;
                    contentController.setGenericContent((com.saitech.pos.model.GenericContent) entity);
                }
                // For generic MasterFormController
                else if (controller instanceof MasterFormController) {
                    MasterFormController<T> masterController = (MasterFormController<T>) controller;
                    masterController.setEntity(entity);
                    masterController.setSaveFunction(saveFunction);
                    masterController.setOnSaved(this::loadData);
                }
            }

            dialogStage.showAndWait();
            loadData(); // Refresh after form closes

        } catch (Exception e) {
            e.printStackTrace();
            showAlert("Error", "Could not open form: " + e.getMessage());
        }
    }

    private void confirmDelete(T item) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Confirm Delete");
        alert.setHeaderText("Delete " + entityName);
        try {
            String name = (String) item.getClass().getMethod("getName").invoke(item);
            alert.setContentText("Are you sure you want to delete: " + name + "?");
        } catch (Exception e) {
            alert.setContentText("Are you sure you want to delete this item?");
        }

        Optional<ButtonType> result = alert.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            setUIBusy(true);
            try {
                int id = (int) item.getClass().getMethod("getId").invoke(item);
                if (deleteFunction != null) {
                    Task<Void> deleteTask = new Task<>() {
                        @Override
                        protected Void call() throws Exception {
                            deleteFunction.accept(id);
                            return null;
                        }

                        @Override
                        protected void succeeded() {
                            setUIBusy(false);
                            loadData();
                        }

                        @Override
                        protected void failed() {
                            setUIBusy(false);
                            logger.error("Error deleting record", getException());
                            showAlert("Error", "Delete failed: " + getException().getMessage());
                        }
                    };
                    AppExecutor.runTask(deleteTask);
                }
            } catch (Exception e) {
                setUIBusy(false);
                e.printStackTrace();
                showAlert("Error", "Could not delete item: " + e.getMessage());
            }
        }
    }

    private void setUIBusy(boolean busy) {
        if (masterProgress != null) masterProgress.setVisible(busy);
        masterTable.setDisable(busy);
        searchField.setDisable(busy);
    }

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }
}