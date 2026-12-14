package com.saitech.pos.controller;

import javafx.collections.ObservableList;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.saitech.pos.dao.BrandDAO;
import com.saitech.pos.dao.CategoryDAO;
import com.saitech.pos.dao.ManufacturerDAO;
import com.saitech.pos.dao.ScheduleDAO;
import com.saitech.pos.dao.TaxDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.UnitDAO;
import com.saitech.pos.dao.RackDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.dao.ItemVariantDAO;

import com.saitech.pos.util.MedicineHsnAutoFillUtil;
import com.saitech.pos.util.MedicineAutoFillUtil;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.dao.MedicineMasterDAO;
import com.saitech.pos.model.Brand;
import com.saitech.pos.model.Category;
import com.saitech.pos.model.Manufacturer;
import com.saitech.pos.model.MedicineMaster;
import com.saitech.pos.model.Schedule;
import com.saitech.pos.model.Tax;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.Unit;
import com.saitech.pos.model.Rack;

import com.saitech.pos.dao.HsnMasterDAO;
import com.saitech.pos.dao.HsnMasterDAO.HsnCode;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.util.converter.BigDecimalStringConverter;
import javafx.util.converter.IntegerStringConverter;
import lombok.Getter;
import org.controlsfx.control.textfield.AutoCompletionBinding;
import org.controlsfx.control.textfield.TextFields;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import javafx.scene.control.OverrunStyle;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

public class ItemFormController {
    private static final Logger logger = LoggerFactory.getLogger(ItemFormController.class);
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::execute;

    @FXML
    private Label titleLabel;
    @FXML
    private TextField nameField;
    @FXML
    private TextField hsnCodeField;
    @FXML
    private Label hsnStatusLabel;
    @FXML
    private TextField barcodeField;
    @FXML
    private Button generateBarcodeButton;
    @FXML
    private TextField genericNameField;
    @FXML
    private ComboBox<Category> categoryComboBox;
    @FXML
    private ComboBox<Category> subCategoryComboBox;
    @FXML
    private ComboBox<Unit> unitComboBox;
    @FXML
    private TextField manufacturerField;
    @FXML
    private Label manufacturerLabel;
    @FXML
    private TextField brandField;
    @FXML
    private TextField mrpField;
    @FXML
    private TextField purchaseRateField;
    @FXML
    private TextField sellingRateField;
    @FXML
    private TextField reorderLevelField;
    @FXML
    private ComboBox<Tax> taxComboBox;
    @FXML
    private TextField cessPercentField;
    @FXML
    private CheckBox rxRequiredCheckBox;
    @FXML
    private ComboBox<Schedule> scheduleComboBox;
    @FXML
    private TextField ratioField;
    @FXML
    private CheckBox looseSaleCheckBox;
    @FXML
    private TextField netContentField;
    @FXML
    private TextField markupField;
    @FXML
    private ComboBox<Rack> rackComboBox;
    @FXML private TextArea noteField;
    
    // Feature-Aware Containers
    @FXML private VBox genericNameContainer;
    @FXML private VBox retailSpecCard;
    @FXML private VBox regulatoryCard;
    @FXML private VBox scheduleContainer;
    @FXML private VBox ratioContainer;
    @FXML private VBox netContentContainer;
    @FXML private VBox looseSaleContainer;
    @FXML private VBox unitContainer;
    @FXML private VBox markupContainer;

    // Retail Specific Fields
    @FXML private TextField colorField;
    @FXML private TextField sizeField;
    @FXML private TextField styleCodeField;
    @FXML private TextField materialField;
    @FXML private ComboBox<String> genderComboBox;
    @FXML private TextField seasonField;
    @FXML private TextField gsmField;
    @FXML private TextField compositionField;

    // Variant Management
    @FXML private VBox variantSection;
    @FXML private TableView<ItemVariant> variantTable;
    @FXML private TableColumn<ItemVariant, String> variantColorCol;
    @FXML private TableColumn<ItemVariant, String> variantSizeCol;
    @FXML private TableColumn<ItemVariant, String> variantSkuCol;
    @FXML private TableColumn<ItemVariant, BigDecimal> variantMrpCol;
    @FXML private TableColumn<ItemVariant, BigDecimal> variantPriceCol;
    @FXML private TableColumn<ItemVariant, BigDecimal> variantWholesaleCol;
    @FXML private TableColumn<ItemVariant, Integer> variantStockCol;
    @FXML private TableColumn<ItemVariant, Integer> variantReorderCol;
    @FXML private TableColumn<ItemVariant, Void> variantActionCol;
    @FXML private TextField matrixColorsField;
    @FXML private TextField matrixSizesField;

    // Wholesale Pricing
    @FXML private VBox wholesaleRateBox;
    @FXML private TextField wholesaleRateField;
    @FXML private Button importRefBtn;

    private final List<Integer> deletedVariantIds = new java.util.ArrayList<>();
    private final ItemDAO itemDAO = new ItemDAO();
    private final CategoryDAO categoryDAO = new CategoryDAO();
    private final ManufacturerDAO manufacturerDAO = new ManufacturerDAO();
    private final BrandDAO brandDAO = new BrandDAO();
    private final ScheduleDAO scheduleDAO = new ScheduleDAO();
    private final TaxDAO taxDAO = new TaxDAO();
    private final UnitDAO unitDAO = new UnitDAO();
    private final RackDAO rackDAO = new RackDAO();
    private final MedicineMasterDAO medicineMasterDAO = new MedicineMasterDAO();

    private final ItemVariantDAO variantDAO = new ItemVariantDAO();
    private final ObservableList<ItemVariant> itemVariants = FXCollections.observableArrayList();
    private final HsnMasterDAO hsnMasterDAO = new HsnMasterDAO();

    @Getter
    private Item currentItem;
    private long medicineAutoFillVersion = 0;
    private Integer pendingAutoFillUnitId;
    private String pendingAutoFillUnitCode;
    private String pendingAutoFillScheduleName;
    private BigDecimal pendingAutoFillTaxPercent;
    private boolean pendingAutoFillDefaultCategory = false;
    private String lastAutoSuggestedHsn = "";
    private boolean hsnFieldProgrammaticUpdate = false;
    private final Consumer<com.saitech.pos.event.RemoteBarcodeInputEvent> remoteBarcodeInputListener = this::handleRemoteBarcodeInput;
    private Tax defaultTax = null;   // cached after async combobox load
    @Getter
    private boolean saveClicked = false;

