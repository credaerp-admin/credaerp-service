package com.saitech.pos.util;

public class ScratchTest {
    public static void main(String[] args) {
        CredentialPolicy.ValidationResult res = CredentialPolicy.validatePassword("PosAdmin!123", "e2e_admin_t99", "E2E Admin");
        if (!res.isValid()) {
            System.out.println("Failed: " + res.getMessage());
        } else {
            System.out.println("Valid!");
        }
    }
}
