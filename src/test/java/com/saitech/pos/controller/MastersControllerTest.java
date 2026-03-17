package com.saitech.pos.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testfx.api.FxToolkit;

import static org.junit.jupiter.api.Assertions.assertNotNull;

public class MastersControllerTest extends BaseControllerTest {

    private MastersController mastersController;

    @BeforeEach
    public void setup() throws Exception {
        mastersController = loadFXML("/fxml/masters.fxml", null);
    }

    @Test
    public void testInitialization() {
        assertNotNull(mastersController);
    }
}
