package com.saitech.pos.controller;

import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.DatabaseInitializer;

import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxToolkit;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.ApplicationTest;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.TimeoutException;

@ExtendWith(ApplicationExtension.class)
@ExtendWith(MockitoExtension.class)
public abstract class BaseControllerTest extends ApplicationTest {

    static {
        System.setProperty("pos.test.mode", "true");
        // Run tests headlessly using Monocle
        System.setProperty("testfx.robot", "glass");
        System.setProperty("testfx.headless", "true");
        System.setProperty("prism.order", "sw");
        System.setProperty("glass.platform", "Monocle");
        // Monocle has no native system-menu implementation. Without this
        // flag, showing a second scene/stage fails before controller code runs.
        System.setProperty("glass.disableSystemMenuBar", "true");
    }

    @BeforeAll
    public static void setupSpec() throws Exception {
        FxToolkit.registerPrimaryStage();
        FxToolkit.setupStage(stage -> {
            stage.setWidth(1920);
            stage.setHeight(1080);
            TenantContext.setCurrentTenantId(1);
        });
        // Ensure database is initialized with current schema
        DatabaseInitializer.initialize();
        // Setup a mock tenant for tests
        TenantContext.setCurrentTenantId(1);
    }

    @AfterAll
    public static void tearDownDatabasePool() {
        AppExecutor.shutdown();
        com.saitech.pos.util.DatabaseUtil.closePool();
    }

    protected Parent currentRoot;
    protected Map<String, Object> namespace;

    protected <T> T loadFXML(String fxmlPath, Object controller) throws IOException {
        System.setProperty("pos.test.mode", "true");
        com.saitech.pos.model.User currentUser = com.saitech.pos.util.SessionManager.getCurrentUser();
        if (currentUser == null || currentUser.getRole() == null || currentUser.getRole().isBlank()) {
            com.saitech.pos.model.User admin = new com.saitech.pos.model.User();
            admin.setId(1);
            admin.setUsername("admin");
            admin.setRole("ADMIN");
            admin.setTenantId(1);
            com.saitech.pos.util.SessionManager.setCurrentUser(admin);
        }

        URL resource = getClass().getResource(fxmlPath);
        if (resource == null) {
            // Fallback: try the context class loader (needed if test class loader differs)
            resource = Thread.currentThread().getContextClassLoader().getResource(
                fxmlPath.startsWith("/") ? fxmlPath.substring(1) : fxmlPath);
        }
        if (resource == null) {
            throw new IOException("FXML resource not found on classpath: " + fxmlPath);
        }
        FXMLLoader loader = new FXMLLoader(resource);
        if (controller != null) {
            if (fxmlDeclaresController(resource)) {
                loader.setControllerFactory(type -> {
                    if (type.isInstance(controller)) {
                        return controller;
                    }
                    try {
                        return type.getDeclaredConstructor().newInstance();
                    } catch (Exception e) {
                        throw new RuntimeException("Failed to create controller: " + type.getName(), e);
                    }
                });
            } else {
                loader.setController(controller);
            }
        }
        currentRoot = loader.load();
        namespace = loader.getNamespace();
        try {
            FxToolkit.setupSceneRoot(() -> currentRoot);
            FxToolkit.setupStage(stage -> {
                if (stage.getScene() != null) {
                    URL cssUrl = getClass().getResource("/css/style.css");
                    if (cssUrl != null) {
                        String css = cssUrl.toExternalForm();
                        if (!stage.getScene().getStylesheets().contains(css)) {
                            stage.getScene().getStylesheets().add(css);
                        }
                    }
                }
            });
        } catch (TimeoutException e) {
            throw new IOException("Timeout setting up scene root", e);
        }
        return loader.getController();
    }

    private boolean fxmlDeclaresController(URL resource) throws IOException {
        try (var stream = resource.openStream()) {
            String content = new String(stream.readAllBytes());
            return content.contains("fx:controller=");
        }
    }

    @AfterEach
    public void cleanupFxState() throws Exception {
        AppExecutor.shutdown();
        try {
            try {
                FxToolkit.setupStage(stage -> stage.setScene(new Scene(new Pane())));
                FxToolkit.hideStage();
                FxToolkit.cleanupStages();
            } catch (RuntimeException | AssertionError ignored) {
                // Monocle can reject cleanup after a failed native stage/menu
                // transition; the next test recreates its scene explicitly.
            }
        } finally {
            currentRoot = null;
            namespace = null;
        }
    }

    @SuppressWarnings("unchecked")
    protected <T> T find(String id) {
        if (id.startsWith("#")) {
            id = id.substring(1);
        }
        if (namespace != null && namespace.containsKey(id)) {
            return (T) namespace.get(id);
        }
        if (currentRoot == null) {
            return null;
        }
        return (T) currentRoot.lookup("#" + id);
    }

    @SuppressWarnings("unchecked")
    protected <T> T getField(Object target, String fieldName) {
        try {
            java.lang.reflect.Field field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return (T) field.get(target);
        } catch (Exception e) {
            return null;
        }
    }
}
