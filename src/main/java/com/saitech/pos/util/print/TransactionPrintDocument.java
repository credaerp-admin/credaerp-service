package com.saitech.pos.util.print;

import java.math.BigDecimal;
import java.util.List;

public record TransactionPrintDocument(
        String title,
        String accentColor,
        List<InfoField> infoFields,
        String tableTitle,
        List<Column> columns,
        List<List<String>> rows,
        List<TotalLine> totals,
        String emphasisLabel,
        BigDecimal emphasisValue,
        String noticeTitle,
        String noticeBody,
        String notesTitle,
        List<String> noteLines,
        String signedQrCode) {

    public TransactionPrintDocument {
        title = title == null || title.isBlank() ? "Operational Document" : title;
        accentColor = accentColor == null || accentColor.isBlank()
                ? PrintDesignSupport.accentInfo()
                : accentColor;
        infoFields = infoFields == null ? List.of() : List.copyOf(infoFields);
        tableTitle = tableTitle == null || tableTitle.isBlank() ? "Line Items" : tableTitle;
        columns = columns == null ? List.of() : List.copyOf(columns);
        rows = rows == null
                ? List.of()
                : rows.stream().map(row -> row == null ? List.<String>of() : List.copyOf(row)).toList();
        totals = totals == null ? List.of() : List.copyOf(totals);
        emphasisLabel = emphasisLabel == null || emphasisLabel.isBlank() ? "Total" : emphasisLabel;
        emphasisValue = emphasisValue == null ? BigDecimal.ZERO : emphasisValue;
        noticeTitle = noticeTitle == null ? "" : noticeTitle;
        noticeBody = noticeBody == null ? "" : noticeBody;
        notesTitle = notesTitle == null || notesTitle.isBlank() ? "Document Notes" : notesTitle;
        noteLines = noteLines == null
                ? List.of()
                : noteLines.stream()
                .filter(line -> line != null && !line.isBlank())
                .toList();
    }

    public boolean hasTable() {
        return !columns.isEmpty();
    }

    public boolean hasNotice() {
        return !noticeTitle.isBlank() && !noticeBody.isBlank();
    }

    public boolean hasNotes() {
        return !noteLines.isEmpty();
    }

    public record InfoField(String label, String value) {
        public InfoField {
            label = label == null || label.isBlank() ? "Field" : label;
            value = value == null || value.isBlank() ? "-" : value;
        }
    }

    public record Column(String title, double widthWeight, boolean numeric) {
        public Column {
            title = title == null || title.isBlank() ? "Column" : title;
            widthWeight = widthWeight <= 0 ? 100 : widthWeight;
        }
    }

    public record TotalLine(String label, BigDecimal amount) {
        public TotalLine {
            label = label == null || label.isBlank() ? "Amount" : label;
            amount = amount == null ? BigDecimal.ZERO : amount;
        }
    }
}
