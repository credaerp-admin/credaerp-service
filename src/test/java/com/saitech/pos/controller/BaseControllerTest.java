package com.saitech.pos.controller;

import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.DatabaseInitializer;

import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxToolkit;
import org.testfx.framework.junit5.ApplicationExtension;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeoutException;

@ExtendWith(ApplicationExtension.class)
@ExtendWith(MockitoExtension.class)
public abstract class BaseControllerTest {

    static {
        // Run tests headlessly using Monocle
        System.setProperty("testfx.robot", "glass");
        System.setProperty("testfx.headless", "true");
        System.setProperty("prism.order", "sw");
        System.setProperty("glass.platform", "Monocle");
    }

    @BeforeAll
    public static void setupSpec() throws Exception {
        FxToolkit.registerPrimaryStage();
        // Ensure database is initialized with current schema
        DatabaseInitializer.initialize();
        // Setup a mock tenant for tests
        TenantContext.setCurrentTenantId(1);
    }

    protected Parent currentRoot;
    protected Map<String, Object> namespace;

    protected <T> T loadFXML(String fxmlPath, Object controller) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource(fxmlPath));
        if (controller != null) {
            loader.setController(controller);
        }
        currentRoot = loader.load();
        namespace = loader.getNamespace();
        try {
            FxToolkit.setupSceneRoot(() -> currentRoot);
        } catch (TimeoutException e) {
            throw new IOException("Timeout setting up scene root", e);
        }
        return loader.getController();
    }

    @SuppressWarnings("unchecked")
    protected <T> T lookup(String id) {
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
