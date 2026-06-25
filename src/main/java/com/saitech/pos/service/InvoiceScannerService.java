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

    /**
     * Parse a single invoice file (PDF or Image) using the appropriate engine.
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
            return GeminiVisionClient.parseImage(file, apiKey);
        } catch (Exception e) {
            logger.error("Gemini OCR failed for file: " + file.getName(), e);
            throw new Exception("Gemini OCR failed to scan the image: " + e.getMessage() + "\n\nPlease try again or proceed with manual invoice entry.", e);
        }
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
