package com.saitech.pos.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.saitech.pos.dao.BrandDAO;
import com.saitech.pos.dao.CategoryDAO;
import com.saitech.pos.dao.ManufacturerDAO;
import com.saitech.pos.dao.ScheduleDAO;
import com.saitech.pos.dao.TaxDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.dao.MedicineMasterDAO;
import com.saitech.pos.model.Brand;
import com.saitech.pos.model.Category;
import com.saitech.pos.model.Manufacturer;
import com.saitech.pos.model.MedicineMaster;
import com.saitech.pos.model.Schedule;
import com.saitech.pos.model.Tax;
import com.saitech.pos.model.Item;
import com.saitech.pos.dao.HsnMasterDAO;
import com.saitech.pos.dao.HsnMasterDAO.HsnCode;
import javafx.collections.FXCollections;
import lombok.Getter;
import org.controlsfx.control.textfield.AutoCompletionBinding;
import org.controlsfx.control.textfield.TextFields;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.StringConverter;

import java.math.BigDecimal;
import java.util.List;

public class ItemFormController {
    private static final Logger logger = LoggerFactory.getLogger(ItemFormController.class);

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
    private TextField genericNameField;
    @FXML
    private ComboBox<Category> categoryComboBox;
    @FXML
    private TextField manufacturerField;
    @FXML
    private TextField brandField;
    @FXML
    private TextField mrpField;
    @FXML
    private TextField sellingRateField;
    @FXML
    private TextField reorderLevelField;
    @FXML
    private ComboBox<Tax> taxComboBox;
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
    private TextArea noteField;

    private ItemDAO itemDAO = new ItemDAO();
    private CategoryDAO categoryDAO = new CategoryDAO();
    private ManufacturerDAO manufacturerDAO = new ManufacturerDAO();
    private BrandDAO brandDAO = new BrandDAO();
    private ScheduleDAO scheduleDAO = new ScheduleDAO();
    private TaxDAO taxDAO = new TaxDAO();
    private MedicineMasterDAO medicineMasterDAO = new MedicineMasterDAO();
    private HsnMasterDAO hsnMasterDAO = new HsnMasterDAO();

    private Item currentItem;
    @Getter
    private boolean saveClicked = false;

    @FXML
    public void initialize() {
        setupComboBoxes();
        setupAutocomplete();
        setupInputListeners();
        if (ratioField != null && (ratioField.getText() == null || ratioField.getText().trim().isEmpty())) {
            ratioField.setText("1");
        }
        updateHsnStatusLabel("Maintain the exact 6/8-digit HSN from the vendor bill or GST search.", false);
    }

