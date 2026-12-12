package com.saitech.pos.service;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FirebaseRetailAssistantCloudClientTest {
    private static final RetailAssistantAccessTokenProvider TOKEN = () -> "test-token";

    @Test
    void acceptsHttpsFirebaseEndpoint() {
        assertDoesNotThrow(() -> new FirebaseRetailAssistantCloudClient(
                URI.create("https://us-central1-credaerp.cloudfunctions.net"), TOKEN));
    }

    @Test
    void acceptsOnlyLoopbackHttpForLocalEmulator() {
        assertDoesNotThrow(() -> new FirebaseRetailAssistantCloudClient(
                URI.create("http://127.0.0.1:5001"), TOKEN));
        assertThrows(IllegalArgumentException.class, () -> new FirebaseRetailAssistantCloudClient(
                URI.create("http://example.com"), TOKEN));
    }

    @Test
    void rejectsNonHttpTransport() {
        assertThrows(IllegalArgumentException.class, () -> new FirebaseRetailAssistantCloudClient(
                URI.create("file:///tmp/functions"), TOKEN));
    }
}
