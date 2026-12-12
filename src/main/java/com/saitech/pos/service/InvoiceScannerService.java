package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.InvoiceExtractedData;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class InvoiceScannerService {
    private static final Logger logger = LoggerFactory.getLogger(InvoiceScannerService.class);
    
    private final PDFBoxParser pdfBoxParser = new PDFBoxParser();

    /**
     * Parse a single invoice file (PDF or Image) using the appropriate engine.
     */
    public InvoiceExtractedData scanInvoice(File file) throws Exception {
        if (file == null || !file.exists()) {
            throw new IOException("File does not exist: " + (file == null ? "null" : file.getAbsolutePath()));
        }

        String fileName = file.getName().toLowerCase();
        boolean isPdf = fileName.endsWith(".pdf");
        String sourceHash = sha256(file);

        // 1. Digital PDF parsed offline via PDFBox first (fast, zero-cost, skips e-Way Bill copies).
        // If PDF is image-based (0 items extracted) and Gemini API is configured & online, fall back to Vision OCR.
        if (isPdf) {
            logger.info("Parsing PDF file offline using PDFBox: {}", file.getName());
            InvoiceExtractedData offlineData = pdfBoxParser.parse(file);
            if (offlineData != null && offlineData.getItems() != null && !offlineData.getItems().isEmpty()) {
                return applySourceMetadata(offlineData, sourceHash, "PDFBOX");
            }
            CompanySettings settings = CompanySettingsDAO.getCachedSettings();
            String apiKey = settings != null ? settings.getGeminiApiKey() : null;
            if (apiKey != null && !apiKey.trim().isEmpty() && isInternetAvailable()) {
                logger.info("Offline PDFBox found no text rows in {} — rendering non-eWay pages for Gemini Vision fallback", file.getName());
                java.util.List<File> pagePngs = PDFBoxParser.renderInvoicePagesToTempPngs(file);
                try {
                    if (!pagePngs.isEmpty()) {
                        InvoiceExtractedData visionData = GeminiVisionClient.parseImages(pagePngs, apiKey);
                        visionData.setFilePath(file.getAbsolutePath());
                        visionData.setPdf(true);
                        if ((visionData.getEWayBillNo() == null || visionData.getEWayBillNo().isBlank())
                                && offlineData != null && offlineData.getEWayBillNo() != null) {
                            visionData.setEWayBillNo(offlineData.getEWayBillNo());
                        }
                        return applySourceMetadata(visionData, sourceHash, "GEMINI_VISION");
                    }
                } finally {
                    for (File png : pagePngs) {
                        png.delete();
                    }
                }
            }
            return applySourceMetadata(offlineData, sourceHash, "PDFBOX");
        }

        // 2. Images (JPG, PNG, WEBP) parsed via Gemini API
        CompanySettings settings = CompanySettingsDAO.getCachedSettings();
        String apiKey = settings != null ? settings.getGeminiApiKey() : null;

        if (apiKey == null || apiKey.trim().isEmpty()) {
            throw new Exception("Smart Procurement Scan requires a Gemini API Key. Please configure your free Gemini API Key in Settings (Company Profile) to scan image invoices.");
        }

        if (!isInternetAvailable()) {
            throw new Exception("No internet connection detected. Gemini OCR requires an active internet connection to scan invoice images.");
        }

        try {
            logger.info("Attempting online OCR via Gemini Vision API: {}", file.getName());
            return applySourceMetadata(GeminiVisionClient.parseImage(file, apiKey), sourceHash, "GEMINI_VISION");
        } catch (Exception e) {
            logger.error("Gemini OCR failed for file: " + file.getName(), e);
            throw new Exception("Gemini OCR failed to scan the image: " + e.getMessage() + "\n\nPlease try again or proceed with manual invoice entry.", e);
        }
    }

    private InvoiceExtractedData applySourceMetadata(InvoiceExtractedData data, String hash, String engine) {
        if (data != null) {
            data.setSourceDocumentHash(hash);
            data.setExtractionEngine(engine);
            data.setExtractedAt(java.time.Instant.now().toString());
        }
        return data;
    }

    private String sha256(File file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath())));
    }

    /**
     * Check if internet is available by trying to resolve google.com
     */
    private boolean isInternetAvailable() {
        try {
            InetAddress address = InetAddress.getByName("generativelanguage.googleapis.com");
            return !address.getHostAddress().isEmpty();
        } catch (UnknownHostException e) {
            logger.debug("Internet is not available (host resolution failed)");
            return false;
        }
    }
}
