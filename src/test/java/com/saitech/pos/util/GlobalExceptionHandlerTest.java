package com.saitech.pos.util;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class GlobalExceptionHandlerTest {
    
    @BeforeAll
    public static void setup() {
        JavaFxTestBootstrap.initToolkit();
    }

    @Test
    public void testHandlerInitialization() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        assertNotNull(handler);
        // We don't trigger uncaughtException because it shows a blocking dialog
    }
}
