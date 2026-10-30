package com.saitech.pos.service;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.model.LicenseFeature;
import com.saitech.pos.util.LicenseManager;
import com.saitech.pos.util.TenantContext;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Offline-first, deterministic business assistant. It deliberately does not
 * generate SQL from user text: every intent maps to a reviewed query.
 */
public final class BusinessChatService {
    private static final NumberFormat INR = NumberFormat.getCurrencyInstance(new Locale("en", "IN"));
    private static final Pattern PRODUCT_QUERY = Pattern.compile("(?i)(?:stock|stok|inventory|ache|ase|available|availability|paracetamol|medicine|item|product|mrp|rate|price|cost|dam|daam|kimat|keemat|quantity|kitna|kitne|locate|kothay|kothai)");
    private static final Pattern CUSTOMER_QUERY = Pattern.compile("(?:customer|grahak|client|buyer|udhar|baki|paona)");

    public ChatResponse answer(String rawQuestion) {
        if (!LicenseManager.hasFeature(LicenseFeature.BUSINESS_ASSISTANT)) {
            return new ChatResponse("Business Assistant is not available for the current license.",
                    "license_required", false);
        }
        return answer(rawQuestion, false);
    }

    private ChatResponse answer(String rawQuestion, boolean canonicalAttempted) {
        if (containsNonLatinLetter(rawQuestion)) {
            return new ChatResponse("Please type using English letters only. For example: 'ajker bikri koto', 'aaj ka sale', or 'is paracetamol available?'.", "roman_input_only", false);
        }
        String question = normalize(rawQuestion);
        if (question.isBlank()) return new ChatResponse("Please type a business question.", "empty", false);
        if (isGreeting(question)) {
            return new ChatResponse("Hello. I can help with sales, profit, stock, medicine location, fast-moving/dead stock, reorder quantity, customers, suppliers, expiry, invoices, GST, collections, and POS workflow. Try: ‘yesterday profit’, ‘last 7 days sale’, ‘customer pending amount’, or ‘what medicine should I order?’.", "greeting", false);
        }

        try (Connection connection = DatabaseUtil.getConnection()) {
            int tenantId = TenantContext.getCurrentTenantId();
            DateRange requestedPeriod = parsePeriod(question);
            if (requestedPeriod != null) {
                if (containsAny(question, "profit", "margin", "munafa", "munapha", "labh", "gross profit", "net profit")) {
                    return profitResponse(connection, tenantId, requestedPeriod);
                }
                if (containsAny(question, "purchase", "procurement", "kena", "kroy", "kinechi", "inward")) {
                    return purchaseResponse(connection, tenantId, requestedPeriod);
                }
                if (containsAny(question, "sale", "sales", "bikri", "becha", "collection", "revenue")) {
                    return amountResponse(connection, tenantId, requestedPeriod.start(), requestedPeriod.end(), requestedPeriod.label() + " sales");
                }
            }
            if (containsAny(question, "month sale", "monthly sale", "this month", "ei masher bikri", "ei maser bikri", "ei masher sale", "ei maser sale", "ei mas er sale", "ei mas er bikri", "ei mas sale", "is mahine ki bikri", "monthly collection", "masher sale", "maser sale")) {
                YearMonth month = YearMonth.now();
                return amountResponse(connection, tenantId, month.atDay(1), month.atEndOfMonth(), "This month’s sales");
            }
            if (containsAny(question, "today sale", "today sales", "today collection", "ajker sale", "ajker bikri", "aaj ka bikri", "aaj ki bikri", "aaj ki sales", "ajker total", "aaj total", "becha koto")) {
                return amountResponse(connection, tenantId, LocalDate.now(), LocalDate.now(), "Today’s sales");
            }
            if (containsAny(question, "purchase", "procurement", "kena", "kroy", "koto kinechi", "koto purchase", "purchase koto", "inward koto")) {
                return purchaseResponse(connection, tenantId);
            }
            if (containsAny(question, "daily summary", "today summary", "sales summary", "business summary", "day summary", "ajker hisab", "aaj ka hisab", "daily report")) {
                return dailySummaryResponse(connection, tenantId);
            }
            if (containsAny(question, "cash sale", "cash sales", "upi sale", "upi sales", "card sale", "card sales", "credit sale", "credit sales", "payment mode", "payment method", "cash upi card")) {
                return paymentModeResponse(connection, tenantId);
            }
            if (containsAny(question, "customer payment", "customer collection", "collection received", "cash collected", "payment received", "supplier payment", "vendor payment", "supplier paid", "vendor paid", "payment made", "payment history")) {
                DateRange paymentPeriod = requestedPeriod != null ? requestedPeriod : new DateRange(LocalDate.now(), LocalDate.now(), "Today’s");
                return paymentActivityResponse(connection, tenantId, paymentPeriod);
            }
            if (containsAny(question, "top customer", "best customer", "highest customer", "customer buys most", "which customer buys")) {
                return topCustomerResponse(connection, tenantId);
            }
            if (containsAny(question, "top supplier", "best supplier", "highest supplier", "which supplier supplies most", "vendor purchase ranking")) {
                return topSupplierResponse(connection, tenantId);
            }
            if (containsAny(question, "kon kon vendor", "which vendors", "vendor list", "supplier list", "all vendors", "vendor ache", "supplier ache")) {
                return vendorListResponse(connection, tenantId);
            }
            if (containsAny(question, "customer list", "customer names", "customers ache", "customer ache", "kon kon customer", "which customers", "all customers", "grahak list", "client list", "customer count", "how many customers", "total customer", "total customers", "customer details", "customer info", "customer information", "customer data", "customer related")) {
                return customerDirectoryResponse(connection, tenantId, rawQuestion);
            }
            if (containsAny(question, "customer due", "customer balance", "customer baki", "grahak baki", "customer paona", "customer hisab", "customer udhar", "customer pending", "pending customer", "customer outstanding", "customer receivable", "customer credit", "credit from customer", "grahak credit", "pending amount")) {
                return customerBalanceResponse(connection, tenantId, rawQuestion);
            }
            if (containsAny(question, "vendor due", "vendor balance", "supplier due", "supplier baki", "vendor paona", "supplier paona", "supplier hisab", "vendor baki", "vendor pending", "supplier pending", "pending vendor", "pending supplier", "vendor outstanding", "supplier outstanding", "vendor credit", "supplier credit", "credit to vendor")) {
                return supplierBalanceResponse(connection, tenantId, rawQuestion);
            }
            // Keep recommendation questions ahead of broad inventory/stock
            // matching. “What medicine should I order?” is a procurement
            // decision, not a request to print the whole inventory.
            if (isReorderQuestion(question)) {
                return reorderRecommendationResponse(connection, tenantId);
            }
            if (isInventorySummaryQuestion(question)) {
                return inventoryResponse(connection, tenantId, question);
            }
            if (containsAny(question, "fast moving", "fast selling", "best selling", "top selling", "which medicine moving", "medicine moving fast", "kon medicine beshi chole", "kon medicine beshi bikri", "popular medicine", "most sold")) {
                return fastMovingResponse(connection, tenantId);
            }
            if (containsAny(question, "dead stock", "dead inventory", "slow moving", "slow selling", "not sold", "no sale", "non moving", "unsold medicine")) {
                return deadStockResponse(connection, tenantId);
            }
            if (containsAny(question, "day close", "day closure", "eod", "din bondho", "din sesh", "closing hoyeche", "cash closing")) {
                return dayClosureResponse(connection, tenantId);
            }
            if (containsAny(question, "business overview", "business health", "owner dashboard", "owner summary", "overall business", "complete business", "360 view", "business status", "shop summary", "complete report", "aaj ka complete hisab", "ajker complete hisab", "business kemon", "business kaisa")) {
                return businessOverviewResponse(connection, tenantId);
            }
            if (containsAny(question, "held bill", "held sale", "parked bill", "saved bill", "pending bill", "hold sale")) {
                return heldSalesResponse(connection, tenantId);
            }
            if (isAdvanceOrderQuestion(question)) {
                return advanceOrderResponse(connection, tenantId);
            }
            if (containsAny(question, "purchase invoice", "purchase bill", "supplier invoice", "vendor invoice")) {
                return purchaseInvoiceResponse(connection, tenantId, rawQuestion);
            }
            if (containsAny(question, "stock adjustment", "inventory adjustment", "stock adjusted", "stock audit", "stock correction")) {
                return stockAdjustmentResponse(connection, tenantId);
            }
            if (containsAny(question, "sales return", "sale return", "customer return", "refund", "credit note", "return received")) {
                DateRange returnPeriod = requestedPeriod != null ? requestedPeriod : currentMonthPeriod();
                return returnSummaryResponse(connection, tenantId, returnPeriod, true);
            }
            if (containsAny(question, "purchase return", "vendor return", "supplier return", "debit note", "return to vendor", "return to supplier")) {
                DateRange returnPeriod = requestedPeriod != null ? requestedPeriod : currentMonthPeriod();
                return returnSummaryResponse(connection, tenantId, returnPeriod, false);
            }
            if (containsAny(question, "cash in hand", "cash expected", "cash variance", "till balance", "cash register", "cash reconciliation", "cash milan", "cash koto ache")) {
                return cashReconciliationResponse(connection, tenantId);
            }
            if (containsAny(question, "stock forecast", "forecast stock", "demand forecast", "predict demand", "days of cover", "stockout risk", "stock out risk", "how many days stock", "stock koto din cholbe")) {
                return forecastResponse(connection, tenantId, rawQuestion);
            }
            if (containsAny(question, "data quality", "missing data", "incomplete data", "missing barcode", "missing hsn", "missing rack", "missing purchase rate", "inventory data check", "audit data")) {
                return dataQualityResponse(connection, tenantId);
            }
            if (containsAny(question, "latest sale", "last sale", "recent sale", "last bill", "latest bill", "last invoice", "recent invoice")) {
                return latestSaleResponse(connection, tenantId);
            }
            if (containsAny(question, "profit", "margin", "munafa", "munapha", "labh", "lab", "gross profit", "net profit", "profit koto")) {
                YearMonth month = YearMonth.now();
                return profitResponse(connection, tenantId, new DateRange(month.atDay(1), month.atEndOfMonth(), "This month’s"));
            }
            if (containsAny(question, "low stock", "reorder", "kom stock", "kom ache", "kam stock", "stock kom", "stock sesh", "out of stock", "short stock")) {
                return lowStockResponse(connection, tenantId);
            }
            if (containsAny(question, "expiry", "expire", "expired", "meyad", "miyad", "meyad sesh", "near expiry", "expiring")) {
                return expiryResponse(connection, tenantId, rawQuestion);
            }
            if (containsAny(question, "medicine location", "medicine position", "where is medicine", "which medicine where", "medicine in which location", "which rack", "which shelf", "rack", "shelf", "location of medicine", "medicine kothay", "medicine kothai")) {
                return locationResponse(connection, tenantId, rawQuestion);
            }
            if (containsAny(question, "invoice", "bill", "bill no", "invoice no", "receipt", "challan")) {
                return invoiceResponse(connection, tenantId, rawQuestion);
            }
            if (CUSTOMER_QUERY.matcher(question).find()) {
                return customerDirectoryResponse(connection, tenantId, rawQuestion);
            }
            if (PRODUCT_QUERY.matcher(question).find() || containsAny(question, "kon medicine", "medicine kothay", "stock koto", "koto quantity", "rate koto", "mrp koto")) {
                return productResponse(connection, tenantId, rawQuestion);
            }
            if (containsAny(question, "gst", "gstr", "tax", "return", "itc", "2b", "tax koto", "gst koto", "filing")) {
                if (containsAny(question, "gst summary", "gst total", "tax summary", "tax total", "this month gst", "today gst", "gstr summary")) {
                    YearMonth taxMonth = YearMonth.now();
                    DateRange taxPeriod = requestedPeriod != null
                            ? requestedPeriod
                            : new DateRange(taxMonth.atDay(1), taxMonth.atEndOfMonth(), "This month’s");
                    return taxSummaryResponse(connection, tenantId, taxPeriod);
                }
                return new ChatResponse("I can help with GST totals, GSTR-1/GSTR-3B summaries, ITC, and filing status. Please ask a specific question such as ‘this month GST’ or open GST Filing for the full return.", "gst_help", false);
            }
            if (containsAny(question, "help", "what can you do", "ki korte paro", "ki korte paren", "kya kar sakte", "what questions", "how can you help")) {
                return systemGuideResponse();
            }
            if (containsAny(question, "dashboard", "pos", "settings", "master", "report", "analytics", "ca dashboard", "journal", "einvoice", "irn", "forecast", "clinical", "mobile app", "backup", "diagnostic", "system", "how to", "kibhabe", "kaise", "where can i", "where is", "how do i")) {
                return systemGuideResponse();
            }
            if (!canonicalAttempted) {
                String canonicalQuestion = canonicalizeNaturalQuestion(question);
                if (canonicalQuestion != null && !canonicalQuestion.equals(question)) {
                    return answer(canonicalQuestion, true);
                }
            }

            // Direct entity / product lookup fallback:
            // When a user types a product/medicine name directly ("benadryl", "dolo 650", "crocin"),
            // a barcode, or a customer/supplier name without question keywords:
            ChatResponse directLookup = tryDirectEntityLookup(connection, tenantId, rawQuestion);
            if (directLookup != null) {
                return directLookup;
            }

            return new ChatResponse("I want to give a correct answer, but I need a little more detail. Ask about sales, profit, stock, medicine location, fast-moving/dead stock, reorder quantity, customers, suppliers, expiry, invoices, GST, collections, or day closing. Examples: 'Januvia stock koto?', 'last 7 days sale', 'kal ka profit', 'customer pending Rahul', or 'which medicine should I order?'.", "clarification", false);
        } catch (SQLException e) {
            return new ChatResponse("I could not read the business data right now. Please check that the database is running and try again.", "database_error", true);
        }
    }

