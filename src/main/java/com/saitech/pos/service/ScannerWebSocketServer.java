package com.saitech.pos.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.saitech.pos.event.CatalogSyncRequestEvent;
import com.saitech.pos.event.CheckoutRequestEvent;
import com.saitech.pos.event.ClearCartEvent;
import com.saitech.pos.event.RemoteScanEvent;
import com.saitech.pos.event.RemoveCartItemEvent;
import com.saitech.pos.event.ItemUpdatedEvent;
import com.saitech.pos.model.LicenseFeature;
import com.saitech.pos.util.LicenseManager;
import com.saitech.pos.util.EventBus;
import com.saitech.pos.util.Constants;
import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Embedded WebSocket server (TooTallNate Java-WebSocket) that allows paired mobile
 * scanner apps to send barcode scans directly to the POS terminal over LAN.
 *
 * <p>Protocol: JSON messages over WebSocket on port 9090.
 * Authentication: 6-digit PIN sent as PAIR message after connect.</p>
 *
 * <p>Message types received:
 * <ul>
 *   <li>PAIR        – authenticate with PIN + deviceId</li>
 *   <li>SCAN        – barcode scan to add to cart</li>
 *   <li>REMOVE_ITEM – remove item from cart by barcode</li>
 *   <li>CLEAR_CART  – clear the entire cart</li>
 *   <li>PING        – keepalive, gets PONG response</li>
 *   <li>REQUEST_CATALOG – phone wants full product list for offline cache</li>
 * </ul>
 * </p>
 */
public class ScannerWebSocketServer extends WebSocketServer {

    private static final Logger logger = LoggerFactory.getLogger(ScannerWebSocketServer.class);
    public static final int DEFAULT_PORT = 9090;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Tracks authenticated sessions: connection → session data */
    private final Map<WebSocket, ScannerSession> sessions = new ConcurrentHashMap<>();
    /** Volatile so regeneratePin() in ScannerManager can update it safely */
    private volatile String pairingPin;
    private final Consumer<ItemUpdatedEvent> catalogChangeListener = event ->
            broadcast(buildMessage("CATALOG_INVALIDATED", m ->
                    m.put("reason", "desktop_inventory_changed")));

    // ── Update PIN (live rotation) ────────────────────────────────────────────

    /** Called by ScannerManager when the PIN is rotated. Does not drop existing sessions. */
    public void updatePin(String newPin) {
        this.pairingPin = newPin;
    }

    // ── Session ───────────────────────────────────────────────────────────────

    /**
     * Immutable session data attached to each WebSocket connection.
     */
    public record ScannerSession(
            String deviceId,
            String deviceName,
            Instant connectedAt,
            boolean authenticated
    ) {
        public ScannerSession asAuthenticated(String deviceId, String deviceName) {
            return new ScannerSession(deviceId, deviceName, connectedAt, true);
        }
    }

    // ── Constructors ──────────────────────────────────────────────────────────

    public ScannerWebSocketServer(String pairingPin) {
        super(new InetSocketAddress("0.0.0.0", DEFAULT_PORT));
        this.pairingPin = pairingPin;
        setReuseAddr(true);
        setDaemon(true);
        EventBus.subscribe(ItemUpdatedEvent.class, catalogChangeListener);
    }

    public ScannerWebSocketServer(int port, String pairingPin) {
        super(new InetSocketAddress("0.0.0.0", port));
        this.pairingPin = pairingPin;
        setReuseAddr(true);
        setDaemon(true);
        EventBus.subscribe(ItemUpdatedEvent.class, catalogChangeListener);
    }

    // ── WebSocketServer lifecycle ─────────────────────────────────────────────

    @Override
    public void onStart() {
        logger.info("ScannerWebSocketServer started on port {}", getPort());
    }

    @Override
    public void onOpen(WebSocket conn, ClientHandshake handshake) {
        logger.info("Scanner client connecting from {}", conn.getRemoteSocketAddress());
        sessions.put(conn, new ScannerSession(null, null, Instant.now(), false));
        // Challenge: phone must send PAIR message next
        send(conn, buildMessage("PAIR_CHALLENGE",
                m -> m.put("message", "Send PAIR with your 6-digit PIN to authenticate.")));
    }

    @Override
    public void onClose(WebSocket conn, int code, String reason, boolean remote) {
        ScannerSession session = sessions.remove(conn);
        if (session != null && session.authenticated()) {
            logger.info("Scanner '{}' disconnected (code={}, reason={})",
                    session.deviceName(), code, reason);
        }
    }

