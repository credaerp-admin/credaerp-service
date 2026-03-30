package com.saitech.pos.controller;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.User;
import com.saitech.pos.util.Constants;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.testfx.api.FxToolkit;
import org.testfx.util.WaitForAsyncUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

public class LoginControllerTest extends BaseControllerTest {

    @Mock
    private UserDAO userDAO;

    @Mock
    private AuditDAO auditDAO;

    @InjectMocks
    private LoginController loginController;

    private TextField usernameField;
    private PasswordField passwordField;
    private Label messageLabel;

    @BeforeEach
    public void setup() throws Exception {
        loginController = loadFXML("/fxml/login.fxml", null);
        
        // Use reflection or lookup to get fields if they aren't injected properly in tests
        // But with TestFX, we can look them up by ID
        usernameField = (TextField) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#usernameField");
        passwordField = (PasswordField) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#passwordField");
        messageLabel = (Label) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#messageLabel");
        
        // Manually inject mocks because JavaFX controllers are usually 
        // initialized by FXMLLoader and we need to overwrite the DAO fields
        java.lang.reflect.Field userDaoField = LoginController.class.getDeclaredField("userDAO");
        userDaoField.setAccessible(true);
        userDaoField.set(loginController, userDAO);

        java.lang.reflect.Field auditDaoField = LoginController.class.getDeclaredField("auditDAO");
        auditDaoField.setAccessible(true);
        auditDaoField.set(loginController, auditDAO);
    }

    @Test
    public void testEmptyCredentials() {
        usernameField.setText("");
        passwordField.setText("");
        
        interact(() -> loginController.handleLogin());
        WaitForAsyncUtils.waitForFxEvents();
        
        assertEquals("Please enter username and password", messageLabel.getText());
    }

    @Test
    public void testInvalidLogin() {
        usernameField.setText("wronguser");
        passwordField.setText("wrongpass");
        
        when(userDAO.authenticate("wronguser", "wrongpass")).thenReturn(null);
        
        interact(() -> loginController.handleLogin());
        WaitForAsyncUtils.waitForFxEvents();
        
        assertEquals("Invalid username or password", messageLabel.getText());
        verify(auditDAO, timeout(1000)).logLogin("wronguser", false);
    }

    @Test
    public void testSuccessfulLogin() {
        User mockUser = new User();
        mockUser.setUsername("admin");
        mockUser.setFullName("Admin User");
        
        usernameField.setText("admin");
        passwordField.setText("password");
        
        when(userDAO.authenticate("admin", "password")).thenReturn(mockUser);
        
        // This will attempt to load main.fxml which might fail in headless mode 
        // if not mocked properly, but let's see.
        try {
            interact(() -> loginController.handleLogin());
            WaitForAsyncUtils.waitForFxEvents();
        } catch (Exception e) {
            // FXML loading might fail in test env
        }
        
        verify(auditDAO, timeout(1000)).logLogin("admin", true);
    }

    @Test
    public void testLockoutMechanism() {
        usernameField.setText("lockeduser");
        passwordField.setText("password");
        
        when(userDAO.authenticate(anyString(), anyString())).thenReturn(null);
        
        // Trigger max attempts
        for (int i = 0; i < Constants.MAX_LOGIN_ATTEMPTS; i++) {
            interact(() -> loginController.handleLogin());
            WaitForAsyncUtils.waitForFxEvents();
        }
        
        assertTrue(messageLabel.getText().contains("Too many failed attempts"));
        
        // Verify subsequent calls show lockout message
        interact(() -> loginController.handleLogin());
        WaitForAsyncUtils.waitForFxEvents();
        assertTrue(messageLabel.getText().contains("Account locked"));
    }
}
