package com.saitech.pos.service;

import com.saitech.pos.model.InvoiceExtractedData;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import java.io.File;

public class PDFBoxParser implements OfflineInvoiceParser {
    @Override
    public InvoiceExtractedData parse(File file) throws Exception {
        try (PDDocument document = PDDocument.load(file)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(document);
            InvoiceExtractedData data = HeuristicParser.parseRawText(text);
            data.setFilePath(file.getAbsolutePath());
            data.setPdf(true);
            return data;
        }
    }
}
