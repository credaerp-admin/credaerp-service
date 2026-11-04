package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.ArrayList;
import java.util.List;

public final class ReportPrintLayout {
    private static final double PAGE_WIDTH = 794;
    private static final double A4_PAGE_HEIGHT = PAGE_WIDTH * (841.89 / 595.28);
    private static final double REPORT_PAGE_HEIGHT = 560;
    private static final double CONTENT_WIDTH = PAGE_WIDTH - 24;
    // Report headers, review panels, table headings, and audit footers all
    // share the upper half of the sheet. Keep row budgets conservative so
    // none of that content spills into the blank lower half.
    private static final double FIRST_PAGE_ROW_BUDGET = 200;
    private static final double CONTINUATION_ROW_BUDGET = 240;
    private static final String COLOR_TEXT = "#111111";
    private static final String COLOR_MUTED = "#111111";
    private static final String COLOR_BORDER = "#111111";
    private static final String COLOR_SOFT = "#f3f3f3";
    private static final String FONT_FAMILY = "Courier New";

    private ReportPrintLayout() {
    }

    public static List<Node> buildPages(ReportPrintDocument document, CompanySettings settings) {
        List<Node> pages = new ArrayList<>();
        if (document == null) {
            return pages;
        }

        List<Double> widths = computeColumnWidths(document.headers(), document.rows(), CONTENT_WIDTH);
        List<PageSlice> slices = paginate(document.rows(), widths);
        if (slices.isEmpty()) {
            slices.add(new PageSlice(List.of(), 0, 0));
        }

        for (int i = 0; i < slices.size(); i++) {
            PageSlice slice = slices.get(i);
            pages.add(buildPage(
                    document,
                    settings,
                    widths,
                    slice.rows(),
                    i + 1,
                    slices.size(),
                    slice.startRow(),
                    slice.endRow()));
        }
        return pages;
    }

    public static Node buildPreview(List<? extends Node> pages) {
        VBox stack = new VBox(18);
        stack.setStyle("-fx-background-color: #efefef; -fx-padding: 18;");
        if (pages == null || pages.isEmpty()) {
            return stack;
        }

        for (Node page : pages) {
            // Reports use the same physical A4 sheet as transaction
            // documents. Keep the rendered report at its natural height and
            // place it at the top of a full A4 frame so any remaining lower
            // half is visibly blank instead of being filled by stretch space.
            StackPane pageFrame = new StackPane();
            pageFrame.setAlignment(Pos.TOP_CENTER);
            pageFrame.setMinSize(PAGE_WIDTH, A4_PAGE_HEIGHT);
            pageFrame.setPrefSize(PAGE_WIDTH, A4_PAGE_HEIGHT);
            pageFrame.setMaxSize(PAGE_WIDTH, A4_PAGE_HEIGHT);
            pageFrame.setStyle("-fx-background-color: white; -fx-border-color: #777; -fx-border-width: 1;");
            if (page instanceof Region region) {
                double naturalHeight = region.prefHeight(PAGE_WIDTH);
                if (Double.isFinite(naturalHeight) && naturalHeight > 0d) {
                    region.setMaxHeight(Math.min(REPORT_PAGE_HEIGHT, naturalHeight));
                }
            }
            pageFrame.getChildren().add(page);
            StackPane.setAlignment(page, Pos.TOP_CENTER);
            stack.getChildren().add(pageFrame);
        }
        return stack;
    }

