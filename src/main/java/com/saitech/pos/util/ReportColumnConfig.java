package com.saitech.pos.util;

import com.saitech.pos.model.ColumnType;
import java.util.function.Function;

/**
 * Shared configuration for a report column, used for UI, CSV, and PDF consistency.
 */
public class ReportColumnConfig<T> {
    private final String header;
    private final String key; // Used for Map-based data
    private double widthRatio;
    private final ColumnType type;
    private final Function<T, Object> extractor; // Used for POJO-based data

    public ReportColumnConfig(String header, String key, double widthRatio, ColumnType type) {
        this(header, key, widthRatio, type, null);
    }

    public ReportColumnConfig(String header, String key, double widthRatio, ColumnType type, Function<T, Object> extractor) {
        this.header = header;
        this.key = key;
        this.widthRatio = widthRatio;
        this.type = type;
        this.extractor = extractor;
    }

    public String getHeader() { return header; }
    public String getKey() { return key; }
    public double getWidthRatio() { return widthRatio; }
    public void setWidthRatio(double widthRatio) { this.widthRatio = widthRatio; }
    public ColumnType getType() { return type; }
    public Function<T, Object> getExtractor() { return extractor; }
}
