package com.saitech.pos.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class GSTExportService {
    private static final Logger logger = LoggerFactory.getLogger(GSTExportService.class);
    private static final String BASE_DIR = System.getProperty("user.home") + "/Documents/CredaERP/GST";

    public File exportJson(String period, String type, String json) throws IOException {
        if (!isFromGstFilingModule()) {
            throw new IllegalStateException("GST Export allowed only from GST Filing module");
        }

        Path dirPath = Paths.get(BASE_DIR, period);
        if (!Files.exists(dirPath)) {
            Files.createDirectories(dirPath);
        }

        Path filePath = dirPath.resolve(type.toLowerCase() + ".json");
        Files.writeString(filePath, json);
        
        logger.info("Exported {} JSON for period {} to {}", type, period, filePath);
        return filePath.toFile();
    }

    public File exportText(String period, String fileName, String contents) throws IOException {
        if (!isFromGstFilingModule()) {
            throw new IllegalStateException("GST Export allowed only from GST Filing module");
        }

        Path dirPath = Paths.get(BASE_DIR, period);
        if (!Files.exists(dirPath)) {
            Files.createDirectories(dirPath);
        }

        Path filePath = dirPath.resolve(fileName);
        Files.writeString(filePath, contents);

        logger.info("Exported GST filing text artifact for period {} to {}", period, filePath);
        return filePath.toFile();
    }

    private boolean isFromGstFilingModule() {
        StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();
        for (StackTraceElement element : stackTrace) {
            if (element.getClassName().contains("GstFilingController")) {
                return true;
            }
        }
        return false;
    }
}
