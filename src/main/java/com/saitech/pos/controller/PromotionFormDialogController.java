package com.saitech.pos.controller;

import com.saitech.pos.dao.BrandDAO;
import com.saitech.pos.dao.CategoryDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.Brand;
import com.saitech.pos.model.Category;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.PromotionOffer;
import com.saitech.pos.util.AlertUtil;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class PromotionFormDialogController implements Initializable {

    @FXML private Label dialogTitleLabel;
    @FXML private TextField nameField;
    @FXML private TextField descriptionField;
    @FXML private ComboBox<PromotionOffer.OfferType> offerTypeCombo;
    @FXML private ComboBox<PromotionOffer.AppliesTo> appliesToCombo;

    @FXML private VBox targetSelectionBox;
    @FXML private Label targetLabel;
    @FXML private TextField targetSearchField;
    @FXML private ComboBox<CatalogChoice> targetCatalogCombo;
    @FXML private Label selectedTargetsHintLabel;
    @FXML private FlowPane selectedTargetsPane;

    @FXML private VBox buyQtyBox;
    @FXML private Label buyQtyLabel;
    @FXML private TextField buyQuantityField;
    @FXML private VBox getQtyBox;
    @FXML private TextField getQuantityField;
    @FXML private VBox discountPercentBox;
    @FXML private TextField discountPercentField;
    @FXML private VBox flatDiscountBox;
    @FXML private TextField flatDiscountAmountField;
    @FXML private TextField minBillAmountField;
    @FXML private TextField priorityField;
    @FXML private CheckBox stackableCheckbox;

    @FXML private DatePicker startDatePicker;
    @FXML private DatePicker endDatePicker;
    @FXML private TextField startTimeField;
    @FXML private TextField endTimeField;
    @FXML private CheckBox monCheck, tueCheck, wedCheck, thuCheck, friCheck, satCheck, sunCheck;
    @FXML private CheckBox activeCheckbox;

    private PromotionOffer offer;
    private boolean saved = false;
    private final ItemDAO itemDAO = new ItemDAO();
    private final CategoryDAO categoryDAO = new CategoryDAO();
    private final BrandDAO brandDAO = new BrandDAO();

    private final Map<Integer, String> selectedTargets = new LinkedHashMap<>();

    private record CatalogChoice(int id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        offerTypeCombo.getItems().setAll(PromotionOffer.OfferType.values());
        appliesToCombo.getItems().setAll(PromotionOffer.AppliesTo.values());

        offerTypeCombo.setValue(PromotionOffer.OfferType.BOGO);
        appliesToCombo.setValue(PromotionOffer.AppliesTo.SPECIFIC_ITEM);
        startDatePicker.setValue(LocalDate.now());
        minBillAmountField.setText("0");
        priorityField.setText("0");

        offerTypeCombo.valueProperty().addListener((obs, oldVal, newVal) -> updateFieldsForOfferType(newVal));
        appliesToCombo.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (oldVal != newVal) {
                selectedTargets.clear();
                renderSelectedTargets();
            }
            updateFieldsForAppliesTo(newVal);
        });

        targetSearchField.setOnAction(e -> handleAddTarget());
        updateFieldsForOfferType(offerTypeCombo.getValue());
        updateFieldsForAppliesTo(appliesToCombo.getValue());
    }

    private void updateFieldsForOfferType(PromotionOffer.OfferType type) {
        if (type == null) return;
        boolean isBogo = type == PromotionOffer.OfferType.BOGO;
        boolean isFreeY = type == PromotionOffer.OfferType.BUY_X_GET_Y_FREE;
        boolean isPct = type == PromotionOffer.OfferType.BUY_X_GET_DISCOUNT_PERCENT;
        boolean isFlat = type == PromotionOffer.OfferType.FLAT_DISCOUNT;

        setBoxVisible(buyQtyBox, !isBogo);
        if (buyQtyLabel != null) {
            buyQtyLabel.setText(isFlat ? "Buy Quantity (1 = every pack / bill threshold)" : "Buy Quantity (Required Packs)");
        }
        setBoxVisible(getQtyBox, isFreeY);
        setBoxVisible(discountPercentBox, isPct);
        setBoxVisible(flatDiscountBox, isFlat);
    }

    private void setBoxVisible(VBox box, boolean visible) {
        if (box != null) {
            box.setVisible(visible);
            box.setManaged(visible);
        }
    }

    private void updateFieldsForAppliesTo(PromotionOffer.AppliesTo appliesTo) {
        if (appliesTo == null) return;
        boolean needsTarget = appliesTo != PromotionOffer.AppliesTo.ALL_ITEMS;
        targetSelectionBox.setVisible(needsTarget);
        targetSelectionBox.setManaged(needsTarget);
        if (!needsTarget) {
            selectedTargets.clear();
            renderSelectedTargets();
            return;
        }

        boolean isCategory = appliesTo == PromotionOffer.AppliesTo.CATEGORY;
        boolean isBrand = appliesTo == PromotionOffer.AppliesTo.BRAND;
        boolean useCombo = isCategory || isBrand;

        targetSearchField.setVisible(!useCombo);
        targetSearchField.setManaged(!useCombo);
        targetCatalogCombo.setVisible(useCombo);
        targetCatalogCombo.setManaged(useCombo);

        if (isCategory) {
            targetLabel.setText("Target Categories *");
            loadCategoryChoices();
        } else if (isBrand) {
            targetLabel.setText("Target Brands *");
            loadBrandChoices();
        } else if (appliesTo == PromotionOffer.AppliesTo.CUSTOM_ITEMS) {
            targetLabel.setText("Target Items (Multi-Select Basket) *");
        } else {
            targetLabel.setText("Target Item / Barcode *");
        }
        renderSelectedTargets();
    }

    private void loadCategoryChoices() {
        List<CatalogChoice> choices = new ArrayList<>();
        try {
            for (Category c : categoryDAO.getAll()) {
                choices.add(new CatalogChoice(c.getId(), c.getName()));
            }
        } catch (Exception ignored) {}
        targetCatalogCombo.getItems().setAll(choices);
        if (!choices.isEmpty()) targetCatalogCombo.getSelectionModel().selectFirst();
    }

    private void loadBrandChoices() {
        List<CatalogChoice> choices = new ArrayList<>();
        try {
            for (Brand b : brandDAO.getAll()) {
                choices.add(new CatalogChoice(b.getId(), b.getName()));
            }
        } catch (Exception ignored) {}
        targetCatalogCombo.getItems().setAll(choices);
        if (!choices.isEmpty()) targetCatalogCombo.getSelectionModel().selectFirst();
    }

    @FXML
    private void handleAddTarget() {
        PromotionOffer.AppliesTo scope = appliesToCombo.getValue();
        if (scope == null || scope == PromotionOffer.AppliesTo.ALL_ITEMS) return;

        if (scope == PromotionOffer.AppliesTo.CATEGORY || scope == PromotionOffer.AppliesTo.BRAND) {
            CatalogChoice selected = targetCatalogCombo.getValue();
            if (selected != null && selected.id() > 0) {
                selectedTargets.put(selected.id(), selected.label());
                renderSelectedTargets();
            }
            return;
        }

        String query = targetSearchField.getText();
        if (query == null || query.isBlank()) return;
        try {
            List<Item> matches = itemDAO.searchItems(query.trim());
            if (!matches.isEmpty()) {
                Item item = matches.get(0);
                if (scope == PromotionOffer.AppliesTo.SPECIFIC_ITEM) {
                    selectedTargets.clear();
                }
                selectedTargets.put(item.getId(), item.getName());
                targetSearchField.clear();
                renderSelectedTargets();
            } else {
                selectedTargetsHintLabel.setText("No matching items found for '" + query + "'");
                selectedTargetsHintLabel.setStyle("-fx-text-fill: -t-danger; -fx-font-size: 11px;");
            }
        } catch (Exception e) {
            selectedTargetsHintLabel.setText("Error searching item: " + e.getMessage());
            selectedTargetsHintLabel.setStyle("-fx-text-fill: -t-danger; -fx-font-size: 11px;");
        }
    }

    private void renderSelectedTargets() {
        if (selectedTargetsPane == null || selectedTargetsHintLabel == null) return;
        selectedTargetsPane.getChildren().clear();
        if (selectedTargets.isEmpty()) {
            selectedTargetsHintLabel.setText("No target selected");
            selectedTargetsHintLabel.setStyle("-fx-text-fill: -color-text-muted; -fx-font-size: 11px;");
            return;
        }
        selectedTargetsHintLabel.setText(selectedTargets.size() + " target(s) selected");
        selectedTargetsHintLabel.setStyle("-fx-text-fill: -t-success; -fx-font-weight: bold; -fx-font-size: 11px;");

        for (Map.Entry<Integer, String> entry : selectedTargets.entrySet()) {
            HBox chip = new HBox(4);
            chip.setStyle("-fx-background-color: #e0f2fe; -fx-border-color: #7dd3fc; -fx-border-radius: 12; -fx-background-radius: 12; -fx-padding: 2 8; -fx-alignment: CENTER;");
            Label lbl = new Label(entry.getValue());
            lbl.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #0369a1;");
            Button removeBtn = new Button("×");
            removeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #dc2626; -fx-font-weight: bold; -fx-padding: 0 2; -fx-cursor: hand;");
            Integer targetId = entry.getKey();
            removeBtn.setOnAction(e -> {
                selectedTargets.remove(targetId);
                renderSelectedTargets();
            });
            chip.getChildren().addAll(lbl, removeBtn);
            selectedTargetsPane.getChildren().add(chip);
        }
    }

    public void setOffer(PromotionOffer offer) {
        this.offer = offer;
        if (offer == null) return;

        if (offer.getId() > 0) {
            dialogTitleLabel.setText("Edit Promotional Offer");
        }
        nameField.setText(offer.getName());
        if (descriptionField != null) {
            descriptionField.setText(offer.getDescription() != null ? offer.getDescription() : "");
        }
        offerTypeCombo.setValue(offer.getOfferType());
        appliesToCombo.setValue(offer.getAppliesTo());
        buyQuantityField.setText(String.valueOf(offer.getBuyQuantity()));
        getQuantityField.setText(String.valueOf(offer.getGetQuantity()));
        discountPercentField.setText(offer.getDiscountPercent() != null ? offer.getDiscountPercent().toPlainString() : "0");
        flatDiscountAmountField.setText(offer.getFlatDiscountAmount() != null ? offer.getFlatDiscountAmount().toPlainString() : "0");
        minBillAmountField.setText(offer.getMinBillAmount() != null ? offer.getMinBillAmount().toPlainString() : "0");
        priorityField.setText(String.valueOf(offer.getPriority()));
        stackableCheckbox.setSelected(offer.isStackable());
        startDatePicker.setValue(offer.getStartDate());
        endDatePicker.setValue(offer.getEndDate());
        DateTimeFormatter tf = DateTimeFormatter.ofPattern("HH:mm");
        startTimeField.setText(offer.getStartTime() != null ? offer.getStartTime().format(tf) : "");
        endTimeField.setText(offer.getEndTime() != null ? offer.getEndTime().format(tf) : "");
        applyApplicableDaysToCheckboxes(offer.getApplicableDays());
        activeCheckbox.setSelected(offer.isActive());

        selectedTargets.clear();
        populateTargetsForEdit(offer);
        renderSelectedTargets();
    }

    private void populateTargetsForEdit(PromotionOffer offer) {
        if (offer.getAppliesTo() == PromotionOffer.AppliesTo.ALL_ITEMS || offer.getTargetIds() == null) return;
        for (Integer id : offer.getTargetIds()) {
            if (id == null || id <= 0) continue;
            String name = "#" + id;
            try {
                switch (offer.getAppliesTo()) {
                    case CATEGORY -> {
                        for (Category c : categoryDAO.getAll()) {
                            if (c.getId() == id) { name = c.getName(); break; }
                        }
                    }
                    case BRAND -> {
                        for (Brand b : brandDAO.getAll()) {
                            if (b.getId() == id) { name = b.getName(); break; }
                        }
                    }
                    default -> {
                        Item item = itemDAO.getItemById(id);
                        if (item != null) name = item.getName();
                    }
                }
            } catch (Exception ignored) {}
            selectedTargets.put(id, name);
        }
    }

    private void applyApplicableDaysToCheckboxes(String days) {
        boolean all = days == null || days.isBlank() || "ALL".equalsIgnoreCase(days);
        String upper = days != null ? days.toUpperCase() : "ALL";
        monCheck.setSelected(all || upper.contains("MON"));
        tueCheck.setSelected(all || upper.contains("TUE"));
        wedCheck.setSelected(all || upper.contains("WED"));
        thuCheck.setSelected(all || upper.contains("THU"));
        friCheck.setSelected(all || upper.contains("FRI"));
        satCheck.setSelected(all || upper.contains("SAT"));
        sunCheck.setSelected(all || upper.contains("SUN"));
    }

    private String readApplicableDays() {
        List<String> days = new ArrayList<>();
        if (monCheck.isSelected()) days.add("MON");
        if (tueCheck.isSelected()) days.add("TUE");
        if (wedCheck.isSelected()) days.add("WED");
        if (thuCheck.isSelected()) days.add("THU");
        if (friCheck.isSelected()) days.add("FRI");
        if (satCheck.isSelected()) days.add("SAT");
        if (sunCheck.isSelected()) days.add("SUN");
        if (days.size() == 7 || days.isEmpty()) return "ALL";
        return String.join(",", days);
    }

    public boolean isSaved() {
        return saved;
    }

    public PromotionOffer getOffer() {
        return offer;
    }

    @FXML
    private void handleCancel() {
        closeStage();
    }

    @FXML
    private void handleSave() {
        String name = nameField.getText();
        if (name == null || name.isBlank()) {
            AlertUtil.showWarning("Validation Error", "Offer name is required.");
            return;
        }

        PromotionOffer.OfferType type = offerTypeCombo.getValue();
        PromotionOffer.AppliesTo scope = appliesToCombo.getValue();
        if (scope != PromotionOffer.AppliesTo.ALL_ITEMS && selectedTargets.isEmpty()) {
            AlertUtil.showWarning("Validation Error", "Please select at least one target for scope: " + scope.getDisplayName());
            return;
        }

        BigDecimal discPct = parseDecimalOrZero(discountPercentField.getText());
        BigDecimal flatAmt = parseDecimalOrZero(flatDiscountAmountField.getText());
        BigDecimal minBill = parseDecimalOrZero(minBillAmountField.getText());

        if (type == PromotionOffer.OfferType.BUY_X_GET_DISCOUNT_PERCENT
                && (discPct.compareTo(BigDecimal.ZERO) <= 0 || discPct.compareTo(new BigDecimal("100")) > 0)) {
            AlertUtil.showWarning("Validation Error", "Discount percentage must be between 0.01 and 100.");
            return;
        }
        if (type == PromotionOffer.OfferType.FLAT_DISCOUNT && flatAmt.compareTo(BigDecimal.ZERO) <= 0) {
            AlertUtil.showWarning("Validation Error", "Flat discount amount (Rs.) must be greater than 0.");
            return;
        }

        LocalTime startTime = parseOptionalTime(startTimeField.getText(), "Start Time");
        if (startTimeField.getText() != null && !startTimeField.getText().isBlank() && startTime == null) return;
        LocalTime endTime = parseOptionalTime(endTimeField.getText(), "End Time");
        if (endTimeField.getText() != null && !endTimeField.getText().isBlank() && endTime == null) return;

        if (offer == null) {
            offer = new PromotionOffer();
        }

        offer.setName(name.trim());
        offer.setDescription(descriptionField.getText() != null ? descriptionField.getText().trim() : null);
        offer.setOfferType(type);
        offer.setAppliesTo(scope);
        offer.setBuyQuantity(type == PromotionOffer.OfferType.BOGO ? 1 : Math.max(1, parseIntOrDefault(buyQuantityField.getText(), 1)));
        offer.setGetQuantity(type == PromotionOffer.OfferType.BOGO ? 1 : (type == PromotionOffer.OfferType.BUY_X_GET_Y_FREE ? Math.max(1, parseIntOrDefault(getQuantityField.getText(), 1)) : 0));
        offer.setDiscountPercent(type == PromotionOffer.OfferType.BUY_X_GET_DISCOUNT_PERCENT ? discPct : BigDecimal.ZERO);
        offer.setFlatDiscountAmount(type == PromotionOffer.OfferType.FLAT_DISCOUNT ? flatAmt : BigDecimal.ZERO);
        offer.setMinBillAmount(minBill.max(BigDecimal.ZERO));
        offer.setPriority(parseIntOrDefault(priorityField.getText(), 0));
        offer.setStackable(stackableCheckbox.isSelected());
        offer.setStartDate(startDatePicker.getValue() != null ? startDatePicker.getValue() : LocalDate.now());
        offer.setEndDate(endDatePicker.getValue());
        offer.setStartTime(startTime);
        offer.setEndTime(endTime);
        offer.setApplicableDays(readApplicableDays());
        offer.setActive(activeCheckbox.isSelected());

        if (scope == PromotionOffer.AppliesTo.ALL_ITEMS) {
            offer.setTargetIds(new ArrayList<>());
        } else {
            offer.setTargetIds(new ArrayList<>(selectedTargets.keySet()));
        }

        saved = true;
        closeStage();
    }

    private LocalTime parseOptionalTime(String text, String label) {
        if (text == null || text.isBlank()) return null;
        try {
            return LocalTime.parse(text.trim(), DateTimeFormatter.ofPattern("H:mm"));
        } catch (Exception e) {
            AlertUtil.showWarning("Validation Error", label + " must be in HH:mm format (e.g. 16:00).");
            return null;
        }
    }

    private int parseIntOrDefault(String text, int def) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception e) {
            return def;
        }
    }

    private BigDecimal parseDecimalOrZero(String text) {
        try {
            if (text == null || text.isBlank()) return BigDecimal.ZERO;
            BigDecimal val = new BigDecimal(text.trim());
            return val.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : val;
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    private void closeStage() {
        Stage stage = (Stage) nameField.getScene().getWindow();
        if (stage != null) {
            stage.close();
        }
    }
}
