package com.saitech.pos.util.print;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Centralises font loading for PDF generation.
 *
 * <ul>
 *   <li><strong>Regular</strong> – embedded LiberationSans-Regular (full Unicode, body text)</li>
 *   <li><strong>Bold</strong>    – embedded LiberationSans-Bold when the resource is present,
 *                                  otherwise falls back to PDF Standard-14 Helvetica-Bold
 *                                  (always available in every PDF viewer, no embedding needed)</li>
 * </ul>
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

    /** Embeds LiberationSans-Regular into the document for full Unicode body text. */
    static PDFont loadRegular(PDDocument document) throws IOException {
        return PDType0Font.load(document, new ByteArrayInputStream(getRegularFontBytes()), true);
    }

    /**
     * Returns a bold font for the document.
     * Prefers embedded LiberationSans-Bold; falls back to Helvetica-Bold (Standard-14).
     */
    static PDFont loadBold(PDDocument document) throws IOException {
        byte[] boldBytes = tryGetBoldFontBytes();
        if (boldBytes != null) {
            return PDType0Font.load(document, new ByteArrayInputStream(boldBytes), true);
        }
        // Standard-14 Helvetica-Bold: always available, no embedding needed, crisp at all sizes
        return PDType1Font.HELVETICA_BOLD;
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
