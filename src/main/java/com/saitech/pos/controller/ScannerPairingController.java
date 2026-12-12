package com.saitech.pos.controller;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.saitech.pos.service.RemoteBillingSessionService;
import com.saitech.pos.service.ScannerDiscoveryServer;
import com.saitech.pos.service.ScannerManager;
import com.saitech.pos.service.ScannerWebSocketServer;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.ResourceBundle;

/**
 * Controller for the scanner pairing dialog.
 * Shows: 6-digit PIN, QR code (scanned by the phone), local IP, and connected device count.
 */
public class ScannerPairingController implements Initializable {

    private static final Logger logger = LoggerFactory.getLogger(ScannerPairingController.class);

    @FXML private Label pinLabel;
    @FXML private Label ipLabel;
    @FXML private Label deviceCountLabel;
    @FXML private Label scannerInstallInstruction;
    @FXML private ImageView qrCodeImageView;
    @FXML private VBox devicesListBox;

    private Timeline refreshTimeline;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (scannerInstallInstruction != null) {
            scannerInstallInstruction.setText("1. Install the " + com.saitech.pos.util.FeatureFlags.getBrandName() + " Scanner app on your Android/iOS phone");
        }
        refreshPairingInfo();

        // Refresh device list every 3 seconds
        refreshTimeline = new Timeline(
                new KeyFrame(Duration.seconds(3), e -> Platform.runLater(this::refreshDeviceList)));
        refreshTimeline.setCycleCount(Timeline.INDEFINITE);
        refreshTimeline.play();
    }

    private void refreshPairingInfo() {
        ScannerManager mgr  = ScannerManager.getInstance();
        String pin          = mgr.getCurrentPin();
        String localIp      = ScannerDiscoveryServer.getLocalIp();
        String displayIp    = localIp != null ? localIp + ":9090" : "N/A";

        if (pinLabel != null)  pinLabel.setText(pin != null ? pin : "N/A");
        if (ipLabel  != null)  ipLabel.setText(displayIp);

        // Generate QR code using already-present ZXing dependency
        if (qrCodeImageView != null && pin != null && localIp != null) {
            String qrContent = String.format("arogya-pos://pair?ip=%s&port=9090&pin=%s&secure=%s",
                    localIp, pin, ScannerManager.getInstance().isTlsEnabled());
            generateAndShowQr(qrContent);
        }

        refreshDeviceList();
    }

    private void refreshDeviceList() {
        ScannerWebSocketServer ws = ScannerManager.getInstance().getWsServer();
        if (ws == null) return;

        java.util.Collection<ScannerWebSocketServer.ScannerSession> sessions = ws.getAuthenticatedSessions();

        if (deviceCountLabel != null) {
            long count = sessions.stream()
                    .map(ScannerWebSocketServer.ScannerSession::deviceId)
                    .distinct()
                    .count();
            String text;
            if (count == 0) {
                text = "No device connected — up to " + ScannerWebSocketServer.MAX_PAIRED_DEVICES + " devices allowed";
            } else if (count == 1) {
                String deviceName = sessions.stream()
                        .map(ScannerWebSocketServer.ScannerSession::deviceName)
                        .findFirst().orElse("Unknown");
                String mode = ScannerManager.getInstance().isBillingScreenActive()
                        ? "Live POS Mirror"
                        : "Headless Mobile Billing";
                text = "1 device connected (" + deviceName + ") — " + mode;
            } else {
                text = count + " devices connected — Independent Multi-Device Mode";
            }
            deviceCountLabel.setText(text);
            deviceCountLabel.setStyle(count > 0
                    ? "-fx-text-fill: #059669; -fx-font-weight: bold;"
                    : "-fx-text-fill: #6b7280;");
        }

        // Populate device list with mode info + Disconnect buttons
        if (devicesListBox != null) {
            devicesListBox.getChildren().clear();
            RemoteBillingSessionService remoteBilling = RemoteBillingSessionService.getInstance();
            for (ScannerWebSocketServer.ScannerSession s : sessions) {
                boolean liveMirror = ws.shouldUseDesktopLiveMirror(s.deviceId());
                String modeInfo;
                if (liveMirror) {
                    modeInfo = "Live POS Mirror";
                } else {
                    RemoteBillingSessionService.RemoteCartSession cart = remoteBilling.getSession(s.deviceId());
                    int itemCount = cart != null ? cart.getBillItemsSnapshot().size() : 0;
                    modeInfo = "Independent Cart (" + itemCount + " items)";
                }
                javafx.scene.control.Button disconnectBtn = new javafx.scene.control.Button(
                        "⏏  Disconnect " + s.deviceName() + " [" + modeInfo + "]");
                disconnectBtn.setStyle("-fx-background-color: #fee2e2; -fx-text-fill: #b91c1c; -fx-font-size: 12px; -fx-cursor: hand;");
                disconnectBtn.setOnAction(e -> {
                    ws.disconnectDevice(s.deviceId());
                    Platform.runLater(this::refreshDeviceList);
                });
                devicesListBox.getChildren().add(disconnectBtn);
            }
        }
    }

    @FXML
    private void regeneratePin() {
        ScannerManager.getInstance().regeneratePin();
        logger.info("Pairing PIN regenerated");
        Platform.runLater(this::refreshPairingInfo);
    }

    @FXML
    private void copyConnectionInfo() {
        String localIp = ScannerDiscoveryServer.getLocalIp();
        String pin     = ScannerManager.getInstance().getCurrentPin();
        ClipboardContent content = new ClipboardContent();
        content.putString(String.format("IP: %s  Port: 9090  PIN: %s", localIp, pin));
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void generateAndShowQr(String content) {
        try {
            Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix matrix = new MultiFormatWriter()
                    .encode(content, BarcodeFormat.QR_CODE, 220, 220, hints);
            BufferedImage buffered = MatrixToImageWriter.toBufferedImage(matrix);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(buffered, "png", baos);
            qrCodeImageView.setImage(new Image(new ByteArrayInputStream(baos.toByteArray())));
        } catch (Exception | LinkageError e) {
            // Keep the pairing dialog usable if a damaged/minimized client runtime
            // cannot initialize ZXing (for example, if jdk.charsets is missing).
            logger.error("QR code generation failed; verify the bundled runtime contains jdk.charsets", e);
        }
    }

    /** Must be called when the dialog closes to stop the refresh timeline. */
    public void cleanup() {
        if (refreshTimeline != null) {
            refreshTimeline.stop();
        }
    }
}
