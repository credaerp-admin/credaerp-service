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
import com.saitech.pos.util.UiUtil;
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
    private TableColumn<T, String> locationCol;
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
    private boolean initialized;
    private static final int MAX_ROWS_IN_TABLE = 1000;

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
        if (initialized) {
            applyConfig();
        }
    }

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        initialized = true;
        applyConfig();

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
            String previousValue = event.getOldValue();
            String newValue = event.getNewValue() != null ? event.getNewValue().trim() : "";
            if (newValue.isEmpty()) {
                loadData();
                showAlert("Validation Error", "Name cannot be blank.");
                return;
            }
            try {
                item.getClass().getMethod("setName", String.class).invoke(item, newValue);
            } catch (Exception e) {
                logger.error("Error updating name field inline for {}", entityName, e);
                restoreProperty(item, "setName", previousValue);
                loadData();
                showAlert("Error", "Could not update name inline.");
                return;
            }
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
                        restoreProperty(item, "setName", previousValue);
                        logger.error("Error saving record", getException());
                        showAlert("Error", "Save failed: " + getException().getMessage());
                        loadData();
                    }
                };
                AppExecutor.runTask(saveTask);
            }
        });

        descriptionCol.setCellValueFactory(cellData -> {
            T value = cellData.getValue();
            if (value == null) {
                return new SimpleStringProperty("");
            }
            try {
                java.lang.reflect.Method method = value.getClass().getMethod("getDescription");
                Object desc = method.invoke(value);
                return new SimpleStringProperty(desc != null ? desc.toString() : "");
            } catch (NoSuchMethodException e) {
                logger.trace("Could not read description property from {} / {} (expected if entity has no description)", value.getClass().getName(), entityName);
                return new SimpleStringProperty("");
            } catch (Exception e) {
                logger.error("Unexpected error reading description property from {} / {}", value.getClass().getName(), entityName, e);
                return new SimpleStringProperty("");
            }
        });

        // Location column — only shown/relevant for entities that have a getLocation() method (e.g. Rack)
        if (locationCol != null) {
            locationCol.setCellValueFactory(cellData -> {
                T value = cellData.getValue();
                if (value == null) return new SimpleStringProperty("");
                try {
                    java.lang.reflect.Method method = value.getClass().getMethod("getLocation");
                    Object loc = method.invoke(value);
                    return new SimpleStringProperty(loc != null ? loc.toString() : "");
                } catch (NoSuchMethodException e) {
                    return new SimpleStringProperty(""); // Not all masters have location
                } catch (Exception e) {
                    return new SimpleStringProperty("");
                }
            });
        }
        descriptionCol.setCellFactory(TextFieldTableCell.forTableColumn());
        descriptionCol.setOnEditCommit(event -> {
            T item = event.getRowValue();
            String previousValue = event.getOldValue();
            try {
                java.lang.reflect.Method method = item.getClass().getMethod("setDescription", String.class);
                method.invoke(item, event.getNewValue());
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
                            restoreProperty(item, "setDescription", previousValue);
                            logger.error("Error saving record", getException());
                            showAlert("Error", "Save failed: " + getException().getMessage());
                            loadData();
                        }
                    };
                    AppExecutor.runTask(saveTask);
                }
            } catch (Exception e) {
                logger.error("Error updating description inline for {}", entityName, e);
                restoreProperty(item, "setDescription", previousValue);
                loadData();
                showAlert("Error", "Could not update description inline.");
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
            setUIBusy(true);
            masterTable.setPlaceholder(new Label("Loading " + entityName + " data..."));
            javafx.concurrent.Task<List<T>> loadTask = new javafx.concurrent.Task<>() {
                @Override
                protected List<T> call() throws Exception {
                    return getAllFunction.get();
                }
            };

            loadTask.setOnSucceeded(e -> {
                setUIBusy(false);
                List<T> data = loadTask.getValue();
                List<T> view = limitRowsForUi(data);
                masterList.setAll(view);
                masterTable.setItems(masterList);
                updateTitleWithCount(data, view);
                if (data.isEmpty()) {
                    masterTable.setPlaceholder(new Label("No records found for " + entityName));
                }
            });

            loadTask.setOnFailed(e -> {
                setUIBusy(false);
                logger.error("Failed to load master data for {}", entityName, loadTask.getException());
                masterTable.setPlaceholder(new Label("Failed to load data."));
                showAlert("Error", "Could not load " + entityName + " data.");
            });

            AppExecutor.runTask(loadTask);
        }
    }

    private void searchData(String query) {
        if (searchFunction != null) {
            setUIBusy(true);
            // No need for placeholder here as it's a quick search usually
            javafx.concurrent.Task<List<T>> searchTask = new javafx.concurrent.Task<>() {
                @Override
                protected List<T> call() throws Exception {
                    return searchFunction.apply(query);
                }
            };

            searchTask.setOnSucceeded(e -> {
                setUIBusy(false);
                List<T> data = searchTask.getValue();
                List<T> view = limitRowsForUi(data);
                masterList.setAll(view);
                masterTable.setItems(masterList);
                updateTitleWithCount(data, view);
            });

            searchTask.setOnFailed(e -> {
                setUIBusy(false);
                logger.error("Failed to search master data for {}", entityName, searchTask.getException());
                showAlert("Error", "Could not search " + entityName + " data.");
            });

            AppExecutor.runTask(searchTask);
        }
    }

    /**
     * Guardrail against UI slowness when master tables grow very large over years.
     * Shows only the first N rows and encourages searching to narrow results.
     */
    private List<T> limitRowsForUi(List<T> data) {
        if (data == null || data.size() <= MAX_ROWS_IN_TABLE) {
            return data != null ? data : List.of();
        }
        return data.subList(0, MAX_ROWS_IN_TABLE);
    }

    private void updateTitleWithCount(List<T> fullData, List<T> viewData) {
        if (titleLabel == null) {
            return;
        }
        int total = fullData != null ? fullData.size() : 0;
        int shown = viewData != null ? viewData.size() : 0;
        if (total > shown) {
            titleLabel.setText(String.format("%s (showing %d of %d — refine search)", entityName, shown, total));
        } else {
            titleLabel.setText(entityName);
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
            UiUtil.configureModal(dialogStage, masterTable.getScene().getWindow());
            Scene scene = UiUtil.createStyledScene(getClass(), page);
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
                    masterController.setEntityFactory(() -> instantiateEntity(entity));
                }
            }

            dialogStage.showAndWait();
            loadData(); // Refresh after form closes

        } catch (Exception e) {
            logger.error("Error opening master form for {}", entityName, e);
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
                logger.error("Error preparing delete for {}", entityName, e);
                showAlert("Error", "Could not delete item: " + e.getMessage());
            }
        }
    }

    private void applyConfig() {
        if (titleLabel != null && entityName != null) {
            titleLabel.setText(entityName + " Master");
        }
        
        // Streamline columns based on entity type to prevent misleading headers
        if (entityName != null && locationCol != null) {
            if ("Unit".equalsIgnoreCase(entityName)) {
                locationCol.setText("Symbol");
                locationCol.setCellValueFactory(new PropertyValueFactory<>("symbol"));
                locationCol.setVisible(true);
            } else if ("Doctor".equalsIgnoreCase(entityName)) {
                locationCol.setText("Specialization");
                locationCol.setCellValueFactory(new PropertyValueFactory<>("specialization"));
                locationCol.setVisible(true);
            } else if ("Rack".equalsIgnoreCase(entityName)) {
                locationCol.setText("Location");
                locationCol.setCellValueFactory(new PropertyValueFactory<>("location"));
                locationCol.setVisible(true);
            } else if ("Tax".equalsIgnoreCase(entityName)) {
                locationCol.setText("Percentage");
                locationCol.setCellValueFactory(new PropertyValueFactory<>("percentage"));
                locationCol.setVisible(true);
            } else {
                // For Brand, Category, Item Group, Manufacturer, GenericContent, etc.
                // Hide the unused column
                locationCol.setVisible(false);
            }
        }

        if (initialized && getAllFunction != null) {
            // Defer data load to AFTER the stage is shown.
            // Without this, the async task's UI update fires before the scene is
            // fully attached, so rows never appear until something (e.g. clicking
            // "Add") forces a second loadData() call.
            javafx.application.Platform.runLater(this::loadData);
        }
    }

    private void restoreProperty(T item, String setterName, String value) {
        if (item == null) {
            return;
        }
        try {
            item.getClass().getMethod(setterName, String.class).invoke(item, value);
        } catch (Exception restoreException) {
            logger.debug("Unable to restore property via {}", setterName, restoreException);
        }
    }

    @SuppressWarnings("unchecked")
    private T instantiateEntity(T currentEntity) {
        Class<?> entityType = null;
        if (currentEntity != null) {
            entityType = currentEntity.getClass();
        } else if (!masterList.isEmpty() && masterList.get(0) != null) {
            entityType = masterList.get(0).getClass();
        }

        if (entityType == null) {
            logger.warn("Cannot infer entity type for generic master form: {}", entityName);
            return null;
        }

        try {
            return (T) entityType.getDeclaredConstructor().newInstance();
        } catch (Exception e) {
            logger.error("Unable to instantiate entity type {} for {}", entityType.getName(), entityName, e);
            return null;
        }
    }

    private void setUIBusy(boolean busy) {
        if (masterProgress != null) masterProgress.setVisible(busy);
        masterTable.setDisable(busy);
        // Do NOT disable searchField — it causes focus to jump away mid-typing
    }

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            UiUtil.styleAlert(getClass(), alert);
            alert.showAndWait();
        });
    }
}
