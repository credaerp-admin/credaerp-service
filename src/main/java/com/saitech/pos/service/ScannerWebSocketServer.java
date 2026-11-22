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

import com.saitech.pos.dao.AdvanceOrderDAO;
import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.dao.AnalyticsDAO;
import com.saitech.pos.model.AdvanceOrder;
import com.saitech.pos.model.AdvanceOrderItem;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.util.PrinterUtil;

import java.io.File;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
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
                case "CREATE_ADVANCE_ORDER":
                    boolean hasItemsInPayload = node.has("items") && node.path("items").isArray() && !node.path("items").isEmpty();
                    if (!hasItemsInPayload && !ScannerManager.getInstance().isBillingScreenActive()) {
                        send(conn, buildMessage("ERROR",
                                m -> m.put("message", "Desktop POS is not on the billing screen.")));
                        return;
                    }
                    if (ScannerManager.getInstance().isBillingScreenActive()) {
                        handleCreateAdvanceOrder(session, node);
                    } else {
                        handleStandaloneAdvanceOrder(session, node);
                    }
                    break;
                case "REQUEST_CATALOG":
                    if (ScannerManager.getInstance().isBillingScreenActive()) {
                        EventBus.publish(new CatalogSyncRequestEvent(conn));
                    } else {
                        handleStandaloneCatalogSync(conn);
                    }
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
                case "LOOKUP_CREDIT_NOTE":
                    handleLookupCreditNote(conn, session, node);
                    break;
                case "REPORT_QUERY":
                    handleReportQuery(conn, session, node);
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

    private void handleLookupCreditNote(WebSocket conn, ScannerSession session, JsonNode node) {
        String noteNo = node.path("creditNoteNo").asText("").trim();
        if (noteNo.isEmpty()) {
            send(conn, buildMessage("CREDIT_NOTE_RESULT", m -> {
                m.put("found", false);
                m.put("message", "Please enter a credit note number");
            }));
            return;
        }

        com.saitech.pos.util.AppExecutor.runTask(new javafx.concurrent.Task<SaleReturn>() {
            @Override
            protected SaleReturn call() {
                return new SaleDAO().getCreditNoteByNo(noteNo);
            }

            @Override
            protected void succeeded() {
                SaleReturn note = getValue();
                if (note == null || note.getRedeemableAmount() == null || note.getRedeemableAmount().compareTo(BigDecimal.ZERO) <= 0) {
                    send(conn, buildMessage("CREDIT_NOTE_RESULT", m -> {
                        m.put("found", false);
                        m.put("creditNoteNo", noteNo);
                        m.put("message", "Invalid or already redeemed Credit Note: " + noteNo);
                    }));
                } else {
                    String customerName = "Walk-in Customer";
                    String customerPhone = "";
                    if (note.getCustomerId() > 0) {
                        Customer c = new CustomerDAO().getCustomerById(note.getCustomerId());
                        if (c != null) {
                            if (c.getName() != null && !c.getName().isBlank()) customerName = c.getName();
                            if (c.getPhone() != null) customerPhone = c.getPhone();
                        }
                    }
                    final String finalCustName = customerName;
                    final String finalCustPhone = customerPhone;
                    send(conn, buildMessage("CREDIT_NOTE_RESULT", m -> {
                        m.put("found", true);
                        m.put("creditNoteNo", note.getReturnNo());
                        m.put("redeemableAmount", note.getRedeemableAmount().doubleValue());
                        m.put("totalAmount", note.getTotalAmount() != null ? note.getTotalAmount().doubleValue() : note.getRedeemableAmount().doubleValue());
                        m.put("customerId", note.getCustomerId());
                        m.put("customerName", finalCustName);
                        m.put("customerPhone", finalCustPhone);
                        m.put("returnDate", note.getReturnDate() != null ? note.getReturnDate().toString() : "");
                    }));
                }
            }

            @Override
            protected void failed() {
                send(conn, buildMessage("CREDIT_NOTE_RESULT", m -> {
                    m.put("found", false);
                    m.put("creditNoteNo", noteNo);
                    m.put("message", "Error looking up credit note: " + (getException() != null ? getException().getMessage() : "Database error"));
                }));
            }
        });
    }

    private void handleReportQuery(WebSocket conn, ScannerSession session, JsonNode node) {
        // Only users with REPORTS_VIEW permission may query audit reports.
        if (!com.saitech.pos.util.SessionManager.hasPermission(com.saitech.pos.util.Permission.REPORTS_VIEW)) {
            send(conn, buildMessage("REPORT_RESULT", m -> {
                m.put("error", true);
                m.put("message", "Access Denied: Audit Reports are restricted to Store Manager and Admin accounts.");
            }));
            return;
        }
        String reportType = node.path("reportType").asText("DAILY_SALES").trim();
        String startDateStr = node.path("startDate").asText("").trim();
        String endDateStr = node.path("endDate").asText("").trim();

        LocalDate start = startDateStr.isEmpty() ? LocalDate.now() : LocalDate.parse(startDateStr);
        LocalDate end = endDateStr.isEmpty() ? start : LocalDate.parse(endDateStr);

        com.saitech.pos.util.AppExecutor.runTask(new javafx.concurrent.Task<ObjectNode>() {
            @Override
            protected ObjectNode call() throws Exception {
                ObjectMapper om = new ObjectMapper();
                ObjectNode root = om.createObjectNode();
                root.put("type", "REPORT_RESULT");
                root.put("reportType", reportType);
                root.put("startDate", start.toString());
                root.put("endDate", end.toString());

                // 1. Day Closure / Collection Summary
                com.saitech.pos.model.DayClosure closure = new com.saitech.pos.dao.DayClosureDAO().generateClosureSummary(start);
                ObjectNode summary = root.putObject("summary");
                summary.put("salesCount", closure.getSalesCount());
                summary.put("salesValue", closure.getSalesValue() != null ? closure.getSalesValue().doubleValue() : 0.0);
                summary.put("returnsCount", closure.getReturnsCount());
                summary.put("returnsValue", closure.getReturnsValue() != null ? closure.getReturnsValue().doubleValue() : 0.0);
                summary.put("cash", closure.getSystemCash() != null ? closure.getSystemCash().doubleValue() : 0.0);
                summary.put("card", closure.getSystemCard() != null ? closure.getSystemCard().doubleValue() : 0.0);
                summary.put("upi", closure.getSystemUpi() != null ? closure.getSystemUpi().doubleValue() : 0.0);
                summary.put("credit", closure.getSystemCredit() != null ? closure.getSystemCredit().doubleValue() : 0.0);

                // 2. Invoices list for the date range
                LocalDateTime startDt = start.atStartOfDay();
                LocalDateTime endDt = end.atTime(23, 59, 59);
                List<SaleInvoice> invoices = new SaleDAO().getInvoicesByDateRange(startDt, endDt);
                ArrayNode invArr = root.putArray("invoices");
                for (SaleInvoice inv : invoices) {
                    ObjectNode invObj = invArr.addObject();
                    invObj.put("invoiceNo", inv.getInvoiceNo() != null ? inv.getInvoiceNo() : ("#" + inv.getId()));
                    invObj.put("invoiceDate", inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")) : "");
                    invObj.put("customerName", inv.getCustomerName() != null ? inv.getCustomerName() : "Walk-in");
                    invObj.put("customerPhone", inv.getCustomerPhone() != null ? inv.getCustomerPhone() : "");
                    invObj.put("netAmount", inv.getNetAmount() != null ? inv.getNetAmount().doubleValue() : 0.0);
                    invObj.put("paymentMode", inv.getPaymentMode() != null ? inv.getPaymentMode() : "Cash");
                    invObj.put("appliedCreditNoteNo", inv.getAppliedCreditNoteNo() != null ? inv.getAppliedCreditNoteNo() : "");
                    invObj.put("appliedCreditAmount", inv.getAppliedCreditAmount() != null ? inv.getAppliedCreditAmount().doubleValue() : 0.0);
                    invObj.put("status", inv.getStatus() != null ? inv.getStatus() : "Completed");
                }

                // 3. Advance orders
                List<AdvanceOrder> advOrders = new AdvanceOrderDAO().getAdvanceOrders(null, null, 0, 50);
                ArrayNode advArr = root.putArray("advanceOrders");
                for (AdvanceOrder ao : advOrders) {
                    ObjectNode aoObj = advArr.addObject();
                    aoObj.put("orderNumber", ao.getOrderNo() != null ? ao.getOrderNo() : ("#" + ao.getId()));
                    aoObj.put("orderDate", ao.getCreatedAt() != null ? ao.getCreatedAt().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")) : "");
                    aoObj.put("customerName", ao.getCustomerName() != null ? ao.getCustomerName() : "");
                    aoObj.put("customerPhone", ao.getCustomerPhone() != null ? ao.getCustomerPhone() : "");
                    aoObj.put("requiredByDate", ao.getRequiredByDate() != null ? ao.getRequiredByDate().toString() : "");
                    double estTotal = ao.getEstimatedTotalAmount() != null ? ao.getEstimatedTotalAmount().doubleValue() : 0.0;
                    double advPaid = ao.getAdvanceAmountPaid() != null ? ao.getAdvanceAmountPaid().doubleValue() : 0.0;
                    double balDue = Math.max(0.0, estTotal - advPaid);
                    aoObj.put("totalAmount", estTotal);
                    aoObj.put("advancePaid", advPaid);
                    aoObj.put("balanceDue", balDue);
                    aoObj.put("status", ao.getStatus() != null ? ao.getStatus() : "Active");
                    int itemsCount = ao.getItems() != null ? ao.getItems().size() : 0;
                    int shortage = ao.getItems() != null ? ao.getItems().stream().mapToInt(AdvanceOrderItem::getOutstandingQuantity).sum() : 0;
                    aoObj.put("totalItems", itemsCount);
                    aoObj.put("shortageCount", shortage);
                }

                // 4. Credit notes
                List<Map<String, Object>> creditNotes = new AnalyticsDAO().getCreditNotes(start, end);
                ArrayNode cnArr = root.putArray("creditNotes");
                for (Map<String, Object> cn : creditNotes) {
                    ObjectNode cnObj = cnArr.addObject();
                    cnObj.put("returnNo", String.valueOf(cn.getOrDefault("return_no", "")));
                    cnObj.put("date", String.valueOf(cn.getOrDefault("return_date", "")));
                    cnObj.put("customerName", String.valueOf(cn.getOrDefault("customer_name", "Walk-in")));
                    cnObj.put("originalInvoice", String.valueOf(cn.getOrDefault("original_invoice_no", "")));
                    cnObj.put("totalAmount", cn.get("total_amount") instanceof Number n ? n.doubleValue() : 0.0);
                    cnObj.put("redeemableAmount", cn.get("redeemable_amount") instanceof Number n ? n.doubleValue() : 0.0);
                    cnObj.put("status", String.valueOf(cn.getOrDefault("status", "Active")));
                }

                return root;
            }

            @Override
            protected void succeeded() {
                try {
                    ObjectMapper om = new ObjectMapper();
                    send(conn, om.writeValueAsString(getValue()));
                } catch (Exception e) {
                    logger.error("Failed to serialize report result", e);
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to generate report query", getException());
                send(conn, buildMessage("REPORT_RESULT", m -> {
                    m.put("error", true);
                    m.put("message", "Could not generate report: " + (getException() != null ? getException().getMessage() : "Unknown error"));
                }));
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
                com.saitech.pos.model.User chatUser = com.saitech.pos.util.SessionManager.getCurrentUser();
                String chatRole = (chatUser != null && chatUser.getRole() != null)
                        ? chatUser.getRole().trim().toUpperCase() : "CASHIER";
                BusinessChatService.ChatResponse response = new BusinessChatService().answer(question, chatRole);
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
        // Capture active session role (defaults to CASHIER if no desktop user is logged in)
        com.saitech.pos.model.User activeUser = com.saitech.pos.util.SessionManager.getCurrentUser();
        String userRole = (activeUser != null && activeUser.getRole() != null)
                ? activeUser.getRole().trim().toUpperCase() : "CASHIER";
        String username = (activeUser != null && activeUser.getUsername() != null)
                ? activeUser.getUsername() : "";
        boolean canViewReports = com.saitech.pos.util.Permission.REPORTS_VIEW.isAllowedFor(userRole);
        boolean canViewProfits = com.saitech.pos.util.Permission.REPORTS_VIEW.isAllowedFor(userRole)
                && com.saitech.pos.util.Permission.PURCHASE.isAllowedFor(userRole);
        boolean canViewPurchases = com.saitech.pos.util.Permission.PURCHASE.isAllowedFor(userRole);
        final String finalUserRole = userRole;
        final String finalUsername = username;
        final boolean finalCanViewReports = canViewReports;
        final boolean finalCanViewProfits = canViewProfits;
        final boolean finalCanViewPurchases = canViewPurchases;
        send(conn, buildMessage("PAIR_OK", m -> {
            m.put("deviceName", deviceName);
            m.put("serverVersion", Constants.APP_VERSION);
            m.put("serverTime", Instant.now().toString());
            m.put("businessAssistantEnabled", businessAssistantEnabled());
            m.put("plan", LicenseManager.getCurrentPlan().getDisplayName());
            m.put("userRole", finalUserRole);
            m.put("username", finalUsername);
            m.put("canViewReports", finalCanViewReports);
            m.put("canViewProfits", finalCanViewProfits);
            m.put("canViewPurchases", finalCanViewPurchases);
        }));
    }

    private boolean businessAssistantEnabled() {
        return LicenseManager.isLicenseValid()
                && LicenseManager.hasFeature(LicenseFeature.BUSINESS_ASSISTANT);
    }

    private void handleScan(WebSocket conn, ScannerSession session, JsonNode node) {
        String barcode = node.path("barcode").asText("").trim();
        int qty = Math.max(1, node.path("qty").asInt(1));
        int looseQty = node.path("looseQty").asInt(0); // 0 = not a loose sale
        String batchNo = node.path("batchNo").asText("").trim();
        if (barcode.isEmpty()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Barcode is empty")));
            return;
        }
        // When looseQty is set, the mobile is sending individual units not full packs
        if (looseQty > 0) {
            qty = 0; // 0 packs, N loose units
        }
        logger.info("Remote scan: barcode={}, batchNo={}, qty={}, looseQty={}, device={}", barcode, batchNo, qty, looseQty, session.deviceId());
        EventBus.publish(new RemoteScanEvent(barcode, qty, looseQty, session.deviceId(), batchNo.isEmpty() ? null : batchNo));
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
        String creditNoteNo = node.has("creditNoteNo") ? node.path("creditNoteNo").asText() : null;
        if (creditNoteNo != null && creditNoteNo.isBlank()) {
            creditNoteNo = null;
        }
        
        logger.info("Remote checkout requested: device={}, paymentMode={}, customerPhone={}, customerName={}, doctorName={}, discountAmount={}, creditNoteNo={}",
                session.deviceId(), mode, customerPhone, customerName, doctorName, discountAmount, creditNoteNo);
        EventBus.publish(new CheckoutRequestEvent(session.deviceId(), mode, customerPhone, customerName, doctorName, discountAmount, creditNoteNo));
    }

    private void handleCreateAdvanceOrder(ScannerSession session, JsonNode node) {
        String customerName = node.has("customerName") ? node.path("customerName").asText() : "";
        String customerPhone = node.has("customerPhone") ? node.path("customerPhone").asText() : "";
        String doctorName = node.has("doctorName") ? node.path("doctorName").asText() : "";
        String prescriptionNo = node.has("prescriptionNo") ? node.path("prescriptionNo").asText() : "";
        String requiredByDate = node.has("requiredByDate") ? node.path("requiredByDate").asText() : "";
        double advancePaid = node.has("advanceAmountPaid") ? node.path("advanceAmountPaid").asDouble(0.0) : 0.0;
        String mode = node.path("paymentMode").asText("Cash");
        String notes = node.has("notes") ? node.path("notes").asText() : "";
        String itemsJson = node.has("items") ? node.path("items").toString() : null;

        logger.info("Remote advance order requested: device={}, customerName={}, customerPhone={}, advancePaid={}, paymentMode={}",
                session.deviceId(), customerName, customerPhone, advancePaid, mode);
        EventBus.publish(new com.saitech.pos.event.CreateAdvanceOrderRequestEvent(
                session.deviceId(), customerName, customerPhone, doctorName, prescriptionNo,
                requiredByDate, advancePaid, mode, notes, itemsJson));
    }

    private void handleStandaloneAdvanceOrder(ScannerSession session, JsonNode node) {
        new Thread(() -> {
            try {
                String customerName = node.has("customerName") ? node.path("customerName").asText("").trim() : "";
                String customerPhone = node.has("customerPhone") ? node.path("customerPhone").asText("").trim() : "";
                String doctorName = node.has("doctorName") ? node.path("doctorName").asText("").trim() : "Self";
                String prescriptionNo = node.has("prescriptionNo") ? node.path("prescriptionNo").asText("").trim() : null;
                String requiredByDateStr = node.has("requiredByDate") ? node.path("requiredByDate").asText("").trim() : "";
                double advancePaidVal = node.has("advanceAmountPaid") ? node.path("advanceAmountPaid").asDouble(0.0) : 0.0;
                String mode = node.path("paymentMode").asText("Cash");
                String notes = node.has("notes") ? node.path("notes").asText("").trim() : "Mobile App Order";

                if (customerName.isBlank()) {
                    broadcast(buildMessage("ERROR", m -> m.put("message", "Customer Name is required for Advance Orders.")));
                    return;
                }

                ItemDAO itemDAO = new ItemDAO();
                CustomerDAO customerDAO = new CustomerDAO();
                AdvanceOrderDAO advanceOrderDAO = new AdvanceOrderDAO();

                List<AdvanceOrderItem> aoiList = new ArrayList<>();
                BigDecimal computedTotal = BigDecimal.ZERO;

                JsonNode itemsArray = node.path("items");
                if (itemsArray.isArray() && !itemsArray.isEmpty()) {
                    for (JsonNode itemNode : itemsArray) {
                        int itemId = itemNode.path("itemId").asInt(0);
                        if (itemId <= 0 && itemNode.has("id")) {
                            itemId = itemNode.path("id").asInt(0);
                        }
                        String itemName = itemNode.path("itemName").asText("").trim();
                        if (itemName.isEmpty() && itemNode.has("name")) {
                            itemName = itemNode.path("name").asText("").trim();
                        }
                        String barcode = itemNode.path("barcode").asText("").trim();
                        int qty = Math.max(1, itemNode.path("quantity").asInt(1));
                        double mrpVal = itemNode.path("unitMrp").asDouble(0.0);
                        if (mrpVal <= 0 && itemNode.has("mrp")) {
                            mrpVal = itemNode.path("mrp").asDouble(0.0);
                        }
                        BigDecimal unitMrp = BigDecimal.valueOf(mrpVal);

                        if (itemId <= 0 && !barcode.isEmpty()) {
                            Item resolved = itemDAO.findByBarcode(barcode);
                            if (resolved != null) {
                                itemId = resolved.getId();
                                if (itemName.isEmpty()) itemName = resolved.getName();
                                if (unitMrp.compareTo(BigDecimal.ZERO) <= 0 && resolved.getMrp() != null) {
                                    unitMrp = resolved.getMrp();
                                }
                            }
                        }
                        if (itemId <= 0 && !itemName.isEmpty()) {
                            Item exact = itemDAO.findExactByName(itemName);
                            if (exact != null) {
                                itemId = exact.getId();
                                if (unitMrp.compareTo(BigDecimal.ZERO) <= 0 && exact.getMrp() != null) {
                                    unitMrp = exact.getMrp();
                                }
                            }
                        }

                        if (itemId > 0) {
                            AdvanceOrderItem aoi = new AdvanceOrderItem();
                            aoi.setItemId(itemId);
                            aoi.setItemName(itemName);
                            aoi.setQuantity(qty);
                            aoi.setUnitMrp(unitMrp);
                            aoiList.add(aoi);

                            Item dbItem = itemDAO.getItemById(itemId);
                            BigDecimal ratio = dbItem != null ? dbItem.getEffectivePackSize() : BigDecimal.ONE;
                            BigDecimal lineTotal = com.saitech.pos.util.PharmacyQuantityUtil.calculateTotalValue(unitMrp, 0, qty, ratio);
                            computedTotal = computedTotal.add(lineTotal);
                        } else {
                            logger.warn("Standalone advance order: could not resolve itemId for '{}' (barcode: '{}')", itemName, barcode);
                        }
                    }
                }

                if (aoiList.isEmpty()) {
                    broadcast(buildMessage("ERROR", m -> m.put("message", "No valid medicines found for advance order.")));
                    return;
                }

                Customer customer = null;
                if (!customerPhone.isEmpty()) {
                    customer = customerDAO.getCustomerByPhone(customerPhone);
                }
                if (customer == null) {
                    customer = new Customer();
                    customer.setName(customerName);
                    customer.setPhone(customerPhone);
                    try {
                        customerDAO.saveCustomer(customer);
                    } catch (Exception e) {
                        logger.warn("Could not save customer for advance order", e);
                    }
                } else if (!customerName.equalsIgnoreCase(customer.getName()) && !customerName.isBlank()) {
                    customer.setName(customerName);
                    try {
                        customerDAO.saveCustomer(customer);
                    } catch (Exception e) {
                        logger.warn("Could not update customer name", e);
                    }
                }

                AdvanceOrder order = new AdvanceOrder();
                if (customer != null && customer.getId() > 0) {
                    order.setCustomerId(customer.getId());
                }
                order.setCustomerName(customerName);
                order.setCustomerPhone(customerPhone);
                order.setDoctorName(doctorName);
                order.setPrescriptionNo(prescriptionNo);

                LocalDate reqDate = LocalDate.now().plusDays(1);
                if (!requiredByDateStr.isEmpty()) {
                    try {
                        reqDate = LocalDate.parse(requiredByDateStr);
                    } catch (Exception ex) {
                        logger.warn("Could not parse requiredByDate: {}", requiredByDateStr);
                    }
                }
                order.setRequiredByDate(reqDate);

                BigDecimal advancePaid = advancePaidVal > 0 ? BigDecimal.valueOf(advancePaidVal) : BigDecimal.ZERO;
                order.setAdvanceAmountPaid(advancePaid);
                order.setPaymentMode(mode);
                order.setNotes(notes);
                order.setEstimatedTotalAmount(computedTotal);
                order.setItems(aoiList);

                String orderNo = advanceOrderDAO.createAdvanceOrder(order);
                if (orderNo == null) {
                    broadcast(buildMessage("ERROR", m -> m.put("message", "Failed to create advance order in database.")));
                    return;
                }

                AdvanceOrder savedOrder = advanceOrderDAO.getAdvanceOrderByNo(orderNo);
                if (savedOrder == null) {
                    savedOrder = order;
                    savedOrder.setOrderNo(orderNo);
                }

                double total = savedOrder.getEstimatedTotalAmount() != null ? savedOrder.getEstimatedTotalAmount().doubleValue() : 0.0;
                double advPaid = savedOrder.getAdvanceAmountPaid() != null ? savedOrder.getAdvanceAmountPaid().doubleValue() : 0.0;
                double balance = Math.max(0.0, total - advPaid);

                CompanySettings cs = CompanySettingsDAO.getCachedSettings();
                String businessName = cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()
                        ? cs.getPharmacyName() : "CredaRX Pharmacy";
                String recipientName = savedOrder.getCustomerName() != null && !savedOrder.getCustomerName().isBlank()
                        ? savedOrder.getCustomerName() : "Customer";

                String whatsappMessage = "Dear " + recipientName
                        + ",\n\nYour advance order *" + orderNo + "* has been successfully registered at *" + businessName
                        + "*.\n\nEstimated Total: Rs. " + String.format("%.2f", total)
                        + "\nAdvance Paid: Rs. " + String.format("%.2f", advPaid)
                        + "\nBalance Due: Rs. " + String.format("%.2f", balance)
                        + (savedOrder.getRequiredByDate() != null ? "\nExpected By: " + savedOrder.getRequiredByDate().format(DateTimeFormatter.ofPattern("dd-MMM-yyyy")) : "")
                        + "\n\nPlease find your advance order receipt attached."
                        + "\n\nRegards,\n" + businessName;

                String pdfBase64 = null;
                try {
                    File pdfFile = PrinterUtil.generateAdvanceOrderPdfTempFile(savedOrder);
                    if (pdfFile != null && pdfFile.exists()) {
                        byte[] fileBytes = Files.readAllBytes(pdfFile.toPath());
                        pdfBase64 = Base64.getEncoder().encodeToString(fileBytes);
                    }
                } catch (Exception e) {
                    logger.error("Failed to generate advance order PDF for mobile share", e);
                }

                StringBuilder sb = new StringBuilder();
                sb.append("      ADVANCE ORDER RECEIPT      \n");
                sb.append("--------------------------------\n");
                sb.append("Order No : ").append(orderNo).append("\n");
                sb.append("Customer : ").append(savedOrder.getCustomerName()).append("\n");
                if (savedOrder.getCustomerPhone() != null && !savedOrder.getCustomerPhone().isBlank()) {
                    sb.append("Phone    : ").append(savedOrder.getCustomerPhone()).append("\n");
                }
                sb.append("Date     : ").append(LocalDate.now().format(DateTimeFormatter.ofPattern("dd-MMM-yyyy"))).append("\n");
                sb.append("--------------------------------\n");
                if (savedOrder.getItems() != null) {
                    for (AdvanceOrderItem itm : savedOrder.getItems()) {
                        Item dbItem = itemDAO.getItemById(itm.getItemId());
                        BigDecimal ratio = dbItem != null ? dbItem.getEffectivePackSize() : BigDecimal.ONE;
                        BigDecimal rate = itm.getUnitMrp() != null ? itm.getUnitMrp() : BigDecimal.ZERO;
                        double itemTot = com.saitech.pos.util.PharmacyQuantityUtil.calculateTotalValue(rate, 0, itm.getQuantity(), ratio).doubleValue();
                        sb.append(String.format("%-18s %3d  %7.2f\n",
                                itm.getItemName().length() > 18 ? itm.getItemName().substring(0, 18) : itm.getItemName(),
                                itm.getQuantity(),
                                itemTot));
                    }
                }
                sb.append("--------------------------------\n");
                sb.append(String.format("Total Amount : Rs. %10.2f\n", total));
                sb.append(String.format("Advance Paid : Rs. %10.2f\n", advPaid));
                sb.append(String.format("Balance Due  : Rs. %10.2f\n", balance));
                sb.append("--------------------------------\n");
                sb.append("Thank you for your order!\n");

                final String finalReceiptText = sb.toString();
                final String finalPdfBase64 = pdfBase64;
                final String finalWhatsappMessage = whatsappMessage;
                final AdvanceOrder finalSavedOrder = savedOrder;

                broadcast(buildMessage("ADVANCE_ORDER_CREATED", m -> {
                    m.put("orderNo", orderNo);
                    m.put("customerName", finalSavedOrder.getCustomerName());
                    m.put("customerPhone", finalSavedOrder.getCustomerPhone() != null ? finalSavedOrder.getCustomerPhone() : "");
                    m.put("advanceAmountPaid", advPaid);
                    m.put("balanceDue", balance);
                    m.put("receiptText", finalReceiptText);
                    if (finalPdfBase64 != null) {
                        m.put("pdfBase64", finalPdfBase64);
                    }
                    m.put("whatsappMessage", finalWhatsappMessage);
                }));

                logger.info("Standalone advance order {} created successfully for device {}", orderNo, session.deviceId());
            } catch (Exception ex) {
                logger.error("Failed to process standalone advance order", ex);
                broadcast(buildMessage("ERROR", m -> m.put("message", "Error creating advance order: " + ex.getMessage())));
            }
        }, "StandaloneAdvanceOrderWorker").start();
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
     * Broadcasts an ADVANCE_ORDER_CREATED message to all connected devices after a successful save.
     */
    public void broadcastAdvanceOrderCreated(String orderNo, double grandTotal, double advancePaid,
                                             double balanceDue, String receiptText, String pdfBase64,
                                             String customerName, String customerPhone, String whatsappMessage) {
        broadcast(buildMessage("ADVANCE_ORDER_CREATED", m -> {
            m.put("orderNo", orderNo);
            m.put("grandTotal", grandTotal);
            m.put("advanceAmountPaid", advancePaid);
            m.put("balanceDue", balanceDue);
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

    private void handleStandaloneCatalogSync(WebSocket conn) {
        com.saitech.pos.util.AppExecutor.runTask(new javafx.concurrent.Task<java.util.List<Item>>() {
            @Override
            protected java.util.List<Item> call() {
                return new ItemDAO().getAllItemsFresh();
            }

            @Override
            protected void succeeded() {
                java.util.List<Item> items = getValue();
                if (conn == null || !conn.isOpen()) return;
                try {
                    ObjectMapper om = new ObjectMapper();
                    ObjectNode root = om.createObjectNode();
                    root.put("type", "CATALOG_SYNC");
                    ArrayNode arr = root.putArray("items");
                    for (Item item : items) {
                        ObjectNode n = arr.addObject();
                        n.put("id", item.getId());
                        n.put("barcode", item.getBarcode() != null ? item.getBarcode() : "");
                        n.put("name", item.getName());
                        n.put("mrp", item.getMrp() != null ? item.getMrp().toPlainString() : "0");
                        n.put("taxPercent", item.getTaxPercentage() != null ? item.getTaxPercentage().toPlainString() : "0");
                        n.put("unitCode", item.getUnitCode() != null ? item.getUnitCode() : "");
                        n.put("category", item.getCategoryName() != null ? item.getCategoryName() : "");
                        n.put("availableNetQty", Math.max(0, item.getCurrentStock()));
                        int packCount = Math.max(1, item.getEffectivePackSize().setScale(0, java.math.RoundingMode.HALF_UP).intValue());
                        n.put("packSize", packCount);
                        n.put("allowLooseSale", item.isLooseSale() && item.isLooseSaleEligible());
                        n.put("packingDisplay", item.getPackingDisplay() != null ? item.getPackingDisplay() : "");
                    }
                    root.put("syncedAt", java.time.Instant.now().toString());
                    send(conn, om.writeValueAsString(root));
                    logger.info("Standalone catalog sync sent: {} items to {}", items.size(),
                            conn.getRemoteSocketAddress());
                } catch (Exception e) {
                    logger.error("Standalone catalog sync failed", e);
                }
            }
        });
    }

    /**
     * Broadcasts a SHIFT_CLOSED message — sent when the till is closed and a scan arrives.
     */
    public void broadcastShiftClosed() {
        broadcast(buildMessage("SHIFT_CLOSED", m ->
                m.put("message", "Till is closed. Please open a shift on the POS first.")));
    }
}