    @Override
    public void onMessage(WebSocket conn, String rawMessage) {
        try {
            JsonNode node = MAPPER.readTree(rawMessage);
            String type = node.path("type").asText("");
            ScannerSession session = sessions.get(conn);

            if (session == null) {
                conn.close(1008, "Unknown session");
                return;
            }

            if ("PAIR".equals(type)) {
                handlePair(conn, session, node);
                return;
            }

            if (!session.authenticated()) {
                send(conn, buildMessage("ERROR",
                        m -> m.put("message", "Not authenticated. Send PAIR first.")));
                return;
            }

            switch (type) {
                case "DISMISS_WARNING":
                    com.saitech.pos.util.EventBus.publish(new com.saitech.pos.event.DismissWarningEvent(session.deviceId()));
                    break;
                case "BILL_ACK":
                    handleBillAcknowledgement(session, node);
                    break;
                case "BILL_ACTION":
                    handleBillAction(session, node);
                    break;
                case "SCAN":
                case "REMOVE_ITEM":
                case "CLEAR_CART":
                case "CHECKOUT":
                case "UPDATE_DISCOUNT":
                case "UPDATE_QTY":
                    if (!ScannerManager.getInstance().isBillingScreenActive()) {
                        send(conn, buildMessage("ERROR",
                                m -> m.put("message", "Desktop POS is not on the billing screen.")));
                        return;
                    }
                    if ("SCAN".equals(type))           handleScan(conn, session, node);
                    else if ("REMOVE_ITEM".equals(type)) handleRemoveItem(session, node);
                    else if ("CLEAR_CART".equals(type))  EventBus.publish(new ClearCartEvent(session.deviceId()));
                    else if ("CHECKOUT".equals(type))    handleCheckout(session, node);
                    else if ("UPDATE_DISCOUNT".equals(type)) handleUpdateDiscount(session, node);
                    else if ("UPDATE_QTY".equals(type)) handleUpdateQty(session, node);
                    break;
                case "REQUEST_CATALOG":
                    EventBus.publish(new CatalogSyncRequestEvent(conn));
                    break;
                case "STOCK_QUERY":
                    String queryBarcode = node.path("barcode").asText("").trim();
                    if (!queryBarcode.isEmpty()) {
                        EventBus.publish(new com.saitech.pos.event.StockQueryEvent(queryBarcode, conn));
                    }
                    break;
                case "DASHBOARD_QUERY":
                    handleDashboardQuery(conn);
                    break;
                case "CHAT_QUERY":
                    handleChatQuery(conn, node);
                    break;
                case "PING":
                    send(conn, buildMessage("PONG", m -> m.put("serverTime", Instant.now().toString())));
                    break;
                default:
                    logger.warn("Unknown message type '{}' from '{}'", type, session.deviceId());
            }
        } catch (Exception e) {
            logger.error("Error processing scanner message", e);
        }
    }

    @Override
    public void onError(WebSocket conn, Exception ex) {
        if (conn != null) {
            logger.error("WebSocket error from {}: {}", conn.getRemoteSocketAddress(), ex.getMessage());
        } else {
            logger.error("WebSocket server error: {}", ex.getMessage(), ex);
        }
    }

    // ── Message Handlers ──────────────────────────────────────────────────────

    private void handleBillAcknowledgement(ScannerSession session, JsonNode node) {
        String invoiceNo = node.path("invoiceNo").asText("").trim();
        if (!invoiceNo.isEmpty()) {
            EventBus.publish(new com.saitech.pos.event.MobileBillAcknowledgedEvent(
                    session.deviceId(), invoiceNo));
        }
    }

    private void handleBillAction(ScannerSession session, JsonNode node) {
        String invoiceNo = node.path("invoiceNo").asText("").trim();
        String action = node.path("action").asText("").trim().toUpperCase();
        if (!invoiceNo.isEmpty() && ("PRINT".equals(action) || "SHARE".equals(action)
                || "CLOSE".equals(action))) {
            EventBus.publish(new com.saitech.pos.event.MobileBillActionEvent(
                    session.deviceId(), invoiceNo, action));
        }
    }

