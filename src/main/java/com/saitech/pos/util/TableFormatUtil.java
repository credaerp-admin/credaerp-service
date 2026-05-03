package com.saitech.pos.util;

import com.saitech.pos.model.ColumnType;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Centralized utility for standardized TableView formatting, alignment, and wrapping.
 * Enforces CA-friendly aesthetics and print-ready layouts.
 */
public class TableFormatUtil {

    private static final DecimalFormat CURRENCY_FORMAT = new DecimalFormat("#,##0.00");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter DATETIME_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");

    /**
     * Shorthand to add a formatted column to a Map-based TableView.
     */
    public static void addColumn(TableView<Map<String, Object>> table, String header, String key, ColumnType type, double width) {
        TableColumn<Map<String, Object>, String> col = new TableColumn<>(header.toUpperCase());
        col.setPrefWidth(width);
        col.setCellValueFactory(cd -> {
            Object val = cd.getValue().get(key);
            return new SimpleStringProperty(formatValue(val, type));
        });
        setupRichCellFactory(col, type);
        table.getColumns().add(col);
    }

    /**
     * Configures global TableView settings for compliance and responsiveness.
     */
    public static <T> void configureStandardTable(TableView<T> tableView) {
        tableView.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tableView.setPlaceholder(new Label("No data available for the selected period."));
        tableView.setFixedCellSize(-1); // Enable multi-line row support
    }

    /**
     * Binds a column's width to a percentage of the table's width.
     * Prevents horizontal overflow and column collision.
     */
    public static void bindColumnWidth(TableColumn<?, ?> col, TableView<?> parent, double ratio) {
        col.prefWidthProperty().bind(parent.widthProperty().multiply(ratio));
        col.setMinWidth(50); // Prevent columns from disappearing
        col.setStyle("-fx-alignment: CENTER-LEFT;");
    }

    /**
     * Creates a rich column for Map-based data with automatic wrapping and formatting.
     */
    public static TableColumn<Map<String, Object>, String> createMapColumn(ReportColumnConfig<?> config, TableView<?> parent) {
        TableColumn<Map<String, Object>, String> col = new TableColumn<>(config.getHeader().toUpperCase());
        
        // Bind width proportionally
        col.prefWidthProperty().bind(parent.widthProperty().multiply(config.getWidthRatio()));
        col.setMinWidth(50);
        
        // Value Factory
        col.setCellValueFactory(cd -> {
            Object val = cd.getValue().get(config.getKey());
            return new SimpleStringProperty(formatValue(val, config.getType()));
        });

        setupRichCellFactory(col, config.getType());
        return col;
    }

    /**
     * Creates a column for Map-based data intended for CONSTRAINED_RESIZE_POLICY tables.
     * Sets preferred width as a weight instead of binding it, preventing layout distortion.
     */
    public static TableColumn<Map<String, Object>, String> createConstrainedMapColumn(ReportColumnConfig<?> config, TableView<?> parent) {
        TableColumn<Map<String, Object>, String> col = new TableColumn<>(config.getHeader().toUpperCase());
        
        // Use a consistent weight base for constrained resize policy.
        // This ensures logical distribution even if parent.getWidth() is 0 during setup.
        double targetWidth = 1000 * config.getWidthRatio();
        col.setPrefWidth(targetWidth);
        col.setMinWidth(Math.max(80, targetWidth * 0.7)); // Higher min-width for stability
        
        col.setCellValueFactory(cd -> {
            Object val = cd.getValue().get(config.getKey());
            return new SimpleStringProperty(formatValue(val, config.getType()));
        });

        setupRichCellFactory(col, config.getType());
        return col;
    }

    /**
     * Creates a rich column for ObservableList (String) based data (used in legacy ReportsController).
     */
    public static TableColumn<ObservableList<String>, String> createListColumn(String header, int index, double ratio, ColumnType type, TableView<?> parent) {
        TableColumn<ObservableList<String>, String> col = new TableColumn<>(header.toUpperCase());
        // Bind width proportionally
        col.prefWidthProperty().bind(parent.widthProperty().multiply(ratio));
        col.setMinWidth(30);
        
        col.setCellValueFactory(cd -> {
            ObservableList<String> row = cd.getValue();
            return new SimpleStringProperty((row != null && index < row.size()) ? row.get(index) : "");
        });

        setupRichCellFactory(col, type);
        return col;
    }

