package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import static org.junit.jupiter.api.Assertions.*;

public class FirstBootSetupTest {
    private final String originalUserHome = System.getProperty("user.home");

    @AfterEach
    void restoreUserHome() {
        if (originalUserHome != null) {
            System.setProperty("user.home", originalUserHome);
        }
    }

    @Test
    public void testFirstBootCheckNoFile() {
        System.setProperty("user.home", System.getProperty("java.io.tmpdir"));
        // Should return silently if file doesn't exist
        FirstBootSetup.runFirstBootCheck();
    }

    @Test
    public void testFirstBootCheckWithInvalidFile() throws Exception {
        Path tempHome = Files.createTempDirectory("first-boot-home");
        System.setProperty("user.home", tempHome.toString());
        File configDir = new File(System.getProperty("user.home") + "/ArogyaPOS");
        if (!configDir.exists()) {
            assertTrue(configDir.mkdirs());
        }
        
        File firstBootFile = new File(configDir, "first_boot.properties");
        Properties props = new Properties();
        // Missing username/password
        try (FileOutputStream fos = new FileOutputStream(firstBootFile)) {
            props.store(fos, null);
        }
        
        try {
            FirstBootSetup.runFirstBootCheck();
            // Should handle invalid file gracefully
        } finally {
            if (firstBootFile.exists()) firstBootFile.delete();
            if (configDir.exists()) configDir.delete();
            Files.deleteIfExists(tempHome);
        }
    }
}
