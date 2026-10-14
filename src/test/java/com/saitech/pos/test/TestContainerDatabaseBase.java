package com.saitech.pos.test;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.DatabaseUtil;

public abstract class TestContainerDatabaseBase {
    @BeforeAll
    public static void setUpDatabaseContainer() {
        TestContainerManager.startContainer();
    }

    @AfterAll
    public static void tearDownDatabaseContainer() {
        AppExecutor.shutdown();
        DatabaseUtil.closePool();
    }
}
