package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.awt.Color;
import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public final class ReportPdfExporter {
    private static final float TITLE_FONT_SIZE = 16f;
    private static final float BODY_FONT_SIZE = 9f;
    private static final float SMALL_FONT_SIZE = 8f;
    private static final float HEADER_FONT_SIZE = 8.6f;
    private static final float LINE_GAP = 3f;
    private static final float MARGIN = 34f;
    private static final float CELL_PADDING_X = 4.5f;
    private static final float CELL_PADDING_Y = 4f;
    private static final float SECTION_PADDING = 10f;
    private static final Color TABLE_HEADER_FILL = new Color(235, 242, 247);
    private static final Color TABLE_ROW_ALT_FILL = new Color(249, 251, 253);
    private static final Color BOX_FILL = new Color(245, 248, 250);
    private static final Color ACCENT = new Color(31, 95, 139);
    private static final Color BORDER_COLOR = new Color(210, 219, 227);
    private static final Color TEXT_COLOR = new Color(28, 50, 66);
    private static final Color MUTED_COLOR = new Color(95, 113, 128);

    private ReportPdfExporter() {
    }

    public static void export(ReportPrintDocument document, CompanySettings settings, File file) throws IOException {
        if (document == null || file == null) {
            throw new IllegalArgumentException("Report document and output file are required.");
        }

        try (PDDocument pdf = new PDDocument()) {
            Fonts fonts = Fonts.load(pdf);
            PageSpec spec = resolvePageSpec(document);
            List<Float> columnWidths = computeColumnWidths(document.headers(), document.rows(), spec.tableWidth());
            List<Boolean> numericColumns = detectNumericColumns(document.headers());

            int pageNumber = 1;
            PageContext page = createPage(pdf, spec, document, settings, fonts, columnWidths, pageNumber, true);
            int rowIndex = 0;

            for (List<String> row : document.rows()) {
                RowLayout rowLayout = buildRowLayout(row, columnWidths, fonts.regular(), BODY_FONT_SIZE);
                if (page.cursorY() - rowLayout.height() < spec.footerTop()) {
                    page.close();
                    pageNumber++;
                    page = createPage(pdf, spec, document, settings, fonts, columnWidths, pageNumber, false);
                }
                drawRow(page.content(), page.cursorY(), spec, rowLayout, columnWidths, numericColumns, fonts, rowIndex);
                page.setCursorY(page.cursorY() - rowLayout.height());
                rowIndex++;
            }

            page.close();
            pdf.save(file);
        }
    }

    private static PageContext createPage(PDDocument pdf,
                                          PageSpec spec,
                                          ReportPrintDocument document,
                                          CompanySettings settings,
                                          Fonts fonts,
                                          List<Float> columnWidths,
                                          int pageNumber,
                                          boolean firstPage) throws IOException {
        PDPage page = new PDPage(spec.pageSize());
        pdf.addPage(page);
        PDPageContentStream content = new PDPageContentStream(pdf, page);

        float y = spec.pageSize().getHeight() - MARGIN;
        y = drawHeader(content, settings, document, spec, fonts, y, pageNumber, firstPage);
        y -= 10f;
        y = drawTableHeader(content, spec, document.headers(), columnWidths, fonts, y);
        drawFooter(content, spec, document, fonts, pageNumber);
        return new PageContext(content, y);
    }

    private static float drawHeader(PDPageContentStream content,
                                    CompanySettings settings,
                                    ReportPrintDocument document,
                                    PageSpec spec,
                                    Fonts fonts,
                                    float y,
                                    int pageNumber,
                                    boolean firstPage) throws IOException {
        content.setNonStrokingColor(ACCENT);
        content.addRect(MARGIN, y + 6f, spec.tableWidth(), 5f);
        content.fill();

        String pharmacyName = safe(settings != null ? settings.getPharmacyName() : null, "ArogyaPOS");
        y = drawText(content, fonts.strong(), TITLE_FONT_SIZE, TEXT_COLOR, MARGIN, y, pharmacyName);

        String address = safe(settings != null ? settings.getFullAddress() : null, "");
        if (!address.isBlank()) {
            y = drawWrappedText(content, fonts.regular(), BODY_FONT_SIZE, MUTED_COLOR, MARGIN, y - 2f, spec.tableWidth(), address);
        }

        String contactLine = joinNonBlank(
                settings != null ? settings.getPhone() : null,
                settings != null ? settings.getEmail() : null,
                settings != null ? settings.getWebsite() : null);
        if (!contactLine.isBlank()) {
            y = drawWrappedText(content, fonts.regular(), SMALL_FONT_SIZE, MUTED_COLOR, MARGIN, y - 1f, spec.tableWidth(), contactLine);
        }

        String complianceLine = joinNonBlank(
                settings != null ? settings.getRegulatoryLine() : null,
                settings != null ? settings.getEffectiveFssai() : null);
        if (!complianceLine.isBlank()) {
            y = drawWrappedText(content, fonts.regular(), SMALL_FONT_SIZE, MUTED_COLOR, MARGIN, y - 1f, spec.tableWidth(), complianceLine);
        }

        y -= 9f;
        y = drawText(content, fonts.strong(), 13f, TEXT_COLOR, MARGIN, y,
                safe(document.title(), "Operational Report"));
        drawRightAlignedText(content, fonts.regular(), BODY_FONT_SIZE, MUTED_COLOR,
                spec.pageSize().getWidth() - MARGIN, y, "Page " + pageNumber);

        List<String> metaLines = new ArrayList<>();
        metaLines.add("Workspace: " + safe(document.workspace(), "Operations workspace"));
        metaLines.add("Compliance: " + safe(document.complianceMode(), "Operational review"));
        metaLines.add("Period: " + safe(document.periodLabel(), "-"));
        metaLines.add("Generated On: " + formatDate(document.generatedAt()));
        metaLines.add("Prepared By: " + userDisplay(document.generatedBy()));
        if (document.activeFilter() != null && !document.activeFilter().isBlank()) {
            metaLines.add("Active Filter: " + document.activeFilter().trim());
        }

        if (!firstPage) {
            metaLines = List.of(
                    "Continuation page for " + safe(document.title(), "Operational Report"),
                    "Period: " + safe(document.periodLabel(), "-"),
                    "Prepared By: " + userDisplay(document.generatedBy()));
        }

        y -= 8f;
        y = drawInfoBox(content, fonts, spec, y, metaLines, document.summary(), firstPage ? document.complianceNote() : null);
        return y - 8f;
    }

    private static float drawInfoBox(PDPageContentStream content,
                                     Fonts fonts,
                                     PageSpec spec,
                                     float topY,
                                     List<String> lines,
                                     String emphasis,
                                     String note) throws IOException {
        List<String> allLines = new ArrayList<>();
        for (String line : lines) {
            allLines.addAll(wrapText(line, fonts.regular(), BODY_FONT_SIZE, spec.tableWidth() - (SECTION_PADDING * 2)));
        }
        if (emphasis != null && !emphasis.isBlank()) {
            allLines.addAll(wrapText(emphasis, fonts.strong(), BODY_FONT_SIZE, spec.tableWidth() - (SECTION_PADDING * 2)));
        }
        if (note != null && !note.isBlank()) {
            allLines.addAll(wrapText(note, fonts.regular(), SMALL_FONT_SIZE, spec.tableWidth() - (SECTION_PADDING * 2)));
        }

        float height = (allLines.size() * (BODY_FONT_SIZE + LINE_GAP)) + 18f;
        content.setNonStrokingColor(BOX_FILL);
        content.addRect(MARGIN, topY - height, spec.tableWidth(), height);
        content.fill();
        content.setStrokingColor(BORDER_COLOR);
        content.addRect(MARGIN, topY - height, spec.tableWidth(), height);
        content.stroke();

        float y = topY - 12f;
        int lineIndex = 0;
        for (String line : lines) {
            for (String wrapped : wrapText(line, fonts.regular(), BODY_FONT_SIZE, spec.tableWidth() - (SECTION_PADDING * 2))) {
                y = drawText(content, fonts.regular(), BODY_FONT_SIZE, lineIndex == 0 ? TEXT_COLOR : MUTED_COLOR,
                        MARGIN + SECTION_PADDING, y, wrapped);
            }
            lineIndex++;
        }
        if (emphasis != null && !emphasis.isBlank()) {
            for (String wrapped : wrapText(emphasis, fonts.strong(), BODY_FONT_SIZE, spec.tableWidth() - (SECTION_PADDING * 2))) {
                y = drawText(content, fonts.strong(), BODY_FONT_SIZE, TEXT_COLOR, MARGIN + SECTION_PADDING, y, wrapped);
            }
        }
        if (note != null && !note.isBlank()) {
            for (String wrapped : wrapText(note, fonts.regular(), SMALL_FONT_SIZE, spec.tableWidth() - (SECTION_PADDING * 2))) {
                y = drawText(content, fonts.regular(), SMALL_FONT_SIZE, MUTED_COLOR, MARGIN + SECTION_PADDING, y, wrapped);
            }
        }
        return topY - height;
    }

    private static float drawTableHeader(PDPageContentStream content,
                                         PageSpec spec,
                                         List<String> headers,
                                         List<Float> columnWidths,
                                         Fonts fonts,
                                         float y) throws IOException {
        RowLayout headerLayout = buildRowLayout(headers, columnWidths, fonts.strong(), HEADER_FONT_SIZE);
        float topY = y;
        float x = MARGIN;

        content.setNonStrokingColor(TABLE_HEADER_FILL);
        content.addRect(MARGIN, topY - headerLayout.height(), spec.tableWidth(), headerLayout.height());
        content.fill();

        for (int i = 0; i < columnWidths.size(); i++) {
            float width = columnWidths.get(i);
            drawCellBorder(content, x, topY, width, headerLayout.height());
            drawCellText(content, x, topY, width, headerLayout.height(), headerLayout.lines().get(i),
                    fonts.strong(), HEADER_FONT_SIZE, TEXT_COLOR, false);
            x += width;
        }
        return topY - headerLayout.height();
    }

    private static void drawRow(PDPageContentStream content,
                                float rowTop,
                                PageSpec spec,
                                RowLayout rowLayout,
                                List<Float> columnWidths,
                                List<Boolean> numericColumns,
                                Fonts fonts,
                                int rowIndex) throws IOException {
        float x = MARGIN;
        if (rowIndex % 2 == 1) {
            content.setNonStrokingColor(TABLE_ROW_ALT_FILL);
            content.addRect(MARGIN, rowTop - rowLayout.height(), spec.tableWidth(), rowLayout.height());
            content.fill();
        }
        for (int i = 0; i < columnWidths.size(); i++) {
            float width = columnWidths.get(i);
            drawCellBorder(content, x, rowTop, width, rowLayout.height());
            drawCellText(content, x, rowTop, width, rowLayout.height(),
                    rowLayout.lines().get(i), fonts.regular(), BODY_FONT_SIZE, TEXT_COLOR, numericColumns.get(i));
            x += width;
        }
    }

    private static void drawFooter(PDPageContentStream content,
                                   PageSpec spec,
                                   ReportPrintDocument document,
                                   Fonts fonts,
                                   int pageNumber) throws IOException {
        float footerY = MARGIN - 6f;
        content.setStrokingColor(BORDER_COLOR);
        content.moveTo(MARGIN, footerY + 14f);
        content.lineTo(spec.pageSize().getWidth() - MARGIN, footerY + 14f);
        content.stroke();

        drawText(content, fonts.regular(), SMALL_FONT_SIZE, MUTED_COLOR, MARGIN, footerY + 6f,
                "Computer generated report | Page " + pageNumber);
        drawRightAlignedText(content, fonts.regular(), SMALL_FONT_SIZE, MUTED_COLOR,
                spec.pageSize().getWidth() - MARGIN, footerY + 6f,
                "Generated " + formatDate(document.generatedAt() != null ? document.generatedAt() : LocalDateTime.now()));
    }

    private static RowLayout buildRowLayout(List<String> row,
                                            List<Float> columnWidths,
                                            PDFont font,
                                            float fontSize) throws IOException {
        List<List<String>> allLines = new ArrayList<>();
        float maxHeight = 0f;
        for (int i = 0; i < columnWidths.size(); i++) {
            String value = i < row.size() ? row.get(i) : "";
            List<String> lines = wrapText(value, font, fontSize, columnWidths.get(i) - (CELL_PADDING_X * 2));
            allLines.add(lines);
            maxHeight = Math.max(maxHeight, cellHeight(lines.size(), fontSize));
        }
        return new RowLayout(allLines, maxHeight);
    }

    private static List<Float> computeColumnWidths(List<String> headers,
                                                   List<List<String>> rows,
                                                   float availableWidth) {
        List<Float> widths = new ArrayList<>();
        if (headers == null || headers.isEmpty()) {
            return widths;
        }

        int sampleRows = Math.min(rows.size(), 80);
        for (int i = 0; i < headers.size(); i++) {
            String header = headers.get(i);
            int maxChars = header != null ? header.length() : 10;
            for (int rowIndex = 0; rowIndex < sampleRows; rowIndex++) {
                List<String> row = rows.get(rowIndex);
                if (i < row.size() && row.get(i) != null) {
                    maxChars = Math.max(maxChars, Math.min(42, row.get(i).length()));
                }
            }

            float width;
            if (isDetailHeader(header)) {
                width = clamp((maxChars * 6.3f) + 26f, 145f, 250f);
            } else if (isNumericHeader(header)) {
                width = clamp((maxChars * 5.2f) + 20f, 82f, 118f);
            } else {
                width = clamp((maxChars * 5.8f) + 22f, 102f, 175f);
            }
            widths.add(width);
        }
        normalizeWidths(widths, headers, availableWidth);
        return widths;
    }

    private static void normalizeWidths(List<Float> widths,
                                        List<String> headers,
                                        float availableWidth) {
        float total = sum(widths);
        if (total < availableWidth) {
            float extra = (availableWidth - total) / widths.size();
            for (int i = 0; i < widths.size(); i++) {
                widths.set(i, widths.get(i) + extra);
            }
            return;
        }

        while (total > availableWidth + 0.5f) {
            float shrinkable = 0f;
            for (int i = 0; i < widths.size(); i++) {
                shrinkable += Math.max(0f, widths.get(i) - minWidth(headers.get(i)));
            }
            if (shrinkable <= 0f) {
                break;
            }

            float overshoot = total - availableWidth;
            for (int i = 0; i < widths.size(); i++) {
                float current = widths.get(i);
                float currentShrinkable = Math.max(0f, current - minWidth(headers.get(i)));
                if (currentShrinkable <= 0f) {
                    continue;
                }
                float reduction = overshoot * (currentShrinkable / shrinkable);
                widths.set(i, Math.max(minWidth(headers.get(i)), current - reduction));
            }
            total = sum(widths);
        }
    }

    private static List<Boolean> detectNumericColumns(List<String> headers) {
        List<Boolean> result = new ArrayList<>();
        for (String header : headers) {
            result.add(isNumericHeader(header));
        }
        return result;
    }

    private static boolean isNumericHeader(String header) {
        String normalized = header == null ? "" : header.trim().toLowerCase();
        return normalized.contains("qty")
                || normalized.contains("amount")
                || normalized.contains("value")
                || normalized.contains("tax")
                || normalized.contains("gst")
                || normalized.contains("rate")
                || normalized.contains("mrp")
                || normalized.contains("discount")
                || normalized.contains("balance")
                || normalized.contains("stock")
                || normalized.contains("count")
                || normalized.contains("net")
                || normalized.contains("total");
    }

    private static boolean isDetailHeader(String header) {
        String normalized = header == null ? "" : header.trim().toLowerCase();
        return normalized.contains("item")
                || normalized.contains("medicine")
                || normalized.contains("name")
                || normalized.contains("vendor")
                || normalized.contains("customer")
                || normalized.contains("doctor")
                || normalized.contains("description")
                || normalized.contains("generic")
                || normalized.contains("invoice");
    }

    private static float minWidth(String header) {
        if (isDetailHeader(header)) {
            return 132f;
        }
        if (isNumericHeader(header)) {
            return 78f;
        }
        return 94f;
    }

    private static List<String> wrapText(String text, PDFont font, float fontSize, float maxWidth) throws IOException {
        String safeText = sanitize(text == null || text.isBlank() ? "-" : text).replace('\r', ' ');
        List<String> lines = new ArrayList<>();
        for (String paragraph : safeText.split("\n")) {
            wrapParagraph(paragraph, font, fontSize, maxWidth, lines);
        }
        if (lines.isEmpty()) {
            lines.add("-");
        }
        return lines;
    }

    private static void wrapParagraph(String paragraph,
                                      PDFont font,
                                      float fontSize,
                                      float maxWidth,
                                      List<String> lines) throws IOException {
        String trimmed = paragraph == null ? "" : paragraph.trim();
        if (trimmed.isEmpty()) {
            lines.add("");
            return;
        }

        StringBuilder current = new StringBuilder();
        for (String word : trimmed.split("\\s+")) {
            if (current.length() == 0) {
                appendWord(font, fontSize, maxWidth, lines, current, word);
                continue;
            }

            String candidate = current + " " + word;
            if (textWidth(font, fontSize, candidate) <= maxWidth) {
                current.append(' ').append(word);
            } else {
                lines.add(current.toString());
                current.setLength(0);
                appendWord(font, fontSize, maxWidth, lines, current, word);
            }
        }
        if (current.length() > 0) {
            lines.add(current.toString());
        }
    }

    private static void appendWord(PDFont font,
                                   float fontSize,
                                   float maxWidth,
                                   List<String> lines,
                                   StringBuilder current,
                                   String word) throws IOException {
        if (textWidth(font, fontSize, word) <= maxWidth) {
            current.append(word);
            return;
        }

        StringBuilder fragment = new StringBuilder();
        for (char c : word.toCharArray()) {
            String candidate = fragment.toString() + c;
            if (textWidth(font, fontSize, candidate) > maxWidth && fragment.length() > 0) {
                lines.add(fragment.toString());
                fragment.setLength(0);
            }
            fragment.append(c);
        }

        if (fragment.length() > 0) {
            current.append(fragment);
        }
    }

    private static void drawCellText(PDPageContentStream content,
                                     float x,
                                     float topY,
                                     float width,
                                     float height,
                                     List<String> lines,
                                     PDFont font,
                                     float fontSize,
                                     Color color,
                                     boolean rightAligned) throws IOException {
        float textY = topY - CELL_PADDING_Y - fontSize;
        for (String line : lines) {
            if (textY < topY - height + CELL_PADDING_Y) {
                break;
            }
            float textX = x + CELL_PADDING_X;
            if (rightAligned) {
                textX = x + width - CELL_PADDING_X - textWidth(font, fontSize, line);
            }
            drawText(content, font, fontSize, color, textX, textY, line);
            textY -= (fontSize + LINE_GAP);
        }
    }

    private static void drawCellBorder(PDPageContentStream content,
                                       float x,
                                       float topY,
                                       float width,
                                       float height) throws IOException {
        content.setStrokingColor(BORDER_COLOR);
        content.addRect(x, topY - height, width, height);
        content.stroke();
    }

    private static float drawWrappedText(PDPageContentStream content,
                                         PDFont font,
                                         float fontSize,
                                         Color color,
                                         float x,
                                         float y,
                                         float maxWidth,
                                         String text) throws IOException {
        float currentY = y;
        for (String line : wrapText(text, font, fontSize, maxWidth)) {
            currentY = drawText(content, font, fontSize, color, x, currentY, line);
        }
        return currentY;
    }

    private static float drawText(PDPageContentStream content,
                                  PDFont font,
                                  float fontSize,
                                  Color color,
                                  float x,
                                  float y,
                                  String text) throws IOException {
        content.beginText();
        content.setFont(font, fontSize);
        content.setNonStrokingColor(color);
        content.newLineAtOffset(x, y);
        content.showText(sanitize(text));
        content.endText();
        return y - (fontSize + LINE_GAP);
    }

    private static void drawRightAlignedText(PDPageContentStream content,
                                             PDFont font,
                                             float fontSize,
                                             Color color,
                                             float rightX,
                                             float y,
                                             String text) throws IOException {
        String safeText = sanitize(text);
        drawText(content, font, fontSize, color, rightX - textWidth(font, fontSize, safeText), y, safeText);
    }

    private static float textWidth(PDFont font, float fontSize, String text) throws IOException {
        return font.getStringWidth(sanitize(text)) / 1000f * fontSize;
    }

    private static float cellHeight(int lineCount, float fontSize) {
        return (lineCount * (fontSize + LINE_GAP)) + (CELL_PADDING_Y * 2);
    }

    private static float sum(List<Float> values) {
        float total = 0f;
        for (Float value : values) {
            total += value;
        }
        return total;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String joinNonBlank(String... parts) {
        List<String> values = new ArrayList<>();
        for (String part : parts) {
            if (part != null && !part.isBlank()) {
                values.add(part.trim());
            }
        }
        return String.join(" | ", values);
    }

    private static String formatDate(LocalDateTime value) {
        return value != null ? value.format(DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a")) : "-";
    }

    private static String userDisplay(String username) {
        return safe(username, "System");
    }

    private static String sanitize(String value) {
        StringBuilder builder = new StringBuilder();
        String text = value == null ? "" : value;
        for (char c : text.toCharArray()) {
            if (!Character.isISOControl(c) || c == '\t' || c == '\n') {
                builder.append(c == '\t' ? ' ' : c);
            }
        }
        return builder.toString();
    }

    private static PageSpec resolvePageSpec(ReportPrintDocument document) {
        boolean landscape = document.headers().size() >= 7;
        PDRectangle pageSize = landscape
                ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth())
                : PDRectangle.A4;
        return new PageSpec(pageSize, pageSize.getWidth() - (MARGIN * 2), MARGIN + 28f);
    }

    private record PageSpec(PDRectangle pageSize, float tableWidth, float footerTop) {
    }

    private static final class PageContext {
        private final PDPageContentStream content;
        private float cursorY;

        private PageContext(PDPageContentStream content, float cursorY) {
            this.content = content;
            this.cursorY = cursorY;
        }

        private PDPageContentStream content() {
            return content;
        }

        private float cursorY() {
            return cursorY;
        }

        private void setCursorY(float cursorY) {
            this.cursorY = cursorY;
        }

        private void close() throws IOException {
            content.close();
        }
    }

    private record RowLayout(List<List<String>> lines, float height) {
    }

    private record Fonts(PDFont regular, PDFont strong) {
        private static Fonts load(PDDocument pdf) throws IOException {
            PDFont regular = PdfFontSupport.loadRegular(pdf);
            return new Fonts(regular, regular);
        }
    }
}
