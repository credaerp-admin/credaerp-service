package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * HTTPS client for the trusted Firebase callable functions.
 *
 * <p>It sends only a Firebase Auth ID token. No Firebase service-account or
 * Admin SDK credential is present in the desktop application.</p>
 */
public class FirebaseRetailAssistantCloudClient implements RetailAssistantCloudClient {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private final HttpClient httpClient;
    private final ObjectMapper mapper;
    private final RetailAssistantAccessTokenProvider tokenProvider;
    private final URI listEndpoint;
    private final URI claimEndpoint;
    private final URI completeEndpoint;
    private final URI rejectEndpoint;
    private final URI retryEndpoint;
    private final URI purgeEndpoint;

    public FirebaseRetailAssistantCloudClient(URI functionsBaseUri,
                                              RetailAssistantAccessTokenProvider tokenProvider) {
        if (functionsBaseUri == null || tokenProvider == null) {
            throw new IllegalArgumentException("Functions endpoint and token provider are required");
        }
        if (!isAllowedTransport(functionsBaseUri)) {
            throw new IllegalArgumentException(
                    "Retail Assistant Functions endpoint must use HTTPS (or loopback HTTP for local emulators)");
        }
        String base = functionsBaseUri.toString().replaceAll("/+$", "");
        this.listEndpoint = URI.create(base + "/listRetailAssistantBills");
        this.claimEndpoint = URI.create(base + "/claimRetailAssistantBill");
        this.completeEndpoint = URI.create(base + "/completeRetailAssistantBill");
        this.rejectEndpoint = URI.create(base + "/rejectRetailAssistantBill");
        this.retryEndpoint = URI.create(base + "/retryRetailAssistantBill");
        this.purgeEndpoint = URI.create(base + "/purgeCompletedRetailAssistantBills");
        this.tokenProvider = tokenProvider;
        this.httpClient = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();
        this.mapper = new ObjectMapper();
    }

    private static boolean isAllowedTransport(URI endpoint) {
        String scheme = endpoint.getScheme();
        if (scheme == null) return false;
        if ("https".equalsIgnoreCase(scheme)) return endpoint.getHost() != null;
        if (!"http".equalsIgnoreCase(scheme)) return false;
        String host = endpoint.getHost();
        return host != null && ("localhost".equalsIgnoreCase(host)
                || "127.0.0.1".equals(host) || "[::1]".equals(host));
    }

    @Override
    public List<RetailAssistantBill> listPending(UUID cloudTenantKey) throws RetailAssistantCloudException {
        JsonNode data = call(listEndpoint, mapper.createObjectNode().put("cloudTenantKey", cloudTenantKey.toString()));
        List<RetailAssistantBill> result = new ArrayList<>();
        if (!data.isArray()) throw new RetailAssistantCloudException("Firebase list response was not an array");
        for (JsonNode node : data) result.add(parseBill(node, cloudTenantKey));
        return result;
    }

    @Override
    public boolean claim(UUID cloudTenantKey, UUID requestId) throws RetailAssistantCloudException {
        ObjectNode payload = mapper.createObjectNode().put("cloudTenantKey", cloudTenantKey.toString()).put("requestId", requestId.toString());
        return call(claimEndpoint, payload).path("claimed").asBoolean(false);
    }

    @Override
    public boolean complete(UUID cloudTenantKey, UUID requestId, int localInvoiceId, String localInvoiceNo)
            throws RetailAssistantCloudException {
        ObjectNode payload = mapper.createObjectNode()
                .put("cloudTenantKey", cloudTenantKey.toString())
                .put("requestId", requestId.toString())
                .put("localInvoiceId", localInvoiceId)
                .put("localInvoiceNo", localInvoiceNo);
        return "COMPLETED".equals(call(completeEndpoint, payload).path("status").asText());
    }

    @Override
    public boolean reject(UUID cloudTenantKey, UUID requestId, String reason) throws RetailAssistantCloudException {
        ObjectNode payload = mapper.createObjectNode()
                .put("cloudTenantKey", cloudTenantKey.toString())
                .put("requestId", requestId.toString())
                .put("reason", reason);
        return "REJECTED".equals(call(rejectEndpoint, payload).path("status").asText());
    }

    @Override
    public boolean retry(UUID cloudTenantKey, UUID requestId) throws RetailAssistantCloudException {
        ObjectNode payload = mapper.createObjectNode().put("cloudTenantKey", cloudTenantKey.toString()).put("requestId", requestId.toString());
        return "RETRY".equals(call(retryEndpoint, payload).path("status").asText());
    }

