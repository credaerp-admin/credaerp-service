package com.saitech.pos.util;

import com.saitech.pos.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import static org.junit.jupiter.api.Assertions.*;

public class SessionManagerTest {

    @BeforeEach
    public void setup() {
        SessionManager.logout();
        TenantContext.setCurrentTenantId(1);
    }

    @Test
    public void testLoginLogout() {
        User user = new User();
        user.setUsername("testuser");
        user.setRole("CASHIER");
        user.setTenantId(7);
        
        SessionManager.setCurrentUser(user);
        assertTrue(SessionManager.isLoggedIn());
        assertEquals(user, SessionManager.getCurrentUser());
        assertEquals(7, TenantContext.getCurrentTenantId());
        
        SessionManager.logout();
        assertFalse(SessionManager.isLoggedIn());
        assertNull(SessionManager.getCurrentUser());
        assertThrows(IllegalStateException.class, TenantContext::getCurrentTenantId);
    }

    @Test
    public void testRoleChecks() {
        User admin = new User();
        admin.setRole("ADMIN");
        SessionManager.setCurrentUser(admin);
        assertTrue(SessionManager.isAdmin());
        assertTrue(SessionManager.isManager());
        assertTrue(SessionManager.isPharmacist());
        
        User cashier = new User();
        cashier.setRole("CASHIER");
        SessionManager.setCurrentUser(cashier);
        assertFalse(SessionManager.isAdmin());
        assertTrue(SessionManager.isCashier());
    }

    @Test
    public void testSessionExpiry() {
        // We can't easily manipulate time in SessionManager without refactoring to use a Clock
        // But we can verify it's not expired immediately after login
        User user = new User();
        SessionManager.setCurrentUser(user);
        assertFalse(SessionManager.isSessionExpired());
    }

    @Test
    public void testTrainingModeSwitchesTenantAndRestoresLiveSession() {
        User liveUser = new User();
        liveUser.setId(11);
        liveUser.setUsername("trainer");
        liveUser.setRole("MANAGER");
        liveUser.setTenantId(7);

        SessionManager.setCurrentUser(liveUser);

        User trainingUser = new User();
        trainingUser.setId(1000000011);
        trainingUser.setUsername("trainer");
        trainingUser.setRole("MANAGER");
        trainingUser.setTenantId(1000007);

        SessionManager.enableTrainingMode(trainingUser);
        assertTrue(SessionManager.isTrainingMode());
        assertEquals(1000007, TenantContext.getCurrentTenantId());
        assertEquals(1000000011, SessionManager.getCurrentUser().getId());
        assertEquals(7, SessionManager.getBaseTenantId());

        SessionManager.disableTrainingMode();
        assertFalse(SessionManager.isTrainingMode());
        assertEquals(7, TenantContext.getCurrentTenantId());
        assertEquals(11, SessionManager.getCurrentUser().getId());
    }
}
