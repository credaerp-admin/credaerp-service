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
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public final class TransactionPdfExporter {
    private static final float TITLE_FONT_SIZE = 16f;
    private static final float BODY_FONT_SIZE = 9.2f;
    private static final float SMALL_FONT_SIZE = 8f;
    private static final float HEADER_FONT_SIZE = 8.8f;
    private static final float LINE_GAP = 3f;
    private static final float MARGIN = 34f;
    private static final float CELL_PADDING_X = 4.5f;
    private static final float CELL_PADDING_Y = 4.5f;
    private static final float INFO_GAP = 10f;
    private static final float FOOTER_SPACE = 40f;
    private static final float SIGNATURE_BLOCK_HEIGHT = 70f;
    private static final Color TABLE_HEADER_FILL = new Color(235, 242, 247);
    private static final Color TABLE_ROW_ALT_FILL = new Color(249, 251, 253);
    private static final Color BOX_FILL = new Color(245, 248, 250);
    private static final Color NOTICE_FILL = new Color(255, 248, 244);
    private static final Color BORDER_COLOR = new Color(210, 219, 227);
    private static final Color TEXT_COLOR = new Color(28, 50, 66);
    private static final Color MUTED_COLOR = new Color(95, 113, 128);

    private TransactionPdfExporter() {
    }

    public static void export(TransactionPrintDocument document, CompanySettings settings, File file) throws IOException {
        if (document == null || file == null) {
            throw new IllegalArgumentException("Document and output file are required.");
        }

        try (PDDocument pdf = new PDDocument()) {
            Fonts fonts = Fonts.load(pdf);
            List<Float> widths = normalizeWidths(document.columns(), PDRectangle.A4.getWidth() - (MARGIN * 2));

            int pageNumber = 1;
            PageContext page = createPage(pdf, settings, document, fonts, widths, pageNumber, true);

            if (document.hasTable()) {
                for (int rowIndex = 0; rowIndex < document.rows().size(); rowIndex++) {
                    List<String> row = document.rows().get(rowIndex);
                    RowLayout rowLayout = buildRowLayout(row, widths, fonts.regular(), BODY_FONT_SIZE);
                    if (page.cursorY() - rowLayout.height() < MARGIN + FOOTER_SPACE + 120f) {
                        page.close();
                        pageNumber++;
                        page = createPage(pdf, settings, document, fonts, widths, pageNumber, false);
                    }
                    drawRow(page.content(), page.cursorY(), widths, rowLayout, document.columns(), fonts, false, rowIndex);
                    page.setCursorY(page.cursorY() - rowLayout.height());
                }
            }

            float footerBlockHeight = estimateFooterBlockHeight(document, fonts);
            if (page.cursorY() - footerBlockHeight < MARGIN + FOOTER_SPACE) {
                page.close();
                pageNumber++;
                page = createPage(pdf, settings, document, fonts, widths, pageNumber, false);
            }

            float y = page.cursorY();
            y = drawTotalsSection(page.content(), document, fonts, y);
            y = drawNoticeSection(page.content(), document, fonts, y);
            y = drawNotesSection(page.content(), document, fonts, y);
            drawSignatureSection(page.content(), settings, fonts, y);

            page.close();
            pdf.save(file);
        }
    }

    private static PageContext createPage(PDDocument pdf,
                                          CompanySettings settings,
                                          TransactionPrintDocument document,
                                          Fonts fonts,
                                          List<Float> widths,
                                          int pageNumber,
                                          boolean firstPage) throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        pdf.addPage(page);
        PDPageContentStream content = new PDPageContentStream(pdf, page);
        float y = page.getMediaBox().getHeight() - MARGIN;

        y = drawHeader(content, settings, document, fonts, y, pageNumber, firstPage);
        if (!document.infoFields().isEmpty()) {
            y -= 8f;
            y = drawInfoGrid(content, document.infoFields(), fonts, y, firstPage);
        }

        if (document.hasTable()) {
            y -= 10f;
            y = drawText(content, fonts.strong(), 11f, TEXT_COLOR, MARGIN, y, document.tableTitle());
            y -= 8f;
            y = drawRow(content, y, widths, buildHeaderLayout(document.columns(), widths, fonts),
                    document.columns(), fonts, true, -1);
        }

        drawFooter(content, fonts, pageNumber);
        return new PageContext(content, y - 2f);
    }

    private static float drawHeader(PDPageContentStream content,
                                    CompanySettings settings,
                                    TransactionPrintDocument document,
                                    Fonts fonts,
                                    float y,
                                    int pageNumber,
                                    boolean firstPage) throws IOException {
        Color accent = parseAccent(document.accentColor());
        content.setNonStrokingColor(accent);
        content.addRect(MARGIN, y + 6f, PDRectangle.A4.getWidth() - (MARGIN * 2), 5f);
        content.fill();

        String pharmacyName = safe(settings != null ? settings.getPharmacyName() : null, "ArogyaPOS");
        y = drawText(content, fonts.strong(), TITLE_FONT_SIZE, TEXT_COLOR, MARGIN, y, pharmacyName);

        String address = safe(settings != null ? settings.getFullAddress() : null, "");
        if (!address.isBlank()) {
            y = drawWrappedText(content, fonts.regular(), BODY_FONT_SIZE, MUTED_COLOR, MARGIN, y - 3f,
                    PDRectangle.A4.getWidth() - (MARGIN * 2), address);
        }

        String contactLine = joinNonBlank(
                settings != null ? settings.getPhone() : null,
                settings != null ? settings.getEmail() : null,
                settings != null ? settings.getWebsite() : null);
        if (!contactLine.isBlank()) {
            y = drawWrappedText(content, fonts.regular(), SMALL_FONT_SIZE, MUTED_COLOR, MARGIN, y - 2f,
                    PDRectangle.A4.getWidth() - (MARGIN * 2), contactLine);
        }

        String complianceLine = joinNonBlank(
                settings != null ? settings.getRegulatoryLine() : null,
                settings != null ? settings.getEffectiveFssai() : null);
        if (!complianceLine.isBlank()) {
            y = drawWrappedText(content, fonts.regular(), SMALL_FONT_SIZE, MUTED_COLOR, MARGIN, y - 2f,
                    PDRectangle.A4.getWidth() - (MARGIN * 2), complianceLine);
        }

        y -= 10f;
        y = drawText(content, fonts.strong(), 13f, TEXT_COLOR, MARGIN, y, document.title());
        drawRightAlignedText(content, fonts.regular(), BODY_FONT_SIZE, MUTED_COLOR,
                PDRectangle.A4.getWidth() - MARGIN, y, "Page " + pageNumber);

        if (!firstPage) {
            y -= 6f;
            y = drawWrappedText(content, fonts.regular(), BODY_FONT_SIZE, MUTED_COLOR, MARGIN, y,
                    PDRectangle.A4.getWidth() - (MARGIN * 2),
                    "Continuation page. Line items and totals continue from the previous page.");
        }
        return y;
    }

    private static float drawInfoGrid(PDPageContentStream content,
                                      List<TransactionPrintDocument.InfoField> fields,
                                      Fonts fonts,
                                      float topY,
                                      boolean firstPage) throws IOException {
        List<TransactionPrintDocument.InfoField> visibleFields = fields;
        if (!firstPage && fields.size() > 4) {
            visibleFields = new ArrayList<>(fields.subList(0, 4));
            visibleFields.add(new TransactionPrintDocument.InfoField("Status", "Continuation page"));
        }

        float columnWidth = (PDRectangle.A4.getWidth() - (MARGIN * 2) - INFO_GAP) / 2f;
        float y = topY;

        for (int i = 0; i < visibleFields.size(); i += 2) {
            TransactionPrintDocument.InfoField left = visibleFields.get(i);
            TransactionPrintDocument.InfoField right = i + 1 < visibleFields.size() ? visibleFields.get(i + 1) : null;

            BoxLayout leftBox = layoutInfoBox(left, columnWidth, fonts);
            BoxLayout rightBox = right != null ? layoutInfoBox(right, columnWidth, fonts) : null;
            float rowHeight = Math.max(leftBox.height(), rightBox != null ? rightBox.height() : leftBox.height());

            drawInfoBox(content, leftBox, fonts, MARGIN, y, columnWidth, rowHeight);
            if (rightBox != null) {
                drawInfoBox(content, rightBox, fonts, MARGIN + columnWidth + INFO_GAP, y, columnWidth, rowHeight);
            }
            y -= rowHeight + 8f;
        }
        return y;
    }

    private static BoxLayout layoutInfoBox(TransactionPrintDocument.InfoField field,
                                           float width,
                                           Fonts fonts) throws IOException {
        List<String> valueLines = wrapText(field.value(), fonts.regular(), BODY_FONT_SIZE, width - 16f);
        float height = 10f + lineHeight(HEADER_FONT_SIZE) + 4f + (valueLines.size() * lineHeight(BODY_FONT_SIZE)) + 8f;
        return new BoxLayout(field.label(), valueLines, height);
    }

    private static void drawInfoBox(PDPageContentStream content,
                                    BoxLayout box,
                                    Fonts fonts,
                                    float x,
                                    float topY,
                                    float width,
                                    float height) throws IOException {
        content.setNonStrokingColor(BOX_FILL);
        content.addRect(x, topY - height, width, height);
        content.fill();
        content.setStrokingColor(BORDER_COLOR);
        content.addRect(x, topY - height, width, height);
        content.stroke();

        float textY = topY - 12f;
        textY = drawText(content, fonts.strong(), HEADER_FONT_SIZE, MUTED_COLOR, x + 8f, textY, box.label());
        textY -= 3f;
        for (String line : box.lines()) {
            textY = drawText(content, fonts.regular(), BODY_FONT_SIZE, TEXT_COLOR, x + 8f, textY, line);
        }
    }

    private static RowLayout buildHeaderLayout(List<TransactionPrintDocument.Column> columns,
                                               List<Float> widths,
                                               Fonts fonts) throws IOException {
        List<String> headers = columns.stream().map(TransactionPrintDocument.Column::title).toList();
        return buildRowLayout(headers, widths, fonts.strong(), HEADER_FONT_SIZE);
    }

    private static RowLayout buildRowLayout(List<String> row,
                                            List<Float> widths,
                                            PDFont font,
                                            float fontSize) throws IOException {
        List<List<String>> allLines = new ArrayList<>();
        float maxHeight = 0f;
        for (int i = 0; i < widths.size(); i++) {
            String value = i < row.size() ? row.get(i) : "";
            List<String> lines = wrapText(value, font, fontSize, widths.get(i) - (CELL_PADDING_X * 2));
            allLines.add(lines);
            maxHeight = Math.max(maxHeight, cellHeight(lines.size(), fontSize));
        }
        return new RowLayout(allLines, maxHeight);
    }

    private static float drawRow(PDPageContentStream content,
                                 float topY,
                                 List<Float> widths,
                                 RowLayout rowLayout,
                                 List<TransactionPrintDocument.Column> columns,
                                 Fonts fonts,
                                 boolean header,
                                 int rowIndex) throws IOException {
        float x = MARGIN;
        if (header) {
            content.setNonStrokingColor(TABLE_HEADER_FILL);
            content.addRect(MARGIN, topY - rowLayout.height(), sum(widths), rowLayout.height());
            content.fill();
        } else if (rowIndex % 2 == 1) {
            content.setNonStrokingColor(TABLE_ROW_ALT_FILL);
            content.addRect(MARGIN, topY - rowLayout.height(), sum(widths), rowLayout.height());
            content.fill();
        }
        for (int i = 0; i < widths.size(); i++) {
            float width = widths.get(i);
            drawCellBorder(content, x, topY, width, rowLayout.height());
            drawCellText(content, x, topY, width, rowLayout.height(), rowLayout.lines().get(i),
                    header ? fonts.strong() : fonts.regular(),
                    header ? HEADER_FONT_SIZE : BODY_FONT_SIZE,
                    header ? MUTED_COLOR : TEXT_COLOR,
                    !header && i < columns.size() && columns.get(i).numeric());
            x += width;
        }
        return topY - rowLayout.height();
    }

    private static float drawTotalsSection(PDPageContentStream content,
                                           TransactionPrintDocument document,
                                           Fonts fonts,
                                           float topY) throws IOException {
        float x = MARGIN + 250f;
        float width = PDRectangle.A4.getWidth() - x - MARGIN;
        List<TransactionPrintDocument.TotalLine> totals = document.totals();
        float boxHeight = 18f + (totals.size() * 16f) + 32f;
        if (!totals.isEmpty()) {
            boxHeight += 14f;
        }

        content.setNonStrokingColor(BOX_FILL);
        content.addRect(x, topY - boxHeight, width, boxHeight);
        content.fill();
        content.setStrokingColor(BORDER_COLOR);
        content.addRect(x, topY - boxHeight, width, boxHeight);
        content.stroke();

        float y = topY - 14f;
        for (TransactionPrintDocument.TotalLine total : totals) {
            y = drawText(content, fonts.regular(), BODY_FONT_SIZE, MUTED_COLOR, x + 12f, y, total.label());
            drawRightAlignedText(content, fonts.strong(), BODY_FONT_SIZE, TEXT_COLOR, x + width - 12f, y,
                    PrintDesignSupport.formatCurrency(total.amount()));
            y -= 12f;
        }
        if (!totals.isEmpty()) {
            content.moveTo(x + 12f, y);
            content.lineTo(x + width - 12f, y);
            content.stroke();
            y -= 10f;
        }

        y = drawText(content, fonts.strong(), SMALL_FONT_SIZE, MUTED_COLOR, x + 12f, y,
                document.emphasisLabel().toUpperCase());
        drawRightAlignedText(content, fonts.strong(), 14f, TEXT_COLOR, x + width - 12f, y,
                PrintDesignSupport.formatCurrency(document.emphasisValue()));
        return topY - boxHeight - 14f;
    }

    private static float drawNoticeSection(PDPageContentStream content,
                                           TransactionPrintDocument document,
                                           Fonts fonts,
                                           float topY) throws IOException {
        if (!document.hasNotice()) {
            return topY;
        }

        float width = PDRectangle.A4.getWidth() - (MARGIN * 2);
        List<String> bodyLines = wrapText(document.noticeBody(), fonts.regular(), BODY_FONT_SIZE, width - 18f);
        float height = 14f + lineHeight(HEADER_FONT_SIZE) + 6f + (bodyLines.size() * lineHeight(BODY_FONT_SIZE)) + 12f;

        content.setNonStrokingColor(NOTICE_FILL);
        content.addRect(MARGIN, topY - height, width, height);
        content.fill();
        content.setStrokingColor(BORDER_COLOR);
        content.addRect(MARGIN, topY - height, width, height);
        content.stroke();

        float y = topY - 14f;
        y = drawText(content, fonts.strong(), HEADER_FONT_SIZE, TEXT_COLOR, MARGIN + 10f, y, document.noticeTitle());
        y -= 4f;
        for (String line : bodyLines) {
            y = drawText(content, fonts.regular(), BODY_FONT_SIZE, TEXT_COLOR, MARGIN + 10f, y, line);
        }
        return topY - height - 12f;
    }

    private static float drawNotesSection(PDPageContentStream content,
                                          TransactionPrintDocument document,
                                          Fonts fonts,
                                          float topY) throws IOException {
        if (!document.hasNotes()) {
            return topY;
        }

        float width = PDRectangle.A4.getWidth() - (MARGIN * 2);
        List<String> lines = new ArrayList<>();
        for (String note : document.noteLines()) {
            lines.addAll(wrapText(note, fonts.regular(), BODY_FONT_SIZE, width - 18f));
        }
        float height = 14f + lineHeight(HEADER_FONT_SIZE) + 6f + (lines.size() * lineHeight(BODY_FONT_SIZE)) + 12f;

        content.setNonStrokingColor(BOX_FILL);
        content.addRect(MARGIN, topY - height, width, height);
        content.fill();
        content.setStrokingColor(BORDER_COLOR);
        content.addRect(MARGIN, topY - height, width, height);
        content.stroke();

        float y = topY - 14f;
        y = drawText(content, fonts.strong(), HEADER_FONT_SIZE, TEXT_COLOR, MARGIN + 10f, y, document.notesTitle());
        y -= 4f;
        for (String line : lines) {
            y = drawText(content, fonts.regular(), BODY_FONT_SIZE, MUTED_COLOR, MARGIN + 10f, y, line);
        }
        return topY - height - 12f;
    }

    private static void drawSignatureSection(PDPageContentStream content,
                                             CompanySettings settings,
                                             Fonts fonts,
                                             float topY) throws IOException {
        float width = 210f;
        float x = PDRectangle.A4.getWidth() - MARGIN - width;
        float boxTop = Math.max(topY, MARGIN + FOOTER_SPACE + SIGNATURE_BLOCK_HEIGHT);

        content.setNonStrokingColor(BOX_FILL);
        content.addRect(x, boxTop - SIGNATURE_BLOCK_HEIGHT, width, SIGNATURE_BLOCK_HEIGHT);
        content.fill();
        content.setStrokingColor(BORDER_COLOR);
        content.addRect(x, boxTop - SIGNATURE_BLOCK_HEIGHT, width, SIGNATURE_BLOCK_HEIGHT);
        content.stroke();

        float y = boxTop - 14f;
        y = drawText(content, fonts.strong(), HEADER_FONT_SIZE, TEXT_COLOR, x + 12f, y, "Document Control");
        y = drawText(content, fonts.regular(), BODY_FONT_SIZE, MUTED_COLOR, x + 12f, y - 2f,
                safe(settings != null ? settings.getPharmacyName() : null, "Authorised Signatory"));
        float lineY = boxTop - SIGNATURE_BLOCK_HEIGHT + 20f;
        content.moveTo(x + 12f, lineY);
        content.lineTo(x + width - 12f, lineY);
        content.stroke();
        drawText(content, fonts.regular(), SMALL_FONT_SIZE, MUTED_COLOR, x + 12f, lineY - 6f, "Authorised Signatory");
    }

    private static float estimateFooterBlockHeight(TransactionPrintDocument document,
                                                   Fonts fonts) throws IOException {
        float totalHeight = 90f + SIGNATURE_BLOCK_HEIGHT;
        if (document.hasNotice()) {
            List<String> noticeLines = wrapText(document.noticeBody(), fonts.regular(), BODY_FONT_SIZE,
                    PDRectangle.A4.getWidth() - (MARGIN * 2) - 18f);
            totalHeight += 22f + (noticeLines.size() * lineHeight(BODY_FONT_SIZE));
        }
        if (document.hasNotes()) {
            int count = 0;
            for (String line : document.noteLines()) {
                count += wrapText(line, fonts.regular(), BODY_FONT_SIZE,
                        PDRectangle.A4.getWidth() - (MARGIN * 2) - 18f).size();
            }
            totalHeight += 22f + (count * lineHeight(BODY_FONT_SIZE));
        }
        return totalHeight;
    }

    private static void drawFooter(PDPageContentStream content,
                                   Fonts fonts,
                                   int pageNumber) throws IOException {
        float footerY = MARGIN - 6f;
        content.setStrokingColor(BORDER_COLOR);
        content.moveTo(MARGIN, footerY + 14f);
        content.lineTo(PDRectangle.A4.getWidth() - MARGIN, footerY + 14f);
        content.stroke();

        drawText(content, fonts.regular(), SMALL_FONT_SIZE, MUTED_COLOR, MARGIN, footerY + 6f,
                "Computer generated document | Page " + pageNumber);
        drawRightAlignedText(content, fonts.regular(), SMALL_FONT_SIZE, MUTED_COLOR,
                PDRectangle.A4.getWidth() - MARGIN, footerY + 6f,
                "Generated " + PrintDesignSupport.formatDate(LocalDateTime.now()));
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
            textY -= lineHeight(fontSize);
        }
    }

    private static float drawText(PDPageContentStream content,
                                  PDFont font,
                                  float fontSize,
                                  Color color,
                                  float x,
                                  float y,
                                  String text) throws IOException {
        content.beginText();
        content.setNonStrokingColor(color);
        content.setFont(font, fontSize);
        content.newLineAtOffset(x, y);
        content.showText(sanitize(safe(text, "-")));
        content.endText();
        return y - lineHeight(fontSize);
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

    private static void drawRightAlignedText(PDPageContentStream content,
                                             PDFont font,
                                             float fontSize,
                                             Color color,
                                             float rightX,
                                             float y,
                                             String text) throws IOException {
        String safeText = sanitize(safe(text, "-"));
        float textWidth = textWidth(font, fontSize, safeText);
        drawText(content, font, fontSize, color, rightX - textWidth, y, safeText);
    }

    private static List<String> wrapText(String text,
                                         PDFont font,
                                         float fontSize,
                                         float maxWidth) throws IOException {
        String safeText = sanitize(safe(text, "-")).replace('\r', ' ');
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
        for (char ch : word.toCharArray()) {
            String candidate = fragment.toString() + ch;
            if (textWidth(font, fontSize, candidate) > maxWidth && fragment.length() > 0) {
                lines.add(fragment.toString());
                fragment.setLength(0);
            }
            fragment.append(ch);
        }
        current.append(fragment);
    }

    private static float textWidth(PDFont font, float fontSize, String text) throws IOException {
        return font.getStringWidth(sanitize(safe(text, ""))) / 1000f * fontSize;
    }

    private static float lineHeight(float fontSize) {
        return fontSize + LINE_GAP;
    }

    private static float cellHeight(int lineCount, float fontSize) {
        return (lineCount * lineHeight(fontSize)) + (CELL_PADDING_Y * 2);
    }

    private static List<Float> normalizeWidths(List<TransactionPrintDocument.Column> columns, float availableWidth) {
        List<Float> widths = new ArrayList<>();
        if (columns == null || columns.isEmpty()) {
            return widths;
        }

        float totalWeight = 0f;
        for (TransactionPrintDocument.Column column : columns) {
            totalWeight += (float) column.widthWeight();
        }
        for (TransactionPrintDocument.Column column : columns) {
            widths.add((float) ((column.widthWeight() / totalWeight) * availableWidth));
        }
        return widths;
    }

    private static float sum(List<Float> widths) {
        float total = 0f;
        for (Float width : widths) {
            total += width;
        }
        return total;
    }

    private static String joinNonBlank(String... values) {
        List<String> present = new ArrayList<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                present.add(value.trim());
            }
        }
        return String.join(" | ", present);
    }

    private static String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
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

    private static Color parseAccent(String value) {
        try {
            return value != null ? Color.decode(value) : TEXT_COLOR;
        } catch (NumberFormatException e) {
            return TEXT_COLOR;
        }
    }

    private record RowLayout(List<List<String>> lines, float height) {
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

    private record BoxLayout(String label, List<String> lines, float height) {
    }

    private record Fonts(PDFont regular, PDFont strong) {
        private static Fonts load(PDDocument pdf) throws IOException {
            PDFont regular = PdfFontSupport.loadRegular(pdf);
            return new Fonts(regular, regular);
        }
    }
}