    private ChatResponse amountResponse(Connection c, int tenant, LocalDate start, LocalDate end,
                                        String label) throws SQLException {
        // Match the dashboard definition: active invoices minus the return register.
        // The dashboard includes the original invoice and subtracts the separate
        // return register. Keep the two sides identical to avoid double counting.
        String sql = "SELECT "
                + "COALESCE((SELECT SUM(net_amount) FROM sales_invoice "
                + "WHERE tenant_id=? AND invoice_date::date BETWEEN ? AND ? "
                + "AND UPPER(COALESCE(status,'')) NOT IN ('CANCELLED','VOID')),0) "
                + "- COALESCE((SELECT SUM(net_amount) FROM sales_return "
                + "WHERE tenant_id=? AND return_date::date BETWEEN ? AND ?),0)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant); ps.setObject(2, start); ps.setObject(3, end);
            ps.setInt(4, tenant); ps.setObject(5, start); ps.setObject(6, end);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ChatResponse(label + ": " + money(rs.getBigDecimal(1)), "sales", false);
            }
        }
    }

    private ChatResponse profitResponse(Connection c, int tenant, DateRange period) throws SQLException {
        String sql = "WITH lines AS ("
                + "SELECT si.taxable_value AS revenue, (((((si.quantity + COALESCE(si.free_quantity,0)) * COALESCE(si.unit_ratio,1)) + COALESCE(si.loose_quantity,0))::numeric / NULLIF(COALESCE(si.unit_ratio,1),0)) * COALESCE(NULLIF(si.purchase_rate_at_sale,0), NULLIF(si.purchase_rate,0),0)) AS cost "
                + "FROM sales_item si JOIN sales_invoice inv ON inv.id=si.sales_id AND inv.tenant_id=si.tenant_id "
                + "WHERE si.tenant_id=? AND inv.invoice_date::date BETWEEN ? AND ? AND UPPER(COALESCE(inv.status,'')) NOT IN ('CANCELLED','VOID') "
                + "UNION ALL "
                + "SELECT -sri.taxable_value AS revenue, -(((((sri.quantity + COALESCE(sri.free_quantity,0)) * COALESCE(sri.unit_ratio,COALESCE(orig.unit_ratio,1))) + COALESCE(sri.loose_quantity,0))::numeric / NULLIF(COALESCE(sri.unit_ratio,COALESCE(orig.unit_ratio,1)),0)) * COALESCE(NULLIF(orig.purchase_rate_at_sale,0), NULLIF(orig.purchase_rate,0),0)) AS cost "
                + "FROM sales_return_item sri JOIN sales_return ret ON ret.id=sri.return_id AND ret.tenant_id=sri.tenant_id "
                + "LEFT JOIN sales_item orig ON orig.id=sri.sales_item_id AND orig.tenant_id=sri.tenant_id "
                + "WHERE sri.tenant_id=? AND ret.return_date::date BETWEEN ? AND ?) "
                + "SELECT COALESCE(SUM(revenue),0), COALESCE(SUM(cost),0), COALESCE(SUM(revenue-cost),0), COUNT(*) FILTER (WHERE revenue>0 AND cost=0) FROM lines";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant); ps.setObject(2, period.start()); ps.setObject(3, period.end());
            ps.setInt(4, tenant); ps.setObject(5, period.start()); ps.setObject(6, period.end());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                BigDecimal revenue = rs.getBigDecimal(1);
                BigDecimal cost = rs.getBigDecimal(2);
                BigDecimal profit = rs.getBigDecimal(3);
                int incomplete = rs.getInt(4);
                String answer = period.label() + " gross profit estimate: " + money(profit)
                        + "\nTaxable sales: " + money(revenue)
                        + "\nRecorded cost: " + money(cost);
                if (incomplete > 0) answer += "\nNote: " + incomplete + " sold line(s) have no purchase rate, so profit may be understated. Open Profit & Loss for the detailed margin report.";
                else answer += "\nMargin estimate: " + percentage(profit, revenue) + ".";
                return new ChatResponse(answer, "profit", false);
            }
        }
    }

    private ChatResponse lowStockResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT name, current_stock, reorder_level FROM item WHERE tenant_id=? AND is_active=true AND COALESCE(current_stock,0) <= COALESCE(reorder_level,0) ORDER BY current_stock ASC, name LIMIT 12";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — " + rs.getInt(2) + " left (reorder " + rs.getInt(3) + ")"); }
        }
        return new ChatResponse(rows.isEmpty() ? "No items are currently at or below their reorder level." : "Low-stock items:\n" + String.join("\n", rows), "low_stock", false);
    }

    private ChatResponse expiryResponse(Connection c, int tenant, String raw) throws SQLException {
        String term = extractProductTerm(raw);
        boolean hasTerm = term != null && !term.isBlank() && !containsAny(term.toLowerCase(), "item", "items", "medicine", "medicines", "product", "products");
        String sql = "SELECT i.name, b.batch_no, b.expiry_date, b.quantity FROM item_batch b JOIN item i ON i.id=b.item_id AND i.tenant_id=b.tenant_id WHERE b.tenant_id=? AND i.is_active=true AND b.expiry_date <= CURRENT_DATE + INTERVAL '90 days' AND b.quantity > 0 "
                + (hasTerm ? "AND (i.name ILIKE ? OR i.generic_name ILIKE ?) " : "")
                + "ORDER BY b.expiry_date LIMIT 12";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            if (hasTerm) {
                ps.setString(2, "%" + term + "%");
                ps.setString(3, "%" + term + "%");
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — batch " + safe(rs.getString(2)) + ", Exp: " + safe(rs.getDate(3)) + ", qty " + rs.getInt(4));
            }
        }
        if (hasTerm) {
            return new ChatResponse(rows.isEmpty() ? "No near-expiry batches found for ‘" + term + "’." : "Expiry watch for ‘" + term + "’:\n" + String.join("\n", rows), "expiry", false);
        }
        return new ChatResponse(rows.isEmpty() ? "No positive-stock batches expire within the next 90 days." : "Expiry watch (next 90 days):\n" + String.join("\n", rows), "expiry", false);
    }

    private ChatResponse locationResponse(Connection c, int tenant, String raw) throws SQLException {
        String term = extractProductTerm(raw);
        String sql = "SELECT i.name, i.current_stock, COALESCE(r.name,'Not assigned'), COALESCE(r.location,'') "
                + "FROM item i LEFT JOIN rack r ON r.id=i.rack_id AND r.tenant_id=i.tenant_id "
                + "WHERE i.tenant_id=? AND i.is_active=true "
                + (term.isBlank() ? "" : "AND (i.name ILIKE ? OR i.generic_name ILIKE ?) ")
                + "ORDER BY i.name LIMIT 50";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            if (!term.isBlank()) { ps.setString(2, "%" + term + "%"); ps.setString(3, "%" + term + "%"); }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String location = rs.getString(4);
                    rows.add("• " + safe(rs.getString(1)) + " — rack/shelf " + safe(rs.getString(3))
                            + (location == null || location.isBlank() ? "" : " (" + location + ")")
                            + ", quantity " + rs.getInt(2));
                }
            }
        }
        String label = term.isBlank() ? "Medicine locations (showing up to 50)" : "Location result for " + term;
        return new ChatResponse(rows.isEmpty() ? "No active medicine was found for that location query." : label + ":\n" + String.join("\n", rows), "medicine_location", false);
    }

    private ChatResponse fastMovingResponse(Connection c, int tenant) throws SQLException {
        String sql = "WITH movement AS ("
                + " SELECT si.tenant_id, si.item_id, SUM((si.quantity * COALESCE(si.unit_ratio,1)) + COALESCE(si.loose_quantity,0)) AS qty"
                + " FROM sales_item si JOIN sales_invoice inv ON inv.id=si.sales_id AND inv.tenant_id=si.tenant_id"
                + " WHERE si.tenant_id=? AND inv.invoice_date::date >= CURRENT_DATE - 30"
                + " AND UPPER(COALESCE(inv.status,'')) NOT IN ('CANCELLED','VOID') GROUP BY si.tenant_id, si.item_id"
                + " UNION ALL"
                + " SELECT sri.tenant_id, sri.item_id, -SUM((sri.quantity * COALESCE(sri.unit_ratio,1)) + COALESCE(sri.loose_quantity,0)) AS qty"
                + " FROM sales_return_item sri JOIN sales_return ret ON ret.id=sri.return_id AND ret.tenant_id=sri.tenant_id"
                + " WHERE sri.tenant_id=? AND ret.return_date::date >= CURRENT_DATE - 30 GROUP BY sri.tenant_id, sri.item_id"
                + ") SELECT i.name, SUM(m.qty), i.current_stock FROM movement m JOIN item i ON i.id=m.item_id AND i.tenant_id=m.tenant_id"
                + " WHERE i.is_active=true GROUP BY i.name, i.current_stock HAVING SUM(m.qty)>0 ORDER BY SUM(m.qty) DESC LIMIT 15";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant); ps.setInt(2, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                int rank = 1;
                while (rs.next()) rows.add(rank++ + ". " + safe(rs.getString(1)) + " — sold " + rs.getBigDecimal(2).stripTrailingZeros().toPlainString() + " units in last 30 days, current stock " + rs.getInt(3));
            }
        }
        return new ChatResponse(rows.isEmpty() ? "No positive medicine movement was recorded in the last 30 days." : "Fast-moving medicines (last 30 days):\n" + String.join("\n", rows), "fast_moving", false);
    }

    private ChatResponse deadStockResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT i.name, i.current_stock, i.mrp FROM item i WHERE i.tenant_id=? AND i.is_active=true AND i.current_stock>0 "
                + "AND NOT EXISTS (SELECT 1 FROM sales_item si JOIN sales_invoice inv ON inv.id=si.sales_id AND inv.tenant_id=si.tenant_id "
                + "WHERE si.item_id=i.id AND si.tenant_id=i.tenant_id AND inv.invoice_date::date >= CURRENT_DATE-90 "
                + "AND UPPER(COALESCE(inv.status,'')) NOT IN ('CANCELLED','VOID')) ORDER BY i.current_stock DESC, i.name LIMIT 20";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — stock " + rs.getInt(2) + ", MRP " + money(rs.getBigDecimal(3))); }
        }
        return new ChatResponse(rows.isEmpty() ? "No positive-stock items were found with zero sales in the last 90 days." : "Slow/dead-stock watch (no sale in last 90 days):\n" + String.join("\n", rows) + "\nReview expiry, return-to-vendor, discount, or purchase decisions before adding more stock.", "dead_stock", false);
    }

    private ChatResponse topCustomerResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT COALESCE(c.name,'Walk-in customer'), COALESCE(SUM(inv.net_amount),0), COUNT(*) "
                + "FROM sales_invoice inv LEFT JOIN customer c ON c.id=inv.customer_id AND c.tenant_id=inv.tenant_id "
                + "WHERE inv.tenant_id=? AND inv.invoice_date::date >= CURRENT_DATE-30 AND UPPER(COALESCE(inv.status,'')) NOT IN ('CANCELLED','VOID') "
                + "GROUP BY COALESCE(c.name,'Walk-in customer') ORDER BY SUM(inv.net_amount) DESC LIMIT 10";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) { int rank = 1; while (rs.next()) rows.add(rank++ + ". " + safe(rs.getString(1)) + " — " + money(rs.getBigDecimal(2)) + " across " + rs.getInt(3) + " bills"); }
        }
        return new ChatResponse(rows.isEmpty() ? "No customer sales were recorded in the last 30 days." : "Top customers by sales (last 30 days):\n" + String.join("\n", rows), "top_customers", false);
    }

    private ChatResponse topSupplierResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT COALESCE(v.name,'Unassigned supplier'), COALESCE(SUM(pi.net_amount),0), COUNT(*) "
                + "FROM purchase_invoice pi LEFT JOIN vendor v ON v.id=pi.vendor_id AND v.tenant_id=pi.tenant_id "
                + "WHERE pi.tenant_id=? AND pi.invoice_date >= CURRENT_DATE-30 "
                + "GROUP BY COALESCE(v.name,'Unassigned supplier') ORDER BY SUM(pi.net_amount) DESC LIMIT 10";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) { int rank = 1; while (rs.next()) rows.add(rank++ + ". " + safe(rs.getString(1)) + " — purchases " + money(rs.getBigDecimal(2)) + " across " + rs.getInt(3) + " invoices"); }
        }
        return new ChatResponse(rows.isEmpty() ? "No supplier purchases were recorded in the last 30 days." : "Top suppliers by purchase value (last 30 days):\n" + String.join("\n", rows), "top_suppliers", false);
    }

    private ChatResponse reorderRecommendationResponse(Connection c, int tenant) throws SQLException {
        // Keep chat recommendations identical to Stock Forecasting. The
        // forecasting screen uses the ADS cache and a 21-day target cover;
        // using a separate 14-day live calculation here produced conflicting
        // answers for the same medicine.
        String sql = "SELECT i.name, i.current_stock, i.reorder_level, "
                + "COALESCE(ia.average_daily_sales,0) AS ads, "
                + "CASE WHEN COALESCE(ia.average_daily_sales,0)>0 "
                + "THEN ROUND(COALESCE(i.current_stock,0)::numeric / ia.average_daily_sales,1) ELSE 999 END AS days_cover, "
                + "GREATEST(0, GREATEST(COALESCE(i.reorder_level,0), "
                + "CASE WHEN COALESCE(ia.average_daily_sales,0)>0 THEN CEIL(ia.average_daily_sales * 21) ELSE 0 END) "
                + "- COALESCE(i.current_stock,0)) AS order_qty "
                + "FROM item i LEFT JOIN item_analytics ia ON ia.item_id=i.id AND ia.tenant_id=i.tenant_id "
                + "WHERE i.tenant_id=? AND i.is_active=true AND GREATEST(0, GREATEST(COALESCE(i.reorder_level,0), "
                + "CASE WHEN COALESCE(ia.average_daily_sales,0)>0 THEN CEIL(ia.average_daily_sales * 21) ELSE 0 END) "
                + "- COALESCE(i.current_stock,0)) > 0 "
                + "ORDER BY order_qty DESC, ads DESC, i.name LIMIT 20";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String cover = rs.getBigDecimal(5).compareTo(BigDecimal.valueOf(999)) >= 0
                            ? "days cover not available"
                            : rs.getBigDecimal(5).stripTrailingZeros().toPlainString() + " days cover";
                    rows.add("• " + safe(rs.getString(1)) + " — order " + rs.getInt(6) + " units; stock " + rs.getInt(2)
                            + ", reorder level " + rs.getInt(3) + ", ADS " + rs.getBigDecimal(4).setScale(2, java.math.RoundingMode.HALF_UP)
                            + ", " + cover);
                }
            }
        }
        return new ChatResponse(rows.isEmpty() ? "No immediate reorder recommendation based on the current stock, configured reorder level, and Stock Forecasting ADS." : "Suggested reorder list (same basis as Stock Forecasting):\n" + String.join("\n", rows) + "\n\nImportant: an item can be in stock and still appear here when projected 21-day demand is higher than current stock or stock is at/below its reorder level. Confirm supplier lead time before placing the purchase order.", "reorder_recommendation", false);
    }

    private ChatResponse productResponse(Connection c, int tenant, String raw) throws SQLException {
        String term = extractProductTerm(raw);
        if (term == null || term.isBlank()) {
            term = raw != null ? raw.trim() : "";
        }
        if (term.isBlank()) return new ChatResponse("Please include the product name, for example: ‘Paracetamol stock ache?’", "product_help", false);

        String sql = "SELECT i.id, i.name, i.generic_name, i.current_stock, i.mrp, i.selling_rate, COALESCE(r.name, '') AS rack_name "
                + "FROM item i LEFT JOIN rack r ON r.id=i.rack_id AND r.tenant_id=i.tenant_id "
                + "WHERE i.tenant_id=? AND i.is_active=true AND (i.name ILIKE ? OR i.generic_name ILIKE ? OR i.barcode = ?) "
                + "ORDER BY CASE WHEN LOWER(i.name) = LOWER(?) THEN 0 WHEN LOWER(i.name) LIKE LOWER(?) THEN 1 ELSE 2 END, i.name LIMIT 8";
        List<String> rows = new ArrayList<>();
        int singleItemId = -1;
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            ps.setString(2, "%" + term + "%");
            ps.setString(3, "%" + term + "%");
            ps.setString(4, term);
            ps.setString(5, term);
            ps.setString(6, term + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int itemId = rs.getInt(1);
                    String name = safe(rs.getString(2));
                    String generic = safe(rs.getString(3));
                    int stock = rs.getInt(4);
                    BigDecimal mrp = rs.getBigDecimal(5);
                    BigDecimal rate = rs.getBigDecimal(6);
                    String rack = rs.getString(7);

                    StringBuilder sb = new StringBuilder("• ").append(name);
                    if (!generic.isBlank() && !generic.equalsIgnoreCase("not recorded") && !generic.equalsIgnoreCase(name)) {
                        sb.append(" (").append(generic).append(")");
                    }
                    sb.append(" — stock ").append(stock);
                    if (stock <= 0) {
                        sb.append(" [Out of Stock]");
                    }
                    if (mrp != null && mrp.compareTo(BigDecimal.ZERO) > 0) {
                        sb.append(", MRP ").append(money(mrp));
                    } else if (rate != null && rate.compareTo(BigDecimal.ZERO) > 0) {
                        sb.append(", Rate ").append(money(rate));
                    }
                    if (rack != null && !rack.isBlank() && !rack.equalsIgnoreCase("Not assigned")) {
                        sb.append(", rack ").append(rack);
                    }
                    rows.add(sb.toString());
                    singleItemId = rows.size() == 1 ? itemId : -1;
                }
            }
        }

        // If only 1 item matched and stock > 0, append its active batch info (FEFO)
        if (rows.size() == 1 && singleItemId > 0) {
            String batchSql = "SELECT batch_no, expiry_date, quantity FROM item_batch WHERE item_id=? AND tenant_id=? AND quantity > 0 ORDER BY expiry_date ASC LIMIT 3";
            try (PreparedStatement ps = c.prepareStatement(batchSql)) {
                ps.setInt(1, singleItemId);
                ps.setInt(2, tenant);
                try (ResultSet rs = ps.executeQuery()) {
                    List<String> batches = new ArrayList<>();
                    while (rs.next()) {
                        batches.add(safe(rs.getString(1)) + " (Exp: " + safe(rs.getDate(2)) + ", Qty: " + rs.getInt(3) + ")");
                    }
                    if (!batches.isEmpty()) {
                        rows.add("  Batches: " + String.join(", ", batches));
                    }
                }
            } catch (SQLException ignored) {}
        }

        if (!rows.isEmpty()) {
            return new ChatResponse(String.join("\n", rows), "product", false);
        }

        // Fallback: Check medicine_master if not found in active store inventory
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT brand_name, generic_name, manufacturer_name, mrp FROM medicine_master "
                + "WHERE brand_name ILIKE ? OR generic_name ILIKE ? "
                + "ORDER BY CASE WHEN LOWER(brand_name) = LOWER(?) THEN 0 WHEN LOWER(brand_name) LIKE LOWER(?) THEN 1 ELSE 2 END, brand_name LIMIT 5")) {
            ps.setString(1, "%" + term + "%");
            ps.setString(2, "%" + term + "%");
            ps.setString(3, term);
            ps.setString(4, term + "%");
            try (ResultSet rs = ps.executeQuery()) {
                List<String> masterRows = new ArrayList<>();
                while (rs.next()) {
                    String bName = safe(rs.getString(1));
                    String gName = safe(rs.getString(2));
                    String mfr = safe(rs.getString(3));
                    BigDecimal mrp = rs.getBigDecimal(4);
                    StringBuilder sb = new StringBuilder("• ").append(bName);
                    if (!gName.isBlank() && !gName.equalsIgnoreCase("not recorded")) {
                        sb.append(" (").append(gName).append(")");
                    }
                    if (!mfr.isBlank() && !mfr.equalsIgnoreCase("not recorded")) {
                        sb.append(" — Mfr: ").append(mfr);
                    }
                    if (mrp != null && mrp.compareTo(BigDecimal.ZERO) > 0) {
                        sb.append(", MRP ").append(money(mrp));
                    }
                    masterRows.add(sb.toString());
                }
                if (!masterRows.isEmpty()) {
                    return new ChatResponse("Not currently in store inventory (Stock: 0), but found in Medicine Master:\n"
                            + String.join("\n", masterRows)
                            + "\n(Add to inventory via Purchase Bill or Add New Medicine)", "medicine_master_result", false);
                }
            }
        } catch (SQLException ignored) {}

        return new ChatResponse("No matching product was found for ‘" + term + "’.", "product", false);
    }

    private ChatResponse tryDirectEntityLookup(Connection c, int tenant, String raw) throws SQLException {
        if (raw == null || raw.trim().length() < 2) return null;
        String term = extractProductTerm(raw);
        if (term.isBlank()) term = raw.trim();

        // 1. Try product search (active inventory or medicine master)
        ChatResponse prod = productResponse(c, tenant, raw);
        if (prod != null && !prod.text().startsWith("No matching product was found") && !prod.text().startsWith("Please include the product name")) {
            return prod;
        }

        // 2. Try customer search
        ChatResponse cust = customerDirectoryResponse(c, tenant, raw);
        if (cust != null && !cust.text().startsWith("No active customer") && !cust.text().startsWith("Please provide") && !cust.intent().equals("customer_help") && !cust.intent().equals("customer_directory")) {
            return cust;
        }

        // 3. Try supplier search
        String supSql = "SELECT name, phone, outstanding_balance FROM vendor WHERE tenant_id=? AND is_active=true AND (name ILIKE ? OR phone ILIKE ?) ORDER BY name LIMIT 5";
        try (PreparedStatement ps = c.prepareStatement(supSql)) {
            ps.setInt(1, tenant); ps.setString(2, "%" + term + "%"); ps.setString(3, "%" + term + "%");
            try (ResultSet rs = ps.executeQuery()) {
                List<String> supRows = new ArrayList<>();
                while (rs.next()) {
                    supRows.add("• " + safe(rs.getString(1)) + " (Supplier) — phone " + safe(rs.getString(2)) + ", payable " + money(rs.getBigDecimal(3)));
                }
                if (!supRows.isEmpty()) {
                    return new ChatResponse(String.join("\n", supRows), "supplier_search", false);
                }
            }
        } catch (SQLException ignored) {}

        return null;
    }

    private ChatResponse inventoryResponse(Connection c, int tenant, String question) throws SQLException {
        boolean wantsList = containsAny(question, "list", "kon kon", "which items", "all items");
        if (wantsList) {
            String sql = "SELECT name, current_stock, reorder_level, mrp FROM item WHERE tenant_id=? AND is_active=true ORDER BY name LIMIT 50";
            List<String> rows = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, tenant);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — stock " + rs.getInt(2) + ", reorder " + rs.getInt(3) + ", MRP " + money(rs.getBigDecimal(4)));
                }
            }
            return new ChatResponse(rows.isEmpty() ? "No active inventory items were found." : "Active inventory items (showing up to 50):\n" + String.join("\n", rows), "inventory_list", false);
        }

        String sql = "SELECT COUNT(*) FILTER (WHERE is_active=true), "
                + "COALESCE(SUM(CASE WHEN is_active=true THEN current_stock ELSE 0 END),0), "
                + "COALESCE(SUM(CASE WHEN is_active=true THEN current_stock * COALESCE(purchase_rate,0) ELSE 0 END),0), "
                + "COALESCE(SUM(CASE WHEN is_active=true THEN current_stock * COALESCE(mrp,0) ELSE 0 END),0), "
                + "COUNT(*) FILTER (WHERE is_active=true AND COALESCE(current_stock,0) <= COALESCE(reorder_level,0)) "
                + "FROM item WHERE tenant_id=?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ChatResponse("Inventory summary:\nActive items: " + rs.getInt(1)
                        + "\nTotal units: " + rs.getInt(2)
                        + "\nPurchase-value estimate: " + money(rs.getBigDecimal(3))
                        + "\nMRP-value estimate: " + money(rs.getBigDecimal(4))
                        + "\nItems at or below reorder level: " + rs.getInt(5)
                        + "\nFor batch-wise expiry and stock movement, open Inventory Reports.", "inventory_summary", false);
            }
        }
    }

    boolean isInventorySummaryQuestion(String question) {
        if (!containsAny(question, "inventory", "inventory info", "inventory report", "inventory summary", "stock summary", "total stock", "stock value", "stock worth", "inventory value", "inventory valuation", "total items", "total products", "item count", "medicine count", "how many items", "how many products", "how many medicines", "number of items", "number of products", "number of medicines", "total number of items", "total number of products", "total number of medicines", "how much inventory", "what is in inventory", "mal koto", "muler poriman", "kon kon item", "which items", "all items", "stock list", "items list", "available stock", "stock ache", "stock info", "stock report", "how much stock", "stock me kitne", "inventory me kitne", "inventory te koto", "stock e koto")) {
            return false;
        }
        return extractProductTerm(question).isBlank();
    }

    private boolean isReorderQuestion(String question) {
        return containsAny(question, "what medicine should order", "which medicine should order",
                "what to order", "what should i order", "what medicine to order",
                "which medicine to order", "purchase suggestion", "order suggestion",
                "reorder suggestion", "restock suggestion", "order kora uchit",
                "ki order korbo", "koto order", "medicine order", "reorder medicine");
    }

    boolean isAdvanceOrderQuestion(String question) {
        String q = normalize(question);
        return containsAny(q,
                "advance order", "advance orders", "advanced order", "advanced orders",
                "pre order", "pre orders", "pre-order", "pre-orders", "preorder", "preorders",
                "customer order", "customer orders", "special order", "special orders",
                "advance booking", "advance bookings", "advanced booking", "advanced bookings",
                "booking order", "booking orders",
                "advance order list", "advanced order list", "advance booking list", "advance order koto");
    }

    private ChatResponse customerDirectoryResponse(Connection c, int tenant, String raw) throws SQLException {
        String term = extractEntityTerm(raw, "customer|customers|grahak|client|buyer|details|list|names|phone|mobile|number|show|find|search|all|which|kon|kon kon|ache|available|info|information|data|related");
        String normalized = normalize(raw);
        boolean wantsList = term.isBlank() && containsAny(normalized, "customer list", "customer names", "customers ache", "customer ache", "kon kon customer", "which customers", "all customers", "grahak list", "client list");
        if (!term.isBlank() && !wantsList && !containsAny(normalized, "customer count", "how many customers", "total customer", "total customers", "customer info", "customer information", "customer data", "customer related")) {
            String sql = "SELECT name, phone, current_balance FROM customer WHERE tenant_id=? AND is_active=true AND (name ILIKE ? OR phone ILIKE ?) ORDER BY name LIMIT 10";
            List<String> rows = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, tenant); ps.setString(2, "%" + term + "%"); ps.setString(3, "%" + term + "%");
                try (ResultSet rs = ps.executeQuery()) { while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — phone " + safe(rs.getString(2)) + ", pending " + money(rs.getBigDecimal(3))); }
            }
            return new ChatResponse(rows.isEmpty() ? "No active customer matched ‘" + term + "’." : String.join("\n", rows), "customer_search", false);
        }

        if (wantsList) {
            String sql = "SELECT name, phone, current_balance FROM customer WHERE tenant_id=? AND is_active=true ORDER BY name LIMIT 50";
            List<String> rows = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, tenant);
                try (ResultSet rs = ps.executeQuery()) { while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — phone " + safe(rs.getString(2)) + ", pending " + money(rs.getBigDecimal(3))); }
            }
            return new ChatResponse(rows.isEmpty() ? "No active customers were found." : "Active customers (showing up to 50):\n" + String.join("\n", rows), "customer_list", false);
        }

        String sql = "SELECT COUNT(*), COALESCE(SUM(CASE WHEN current_balance > 0 THEN current_balance ELSE 0 END),0) FROM customer WHERE tenant_id=? AND is_active=true";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ChatResponse("Active customers: " + rs.getInt(1) + "\nTotal pending amount: " + money(rs.getBigDecimal(2)) + "\nAsk ‘customer phone NAME’ or ‘customer details NAME’ for a specific customer.", "customer_directory", false);
            }
        }
    }

    private String extractEntityTerm(String raw, String removableWords) {
        return raw.toLowerCase(Locale.ROOT)
                .replaceAll("(?i)\\b(?:" + removableWords + ")\\b", " ")
                .replaceAll("[^a-z0-9+ ._-]", " ")
                .replaceAll("\\s+", " ").trim();
    }

    private String safe(String value) { return value == null || value.isBlank() ? "not recorded" : value; }
    private String safe(Object value) { return value == null ? "not recorded" : String.valueOf(value); }
    private String safeStatus(String value) {
        return value == null || value.isBlank() ? "ACTIVE" : value.trim();
    }

    private BigDecimal salesAmount(Connection c, int tenant, LocalDate start, LocalDate end) throws SQLException {
        String sql = "SELECT COALESCE((SELECT SUM(net_amount) FROM sales_invoice WHERE tenant_id=? AND invoice_date::date BETWEEN ? AND ? AND UPPER(COALESCE(status,'')) NOT IN ('CANCELLED','VOID')),0) "
                + "- COALESCE((SELECT SUM(net_amount) FROM sales_return WHERE tenant_id=? AND return_date::date BETWEEN ? AND ?),0)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant); ps.setObject(2, start); ps.setObject(3, end);
            ps.setInt(4, tenant); ps.setObject(5, start); ps.setObject(6, end);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); return rs.getBigDecimal(1); }
        }
    }

    private BigDecimal totalPending(Connection c, int tenant, boolean customer) throws SQLException {
        String sql = customer
                ? "SELECT COALESCE(SUM(pending),0) FROM (SELECT c.id, CASE WHEN COUNT(cl.id)>0 THEN GREATEST(COALESCE(SUM(cl.debit_amount-cl.credit_amount),0),0) ELSE GREATEST(COALESCE(c.current_balance,0),0) END AS pending FROM customer c LEFT JOIN customer_ledger cl ON cl.customer_id=c.id AND cl.tenant_id=c.tenant_id WHERE c.tenant_id=? AND c.is_active=true GROUP BY c.id,c.current_balance) balances"
                : "SELECT COALESCE(SUM(pending),0) FROM (SELECT v.id, CASE WHEN COUNT(vl.id)>0 THEN GREATEST(COALESCE(SUM(vl.credit_amount-vl.debit_amount),0),0) ELSE GREATEST(COALESCE(v.outstanding_balance,0),0) END AS pending FROM vendor v LEFT JOIN vendor_ledger vl ON vl.vendor_id=v.id AND vl.tenant_id=v.tenant_id WHERE v.tenant_id=? AND v.is_active=true GROUP BY v.id,v.outstanding_balance) balances";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); return rs.getBigDecimal(1); }
        }
    }

    String extractProductTerm(String raw) {
        if (raw == null) return "";
        String best = "";
        for (String fragment : raw.split("[/,;|]")) {
            String candidate = fragment
                    .replaceAll("(?i)\\b(?:stock|stok|inventory|available|availability|ache|ase|ki ache|kya hai|hai|te|mein|main|me|koto|kitne|kitna|medicine|medicines|item|items|product|products|rate|mrp|price|cost|dam|daam|kimat|keemat|bhao|bhav|rupees|rupaye|rupiya|rs|taka|paisa|quantity|please|show|show me|find|search|searching|assistant|chat|query|is|there|in|the|are|do|does|we|have|has|how|many|number|of|summary|report|info|information|valuation|value|worth|total|count|list|which|kon|kon kon|all|how much|where|location|rack|shelf|position|kothay|kothai|kaha|kahan|fast|moving|selling|order|reorder|suggestion|should|what|forecast|predict|demand|days|cover|risk|stockout|stock out|check|batao|bataiye|bolo|bolen|bhai|dada|details|discount|batch|batches)\\b", " ")
                    .replaceAll("[?؟.,!:]", " ")
                    .replaceAll("\\s+", " ").trim();
            if (candidate.length() > best.length()) best = candidate;
        }
        return best;
    }

    private ChatResponse invoiceResponse(Connection c, int tenant, String raw) throws SQLException {
        java.util.regex.Matcher matcher = Pattern.compile("(?i)(?:invoice|inv|bill|receipt|challan)?\\s*([A-Za-z]+[-/]?\\d+[A-Za-z0-9/_-]*)").matcher(raw);
        String token = matcher.find() ? matcher.group(1) : "";
        if (token.isBlank()) return new ChatResponse("Please provide an invoice number, for example: ‘show invoice SALE-102’.", "invoice_help", false);
        String sql = "SELECT invoice_no, invoice_date, net_amount, status FROM sales_invoice WHERE tenant_id=? AND invoice_no ILIKE ? ORDER BY invoice_date DESC LIMIT 5";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant); ps.setString(2, "%" + token + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — " + safe(rs.getTimestamp(2)) + " — " + money(rs.getBigDecimal(3)) + " — status " + safeStatus(rs.getString(4)));
            }
        }
        return new ChatResponse(rows.isEmpty() ? "No invoice was found matching ‘" + token + "’." : String.join("\n", rows), "invoice", false);
    }

    private ChatResponse purchaseInvoiceResponse(Connection c, int tenant, String raw) throws SQLException {
        java.util.regex.Matcher matcher = Pattern.compile("(?i)(?:purchase|supplier|vendor|invoice|bill|inv)?\\s*([A-Za-z]+[-/]?\\d+[A-Za-z0-9/_-]*)").matcher(raw);
        String token = matcher.find() ? matcher.group(1) : "";
        if (token.isBlank()) return new ChatResponse("Please provide a purchase invoice number, for example: ‘show purchase invoice PUR-102’.", "purchase_invoice_help", false);
        String sql = "SELECT invoice_no, invoice_date, net_amount, payment_status, balance_amount FROM purchase_invoice WHERE tenant_id=? AND invoice_no ILIKE ? ORDER BY invoice_date DESC LIMIT 5";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant); ps.setString(2, "%" + token + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — " + safe(rs.getDate(2)) + " — " + money(rs.getBigDecimal(3)) + " — status " + safeStatus(rs.getString(4)) + ", payable " + money(rs.getBigDecimal(5)));
            }
        }
        return new ChatResponse(rows.isEmpty() ? "No purchase invoice was found matching ‘" + token + "’." : String.join("\n", rows), "purchase_invoice", false);
    }

    private ChatResponse heldSalesResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT COUNT(*), COALESCE(SUM(total_amount),0), MAX(held_at) FROM held_sale WHERE tenant_id=?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ChatResponse("Held/parked sales: " + rs.getInt(1) + "\nValue waiting to be completed: " + money(rs.getBigDecimal(2)) + "\nLatest held sale: " + safe(rs.getTimestamp(3)), "held_sales", false);
            }
        }
    }

    private ChatResponse advanceOrderResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT COUNT(*), COALESCE(SUM(estimated_total_amount),0), COALESCE(SUM(advance_amount_paid),0) "
                + "FROM advance_order WHERE tenant_id=? AND UPPER(COALESCE(status,'PENDING')) NOT IN ('CANCELLED','EXPIRED','CONVERTED')";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                int openCount = rs.getInt(1);
                BigDecimal totalEst = rs.getBigDecimal(2);
                BigDecimal totalAdvance = rs.getBigDecimal(3);

                if (openCount == 0) {
                    return new ChatResponse("Open advance/customer orders: 0\n"
                            + "There are currently no active or pending advance orders.\n"
                            + "You can create or manage customer advance orders from the Advance Orders menu.", "advance_orders", false);
                }

                StringBuilder sb = new StringBuilder();
                sb.append("Open advance/customer orders: ").append(openCount)
                        .append("\nEstimated order value: ").append(money(totalEst))
                        .append("\nAdvance collected: ").append(money(totalAdvance));

                String detailSql = "SELECT order_no, customer_name, status, required_by_date, advance_amount_paid "
                        + "FROM advance_order WHERE tenant_id=? AND UPPER(COALESCE(status,'PENDING')) NOT IN ('CANCELLED','EXPIRED','CONVERTED') "
                        + "ORDER BY COALESCE(required_by_date, CURRENT_DATE) ASC, id DESC LIMIT 5";
                try (PreparedStatement dps = c.prepareStatement(detailSql)) {
                    dps.setInt(1, tenant);
                    try (ResultSet drs = dps.executeQuery()) {
                        sb.append("\n\nUpcoming open orders:");
                        while (drs.next()) {
                            String orderNo = drs.getString("order_no");
                            String custName = drs.getString("customer_name");
                            String status = drs.getString("status");
                            java.sql.Date reqDate = drs.getDate("required_by_date");
                            BigDecimal adv = drs.getBigDecimal("advance_amount_paid");

                            sb.append("\n• ").append(orderNo != null ? orderNo : "#-")
                                    .append(" (").append(custName != null && !custName.isBlank() ? custName : "Walk-in").append(")")
                                    .append(" - ").append(status != null ? status : "PENDING");
                            if (reqDate != null) {
                                sb.append(", Due: ").append(reqDate.toString());
                            }
                            if (adv != null && adv.compareTo(BigDecimal.ZERO) > 0) {
                                sb.append(", Adv: ").append(money(adv));
                            }
                        }
                    }
                }

                sb.append("\n\nOpen Advance Orders screen to review readiness, convert to sale, or manage procurement.");
                return new ChatResponse(sb.toString(), "advance_orders", false);
            }
        }
    }

    private ChatResponse businessOverviewResponse(Connection c, int tenant) throws SQLException {
        LocalDate today = LocalDate.now();
        YearMonth month = YearMonth.now();
        BigDecimal todaySales = salesAmount(c, tenant, today, today);
        BigDecimal monthSales = salesAmount(c, tenant, month.atDay(1), month.atEndOfMonth());
        String inventorySql = "SELECT COUNT(*) FILTER (WHERE is_active=true), "
                + "COALESCE(SUM(CASE WHEN is_active=true THEN current_stock ELSE 0 END),0), "
                + "COALESCE(SUM(CASE WHEN is_active=true THEN current_stock * COALESCE(purchase_rate,0) ELSE 0 END),0), "
                + "COUNT(*) FILTER (WHERE is_active=true AND COALESCE(current_stock,0)<=COALESCE(reorder_level,0)), "
                + "(SELECT COUNT(*) FROM item_batch b JOIN item bi ON bi.id=b.item_id AND bi.tenant_id=b.tenant_id WHERE b.tenant_id=? AND bi.is_active=true AND b.quantity>0 AND b.expiry_date<=CURRENT_DATE+INTERVAL '90 days') "
                + "FROM item WHERE tenant_id=?";
        try (PreparedStatement ps = c.prepareStatement(inventorySql)) {
            ps.setInt(1, tenant); ps.setInt(2, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                BigDecimal customerPending = totalPending(c, tenant, true);
                BigDecimal supplierPending = totalPending(c, tenant, false);
                String sql = "SELECT (SELECT COUNT(*) FROM held_sale WHERE tenant_id=?), "
                        + "(SELECT COUNT(*) FROM advance_order WHERE tenant_id=? AND UPPER(COALESCE(status,'PENDING')) NOT IN ('CANCELLED','EXPIRED','CONVERTED'))";
                int held = 0;
                int advance = 0;
                try (PreparedStatement countPs = c.prepareStatement(sql)) {
                    countPs.setInt(1, tenant); countPs.setInt(2, tenant);
                    try (ResultSet countRs = countPs.executeQuery()) { if (countRs.next()) { held = countRs.getInt(1); advance = countRs.getInt(2); } }
                }
                return new ChatResponse("Business owner overview:\n"
                        + "Today’s sales: " + money(todaySales)
                        + "\nThis month’s sales: " + money(monthSales)
                        + "\nActive inventory items: " + rs.getInt(1)
                        + "\nTotal stock units: " + rs.getInt(2)
                        + "\nApproximate stock cost value: " + money(rs.getBigDecimal(3))
                        + "\nLow-stock items: " + rs.getInt(4)
                        + "\nBatches expiring within 90 days: " + rs.getInt(5)
                        + "\nCustomer receivables: " + money(customerPending)
                        + "\nSupplier payables: " + money(supplierPending)
                        + "\nHeld sales: " + held
                        + "\nOpen advance orders: " + advance
                        + "\nAsk next about profit, collections, dead stock, expiry, reorder, customer dues, supplier dues, or day closing.", "business_overview", false);
            }
        }
    }

    private ChatResponse purchaseResponse(Connection c, int tenant) throws SQLException {
        YearMonth month = YearMonth.now();
        return purchaseResponse(c, tenant, new DateRange(month.atDay(1), month.atEndOfMonth(), "This month’s"));
    }

    private ChatResponse purchaseResponse(Connection c, int tenant, DateRange period) throws SQLException {
        String sql = "SELECT COALESCE(SUM(net_amount),0), COUNT(*) FROM purchase_invoice WHERE tenant_id=? AND invoice_date BETWEEN ? AND ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant); ps.setObject(2, period.start()); ps.setObject(3, period.end());
            try (ResultSet rs = ps.executeQuery()) { rs.next(); return new ChatResponse(period.label() + " procurement: " + money(rs.getBigDecimal(1)) + " across " + rs.getInt(2) + " purchase invoices. Open Procurement for invoice-wise detail.", "purchase", false); }
        }
    }

    private ChatResponse dailySummaryResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT COUNT(*), COALESCE(SUM(net_amount),0), COALESCE(SUM(balance_amount),0), "
                + "COALESCE(SUM(CASE WHEN UPPER(COALESCE(payment_mode,''))='CASH' THEN net_amount ELSE 0 END),0), "
                + "COALESCE(SUM(CASE WHEN UPPER(COALESCE(payment_mode,'')) IN ('UPI','CARD','CREDIT') THEN net_amount ELSE 0 END),0) "
                + "FROM sales_invoice WHERE tenant_id=? AND invoice_date::date=CURRENT_DATE AND UPPER(COALESCE(status,'')) NOT IN ('CANCELLED','VOID')";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ChatResponse("Today’s business summary:\nBills: " + rs.getInt(1)
                        + "\nSales: " + money(rs.getBigDecimal(2))
                        + "\nCustomer credit created: " + money(rs.getBigDecimal(3))
                        + "\nCash sales: " + money(rs.getBigDecimal(4))
                        + "\nUPI/card/credit sales: " + money(rs.getBigDecimal(5)), "daily_summary", false);
            }
        }
    }

    private ChatResponse paymentModeResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT UPPER(COALESCE(payment_mode,'UNKNOWN')), COALESCE(SUM(net_amount),0), COUNT(*) "
                + "FROM sales_invoice WHERE tenant_id=? AND invoice_date::date=CURRENT_DATE AND UPPER(COALESCE(status,'')) NOT IN ('CANCELLED','VOID') "
                + "GROUP BY UPPER(COALESCE(payment_mode,'UNKNOWN')) ORDER BY SUM(net_amount) DESC";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — " + money(rs.getBigDecimal(2)) + " across " + rs.getInt(3) + " bills"); }
        }
        return new ChatResponse(rows.isEmpty() ? "No payment-mode sales were recorded today." : "Today’s sales by payment mode:\n" + String.join("\n", rows), "payment_mode", false);
    }

    private ChatResponse paymentActivityResponse(Connection c, int tenant, DateRange period) throws SQLException {
        String sql = "SELECT "
                + "(SELECT COUNT(*) FROM customer_payment WHERE tenant_id=? AND payment_date BETWEEN ? AND ?), "
                + "(SELECT COALESCE(SUM(amount),0) FROM customer_payment WHERE tenant_id=? AND payment_date BETWEEN ? AND ?), "
                + "(SELECT COUNT(*) FROM vendor_payment WHERE tenant_id=? AND payment_date BETWEEN ? AND ?), "
                + "(SELECT COALESCE(SUM(amount),0) FROM vendor_payment WHERE tenant_id=? AND payment_date BETWEEN ? AND ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int index = 1;
            for (int i = 0; i < 4; i++) {
                ps.setInt(index++, tenant);
                ps.setObject(index++, period.start());
                ps.setObject(index++, period.end());
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ChatResponse(period.label() + " payment activity:\n"
                        + "Customer payments received: " + money(rs.getBigDecimal(2)) + " across " + rs.getInt(1) + " receipts"
                        + "\nSupplier payments made: " + money(rs.getBigDecimal(4)) + " across " + rs.getInt(3) + " payments", "payment_activity", false);
            }
        }
    }

    private ChatResponse returnSummaryResponse(Connection c, int tenant, DateRange period, boolean salesReturn) throws SQLException {
        String table = salesReturn ? "sales_return" : "purchase_return";
        String label = salesReturn ? "Sales returns/refunds" : "Purchase returns/debit notes";
        String sql = "SELECT COUNT(*), COALESCE(SUM(net_amount),0), COALESCE(SUM(tax_amount),0) FROM " + table
                + " WHERE tenant_id=? AND return_date::date BETWEEN ? AND ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant); ps.setObject(2, period.start()); ps.setObject(3, period.end());
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ChatResponse(period.label() + " " + label + ": " + rs.getInt(1)
                        + " documents\nNet value: " + money(rs.getBigDecimal(2))
                        + "\nTax component: " + money(rs.getBigDecimal(3))
                        + (salesReturn ? "\nCheck refund mode and credit-note status in Returns Register." : "\nCheck claim status and vendor settlement in Purchase Returns."),
                        salesReturn ? "sales_returns" : "purchase_returns", false);
            }
        }
    }

    private ChatResponse cashReconciliationResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT status, opening_balance, system_cash, system_upi, system_card, system_total_expected, actual_cash_counted, cash_short_excess, closed_at "
                + "FROM day_closure WHERE tenant_id=? AND closure_date=CURRENT_DATE ORDER BY id DESC LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return new ChatResponse("Today’s cash reconciliation is not recorded yet. Open Day Closure to compare expected cash, UPI, card, and counted cash.", "cash_reconciliation", false);
                }
                return new ChatResponse("Today’s cash reconciliation:\nStatus: " + safeStatus(rs.getString(1))
                        + "\nOpening balance: " + money(rs.getBigDecimal(2))
                        + "\nExpected cash: " + money(rs.getBigDecimal(3))
                        + "\nExpected UPI: " + money(rs.getBigDecimal(4))
                        + "\nExpected card: " + money(rs.getBigDecimal(5))
                        + "\nExpected total: " + money(rs.getBigDecimal(6))
                        + "\nCash counted: " + money(rs.getBigDecimal(7))
                        + "\nShort/excess: " + money(rs.getBigDecimal(8))
                        + "\nClosed at: " + safe(rs.getTimestamp(9)), "cash_reconciliation", false);
            }
        }
    }

    private ChatResponse latestSaleResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT invoice_no, invoice_date, net_amount, payment_mode, status FROM sales_invoice "
                + "WHERE tenant_id=? ORDER BY invoice_date DESC LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return new ChatResponse("No sales invoice has been recorded yet.", "latest_sale", false);
                return new ChatResponse("Latest sale:\nInvoice: " + safe(rs.getString(1))
                        + "\nTime: " + safe(rs.getTimestamp(2))
                        + "\nAmount: " + money(rs.getBigDecimal(3))
                        + "\nPayment mode: " + safeStatus(rs.getString(4))
                        + "\nStatus: " + safeStatus(rs.getString(5)), "latest_sale", false);
            }
        }
    }

    private ChatResponse forecastResponse(Connection c, int tenant, String raw) throws SQLException {
        String term = extractProductTerm(raw);
        String sql = "SELECT i.name, i.current_stock, COALESCE(ia.average_daily_sales,0), "
                + "CASE WHEN COALESCE(ia.average_daily_sales,0)>0 THEN ROUND(i.current_stock::numeric/ia.average_daily_sales,1) ELSE 999 END, "
                + "GREATEST(0, GREATEST(i.reorder_level, CASE WHEN COALESCE(ia.average_daily_sales,0)>0 THEN CEIL(ia.average_daily_sales*21) ELSE 0 END)-i.current_stock), "
                + "CASE WHEN i.current_stock<=0 THEN 'Out of Stock' WHEN COALESCE(ia.average_daily_sales,0)<=0 THEN 'No Movement' "
                + "WHEN i.current_stock::numeric/ia.average_daily_sales<3 THEN 'Critical' WHEN i.current_stock::numeric/ia.average_daily_sales<7 THEN 'High' ELSE 'Covered' END "
                + "FROM item i LEFT JOIN item_analytics ia ON ia.item_id=i.id AND ia.tenant_id=i.tenant_id "
                + "WHERE i.tenant_id=? AND i.is_active=true "
                + (term.isBlank() ? "" : "AND (i.name ILIKE ? OR i.generic_name ILIKE ?) ")
                + "ORDER BY CASE WHEN i.current_stock<=0 THEN 0 WHEN COALESCE(ia.average_daily_sales,0)>0 AND i.current_stock::numeric/ia.average_daily_sales<3 THEN 1 ELSE 2 END, "
                + "GREATEST(0, GREATEST(i.reorder_level, CASE WHEN COALESCE(ia.average_daily_sales,0)>0 THEN CEIL(ia.average_daily_sales*21) ELSE 0 END)-i.current_stock) DESC, i.name LIMIT 15";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            if (!term.isBlank()) { ps.setString(2, "%" + term + "%"); ps.setString(3, "%" + term + "%"); }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String cover = rs.getBigDecimal(4).compareTo(BigDecimal.valueOf(999)) >= 0 ? "NA" : rs.getBigDecimal(4).stripTrailingZeros().toPlainString() + " days";
                    rows.add("• " + safe(rs.getString(1)) + " — stock " + rs.getInt(2) + ", ADS " + rs.getBigDecimal(3).setScale(2, java.math.RoundingMode.HALF_UP)
                            + ", cover " + cover + ", suggested order " + rs.getInt(5) + ", risk " + safeStatus(rs.getString(6)));
                }
            }
        }
        String heading = term.isBlank() ? "Stock forecast (top risk items):" : "Stock forecast for " + term + ":";
        return new ChatResponse(rows.isEmpty() ? "No stock forecast data is available yet. Run Stock Forecasting to refresh ADS, then try again." : heading + "\n" + String.join("\n", rows) + "\n\nForecast basis: recorded average daily sales, current stock, configured reorder level, and 21-day target cover.", "stock_forecast", false);
    }

    private ChatResponse dataQualityResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT COUNT(*) FILTER (WHERE is_active=true), "
                + "COUNT(*) FILTER (WHERE is_active=true AND COALESCE(barcode,'')=''), "
                + "COUNT(*) FILTER (WHERE is_active=true AND COALESCE(purchase_rate,0)<=0), "
                + "COUNT(*) FILTER (WHERE is_active=true AND COALESCE(hsn_code,'')=''), "
                + "COUNT(*) FILTER (WHERE is_active=true AND rack_id IS NULL) "
                + "FROM item WHERE tenant_id=?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ChatResponse("Inventory data-quality check:\nActive items: " + rs.getInt(1)
                        + "\nMissing barcode: " + rs.getInt(2)
                        + "\nMissing purchase rate: " + rs.getInt(3)
                        + "\nMissing HSN: " + rs.getInt(4)
                        + "\nMissing rack/location: " + rs.getInt(5)
                        + "\nThese gaps can affect scanning, profit estimates, GST reports, and medicine-location answers. Open Inventory and correct the master data.", "data_quality", false);
            }
        }
    }

    private ChatResponse stockAdjustmentResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT COUNT(*), COALESCE(SUM(difference),0), MAX(adjustment_date) FROM stock_adjustment_log WHERE tenant_id=? AND adjustment_date::date=CURRENT_DATE";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ChatResponse("Today’s stock adjustments: " + rs.getInt(1)
                        + "\nNet quantity change: " + rs.getInt(2)
                        + "\nLatest adjustment: " + safe(rs.getTimestamp(3))
                        + "\nOpen Inventory → Stock Adjustments for item-wise reasons and audit details.", "stock_adjustments", false);
            }
        }
    }

    private ChatResponse taxSummaryResponse(Connection c, int tenant, DateRange period) throws SQLException {
        String sql = "SELECT "
                + "(SELECT COALESCE(SUM(taxable_amount),0) FROM sales_invoice WHERE tenant_id=? AND invoice_date::date BETWEEN ? AND ? AND UPPER(COALESCE(status,'')) NOT IN ('CANCELLED','VOID')), "
                + "(SELECT COALESCE(SUM(tax_amount),0) FROM sales_invoice WHERE tenant_id=? AND invoice_date::date BETWEEN ? AND ? AND UPPER(COALESCE(status,'')) NOT IN ('CANCELLED','VOID')), "
                + "(SELECT COALESCE(SUM(net_amount),0) FROM purchase_invoice WHERE tenant_id=? AND invoice_date BETWEEN ? AND ?), "
                + "(SELECT COALESCE(SUM(tax_amount),0) FROM purchase_invoice WHERE tenant_id=? AND invoice_date BETWEEN ? AND ?)";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int index = 1;
            for (int i = 0; i < 4; i++) {
                ps.setInt(index++, tenant);
                ps.setObject(index++, period.start());
                ps.setObject(index++, period.end());
            }
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return new ChatResponse(period.label() + " GST snapshot:\n"
                        + "Sales taxable value: " + money(rs.getBigDecimal(1))
                        + "\nOutput GST recorded: " + money(rs.getBigDecimal(2))
                        + "\nPurchase value: " + money(rs.getBigDecimal(3))
                        + "\nInput GST recorded: " + money(rs.getBigDecimal(4))
                        + "\nThis is an operational summary; use GST Filing for ITC eligibility, reversals, amendments, and filing validation.", "tax_summary", false);
            }
        }
    }

    private ChatResponse balanceResponse(Connection c, int tenant, boolean customer) throws SQLException {
        String label = customer ? "customer" : "supplier";
        String sql;
        if (customer) {
            sql = "WITH balances AS (SELECT c.id, CASE WHEN COUNT(cl.id)>0 "
                    + "THEN GREATEST(COALESCE(SUM(cl.debit_amount-cl.credit_amount),0),0) "
                    + "ELSE GREATEST(COALESCE(c.current_balance,0),0) END AS pending, "
                    + "CASE WHEN COUNT(cl.id)>0 THEN GREATEST(COALESCE(-SUM(cl.debit_amount-cl.credit_amount),0),0) ELSE 0 END AS advance "
                    + "FROM customer c LEFT JOIN customer_ledger cl ON cl.customer_id=c.id AND cl.tenant_id=c.tenant_id "
                    + "WHERE c.tenant_id=? AND c.is_active=true GROUP BY c.id,c.current_balance) "
                    + "SELECT COALESCE(SUM(pending),0), COUNT(*) FILTER (WHERE pending>0), COALESCE(SUM(advance),0) FROM balances";
        } else {
            sql = "WITH balances AS (SELECT v.id, CASE WHEN COUNT(vl.id)>0 "
                    + "THEN GREATEST(COALESCE(SUM(vl.credit_amount-vl.debit_amount),0),0) "
                    + "ELSE GREATEST(COALESCE(v.outstanding_balance,0),0) END AS pending "
                    + "FROM vendor v LEFT JOIN vendor_ledger vl ON vl.vendor_id=v.id AND vl.tenant_id=v.tenant_id "
                    + "WHERE v.tenant_id=? AND v.is_active=true GROUP BY v.id,v.outstanding_balance) "
                    + "SELECT COALESCE(SUM(pending),0), COUNT(*) FILTER (WHERE pending>0), 0 FROM balances";
        }
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                String response = "Pending " + label + " amount: " + money(rs.getBigDecimal(1)) + " across " + rs.getInt(2) + " active " + label + " accounts.";
                if (customer && rs.getBigDecimal(3).compareTo(BigDecimal.ZERO) > 0) response += " Customer advances/credit balance: " + money(rs.getBigDecimal(3)) + ".";
                return new ChatResponse(response, customer ? "customer_balance" : "vendor_balance", false);
            }
        }
    }

    private ChatResponse customerBalanceResponse(Connection c, int tenant, String raw) throws SQLException {
        String term = extractEntityTerm(raw, "customer|customers|grahak|client|buyer|due|balance|baki|paona|hisab|udhar|pending|outstanding|receivable|credit|amount|show|find|search|details|what|is|my|for|of");
        if (term.isBlank()) return balanceResponse(c, tenant, true);
        String sql = "SELECT c.name, c.phone, CASE WHEN COUNT(cl.id)>0 "
                + "THEN GREATEST(COALESCE(SUM(cl.debit_amount-cl.credit_amount),0),0) "
                + "ELSE GREATEST(COALESCE(c.current_balance,0),0) END "
                + "FROM customer c LEFT JOIN customer_ledger cl ON cl.customer_id=c.id AND cl.tenant_id=c.tenant_id "
                + "WHERE c.tenant_id=? AND c.is_active=true AND (c.name ILIKE ? OR c.phone ILIKE ?) "
                + "GROUP BY c.id,c.name,c.phone,c.current_balance ORDER BY c.name LIMIT 10";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant); ps.setString(2, "%" + term + "%"); ps.setString(3, "%" + term + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — phone " + safe(rs.getString(2)) + ", pending " + money(rs.getBigDecimal(3)));
            }
        }
        return new ChatResponse(rows.isEmpty() ? "No active customer matched ‘" + term + "’." : String.join("\n", rows), "customer_balance_detail", false);
    }

    private ChatResponse supplierBalanceResponse(Connection c, int tenant, String raw) throws SQLException {
        String term = extractEntityTerm(raw, "vendor|vendors|supplier|suppliers|due|balance|baki|paona|hisab|pending|outstanding|credit|amount|show|find|search|details|what|is|my|for|of");
        if (term.isBlank()) return balanceResponse(c, tenant, false);
        String sql = "SELECT v.name, v.phone, CASE WHEN COUNT(vl.id)>0 "
                + "THEN GREATEST(COALESCE(SUM(vl.credit_amount-vl.debit_amount),0),0) "
                + "ELSE GREATEST(COALESCE(v.outstanding_balance,0),0) END "
                + "FROM vendor v LEFT JOIN vendor_ledger vl ON vl.vendor_id=v.id AND vl.tenant_id=v.tenant_id "
                + "WHERE v.tenant_id=? AND v.is_active=true AND (v.name ILIKE ? OR v.phone ILIKE ?) "
                + "GROUP BY v.id,v.name,v.phone,v.outstanding_balance ORDER BY v.name LIMIT 10";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant); ps.setString(2, "%" + term + "%"); ps.setString(3, "%" + term + "%");
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) rows.add("• " + safe(rs.getString(1)) + " — phone " + safe(rs.getString(2)) + ", payable " + money(rs.getBigDecimal(3)));
            }
        }
        return new ChatResponse(rows.isEmpty() ? "No active supplier matched ‘" + term + "’." : String.join("\n", rows), "supplier_balance_detail", false);
    }

    private ChatResponse vendorListResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT name FROM vendor WHERE tenant_id=? AND is_active=true ORDER BY name LIMIT 100";
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) rows.add("• " + safe(rs.getString(1))); }
        }
        return new ChatResponse(rows.isEmpty() ? "No active vendors were found." : "Active vendors (" + rows.size() + "):\n" + String.join("\n", rows), "vendor_list", false);
    }

    private ChatResponse dayClosureResponse(Connection c, int tenant) throws SQLException {
        String sql = "SELECT status, system_total_expected, actual_cash_counted, cash_short_excess FROM day_closure WHERE tenant_id=? AND closure_date=CURRENT_DATE ORDER BY id DESC LIMIT 1";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenant);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return new ChatResponse("Today’s day closure is not completed yet. Open Day Closure (EOD) to review cash, UPI, card, and variance before closing.", "day_closure", false);
                return new ChatResponse("Today’s day closure: " + safeStatus(rs.getString(1)) + "\nExpected total: " + money(rs.getBigDecimal(2)) + "\nCash counted: " + money(rs.getBigDecimal(3)) + "\nCash short/excess: " + money(rs.getBigDecimal(4)), "day_closure", false);
            }
        }
    }

    private ChatResponse systemGuideResponse() {
        return new ChatResponse("System guide — I can explain the complete POS workflow:\n\n" +
                "• Dashboard: live sales, purchases, profit, stock, expiry and analytics\n" +
                "• POS Terminal: billing, customer selection, discounts, payments, returns and held sales\n" +
                "• Inventory: items, batches, MRP, stock adjustment, expiry and shortages\n" +
                "• Procurement: purchase invoices, vendors, purchase returns, payments and inward stock\n" +
                "• GST Filing: GSTR-1, GSTR-3B, ITC, 2B reconciliation, validation and filing periods\n" +
                "• CA Dashboard: financial summary, tax summary, diagnostics and export\n" +
                "• Accounting: journal vouchers, trial balance, P&L, balance sheet and GL register\n" +
                "• Reports: sales, purchase, stock, expiry, margin, customer/vendor and compliance reports\n" +
                "• Pharmacy: prescriptions, clinical analytics, scheduled-drug evidence and narcotics register\n" +
                "• Owner view: business overview, receivables, payables, held bills, advance orders, payments, stock adjustments and GST snapshot\n" +
                "• Maintenance: day closure, financial year-end, backups, system settings, diagnostics and mobile scanner\n\n" +
                "Ask using English letters in English, Hindi pronunciation, Bengali pronunciation, Hinglish or Banglish—for example: 'aaj ka sale', 'vendor baki koto', 'GSTR-3B kaise banega', 'ei masher bikri koto', or 'how do I close the day?'.", "system_guide", false);
    }

    private static String normalize(String value) {
        if (value == null) return "";
        return value.toLowerCase(Locale.ROOT)
                .replace('’', '\'')
                .replaceAll("[?!.;,():]", " ")
                .replaceAll("\\s+", " ").trim();
    }

    /**
     * Local semantic fallback for natural language that does not contain one
     * of the exact phrases above. It only produces canonical questions that
     * are handled by reviewed read-only responses; it never produces SQL.
     */
    static String canonicalizeNaturalQuestion(String question) {
        String q = normalize(question);
        if (q.isBlank()) return null;

        if (conceptScore(q, "inventory", "stock", "on hand", "in store", "carry", "catalog", "items", "products", "medicines", "available") >= 2) {
            return "inventory summary";
        }
        if (conceptScore(q, "profit", "margin", "earnings", "earned", "gross profit", "net profit", "munafa", "labh") >= 1
                && conceptScore(q, "how", "what", "calculate", "made", "earned", "business", "money", "amount", "report") >= 1) {
            return periodQuestion(q, "profit");
        }
        if (conceptScore(q, "sale", "sales", "sold", "revenue", "turnover", "takings", "collection", "income", "bikri", "becha") >= 1
                && conceptScore(q, "how", "what", "total", "amount", "today", "yesterday", "week", "month", "made", "sold") >= 1) {
            return periodQuestion(q, "sales");
        }
        if (conceptScore(q, "customer", "customers", "buyer", "buyers", "client", "clients", "grahak") >= 1
                && conceptScore(q, "list", "names", "how many", "count", "pending", "due", "balance", "owe", "owes", "owing", "details", "phone") >= 1) {
            return q.contains("pending") || q.contains("due") || q.contains("balance") || q.contains("owe")
                    ? "customer pending amount" : "customer list";
        }
        if (conceptScore(q, "supplier", "suppliers", "vendor", "vendors", "wholesaler", "distributor") >= 1
                && conceptScore(q, "list", "names", "how many", "count", "pending", "due", "balance", "owe", "owes", "owing", "details", "phone") >= 1) {
            return q.contains("pending") || q.contains("due") || q.contains("balance") || q.contains("owe")
                    ? "supplier pending amount" : "vendor list";
        }
        if (conceptScore(q, "expire", "expiry", "expiring", "near expiry", "outdated", "meyad") >= 1) return "expiry items";
        if (conceptScore(q, "running out", "run out", "low stock", "restock", "replenish", "short stock", "stockout") >= 1) return "low stock items";
        if (conceptScore(q, "return", "refund", "credit note", "customer sent back") >= 1) return "sales return this month";
        if (conceptScore(q, "where", "find", "located", "rack", "shelf", "location") >= 1
                && conceptScore(q, "medicine", "item", "product", "drug") >= 1) return "medicine location";
        if (conceptScore(q, "advance", "advanced", "preorder", "pre-order", "booking") >= 1
                && conceptScore(q, "order", "orders", "booking", "bookings", "list", "show", "how many", "count", "pending") >= 1) {
            return "advance orders";
        }
        return null;
    }

    private static int conceptScore(String question, String... terms) {
        int score = 0;
        for (String term : terms) if (containsTerm(question, term)) score++;
        return score;
    }

    private static String periodQuestion(String question, String subject) {
        if (containsAny(question, "yesterday", "kal")) return "yesterday " + subject;
        if (containsAny(question, "last 7 days", "past week", "this week", "last week", "week")) return "last 7 days " + subject;
        if (containsAny(question, "last month", "previous month", "month", "monthly")) return "this month " + subject;
        return "today " + subject;
    }

    private static DateRange parsePeriod(String question) {
        LocalDate today = LocalDate.now();
        if (containsAny(question, "today", "today's", "aaj", "ajke", "ajker", "ei din")) {
            return new DateRange(today, today, "Today’s");
        }
        if (containsAny(question, "yesterday", "yesterdays", "kal ka", "kal ki", "kal er", "kal sale", "kal bikri")) {
            return new DateRange(today.minusDays(1), today.minusDays(1), "Yesterday’s");
        }
        if (containsAny(question, "last 7 days", "past 7 days", "previous 7 days", "last seven days", "pichle 7 din", "pichle saat din", "shesh 7 din", "shesh sat din", "last 7 diner", "last 7 din er")) {
            return new DateRange(today.minusDays(6), today, "Last 7 days’");
        }
        if (containsAny(question, "last 30 days", "past 30 days", "previous 30 days", "last thirty days", "pichle 30 din", "last 30 diner", "last 30 din er")) {
            return new DateRange(today.minusDays(29), today, "Last 30 days’");
        }
        if (containsAny(question, "last month", "previous month", "pichle mahine", "pichla mahina", "ager mash", "ager mas")) {
            YearMonth month = YearMonth.now().minusMonths(1);
            return new DateRange(month.atDay(1), month.atEndOfMonth(), "Last month’s");
        }
        if (containsAny(question, "this week", "current week", "ei soptaho", "ei shoptaho", "is hafte")) {
            LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1L);
            return new DateRange(monday, today, "This week’s");
        }
        if (containsAny(question, "last week", "previous week", "pichle hafte", "pichla hafta", "ager soptaho")) {
            LocalDate thisMonday = today.minusDays(today.getDayOfWeek().getValue() - 1L);
            return new DateRange(thisMonday.minusDays(7), thisMonday.minusDays(1), "Last week’s");
        }
        return null;
    }

    private static DateRange currentMonthPeriod() {
        YearMonth month = YearMonth.now();
        return new DateRange(month.atDay(1), month.atEndOfMonth(), "This month’s");
    }

    private static String percentage(BigDecimal numerator, BigDecimal denominator) {
        if (denominator == null || denominator.compareTo(BigDecimal.ZERO) == 0) return "not available";
        return numerator.multiply(BigDecimal.valueOf(100)).divide(denominator, 1, java.math.RoundingMode.HALF_UP).toPlainString() + "%";
    }
    private static boolean isGreeting(String value) {
        return value.matches("^(hi|hello|hey|namaste|nomoshkar|assalamualaikum|good morning|good afternoon|good evening)[ !,.]*$");
    }
    private static boolean containsNonLatinLetter(String value) {
        if (value == null) return false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isLetter(ch) && ch > 127) return true;
        }
        return false;
    }
    private static boolean containsAny(String value, String... terms) {
        for (String term : terms) {
            if (term != null && !term.isBlank() && containsTerm(value, term)) return true;
        }
        return false;
    }
    private static boolean containsTerm(String value, String term) {
        String escaped = Pattern.quote(term.trim());
        return value.matches(".*(?<![a-z0-9])" + escaped + "(?![a-z0-9]).*");
    }
    private static String money(BigDecimal value) { return INR.format(value == null ? BigDecimal.ZERO : value); }

    private record DateRange(LocalDate start, LocalDate end, String label) {}

    public record ChatResponse(String text, String intent, boolean error) {}
}
