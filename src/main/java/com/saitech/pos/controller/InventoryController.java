package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.BrandDAO;
import com.saitech.pos.dao.UnitDAO;
import com.saitech.pos.dao.CategoryDAO;
import com.saitech.pos.dao.ManufacturerDAO;
import com.saitech.pos.dao.DoctorDAO;
import com.saitech.pos.dao.RackDAO;
import com.saitech.pos.dao.GroupDAO;
import com.saitech.pos.dao.ScheduleDAO;
import com.saitech.pos.dao.TaxDAO;
import com.saitech.pos.dao.GenericContentDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.Category;
import com.saitech.pos.model.Brand;
import com.saitech.pos.model.Unit;
import com.saitech.pos.model.Manufacturer;
import com.saitech.pos.model.Doctor;
import com.saitech.pos.model.Rack;
import com.saitech.pos.model.ItemGroup;
import com.saitech.pos.model.Schedule;
import com.saitech.pos.model.GenericContent;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.DatabaseInitializer;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.TableFormatUtil;
import com.saitech.pos.model.ColumnType;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.List;
import java.util.ArrayList;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.control.TableView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TabPane;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Label;
import javafx.scene.control.Button;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.ListCell;
import javafx.application.Platform;
import javafx.scene.control.Dialog;
import javafx.scene.control.Tooltip;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.beans.property.SimpleStringProperty;

import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.animation.PauseTransition;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.net.URL;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;

