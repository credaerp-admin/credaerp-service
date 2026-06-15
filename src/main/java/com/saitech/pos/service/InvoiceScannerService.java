package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.InvoiceExtractedData;
import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class InvoiceScannerService {
    private static final Logger logger = LoggerFactory.getLogger(InvoiceScannerService.class);
    
    private final PDFBoxParser pdfBoxParser = new PDFBoxParser();
    private final TesseractImageParser tesseractImageParser = new TesseractImageParser();

    /**
     * Parse a single invoice file (PDF or Image) using the appropriate online/offline engine.
     */
    public InvoiceExtractedData scanInvoice(File file) throws Exception {
        if (file == null || !file.exists()) {
            throw new IOException("File does not exist: " + (file == null ? "null" : file.getAbsolutePath()));
        }

        String fileName = file.getName().toLowerCase();
        boolean isPdf = fileName.endsWith(".pdf");

        // 1. Digital PDF always parsed offline via PDFBox (fast, accurate, no api/network needed)
        if (isPdf) {
            logger.info("Parsing PDF file offline using PDFBox: {}", file.getName());
            return pdfBoxParser.parse(file);
        }

        // 2. Images (JPG, PNG, WEBP)
        // Check if Gemini API key is configured and we have internet connection
        CompanySettings settings = CompanySettingsDAO.getCachedSettings();
        String apiKey = settings.getGeminiApiKey();

        if (apiKey != null && !apiKey.trim().isEmpty() && isInternetAvailable()) {
            try {
                logger.info("Attempting online OCR via Gemini Vision API: {}", file.getName());
                return GeminiVisionClient.parseImage(file, apiKey);
            } catch (Exception e) {
                logger.warn("Online Gemini OCR failed, falling back to local Tesseract OCR: {}", e.getMessage());
                // Fall through to offline Tesseract
            }
        } else {
            logger.info("Gemini API key not configured or offline; using local Tesseract OCR");
        }

        // Fallback: Offline Tesseract OCR
        return tesseractImageParser.parse(file);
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
