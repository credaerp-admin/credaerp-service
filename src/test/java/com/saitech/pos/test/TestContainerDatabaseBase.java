package com.saitech.pos.test;

import org.junit.jupiter.api.BeforeAll;

public abstract class TestContainerDatabaseBase {
    @BeforeAll
    public static void setUpDatabaseContainer() {
        TestContainerManager.startContainer();
    }
}
