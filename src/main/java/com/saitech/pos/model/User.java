package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class User {
    private int id;
    private String username;
    private String password;
    private String fullName;
    private String role;
    private boolean active;
    private String createdAt;
    private int tenantId = 1;
    private int sessionVersion = 1;

    /** FIX S-2: Set to true when password has not been changed in 90+ days.
     *  Not persisted in DB — computed at login time in UserDAO.authenticate().
     *  Controllers should redirect to password reset screen when this is true. */
    private transient boolean passwordExpired = false;

    // You can add convenience methods if needed
    public boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(role);
    }

    public boolean isManager() {
        return "MANAGER".equalsIgnoreCase(role);
    }

    public boolean isCashier() {
        return "CASHIER".equalsIgnoreCase(role);
    }
}