    private void handleDashboardQuery(WebSocket conn) {
        com.saitech.pos.util.AppExecutor.runTask(new javafx.concurrent.Task<com.saitech.pos.model.DayClosure>() {
            @Override
            protected com.saitech.pos.model.DayClosure call() {
                com.saitech.pos.model.DayClosure summary =
                        new com.saitech.pos.dao.DayClosureDAO().generateClosureSummary(java.time.LocalDate.now());
                // Keep the mobile dashboard consistent with the desktop
                // dashboard, which displays the live GST-inclusive today net
                // sales value rather than a possibly stale closure snapshot.
                com.saitech.pos.model.DashboardStats dashboardStats =
                        new com.saitech.pos.dao.DashboardDAO().getDashboardStats();
                if (dashboardStats.getTodaySaleNet() != null) {
                    summary.setSalesValue(dashboardStats.getTodaySaleNet());
                }
                return summary;
            }

            @Override
            protected void succeeded() {
                com.saitech.pos.model.DayClosure summary = getValue();
                try {
                    com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                    com.fasterxml.jackson.databind.node.ObjectNode root = om.createObjectNode();
                    root.put("type", "DASHBOARD_RESULT");
                    root.put("salesCount", summary.getSalesCount());
                    root.put("salesValue", summary.getSalesValue() != null ? summary.getSalesValue().doubleValue() : 0.0);
                    root.put("returnsCount", summary.getReturnsCount());
                    root.put("returnsValue", summary.getReturnsValue() != null ? summary.getReturnsValue().doubleValue() : 0.0);
                    root.put("cash", summary.getSystemCash() != null ? summary.getSystemCash().doubleValue() : 0.0);
                    root.put("card", summary.getSystemCard() != null ? summary.getSystemCard().doubleValue() : 0.0);
                    root.put("upi", summary.getSystemUpi() != null ? summary.getSystemUpi().doubleValue() : 0.0);
                    root.put("credit", summary.getSystemCredit() != null ? summary.getSystemCredit().doubleValue() : 0.0);
                    
                    send(conn, om.writeValueAsString(root));
                } catch (Exception e) {
                    logger.error("Failed to send dashboard result", e);
                }
            }
        });
    }

    /** Read-only assistant bridge for the paired mobile companion. */
    private void handleChatQuery(WebSocket conn, JsonNode node) {
        String question = node.path("question").asText("").trim();
        String requestId = node.path("requestId").asText("");
        if (!businessAssistantEnabled()) {
            send(conn, buildMessage("CHAT_RESULT", m -> {
                m.put("requestId", requestId);
                m.put("text", "Business Assistant is available in Premium plan only. Please upgrade the desktop POS license to use chat from mobile.");
                m.put("intent", "premium_required");
                m.put("error", false);
            }));
            return;
        }
        if (question.isEmpty()) {
            send(conn, buildMessage("CHAT_RESULT", m -> {
                m.put("requestId", requestId);
                m.put("text", "Please type a business question.");
                m.put("intent", "empty");
                m.put("error", false);
            }));
            return;
        }
        com.saitech.pos.util.AppExecutor.execute(() -> {
            try {
                BusinessChatService.ChatResponse response = new BusinessChatService().answer(question);
                send(conn, buildMessage("CHAT_RESULT", m -> {
                    m.put("requestId", requestId);
                    m.put("text", response.text());
                    m.put("intent", response.intent());
                    m.put("error", response.error());
                }));
            } catch (Exception e) {
                logger.error("Mobile business chat query failed", e);
                send(conn, buildMessage("CHAT_RESULT", m -> {
                    m.put("requestId", requestId);
                    m.put("text", "The assistant could not read POS data right now. Please try again.");
                    m.put("intent", "database_error");
                    m.put("error", true);
                }));
            }
        });
    }


    private void handlePair(WebSocket conn, ScannerSession session, JsonNode node) {
        String pin = node.path("pin").asText("");
        if (!pairingPin.equals(pin)) {
            logger.warn("Rejected pairing from {} — wrong PIN", conn.getRemoteSocketAddress());
            send(conn, buildMessage("PAIR_REJECTED", m -> m.put("reason", "Invalid PIN")));
            conn.close(1008, "Invalid PIN");
            return;
        }

        String deviceId   = node.path("deviceId").asText("device-" + System.currentTimeMillis());
        String deviceName = node.path("deviceName").asText("Unknown Device");

        // ── Single-device enforcement ─────────────────────────────────────────
        // Check if another (different) device is already authenticated.
        // We allow the same device to re-pair (e.g., app restart / reconnect).
        boolean anotherDeviceAlreadyConnected = sessions.values().stream()
                .anyMatch(s -> s.authenticated() && !s.deviceId().equals(deviceId));

        if (anotherDeviceAlreadyConnected) {
            // Find the name of the currently connected device to tell the user
            String occupiedBy = sessions.values().stream()
                    .filter(ScannerSession::authenticated)
                    .map(ScannerSession::deviceName)
                    .findFirst()
                    .orElse("another device");
            logger.warn("Rejected pairing from '{}' ({}) — '{}' is already connected",
                    deviceName, conn.getRemoteSocketAddress(), occupiedBy);
            send(conn, buildMessage("PAIR_REJECTED", m ->
                    m.put("reason", "POS is already paired with \"" + occupiedBy +
                            "\". Disconnect it first before connecting a new device.")));
            conn.close(1008, "Already paired");
            return;
        }

        sessions.put(conn, session.asAuthenticated(deviceId, deviceName));
        logger.info("Scanner '{}' (id={}) authenticated from {}", deviceName, deviceId,
                conn.getRemoteSocketAddress());
        send(conn, buildMessage("PAIR_OK", m -> {
            m.put("deviceName", deviceName);
            m.put("serverVersion", Constants.APP_VERSION);
            m.put("serverTime", Instant.now().toString());
            m.put("businessAssistantEnabled", businessAssistantEnabled());
            m.put("plan", LicenseManager.getCurrentPlan().getDisplayName());
        }));
    }

