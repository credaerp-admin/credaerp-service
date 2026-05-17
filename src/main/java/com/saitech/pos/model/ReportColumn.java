package com.saitech.pos.model;

/**
 * Metadata for a report column.
 */
public record ReportColumn(String title, String key, double width, ColumnType type) {}
