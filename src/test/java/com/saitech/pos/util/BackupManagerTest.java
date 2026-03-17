package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import java.io.File;
import java.lang.reflect.Method;
import static org.junit.jupiter.api.Assertions.*;

public class BackupManagerTest {
    @Test
    public void testGetBackupDirectory() throws Exception {
        Method method = BackupManager.class.getDeclaredMethod("getBackupDirectory");
        method.setAccessible(true);
        String dir = (String) method.invoke(null);
        
        assertNotNull(dir);
        assertTrue(dir.contains("ArogyaPOS_Backups") || dir.equals(System.getProperty("app.backup.dir")));
    }
}
