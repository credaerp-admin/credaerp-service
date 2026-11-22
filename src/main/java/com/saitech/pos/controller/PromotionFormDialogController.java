package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.PromotionOffer;
import com.saitech.pos.util.AlertUtil;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;

public class PromotionFormDialogController implements Initializable {

    @FXML private Label dialogTitleLabel;
    @FXML private TextField nameField;
    @FXML private ComboBox<PromotionOffer.OfferType> offerTypeCombo;
    @FXML private ComboBox<PromotionOffer.AppliesTo> appliesToCombo;
    @FXML private VBox targetSelectionBox;
    @FXML private Label targetLabel;
    @FXML private TextField targetItemField;
    @FXML private Label selectedItemLabel;

    @FXML private TextField buyQuantityField;
    @FXML private VBox getQtyBox;
    @FXML private TextField getQuantityField;
    @FXML private VBox discountPercentBox;
    @FXML private TextField discountPercentField;

    @FXML private DatePicker startDatePicker;
    @FXML private DatePicker endDatePicker;
    @FXML private CheckBox activeCheckbox;

    private PromotionOffer offer;
    private boolean saved = false;
    private final ItemDAO itemDAO = new ItemDAO();
    private Integer selectedItemId = null;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        offerTypeCombo.getItems().setAll(PromotionOffer.OfferType.values());
        appliesToCombo.getItems().setAll(PromotionOffer.AppliesTo.values());

        offerTypeCombo.setValue(PromotionOffer.OfferType.BOGO);
        appliesToCombo.setValue(PromotionOffer.AppliesTo.SPECIFIC_ITEM);
        startDatePicker.setValue(LocalDate.now());

        offerTypeCombo.valueProperty().addListener((obs, oldVal, newVal) -> updateFieldsForOfferType(newVal));
        appliesToCombo.valueProperty().addListener((obs, oldVal, newVal) -> updateFieldsForAppliesTo(newVal));

        targetItemField.setOnAction(e -> lookupItem());
    }

    private void updateFieldsForOfferType(PromotionOffer.OfferType type) {
        if (type == null) return;
        boolean isDiscount = type == PromotionOffer.OfferType.BUY_X_GET_DISCOUNT_PERCENT || type == PromotionOffer.OfferType.FLAT_DISCOUNT;
        discountPercentBox.setVisible(isDiscount);
        discountPercentBox.setManaged(isDiscount);

        getQtyBox.setVisible(!isDiscount);
        getQtyBox.setManaged(!isDiscount);
    }

    private void updateFieldsForAppliesTo(PromotionOffer.AppliesTo appliesTo) {
        if (appliesTo == null) return;
        boolean needsTarget = appliesTo != PromotionOffer.AppliesTo.ALL_ITEMS;
        targetSelectionBox.setVisible(needsTarget);
        targetSelectionBox.setManaged(needsTarget);
        if (targetLabel != null) {
            targetLabel.setText(appliesTo == PromotionOffer.AppliesTo.CATEGORY ? "Target Category" :
                    (appliesTo == PromotionOffer.AppliesTo.BRAND ? "Target Brand" : "Target Item / Barcode *"));
        }
    }

    private void lookupItem() {
        String query = targetItemField.getText();
        if (query == null || query.isBlank()) return;
        try {
            List<Item> matches = itemDAO.searchItems(query.trim());
            if (!matches.isEmpty()) {
                Item item = matches.get(0);
                selectedItemId = item.getId();
                selectedItemLabel.setText("Selected: " + item.getName() + " (MRP: Rs. " + item.getMrp() + ")");
                selectedItemLabel.setStyle("-fx-text-fill: -t-success; -fx-font-weight: bold;");
            } else {
                selectedItemLabel.setText("No matching items found for '" + query + "'");
                selectedItemLabel.setStyle("-fx-text-fill: -t-danger;");
            }
        } catch (Exception e) {
            selectedItemLabel.setText("Error searching item: " + e.getMessage());
        }
    }

    public void setOffer(PromotionOffer offer) {
        this.offer = offer;
        if (offer != null && offer.getId() > 0) {
            dialogTitleLabel.setText("Edit Promotional Offer");
            nameField.setText(offer.getName());
            offerTypeCombo.setValue(offer.getOfferType());
            appliesToCombo.setValue(offer.getAppliesTo());
            buyQuantityField.setText(String.valueOf(offer.getBuyQuantity()));
            getQuantityField.setText(String.valueOf(offer.getGetQuantity()));
            discountPercentField.setText(offer.getDiscountPercent() != null ? offer.getDiscountPercent().toString() : "0");
            startDatePicker.setValue(offer.getStartDate());
            endDatePicker.setValue(offer.getEndDate());
            activeCheckbox.setSelected(offer.isActive());

            if (offer.getTargetIds() != null && !offer.getTargetIds().isEmpty()) {
                selectedItemId = offer.getTargetIds().get(0);
                try {
                    Item item = itemDAO.getItemById(selectedItemId);
                    if (item != null) {
                        selectedItemLabel.setText("Selected: " + item.getName());
                    }
                } catch (Exception ignored) {}
            }
        }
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

        if (offer == null) {
            offer = new PromotionOffer();
        }

        offer.setName(name.trim());
        offer.setOfferType(offerTypeCombo.getValue());
        offer.setAppliesTo(appliesToCombo.getValue());

        try {
            int buyQty = Integer.parseInt(buyQuantityField.getText().trim());
            offer.setBuyQuantity(Math.max(1, buyQty));
        } catch (Exception e) {
            offer.setBuyQuantity(1);
        }

        try {
            int getQty = Integer.parseInt(getQuantityField.getText().trim());
            offer.setGetQuantity(Math.max(0, getQty));
        } catch (Exception e) {
            offer.setGetQuantity(1);
        }

        try {
            BigDecimal disc = new BigDecimal(discountPercentField.getText().trim());
            offer.setDiscountPercent(disc);
        } catch (Exception e) {
            offer.setDiscountPercent(BigDecimal.ZERO);
        }

        offer.setStartDate(startDatePicker.getValue() != null ? startDatePicker.getValue() : LocalDate.now());
        offer.setEndDate(endDatePicker.getValue());
        offer.setActive(activeCheckbox.isSelected());

        if (selectedItemId != null && selectedItemId > 0) {
            offer.setTargetIds(new ArrayList<>(List.of(selectedItemId)));
        }

        saved = true;
        closeStage();
    }

    private void closeStage() {
        Stage stage = (Stage) nameField.getScene().getWindow();
        if (stage != null) {
            stage.close();
        }
    }
}
