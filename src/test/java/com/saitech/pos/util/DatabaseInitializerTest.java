package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import java.lang.reflect.Method;
import static org.junit.jupiter.api.Assertions.*;

public class DatabaseInitializerTest {
    @Test
    public void testReadSchema() throws Exception {
        Method method = DatabaseInitializer.class.getDeclaredMethod("readSchema");
        method.setAccessible(true);
        String schema = (String) method.invoke(null);
        
        // This should read from src/main/resources/schema.sql
        // If it returns null, it means schema.sql is missing or unreadable in test environment
        // but we want to verify the logic doesn't crash
        assertNotNull(schema);
    }
}
