package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.ArrayList;
import java.util.List;

public final class TransactionPrintLayout {
    private static final double PAGE_WIDTH = 794;
    private static final double CONTENT_WIDTH = PAGE_WIDTH - 56;
    private static final double FIRST_PAGE_ROW_BUDGET = 470;
    private static final double CONTINUATION_ROW_BUDGET = 620;
    private static final String COLOR_TEXT = "#163247";
    private static final String COLOR_MUTED = "#607284";
    private static final String COLOR_BORDER = "#D9E3EA";
    private static final String COLOR_SOFT = "#F5F8FA";
    private static final String COLOR_ROW_ALT = "#FBFDFE";

    private TransactionPrintLayout() {
    }

    public static List<Node> buildPages(TransactionPrintDocument document, CompanySettings settings) {
        List<Node> pages = new ArrayList<>();
        if (document == null) {
            return pages;
        }

        List<Double> widths = normalizeWidths(document.columns(), CONTENT_WIDTH);
        List<PageSlice> slices = paginate(document, widths);
        if (slices.isEmpty()) {
            slices.add(new PageSlice(List.of(), 0, 0));
        }

        for (int i = 0; i < slices.size(); i++) {
            PageSlice slice = slices.get(i);
            boolean firstPage = i == 0;
            boolean lastPage = i == slices.size() - 1;
            pages.add(buildPage(
                    document,
                    settings,
                    widths,
                    slice.rows(),
                    i + 1,
                    slices.size(),
                    slice.startRow(),
                    slice.endRow(),
                    firstPage,
                    lastPage));
        }
        return pages;
    }

    public static VBox buildPreview(TransactionPrintDocument document, CompanySettings settings) {
        List<Node> pages = buildPages(document, settings);
        VBox stack = new VBox(24);
        stack.setStyle("-fx-background-color: #EEF3F7; -fx-padding: 24;");
        for (Node page : pages) {
            StackPane wrapper = new StackPane(page);
            wrapper.setStyle("-fx-background-color: transparent;");
            stack.getChildren().add(wrapper);
        }
        return stack;
    }

    private static Node buildPage(TransactionPrintDocument document,
                                  CompanySettings settings,
                                  List<Double> widths,
                                  List<List<String>> rows,
                                  int pageNumber,
                                  int totalPages,
                                  int startRow,
                                  int endRow,
                                  boolean firstPage,
                                  boolean lastPage) {
        VBox root = PrintDesignSupport.createDocumentRoot(PAGE_WIDTH);
        root.getChildren().add(PrintDesignSupport.createHeader(settings, document.title(), document.accentColor()));

        List<PrintDesignSupport.InfoRow> infoRows = firstPage
                ? toInfoRows(document.infoFields())
                : continuationInfoRows(document.infoFields(), pageNumber, totalPages);
        if (!infoRows.isEmpty()) {
            root.getChildren().add(PrintDesignSupport.createInfoGrid(infoRows));
        }

        if (document.hasTable()) {
            String caption = document.tableTitle();
            if (startRow > 0 && endRow >= startRow) {
                caption = String.format("%s  |  Rows %d-%d of %d",
                        caption,
                        startRow,
                        endRow,
                        document.rows().size());
            }
            root.getChildren().add(PrintDesignSupport.createItemsSection(
                    caption,
                    createWrappedTable(document.columns(), rows, widths)));
        }

        if (lastPage) {
            if (!document.totals().isEmpty() || document.emphasisValue() != null) {
                root.getChildren().add(PrintDesignSupport.createTotalsCard(
                        document.totals().stream()
                                .map(line -> new PrintDesignSupport.TotalLine(line.label(), line.amount()))
                                .toList(),
                        document.emphasisLabel(),
                        document.emphasisValue(),
                        document.accentColor()));
            }

            VBox left = new VBox(16);
            if (document.hasNotice()) {
                left.getChildren().add(PrintDesignSupport.createWarningPanel(
                        document.noticeTitle(),
                        document.noticeBody(),
                        document.accentColor()));
            }
            if (document.hasNotes()) {
                left.getChildren().add(PrintDesignSupport.createFooterPanel(document.notesTitle(), document.noteLines()));
            }
            Node right = PrintDesignSupport.createSignaturePanel(
                    "Document Control",
                    "Authorised Signatory",
                    settings != null ? settings.getPharmacyName() : "Authorised Signatory");
            if (!left.getChildren().isEmpty() || right != null) {
                root.getChildren().add(PrintDesignSupport.createFooterColumns(
                        left.getChildren().isEmpty() ? null : left,
                        right));
            }
        } else {
            root.getChildren().add(PrintDesignSupport.createFooterPanel(
                    "Continuation",
                    List.of(
                            "This document continues on the next page.",
                            "Page " + pageNumber + " of " + totalPages)));
        }
        return root;
    }

    private static VBox createWrappedTable(List<TransactionPrintDocument.Column> columns,
                                           List<List<String>> rows,
                                           List<Double> widths) {
        VBox table = new VBox();
        table.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-radius: 14;" +
                "-fx-background-radius: 14;");
        table.getChildren().add(createTableRow(columns, widths, columns.stream().map(TransactionPrintDocument.Column::title).toList(), true, -1));

        if (rows.isEmpty()) {
            table.getChildren().add(createEmptyRow(widths));
            return table;
        }

