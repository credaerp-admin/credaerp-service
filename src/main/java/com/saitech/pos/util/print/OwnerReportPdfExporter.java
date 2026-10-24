package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.awt.Color;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * High-impact, executive-level Owner Shift Snapshot PDF exporter.
 * Produces a clean, concise, 1-page business dashboard designed for pharmacy owners.
 */
public final class OwnerReportPdfExporter {

    private static final float MARGIN = 32f;
    private static final float PAGE_W = PDRectangle.A4.getWidth();
    private static final float PAGE_H = PDRectangle.A4.getHeight();
    private static final float USABLE_W = PAGE_W - (MARGIN * 2f);

    // Executive Color Palette
    private static final Color NAVY_DARK    = new Color(22, 50, 71);    // #163247 - Main brand / headers
    private static final Color NAVY_ACCENT  = new Color(31, 95, 139);   // #1F5F8B - Accent lines / badges
    private static final Color TEXT_MAIN    = new Color(26, 32, 44);    // #1A202C - Primary text
    private static final Color TEXT_MUTED   = new Color(100, 116, 139); // #64748B - Secondary labels
    private static final Color BG_CARD      = new Color(248, 250, 252); // #F8FAFC - Card backgrounds
    private static final Color BORDER_LIGHT = new Color(226, 232, 240); // #E2E8F0 - Divider borders
    private static final Color BG_TBL_HDR   = new Color(241, 245, 249); // #F1F5F9 - Table header fill
    private static final Color SUCCESS_DARK = new Color(22, 101, 52);   // #166534 - Positive / Balanced
    private static final Color SUCCESS_BG   = new Color(240, 253, 244); // #F0FDF4
    private static final Color ALERT_DARK   = new Color(153, 27, 27);   // #991B1B - Discrepancy / Shortage
    private static final Color ALERT_BG     = new Color(254, 242, 242); // #FEF2F2
    private static final Color AMBER_DARK   = new Color(146, 64, 14);   // #92400E - Provisional badge
    private static final Color AMBER_BG     = new Color(254, 252, 232); // #FEFCE8

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("hh:mm a", Locale.ROOT);
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ROOT);
    private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.ROOT);

    public record TenderRow(String mode, int txnCount, BigDecimal amount, double percentage) {}
    public record TopItemRow(String name, BigDecimal quantity, BigDecimal amount) {}

    public record SnapshotData(
            boolean provisional,
            LocalDate businessDate,
            LocalDateTime periodStart,
            LocalDateTime periodEnd,
            String operatorName,
            LocalDateTime generatedAt,
            // Sales & Returns
            int salesCount,
            BigDecimal netSales,
            BigDecimal totalTax,
            BigDecimal cgst,
            BigDecimal sgst,
            BigDecimal igst,
            int returnsCount,
            BigDecimal returnsValue,
            BigDecimal refundValue,
            // Collections & Procurement
            BigDecimal totalCollections,
            int customerCollectionsCount,
            BigDecimal customerCollectionsAmount,
            int purchaseInvoicesCount,
            BigDecimal purchaseTotalAmount,
            BigDecimal vendorPaymentsAmount,
            // Drawer
            boolean hasDrawerData,
            BigDecimal openingBalance,
            BigDecimal systemCash,
            BigDecimal cashWithdrawn,
            BigDecimal cashIn,
            BigDecimal countedCash,
            BigDecimal cashShortExcess,
            String drawerNotes,
            // Breakdowns
            List<TenderRow> tenders,
            List<TopItemRow> topItems,
            int totalDistinctItemsSold,
            // Operational Alerts
            int lowStockCount,
            int expiringBatchesCount,
            int unresolvedGlErrors,
            // Procurement, PO & Shortage Orders
            int poOrdersPlacedCount,
            int poItemsCount,
            int poTotalUnits,
            int poVendorsCount,
            int newShortagesLoggedCount,
            int pendingShortagesCount,
            int fulfilledShortagesCount,
            int advanceOrdersCount,
            int advanceOrdersAwaitingProcurement
    ) {
        public SnapshotData(
                boolean provisional, LocalDate businessDate, LocalDateTime periodStart, LocalDateTime periodEnd,
                String operatorName, LocalDateTime generatedAt, int salesCount, BigDecimal netSales,
                BigDecimal totalTax, BigDecimal cgst, BigDecimal sgst, BigDecimal igst,
                int returnsCount, BigDecimal returnsValue, BigDecimal refundValue,
                BigDecimal totalCollections, int customerCollectionsCount, BigDecimal customerCollectionsAmount,
                int purchaseInvoicesCount, BigDecimal purchaseTotalAmount, BigDecimal vendorPaymentsAmount,
                boolean hasDrawerData, BigDecimal openingBalance, BigDecimal systemCash,
                BigDecimal cashWithdrawn, BigDecimal cashIn, BigDecimal countedCash, BigDecimal cashShortExcess,
                String drawerNotes, List<TenderRow> tenders, List<TopItemRow> topItems,
                int totalDistinctItemsSold, int lowStockCount, int expiringBatchesCount, int unresolvedGlErrors
        ) {
            this(provisional, businessDate, periodStart, periodEnd, operatorName, generatedAt,
                    salesCount, netSales, totalTax, cgst, sgst, igst,
                    returnsCount, returnsValue, refundValue,
                    totalCollections, customerCollectionsCount, customerCollectionsAmount,
                    purchaseInvoicesCount, purchaseTotalAmount, vendorPaymentsAmount,
                    hasDrawerData, openingBalance, systemCash, cashWithdrawn, cashIn,
                    countedCash, cashShortExcess, drawerNotes, tenders, topItems,
                    totalDistinctItemsSold, lowStockCount, expiringBatchesCount, unresolvedGlErrors,
                    0, 0, 0, 0, 0, 0, 0, 0, 0);
        }
    }

    private OwnerReportPdfExporter() {}

    public static void export(SnapshotData data, CompanySettings settings, File targetFile) throws IOException {
        try (PDDocument pdf = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            pdf.addPage(page);

            PDFont bold = PdfFontSupport.loadBold(pdf);
            PDFont regular = PdfFontSupport.loadRegular(pdf);

            try (PDPageContentStream cs = new PDPageContentStream(pdf, page)) {
                float y = PAGE_H - MARGIN;

                // 1. Top Decorative Brand Bar
                cs.setNonStrokingColor(NAVY_ACCENT);
                cs.addRect(MARGIN, y - 4f, USABLE_W, 4f);
                cs.fill();
                y -= 14f;

                // 2. Header Section
                y = drawHeader(cs, bold, regular, settings, data, y);
                y -= 12f;

                // 3. 4-Box Executive KPI Summary
                y = drawKpiCards(cs, bold, regular, data, y);
                y -= 10f;

                // 4. Cash Drawer Reconciliation Card (if closed or active)
                if (data.hasDrawerData()) {
                    y = drawDrawerReconciliation(cs, bold, regular, data, y);
                    y -= 10f;
                }

                // 5. Payment Tender Breakdown Table
                y = drawTenderSection(cs, bold, regular, data, y);
                y -= 10f;

                // 6. Top Products Snapshot Table
                y = drawTopProductsSection(cs, bold, regular, data, y);
                y -= 10f;

                // 7. Operations & Procurement Strip
                y = drawOperationsStrip(cs, bold, regular, data, y);

                // 8. Footer
                drawFooter(cs, regular, data);
            }

            pdf.save(targetFile);
        }
    }

    // ─── Header ──────────────────────────────────────────────────────────

    private static float drawHeader(PDPageContentStream cs, PDFont bold, PDFont reg,
                                    CompanySettings settings, SnapshotData data, float topY) throws IOException {
        float y = topY;
        String pharmacy = settings != null && settings.getPharmacyName() != null && !settings.getPharmacyName().isBlank()
                ? settings.getPharmacyName() : "Arogya Pharmacy";

        // Store Name
        text(cs, bold, 17f, NAVY_DARK, MARGIN, y, pharmacy);
        y -= 14f;

        // Address & Contacts
        String address = settings != null && settings.getFullAddress() != null ? settings.getFullAddress() : "";
        String phone = settings != null && settings.getPhone() != null ? settings.getPhone() : "";
        String gstin = settings != null && settings.getGstin() != null ? "GSTIN: " + settings.getGstin() : "";

        List<String> metaParts = new ArrayList<>();
        if (!address.isBlank()) metaParts.add(address);
        if (!phone.isBlank()) metaParts.add("Ph: " + phone);
        if (!gstin.isBlank()) metaParts.add(gstin);
        String subHeader = String.join("  |  ", metaParts);
        if (!subHeader.isBlank()) {
            text(cs, reg, 8f, TEXT_MUTED, MARGIN, y, subHeader);
            y -= 11f;
        }

        // Right-aligned report header & badges
        float rightX = MARGIN + USABLE_W;
        float rY = topY;
        rightText(cs, bold, 13f, NAVY_DARK, rightX, rY, "SHIFT BUSINESS SNAPSHOT");
        rY -= 14f;

        // Status Badge
        String badgeText = data.provisional() ? "PROVISIONAL (ACTIVE SHIFT)" : "FINAL (SHIFT CLOSED)";
        Color badgeBg = data.provisional() ? AMBER_BG : SUCCESS_BG;
        Color badgeFg = data.provisional() ? AMBER_DARK : SUCCESS_DARK;
        float badgeW = textWidth(bold, 7.5f, badgeText) + 12f;
        float badgeH = 13f;
        fillRoundRect(cs, rightX - badgeW, rY - 2f, badgeW, badgeH, 3f, badgeBg, badgeFg, 0.5f);
        rightText(cs, bold, 7.5f, badgeFg, rightX - 6f, rY + 1f, badgeText);
        rY -= 15f;

        // Shift timing line
        String startStr = data.periodStart() != null ? data.periodStart().format(TIME_FMT) : "";
        String endStr = data.periodEnd() != null ? data.periodEnd().format(TIME_FMT) : "";
        String dateStr = data.businessDate() != null ? data.businessDate().format(DATE_FMT) : "";
        String shiftTiming = dateStr + (startStr.isBlank() ? "" : "  |  " + startStr + " - " + endStr);
        rightText(cs, reg, 8f, TEXT_MUTED, rightX, rY, shiftTiming);

        float bottomY = Math.min(y, rY) - 5f;
        hLine(cs, MARGIN, bottomY, USABLE_W, BORDER_LIGHT, 0.75f);
        return bottomY;
    }

    // ─── KPI Cards ────────────────────────────────────────────────────────

    private static float drawKpiCards(PDPageContentStream cs, PDFont bold, PDFont reg,
                                      SnapshotData d, float topY) throws IOException {
        float cardH = 50f;
        float gap = 8f;
        float cardW = (USABLE_W - (gap * 3f)) / 4f;

        float x = MARGIN;

        // Card 1: Net Sales
        String avgSale = d.salesCount() > 0
                ? "Avg: " + money(d.netSales().divide(BigDecimal.valueOf(d.salesCount()), 2, RoundingMode.HALF_UP))
                : "Avg: Rs. 0.00";
        drawCard(cs, bold, reg, x, topY, cardW, cardH,
                "TOTAL NET SALES", money(d.netSales()), d.salesCount() + " Invoices (" + avgSale + ")", NAVY_DARK);
        x += cardW + gap;

        // Card 2: Total Collections
        drawCard(cs, bold, reg, x, topY, cardW, cardH,
                "TOTAL COLLECTIONS", money(d.totalCollections()),
                "Cash, UPI & Digital payments", NAVY_ACCENT);
        x += cardW + gap;

        // Card 3: GST Tax Collected
        String taxSub = "CGST: " + money(d.cgst()) + " | SGST: " + money(d.sgst());
        drawCard(cs, bold, reg, x, topY, cardW, cardH,
                "TAX (GST) COLLECTED", money(d.totalTax()), taxSub, TEXT_MAIN);
        x += cardW + gap;

        // Card 4: Returns / Refunds
        String retSub = d.returnsCount() == 0 ? "0 Returns recorded" : d.returnsCount() + " returns processed";
        drawCard(cs, bold, reg, x, topY, cardW, cardH,
                "RETURNS / REFUNDS", money(d.returnsValue()), retSub, d.returnsCount() > 0 ? ALERT_DARK : TEXT_MUTED);

        return topY - cardH;
    }

    private static void drawCard(PDPageContentStream cs, PDFont bold, PDFont reg,
                                 float x, float topY, float w, float h,
                                 String title, String val, String sub, Color valColor) throws IOException {
        fillRoundRect(cs, x, topY - h, w, h, 4f, BG_CARD, BORDER_LIGHT, 0.75f);

        // Title
        text(cs, bold, 7f, TEXT_MUTED, x + 8f, topY - 12f, title);

        // Main Value
        text(cs, bold, 12.5f, valColor, x + 8f, topY - 28f, val);

        // Subtitle
        text(cs, reg, 6.8f, TEXT_MUTED, x + 8f, topY - 42f, sub);
    }

    // ─── Cash Drawer Reconciliation ───────────────────────────────────────

    private static float drawDrawerReconciliation(PDPageContentStream cs, PDFont bold, PDFont reg,
                                                  SnapshotData d, float topY) throws IOException {
        float h = 42f;
        fillRoundRect(cs, MARGIN, topY - h, USABLE_W, h, 4f, BG_CARD, BORDER_LIGHT, 0.75f);

        // Title line
        text(cs, bold, 7.5f, NAVY_DARK, MARGIN + 10f, topY - 12f, "CASH DRAWER RECONCILIATION");

        // Operator name if present
        if (d.operatorName() != null && !d.operatorName().isBlank()) {
            rightText(cs, reg, 7f, TEXT_MUTED, MARGIN + USABLE_W - 10f, topY - 12f, "Operator: " + d.operatorName());
        }

        // 6 columns across the box
        float colW = (USABLE_W - 20f) / 6f;
        float yLabels = topY - 24f;
        float yValues = topY - 35f;

        float cx = MARGIN + 10f;
        // Col 1: Opening
        text(cs, reg, 6.5f, TEXT_MUTED, cx, yLabels, "Opening Float");
        text(cs, bold, 8.2f, TEXT_MAIN, cx, yValues, money(d.openingBalance()));
        cx += colW;

        // Col 2: System Cash
        text(cs, reg, 6.5f, TEXT_MUTED, cx, yLabels, "Cash Sales");
        text(cs, bold, 8.2f, TEXT_MAIN, cx, yValues, money(d.systemCash()));
        cx += colW;

        // Col 3: Cash Withdrawn
        BigDecimal withdrawn = d.cashWithdrawn() != null ? d.cashWithdrawn() : BigDecimal.ZERO;
        String withdrawnStr = withdrawn.compareTo(BigDecimal.ZERO) > 0 ? "-" + money(withdrawn) : "Rs. 0.00";
        Color withdrawnCol = withdrawn.compareTo(BigDecimal.ZERO) > 0 ? ALERT_DARK : TEXT_MAIN;
        text(cs, reg, 6.5f, TEXT_MUTED, cx, yLabels, "Cash Withdrawn");
        text(cs, bold, 8.2f, withdrawnCol, cx, yValues, withdrawnStr);
        cx += colW;

        // Col 4: Expected
        BigDecimal expected = (d.openingBalance() != null ? d.openingBalance() : BigDecimal.ZERO)
                .add(d.systemCash() != null ? d.systemCash() : BigDecimal.ZERO)
                .subtract(withdrawn)
                .add(d.cashIn() != null ? d.cashIn() : BigDecimal.ZERO);
        text(cs, reg, 6.5f, TEXT_MUTED, cx, yLabels, "Expected in Drawer");
        text(cs, bold, 8.2f, NAVY_ACCENT, cx, yValues, money(expected));
        cx += colW;

        // Col 5: Actual Counted
        text(cs, reg, 6.5f, TEXT_MUTED, cx, yLabels, "Physical Counted");
        text(cs, bold, 8.2f, TEXT_MAIN, cx, yValues, money(d.countedCash()));
        cx += colW;

        // Col 6: Discrepancy
        BigDecimal diff = d.cashShortExcess() != null ? d.cashShortExcess() : BigDecimal.ZERO;
        boolean balanced = diff.compareTo(BigDecimal.ZERO) == 0;
        String diffStr = balanced ? "Rs. 0.00 (Balanced)" : (diff.compareTo(BigDecimal.ZERO) > 0 ? "+" : "") + money(diff);
        Color diffCol = balanced ? SUCCESS_DARK : ALERT_DARK;

        text(cs, reg, 6.5f, TEXT_MUTED, cx, yLabels, "Cash Discrepancy");
        text(cs, bold, 8.2f, diffCol, cx, yValues, diffStr);

        return topY - h;
    }

    // ─── Payment Tender Breakdown ─────────────────────────────────────────

    private static float drawTenderSection(PDPageContentStream cs, PDFont bold, PDFont reg,
                                           SnapshotData d, float topY) throws IOException {
        float y = topY;
        text(cs, bold, 9f, NAVY_DARK, MARGIN, y, "PAYMENT TENDER BREAKDOWN");
        y -= 6f;

        List<TenderRow> tenders = d.tenders() != null ? d.tenders() : List.of();
        float rowH = 15f;
        float headerH = 16f;

        // Table widths: Mode (190), Transactions (90), Share % (90), Total Amount (161.27)
        float wMode = 190f;
        float wTxn = 90f;
        float wPct = 90f;
        float wAmt = USABLE_W - wMode - wTxn - wPct;

        // Header row
        fillRect(cs, MARGIN, y - headerH, USABLE_W, headerH, BG_TBL_HDR);
        hLine(cs, MARGIN, y - headerH, USABLE_W, BORDER_LIGHT, 0.5f);

        text(cs, bold, 7.5f, NAVY_DARK, MARGIN + 8f, y - 11f, "Payment Mode");
        rightText(cs, bold, 7.5f, NAVY_DARK, MARGIN + wMode + wTxn - 8f, y - 11f, "Transactions");
        rightText(cs, bold, 7.5f, NAVY_DARK, MARGIN + wMode + wTxn + wPct - 8f, y - 11f, "Share %");
        rightText(cs, bold, 7.5f, NAVY_DARK, MARGIN + USABLE_W - 8f, y - 11f, "Amount Collected");
        y -= headerH;

        if (tenders.isEmpty()) {
            fillRect(cs, MARGIN, y - rowH, USABLE_W, rowH, Color.WHITE);
            text(cs, reg, 7.5f, TEXT_MUTED, MARGIN + 8f, y - 11f, "No payment collections recorded for this shift.");
            y -= rowH;
        } else {
            int idx = 0;
            for (TenderRow t : tenders) {
                Color bg = idx % 2 == 1 ? BG_CARD : Color.WHITE;
                fillRect(cs, MARGIN, y - rowH, USABLE_W, rowH, bg);
                hLine(cs, MARGIN, y - rowH, USABLE_W, BORDER_LIGHT, 0.35f);

                text(cs, reg, 7.5f, TEXT_MAIN, MARGIN + 8f, y - 11f, t.mode());
                rightText(cs, reg, 7.5f, TEXT_MAIN, MARGIN + wMode + wTxn - 8f, y - 11f, String.valueOf(t.txnCount()));
                rightText(cs, reg, 7.5f, TEXT_MUTED, MARGIN + wMode + wTxn + wPct - 8f, y - 11f, String.format(Locale.ROOT, "%.1f%%", t.percentage()));
                rightText(cs, bold, 7.5f, NAVY_DARK, MARGIN + USABLE_W - 8f, y - 11f, money(t.amount()));

                y -= rowH;
                idx++;
            }
        }

        // Summary Total Row
        fillRect(cs, MARGIN, y - rowH, USABLE_W, rowH, BG_TBL_HDR);
        hLine(cs, MARGIN, y - rowH, USABLE_W, BORDER_LIGHT, 0.75f);

        int totalTxns = tenders.stream().mapToInt(TenderRow::txnCount).sum();
        text(cs, bold, 7.5f, NAVY_DARK, MARGIN + 8f, y - 11f, "TOTAL COLLECTIONS");
        rightText(cs, bold, 7.5f, NAVY_DARK, MARGIN + wMode + wTxn - 8f, y - 11f, String.valueOf(totalTxns));
        rightText(cs, bold, 7.5f, NAVY_DARK, MARGIN + wMode + wTxn + wPct - 8f, y - 11f, "100.0%");
        rightText(cs, bold, 8f, NAVY_ACCENT, MARGIN + USABLE_W - 8f, y - 11f, money(d.totalCollections()));
        y -= rowH;

        return y;
    }

    // ─── Top Selling Products ─────────────────────────────────────────────

    private static float drawTopProductsSection(PDPageContentStream cs, PDFont bold, PDFont reg,
                                                SnapshotData d, float topY) throws IOException {
        float y = topY;
        text(cs, bold, 9f, NAVY_DARK, MARGIN, y, "TOP PRODUCTS SOLD THIS SHIFT");
        y -= 6f;

        List<TopItemRow> items = d.topItems() != null ? d.topItems() : List.of();
        float rowH = 15f;
        float headerH = 16f;

        // Table widths: # (35), Product Name (286.27), Quantity (90), Value (120)
        float wNum = 35f;
        float wQty = 90f;
        float wVal = 120f;
        float wName = USABLE_W - wNum - wQty - wVal;

        fillRect(cs, MARGIN, y - headerH, USABLE_W, headerH, BG_TBL_HDR);
        hLine(cs, MARGIN, y - headerH, USABLE_W, BORDER_LIGHT, 0.5f);

        text(cs, bold, 7.5f, NAVY_DARK, MARGIN + 8f, y - 11f, "#");
        text(cs, bold, 7.5f, NAVY_DARK, MARGIN + wNum, y - 11f, "Product / Medicine Name");
        rightText(cs, bold, 7.5f, NAVY_DARK, MARGIN + wNum + wName + wQty - 8f, y - 11f, "Units Sold");
        rightText(cs, bold, 7.5f, NAVY_DARK, MARGIN + USABLE_W - 8f, y - 11f, "Sales Value");
        y -= headerH;

        if (items.isEmpty()) {
            fillRect(cs, MARGIN, y - rowH, USABLE_W, rowH, Color.WHITE);
            text(cs, reg, 7.5f, TEXT_MUTED, MARGIN + 8f, y - 11f, "No product sales recorded in this shift.");
            y -= rowH;
        } else {
            int rank = 1;
            for (TopItemRow it : items) {
                Color bg = rank % 2 == 0 ? BG_CARD : Color.WHITE;
                fillRect(cs, MARGIN, y - rowH, USABLE_W, rowH, bg);
                hLine(cs, MARGIN, y - rowH, USABLE_W, BORDER_LIGHT, 0.35f);

                text(cs, reg, 7.5f, TEXT_MUTED, MARGIN + 8f, y - 11f, String.valueOf(rank));
                text(cs, bold, 7.5f, TEXT_MAIN, MARGIN + wNum, y - 11f, truncate(it.name(), 48));
                rightText(cs, reg, 7.5f, TEXT_MAIN, MARGIN + wNum + wName + wQty - 8f, y - 11f, formatQty(it.quantity()));
                rightText(cs, bold, 7.5f, NAVY_DARK, MARGIN + USABLE_W - 8f, y - 11f, money(it.amount()));

                y -= rowH;
                rank++;
            }
        }

        return y;
    }

    // ─── Operational Health & Procurement Strip ────────────────────────────

    private static float drawOperationsStrip(PDPageContentStream cs, PDFont bold, PDFont reg,
                                             SnapshotData d, float topY) throws IOException {
        float h = 55f;
        fillRoundRect(cs, MARGIN, topY - h, USABLE_W, h, 4f, BG_CARD, BORDER_LIGHT, 0.75f);

        float halfW = USABLE_W / 2f;

        // Left Side: Procurement, PO & Shortage Orders
        text(cs, bold, 7.5f, NAVY_DARK, MARGIN + 10f, topY - 11f, "PROCUREMENT, PO & SHORTAGE ORDERS");

        String poStr = d.poOrdersPlacedCount() > 0
                ? "POs Placed: " + d.poOrdersPlacedCount() + " order(s) (" + d.poItemsCount() + " items, " + d.poTotalUnits() + " units across " + d.poVendorsCount() + " vendor" + (d.poVendorsCount() == 1 ? "" : "s") + ")"
                : "POs Placed: 0  |  Shortage Pending: " + d.pendingShortagesCount() + " item(s)";
        text(cs, bold, 6.8f, d.poOrdersPlacedCount() > 0 ? NAVY_ACCENT : TEXT_MUTED, MARGIN + 10f, topY - 22f, poStr);

        String shortageStr = "Shortage Book: " + d.newShortagesLoggedCount() + " logged  |  "
                + d.pendingShortagesCount() + " pending order  |  "
                + d.fulfilledShortagesCount() + " fulfilled today";
        text(cs, reg, 6.8f, TEXT_MAIN, MARGIN + 10f, topY - 33f, shortageStr);

        String billsStr = "Inward Bills: " + d.purchaseInvoicesCount() + " (" + money(d.purchaseTotalAmount()) + ")"
                + "  |  Vendor Paid: " + money(d.vendorPaymentsAmount());
        text(cs, reg, 6.8f, TEXT_MUTED, MARGIN + 10f, topY - 44f, billsStr);

        // Divider
        vLine(cs, MARGIN + halfW, topY - 5f, h - 10f, BORDER_LIGHT, 0.75f);

        // Right Side: Inventory, Patient Orders & Health Watch
        float rx = MARGIN + halfW + 12f;
        text(cs, bold, 7.5f, NAVY_DARK, rx, topY - 11f, "INVENTORY, PATIENT ORDERS & INTEGRITY");

        String lowStockStr = d.lowStockCount() > 0
                ? "Low/Reorder Alert: " + d.lowStockCount() + " items below threshold"
                : "Stock Health: All items above reorder level";
        Color lowColor = d.lowStockCount() > 0 ? ALERT_DARK : SUCCESS_DARK;
        text(cs, bold, 6.8f, lowColor, rx, topY - 22f, lowStockStr);

        String expStr = "Expiry Watch: " + d.expiringBatchesCount() + " batches within 90 days  |  GL Errors: " + d.unresolvedGlErrors();
        text(cs, reg, 6.8f, TEXT_MUTED, rx, topY - 33f, expStr);

        String advStr = "Credit Recovered: " + d.customerCollectionsCount() + " (" + money(d.customerCollectionsAmount()) + ")"
                + (d.advanceOrdersCount() > 0 ? "  |  Advance Orders: " + d.advanceOrdersCount() + " (" + d.advanceOrdersAwaitingProcurement() + " awaiting procurement)" : "");
        text(cs, reg, 6.8f, TEXT_MAIN, rx, topY - 44f, advStr);

        return topY - h;
    }

    // ─── Footer ───────────────────────────────────────────────────────────

    private static void drawFooter(PDPageContentStream cs, PDFont reg, SnapshotData d) throws IOException {
        float fy = MARGIN + 12f;
        hLine(cs, MARGIN, fy + 10f, USABLE_W, BORDER_LIGHT, 0.5f);

        text(cs, reg, 7f, TEXT_MUTED, MARGIN, fy,
                "CredaERP Executive Business Snapshot  |  Generated for Owner Review  |  Confidential");

        String genStr = "Generated: " + (d.generatedAt() != null ? d.generatedAt().format(DATE_TIME_FMT) : "");
        rightText(cs, reg, 7f, TEXT_MUTED, MARGIN + USABLE_W, fy, genStr);
    }

    // ─── Geometry & Drawing Helpers ───────────────────────────────────────

    private static void fillRect(PDPageContentStream cs, float x, float y, float w, float h, Color c) throws IOException {
        cs.setNonStrokingColor(c);
        cs.addRect(x, y, w, h);
        cs.fill();
    }

    private static void fillRoundRect(PDPageContentStream cs, float x, float y, float w, float h,
                                      float r, Color fill, Color stroke, float strokeW) throws IOException {
        cs.setNonStrokingColor(fill);
        cs.setStrokingColor(stroke);
        cs.setLineWidth(strokeW);
        cs.addRect(x, y, w, h);
        cs.fillAndStroke();
    }

    private static void hLine(PDPageContentStream cs, float x, float y, float w, Color c, float lw) throws IOException {
        cs.setStrokingColor(c);
        cs.setLineWidth(lw);
        cs.moveTo(x, y);
        cs.lineTo(x + w, y);
        cs.stroke();
    }

    private static void vLine(PDPageContentStream cs, float x, float y, float h, Color c, float lw) throws IOException {
        cs.setStrokingColor(c);
        cs.setLineWidth(lw);
        cs.moveTo(x, y);
        cs.lineTo(x, y - h);
        cs.stroke();
    }

    private static void text(PDPageContentStream cs, PDFont font, float sz, Color c,
                             float x, float y, String s) throws IOException {
        String clean = sanitize(s);
        cs.beginText();
        cs.setFont(font, sz);
        cs.setNonStrokingColor(c);
        cs.newLineAtOffset(x, y);
        cs.showText(clean);
        cs.endText();
    }

    private static void rightText(PDPageContentStream cs, PDFont font, float sz, Color c,
                                  float rightX, float y, String s) throws IOException {
        String clean = sanitize(s);
        float w = textWidth(font, sz, clean);
        text(cs, font, sz, c, rightX - w, y, clean);
    }

    private static float textWidth(PDFont font, float sz, String s) {
        try {
            return font.getStringWidth(sanitize(s)) / 1000f * sz;
        } catch (Exception e) {
            return s.length() * sz * 0.55f;
        }
    }

    private static String sanitize(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            if (ch == '\u20B9') { // Rupee symbol
                sb.append("Rs. ");
            } else if (ch == '\u2014' || ch == '\u2013') { // em/en dash
                sb.append("-");
            } else if (ch == '\u2022') { // bullet
                sb.append("*");
            } else if (ch == '\u201C' || ch == '\u201D') { // smart double quotes
                sb.append("\"");
            } else if (ch == '\u2018' || ch == '\u2019') { // smart single quotes
                sb.append("'");
            } else if (ch >= 32 && ch <= 126) { // standard printable ASCII
                sb.append(ch);
            } else if (ch == '\t' || ch == '\n' || ch == '\r') {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    private static String money(BigDecimal b) {
        if (b == null) return "Rs. 0.00";
        return String.format(Locale.ROOT, "Rs. %,.2f", b);
    }

    private static String formatQty(BigDecimal q) {
        if (q == null) return "0";
        if (q.stripTrailingZeros().scale() <= 0) {
            return String.format(Locale.ROOT, "%,d", q.longValue());
        }
        return String.format(Locale.ROOT, "%,.2f", q);
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max - 3) + "..." : s;
    }
}
