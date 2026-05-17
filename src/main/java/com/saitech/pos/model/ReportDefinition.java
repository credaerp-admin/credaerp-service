package com.saitech.pos.model;

/**
 * Definition of a report in the system library.
 */
public record ReportDefinition(
        String id,
        String title,
        String description,
        String category,
        String workspace,
        String hint,
        boolean isExtended,
        boolean snapshot,
        ExtendedReportMeta extendedMeta
) {
    @Override
    public String toString() {
        return title;
    }
}
