package com.saitech.pos.util.print;

import java.time.LocalDateTime;
import java.util.List;

public record ReportPrintDocument(
        String title,
        String description,
        String workspace,
        String complianceMode,
        String complianceNote,
        String periodLabel,
        String summary,
        String generatedBy,
        LocalDateTime generatedAt,
        String activeFilter,
        List<String> headers,
        List<List<String>> rows) {

    public ReportPrintDocument {
        headers = headers == null ? List.of() : List.copyOf(headers);
        rows = rows == null ? List.of() : rows.stream()
                .map(row -> row == null ? List.<String>of() : List.copyOf(row))
                .toList();
    }
}