    @Override
    public int purgeCompleted(UUID cloudTenantKey) throws RetailAssistantCloudException {
        return call(purgeEndpoint, mapper.createObjectNode().put("cloudTenantKey", cloudTenantKey.toString()))
                .path("deleted").asInt(0);
    }

    private JsonNode call(URI endpoint, JsonNode payload) throws RetailAssistantCloudException {
        String token = tokenProvider.getIdToken();
        if (token == null || token.isBlank()) throw new RetailAssistantCloudException("Firebase ID token is empty");
        try {
            String body = mapper.createObjectNode().set("data", payload).toString();
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = mapper.readTree(response.body());
            if (response.statusCode() < 200 || response.statusCode() >= 300 || root.has("error")) {
                String message = root.path("error").path("message").asText("Firebase request failed");
                throw new RetailAssistantCloudException("Firebase request failed (" + response.statusCode() + "): " + message);
            }
            return root.path("data");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RetailAssistantCloudException("Firebase request interrupted", e);
        } catch (IOException e) {
            throw new RetailAssistantCloudException("Firebase request failed", e);
        }
    }

    private RetailAssistantBill parseBill(JsonNode node, UUID cloudTenantKey) throws RetailAssistantCloudException {
        try {
            String returnedStoreId = node.path("storeId").asText("");
            if (!cloudTenantKey.toString().equalsIgnoreCase(returnedStoreId)) {
                throw new RetailAssistantCloudException(
                        "Firebase returned a provisional bill outside the active store scope");
            }
            String status = node.path("status").asText("");
            if (!List.of(RetailAssistantBill.STATUS_PENDING, RetailAssistantBill.STATUS_RETRY,
                    RetailAssistantBill.STATUS_CLAIMED, RetailAssistantBill.STATUS_PROCESSING).contains(status)) {
                throw new RetailAssistantCloudException("Firebase returned an invalid queue status");
            }
            RetailAssistantBill bill = RetailAssistantBill.builder()
                    .requestId(UUID.fromString(node.path("requestId").asText()))
                    .cloudTenantKey(cloudTenantKey)
                    .deviceId(node.path("deviceId").asText())
                    .assistantUserId(node.path("assistantUserId").asText(null))
                    .customerName(node.path("customerName").asText(null))
                    .customerPhone(node.path("customerPhone").asText(null))
                    .status(status)
                    .subtotal(decimal(node, "subtotal"))
                    .discountAmount(decimal(node, "discountAmount"))
                    .basketDiscountAmount(decimal(node, "basketDiscountAmount"))
                    .netAmount(decimal(node, "netAmount"))
                    .notes(node.path("notes").asText(null))
                    .capturedAt(parseDateTime(node.path("capturedAt").asText(null)))
                    .build();
            ArrayNode lines = node.path("lines") instanceof ArrayNode array ? array : null;
            if (lines == null) throw new RetailAssistantCloudException("Firebase bill has no lines");
            for (JsonNode line : lines) {
                bill.getLines().add(RetailAssistantBillLine.builder()
                        .itemId(line.path("itemId").asLong(0))
                        .variantId(line.path("variantId").isNull() ? null : line.path("variantId").asInt(0))
                        .barcode(line.path("barcode").asText())
                        .itemName(line.path("itemName").asText(null))
                        .quantity(decimal(line, "quantity"))
                        .mrp(decimal(line, "mrp"))
                        .enteredSalePrice(decimal(line, "enteredSalePrice"))
                        .discountPercent(decimal(line, "discountPercent"))
                        .discountAmount(decimal(line, "discountAmount"))
                        .netAmount(decimal(line, "netAmount"))
                        .build());
            }
            return bill;
        } catch (IllegalArgumentException e) {
            throw new RetailAssistantCloudException("Firebase returned an invalid provisional bill", e);
        }
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        return node.path(field).isNumber()
                ? node.path(field).decimalValue()
                : BigDecimal.ZERO;
    }

    private static LocalDateTime parseDateTime(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDateTime.parse(value);
        } catch (Exception ignored) {
            try {
                return OffsetDateTime.parse(value).toLocalDateTime();
            } catch (Exception ignoredAgain) {
                return LocalDateTime.ofInstant(Instant.parse(value), java.time.ZoneId.systemDefault());
            }
        }
    }
}
