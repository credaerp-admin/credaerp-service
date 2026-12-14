package com.saitech.pos.util;

import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Tooltip;
import javafx.util.Duration;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBoxBase;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.Labeled;
import javafx.scene.control.ChoiceBox;
import javafx.scene.Node;
import javafx.scene.text.Text;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.util.Callback;
import javafx.util.StringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;

public final class UiUtil {
    private static final Logger logger = LoggerFactory.getLogger(UiUtil.class);
    private static final String APP_STYLESHEET = "/css/style.css";
    private static final String SELECTION_BEHAVIOR_KEY = UiUtil.class.getName() + ".selectionBehaviorInstalled";

    private static final String WINDOWS_STYLESHEET = "/css/style-windows.css";
    private static final boolean IS_WINDOWS =
            System.getProperty("os.name", "").toLowerCase().contains("windows");

    private UiUtil() {
    }

    public static Scene createStyledScene(Class<?> resourceClass, Parent root) {
        Scene scene = new Scene(root);
        applyAppStyles(resourceClass, scene);
        return scene;
    }

    public static void applyAppStyles(Class<?> resourceClass, Scene scene) {
        if (scene == null) {
            return;
        }

        String stylesheet = resolveStylesheet(resourceClass);
        if (stylesheet != null && !scene.getStylesheets().contains(stylesheet)) {
            scene.getStylesheets().add(stylesheet);
        }

        // On Windows, inject a vibrancy-boost stylesheet to compensate for
        // Direct3D/ClearType rendering being less saturated than macOS Metal/Quartz.
        if (IS_WINDOWS) {
            URL winCss = UiUtil.class.getResource(WINDOWS_STYLESHEET);
            if (winCss != null) {
                String winSheet = winCss.toExternalForm();
                if (!scene.getStylesheets().contains(winSheet)) {
                    scene.getStylesheets().add(winSheet);
                }
            }
        }

        installSelectionBehavior(scene);
    }

    public static void applyAppStyles(Class<?> resourceClass, Parent parent) {
        if (parent == null) {
            return;
        }

        String stylesheet = resolveStylesheet(resourceClass);
        if (stylesheet != null && !parent.getStylesheets().contains(stylesheet)) {
            parent.getStylesheets().add(stylesheet);
        }

        if (IS_WINDOWS) {
            URL winCss = UiUtil.class.getResource(WINDOWS_STYLESHEET);
            if (winCss != null) {
                String winSheet = winCss.toExternalForm();
                if (!parent.getStylesheets().contains(winSheet)) {
                    parent.getStylesheets().add(winSheet);
                }
            }
        }
    }


    public static void styleAlert(Class<?> resourceClass, Alert alert) {
        if (alert == null) {
            return;
        }

        Window activeWindow = getActiveWindow();
        if (activeWindow != null) {
            try {
                alert.initOwner(activeWindow);
            } catch (IllegalStateException ignored) {
                // Dialog owner cannot be changed once attached or visible.
            }
        }

        DialogPane dialogPane = alert.getDialogPane();
        if (dialogPane == null) {
            return;
        }

        // Programmatically set premium dimensions and enable wrap text on all labels
        dialogPane.setMinWidth(520);
        dialogPane.setPrefWidth(580);

        String contentText = alert.getContentText();
        if (contentText != null && !contentText.isBlank()) {
            Label contentLabel = new Label(contentText);
            contentLabel.setWrapText(true);
            contentLabel.setMaxWidth(Double.MAX_VALUE);
            contentLabel.setStyle("-fx-font-size: 13.5px; -fx-line-spacing: 2px; -fx-text-fill: -t-text-primary;");

            if (contentText.lines().count() > 8 || contentText.length() > 300) {
                ScrollPane scrollPane = new ScrollPane(contentLabel);
                scrollPane.setFitToWidth(true);
                scrollPane.setMaxHeight(320);
                scrollPane.setStyle("-fx-background-color: transparent; -fx-background: transparent; -fx-padding: 0;");
                dialogPane.setContent(scrollPane);
            } else {
                dialogPane.setContent(contentLabel);
            }
            alert.setContentText(null);
        }

        enableLabelWrapping(dialogPane);

        String stylesheet = resolveStylesheet(resourceClass);
        if (stylesheet != null && !dialogPane.getStylesheets().contains(stylesheet)) {
            dialogPane.getStylesheets().add(stylesheet);
        }
        // Apply Windows vibrancy boost to dialogs as well
        if (IS_WINDOWS) {
            URL winCss = UiUtil.class.getResource(WINDOWS_STYLESHEET);
            if (winCss != null) {
                String winSheet = winCss.toExternalForm();
                if (!dialogPane.getStylesheets().contains(winSheet)) {
                    dialogPane.getStylesheets().add(winSheet);
                }
            }
        }
    }


