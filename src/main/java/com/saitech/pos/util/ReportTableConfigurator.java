package com.saitech.pos.util;

import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import com.saitech.pos.model.ColumnType;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ObservableList;
import java.util.Map;

/**
 * Advanced configurator for Reports & Compliance tables.
 * Implements a hybrid sizing model: Fixed widths for standard data (Dates, Amounts)
 * and Flexible widths for descriptive text.
 */
public class ReportTableConfigurator {

    // Standard widths as per UX benchmark
    public static final double WIDTH_DATE = 130.0;
    public static final double WIDTH_STATUS = 110.0;
    public static final double WIDTH_AMOUNT = 110.0;
    public static final double WIDTH_QTY = 85.0;
    public static final double WIDTH_INT = 75.0;
    public static final double SCROLLBAR_MARGIN = 20.0;

    /**
     * Configures a column with smart hybrid sizing.
     * Respects proportional ratios while guaranteeing readable minimum widths.
     */
    public static void configureHybridWidth(TableColumn<?, ?> col, TableView<?> table, double ratio, ColumnType type) {
        double minWidth = getFixed_Width(type);
        col.setMinWidth(minWidth);
        if (ratio > 0) {
            col.prefWidthProperty().bind(
                javafx.beans.binding.Bindings.max(
                    minWidth,
                    table.widthProperty().subtract(SCROLLBAR_MARGIN).multiply(ratio)
                )
            );
        } else {
            col.setPrefWidth(minWidth);
        }
    }

    private static double getFixed_Width(ColumnType type) {
        if (type == ColumnType.DATE || type == ColumnType.DATETIME) return WIDTH_DATE;
        if (type == ColumnType.EXPIRY_DATE) return WIDTH_QTY;
        if (type == ColumnType.AMOUNT) return WIDTH_AMOUNT;
        if (type == ColumnType.QTY) return WIDTH_QTY;
        if (type == ColumnType.INTEGER) return WIDTH_INT;
        return 80.0; // Default minimum
    }

    /**
     * Specialized builder for Map-based report columns.
     */
    public static TableColumn<Map<String, Object>, String> buildMapColumn(
            String header, String key, double ratio, ColumnType type, TableView<?> table) {
        
        TableColumn<Map<String, Object>, String> col = new TableColumn<>(header.toUpperCase());
        configureHybridWidth(col, table, ratio, type);
        
        col.setCellValueFactory(cd -> {
            Object val = cd.getValue().get(key);
            return new SimpleStringProperty(TableFormatUtil.formatValue(val, type));
        });
        
        TableFormatUtil.setupRichCellFactory(col, type);
        return col;
    }

    /**
     * Specialized builder for List-based report columns.
     */
    public static TableColumn<ObservableList<String>, String> buildListColumn(
            String header, int index, double ratio, ColumnType type, TableView<?> table) {
        
        TableColumn<ObservableList<String>, String> col = new TableColumn<>(header.toUpperCase());
        configureHybridWidth(col, table, ratio, type);
        
        col.setCellValueFactory(cd -> {
            ObservableList<String> row = cd.getValue();
            return new SimpleStringProperty((row != null && index < row.size()) ? row.get(index) : "");
        });
        
        TableFormatUtil.setupRichCellFactory(col, type);
        return col;
    }
}