    private void setupInputListeners() {
        // Requirement: MRP should reflect in Sale Price automatically, but remain editable.
        mrpField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null && !newVal.trim().isEmpty()) {
                // Only auto-update if selling price is empty or same as old MRP 
                // (to avoid overwriting intentional manual overrides)
                String currentSalePrice = sellingRateField.getText().trim();
                if (currentSalePrice.isEmpty() || currentSalePrice.equals(oldVal != null ? oldVal.trim() : "")) {
                    sellingRateField.setText(newVal.trim());
                }
            }
        });

        if (hsnCodeField != null) {
            hsnCodeField.setPromptText("Search 4/6/8-digit HSN or description");
            hsnCodeField.setTooltip(new Tooltip("Use the medicine HSN from supplier invoice, pack print, or GST Search HSN."));
            hsnCodeField.textProperty().addListener((obs, oldVal, newVal) ->
                    updateHsnStatusLabel(buildManualHsnStatusMessage(HsnMasterDAO.normalizeHsnCode(newVal)),
                            shouldWarnForManualHsn(HsnMasterDAO.normalizeHsnCode(newVal))));
        }
    }

    private void setupAutocomplete() {
        // Converter to make generic fields display well in suggestion menus but 
        // return correct string when selected
        StringConverter<MedicineMaster> nameConverter = new StringConverter<MedicineMaster>() {
            @Override
            public String toString(MedicineMaster mm) {
                return mm == null ? "" : mm.getBrandName();
            }
            @Override
            public MedicineMaster fromString(String string) { return null; }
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
            populateFromMaster(selected);
            if (selected != null) {
                genericNameField.setText(selected.getGenericName());
            }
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
            populateFromMaster(selected);
            if (selected != null) {
                nameField.setText(selected.getBrandName());
            }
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
        
        // Auto-fill fields (overwrites existing values to allow correction of mistakes)
        if (mm.getBrandName() != null && !mm.getBrandName().isEmpty()) {
            nameField.setText(mm.getBrandName());
        }
        if (mm.getGenericName() != null && !mm.getGenericName().isEmpty()) {
            genericNameField.setText(mm.getGenericName());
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
            // Automatically check RX Required for Schedule H/X
            rxRequiredCheckBox.setSelected(mm.getDrugSchedule().toUpperCase().contains("H") || 
                                           mm.getDrugSchedule().toUpperCase().contains("X"));
        }
        
        // Match manufacturer
        if (mm.getManufacturerName() != null && !mm.getManufacturerName().isEmpty()) {
            manufacturerField.setText(mm.getManufacturerName().toUpperCase());
        }
        
        // Match brand
        if (mm.getBrandName() != null && !mm.getBrandName().isEmpty()) {
            brandField.setText(mm.getBrandName().toUpperCase());
        }
    }

    private void setupComboBoxes() {
        // Run master lookups in background to keep UI fluid
        javafx.concurrent.Task<Void> loadTask = new javafx.concurrent.Task<>() {
            private List<Category> categories;
            private List<Tax> taxes;
            private List<Schedule> schedules;

            @Override
            protected Void call() throws Exception {
                categories = categoryDAO.getAll();
                taxes = taxDAO.getAll();
                schedules = scheduleDAO.getAll();
                return null;
            }

            @Override
            protected void succeeded() {
                categoryComboBox.setItems(FXCollections.observableArrayList(categories));
                taxComboBox.setItems(FXCollections.observableArrayList(taxes));
                scheduleComboBox.setItems(FXCollections.observableArrayList(schedules));
                
                // Re-select current item values if we're in edit mode and loading finished after setItem
                if (currentItem != null) {
                    selectCurrentItemValues();
                }
            }
        };

        categoryComboBox.setConverter(new StringConverter<Category>() {
            @Override public String toString(Category c) { return c == null ? "" : c.getName(); }
            @Override public Category fromString(String string) { return null; }
        });

        taxComboBox.setConverter(new StringConverter<Tax>() {
            @Override public String toString(Tax t) { return t == null ? "" : t.getName() + " (" + t.getPercentage() + "%)"; }
            @Override public Tax fromString(String string) { return null; }
        });

        scheduleComboBox.setConverter(new StringConverter<Schedule>() {
            @Override public String toString(Schedule s) { return s == null ? "" : s.getName() + " - " + (s.getDescription() != null ? s.getDescription() : ""); }
            @Override public Schedule fromString(String string) { return null; }
        });

        AppExecutor.runTask(loadTask);
    }

    private void selectCurrentItemValues() {
        if (currentItem == null) return;
        
        for (Category c : categoryComboBox.getItems()) {
            if (c.getId() == currentItem.getCategoryId()) {
                categoryComboBox.getSelectionModel().select(c);
                break;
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
    }

    public void setItem(Item item) {
        this.currentItem = item;
        if (item != null) {
            titleLabel.setText("Edit Medicine Details");
            nameField.setText(item.getName());
            hsnCodeField.setText(item.getHsnCode());
            barcodeField.setText(item.getBarcode());
            genericNameField.setText(item.getGenericName());
            mrpField.setText(item.getMrp() != null ? item.getMrp().toString() : "");
            sellingRateField.setText(item.getSellingRate() != null ? item.getSellingRate().toString() : "");
            reorderLevelField.setText(String.valueOf(item.getReorderLevel()));
            rxRequiredCheckBox.setSelected(item.isPrescriptionRequired());
            ratioField.setText(item.getRatio() != null ? item.getRatio().toString() : "");
            looseSaleCheckBox.setSelected(item.isLooseSale());
            netContentField.setText(item.getNetContent() != null ? item.getNetContent() : "");
            markupField.setText(item.getMarkupPercentage() != null ? item.getMarkupPercentage().toString() : "");
            noteField.setText(item.getNote() != null ? item.getNote() : "");
            manufacturerField.setText(item.getManufacturerName());
            brandField.setText(item.getBrandName());

            // Selection is now handled in selectCurrentItemValues() which is called after setItem and after async load
            selectCurrentItemValues();
        } else {
            titleLabel.setText("Add New Medicine");
            hsnCodeField.clear();
        }
    }

    @FXML
    private void handleGenerateBarcode() {
        // Generate a 12-digit random numeric barcode for internal use
        java.util.Random random = new java.util.Random();
        StringBuilder sb = new StringBuilder("890"); // India prefix or custom prefix
        for (int i = 0; i < 9; i++) {
            sb.append(random.nextInt(10));
        }
        barcodeField.setText(sb.toString());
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
    public void handleSave() {
        if (isInputValid()) {
            // Disable UI to prevent duplicate clicks
            saveButton.setDisable(true);
            cancelButton.setDisable(true);
            saveProgress.setVisible(true);

            if (currentItem == null) {
                currentItem = new Item();
            }

            // Populate currentItem from fields
            currentItem.setName(nameField.getText().toUpperCase());
            currentItem.setHsnCode(normalizeHsnFieldValue());
            currentItem.setBarcode(barcodeField.getText());
            currentItem.setGenericName(genericNameField.getText());
            currentItem.setMrp(new BigDecimal(mrpField.getText()));
            currentItem.setSellingRate(new BigDecimal(sellingRateField.getText()));
            currentItem.setPurchaseRate(BigDecimal.ZERO);
            currentItem.setReorderLevel(Integer.parseInt(reorderLevelField.getText()));
            currentItem.setPrescriptionRequired(rxRequiredCheckBox.isSelected());
            currentItem.setLooseSale(looseSaleCheckBox.isSelected());
            currentItem.setNetContent(netContentField.getText().trim());
            currentItem.setNote(noteField.getText().trim());
            currentItem.setRatio(parseRequiredPositiveRatio(ratioField.getText().trim()));
            try { currentItem.setMarkupPercentage(new BigDecimal(markupField.getText().trim())); } catch (Exception e) { currentItem.setMarkupPercentage(null); }

            Schedule schedule = scheduleComboBox.getValue();
            if (schedule != null) {
                currentItem.setDrugScheduleId(schedule.getId());
                currentItem.setDrugScheduleName(schedule.getName());
            }
            currentItem.setActive(true);

            Category category = categoryComboBox.getValue();
            if (category != null) {
                currentItem.setCategoryId(category.getId());
                currentItem.setCategoryName(category.getName());
            }

            final Item itemToSave = currentItem;
            final String manufacturerName = manufacturerField.getText().trim().toUpperCase();
            final String brandName = brandField.getText().trim().toUpperCase();
            final Tax selectedTax = taxComboBox.getValue();
            if (selectedTax != null) {
                itemToSave.setTaxId(selectedTax.getId());
                itemToSave.setTaxName(selectedTax.getName());
                itemToSave.setTaxPercentage(selectedTax.getPercentage());
            }

            // Background task for database operations
            javafx.concurrent.Task<Boolean> saveTask = new javafx.concurrent.Task<>() {
                @Override
                protected Boolean call() throws Exception {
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

                    return itemDAO.saveItem(itemToSave);
                }
            };

            saveTask.setOnSucceeded(e -> {
                saveProgress.setVisible(false);
                if (saveTask.getValue()) {
                    saveClicked = true;
                    closeStage();
                } else {
                    saveButton.setDisable(false);
                    cancelButton.setDisable(false);
                    showAlert("Error", "Could not save medicine record. Check database logs.");
                }
            });

            saveTask.setOnFailed(e -> {
                saveProgress.setVisible(false);
                saveButton.setDisable(false);
                cancelButton.setDisable(false);
                logger.error("Error saving medicine record", saveTask.getException());
                showAlert("Error", "An unexpected error occurred: " + saveTask.getException().getMessage());
            });

            AppExecutor.runTask(saveTask);
        }
    }

    @FXML
    public void handleCancel() {
        closeStage();
    }

    private boolean isInputValid() {
        StringBuilder errmsg = new StringBuilder();
        if (nameField.getText() == null || nameField.getText().isEmpty())
            errmsg.append("Medicine Name is required.\n");

        if (categoryComboBox.getValue() == null)
            errmsg.append("Category is required.\n");
        if (manufacturerField.getText() == null || manufacturerField.getText().isEmpty())
            errmsg.append("Manufacturer is required.\n");
        if (taxComboBox.getValue() == null)
            errmsg.append("Tax Category is required.\n");
        if (mrpField.getText() == null || mrpField.getText().isEmpty())
            errmsg.append("MRP is required.\n");
        if (sellingRateField.getText() == null || sellingRateField.getText().isEmpty())
            errmsg.append("Sale Rate is required.\n");

        String normalizedHsn = normalizeHsnFieldValue();
        if (!normalizedHsn.isEmpty() && !HsnMasterDAO.isReportableHsnCode(normalizedHsn)) {
            errmsg.append("HSN Code must be a numeric 4, 6, or 8 digit code.\n");
        }

        errmsg.append(validatePricingRules(
                mrpField.getText(),
                sellingRateField.getText(),
                reorderLevelField.getText(),
                ratioField.getText(),
                markupField.getText()
        ));

        if (errmsg.length() == 0)
            return true;
        showAlert("Validation Error", errmsg.toString());
        return false;
    }

    private String normalizeHsnFieldValue() {
        return HsnMasterDAO.normalizeHsnCode(hsnCodeField != null ? hsnCodeField.getText() : null);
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
        ((Stage) nameField.getScene().getWindow()).close();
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

    static String validatePricingRules(String mrpText, String sellingRateText, String reorderLevelText, String ratioText, String markupText) {
        StringBuilder errors = new StringBuilder();
        BigDecimal mrp = null;
        BigDecimal sellingRate = null;

        try {
            mrp = new BigDecimal(mrpText.trim());
            if (mrp.compareTo(BigDecimal.ZERO) <= 0) {
                errors.append("MRP must be greater than zero.\n");
            }
        } catch (Exception e) {
            errors.append("MRP must be a valid number.\n");
        }

        try {
            sellingRate = new BigDecimal(sellingRateText.trim());
            if (sellingRate.compareTo(BigDecimal.ZERO) <= 0) {
                errors.append("Sale Rate must be greater than zero.\n");
            }
        } catch (Exception e) {
            errors.append("Sale Rate must be a valid number.\n");
        }

        if (mrp != null && sellingRate != null && sellingRate.compareTo(mrp) > 0) {
            errors.append("Sale Rate cannot exceed MRP.\n");
        }
        
        // Price Safety Guard: Typo protection for extremely low sale rates
        if (mrp != null && sellingRate != null && sellingRate.compareTo(mrp.multiply(new BigDecimal("0.5"))) < 0) {
            errors.append("Sale Rate is suspiciously low (<50% of MRP). Please verify for potential typos.\n");
        }

        try {
            int reorderLevel = Integer.parseInt(reorderLevelText.trim());
            if (reorderLevel < 0) {
                errors.append("Reorder Level cannot be negative.\n");
            }
        } catch (Exception e) {
            errors.append("Reorder Level must be a valid whole number.\n");
        }

        if (ratioText == null || ratioText.trim().isEmpty()) {
            errors.append("Ratio is required.\n");
        } else {
            try {
                if (new BigDecimal(ratioText.trim()).compareTo(BigDecimal.ZERO) <= 0) {
                    errors.append("Ratio must be greater than zero.\n");
                }
            } catch (Exception e) {
                errors.append("Ratio must be a valid number.\n");
            }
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

        return errors.toString();
    }
}
