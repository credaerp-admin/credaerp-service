package com.saitech.pos.controller;

import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemVariant;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import lombok.Getter;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class VariantSelectorController {

    @FXML private Label itemNameLabel;
    @FXML private Label stepLabel;
    @FXML private FlowPane variantContainer;
    @FXML private Button backButton;

    // Bulk Size-Run FXML controls
    @FXML private ToggleButton singleSelectToggle;
    @FXML private ToggleButton sizeRunToggle;
    @FXML private ScrollPane stepPickerPane;
    @FXML private VBox bulkSizeRunPane;
    @FXML private TableView<SizeRunRow> sizeRunTable;
    @FXML private TableColumn<SizeRunRow, String> bulkColorCol;
    @FXML private TableColumn<SizeRunRow, String> bulkSizeCol;
    @FXML private TableColumn<SizeRunRow, String> bulkSkuCol;
    @FXML private TableColumn<SizeRunRow, Integer> bulkStockCol;
    @FXML private TableColumn<SizeRunRow, String> bulkPriceCol;
    @FXML private TableColumn<SizeRunRow, String> bulkMrpCol;
    @FXML private TableColumn<SizeRunRow, Integer> bulkQtyCol;
    @FXML private Label totalBulkPiecesLabel;
    @FXML private Button primaryActionBtn;

    public record BulkVariantSelection(int quantity, BigDecimal purchaseRate, BigDecimal mrp) {}

    @Getter
    private ItemVariant selectedVariant;

    @Getter
    private final Map<ItemVariant, Integer> selectedVariantQuantities = new LinkedHashMap<>();

    @Getter
    private final Map<ItemVariant, BulkVariantSelection> selectedPurchaseVariants = new LinkedHashMap<>();

    private Item currentItem;
    private List<ItemVariant> allVariants;
    private boolean purchaseMode = false;
    private BigDecimal defaultCostRate = BigDecimal.ZERO;
    private BigDecimal defaultMrp = BigDecimal.ZERO;
    private final ObservableList<SizeRunRow> sizeRunRows = FXCollections.observableArrayList();

    public static class SizeRunRow {
        private final ItemVariant variant;
        private final SimpleStringProperty color;
        private final SimpleStringProperty size;
        private final SimpleStringProperty sku;
        private final SimpleIntegerProperty stock;
        private final SimpleStringProperty rate;
        private final SimpleStringProperty mrpText;
        private BigDecimal purchaseRate;
        private BigDecimal mrp;
        private final SimpleIntegerProperty quantity;

        public SizeRunRow(ItemVariant variant) {
            this(variant, false, BigDecimal.ZERO, BigDecimal.ZERO);
        }

        public SizeRunRow(ItemVariant variant, boolean purchaseMode) {
            this(variant, purchaseMode, BigDecimal.ZERO, BigDecimal.ZERO);
        }

        public SizeRunRow(ItemVariant variant, boolean purchaseMode, BigDecimal defaultCostRate, BigDecimal defaultMrp) {
            this.variant = variant;
            this.color = new SimpleStringProperty(variant.getColor() != null ? variant.getColor() : "-");
            this.size = new SimpleStringProperty(variant.getSize() != null ? variant.getSize() : "-");
            this.sku = new SimpleStringProperty(variant.getSku() != null ? variant.getSku() : (variant.getBarcode() != null ? variant.getBarcode() : "-"));
            this.stock = new SimpleIntegerProperty(variant.getCurrentStock());
            BigDecimal resolvedMrp = (variant.getMrp() != null && variant.getMrp().compareTo(BigDecimal.ZERO) > 0)
                    ? variant.getMrp()
                    : (defaultMrp != null && defaultMrp.compareTo(BigDecimal.ZERO) > 0 ? defaultMrp : BigDecimal.ZERO);
            this.mrp = resolvedMrp;
            this.mrpText = new SimpleStringProperty(resolvedMrp.compareTo(BigDecimal.ZERO) > 0 ? resolvedMrp.toPlainString() : "0.00");

            if (purchaseMode) {
                BigDecimal resolvedCost = (variant.getPurchaseRate() != null && variant.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0)
                        ? variant.getPurchaseRate()
                        : (defaultCostRate != null && defaultCostRate.compareTo(BigDecimal.ZERO) > 0 ? defaultCostRate : BigDecimal.ZERO);
                this.purchaseRate = resolvedCost;
                this.rate = new SimpleStringProperty(resolvedCost.compareTo(BigDecimal.ZERO) > 0 ? resolvedCost.toPlainString() : "0.00");
            } else {
                BigDecimal price = variant.getSellingPrice() != null ? variant.getSellingPrice() : variant.getMrp();
                this.purchaseRate = BigDecimal.ZERO;
                this.rate = new SimpleStringProperty(price != null ? "₹ " + price.toPlainString() : "₹ 0.00");
            }
            this.quantity = new SimpleIntegerProperty(0);
        }

        public ItemVariant getVariant() { return variant; }
        public String getColor() { return color.get(); }
        public String getSize() { return size.get(); }
        public String getSku() { return sku.get(); }
        public int getStock() { return stock.get(); }
        public String getRate() { return rate.get(); }
        public String getMrpText() { return mrpText.get(); }
        public BigDecimal getPurchaseRate() { return purchaseRate; }
        public void setPurchaseRate(BigDecimal cost) {
            this.purchaseRate = cost != null ? cost : BigDecimal.ZERO;
            this.rate.set(this.purchaseRate.toPlainString());
        }
        public BigDecimal getMrp() { return mrp; }
        public void setMrp(BigDecimal mrp) {
            this.mrp = mrp != null ? mrp : BigDecimal.ZERO;
            this.mrpText.set(this.mrp.toPlainString());
        }
        public int getQuantity() { return quantity.get(); }
        public void setQuantity(int qty) { this.quantity.set(qty); }
        public SimpleIntegerProperty quantityProperty() { return quantity; }
    }

    @FXML
    public void initialize() {
        ToggleGroup group = new ToggleGroup();
        singleSelectToggle.setToggleGroup(group);
        sizeRunToggle.setToggleGroup(group);

        // Setup sizeRunTable columns
        bulkColorCol.setCellValueFactory(cellData -> new SimpleStringProperty(cellData.getValue().getColor()));
        bulkSizeCol.setCellValueFactory(cellData -> new SimpleStringProperty(cellData.getValue().getSize()));
        bulkSkuCol.setCellValueFactory(cellData -> new SimpleStringProperty(cellData.getValue().getSku()));
        bulkStockCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getStock()));
        bulkPriceCol.setCellValueFactory(cellData -> new SimpleStringProperty(cellData.getValue().getRate()));

        // Setup editable Qty column with Spinner / TextField
        bulkQtyCol.setCellValueFactory(cellData -> cellData.getValue().quantityProperty().asObject());
        bulkQtyCol.setCellFactory(col -> new TableCell<SizeRunRow, Integer>() {
            private final Spinner<Integer> spinner = new Spinner<>(0, 9999, 0);

            {
                spinner.setEditable(true);
                spinner.setPrefWidth(80);
                spinner.valueProperty().addListener((obs, oldV, newV) -> {
                    if (getTableRow() != null && getTableRow().getItem() != null && newV != null) {
                        getTableRow().getItem().setQuantity(newV);
                        updateTotalBulkPieces();
                    }
                });
                spinner.getEditor().textProperty().addListener((obs, oldText, newText) -> {
                    if (newText != null && !newText.trim().isEmpty()) {
                        try {
                            int val = Integer.parseInt(newText.trim());
                            if (val >= 0 && val <= 9999) {
                                spinner.getValueFactory().setValue(val);
                                if (getTableRow() != null && getTableRow().getItem() != null) {
                                    getTableRow().getItem().setQuantity(val);
                                    updateTotalBulkPieces();
                                }
                            }
                        } catch (NumberFormatException ignored) {}
                    }
                });
            }

            @Override
            protected void updateItem(Integer item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                } else {
                    SizeRunRow row = getTableRow().getItem();
                    spinner.getValueFactory().setValue(row.getQuantity());
                    setGraphic(spinner);
                }
            }
        });

        sizeRunTable.setItems(sizeRunRows);
    }

    public void setPurchaseMode(boolean purchaseMode) {
        setPurchaseMode(purchaseMode, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    public void setPurchaseMode(boolean purchaseMode, BigDecimal defaultCostRate, BigDecimal defaultMrp) {
        this.purchaseMode = purchaseMode;
        this.defaultCostRate = defaultCostRate != null ? defaultCostRate : BigDecimal.ZERO;
        this.defaultMrp = defaultMrp != null ? defaultMrp : BigDecimal.ZERO;
        if (bulkPriceCol != null) {
            bulkPriceCol.setText(purchaseMode ? "Cost Rate (ex-GST)" : "Rate (₹)");
            if (purchaseMode) {
                bulkPriceCol.setCellFactory(col -> createEditableDecimalCell(true));
            }
        }
        if (bulkMrpCol != null) {
            bulkMrpCol.setVisible(purchaseMode);
            if (purchaseMode) {
                bulkMrpCol.setCellValueFactory(cellData -> new SimpleStringProperty(cellData.getValue().getMrpText()));
                bulkMrpCol.setCellFactory(col -> createEditableDecimalCell(false));
            }
        }
        if (bulkQtyCol != null) {
            bulkQtyCol.setText(purchaseMode ? "Inward Qty" : "Order Qty");
        }
        if (allVariants != null) {
            sizeRunRows.clear();
            for (ItemVariant v : allVariants) {
                sizeRunRows.add(new SizeRunRow(v, purchaseMode, this.defaultCostRate, this.defaultMrp));
            }
        }
    }

    private TableCell<SizeRunRow, String> createEditableDecimalCell(boolean isCostRate) {
        return new TableCell<>() {
            private final TextField field = new TextField();
            private boolean internalUpdate = false;

            {
                field.setPrefWidth(88);
                field.textProperty().addListener((obs, oldV, newV) -> {
                    if (internalUpdate || getTableRow() == null || getTableRow().getItem() == null) return;
                    SizeRunRow row = getTableRow().getItem();
                    try {
                        String trimmed = newV != null ? newV.trim() : "";
                        BigDecimal parsed = trimmed.isEmpty() ? BigDecimal.ZERO : new BigDecimal(trimmed);
                        if (parsed.compareTo(BigDecimal.ZERO) >= 0) {
                            if (isCostRate) {
                                row.setPurchaseRate(parsed);
                            } else {
                                row.setMrp(parsed);
                            }
                        }
                    } catch (NumberFormatException ignored) {}
                });
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                } else {
                    SizeRunRow row = getTableRow().getItem();
                    internalUpdate = true;
                    try {
                        field.setText(isCostRate ? row.getRate() : row.getMrpText());
                    } finally {
                        internalUpdate = false;
                    }
                    setGraphic(field);
                }
            }
        };
    }

    public void setBulkModeDefault(boolean isBulkDefault) {
        if (isBulkDefault && sizeRunToggle != null) {
            sizeRunToggle.setSelected(true);
            handleModeChange();
        }
    }

    public void init(Item item, List<ItemVariant> variants) {
        this.currentItem = item;
        this.allVariants = variants;
        itemNameLabel.setText(item.getName());
        showSizes();

        sizeRunRows.clear();
        for (ItemVariant v : variants) {
            sizeRunRows.add(new SizeRunRow(v, purchaseMode, defaultCostRate, defaultMrp));
        }
    }

    @FXML
    private void handleModeChange() {
        if (sizeRunToggle.isSelected()) {
            stepPickerPane.setVisible(false);
            stepPickerPane.setManaged(false);
            bulkSizeRunPane.setVisible(true);
            bulkSizeRunPane.setManaged(true);
            stepLabel.setText("Wholesale Size-Run Matrix");
            primaryActionBtn.setText("Add Selected Items [ENTER]");
        } else {
            bulkSizeRunPane.setVisible(false);
            bulkSizeRunPane.setManaged(false);
            stepPickerPane.setVisible(true);
            stepPickerPane.setManaged(true);
            showSizes();
            primaryActionBtn.setText("Select & Add [ENTER]");
        }
    }

    @FXML
    private void handleFillDozen() {
        for (SizeRunRow row : sizeRunRows) {
            row.setQuantity(12);
        }
        sizeRunTable.refresh();
        updateTotalBulkPieces();
    }

    @FXML
    private void handleClearQuantities() {
        for (SizeRunRow row : sizeRunRows) {
            row.setQuantity(0);
        }
        sizeRunTable.refresh();
        updateTotalBulkPieces();
    }

    private void updateTotalBulkPieces() {
        int total = 0;
        for (SizeRunRow row : sizeRunRows) {
            total += row.getQuantity();
        }
        totalBulkPiecesLabel.setText("Total: " + total + " pcs");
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
        if (sizeRunToggle.isSelected()) {
            selectedVariantQuantities.clear();
            selectedPurchaseVariants.clear();
            for (SizeRunRow row : sizeRunRows) {
                if (row.getQuantity() > 0) {
                    selectedVariantQuantities.put(row.getVariant(), row.getQuantity());
                    selectedPurchaseVariants.put(row.getVariant(),
                            new BulkVariantSelection(row.getQuantity(), row.getPurchaseRate(), row.getMrp()));
                }
            }
            if (!selectedVariantQuantities.isEmpty()) {
                close();
            }
        }
    }

    @FXML
    private void handleCancel() {
        selectedVariant = null;
        selectedVariantQuantities.clear();
        selectedPurchaseVariants.clear();
        close();
    }

    private void close() {
        ((Stage) variantContainer.getScene().getWindow()).close();
    }
}