    @FXML
    public void initialize() {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.MASTER_DATA_EDIT)) return;
        setupComboBoxes();
        com.saitech.pos.util.EventBus.subscribe(com.saitech.pos.event.RemoteBarcodeInputEvent.class, remoteBarcodeInputListener);
        com.saitech.pos.service.ScannerManager.getInstance().setItemFormActive(true);
        setupAutocomplete();
        setupInputListeners();
        setupVariantTable();
        if (FeatureFlags.isPharmacy()) {
            updateHsnStatusLabel("Maintain the exact 6/8-digit HSN from the vendor bill or GST search.", false);
        } else if (hsnStatusLabel != null) {
            hsnStatusLabel.setText("");
        }

        if (taxComboBox != null) {
            taxComboBox.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.ENTER && !taxComboBox.isShowing()) {
                    taxComboBox.show();
                    event.consume();
                }
            });
        }
        applyFeatureGuards();
        if (rxRequiredCheckBox != null) {
            rxRequiredCheckBox.setSelected(false);
        }
        if (genderComboBox != null) {
            genderComboBox.setItems(FXCollections.observableArrayList("UNISEX", "MALE", "FEMALE", "KIDS"));
        }
    }

    private void setupVariantTable() {
        variantTable.setItems(itemVariants);
        variantTable.setEditable(true);

        variantColorCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("color"));
        variantSizeCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("size"));
        variantSkuCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("sku"));
        variantMrpCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("mrp"));
        variantPriceCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("sellingRate"));
        variantStockCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("currentStock"));
        variantReorderCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("reorderLevel"));

        // --- String columns ---
        variantColorCol.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        variantColorCol.setOnEditCommit(e -> {
            ItemVariant v = e.getTableView().getItems().get(e.getTablePosition().getRow());
            v.setColor(e.getNewValue());
            variantTable.refresh();
        });

        variantSizeCol.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        variantSizeCol.setOnEditCommit(e -> {
            ItemVariant v = e.getTableView().getItems().get(e.getTablePosition().getRow());
            v.setSize(e.getNewValue());
            variantTable.refresh();
        });

        variantSkuCol.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        variantSkuCol.setOnEditCommit(e -> {
            ItemVariant v = e.getTableView().getItems().get(e.getTablePosition().getRow());
            v.setSku(e.getNewValue());
            variantTable.refresh();
        });

        // --- BigDecimal columns (MRP, Sale Price) ---
        variantMrpCol.setCellFactory(
            javafx.scene.control.cell.TextFieldTableCell.forTableColumn(com.saitech.pos.util.UiUtil.twoDecimalStringConverter()));
        variantMrpCol.setOnEditCommit(e -> {
            if (e.getNewValue() != null) {
                ItemVariant v = e.getTableView().getItems().get(e.getTablePosition().getRow());
                v.setMrp(e.getNewValue());
                variantTable.refresh();
            }
        });

        variantPriceCol.setCellFactory(
            javafx.scene.control.cell.TextFieldTableCell.forTableColumn(com.saitech.pos.util.UiUtil.twoDecimalStringConverter()));
        variantPriceCol.setOnEditCommit(e -> {
            if (e.getNewValue() != null) {
                ItemVariant v = e.getTableView().getItems().get(e.getTablePosition().getRow());
                v.setSellingRate(e.getNewValue());
                variantTable.refresh();
            }
        });

        if (variantWholesaleCol != null) {
            variantWholesaleCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("wholesaleRate"));
            variantWholesaleCol.setCellFactory(
                javafx.scene.control.cell.TextFieldTableCell.forTableColumn(com.saitech.pos.util.UiUtil.twoDecimalStringConverter()));
            variantWholesaleCol.setOnEditCommit(e -> {
                ItemVariant v = e.getTableView().getItems().get(e.getTablePosition().getRow());
                v.setWholesaleRate(e.getNewValue());
                variantTable.refresh();
            });
        }

        // --- Integer columns (Stock, Reorder) ---
        variantStockCol.setCellFactory(
            javafx.scene.control.cell.TextFieldTableCell.forTableColumn(new IntegerStringConverter()));
        variantStockCol.setOnEditCommit(e -> {
            if (e.getNewValue() != null) {
                ItemVariant v = e.getTableView().getItems().get(e.getTablePosition().getRow());
                v.setCurrentStock(e.getNewValue());
                variantTable.refresh();
            }
        });

        variantReorderCol.setCellFactory(
            javafx.scene.control.cell.TextFieldTableCell.forTableColumn(new IntegerStringConverter()));
        variantReorderCol.setOnEditCommit(e -> {
            if (e.getNewValue() != null) {
                ItemVariant v = e.getTableView().getItems().get(e.getTablePosition().getRow());
                v.setReorderLevel(e.getNewValue());
                variantTable.refresh();
            }
        });

        // --- Action column: Print tag & Delete ---
        variantActionCol.setCellFactory(param -> new TableCell<>() {
            private final Button printTagBtn = new Button("🏷");
            private final Button deleteBtn = new Button("✖");
            private final javafx.scene.layout.HBox box = new javafx.scene.layout.HBox(4, printTagBtn, deleteBtn);
            {
                box.setAlignment(javafx.geometry.Pos.CENTER);
                printTagBtn.setTextOverrun(OverrunStyle.CLIP);
                printTagBtn.setMinWidth(26);
                printTagBtn.setPrefWidth(28);
                printTagBtn.setMinHeight(22);
                printTagBtn.setPrefHeight(22);
                printTagBtn.setStyle("-fx-background-color: #10B981; -fx-text-fill: white; -fx-padding: 2 4; -fx-cursor: hand; -fx-font-size: 11px; -fx-background-radius: 4;");
                printTagBtn.setTooltip(new Tooltip("Print Barcode Tag for this Variant"));
                printTagBtn.setOnAction(event -> {
                    ItemVariant v = getTableView().getItems().get(getIndex());
                    if (v != null) {
                        openSingleVariantBarcodePrint(v);
                    }
                });

                deleteBtn.setTextOverrun(OverrunStyle.CLIP);
                deleteBtn.setMinWidth(26);
                deleteBtn.setPrefWidth(28);
                deleteBtn.setMinHeight(22);
                deleteBtn.setPrefHeight(22);
                deleteBtn.setStyle("-fx-background-color: #EF4444; -fx-text-fill: white; -fx-padding: 2 4; -fx-cursor: hand; -fx-font-size: 11px; -fx-background-radius: 4;");
                deleteBtn.setTooltip(new Tooltip("Delete Variant"));
                deleteBtn.setOnAction(event -> {
                    ItemVariant v = getTableView().getItems().get(getIndex());
                    if (v != null && v.getId() != null && v.getId() > 0 && !deletedVariantIds.contains(v.getId())) {
                        deletedVariantIds.add(v.getId());
                    }
                    itemVariants.remove(v);
                });
            }
            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : box);
            }
        });
    }

    @FXML
    private void handleAddVariant() {
        int defaultReorder = computeDefaultReorderLevel();
        BigDecimal defaultSale = parseBigDecimal(sellingRateField.getText(), BigDecimal.ZERO);
        BigDecimal defaultPurchase = purchaseRateField != null
                ? parseBigDecimal(purchaseRateField.getText(), BigDecimal.ZERO)
                : BigDecimal.ZERO;

        ItemVariant variant = ItemVariant.builder()
                .mrp(parseBigDecimal(mrpField.getText(), BigDecimal.ZERO))
                .sellingRate(defaultSale)
                .purchaseRate(defaultPurchase)
                .currentStock(0)
                .reorderLevel(defaultReorder)
                .active(true)
                .build();
        itemVariants.add(variant);
    }

    @FXML
    private void handleGenerateMatrix() {
        String colorsRaw = matrixColorsField.getText();
        String sizesRaw = matrixSizesField.getText();
        
        if (colorsRaw == null || colorsRaw.trim().isEmpty() || sizesRaw == null || sizesRaw.trim().isEmpty()) {
            showAlert("Input Required", "Please enter both Colors and Sizes separated by commas.");
            return;
        }

        String[] colors = colorsRaw.split(",");
        String[] sizes = sizesRaw.split(",");
        
        BigDecimal defaultMrp = parseBigDecimal(mrpField.getText(), BigDecimal.ZERO);
        BigDecimal defaultPrice = parseBigDecimal(sellingRateField.getText(), BigDecimal.ZERO);
        BigDecimal defaultPurchase = purchaseRateField != null
                ? parseBigDecimal(purchaseRateField.getText(), BigDecimal.ZERO)
                : BigDecimal.ZERO;
        BigDecimal defaultWholesale = wholesaleRateField != null
                ? parseBigDecimal(wholesaleRateField.getText(), null) : null;

        int defaultReorder = computeDefaultReorderLevel();

        for (String c : colors) {
            for (String s : sizes) {
                String color = c.trim();
                String size = s.trim();
                if (color.isEmpty() || size.isEmpty()) continue;
                
                // Avoid duplicates
                boolean exists = itemVariants.stream()
                        .anyMatch(v -> color.equalsIgnoreCase(v.getColor()) && size.equalsIgnoreCase(v.getSize()));
                
                if (!exists) {
                    itemVariants.add(ItemVariant.builder()
                            .color(color)
                            .size(size)
                            .variantName(size + " / " + color)
                            .sku(generateSku(color, size))
                            .mrp(defaultMrp)
                            .sellingRate(defaultPrice)
                            .wholesaleRate(defaultWholesale)
                            .purchaseRate(defaultPurchase)
                            .currentStock(0)
                            .reorderLevel(defaultReorder)
                            .active(true)
                            .build());
                }
            }
        }
    }

    private String generateSku(String color, String size) {
        String base = nameField.getText().replaceAll("[^a-zA-Z0-9]", "").toUpperCase();
        if (base.length() > 5) base = base.substring(0, 5);
        String cleanColor = color.replaceAll("[^a-zA-Z0-9]", "").toUpperCase();
        if (cleanColor.length() > 4) cleanColor = cleanColor.substring(0, 4);
        String cleanSize = size.replaceAll("[^a-zA-Z0-9]", "").toUpperCase();
        if (cleanSize.length() > 4) cleanSize = cleanSize.substring(0, 4);
        return base + "-" + cleanColor + "-" + cleanSize;
    }

    private void applyFeatureGuards() {
        boolean isPharma = FeatureFlags.isPharmacy();
        boolean supportsVariants = Capabilities.supportsVariants();

        if (importRefBtn != null) {
            importRefBtn.setVisible(isPharma);
            importRefBtn.setManaged(isPharma);
        }

        if (manufacturerLabel != null) {
            manufacturerLabel.setText(isPharma ? "Manufacturer *" : "Manufacturer (Optional)");
        }
        if (manufacturerField != null) {
            manufacturerField.setPromptText(isPharma ? "Enter Manufacturer" : "Enter Manufacturer (Optional)");
        }

        // Basic info: generic name is pharma-only
        if (genericNameContainer != null) {
            genericNameContainer.setVisible(isPharma);
            genericNameContainer.setManaged(isPharma);
        }
        // Pharma-only regulatory warning card
        if (regulatoryCard != null) {
            regulatoryCard.setVisible(isPharma);
            regulatoryCard.setManaged(isPharma);
        }
        // Retail-only spec card (Color, Size, Gender, Material)
        if (retailSpecCard != null) {
            retailSpecCard.setVisible(supportsVariants);
            retailSpecCard.setManaged(supportsVariants);
        }
        if (FeatureFlags.isJewellery()) {
            if (styleCodeField != null) styleCodeField.setPromptText("Design Code (e.g. OX-JH-104)");
            if (materialField != null) materialField.setPromptText("Base Metal / Plating (e.g. Brass, Anti-Tarnish PVD)");
            if (seasonField != null) seasonField.setPromptText("Occasion / Collection (e.g. Bridal, Daily Wear)");
        }
        // Retail-only variant/matrix section
        if (variantSection != null) {
            variantSection.setVisible(supportsVariants);
            variantSection.setManaged(supportsVariants);
        }

        // Technical Specifications card — pharma-only sub-fields
        if (scheduleContainer != null) {
            scheduleContainer.setVisible(isPharma);
            scheduleContainer.setManaged(isPharma);
        }
        // Pack Size & Allow Loose Sale:
        // - Pharmacy: used for strips/boxes (e.g. 15 TABS, 100 ML) and loose tablets.
        // - Retail/Wholesale: optional (defaults to 1), used for wholesale boxes/dozens (e.g. 6 PCS, 12 NOS) & loose piece sales.
        if (netContentContainer != null) {
            netContentContainer.setVisible(true);
            netContentContainer.setManaged(true);
        }
        if (netContentField != null && !isPharma) {
            netContentField.setPromptText("e.g. 1 PC, 6 PCS, 12 NOS (Optional)");
        }
        if (looseSaleContainer != null) {
            looseSaleContainer.setVisible(true);
            looseSaleContainer.setManaged(true);
        }
        // Wholesale rate is gated by supportsPartyPricing (enabled for Clothing/Retail, disabled for Pharmacy)
        if (wholesaleRateBox != null) {
            boolean showWholesale = Capabilities.supportsPartyPricing();
            wholesaleRateBox.setVisible(showWholesale);
            wholesaleRateBox.setManaged(showWholesale);
        }
        applyLooseSaleEligibility();

        // Unit — always visible; for retail it becomes a standalone full-width field
        // since Schedule (col 0) is hidden, Unit shifts to the first visible slot.
        // Markup — always visible for all verticals (useful for margin tracking).
        // unitContainer and markupContainer are intentionally NOT hidden so retail
        // users can still specify units (PCS, MTR, PAIR …) and markup %.
        // (No visibility toggle needed — they remain visible for all verticals.)

        if (!isPharma) {
            nameField.setPromptText("Enter item name (e.g. Cotton T-Shirt)");
            if (titleLabel != null && currentItem == null) {
                titleLabel.setText("Add New Retail Item");
            }
            if (hsnCodeField != null) {
                hsnCodeField.setPromptText("Enter HSN Code (Optional)");
                hsnCodeField.setTooltip(new Tooltip("HSN code is optional for retail items. Enter if available on supplier invoice."));
            }
            if (hsnStatusLabel != null && currentItem == null) {
                hsnStatusLabel.setText("");
            }
            // Update unit combobox tooltip for retail context
            if (unitComboBox != null) {
                unitComboBox.setPromptText("Select Unit (PCS, MTR, PAIR…)");
            }
            // Markup tooltip already set in FXML; update label context
            if (markupContainer != null) {
                // Already visible — nothing extra needed
            }
        } else {
            nameField.setPromptText("Enter item name (e.g. DOLO 650)");
            if (hsnCodeField != null) {
                hsnCodeField.setPromptText("Search 4/6/8-digit HSN or description");
                hsnCodeField.setTooltip(new Tooltip("Use the medicine HSN from supplier invoice, pack print, or GST Search HSN."));
            }
        }
    }

    private void autoSyncRateFromMrp(TextField targetField, String oldMrp, String trimmedNewMrp) {
        if (targetField == null) return;
        String current = targetField.getText() != null ? targetField.getText().trim() : "";
        boolean shouldUpdate = false;
        if (current.isEmpty()) {
            shouldUpdate = true;
        } else {
            try {
                BigDecimal curVal = new BigDecimal(current);
                if (curVal.compareTo(BigDecimal.ZERO) == 0) {
                    shouldUpdate = true;
                } else if (oldMrp != null && !oldMrp.trim().isEmpty()) {
                    try {
                        BigDecimal oldMrpNum = new BigDecimal(oldMrp.trim());
                        if (curVal.compareTo(oldMrpNum) == 0) {
                            shouldUpdate = true;
                        }
                    } catch (NumberFormatException ignored) {}
                }
            } catch (NumberFormatException e) {
                shouldUpdate = true;
            }
        }
        if (shouldUpdate) {
            targetField.setText(trimmedNewMrp);
        }
    }

    private void setupInputListeners() {
        // Requirement: MRP should reflect in Sale Price and Wholesale Rate automatically, while remaining editable.
        mrpField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && !newVal.trim().isEmpty()) {
                String trimmedNew = newVal.trim();
                autoSyncRateFromMrp(sellingRateField, oldVal, trimmedNew);
                if (wholesaleRateField != null && wholesaleRateField.isVisible()) {
                    autoSyncRateFromMrp(wholesaleRateField, oldVal, trimmedNew);
                }
            }
        });

        if (sellingRateField != null) {
            sellingRateField.textProperty().addListener((obs, oldVal, newVal) ->
                    autoSelectApparelTaxSlabIfApplicable(newVal));
        }

        if (purchaseRateField != null) {
            purchaseRateField.textProperty().addListener((obs, oldVal, newVal) -> {
                if (newVal != null && !newVal.trim().isEmpty() && markupField != null) {
                    String markupStr = markupField.getText() != null ? markupField.getText().trim() : "";
                    if (!markupStr.isEmpty()) {
                        try {
                            BigDecimal pr = new BigDecimal(newVal.trim());
                            BigDecimal mu = new BigDecimal(markupStr);
                            if (pr.compareTo(BigDecimal.ZERO) > 0 && mu.compareTo(BigDecimal.ZERO) > 0) {
                                BigDecimal calculatedSale = pr.multiply(BigDecimal.ONE.add(mu.divide(new BigDecimal("100"), 4, java.math.RoundingMode.HALF_UP))).setScale(2, java.math.RoundingMode.HALF_UP);
                                sellingRateField.setText(calculatedSale.toPlainString());
                            }
                        } catch (Exception ignored) {}
                    }
                }
            });
        }

        if (hsnCodeField != null) {
            hsnCodeField.setPromptText("Search 4/6/8-digit HSN or description");
            hsnCodeField.setTooltip(new Tooltip("Use the medicine HSN from supplier invoice, pack print, or GST Search HSN."));
            hsnCodeField.textProperty().addListener((obs, oldVal, newVal) -> {
                if (hsnFieldProgrammaticUpdate) {
                    return;
                }
                updateHsnStatusForCurrentContext();
            });
        }

        // NOTE: HSN code is NOW only auto-populated when medicine is SELECTED from dropdown,
        // not while user is typing (for better UX). Listeners removed to prevent mid-typing HSN changes.
        // See setupAutocomplete() where HSN refresh is triggered on setOnAutoCompleted() event.

        // Allow category change to refresh HSN (valid use case since category affects HSN classification in Pharmacy)
        if (categoryComboBox != null) {
            categoryComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
                if (oldVal != newVal && newVal != null && FeatureFlags.isPharmacy()) {
                    // Only refresh if category actually changed to avoid redundant calls
                    refreshAutoSuggestedHsn(true);
                }
            });
        }

        // Link Reorder Level (min) to Pack Size (netContent) automatically, but only for solid units.
        // For liquid/weight units (ML, SYR, GM, etc.) the min stays at 1.
        if (netContentField != null && reorderLevelField != null) {
            netContentField.textProperty().addListener((obs, oldVal, newVal) -> {
                if (newVal != null) {
                    applySmartReorderDefault(oldVal != null ? oldVal.trim() : "");
                }
            });
        }

        // When the unit is changed, re-evaluate what the default reorder level should be.
        if (unitComboBox != null && reorderLevelField != null) {
            unitComboBox.valueProperty().addListener((obs, oldUnit, newUnit) -> {
                if (newUnit != null) {
                    applySmartReorderDefault(null);
                }
                applyLooseSaleEligibility();
            });
        }

        if (netContentField != null) {
            netContentField.textProperty().addListener((obs, oldVal, newVal) -> applyLooseSaleEligibility());
        }

        // Auto-toggle Rx Required when drug schedule is manually changed.
        // For new items, keep unchecked by default per user requirement.
        if (scheduleComboBox != null && rxRequiredCheckBox != null) {
            scheduleComboBox.valueProperty().addListener((obs, oldSch, newSch) -> {
                if (newSch != null) {
                    String schName = newSch.getName().toUpperCase(java.util.Locale.ENGLISH).trim();
                    // Only auto-enable for explicit Schedule X (narcotics); Schedule H/H1 stays unchecked by default
                    if (schName.equals("X") || schName.contains("SCHEDULE X")) {
                        rxRequiredCheckBox.setSelected(true);
                    }
                }
            });
        }
    }

    /**
     * Auto-sets the reorder level field based on the selected unit type and the Pack Size text
     * (netContent). Net Content is the single source of truth for pack count.
     * - Solid units (TAB, CAP, PILL, etc.): min = count parsed from netContent (e.g. "15 TABS" → 15)
     * - Liquid/weight units (ML, SYR, GM, L, etc.): min = 1
     *
     * Only updates the field if it is currently empty, "1", or equal to the previously
     * auto-derived value (i.e., not a deliberate user override).
     *
     * @param prevNetContent the previous netContent value to detect non-user-override states
     */
    private void applySmartReorderDefault(String prevNetContent) {
        if (reorderLevelField == null) return;
        String currentReorder = reorderLevelField.getText();
        int prevCount = prevNetContent != null ? parseCountFromNetContent(prevNetContent) : -1;
        String nc = (netContentField != null) ? netContentField.getText() : null;
        int currentPackCount = parseCountFromNetContent(nc);
        boolean isDefault = currentReorder == null
                || currentReorder.trim().isEmpty()
                || "1".equals(currentReorder.trim())
                || (prevCount > 0 && currentReorder.trim().equals(String.valueOf(prevCount)))
                // Older liquid items could have inherited the numeric volume
                // (e.g. 15 from "15 ML") as their minimum. Normalize that
                // stale auto-derived value back to whole-pack quantity 1.
                || (!isSolidUnit(unitCodeForCurrentSelection(), nc)
                        && currentReorder.trim().equals(String.valueOf(currentPackCount)));
        if (!isDefault) return; // user has manually set a value — don't override it

        if (isSolidUnit(unitCodeForCurrentSelection(), nc)) {
            // Solid dosage form → min = count from Pack Size text
            int count = parseCountFromNetContent(nc);
            reorderLevelField.setText(String.valueOf(count));
        } else {
            // Liquid/weight/unknown unit → min = 1 pack
            reorderLevelField.setText("1");
        }
    }

    /**
     * Parses the numeric pack count from a free-text Pack Size string.
     * Examples:
     *   "15 TABS"   → 15
     *   "1x10 CAP"  → 10 (takes the second number in NxM patterns)
     *   "10*10"     → 10 (second factor)
     *   "100 ML"    → 100 (caller guards with isSolidUnit before using this)
     *   null / ""   → 1
     */
    private int parseCountFromNetContent(String netContent) {
        if (netContent == null || netContent.isBlank()) return 1;
        String upper = netContent.toUpperCase(java.util.Locale.ENGLISH).trim();
        // NxM or N*M pattern — take the second (inner) number, e.g. "1x15" → 15, "10*10" → 10
        java.util.regex.Matcher m1 =
                java.util.regex.Pattern.compile("\\d+\\s*[xX*]\\s*(\\d+)").matcher(upper);
        if (m1.find()) {
            try { return Integer.parseInt(m1.group(1)); } catch (NumberFormatException ignored) {}
        }
        // Number immediately before a unit keyword, e.g. "15 TABS", "10CAPS"
        java.util.regex.Matcher m2 =
                java.util.regex.Pattern.compile("(\\d+)\\s*(?:TAB|CAP|PC|PILL|PCS|NOS|STRIP|SUPP|SACHET)").matcher(upper);
        if (m2.find()) {
            try { return Integer.parseInt(m2.group(1)); } catch (NumberFormatException ignored) {}
        }
        // First standalone number (e.g. "15", "100 ML" → 100)
        java.util.regex.Matcher m3 =
                java.util.regex.Pattern.compile("(\\d+)").matcher(upper);
        if (m3.find()) {
            try { return Integer.parseInt(m3.group(1)); } catch (NumberFormatException ignored) {}
        }
        return 1;
    }

    /**
     * Returns true if the unit code represents a solid dosage form
     * (tablets, capsules, pills, suppositories, etc.) for which the
     * min reorder should default to the pack size.
     */
    private boolean isSolidUnit(String unitCode) {
        if (unitCode == null || unitCode.isBlank()) return false;
        String uc = unitCode.toUpperCase(java.util.Locale.ENGLISH).trim();
        return uc.equals("TAB") || uc.equals("TABLET") || uc.equals("TABS")
                || uc.equals("CAP") || uc.equals("CAPSULE") || uc.equals("CAPS")
                || uc.equals("PILL") || uc.equals("PILLS")
                || uc.equals("SUPP") || uc.equals("SACHET")
                || uc.equals("NOS") || uc.equals("PCS") || uc.equals("STRIP");
    }

    private boolean isSolidUnit(String unitCode, String netContent) {
        if (unitCode != null && !unitCode.isBlank()) {
            return isSolidUnit(unitCode);
        }
        return Item.isLooseSaleEligible(unitCode, netContent);
    }

    private String unitCodeForCurrentSelection() {
        Unit selectedUnit = unitComboBox != null ? unitComboBox.getValue() : null;
        return selectedUnit != null ? selectedUnit.getUnitCode()
                : (currentItem != null ? currentItem.getUnitCode() : null);
    }

    private void applyLooseSaleEligibility() {
        if (looseSaleCheckBox == null) return;
        Unit selectedUnit = unitComboBox != null ? unitComboBox.getValue() : null;
        String unitCode = selectedUnit != null ? selectedUnit.getUnitCode()
                : (currentItem != null ? currentItem.getUnitCode() : null);
        String netContent = netContentField != null ? netContentField.getText()
                : (currentItem != null ? currentItem.getNetContent() : null);
        boolean eligible = Item.isLooseSaleEligible(unitCode, netContent);
        looseSaleCheckBox.setDisable(!eligible);
        if (!eligible) {
            looseSaleCheckBox.setSelected(false);
            looseSaleCheckBox.setTooltip(new Tooltip(
                    "Loose sale is only available for discrete solid pieces such as tablets or capsules."));
        } else {
            if (!FeatureFlags.isPharmacy() && com.saitech.pos.util.PharmacyQuantityUtil.isDecimalUom(unitCode)) {
                looseSaleCheckBox.setSelected(true);
            }
            looseSaleCheckBox.setTooltip(new Tooltip(
                    "Allow selling individual units / fractional weights or lengths in addition to complete packs."));
        }
    }

    /**
     * Returns the appropriate default reorder level (min qty) for a new variant
     * or matrix entry based on the currently selected unit type:
     * - Solid units (TAB, CAP, PILL…): defaults to pack size (ratio).
     * - Liquid/weight units (ML, SYR, GM…): defaults to 1.
     */
    private int computeDefaultReorderLevel() {
        Unit selectedUnit = (unitComboBox != null) ? unitComboBox.getValue() : null;
        String unitCode = selectedUnit != null ? selectedUnit.getUnitCode() : null;
        String netContent = (netContentField != null) ? netContentField.getText() : null;
        if (isSolidUnit(unitCode, netContent)) {
            return parseCountFromNetContent(netContent);
        }
        return 1;
    }

    private void setupAutocomplete() {
        if (!FeatureFlags.isPharmacy()) {
            return;
        }

        // Converter to make generic fields display well in suggestion menus but 
        // return correct string when selected
        StringConverter<MedicineMaster> nameConverter = new StringConverter<>() {
            @Override
            public String toString(MedicineMaster mm) {
                return mm == null ? "" : mm.getBrandName();
            }

            @Override
            public MedicineMaster fromString(String string) {
                return null;
            }
        };

        StringConverter<MedicineMaster> genericConverter = new StringConverter<MedicineMaster>() {
            @Override
            public String toString(MedicineMaster mm) {
                if (mm == null) return "";
                return (mm.getGenericName() != null ? mm.getGenericName() : "") + 
                       (mm.getBrandName() != null ? " (" + mm.getBrandName() + ")" : "");
            }
            @Override
            public MedicineMaster fromString(String string) { return null; }
        };

        // Bind autocomplete to nameField (Brand Name)
        var nameBinding = TextFields.bindAutoCompletion(nameField, (AutoCompletionBinding.ISuggestionRequest param) -> {
            if (param.getUserText().length() < 2) return List.<MedicineMaster>of();
            return medicineMasterDAO.search(param.getUserText());
        }, nameConverter);
        nameBinding.setMinWidth(500);
        nameBinding.setOnAutoCompleted(event -> {
            MedicineMaster selected = event.getCompletion();
            resetPharmaDetails();
            populateFromMaster(selected);
            if (selected != null) {
                genericNameField.setText(selected.getGenericName());
            }
            // HSN code auto-population triggered only when medicine is SELECTED from dropdown
            refreshAutoSuggestedHsn(true);
        });

        // Bind autocomplete to genericNameField for lookup of vast data
        var binding = TextFields.bindAutoCompletion(genericNameField, (AutoCompletionBinding.ISuggestionRequest param) -> {
            if (param.getUserText().length() < 2) return List.<MedicineMaster>of();
            return medicineMasterDAO.search(param.getUserText());
        }, genericConverter);
        binding.setMinWidth(650); // Ensure long salt names are visible

        // When a medicine is selected from the vast data master
        binding.setOnAutoCompleted(event -> {
            MedicineMaster selected = event.getCompletion();
            resetPharmaDetails();
            populateFromMaster(selected);
            if (selected != null) {
                nameField.setText(selected.getBrandName());
            }
            // HSN code auto-population triggered only when medicine is SELECTED from dropdown
            refreshAutoSuggestedHsn(true);
        });

        // 🟢 Performance Optimization: Use autocomplete instead of pre-loading 250k brands
        TextFields.bindAutoCompletion(brandField, (AutoCompletionBinding.ISuggestionRequest param) -> {
            if (param.getUserText().length() < 2) return List.<Brand>of();
            return brandDAO.search(param.getUserText());
        }, new StringConverter<Brand>() {
            @Override public String toString(Brand b) { return b == null ? "" : b.getName(); }
            @Override public Brand fromString(String s) { return null; }
        });

        TextFields.bindAutoCompletion(manufacturerField, (AutoCompletionBinding.ISuggestionRequest param) -> {
            if (param.getUserText().length() < 2) return List.<Manufacturer>of();
            return manufacturerDAO.search(param.getUserText());
        }, new StringConverter<Manufacturer>() {
            @Override public String toString(Manufacturer m) { return m == null ? "" : m.getName(); }
            @Override public Manufacturer fromString(String s) { return null; }
        });

        // Bind autocomplete to hsnCodeField for lookup of global HSN data
        var hsnBinding = TextFields.bindAutoCompletion(hsnCodeField, (AutoCompletionBinding.ISuggestionRequest param) -> {
            if (param.getUserText().length() < 2) return List.<HsnCode>of();
            return hsnMasterDAO.search(param.getUserText());
        });
        hsnBinding.setMinWidth(500); // Allow description to be fully visible
        
        // When an HSN is selected, extract just the code
        hsnBinding.setOnAutoCompleted(event -> {
            HsnCode selected = event.getCompletion();
            if (selected != null) {
                hsnCodeField.setText(HsnMasterDAO.normalizeHsnCode(selected.getHsn()));
                updateHsnStatusLabel(buildManualHsnStatusMessage(selected.getHsn()),
                        shouldWarnForManualHsn(selected.getHsn()));
            }
        });
    }

    private void populateFromMaster(MedicineMaster mm) {
        if (mm == null) return;
        long autofillVersion = ++medicineAutoFillVersion;
        
        // Auto-fill fields (overwrites existing values to allow correction of mistakes)
        if (mm.getBrandName() != null && !mm.getBrandName().isEmpty()) {
            nameField.setText(mm.getBrandName());
        }
        if (mm.getGenericName() != null && !mm.getGenericName().isEmpty()) {
            genericNameField.setText(mm.getGenericName());
        } else {
            // Smart Fallback: Infer salt name from Brand if master record is sparse
            String inferredGeneric = MedicineAutoFillUtil.suggestGenericFromBrand(mm.getBrandName());
            if (inferredGeneric != null) {
                genericNameField.setText(inferredGeneric);
            }
        }
        if (mm.getHsnCode() != null && !mm.getHsnCode().isBlank()) {
            String normalizedHsn = HsnMasterDAO.normalizeHsnCode(mm.getHsnCode());
            if (normalizedHsn.length() == 8) {
                setHsnFieldValue(normalizedHsn);
                lastAutoSuggestedHsn = normalizedHsn;
                updateHsnStatusLabel("Reference " + com.saitech.pos.util.FeatureFlags.getItemTerm().toLowerCase() + " carries 8-digit HSN " + normalizedHsn + ". Verify against supplier bill before saving.", false);
            }
        }
        
        // Match or insert category
        if (mm.getCategoryName() != null && !mm.getCategoryName().isEmpty()) {
            boolean found = false;
            for (Category c : categoryComboBox.getItems()) {
                if (c.getName().equalsIgnoreCase(mm.getCategoryName())) {
                    categoryComboBox.getSelectionModel().select(c);
                    found = true;
                    break;
                }
            }
            if (!found) {
                Category c = new Category();
                c.setName(mm.getCategoryName().toUpperCase());
                if (categoryDAO.save(c)) {
                    setupComboBoxes();
                    for (Category cat : categoryComboBox.getItems()) {
                        if (cat.getName().equalsIgnoreCase(c.getName())) {
                            categoryComboBox.getSelectionModel().select(cat);
                            break;
                        }
                    }
                }
            }
        }
        
        // Match or insert drug schedule
        if (mm.getDrugSchedule() != null && !mm.getDrugSchedule().isEmpty()) {
            boolean found = false;
            for (Schedule s : scheduleComboBox.getItems()) {
                if (s.getName().equalsIgnoreCase(mm.getDrugSchedule())) {
                    scheduleComboBox.getSelectionModel().select(s);
                    found = true;
                    break;
                }
            }
            if (!found) {
                Schedule s = new Schedule();
                s.setName(mm.getDrugSchedule().toUpperCase());
                s.setDescription("Auto-imported from Reference");
                if (scheduleDAO.save(s)) {
                    setupComboBoxes();
                    for (Schedule sch : scheduleComboBox.getItems()) {
                        if (sch.getName().equalsIgnoreCase(s.getName())) {
                            scheduleComboBox.getSelectionModel().select(sch);
                            break;
                        }
                    }
                }
            }
            // Keep Rx Required unchecked by default for new medicine unless explicitly Schedule X (narcotics)
            if (mm.getDrugSchedule() != null && (mm.getDrugSchedule().equalsIgnoreCase("X") || mm.getDrugSchedule().toUpperCase().contains("SCHEDULE X"))) {
                rxRequiredCheckBox.setSelected(true);
            } else {
                rxRequiredCheckBox.setSelected(false);
            }
        }
        
        // Match manufacturer
        if (mm.getManufacturerName() != null && !mm.getManufacturerName().isEmpty()) {
            manufacturerField.setText(mm.getManufacturerName().toUpperCase());
        }
        
        // Match brand
        if (mm.getBrandName() != null && !mm.getBrandName().isEmpty()) {
            brandField.setText(mm.getBrandName().toUpperCase());
        }

        // Auto-select the default tax if none is chosen (either from master or the cached default)
        if (taxComboBox.getValue() == null && defaultTax != null) {
            for (Tax t : taxComboBox.getItems()) {
                if (t.getId() == defaultTax.getId()) {
                    taxComboBox.getSelectionModel().select(t);
                    break;
                }
            }
        }

        applyMasterCommercialDefaults(mm);
        loadHistoricalDefaults(mm, autofillVersion);
        refreshAutoSuggestedHsn(true);

    }

    private void resetPharmaDetails() {
        if (scheduleComboBox != null) scheduleComboBox.setValue(null);
        if (unitComboBox != null) unitComboBox.setValue(null);
        // ratio is always 1 internally — no reset needed
        if (netContentField != null) netContentField.clear();
        if (rxRequiredCheckBox != null) rxRequiredCheckBox.setSelected(false);
        if (looseSaleCheckBox != null) looseSaleCheckBox.setSelected(false);
        if (purchaseRateField != null) purchaseRateField.clear();
        if (markupField != null) markupField.clear();
        if (noteField != null) noteField.clear();
        
        if (colorField != null) colorField.clear();
        if (sizeField != null) sizeField.clear();
        if (styleCodeField != null) styleCodeField.clear();
        if (materialField != null) materialField.clear();
        if (genderComboBox != null) genderComboBox.setValue(null);
        if (seasonField != null) seasonField.clear();
        if (gsmField != null) gsmField.clear();
        if (compositionField != null) compositionField.clear();
    }

    private void setupComboBoxes() {
        // Run master lookups in parallel so add/edit item opens faster on production data.
        javafx.concurrent.Task<Void> loadTask = new javafx.concurrent.Task<>() {
            private List<Category> categories;
            private List<Tax> taxes;
            private List<Schedule> schedules;
            private List<Unit> units;

            @Override
            protected Void call() {
                CompletableFuture<List<Category>> categoriesFuture =
                        CompletableFuture.supplyAsync(categoryDAO::getParentCategories, BACKGROUND_EXECUTOR);
                CompletableFuture<List<Tax>> taxesFuture =
                        CompletableFuture.supplyAsync(taxDAO::getAll, BACKGROUND_EXECUTOR);
                CompletableFuture<List<Schedule>> schedulesFuture =
                        CompletableFuture.supplyAsync(scheduleDAO::getAll, BACKGROUND_EXECUTOR);
                CompletableFuture<List<Unit>> unitsFuture =
                        CompletableFuture.supplyAsync(() -> {
                            unitDAO.ensureDefaultUnits();
                            return unitDAO.getAll();
                        }, BACKGROUND_EXECUTOR);
                CompletableFuture<List<Rack>> racksFuture =
                        CompletableFuture.supplyAsync(rackDAO::getAll, BACKGROUND_EXECUTOR);

                categories = categoriesFuture.join();
                taxes = taxesFuture.join();
                schedules = schedulesFuture.join();
                units = unitsFuture.join();
                List<Rack> racks = racksFuture.join();

                // Identiy default tax for auto-population
                if (taxes != null) {
                    for (Tax t : taxes) {
                        if (t.isDefault()) {
                            defaultTax = t;
                            break;
                        }
                    }
                }

                Platform.runLater(() -> {
                    // Capture current selections before reloading items
                    Category currentCat = categoryComboBox.getValue();
                    Tax currentTax = taxComboBox.getValue();
                    Schedule currentSch = scheduleComboBox.getValue();
                    Unit currentUnit = unitComboBox.getValue();
                    Rack currentRack = rackComboBox.getValue();

                    setMasterOptionsLoading(false);
                    categoryComboBox.setItems(FXCollections.observableArrayList(categories));
                    taxComboBox.setItems(FXCollections.observableArrayList(taxes));
                    scheduleComboBox.setItems(FXCollections.observableArrayList(schedules));
                    unitComboBox.setItems(FXCollections.observableArrayList(units));
                    rackComboBox.setItems(FXCollections.observableArrayList(racks));

                    // Restore selections from UI state first
                    if (currentCat != null) {
                        categoryComboBox.getItems().stream()
                                .filter(c -> c.getId() == currentCat.getId())
                                .findFirst().ifPresent(c -> categoryComboBox.getSelectionModel().select(c));
                    }
                    if (currentTax != null) {
                        taxComboBox.getItems().stream()
                                .filter(t -> t.getId() == currentTax.getId())
                                .findFirst().ifPresent(t -> taxComboBox.getSelectionModel().select(t));
                    } else if (defaultTax != null) {
                        taxComboBox.getItems().stream()
                                .filter(t -> t.getId() == defaultTax.getId())
                                .findFirst().ifPresent(t -> taxComboBox.getSelectionModel().select(t));
                    }
                    if (!FeatureFlags.isPharmacy() && currentItem == null && sellingRateField != null
                            && sellingRateField.getText() != null && !sellingRateField.getText().isBlank()) {
                        autoSelectApparelTaxSlabIfApplicable(sellingRateField.getText());
                    }
                    if (currentSch != null) {
                        scheduleComboBox.getItems().stream()
                                .filter(s -> s.getId() == currentSch.getId())
                                .findFirst().ifPresent(s -> scheduleComboBox.getSelectionModel().select(s));
                    }
                    if (currentUnit != null) {
                        unitComboBox.getItems().stream()
                                .filter(u -> u.getId() == currentUnit.getId())
                                .findFirst().ifPresent(u -> unitComboBox.getSelectionModel().select(u));
                    }
                    if (currentRack != null) {
                        rackComboBox.getItems().stream()
                                .filter(r -> r.getId() == currentRack.getId())
                                .findFirst().ifPresent(r -> rackComboBox.getSelectionModel().select(r));
                    }

                    // Then fall back to currentItem / prefill defaults
                    if (currentItem != null) {
                        selectCurrentItemValues();
                    }
                    if (categoryComboBox.getValue() == null && pendingAutoFillDefaultCategory
                            && !categoryComboBox.getItems().isEmpty()) {
                        categoryComboBox.getItems().stream()
                                .filter(c -> c.getName() != null && (c.getName().equalsIgnoreCase("General")
                                        || c.getName().toLowerCase().contains("apparel")
                                        || c.getName().toLowerCase().contains("fabric")))
                                .findFirst()
                                .or(() -> categoryComboBox.getItems().stream().findFirst())
                                .ifPresent(c -> categoryComboBox.getSelectionModel().select(c));
                    }
                    if (pendingAutoFillTaxPercent != null && pendingAutoFillTaxPercent.compareTo(BigDecimal.ZERO) > 0) {
                        taxComboBox.getItems().stream()
                                .filter(t -> t.getPercentage() != null && t.getPercentage().compareTo(pendingAutoFillTaxPercent) == 0)
                                .findFirst()
                                .ifPresent(t -> taxComboBox.getSelectionModel().select(t));
                    }
                    restorePendingUnitSelection();
                    restorePendingScheduleSelection();
                });
                return null;
            }

            @Override
            protected void succeeded() {}


            @Override
            protected void failed() {
                setMasterOptionsLoading(false);
                logger.error("Failed to load item form master data", getException());
                showAlert("Load Error", "Could not load category, tax, or schedule options. Please retry.");
            }
        };

        categoryComboBox.setConverter(new StringConverter<Category>() {
            @Override public String toString(Category c) { return c == null ? "" : c.getName(); }
            @Override public Category fromString(String string) { return null; }
        });

        subCategoryComboBox.setConverter(new StringConverter<Category>() {
            @Override public String toString(Category c) { return c == null ? "" : c.getName(); }
            @Override public Category fromString(String string) { return null; }
        });

        // Cascade: when parent category changes, load its sub-categories
        categoryComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            subCategoryComboBox.getItems().clear();
            subCategoryComboBox.setValue(null);
            if (newVal != null) {
                java.util.List<com.saitech.pos.model.Category> subs =
                        categoryDAO.getSubCategoriesByParent(newVal.getId());
                if (subs.isEmpty()) {
                    subCategoryComboBox.setDisable(true);
                    subCategoryComboBox.setPromptText("(No sub-categories)");
                } else {
                    subCategoryComboBox.getItems().addAll(subs);
                    subCategoryComboBox.setDisable(false);
                    subCategoryComboBox.setPromptText("Select Sub-Category");
                }
            } else {
                subCategoryComboBox.setDisable(true);
                subCategoryComboBox.setPromptText("(Select Category first)");
            }
        });

        taxComboBox.setConverter(new StringConverter<Tax>() {
            @Override public String toString(Tax t) { return t == null ? "" : t.getName() + " (" + t.getPercentage() + "%)"; }
            @Override public Tax fromString(String string) { return null; }
        });

        scheduleComboBox.setConverter(new StringConverter<Schedule>() {
            @Override public String toString(Schedule s) { return s == null ? "" : s.getName() + " - " + (s.getDescription() != null ? s.getDescription() : ""); }
            @Override public Schedule fromString(String string) { return null; }
        });

        unitComboBox.setConverter(new StringConverter<Unit>() {
            @Override
            public String toString(Unit unit) {
                if (unit == null) {
                    return "";
                }
                if (unit.getSymbol() != null && !unit.getSymbol().isBlank() && !unit.getSymbol().equalsIgnoreCase(unit.getName())) {
                    return unit.getName() + " (" + unit.getSymbol() + ")";
                }
                return unit.getName();
            }

            @Override
            public Unit fromString(String string) {
                return null;
            }
        });

        rackComboBox.setConverter(new StringConverter<Rack>() {
            @Override public String toString(Rack r) { return r == null ? "" : r.getName(); }
            @Override public Rack fromString(String s) { return null; }
        });


        setMasterOptionsLoading(true);
        AppExecutor.runTask(loadTask);
    }

    private void setMasterOptionsLoading(boolean loading) {
        if (categoryComboBox != null) {
            categoryComboBox.setDisable(loading);
        }
        if (taxComboBox != null) {
            taxComboBox.setDisable(loading);
        }
        if (scheduleComboBox != null) {
            scheduleComboBox.setDisable(loading);
        }
        if (unitComboBox != null) {
            unitComboBox.setDisable(loading);
        }
        if (rackComboBox != null) {
            rackComboBox.setDisable(loading);
        }
    }


    private void selectCurrentItemValues() {
        if (currentItem == null) return;
        
        // First, try to match as a parent category
        boolean matchedAsParent = false;
        for (Category c : categoryComboBox.getItems()) {
            if (c.getId() == currentItem.getCategoryId()) {
                categoryComboBox.getSelectionModel().select(c);
                matchedAsParent = true;
                break;
            }
        }
        // If not found as a parent, it might be a sub-category — find its parent
        if (!matchedAsParent && currentItem.getCategoryId() > 0) {
            java.util.List<com.saitech.pos.model.Category> allSubs = categoryDAO.getSubCategories();
            for (com.saitech.pos.model.Category sub : allSubs) {
                if (sub.getId() == currentItem.getCategoryId() && sub.getParentId() != null) {
                    // Select the parent category first (which triggers the listener to populate sub-combos)
                    for (Category parent : categoryComboBox.getItems()) {
                        if (parent.getId() == sub.getParentId()) {
                            categoryComboBox.getSelectionModel().select(parent);
                            break;
                        }
                    }
                    // Now select this sub-category
                    for (Category s2 : subCategoryComboBox.getItems()) {
                        if (s2.getId() == sub.getId()) {
                            subCategoryComboBox.getSelectionModel().select(s2);
                            break;
                        }
                    }
                    break;
                }
            }
        }
        for (Tax t : taxComboBox.getItems()) {
            if (t.getId() == currentItem.getTaxId()) {
                taxComboBox.getSelectionModel().select(t);
                break;
            }
        }
        for (Schedule s : scheduleComboBox.getItems()) {
            if (s.getId() == currentItem.getDrugScheduleId()) {
                scheduleComboBox.getSelectionModel().select(s);
                break;
            }
        }
        for (Unit unit : unitComboBox.getItems()) {
            if (unit.getId() == currentItem.getUnitId()) {
                unitComboBox.getSelectionModel().select(unit);
                pendingAutoFillUnitId = unit.getId();
                break;
            }
        }
        for (Rack r : rackComboBox.getItems()) {
            if (currentItem.getRackId() != null && r.getId() == currentItem.getRackId()) {
                rackComboBox.getSelectionModel().select(r);
                break;
            }
        }
    }


    public void setItem(Item item) {
        this.currentItem = item;
        boolean isEdit = item != null && item.getId() > 0;
        if (item != null) {
            if (isEdit) {
                titleLabel.setText(FeatureFlags.isPharmacy() ? "Edit Medicine Details" : "Edit Item Details");
            } else {
                titleLabel.setText(FeatureFlags.isPharmacy() ? "Add New Medicine" : "Add New Item");
                pendingAutoFillDefaultCategory = !FeatureFlags.isPharmacy() && item.getCategoryId() <= 0;
            }
            nameField.setText(item.getName());
            hsnCodeField.setText(item.getHsnCode());
            barcodeField.setText(item.getBarcode());
            genericNameField.setText(item.getGenericName());
            mrpField.setText(item.getMrp() != null && item.getMrp().compareTo(BigDecimal.ZERO) > 0 ? item.getMrp().toString() : "");
            if (purchaseRateField != null) {
                purchaseRateField.setText(item.getPurchaseRate() != null && item.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0 ? item.getPurchaseRate().stripTrailingZeros().toPlainString() : "");
            }
            sellingRateField.setText(item.getSellingRate() != null && item.getSellingRate().compareTo(BigDecimal.ZERO) > 0 ? item.getSellingRate().toString() : "");
            if (cessPercentField != null) {
                cessPercentField.setText(item.getCessPercent() != null && item.getCessPercent().compareTo(BigDecimal.ZERO) > 0 ? item.getCessPercent().stripTrailingZeros().toPlainString() : "");
            }
            reorderLevelField.setText(String.valueOf(item.getReorderLevel()));
            rxRequiredCheckBox.setSelected(item.isPrescriptionRequired());
            ratioField.setText(item.getRatio() != null ? item.getRatio().toString() : "");
            looseSaleCheckBox.setSelected(item.isLooseSale() && item.isLooseSaleEligible());
            netContentField.setText(item.getNetContent() != null ? item.getNetContent() : "");
            markupField.setText(item.getMarkupPercentage() != null ? item.getMarkupPercentage().toString() : "");
            noteField.setText(item.getNote() != null ? item.getNote() : "");
            manufacturerField.setText(item.getManufacturerName());
            brandField.setText(item.getBrandName());
            
            // Retail Fields
            if (colorField != null) colorField.setText(item.getColor());
            if (sizeField != null) sizeField.setText(item.getSize());
            if (styleCodeField != null) styleCodeField.setText(item.getStyleCode());
            if (materialField != null) materialField.setText(item.getMaterial());
            if (genderComboBox != null) genderComboBox.setValue(item.getGender());
            if (seasonField != null) seasonField.setText(item.getSeason());
            if (gsmField != null) gsmField.setText(item.getGsm());
            if (compositionField != null) compositionField.setText(item.getComposition());
            if (wholesaleRateField != null) {
                wholesaleRateField.setText(item.getWholesaleRate() != null && item.getWholesaleRate().compareTo(BigDecimal.ZERO) > 0
                        ? item.getWholesaleRate().stripTrailingZeros().toPlainString() : "");
            }
            
            pendingAutoFillUnitId = item.getUnitId() > 0 ? item.getUnitId() : null;
            pendingAutoFillUnitCode = (item.getUnitCode() != null && !item.getUnitCode().isBlank()) ? item.getUnitCode().trim() : null;
            pendingAutoFillScheduleName = (item.getDrugScheduleName() != null && !item.getDrugScheduleName().isBlank())
                    ? item.getDrugScheduleName().trim() : null;
            pendingAutoFillTaxPercent = (item.getTaxId() <= 0 && item.getTaxPercentage() != null && item.getTaxPercentage().compareTo(BigDecimal.ZERO) > 0)
                    ? item.getTaxPercentage() : null;

            // Load Variants for existing items
            itemVariants.clear();
            if (isEdit && Capabilities.supportsVariants()) {
                itemVariants.addAll(variantDAO.getVariantsByItem(item.getId()));
            }

            // Selection is now handled in selectCurrentItemValues() which is called after setItem and after async load
            selectCurrentItemValues();
        } else {
            titleLabel.setText(FeatureFlags.isPharmacy() ? "Add New Medicine" : "Add New Item");
            hsnCodeField.clear();
            itemVariants.clear();
            pendingAutoFillUnitId = null;
            pendingAutoFillUnitCode = null;
            pendingAutoFillScheduleName = null;
            pendingAutoFillTaxPercent = null;
            pendingAutoFillDefaultCategory = false;
            lastAutoSuggestedHsn = "";
            if (rxRequiredCheckBox != null) {
                rxRequiredCheckBox.setSelected(false);
            }
            if (purchaseRateField != null) {
                purchaseRateField.clear();
            }
            if (wholesaleRateField != null) {
                wholesaleRateField.clear();
            }
        }
        applyFeatureGuards();

        // Show Print Barcode button only for existing items that have been saved
        if (printBarcodeButton != null) {
            printBarcodeButton.setVisible(isEdit);
            printBarcodeButton.setManaged(isEdit);
        }
    }

    private void applyMasterCommercialDefaults(MedicineMaster mm) {
        if (mm.getMrp() != null && mm.getMrp().compareTo(BigDecimal.ZERO) > 0) {
            applyAmountField(mrpField, mm.getMrp());
        }

        // ratio is always 1 — not auto-filled from medicine master

        String netContent = MedicineAutoFillUtil.chooseNetContent(mm.getNetContent(), mm.getPackSizeLabel());
        if (netContent != null && (netContentField.getText() == null || netContentField.getText().trim().isEmpty())) {
            netContentField.setText(netContent);
        }

        MedicineAutoFillUtil.UnitSuggestion unitSuggestion = MedicineAutoFillUtil.suggestUnit(
                mm.getUnitName(), mm.getUnitSymbol(), mm.getPackSizeLabel(), mm.getBrandName(),
                mm.getGenericName(), netContentField.getText());
        if (unitSuggestion != null) {
            applyUnitSuggestion(unitSuggestion);
        }
    }

    private void loadHistoricalDefaults(MedicineMaster mm, long autofillVersion) {
        CompletableFuture
                .supplyAsync(() -> itemDAO.findBestTemplateForMedicine(mm.getBrandName(), mm.getGenericName(), mm.getManufacturerName()),
                        BACKGROUND_EXECUTOR)
                .thenAccept(template -> Platform.runLater(() -> {
                    if (autofillVersion != medicineAutoFillVersion || template == null) {
                        return;
                    }
                    applyHistoricalDefaults(template, mm);
                }));
    }

    private void applyHistoricalDefaults(Item template, MedicineMaster mm) {
        if ((mrpField.getText() == null || mrpField.getText().trim().isEmpty())
                && template.getMrp() != null && template.getMrp().compareTo(BigDecimal.ZERO) > 0) {
            applyAmountField(mrpField, template.getMrp());
        }
        if ((sellingRateField.getText() == null || sellingRateField.getText().trim().isEmpty())
                && template.getSellingRate() != null && template.getSellingRate().compareTo(BigDecimal.ZERO) > 0) {
            applyAmountField(sellingRateField, template.getSellingRate());
        }
        // ratio is always 1 — not restored from historical template
        if ((netContentField.getText() == null || netContentField.getText().trim().isEmpty())
                && template.getNetContent() != null && !template.getNetContent().isBlank()) {
            netContentField.setText(template.getNetContent().trim().toUpperCase());
        }
        if (taxComboBox.getValue() == null && template.getTaxId() > 0) {
            for (Tax tax : taxComboBox.getItems()) {
                if (tax.getId() == template.getTaxId()) {
                    taxComboBox.getSelectionModel().select(tax);
                    break;
                }
            }
        }
        if (template.getUnitId() > 0) {
            selectUnitById(template.getUnitId());
        } else {
            MedicineAutoFillUtil.UnitSuggestion unitSuggestion = MedicineAutoFillUtil.suggestUnit(
                    mm.getUnitName(), mm.getUnitSymbol(), mm.getPackSizeLabel(), mm.getBrandName(),
                    mm.getGenericName(), netContentField.getText());
            if (unitSuggestion != null) {
                applyUnitSuggestion(unitSuggestion);
            }
        }
        if (!looseSaleCheckBox.isSelected() && template.isLooseSale()) {
            looseSaleCheckBox.setSelected(true);
        }
        if (currentItem != null && currentItem.getId() > 0 && rxRequiredCheckBox != null && !rxRequiredCheckBox.isSelected() && template.isPrescriptionRequired()) {
            rxRequiredCheckBox.setSelected(true);
        }
        if (markupField != null && (markupField.getText() == null || markupField.getText().trim().isEmpty()) 
            && template.getMarkupPercentage() != null && template.getMarkupPercentage().compareTo(BigDecimal.ZERO) > 0) {
            markupField.setText(template.getMarkupPercentage().stripTrailingZeros().toPlainString());
        }
        if (noteField != null && (noteField.getText() == null || noteField.getText().trim().isEmpty()) 
            && template.getNote() != null && !template.getNote().isBlank()) {
            noteField.setText(template.getNote().trim());
        }
    }

    private void applyUnitSuggestion(MedicineAutoFillUtil.UnitSuggestion unitSuggestion) {
        Unit resolved = unitDAO.ensureUnit(unitSuggestion.unitCode(), unitSuggestion.unitName(), unitSuggestion.unitSymbol(),
                "Auto-created from medicine reference", unitSuggestion.looseUnit(), unitSuggestion.packingUnit(), unitSuggestion.uqcCode());
        if (resolved != null) {
            if (unitComboBox != null && unitComboBox.getItems() != null) {
                boolean present = unitComboBox.getItems().stream().anyMatch(unit -> unit.getId() == resolved.getId());
                if (!present) {
                    unitComboBox.getItems().add(resolved);
                }
            }
            selectUnitById(resolved.getId());
        }
    }

    private void selectUnitById(int unitId) {
        pendingAutoFillUnitId = unitId;
        if (unitComboBox == null || unitComboBox.getItems() == null || unitComboBox.getItems().isEmpty()) {
            return;
        }
        for (Unit unit : unitComboBox.getItems()) {
            if (unit.getId() == unitId) {
                unitComboBox.getSelectionModel().select(unit);
                return;
            }
        }
    }

    private void restorePendingUnitSelection() {
        if (unitComboBox == null || unitComboBox.getItems() == null) {
            return;
        }
        if (pendingAutoFillUnitId != null) {
            selectUnitById(pendingAutoFillUnitId);
            return;
        }
        if (pendingAutoFillUnitCode != null && !pendingAutoFillUnitCode.isBlank()) {
            String target = pendingAutoFillUnitCode.trim().toUpperCase(java.util.Locale.ENGLISH);
            for (Unit unit : unitComboBox.getItems()) {
                if ((unit.getUnitCode() != null && unit.getUnitCode().equalsIgnoreCase(target))
                        || (unit.getSymbol() != null && unit.getSymbol().equalsIgnoreCase(target))
                        || (unit.getName() != null && unit.getName().equalsIgnoreCase(target))) {
                    unitComboBox.getSelectionModel().select(unit);
                    applyLooseSaleEligibility();
                    return;
                }
            }
        }
    }

    private void restorePendingScheduleSelection() {
        if (pendingAutoFillScheduleName == null || pendingAutoFillScheduleName.isBlank()
                || scheduleComboBox == null || scheduleComboBox.getItems() == null) {
            return;
        }
        String target = pendingAutoFillScheduleName.trim();
        scheduleComboBox.getItems().stream()
                .filter(schedule -> schedule.getName() != null && schedule.getName().equalsIgnoreCase(target))
                .findFirst()
                .ifPresent(schedule -> scheduleComboBox.getSelectionModel().select(schedule));
    }

    private void applyAmountField(TextField field, BigDecimal amount) {
        if (field == null || amount == null) {
            return;
        }
        field.setText(amount.stripTrailingZeros().toPlainString());
    }

    /** Generates a unique internal barcode (12-digit numeric, India 890 prefix). */
    private String generateInternalBarcode() {
        java.util.Random random = new java.util.Random();
        StringBuilder sb = new StringBuilder("890");
        for (int i = 0; i < 9; i++) {
            sb.append(random.nextInt(10));
        }
        return sb.toString();
    }

    @FXML
    private void handleNewCategory() {
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("New Category");
        dialog.setHeaderText("Add New Category");
        dialog.setContentText("Category Name:");
        dialog.showAndWait().ifPresent(name -> {
            if (!name.trim().isEmpty()) {
                setUIBusy(true);
                javafx.concurrent.Task<Boolean> task = new javafx.concurrent.Task<>() {
                    @Override
                    protected Boolean call() throws Exception {
                        Category c = new Category();
                        c.setName(name.trim().toUpperCase());
                        return categoryDAO.save(c);
                    }

                    @Override
                    protected void succeeded() {
                        setUIBusy(false);
                        if (getValue()) {
                            setupComboBoxes();
                            // Note: Selecting the new item will be tricky with async reload, 
                            // but setupComboBoxes() handles re-selection for currentItem.
                        }
                    }

                    @Override
                    protected void failed() {
                        setUIBusy(false);
                        logger.error("Failed to save new category", getException());
                        showAlert("Error", "Could not save category.");
                    }
                };
                AppExecutor.runTask(task);
            }
        });
    }

    @FXML
    private void handleNewManufacturer() {
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("New Manufacturer");
        dialog.setHeaderText("Add New Manufacturer");
        dialog.setContentText("Manufacturer Name:");
        dialog.showAndWait().ifPresent(name -> {
            if (!name.trim().isEmpty()) {
                setUIBusy(true);
                javafx.concurrent.Task<Boolean> task = new javafx.concurrent.Task<>() {
                    @Override
                    protected Boolean call() throws Exception {
                        Manufacturer m = new Manufacturer();
                        m.setName(name.trim().toUpperCase());
                        return manufacturerDAO.save(m);
                    }

                    @Override
                    protected void succeeded() {
                        setUIBusy(false);
                        if (getValue()) {
                            manufacturerField.setText(name.trim().toUpperCase());
                        }
                    }

                    @Override
                    protected void failed() {
                        setUIBusy(false);
                        logger.error("Failed to save new manufacturer", getException());
                        showAlert("Error", "Could not save manufacturer.");
                    }
                };
                AppExecutor.runTask(task);
            }
        });
    }

    @FXML
    private void handleNewBrand() {
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("New Brand");
        dialog.setHeaderText("Add New Brand");
        dialog.setContentText("Brand Name:");
        dialog.showAndWait().ifPresent(name -> {
            if (!name.trim().isEmpty()) {
                setUIBusy(true);
                javafx.concurrent.Task<Boolean> task = new javafx.concurrent.Task<>() {
                    @Override
                    protected Boolean call() throws Exception {
                        Brand b = new Brand();
                        b.setName(name.trim().toUpperCase());
                        return brandDAO.save(b);
                    }

                    @Override
                    protected void succeeded() {
                        setUIBusy(false);
                        if (getValue()) {
                            brandField.setText(name.trim().toUpperCase());
                        }
                    }

                    @Override
                    protected void failed() {
                        setUIBusy(false);
                        logger.error("Failed to save new brand", getException());
                        showAlert("Error", "Could not save brand.");
                    }
                };
                AppExecutor.runTask(task);
            }
        });
    }

    @FXML
    private void handleBulkImport() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/bulk_import.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Bulk Import Reference Medicines");
            dialogStage.initModality(javafx.stage.Modality.WINDOW_MODAL);
            dialogStage.initOwner(nameField.getScene().getWindow());
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Could not open bulk import dialog", e);
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Error");
            alert.setHeaderText("Could not open Import Dialog");
            alert.setContentText(e.getMessage());
            UiUtil.styleAlert(getClass(), alert);
            alert.showAndWait();
        }
    }

    @FXML
    private ProgressIndicator saveProgress;
    @FXML
    private Button saveButton;
    @FXML
    private Button cancelButton;
    @FXML
    private Button printBarcodeButton;

    private String safeTrim(String text) {
        return text == null ? "" : text.trim();
    }

    @FXML
    public void handleSave() {
        if (isInputValid()) {
            // Disable UI to prevent duplicate clicks
            saveButton.setDisable(true);
            cancelButton.setDisable(true);
            saveProgress.setVisible(true);

            if (currentItem == null) {
                currentItem = new Item();
            }

            String effectiveHsn = resolveEffectiveHsnForSave();
            setHsnFieldValue(effectiveHsn);

            // Populate currentItem from fields
            currentItem.setName(safeTrim(nameField.getText()).toUpperCase());
            currentItem.setHsnCode(effectiveHsn);
            currentItem.setBarcode(safeTrim(barcodeField.getText()));
            currentItem.setGenericName(genericNameField.getText());
            String mrpText = safeTrim(mrpField.getText());
            currentItem.setMrp(mrpText.isEmpty() ? BigDecimal.ZERO : new BigDecimal(mrpText));
            String sellingRateText = safeTrim(sellingRateField.getText());
            currentItem.setSellingRate(sellingRateText.isEmpty() ? BigDecimal.ZERO : new BigDecimal(sellingRateText));
            try {
                String cessText = cessPercentField != null ? safeTrim(cessPercentField.getText()) : "";
                currentItem.setCessPercent(cessText.isEmpty() ? BigDecimal.ZERO : new BigDecimal(cessText));
            } catch (Exception e) {
                currentItem.setCessPercent(BigDecimal.ZERO);
            }
            try {
                String purchaseRateText = purchaseRateField != null ? safeTrim(purchaseRateField.getText()) : "";
                currentItem.setPurchaseRate(purchaseRateText.isEmpty() ? BigDecimal.ZERO : new BigDecimal(purchaseRateText));
            } catch (Exception e) {
                currentItem.setPurchaseRate(BigDecimal.ZERO);
            }
            String reorderText = safeTrim(reorderLevelField.getText());
            currentItem.setReorderLevel(reorderText.isEmpty() ? 0 : Integer.parseInt(reorderText));
            currentItem.setPrescriptionRequired(rxRequiredCheckBox.isSelected());
            Unit unit = unitComboBox != null ? unitComboBox.getValue() : null;
            if (unit != null) {
                currentItem.setUnitId(unit.getId());
                currentItem.setUnitCode(unit.getUnitCode());
            } else {
                currentItem.setUnitId(0);
                currentItem.setUnitCode(null);
            }
            java.math.BigDecimal decimalMult = (!FeatureFlags.isPharmacy() && unit != null)
                    ? com.saitech.pos.util.PharmacyQuantityUtil.subUnitMultiplierForUom(unit.getUnitCode())
                    : java.math.BigDecimal.ONE;
            currentItem.setLooseSale((looseSaleCheckBox.isSelected() && isCurrentLooseSaleEligible())
                    || decimalMult.compareTo(java.math.BigDecimal.ONE) > 0);
            currentItem.setNetContent(safeTrim(netContentField.getText()));
            currentItem.setNote(safeTrim(noteField.getText()));
            if (decimalMult.compareTo(java.math.BigDecimal.ONE) > 0) {
                currentItem.setRatio(decimalMult);
                currentItem.setPackSize(decimalMult);
            } else {
                currentItem.setRatio(BigDecimal.ONE); // discrete pack count is derived from netContent
                currentItem.setPackSize(currentItem.getEffectivePackSize());
            }
            try { currentItem.setMarkupPercentage(new BigDecimal(safeTrim(markupField.getText()))); } catch (Exception e) { currentItem.setMarkupPercentage(null); }

            // Populate Retail Fields
            if (colorField != null) {
                currentItem.setColor(safeTrim(colorField.getText()));
            } else if (!itemVariants.isEmpty() && (currentItem.getColor() == null || currentItem.getColor().isBlank())) {
                currentItem.setColor(itemVariants.get(0).getColor());
            }
            if (sizeField != null) {
                currentItem.setSize(safeTrim(sizeField.getText()));
            } else if (!itemVariants.isEmpty() && (currentItem.getSize() == null || currentItem.getSize().isBlank())) {
                currentItem.setSize(itemVariants.get(0).getSize());
            }
            if (styleCodeField != null) currentItem.setStyleCode(safeTrim(styleCodeField.getText()));
            if (materialField != null) currentItem.setMaterial(safeTrim(materialField.getText()));
            if (genderComboBox != null) currentItem.setGender(genderComboBox.getValue());
            if (seasonField != null) currentItem.setSeason(safeTrim(seasonField.getText()));
            if (gsmField != null) currentItem.setGsm(safeTrim(gsmField.getText()));
            if (compositionField != null) currentItem.setComposition(safeTrim(compositionField.getText()));
            if (wholesaleRateField != null) {
                String wr = safeTrim(wholesaleRateField.getText());
                try {
                    currentItem.setWholesaleRate(!wr.isEmpty() ? new BigDecimal(wr) : null);
                } catch (Exception e) {
                    currentItem.setWholesaleRate(null);
                }
            }

            Schedule schedule = scheduleComboBox.getValue();
            if (schedule != null) {
                currentItem.setDrugScheduleId(schedule.getId());
                currentItem.setDrugScheduleName(schedule.getName());
            }
            currentItem.setActive(true);

            Category category = categoryComboBox.getValue();
            Category subCategory = subCategoryComboBox != null ? subCategoryComboBox.getValue() : null;
            // If a sub-category is selected, save that as the item's category (more specific)
            Category effectiveCategory = subCategory != null ? subCategory : category;
            if (effectiveCategory != null) {
                currentItem.setCategoryId(effectiveCategory.getId());
                currentItem.setCategoryName(effectiveCategory.getName());
            }
            Rack rack = rackComboBox.getValue();
            if (rack != null) {
                currentItem.setRackId(rack.getId());
                currentItem.setRackName(rack.getName());
            } else {
                currentItem.setRackId(null);
                currentItem.setRackName(null);
            }


            final Item itemToSave = currentItem;
            final String manufacturerName = safeTrim(manufacturerField.getText()).toUpperCase();
            final String brandName = safeTrim(brandField.getText()).toUpperCase();
            final Tax selectedTax = taxComboBox.getValue();
            if (selectedTax != null) {
                itemToSave.setTaxId(selectedTax.getId());
                itemToSave.setTaxName(selectedTax.getName());
                itemToSave.setTaxPercentage(selectedTax.getPercentage());
                itemToSave.setTaxType(GstComplianceUtil.resolveSupplyCategory(selectedTax.getTaxType()));
            }

            // Background task for database operations
            javafx.concurrent.Task<String> saveTask = new javafx.concurrent.Task<>() {
                @Override
                protected String call() throws Exception {
                    if (!manufacturerName.isEmpty()) {
                        Manufacturer mfr = manufacturerDAO.findByName(manufacturerName);
                        if (mfr == null) {
                            mfr = new Manufacturer();
                            mfr.setName(manufacturerName);
                            manufacturerDAO.save(mfr);
                            mfr = manufacturerDAO.findByName(manufacturerName);
                        }
                        if (mfr != null) {
                            itemToSave.setManufacturerId(mfr.getId());
                            itemToSave.setManufacturerName(mfr.getName());
                        }
                    }

                    if (!brandName.isEmpty()) {
                        Brand brand = brandDAO.findByName(brandName);
                        if (brand == null) {
                            brand = new Brand();
                            brand.setName(brandName);
                            brandDAO.save(brand);
                            brand = brandDAO.findByName(brandName);
                        }
                        if (brand != null) {
                            itemToSave.setBrandId(brand.getId());
                            itemToSave.setBrandName(brand.getName());
                        }
                    }

                    // Duplicate identity includes pharmacy pack/net-content size.
                    // Thus 100 ml and 250 ml versions of the same medicine can
                    // coexist, while a true same-pack duplicate is blocked.
                    boolean duplicate = itemDAO.existsByNameAndManufacturer(
                            itemToSave.getName(),
                            itemToSave.getManufacturerId(),
                            FeatureFlags.isPharmacy() ? itemToSave.getEffectivePackSize() : null,
                            FeatureFlags.isPharmacy() ? itemToSave.getNetContent() : null,
                            itemToSave.getId()); // 0 for new items → no exclusion
                    if (duplicate) {
                        return "DUPLICATE";
                    }

                    boolean saved = itemDAO.saveItem(itemToSave);
                    
                    if (saved && Capabilities.supportsVariants()) {
                        for (Integer deletedId : deletedVariantIds) {
                            if (deletedId != null && deletedId > 0) {
                                variantDAO.deleteVariant(deletedId);
                            }
                        }
                        deletedVariantIds.clear();
                        // Save variants
                        for (ItemVariant v : itemVariants) {
                            v.setItemId(itemToSave.getId());
                            variantDAO.saveVariant(v);
                        }
                    }
                    
                    return saved ? "OK" : "FAIL";
                }
            };

            saveTask.setOnSucceeded(e -> {
                saveProgress.setVisible(false);
                String result = saveTask.getValue();
                if ("OK".equals(result)) {
                    saveClicked = true;
                    closeStage();
                } else if ("DUPLICATE".equals(result)) {
                    saveButton.setDisable(false);
                    cancelButton.setDisable(false);
                    String mfrInfo = manufacturerName.isEmpty() ? "" : " (Manufacturer: " + manufacturerName + ")";
                    showAlert("Duplicate Item",
                            "An item with the name \"" + itemToSave.getName() + "\"" + mfrInfo +
                            " already exists in the inventory.\n\n" +
                            "Please search for the existing item and edit it, or use a more specific name.");
                } else {
                    saveButton.setDisable(false);
                    cancelButton.setDisable(false);
                    showAlert("Error", "Could not save " + FeatureFlags.getItemTerm().toLowerCase() + " record. Check database logs.");
                }
            });

            saveTask.setOnFailed(e -> {
                saveProgress.setVisible(false);
                saveButton.setDisable(false);
                cancelButton.setDisable(false);
                logger.error("Error saving item record", saveTask.getException());
                showAlert("Error", "An unexpected error occurred: " + saveTask.getException().getMessage());
            });

            AppExecutor.runTask(saveTask);
        }
    }

    private boolean isCurrentLooseSaleEligible() {
        Unit selectedUnit = unitComboBox != null ? unitComboBox.getValue() : null;
        String unitCode = selectedUnit != null ? selectedUnit.getUnitCode()
                : (currentItem != null ? currentItem.getUnitCode() : null);
        String netContent = netContentField != null ? netContentField.getText() : null;
        return Item.isLooseSaleEligible(unitCode, netContent);
    }

    @FXML
    public void handleCancel() {
        closeStage();
    }

    @FXML
    public void handleGenerateBarcode() {
        if (barcodeField == null || barcodeField.isDisabled()) {
            return;
        }
        barcodeField.setText(generateInternalBarcode());
        barcodeField.requestFocus();
        barcodeField.selectAll();
    }

    @FXML
    public void handlePrintBarcode() {
        if (currentItem == null || currentItem.getId() <= 0) return;
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/fxml/barcode_print_dialog.fxml"));
            Parent root = loader.load();

            Stage dialogStage = new Stage();
            dialogStage.setTitle("Print Barcode Labels – " + currentItem.getName());
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(nameField.getScene().getWindow());
            dialogStage.setResizable(false);

            Scene scene = new Scene(root);
            scene.getStylesheets().add(
                    getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);

            BarcodePrintDialogController controller = loader.getController();
            controller.setItem(currentItem);

            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Failed to open barcode print dialog", e);
            showAlert("Barcode Print Error",
                    "Could not open barcode print dialog: " + e.getMessage());
        }
    }

    private Item resolveTargetItemForPrinting() {
        if (currentItem != null && currentItem.getId() > 0) {
            return currentItem;
        }
        Item temp = new Item();
        temp.setName(nameField.getText() != null && !nameField.getText().isBlank() ? nameField.getText().trim() : "Clothing Item");
        temp.setBarcode(barcodeField != null ? barcodeField.getText() : "");
        temp.setMrp(parseBigDecimal(mrpField.getText(), BigDecimal.ZERO));
        temp.setSellingRate(parseBigDecimal(sellingRateField.getText(), BigDecimal.ZERO));
        return temp;
    }

    private void openSingleVariantBarcodePrint(ItemVariant v) {
        try {
            Item targetItem = resolveTargetItemForPrinting();
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/fxml/barcode_print_dialog.fxml"));
            Parent root = loader.load();

            Stage dialogStage = new Stage();
            dialogStage.setTitle("Print Variant Barcode – " + targetItem.getName() + " (" + v.getDisplayLabel() + ")");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(nameField.getScene().getWindow());
            dialogStage.setResizable(false);

            Scene scene = new Scene(root);
            scene.getStylesheets().add(
                    getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);

            BarcodePrintDialogController controller = loader.getController();
            controller.setItem(targetItem, v);

            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Failed to open variant barcode print dialog", e);
            showAlert("Barcode Print Error",
                    "Could not open barcode print dialog: " + e.getMessage());
        }
    }

    @FXML
    public void handlePrintAllVariantTags() {
        if (itemVariants.isEmpty()) {
            showAlert("No Variants", "Please add variants before printing tags.");
            return;
        }
        try {
            Item targetItem = resolveTargetItemForPrinting();
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/fxml/bulk_barcode_print_dialog.fxml"));
            Parent root = loader.load();

            Stage dialogStage = new Stage();
            dialogStage.setTitle("Bulk Print Variant Tags – " + targetItem.getName());
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(nameField.getScene().getWindow());
            dialogStage.setResizable(false);

            Scene scene = new Scene(root);
            scene.getStylesheets().add(
                    getClass().getResource("/css/style.css").toExternalForm());
            dialogStage.setScene(scene);

            BulkBarcodePrintDialogController controller = loader.getController();
            controller.setVariants(targetItem, new java.util.ArrayList<>(itemVariants));

            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Failed to open bulk variant barcode print dialog", e);
            showAlert("Barcode Print Error",
                    "Could not open bulk barcode print dialog: " + e.getMessage());
        }
    }

    private boolean isInputValid() {
        if (!FeatureFlags.isPharmacy()) {
            String pr = purchaseRateField != null ? safeTrim(purchaseRateField.getText()) : "";
            String sr = sellingRateField != null ? safeTrim(sellingRateField.getText()) : "";
            String mrp = mrpField != null ? safeTrim(mrpField.getText()) : "";
            if (mrp.isEmpty() && (!sr.isEmpty() || !pr.isEmpty())) {
                mrpField.setText(!sr.isEmpty() ? sr : pr);
            }
            if (sr.isEmpty() && mrpField != null && !safeTrim(mrpField.getText()).isEmpty()) {
                sellingRateField.setText(safeTrim(mrpField.getText()));
            }
        }
        StringBuilder errmsg = new StringBuilder();
        String itemTerm = FeatureFlags.isPharmacy() ? "Medicine" : "Item";
        if (nameField.getText() == null || nameField.getText().isEmpty())
            errmsg.append(itemTerm).append(" Name is required.\n");

        if (categoryComboBox.getValue() == null)
            errmsg.append("Category is required.\n");
        if (FeatureFlags.isPharmacy() && (manufacturerField.getText() == null || manufacturerField.getText().isEmpty()))
            errmsg.append("Manufacturer is required.\n");
        if (taxComboBox.getValue() == null)
            errmsg.append("Tax Category is required.\n");

        String normalizedHsn = normalizeHsnFieldValue();
        if (!normalizedHsn.isEmpty() && !GstComplianceUtil.isValidHsn(normalizedHsn)) {
            errmsg.append("HSN Code must be a numeric 4, 6, or 8 digit code.\n");
        }

        errmsg.append(validatePricingRules(
                mrpField.getText(),
                sellingRateField.getText(),
                reorderLevelField.getText(),
                "1", // ratio is always 1 — not user-entered
                markupField.getText(),
                cessPercentField != null ? cessPercentField.getText() : "",
                purchaseRateField != null ? purchaseRateField.getText() : "",
                FeatureFlags.isPharmacy()
        ));

        if (wholesaleRateField != null && wholesaleRateField.getText() != null && !wholesaleRateField.getText().trim().isEmpty()) {
            try {
                BigDecimal wrVal = new BigDecimal(wholesaleRateField.getText().trim());
                if (wrVal.compareTo(BigDecimal.ZERO) < 0) {
                    errmsg.append("Wholesale Rate cannot be negative.\n");
                }
            } catch (NumberFormatException e) {
                errmsg.append("Wholesale Rate must be a valid number.\n");
            }
        }

        if (errmsg.length() == 0)
            return true;
        showAlert("Validation Error", errmsg.toString());
        return false;
    }

    private String normalizeHsnFieldValue() {
        return HsnMasterDAO.normalizeHsnCode(hsnCodeField != null ? hsnCodeField.getText() : null);
    }

    private String resolveEffectiveHsnForSave() {
        if (!FeatureFlags.isPharmacy()) {
            return normalizeHsnFieldValue();
        }
        MedicineHsnAutoFillUtil.HsnSuggestion suggestion = MedicineHsnAutoFillUtil.suggest(
                normalizeHsnFieldValue(),
                categoryComboBox != null && categoryComboBox.getValue() != null ? categoryComboBox.getValue().getName() : null,
                genericNameField != null ? genericNameField.getText() : null,
                nameField != null ? nameField.getText() : null);
        String currentHsn = normalizeHsnFieldValue();
        if (currentHsn.length() >= 6) {
            return currentHsn;
        }
        return suggestion.hsnCode();
    }

    private void refreshAutoSuggestedHsn(boolean allowOverwrite) {
        if (!FeatureFlags.isPharmacy()) {
            return;
        }
        if (currentItem != null) {
            return;
        }

        MedicineHsnAutoFillUtil.HsnSuggestion suggestion = MedicineHsnAutoFillUtil.suggest(
                normalizeHsnFieldValue(),
                categoryComboBox != null && categoryComboBox.getValue() != null ? categoryComboBox.getValue().getName() : null,
                genericNameField != null ? genericNameField.getText() : null,
                nameField != null ? nameField.getText() : null);
        String currentHsn = normalizeHsnFieldValue();

        boolean shouldApply = allowOverwrite
                || currentHsn.isBlank()
                || currentHsn.equals(lastAutoSuggestedHsn)
                || currentHsn.length() < 8;

        if (shouldApply && suggestion.hsnCode() != null && !suggestion.hsnCode().isBlank()) {
            setHsnFieldValue(suggestion.hsnCode());
            lastAutoSuggestedHsn = suggestion.hsnCode();
            updateHsnStatusLabel(suggestion.statusMessage(), false);
            return;
        }

        updateHsnStatusForCurrentContext();
    }

    private BigDecimal parseBigDecimal(String text, BigDecimal defaultValue) {
        if (text == null || text.trim().isEmpty()) return defaultValue;
        try {
            return new BigDecimal(text.trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }

    /**
     * In Retail mode, when Dynamic Apparel GST Slab is enabled in Store Profile,
     * automatically selects the matching lower/higher GST Tax Category based on Sale Rate.
     */
    private void autoSelectApparelTaxSlabIfApplicable(String saleRateText) {
        if (FeatureFlags.isPharmacy() || taxComboBox == null || taxComboBox.getItems() == null || taxComboBox.getItems().isEmpty()) {
            return;
        }
        if (saleRateText == null || saleRateText.trim().isEmpty()) {
            return;
        }
        com.saitech.pos.model.CompanySettings settings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        if (settings == null || !settings.isApparelGstSlabEnabled()) {
            return;
        }
        try {
            BigDecimal saleRate = new BigDecimal(saleRateText.trim());
            BigDecimal threshold = settings.getApparelSlabThreshold() != null
                    ? settings.getApparelSlabThreshold() : new BigDecimal("2500.00");
            BigDecimal targetPct = saleRate.compareTo(threshold) > 0
                    ? (settings.getApparelHigherTaxPercent() != null ? settings.getApparelHigherTaxPercent() : new BigDecimal("18.00"))
                    : (settings.getApparelLowerTaxPercent() != null ? settings.getApparelLowerTaxPercent() : new BigDecimal("5.00"));
            taxComboBox.getItems().stream()
                    .filter(t -> t.getPercentage() != null && t.getPercentage().compareTo(targetPct) == 0)
                    .findFirst()
                    .ifPresent(t -> taxComboBox.getSelectionModel().select(t));
        } catch (NumberFormatException ignored) {}
    }

    private void updateHsnStatusForCurrentContext() {
        if (!FeatureFlags.isPharmacy()) {
            if (hsnStatusLabel != null) {
                String currentHsn = normalizeHsnFieldValue();
                if (currentHsn.isBlank()) {
                    hsnStatusLabel.setText("");
                } else if (!GstComplianceUtil.isValidHsn(currentHsn)) {
                    updateHsnStatusLabel("HSN code must be 4, 6, or 8 digits if entered.", true);
                } else {
                    updateHsnStatusLabel("HSN: " + currentHsn, false);
                }
            }
            return;
        }

        String currentHsn = normalizeHsnFieldValue();
        MedicineHsnAutoFillUtil.HsnSuggestion suggestion = MedicineHsnAutoFillUtil.suggest(
                currentHsn,
                categoryComboBox != null && categoryComboBox.getValue() != null ? categoryComboBox.getValue().getName() : null,
                genericNameField != null ? genericNameField.getText() : null,
                nameField != null ? nameField.getText() : null);

        if (currentHsn.isBlank()) {
            updateHsnStatusLabel(suggestion.statusMessage(), false);
            return;
        }
        if (currentHsn.equals(lastAutoSuggestedHsn)) {
            updateHsnStatusLabel(suggestion.statusMessage(), false);
            return;
        }
        if (currentHsn.length() >= 6) {
            updateHsnStatusLabel("Manual HSN entered. Auto suggestion available: " + suggestion.hsnCode()
                    + ". Verify the chosen code against the supplier bill before saving.", false);
            return;
        }
        updateHsnStatusLabel("Current HSN is not 8-digit. Suggested HSN " + suggestion.hsnCode()
                + " will be used unless you replace it with another valid 8-digit code.", true);
    }

    private void setHsnFieldValue(String hsn) {
        String normalized = HsnMasterDAO.normalizeHsnCode(hsn);
        hsnFieldProgrammaticUpdate = true;
        try {
            if (hsnCodeField != null) {
                hsnCodeField.setText(normalized);
            }
        } finally {
            hsnFieldProgrammaticUpdate = false;
        }
    }

    static String buildManualHsnStatusMessage(String effectiveHsn) {
        String normalized = HsnMasterDAO.normalizeHsnCode(effectiveHsn);
        if (normalized.length() >= 6) {
            return "Manual HSN entered. Verify it against the vendor bill before saving.";
        }
        if (normalized.length() == 4) {
            return "Only a 4-digit HSN chapter is entered. Prefer exact 6/8-digit HSN from the vendor bill.";
        }
        return "Maintain the exact 6/8-digit HSN from the vendor bill or GST search.";
    }

    static boolean shouldWarnForManualHsn(String effectiveHsn) {
        String normalized = HsnMasterDAO.normalizeHsnCode(effectiveHsn);
        return normalized.isBlank() || normalized.length() == 4;
    }

    private void updateHsnStatusLabel(String message, boolean warning) {
        if (hsnStatusLabel == null) {
            return;
        }
        hsnStatusLabel.setText(message);
        hsnStatusLabel.setStyle(warning
                ? "-fx-font-size: 11px; -fx-text-fill: #b45309; -fx-font-weight: 600;"
                : "-fx-font-size: 11px; -fx-text-fill: #475569;");
    }

    private void setUIBusy(boolean busy) {
        if (saveProgress != null) saveProgress.setVisible(busy);
        saveButton.setDisable(busy);
        cancelButton.setDisable(busy);
        nameField.setDisable(busy);
        if (unitComboBox != null) {
            unitComboBox.setDisable(busy);
        }
        // Add more fields if necessary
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

    private void closeStage() {
        com.saitech.pos.util.EventBus.unsubscribe(com.saitech.pos.event.RemoteBarcodeInputEvent.class, remoteBarcodeInputListener);
        com.saitech.pos.service.ScannerManager.getInstance().setItemFormActive(false);
        ((Stage) nameField.getScene().getWindow()).close();
    }

    private void handleRemoteBarcodeInput(com.saitech.pos.event.RemoteBarcodeInputEvent event) {
        if (barcodeField == null || barcodeField.isDisabled() || event == null) {
            return;
        }
        barcodeField.setText(event.barcode());
        barcodeField.requestFocus();
        barcodeField.positionCaret(barcodeField.getText().length());
    }

    private BigDecimal parseRequiredPositiveRatio(String ratioText) {
        try {
            BigDecimal ratio = new BigDecimal(ratioText);
            if (ratio.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Ratio must be greater than zero.");
            }
            return ratio;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Ratio must be a valid number.");
        }
    }

    static String validatePricingRules(String mrpText, String sellingRateText, String reorderLevelText, String ratioText, String markupText, String cessText) {
        return validatePricingRules(mrpText, sellingRateText, reorderLevelText, ratioText, markupText, cessText, null, true);
    }

    static String validatePricingRules(String mrpText, String sellingRateText, String reorderLevelText,
                                       String ratioText, String markupText, String cessText,
                                       String purchaseRateText, boolean isPharmacy) {
        StringBuilder errors = new StringBuilder();
        BigDecimal mrp = null;
        BigDecimal sellingRate = null;
        BigDecimal purchaseRate = BigDecimal.ZERO;

        String trimmedPurchase = purchaseRateText != null ? purchaseRateText.trim() : "";
        if (!trimmedPurchase.isEmpty()) {
            try {
                purchaseRate = new BigDecimal(trimmedPurchase);
                if (purchaseRate.compareTo(BigDecimal.ZERO) < 0) {
                    errors.append("Purchase Rate cannot be negative.\n");
                }
            } catch (Exception e) {
                errors.append("Purchase Rate must be a valid number.\n");
            }
        }

        String trimmedMrp = mrpText != null ? mrpText.trim() : "";
        if (trimmedMrp.isEmpty()) {
            if (isPharmacy) {
                errors.append("MRP is required.\nMRP must be greater than zero.\n");
            } else {
                mrp = BigDecimal.ZERO;
            }
        } else {
            try {
                mrp = new BigDecimal(trimmedMrp);
                if (isPharmacy && mrp.compareTo(BigDecimal.ZERO) <= 0) {
                    errors.append("MRP must be greater than zero.\n");
                } else if (!isPharmacy && mrp.compareTo(BigDecimal.ZERO) < 0) {
                    errors.append("MRP cannot be negative.\n");
                }
            } catch (Exception e) {
                errors.append("MRP must be a valid number.\n");
            }
        }

        String trimmedSale = sellingRateText != null ? sellingRateText.trim() : "";
        if (trimmedSale.isEmpty()) {
            if (isPharmacy) {
                errors.append("Sale Rate is required.\nSale Rate must be greater than zero.\n");
            } else {
                sellingRate = BigDecimal.ZERO;
            }
        } else {
            try {
                sellingRate = new BigDecimal(trimmedSale);
                if (isPharmacy && sellingRate.compareTo(BigDecimal.ZERO) <= 0) {
                    errors.append("Sale Rate must be greater than zero.\n");
                } else if (!isPharmacy && sellingRate.compareTo(BigDecimal.ZERO) < 0) {
                    errors.append("Sale Rate cannot be negative.\n");
                }
            } catch (Exception e) {
                errors.append("Sale Rate must be a valid number.\n");
            }
        }

        if (!isPharmacy
                && (mrp != null && mrp.compareTo(BigDecimal.ZERO) <= 0)
                && (sellingRate != null && sellingRate.compareTo(BigDecimal.ZERO) <= 0)
                && purchaseRate.compareTo(BigDecimal.ZERO) <= 0) {
            errors.append("Enter Purchase Rate (for procurement) or Sale Rate / MRP.\n");
        }

        if (mrp != null && sellingRate != null && mrp.compareTo(BigDecimal.ZERO) > 0 && sellingRate.compareTo(BigDecimal.ZERO) > 0) {
            if (sellingRate.compareTo(mrp) > 0) {
                errors.append("Sale Rate cannot exceed MRP.\n");
            }
            // Price Safety Guard: Typo protection for extremely low sale rates when MRP is printed
            if (sellingRate.compareTo(mrp.multiply(new BigDecimal("0.5"))) < 0) {
                errors.append("Sale Rate is suspiciously low (<50% of MRP). Please verify for potential typos.\n");
            }
        }

        try {
            int reorderLevel = Integer.parseInt(reorderLevelText.trim());
            if (reorderLevel < 0) {
                errors.append("Reorder Level cannot be negative.\n");
            }
        } catch (Exception e) {
            errors.append("Reorder Level must be a valid whole number.\n");
        }

        if (markupText != null && !markupText.trim().isEmpty()) {
            try {
                if (new BigDecimal(markupText.trim()).compareTo(BigDecimal.ZERO) < 0) {
                    errors.append("Markup Percentage cannot be negative.\n");
                }
            } catch (Exception e) {
                errors.append("Markup Percentage must be a valid number.\n");
            }
        }

        if (cessText != null && !cessText.trim().isEmpty()) {
            try {
                if (new BigDecimal(cessText.trim()).compareTo(BigDecimal.ZERO) < 0) {
                    errors.append("Cess Percentage cannot be negative.\n");
                }
            } catch (Exception e) {
                errors.append("Cess Percentage must be a valid number.\n");
            }
        }

        return errors.toString();
    }
}
