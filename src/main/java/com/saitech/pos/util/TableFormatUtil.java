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
 * Centralized utility for standardized TableView formatting, alignment, and
 * wrapping.
 * Enforces CA-friendly aesthetics and print-ready layouts.
 */
public class TableFormatUtil {

    private static final DecimalFormat CURRENCY_FORMAT = new DecimalFormat("#,##0.00");
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final DateTimeFormatter DATETIME_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm");
    private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter.ofPattern("MM/yy");

    /**
     * Shorthand to add a formatted column to a Map-based TableView.
     */
    public static void addColumn(TableView<Map<String, Object>> table, String header, String key, ColumnType type,
            double width) {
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
        // CRITICAL FIX: Do NOT use CONSTRAINED_RESIZE_POLICY when columns have bound widths.
        // Doing so causes a cyclic layout evaluation loop that crushes all columns into the first one.
        tableView.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        tableView.setPlaceholder(new Label("No data available for the selected period."));
        tableView.setFixedCellSize(-1); // Enable multi-line row support
    }

    /**
     * Enforces strict proportional column widths to prevent infinite layout loops
     * when combined with text wrapping.
     */
    public static void applyStrictColumnWidths(TableColumn<?, ?> col, TableView<?> parent, double ratio) {
        // We subtract 20px from parent width to account for the vertical scrollbar.
        // This ensures the total width never exceeds the visible viewport.
        col.prefWidthProperty().bind(parent.widthProperty().subtract(20).multiply(ratio));
        col.maxWidthProperty().bind(parent.widthProperty().subtract(20).multiply(ratio));
        // Provide a robust minimum width for narrow screens
        col.setMinWidth(70);
    }

    /**
     * Binds a column's width to a percentage of the table's width.
     * Prevents horizontal overflow and column collision.
     */
    public static void bindColumnWidth(TableColumn<?, ?> col, TableView<?> parent, double ratio) {
        applyStrictColumnWidths(col, parent, ratio);
    }

    /**
     * Creates a rich column for Map-based data with automatic wrapping and
     * formatting.
     */
    public static TableColumn<Map<String, Object>, String> createMapColumn(ReportColumnConfig<?> config,
            TableView<?> parent) {
        TableColumn<Map<String, Object>, String> col = new TableColumn<>(config.getHeader().toUpperCase());

        applyStrictColumnWidths(col, parent, config.getWidthRatio());

        // Value Factory
        col.setCellValueFactory(cd -> {
            Object val = cd.getValue().get(config.getKey());
            return new SimpleStringProperty(formatValue(val, config.getType()));
        });

        setupRichCellFactory(col, config.getType());
        return col;
    }

    /**
     * Creates a column for Map-based data intended for CONSTRAINED_RESIZE_POLICY
     * tables.
     * Sets preferred width as a weight instead of binding it, preventing layout
     * distortion.
     */
    public static TableColumn<Map<String, Object>, String> createConstrainedMapColumn(ReportColumnConfig<?> config,
            TableView<?> parent) {
        TableColumn<Map<String, Object>, String> col = new TableColumn<>(config.getHeader().toUpperCase());

        // CRITICAL FIX: Unify all map columns to use strict layout bounds, preventing UI breakage
        applyStrictColumnWidths(col, parent, config.getWidthRatio());

        col.setCellValueFactory(cd -> {
            Object val = cd.getValue().get(config.getKey());
            return new SimpleStringProperty(formatValue(val, config.getType()));
        });

        setupRichCellFactory(col, config.getType());
        return col;
    }

    /**
     * Creates a rich column for ObservableList (String) based data (used in legacy
     * ReportsController).
     */
    public static TableColumn<ObservableList<String>, String> createListColumn(String header, int index, double ratio,
            ColumnType type, TableView<?> parent) {
        TableColumn<ObservableList<String>, String> col = new TableColumn<>(header.toUpperCase());
        
        applyStrictColumnWidths(col, parent, ratio);

        col.setCellValueFactory(cd -> {
            ObservableList<String> row = cd.getValue();
            return new SimpleStringProperty((row != null && index < row.size()) ? row.get(index) : "");
        });

        setupRichCellFactory(col, type);
        return col;
    }