    private static void enableLabelWrapping(Node node) {
        if (node instanceof javafx.scene.control.Label label) {
            label.setWrapText(true);
        } else if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                enableLabelWrapping(child);
            }
        }
    }

    public static void configureModal(Stage stage, Window owner) {
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        } else {
            stage.initModality(Modality.APPLICATION_MODAL);
        }
    }

    public static Screen getScreenForWindow(Window window) {
        if (window != null) {
            for (Screen screen : Screen.getScreens()) {
                if (screen.getVisualBounds().contains(window.getX() + window.getWidth() / 2,
                        window.getY() + window.getHeight() / 2)) {
                    return screen;
                }
            }
        }
        return Screen.getPrimary();
    }

    /**
     * Configures a modal dialog stage so that it respects screen boundaries,
     * fits comfortably on lower-resolution displays (e.g. 1366x768 Windows laptops with 125%/150% scaling),
     * and never pushes footer action buttons (Save/Cancel) off-screen.
     */
    public static void configureResponsiveModal(Stage stage, Window owner, double prefWidth, double prefHeight) {
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        } else {
            Window active = getActiveWindow();
            if (active != null) {
                stage.initOwner(active);
                stage.initModality(Modality.WINDOW_MODAL);
            } else {
                stage.initModality(Modality.APPLICATION_MODAL);
            }
        }

        Screen screen = getScreenForWindow(stage.getOwner());
        Rectangle2D bounds = screen.getVisualBounds();
        double maxAllowedHeight = bounds.getHeight() * 0.90;
        double maxAllowedWidth = bounds.getWidth() * 0.94;

        stage.setMaxHeight(maxAllowedHeight);
        stage.setMaxWidth(maxAllowedWidth);

        if (prefWidth > 0) {
            stage.setWidth(Math.min(prefWidth, maxAllowedWidth));
        }
        if (prefHeight > 0) {
            stage.setHeight(Math.min(prefHeight, maxAllowedHeight));
        }

        stage.centerOnScreen();
    }

    public static void configureResponsiveModal(Stage stage, Window owner) {
        configureResponsiveModal(stage, owner, -1, -1);
    }

    /**
     * Shows a print preview dialog in a responsive modal stage.
     * Automatically sizes the stage to fit comfortably within the current screen's
     * visual bounds (avoiding taskbar overlap on Windows laptops/tablets), ensures
     * footer buttons (Print, Save PDF, WhatsApp, Close) remain pinned and visible,
     * and enables scrolling on the invoice preview content.
     */
    public static void showResponsivePreviewModal(Stage stage, Window owner, ScrollPane scrollPane, HBox buttonBar, String title) {
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        } else {
            Window active = getActiveWindow();
            if (active != null) {
                stage.initOwner(active);
                stage.initModality(Modality.WINDOW_MODAL);
            } else {
                stage.initModality(Modality.APPLICATION_MODAL);
            }
        }

        stage.setTitle(title);

        VBox.setVgrow(scrollPane, Priority.ALWAYS);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefViewportHeight(-1);
        buttonBar.setMinHeight(Region.USE_PREF_SIZE);

        VBox root = new VBox(10, scrollPane, buttonBar);
        root.setStyle("-fx-background-color: #f0f0f0; -fx-padding: 10;");

        Screen screen = getScreenForWindow(stage.getOwner());
        Rectangle2D bounds = screen.getVisualBounds();
        double targetWidth = Math.min(920, bounds.getWidth() * 0.94);
        double targetHeight = Math.min(800, bounds.getHeight() * 0.88);

        Scene scene = new Scene(root, targetWidth, targetHeight);
        applyAppStyles(UiUtil.class, scene);
        stage.setScene(scene);

        stage.setMaxWidth(bounds.getWidth() * 0.96);
        stage.setMaxHeight(bounds.getHeight() * 0.92);
        stage.setWidth(targetWidth);
        stage.setHeight(targetHeight);
        stage.centerOnScreen();
    }


    public static Window getActiveWindow() {
        return Window.getWindows().stream()
                .filter(Window::isShowing)
                .filter(Window::isFocused)
                .findFirst()
                .orElseGet(() -> Window.getWindows().stream()
                        .filter(Window::isShowing)
                        .findFirst()
                        .orElse(null));
    }

    private static String resolveStylesheet(Class<?> resourceClass) {
        URL stylesheetUrl = resourceClass == null ? null : resourceClass.getResource(APP_STYLESHEET);
        if (stylesheetUrl == null) {
            stylesheetUrl = UiUtil.class.getResource(APP_STYLESHEET);
        }
        if (stylesheetUrl == null) {
            stylesheetUrl = Thread.currentThread().getContextClassLoader().getResource("css/style.css");
        }
        if (stylesheetUrl == null) {
            logger.warn("Shared stylesheet {} not found", APP_STYLESHEET);
            return null;
        }
        return stylesheetUrl.toExternalForm();
    }

    private static void installSelectionBehavior(Scene scene) {
        if (scene == null || Boolean.TRUE.equals(scene.getProperties().get(SELECTION_BEHAVIOR_KEY))) {
            return;
        }
        scene.getProperties().put(SELECTION_BEHAVIOR_KEY, Boolean.TRUE);

        // Keep the last text-bearing node under the pointer so Ctrl/Cmd+C can
        // copy static labels and table/list cells, which JavaFX does not make
        // selectable by default.
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, event ->
                scene.getProperties().put(UiUtil.class.getName() + ".copyTarget", event.getPickResult().getIntersectedNode()));

        // ── Mouse: clear stale table/list selections on background clicks ──────────
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.isConsumed() || event.getButton() != MouseButton.PRIMARY) {
                return;
            }

            Node target = event.getPickResult() != null ? event.getPickResult().getIntersectedNode() : null;
            if (isInteractiveTarget(target)) {
                return;
            }

            TableRow<?> tableRow = findAncestor(target, TableRow.class);
            if (tableRow != null && !tableRow.isEmpty()) {
                return;
            }

            ListCell<?> listCell = findAncestor(target, ListCell.class);
            if (listCell != null && !listCell.isEmpty()) {
                return;
            }

            TableView<?> clickedTableView = findAncestor(target, TableView.class);
            if (clickedTableView != null) {
                clearTableSelection(clickedTableView);
                return;
            }

            ListView<?> clickedListView = findAncestor(target, ListView.class);
            if (clickedListView != null) {
                clearListSelection(clickedListView);
                return;
            }

            clearSelectionControls(scene.getRoot());
        });

        // ── Keyboard: copy support for static text ────────────────────────────
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            boolean commandOrControl = event.isControlDown() || event.isMetaDown();
            if (commandOrControl && event.getCode() == KeyCode.C
                    && copyTextFromFocusedOrHoveredNode(scene)) {
                event.consume();
                return;
            }

            // ── Enter / Space opens a focused ComboBox or ChoiceBox dropdown ─
            if (event.getCode() != KeyCode.ENTER && event.getCode() != KeyCode.SPACE) {
                return;
            }
            Node focused = scene.getFocusOwner();
            if (focused instanceof ComboBoxBase<?> combo) {
                if (!combo.isShowing()) {
                    combo.show();
                    event.consume();
                }
            } else if (focused instanceof ChoiceBox<?> choiceBox) {
                // ChoiceBox uses show() via skin, fire a synthetic action
                choiceBox.fireEvent(new javafx.scene.input.MouseEvent(
                        javafx.scene.input.MouseEvent.MOUSE_PRESSED,
                        0, 0, 0, 0,
                        MouseButton.PRIMARY, 1,
                        false, false, false, false,
                        true, false, false, false, false, false, null));
                event.consume();
            }
        });
    }

    private static boolean copyTextFromFocusedOrHoveredNode(Scene scene) {
        Node focused = scene.getFocusOwner();
        if (focused instanceof TextInputControl input) {
            // Preserve native TextField/TextArea copy behavior, including only
            // copying the selected range rather than the entire field.
            if (input.getSelectedText() != null && !input.getSelectedText().isEmpty()) {
                return false;
            }
        }

        Node hovered = (Node) scene.getProperties().get(UiUtil.class.getName() + ".copyTarget");
        String text = copyableText(hovered);
        if ((text == null || text.isBlank()) && focused != null) {
            text = copyableText(focused);
        }
        if (text == null || text.isBlank()) {
            return false;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
        return true;
    }

    private static String copyableText(Node node) {
        Node current = node;
        while (current != null) {
            if (current instanceof TextInputControl input) {
                String selected = input.getSelectedText();
                return selected == null || selected.isEmpty() ? null : selected;
            }
            if (current instanceof Text text) {
                return text.getText();
            }
            if (current instanceof Labeled labeled) {
                return labeled.getText();
            }
            current = current.getParent();
        }
        return null;
    }

    private static boolean isInteractiveTarget(Node target) {
        Node current = target;
        while (current != null) {
            if (current instanceof ButtonBase
                    || current instanceof TextInputControl
                    || current instanceof ComboBoxBase<?>
                    || current instanceof ChoiceBox<?>
                    || current instanceof Spinner<?>) {
                return true;
            }
            if (current instanceof TableRow<?> || current instanceof ListCell<?> || current instanceof TableView<?> || current instanceof ListView<?>) {
                return false;
            }
            current = current.getParent();
        }
        return false;
    }

    private static boolean isInternalComponent(Node node) {
        Node current = node.getParent();
        while (current != null) {
            if (current instanceof ComboBoxBase<?>
                    || current instanceof ChoiceBox<?>
                    || current instanceof Spinner<?>) {
                return true;
            }
            // Check if the node is part of a Skin or internal component
            String className = current.getClass().getName();
            if (className.contains("Skin") || className.contains("Behavior")) {
                return true;
            }
            current = current.getParent();
        }
        return false;
    }

    private static <T> T findAncestor(Node node, Class<T> type) {
        Node current = node;
        while (current != null) {
            if (type.isInstance(current)) {
                return type.cast(current);
            }
            current = current.getParent();
        }
        return null;
    }

    private static void clearSelectionControls(Node node) {
        if (node == null) {
            return;
        }

        // Avoid clearing internal components of complex controls like ComboBox
        if (isInternalComponent(node)) {
            return;
        }

        if (node instanceof TableView<?> tableView) {
            clearTableSelection(tableView);
        } else if (node instanceof ListView<?> listView) {
            clearListSelection(listView);
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                clearSelectionControls(child);
            }
        }
    }

    private static void clearTableSelection(TableView<?> tableView) {
        if (tableView == null || tableView.getSelectionModel() == null) {
            return;
        }
        tableView.getSelectionModel().clearSelection();
        if (tableView.getFocusModel() != null) {
            tableView.getFocusModel().focus(-1);
        }
    }

    private static void clearListSelection(ListView<?> listView) {
        if (listView == null || listView.getSelectionModel() == null) {
            return;
        }
        listView.getSelectionModel().clearSelection();
        if (listView.getFocusModel() != null) {
            listView.getFocusModel().focus(-1);
        }
    }

    public static void installChartTooltips(XYChart<?, ?> chart) {
        if (chart == null) return;
        
        // Install on current data
        for (XYChart.Series<?, ?> series : chart.getData()) {
            installSeriesTooltips(series);
        }

        // Listen for new series being added
        chart.getData().addListener((javafx.collections.ListChangeListener<XYChart.Series<?, ?>>) c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    for (XYChart.Series<?, ?> series : c.getAddedSubList()) {
                        installSeriesTooltips(series);
                    }
                }
            }
        });
    }

    private static void installSeriesTooltips(XYChart.Series<?, ?> series) {
        // Install on current data points
        for (XYChart.Data<?, ?> data : series.getData()) {
            installDataTooltip(data, series.getName());
        }
        
        // Listen for new data points in this series
        series.getData().addListener((javafx.collections.ListChangeListener<XYChart.Data<?, ?>>) c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    for (XYChart.Data<?, ?> data : c.getAddedSubList()) {
                        installDataTooltip(data, series.getName());
                    }
                }
            }
        });
    }

    public static void installChartTooltips(PieChart chart) {
        if (chart == null) return;
        
        // Install on current data
        for (PieChart.Data data : chart.getData()) {
            installPieDataTooltip(data);
        }

        // Listen for new data points
        chart.getData().addListener((javafx.collections.ListChangeListener<PieChart.Data>) c -> {
            while (c.next()) {
                if (c.wasAdded()) {
                    for (PieChart.Data data : c.getAddedSubList()) {
                        installPieDataTooltip(data);
                    }
                }
            }
        });
    }

    private static void installPieDataTooltip(PieChart.Data data) {
        // Pre-calculate message; listener handles node creation
        data.nodeProperty().addListener((obs, oldNode, newNode) -> {
            if (newNode != null) {
                String msg = String.format("%s\nRs. %,.2f", data.getName(), data.getPieValue());
                Tooltip tooltip = createStandardTooltip(msg);
                bindStableTooltip(newNode, tooltip);
            }
        });
        
        // If node already exists
        if (data.getNode() != null) {
            String msg = String.format("%s\nRs. %,.2f", data.getName(), data.getPieValue());
            Tooltip tooltip = createStandardTooltip(msg);
            bindStableTooltip(data.getNode(), tooltip);
        }
    }

    private static void installDataTooltip(XYChart.Data<?, ?> data, String seriesName) {
        Object yVal = data.getYValue();
        String formattedVal;
        if (yVal instanceof Number) {
            double d = ((Number) yVal).doubleValue();
            if (d == (long) d) {
                formattedVal = String.format("%,d", (long) d);
            } else {
                formattedVal = String.format("%,.2f", d);
            }
            if (seriesName != null && (seriesName.toLowerCase().contains("revenue") || seriesName.toLowerCase().contains("sales") || seriesName.toLowerCase().contains("tax"))) {
                formattedVal = "Rs. " + formattedVal;
            }
        } else {
            formattedVal = String.valueOf(yVal);
        }
        
        String msg = String.format("%s\n%s: %s", seriesName != null ? seriesName : "Value", data.getXValue(), formattedVal);
        Tooltip tooltip = createStandardTooltip(msg);
        
        if (data.getNode() != null) {
            bindStableTooltip(data.getNode(), tooltip);
        }
        
        // Always listen for node changes as AreaChart/BarChart may recreate nodes
        data.nodeProperty().addListener((obs, oldNode, newNode) -> {
            if (newNode != null) bindStableTooltip(newNode, tooltip);
        });
    }

    private static void bindStableTooltip(Node node, Tooltip tooltip) {
        node.setOnMouseEntered(e -> {
            // Anchor slightly away from cursor to prevent blinking/obscuring
            tooltip.show(node, e.getScreenX() + 15, e.getScreenY() + 15);
        });
        node.setOnMouseExited(e -> tooltip.hide());
        // Follow mouse movement for a "live" feel
        node.setOnMouseMoved(e -> {
            if (tooltip.isShowing()) {
                tooltip.setAnchorX(e.getScreenX() + 15);
                tooltip.setAnchorY(e.getScreenY() + 15);
            }
        });
    }

    private static Tooltip createStandardTooltip(String message) {
        Tooltip tooltip = new Tooltip(message);
        tooltip.setShowDelay(Duration.ZERO); // Instant show
        tooltip.setHideDelay(Duration.millis(200));
        tooltip.setShowDuration(Duration.seconds(30));
        // Professional Glassmorphism style
        tooltip.setStyle("-fx-font-size: 14px; " +
                "-fx-font-family: 'Segoe UI', system-ui, sans-serif; " +
                "-fx-font-weight: bold; " +
                "-fx-background-color: rgba(15, 23, 42, 0.95); " +
                "-fx-text-fill: #f1f5f9; " +
                "-fx-padding: 10 16; " +
                "-fx-background-radius: 8; " +
                "-fx-effect: dropshadow(three-pass-box, rgba(0,0,0,0.4), 10, 0, 0, 4); " +
                "-fx-border-color: rgba(255,255,255,0.1); " +
                "-fx-border-radius: 8; " +
                "-fx-border-width: 1;");
        return tooltip;
    }

    /** Formats a monetary amount strictly to 2 decimal places (HALF_UP). */
    public static String formatAmount(BigDecimal value) {
        return roundAmount(value).toPlainString();
    }

    /** Rounds a monetary amount strictly to 2 decimal places (HALF_UP). */
    public static BigDecimal roundAmount(BigDecimal value) {
        return (value != null ? value : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    /** Reusable TableCell factory that displays any BigDecimal amount with 2 decimal places. */
    public static <T> Callback<TableColumn<T, BigDecimal>, TableCell<T, BigDecimal>> twoDecimalCellFactory() {
        return twoDecimalNumberCellFactory();
    }

    /** Reusable TableCell factory that displays any Number amount (BigDecimal/Double) with 2 decimal places. */
    public static <T, N extends Number> Callback<TableColumn<T, N>, TableCell<T, N>> twoDecimalNumberCellFactory() {
        return column -> new TableCell<>() {
            @Override
            protected void updateItem(N item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else if (item instanceof BigDecimal bd) {
                    setText(formatAmount(bd));
                } else {
                    setText(formatAmount(BigDecimal.valueOf(item.doubleValue())));
                }
            }
        };
    }

    /** Reusable StringConverter for editable BigDecimal amount cells, displaying and parsing up to 2 decimal places. */
    public static StringConverter<BigDecimal> twoDecimalStringConverter() {
        return new StringConverter<>() {
            @Override
            public String toString(BigDecimal value) {
                return value == null ? "" : formatAmount(value);
            }

            @Override
            public BigDecimal fromString(String text) {
                if (text == null || text.trim().isEmpty()) {
                    return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                }
                try {
                    return new BigDecimal(text.trim()).setScale(2, RoundingMode.HALF_UP);
                } catch (NumberFormatException e) {
                    return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                }
            }
        };
    }
}
