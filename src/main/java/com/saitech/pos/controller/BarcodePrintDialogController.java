package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.PrinterUtil;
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
    @FXML private Label prevNameLabel;
    @FXML private Label prevDetailsLabel;
    @FXML private ImageView prevBarcodeImage;
    @FXML private Label prevBarcodeText;
    @FXML private Label prevPriceLabel;

    @FXML private Label statusLabel;
    @FXML private Button printBtn;

    private Item item;
    private final ObservableList<ItemBatch> batchOptions = FXCollections.observableArrayList();
    private final ItemDAO itemDAO = new ItemDAO();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupSizeCombo();
        setupInputListeners();
    }

    private void setupSizeCombo() {
        sizeComboBox.setItems(FXCollections.observableArrayList("50mm x 25mm", "38mm x 25mm"));
        sizeComboBox.setValue("50mm x 25mm");
    }

    private void setupInputListeners() {
        // Numeric only copies field
        copiesField.textProperty().addListener((obs, o, n) -> {
            if (!n.matches("\\d*")) {
                copiesField.setText(n.replaceAll("[^\\d]", ""));
            }
        });

        // Trigger preview update on changes
        batchComboBox.valueProperty().addListener((obs, o, n) -> {
            if (n != null) {
                batchNoField.setText(n.getBatchNo());
                String expStr = n.getExpiryDate() != null ? 
                    n.getExpiryDate().format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")) : "";
                expiryField.setText(expStr);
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

    public void setItem(Item item) {
        this.item = item;
        nameField.setText(item.getName());
        copiesField.setText(String.valueOf(item.getCurrentStock() > 0 ? item.getCurrentStock() : 1));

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
        String barcodeVal = (item.getBarcode() != null && !item.getBarcode().isBlank()) ? 
            item.getBarcode() : "890000000000";
        prevBarcodeText.setText(barcodeVal);
        
        Image barcodeImg = generateBarcodeFx(barcodeVal);
        if (barcodeImg != null) {
            prevBarcodeImage.setImage(barcodeImg);
            prevBarcodeImage.setVisible(true);
            prevBarcodeImage.setManaged(true);
        } else {
            prevBarcodeImage.setVisible(false);
            prevBarcodeImage.setManaged(false);
        }

        // Price
        BigDecimal price = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
        if (requiresBatch && batchComboBox.getValue() != null) {
            price = batchComboBox.getValue().getMrp();
        }
        prevPriceLabel.setText("MRP: Rs." + String.format("%.2f", price));
        prevPriceLabel.setVisible(includePriceCheck.isSelected());
        prevPriceLabel.setManaged(includePriceCheck.isSelected());

        // Adjust dimensions
        if ("38mm x 25mm".equalsIgnoreCase(sizeComboBox.getValue())) {
            previewContainer.setPrefWidth(140);
            previewContainer.setPrefHeight(90);
        } else {
            previewContainer.setPrefWidth(180);
            previewContainer.setPrefHeight(90);
        }
    }

    private Image generateBarcodeFx(String data) {
        if (data == null || data.isBlank()) return null;
        try {
            com.google.zxing.common.BitMatrix matrix = new com.google.zxing.MultiFormatWriter().encode(
                    data, com.google.zxing.BarcodeFormat.CODE_128, 240, 50);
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

        String barcodeVal = (item.getBarcode() != null && !item.getBarcode().isBlank()) ? 
            item.getBarcode() : "890000000000";
        
        String pName = includeNameCheck.isSelected() ? item.getName() : "";
        
        BigDecimal priceVal = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
        if (Capabilities.requiresBatchTracking() && batchComboBox.getValue() != null) {
            priceVal = batchComboBox.getValue().getMrp();
        }
        String priceStr = includePriceCheck.isSelected() ? String.format("%.2f", priceVal) : "";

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