    private boolean businessAssistantEnabled() {
        return LicenseManager.isLicenseValid()
                && LicenseManager.hasFeature(LicenseFeature.BUSINESS_ASSISTANT);
    }

    private void handleScan(WebSocket conn, ScannerSession session, JsonNode node) {
        String barcode = node.path("barcode").asText("").trim();
        int qty = Math.max(1, node.path("qty").asInt(1));
        String batchNo = node.path("batchNo").asText("").trim();
        if (barcode.isEmpty()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Barcode is empty")));
            return;
        }
        logger.info("Remote scan: barcode={}, batchNo={}, qty={}, device={}", barcode, batchNo, qty, session.deviceId());
        EventBus.publish(new RemoteScanEvent(barcode, qty, session.deviceId(), batchNo.isEmpty() ? null : batchNo));
    }

    private void handleRemoveItem(ScannerSession session, JsonNode node) {
        String barcode = node.path("barcode").asText("").trim();
        if (!barcode.isEmpty()) {
            EventBus.publish(new RemoveCartItemEvent(barcode, session.deviceId()));
        }
    }

    private void handleUpdateQty(ScannerSession session, JsonNode node) {
        String barcode = node.path("barcode").asText("").trim();
        boolean totalUnits = node.has("totalUnits");
        int qty = totalUnits ? node.path("totalUnits").asInt(0) : node.path("qty").asInt(1);
        if (!barcode.isEmpty() && qty > 0) {
            logger.info("Remote update qty: barcode={}, qty={}, totalUnits={}, device={}",
                    barcode, qty, totalUnits, session.deviceId());
            EventBus.publish(new com.saitech.pos.event.UpdateItemQtyEvent(
                    barcode, qty, session.deviceId(), totalUnits));
        }
    }

    private void handleUpdateDiscount(ScannerSession session, JsonNode node) {
        String barcode = node.path("barcode").asText("").trim();
        double discount = node.path("discountPercent").asDouble(0.0);
        if (!barcode.isEmpty()) {
            logger.info("Remote update discount: barcode={}, discount={}%, device={}", barcode, discount, session.deviceId());
            EventBus.publish(new com.saitech.pos.event.UpdateItemDiscountEvent(barcode, java.math.BigDecimal.valueOf(discount), session.deviceId()));
        }
    }

    private void handleCheckout(ScannerSession session, JsonNode node) {
        String mode = node.path("paymentMode").asText("Cash");
        String customerPhone = node.has("customerPhone") ? node.path("customerPhone").asText() : null;
        String customerName = node.has("customerName") ? node.path("customerName").asText() : null;
        String doctorName = node.has("doctorName") ? node.path("doctorName").asText() : null;
        if (doctorName == null || doctorName.isBlank()) {
            // Mobile checkout treats an unspecified doctor as a self-sale so
            // the normal POS doctor-name prompt is not shown.
            doctorName = "Self";
        } else {
            doctorName = doctorName.trim();
        }
        Double discountAmount = node.has("discountAmount") ? node.path("discountAmount").asDouble() : null;
        
        logger.info("Remote checkout requested: device={}, paymentMode={}, customerPhone={}, customerName={}, doctorName={}, discountAmount={}",
                session.deviceId(), mode, customerPhone, customerName, doctorName, discountAmount);
        EventBus.publish(new CheckoutRequestEvent(session.deviceId(), mode, customerPhone, customerName, doctorName, discountAmount));
    }

