package com.saitech.pos.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.saitech.pos.event.CatalogSyncRequestEvent;
import com.saitech.pos.event.CheckoutRequestEvent;
import com.saitech.pos.event.SaveQuotationRequestEvent;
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
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.dao.AnalyticsDAO;
import com.saitech.pos.dao.SmartProcurementDraftDAO;
import com.saitech.pos.model.AdvanceOrder;
import com.saitech.pos.model.AdvanceOrderItem;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.InvoiceExtractedData;
import com.saitech.pos.model.InvoiceLineItem;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.util.PrinterUtil;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import javax.net.ssl.SSLContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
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
    public static final int MAX_PAIRED_DEVICES = 10;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Tracks authenticated sessions: connection → session data */
    private final Map<WebSocket, ScannerSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, InvoiceExtractedData> mobileProcurementDrafts = new ConcurrentHashMap<>();
    private final Map<UUID, String> mobileProcurementEvidencePaths = new ConcurrentHashMap<>();
    private final Map<String, UUID> mobileProcurementRequestDrafts = new ConcurrentHashMap<>();
    private final Map<String, Object> mobileProcurementUploadLocks = new ConcurrentHashMap<>();
    private final Map<UUID, Object> mobileProcurementCommitLocks = new ConcurrentHashMap<>();
    private final Map<String, Object> mobileProcurementItemCreationLocks = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> mobileCommittedProcurementDrafts = ConcurrentHashMap.newKeySet();
    private final SmartProcurementDraftDAO smartProcurementDraftDAO = new SmartProcurementDraftDAO();
    private static final long MAX_MOBILE_PROCUREMENT_BYTES = 12L * 1024L * 1024L;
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
        this(DEFAULT_PORT, pairingPin, null);
    }

    public ScannerWebSocketServer(String pairingPin, SSLContext sslContext) {
        this(DEFAULT_PORT, pairingPin, sslContext);
    }

    public ScannerWebSocketServer(int port, String pairingPin, SSLContext sslContext) {
        super(new InetSocketAddress("0.0.0.0", port));
        this.pairingPin = pairingPin;
        if (sslContext != null) {
            setWebSocketFactory(new org.java_websocket.server.DefaultSSLWebSocketServerFactory(sslContext));
        }
        setReuseAddr(true);
        setDaemon(true);
        EventBus.subscribe(ItemUpdatedEvent.class, catalogChangeListener);
    }

    public ScannerWebSocketServer(int port, String pairingPin) {
        this(port, pairingPin, null);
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
                case "ITEM_BARCODE_INPUT":
                    handleItemBarcodeInput(conn, session, node);
                    break;
                case "PROCUREMENT_BARCODE_INPUT":
                    handleProcurementBarcodeInput(conn, session, node);
                    break;
                case "PROCUREMENT_UPLOAD":
                    handleMobileProcurementUpload(conn, session, node);
                    break;
                case "PROCUREMENT_UPDATE_LINE":
                    handleMobileProcurementLineUpdate(conn, session, node);
                    break;
                case "PROCUREMENT_UPDATE_HEADER":
                    handleMobileProcurementHeaderUpdate(conn, session, node);
                    break;
                case "PROCUREMENT_CREATE_ITEM":
                    handleMobileProcurementCreateItem(conn, session, node);
                    break;
                case "PROCUREMENT_COMMIT":
                    handleMobileProcurementCommit(conn, session, node);
                    break;
                case "PROCUREMENT_VENDOR_SEARCH":
                    handleMobileProcurementVendorSearch(conn, session, node);
                    break;
                case "PROCUREMENT_SET_VENDOR":
                    handleMobileProcurementSetVendor(conn, session, node);
                    break;
                case "PROCUREMENT_CANCEL":
                    handleMobileProcurementCancel(conn, session, node);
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
                case "SAVE_QUOTATION":
                case "UPDATE_DISCOUNT":
                case "UPDATE_ALL_DISCOUNTS":
                case "UPDATE_QTY":
                    if (shouldUseDesktopLiveMirror(session.deviceId())) {
                        if ("SCAN".equals(type))           handleScan(conn, session, node);
                        else if ("REMOVE_ITEM".equals(type)) handleRemoveItem(session, node);
                        else if ("CLEAR_CART".equals(type))  EventBus.publish(new ClearCartEvent(session.deviceId()));
                        else if ("CHECKOUT".equals(type))    handleCheckout(session, node);
                        else if ("SAVE_QUOTATION".equals(type)) handleSaveQuotation(session, node);
                        else if ("UPDATE_DISCOUNT".equals(type)) handleUpdateDiscount(session, node);
                        else if ("UPDATE_ALL_DISCOUNTS".equals(type)) handleUpdateAllDiscounts(session, node);
                        else if ("UPDATE_QTY".equals(type)) handleUpdateQty(session, node);
                    } else {
                        RemoteBillingSessionService remoteBilling = RemoteBillingSessionService.getInstance();
                        if ("SCAN".equals(type))           remoteBilling.handleScan(session.deviceId(), session.deviceName(), node);
                        else if ("REMOVE_ITEM".equals(type)) remoteBilling.handleRemoveItem(session.deviceId(), session.deviceName(), node);
                        else if ("CLEAR_CART".equals(type))  remoteBilling.handleClearCart(session.deviceId(), session.deviceName());
                        else if ("CHECKOUT".equals(type))    remoteBilling.handleCheckout(session.deviceId(), session.deviceName(), node);
                        else if ("SAVE_QUOTATION".equals(type)) remoteBilling.handleSaveQuotation(session.deviceId(), session.deviceName(), node);
                        else if ("UPDATE_DISCOUNT".equals(type)) remoteBilling.handleUpdateDiscount(session.deviceId(), session.deviceName(), node);
                        else if ("UPDATE_ALL_DISCOUNTS".equals(type)) remoteBilling.handleUpdateAllDiscounts(session.deviceId(), session.deviceName(), node);
                        else if ("UPDATE_QTY".equals(type)) remoteBilling.handleUpdateQty(session.deviceId(), session.deviceName(), node);
                    }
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
            if (RemoteBillingSessionService.getInstance().handleBillAction(session.deviceId(), invoiceNo, action)) {
                return;
            }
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
        if (node.has("protocolVersion")
                && node.path("protocolVersion").asInt(-1) != Constants.SCANNER_PROTOCOL_VERSION) {
            send(conn, buildMessage("PAIR_REJECTED", m -> m.put("reason",
                    "Scanner app is incompatible with this desktop. Update the mobile app and retry.")));
            conn.close(1008, "Incompatible scanner protocol");
            return;
        }
        String pin = node.path("pin").asText("");
        if (!pairingPin.equals(pin)) {
            logger.warn("Rejected pairing from {} — wrong PIN", conn.getRemoteSocketAddress());
            send(conn, buildMessage("PAIR_REJECTED", m -> m.put("reason", "Invalid PIN")));
            conn.close(1008, "Invalid PIN");
            return;
        }

        String deviceId   = node.path("deviceId").asText("device-" + System.currentTimeMillis());
        String deviceName = node.path("deviceName").asText("Unknown Device");

        // ── Multi-device enforcement ──────────────────────────────────────────
        // Clean up any stale open socket for the same deviceId (e.g., app restart / reconnect)
        sessions.entrySet().stream()
                .filter(e -> e.getKey() != conn
                        && e.getValue().authenticated()
                        && deviceId.equals(e.getValue().deviceId()))
                .map(Map.Entry::getKey)
                .toList()
                .forEach(staleConn -> {
                    sessions.remove(staleConn);
                    try {
                        staleConn.close(1000, "Replaced by reconnecting device");
                    } catch (Exception ignored) {
                    }
                });

        long distinctOtherDevices = sessions.values().stream()
                .filter(s -> s.authenticated() && !s.deviceId().equals(deviceId))
                .map(ScannerSession::deviceId)
                .distinct()
                .count();

        if (distinctOtherDevices >= MAX_PAIRED_DEVICES) {
            logger.warn("Rejected pairing from '{}' ({}) — maximum {} devices already connected",
                    deviceName, conn.getRemoteSocketAddress(), MAX_PAIRED_DEVICES);
            send(conn, buildMessage("PAIR_REJECTED", m ->
                    m.put("reason", "Maximum paired devices (" + MAX_PAIRED_DEVICES
                            + ") reached. Disconnect a device from the POS terminal first.")));
            conn.close(1008, "Max devices reached");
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
            m.put("protocolVersion", Constants.SCANNER_PROTOCOL_VERSION);
            m.put("serverTime", Instant.now().toString());
            m.put("businessAssistantEnabled", businessAssistantEnabled());
            m.put("isPharmacy", com.saitech.pos.util.FeatureFlags.isPharmacy());
            m.put("plan", LicenseManager.getCurrentPlan().getDisplayName());
            m.put("userRole", finalUserRole);
            m.put("username", finalUsername);
            m.put("canViewReports", finalCanViewReports);
            m.put("canViewProfits", finalCanViewProfits);
            m.put("canViewPurchases", finalCanViewPurchases);
        }));
        // Do not delay the pairing acknowledgement on a database read. The
        // recovered draft is delivered asynchronously once the durable lookup
        // completes, while the phone can already finish its normal handshake.
        com.saitech.pos.util.AppExecutor.execute(() -> restoreLatestMobileProcurementDraft(conn, deviceId));
    }

    /**
     * Replays the active mobile procurement draft after a desktop restart or
     * server-side reconnect. The mobile client may have already removed the
     * upload from its offline queue when the first draft acknowledgement was
     * received, so pairing must restore the durable draft explicitly.
     */
    private void restoreLatestMobileProcurementDraft(WebSocket conn, String deviceId) {
        SmartProcurementDraftDAO.DraftSnapshot snapshot =
                smartProcurementDraftDAO.findLatestOpenForDevice(deviceId);
        if (snapshot == null || snapshot.payload() == null || snapshot.payload().isBlank()) return;
        try {
            InvoiceExtractedData invoice = MAPPER.readValue(snapshot.payload(), InvoiceExtractedData.class);
            mobileProcurementDrafts.put(snapshot.id(), invoice);
            if (snapshot.sourceStoragePath() != null) {
                mobileProcurementEvidencePaths.put(snapshot.id(), snapshot.sourceStoragePath());
            }
            send(conn, buildMessage("PROCUREMENT_DRAFT_READY", m -> {
                m.put("draftId", snapshot.id().toString());
                m.put("idempotent", true);
                m.put("recovered", true);
                m.set("invoice", MAPPER.valueToTree(invoice));
            }));
        } catch (Exception e) {
            logger.warn("Could not restore mobile procurement draft {} after pairing: {}",
                    snapshot.id(), e.getMessage());
        }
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
        Integer variantId = node.has("variantId") && node.path("variantId").asInt(0) > 0
                ? node.path("variantId").asInt()
                : null;
        if (barcode.isEmpty()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Barcode is empty")));
            return;
        }
        // When looseQty is set, the mobile is sending individual units not full packs
        if (looseQty > 0) {
            qty = 0; // 0 packs, N loose units
        }
        logger.info("Remote scan: barcode={}, batchNo={}, variantId={}, qty={}, looseQty={}, device={}", barcode, batchNo, variantId, qty, looseQty, session.deviceId());
        EventBus.publish(new RemoteScanEvent(barcode, qty, looseQty, session.deviceId(), batchNo.isEmpty() ? null : batchNo, variantId));
    }

    private void handleItemBarcodeInput(WebSocket conn, ScannerSession session, JsonNode node) {
        if (!ScannerManager.getInstance().isItemFormActive()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Open the Add Item form on the desktop before sending a barcode.")));
            return;
        }
        String barcode = node.path("barcode").asText("").trim();
        if (barcode.isEmpty()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Barcode is empty")));
            return;
        }
        EventBus.publish(new com.saitech.pos.event.RemoteBarcodeInputEvent(barcode, session.deviceId()));
        send(conn, buildMessage("ITEM_BARCODE_ACCEPTED", m -> m.put("barcode", barcode)));
    }

    private void handleProcurementBarcodeInput(WebSocket conn, ScannerSession session, JsonNode node) {
        String barcode = node.path("barcode").asText("").trim();
        if (barcode.isEmpty()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Barcode is required.")));
            return;
        }
        String role = currentUserRole();
        if (!com.saitech.pos.util.Permission.PURCHASE.isAllowedFor(role)) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "You do not have procurement permission.")));
            return;
        }
        EventBus.publish(new com.saitech.pos.event.ProcurementBarcodeInputEvent(barcode, session.deviceId()));
        send(conn, buildMessage("PROCUREMENT_BARCODE_ACCEPTED", m -> m.put("barcode", barcode)));
    }

    private boolean hasProcurementPermission() {
        return com.saitech.pos.util.Permission.PURCHASE.isAllowedFor(currentUserRole())
                && LicenseManager.hasFeature(LicenseFeature.CORE_POS);
    }

    private void handleMobileProcurementUpload(WebSocket conn, ScannerSession session, JsonNode node) {
        if (!hasProcurementPermission()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "You do not have procurement permission.")));
            return;
        }
        String requestId = node.path("requestId").asText("");
        if (requestId.isBlank()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "A procurement request id is required.")));
            return;
        }
        String requestKey = session.deviceId() + ":" + requestId;
        UUID existingDraftId = mobileProcurementRequestDrafts.get(requestKey);
        if (existingDraftId == null && !requestId.isBlank()) {
            SmartProcurementDraftDAO.DraftSnapshot snapshot = smartProcurementDraftDAO.findByRequestKey(requestKey);
            if (snapshot != null && !"DISCARDED".equals(snapshot.status())) {
                existingDraftId = snapshot.id();
                try {
                    InvoiceExtractedData recovered = MAPPER.readValue(snapshot.payload(), InvoiceExtractedData.class);
                    mobileProcurementDrafts.put(existingDraftId, recovered);
                    if (snapshot.sourceStoragePath() != null) {
                        mobileProcurementEvidencePaths.put(existingDraftId, snapshot.sourceStoragePath());
                    }
                    mobileProcurementRequestDrafts.put(requestKey, existingDraftId);
                } catch (Exception e) {
                    logger.warn("Could not rehydrate Smart Scan draft {}: {}", existingDraftId, e.getMessage());
                }
            }
        }
        if (existingDraftId != null) {
            UUID recoveredDraftId = existingDraftId;
            InvoiceExtractedData existingInvoice = mobileProcurementDrafts.get(recoveredDraftId);
            if (existingInvoice != null) {
                send(conn, buildMessage("PROCUREMENT_DRAFT_READY", m -> {
                    m.put("requestId", requestId);
                    m.put("draftId", recoveredDraftId.toString());
                    m.put("idempotent", true);
                    m.set("invoice", MAPPER.valueToTree(existingInvoice));
                }));
                return;
            }
        }
        String fileName = node.path("fileName").asText("invoice.jpg").replaceAll("[^A-Za-z0-9._-]", "_");
        String encoded = node.path("contentBase64").asText("");
        if (encoded.isBlank()) {
            send(conn, buildMessage("ERROR", m -> m.put("requestId", requestId).put("message", "Invoice content is required.")));
            return;
        }
        final byte[] content;
        try {
            content = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            send(conn, buildMessage("ERROR", m -> m.put("requestId", requestId).put("message", "Invalid invoice content.")));
            return;
        }
        if (content.length == 0 || content.length > MAX_MOBILE_PROCUREMENT_BYTES) {
            send(conn, buildMessage("ERROR", m -> m.put("requestId", requestId)
                    .put("message", "Invoice must be between 1 byte and 12 MB.")));
            return;
        }
        send(conn, buildMessage("PROCUREMENT_SCAN_STARTED", m -> m.put("requestId", requestId)));
        Object uploadLock = mobileProcurementUploadLocks.computeIfAbsent(requestKey, ignored -> new Object());
        com.saitech.pos.util.AppExecutor.execute(() -> {
            synchronized (uploadLock) {
                File tempFile = null;
                try {
                    // The first request may have completed while this task was
                    // waiting for the per-request lock. Rehydrate and return
                    // that durable draft instead of scanning/storing evidence a
                    // second time.
                    SmartProcurementDraftDAO.DraftSnapshot concurrentSnapshot =
                            smartProcurementDraftDAO.findByRequestKey(requestKey);
                    if (concurrentSnapshot != null && !"DISCARDED".equals(concurrentSnapshot.status())) {
                        InvoiceExtractedData concurrentInvoice = MAPPER.readValue(
                                concurrentSnapshot.payload(), InvoiceExtractedData.class);
                        mobileProcurementDrafts.put(concurrentSnapshot.id(), concurrentInvoice);
                        if (concurrentSnapshot.sourceStoragePath() != null) {
                            mobileProcurementEvidencePaths.put(concurrentSnapshot.id(), concurrentSnapshot.sourceStoragePath());
                        }
                        mobileProcurementRequestDrafts.put(requestKey, concurrentSnapshot.id());
                        send(conn, buildMessage("PROCUREMENT_DRAFT_READY", m -> {
                            m.put("requestId", requestId);
                            m.put("draftId", concurrentSnapshot.id().toString());
                            m.put("idempotent", true);
                            m.set("invoice", MAPPER.valueToTree(concurrentInvoice));
                        }));
                        return;
                    }

                    String suffix = fileName.toLowerCase().endsWith(".pdf") ? ".pdf" : ".jpg";
                    tempFile = Files.createTempFile("creda-mobile-procurement-", suffix).toFile();
                    Files.write(tempFile.toPath(), content);
                    InvoiceExtractedData invoice = new InvoiceScannerService().scanInvoice(tempFile);
                if (invoice == null) throw new IllegalStateException("No invoice data was extracted.");
                invoice.setFilePath(fileName);
                if (invoice.getMatchedVendorId() <= 0 && invoice.getVendorGstin() != null) {
                    com.saitech.pos.model.Vendor vendor = new VendorDAO().findByGstin(invoice.getVendorGstin());
                    if (vendor != null) {
                        invoice.setMatchedVendorId(vendor.getId());
                        invoice.setMatchedVendorName(vendor.getName());
                    }
                }
                if (invoice.getMatchedVendorId() <= 0 && invoice.getVendorName() != null && !invoice.getVendorName().isBlank()) {
                    List<com.saitech.pos.model.Vendor> vendorMatches = new VendorDAO().searchVendors(invoice.getVendorName(), 5);
                    if (vendorMatches.size() == 1) {
                        invoice.setMatchedVendorId(vendorMatches.get(0).getId());
                        invoice.setMatchedVendorName(vendorMatches.get(0).getName());
                    }
                }
                new ProductResolutionService().resolveItems(invoice.getItems());
                UUID draftId = UUID.randomUUID();
                Path evidencePath = SmartProcurementEvidenceService.store(draftId, suffix, content);
                mobileProcurementDrafts.put(draftId, invoice);
                mobileProcurementEvidencePaths.put(draftId, evidencePath.toString());
                mobileProcurementRequestDrafts.put(requestKey, draftId);
                smartProcurementDraftDAO.save(draftId, "REVIEW", fileName, evidencePath.toString(),
                        invoice.getSourceDocumentHash(), requestKey, MAPPER.writeValueAsString(invoice));
                send(conn, buildMessage("PROCUREMENT_DRAFT_READY", m -> {
                    m.put("requestId", requestId);
                    m.put("draftId", draftId.toString());
                    m.set("invoice", MAPPER.valueToTree(invoice));
                }));
                } catch (Exception e) {
                    logger.warn("Mobile procurement upload failed for {}: {}", fileName, e.getMessage());
                    send(conn, buildMessage("ERROR", m -> m.put("requestId", requestId)
                            .put("message", e.getMessage() == null ? "Invoice scan failed." : e.getMessage())));
                } finally {
                    if (tempFile != null && tempFile.exists() && !tempFile.delete()) {
                        logger.debug("Could not delete mobile procurement temp file {}", tempFile);
                    }
                    mobileProcurementUploadLocks.remove(requestKey, uploadLock);
                }
            }
        });
    }

    private void handleMobileProcurementLineUpdate(WebSocket conn, ScannerSession session, JsonNode node) {
        if (!hasProcurementPermission()) return;
        try {
            UUID draftId = UUID.fromString(node.path("draftId").asText());
            InvoiceExtractedData invoice = loadMobileProcurementDraft(draftId, session);
            int lineIndex = node.path("lineIndex").asInt(-1);
            JsonNode lineNode = node.get("line");
            if (invoice == null || lineIndex < 0 || lineIndex >= invoice.getItems().size() || lineNode == null) {
                send(conn, buildMessage("ERROR", m -> m.put("message", "Procurement draft or line not found.")));
                return;
            }
            InvoiceLineItem line = invoice.getItems().get(lineIndex);
            JsonNode before = MAPPER.valueToTree(line);
            MAPPER.readerForUpdating(line).readValue(lineNode);
            java.util.Iterator<String> changedFields = lineNode.fieldNames();
            java.util.Map<String, String> provenance = line.getFieldProvenance() == null
                    ? new java.util.HashMap<>() : new java.util.HashMap<>(line.getFieldProvenance());
            while (changedFields.hasNext()) {
                String field = changedFields.next();
                if (!before.path(field).equals(lineNode.path(field))) provenance.put(field, "USER");
            }
            line.setUserEdited(true);
            line.setFieldProvenance(provenance);
            smartProcurementDraftDAO.save(draftId, "REVIEW", invoice.getFilePath(),
                    mobileProcurementEvidencePaths.get(draftId), invoice.getSourceDocumentHash(),
                    MAPPER.writeValueAsString(invoice));
            send(conn, buildMessage("PROCUREMENT_DRAFT_UPDATED", m -> {
                m.put("draftId", draftId.toString());
                m.put("lineIndex", lineIndex);
                m.set("line", MAPPER.valueToTree(line));
            }));
        } catch (Exception e) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Invalid procurement line update.")));
        }
    }

    private void handleMobileProcurementHeaderUpdate(WebSocket conn, ScannerSession session, JsonNode node) {
        if (!hasProcurementPermission()) return;
        try {
            UUID draftId = UUID.fromString(node.path("draftId").asText());
            InvoiceExtractedData invoice = loadMobileProcurementDraft(draftId, session);
            String invoiceNumber = node.path("invoiceNumber").asText("").trim();
            if (invoice == null || invoiceNumber.isBlank() || invoiceNumber.length() > 120) {
                send(conn, buildMessage("ERROR", m -> m.put("message", "A valid vendor invoice number is required.")));
                return;
            }
            invoice.setInvoiceNumber(invoiceNumber);
            smartProcurementDraftDAO.save(draftId, "REVIEW", invoice.getFilePath(),
                    mobileProcurementEvidencePaths.get(draftId), invoice.getSourceDocumentHash(),
                    MAPPER.writeValueAsString(invoice));
            send(conn, buildMessage("PROCUREMENT_DRAFT_UPDATED", m -> {
                m.put("draftId", draftId.toString());
                m.put("invoiceNumber", invoiceNumber);
            }));
        } catch (Exception e) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Invoice number could not be saved.")));
        }
    }

    private void handleMobileProcurementCreateItem(WebSocket conn, ScannerSession session, JsonNode node) {
        if (!com.saitech.pos.util.Permission.MASTER_DATA_EDIT.isAllowedFor(currentUserRole())) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Master-data permission is required to create an item.")));
            return;
        }
        String draftId = node.path("draftId").asText("").trim();
        String lineIndex = node.path("lineIndex").asText("").trim();
        String lockKey = draftId + ":" + lineIndex;
        Object lock = mobileProcurementItemCreationLocks.computeIfAbsent(lockKey, ignored -> new Object());
        synchronized (lock) {
            try {
                handleMobileProcurementCreateItemInternal(conn, session, node);
            } finally {
                mobileProcurementItemCreationLocks.remove(lockKey, lock);
            }
        }
    }

    private void handleMobileProcurementCreateItemInternal(WebSocket conn, ScannerSession session, JsonNode node) {
        try {
            UUID draftId = UUID.fromString(node.path("draftId").asText());
            InvoiceExtractedData invoice = loadMobileProcurementDraft(draftId, session);
            int lineIndex = node.path("lineIndex").asInt(-1);
            if (invoice == null || lineIndex < 0 || lineIndex >= invoice.getItems().size()) throw new IllegalArgumentException();
            InvoiceLineItem line = invoice.getItems().get(lineIndex);
            if (line.getItemName() == null || line.getItemName().isBlank()) throw new IllegalArgumentException("Item name is required.");
            boolean hasVariantAttributes = hasText(line.getStyleCode())
                    || hasText(line.getSize())
                    || hasText(line.getColor());
            if (line.getMatchedItemId() > 0 && (!hasVariantAttributes || line.getMatchedVariantId() > 0)) {
                int existingItemId = line.getMatchedItemId();
                int existingVariantId = line.getMatchedVariantId();
                send(conn, buildMessage("PROCUREMENT_ITEM_CREATED", m -> {
                    m.put("draftId", draftId.toString());
                    m.put("lineIndex", lineIndex);
                    m.put("itemId", existingItemId);
                    if (existingVariantId > 0) m.put("variantId", existingVariantId);
                    m.put("itemName", line.getMatchedItemName() == null ? line.getItemName() : line.getMatchedItemName());
                    m.put("idempotent", true);
                }));
                return;
            }
            if (com.saitech.pos.util.FeatureFlags.isPharmacy()
                    && (line.getMrp() == null || line.getMrp().compareTo(BigDecimal.ZERO) <= 0)) {
                throw new IllegalArgumentException("A positive MRP is required for a new pharmacy item.");
            }
            if (com.saitech.pos.util.FeatureFlags.isPharmacy()
                    && (line.getManufacturerName() == null || line.getManufacturerName().isBlank()
                    || line.getHsnCode() == null || line.getHsnCode().isBlank()
                    || line.getTaxPercent() == null || line.getTaxPercent().compareTo(BigDecimal.ZERO) <= 0)) {
                throw new IllegalArgumentException("Manufacturer, HSN, and GST must be verified before creating a pharmacy item.");
            }
            Item item = new Item();
            item.setName(line.getItemName().trim().toUpperCase());
            item.setBarcode(hasVariantAttributes ? null : line.getBarcode());
            item.setGenericName(line.getGenericName());
            item.setHsnCode(line.getHsnCode());
            item.setManufacturerName(line.getManufacturerName());
            item.setNetContent(line.getNetContent());
            item.setPrescriptionRequired(line.isPrescriptionRequired());
            item.setMrp(line.getMrp() == null ? BigDecimal.ZERO : line.getMrp());
            item.setPurchaseRate(line.getPurchaseRate() == null ? BigDecimal.ZERO : line.getPurchaseRate());
            item.setSellingRate(line.getSellingRate() != null && line.getSellingRate().compareTo(BigDecimal.ZERO) > 0
                    ? line.getSellingRate() : item.getMrp());
            item.setWholesaleRate(line.getWholesaleRate() != null ? line.getWholesaleRate() : item.getSellingRate());
            item.setTaxPercentage(line.getTaxPercent() == null ? BigDecimal.ZERO : line.getTaxPercent());
            if (line.getManufacturerName() != null && !line.getManufacturerName().isBlank()) {
                com.saitech.pos.dao.ManufacturerDAO manufacturerDAO = new com.saitech.pos.dao.ManufacturerDAO();
                com.saitech.pos.model.Manufacturer manufacturer = manufacturerDAO.findByName(line.getManufacturerName().trim().toUpperCase());
                if (manufacturer == null) {
                    manufacturer = new com.saitech.pos.model.Manufacturer();
                    manufacturer.setName(line.getManufacturerName().trim().toUpperCase());
                    manufacturerDAO.save(manufacturer);
                    manufacturer = manufacturerDAO.findByName(line.getManufacturerName().trim().toUpperCase());
                }
                if (manufacturer != null) item.setManufacturerId(manufacturer.getId());
            }
            com.saitech.pos.model.Tax tax = new com.saitech.pos.dao.TaxDAO().getAll().stream()
                    .filter(t -> t.getPercentage() != null && line.getTaxPercent() != null
                            && t.getPercentage().compareTo(line.getTaxPercent()) == 0)
                    .findFirst().orElse(null);
            if (tax != null) item.setTaxId(tax.getId());
            com.saitech.pos.dao.UnitDAO unitDAO = new com.saitech.pos.dao.UnitDAO();
            unitDAO.ensureDefaultUnits();
            com.saitech.pos.model.Unit unit = unitDAO.findByCodeOrSymbolOrName(line.getUom(), line.getUom(), line.getUom());
            if (unit != null) {
                item.setUnitId(unit.getId());
                item.setUnitCode(unit.getUnitCode());
            }
            item.setPackSize(line.getPackSize() != null && line.getPackSize().compareTo(BigDecimal.ZERO) > 0 ? line.getPackSize() : BigDecimal.ONE);
            item.setRatio(item.getPackSize());
            item.setStyleCode(line.getStyleCode());
            item.setActive(true);
            if (!new ItemDAO().saveItem(item)) throw new IllegalStateException("Could not create inventory item.");
            if (hasVariantAttributes) {
                com.saitech.pos.model.ItemVariant variant = new com.saitech.pos.model.ItemVariant();
                variant.setItemId(item.getId());
                variant.setSku(line.getStyleCode());
                variant.setColor(line.getColor());
                variant.setSize(line.getSize());
                variant.setVariantName(buildVariantName(line));
                variant.setBarcode(line.getBarcode());
                variant.setMrp(line.getMrp() == null ? BigDecimal.ZERO : line.getMrp());
                variant.setSellingRate(item.getSellingRate());
                variant.setPurchaseRate(item.getPurchaseRate());
                variant.setWholesaleRate(item.getWholesaleRate());
                variant.setCurrentStock(0);
                variant.setActive(true);
                if (!new com.saitech.pos.dao.ItemVariantDAO().saveVariant(variant) || variant.getId() == null) {
                    throw new IllegalStateException("Could not create the apparel variant.");
                }
                line.setMatchedVariantId(variant.getId());
                line.setMatchedVariantName(variant.getVariantName());
            }
            line.setMatchedItemId(item.getId());
            line.setMatchedItemName(item.getName());
            line.setStatus("MATCHED");
            smartProcurementDraftDAO.save(draftId, "REVIEW", invoice.getFilePath(),
                    mobileProcurementEvidencePaths.get(draftId), invoice.getSourceDocumentHash(),
                    MAPPER.writeValueAsString(invoice));
            send(conn, buildMessage("PROCUREMENT_ITEM_CREATED", m -> {
                m.put("draftId", draftId.toString());
                m.put("lineIndex", lineIndex);
                m.put("itemId", item.getId());
                m.put("itemName", item.getName());
            }));
        } catch (Exception e) {
            send(conn, buildMessage("ERROR", m -> m.put("message", e.getMessage() == null ? "Could not create item." : e.getMessage())));
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String buildVariantName(InvoiceLineItem line) {
        StringBuilder name = new StringBuilder();
        if (hasText(line.getStyleCode())) name.append(line.getStyleCode().trim());
        if (hasText(line.getSize())) {
            if (name.length() > 0) name.append(" / ");
            name.append(line.getSize().trim());
        }
        if (hasText(line.getColor())) {
            if (name.length() > 0) name.append(" / ");
            name.append(line.getColor().trim());
        }
        return name.length() == 0 ? line.getItemName().trim() : name.toString();
    }

    private void handleMobileProcurementCancel(WebSocket conn, ScannerSession session, JsonNode node) {
        if (!hasProcurementPermission()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "You do not have procurement permission.")));
            return;
        }
        try {
            UUID draftId = UUID.fromString(node.path("draftId").asText());
            if (loadMobileProcurementDraft(draftId, session) == null) {
                send(conn, buildMessage("ERROR", m -> m.put("message", "Procurement draft not found for this device.")));
                return;
            }
            mobileProcurementDrafts.remove(draftId);
            mobileProcurementEvidencePaths.remove(draftId);
            smartProcurementDraftDAO.updateStatus(draftId, "DISCARDED");
            send(conn, buildMessage("PROCUREMENT_CANCELLED", m -> m.put("draftId", draftId.toString())));
        } catch (Exception e) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Invalid procurement draft.")));
        }
    }

    private void handleMobileProcurementCommit(WebSocket conn, ScannerSession session, JsonNode node) {
        UUID draftId;
        try {
            draftId = UUID.fromString(node.path("draftId").asText());
        } catch (Exception e) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Invalid procurement draft.")));
            return;
        }
        Object lock = mobileProcurementCommitLocks.computeIfAbsent(draftId, ignored -> new Object());
        synchronized (lock) {
            handleMobileProcurementCommitInternal(conn, session, node);
        }
    }

    private void handleMobileProcurementCommitInternal(WebSocket conn, ScannerSession session, JsonNode node) {
        if (!hasProcurementPermission()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "You do not have procurement permission.")));
            return;
        }
        UUID draftId;
        try {
            draftId = UUID.fromString(node.path("draftId").asText());
        } catch (Exception e) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Invalid procurement draft.")));
            return;
        }
        if (mobileCommittedProcurementDrafts.contains(draftId)) {
            send(conn, buildMessage("PROCUREMENT_COMMITTED", m -> m.put("draftId", draftId.toString()).put("idempotent", true)));
            return;
        }
        SmartProcurementDraftDAO.DraftSnapshot durableSnapshot = smartProcurementDraftDAO.find(draftId);
        if (durableSnapshot != null && "COMMITTED".equals(durableSnapshot.status())) {
            int purchaseId = 0;
            try {
                InvoiceExtractedData committed = MAPPER.readValue(durableSnapshot.payload(), InvoiceExtractedData.class);
                purchaseId = committed.getCommittedPurchaseId();
            } catch (Exception ignored) {
                // The durable status is sufficient to prevent duplicate stock.
            }
            int committedPurchaseId = purchaseId;
            send(conn, buildMessage("PROCUREMENT_COMMITTED", m -> {
                m.put("draftId", draftId.toString());
                if (committedPurchaseId > 0) m.put("purchaseId", committedPurchaseId);
                m.put("idempotent", true);
            }));
            return;
        }
        InvoiceExtractedData invoice = loadMobileProcurementDraft(draftId, session);
        if (invoice == null || invoice.getMatchedVendorId() <= 0) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Select or match a vendor before committing procurement.")));
            return;
        }
        if (invoice.getInvoiceNumber() == null || invoice.getInvoiceNumber().isBlank()) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Vendor invoice number is required before committing procurement.")));
            return;
        }
        try {
            com.saitech.pos.dao.PurchaseDAO purchaseDAO = new com.saitech.pos.dao.PurchaseDAO();
            int existingPurchaseId = purchaseDAO.findIdByVendorInvoiceNo(
                    invoice.getInvoiceNumber(), invoice.getMatchedVendorId());
            if (existingPurchaseId > 0) {
                markMobileProcurementCommitted(draftId, invoice, existingPurchaseId);
                send(conn, buildMessage("PROCUREMENT_COMMITTED", m -> {
                    m.put("draftId", draftId.toString());
                    m.put("purchaseId", existingPurchaseId);
                    m.put("idempotent", true);
                }));
                return;
            }
            PurchaseInvoice purchase = buildMobilePurchaseInvoice(invoice);
            int purchaseId = purchaseDAO.savePurchase(purchase);
            if (purchaseId <= 0) throw new IllegalStateException("Purchase could not be committed.");
            markMobileProcurementCommitted(draftId, invoice, purchaseId);
            send(conn, buildMessage("PROCUREMENT_COMMITTED", m -> {
                m.put("draftId", draftId.toString());
                m.put("purchaseId", purchaseId);
                m.put("idempotent", false);
            }));
        } catch (Exception e) {
            int recoveredPurchaseId = new com.saitech.pos.dao.PurchaseDAO().findIdByVendorInvoiceNo(
                    invoice.getInvoiceNumber(), invoice.getMatchedVendorId());
            if (recoveredPurchaseId > 0) {
                markMobileProcurementCommitted(draftId, invoice, recoveredPurchaseId);
                send(conn, buildMessage("PROCUREMENT_COMMITTED", m -> {
                    m.put("draftId", draftId.toString());
                    m.put("purchaseId", recoveredPurchaseId);
                    m.put("idempotent", true);
                }));
                return;
            }
            logger.warn("Mobile procurement commit failed for {}: {}", draftId, e.getMessage());
            send(conn, buildMessage("ERROR", m -> m.put("draftId", draftId.toString())
                    .put("message", e.getMessage() == null ? "Procurement commit failed." : e.getMessage())));
        }
    }

    private void markMobileProcurementCommitted(UUID draftId, InvoiceExtractedData invoice, int purchaseId) {
        invoice.setCommittedPurchaseId(purchaseId);
        try {
            smartProcurementDraftDAO.save(draftId, "COMMITTED", invoice.getFilePath(),
                    mobileProcurementEvidencePaths.get(draftId), invoice.getSourceDocumentHash(),
                    MAPPER.writeValueAsString(invoice));
            // The in-memory fast path is only safe after the durable state has
            // been written. Otherwise a persistence failure could make a
            // retry look committed even though the draft is still recoverable.
            mobileCommittedProcurementDrafts.add(draftId);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not persist committed procurement draft", e);
        }
    }

    private void handleMobileProcurementVendorSearch(WebSocket conn, ScannerSession session, JsonNode node) {
        if (!hasProcurementPermission()) return;
        String query = node.path("query").asText("").trim();
        if (query.length() < 2) return;
        List<com.saitech.pos.model.Vendor> vendors = new VendorDAO().searchVendors(query, 10);
        send(conn, buildMessage("PROCUREMENT_VENDOR_RESULTS", m -> {
            m.put("requestId", node.path("requestId").asText(""));
            ArrayNode result = m.putArray("vendors");
            for (com.saitech.pos.model.Vendor vendor : vendors) {
                ObjectNode item = result.addObject();
                item.put("id", vendor.getId());
                item.put("name", vendor.getName());
                item.put("gstNo", vendor.getGstNo() == null ? "" : vendor.getGstNo());
            }
        }));
    }

    private void handleMobileProcurementSetVendor(WebSocket conn, ScannerSession session, JsonNode node) {
        if (!hasProcurementPermission()) return;
        try {
            UUID draftId = UUID.fromString(node.path("draftId").asText());
            InvoiceExtractedData invoice = loadMobileProcurementDraft(draftId, session);
            int vendorId = node.path("vendorId").asInt(0);
            com.saitech.pos.model.Vendor vendor = new VendorDAO().getVendorById(vendorId);
            if (invoice == null || vendor == null) throw new IllegalArgumentException();
            invoice.setMatchedVendorId(vendor.getId());
            invoice.setMatchedVendorName(vendor.getName());
            smartProcurementDraftDAO.save(draftId, "REVIEW", invoice.getFilePath(),
                    mobileProcurementEvidencePaths.get(draftId), invoice.getSourceDocumentHash(),
                    MAPPER.writeValueAsString(invoice));
            send(conn, buildMessage("PROCUREMENT_VENDOR_SET", m -> {
                m.put("draftId", draftId.toString());
                m.put("vendorId", vendor.getId());
                m.put("vendorName", vendor.getName());
            }));
        } catch (Exception e) {
            send(conn, buildMessage("ERROR", m -> m.put("message", "Vendor could not be selected.")));
        }
    }

    private PurchaseInvoice buildMobilePurchaseInvoice(InvoiceExtractedData invoice) {
        if (invoice.getItems() == null || invoice.getItems().isEmpty()) throw new IllegalArgumentException("Invoice has no line items.");
        com.saitech.pos.model.Vendor vendor = new VendorDAO().getVendorById(invoice.getMatchedVendorId());
        if (vendor == null) throw new IllegalArgumentException("Selected vendor was not found.");
        CompanySettings settings = CompanySettingsDAO.getCachedSettings();
        String companyState = settings != null && settings.getStateCode() != null ? settings.getStateCode() : "";
        boolean interstate = vendor.getStateCode() != null && !vendor.getStateCode().equals(companyState);
        List<PurchaseItem> purchaseItems = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal taxTotal = BigDecimal.ZERO;
        for (InvoiceLineItem line : invoice.getItems()) {
            if (line.getMatchedItemId() <= 0) throw new IllegalArgumentException("Link or create every invoice item before committing.");
            BigDecimal decimalQuantity = line.getEffectiveDecimalQuantity();
            if (decimalQuantity == null || decimalQuantity.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("Quantity must be positive for " + line.getItemName());
            }
            BigDecimal rate = line.getPurchaseRate() != null && line.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0
                    ? line.getPurchaseRate() : line.getPtr();
            if (rate == null || rate.compareTo(BigDecimal.ZERO) <= 0) throw new IllegalArgumentException("Purchase rate is required for " + line.getItemName());
            if (com.saitech.pos.util.Capabilities.requiresBatchTracking() && (line.getBatchNo() == null || line.getBatchNo().isBlank())) {
                throw new IllegalArgumentException("Batch number is required for " + line.getItemName());
            }
            LocalDate expiry = parseMobileExpiry(line.getExpiryDate());
            if (com.saitech.pos.util.Capabilities.requiresExpiryTracking() && expiry == null) {
                throw new IllegalArgumentException("Valid expiry is required for " + line.getItemName());
            }
            BigDecimal taxable = rate.multiply(decimalQuantity);
            BigDecimal taxPercent = line.getTaxPercent() == null ? BigDecimal.ZERO : line.getTaxPercent();
            BigDecimal tax = taxable.multiply(taxPercent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            PurchaseItem item = new PurchaseItem();
            item.setItemId(line.getMatchedItemId());
            item.setVariantId(line.getMatchedVariantId() > 0 ? line.getMatchedVariantId() : null);
            item.setItemName(line.getMatchedItemName() == null ? line.getItemName() : line.getMatchedItemName());
            item.setFreeQuantity(line.getFreeQuantity());
            item.setBatchNo(line.getBatchNo());
            item.setExpiryDate(expiry);
            BigDecimal configuredPackSize = line.getPackSize() != null && line.getPackSize().compareTo(BigDecimal.ZERO) > 0
                    ? line.getPackSize() : BigDecimal.ONE;
            BigDecimal stockMultiplier = com.saitech.pos.util.PharmacyQuantityUtil.effectiveStockMultiplier(
                    configuredPackSize, BigDecimal.ONE, line.getNetContent(), line.getUom());
            int quantity;
            int looseQuantity;
            if (com.saitech.pos.util.PharmacyQuantityUtil.isDecimalUom(line.getUom())
                    && stockMultiplier.compareTo(BigDecimal.ONE) > 0) {
                BigDecimal baseUnits = decimalQuantity.multiply(stockMultiplier)
                        .setScale(0, RoundingMode.HALF_UP);
                BigDecimal[] split = baseUnits.divideAndRemainder(stockMultiplier);
                quantity = split[0].intValueExact();
                looseQuantity = split[1].intValueExact();
            } else {
                quantity = decimalQuantity.setScale(0, RoundingMode.HALF_UP).intValue();
                if (quantity <= 0) quantity = 1;
                looseQuantity = 0;
            }
            item.setQuantity(quantity);
            item.setPackSize(stockMultiplier);
            item.setUnitRatio(stockMultiplier);
            item.setLooseQuantity(looseQuantity);
            item.setNetContent(line.getNetContent());
            BigDecimal stockQuantity = decimalQuantity.add(BigDecimal.valueOf(Math.max(0, line.getFreeQuantity())));
            item.setNetQuantityUnits(stockMultiplier.multiply(stockQuantity).setScale(4, RoundingMode.HALF_UP));
            item.setPtr(line.getPtr() == null ? rate : line.getPtr());
            item.setPurchaseRate(rate);
            item.setMrp(line.getMrp() == null ? BigDecimal.ZERO : line.getMrp());
            item.setSellingRate(line.getSellingRate());
            item.setWholesaleRate(line.getWholesaleRate());
            item.setDiscountPercent(line.getDiscountPercent());
            item.setTaxPercent(taxPercent);
            item.setHsnCode(line.getHsnCode());
            item.setGenericName(line.getGenericName());
            item.setInterstate(interstate);
            item.setTaxAmount(tax);
            item.setCgstAmount(interstate ? BigDecimal.ZERO : tax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP));
            item.setSgstAmount(interstate ? BigDecimal.ZERO : tax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP));
            item.setIgstAmount(interstate ? tax : BigDecimal.ZERO);
            item.setNetAmount(taxable.add(tax));
            item.setLandedCost(rate);
            purchaseItems.add(item);
            subtotal = subtotal.add(taxable);
            taxTotal = taxTotal.add(tax);
        }
        PurchaseInvoice purchase = new PurchaseInvoice();
        purchase.setInvoiceNo(invoice.getInvoiceNumber());
        purchase.setVendorInvoiceNo(invoice.getInvoiceNumber());
        purchase.setVendorId(invoice.getMatchedVendorId());
        purchase.setVendorName(vendor.getName());
        purchase.setInvoiceDate(parseMobileInvoiceDate(invoice.getInvoiceDate()));
        purchase.setItems(purchaseItems);
        purchase.setTotalAmount(subtotal);
        purchase.setTaxAmount(invoice.getTaxAmount() != null && invoice.getTaxAmount().compareTo(BigDecimal.ZERO) > 0 ? invoice.getTaxAmount() : taxTotal);
        purchase.setNetAmount(invoice.getGrandTotal() != null && invoice.getGrandTotal().compareTo(BigDecimal.ZERO) > 0
                ? invoice.getGrandTotal() : subtotal.add(purchase.getTaxAmount()));
        purchase.setOtherCharges(invoice.getOtherCharges());
        purchase.setOtherChargesReason(invoice.getOtherChargesReason());
        purchase.setPaymentMode(invoice.getPaymentMode());
        purchase.setPaymentStatus(invoice.getPaymentStatus());
        purchase.setPaidAmount("Paid".equalsIgnoreCase(invoice.getPaymentStatus()) ? purchase.getNetAmount() : BigDecimal.ZERO);
        purchase.setBalanceAmount(purchase.getNetAmount().subtract(purchase.getPaidAmount()));
        return purchase;
    }

    private InvoiceExtractedData loadMobileProcurementDraft(UUID draftId, ScannerSession session) {
        if (session == null || !session.authenticated()) return null;
        InvoiceExtractedData invoice = mobileProcurementDrafts.get(draftId);
        SmartProcurementDraftDAO.DraftSnapshot snapshot =
                smartProcurementDraftDAO.findForDevice(draftId, session.deviceId());
        if (snapshot == null || "DISCARDED".equals(snapshot.status())) return null;
        if (invoice != null) return invoice;
        try {
            invoice = MAPPER.readValue(snapshot.payload(), InvoiceExtractedData.class);
            mobileProcurementDrafts.put(draftId, invoice);
            if (snapshot.sourceStoragePath() != null) {
                mobileProcurementEvidencePaths.put(draftId, snapshot.sourceStoragePath());
            }
            return invoice;
        } catch (Exception e) {
            logger.warn("Could not rehydrate Smart Scan draft {}: {}", draftId, e.getMessage());
            return null;
        }
    }

    private LocalDate parseMobileInvoiceDate(String value) {
        if (value == null || value.isBlank()) return LocalDate.now();
        try { return LocalDate.parse(value); } catch (DateTimeParseException ignored) {}
        try { return LocalDate.parse(value, DateTimeFormatter.ofPattern("dd/MM/yyyy")); } catch (DateTimeParseException ignored) {}
        return LocalDate.now();
    }

    private LocalDate parseMobileExpiry(String value) {
        if (value == null || value.isBlank()) return null;
        try { return LocalDate.parse(value); } catch (DateTimeParseException ignored) {}
        try { return YearMonth.parse(value, DateTimeFormatter.ofPattern("MM/yy")).atEndOfMonth(); } catch (DateTimeParseException ignored) {}
        try { return YearMonth.parse(value, DateTimeFormatter.ofPattern("MM/yyyy")).atEndOfMonth(); } catch (DateTimeParseException ignored) {}
        return null;
    }

    private String currentUserRole() {
        com.saitech.pos.model.User user = com.saitech.pos.util.SessionManager.getCurrentUser();
        return user != null && user.getRole() != null ? user.getRole().trim().toUpperCase() : "CASHIER";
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

    private void handleUpdateAllDiscounts(ScannerSession session, JsonNode node) {
        double discount = node.path("discountPercent").asDouble(0.0);
        logger.info("Remote update all discounts: discount={}%, device={}", discount, session.deviceId());
        EventBus.publish(new com.saitech.pos.event.UpdateAllDiscountsEvent(
                java.math.BigDecimal.valueOf(discount), session.deviceId()));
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

    private void handleSaveQuotation(ScannerSession session, JsonNode node) {
        String quotationType = node.path("quotationType").asText("QUOTATION");
        String customerPhone = node.has("customerPhone") ? node.path("customerPhone").asText() : "";
        String customerName = node.has("customerName") ? node.path("customerName").asText() : "";
        String customerGstin = node.has("customerGstin") ? node.path("customerGstin").asText() : "";
        String notes = node.has("notes") ? node.path("notes").asText() : "";

        logger.info("Remote quotation requested: device={}, type={}, customerPhone={}, customerName={}",
                session.deviceId(), quotationType, customerPhone, customerName);
        EventBus.publish(new SaveQuotationRequestEvent(session.deviceId(), quotationType, customerPhone, customerName, customerGstin, notes));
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
                            int variantId = itemNode.path("variantId").asInt(0);
                            if (variantId > 0) {
                                aoi.setVariantId(variantId);
                            }
                            String variantName = itemNode.path("variantName").asText("").trim();
                            if (!variantName.isEmpty()) {
                                aoi.setVariantName(variantName);
                            }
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
                    String emptyMsg = com.saitech.pos.util.FeatureFlags.isPharmacy()
                            ? "No valid medicines found for advance order."
                            : "No valid items found for advance order.";
                    broadcast(buildMessage("ERROR", m -> m.put("message", emptyMsg)));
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
                String defaultBizName = com.saitech.pos.util.FeatureFlags.isPharmacy()
                        ? "CredaRX Pharmacy"
                        : "CredaRetail Store";
                String businessName = cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()
                        ? cs.getPharmacyName() : defaultBizName;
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
     * Sends a JSON string to all open authenticated sockets belonging to {@code deviceId}.
     */
    public void sendToDevice(String deviceId, String json) {
        if (deviceId == null || deviceId.isBlank()) {
            return;
        }
        sessions.forEach((conn, session) -> {
            if (session.authenticated() && deviceId.equals(session.deviceId())) {
                send(conn, json);
            }
        });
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
     * Hybrid routing rule:
     * <ul>
     *   <li>Use 1:1 live mirror on desktop POS only when POS Billing is active,
     *       at most 1 device is connected, and the device does not already have
     *       an active headless cart in {@link RemoteBillingSessionService}.</li>
     *   <li>Otherwise route to isolated per-device headless sessions.</li>
     * </ul>
     */
    public boolean shouldUseDesktopLiveMirror(String deviceId) {
        return shouldUseDesktopLiveMirror(
                ScannerManager.getInstance().isBillingScreenActive(),
                getConnectedDeviceCount(),
                RemoteBillingSessionService.getInstance().hasActiveCart(deviceId));
    }

    public static boolean shouldUseDesktopLiveMirror(boolean billingScreenActive,
                                                     long connectedDeviceCount,
                                                     boolean hasActiveHeadlessCart) {
        return billingScreenActive && connectedDeviceCount <= 1 && !hasActiveHeadlessCart;
    }

    /**
     * Returns the number of currently authenticated scanner devices.
     */
    public long getConnectedDeviceCount() {
        return sessions.values().stream()
                .filter(ScannerSession::authenticated)
                .map(ScannerSession::deviceId)
                .distinct()
                .count();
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
        RemoteBillingSessionService.getInstance().clearSession(deviceId);
        sessions.entrySet().stream()
                .filter(e -> e.getValue().authenticated() && deviceId.equals(e.getValue().deviceId()))
                .map(Map.Entry::getKey)
                .forEach(conn -> {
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
            root.put("isPharmacy", com.saitech.pos.util.FeatureFlags.isPharmacy());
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

    /**
     * Broadcasts a QUOTATION_SAVED message to all connected devices after a quotation is saved.
     */
    public void broadcastQuotationSaved(String quotationNo, String quotationType, double grandTotal,
                                        String receiptText, String pdfBase64,
                                        String customerName, String customerPhone, String whatsappMessage) {
        broadcast(buildMessage("QUOTATION_SAVED", m -> {
            m.put("quotationNo", quotationNo);
            m.put("quotationType", quotationType);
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
                        n.put("sellingRate", item.getSellingRate() != null ? item.getSellingRate().toPlainString() : "0");
                        n.put("wholesaleRate", item.getWholesaleRate() != null ? item.getWholesaleRate().toPlainString() : null);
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

    /**
     * Broadcasts a CUSTOMER_SELECTED message to all connected mobile devices.
     * Mobile uses this to display the customer's name, type (RETAIL/WHOLESALE) and
     * switch prices to wholesale_rate automatically when isWholesale=true.
     *
     * @param customerId   database ID of the selected customer (0 = walk-in / cleared)
     * @param customerName display name
     * @param customerType "RETAIL" | "WHOLESALE" | "" (walk-in)
     * @param isWholesale  convenience flag: true when customer_type == WHOLESALE
     */
    public void broadcastCustomerSelected(int customerId, String customerName,
                                          String customerType, boolean isWholesale) {
        broadcast(buildMessage("CUSTOMER_SELECTED", m -> {
            m.put("customerId", customerId);
            m.put("customerName", customerName != null ? customerName : "Walk-in");
            m.put("customerType", customerType != null ? customerType : "");
            m.put("isWholesale", isWholesale);
        }));
        logger.info("Broadcast CUSTOMER_SELECTED: id={}, name={}, type={}, wholesale={}",
                customerId, customerName, customerType, isWholesale);
    }
}
