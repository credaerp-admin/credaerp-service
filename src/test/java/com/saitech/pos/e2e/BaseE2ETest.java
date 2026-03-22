package com.saitech.pos.e2e;

import com.saitech.pos.App;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.User;
import com.saitech.pos.util.DatabaseInitializer;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import javafx.event.ActionEvent;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ButtonBase;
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
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeoutException;

@ExtendWith(ApplicationExtension.class)
public abstract class BaseE2ETest extends ApplicationTest {
    protected static final Logger logger = LoggerFactory.getLogger(BaseE2ETest.class);

    protected static final int E2E_TENANT_ID = 99;
    protected static final String E2E_USERNAME = "e2e_admin_t99";
    protected static final String E2E_PASSWORD = "PosAdmin!123";
    protected static final String E2E_CATEGORY = "E2E OTC T99";
    protected static final String E2E_TAX = "E2E GST 12 T99";

    protected Stage primaryStage;

    static {
        System.setProperty("pos.test.mode", "true");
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
        prepareIsolatedTenant();
        TenantContext.setCurrentTenantId(E2E_TENANT_ID);
        primaryStage = stage;
        new App().start(stage);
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
        waitFor(1200);
        clearAndWrite("#usernameField", username);
        clearAndWrite("#passwordField", password);
        clickOn("#loginButton");
        waitForNode("#dashboardNavBtn", 15000);
        waitForNode("#contentArea", 15000);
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
        if (node != null) {
            clickOn(node);
        } else {
            clickOn(query);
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

    protected void selectTab(String tabPaneQuery, String tabText) {
        interact(() -> {
            Node node = waitForNode(tabPaneQuery, 5000);
            if (!(node instanceof TabPane tabPane)) {
                throw new IllegalStateException("Node is not a TabPane: " + tabPaneQuery);
            }
            Tab tab = tabPane.getTabs().stream()
                    .filter(candidate -> tabText.equals(candidate.getText()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Tab not found: " + tabText));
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
        interact(() -> {
            Node node = waitForNode(query, 5000);
            if (!(node instanceof javafx.scene.control.ComboBox<?> comboBox)) {
                throw new IllegalStateException("Node is not a ComboBox: " + query);
            }
            if (!comboBox.getItems().isEmpty()) {
                comboBox.getSelectionModel().selectFirst();
            }
        });
        waitFor(250);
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

    private void cleanupTenantData(Connection conn) throws SQLException {
        List<String> deleteStatements = List.of(
                "DELETE FROM narcotics_register WHERE tenant_id = ?",
                "DELETE FROM audit_log WHERE tenant_id = ?",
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
                "DELETE FROM app_user WHERE tenant_id = ?"
        );

        for (String sql : deleteStatements) {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, E2E_TENANT_ID);
                ps.executeUpdate();
            }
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
                "INSERT INTO category (name, description, tenant_id) VALUES (?, ?, ?)")) {
            categoryStmt.setString(1, E2E_CATEGORY);
            categoryStmt.setString(2, "Seed category for deterministic E2E coverage");
            categoryStmt.setInt(3, E2E_TENANT_ID);
            categoryStmt.executeUpdate();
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
