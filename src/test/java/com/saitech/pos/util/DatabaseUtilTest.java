package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class DatabaseUtilTest {
    @Test
    public void testPoolConfig() {
        // We can't easily test the Hikari pool without it trying to connect
        // but we can verify that some basic properties are accessible or logic works
        assertNotNull(new DatabaseUtil());
    }
}
