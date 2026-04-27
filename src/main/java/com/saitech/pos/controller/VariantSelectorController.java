package com.saitech.pos.controller;

import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemVariant;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import lombok.Getter;

import java.math.BigDecimal;
import java.util.List;

public class VariantSelectorController {

    @FXML private Label itemNameLabel;
    @FXML private FlowPane variantContainer;

    @Getter
    private ItemVariant selectedVariant;

    @FXML
    public void initialize() {
        // Keyboard shortcuts for the dialog
    }

    public void init(Item item, List<ItemVariant> variants) {
        itemNameLabel.setText(item.getName());
        variantContainer.getChildren().clear();

        for (ItemVariant variant : variants) {
            variantContainer.getChildren().add(createVariantCard(variant));
        }
    }

    private javafx.scene.Node createVariantCard(ItemVariant variant) {
        VBox card = new VBox(8);
        card.getStyleClass().add("variant-card");
        card.setPrefWidth(160);
        card.setAlignment(javafx.geometry.Pos.CENTER);
        card.setPadding(new javafx.geometry.Insets(15));
        card.setCursor(javafx.scene.Cursor.HAND);

        Label nameLabel = new Label(variant.getVariantName());
        nameLabel.getStyleClass().add("variant-card-name");
        nameLabel.setWrapText(true);
        nameLabel.setAlignment(javafx.geometry.Pos.CENTER);

        Label skuLabel = new Label(variant.getSku() != null ? variant.getSku() : "No SKU");
        skuLabel.getStyleClass().add("variant-card-sku");

        Label priceLabel = new Label("Rs. " + variant.getSellingPrice());
        priceLabel.getStyleClass().add("variant-card-price");

        HBox stockBox = new HBox(5);
        stockBox.setAlignment(javafx.geometry.Pos.CENTER);
        Label stockValue = new Label(String.valueOf(variant.getCurrentStock()));
        stockValue.getStyleClass().add("variant-card-stock");
        
        javafx.scene.shape.Circle indicator = new javafx.scene.shape.Circle(4);
        if (variant.getCurrentStock() > 10) {
            indicator.setFill(javafx.scene.paint.Color.web("#10b981")); // success
        } else if (variant.getCurrentStock() > 0) {
            indicator.setFill(javafx.scene.paint.Color.web("#f59e0b")); // warning
        } else {
            indicator.setFill(javafx.scene.paint.Color.web("#ef4444")); // danger
        }
        stockBox.getChildren().addAll(indicator, new Label("Stock:"), stockValue);

        card.getChildren().addAll(nameLabel, skuLabel, priceLabel, stockBox);

        card.setOnMouseClicked(event -> {
            this.selectedVariant = variant;
            close();
        });

        // Add a subtle scale effect on hover
        card.setOnMouseEntered(e -> {
            card.setScaleX(1.03);
            card.setScaleY(1.03);
            card.setStyle("-fx-border-color: -t-primary; -fx-border-width: 2;");
        });
        card.setOnMouseExited(e -> {
            card.setScaleX(1.0);
            card.setScaleY(1.0);
            card.setStyle("");
        });

        return card;
    }

    @FXML
    private void handleSelect() {
        // Selection is now handled via card click in createVariantCard
    }

    @FXML
    private void handleCancel() {
        selectedVariant = null;
        close();
    }

    private void close() {
        ((Stage) variantContainer.getScene().getWindow()).close();
    }
}
