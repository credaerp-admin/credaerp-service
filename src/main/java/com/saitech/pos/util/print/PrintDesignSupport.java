package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.FeatureFlags;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Function;

final class PrintDesignSupport {
    private static final String FONT_FAMILY = "Arial";
    private static final String HEAD_FONT_FAMILY = "Arial";
    private static final String COLOR_TEXT = "#111111";
    private static final String COLOR_MUTED = "#111111";
    private static final String COLOR_BORDER = "#111111";
    private static final String COLOR_SOFT = "#f7f7f7";
    private static final String COLOR_PAGE = "#FFFFFF";
    private static final String COLOR_SUCCESS = "#111111";
    private static final String COLOR_DANGER = "#111111";
    private static final String COLOR_INFO = "#111111";

    private PrintDesignSupport() {
    }

    static VBox createDocumentRoot() {
        return createDocumentRoot(760);
    }

    static VBox createDocumentRoot(double prefWidth) {
        VBox root = new VBox(8);
        root.setStyle("-fx-background-color: " + COLOR_PAGE + ";" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-font-family: '" + FONT_FAMILY + "';" +
                "-fx-font-weight: bold;");
        root.setPadding(new Insets(10));
        root.setPrefWidth(prefWidth);
        return root;
    }

    static VBox createHeader(CompanySettings settings, String documentTitle, String accentColor) {
        VBox header = new VBox(5);

        Label pharmacyName = new Label(safe(settings != null ? settings.getPharmacyName() : null, FeatureFlags.getBrandName()));
        pharmacyName.setFont(Font.font(HEAD_FONT_FAMILY, FontWeight.BOLD, 20));
        pharmacyName.setTextFill(Color.web(COLOR_TEXT));
        pharmacyName.setWrapText(true);

        VBox brandBox = new VBox(3);
        brandBox.getChildren().add(pharmacyName);

        String addrText = safe(settings != null ? settings.getFullAddress() : null, "");
        if (!addrText.isBlank()) {
            Label address = new Label(addrText);
            address.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 10));
            address.setTextFill(Color.web(COLOR_MUTED));
            address.setWrapText(true);
            brandBox.getChildren().add(address);
        }

        String contactText = buildContactLine(settings);
        if (!contactText.isBlank()) {
            Label contact = new Label(contactText);
            contact.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 10));
            contact.setTextFill(Color.web(COLOR_MUTED));
            contact.setWrapText(true);
            brandBox.getChildren().add(contact);
        }

        String complianceText = buildComplianceLine(settings);
        if (!complianceText.isBlank()) {
            Label compliance = new Label(complianceText);
            compliance.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 9.5));
            compliance.setTextFill(Color.web(COLOR_TEXT));
            compliance.setWrapText(true);
            brandBox.getChildren().add(compliance);
        }
        HBox.setHgrow(brandBox, Priority.ALWAYS);

        Label documentChip = new Label(safe(documentTitle, "Document"));
        documentChip.setFont(Font.font(HEAD_FONT_FAMILY, FontWeight.BOLD, 22));
        documentChip.setTextFill(Color.web(COLOR_TEXT));
        documentChip.setAlignment(Pos.TOP_RIGHT);
        documentChip.setMaxWidth(Double.MAX_VALUE);

        VBox titleBox = new VBox(4);
        titleBox.setAlignment(Pos.TOP_RIGHT);
        titleBox.getChildren().add(documentChip);
        if (SessionManager.isTrainingMode()) {
            Label trainingChip = new Label("TRAINING USE ONLY");
            trainingChip.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.2));
            trainingChip.setTextFill(Color.web("#b00020"));
            titleBox.getChildren().add(0, trainingChip);
        }
        HBox titleRow = new HBox(10);
        titleRow.setAlignment(Pos.TOP_LEFT);
        titleRow.getChildren().addAll(brandBox, titleBox);

        header.getChildren().addAll(titleRow, createDivider());
        return header;
    }

    static GridPane createInfoGrid(List<InfoRow> rows) {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(6);
        ColumnConstraints labelCol1 = new ColumnConstraints();
        labelCol1.setPrefWidth(115);
        ColumnConstraints valueCol1 = new ColumnConstraints();
        valueCol1.setHgrow(Priority.ALWAYS);
        valueCol1.setPrefWidth(220);
        ColumnConstraints labelCol2 = new ColumnConstraints();
        labelCol2.setPrefWidth(105);
        ColumnConstraints valueCol2 = new ColumnConstraints();
        valueCol2.setHgrow(Priority.ALWAYS);
        valueCol2.setPrefWidth(220);
        grid.getColumnConstraints().addAll(labelCol1, valueCol1, labelCol2, valueCol2);
        grid.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: 1 0 1 0;" +
                "-fx-padding: 5 8;");

        int rowIndex = 0;
        for (int i = 0; i < rows.size(); i += 2) {
            InfoRow left = rows.get(i);
            InfoRow right = i + 1 < rows.size() ? rows.get(i + 1) : null;

            grid.add(label(left.label()), 0, rowIndex);
            grid.add(value(left.value()), 1, rowIndex);

            if (right != null) {
                grid.add(label(right.label()), 2, rowIndex);
                grid.add(value(right.value()), 3, rowIndex);
            }
            rowIndex++;
        }
        return grid;
    }

    static VBox createItemsSection(String caption, Node content) {
        VBox section = new VBox(4);
        Label title = new Label(safe(caption, "Details").toUpperCase());
        title.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.8));
        title.setTextFill(Color.web(COLOR_TEXT));
        title.setStyle("-fx-padding: 0 0 2 0;");
        section.getChildren().addAll(title, content);
        return section;
    }

    static <T> TableView<T> createTable(double height) {
        TableView<T> table = new TableView<>();
        table.setPrefHeight(height);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setSelectionModel(null);
        table.setFocusTraversable(false);
        table.setStyle("-fx-font-size: 9px;" +
                "-fx-font-weight: bold;" +
                "-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-table-header-border-color: transparent;" +
                "-fx-table-cell-border-color: " + COLOR_BORDER + ";");
        return table;
    }

    static <T> TableColumn<T, String> textColumn(String title, Function<T, String> mapper, double width) {
        TableColumn<T, String> col = new TableColumn<>(title);
        col.setCellValueFactory(data -> new SimpleStringProperty(safe(mapper.apply(data.getValue()), "-")));
        col.setPrefWidth(width);
        col.setSortable(false);
        col.setReorderable(false);
        col.setCellFactory(column -> wrapCell());
        return col;
    }

    static <T> TableColumn<T, Number> numberColumn(String title, Function<T, Number> mapper, double width) {
        TableColumn<T, Number> col = new TableColumn<>(title);
        col.setCellValueFactory(data -> new javafx.beans.property.SimpleObjectProperty<>(mapper.apply(data.getValue())));
        col.setPrefWidth(width);
        col.setSortable(false);
        col.setReorderable(false);
        col.setCellFactory(column -> new TableCell<>() {
            {
                setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.4));
            }
            @Override
            protected void updateItem(Number item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.toString());
            }
        });
        return col;
    }

    static <T> TableColumn<T, String> amountColumn(String title, Function<T, BigDecimal> mapper, double width) {
        TableColumn<T, String> col = new TableColumn<>(title);
        col.setCellValueFactory(data -> new SimpleStringProperty(formatCurrency(mapper.apply(data.getValue()))));
        col.setPrefWidth(width);
        col.setSortable(false);
        col.setReorderable(false);
        col.setCellFactory(column -> new TableCell<>() {
            {
                setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.4));
            }
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item);
            }
        });
        return col;
    }

    static VBox createTotalsCard(List<TotalLine> lines, String emphasisLabel, BigDecimal emphasisValue, String accentColor) {
        VBox box = new VBox(4);
        box.setAlignment(Pos.TOP_RIGHT);
        box.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-padding: 6 8;");
        for (TotalLine line : lines) {
            HBox row = new HBox(12);
            row.setAlignment(Pos.CENTER_RIGHT);
            Label label = new Label(line.label());
            label.setTextFill(Color.web(COLOR_MUTED));
            label.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.6));
            Label value = new Label(formatCurrency(line.amount()));
            value.setTextFill(Color.web(COLOR_TEXT));
            value.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.6));
            row.getChildren().addAll(label, value);
            box.getChildren().add(row);
        }
        box.getChildren().add(createDivider());
        Label emphasisCaption = new Label(emphasisLabel.toUpperCase());
        emphasisCaption.setTextFill(Color.web(COLOR_MUTED));
        emphasisCaption.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.4));

        Label emphasisAmount = new Label(formatCurrency(emphasisValue));
        emphasisAmount.setTextFill(Color.web(COLOR_TEXT));
        emphasisAmount.setFont(Font.font(HEAD_FONT_FAMILY, FontWeight.BOLD, 12));
        box.getChildren().addAll(emphasisCaption, emphasisAmount);
        return box;
    }

    static VBox createFooterPanel(String title, List<String> lines) {
        VBox box = new VBox(4);
        box.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-padding: 6 8;");
        Label heading = new Label(title);
        heading.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.8));
        heading.setTextFill(Color.web(COLOR_TEXT));
        box.getChildren().add(heading);
        for (String line : lines) {
            if (line == null || line.isBlank()) {
                continue;
            }
            Label label = new Label(line);
            label.setWrapText(true);
            label.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.3));
            label.setTextFill(Color.web(COLOR_MUTED));
            box.getChildren().add(label);
        }
        return box;
    }

    static VBox createWarningPanel(String title, String body, String accentColor) {
        VBox box = new VBox(4);
        box.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-padding: 6 8;");
        Label heading = new Label(title);
        heading.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.8));
        heading.setTextFill(Color.web(COLOR_TEXT));
        Label detail = new Label(body);
        detail.setWrapText(true);
        detail.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.3));
        detail.setTextFill(Color.web(COLOR_TEXT));
        box.getChildren().addAll(heading, detail);
        return box;
    }

    static VBox createSignaturePanel(String title, String signerLabel, String signerValue) {
        VBox box = new VBox(8);
        box.setPrefWidth(220);
        box.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-padding: 6 8;");

        Label heading = new Label(title);
        heading.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.8));
        heading.setTextFill(Color.web(COLOR_TEXT));

        Label signer = new Label(safe(signerValue, signerLabel));
        signer.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.6));
        signer.setTextFill(Color.web(COLOR_TEXT));

        Separator divider = createDivider();
        divider.setPadding(new Insets(16, 0, 0, 0));

        Label line = new Label(signerLabel);
        line.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.2));
        line.setTextFill(Color.web(COLOR_MUTED));

        box.getChildren().addAll(heading, signer, divider, line);
        return box;
    }

    static HBox createFooterColumns(Node left, Node right) {
        HBox row = new HBox(16);
        if (left != null) {
            HBox.setHgrow(left, Priority.ALWAYS);
            row.getChildren().add(left);
        }
        if (right != null) {
            row.getChildren().add(right);
        }
        return row;
    }

    static Label createBrandFooter() {
        Label footer = new Label("Powered by " + FeatureFlags.getBrandName());
        footer.setMaxWidth(Double.MAX_VALUE);
        footer.setAlignment(Pos.CENTER);
        footer.setPadding(new Insets(5, 0, 0, 0));
        footer.setStyle("-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-width: 1 0 0 0;");
        footer.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 9));
        footer.setTextFill(Color.web(COLOR_MUTED));
        return footer;
    }

    static Separator createDivider() {
        Separator separator = new Separator();
        separator.setStyle("-fx-opacity: 1; -fx-background-color: " + COLOR_BORDER + ";");
        return separator;
    }

    /**
     * Industry-standard Dual Quantity format (as seen on MedPlus, Apollo bills).
     * Examples:
     *  - 4 strips of 10 tablets → "4 Strips + 40 Tabs"
     *  - loose only (7 tablets) → "7 Pcs"
     *  - ratio=1 (bottle/vial) → "3 Units"
     *
     * @param packs      pack/strip quantity (integer)
     * @param loosePcs   additional loose pieces
     * @param unitRatio  pcs per pack (e.g. 10 for 10-tablet strip)
     */
    static String formatDualQty(int packs, int loosePcs, BigDecimal unitRatio) {
        int ratio = unitRatio != null && unitRatio.compareTo(BigDecimal.ONE) > 0
                ? unitRatio.intValue() : 1;
        int totalPcs = packs * ratio + loosePcs;

        if (ratio <= 1) {
            // Bottles/vials: no pack/piece split needed
            int total = packs + loosePcs;
            return total + " Unit" + (total != 1 ? "s" : "");
        }
        if (packs > 0 && loosePcs > 0) {
            // Mixed: strips + extra loose
            return packs + " Strip" + (packs != 1 ? "s" : "") +
                   " + " + loosePcs + " Pc" + (loosePcs != 1 ? "s" : "") +
                   " / " + totalPcs + " Pcs";
        }
        if (packs > 0) {
            // Full strips only — show dual
            return packs + " Strip" + (packs != 1 ? "s" : "") +
                   " / " + totalPcs + " Pcs";
        }
        // Loose only
        return loosePcs + " Pc" + (loosePcs != 1 ? "s" : "");
    }

    static String formatCurrency(BigDecimal value) {
        BigDecimal safeValue = value != null ? value : BigDecimal.ZERO;
        return String.format("%,.2f", safeValue);
    }

    static String formatDate(LocalDateTime value) {
        return value != null ? value.format(DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a")) : "-";
    }

    static String formatDate(LocalDate value) {
        return value != null ? value.format(DateTimeFormatter.ofPattern("dd MMM yyyy")) : "-";
    }

    static String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    static String userDisplay(String username) {
        return safe(username, "System");
    }

    private static Label label(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.4));
        label.setTextFill(Color.web(COLOR_TEXT));
        return label;
    }

    private static Label value(String text) {
        Label label = new Label(safe(text, "-"));
        label.setWrapText(true);
        label.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.4));
        label.setTextFill(Color.web(COLOR_TEXT));
        return label;
    }

    private static <T> TableCell<T, String> wrapCell() {
        return new TableCell<>() {
            private final Label label = new Label();
            {
                label.setWrapText(true);
                label.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 8.4));
                label.setTextFill(Color.web(COLOR_TEXT));
                label.setMaxWidth(Double.MAX_VALUE);
            }
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                } else {
                    label.setText(item);
                    setGraphic(label);
                }
            }
        };
    }

    private static String buildContactLine(CompanySettings settings) {
        if (settings == null) {
            return "";
        }
        StringBuilder line = new StringBuilder();
        if (settings.getPhone() != null && !settings.getPhone().isBlank()) {
            line.append("Phone: ").append(settings.getPhone());
        }
        if (settings.getEmail() != null && !settings.getEmail().isBlank()) {
            if (line.length() > 0) {
                line.append("  |  ");
            }
            line.append("Email: ").append(settings.getEmail());
        }
        if (settings.getWebsite() != null && !settings.getWebsite().isBlank()) {
            if (line.length() > 0) {
                line.append("  |  ");
            }
            line.append(settings.getWebsite());
        }
        return line.toString();
    }

    private static String buildComplianceLine(CompanySettings settings) {
        if (settings == null) {
            return "";
        }
        return safe(settings.getRegulatoryLine(), "");
    }

    record InfoRow(String label, String value) {
    }

    record TotalLine(String label, BigDecimal amount) {
    }

    static String accentSuccess() {
        return COLOR_SUCCESS;
    }

    static String accentDanger() {
        return COLOR_DANGER;
    }

    static String accentInfo() {
        return COLOR_INFO;
    }
}
