package com.saitech.pos.e2e;

import com.saitech.pos.App;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.User;
import com.saitech.pos.util.DatabaseInitializer;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.TrainingModeService;
import javafx.event.ActionEvent;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testfx.api.FxToolkit;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.framework.junit5.Start;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeoutException;

@ExtendWith(ApplicationExtension.class)
public abstract class BaseE2ETest extends ApplicationTest {
    protected static final Logger logger = LoggerFactory.getLogger(BaseE2ETest.class);
    private static final DateTimeFormatter MONTH_YEAR_FORMATTER = DateTimeFormatter.ofPattern("MM/yy");

    protected static final int E2E_TENANT_ID = 99;
    protected static final String E2E_USERNAME = "e2e_admin_t99";
    protected static final String E2E_PASSWORD = "PosAdmin!123";
    protected static final String E2E_CATEGORY = "E2E OTC T99";
    protected static final String E2E_TAX = "E2E GST 12 T99";
    protected static final int E2E_TRAINING_TENANT_ID = TrainingModeService.getTrainingTenantId(E2E_TENANT_ID);

    protected Stage primaryStage;

    static {
        System.setProperty("pos.test.mode", "true");
        System.setProperty("testfx.launch.timeout", "120000");
        System.setProperty("testfx.setup.timeout", "120000");
        applyTestDbOverride("e2e.db.url", "db.url");
        applyTestDbOverride("e2e.db.user", "db.user");
        applyTestDbOverride("e2e.db.password", "db.password");
        applyTestDbOverride("e2e.db.driver", "db.driver");
        System.setProperty("testfx.robot", "glass");
        if ("true".equals(System.getProperty("testfx.headless"))) {
            System.setProperty("java.awt.headless", "true");
            System.setProperty("prism.order", "sw");
            System.setProperty("glass.platform", "Monocle");
            System.setProperty("monocle.platform", "Headless");
            System.setProperty("headless.geometry", "1366x900-32");
            System.setProperty("monocle.screen.width", "1366");
            System.setProperty("monocle.screen.height", "900");
        }
    }

    @BeforeAll
    public static void setupSpec() throws Exception {
        TenantContext.setCurrentTenantId(E2E_TENANT_ID);
        DatabaseInitializer.initialize();
        DatabaseUtil.getConnection().close();
    }

    @BeforeEach
    public void resetSessionState() {
        SessionManager.logout();
        TenantContext.setCurrentTenantId(E2E_TENANT_ID);
        CompanySettingsDAO.invalidateCache();
    }

    @Start
    public void start(Stage stage) throws Exception {
        Thread currentThread = Thread.currentThread();
        if (!"JavaFX Application Thread".equals(currentThread.getName())) {
            currentThread.setName("JavaFX Application Thread");
        }
        Platform.setImplicitExit(false);
        prepareIsolatedTenant();
        TenantContext.setCurrentTenantId(E2E_TENANT_ID);
        primaryStage = stage;
        // Keep the stage within the explicit Monocle framebuffer size.
        stage.setWidth(1366);
        stage.setHeight(900);
        new App().start(stage);
        
        // Inject stylesheet to resolve CSS variable lookups (-color-primary, etc.)
        if (stage.getScene() != null) {
            String css = getClass().getResource("/css/style.css").toExternalForm();
            if (!stage.getScene().getStylesheets().contains(css)) {
                stage.getScene().getStylesheets().add(css);
            }
        }
    }

    @AfterEach
    public void cleanupWindows() {
        closeSecondaryWindows();
        SessionManager.logout();
        TenantContext.setCurrentTenantId(E2E_TENANT_ID);
    }

    @AfterAll
    public static void cleanupSpec() throws Exception {
        try {
            FxToolkit.cleanupStages();
            FxToolkit.hideStage();
        } catch (TimeoutException e) {
            logger.warn("Stage cleanup timed out", e);
        } finally {
            SessionManager.logout();
            CompanySettingsDAO.invalidateCache();
        }
    }

    protected void loginAsTestUser() {
        login(E2E_USERNAME, E2E_PASSWORD);
    }

    protected void login(String username, String password) {
        waitForNode("#usernameField", 45000);
        waitForNode("#passwordField", 45000);
        waitForNode("#loginButton", 45000);
        clearAndWrite("#usernameField", username);
        clearAndWrite("#passwordField", password);
        fireButton("#loginButton");
        waitForNode("#dashboardNavBtn", 45000);
        waitForNode("#contentArea", 45000);
        ensureOperationalShifts();
    }

