package com.saitech.pos.controller;

import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemVariant;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import lombok.Getter;

import java.util.List;

public class VariantSelectorController {

    @FXML private Label itemNameLabel;
    @FXML private Label stepLabel;
    @FXML private FlowPane variantContainer;
    @FXML private Button backButton;

    @Getter
    private ItemVariant selectedVariant;
    
    private Item currentItem;
    private List<ItemVariant> allVariants;

    @FXML
    public void initialize() {
    }

    public void init(Item item, List<ItemVariant> variants) {
        this.currentItem = item;
        this.allVariants = variants;
        itemNameLabel.setText(item.getName());
        showSizes();
    }

    private void showSizes() {
        stepLabel.setText("Step 1: Select Size");
        backButton.setVisible(false);
        variantContainer.getChildren().clear();
        
        List<String> sizes = allVariants.stream()
                .map(v -> v.getSize() != null ? v.getSize() : "N/A")
                .distinct()
                .sorted()
                .toList();

        for (String size : sizes) {
            variantContainer.getChildren().add(createStepCard(size, "Size", e -> {
                showColorsForSize(size);
            }));
        }
    }

    private void showColorsForSize(String size) {
        stepLabel.setText("Step 2: Select Color for " + size);
        backButton.setVisible(true);
        variantContainer.getChildren().clear();

        List<ItemVariant> filtered = allVariants.stream()
                .filter(v -> (v.getSize() != null ? v.getSize() : "N/A").equals(size))
                .toList();

        for (ItemVariant v : filtered) {
            String label = v.getColor() != null ? v.getColor() : "Default";
            variantContainer.getChildren().add(createVariantFinalCard(v, label));
        }
    }

    private javafx.scene.Node createStepCard(String label, String type, javafx.event.EventHandler<javafx.scene.input.MouseEvent> onAction) {
        VBox card = new VBox(5);
        card.getStyleClass().add("variant-step-card");
        card.setPrefSize(120, 80);
        card.setAlignment(javafx.geometry.Pos.CENTER);
        card.setStyle("-fx-background-color: white; -fx-border-color: #e2e8f0; -fx-border-radius: 8; -fx-background-radius: 8; -fx-cursor: hand;");
        
        Label l = new Label(label);
        l.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #1e293b;");
        
        Label t = new Label(type);
        t.setStyle("-fx-font-size: 10px; -fx-text-fill: #64748b; -fx-text-transform: uppercase;");
        
        card.getChildren().addAll(l, t);
        card.setOnMouseClicked(onAction);
        
        card.setOnMouseEntered(e -> card.setStyle("-fx-background-color: #f8fafc; -fx-border-color: -t-primary; -fx-border-radius: 8; -fx-background-radius: 8; -fx-cursor: hand;"));
        card.setOnMouseExited(e -> card.setStyle("-fx-background-color: white; -fx-border-color: #e2e8f0; -fx-border-radius: 8; -fx-background-radius: 8; -fx-cursor: hand;"));
        
        return card;
    }

    private javafx.scene.Node createVariantFinalCard(ItemVariant variant, String label) {
        VBox card = new VBox(5);
        card.setPrefSize(140, 110);
        card.setAlignment(javafx.geometry.Pos.CENTER);
        card.setStyle("-fx-background-color: white; -fx-border-color: #e2e8f0; -fx-border-radius: 8; -fx-background-radius: 8; -fx-cursor: hand;");
        card.setPadding(new javafx.geometry.Insets(10));

        Label l = new Label(label);
        l.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #1e293b;");
        
        Label p = new Label("Rs. " + variant.getSellingPrice());
        p.setStyle("-fx-font-size: 13px; -fx-text-fill: -t-primary; -fx-font-weight: bold;");
        
        Label s = new Label("Stock: " + variant.getCurrentStock());
        s.setStyle("-fx-font-size: 11px; -fx-text-fill: " + (variant.getCurrentStock() > 0 ? "#10b981" : "#ef4444") + ";");

        card.getChildren().addAll(l, p, s);
        card.setOnMouseClicked(event -> {
            this.selectedVariant = variant;
            close();
        });

        card.setOnMouseEntered(e -> card.setStyle("-fx-background-color: #f1f5f9; -fx-border-color: -t-primary; -fx-border-radius: 8; -fx-background-radius: 8; -fx-cursor: hand;"));
        card.setOnMouseExited(e -> card.setStyle("-fx-background-color: white; -fx-border-color: #e2e8f0; -fx-border-radius: 8; -fx-background-radius: 8; -fx-cursor: hand;"));

        return card;
    }

    @FXML
    private void handleBack() {
        showSizes();
    }

    @FXML
    private void handleSelect() {
        // Option to add directly? Current cards handle selection on click
    }

    @FXML
    private void handleCancel() {
        close();
    }

    private void close() {
        ((Stage) variantContainer.getScene().getWindow()).close();
    }
}
