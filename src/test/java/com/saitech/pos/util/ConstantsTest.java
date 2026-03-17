package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class ConstantsTest {
    @Test
    public void testConstants() {
        assertNotNull(Constants.APP_NAME);
        assertNotNull(Constants.DB_URL);
        // Add more assertions as needed for constant values
    }
}
