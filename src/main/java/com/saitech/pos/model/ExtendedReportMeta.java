package com.saitech.pos.model;

/**
 * Metadata for extended reports.
 */
public record ExtendedReportMeta(
        String key,
        String title,
        String description,
        String hint,
        String workspace,
        String complianceMode,
        String complianceNote,
        boolean snapshot,
        ReportColumn[] columns
) {}
