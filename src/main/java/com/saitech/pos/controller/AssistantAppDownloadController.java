package com.saitech.pos.controller;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import com.saitech.pos.util.Constants;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;

/** Download screen for the separate retail provisional-billing Assistant app. */
public class AssistantAppDownloadController {
    private static final Logger logger = LoggerFactory.getLogger(AssistantAppDownloadController.class);

    @FXML private ImageView qrCodeImageView;
    @FXML private Label downloadUrlLabel;

    @FXML
    private void initialize() {
        downloadUrlLabel.setText(Constants.ASSISTANT_APP_DOWNLOAD_URL);
        generateQr(Constants.ASSISTANT_APP_DOWNLOAD_URL);
    }

    @FXML
    private void openDownloadPage() {
        try {
            if (!Desktop.isDesktopSupported()) throw new IllegalStateException("Desktop browser is not available");
            Desktop.getDesktop().browse(URI.create(Constants.ASSISTANT_APP_DOWNLOAD_URL));
        } catch (Exception e) {
            logger.warn("Unable to open CredaERP Assistant download URL", e);
            showError("Please scan the QR code or copy the Assistant download link.");
        }
    }

    @FXML
    private void copyDownloadLink() {
        ClipboardContent content = new ClipboardContent();
        content.putString(Constants.ASSISTANT_APP_DOWNLOAD_URL);
        Clipboard.getSystemClipboard().setContent(content);
    }

    @FXML
    private void close() {
        if (qrCodeImageView.getScene() != null && qrCodeImageView.getScene().getWindow() instanceof Stage stage) {
            stage.close();
        }
    }

    private void generateQr(String content) {
        try {
            Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix matrix = new MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, 260, 260, hints);
            WritableImage image = new WritableImage(matrix.getWidth(), matrix.getHeight());
            PixelWriter pixels = image.getPixelWriter();
            for (int y = 0; y < matrix.getHeight(); y++) {
                for (int x = 0; x < matrix.getWidth(); x++) {
                    pixels.setColor(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            qrCodeImageView.setImage(image);
        } catch (Exception | LinkageError e) {
            logger.error("Unable to generate CredaERP Assistant download QR code", e);
        }
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("CredaERP Assistant");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
