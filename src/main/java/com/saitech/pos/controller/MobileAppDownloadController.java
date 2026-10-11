package com.saitech.pos.controller;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.FeatureFlags;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;

public class MobileAppDownloadController {
    private static final Logger logger = LoggerFactory.getLogger(MobileAppDownloadController.class);

    @FXML private ImageView qrCodeImageView;
    @FXML private Label downloadUrlLabel;
    @FXML private Label productTitleLabel;

    @FXML
    private void initialize() {
        if (productTitleLabel != null) {
            productTitleLabel.setText("📲 Install " + FeatureFlags.getBrandName() + " Mobile App");
        }
        String url = Constants.MOBILE_APP_DOWNLOAD_URL;
        if (downloadUrlLabel != null) {
            downloadUrlLabel.setText(url);
        }
        generateQr(url);
    }

    @FXML
    private void openDownloadPage() {
        try {
            if (!Desktop.isDesktopSupported()) {
                throw new IllegalStateException("Desktop browser is not available");
            }
            Desktop.getDesktop().browse(URI.create(Constants.MOBILE_APP_DOWNLOAD_URL));
        } catch (Exception e) {
            logger.warn("Unable to open mobile app download URL", e);
            showError("Please scan the QR code or copy the download link.");
        }
    }

    @FXML
    private void copyDownloadLink() {
        ClipboardContent content = new ClipboardContent();
        content.putString(Constants.MOBILE_APP_DOWNLOAD_URL);
        Clipboard.getSystemClipboard().setContent(content);
    }

    @FXML
    private void close() {
        if (qrCodeImageView != null && qrCodeImageView.getScene() != null
                && qrCodeImageView.getScene().getWindow() instanceof Stage stage) {
            stage.close();
        }
    }

    private void generateQr(String content) {
        try {
            if (qrCodeImageView == null) {
                throw new IllegalStateException("QR image view is not available");
            }
            Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix matrix = new MultiFormatWriter().encode(
                    content, BarcodeFormat.QR_CODE, 260, 260, hints);

            // Render directly into JavaFX. This avoids the AWT/ImageIO bridge,
            // which can produce a blank ImageView on some Windows client builds.
            WritableImage image = new WritableImage(matrix.getWidth(), matrix.getHeight());
            PixelWriter pixels = image.getPixelWriter();
            for (int y = 0; y < matrix.getHeight(); y++) {
                for (int x = 0; x < matrix.getWidth(); x++) {
                    pixels.setColor(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            qrCodeImageView.setImage(image);
        } catch (Exception | LinkageError e) {
            // Keep the download dialog open so the URL remains available even if
            // a damaged/minimized runtime cannot initialize ZXing.
            logger.error("Unable to generate mobile app download QR code; verify the bundled runtime contains jdk.charsets", e);
        }
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Mobile App");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
