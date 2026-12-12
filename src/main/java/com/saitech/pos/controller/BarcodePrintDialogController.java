package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.Gs1BarcodeUtil;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.embed.swing.SwingFXUtils;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.net.URL;
import java.util.List;
import java.util.ResourceBundle;

public class BarcodePrintDialogController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(BarcodePrintDialogController.class);

    @FXML private TextField nameField;
    @FXML private ComboBox<ItemBatch> batchComboBox;
    @FXML private TextField batchNoField;
    @FXML private TextField expiryField;
    @FXML private TextField sizeColorField;
    @FXML private ComboBox<String> sizeComboBox;
    @FXML private TextField copiesField;
    @FXML private CheckBox includeNameCheck;
    @FXML private CheckBox includeDetailsCheck;
    @FXML private CheckBox includePriceCheck;

    @FXML private VBox batchSelectionBox;
    @FXML private VBox batchNoBox;
    @FXML private VBox expiryBox;
    @FXML private VBox sizeColorBox;

    // Preview
    @FXML private VBox previewContainer;
    @FXML private Label prevShopLabel;
    @FXML private Label prevNameLabel;
    @FXML private Label prevDetailsLabel;
    @FXML private ImageView prevBarcodeImage;
    @FXML private Label prevBarcodeText;
    @FXML private Label prevPriceLabel;

    @FXML private Label statusLabel;
    @FXML private Button printBtn;

    private Item item;
    private com.saitech.pos.model.ItemVariant variant;
    private final ObservableList<ItemBatch> batchOptions = FXCollections.observableArrayList();
    private final ItemDAO itemDAO = new ItemDAO();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupSizeCombo();
        setupInputListeners();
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
        // A4 is the safest first-run choice because it works with ordinary
        // office printers, while Jewellery defaults to compact rat-tail tags.
        sizeComboBox.setValue(com.saitech.pos.util.FeatureFlags.isJewellery()
                ? "Jewellery Rat-Tail (38mm x 15mm)"
                : "A4 Sheet (3x8 Grid - 24 Labels)");
    }

    private void setupInputListeners() {
        // Numeric only copies field
        copiesField.textProperty().addListener((obs, o, n) -> {
            if (!n.matches("\\d*")) {
                copiesField.setText(n.replaceAll("[^\\d]", ""));
            }
        });

        // Trigger preview update and copies refresh when batch selection changes
        batchComboBox.valueProperty().addListener((obs, o, n) -> {
            if (n != null) {
                batchNoField.setText(n.getBatchNo());
                String expStr = n.getExpiryDate() != null ?
                    n.getExpiryDate().format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")) : "";
                expiryField.setText(expStr);
                // Auto-fill copies from this batch's physical quantity (converted to packs)
                updateCopiesFromBatch(n);
            }
            updatePreview();
        });

        batchNoField.textProperty().addListener((obs, o, n) -> updatePreview());
        expiryField.textProperty().addListener((obs, o, n) -> updatePreview());
        sizeColorField.textProperty().addListener((obs, o, n) -> updatePreview());
        sizeComboBox.valueProperty().addListener((obs, o, n) -> updatePreview());
        includeNameCheck.selectedProperty().addListener((obs, o, n) -> updatePreview());
        includeDetailsCheck.selectedProperty().addListener((obs, o, n) -> updatePreview());
        includePriceCheck.selectedProperty().addListener((obs, o, n) -> updatePreview());
    }

    public void setItem(Item item, com.saitech.pos.model.ItemVariant variant) {
        this.variant = variant;
        setItem(item);
    }

    public void setItem(Item item) {
        this.item = item;
        nameField.setText(item.getName());
        // Copies will be auto-filled once the batch combo is populated (see updateCopiesFromBatch).
        // Default to 1 until a batch is selected.
        copiesField.setText("1");

        if (this.variant != null) {
            // Retail Variant Tag Mode
            batchSelectionBox.setVisible(false);
            batchSelectionBox.setManaged(false);
            batchNoBox.setVisible(false);
            batchNoBox.setManaged(false);
            expiryBox.setVisible(false);
            expiryBox.setManaged(false);

            sizeColorBox.setVisible(true);
            sizeColorBox.setManaged(true);

            String details = "";
            if (variant.getSize() != null && !variant.getSize().isBlank()) {
                details += "Size: " + variant.getSize();
            }
            if (variant.getColor() != null && !variant.getColor().isBlank()) {
                if (!details.isEmpty()) details += " | ";
                details += "Color: " + variant.getColor();
            }
            if (details.isEmpty() && variant.getVariantName() != null) {
                details = variant.getVariantName();
            }
            sizeColorField.setText(details);

            int copies = variant.getCurrentStock() > 0 ? variant.getCurrentStock() : 1;
            copiesField.setText(String.valueOf(copies));

            updatePreview();
            return;
        }

        boolean requiresBatch = Capabilities.requiresBatchTracking();
        
        // Hide/Show dynamic sections based on vertical capabilities
        batchSelectionBox.setVisible(requiresBatch);
        batchSelectionBox.setManaged(requiresBatch);
        batchNoBox.setVisible(requiresBatch);
        batchNoBox.setManaged(requiresBatch);
        expiryBox.setVisible(requiresBatch);
        expiryBox.setManaged(requiresBatch);

        boolean isApparel = !requiresBatch && 
            ((item.getSize() != null && !item.getSize().isBlank()) || 
             (item.getColor() != null && !item.getColor().isBlank()));
        
        sizeColorBox.setVisible(isApparel);
        sizeColorBox.setManaged(isApparel);

        if (isApparel) {
            String details = "";
            if (item.getSize() != null && !item.getSize().isBlank()) {
                details += "Size: " + item.getSize();
            }
            if (item.getColor() != null && !item.getColor().isBlank()) {
                if (!details.isEmpty()) details += " | ";
                details += "Color: " + item.getColor();
            }
            sizeColorField.setText(details);
        }

        if (requiresBatch) {
            loadItemBatches();
        } else {
            updatePreview();
        }
    }

    private String resolveBarcode() {
        if (variant != null && variant.getBarcode() != null && !variant.getBarcode().isBlank()) {
            return variant.getBarcode();
        }
        if (variant != null && variant.getSku() != null && !variant.getSku().isBlank()) {
            return variant.getSku();
        }
        return (item != null && item.getBarcode() != null && !item.getBarcode().isBlank())
                ? item.getBarcode() : "890000000000";
    }

    private BigDecimal resolveTagMrp() {
        if (variant != null && variant.getMrp() != null && variant.getMrp().compareTo(BigDecimal.ZERO) > 0) {
            return variant.getMrp();
        }
        if (Capabilities.requiresBatchTracking() && batchComboBox != null && batchComboBox.getValue() != null) {
            return batchComboBox.getValue().getMrp();
        }
        return (item != null && item.getMrp() != null) ? item.getMrp() : BigDecimal.ZERO;
    }

    private BigDecimal resolvePrice() {
        if (variant != null) {
            if (variant.getSellingPrice() != null && variant.getSellingPrice().compareTo(BigDecimal.ZERO) > 0) {
                return variant.getSellingPrice();
            }
            if (variant.getMrp() != null && variant.getMrp().compareTo(BigDecimal.ZERO) > 0) {
                return variant.getMrp();
            }
        }
        if (Capabilities.requiresBatchTracking() && batchComboBox != null && batchComboBox.getValue() != null) {
            return batchComboBox.getValue().getMrp();
        }
        if (!com.saitech.pos.util.FeatureFlags.isPharmacy()
                && item != null && item.getSellingRate() != null && item.getSellingRate().compareTo(BigDecimal.ZERO) > 0) {
            return item.getSellingRate();
        }
        return (item != null && item.getMrp() != null) ? item.getMrp() : BigDecimal.ZERO;
    }

    static String formatBarcodePriceLabel(BigDecimal mrp, BigDecimal salePrice) {
        BigDecimal safeMrp = mrp != null ? mrp : BigDecimal.ZERO;
        BigDecimal safeSale = salePrice != null ? salePrice : BigDecimal.ZERO;
        if (!com.saitech.pos.util.FeatureFlags.isPharmacy()) {
            if (safeMrp.compareTo(BigDecimal.ZERO) > 0
                    && safeSale.compareTo(BigDecimal.ZERO) > 0
                    && safeSale.compareTo(safeMrp) < 0) {
                return "MRP:" + safeMrp.stripTrailingZeros().toPlainString()
                        + " Sale:" + safeSale.stripTrailingZeros().toPlainString();
            }
            if (safeMrp.compareTo(BigDecimal.ZERO) > 0) {
                return "MRP: Rs." + String.format("%.2f", safeMrp);
            }
            if (safeSale.compareTo(BigDecimal.ZERO) > 0) {
                return "Price: Rs." + String.format("%.2f", safeSale);
            }
            return "";
        }
        BigDecimal effective = safeSale.compareTo(BigDecimal.ZERO) > 0 ? safeSale : safeMrp;
        return "MRP: Rs." + String.format("%.2f", effective);
    }

    /**
     * Updates the copies field from the selected batch's physical stock quantity,
     * converted from individual units to packs using the item's stock multiplier.
     * e.g. batch.quantity = 30 tablets, multiplier = 15 ("15 TABS") → copies = 2 strips
     */
    private void updateCopiesFromBatch(ItemBatch batch) {
        if (item == null || batch == null) return;
        int batchQty = batch.getQuantity();
        if (batchQty <= 0) {
            copiesField.setText("1");
            return;
        }
        BigDecimal multiplier = item.getStockMultiplier();
        int copies;
        if (multiplier != null && multiplier.compareTo(BigDecimal.ONE) > 0) {
            copies = batchQty / multiplier.intValue();
            if (copies <= 0) copies = 1;
        } else {
            copies = batchQty;
        }
        copiesField.setText(String.valueOf(copies));
    }

    private void loadItemBatches() {
        AppExecutor.runTask(new javafx.concurrent.Task<List<ItemBatch>>() {
            @Override
            protected List<ItemBatch> call() {
                return itemDAO.getBatchesForItem(item.getId());
            }

            @Override
            protected void succeeded() {
                batchOptions.setAll(getValue() != null ? getValue() : List.of());
                batchComboBox.setItems(batchOptions);
                if (!batchOptions.isEmpty()) {
                    batchComboBox.setValue(batchOptions.get(0));
                } else {
                    updatePreview();
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to load batches for item {}", item.getId(), getException());
                updatePreview();
            }
        });
    }

    private void updatePreview() {
        if (item == null) return;

        // Name
        // Business name on preview label
        CompanySettings cs = new com.saitech.pos.dao.CompanySettingsDAO().getSettings();
        String shopName = (cs != null && cs.getBusinessName() != null) ? cs.getBusinessName().trim() : "";
        if (prevShopLabel != null) {
            prevShopLabel.setText(shopName.isBlank() ? "" : shopName);
            prevShopLabel.setVisible(!shopName.isBlank());
            prevShopLabel.setManaged(!shopName.isBlank());
        }
        prevNameLabel.setText(item.getName());
        prevNameLabel.setVisible(includeNameCheck.isSelected());
        prevNameLabel.setManaged(includeNameCheck.isSelected());

        // Details Line
        boolean requiresBatch = Capabilities.requiresBatchTracking();
        boolean isApparel = sizeColorBox.isVisible();
        
        boolean showDetails = includeDetailsCheck.isSelected() && (requiresBatch || isApparel);
        prevDetailsLabel.setVisible(showDetails);
        prevDetailsLabel.setManaged(showDetails);

        if (showDetails) {
            if (requiresBatch) {
                String bNo = batchNoField.getText() != null ? batchNoField.getText() : "";
                String exp = expiryField.getText() != null ? expiryField.getText() : "";
                prevDetailsLabel.setText("B: " + bNo + "  Exp: " + exp);
            } else {
                prevDetailsLabel.setText(sizeColorField.getText());
            }
        }

        // Barcode Image
        String barcodeVal = resolveBarcode();
        prevBarcodeText.setText(barcodeVal);
        
        String gs1Payload = Gs1BarcodeUtil.buildDataMatrixPayload(
                barcodeVal, batchNoField.getText(), expiryField.getText()).orElse(null);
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
        String formattedPrice = formatBarcodePriceLabel(resolveTagMrp(), resolvePrice());
        prevPriceLabel.setText(formattedPrice.isBlank() ? "Price: Not Set" : formattedPrice);
        prevPriceLabel.setVisible(includePriceCheck.isSelected());
        prevPriceLabel.setManaged(includePriceCheck.isSelected());

        // Resize preview to accurately reflect physical label dimensions.
        // 1 mm ≈ 3.78 px at 96 dpi (JavaFX default). We apply a slight scale
        // factor so the label fills the preview panel without being too small.
        // Height is NOT forced: the compact VBox wraps to its content naturally.
        String size = sizeComboBox.getValue();
        if ("38mm x 25mm".equalsIgnoreCase(size)) {
            // 38mm wide → ~144 px, 25mm tall → auto
            previewContainer.setPrefWidth(144);
            previewContainer.setPrefHeight(javafx.scene.layout.Region.USE_COMPUTED_SIZE);
        } else if (size != null && size.startsWith("A4 Sheet")) {
            // Show a single label cell from the A4 grid (≈50mm wide)
            previewContainer.setPrefWidth(190);
            previewContainer.setPrefHeight(javafx.scene.layout.Region.USE_COMPUTED_SIZE);
        } else {
            // Default: 50mm wide
            previewContainer.setPrefWidth(190);
            previewContainer.setPrefHeight(javafx.scene.layout.Region.USE_COMPUTED_SIZE);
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
        if (item == null) return;

        int copies = 1;
        try {
            copies = Integer.parseInt(copiesField.getText().trim());
        } catch (NumberFormatException ignored) {}

        copies = Math.max(1, copies);

        String barcodeVal = resolveBarcode();
        String pName = includeNameCheck.isSelected() ? item.getName() : "";
        BigDecimal priceVal = resolvePrice();
        BigDecimal mrpVal = resolveTagMrp();
        String priceStr = includePriceCheck.isSelected()
                ? formatBarcodePriceLabel(mrpVal, priceVal)
                : "";

        String bNo = "";
        String exp = "";
        String scDetails = "";

        if (includeDetailsCheck.isSelected()) {
            if (Capabilities.requiresBatchTracking()) {
                bNo = batchNoField.getText();
                exp = expiryField.getText();
            } else if (sizeColorBox.isVisible()) {
                scDetails = sizeColorField.getText();
            }
        }

        final int finalCopies = copies;
        final String finalBarcode = barcodeVal;
        final String finalPrice = priceStr;
        final String finalBNo = bNo;
        final String finalExp = exp;
        final String finalScDetails = scDetails;
        final String labelSize = sizeComboBox.getValue();

        if (labelSize != null && labelSize.startsWith("A4 Sheet")) {
            showStatus("⏳ Sending A4 sheet to printer...", "info");
            printBtn.setDisable(true);
            AppExecutor.execute(() -> {
                try {
                    PrinterUtil.printA4Grid(java.util.List.of(new PrinterUtil.BulkPrintItem(
                            item, finalBarcode, pName, finalPrice, finalBNo, finalExp, finalScDetails, finalCopies)), labelSize);
                    Platform.runLater(() -> { showStatus("✅ Print job sent successfully!", "success"); printBtn.setDisable(false); });
                } catch (Exception e) {
                    logger.error("Failed to print A4 barcode labels", e);
                    Platform.runLater(() -> { showStatus("❌ Printing failed: " + e.getMessage(), "error"); printBtn.setDisable(false); });
                }
            });
            return;
        }

        showStatus("⏳ Sending print job...", "info");
        printBtn.setDisable(true);

        AppExecutor.execute(() -> {
            try {
                PrinterUtil.printBarcodes(
                    item, finalBarcode, pName, finalPrice, finalBNo, finalExp, finalScDetails, finalCopies, labelSize
                );
                Platform.runLater(() -> {
                    showStatus("✅ Print job sent successfully!", "success");
                    // Wait a second and close
                    new Thread(() -> {
                        try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
                        Platform.runLater(this::closeDialog);
                    }).start();
                });
            } catch (Exception e) {
                logger.error("Failed to print barcodes", e);
                Platform.runLater(() -> {
                    showStatus("❌ Printing failed: " + e.getMessage(), "error");
                    printBtn.setDisable(false);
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
        if (item == null) return;

        int copies = 1;
        try {
            copies = Math.max(1, Integer.parseInt(copiesField.getText().trim()));
        } catch (NumberFormatException ignored) { }

        String barcodeVal = resolveBarcode();
        String name = includeNameCheck.isSelected() ? item.getName() : "";
        BigDecimal price = resolvePrice();
        BigDecimal mrp = resolveTagMrp();
        String batch = "", expiry = "", sizeColor = "";
        if (includeDetailsCheck.isSelected()) {
            if (Capabilities.requiresBatchTracking()) {
                batch = batchNoField.getText();
                expiry = expiryField.getText();
            } else if (sizeColorBox.isVisible()) {
                sizeColor = sizeColorField.getText();
            }
        }

        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Save Barcode Labels PDF");
        chooser.setInitialFileName(item.getName().replaceAll("[^a-zA-Z0-9]", "_") + "_labels.pdf");
        chooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("PDF Files (*.pdf)", "*.pdf"));
        java.io.File file = chooser.showSaveDialog(printBtn.getScene().getWindow());
        if (file == null) return;

        final PrinterUtil.BulkPrintItem printItem = new PrinterUtil.BulkPrintItem(
                item, barcodeVal, name,
                includePriceCheck.isSelected() ? formatBarcodePriceLabel(mrp, price) : "",
                batch, expiry, sizeColor, copies);
        final String labelSize = sizeComboBox.getValue();
        showStatus("⏳ Generating PDF...", "info");
        printBtn.setDisable(true);
        AppExecutor.execute(() -> {
            try {
                PrinterUtil.generateBarcodeLabelsPdf(printItem, labelSize, file);
                Platform.runLater(() -> {
                    showStatus("✅ PDF saved: " + file.getName(), "success");
                    printBtn.setDisable(false);
                });
            } catch (Exception e) {
                logger.error("Failed to save barcode PDF", e);
                Platform.runLater(() -> {
                    showStatus("❌ PDF save failed: " + e.getMessage(), "error");
                    printBtn.setDisable(false);
                });
            }
        });
    }

    private void closeDialog() {
        Stage stage = (Stage) printBtn.getScene().getWindow();
        stage.close();
    }

    private void showStatus(String msg, String type) {
        statusLabel.setText(msg);
        statusLabel.setStyle(switch (type) {
            case "error" -> "-fx-text-fill:#ef4444; -fx-font-weight:700;";
            case "info"  -> "-fx-text-fill:#1066c2; -fx-font-weight:700;";
            default      -> "-fx-text-fill:#10b981; -fx-font-weight:700;";
        });
        statusLabel.setVisible(true);
    }
}
