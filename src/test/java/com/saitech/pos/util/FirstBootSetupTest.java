package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Properties;
import static org.junit.jupiter.api.Assertions.*;

public class FirstBootSetupTest {
    @Test
    public void testFirstBootCheckNoFile() {
        // Should return silently if file doesn't exist
        FirstBootSetup.runFirstBootCheck();
    }

    @Test
    public void testFirstBootCheckWithInvalidFile() throws Exception {
        File configDir = new File(System.getProperty("user.home") + "/ArogyaPOS");
        if (!configDir.exists()) configDir.mkdirs();
        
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
        }
    }
}
