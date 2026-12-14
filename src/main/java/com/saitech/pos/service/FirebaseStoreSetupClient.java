package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;

/**
 * Owner-scoped Firebase setup operations. This deliberately uses only the
 * owner's short-lived ID token; an Admin SDK credential must never ship in the
 * desktop application.
 */
public final class FirebaseStoreSetupClient {
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final String projectId;
    private final String apiKey;
    private final UUID storeId;
    private final RetailAssistantAccessTokenProvider ownerToken;

    public FirebaseStoreSetupClient(String projectId, String apiKey, UUID storeId,
                                    RetailAssistantAccessTokenProvider ownerToken) {
        if (projectId == null || projectId.isBlank() || apiKey == null || apiKey.isBlank()
                || storeId == null || ownerToken == null) {
            throw new IllegalArgumentException("Firebase setup requires project, API key, store and owner session");
        }
        this.projectId = projectId.trim();
        this.apiKey = apiKey.trim();
        this.storeId = storeId;
        this.ownerToken = ownerToken;
    }

    public record StoreMember(String uid, String email, String role, String deviceId, boolean active) {}

    /** Returns the store users visible to the owner, for self-service management feedback. */
    public List<StoreMember> listMembers() throws RetailAssistantCloudException {
        String path = "https://firestore.googleapis.com/v1/projects/" + projectId
                + "/databases/(default)/documents/stores/" + storeId + "/members";
        List<StoreMember> result = new ArrayList<>();
        String pageToken = null;
        do {
            String query = path + "?pageSize=100";
            if (pageToken != null && !pageToken.isBlank()) {
                query += "&pageToken=" + java.net.URLEncoder.encode(pageToken, java.nio.charset.StandardCharsets.UTF_8);
            }
            JsonNode root = request(URI.create(query), "GET", null, 200);
            for (JsonNode document : root.path("documents")) {
                String name = document.path("name").asText("");
                String uid = name.substring(name.lastIndexOf('/') + 1);
                JsonNode fields = document.path("fields");
                result.add(new StoreMember(uid, fields.path("email").path("stringValue").asText(""),
                        fields.path("role").path("stringValue").asText(""),
                        fields.path("deviceId").path("stringValue").asText(""),
                        fields.path("active").path("booleanValue").asBoolean(false)));
            }
            pageToken = root.path("nextPageToken").asText(null);
        } while (pageToken != null && !pageToken.isBlank());
        return result;
    }

    /** Creates/signs in the mobile user and binds its device to this store. */
    public void provisionAssistant(String email, String password, String deviceId, String ownerEmail)
            throws RetailAssistantCloudException {
        if (email == null || !email.contains("@") || password == null || password.length() < 6) {
            throw new RetailAssistantCloudException("Enter a valid assistant email and a password of at least 6 characters");
        }
        if (deviceId == null || deviceId.isBlank() || deviceId.length() > 120) {
            throw new RetailAssistantCloudException("A scanner device ID is required");
        }

        JsonNode auth = createOrAuthenticate(email.trim(), password);
        String uid = auth.path("localId").asText("");
        if (uid.isBlank()) throw new RetailAssistantCloudException("Firebase did not return an assistant user ID");

        // A single-owner store may use the same Firebase account on mobile.
        // Keep that membership as owner so desktop permissions are retained.
        boolean ownerMobileAccount = ownerEmail != null
                && email.trim().equalsIgnoreCase(ownerEmail.trim());
        String membershipRole = ownerMobileAccount ? "owner" : "assistant";

        ObjectNode fields = mapper.createObjectNode();
        fields.set("role", stringField(membershipRole));
        fields.set("active", booleanField(true));
        fields.set("deviceId", stringField(deviceId.trim()));
        fields.set("email", stringField(email.trim()));
        ObjectNode body = mapper.createObjectNode().set("fields", fields);

        String path = "https://firestore.googleapis.com/v1/projects/" + projectId
                + "/databases/(default)/documents/stores/" + storeId + "/members/" + uid;
        request(URI.create(path), "PATCH", body, 200);
    }

    private JsonNode createOrAuthenticate(String email, String password) throws RetailAssistantCloudException {
        JsonNode created = authRequest("accounts:signUp", email, password);
        if (created != null) return created;
        return authRequest("accounts:signInWithPassword", email, password);
    }

    private JsonNode authRequest(String operation, String email, String password) throws RetailAssistantCloudException {
        String endpoint = "https://identitytoolkit.googleapis.com/v1/" + operation + "?key=" + apiKey;
        ObjectNode body = mapper.createObjectNode();
        body.put("email", email);
        body.put("password", password);
        body.put("returnSecureToken", true);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint)).timeout(TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode result = mapper.readTree(response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String code = result.path("error").path("message").asText("");
                if ("accounts:signUp".equals(operation) && "EMAIL_EXISTS".equals(code)) return null;
                throw new RetailAssistantCloudException("Assistant Firebase authentication failed: "
                        + code.replace('_', ' ').toLowerCase());
            }
            return result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RetailAssistantCloudException("Assistant Firebase sign-in interrupted", e);
        } catch (IOException e) {
            throw new RetailAssistantCloudException("Assistant Firebase sign-in failed", e);
        }
    }

    private JsonNode request(URI uri, String method, JsonNode body, int expected)
            throws RetailAssistantCloudException {
        try {
            String token = ownerToken.getIdToken();
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(TIMEOUT)
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body.toString())).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != expected) {
                throw new RetailAssistantCloudException("Store setup failed (" + response.statusCode() + "): "
                        + response.body());
            }
            return response.body().isBlank() ? mapper.createObjectNode() : mapper.readTree(response.body());
        } catch (RetailAssistantCloudException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RetailAssistantCloudException("Store setup interrupted", e);
        } catch (IOException e) {
            throw new RetailAssistantCloudException("Store setup request failed", e);
        }
    }

    private ObjectNode stringField(String value) {
        ObjectNode node = mapper.createObjectNode();
        node.put("stringValue", value);
        return node;
    }

    private ObjectNode booleanField(boolean value) {
        ObjectNode node = mapper.createObjectNode();
        node.put("booleanValue", value);
        return node;
    }
}
