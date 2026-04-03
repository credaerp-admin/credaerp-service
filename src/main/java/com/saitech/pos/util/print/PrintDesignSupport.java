package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.SessionManager;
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
    private static final String FONT_FAMILY = "'Segoe UI', 'Roboto', 'Inter', 'SF Pro Display', sans-serif";
    private static final String COLOR_TEXT = "#1e293b";
    private static final String COLOR_MUTED = "#64748b";
    private static final String COLOR_BORDER = "#e2e8f0";
    private static final String COLOR_SOFT = "#f8fafc";
    private static final String COLOR_PAGE = "#FFFFFF";
    private static final String COLOR_SUCCESS = "#10b981";
    private static final String COLOR_DANGER = "#ef4444";
    private static final String COLOR_INFO = "#1066c2";

    private PrintDesignSupport() {
    }

    static VBox createDocumentRoot() {
        return createDocumentRoot(760);
    }

    static VBox createDocumentRoot(double prefWidth) {
        VBox root = new VBox(18);
        root.setStyle("-fx-background-color: " + COLOR_PAGE + ";" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-radius: 18;" +
                "-fx-background-radius: 18;" +
                "-fx-font-family: '" + FONT_FAMILY + "';");
        root.setPadding(new Insets(28));
        root.setPrefWidth(prefWidth);
        return root;
    }

    static VBox createHeader(CompanySettings settings, String documentTitle, String accentColor) {
        VBox header = new VBox(8);

        Label pharmacyName = new Label(safe(settings != null ? settings.getPharmacyName() : null, "ArogyaPOS"));
        pharmacyName.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 21));
        pharmacyName.setTextFill(Color.web(COLOR_TEXT));

        Label address = new Label(safe(settings != null ? settings.getFullAddress() : null, ""));
        address.setFont(Font.font(FONT_FAMILY, 10));
        address.setTextFill(Color.web(COLOR_MUTED));
        address.setWrapText(true);

        Label contact = new Label(buildContactLine(settings));
        contact.setFont(Font.font(FONT_FAMILY, 10));
        contact.setTextFill(Color.web(COLOR_MUTED));
        contact.setWrapText(true);

        Label compliance = new Label(buildComplianceLine(settings));
        compliance.setFont(Font.font(FONT_FAMILY, 9));
        compliance.setTextFill(Color.web(COLOR_MUTED));
        compliance.setWrapText(true);

        HBox titleRow = new HBox(12);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        VBox brandBox = new VBox(4, pharmacyName, address, contact, compliance);
        HBox.setHgrow(brandBox, Priority.ALWAYS);

        Label documentChip = new Label(documentTitle.toUpperCase());
        documentChip.setStyle("-fx-background-color: " + accentColor + ";" +
                "-fx-background-radius: 999;" +
                "-fx-padding: 8 16;" +
                "-fx-font-size: 10px;" +
                "-fx-font-weight: 700;" +
                "-fx-text-fill: white;" +
                "-fx-letter-spacing: 0.8px;");

        if (SessionManager.isTrainingMode()) {
            VBox chips = new VBox(8);
            chips.setAlignment(Pos.CENTER_RIGHT);
            Label trainingChip = new Label("TRAINING USE ONLY");
            trainingChip.setStyle("-fx-background-color: " + COLOR_DANGER + ";" +
                    "-fx-background-radius: 999;" +
                    "-fx-padding: 6 14;" +
                    "-fx-font-size: 9px;" +
                    "-fx-font-weight: 700;" +
                    "-fx-text-fill: white;");
            chips.getChildren().addAll(trainingChip, documentChip);
            titleRow.getChildren().addAll(brandBox, chips);
        } else {
            titleRow.getChildren().addAll(brandBox, documentChip);
        }

        header.getChildren().addAll(titleRow, createDivider());
        return header;
    }

    static GridPane createInfoGrid(List<InfoRow> rows) {
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(10);
        ColumnConstraints labelCol1 = new ColumnConstraints();
        labelCol1.setPrefWidth(115);
        ColumnConstraints valueCol1 = new ColumnConstraints();
        valueCol1.setHgrow(Priority.ALWAYS);
        valueCol1.setPrefWidth(220);
        ColumnConstraints labelCol2 = new ColumnConstraints();
        labelCol2.setPrefWidth(115);
        ColumnConstraints valueCol2 = new ColumnConstraints();
        valueCol2.setHgrow(Priority.ALWAYS);
        valueCol2.setPrefWidth(220);
        grid.getColumnConstraints().addAll(labelCol1, valueCol1, labelCol2, valueCol2);
        grid.setStyle("-fx-background-color: " + COLOR_SOFT + ";" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-radius: 14;" +
                "-fx-background-radius: 14;" +
                "-fx-padding: 18 16;");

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
        VBox section = new VBox(8);
        Label title = new Label(caption);
        title.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 12));
        title.setTextFill(Color.web(COLOR_TEXT));
        section.getChildren().addAll(title, content);
        return section;
    }

    static <T> TableView<T> createTable(double height) {
        TableView<T> table = new TableView<>();
        table.setPrefHeight(height);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        table.setSelectionModel(null);
        table.setFocusTraversable(false);
        table.setStyle("-fx-font-size: 11px;" +
                "-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-radius: 14;" +
                "-fx-background-radius: 14;" +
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
        return col;
    }

    static VBox createTotalsCard(List<TotalLine> lines, String emphasisLabel, BigDecimal emphasisValue, String accentColor) {
        VBox box = new VBox(8);
        box.setAlignment(Pos.TOP_RIGHT);
        box.setStyle("-fx-background-color: " + COLOR_SOFT + ";" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-radius: 14;" +
                "-fx-background-radius: 14;" +
                "-fx-padding: 16 18;");
        for (TotalLine line : lines) {
            HBox row = new HBox(18);
            row.setAlignment(Pos.CENTER_RIGHT);
            Label label = new Label(line.label());
            label.setTextFill(Color.web(COLOR_MUTED));
            label.setFont(Font.font(FONT_FAMILY, 11));
            Label value = new Label(formatCurrency(line.amount()));
            value.setTextFill(Color.web(COLOR_TEXT));
            value.setFont(Font.font(FONT_FAMILY, FontWeight.SEMI_BOLD, 11));
            row.getChildren().addAll(label, value);
            box.getChildren().add(row);
        }
        box.getChildren().add(createDivider());
        Label emphasisCaption = new Label(emphasisLabel.toUpperCase());
        emphasisCaption.setTextFill(Color.web(COLOR_MUTED));
        emphasisCaption.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 10));

        Label emphasisAmount = new Label(formatCurrency(emphasisValue));
        emphasisAmount.setTextFill(Color.web(accentColor));
        emphasisAmount.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 18));
        box.getChildren().addAll(emphasisCaption, emphasisAmount);
        return box;
    }

    static VBox createFooterPanel(String title, List<String> lines) {
        VBox box = new VBox(6);
        box.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-radius: 14;" +
                "-fx-background-radius: 14;" +
                "-fx-padding: 14 16;");
        Label heading = new Label(title);
        heading.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 11));
        heading.setTextFill(Color.web(COLOR_TEXT));
        box.getChildren().add(heading);
        for (String line : lines) {
            if (line == null || line.isBlank()) {
                continue;
            }
            Label label = new Label(line);
            label.setWrapText(true);
            label.setFont(Font.font(FONT_FAMILY, 10));
            label.setTextFill(Color.web(COLOR_MUTED));
            box.getChildren().add(label);
        }
        return box;
    }

    static VBox createWarningPanel(String title, String body, String accentColor) {
        VBox box = new VBox(4);
        box.setStyle("-fx-background-color: #FFF8F4;" +
                "-fx-border-color: " + accentColor + ";" +
                "-fx-border-radius: 14;" +
                "-fx-background-radius: 14;" +
                "-fx-padding: 14 16;");
        Label heading = new Label(title);
        heading.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 11));
        heading.setTextFill(Color.web(accentColor));
        Label detail = new Label(body);
        detail.setWrapText(true);
        detail.setFont(Font.font(FONT_FAMILY, 10));
        detail.setTextFill(Color.web(COLOR_TEXT));
        box.getChildren().addAll(heading, detail);
        return box;
    }

    static VBox createSignaturePanel(String title, String signerLabel, String signerValue) {
        VBox box = new VBox(8);
        box.setPrefWidth(220);
        box.setStyle("-fx-background-color: white;" +
                "-fx-border-color: " + COLOR_BORDER + ";" +
                "-fx-border-radius: 14;" +
                "-fx-background-radius: 14;" +
                "-fx-padding: 14 16;");

        Label heading = new Label(title);
        heading.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 11));
        heading.setTextFill(Color.web(COLOR_TEXT));

        Label signer = new Label(safe(signerValue, signerLabel));
        signer.setFont(Font.font(FONT_FAMILY, FontWeight.SEMI_BOLD, 11));
        signer.setTextFill(Color.web(COLOR_TEXT));

        Separator divider = createDivider();
        divider.setPadding(new Insets(18, 0, 0, 0));

        Label line = new Label(signerLabel);
        line.setFont(Font.font(FONT_FAMILY, 9.5));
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

    static Separator createDivider() {
        Separator separator = new Separator();
        separator.setStyle("-fx-opacity: 0.7;");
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
        return String.format("Rs. %,.2f", safeValue);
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
        label.setFont(Font.font(FONT_FAMILY, FontWeight.BOLD, 10));
        label.setTextFill(Color.web(COLOR_MUTED));
        return label;
    }

    private static Label value(String text) {
        Label label = new Label(safe(text, "-"));
        label.setWrapText(true);
        label.setFont(Font.font(FONT_FAMILY, FontWeight.SEMI_BOLD, 10));
        label.setTextFill(Color.web(COLOR_TEXT));
        return label;
    }

    private static <T> TableCell<T, String> wrapCell() {
        return new TableCell<>() {
            private final Label label = new Label();
            {
                label.setWrapText(true);
                label.setFont(Font.font(FONT_FAMILY, 10));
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
        StringBuilder line = new StringBuilder();
        String regulatory = settings.getRegulatoryLine();
        if (regulatory != null && !regulatory.isBlank()) {
            line.append(regulatory);
        }
        String fssai = settings.getEffectiveFssai();
        if (fssai != null && !fssai.isBlank()) {
            if (line.length() > 0) {
                line.append("  |  ");
            }
            line.append(fssai);
        }
        return line.toString();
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
