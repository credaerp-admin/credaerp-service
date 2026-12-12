package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.saitech.pos.model.RetailAssistantBill;
import com.saitech.pos.model.RetailAssistantBillLine;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Spark-compatible Firestore REST queue client. It uses only the signed-in user's ID token. */
public final class FirebaseRetailAssistantFirestoreClient implements RetailAssistantCloudClient {
    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    // TESTING RETENTION: change to 60 after acceptance testing.
    private static final int RETENTION_DAYS = 1;
    private static final int PAGE_SIZE = 100;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final RetailAssistantAccessTokenProvider tokens;
    private final UUID storeId;
    private final String base;
    private final String storeDocument;
    private final String expectedLicenseSubject;
    private boolean bindingVerified;

    public FirebaseRetailAssistantFirestoreClient(String projectId, UUID storeId,
                                                   RetailAssistantAccessTokenProvider tokens) {
        this(projectId, storeId, tokens, null);
    }

    public FirebaseRetailAssistantFirestoreClient(String projectId, UUID storeId,
                                                   RetailAssistantAccessTokenProvider tokens,
                                                   String expectedLicenseSubject) {
        if (projectId == null || !projectId.matches("[a-z0-9-]{6,40}") || storeId == null || tokens == null)
            throw new IllegalArgumentException("Firebase project, store and token provider are required");
        this.storeId = storeId;
        this.tokens = tokens;
        this.expectedLicenseSubject = expectedLicenseSubject;
        this.base = "https://firestore.googleapis.com/v1/projects/" + projectId
                + "/databases/(default)/documents/stores/" + storeId
                + "/assistantBills";
        this.storeDocument = base.substring(0, base.length() - "/assistantBills".length());
    }

    @Override public List<RetailAssistantBill> listPending(UUID ignored) throws RetailAssistantCloudException {
        verifyStoreBinding();
        JsonNode root = request(URI.create(base + "?pageSize=" + PAGE_SIZE), "GET", null, 200);
        List<RetailAssistantBill> result = new ArrayList<>();
        for (JsonNode doc : root.path("documents")) {
            JsonNode fields = doc.path("fields");
            String status = text(fields, "status");
            if (List.of("PENDING", "RETRY", "CLAIMED", "PROCESSING").contains(status))
                result.add(parse(fields));
        }
        return result;
    }

    private synchronized void verifyStoreBinding() throws RetailAssistantCloudException {
        if (bindingVerified || expectedLicenseSubject == null || expectedLicenseSubject.isBlank()) return;
        JsonNode store = request(URI.create(storeDocument), "GET", null, 200);
        String actual = text(store.path("fields"), "licenseSubject");
        if (!expectedLicenseSubject.equals(actual)) {
            throw new RetailAssistantCloudException("Firebase store is not bound to this CredaERP license");
        }
        bindingVerified = true;
    }

    @Override public boolean claim(UUID ignored, UUID requestId) throws RetailAssistantCloudException {
        return transition(requestId, "CLAIMED", "claimedAt", Instant.now().toString());
    }
    @Override public boolean complete(UUID ignored, UUID requestId, int invoiceId, String invoiceNo) throws RetailAssistantCloudException {
        return transition(requestId, "COMPLETED", "completedAt", Instant.now().toString(), "localInvoiceId", invoiceId, "localInvoiceNo", invoiceNo);
    }
    @Override public boolean reject(UUID ignored, UUID requestId, String reason) throws RetailAssistantCloudException {
        return transition(requestId, "REJECTED", "processedAt", Instant.now().toString(), "rejectionReason", reason == null ? "" : reason);
    }
    @Override public boolean retry(UUID ignored, UUID requestId) throws RetailAssistantCloudException {
        return transition(requestId, "RETRY", "processedAt", Instant.now().toString());
    }
    @Override public int purgeCompleted(UUID ignored) throws RetailAssistantCloudException {
        verifyStoreBinding();
        // Spark-compatible retention: no scheduled function and no server-side
        // job. The owner refresh performs a bounded cleanup of old queue
        // payloads while Firestore rules enforce the store scope.
        Instant cutoff = Instant.now().minus(RETENTION_DAYS, ChronoUnit.DAYS);
        int deleted = 0;
        String pageToken = null;
        do {
            String query = base + "?pageSize=" + PAGE_SIZE + "&orderBy=createdAt";
            if (pageToken != null && !pageToken.isBlank()) {
                query += "&pageToken=" + java.net.URLEncoder.encode(
                        pageToken, java.nio.charset.StandardCharsets.UTF_8);
            }
            JsonNode root = request(URI.create(query), "GET", null, 200);
            for (JsonNode doc : root.path("documents")) {
                String createdAt = text(doc.path("fields"), "createdAt");
                if (createdAt != null && createdAtInstant(createdAt).isBefore(cutoff)) {
                    String name = doc.path("name").asText("");
                    if (name.isBlank()) continue;
                    try {
                        request(URI.create(name), "DELETE", null, 200, 204);
                    } catch (RetailAssistantCloudException deletionFailure) {
                        // A concurrent owner action or a rules rejection should
                        // not prevent the remaining retention scan from running.
                        if (!deletionFailure.getMessage().contains("(404)")) throw deletionFailure;
                    }
                    deleted++;
                }
            }
            pageToken = root.path("nextPageToken").asText(null);
        } while (pageToken != null && !pageToken.isBlank());
        return deleted;
    }

