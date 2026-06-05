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
        assertTrue(schema.contains("CREATE TABLE IF NOT EXISTS item") || schema.contains("CREATE TABLE public.item"), "Schema should define item table");
        assertTrue(schema.contains("CREATE TABLE IF NOT EXISTS item_batch") || schema.contains("CREATE TABLE public.item_batch"), "Schema should define item_batch table");

        // Production hardening: prevent negative stock at the database layer
        assertTrue(schema.contains("CHECK (current_stock >= 0)") || schema.contains("item_current_stock_nonnegative"),
                "Schema should prevent negative item.current_stock");
        assertTrue(schema.contains("CHECK (quantity >= 0)") || schema.contains("item_batch_quantity_nonnegative"),
                "Schema should prevent negative item_batch.quantity");
    }
}
