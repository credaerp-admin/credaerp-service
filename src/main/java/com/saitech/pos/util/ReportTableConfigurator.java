package com.saitech.pos.util;

import javafx.beans.binding.DoubleBinding;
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
    public static final double WIDTH_DATE = 140.0;
    public static final double WIDTH_STATUS = 120.0;
    public static final double WIDTH_AMOUNT = 130.0;
    public static final double SCROLLBAR_MARGIN = 20.0;

    /**
     * Configures a column with smart hybrid sizing.
     */
    public static void configureHybridWidth(TableColumn<?, ?> col, TableView<?> table, double ratio, ColumnType type) {
        if (isFixedType(type)) {
            double width = getFixed_Width(type);
            col.setMinWidth(width);
            col.setMaxWidth(width);
            col.setPrefWidth(width);
        } else {
            // Flexible columns bind to a percentage of the table width
            // We subtract a margin to account for fixed columns and scrollbars
            // In a more complex version, we'd subtract all fixed column widths,
            // but for now, proportional binding with a safety margin is stable.
            col.prefWidthProperty().bind(table.widthProperty().subtract(SCROLLBAR_MARGIN).multiply(ratio));
            col.setMinWidth(80); // Ensure it doesn't vanish
        }
    }

    private static boolean isFixedType(ColumnType type) {
        return type == ColumnType.DATE || type == ColumnType.DATETIME || 
               type == ColumnType.AMOUNT || type == ColumnType.QTY || 
               type == ColumnType.INTEGER;
    }

    private static double getFixed_Width(ColumnType type) {
        if (type == ColumnType.DATE || type == ColumnType.DATETIME) return WIDTH_DATE;
        if (type == ColumnType.AMOUNT || type == ColumnType.QTY) return WIDTH_AMOUNT;
        return 100.0; // Default fixed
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
