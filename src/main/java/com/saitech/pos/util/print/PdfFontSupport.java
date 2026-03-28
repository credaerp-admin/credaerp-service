package com.saitech.pos.util.print;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

final class PdfFontSupport {
    private static final String FONT_RESOURCE = "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf";
    private static volatile byte[] regularFontBytes;

    private PdfFontSupport() {
    }

    static void preload() {
        getRegularFontBytes();
    }

    static PDFont loadRegular(PDDocument document) throws IOException {
        return PDType0Font.load(document, new ByteArrayInputStream(getRegularFontBytes()), true);
    }

    private static byte[] getRegularFontBytes() {
        byte[] bytes = regularFontBytes;
        if (bytes != null) {
            return bytes;
        }

        synchronized (PdfFontSupport.class) {
            bytes = regularFontBytes;
            if (bytes != null) {
                return bytes;
            }

            try (InputStream in = PdfFontSupport.class.getResourceAsStream(FONT_RESOURCE)) {
                if (in == null) {
                    throw new IllegalStateException("Bundled PDF font resource missing: " + FONT_RESOURCE);
                }
                regularFontBytes = bytes = in.readAllBytes();
                return bytes;
            } catch (IOException e) {
                throw new IllegalStateException("Could not load bundled PDF font resource", e);
            }
        }
    }
}
