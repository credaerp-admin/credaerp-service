package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import javafx.scene.Node;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

public final class ReportPrintLayout {
    private static final int FIRST_PAGE_ROWS = 16;
    private static final int CONTINUATION_PAGE_ROWS = 20;

    private ReportPrintLayout() {
    }

    public static List<Node> buildPages(ReportPrintDocument document, CompanySettings settings) {
        List<Node> pages = new ArrayList<>();
        if (document == null) {
            return pages;
        }

        List<List<String>> rows = document.rows();
        int totalRows = rows.size();
        if (totalRows == 0) {
            pages.add(buildPage(document, settings, List.of(), 1, 1, 0, 0));
            return pages;
        }

        int fromIndex = 0;
        int pageNumber = 1;
        int totalPages = estimatePageCount(totalRows);
        while (fromIndex < totalRows) {
            int rowsPerPage = pageNumber == 1 ? FIRST_PAGE_ROWS : CONTINUATION_PAGE_ROWS;
            int toIndex = Math.min(fromIndex + rowsPerPage, totalRows);
            pages.add(buildPage(
                    document,
                    settings,
                    rows.subList(fromIndex, toIndex),
                    pageNumber,
                    totalPages,
                    fromIndex + 1,
                    toIndex));
            fromIndex = toIndex;
            pageNumber++;
        }
        return pages;
    }

    public static Node buildPreview(List<? extends Node> pages) {
        VBox stack = new VBox(24);
        stack.setStyle("-fx-background-color: #EEF3F7; -fx-padding: 24;");
        if (pages == null || pages.isEmpty()) {
            return stack;
        }

        for (Node page : pages) {
            StackPane wrapper = new StackPane(page);
            wrapper.setStyle("-fx-background-color: transparent;");
            stack.getChildren().add(wrapper);
        }
        return stack;
    }

    private static Node buildPage(ReportPrintDocument document,
                                  CompanySettings settings,
                                  List<List<String>> pageRows,
                                  int pageNumber,
                                  int totalPages,
                                  int startRow,
                                  int endRow) {
        VBox root = PrintDesignSupport.createDocumentRoot();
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

        TableView<List<String>> table = PrintDesignSupport.createTable(tableHeightFor(pageRows.size()));
        List<String> headers = document.headers();
        for (int i = 0; i < headers.size(); i++) {
            final int columnIndex = i;
            table.getColumns().add(PrintDesignSupport.textColumn(
                    PrintDesignSupport.safe(headers.get(i), "Column " + (i + 1)),
                    row -> columnIndex < row.size() ? row.get(columnIndex) : "",
                    widthForColumn(i, headers, document.rows())));
        }
        table.getItems().addAll(pageRows);
        root.getChildren().add(PrintDesignSupport.createItemsSection(
                startRow > 0
                        ? String.format("Rows %d-%d of %d", startRow, endRow, document.rows().size())
                        : "Report Rows",
                table));

        VBox leftFooter = PrintDesignSupport.createFooterPanel(
                "Distribution Notes",
                buildFooterLines(document));
        VBox rightFooter = PrintDesignSupport.createFooterPanel(
                "Audit Trail",
                List.of(
                        "Generated on: " + PrintDesignSupport.formatDate(document.generatedAt()),
                        "Prepared by: " + PrintDesignSupport.userDisplay(document.generatedBy()),
                        "Document type: Computer generated report"));
        root.getChildren().add(PrintDesignSupport.createFooterColumns(leftFooter, rightFooter));
        return root;
    }

    private static int estimatePageCount(int totalRows) {
        if (totalRows <= FIRST_PAGE_ROWS) {
            return 1;
        }
        int remaining = totalRows - FIRST_PAGE_ROWS;
        return 1 + (int) Math.ceil((double) remaining / CONTINUATION_PAGE_ROWS);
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

    private static double tableHeightFor(int rowCount) {
        // Each row is 34px, header is ~62px. 
        // 20 rows * 34 = 680 + 62 = 742px. 
        // Capping at 850px ensures everything fits on A4 without a scrollbar inside the table.
        return Math.max(220, Math.min(850, 62 + (rowCount * 34.0)));
    }

    private static double widthForColumn(int columnIndex, List<String> headers, List<List<String>> rows) {
        int maxChars = headers.get(columnIndex) != null ? headers.get(columnIndex).length() : 12;
        int sampleSize = Math.min(rows.size(), 60);
        for (int i = 0; i < sampleSize; i++) {
            List<String> row = rows.get(i);
            if (columnIndex < row.size() && row.get(columnIndex) != null) {
                maxChars = Math.max(maxChars, row.get(columnIndex).length());
            }
        }

        double width = Math.max(90, Math.min(220, maxChars * 7.2));
        if (headers.size() >= 8) {
            width = Math.min(width, 150);
        } else if (headers.size() <= 4) {
            width = Math.max(width, 130);
        }
        return width;
    }
}
