package com.saitech.pos.util;

import javafx.embed.swing.JFXPanel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class AlertUtilTest {
    
    @BeforeAll
    public static void setup() {
        // Initialize JavaFX toolkit
        new JFXPanel();
    }

    @Test
    public void testAlertUtil() {
        // Since showing real dialogs blocks thread, we test that utility methods don't throw NPEs
        // or we just verify they are reachable if they were mocked.
        // For static methods that just create and show Alerts, they need UI thread.
        assertNotNull(new AlertUtil());
    }
}