    private static Instant createdAtInstant(String value) throws RetailAssistantCloudException {
        try {
            return Instant.parse(value);
        } catch (Exception ex) {
            throw new RetailAssistantCloudException("Firestore bill has an invalid createdAt timestamp", ex);
        }
    }

    private boolean transition(UUID id, String status, Object... changes) throws RetailAssistantCloudException {
        URI uri = URI.create(base + "/" + id);
        JsonNode doc = request(uri, "GET", null, 200);
        String current = text(doc.path("fields"), "status");
        if ("COMPLETED".equals(current) || "REJECTED".equals(current)) return false;
        String updateTime = doc.path("updateTime").asText("");
        if (updateTime.isBlank()) throw new RetailAssistantCloudException("Firestore bill has no update-time concurrency token");
        ObjectNode fields = (ObjectNode) doc.path("fields");
        fields.set("status", stringValue(status));
        for (int i = 0; i < changes.length; i += 2) {
            String key = (String) changes[i];
            fields.set(key, value(changes[i + 1], key.endsWith("At") || key.equals("processedAt")));
        }
        ObjectNode body = mapper.createObjectNode().set("fields", fields);
        URI guardedUri = URI.create(uri + "?currentDocument.updateTime="
                + java.net.URLEncoder.encode(updateTime, java.nio.charset.StandardCharsets.UTF_8));
        try {
            request(guardedUri, "PATCH", body, 200);
            return true;
        } catch (RetailAssistantCloudException conflict) {
            // Another owner desktop changed this queue row after our read.
            // Treat the claim/acknowledgement as already handled so the
            // coordinator can refresh instead of retrying a stale write.
            if (conflict.getMessage() != null && conflict.getMessage().contains("(409)")) return false;
            throw conflict;
        }
    }

    private JsonNode request(URI uri, String method, JsonNode body, int... expected) throws RetailAssistantCloudException {
        try {
            String token = tokens.getIdToken();
            if (token == null || token.isBlank()) throw new RetailAssistantCloudException("Firebase ID token is empty");
            HttpRequest.Builder b = HttpRequest.newBuilder(uri).timeout(TIMEOUT)
                    .header("Authorization", "Bearer " + token).header("Content-Type", "application/json");
            if ("GET".equals(method)) b.GET();
            else if ("DELETE".equals(method)) b.DELETE();
            else b.method(method, HttpRequest.BodyPublishers.ofString(body == null ? "{}" : body.toString()));
            HttpResponse<String> response = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            boolean ok = java.util.Arrays.stream(expected).anyMatch(code -> code == response.statusCode());
            if (!ok) throw new RetailAssistantCloudException("Firestore request failed (" + response.statusCode() + "): " + response.body());
            return response.body().isBlank() ? mapper.createObjectNode() : mapper.readTree(response.body());
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new RetailAssistantCloudException("Firestore request interrupted", e); }
        catch (IOException e) { throw new RetailAssistantCloudException("Firestore request failed", e); }
    }

    private RetailAssistantBill parse(JsonNode f) throws RetailAssistantCloudException {
        try {
            UUID requestId = UUID.fromString(text(f, "requestId"));
            RetailAssistantBill b = RetailAssistantBill.builder().requestId(requestId).cloudTenantKey(storeId)
                    .deviceId(text(f, "deviceId")).assistantUserId(text(f, "assistantUserId"))
                    .customerName(text(f, "customerName")).customerPhone(text(f, "customerPhone"))
                    .status(text(f, "status")).subtotal(decimal(f, "subtotal"))
                    .discountAmount(decimal(f, "discountAmount"))
                    .basketDiscountAmount(decimal(f, "basketDiscountAmount"))
                    .netAmount(decimal(f, "netAmount"))
                    .capturedAt(date(text(f, "capturedAt"))).build();
            for (JsonNode line : f.path("lines").path("arrayValue").path("values")) {
                JsonNode x = line.path("mapValue").path("fields");
                b.getLines().add(RetailAssistantBillLine.builder().barcode(text(x, "barcode"))
                        .itemName(text(x, "itemName")).quantity(decimal(x, "quantity"))
                        .mrp(decimal(x, "mrp")).enteredSalePrice(decimal(x, "enteredSalePrice"))
                        .discountPercent(decimal(x, "discountPercent")).build());
            }
            if (b.getLines().isEmpty()) throw new RetailAssistantCloudException("Firestore bill has no lines");
            return b;
        } catch (IllegalArgumentException e) { throw new RetailAssistantCloudException("Invalid Firestore bill", e); }
    }
    private static String text(JsonNode f, String key) { JsonNode v = f.path(key); return v.has("stringValue") ? v.path("stringValue").asText() : v.path("timestampValue").asText(null); }
    private static BigDecimal decimal(JsonNode f, String key) { JsonNode v = f.path(key); String s = v.has("doubleValue") ? v.path("doubleValue").asText() : v.path("integerValue").asText("0"); return new BigDecimal(s); }
    private static LocalDateTime date(String s) { if (s == null) return null; try { return OffsetDateTime.parse(s).toLocalDateTime(); } catch (Exception e) { return LocalDateTime.ofInstant(Instant.parse(s), ZoneId.systemDefault()); } }
    private ObjectNode value(Object value, boolean timestamp) { ObjectNode n = mapper.createObjectNode(); if (value instanceof Integer i) n.put("integerValue", i); else if (value instanceof String s) n.put(timestamp ? "timestampValue" : "stringValue", s); return n; }
    private ObjectNode stringValue(String s) { ObjectNode n = mapper.createObjectNode(); n.put("stringValue", s); return n; }
}
