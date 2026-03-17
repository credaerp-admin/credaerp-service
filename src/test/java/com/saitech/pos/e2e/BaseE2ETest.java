package com.saitech.pos.e2e;

import com.saitech.pos.App;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxToolkit;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.ApplicationTest;
import org.testfx.framework.junit5.Start;

import java.util.concurrent.TimeoutException;

/**
 * Base class for End-to-End UI Automation tests.
 * This class provides the infrastructure to launch the full application and
 * manage database state between tests.
 */
@ExtendWith(ApplicationExtension.class)
public abstract class BaseE2ETest extends ApplicationTest {
    protected static final Logger logger = LoggerFactory.getLogger(BaseE2ETest.class);

    static {
        logger.info(">>> Initializing BaseE2ETest static block");
        System.setProperty("pos.test.mode", "true");
        // Force glass robot on Mac for better reliability
        System.setProperty("testfx.robot", "glass");
        
        if ("true".equals(System.getProperty("testfx.headless"))) {
            System.setProperty("prism.order", "sw");
            System.setProperty("glass.platform", "Monocle");
        }
    }

    @BeforeAll
    public static void setupSpec() throws Exception {
        logger.info(">>> [Test Harness] setupSpec() starting");
        System.setProperty("pos.test.mode", "true");
        System.setProperty("testfx.robot", "glass");

        // Initialize database for testing
        TenantContext.setCurrentTenantId(1);
        DatabaseUtil.getConnection(); 
        logger.info(">>> [Test Harness] setupSpec() finished");
    }

    @Start
    public void start(Stage stage) throws Exception {
        logger.info(">>> [Test Harness] start() called with stage: {}", stage);
        new App().start(stage);
    }

    @AfterAll
    public static void cleanupSpec() throws Exception {
        try {
            FxToolkit.cleanupStages();
            FxToolkit.hideStage();
        } catch (TimeoutException e) {
            e.printStackTrace();
        }
    }

    // Helper methods for common E2E actions
    
    protected void login(String username, String password) {
        waitFor(1000); // Wait for stage to settle
        clickOn("#usernameField").write(username);
        clickOn("#passwordField").write(password);
        clickOn("#loginButton");
        waitFor(2000); // Wait for async login and main screen load
    }

    protected void logout() {
        // Assuming there's a logout button or menu in the main screen
        // Adjust these selectors based on actual FXML IDs
        try {
            clickOn("#userMenu"); 
            clickOn("#logoutMenuItem");
        } catch (Exception e) {
            // Fallback for different UI layouts
            clickOn("Logout");
        }
    }

    protected void navigateTo(String menuId) {
        clickOn(menuId);
    }
    
    /**
     * Standard wait for async operations to complete
     */
    protected void waitFor(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