    /**
     * Sets up a cell factory with text wrapping, alignment, and tooltips.
     * Handles generic types to prevent ClassCastException when non-string types (like enums) are used.
     */
    public static <S, T> void setupRichCellFactory(TableColumn<S, T> col, ColumnType type) {
        col.setCellFactory(column -> new TableCell<>() {
            private final Text textNode = new Text();
            private final Tooltip tooltip = new Tooltip();

            {
                setAlignment(Pos.CENTER_LEFT);
                setPadding(new javafx.geometry.Insets(8, 10, 8, 10));
                
                // Binding wrapping width to column width minus padding
                textNode.wrappingWidthProperty().bind(column.widthProperty().subtract(20));
                
                // Standard UI font for reports
                textNode.setStyle("-fx-font-family: 'Inter', 'Segoe UI', sans-serif; -fx-font-size: 13px;");
                
                setGraphic(textNode);
                setPrefHeight(Control.USE_COMPUTED_SIZE);
                setMinHeight(36); // Consistent minimum row height for readability
            }

            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    textNode.setText(null);
                    setGraphic(null);
                    setTooltip(null);
                    setStyle("");
                } else {
                    String itemString = String.valueOf(item);
                    textNode.setText(itemString);
                    
                    if (isBadgeColumn(col.getText())) {
                        setGraphic(createBadge(itemString));
                        setAlignment(Pos.CENTER);
                    } else {
                        setGraphic(textNode);
                        
                        // Alignment Logic
                        if (type == ColumnType.AMOUNT || type == ColumnType.QTY || type == ColumnType.INTEGER) {
                            textNode.setTextAlignment(TextAlignment.RIGHT);
                            setAlignment(Pos.CENTER_RIGHT);
                        } else {
                            textNode.setTextAlignment(TextAlignment.LEFT);
                            setAlignment(Pos.CENTER_LEFT);
                        }

                        // Wrapping Logic: Only wrap for long text fields
                        String header = (col.getText() != null) ? col.getText().toUpperCase() : "";
                        boolean allowsWrap = type == ColumnType.TEXT && 
                                           (header.contains("DESCRIPTION") || header.contains("NAME") || header.contains("REASON") || header.contains("ITEM") || header.contains("NOTE"));
                        
                        if (!allowsWrap) {
                            textNode.wrappingWidthProperty().unbind();
                            textNode.setWrappingWidth(0); // Disable wrapping for IDs/Dates
                        } else {
                            if (!textNode.wrappingWidthProperty().isBound()) {
                                textNode.wrappingWidthProperty().bind(column.widthProperty().subtract(20));
                            }
                        }
                    }
                    
                    tooltip.setText(itemString);
                    setTooltip(tooltip);
                }
            }
        });
    }

    private static Label createBadge(String value) {
        Label badge = new Label(value);
        badge.setStyle(resolveBadgeStyle(value));
        badge.setPadding(new javafx.geometry.Insets(2, 8, 2, 8));
        badge.setMinWidth(60);
        badge.setAlignment(Pos.CENTER);
        return badge;
    }

    public static String formatValue(Object val, ColumnType type) {
        if (val == null) return "";
        if (type == ColumnType.AMOUNT && val instanceof BigDecimal) {
            return CURRENCY_FORMAT.format(val);
        }
        if (type == ColumnType.DATE && val instanceof LocalDate) {
            return ((LocalDate) val).format(DATE_FORMAT);
        }
        if (type == ColumnType.DATETIME && val instanceof LocalDateTime) {
            return ((LocalDateTime) val).format(DATETIME_FORMAT);
        }
        return String.valueOf(val);
    }

    private static boolean isBadgeColumn(String title) {
        if (title == null) return false;
        String t = title.toUpperCase();
        return t.contains("STATUS") || t.contains("TYPE") || t.contains("PAYMODE") || 
               t.contains("CLASSIFICATION") || t.contains("SECTION") || t.contains("SUPPLY") || 
               t.contains("SEVERITY") || t.contains("METRIC");
    }

    private static String resolveBadgeStyle(String value) {
        String val = value.toUpperCase();
        if (val.contains("EXPIRED") || val.contains("RISK") || val.contains("MISMATCH") || val.contains("HIGH") || val.contains("ERROR") || val.contains("MISSING")) 
            return "-fx-background-color: #fee2e2; -fx-text-fill: #991b1b; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
        if (val.contains("WARNING") || val.contains("CRITICAL") || val.contains("WARN") || val.contains("BLOCKER")) 
            return "-fx-background-color: #ffedd5; -fx-text-fill: #9a3412; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
        if (val.contains("REVIEW")) 
            return "-fx-background-color: #fef9c3; -fx-text-fill: #854d0e; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
        if (val.contains("RCM")) 
            return "-fx-background-color: #dbeafe; -fx-text-fill: #1d4ed8; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
        if (val.contains("FILED") || val.contains("SUCCESS") || val.contains("LOCKED") || val.contains("PAID") || val.contains("MATCHED")) 
            return "-fx-background-color: #dcfce7; -fx-text-fill: #166534; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
        return "-fx-background-color: #f1f5f9; -fx-text-fill: #475569; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
    }
}