        for (int i = 0; i < rows.size(); i++) {
            table.getChildren().add(createTableRow(columns, widths, rows.get(i), false, i));
        }
        return table;
    }

    private static Node createEmptyRow(List<Double> widths) {
        HBox row = new HBox();
        row.setStyle("-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: 1 0 0 0;");
        Label label = new Label("No line items available.");
        label.setFont(Font.font("Georgia", 11));
        label.setTextFill(Color.web(COLOR_MUTED));
        label.setWrapText(true);
        label.setPadding(new Insets(12, 14, 12, 14));
        label.setPrefWidth(sum(widths));
        label.setMinWidth(sum(widths));
        row.getChildren().add(label);
        return row;
    }

    private static Node createTableRow(List<TransactionPrintDocument.Column> columns,
                                       List<Double> widths,
                                       List<String> values,
                                       boolean header,
                                       int rowIndex) {
        HBox row = new HBox();
        row.setAlignment(Pos.TOP_LEFT);
        row.setStyle(header
                ? "-fx-background-color: " + COLOR_SOFT + ";"
                : "-fx-background-color: " + ((rowIndex % 2) == 0 ? "white" : COLOR_ROW_ALT) + ";" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: 1 0 0 0;");

        for (int i = 0; i < columns.size(); i++) {
            TransactionPrintDocument.Column column = columns.get(i);
            double width = widths.get(i);
            String text = i < values.size() ? values.get(i) : "";

            Label label = new Label(text == null || text.isBlank() ? "-" : text);
            label.setWrapText(true);
            label.setFont(Font.font("Arial", header ? FontWeight.BOLD : FontWeight.NORMAL, header ? 10.5 : 11));
            label.setTextFill(Color.web(header ? COLOR_TEXT : COLOR_TEXT));
            label.setPadding(new Insets(header ? 9 : 11, 10, header ? 9 : 11, 10));
            label.setMaxWidth(width - 2);
            label.setMinWidth(width - 2);
            label.setPrefWidth(width - 2);

            StackPane cell = new StackPane(label);
            cell.setAlignment(column.numeric() && !header ? Pos.TOP_RIGHT : header ? Pos.CENTER_LEFT : Pos.TOP_LEFT);
            cell.setPrefWidth(width);
            cell.setMinWidth(width);
            cell.setMaxWidth(width);
            String borderStyle = i < columns.size() - 1
                    ? "-fx-border-color: transparent " + COLOR_BORDER + " transparent transparent;"
                    : "";
            cell.setStyle(borderStyle);
            row.getChildren().add(cell);
        }
        return row;
    }

    private static List<PageSlice> paginate(TransactionPrintDocument document, List<Double> widths) {
        if (!document.hasTable()) {
            return new ArrayList<>(List.of(new PageSlice(List.of(), 0, 0)));
        }

        List<PageSlice> pages = new ArrayList<>();
        List<List<String>> currentRows = new ArrayList<>();
        double usedHeight = 0d;
        double firstPageBudget = Math.max(300d,
                FIRST_PAGE_ROW_BUDGET - Math.max(0, document.infoFields().size() - 8) * 18d);
        double currentBudget = firstPageBudget;
        int startRow = 1;

        for (List<String> row : document.rows()) {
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
            int lines = estimateWrappedLines(text, widths.get(i) - 20);
            maxLines = Math.max(maxLines, lines);
        }
        return Math.max(44d, 14d + (maxLines * 15d));
    }

    private static int estimateWrappedLines(String text, double usableWidth) {
        if (text == null || text.isBlank()) {
            return 1;
        }

        int capacity = Math.max(8, (int) Math.floor(usableWidth / 6.2d));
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

    private static List<Double> normalizeWidths(List<TransactionPrintDocument.Column> columns, double availableWidth) {
        List<Double> widths = new ArrayList<>();
        if (columns == null || columns.isEmpty()) {
            return widths;
        }

        double totalWeight = columns.stream().mapToDouble(TransactionPrintDocument.Column::widthWeight).sum();
        for (TransactionPrintDocument.Column column : columns) {
            widths.add((column.widthWeight() / totalWeight) * availableWidth);
        }
        return widths;
    }

    private static List<PrintDesignSupport.InfoRow> toInfoRows(List<TransactionPrintDocument.InfoField> fields) {
        return fields.stream()
                .map(field -> new PrintDesignSupport.InfoRow(field.label(), field.value()))
                .toList();
    }

    private static List<PrintDesignSupport.InfoRow> continuationInfoRows(List<TransactionPrintDocument.InfoField> fields,
                                                                         int pageNumber,
                                                                         int totalPages) {
        List<PrintDesignSupport.InfoRow> rows = new ArrayList<>();
        int limit = Math.min(fields.size(), 4);
        for (int i = 0; i < limit; i++) {
            TransactionPrintDocument.InfoField field = fields.get(i);
            rows.add(new PrintDesignSupport.InfoRow(field.label(), field.value()));
        }
        rows.add(new PrintDesignSupport.InfoRow("Page", pageNumber + " / " + totalPages));
        rows.add(new PrintDesignSupport.InfoRow("Status", "Continuation page"));
        return rows;
    }

    private static double sum(List<Double> values) {
        double total = 0d;
        for (Double value : values) {
            total += value;
        }
        return total;
    }

    private record PageSlice(List<List<String>> rows, int startRow, int endRow) {
    }
}
