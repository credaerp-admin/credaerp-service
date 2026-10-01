package com.saitech.pos.controller;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.saitech.pos.util.Constants;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.Desktop;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;

public class MobileAppDownloadController {
    private static final Logger logger = LoggerFactory.getLogger(MobileAppDownloadController.class);

    @FXML private ImageView qrCodeImageView;
    @FXML private Label downloadUrlLabel;

    @FXML
    private void initialize() {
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
            Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix matrix = new MultiFormatWriter().encode(
                    content, BarcodeFormat.QR_CODE, 260, 260, hints);
            BufferedImage buffered = MatrixToImageWriter.toBufferedImage(matrix);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ImageIO.write(buffered, "png", output);
            qrCodeImageView.setImage(new Image(new ByteArrayInputStream(output.toByteArray())));
        } catch (Exception e) {
            logger.error("Unable to generate mobile app download QR code", e);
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
