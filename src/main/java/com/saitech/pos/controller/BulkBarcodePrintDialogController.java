package com.saitech.pos.controller;
 
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.Gs1BarcodeUtil;
import javafx.application.Platform;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.embed.swing.SwingFXUtils;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.converter.IntegerStringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
 
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
 
public class BulkBarcodePrintDialogController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(BulkBarcodePrintDialogController.class);
 
    @FXML private TableView<PrintRow> selectedItemsTable;
    @FXML private TableColumn<PrintRow, String> nameCol;
    @FXML private TableColumn<PrintRow, String> barcodeCol;
    @FXML private TableColumn<PrintRow, Integer> stockCol;
    @FXML private TableColumn<PrintRow, Integer> copiesCol;
 
    @FXML private ComboBox<String> sizeComboBox;
    @FXML private CheckBox includeNameCheck;
    @FXML private CheckBox includeDetailsCheck;
    @FXML private CheckBox includePriceCheck;
 
    // Preview
    @FXML private VBox previewContainer;
    @FXML private Label prevNameLabel;
    @FXML private Label prevDetailsLabel;
    @FXML private ImageView prevBarcodeImage;
    @FXML private Label prevBarcodeText;
    @FXML private Label prevPriceLabel;
 
    @FXML private Label statusLabel;
    @FXML private Button printBtn;
    @FXML private Button cancelBtn;
    @FXML private Button savePdfBtn;
 
    private final ItemDAO itemDAO = new ItemDAO();
 
    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTableColumns();
        setupSizeCombo();
        setupInputListeners();
    }
 
    private void setupTableColumns() {
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        barcodeCol.setCellValueFactory(new PropertyValueFactory<>("barcode"));
        stockCol.setCellValueFactory(new PropertyValueFactory<>("stock"));
        copiesCol.setCellValueFactory(new PropertyValueFactory<>("copies"));
 
        // Make copies column editable
        copiesCol.setCellFactory(TextFieldTableCell.forTableColumn(new IntegerStringConverter()));
        copiesCol.setOnEditCommit(event -> {
            PrintRow row = event.getRowValue();
            if (row != null && event.getNewValue() != null) {
                row.setCopies(Math.max(0, event.getNewValue()));
            }
        });
    }
 
    private void setupSizeCombo() {
        sizeComboBox.setItems(FXCollections.observableArrayList(
            "50mm x 25mm",
            "38mm x 25mm",
            "Jewellery Rat-Tail (38mm x 15mm)",
            "Jewellery Tag (25mm x 15mm)",
            "A4 Sheet (3x8 Grid - 24 Labels)",
            "A4 Sheet (3x10 Grid - 30 Labels)",
            "A4 Sheet (4x10 Grid - 40 Labels)",
            "A4 Sheet (4x12 Grid - 48 Labels)",
            "A4 Sheet (5x12 Grid - 60 Labels)"
        ));
        sizeComboBox.setValue(com.saitech.pos.util.FeatureFlags.isJewellery()
                ? "Jewellery Rat-Tail (38mm x 15mm)"
                : "A4 Sheet (3x8 Grid - 24 Labels)");
    }
 
    private void setupInputListeners() {
        // Handle row selection for preview
        selectedItemsTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                updatePreview(newVal);
            }
        });
 
        // Update preview dynamically on config changes
        sizeComboBox.valueProperty().addListener((obs, o, n) -> refreshCurrentPreview());
        includeNameCheck.selectedProperty().addListener((obs, o, n) -> refreshCurrentPreview());
        includeDetailsCheck.selectedProperty().addListener((obs, o, n) -> refreshCurrentPreview());
        includePriceCheck.selectedProperty().addListener((obs, o, n) -> refreshCurrentPreview());
    }
 
    private void refreshCurrentPreview() {
        PrintRow selected = selectedItemsTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            updatePreview(selected);
        }
    }
 
    public void setItems(List<Item> items) {
        ObservableList<PrintRow> rows = FXCollections.observableArrayList();
        com.saitech.pos.dao.ItemVariantDAO variantDAO = !Capabilities.requiresBatchTracking()
                ? new com.saitech.pos.dao.ItemVariantDAO()
                : null;
        for (Item item : items) {
            if (variantDAO != null) {
                List<com.saitech.pos.model.ItemVariant> variants = variantDAO.getVariantsByItemId(item.getId());
                if (variants != null && !variants.isEmpty()) {
                    for (com.saitech.pos.model.ItemVariant v : variants) {
                        int vStock = v.getCurrentStock();
                        rows.add(new PrintRow(item, v, vStock, Math.max(vStock, 0)));
                    }
                    continue;
                }
            }
            BigDecimal multiplier = item.getStockMultiplier();
            int stockVal = item.getCurrentStock();
            int packs = stockVal;
            if (multiplier != null && multiplier.compareTo(BigDecimal.ONE) > 0) {
                packs = stockVal / multiplier.intValue();
                if (packs <= 0 && stockVal > 0) {
                    packs = 1;
                }
            }
            // Zero stock has no current batch to identify. Keep the row
            // printable as a generic product/shelf barcode, but require the
            // operator to enter copies explicitly instead of inventing a
            // batch label with a misleading default copy.
            int copies = packs > 0 ? packs : 0;
            rows.add(new PrintRow(item, packs, copies));
        }
        selectedItemsTable.setItems(rows);
 
        if (!rows.isEmpty()) {
            selectedItemsTable.getSelectionModel().select(0);
            updatePreview(rows.get(0));
        }
 
        // Asynchronously load batches for Pharmacy items
        if (Capabilities.requiresBatchTracking()) {
            AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
                @Override
                protected Void call() {
                    for (PrintRow row : rows) {
                        try {
                            List<ItemBatch> batches = itemDAO.getBatchesForItem(row.getItem().getId());
                            if (batches != null && !batches.isEmpty()) {
                                row.setActiveBatch(batches.stream()
                                        .filter(batch -> batch.getQuantity() > 0
                                                && (batch.getExpiryDate() == null
                                                || !batch.getExpiryDate().isBefore(java.time.LocalDate.now())))
                                        .findFirst().orElse(null));
                            }
                        } catch (Exception e) {
                            logger.error("Error loading batches for row: {}", row.getName(), e);
                        }
                    }
                    return null;
                }
 
                @Override
                protected void succeeded() {
                    refreshCurrentPreview();
                }
            });
        }
    }
 
    public void setVariants(Item parentItem, List<com.saitech.pos.model.ItemVariant> variants) {
        ObservableList<PrintRow> rows = FXCollections.observableArrayList();
        for (com.saitech.pos.model.ItemVariant variant : variants) {
            int stockVal = variant.getCurrentStock();
            int copies = stockVal > 0 ? stockVal : 1;
            rows.add(new PrintRow(parentItem, variant, stockVal, copies));
        }
        selectedItemsTable.setItems(rows);

        if (!rows.isEmpty()) {
            selectedItemsTable.getSelectionModel().select(0);
            updatePreview(rows.get(0));
        }
    }

    private void updatePreview(PrintRow row) {
        if (row == null) return;
        Item item = row.getItem();

        // Product Name
        String displayName = item.getName();
        if (row.getVariant() != null && row.getVariant().getDisplayLabel() != null && !row.getVariant().getDisplayLabel().isBlank()) {
            displayName += " [" + row.getVariant().getDisplayLabel() + "]";
        }
        prevNameLabel.setText(displayName);
        prevNameLabel.setVisible(includeNameCheck.isSelected());
        prevNameLabel.setManaged(includeNameCheck.isSelected());

        // Details
        boolean requiresBatch = Capabilities.requiresBatchTracking();
        boolean isVariant = row.getVariant() != null;
        boolean isApparel = isVariant || (item.getSize() != null && !item.getSize().isBlank()) ||
                            (item.getColor() != null && !item.getColor().isBlank());
        
        boolean showDetails = includeDetailsCheck.isSelected() && (requiresBatch || isApparel);
        prevDetailsLabel.setVisible(showDetails);
        prevDetailsLabel.setManaged(showDetails);

        if (showDetails) {
            if (requiresBatch && row.getActiveBatch() != null) {
                String bNo = row.getActiveBatch().getBatchNo();
                String exp = row.getActiveBatch().getExpiryDate() != null ? 
                    row.getActiveBatch().getExpiryDate().format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")) : "";
                prevDetailsLabel.setText("B: " + bNo + "  Exp: " + exp);
            } else if (isVariant) {
                String sc = "";
                if (row.getVariant().getSize() != null && !row.getVariant().getSize().isBlank()) sc += "Size: " + row.getVariant().getSize();
                if (row.getVariant().getColor() != null && !row.getVariant().getColor().isBlank()) {
                    if (!sc.isEmpty()) sc += " | ";
                    sc += "Color: " + row.getVariant().getColor();
                }
                if (sc.isEmpty() && row.getVariant().getVariantName() != null) sc = row.getVariant().getVariantName();
                prevDetailsLabel.setText(sc);
            } else if (isApparel) {
                String sc = "";
                if (item.getSize() != null && !item.getSize().isBlank()) sc += "Size: " + item.getSize();
                if (item.getColor() != null && !item.getColor().isBlank()) {
                    if (!sc.isEmpty()) sc += " | ";
                    sc += "Color: " + item.getColor();
                }
                prevDetailsLabel.setText(sc);
            } else {
                prevDetailsLabel.setText("");
            }
        }

        // Barcode Image
        String barcodeVal = row.getBarcode() != null && !row.getBarcode().isBlank()
                ? row.getBarcode()
                : ((item.getBarcode() != null && !item.getBarcode().isBlank()) ? item.getBarcode() : "890000000000");
        prevBarcodeText.setText(barcodeVal);
        
        String gs1Payload = Gs1BarcodeUtil.buildDataMatrixPayload(
                barcodeVal,
                row.getActiveBatch() != null ? row.getActiveBatch().getBatchNo() : "",
                row.getActiveBatch() != null && row.getActiveBatch().getExpiryDate() != null
                        ? row.getActiveBatch().getExpiryDate().format(java.time.format.DateTimeFormatter.ofPattern("MM/yy"))
                        : "").orElse(null);
        Image barcodeImg = generateBarcodeFx(gs1Payload != null ? gs1Payload : barcodeVal, gs1Payload != null);
        if (barcodeImg != null) {
            prevBarcodeImage.setImage(barcodeImg);
            prevBarcodeImage.setVisible(true);
            prevBarcodeImage.setManaged(true);
        } else {
            prevBarcodeImage.setVisible(false);
            prevBarcodeImage.setManaged(false);
        }

        // Price
        String formattedPrice = BarcodePrintDialogController.formatBarcodePriceLabel(
                resolveRowTagMrp(row), resolveRowSalePrice(row));
        prevPriceLabel.setText(formattedPrice.isBlank() ? "Price: Not Set" : formattedPrice);
        prevPriceLabel.setVisible(includePriceCheck.isSelected());
        prevPriceLabel.setManaged(includePriceCheck.isSelected());
 
        // Adjust container dimensions
        String size = sizeComboBox.getValue();
        if ("38mm x 25mm".equalsIgnoreCase(size)) {
            previewContainer.setPrefWidth(140);
            previewContainer.setPrefHeight(90);
        } else if (size != null && size.startsWith("A4 Sheet")) {
            previewContainer.setPrefWidth(220);
            previewContainer.setPrefHeight(90);
        } else {
            previewContainer.setPrefWidth(180);
            previewContainer.setPrefHeight(90);
        }
    }
 
    private Image generateBarcodeFx(String data, boolean gs1) {
        if (data == null || data.isBlank()) return null;
        try {
            java.util.Map<com.google.zxing.EncodeHintType, Object> hints = new java.util.HashMap<>();
            hints.put(com.google.zxing.EncodeHintType.MARGIN, 1);
            if (gs1) hints.put(com.google.zxing.EncodeHintType.GS1_FORMAT, Boolean.TRUE);
            com.google.zxing.common.BitMatrix matrix = new com.google.zxing.MultiFormatWriter().encode(
                    data, gs1 ? com.google.zxing.BarcodeFormat.DATA_MATRIX : com.google.zxing.BarcodeFormat.CODE_128,
                    gs1 ? 80 : 240, gs1 ? 80 : 50, hints);
            BufferedImage img = com.google.zxing.client.j2se.MatrixToImageWriter.toBufferedImage(matrix);
            return SwingFXUtils.toFXImage(img, null);
        } catch (Exception e) {
            return null;
        }
    }
 
    @FXML
    private void handlePrint() {
        List<PrinterUtil.BulkPrintItem> printItems = buildPrintItems();
 
        if (printItems.isEmpty()) {
            showStatus("⚠️ No items to print (all copies set to 0)", "warning");
            return;
        }
 
        final String labelSize = sizeComboBox.getValue();
        if (labelSize != null && labelSize.startsWith("A4 Sheet")) {
            showStatus("⏳ Sending A4 sheet to printer...", "info");
            printBtn.setDisable(true);
            cancelBtn.setDisable(true);
            AppExecutor.execute(() -> {
                try {
                    PrinterUtil.printA4Grid(printItems, labelSize);
                    Platform.runLater(() -> {
                        showStatus("✅ Print job sent successfully!", "success");
                        printBtn.setDisable(false);
                        cancelBtn.setDisable(false);
                    });
                } catch (Exception e) {
                    logger.error("Failed to print A4 barcode labels in bulk", e);
                    Platform.runLater(() -> {
                        showStatus("❌ Printing failed: " + e.getMessage(), "error");
                        printBtn.setDisable(false);
                        cancelBtn.setDisable(false);
                    });
                }
            });
            return;
        }

        showStatus("⏳ Sending bulk print job...", "info");
        printBtn.setDisable(true);
        cancelBtn.setDisable(true);
 
        AppExecutor.execute(() -> {
            try {
                PrinterUtil.printBulkBarcodes(printItems, labelSize);
                Platform.runLater(() -> {
                    showStatus("✅ Print job sent successfully!", "success");
                    new Thread(() -> {
                        try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
                        Platform.runLater(this::closeDialog);
                    }).start();
                });
            } catch (Exception e) {
                logger.error("Failed to print barcodes in bulk", e);
                Platform.runLater(() -> {
                    showStatus("❌ Printing failed: " + e.getMessage(), "error");
                    printBtn.setDisable(false);
                    cancelBtn.setDisable(false);
                });
            }
        });
    }
 
    @FXML
    private void handleCancel() {
        closeDialog();
    }

    @FXML
    private void handleSavePdf() {
        List<PrinterUtil.BulkPrintItem> printItems = buildPrintItems();
        if (printItems.isEmpty()) {
            showStatus("⚠️ No items to save (all copies set to 0)", "warning");
            return;
        }

        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Save Barcode Labels PDF");
        chooser.setInitialFileName("barcode_labels.pdf");
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("PDF Files (*.pdf)", "*.pdf"));
        java.io.File file = chooser.showSaveDialog(savePdfBtn.getScene().getWindow());
        if (file == null) return;

        final String labelSize = sizeComboBox.getValue();
        showStatus("⏳ Generating PDF...", "info");
        printBtn.setDisable(true);
        savePdfBtn.setDisable(true);
        AppExecutor.execute(() -> {
            try {
                if (labelSize != null && labelSize.startsWith("A4 Sheet")) {
                    PrinterUtil.generateA4GridPdf(printItems, labelSize, file);
                } else {
                    // A label-size PDF contains one physical label per page.
                    // This is useful for customers who use a normal printer
                    // with pre-cut label stock as well as thermal printers.
                    PrinterUtil.generateLabelSizePdf(printItems, labelSize, file);
                }
                Platform.runLater(() -> {
                    showStatus("✅ PDF saved: " + file.getName(), "success");
                    printBtn.setDisable(false);
                    savePdfBtn.setDisable(false);
                });
            } catch (Exception e) {
                logger.error("Failed to save bulk barcode PDF", e);
                Platform.runLater(() -> {
                    showStatus("❌ PDF save failed: " + e.getMessage(), "error");
                    printBtn.setDisable(false);
                    savePdfBtn.setDisable(false);
                });
            }
        });
    }

    private List<PrinterUtil.BulkPrintItem> buildPrintItems() {
        List<PrinterUtil.BulkPrintItem> printItems = new ArrayList<>();
        for (PrintRow row : selectedItemsTable.getItems()) {
            if (row.getCopies() <= 0) continue;
            Item item = row.getItem();
            String barcodeVal = row.getBarcode() != null && !row.getBarcode().isBlank()
                    ? row.getBarcode()
                    : ((item.getBarcode() != null && !item.getBarcode().isBlank()) ? item.getBarcode() : "890000000000");
            String name = "";
            if (includeNameCheck.isSelected()) {
                name = item.getName();
                if (row.getVariant() != null && row.getVariant().getDisplayLabel() != null && !row.getVariant().getDisplayLabel().isBlank()) {
                    name += " [" + row.getVariant().getDisplayLabel() + "]";
                }
            }
            String priceStr = "";
            if (includePriceCheck.isSelected()) {
                priceStr = BarcodePrintDialogController.formatBarcodePriceLabel(
                        resolveRowTagMrp(row), resolveRowSalePrice(row));
            }
            String batch = "", expiry = "", sizeColor = "";
            if (includeDetailsCheck.isSelected()) {
                if (Capabilities.requiresBatchTracking() && row.getActiveBatch() != null) {
                    batch = row.getActiveBatch().getBatchNo();
                    expiry = row.getActiveBatch().getExpiryDate() != null
                            ? row.getActiveBatch().getExpiryDate().format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")) : "";
                } else if (row.getVariant() != null) {
                    if (row.getVariant().getSize() != null && !row.getVariant().getSize().isBlank()) sizeColor += "Size: " + row.getVariant().getSize();
                    if (row.getVariant().getColor() != null && !row.getVariant().getColor().isBlank()) {
                        if (!sizeColor.isEmpty()) sizeColor += " | ";
                        sizeColor += "Color: " + row.getVariant().getColor();
                    }
                    if (sizeColor.isEmpty() && row.getVariant().getVariantName() != null) sizeColor = row.getVariant().getVariantName();
                } else {
                    if (item.getSize() != null && !item.getSize().isBlank()) sizeColor = "Size: " + item.getSize();
                    if (item.getColor() != null && !item.getColor().isBlank()) {
                        if (!sizeColor.isEmpty()) sizeColor += " | ";
                        sizeColor += "Color: " + item.getColor();
                    }
                }
            }
            printItems.add(new PrinterUtil.BulkPrintItem(item, barcodeVal, name,
                    priceStr,
                    batch, expiry, sizeColor, row.getCopies()));
        }
        return printItems;
    }

    static BigDecimal resolveRowTagMrp(PrintRow row) {
        if (row == null || row.getItem() == null) return BigDecimal.ZERO;
        Item item = row.getItem();
        if (row.getVariant() != null && row.getVariant().getMrp() != null && row.getVariant().getMrp().compareTo(BigDecimal.ZERO) > 0) {
            return row.getVariant().getMrp();
        }
        if (Capabilities.requiresBatchTracking() && row.getActiveBatch() != null
                && row.getActiveBatch().getMrp() != null && row.getActiveBatch().getMrp().compareTo(BigDecimal.ZERO) > 0) {
            return row.getActiveBatch().getMrp();
        }
        return item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
    }

    static BigDecimal resolveRowSalePrice(PrintRow row) {
        if (row == null || row.getItem() == null) return BigDecimal.ZERO;
        Item item = row.getItem();
        if (row.getVariant() != null) {
            if (row.getVariant().getSellingPrice() != null && row.getVariant().getSellingPrice().compareTo(BigDecimal.ZERO) > 0) {
                return row.getVariant().getSellingPrice();
            }
            if (row.getVariant().getMrp() != null && row.getVariant().getMrp().compareTo(BigDecimal.ZERO) > 0) {
                return row.getVariant().getMrp();
            }
        }
        if (Capabilities.requiresBatchTracking() && row.getActiveBatch() != null) {
            return row.getActiveBatch().getMrp() != null ? row.getActiveBatch().getMrp() : BigDecimal.ZERO;
        }
        if (!com.saitech.pos.util.FeatureFlags.isPharmacy()
                && item.getSellingRate() != null && item.getSellingRate().compareTo(BigDecimal.ZERO) > 0) {
            return item.getSellingRate();
        }
        return item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
    }
 
    private void showStatus(String msg, String type) {
        statusLabel.setText(msg);
        if ("error".equals(type) || "warning".equals(type)) {
            statusLabel.setStyle("-fx-text-fill: -t-danger; -fx-font-weight: bold;");
        } else if ("success".equals(type)) {
            statusLabel.setStyle("-fx-text-fill: -t-success; -fx-font-weight: bold;");
        } else {
            statusLabel.setStyle("-fx-text-fill: -t-text-muted;");
        }
    }
 
    private void closeDialog() {
        Stage stage = (Stage) printBtn.getScene().getWindow();
        stage.close();
    }
 
    public static class PrintRow {
        private final Item item;
        private final SimpleStringProperty name;
        private final SimpleStringProperty barcode;
        private final SimpleIntegerProperty stock;
        private final SimpleIntegerProperty copies;
        private ItemBatch activeBatch;
        private com.saitech.pos.model.ItemVariant variant;

        public PrintRow(Item item, int stock, int copies) {
            this(item, null, stock, copies);
        }

        public PrintRow(Item item, com.saitech.pos.model.ItemVariant variant, int stock, int copies) {
            this.item = item;
            this.variant = variant;
            String displayName = item.getName();
            if (variant != null && variant.getDisplayLabel() != null && !variant.getDisplayLabel().isBlank()) {
                displayName += " [" + variant.getDisplayLabel() + "]";
            }
            this.name = new SimpleStringProperty(displayName);
            String bCode = variant != null && variant.getBarcode() != null && !variant.getBarcode().isBlank()
                    ? variant.getBarcode()
                    : (variant != null && variant.getSku() != null && !variant.getSku().isBlank()
                        ? variant.getSku()
                        : (item.getBarcode() != null ? item.getBarcode() : ""));
            this.barcode = new SimpleStringProperty(bCode);
            this.stock = new SimpleIntegerProperty(stock);
            this.copies = new SimpleIntegerProperty(copies);
        }

        public Item getItem() { return item; }
        public com.saitech.pos.model.ItemVariant getVariant() { return variant; }
        public String getName() { return name.get(); }
        public SimpleStringProperty nameProperty() { return name; }
        
        public String getBarcode() { return barcode.get(); }
        public SimpleStringProperty barcodeProperty() { return barcode; }

        public int getStock() { return stock.get(); }
        public SimpleIntegerProperty stockProperty() { return stock; }

        public int getCopies() { return copies.get(); }
        public void setCopies(int copies) { this.copies.set(copies); }
        public SimpleIntegerProperty copiesProperty() { return copies; }

        public ItemBatch getActiveBatch() { return activeBatch; }
        public void setActiveBatch(ItemBatch activeBatch) { this.activeBatch = activeBatch; }
    }
}
