package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Obtains short-lived Firebase Auth ID tokens without putting an Admin SDK
 * credential in CredaERP. The password is supplied on demand and is never
 * retained by this provider. A refresh token may be persisted by the caller
 * through SessionStore so the owner is not prompted on every screen visit.
 */
public final class FirebaseEmailPasswordTokenProvider implements RetailAssistantAccessTokenProvider {
    public interface SessionStore {
        Session load();
        void save(String email, String refreshToken);
        void clear();
    }

    public record Credentials(String email, String password) {
        public Credentials {
            if (email == null || email.isBlank() || password == null || password.isBlank()) {
                throw new IllegalArgumentException("Firebase credentials are required");
            }
        }
    }

    private final URI signInEndpoint;
    private final URI refreshEndpoint;
    private Supplier<Credentials> credentialsSupplier;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private volatile String token;
    private volatile String refreshToken;
    private volatile Instant expiresAt = Instant.EPOCH;
    private final SessionStore sessionStore;
    private volatile String email;

    public FirebaseEmailPasswordTokenProvider(String webApiKey,
                                              Supplier<Credentials> credentialsSupplier) {
        this(webApiKey, credentialsSupplier, null);
    }

    public FirebaseEmailPasswordTokenProvider(String webApiKey,
                                              Supplier<Credentials> credentialsSupplier,
                                              SessionStore sessionStore) {
        if (webApiKey == null || webApiKey.isBlank() || (credentialsSupplier == null && sessionStore == null)) {
            throw new IllegalArgumentException("Firebase web API key and credentials supplier are required");
        }
        this.signInEndpoint = URI.create("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key="
                + webApiKey.trim());
        this.refreshEndpoint = URI.create("https://securetoken.googleapis.com/v1/token?key=" + webApiKey.trim());
        this.credentialsSupplier = credentialsSupplier;
        this.sessionStore = sessionStore;
        this.httpClient = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(10)).build();
        this.objectMapper = new ObjectMapper();
        if (sessionStore != null) {
            Session session = sessionStore.load();
            if (session != null) {
                this.email = session.email();
                this.refreshToken = session.refreshToken();
            }
        }
    }

    public record Session(String email, String refreshToken) {}

    @Override
    public synchronized String getIdToken() throws RetailAssistantCloudException {
        if (token != null && Instant.now().isBefore(expiresAt.minusSeconds(60))) return token;
        if (refreshToken != null && !refreshToken.isBlank()) {
            try {
                return refreshIdToken();
            } catch (RetailAssistantCloudException refreshFailure) {
                token = null;
                refreshToken = null;
                if (sessionStore != null) sessionStore.clear();
                throw refreshFailure;
            }
        }
        Supplier<Credentials> supplier = Objects.requireNonNull(credentialsSupplier,
                "Firebase sign-in is required again");
        Credentials credentials = Objects.requireNonNull(supplier.get(), "Firebase credentials are required");
        try {
            String body = objectMapper.writeValueAsString(Map.of(
                    "email", credentials.email(),
                    "password", credentials.password(),
                    "returnSecureToken", true));
            HttpRequest request = HttpRequest.newBuilder(signInEndpoint)
                    .timeout(java.time.Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode json = objectMapper.readTree(response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new RetailAssistantCloudException("Firebase authentication failed: "
                        + json.path("error").path("message").asText("unknown error"));
            }
            String idToken = json.path("idToken").asText("");
            long seconds = json.path("expiresIn").asLong(3600);
            String newRefreshToken = json.path("refreshToken").asText("");
            if (idToken.isBlank()) throw new RetailAssistantCloudException("Firebase authentication returned no ID token");
            token = idToken;
            if (newRefreshToken.isBlank()) {
                throw new RetailAssistantCloudException("Firebase authentication returned no refresh token");
            }
            refreshToken = newRefreshToken;
            email = credentials.email();
            if (sessionStore != null) sessionStore.save(email, refreshToken);
            expiresAt = Instant.now().plusSeconds(Math.max(60, seconds));
            // Do not retain the password supplier after the initial exchange.
            credentialsSupplier = null;
            return token;
        } catch (RetailAssistantCloudException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RetailAssistantCloudException("Firebase authentication request failed", e);
        } catch (IOException e) {
            throw new RetailAssistantCloudException("Firebase authentication request failed", e);
        }
    }

    private String refreshIdToken() throws RetailAssistantCloudException {
        try {
            HttpRequest request = HttpRequest.newBuilder(refreshEndpoint)
                    .timeout(java.time.Duration.ofSeconds(20))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "grant_type=refresh_token&refresh_token=" + java.net.URLEncoder.encode(
                                    refreshToken, java.nio.charset.StandardCharsets.UTF_8)))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode json = objectMapper.readTree(response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new RetailAssistantCloudException("Firebase token refresh failed: "
                        + json.path("error").path("message").asText("unknown error"));
            }
            String idToken = json.path("id_token").asText("");
            String nextRefreshToken = json.path("refresh_token").asText("");
            long seconds = json.path("expires_in").asLong(3600);
            if (idToken.isBlank()) throw new RetailAssistantCloudException("Firebase token refresh returned no ID token");
            token = idToken;
            if (!nextRefreshToken.isBlank()) refreshToken = nextRefreshToken;
            if (sessionStore != null && email != null && !email.isBlank()) sessionStore.save(email, refreshToken);
            expiresAt = Instant.now().plusSeconds(Math.max(60, seconds));
            return token;
        } catch (RetailAssistantCloudException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RetailAssistantCloudException("Firebase token refresh interrupted", e);
        } catch (IOException e) {
            throw new RetailAssistantCloudException("Firebase token refresh failed", e);
        }
    }
}
