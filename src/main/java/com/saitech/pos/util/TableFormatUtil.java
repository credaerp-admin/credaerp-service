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
        tableView.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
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
        
        // Use prefWidth as a 'weight' for constrained resize policy
        col.setPrefWidth(parent.getWidth() * config.getWidthRatio());
        col.setMinWidth(50);
        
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
            private final Text text = new Text();
            private final Tooltip tooltip = new Tooltip();

            {
                // Align content to center-left by default for better report readability
                setAlignment(Pos.CENTER_LEFT);
                setPadding(new javafx.geometry.Insets(8, 12, 8, 12));
                // Ensure wrapping width is never negative
                text.wrappingWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                    () -> Math.max(0, column.getWidth() - 25), column.widthProperty()));
                
                text.fontProperty().bind(fontProperty());
                text.fillProperty().bind(textFillProperty());
                text.setTextAlignment(TextAlignment.LEFT);
                
                setGraphic(text);
                setPrefHeight(Control.USE_COMPUTED_SIZE);
                setMinHeight(Control.USE_COMPUTED_SIZE);
            }

            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    text.setText(null);
                    setGraphic(null);
                    setTooltip(null);
                    setStyle("");
                } else {
                    String itemString = String.valueOf(item);
                    if (isBadgeColumn(col.getText())) {
                        text.setText(itemString);
                        text.setTextAlignment(TextAlignment.CENTER);
                        setGraphic(text);
                        setText(null);
                        setAlignment(Pos.CENTER);
                        setStyle(resolveBadgeStyle(itemString));
                    } else {
                        text.setText(itemString);
                        
                        // Dynamic alignment based on ColumnType
                        if (type == ColumnType.AMOUNT || type == ColumnType.QTY || type == ColumnType.INTEGER) {
                            text.setTextAlignment(TextAlignment.RIGHT);
                            setAlignment(Pos.CENTER_RIGHT);
                            setStyle("-fx-alignment: CENTER-RIGHT;");
                        } else {
                            text.setTextAlignment(TextAlignment.LEFT);
                            setAlignment(Pos.CENTER_LEFT);
                            setStyle("-fx-alignment: CENTER-LEFT;");
                        }
                        
                        setGraphic(text);
                        setText(null);
                    }
                    
                    tooltip.setText(itemString);
                    setTooltip(tooltip);
                }
            }
        });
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
        if (val.contains("EXPIRED") || val.contains("RISK") || val.contains("MISMATCH") || val.contains("HIGH") || val.contains("ERROR")) return "-fx-background-color: #fee2e2; -fx-text-fill: #991b1b; -fx-background-radius: 4; -fx-padding: 2 6; -fx-alignment: CENTER;";
        if (val.contains("WARNING") || val.contains("CRITICAL") || val.contains("WARN") || val.contains("BLOCKER")) return "-fx-background-color: #ffedd5; -fx-text-fill: #9a3412; -fx-background-radius: 4; -fx-padding: 2 6; -fx-alignment: CENTER;";
        if (val.contains("REVIEW")) return "-fx-background-color: #fef9c3; -fx-text-fill: #854d0e; -fx-background-radius: 4; -fx-padding: 2 6; -fx-alignment: CENTER;";
        if (val.contains("RCM")) return "-fx-background-color: #dbeafe; -fx-text-fill: #1d4ed8; -fx-background-radius: 4; -fx-padding: 2 6; -fx-alignment: CENTER;";
        if (val.contains("FILED") || val.contains("SUCCESS") || val.contains("LOCKED") || val.contains("PAID")) return "-fx-background-color: #dcfce7; -fx-text-fill: #166534; -fx-background-radius: 4; -fx-padding: 2 6; -fx-alignment: CENTER;";
        return "-fx-background-color: #f1f5f9; -fx-text-fill: #475569; -fx-background-radius: 4; -fx-padding: 2 6; -fx-alignment: CENTER;";
    }
}
