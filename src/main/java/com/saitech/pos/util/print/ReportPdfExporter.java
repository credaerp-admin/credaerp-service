package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;

import java.awt.Color;
import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public final class ReportPdfExporter {
    private static final PDFont FONT = PDType1Font.HELVETICA;
    private static final PDFont FONT_BOLD = PDType1Font.HELVETICA_BOLD;
    private static final float TITLE_FONT_SIZE = 16f;
    private static final float BODY_FONT_SIZE = 9f;
    private static final float SMALL_FONT_SIZE = 8f;
    private static final float HEADER_FONT_SIZE = 8.5f;
    private static final float LINE_GAP = 3f;
    private static final float MARGIN = 34f;
    private static final float CELL_PADDING_X = 4f;
    private static final float CELL_PADDING_Y = 4f;
    private static final float MIN_COLUMN_WIDTH = 58f;
    private static final float MAX_COLUMN_WIDTH = 180f;
    private static final Color TABLE_HEADER_FILL = new Color(235, 242, 247);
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
            PageSpec spec = resolvePageSpec(document);
            List<Float> columnWidths = computeColumnWidths(document.headers(), document.rows(), spec.tableWidth());

            PageContext page = createPage(pdf, spec, document, settings, 1, true, columnWidths);
            int pageNumber = 1;

            for (List<String> row : document.rows()) {
                RowLayout rowLayout = buildRowLayout(row, columnWidths);
                if (page.cursorY() - rowLayout.height() < spec.footerTop()) {
                    page.close();
                    pageNumber++;
                    page = createPage(pdf, spec, document, settings, pageNumber, false, columnWidths);
                }
                drawRow(page, spec, rowLayout, columnWidths);
            }

            page.close();
            pdf.save(file);
        }
    }

    private static PageContext createPage(PDDocument pdf,
                                          PageSpec spec,
                                          ReportPrintDocument document,
                                          CompanySettings settings,
                                          int pageNumber,
                                          boolean firstPage,
                                          List<Float> columnWidths) throws IOException {
        PDPage page = new PDPage(spec.pageSize());
        pdf.addPage(page);
        PDPageContentStream content = new PDPageContentStream(pdf, page);

        float y = spec.pageSize().getHeight() - MARGIN;

        y = drawHeader(content, settings, document, spec, y, pageNumber, firstPage);
        y -= 10f;
        y = drawTableHeader(content, spec, document.headers(), columnWidths, y);

        drawFooter(content, spec, document, pageNumber);
        return new PageContext(content, y);
    }

    private static float drawHeader(PDPageContentStream content,
                                    CompanySettings settings,
                                    ReportPrintDocument document,
                                    PageSpec spec,
                                    float y,
                                    int pageNumber,
                                    boolean firstPage) throws IOException {
        String pharmacyName = safe(settings != null ? settings.getPharmacyName() : null, "ArogyaPOS");
        y = drawText(content, FONT_BOLD, TITLE_FONT_SIZE, TEXT_COLOR, MARGIN, y, pharmacyName);

        String address = safe(settings != null ? settings.getFullAddress() : null, "");
        if (!address.isBlank()) {
            y = drawWrappedText(content, FONT, BODY_FONT_SIZE, MUTED_COLOR, MARGIN, y - 4f, spec.tableWidth(), address);
        }

        String contactLine = joinNonBlank(
                settings != null ? settings.getPhone() : null,
                settings != null ? settings.getEmail() : null,
                settings != null ? settings.getWebsite() : null);
        if (!contactLine.isBlank()) {
            y = drawWrappedText(content, FONT, SMALL_FONT_SIZE, MUTED_COLOR, MARGIN, y - 2f, spec.tableWidth(), contactLine);
        }

        String complianceLine = joinNonBlank(
                settings != null ? settings.getRegulatoryLine() : null,
                settings != null ? settings.getEffectiveFssai() : null);
        if (!complianceLine.isBlank()) {
            y = drawWrappedText(content, FONT, SMALL_FONT_SIZE, MUTED_COLOR, MARGIN, y - 2f, spec.tableWidth(), complianceLine);
        }

        y -= 8f;
        String title = safe(document.title(), "Operational Report");
        y = drawText(content, FONT_BOLD, 13f, TEXT_COLOR, MARGIN, y, title);
        drawRightAlignedText(content, FONT_BOLD, BODY_FONT_SIZE, MUTED_COLOR,
                spec.pageSize().getWidth() - MARGIN, y, "Page " + pageNumber);

        if (firstPage) {
            List<String> introLines = new ArrayList<>();
            introLines.add("Workspace: " + safe(document.workspace(), "Operations workspace"));
            introLines.add("Compliance: " + safe(document.complianceMode(), "Operational review"));
            introLines.add("Period: " + safe(document.periodLabel(), "-"));
            introLines.add("Generated On: " + formatDate(document.generatedAt()));
            introLines.add("Prepared By: " + userDisplay(document.generatedBy()));
            if (document.activeFilter() != null && !document.activeFilter().isBlank()) {
                introLines.add("Active Filter: " + document.activeFilter().trim());
            }

            y -= 6f;
            for (String line : introLines) {
                y = drawWrappedText(content, FONT, BODY_FONT_SIZE, TEXT_COLOR, MARGIN, y, spec.tableWidth(), line);
            }

            if (document.description() != null && !document.description().isBlank()) {
                y -= 4f;
                y = drawWrappedText(content, FONT, BODY_FONT_SIZE, MUTED_COLOR, MARGIN, y, spec.tableWidth(), document.description());
            }
            if (document.summary() != null && !document.summary().isBlank()) {
                y -= 4f;
                y = drawWrappedText(content, FONT_BOLD, BODY_FONT_SIZE, TEXT_COLOR, MARGIN, y, spec.tableWidth(), document.summary());
            }
            if (document.complianceNote() != null && !document.complianceNote().isBlank()) {
                y -= 4f;
                y = drawWrappedText(content, FONT, SMALL_FONT_SIZE, MUTED_COLOR, MARGIN, y, spec.tableWidth(), document.complianceNote());
            }
        } else {
            String period = safe(document.periodLabel(), "-");
            y -= 6f;
            y = drawWrappedText(content, FONT, BODY_FONT_SIZE, MUTED_COLOR, MARGIN, y, spec.tableWidth(),
                    "Continuation page for " + title + " | Period: " + period);
        }

        return y - 10f;
    }

    private static float drawTableHeader(PDPageContentStream content,
                                         PageSpec spec,
                                         List<String> headers,
                                         List<Float> columnWidths,
                                         float y) throws IOException {
        RowLayout headerLayout = buildRowLayout(headers, columnWidths);
        float headerTop = y;
        float x = MARGIN;

        content.setNonStrokingColor(TABLE_HEADER_FILL);
        content.addRect(MARGIN, headerTop - headerLayout.height(), spec.tableWidth(), headerLayout.height());
        content.fill();

        for (int i = 0; i < columnWidths.size(); i++) {
            float width = columnWidths.get(i);
            drawCellBorder(content, x, headerTop, width, headerLayout.height());
            List<String> lines = headerLayout.lines().get(i);
            drawCellText(content, x, headerTop, width, headerLayout.height(), lines, FONT_BOLD, HEADER_FONT_SIZE, TEXT_COLOR);
            x += width;
        }
        return headerTop - headerLayout.height();
    }

    private static void drawRow(PageContext page,
                                PageSpec spec,
                                RowLayout rowLayout,
                                List<Float> columnWidths) throws IOException {
        float rowTop = page.cursorY();
        float x = MARGIN;
        for (int i = 0; i < columnWidths.size(); i++) {
            float width = columnWidths.get(i);
            drawCellBorder(page.content(), x, rowTop, width, rowLayout.height());
            drawCellText(page.content(), x, rowTop, width, rowLayout.height(),
                    rowLayout.lines().get(i), FONT, BODY_FONT_SIZE, TEXT_COLOR);
            x += width;
        }
        page.setCursorY(rowTop - rowLayout.height());
    }

    private static void drawFooter(PDPageContentStream content,
                                   PageSpec spec,
                                   ReportPrintDocument document,
                                   int pageNumber) throws IOException {
        float footerY = MARGIN - 6f;
        String footerLeft = "Computer generated report | Page " + pageNumber;
        String footerRight = "Generated " + formatDate(document.generatedAt() != null ? document.generatedAt() : LocalDateTime.now());

        content.setStrokingColor(BORDER_COLOR);
        content.moveTo(MARGIN, footerY + 14f);
        content.lineTo(spec.pageSize().getWidth() - MARGIN, footerY + 14f);
        content.stroke();

        drawText(content, FONT, SMALL_FONT_SIZE, MUTED_COLOR, MARGIN, footerY + 6f, footerLeft);
        drawRightAlignedText(content, FONT, SMALL_FONT_SIZE, MUTED_COLOR,
                spec.pageSize().getWidth() - MARGIN, footerY + 6f, footerRight);
    }

    private static RowLayout buildRowLayout(List<String> row, List<Float> columnWidths) throws IOException {
        List<List<String>> allLines = new ArrayList<>();
        float maxHeight = 0f;

        for (int i = 0; i < columnWidths.size(); i++) {
            String value = i < row.size() ? row.get(i) : "";
            List<String> lines = wrapText(value, FONT, BODY_FONT_SIZE, columnWidths.get(i) - (CELL_PADDING_X * 2));
            allLines.add(lines);
            maxHeight = Math.max(maxHeight, cellHeight(lines.size(), BODY_FONT_SIZE));
        }

        return new RowLayout(allLines, maxHeight);
    }

    private static List<Float> computeColumnWidths(List<String> headers, List<List<String>> rows, float availableWidth) {
        int columnCount = Math.max(1, headers.size());
        List<Float> widths = new ArrayList<>();
        int sampleRows = Math.min(rows.size(), 80);

        for (int i = 0; i < columnCount; i++) {
            int maxChars = safe(headers.size() > i ? headers.get(i) : "", "Column").length();
            for (int rowIndex = 0; rowIndex < sampleRows; rowIndex++) {
                List<String> row = rows.get(rowIndex);
                if (i < row.size() && row.get(i) != null) {
                    maxChars = Math.max(maxChars, row.get(i).length());
                }
            }
            float estimated = Math.max(MIN_COLUMN_WIDTH, Math.min(MAX_COLUMN_WIDTH, (maxChars * 4.8f) + (CELL_PADDING_X * 2)));
            widths.add(estimated);
        }

        normalizeWidths(widths, availableWidth);
        return widths;
    }

    private static void normalizeWidths(List<Float> widths, float availableWidth) {
        float totalWidth = sum(widths);
        if (totalWidth < availableWidth) {
            float extraPerColumn = (availableWidth - totalWidth) / widths.size();
            for (int i = 0; i < widths.size(); i++) {
                widths.set(i, widths.get(i) + extraPerColumn);
            }
            return;
        }

        while (totalWidth > availableWidth + 0.5f) {
            float shrinkable = 0f;
            for (float width : widths) {
                shrinkable += Math.max(0f, width - MIN_COLUMN_WIDTH);
            }
            if (shrinkable <= 0f) {
                break;
            }

            float overshoot = totalWidth - availableWidth;
            for (int i = 0; i < widths.size(); i++) {
                float current = widths.get(i);
                float currentShrinkable = Math.max(0f, current - MIN_COLUMN_WIDTH);
                if (currentShrinkable <= 0f) {
                    continue;
                }
                float reduction = overshoot * (currentShrinkable / shrinkable);
                widths.set(i, Math.max(MIN_COLUMN_WIDTH, current - reduction));
            }
            totalWidth = sum(widths);
        }
    }

    private static List<String> wrapText(String text, PDFont font, float fontSize, float maxWidth) throws IOException {
        String safeText = safe(text, "-").replace('\r', ' ');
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
                                     Color color) throws IOException {
        float lineHeight = fontSize + LINE_GAP;
        float textY = topY - CELL_PADDING_Y - fontSize;
        for (String line : lines) {
            if (textY < topY - height + CELL_PADDING_Y) {
                break;
            }
            drawText(content, font, fontSize, color, x + CELL_PADDING_X, textY, line);
            textY -= lineHeight;
        }
    }

    private static void drawCellBorder(PDPageContentStream content, float x, float topY, float width, float height) throws IOException {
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
        List<String> lines = wrapText(text, font, fontSize, maxWidth);
        float currentY = y;
        for (String line : lines) {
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
        float width = textWidth(font, fontSize, safeText);
        drawText(content, font, fontSize, color, rightX - width, y, safeText);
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

    @SuppressWarnings("unused")
    private static String formatDate(LocalDate value) {
        return value != null ? value.format(DateTimeFormatter.ofPattern("dd MMM yyyy")) : "-";
    }

    private static String userDisplay(String username) {
        return safe(username, "System");
    }

    private static String sanitize(String value) {
        StringBuilder builder = new StringBuilder();
        String text = value == null ? "" : value;
        for (char c : text.toCharArray()) {
            if (c >= 32 && c <= 126) {
                builder.append(c);
            } else if (c == '\t') {
                builder.append(' ');
            } else {
                builder.append('?');
            }
        }
        return builder.toString();
    }

    private static PageSpec resolvePageSpec(ReportPrintDocument document) {
        boolean landscape = document.headers().size() >= 6;
        PDRectangle pageSize = landscape
                ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth())
                : PDRectangle.A4;
        float tableWidth = pageSize.getWidth() - (MARGIN * 2);
        float footerTop = MARGIN + 24f;
        return new PageSpec(pageSize, tableWidth, footerTop);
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
}
