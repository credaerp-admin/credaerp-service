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
        assertEquals(1, TenantContext.getCurrentTenantId());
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
}
