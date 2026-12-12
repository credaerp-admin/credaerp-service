package com.saitech.pos.service;

import com.saitech.pos.model.InvoiceExtractedData;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class PDFBoxParser implements OfflineInvoiceParser {

    @Override
    public InvoiceExtractedData parse(File file) throws Exception {
        try (PDDocument document = PDDocument.load(file)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);

            StringBuilder invoiceText = new StringBuilder();
            String fallbackEwayBill = null;
            int pageCount = document.getNumberOfPages();

            for (int page = 1; page <= pageCount; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = stripper.getText(document);
                if (pageText == null || pageText.isBlank()) {
                    continue;
                }
                if (isEWayBillPage(pageText)) {
                    if (fallbackEwayBill == null) {
                        fallbackEwayBill = HeuristicParser.extractEWayBillNo(pageText);
                    }
                    continue;
                }
                invoiceText.append(pageText).append("\n");
            }

            InvoiceExtractedData data = HeuristicParser.parseRawText(invoiceText.toString());
            if ((data.getEWayBillNo() == null || data.getEWayBillNo().isBlank()) && fallbackEwayBill != null) {
                data.setEWayBillNo(fallbackEwayBill);
            }
            data.setFilePath(file.getAbsolutePath());
            data.setPdf(true);
            return data;
        }
    }

    /** Identifies statutory e-Way Bill duplicate summary pages that repeat invoice goods lines. */
    public static boolean isEWayBillPage(String pageText) {
        if (pageText == null || pageText.isBlank()) {
            return false;
        }
        String lower = pageText.toLowerCase(Locale.ENGLISH);
        boolean hasEwayHeader = lower.contains("e-way bill details") || lower.contains("ewaybillgst.gov.in");
        boolean hasEwaySections = lower.contains("1. e-way bill details")
                || lower.contains("2. address details")
                || lower.contains("3. goods details")
                || lower.contains("4. transportation details");
        return hasEwayHeader || hasEwaySections;
    }

    /** Renders non-e-Way-Bill PDF pages to temporary PNG files for Vision OCR fallback on scanned PDFs. */
    public static List<File> renderInvoicePagesToTempPngs(File pdfFile) throws Exception {
        List<File> pngs = new ArrayList<>();
        try (PDDocument document = PDDocument.load(pdfFile)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            PDFRenderer renderer = new PDFRenderer(document);
            int pageCount = Math.min(document.getNumberOfPages(), 6);
            for (int page = 1; page <= pageCount; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = stripper.getText(document);
                if (isEWayBillPage(pageText)) {
                    continue;
                }
                BufferedImage image = renderer.renderImageWithDPI(page - 1, 200f);
                File tempFile = File.createTempFile("creda_inv_p" + page + "_", ".png");
                ImageIO.write(image, "png", tempFile);
                pngs.add(tempFile);
            }
        }
        return pngs;
    }
}
