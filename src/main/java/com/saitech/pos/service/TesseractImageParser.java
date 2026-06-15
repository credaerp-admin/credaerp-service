package com.saitech.pos.service;

import com.saitech.pos.model.InvoiceExtractedData;
import net.sourceforge.tess4j.Tesseract;
import java.io.File;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TesseractImageParser implements OfflineInvoiceParser {
    private static final Logger logger = LoggerFactory.getLogger(TesseractImageParser.class);

    @Override
    public InvoiceExtractedData parse(File file) throws Exception {
        Tesseract tesseract = new Tesseract();
        
        // Determine datapath for traineddata files (English, Hindi, etc.)
        String tessDataPath = System.getenv("TESSDATA_PREFIX");
        if (tessDataPath != null && !tessDataPath.isEmpty()) {
            tesseract.setDatapath(tessDataPath);
        } else {
            // Check default installation directories on macOS
            File optHomebrew = new File("/opt/homebrew/share/tessdata");
            File usrLocal = new File("/usr/local/share/tessdata");
            if (optHomebrew.exists()) {
                tesseract.setDatapath("/opt/homebrew/share/tessdata");
            } else if (usrLocal.exists()) {
                tesseract.setDatapath("/usr/local/share/tessdata");
            } else {
                // Check if we have a tessdata folder inside our working directory or temp directory
                File localTessData = new File("tessdata");
                if (localTessData.exists()) {
                    tesseract.setDatapath(localTessData.getAbsolutePath());
                }
            }
        }
        
        try {
            logger.info("Initializing Tesseract OCR for file: {}", file.getName());
            String rawText = tesseract.doOCR(file);
            logger.info("OCR completed successfully for file: {}", file.getName());
            
            InvoiceExtractedData data = HeuristicParser.parseRawText(rawText);
            data.setFilePath(file.getAbsolutePath());
            data.setPdf(false);
            return data;
        } catch (UnsatisfiedLinkError | NoClassDefFoundError e) {
            logger.error("Native Tesseract libraries missing", e);
            throw new Exception("Local OCR Engine error: Native Tesseract libraries not loaded.\n\n" +
                                "To run offline, please install Tesseract on your system (e.g. 'brew install tesseract' on Mac, " +
                                "or install Tesseract-OCR on Windows).\n" +
                                "Alternatively, connect to the internet and configure your free Gemini API Key in Settings.", e);
        } catch (Exception e) {
            logger.error("Error during offline OCR processing", e);
            throw new Exception("Error processing offline OCR: " + e.getMessage(), e);
        }
    }
}