    // ── Broadcast / Send ──────────────────────────────────────────────────────

    /**
     * Sends a JSON string to a specific client. Swallows exceptions.
     */
    public void send(WebSocket conn, String json) {
        try {
            if (conn != null && conn.isOpen()) {
                conn.send(json);
            }
        } catch (Exception e) {
            logger.warn("Failed to send to scanner: {}", e.getMessage());
        }
    }

    /**
     * Broadcasts a JSON string to ALL authenticated sessions.
     */
    public void broadcast(String json) {
        sessions.forEach((conn, session) -> {
            if (session.authenticated()) send(conn, json);
        });
    }

    /**
     * Returns the number of currently authenticated scanner devices.
     */
    public long getConnectedDeviceCount() {
        return sessions.values().stream().filter(ScannerSession::authenticated).count();
    }

    /**
     * Returns all authenticated sessions (used by the pairing dialog UI).
     */
    public Collection<ScannerSession> getAuthenticatedSessions() {
        return sessions.values().stream().filter(ScannerSession::authenticated).toList();
    }

    /**
     * Force-disconnects the device with the given deviceId.
     * Called from the desktop pairing dialog's "Disconnect" button.
     */
    public void disconnectDevice(String deviceId) {
        sessions.entrySet().stream()
                .filter(e -> e.getValue().authenticated() && deviceId.equals(e.getValue().deviceId()))
                .map(Map.Entry::getKey)
                .findFirst()
                .ifPresent(conn -> {
                    logger.info("Force-disconnecting device '{}'", deviceId);
                    send(conn, buildMessage("KICKED", m ->
                            m.put("reason", "Disconnected by the operator at the POS terminal.")));
                    conn.close(1000, "Disconnected by operator");
                });
    }

    // ── Message Builders ──────────────────────────────────────────────────────

    /**
     * Builds a JSON string with a {@code type} field plus optional payload fields.
     */
    public static String buildMessage(String type, Consumer<ObjectNode> payload) {
        try {
            ObjectNode node = MAPPER.createObjectNode();
            node.put("type", type);
            if (payload != null) payload.accept(node);
            return MAPPER.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            return "{\"type\":\"" + type + "\"}";
        }
    }

    /**
     * Builds a CART_STATE message from a list of item maps.
     * Each map should have keys: name, barcode, qty, mrp, lineTotal.
     */
    public String buildCartStateMessage(List<Map<String, Object>> cartItems, double grandTotal) {
        try {
            ObjectNode root = MAPPER.createObjectNode();
            root.put("type", "CART_STATE");
            ArrayNode arr = root.putArray("items");
            for (Map<String, Object> item : cartItems) {
                ObjectNode n = arr.addObject();
                item.forEach((k, v) -> {
                    if (v instanceof String s)         n.put(k, s);
                    else if (v instanceof Integer i)   n.put(k, i);
                    else if (v instanceof Double d)    n.put(k, d);
                    else if (v instanceof Boolean b)   n.put(k, b);
                    else if (v instanceof BigDecimal b) n.put(k, b.toPlainString());
                    else                               n.put(k, String.valueOf(v));
                });
            }
            root.put("grandTotal", grandTotal);
            return MAPPER.writeValueAsString(root);
        } catch (JsonProcessingException e) {
            return "{\"type\":\"CART_STATE\",\"items\":[]}";
        }
    }
    /**
     * Broadcasts a BILL_GENERATED message to all connected devices after a successful save.
     */
    public void broadcastBillGenerated(String invoiceNo, double grandTotal, String receiptText,
                                       String pdfBase64, String customerName, String customerPhone,
                                       String whatsappMessage) {
        broadcast(buildMessage("BILL_GENERATED", m -> {
            m.put("invoiceNo", invoiceNo);
            m.put("grandTotal", grandTotal);
            m.put("generatedAt", Instant.now().toString());
            m.put("receiptText", receiptText);
            if (customerName != null) {
                m.put("customerName", customerName);
            }
            if (customerPhone != null) {
                m.put("customerPhone", customerPhone);
            }
            if (whatsappMessage != null) {
                m.put("whatsappMessage", whatsappMessage);
            }
            if (pdfBase64 != null) {
                m.put("pdfBase64", pdfBase64);
            }
        }));
    }

    /**
     * Broadcasts a SHIFT_CLOSED message — sent when the till is closed and a scan arrives.
     */
    public void broadcastShiftClosed() {
        broadcast(buildMessage("SHIFT_CLOSED", m ->
                m.put("message", "Till is closed. Please open a shift on the POS first.")));
    }
}
