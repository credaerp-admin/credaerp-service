package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import java.lang.reflect.Method;
import java.lang.ProcessBuilder;
import static org.junit.jupiter.api.Assertions.*;

public class BackupManagerTest {
    @Test
    public void testGetBackupDirectory() throws Exception {
        Method method = BackupManager.class.getDeclaredMethod("getBackupDirectory");
        method.setAccessible(true);
        String dir = (String) method.invoke(null);
        
        assertNotNull(dir);
        assertTrue(dir.contains("CredaERP_Backups") || dir.contains("CredaERP") || dir.equals(System.getProperty("app.backup.dir")));
    }

    @Test
    public void testRestoreCommandUsesPsqlForSqlScripts() throws Exception {
        Method method = BackupManager.class.getDeclaredMethod(
                "createRestoreProcessBuilder",
                String.class, String.class, String.class, String.class, String.class);
        method.setAccessible(true);

        ProcessBuilder builder = (ProcessBuilder) method.invoke(null, "localhost", "5432", "postgres", "pos_db", "/tmp/test_restore.sql");

        assertTrue(builder.command().get(0).endsWith("/psql") || builder.command().get(0).equals("psql"));
        assertTrue(builder.command().contains("-f"));
    }

    @Test
    public void testRestoreCommandUsesPgRestoreForCustomBackups() throws Exception {
        Method method = BackupManager.class.getDeclaredMethod(
                "createRestoreProcessBuilder",
                String.class, String.class, String.class, String.class, String.class);
        method.setAccessible(true);

        ProcessBuilder builder = (ProcessBuilder) method.invoke(null, "localhost", "5432", "postgres", "pos_db", "/tmp/test_restore.backup");

        assertTrue(builder.command().get(0).endsWith("/pg_restore") || builder.command().get(0).equals("pg_restore"));
        assertTrue(builder.command().contains("-c"));
    }
}