public class InventoryController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(InventoryController.class);

    @FXML
    private TextField searchField;
    @FXML
    private TableView<Item> itemTable;
    @FXML
    private TableColumn<Item, String> nameCol;

    @FXML
    private TableColumn<Item, Item> mrpCol;
    @FXML
    private TableColumn<Item, Item> salePriceCol;
    @FXML
    private TableColumn<Item, Item> wholesaleCol;

    @FXML
    private TableColumn<Item, Item> stockCol;
    @FXML
    private TableColumn<Item, String> netContentCol;
    @FXML
    private TableColumn<Item, Integer> reorderCol;
    @FXML
    private TableColumn<Item, String> hsnCol;
    @FXML
    private TableColumn<Item, String> mfrCol;
    @FXML
    private TableColumn<Item, String> rackCol;
    @FXML
    private TableColumn<Item, Void> actionCol;

    @FXML
    private ComboBox<String> categoryCombo;
    @FXML
    private ComboBox<String> statusCombo;
    @FXML
    private TabPane inventoryTabPane;
    @FXML
    private ProgressIndicator loadingIndicator;
    @FXML
    private Label paginationLabel;
    @FXML
    private Button prevPageBtn;
    @FXML
    private Button nextPageBtn;
    @FXML
    private Button syncCloudBtn, addMedicineBtn, doctorSetupBtn, manufacturerSetupBtn, rackSetupBtn, groupSetupBtn, scheduleSetupBtn, itemSetupBtn, contentSetupBtn, expiryIssueBtn, expiryRegisterBtn;
    @FXML
    private Label stockSectionLabel;

    private int currentPage = 0;
    private static final int ITEMS_PER_PAGE = 10; // Global rule: 10 records per page
    private int totalItems = 0;

    private final ItemDAO itemDAO = new ItemDAO();
    private final com.saitech.pos.dao.ItemVariantDAO itemVariantDAO = new com.saitech.pos.dao.ItemVariantDAO();
    private final BrandDAO brandDAO = new BrandDAO();
    private final UnitDAO unitDAO = new UnitDAO();
    private final CategoryDAO categoryDAO = new CategoryDAO();
    private final ManufacturerDAO manufacturerDAO = new ManufacturerDAO();
    private final DoctorDAO doctorDAO = new DoctorDAO();
    private final RackDAO rackDAO = new RackDAO();
    private final GroupDAO groupDAO = new GroupDAO();
    private final ScheduleDAO scheduleDAO = new ScheduleDAO();
    private final TaxDAO taxDAO = new TaxDAO();
    private final GenericContentDAO contentDAO = new GenericContentDAO();

    private PauseTransition searchDebounce;
    private final ObservableList<Item> itemList = FXCollections.observableArrayList();
    private final AtomicLong loadRequestVersion = new AtomicLong();
    private boolean suppressFilterListeners = false;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.INVENTORY_VIEW, null)) return;
        setupTable();
        setupFilters();
        loadItemsAsync(0);
        applyFeatureGuards();

        // Enforce grow priorities for full workspace utilization
        VBox.setVgrow(itemTable, Priority.ALWAYS);
    }
    
    private void applyFeatureGuards() {
        boolean isPharmacy = FeatureFlags.isPharmacy();
        if (syncCloudBtn != null) {
            syncCloudBtn.setVisible(isPharmacy);
            syncCloudBtn.setManaged(isPharmacy);
        }
        if (addMedicineBtn != null) {
            addMedicineBtn.setText(isPharmacy ? "➕ Add Medicine" : "➕ Add Item");
        }
        if (searchField != null) {
            searchField.setPromptText(isPharmacy
                    ? "Search items by name, barcode or generic..."
                    : "Search items by name, barcode or brand...");
        }
        if (doctorSetupBtn != null) {
            doctorSetupBtn.setVisible(isPharmacy);
            doctorSetupBtn.setManaged(isPharmacy);
        }
        if (manufacturerSetupBtn != null) {
            manufacturerSetupBtn.setVisible(isPharmacy);
            manufacturerSetupBtn.setManaged(isPharmacy);
        }
        if (scheduleSetupBtn != null) {
            scheduleSetupBtn.setVisible(isPharmacy);
            scheduleSetupBtn.setManaged(isPharmacy);
        }
        if (contentSetupBtn != null) {
            contentSetupBtn.setVisible(isPharmacy);
            contentSetupBtn.setManaged(isPharmacy);
        }
        if (itemSetupBtn != null) {
            itemSetupBtn.setText(isPharmacy ? "💊 Item Setup" : "📦 Product Setup");
        }
        if (stockSectionLabel != null) {
            stockSectionLabel.setText(isPharmacy ? "Stock Management & Expiry" : "Stock Management");
        }
        if (expiryIssueBtn != null) {
            expiryIssueBtn.setVisible(isPharmacy);
            expiryIssueBtn.setManaged(isPharmacy);
        }
        if (expiryRegisterBtn != null) {
            expiryRegisterBtn.setVisible(isPharmacy);
            expiryRegisterBtn.setManaged(isPharmacy);
        }
        if (salePriceCol != null) {
            salePriceCol.setVisible(!isPharmacy);
        }
        if (wholesaleCol != null) {
            wholesaleCol.setVisible(!isPharmacy && com.saitech.pos.util.Capabilities.supportsPartyPricing());
        }
        if (netContentCol != null) {
            netContentCol.setVisible(isPharmacy);
        }
        if (mfrCol != null && !isPharmacy) {
            mfrCol.setText("Brand");
        }
    }

    private void setupFilters() {
        configureSimpleFilterCombo(categoryCombo, "All Categories");
        configureSimpleFilterCombo(statusCombo, "All Status");

        // Populate Categories asynchronously
        categoryCombo.setPlaceholder(new Label("Loading..."));
        
        javafx.concurrent.Task<List<Category>> loadCategoriesTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<Category> call() throws Exception {
                return categoryDAO.getAll();
            }
        };

        loadCategoriesTask.setOnSucceeded(e -> {
            List<Category> categories = loadCategoriesTask.getValue();
            ObservableList<String> categoryNames = FXCollections.observableArrayList("All Categories");
            categories.forEach(c -> categoryNames.add(c.getName()));
            suppressFilterListeners = true;
            try {
                categoryCombo.setItems(categoryNames);
                categoryCombo.getSelectionModel().selectFirst();
                categoryCombo.setPlaceholder(null);
            } finally {
                suppressFilterListeners = false;
            }
        });

        loadCategoriesTask.setOnFailed(e -> {
            logger.error("Failed to load categories for filter", loadCategoriesTask.getException());
            suppressFilterListeners = true;
            try {
                categoryCombo.setItems(FXCollections.observableArrayList("All Categories"));
                categoryCombo.getSelectionModel().selectFirst();
            } finally {
                suppressFilterListeners = false;
            }
        });

        AppExecutor.runTask(loadCategoriesTask);

        // Populate Status
        if (FeatureFlags.isPharmacy()) {
            statusCombo.setItems(FXCollections.observableArrayList(
                    "All Status", "In Stock", "Low Stock", "Out of Stock"
            ));
        } else {
            statusCombo.setItems(FXCollections.observableArrayList(
                    "All Status", "Needs Pricing", "In Stock", "Low Stock", "Out of Stock"
            ));
        }
        statusCombo.getSelectionModel().selectFirst();

        // Add Listeners
        searchDebounce = new PauseTransition(Duration.millis(400)); // 400ms debounce prevents query flooding
        searchDebounce.setOnFinished(e -> applyFilters());

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (suppressFilterListeners) {
                return;
            }
            searchDebounce.playFromStart();
        });
        
        categoryCombo.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (!suppressFilterListeners) {
                applyFilters();
            }
        });
        statusCombo.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (!suppressFilterListeners) {
                applyFilters();
            }
        });
    }

    private void configureSimpleFilterCombo(ComboBox<String> comboBox, String fallbackText) {
        comboBox.setButtonCell(createSimpleFilterCell(fallbackText));
        comboBox.setCellFactory(cb -> createSimpleFilterCell(fallbackText));
    }

    private ListCell<String> createSimpleFilterCell(String fallbackText) {
        return new ListCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                    setStyle("");
                    return;
                }

                setText(item != null ? item : fallbackText);
                applySimpleCellStyle(isSelected());
            }

            @Override
            public void updateSelected(boolean selected) {
                super.updateSelected(selected);
                if (!isEmpty()) {
                    applySimpleCellStyle(selected);
                }
            }

            private void applySimpleCellStyle(boolean selected) {
                if (selected) {
                    setStyle("-fx-background-color: #ffffff; -fx-text-fill: -t-text-primary; -fx-font-weight: 600;");
                } else {
                    setStyle("-fx-background-color: transparent; -fx-text-fill: -t-text-primary;");
                }
            }
        };
    }

    private void setupTable() {
        TableFormatUtil.configureStandardTable(itemTable);
        itemTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        // Custom cells render labels/Text nodes and may not receive a cell-level
        // selection callback when the row selection changes. Refresh once after
        // the selection settles so every column reapplies its selected contrast.
        itemTable.getSelectionModel().selectedItemProperty().addListener((obs, oldItem, newItem) ->
                Platform.runLater(itemTable::refresh));
        
        // Unbind any conflicting column properties
        nameCol.prefWidthProperty().unbind();
        hsnCol.prefWidthProperty().unbind();
        mfrCol.prefWidthProperty().unbind();
        rackCol.prefWidthProperty().unbind();
        mrpCol.prefWidthProperty().unbind();
        netContentCol.prefWidthProperty().unbind();
        stockCol.prefWidthProperty().unbind();
        reorderCol.prefWidthProperty().unbind();
        actionCol.prefWidthProperty().unbind();

        // Enforce CONSTRAINED_RESIZE_POLICY to prevent horizontal scrolling
        itemTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);

        // Define logical layout weights (prefWidth acts as a relative weight in constrained mode)
        nameCol.setPrefWidth(260);
        nameCol.setMinWidth(150);

        hsnCol.setPrefWidth(80);
        hsnCol.setMinWidth(70);
        hsnCol.setMaxWidth(100);

        mfrCol.setPrefWidth(120);
        mfrCol.setMinWidth(100);

        rackCol.setPrefWidth(80);
        rackCol.setMinWidth(60);
        rackCol.setMaxWidth(100);

        mrpCol.setPrefWidth(95);
        mrpCol.setMinWidth(75);
        mrpCol.setMaxWidth(115);

        if (salePriceCol != null) {
            salePriceCol.prefWidthProperty().unbind();
            salePriceCol.setPrefWidth(95);
            salePriceCol.setMinWidth(75);
            salePriceCol.setMaxWidth(115);
        }

        netContentCol.setPrefWidth(90);
        netContentCol.setMinWidth(70);
        netContentCol.setMaxWidth(110);

        stockCol.setPrefWidth(100);
        stockCol.setMinWidth(80);
        stockCol.setMaxWidth(120);

        reorderCol.setPrefWidth(70);
        reorderCol.setMinWidth(50);
        reorderCol.setMaxWidth(90);

        // Actions column sized to fit 3 action buttons comfortably on all OS platforms
        actionCol.setPrefWidth(140);
        actionCol.setMinWidth(135);
        actionCol.setMaxWidth(155);

        if (!itemTable.getStyleClass().contains("entry-ledger-table")) {
            itemTable.getStyleClass().add("entry-ledger-table");
        }

        
        hsnCol.setCellValueFactory(new PropertyValueFactory<>("hsnCode"));
        hsnCol.setStyle("-fx-alignment: CENTER;");
        
        nameCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getName() != null ? cellData.getValue().getName() : ""));
        nameCol.setCellFactory(column -> new TableCell<Item, String>() {
            private final VBox vBox = new VBox(1);
            private final Label nameLbl = new Label();
            private final Label genericLbl = new Label();
            {
                nameLbl.getStyleClass().add("ledger-item-name");
                nameLbl.setWrapText(true);
                genericLbl.getStyleClass().add("ledger-item-salt");
                genericLbl.setWrapText(true);
                vBox.setAlignment(Pos.CENTER_LEFT);
                vBox.setPadding(new Insets(0, 5, 0, 5));

            }
            @Override
            protected void updateItem(String itemName, boolean empty) {
                super.updateItem(itemName, empty);
                if (empty || getIndex() < 0 || getIndex() >= getTableView().getItems().size()) {
                    setText(null);
                    setGraphic(null);
                } else {
                    Item item = getTableView().getItems().get(getIndex());
                    nameLbl.setText(item.getName() != null ? item.getName() : "");
                    String genericName = item.getGenericName() != null ? item.getGenericName().trim() : "";
                    String variantSummary = item.getVariantSummary() != null ? item.getVariantSummary().trim() : "";
                    vBox.getChildren().setAll(nameLbl);
                    if (!variantSummary.isEmpty()) {
                        genericLbl.setText(variantSummary);
                        vBox.getChildren().add(genericLbl);
                    } else if (!genericName.isEmpty()) {
                        genericLbl.setText(genericName);
                        vBox.getChildren().add(genericLbl);
                    }
                    setText(null);
                    setGraphic(vBox);
                    applySelectedTextColor();
                }
            }

            @Override
            public void updateSelected(boolean selected) {
                super.updateSelected(selected);
                applySelectedTextColor();
            }

            private void applySelectedTextColor() {
                if (isEmpty()) return;
                boolean selected = getTableRow() != null && getTableRow().isSelected();
                nameLbl.setTextFill(javafx.scene.paint.Color.web(selected ? "#FFFFFF" : "#0F172A"));
                genericLbl.setTextFill(javafx.scene.paint.Color.web(selected ? "#E2E8F0" : "#64748B"));
            }
        });


        
        mfrCol.setCellValueFactory(new PropertyValueFactory<>(
                FeatureFlags.isPharmacy() ? "manufacturerName" : "brandName"));
        TableFormatUtil.setupRichCellFactory(mfrCol, ColumnType.TEXT);


        rackCol.setCellValueFactory(new PropertyValueFactory<>("rackName"));
        rackCol.setCellFactory(column -> new TableCell<Item, String>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item != null && !item.isBlank() ? item : "-");
                    applyRackCellStyle();
                }
            }

            @Override
            public void updateSelected(boolean selected) {
                super.updateSelected(selected);
                if (!isEmpty()) {
                    applyRackCellStyle();
                }
            }

            private void applyRackCellStyle() {
                setAlignment(Pos.CENTER);
                if (getTableRow() != null && getTableRow().isSelected()) {
                    setStyle("-fx-text-fill: white; -fx-font-weight: 700;");
                } else {
                    setStyle("-fx-text-fill: -color-primary; -fx-font-weight: 700;");
                }
            }
        });


        

        mrpCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue()));
        mrpCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        mrpCol.setCellFactory(column -> new TableCell<Item, Item>() {

            @Override
            protected void updateItem(Item item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else if (!FeatureFlags.isPharmacy()
                        && item.getMrpRangeDisplay() != null && !item.getMrpRangeDisplay().isBlank()) {
                    setText(item.getMrpRangeDisplay());
                } else {
                    BigDecimal packMrp = computePackMrp(item);
                    if (!FeatureFlags.isPharmacy() && (packMrp == null || packMrp.compareTo(BigDecimal.ZERO) <= 0)) {
                        setText("-");
                    } else {
                        setText(packMrp != null ? String.format("%,.2f", packMrp) : "");
                    }
                }
            }

            private BigDecimal computePackMrp(Item item) {
                if (item == null) return null;
                // MRP is always the printed price of the configured pack. The
                // loose-sale flag changes quantity eligibility only; it must
                // never reinterpret or multiply the stored pack MRP.
                return item.getMrp();
            }
        });

        if (salePriceCol != null) {
            salePriceCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue()));
            salePriceCol.setStyle("-fx-alignment: CENTER-RIGHT;");
            salePriceCol.setCellFactory(column -> new TableCell<Item, Item>() {
                @Override
                protected void updateItem(Item item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty || item == null) {
                        setText(null);
                        setStyle("");
                    } else if (item.getSalePriceRangeDisplay() != null && !item.getSalePriceRangeDisplay().isBlank()) {
                        setText(item.getSalePriceRangeDisplay());
                        setStyle("");
                    } else {
                        BigDecimal price = (item.getSellingRate() != null && item.getSellingRate().compareTo(BigDecimal.ZERO) > 0)
                                ? item.getSellingRate()
                                : item.getMrp();
                        if (price == null || price.compareTo(BigDecimal.ZERO) <= 0) {
                            setText("Not Set");
                            boolean selected = getTableRow() != null && getTableRow().isSelected();
                            setStyle(selected ? "-fx-text-fill: white; -fx-font-weight: 700;" : "-fx-text-fill: #D97706; -fx-font-weight: 700;");
                        } else {
                            setText(String.format("%,.2f", price));
                            setStyle("");
                        }
                    }
                }
            });
        }
        if (wholesaleCol != null) {
            wholesaleCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue()));
            wholesaleCol.setCellFactory(column -> new TableCell<Item, Item>() {
                @Override
                protected void updateItem(Item item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty || item == null) {
                        setText(null);
                    } else {
                        BigDecimal ws = item.getWholesaleRate();
                        setText(ws != null && ws.compareTo(BigDecimal.ZERO) > 0
                                ? String.format("%,.2f", ws)
                                : "-");
                    }
                }
            });
        }



        netContentCol.setCellValueFactory(cellData -> {
            Item item = cellData.getValue();
            return new javafx.beans.property.SimpleStringProperty(item != null ? item.getPackingDisplay() : "");
        });
        netContentCol.setStyle("-fx-alignment: CENTER;");

        stockCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue()));
        stockCol.setCellFactory(column -> new TableCell<Item, Item>() {
            @Override
            protected void updateItem(Item item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(formatStock(item));
                    applyStockCellStyle(item.getCurrentStock(), item);
                }
            }

            private String formatStock(Item item) {
                if (item == null) return "0";
                java.math.BigDecimal mult = item.getEffectivePackSize();
                if (mult != null && mult.compareTo(java.math.BigDecimal.valueOf(100)) >= 0) {
                    java.math.BigDecimal qty = java.math.BigDecimal.valueOf(item.getCurrentStock())
                            .divide(mult, 3, java.math.RoundingMode.HALF_UP)
                            .stripTrailingZeros();
                    String unitSuffix = (item.getUnitCode() != null && !item.getUnitCode().isBlank())
                            ? " " + item.getUnitCode().trim().toUpperCase() : "";
                    return qty.toPlainString() + unitSuffix;
                }
                return String.valueOf(item.getCurrentStock());
            }

            @Override
            public void updateSelected(boolean selected) {
                super.updateSelected(selected);
                if (!isEmpty() && getItem() != null) {
                    applyStockCellStyle(getItem().getCurrentStock(), getItem());
                }
            }

            private void applyStockCellStyle(Integer stockQty, Item rowItem) {
                setAlignment(Pos.CENTER);
                if (getTableRow() != null && getTableRow().isSelected()) {
                    setStyle("-fx-text-fill: white; -fx-font-weight: 800;");
                    return;
                }
                int reorderLevel = rowItem != null ? rowItem.getReorderLevel() : 0;
                java.math.BigDecimal mult = rowItem != null ? rowItem.getEffectivePackSize() : java.math.BigDecimal.ONE;
                double effectiveStock = (mult != null && mult.compareTo(java.math.BigDecimal.valueOf(100)) >= 0)
                        ? stockQty / mult.doubleValue()
                        : stockQty.doubleValue();
                if (effectiveStock <= reorderLevel) {
                    setStyle("-fx-text-fill: #E11D48; -fx-font-weight: 800;");
                } else {
                    setStyle("-fx-text-fill: #059669; -fx-font-weight: 800;");
                }
            }
        });

        reorderCol.setCellValueFactory(new PropertyValueFactory<>("reorderLevel"));
        reorderCol.setCellFactory(column -> new TableCell<Item, Integer>() {
            @Override
            protected void updateItem(Integer item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item.toString());
                    applyReorderCellStyle();
                }
            }

            @Override
            public void updateSelected(boolean selected) {
                super.updateSelected(selected);
                if (!isEmpty()) {
                    applyReorderCellStyle();
                }
            }

            private void applyReorderCellStyle() {
                setAlignment(Pos.CENTER);
                if (getTableRow() != null && getTableRow().isSelected()) {
                    setStyle("-fx-text-fill: white; -fx-font-weight: 600;");
                } else {
                    setStyle("-fx-text-fill: #64748b; -fx-font-weight: 600;");
                }
            }
        });
        stockCol.setStyle("-fx-alignment: CENTER;");


        // Double-click to edit item
        itemTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && itemTable.getSelectionModel().getSelectedItem() != null) {
                editItem(itemTable.getSelectionModel().getSelectedItem());
            }
        });

        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button editBtn = new Button("✎");
            private final Button printBtn = new Button("🏷");
            private final Button deleteBtn = new Button("✖");
            private final HBox box = new HBox(4, editBtn, printBtn, deleteBtn);
            {
                box.setAlignment(Pos.CENTER);

                editBtn.setTextOverrun(OverrunStyle.CLIP);
                editBtn.setMinWidth(30);
                editBtn.setPrefWidth(32);
                editBtn.setMaxWidth(34);
                editBtn.setMinHeight(26);
                editBtn.setPrefHeight(26);
                editBtn.setStyle("-fx-background-color: #2563eb; -fx-text-fill: white; -fx-padding: 2 4; -fx-font-size: 13px; -fx-font-weight: bold; -fx-background-radius: 6; -fx-cursor: hand;");
                editBtn.setTooltip(new Tooltip("Edit Product"));
                editBtn.setOnAction(event -> {
                    Item item = (Item) getTableRow().getItem();
                    if (item != null) editItem(item);
                });

                printBtn.setTextOverrun(OverrunStyle.CLIP);
                printBtn.setMinWidth(30);
                printBtn.setPrefWidth(32);
                printBtn.setMaxWidth(34);
                printBtn.setMinHeight(26);
                printBtn.setPrefHeight(26);
                printBtn.setStyle("-fx-background-color: #0284c7; -fx-text-fill: white; -fx-padding: 2 4; -fx-font-size: 13px; -fx-font-weight: bold; -fx-background-radius: 6; -fx-cursor: hand;");
                printBtn.setTooltip(new Tooltip("Print Barcode Labels"));
                printBtn.setOnAction(event -> {
                    Item item = (Item) getTableRow().getItem();
                    if (item != null) openBarcodePrintDialog(item);
                });

                deleteBtn.setTextOverrun(OverrunStyle.CLIP);
                deleteBtn.setMinWidth(30);
                deleteBtn.setPrefWidth(32);
                deleteBtn.setMaxWidth(34);
                deleteBtn.setMinHeight(26);
                deleteBtn.setPrefHeight(26);
                deleteBtn.setStyle("-fx-background-color: #dc2626; -fx-text-fill: white; -fx-padding: 2 4; -fx-font-size: 13px; -fx-font-weight: bold; -fx-background-radius: 6; -fx-cursor: hand;");
                deleteBtn.setTooltip(new Tooltip("Delete Product"));
                deleteBtn.setOnAction(event -> {
                    Item item = (Item) getTableRow().getItem();
                    if (item != null) deleteItem(item);
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                } else {
                    setGraphic(box);
                }
            }
        });

    }

    private void applyFilters() {
        if (suppressFilterListeners) {
            return;
        }
        currentPage = 0;
        loadItemsAsync(0);
    }

    private void loadItemsAsync(int pageOffset) {
        long requestVersion = loadRequestVersion.incrementAndGet();
        loadingIndicator.setVisible(true);
        itemTable.setOpacity(0.5);
        itemTable.setPlaceholder(new Label("Loading inventory..."));

        final String searchText = getSearchText();
        final String category = getSelectedCategory();
        final String status = getSelectedStatus();
        currentPage = pageOffset;

        // Single task fetches items + count together to halve the number of DB round-trips per search
        javafx.concurrent.Task<ItemDAO.InventoryPage> pageTask = new javafx.concurrent.Task<>() {
            @Override
            protected ItemDAO.InventoryPage call() {
                ItemDAO.InventoryPage page = itemDAO.getInventoryPage(searchText, category, status,
                        pageOffset * ITEMS_PER_PAGE, ITEMS_PER_PAGE);
                if (!FeatureFlags.isPharmacy() && page.items() != null && !page.items().isEmpty()) {
                    List<Integer> ids = page.items().stream().map(Item::getId).toList();
                    java.util.Map<Integer, com.saitech.pos.dao.ItemVariantDAO.VariantOverview> overviewMap =
                            itemVariantDAO.getVariantOverviewMap(ids);
                    for (Item it : page.items()) {
                        com.saitech.pos.dao.ItemVariantDAO.VariantOverview ov = overviewMap.get(it.getId());
                        if (ov != null) {
                            it.setVariantSummary(ov.summary());
                            it.setMrpRangeDisplay(formatPriceOrRange(it.getMrp(), ov.minMrp(), ov.maxMrp()));
                            BigDecimal baseSale = (it.getSellingRate() != null && it.getSellingRate().compareTo(BigDecimal.ZERO) > 0)
                                    ? it.getSellingRate() : it.getMrp();
                            it.setSalePriceRangeDisplay(formatPriceOrRange(baseSale, ov.minSalePrice(), ov.maxSalePrice()));
                        }
                    }
                }
                return page;
            }
        };

        pageTask.setOnSucceeded(e -> {
            if (requestVersion != loadRequestVersion.get()) return;
            ItemDAO.InventoryPage page = pageTask.getValue();
            itemList.setAll(page.items());
            totalItems = page.totalCount();
            itemTable.setItems(itemList);
            if (itemList.isEmpty()) {
                itemTable.setPlaceholder(new Label("No inventory items match the selected filters."));
            }
            loadingIndicator.setVisible(false);
            itemTable.setOpacity(1.0);
            updatePaginationUI();
        });

        pageTask.setOnFailed(e -> {
            if (requestVersion != loadRequestVersion.get()) return;
            logger.error("Failed to load inventory page", pageTask.getException());
            loadingIndicator.setVisible(false);
            itemTable.setOpacity(1.0);
            showError("Load Error", "Failed to retrieve inventory items.");
        });

        AppExecutor.runTask(pageTask);
    }

    static String formatPriceOrRange(BigDecimal fallbackPrice, BigDecimal min, BigDecimal max) {
        if (min != null && max != null && min.compareTo(BigDecimal.ZERO) > 0) {
            if (min.compareTo(max) == 0) {
                return String.format("%,.2f", min);
            }
            return String.format("%,.2f - %,.2f", min, max);
        }
        return (fallbackPrice != null && fallbackPrice.compareTo(BigDecimal.ZERO) > 0)
                ? String.format("%,.2f", fallbackPrice) : "";
    }

    private void updatePaginationLoadingUI(int visibleItemCount) {
        int start = visibleItemCount == 0 ? 0 : currentPage * ITEMS_PER_PAGE + 1;
        int end = currentPage * ITEMS_PER_PAGE + visibleItemCount;
        if (visibleItemCount == 0) {
            paginationLabel.setText("Showing 0-0 items");
        } else {
            paginationLabel.setText(String.format("Showing %d-%d items...", start, end));
        }
        prevPageBtn.setDisable(currentPage == 0);
        nextPageBtn.setDisable(true);
    }

    private void updatePaginationUI() {
        int start = currentPage * ITEMS_PER_PAGE + 1;
        int end = Math.min((currentPage + 1) * ITEMS_PER_PAGE, totalItems);
        if (totalItems == 0) {
            paginationLabel.setText("Showing 0-0 of 0 items");
        } else {
            paginationLabel.setText(String.format("Showing %d-%d of %d items", start, end, totalItems));
        }
        
        prevPageBtn.setDisable(currentPage == 0);
        nextPageBtn.setDisable(end >= totalItems);
    }

    @FXML
    private void handlePreviousPage() {
        if (currentPage > 0) {
            currentPage--;
            loadItemsAsync(currentPage);
        }
    }

    @FXML
    private void handleNextPage() {
        if ((currentPage + 1) * ITEMS_PER_PAGE < totalItems) {
            currentPage++;
            loadItemsAsync(currentPage);
        }
    }

    @FXML
    private void addNewItem() {
        showItemForm(null);
    }

    private void editItem(Item item) {
        showItemForm(item);
    }

    private void showItemForm(Item item) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/item_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            boolean isPharmacy = FeatureFlags.isPharmacy();
            dialogStage.setTitle(item == null ? (isPharmacy ? "Add New Medicine" : "Add New Item") : (isPharmacy ? "Edit Medicine Details" : "Edit Item Details"));
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            UiUtil.configureResponsiveModal(dialogStage, itemTable.getScene().getWindow(), 880, 660);

            ItemFormController controller = loader.getController();
            controller.setItem(item);

            dialogStage.showAndWait();

            if (controller.isSaveClicked()) {
                refreshList();
            }
        } catch (java.io.IOException e) {
            logger.error("Error opening item form: {}", (item != null ? item.getName() : "New"), e);
            showError("System Error", "Could not open item registration form.");
        }
    }

    private void deleteItem(Item item) {
        if (item == null) {
            return;
        }
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setHeaderText("Confirm Deactivation");
        String itemTerm = FeatureFlags.isPharmacy() ? "medicine" : "item";
        alert.setContentText("Are you sure you want to deactivate stock listing for this " + itemTerm + ": " + item.getName() + "?");
        Optional<ButtonType> result = alert.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            loadingIndicator.setVisible(true);
            itemTable.setOpacity(0.5);
            javafx.concurrent.Task<Boolean> deleteTask = new javafx.concurrent.Task<>() {
                @Override
                protected Boolean call() {
                    return itemDAO.deleteItem(item.getId());
                }
            };

            deleteTask.setOnSucceeded(e -> {
                loadingIndicator.setVisible(false);
                itemTable.setOpacity(1.0);
                if (Boolean.TRUE.equals(deleteTask.getValue())) {
                    refreshList();
                } else {
                    showError("Delete Failed", "Could not deactivate the selected item.");
                }
            });

            deleteTask.setOnFailed(e -> {
                loadingIndicator.setVisible(false);
                itemTable.setOpacity(1.0);
                Throwable failure = deleteTask.getException();
                logger.error("Failed to deactivate item {}", item.getId(), failure);
                if (failure instanceof IllegalStateException) {
                    showError("Deactivation Blocked", failure.getMessage());
                } else {
                    showError("Delete Failed", "Could not deactivate the selected item.");
                }
            });

            AppExecutor.runTask(deleteTask);
        }
    }

    @FXML
    private void refreshList() {
        suppressFilterListeners = true;
        try {
            if (searchDebounce != null) {
                searchDebounce.stop();
            }
            searchField.clear();
            categoryCombo.getSelectionModel().selectFirst();
            statusCombo.getSelectionModel().selectFirst();
        } finally {
            suppressFilterListeners = false;
        }
        currentPage = 0;
        loadItemsAsync(0);
    }

    @FXML
    private void exportToCSV() {
        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Export Inventory to CSV");
        fileChooser.setInitialFileName("inventory_export.csv");
        fileChooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        java.io.File file = fileChooser.showSaveDialog(itemTable.getScene().getWindow());

        if (file != null) {
            loadingIndicator.setVisible(true);
            final String searchText = getSearchText();
            final String category = getSelectedCategory();
            final String status = getSelectedStatus();
            javafx.concurrent.Task<Void> exportTask = new javafx.concurrent.Task<>() {
                @Override
                protected Void call() throws Exception {
                    try (java.io.PrintWriter writer = new java.io.PrintWriter(file)) {
                        String nameHeader = FeatureFlags.isPharmacy() ? "Medicine Name" : "Item Name";
                        writer.println("Barcode,HSN," + nameHeader + ",Manufacturer,Generic,MRP,Stock,Min Level,Rx Required");
                        itemDAO.streamInventoryItems(
                                searchText,
                                category,
                                status,
                                item -> {
                                    writer.printf("%s,%s,%s,%s,%s,%.2f,%d,%d,%b%n",
                                        escapeCSV(item.getBarcode()),
                                        escapeCSV(item.getHsnCode()),
                                        escapeCSV(item.getName()),
                                        escapeCSV(item.getManufacturerName()),
                                        escapeCSV(item.getGenericName()),
                                        item.getMrp(),
                                        item.getCurrentStock(),
                                        item.getReorderLevel(),
                                        item.isPrescriptionRequired());
                                }
                        );
                    }
                    return null;
                }
            };

            exportTask.setOnSucceeded(e -> {
                loadingIndicator.setVisible(false);
                showInfo("Export Successful", "The current filtered inventory view has been exported to: " + file.getName());
            });

            exportTask.setOnFailed(e -> {
                loadingIndicator.setVisible(false);
                logger.error("Error exporting inventory to CSV", exportTask.getException());
                showError("Export Failed", "Error writing to file: " + exportTask.getException().getMessage());
            });

            AppExecutor.runTask(exportTask);
        }
    }

    @FXML
    private void importFromCSV() {
        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Select Inventory CSV to Import");
        fileChooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        java.io.File file = fileChooser.showOpenDialog(itemTable.getScene().getWindow());

        if (file != null) {
            loadingIndicator.setVisible(true);
            javafx.concurrent.Task<String> importTask = new javafx.concurrent.Task<>() {
                @Override
                protected String call() throws Exception {
                    int successCount = 0;
                    int errorCount = 0;
                    StringBuilder errors = new StringBuilder();
                    try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(file))) {
                        String headerLine = br.readLine();
                        if (headerLine == null) {
                            throw new IllegalArgumentException("CSV file is empty.");
                        }
                        String[] headerCols = splitCsvLine(headerLine.replace("\uFEFF", ""));
                        boolean hasSaleRateColumn = hasSaleRateColumn(headerCols);
                        int expectedCols = hasSaleRateColumn ? 10 : 9;

                        String line;
                        int rowNumber = 1;
                        while ((line = br.readLine()) != null) {
                            rowNumber++;
                            if (line.trim().isEmpty()) {
                                continue;
                            }
                            try {
                                String[] data = splitCsvLine(line);
                                ParsedCsvRow parsed = parseCsvImportRow(data, hasSaleRateColumn, expectedCols);

                                Item item = itemDAO.findByBarcode(parsed.barcode());
                                if (item == null) {
                                    item = new Item();
                                    item.setBarcode(parsed.barcode());
                                    item.setCurrentStock(0);
                                    item.setPurchaseRate(BigDecimal.ZERO);
                                    item.setActive(true);
                                }

                                item.setHsnCode(parsed.hsn());
                                item.setName(parsed.name());
                                item.setMrp(parsed.mrp());
                                if (parsed.sellingRate() != null) {
                                    item.setSellingRate(parsed.sellingRate());
                                } else if (item.getSellingRate() == null
                                        || item.getSellingRate().compareTo(BigDecimal.ZERO) <= 0
                                        || item.getSellingRate().compareTo(parsed.mrp()) > 0) {
                                    item.setSellingRate(parsed.mrp());
                                }
                                item.setReorderLevel(parsed.reorderLevel());
                                item.setPrescriptionRequired(parsed.prescriptionRequired());

                                if (itemDAO.saveItem(item)) {
                                    successCount++;
                                } else {
                                    throw new IllegalStateException("Item record could not be saved.");
                                }
                            } catch (Exception rowError) {
                                errorCount++;
                                errors.append("Row ").append(rowNumber).append(": ")
                                        .append(rowError.getMessage()).append('\n');
                            }
                        }
                    }
                    String result = "Item master import completed.\nSuccessful: " + successCount +
                            "\nFailed: " + errorCount +
                            "\n\nStock quantities were not imported from CSV. Use Procurement for vendor inward and Opening Stock / Import for initial/manual inward updates.";
                    if (errorCount > 0) {
                        result += "\n\nErrors:\n" +
                                (errors.length() > 800 ? errors.substring(0, 800) + "..." : errors.toString());
                    }
                    return result;
                }
            };

            importTask.setOnSucceeded(e -> {
                loadingIndicator.setVisible(false);
                showInfo("Import Complete", importTask.getValue());
                refreshList();
            });

            importTask.setOnFailed(e -> {
                loadingIndicator.setVisible(false);
                logger.error("Error importing inventory from CSV", importTask.getException());
                showError("Import Failed", "Error processing CSV: " + importTask.getException().getMessage());
            });

            AppExecutor.runTask(importTask);
        }
    }

    @FXML
    private void syncMedicineMaster() {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Medicine Catalog Sync");
        confirm.setHeaderText("Sync with Remote Medicine Database?");
        confirm.setContentText(FeatureFlags.getBrandName() + " will download and import the latest medicine master data (rare and common) from the cloud. This may take a minute depending on your internet speed.");
        
        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            loadingIndicator.setVisible(true);
            itemTable.setOpacity(0.5);

            javafx.concurrent.Task<Void> syncTask = new javafx.concurrent.Task<>() {
                @Override
                protected Void call() throws Exception {
                    DatabaseInitializer.checkForMedicineUpdates(true);
                    return null;
                }
            };

            syncTask.setOnSucceeded(e -> {
                loadingIndicator.setVisible(false);
                itemTable.setOpacity(1.0);
                // Invalidate category cache so alias categories (ALLOPATHY etc.)
                // are purged and canonical ones show immediately in Add Item form.
                categoryDAO.invalidateCategoryCache();
                showInfo("Sync Complete", "Medicine catalog has been successfully updated with the latest cloud data.");
                refreshList();
            });

            syncTask.setOnFailed(e -> {
                loadingIndicator.setVisible(false);
                itemTable.setOpacity(1.0);
                logger.error("Medicine sync failed", syncTask.getException());
                showError("Sync Failed", "Could not synchronize medicine catalog: " + syncTask.getException().getMessage());
            });

            AppExecutor.runTask(syncTask);
        }
    }

    private String escapeCSV(String value) {
        if (value == null)
            return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    static String cleanCSV(String value) {
        if (value == null)
            return "";
        return value.replace("\uFEFF", "").trim().replaceAll("^\"|\"$", "").replace("\"\"", "\"");
    }

    static String[] splitCsvLine(String line) {
        return line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)", -1);
    }

    static boolean hasSaleRateColumn(String[] headerCols) {
        if (headerCols == null || headerCols.length < 10) {
            return false;
        }
        String col6 = cleanCSV(headerCols[6]).toLowerCase();
        return col6.contains("sale") || col6.contains("rate") || col6.contains("selling");
    }

    record ParsedCsvRow(String barcode, String hsn, String name, BigDecimal mrp,
                        BigDecimal sellingRate, int reorderLevel, boolean prescriptionRequired) {}

    static ParsedCsvRow parseCsvImportRow(String[] data, boolean hasSaleRateColumn, int expectedCols) {
        if (data == null || data.length < expectedCols) {
            throw new IllegalArgumentException("Expected " + expectedCols + " columns.");
        }

        String barcode = cleanCSV(data[0]);
        String hsn = cleanCSV(data[1]);
        String name = cleanCSV(data[2]).toUpperCase();
        BigDecimal mrp = parseRequiredPositiveAmount(cleanCSV(data[5]), "MRP");

        BigDecimal sellingRate = null;
        int reorderLevel;
        boolean prescriptionRequired;

        if (hasSaleRateColumn) {
            sellingRate = parseRequiredPositiveAmount(cleanCSV(data[6]), "Sale Rate");
            reorderLevel = parseNonNegativeInteger(cleanCSV(data[8]), "Min Level");
            prescriptionRequired = Boolean.parseBoolean(cleanCSV(data[9]));
        } else {
            reorderLevel = parseNonNegativeInteger(cleanCSV(data[7]), "Min Level");
            prescriptionRequired = Boolean.parseBoolean(cleanCSV(data[8]));
        }

        if (barcode.isBlank()) {
            throw new IllegalArgumentException("Barcode is required.");
        }
        if (name.isBlank()) {
            String itemTerm = FeatureFlags.isPharmacy() ? "Medicine" : "Item";
            throw new IllegalArgumentException(itemTerm + " Name is required.");
        }
        if (sellingRate != null && sellingRate.compareTo(mrp) > 0) {
            throw new IllegalArgumentException("Sale Rate cannot exceed MRP.");
        }

        return new ParsedCsvRow(barcode, hsn, name, mrp, sellingRate, reorderLevel, prescriptionRequired);
    }

    static BigDecimal parseRequiredPositiveAmount(String text, String fieldName) {
        try {
            BigDecimal value = new BigDecimal(text.trim());
            if (value.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException(fieldName + " must be greater than zero.");
            }
            return value;
        } catch (Exception e) {
            throw new IllegalArgumentException(fieldName + " must be a valid number.");
        }
    }

    static int parseNonNegativeInteger(String text, String fieldName) {
        try {
            int value = Integer.parseInt(text.trim());
            if (value < 0) {
                throw new IllegalArgumentException(fieldName + " cannot be negative.");
            }
            return value;
        } catch (Exception e) {
            throw new IllegalArgumentException(fieldName + " must be a valid whole number.");
        }
    }

    private String getSearchText() {
        return searchField != null && searchField.getText() != null ? searchField.getText().trim() : "";
    }

    private String getSelectedCategory() {
        return categoryCombo != null ? categoryCombo.getValue() : null;
    }

    private String getSelectedStatus() {
        return statusCombo != null ? statusCombo.getValue() : null;
    }

    private void showInfo(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }

    private void showError(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }

    // ========== SETUP HANDLERS ==========

    @FXML
    private void handleTaxSetup() {
        showMasterSetup("Tax",
                () -> taxDAO.getAll(),
                (query) -> taxDAO.search(query),
                (tax) -> taxDAO.save(tax),
                (id) -> taxDAO.delete(id),
                "/fxml/tax_form.fxml",
                TaxFormController.class);
    }


    @FXML
    private void handleBrandSetup() {
        showMasterSetup("Brand",
                () -> brandDAO.getAll(),
                (query) -> brandDAO.search(query),
                (brand) -> brandDAO.save((Brand) brand),
                (id) -> brandDAO.delete(id),
                "/fxml/brand_form.fxml",
                BrandFormController.class);
    }

    @FXML
    private void handleUnitSetup() {
        showMasterSetup("Unit",
                () -> unitDAO.getAll(),
                (query) -> unitDAO.search(query),
                (unit) -> unitDAO.save((Unit) unit),
                (id) -> unitDAO.delete(id),
                "/fxml/unit_form.fxml",
                UnitFormController.class);
    }

    @FXML
    private void handleCategorySetup() {
        showMasterSetup("Category",
                () -> categoryDAO.getParentCategories(),
                (query) -> categoryDAO.searchParentCategories(query),
                (category) -> categoryDAO.save((Category) category),
                (id) -> categoryDAO.delete(id),
                "/fxml/category_form.fxml",
                CategoryFormController.class);
    }

    @FXML
    private void handleSubCategorySetup() {
        showMasterSetup("Sub Category",
                () -> categoryDAO.getSubCategories(),
                (query) -> categoryDAO.searchSubCategories(query),
                (category) -> categoryDAO.save((Category) category),
                (id) -> categoryDAO.delete(id),
                "/fxml/subcategory_form.fxml",
                CategoryFormController.class);
    }

    @FXML
    private void handleManufacturerSetup() {
        showMasterSetup("Manufacturer",
                () -> manufacturerDAO.getAll(),
                (query) -> manufacturerDAO.search(query),
                (mfr) -> manufacturerDAO.save((Manufacturer) mfr),
                (id) -> manufacturerDAO.delete(id),
                "/fxml/manufacturer_form.fxml",
                ManufacturerFormController.class);
    }

    @FXML
    private void handleDoctorSetup() {
        showMasterSetup("Doctor",
                () -> doctorDAO.getAll(),
                (query) -> doctorDAO.search(query),
                (doctor) -> doctorDAO.save((Doctor) doctor),
                (id) -> doctorDAO.delete(id),
                "/fxml/doctor_form.fxml",
                DoctorFormController.class);
    }

    @FXML
    private void handleRackSetup() {
        showMasterSetup("Rack",
                () -> rackDAO.getAll(),
                (query) -> rackDAO.search(query),
                (rack) -> rackDAO.save((Rack) rack),
                (id) -> rackDAO.delete(id),
                "/fxml/rack_form.fxml",
                RackFormController.class);
    }

    @FXML
    private void handleGroupSetup() {
        showMasterSetup("Item Group",
                () -> groupDAO.getAll(),
                (query) -> groupDAO.search(query),
                (group) -> groupDAO.save((ItemGroup) group),
                (id) -> groupDAO.delete(id),
                "/fxml/group_form.fxml",
                GroupFormController.class);
    }

    @FXML
    private void handleScheduleSetup() {
        showMasterSetup("Schedule",
                () -> scheduleDAO.getAll(),
                (query) -> scheduleDAO.search(query),
                (schedule) -> scheduleDAO.save((Schedule) schedule),
                (id) -> scheduleDAO.delete(id),
                "/fxml/schedule_form.fxml",
                ScheduleFormController.class);
    }

    @FXML
    private void handleItemSetup() {
        // Item setup is complex - open item form for bulk entry
        addNewItem();
    }

    @FXML
    private void handleContentSetup() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/master_setup.fxml"));
            VBox page = loader.load();
            MasterSetupController<GenericContent> controller = loader.getController();

            controller.setConfig(
                    "Content (Drug Salt)",
                    () -> contentDAO.getAll(),
                    query -> contentDAO.search(query),
                    entity -> contentDAO.save(entity),
                    id -> contentDAO.delete(id),
                    "/fxml/generic_content_form.fxml",
                    GenericContentFormController.class
            );

            Stage stage = new Stage();
            stage.setTitle("Content Master Setup");
            stage.initModality(Modality.WINDOW_MODAL);
            stage.initOwner(inventoryTabPane.getScene().getWindow());
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            stage.setScene(scene);
            stage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Content Setup", e);
        }
    }

    // ========== STOCK HANDLERS ==========

    @FXML
    private void handleStockEntry() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/stock_entry.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Opening Stock / Import");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(inventoryTabPane.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
            refreshList();
        } catch (Exception e) {
            logger.error("Error in inventory operation", e);
            showError("Error", "Could not open Opening Stock / Import: " + e.getMessage());
        }
    }

    @FXML
    private void handleStockAdjustment() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/stock_adjustment.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Stock Adjustment - Physical Count Reconciliation");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(inventoryTabPane.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
            refreshList();
        } catch (Exception e) {
            logger.error("Error in inventory operation", e);
            showError("Error", "Could not open Stock Adjustment: " + e.getMessage());
        }
    }

    @FXML
    private void handleExpiryIssue() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/expiry_issue.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Expiry Issue - Process Expired Stock");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(inventoryTabPane.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
            refreshList();
        } catch (Exception e) {
            logger.error("Error in inventory operation", e);
            showError("Error", "Could not open Expiry Issue: " + e.getMessage());
        }
    }

    @FXML
    private void handleExpiryRegister() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/expiry_register.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Expiry Register - Batch-wise Expiry Report");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(inventoryTabPane.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening expiry register module", e);
            showError("Error", "Could not open Expiry Register: " + e.getMessage());
        }
    }

    // ========== HELPER METHODS ==========

    @FXML
    private void handleShortage() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/shortage.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Shortage Management");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(inventoryTabPane.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
            refreshList();
        } catch (Exception e) {
            logger.error("Error in inventory operation", e);
            showError("Error", "Could not open Shortage Management: " + e.getMessage());
        }
    }

    private <T> void showMasterSetup(String title,
                                     java.util.function.Supplier<List<T>> getAllFunction,
                                     java.util.function.Function<String, List<T>> searchFunction,
                                     java.util.function.Consumer<T> saveFunction,
                                     java.util.function.Consumer<Integer> deleteFunction,
                                     String formFxml,
                                     Class<?> controllerClass) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/master_setup.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle(title + " Master");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(inventoryTabPane.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);

            MasterSetupController<T> controller = loader.getController();
            controller.setConfig(title,
                    getAllFunction,
                    searchFunction,
                    saveFunction,
                    deleteFunction,
                    formFxml,
                    controllerClass);

            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening master setup: {}", title, e);
            showError("Error", "Could not open " + title + " setup: " + e.getMessage());
        }
    }

    private void showExpiryReport(String title, boolean showExpired) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/expiry_report.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle(title);
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(inventoryTabPane.getScene().getWindow());
            Scene scene = new Scene(page);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);

            ExpiryReportController controller = loader.getController();
            controller.setShowExpired(showExpired);

            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening expiry report", e);
            showError("Error", "Could not open expiry report: " + e.getMessage());
        }
    }


    private void openBarcodePrintDialog(Item item) {
        try {
            if (!FeatureFlags.isPharmacy()) {
                List<com.saitech.pos.model.ItemVariant> variants =
                        new com.saitech.pos.dao.ItemVariantDAO().getVariantsByItemId(item.getId());
                if (variants != null && !variants.isEmpty()) {
                    FXMLLoader loader = new FXMLLoader(
                            getClass().getResource("/fxml/bulk_barcode_print_dialog.fxml"));
                    javafx.scene.Parent root = loader.load();

                    Stage dialogStage = new Stage();
                    dialogStage.setTitle("Print Variant Hang-Tags – " + item.getName());
                    dialogStage.initModality(Modality.WINDOW_MODAL);
                    dialogStage.initOwner(inventoryTabPane.getScene().getWindow());
                    dialogStage.setResizable(false);

                    Scene scene = new Scene(root);
                    scene.getStylesheets().add(
                            getClass().getResource("/css/style.css").toExternalForm());
                    dialogStage.setScene(scene);

                    BulkBarcodePrintDialogController controller = loader.getController();
                    controller.setVariants(item, variants);

                    dialogStage.showAndWait();
                    return;
                }
            }

            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/fxml/barcode_print_dialog.fxml"));
            javafx.scene.Parent root = loader.load();

            Stage dialogStage = new Stage();
            dialogStage.setTitle("Print Barcode Labels – " + item.getName());
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(inventoryTabPane.getScene().getWindow());
            dialogStage.setResizable(false);

            Scene scene = new Scene(root);
            scene.getStylesheets().add(
                    getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);

            BarcodePrintDialogController controller = loader.getController();
            controller.setItem(item);

            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Failed to open barcode print dialog for item {}", item.getId(), e);
            showError("Barcode Print Error",
                    "Could not open barcode print dialog: " + e.getMessage());
        }
    }

    @FXML
    private void handleBulkPrintBarcode() {
        List<Item> selectedItems = new ArrayList<>(itemTable.getSelectionModel().getSelectedItems());
        selectedItems.removeIf(java.util.Objects::isNull);

        if (selectedItems.isEmpty()) {
            showInfo("Bulk Barcode Print", "Please select one or more items from the table first.");
            return;
        }

        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/fxml/bulk_barcode_print_dialog.fxml"));
            javafx.scene.Parent root = loader.load();

            Stage dialogStage = new Stage();
            dialogStage.setTitle("Bulk Print Barcode Labels");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(inventoryTabPane.getScene().getWindow());
            dialogStage.setResizable(false);

            Scene scene = new Scene(root);
            scene.getStylesheets().add(
                    getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);

            BulkBarcodePrintDialogController controller = loader.getController();
            controller.setItems(selectedItems);

            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Failed to open bulk barcode print dialog", e);
            showError("Barcode Print Error",
                    "Could not open bulk barcode print dialog: " + e.getMessage());
        }
    }

    // Inner class for progress dialog
    class ProgressDialog extends Dialog<Void> {
        public ProgressDialog() {
            setTitle("Processing...");
            ProgressIndicator progress = new ProgressIndicator();
            getDialogPane().setContent(progress);
            getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        }
    }
}