    protected Node waitForNode(String query, long timeoutMs) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                Node node = findVisibleNode(query);
                if (node != null) {
                    return node;
                }
            } catch (Exception ignored) {
            }
            waitFor(200);
        }
        throw new RuntimeException("Timeout waiting for node: " + query);
    }

    protected void waitForText(String query, String expectedText, long timeoutMs) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                Node node = findVisibleNode(query);
                if (node instanceof Labeled labeled && expectedText.equals(labeled.getText())) {
                    return;
                }
                if (node instanceof TextInputControl textInput && expectedText.equals(textInput.getText())) {
                    return;
                }
            } catch (Exception ignored) {
            }
            waitFor(200);
        }
        throw new RuntimeException("Timeout waiting for text '" + expectedText + "' on node: " + query);
    }

    protected void waitForAmountText(String query, String expectedText, long timeoutMs) {
        String normalizedExpected = normalizeAmountText(expectedText);
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                Node node = findVisibleNode(query);
                if (node instanceof Labeled labeled
                        && normalizedExpected.equals(normalizeAmountText(labeled.getText()))) {
                    return;
                }
                if (node instanceof TextInputControl textInput
                        && normalizedExpected.equals(normalizeAmountText(textInput.getText()))) {
                    return;
                }
            } catch (Exception ignored) {
            }
            waitFor(200);
        }
        throw new RuntimeException("Timeout waiting for amount '" + expectedText + "' on node: " + query);
    }

    protected void waitForTextContains(String query, String expectedFragment, long timeoutMs) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                Node node = findVisibleNode(query);
                if (node instanceof Labeled labeled && labeled.getText() != null && labeled.getText().contains(expectedFragment)) {
                    return;
                }
                if (node instanceof TextInputControl textInput && textInput.getText() != null && textInput.getText().contains(expectedFragment)) {
                    return;
                }
            } catch (Exception ignored) {
            }
            waitFor(200);
        }
        throw new RuntimeException("Timeout waiting for text containing '" + expectedFragment + "' on node: " + query);
    }

    protected void waitForCondition(BooleanSupplier condition, long timeoutMs, String description) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                if (condition.getAsBoolean()) {
                    return;
                }
            } catch (Exception ignored) {
            }
            waitFor(200);
        }
        throw new RuntimeException("Timeout waiting for " + description);
    }

    protected void waitForNodeEnabled(String query, long timeoutMs) {
        waitForCondition(() -> {
            Node node = waitForNode(query, 500);
            return !node.isDisable();
        }, timeoutMs, "node to be enabled: " + query);
    }

    private String normalizeAmountText(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("Rs.", "")
                .replace("₹", "")
                .replace(",", "")
                .trim();
    }

    protected void waitForTableRowCount(String query, int expectedCount, long timeoutMs) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                Node node = findVisibleNode(query);
                if (node instanceof TableView<?> tableView && tableView.getItems().size() >= expectedCount) {
                    return;
                }
            } catch (Exception ignored) {
            }
            waitFor(200);
        }
        throw new RuntimeException("Timeout waiting for table row count " + expectedCount + " on node: " + query);
    }

    protected void waitForToggleState(String query, boolean expectedSelected, long timeoutMs) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                Node node = findVisibleNode(query);
                if (node instanceof ToggleButton toggleButton && toggleButton.isSelected() == expectedSelected) {
                    return;
                }
            } catch (Exception ignored) {
            }
            waitFor(200);
        }
        throw new RuntimeException("Timeout waiting for toggle state " + expectedSelected + " on node: " + query);
    }

    protected void waitFor(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    protected void clearAndWrite(String query, String text) {
        ensureVisible(query);
        Node node = findVisibleNode(query);
        if (node != null) {
            clickOn(node);
        } else {
            clickOn(query);
        }
        interact(() -> {
            Node n = findVisibleNode(query);
            if (n instanceof javafx.scene.control.TextInputControl inputControl) {
                inputControl.clear();
                inputControl.setText(text);
            }
        });
    }

    protected void ensureVisible(String query) {
        Node node = findVisibleNode(query);
        if (node == null) {
            return;
        }
        ScrollPane scrollPane = findParentScrollPane(node);
        if (scrollPane == null) {
            return;
        }

        CountDownLatch latch = new CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                Node content = scrollPane.getContent();
                Bounds contentBounds = content.getBoundsInLocal();
                Bounds nodeBounds = node.localToScene(node.getBoundsInLocal());
                Bounds contentScene = content.localToScene(contentBounds);
                double nodeMinY = nodeBounds.getMinY() - contentScene.getMinY();
                double contentHeight = contentBounds.getHeight();
                double viewportHeight = scrollPane.getViewportBounds().getHeight();

                if (contentHeight > viewportHeight) {
                    double vValue = (nodeMinY - viewportHeight / 2.0) / (contentHeight - viewportHeight);
                    scrollPane.setVvalue(Math.max(0.0, Math.min(1.0, vValue)));
                }
            } finally {
                latch.countDown();
            }
        });

        try {
            latch.await();
            waitFor(250);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    protected void scrollToAndClickOn(String query) {
        ensureVisible(query);
        Node node = findVisibleNode(query);
        if (node instanceof ButtonBase button) {
            interact(button::fire);
            waitFor(250);
            return;
        }
        try {
            if (node != null) {
                clickOn(node);
            } else {
                clickOn(query);
            }
        } catch (RuntimeException ex) {
            Node fallback = node != null ? node : waitForNode(query, 5000);
            if (fallback instanceof ButtonBase button) {
                interact(button::fire);
                waitFor(250);
                return;
            }
            throw ex;
        }
    }

    protected void submitTextField(String query, String text) {
        clearAndWrite(query, text);
        interact(() -> {
            Node node = findVisibleNode(query);
            if (node instanceof javafx.scene.control.TextField textField) {
                textField.fireEvent(new ActionEvent());
            }
        });
        waitFor(250);
    }

    protected void typeAndSubmitTextField(String query, String text) {
        clearAndWrite(query, text);
        interact(() -> {
            Node current = findVisibleNode(query);
            if (current instanceof TextInputControl inputControl) {
                inputControl.fireEvent(new ActionEvent());
            }
        });
        waitFor(400);
    }

    protected void openMainSection(String navButtonQuery, String readyQuery) {
        fireButton(navButtonQuery);
        waitForNode(readyQuery, 10000);
        waitFor(300);
    }

    protected void openInventoryListScreen() {
        openMainSection("#inventoryNavBtn", "#inventoryTabPane");
        selectTab("#inventoryTabPane", "📦 Inventory List");
        waitForNode("#addMedicineBtn", 10000);
    }

    protected void openPurchaseTab(String tabText) {
        openMainSection("#purchaseNavBtn", "#procurementTabPane");
        selectTab("#procurementTabPane", tabText);
    }

    protected void openReportsScreen() {
        openMainSection("#reportsNavBtn", "#categorySelector");
        waitForNode("#reportSelector", 10000);
        waitForNode("#generateReportBtn", 10000);
    }

    protected void openPosCreateInvoiceScreen() {
        openMainSection("#posNavBtn", "#posTabPane");
        selectTab("#posTabPane", "📝 Create Invoice");
        waitForNode("#posBillTable", 10000);
    }

    protected void openCustomerMasterScreen() {
        openMainSection("#posNavBtn", "#posTabPane");
        selectTab("#posTabPane", "👥 Customer Master");
        waitForNode("#customerTable", 10000);
    }

    protected void selectCustomerFromPosDialog(String customerName) {
        fireButton("#posSelectCustomerBtn");
        waitForNode("#customerSelectContinueBtn", 10000);
        waitForNode("#customerTable", 10000);
        clearAndWrite("#searchField", customerName);
        waitFor(800);
        waitForTableRowCount("#customerTable", 1, 10000);
        selectTableRow("#customerTable", 0);
        clickOn("#customerSelectContinueBtn");
        waitForSecondaryWindowsToClose(5000);
        waitForTextContains("#customerNameLabel", customerName, 10000);
    }

    protected void selectTab(String tabPaneQuery, String tabText) {
        Node node = waitForNode(tabPaneQuery, 10000);
        interact(() -> {
            if (!(node instanceof TabPane tabPane)) {
                throw new IllegalStateException("Node is not a TabPane: " + tabPaneQuery);
            }
            Tab tab = tabPane.getTabs().stream()
                    .filter(candidate -> tabMatches(tabText, candidate.getText()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Tab not found: " + tabText + " | available=" +
                                    tabPane.getTabs().stream()
                                            .map(Tab::getText)
                                            .toList()));
            tabPane.getSelectionModel().select(tab);
        });
        waitFor(500);
    }

    protected void setDatePicker(String query, LocalDate value) {
        interact(() -> {
            Node node = waitForNode(query, 5000);
            if (!(node instanceof javafx.scene.control.DatePicker datePicker)) {
                throw new IllegalStateException("Node is not a DatePicker: " + query);
            }
            datePicker.setValue(value);
        });
    }

    protected void setMonthYearField(String query, LocalDate value) {
        clearAndWrite(query, value.format(MONTH_YEAR_FORMATTER));
    }

    protected void selectTableRow(String query, int rowIndex) {
        interact(() -> {
            Node node = waitForNode(query, 5000);
            if (!(node instanceof TableView<?> tableView)) {
                throw new IllegalStateException("Node is not a TableView: " + query);
            }
            tableView.getSelectionModel().select(rowIndex);
            tableView.scrollTo(rowIndex);
        });
        waitFor(250);
    }

    protected void selectFirstComboBoxItem(String query) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < 10000) {
            boolean selected = interactAndGet(() -> {
                Node node = waitForNode(query, 5000);
                if (!(node instanceof javafx.scene.control.ComboBox<?> comboBox)) {
                    throw new IllegalStateException("Node is not a ComboBox: " + query);
                }
                if (comboBox.getItems().isEmpty()) {
                    return false;
                }
                comboBox.getSelectionModel().selectFirst();
                @SuppressWarnings("unchecked")
                javafx.scene.control.ComboBox<Object> rawComboBox = (javafx.scene.control.ComboBox<Object>) comboBox;
                rawComboBox.setValue(comboBox.getItems().get(0));
                return rawComboBox.getValue() != null;
            });
            if (selected) {
                waitFor(250);
                return;
            }
            waitFor(200);
        }
        throw new RuntimeException("Timeout waiting for ComboBox items: " + query);
    }

    protected void selectComboBoxStringValue(String query, String value) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < 10000) {
            boolean selected = interactAndGet(() -> {
                Node node = waitForNode(query, 5000);
                if (!(node instanceof ComboBox<?> comboBox)) {
                    throw new IllegalStateException("Node is not a ComboBox: " + query);
                }
                for (int i = 0; i < comboBox.getItems().size(); i++) {
                    Object item = comboBox.getItems().get(i);
                    if (item != null && value.equals(String.valueOf(item))) {
                        comboBox.getSelectionModel().select(i);
                        return true;
                    }
                }
                return false;
            });
            if (selected) {
                waitFor(250);
                return;
            }
            waitFor(200);
        }
        throw new RuntimeException("Timeout waiting for ComboBox value '" + value + "': " + query);
    }

    protected void toggleTrainingMode(boolean enable) {
        waitForNode("#trainingModeToggle", 10000);
        boolean currentlyEnabled = interactAndGet(() -> {
            Node node = waitForNode("#trainingModeToggle", 2000);
            if (!(node instanceof ToggleButton toggleButton)) {
                throw new IllegalStateException("Training mode toggle not found");
            }
            return toggleButton.isSelected();
        });
        if (currentlyEnabled == enable) {
            waitForText("#environmentLabel",
                    enable ? "Environment: Training Sandbox" : "Environment: Production",
                    10000);
            return;
        }

        scrollToAndClickOn("#trainingModeToggle");
        dismissAlertIfPresent("OK", 10000);
        waitForNode("#dashboardNavBtn", 15000);
        waitForToggleState("#trainingModeToggle", enable, 10000);
        waitForText("#environmentLabel",
                enable ? "Environment: Training Sandbox" : "Environment: Production",
                10000);
        waitFor(800);
    }

    protected void dismissAlertIfPresent(String buttonText) {
        dismissAlertIfPresent(buttonText, 5000);
    }

    protected void fireButton(String query) {
        Node node = waitForNode(query, 5000);
        if (!(node instanceof ButtonBase button)) {
            throw new IllegalStateException("Node is not a button: " + query);
        }
        Platform.runLater(button::fire);
        waitFor(250);
    }

    protected void dismissAlertIfPresent(String buttonText, long timeoutMs) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            try {
                Node button = findVisibleNodeInSecondaryWindows(buttonText);
                if (button == null) {
                    button = findVisibleNode(buttonText);
                }
                if (button != null) {
                    clickOn(button);
                    waitForSecondaryWindowsToClose(3000);
                    waitFor(250);
                    return;
                }
            } catch (Exception ignored) {
            }
            waitFor(200);
        }
    }

    protected void closeWindowContaining(String query) {
        interact(() -> {
            lookup(query).queryAll().stream()
                    .map(Node.class::cast)
                    .filter(Node::isVisible)
                    .map(node -> (Stage) node.getScene().getWindow())
                    .filter(stage -> stage != primaryStage)
                    .findFirst()
                    .ifPresent(Stage::close);
        });
        waitFor(300);
    }

    protected void closeTopSecondaryWindow() {
        interact(() -> Window.getWindows().stream()
                .filter(Window::isShowing)
                .filter(window -> window != primaryStage)
                .sorted(Comparator.comparingInt(this::windowOrderIndex).reversed())
                .findFirst()
                .ifPresent(Window::hide));
        waitFor(300);
    }

    protected void closeSecondaryWindows() {
        interact(() -> new ArrayList<>(Window.getWindows()).stream()
                .filter(Window::isShowing)
                .filter(window -> window != primaryStage)
                .forEach(Window::hide));
        waitFor(200);
    }

    protected void waitForSecondaryWindowsToClose(long timeoutMs) {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < timeoutMs) {
            long openWindows = Window.getWindows().stream()
                    .filter(Window::isShowing)
                    .filter(window -> window != primaryStage)
                    .count();
            if (openWindows == 0) {
                return;
            }
            waitFor(200);
        }
    }

    protected void setEditableTableIntValue(String tableQuery, int rowIndex, String setterName, String recalculateMethod, int value) {
        interact(() -> {
            Node node = waitForNode(tableQuery, 5000);
            if (!(node instanceof TableView<?> tableView)) {
                throw new IllegalStateException("Node is not a TableView: " + tableQuery);
            }
            Object rowItem = tableView.getItems().get(rowIndex);
            invokeIntSetter(rowItem, setterName, value);
            if (recalculateMethod != null && !recalculateMethod.isBlank()) {
                invokeNoArgMethod(rowItem, recalculateMethod);
            }
            tableView.refresh();
        });
        waitFor(300);
    }

    protected String querySingleString(String sql, Object... params) throws Exception {
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            bindParameters(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    protected int querySingleInt(String sql, Object... params) throws Exception {
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            bindParameters(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    protected BigDecimal querySingleBigDecimal(String sql, Object... params) throws Exception {
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            bindParameters(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getBigDecimal(1) : BigDecimal.ZERO;
            }
        }
    }

    private static void applyTestDbOverride(String sourceKey, String targetKey) {
        String explicitValue = System.getProperty(sourceKey);
        if (explicitValue != null && !explicitValue.isBlank()) {
            System.setProperty(targetKey, explicitValue);
            System.setProperty("pos.config.ignoreExternal", "true");
        }
    }

    private Node findVisibleNode(String query) {
        return lookup(query).queryAll().stream()
                .map(Node.class::cast)
                .filter(node -> node.getScene() != null)
                .filter(node -> node.getScene().getWindow() != null)
                .filter(node -> node.getScene().getWindow().isShowing())
                .filter(Node::isVisible)
                .max(Comparator.comparingInt(this::nodePriority))
                .orElseGet(() -> {
                    try {
                        Node fallback = lookup(query).query();
                        if (fallback != null
                                && fallback.getScene() != null
                                && fallback.getScene().getWindow() != null
                                && fallback.getScene().getWindow().isShowing()
                                && fallback.isVisible()) {
                            return fallback;
                        }
                        return null;
                    } catch (Exception ignored) {
                        return null;
                    }
                });
    }

    private Node findVisibleNodeInSecondaryWindows(String query) {
        return lookup(query).queryAll().stream()
                .map(Node.class::cast)
                .filter(node -> node.getScene() != null)
                .filter(node -> node.getScene().getWindow() != null)
                .filter(node -> node.getScene().getWindow().isShowing())
                .filter(node -> node.getScene().getWindow() != primaryStage)
                .filter(Node::isVisible)
                .max(Comparator.comparingInt(this::nodePriority))
                .orElse(null);
    }

    private int nodePriority(Node node) {
        Window window = node.getScene().getWindow();
        int priority = windowOrderIndex(window) * 10;
        if (window == primaryStage) {
            priority -= 5;
        }
        if (window.isFocused()) {
            priority += 1000;
        }
        return priority;
    }

    private int windowOrderIndex(Window window) {
        return Window.getWindows().indexOf(window);
    }

    private ScrollPane findParentScrollPane(Node node) {
        Node parent = node.getParent();
        while (parent != null) {
            if (parent instanceof ScrollPane scrollPane) {
                return scrollPane;
            }
            parent = parent.getParent();
        }
        return null;
    }

    private <T> T interactAndGet(java.util.concurrent.Callable<T> supplier) {
        final Object[] holder = new Object[1];
        final RuntimeException[] error = new RuntimeException[1];
        interact(() -> {
            try {
                holder[0] = supplier.call();
            } catch (RuntimeException e) {
                error[0] = e;
            } catch (Exception e) {
                error[0] = new RuntimeException(e);
            }
        });
        if (error[0] != null) {
            throw error[0];
        }
        @SuppressWarnings("unchecked")
        T value = (T) holder[0];
        return value;
    }

    private void invokeIntSetter(Object target, String setterName, int value) {
        Method method = findMethod(target.getClass(), setterName, int.class);
        if (method == null) {
            method = findMethod(target.getClass(), setterName, Integer.class);
        }
        if (method == null) {
            throw new IllegalStateException("Setter not found: " + setterName + " on " + target.getClass().getName());
        }
        try {
            method.invoke(target, value);
        } catch (Exception e) {
            throw new RuntimeException("Failed invoking " + setterName, e);
        }
    }

    private void invokeNoArgMethod(Object target, String methodName) {
        Method method = findMethod(target.getClass(), methodName);
        if (method == null) {
            throw new IllegalStateException("Method not found: " + methodName + " on " + target.getClass().getName());
        }
        try {
            method.invoke(target);
        } catch (Exception e) {
            throw new RuntimeException("Failed invoking " + methodName, e);
        }
    }

    private Method findMethod(Class<?> type, String name, Class<?>... parameterTypes) {
        try {
            Method method = type.getMethod(name, parameterTypes);
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException ignored) {
            try {
                Method method = type.getDeclaredMethod(name, parameterTypes);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignoredAgain) {
                return null;
            }
        }
    }

    private boolean tabMatches(String expectedText, String actualText) {
        String expected = normalizeTabText(expectedText);
        String actual = normalizeTabText(actualText);
        if (expected.equals(actual)) {
            return true;
        }
        return procurementTabAlias(expected).equals(actual) || procurementTabAlias(actual).equals(expected);
    }

    private String procurementTabAlias(String normalizedTabText) {
        return switch (normalizedTabText) {
            case "purchaseentry" -> "procuremententry";
            case "procuremententry" -> "purchaseentry";
            default -> normalizedTabText;
        };
    }

    private String normalizeTabText(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("[^A-Za-z0-9]+", "").toLowerCase(java.util.Locale.ROOT);
    }

    private void bindParameters(PreparedStatement ps, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object value = params[i];
            int parameterIndex = i + 1;
            if (value instanceof Integer integerValue) {
                ps.setInt(parameterIndex, integerValue);
            } else if (value instanceof Long longValue) {
                ps.setLong(parameterIndex, longValue);
            } else if (value instanceof BigDecimal decimalValue) {
                ps.setBigDecimal(parameterIndex, decimalValue);
            } else if (value instanceof Boolean booleanValue) {
                ps.setBoolean(parameterIndex, booleanValue);
            } else if (value instanceof LocalDate localDate) {
                ps.setDate(parameterIndex, java.sql.Date.valueOf(localDate));
            } else if (value == null) {
                ps.setObject(parameterIndex, null);
            } else {
                ps.setObject(parameterIndex, value);
            }
        }
    }

    private void prepareIsolatedTenant() {
        TenantContext.setCurrentTenantId(E2E_TENANT_ID);
        SessionManager.logout();
        CompanySettingsDAO.invalidateCache();

        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            cleanupTenantData(conn);
            seedReferenceData(conn);
            conn.commit();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to prepare E2E tenant state", e);
        }

        seedTestUser();
    }

    private void ensureOperationalShifts() {
        User currentUser = SessionManager.getCurrentUser();
        if (currentUser == null) {
            return;
        }
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            ensureActiveShift(conn, E2E_TENANT_ID, currentUser.getId());
            ensureActiveShift(conn, E2E_TRAINING_TENANT_ID, currentUser.getId());
            conn.commit();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to prepare active E2E shifts", e);
        } finally {
            TenantContext.setCurrentTenantId(E2E_TENANT_ID);
        }
    }

    private void ensureActiveShift(Connection conn, int tenantId, int userId) throws SQLException {
        try (PreparedStatement checkStmt = conn.prepareStatement(
                "SELECT 1 FROM day_closure WHERE closure_date = CURRENT_DATE AND status = 'OPEN' AND tenant_id = ? LIMIT 1")) {
            checkStmt.setInt(1, tenantId);
            try (ResultSet rs = checkStmt.executeQuery()) {
                if (rs.next()) {
                    return;
                }
            }
        }

        try (PreparedStatement insertStmt = conn.prepareStatement(
                "INSERT INTO day_closure (closure_date, closed_by, opening_balance, system_cash, system_upi, system_card, " +
                        "system_total_expected, actual_cash_counted, cash_short_excess, notes, tenant_id, status, opened_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            insertStmt.setDate(1, java.sql.Date.valueOf(LocalDate.now()));
            insertStmt.setInt(2, userId);
            insertStmt.setBigDecimal(3, BigDecimal.ZERO);
            insertStmt.setBigDecimal(4, BigDecimal.ZERO);
            insertStmt.setBigDecimal(5, BigDecimal.ZERO);
            insertStmt.setBigDecimal(6, BigDecimal.ZERO);
            insertStmt.setBigDecimal(7, BigDecimal.ZERO);
            insertStmt.setBigDecimal(8, BigDecimal.ZERO);
            insertStmt.setBigDecimal(9, BigDecimal.ZERO);
            insertStmt.setString(10, "Auto-opened shift for E2E coverage");
            insertStmt.setInt(11, tenantId);
            insertStmt.setString(12, "OPEN");
            insertStmt.setTimestamp(13, java.sql.Timestamp.valueOf(java.time.LocalDateTime.now().minusMinutes(1)));
            insertStmt.executeUpdate();
        }
    }

    private void cleanupTenantData(Connection conn) throws SQLException {
        List<String> deleteStatements = List.of(
                "DELETE FROM held_sale_payment WHERE tenant_id = ?",
                "DELETE FROM held_sale_item WHERE tenant_id = ?",
                "DELETE FROM held_sale WHERE tenant_id = ?",
                "DELETE FROM customer_payment WHERE tenant_id = ?",
                "DELETE FROM sales_invoice_payment WHERE tenant_id = ?",
                "DELETE FROM h1_dispensing_register WHERE tenant_id = ?",
                "DELETE FROM narcotics_register WHERE tenant_id = ?",
                "DELETE FROM day_closure WHERE closed_by IN (SELECT id FROM app_user WHERE tenant_id = ?)",
                "DELETE FROM day_closure WHERE tenant_id = ?",
                "DELETE FROM audit_log WHERE tenant_id = ?",
                "DELETE FROM inventory_ledger WHERE tenant_id = ?",
                "DELETE FROM vendor_payment WHERE tenant_id = ?",
                "DELETE FROM stock_adjustment_log WHERE tenant_id = ?",
                "DELETE FROM purchase_return_item WHERE tenant_id = ?",
                "DELETE FROM purchase_return WHERE tenant_id = ?",
                "DELETE FROM sales_return_item WHERE tenant_id = ?",
                "DELETE FROM sales_return WHERE tenant_id = ?",
                "DELETE FROM purchase_item WHERE tenant_id = ?",
                "DELETE FROM purchase_invoice WHERE tenant_id = ?",
                "DELETE FROM sales_item WHERE tenant_id = ?",
                "DELETE FROM sales_invoice WHERE tenant_id = ?",
                "DELETE FROM shortage WHERE tenant_id = ?",
                "DELETE FROM item_batch WHERE tenant_id = ?",
                "DELETE FROM customer WHERE tenant_id = ?",
                "DELETE FROM vendor WHERE tenant_id = ?",
                "DELETE FROM item WHERE tenant_id = ?",
                "DELETE FROM brand WHERE tenant_id = ?",
                "DELETE FROM manufacturer WHERE tenant_id = ?",
                "DELETE FROM category WHERE tenant_id = ?",
                "DELETE FROM tax WHERE tenant_id = ?",
                "DELETE FROM company_settings WHERE tenant_id = ?",
                "DELETE FROM invoice_counter WHERE tenant_id = ?",
                "DELETE FROM app_user WHERE tenant_id = ?"
        );

        for (int tenantId : List.of(E2E_TENANT_ID, E2E_TRAINING_TENANT_ID)) {
            for (String sql : deleteStatements) {
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.setInt(1, tenantId);
                    ps.executeUpdate();
                }
            }
        }

        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM day_closure WHERE closed_by IN (SELECT id FROM app_user WHERE username = ?)")) {
            ps.setString(1, E2E_USERNAME);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM app_user WHERE username = ?")) {
            ps.setString(1, E2E_USERNAME);
            ps.executeUpdate();
        }
    }

    private void seedReferenceData(Connection conn) throws SQLException {
        try (PreparedStatement roleStmt = conn.prepareStatement(
                "INSERT INTO role (name, description) VALUES (?, ?) ON CONFLICT (name) DO NOTHING")) {
            insertRole(roleStmt, "ADMIN", "Administrator with full access");
            insertRole(roleStmt, "MANAGER", "Manager with elevated privileges");
            insertRole(roleStmt, "PHARMACIST", "Licensed pharmacist with dispensing and inventory access");
            insertRole(roleStmt, "CASHIER", "Cashier with basic POS access");
            insertRole(roleStmt, "STAFF", "Legacy staff role with limited sales and inventory access");
        }

        try (PreparedStatement categoryStmt = conn.prepareStatement(
                "INSERT INTO category (name, description, tenant_id) VALUES (?, ?, ?) " +
                        "ON CONFLICT (tenant_id, name) DO UPDATE SET description = EXCLUDED.description")) {
            categoryStmt.setString(1, E2E_CATEGORY);
            categoryStmt.setString(2, "Seed category for deterministic E2E coverage");
            categoryStmt.setInt(3, E2E_TENANT_ID);
            categoryStmt.executeUpdate();
        }

        try (PreparedStatement resetTaxStmt = conn.prepareStatement(
                "DELETE FROM tax WHERE tenant_id = ? AND name = ?")) {
            resetTaxStmt.setInt(1, E2E_TENANT_ID);
            resetTaxStmt.setString(2, E2E_TAX);
            resetTaxStmt.executeUpdate();
        }
        try (PreparedStatement taxStmt = conn.prepareStatement(
                "INSERT INTO tax (name, percentage, is_default, description, tenant_id) VALUES (?, ?, ?, ?, ?)")) {
            taxStmt.setString(1, E2E_TAX);
            taxStmt.setBigDecimal(2, new java.math.BigDecimal("12.00"));
            taxStmt.setBoolean(3, true);
            taxStmt.setString(4, "Seed tax slab for deterministic E2E coverage");
            taxStmt.setInt(5, E2E_TENANT_ID);
            taxStmt.executeUpdate();
        }

        try (PreparedStatement resetSettingsStmt = conn.prepareStatement(
                "DELETE FROM company_settings WHERE tenant_id = ?")) {
            resetSettingsStmt.setInt(1, E2E_TENANT_ID);
            resetSettingsStmt.executeUpdate();
        }
        try (PreparedStatement settingsStmt = conn.prepareStatement(
                "INSERT INTO company_settings (pharmacy_name, city, state, pincode, phone, invoice_prefix, purchase_prefix, return_prefix, loyalty_enabled, loyalty_points_per_100, loyalty_min_redeem_points, loyalty_value_per_point, tenant_id) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            settingsStmt.setString(1, "ArogyaPOS E2E Pharmacy");
            settingsStmt.setString(2, "Indore");
            settingsStmt.setString(3, "Madhya Pradesh");
            settingsStmt.setString(4, "452001");
            settingsStmt.setString(5, "9999999999");
            settingsStmt.setString(6, "SALE-");
            settingsStmt.setString(7, "PUR-");
            settingsStmt.setString(8, "RET-");
            settingsStmt.setBoolean(9, true);
            settingsStmt.setInt(10, 1);
            settingsStmt.setInt(11, 100);
            settingsStmt.setBigDecimal(12, java.math.BigDecimal.ONE);
            settingsStmt.setInt(13, E2E_TENANT_ID);
            settingsStmt.executeUpdate();
        }
    }

    private void seedTestUser() {
        TenantContext.setCurrentTenantId(E2E_TENANT_ID);
        UserDAO userDAO = new UserDAO();
        User user = new User();
        user.setUsername(E2E_USERNAME);
        user.setPassword(E2E_PASSWORD);
        user.setFullName("E2E Admin");
        user.setRole("ADMIN");
        user.setActive(true);

        User existing = userDAO.getUserByUsername(E2E_USERNAME);
        if (existing != null) {
            existing.setFullName(user.getFullName());
            existing.setRole(user.getRole());
            existing.setActive(true);
            if (!userDAO.updateUser(existing, E2E_PASSWORD)) {
                throw new RuntimeException("Failed to refresh existing E2E admin user");
            }
            return;
        }

        if (!userDAO.saveUser(user)) {
            throw new RuntimeException("Failed to create E2E admin user");
        }
    }

    private void insertRole(PreparedStatement ps, String name, String description) throws SQLException {
        ps.setString(1, name);
        ps.setString(2, description);
        ps.executeUpdate();
    }
}