    private static Node buildPage(ReportPrintDocument document,
                                  CompanySettings settings,
                                  List<Double> widths,
                                  List<List<String>> pageRows,
                                  int pageNumber,
                                  int totalPages,
                                  int startRow,
                                  int endRow) {
        VBox root = PrintDesignSupport.createDocumentRoot(PAGE_WIDTH);
        root.setMinHeight(REPORT_PAGE_HEIGHT);
        root.setPrefHeight(REPORT_PAGE_HEIGHT);
        root.setMaxHeight(REPORT_PAGE_HEIGHT);
        root.getChildren().add(PrintDesignSupport.createHeader(
                settings,
                PrintDesignSupport.safe(document.title(), "Operational Report"),
                PrintDesignSupport.accentInfo()));

        List<PrintDesignSupport.InfoRow> infoRows = new ArrayList<>();
        infoRows.add(new PrintDesignSupport.InfoRow("Workspace", PrintDesignSupport.safe(document.workspace(), "Operations")));
        infoRows.add(new PrintDesignSupport.InfoRow("Compliance", PrintDesignSupport.safe(document.complianceMode(), "Operational review")));
        infoRows.add(new PrintDesignSupport.InfoRow("Period", PrintDesignSupport.safe(document.periodLabel(), "-")));
        infoRows.add(new PrintDesignSupport.InfoRow("Generated On", PrintDesignSupport.formatDate(document.generatedAt())));
        infoRows.add(new PrintDesignSupport.InfoRow("Prepared By", PrintDesignSupport.userDisplay(document.generatedBy())));
        infoRows.add(new PrintDesignSupport.InfoRow("Page", pageNumber + " / " + totalPages));
        root.getChildren().add(PrintDesignSupport.createInfoGrid(infoRows));

        HBox contextRow = new HBox(16);
        VBox summaryPanel = PrintDesignSupport.createFooterPanel(
                pageNumber == 1 ? "Report Summary" : "Continuation",
                buildSummaryLines(document, startRow, endRow, pageNumber));
        HBox.setHgrow(summaryPanel, Priority.ALWAYS);
        contextRow.getChildren().add(summaryPanel);

        VBox compliancePanel = PrintDesignSupport.createWarningPanel(
                "Review Note",
                buildComplianceNote(document, pageNumber),
                PrintDesignSupport.accentInfo());
        contextRow.getChildren().add(compliancePanel);
        root.getChildren().add(contextRow);

        String caption = startRow > 0
                ? String.format("Rows %d-%d of %d", startRow, endRow, document.rows().size())
                : "Report Rows";
        root.getChildren().add(PrintDesignSupport.createItemsSection(
                caption,
                createWrappedTable(document.headers(), pageRows, widths)));

        VBox leftFooter = new VBox(14,
                PrintDesignSupport.createFooterPanel("Distribution Notes", buildFooterLines(document)),
                PrintDesignSupport.createFooterPanel(
                        "Audit Trail",
                        List.of(
                                "Generated on: " + PrintDesignSupport.formatDate(document.generatedAt()),
                                "Prepared by: " + PrintDesignSupport.userDisplay(document.generatedBy()),
                                "Document type: Computer generated report")));
        VBox.setVgrow(leftFooter, Priority.ALWAYS);
        root.getChildren().add(PrintDesignSupport.createFooterColumns(
                leftFooter,
                PrintDesignSupport.createSignaturePanel(
                        "Validation",
                        "Reviewed By",
                        settings != null ? settings.getPharmacyName() : "Reviewed By")));
        root.getChildren().add(PrintDesignSupport.createBrandFooter());
        return root;
    }

    private static VBox createWrappedTable(List<String> headers,
                                           List<List<String>> rows,
                                           List<Double> widths) {
        VBox table = new VBox();
        table.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";");
        table.getChildren().add(createTableRow(headers, headers, widths, true, -1));

        if (rows.isEmpty()) {
            table.getChildren().add(createEmptyRow(widths));
            return table;
        }