    /**
     * Sets up a cell factory with text wrapping, alignment, and tooltips.
     * Handles generic types to prevent ClassCastException when non-string types
     * (like enums) are used.
     */
    /**
     * Sets up a cell factory with text wrapping, alignment, and tooltips.
     * Synchronizes column header and cell alignments and guarantees white text on row selection.
     */
    public static <S, T> void setupRichCellFactory(TableColumn<S, T> col, ColumnType type) {
        // Enforce alignment classes on the TableColumn so headers and cells align identically
        col.getStyleClass().removeAll("col-align-right", "col-align-left", "col-align-center");
        if (type == ColumnType.AMOUNT || type == ColumnType.QTY || type == ColumnType.INTEGER) {
            col.getStyleClass().add("col-align-right");
            col.setStyle("-fx-alignment: CENTER-RIGHT;");
        } else if (type == ColumnType.EXPIRY_DATE || isBadgeColumn(col.getText())) {
            col.getStyleClass().add("col-align-center");
            col.setStyle("-fx-alignment: CENTER;");
        } else {
            col.getStyleClass().add("col-align-left");
            col.setStyle("-fx-alignment: CENTER-LEFT;");
        }

        col.setCellFactory(column -> new TableCell<>() {
            private final Text textNode = new Text();
            private final Tooltip tooltip = new Tooltip();
            private final Label badgeNode = new Label();
            private String normalBadgeStyle = "";
            private final javafx.beans.InvalidationListener rowSelectionListener = obs -> applySelectedTextColor();

            {
                if (type == ColumnType.AMOUNT || type == ColumnType.QTY || type == ColumnType.INTEGER) {
                    setAlignment(Pos.CENTER_RIGHT);
                    textNode.setTextAlignment(TextAlignment.RIGHT);
                } else if (type == ColumnType.EXPIRY_DATE || isBadgeColumn(col.getText())) {
                    setAlignment(Pos.CENTER);
                    textNode.setTextAlignment(TextAlignment.CENTER);
                } else {
                    setAlignment(Pos.CENTER_LEFT);
                    textNode.setTextAlignment(TextAlignment.LEFT);
                }
                setPadding(new javafx.geometry.Insets(8, 10, 8, 10));

                textNode.setStyle("-fx-font-family: 'Inter', 'Segoe UI', sans-serif; -fx-font-size: 13px;");

                // Pre-configure badge node to avoid object recreation
                badgeNode.setPadding(new javafx.geometry.Insets(2, 8, 2, 8));
                badgeNode.setMinWidth(60);
                badgeNode.setAlignment(Pos.CENTER);

                setGraphic(textNode);
                setPrefHeight(Control.USE_COMPUTED_SIZE);
                setMinHeight(36); // Consistent minimum row height for readability

                // Critical: Listen to table row selection changes so cell text turns pure white immediately
                tableRowProperty().addListener((obs, oldRow, newRow) -> {
                    if (oldRow != null) {
                        oldRow.selectedProperty().removeListener(rowSelectionListener);
                    }
                    if (newRow != null) {
                        newRow.selectedProperty().addListener(rowSelectionListener);
                        applySelectedTextColor();
                    }
                });
            }

            @Override
            protected void updateItem(T item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    textNode.setText(null);
                    badgeNode.setText(null);
                    setGraphic(null);
                    setTooltip(null);
                    setStyle("");
                } else {
                    String itemString = String.valueOf(item);

                    if (isBadgeColumn(col.getText())) {
                        badgeNode.setText(itemString);
                        normalBadgeStyle = resolveBadgeStyle(itemString);
                        badgeNode.setStyle(normalBadgeStyle);
                        setGraphic(badgeNode);
                        setAlignment(Pos.CENTER);
                    } else {
                        textNode.setText(itemString);
                        setGraphic(textNode);

                        // Alignment Logic
                        if (type == ColumnType.AMOUNT || type == ColumnType.QTY || type == ColumnType.INTEGER) {
                            textNode.setTextAlignment(TextAlignment.RIGHT);
                            setAlignment(Pos.CENTER_RIGHT);
                        } else if (isBadgeColumn(col.getText())) {
                            textNode.setTextAlignment(TextAlignment.CENTER);
                            setAlignment(Pos.CENTER);
                        } else {
                            textNode.setTextAlignment(TextAlignment.LEFT);
                            setAlignment(Pos.CENTER_LEFT);
                        }

                        // Wrapping Logic: Only wrap for long descriptive text fields
                        String header = (col.getText() != null) ? col.getText().toUpperCase() : "";
                        boolean allowsWrap = type == ColumnType.TEXT &&
                                (header.contains("DESCRIPTION") || header.contains("NAME") || header.contains("REASON")
                                        || header.contains("ITEM") || header.contains("NOTE") || header.contains("METRIC")
                                        || header.contains("ADDRESS") || header.contains("HINT") || header.contains("REMARK")
                                        || header.contains("GST") || header.contains("EMAIL") || header.contains("PHONE")
                                        || header.contains("CONTACT") || header.contains("MFR") || header.contains("MANUFACTURER")
                                        || header.contains("MESSAGE") || header.contains("ISSUE") || header.contains("DETAIL")
                                        || header.contains("COMMENT"));

                        if (!allowsWrap) {
                            textNode.wrappingWidthProperty().unbind();
                            textNode.setWrappingWidth(0); // Disable wrapping for IDs/Dates/Amounts
                        } else {
                            if (!textNode.wrappingWidthProperty().isBound()) {
                                textNode.wrappingWidthProperty().bind(column.widthProperty().subtract(20));
                            }
                        }

                        setMaxHeight(80); 
                    }

                    tooltip.setText(itemString);
                    setTooltip(tooltip);
                    applySelectedTextColor();
                }
            }

            @Override
            public void updateSelected(boolean selected) {
                super.updateSelected(selected);
                applySelectedTextColor();
            }

            private void applySelectedTextColor() {
                if (isEmpty()) return;
                boolean rowSelected = getTableRow() != null && getTableRow().isSelected();
                String fill = rowSelected ? "white" : "-t-text-primary";
                textNode.setStyle("-fx-font-family: 'Inter', 'Segoe UI', sans-serif; -fx-font-size: 13px; -fx-fill: " + fill + ";");
                badgeNode.setStyle(rowSelected
                        ? "-fx-background-color: rgba(255,255,255,0.22); -fx-text-fill: white; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;"
                        : normalBadgeStyle);
            }
        });
    }

    /**
     * Replaces standard clipping column headers with multi-line wrapping Labels.
     * Prevents truncation on narrow but densely packed tables (like GSTR-1).
     */
    public static void setupWrappingHeader(TableColumn<?, ?> col) {
        Label headerLabel = new Label(col.getText());
        headerLabel.setWrapText(true);
        headerLabel.setAlignment(Pos.CENTER);
        headerLabel.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-alignment: center;");
        // Minimum header height to ensure 2-3 lines can fit if needed
        headerLabel.setMinHeight(40);
        col.setGraphic(headerLabel);
        col.setText(""); // Clear default text to prevent double rendering
    }

    public static String formatValue(Object val, ColumnType type) {
        if (val == null)
            return "";
        if (type == ColumnType.AMOUNT && val instanceof BigDecimal) {
            return CURRENCY_FORMAT.format(val);
        }
        if (type == ColumnType.DATE && val instanceof LocalDate) {
            return ((LocalDate) val).format(DATE_FORMAT);
        }
        if (type == ColumnType.EXPIRY_DATE) {
            if (val instanceof LocalDate) return ((LocalDate) val).format(EXPIRY_FORMAT);
            if (val instanceof java.sql.Date) return ((java.sql.Date) val).toLocalDate().format(EXPIRY_FORMAT);
            if (val instanceof LocalDateTime) return ((LocalDateTime) val).toLocalDate().format(EXPIRY_FORMAT);
            if (val != null) {
                String s = val.toString().trim();
                if (s.matches("\\d{2}/\\d{2}")) return s;
                try { return LocalDate.parse(s).format(EXPIRY_FORMAT); } catch (Exception ignored) {}
                try { return LocalDate.parse(s, DATE_FORMAT).format(EXPIRY_FORMAT); } catch (Exception ignored) {}
            }
        }
        if (type == ColumnType.DATETIME && val instanceof LocalDateTime) {
            return ((LocalDateTime) val).format(DATETIME_FORMAT);
        }
        return String.valueOf(val);
    }

    private static boolean isBadgeColumn(String title) {
        if (title == null)
            return false;
        String t = title.toUpperCase();
        // NOTE: "METRIC" intentionally removed — GSTR-3B description column must render as wrapping text, not badge.
        // "SUPPLY" kept only for supply_type STATUS badges, not long descriptions.
        return t.equals("STATUS") || t.equals("TYPE") || t.equals("PAYMODE") ||
                t.equals("SECTION") || t.equals("SEVERITY") ||
                t.equals("SUPPLY TYPE") || t.equals("CLASSIFICATION") ||
                (t.contains("STATUS") && !t.contains("DESCRIPTION") && !t.contains("METRIC"));
    }

    private static String resolveBadgeStyle(String value) {
        String val = value.toUpperCase();
        if (val.contains("EXPIRED") || val.contains("RISK") || val.contains("MISMATCH") || val.contains("HIGH")
                || val.contains("ERROR") || val.contains("MISSING"))
            return "-fx-background-color: #fee2e2; -fx-text-fill: #991b1b; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
        if (val.contains("WARNING") || val.contains("CRITICAL") || val.contains("WARN") || val.contains("BLOCKER"))
            return "-fx-background-color: #ffedd5; -fx-text-fill: #9a3412; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
        if (val.contains("REVIEW"))
            return "-fx-background-color: #fef9c3; -fx-text-fill: #854d0e; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
        if (val.contains("RCM"))
            return "-fx-background-color: #dbeafe; -fx-text-fill: #1d4ed8; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
        if (val.contains("FILED") || val.contains("SUCCESS") || val.contains("LOCKED") || val.contains("PAID")
                || val.contains("MATCHED"))
            return "-fx-background-color: #dcfce7; -fx-text-fill: #166534; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
        return "-fx-background-color: #f1f5f9; -fx-text-fill: #475569; -fx-background-radius: 6; -fx-font-weight: bold; -fx-font-size: 11px;";
    }
}
