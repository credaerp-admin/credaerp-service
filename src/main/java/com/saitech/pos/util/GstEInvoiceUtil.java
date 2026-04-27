package com.saitech.pos.util;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

public final class GstEInvoiceUtil {

    private GstEInvoiceUtil() {
    }

    /**
     * Generates a 64-character IRN hash for GST e-invoicing.
     */
    public static String generateIrn(String supplierGstin, String docNo, String docType, String financialYear) {
        if (supplierGstin == null || docNo == null || docType == null || financialYear == null) {
            return null;
        }
        // Standardization: SHA256(SupplierGSTIN + FinancialYear + DocType + DocNo)
        String raw = supplierGstin.trim().toUpperCase() 
                   + financialYear.trim() 
                   + docType.trim().toUpperCase() 
                   + docNo.trim().toUpperCase();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString().toUpperCase();
        } catch (NoSuchAlgorithmException e) {
            return null;
        }
    }

    /**
     * Generates a QR Code image as a BufferedImage.
     */
    public static BufferedImage generateQrCode(String data, int width, int height) {
        if (data == null || data.isBlank()) {
            return null;
        }
        try {
            Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.MARGIN, 1);

            BitMatrix matrix = new MultiFormatWriter().encode(data, BarcodeFormat.QR_CODE, width, height, hints);
            return MatrixToImageWriter.toBufferedImage(matrix);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Generates a QR Code image as a Base64 encoded PNG string.
     */
    public static String generateQrCodeBase64(String data, int width, int height) {
        BufferedImage img = generateQrCode(data, width, height);
        if (img == null) {
            return null;
        }
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            ImageIO.write(img, "png", baos);
            return Base64.getEncoder().encodeToString(baos.toByteArray());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Generates a QR Code image for JavaFX.
     */
    public static Image generateQrCodeFx(String data, int width, int height) {
        BufferedImage img = generateQrCode(data, width, height);
        if (img == null) {
            return null;
        }
        return SwingFXUtils.toFXImage(img, null);
    }
}
