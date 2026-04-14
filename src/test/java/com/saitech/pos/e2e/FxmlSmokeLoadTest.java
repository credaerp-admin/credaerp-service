package com.saitech.pos.e2e;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.DatabaseInitializer;
import com.saitech.pos.util.JavaFxTestBootstrap;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class FxmlSmokeLoadTest {

    @BeforeAll
    static void setupToolkit() throws Exception {
        System.setProperty("pos.test.mode", "true");
        System.setProperty("testfx.headless", "true");
        System.setProperty("java.awt.headless", "true");
        System.setProperty("prism.order", "sw");
        System.setProperty("glass.platform", "Monocle");
        System.setProperty("monocle.platform", "Headless");
        JavaFxTestBootstrap.initToolkit();
        AppExecutor.setTestExecutor(Runnable::run);
        TenantContext.setCurrentTenantId(BaseE2ETest.E2E_TENANT_ID);
        DatabaseInitializer.initialize();
    }

    @AfterAll
    static void cleanupToolkit() {
        AppExecutor.setTestExecutor(null);
        AppExecutor.shutdown();
        SessionManager.logout();
        CompanySettingsDAO.invalidateCache();
    }

    @Test
    void testAllFxmlFilesLoad() throws Exception {
        try (Stream<Path> paths = Files.list(Paths.get("src/main/resources/fxml"))) {
            List<Path> fxmlFiles = paths
                    .filter(path -> path.toString().endsWith(".fxml"))
                    .sorted()
                    .toList();

            for (Path fxmlFile : fxmlFiles) {
                loadOnFxThread("/fxml/" + fxmlFile.getFileName());
            }
        }
    }

    private void loadOnFxThread(String resourcePath) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        final Throwable[] error = new Throwable[1];

        Platform.runLater(() -> {
            try {
                TenantContext.setCurrentTenantId(BaseE2ETest.E2E_TENANT_ID);
                FXMLLoader loader = new FXMLLoader(getClass().getResource(resourcePath));
                loader.setClassLoader(getClass().getClassLoader());
                Parent root = loader.load();
                // Inject CSS to resolve variable lookups if needed (though fragments don't have scenes usually)
                if (root.getScene() != null) {
                    root.getScene().getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
                }
            } catch (Throwable throwable) {
                error[0] = throwable;
            } finally {
                latch.countDown();
            }
        });

        assertTrue(latch.await(20, TimeUnit.SECONDS), "Timed out loading " + resourcePath);
        if (error[0] != null) {
            throw new AssertionError("Failed to load " + resourcePath, error[0]);
        }
    }
}
