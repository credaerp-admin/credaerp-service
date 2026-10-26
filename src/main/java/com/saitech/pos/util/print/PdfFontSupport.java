package com.saitech.pos.util.print;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;

import java.awt.Color;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Centralises font loading for PDF generation.
 *
 * <p>Printed invoices and reports use the bold face for every character so
 * text stays dark on typical thermal and inkjet printers. LiberationSans-Bold
 * is embedded for Unicode (including Indic pharmacy names); Helvetica-Bold is
 * the last-resort Standard-14 fallback.
 */
final class PdfFontSupport {

    private static final String REGULAR_RESOURCE = "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf";
    private static final String BOLD_RESOURCE     = "/fonts/LiberationSans-Bold.ttf";

    private static volatile byte[] regularFontBytes;
    private static volatile byte[] boldFontBytes;
    private static volatile boolean boldResourceChecked = false;

    private PdfFontSupport() {
    }

    static void preload() {
        getRegularFontBytes();
        tryGetBoldFontBytes();
    }

    /** Print body font: always the bold face so every letter comes out dark. */
    static PDFont loadRegular(PDDocument document) throws IOException {
        return loadBold(document);
    }

    /**
     * Returns a bold Unicode font for the document.
     * Prefers embedded LiberationSans-Bold; falls back to Helvetica-Bold (Standard-14).
     */
    static PDFont loadBold(PDDocument document) throws IOException {
        byte[] boldBytes = tryGetBoldFontBytes();
        if (boldBytes != null) {
            return PDType0Font.load(document, new ByteArrayInputStream(boldBytes), true);
        }
        byte[] regularBytes = getRegularFontBytes();
        if (regularBytes != null) {
            return PDType0Font.load(document, new ByteArrayInputStream(regularBytes), true);
        }
        return PDType1Font.HELVETICA_BOLD;
    }

    /**
     * Draws filled-and-stroked text so bold glyphs print with extra ink on
     * typical POS printers without changing layout metrics.
     */
    static void showHeavyText(PDPageContentStream cs, PDFont font, float size, Color color,
                              float x, float y, String text) throws IOException {
        cs.saveGraphicsState();
        try {
            cs.setRenderingMode(RenderingMode.FILL_STROKE);
            cs.setLineWidth(Math.min(0.32f, Math.max(0.16f, size * 0.032f)));
            cs.setStrokingColor(color);
            cs.setNonStrokingColor(color);
            cs.beginText();
            cs.setFont(font, size);
            cs.newLineAtOffset(x, y);
            cs.showText(text);
            cs.endText();
        } finally {
            cs.restoreGraphicsState();
        }
    }

    // ---- private helpers --------------------------------------------------

    private static byte[] getRegularFontBytes() {
        byte[] bytes = regularFontBytes;
        if (bytes != null) return bytes;

        synchronized (PdfFontSupport.class) {
            bytes = regularFontBytes;
            if (bytes != null) return bytes;

            try (InputStream in = PdfFontSupport.class.getResourceAsStream(REGULAR_RESOURCE)) {
                if (in == null) {
                    throw new IllegalStateException("Bundled PDF font resource missing: " + REGULAR_RESOURCE);
                }
                regularFontBytes = bytes = in.readAllBytes();
                return bytes;
            } catch (IOException e) {
                throw new IllegalStateException("Could not load bundled PDF font resource", e);
            }
        }
    }

    private static byte[] tryGetBoldFontBytes() {
        if (boldResourceChecked) return boldFontBytes;

        synchronized (PdfFontSupport.class) {
            if (boldResourceChecked) return boldFontBytes;
            boldResourceChecked = true;

            try (InputStream in = PdfFontSupport.class.getResourceAsStream(BOLD_RESOURCE)) {
                if (in != null) {
                    boldFontBytes = in.readAllBytes();
                }
            } catch (IOException ignored) {
                // Bold resource absent – Helvetica-Bold fallback used at call site
            }
            return boldFontBytes;
        }
    }
}
