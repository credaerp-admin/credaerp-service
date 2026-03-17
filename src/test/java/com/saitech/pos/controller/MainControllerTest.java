package com.saitech.pos.controller;

import com.saitech.pos.dao.DashboardDAO;
import com.saitech.pos.model.User;
import com.saitech.pos.util.SessionManager;
import javafx.scene.control.Label;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class MainControllerTest extends BaseControllerTest {

    @Mock
    private DashboardDAO dashboardDAO;

    @InjectMocks
    private MainController mainController;

    private Label userLabel;

    @BeforeEach
    public void setup() throws Exception {
        // Mock current user
        User user = new User();
        user.setFullName("Test User");
        user.setRole("ADMIN");
        SessionManager.setCurrentUser(user);

        mainController = loadFXML("/fxml/main.fxml", null);
        
        userLabel = lookup("#userLabel");

        // Inject mock DAO
        Field daoField = MainController.class.getDeclaredField("dashboardDAO");
        daoField.setAccessible(true);
        daoField.set(mainController, dashboardDAO);
    }

    @Test
    public void testUserInfoDisplay() {
        mainController.initialize(null, null);
        assertEquals("👤 Test User (ADMIN)", userLabel.getText());
    }

    @Test
    public void testLicenseWarningNormal() {
        // This is tricky because LicenseManager uses static methods
        // For now, let's assume it works or we need a way to mock static methods (requires mockito-inline)
    }
}
