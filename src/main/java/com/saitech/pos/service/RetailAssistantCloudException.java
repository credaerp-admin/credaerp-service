package com.saitech.pos.service;

/** Transport/authentication failure; never treated as an accounting failure. */
public class RetailAssistantCloudException extends Exception {
    public RetailAssistantCloudException(String message) {
        super(message);
    }

    public RetailAssistantCloudException(String message, Throwable cause) {
        super(message, cause);
    }
}
