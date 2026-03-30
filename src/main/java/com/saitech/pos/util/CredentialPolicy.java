package com.saitech.pos.util;

import java.security.SecureRandom;
import java.util.Locale;

public final class CredentialPolicy {
    private static final int MIN_USERNAME_LENGTH = 3;
    private static final int MAX_USERNAME_LENGTH = 50;
    private static final int MIN_PASSWORD_LENGTH = 10;
    private static final int MAX_PASSWORD_LENGTH = 128;
    private static final String TEMP_PASSWORD_ALPHABET =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%";
    private static final SecureRandom RANDOM = new SecureRandom();

    private CredentialPolicy() {
    }

    public static ValidationResult validateUsername(String username) {
        String normalized = username != null ? username.trim() : "";
        if (normalized.isEmpty()) {
            return ValidationResult.invalid("Username is required.");
        }
        if (normalized.length() < MIN_USERNAME_LENGTH || normalized.length() > MAX_USERNAME_LENGTH) {
            return ValidationResult.invalid("Username must be between 3 and 50 characters.");
        }
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            boolean allowed = Character.isLetterOrDigit(ch) || ch == '.' || ch == '_' || ch == '-';
            if (!allowed) {
                return ValidationResult.invalid("Username may contain only letters, numbers, dot, underscore, or hyphen.");
            }
        }
        return ValidationResult.valid();
    }

    public static ValidationResult validatePassword(String password, String username, String fullName) {
        if (password == null || password.isEmpty()) {
            return ValidationResult.invalid("Password is required.");
        }
        if (password.length() < MIN_PASSWORD_LENGTH || password.length() > MAX_PASSWORD_LENGTH) {
            return ValidationResult.invalid("Password must be between 10 and 128 characters.");
        }

        boolean hasUpper = false;
        boolean hasLower = false;
        boolean hasDigit = false;

        for (int i = 0; i < password.length(); i++) {
            char ch = password.charAt(i);
            if (Character.isWhitespace(ch)) {
                return ValidationResult.invalid("Password cannot contain spaces or line breaks.");
            }
            if (Character.isUpperCase(ch)) {
                hasUpper = true;
            } else if (Character.isLowerCase(ch)) {
                hasLower = true;
            } else if (Character.isDigit(ch)) {
                hasDigit = true;
            }
        }

        if (!hasUpper || !hasLower || !hasDigit) {
            return ValidationResult.invalid("Password must include at least one uppercase letter, one lowercase letter, and one number.");
        }

        String normalizedPassword = password.toLowerCase(Locale.ROOT);
        String normalizedUsername = normalizeForComparison(username);
        String normalizedFullName = normalizeForComparison(fullName);
        if (!normalizedUsername.isEmpty() && normalizedPassword.contains(normalizedUsername)) {
            return ValidationResult.invalid("Password cannot contain the username.");
        }
        if (!normalizedFullName.isEmpty() && normalizedFullName.length() >= 4
                && normalizedPassword.contains(normalizedFullName)) {
            return ValidationResult.invalid("Password cannot contain the full name.");
        }

        return ValidationResult.valid();
    }

    public static String generateTemporaryPassword() {
        StringBuilder password = new StringBuilder(14);
        password.append('A');
        password.append('b');
        password.append('7');
        password.append('!');
        for (int i = password.length(); i < 14; i++) {
            password.append(TEMP_PASSWORD_ALPHABET.charAt(RANDOM.nextInt(TEMP_PASSWORD_ALPHABET.length())));
        }
        return shuffle(password.toString());
    }

    private static String shuffle(String value) {
        char[] chars = value.toCharArray();
        for (int i = chars.length - 1; i > 0; i--) {
            int swapIndex = RANDOM.nextInt(i + 1);
            char tmp = chars[i];
            chars[i] = chars[swapIndex];
            chars[swapIndex] = tmp;
        }
        return new String(chars);
    }

    private static String normalizeForComparison(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("\\s+", "").trim().toLowerCase(Locale.ROOT);
    }

    public static final class ValidationResult {
        private final boolean valid;
        private final String message;

        private ValidationResult(boolean valid, String message) {
            this.valid = valid;
            this.message = message;
        }

        public static ValidationResult valid() {
            return new ValidationResult(true, null);
        }

        public static ValidationResult invalid(String message) {
            return new ValidationResult(false, message);
        }

        public boolean isValid() {
            return valid;
        }

        public String getMessage() {
            return message;
        }
    }
}