        for (int i = 0; i < rows.size(); i++) {
            table.getChildren().add(createTableRow(headers, rows.get(i), widths, false, i));
        }
        return table;
    }

    private static Node createEmptyRow(List<Double> widths) {
        HBox row = new HBox();
        row.setStyle("-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: 1 0 0 0;");
        Label label = new Label("No rows available for the selected report period.");
        label.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 10));
        label.setTextFill(Color.web(COLOR_MUTED));
        label.setWrapText(true);
        label.setPadding(new Insets(6, 6, 6, 6));
        label.setPrefWidth(sum(widths));
        label.setMinWidth(sum(widths));
        row.getChildren().add(label);
        return row;
    }

    private static Node createTableRow(List<String> headers,
                                       List<String> values,
                                       List<Double> widths,
                                       boolean header,
                                       int rowIndex) {
        HBox row = new HBox();
        row.setAlignment(Pos.TOP_LEFT);
        row.setStyle(header
                ? "-fx-background-color: " + COLOR_SOFT + ";"
                : "-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: 1 0 0 0;");

        for (int i = 0; i < widths.size(); i++) {
            double width = widths.get(i);
            String text = i < values.size() ? values.get(i) : "";
            if (header) {
                text = text == null ? "" : text.toUpperCase();
            }
            Label label = new Label(text == null || text.isBlank() ? "-" : text);
            label.setWrapText(true);
            label.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, header ? 8.4 : 8.3));
            label.setTextFill(Color.web(COLOR_TEXT));
            label.setPadding(new Insets(header ? 5 : 4, 5, header ? 5 : 4, 5));
            label.setMaxWidth(width - 2);
            label.setMinWidth(width - 2);
            label.setPrefWidth(width - 2);

            StackPane cell = new StackPane(label);
            cell.setAlignment(isNumericColumn(headers, i) ? Pos.TOP_RIGHT : Pos.TOP_LEFT);
            cell.setPrefWidth(width);
            cell.setMinWidth(width);
            cell.setMaxWidth(width);
            String borderStyle = i < widths.size() - 1
                    ? "-fx-border-color: transparent " + COLOR_BORDER + " transparent transparent;"
                    : "";
            cell.setStyle(borderStyle);
            row.getChildren().add(cell);
        }
        return row;
    }

    private static List<PageSlice> paginate(List<List<String>> rows, List<Double> widths) {
        if (rows == null || rows.isEmpty()) {
            return new ArrayList<>();
        }

        List<PageSlice> pages = new ArrayList<>();
        List<List<String>> currentRows = new ArrayList<>();
        double currentBudget = FIRST_PAGE_ROW_BUDGET;
        double usedHeight = 0d;
        int startRow = 1;

        for (List<String> row : rows) {
            double rowHeight = estimateRowHeight(row, widths);
            if (!currentRows.isEmpty() && usedHeight + rowHeight > currentBudget) {
                pages.add(new PageSlice(List.copyOf(currentRows), startRow, startRow + currentRows.size() - 1));
                startRow += currentRows.size();
                currentRows = new ArrayList<>();
                usedHeight = 0d;
                currentBudget = CONTINUATION_ROW_BUDGET;
            }
            currentRows.add(row);
            usedHeight += rowHeight;
        }

        if (!currentRows.isEmpty()) {
            pages.add(new PageSlice(List.copyOf(currentRows), startRow, startRow + currentRows.size() - 1));
        }
        return pages;
    }

    private static double estimateRowHeight(List<String> row, List<Double> widths) {
        int maxLines = 1;
        for (int i = 0; i < widths.size(); i++) {
            String text = i < row.size() ? row.get(i) : "";
            maxLines = Math.max(maxLines, estimateWrappedLines(text, widths.get(i) - 20));
        }
        return Math.max(26d, 8d + (maxLines * 10d));
    }

    private static int estimateWrappedLines(String text, double usableWidth) {
        if (text == null || text.isBlank()) {
            return 1;
        }
        int capacity = Math.max(8, (int) Math.floor(usableWidth / 6.3d));
        int lines = 0;
        for (String paragraph : text.split("\n")) {
            if (paragraph.isBlank()) {
                lines++;
                continue;
            }
            int currentLength = 0;
            for (String word : paragraph.trim().split("\\s+")) {
                if (currentLength == 0) {
                    currentLength = word.length();
                    lines++;
                    continue;
                }
                if (currentLength + 1 + word.length() <= capacity) {
                    currentLength += 1 + word.length();
                } else {
                    currentLength = word.length();
                    lines++;
                }
            }
        }
        return Math.max(1, lines);
    }

    private static List<Double> computeColumnWidths(List<String> headers,
                                                    List<List<String>> rows,
                                                    double availableWidth) {
        List<Double> widths = new ArrayList<>();
        if (headers == null || headers.isEmpty()) {
            return widths;
        }

        int sampleSize = Math.min(rows.size(), 80);
        for (int i = 0; i < headers.size(); i++) {
            String header = headers.get(i);
            int maxChars = header != null ? header.length() : 10;
            for (int rowIndex = 0; rowIndex < sampleSize; rowIndex++) {
                List<String> row = rows.get(rowIndex);
                if (i < row.size() && row.get(i) != null) {
                    maxChars = Math.max(maxChars, Math.min(42, row.get(i).length()));
                }
            }

            double width;
            if (isDetailHeader(header)) {
                width = clamp((maxChars * 6.4d) + 26d, 150d, 260d);
            } else if (isNumericHeader(header)) {
                width = clamp((maxChars * 5.2d) + 20d, 84d, 120d);
            } else {
                width = clamp((maxChars * 5.8d) + 24d, 105d, 180d);
            }
            widths.add(width);
        }

        normalizeWidths(widths, headers, availableWidth);
        return widths;
    }

    private static void normalizeWidths(List<Double> widths,
                                        List<String> headers,
                                        double availableWidth) {
        double total = sum(widths);
        if (Math.abs(total - availableWidth) < 0.5d || widths.isEmpty()) {
            return;
        }

        if (total < availableWidth) {
            double extra = (availableWidth - total) / widths.size();
            for (int i = 0; i < widths.size(); i++) {
                widths.set(i, widths.get(i) + extra);
            }
            return;
        }

        while (total > availableWidth + 0.5d) {
            double shrinkable = 0d;
            for (int i = 0; i < widths.size(); i++) {
                shrinkable += Math.max(0d, widths.get(i) - minWidth(headers.get(i)));
            }
            if (shrinkable <= 0d) {
                break;
            }

            double overshoot = total - availableWidth;
            for (int i = 0; i < widths.size(); i++) {
                double current = widths.get(i);
                double currentShrinkable = Math.max(0d, current - minWidth(headers.get(i)));
                if (currentShrinkable <= 0d) {
                    continue;
                }
                double reduction = overshoot * (currentShrinkable / shrinkable);
                widths.set(i, Math.max(minWidth(headers.get(i)), current - reduction));
            }
            total = sum(widths);
        }
    }

    private static boolean isNumericColumn(List<String> headers, int index) {
        return index < headers.size() && isNumericHeader(headers.get(index));
    }

    private static boolean isNumericHeader(String header) {
        if (header == null) {
            return false;
        }
        String normalized = header.trim().toLowerCase();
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
        if (header == null) {
            return false;
        }
        String normalized = header.trim().toLowerCase();
        return normalized.contains("item")
                || normalized.contains("medicine")
                || normalized.contains("name")
                || normalized.contains("vendor")
                || normalized.contains("customer")
                || normalized.contains("doctor")
                || normalized.contains("category")
                || normalized.contains("description")
                || normalized.contains("generic")
                || normalized.contains("invoice");
    }

    private static double minWidth(String header) {
        if (isDetailHeader(header)) {
            return 135d;
        }
        if (isNumericHeader(header)) {
            return 78d;
        }
        return 96d;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static List<String> buildSummaryLines(ReportPrintDocument document, int startRow, int endRow, int pageNumber) {
        List<String> lines = new ArrayList<>();
        if (pageNumber == 1 && document.description() != null && !document.description().isBlank()) {
            lines.add(document.description());
        }
        if (document.summary() != null && !document.summary().isBlank()) {
            lines.add(document.summary());
        }
        if (startRow > 0 && endRow >= startRow) {
            lines.add(String.format("Showing rows %d to %d of %d.", startRow, endRow, document.rows().size()));
        }
        return lines;
    }

    private static String buildComplianceNote(ReportPrintDocument document, int pageNumber) {
        StringBuilder note = new StringBuilder();
        if (document.complianceNote() != null && !document.complianceNote().isBlank()) {
            note.append(document.complianceNote());
        } else {
            note.append("Verify figures against the live ledger before external submission or audit use.");
        }
        if (pageNumber > 1) {
            note.append(" Continued page for the same report set.");
        }
        return note.toString();
    }

    private static List<String> buildFooterLines(ReportPrintDocument document) {
        List<String> lines = new ArrayList<>();
        lines.add("This report is computer generated and intended for internal review unless otherwise approved.");
        if (document.activeFilter() != null && !document.activeFilter().isBlank()) {
            lines.add("Active search filter: " + document.activeFilter());
        }
        lines.add("Rows included: " + document.rows().size());
        return lines;
    }

    private static double sum(List<Double> widths) {
        double total = 0d;
        for (Double width : widths) {
            total += width;
        }
        return total;
    }

    private record PageSlice(List<List<String>> rows, int startRow, int endRow) {
    }
}
