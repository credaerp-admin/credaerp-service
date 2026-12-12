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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates a thermal-printer-ready PDF for 80mm roll paper.
 *
 * <p>80mm paper = 226.77 pt width at 72 DPI.
 * The page height is computed dynamically from content so it prints as one
 * continuous strip — no forced page breaks mid-receipt on most thermal drivers.
 *
 * <p>Design rules for thermal:
 * <ul>
 *   <li>Monochrome only — no colour fills</li>
 *   <li>Narrow 3-column item table: Item+Qty | Rate | Amount</li>
 *   <li>All text centre-aligned for shop header</li>
 *   <li>Dashed dividers instead of graphical borders</li>
 *   <li>Large bold Grand Total for legibility at the counter</li>
 * </ul>
 */
public final class ThermalPdfExporter {

    /** 80 mm in points (1 pt = 1/72 inch, 1 inch = 25.4 mm) */
    private static final float PAGE_W     = 80f / 25.4f * 72f;   // ≈ 226.77 pt
    private static final float MARGIN     = 12f;
    private static final float CONTENT_W  = PAGE_W - MARGIN * 2;

    private static final float NAME_SZ    = 11f;
    private static final float BODY_SZ    = 8f;
    private static final float SMALL_SZ   = 7f;
    private static final float TOTAL_SZ   = 10f;
    private static final float GRAND_SZ   = 13f;
    private static final float LINE_GAP   = 2.8f;

    private static final Color BLACK      = Color.BLACK;
    private static final Color GREY       = Color.BLACK;

    private ThermalPdfExporter() {}

    // ─── Public API ───────────────────────────────────────────────────────

    /**
     * Export a {@link TransactionPrintDocument} as an 80mm thermal PDF.
     * The page height is set to exactly fit the content.
     */
    public static void export(TransactionPrintDocument doc,
                              CompanySettings settings,
                              File file) throws IOException {
        if (doc == null || file == null) throw new IllegalArgumentException("Null args");

        // --- First pass: measure total height ---
        try (PDDocument pdf = new PDDocument()) {
            Fonts f = Fonts.load(pdf);
            float totalH = measureTotalHeight(doc, settings, f);
            // Add small bottom margin
            totalH += MARGIN + 10f;

            PDRectangle size = new PDRectangle(PAGE_W, totalH);
            PDPage pg = new PDPage(size);
            pdf.addPage(pg);

            try (PDPageContentStream cs = new PDPageContentStream(pdf, pg)) {
                float y = totalH - MARGIN;
                y = drawShopHeader(cs, settings, f, y);
                y = drawDocTitle(cs, doc, f, y);
                y = drawDivider(cs, y);
                y = drawMetaLines(cs, doc, settings, f, y);
                y = drawDivider(cs, y);

                if (doc.hasTable()) {
                    y = drawItemsHeader(cs, f, y);
                    y = drawDivider(cs, y);
                    y = drawItems(cs, doc, f, y);
                    y = drawDivider(cs, y);
                }

                y = drawTotals(cs, doc, f, y);
                y = drawDivider(cs, y);
                y = drawGrandTotal(cs, doc, f, y);
                y = drawDivider(cs, y);
                drawFooter(cs, settings, f, y);
            }
            pdf.save(file);
        }
    }

    // ─── Section Renderers ───────────────────────────────────────────────

    private static float drawShopHeader(PDPageContentStream cs, CompanySettings settings,
                                        Fonts f, float y) throws IOException {
        String name = settings != null && settings.getPharmacyName() != null
                && !settings.getPharmacyName().isBlank() ? settings.getPharmacyName() : com.saitech.pos.util.FeatureFlags.getBrandName();
        y = centred(cs, f.bold, NAME_SZ, BLACK, y, name);

        String addr = settings != null ? nul(settings.getFullAddress(), "") : "";
        if (!addr.isBlank()) {
            for (String l : wrapText(addr, f.body, SMALL_SZ, CONTENT_W))
                y = centred(cs, f.body, SMALL_SZ, GREY, y, l);
        }
        String phone = settings != null ? nul(settings.getPhone(), "") : "";
        if (!phone.isBlank()) y = centred(cs, f.body, SMALL_SZ, GREY, y, "Tel: " + phone);

        String gstin = settings != null ? nul(settings.getRegulatoryLine(), "") : "";
        if (!gstin.isBlank()) y = centred(cs, f.body, SMALL_SZ, GREY, y, gstin);
        return y;
    }

    private static float drawDocTitle(PDPageContentStream cs, TransactionPrintDocument doc,
                                      Fonts f, float y) throws IOException {
        y -= 3f;
        y = centred(cs, f.bold, BODY_SZ + 1f, BLACK, y, "** " + doc.title().toUpperCase() + " **");
        return y;
    }

    private record ResolvedIndices(int nameIdx, int qtyIdx, int rateIdx, int discountIdx, int amountIdx) {}

    private static ResolvedIndices resolveIndices(TransactionPrintDocument doc) {
        int name = -1, qty = -1, rate = -1, discount = -1, amt = -1;
        List<TransactionPrintDocument.Column> cols = doc.columns();
        for (int i = 0; i < cols.size(); i++) {
            String title = cols.get(i).title().toLowerCase();
            if (name == -1 && (title.contains("item") || title.contains("desc"))) {
                name = i;
            } else if (qty == -1 && title.contains("qty")) {
                qty = i;
            } else if (rate == -1 && (title.contains("rate") || title.contains("mrp") || title.contains("d.price") || title.contains("price"))) {
                rate = i;
            } else if (discount == -1 && title.contains("disc")) {
                discount = i;
            } else if (title.contains("total") || title.contains("amount")) {
                amt = i; // keep last match (final amount)
            }
        }
        if (name == -1) name = cols.size() > 1 ? 1 : 0;
        if (qty == -1) qty = cols.size() > 8 ? 8 : (cols.size() > 4 ? 4 : -1);
        if (rate == -1) rate = cols.size() > 7 ? 7 : (cols.size() > 3 ? 3 : -1);
        if (amt == -1) amt = Math.max(0, cols.size() - 1);
        return new ResolvedIndices(name, qty, rate, discount, amt);
    }

    private static float drawMetaLines(PDPageContentStream cs, TransactionPrintDocument doc,
                                       CompanySettings settings, Fonts f, float y) throws IOException {
        for (TransactionPrintDocument.InfoField field : doc.infoFields()) {
            if (field.value() == null || field.value().isBlank() || "-".equals(field.value().trim())) {
                continue;
            }
            String line = field.label() + ": " + field.value();
            for (String wl : wrapText(line, f.body, SMALL_SZ, CONTENT_W))
                y = left(cs, f.body, SMALL_SZ, BLACK, y, wl);
        }
        return y;
    }

    private static float drawItemsHeader(PDPageContentStream cs, Fonts f, float y) throws IOException {
        // 3-column header: Item / Qty | Rate | Amount
        float[] ws = colWidths();
        y -= 2f;
        y = drawThreeCol(cs, f.bold, SMALL_SZ, BLACK, y, ws, "Item / Qty", "Rate", "Amount");
        return y;
    }

    private static float drawItems(PDPageContentStream cs, TransactionPrintDocument doc,
                                   Fonts f, float y) throws IOException {
        ResolvedIndices idx = resolveIndices(doc);
        float[] ws = colWidths();
        for (List<String> row : doc.rows()) {
            String itemDetail = idx.nameIdx >= 0 && row.size() > idx.nameIdx ? row.get(idx.nameIdx) : (!row.isEmpty() ? row.get(0) : "-");
            String qty        = idx.qtyIdx >= 0 && row.size() > idx.qtyIdx ? row.get(idx.qtyIdx) : "";
            String rate       = idx.rateIdx >= 0 && row.size() > idx.rateIdx ? row.get(idx.rateIdx) : "-";
            String discount   = idx.discountIdx >= 0 && row.size() > idx.discountIdx ? row.get(idx.discountIdx) : "";
            String net        = idx.amountIdx >= 0 && row.size() > idx.amountIdx ? row.get(idx.amountIdx) : (!row.isEmpty() ? row.get(row.size() - 1) : "-");

            // Combine item name + qty for first column
            String col0 = itemDetail.split("\n")[0]; // just item name
            if (!qty.isBlank()) col0 += " (x" + qty.trim() + ")";
            if (!discount.isBlank() && !"0%".equalsIgnoreCase(discount.trim()) && !"0.00%".equalsIgnoreCase(discount.trim())) {
                col0 += " [Disc " + discount.trim() + "]";
            }

            List<String> col0Lines = wrapText(col0, f.body, SMALL_SZ, ws[0] - 2f);
            String rateFirst = rate.split("\n")[0]; // just first line (e.g. "MRP: Rs. X")

            // Print item name lines left-aligned in col0, rate and net right-aligned
            for (int li = 0; li < col0Lines.size(); li++) {
                String c0 = col0Lines.get(li);
                String c1 = li == 0 ? rateFirst : "";
                String c2 = li == 0 ? net : "";
                y = drawThreeCol(cs, f.body, SMALL_SZ, BLACK, y, ws, c0, c1, c2);
            }
        }
        return y;
    }

    private static float drawTotals(PDPageContentStream cs, TransactionPrintDocument doc,
                                    Fonts f, float y) throws IOException {
        for (TransactionPrintDocument.TotalLine tl : doc.totals()) {
            y = labelValueLine(cs, f, SMALL_SZ, y, tl.label(), PrintDesignSupport.formatCurrency(tl.amount()));
        }
        return y;
    }

    private static float drawGrandTotal(PDPageContentStream cs, TransactionPrintDocument doc,
                                        Fonts f, float y) throws IOException {
        y -= 2f;
        y = labelValueLine(cs, f, TOTAL_SZ, y, doc.emphasisLabel().toUpperCase(),
                PrintDesignSupport.formatCurrency(doc.emphasisValue()));
        // Amount word
        String words = amountInWords(doc.emphasisValue());
        if (!words.isEmpty()) {
            for (String l : wrapText("(" + words + " only)", f.body, SMALL_SZ, CONTENT_W))
                y = centred(cs, f.body, SMALL_SZ, GREY, y, l);
        }
        return y;
    }

    private static float drawFooter(PDPageContentStream cs, CompanySettings settings,
                                    Fonts f, float y) throws IOException {
        y -= 2f;
        String terms = settings != null ? nul(settings.getTermsConditions(), "") : "";
        if (!terms.isBlank())
            for (String l : wrapText(terms, f.body, SMALL_SZ, CONTENT_W))
                y = centred(cs, f.body, SMALL_SZ, GREY, y, l);

        String footer = settings != null ? nul(settings.getEffectiveFooter(), "") : "";
        if (!footer.isBlank())
            for (String l : wrapText(footer, f.body, SMALL_SZ, CONTENT_W))
                y = centred(cs, f.body, SMALL_SZ, GREY, y, l);

        y = centred(cs, f.body, SMALL_SZ, GREY, y, "Thank you for visiting!");
        y = centred(cs, f.body, SMALL_SZ, GREY, y,
                "Printed: " + PrintDesignSupport.formatDate(LocalDateTime.now()));
        return y;
    }

    // ─── Height Measurement (dry-run) ─────────────────────────────────────

    private static float measureTotalHeight(TransactionPrintDocument doc,
                                            CompanySettings settings, Fonts f) throws IOException {
        float h = MARGIN;
        // Shop header
        String name = settings != null ? nul(settings.getPharmacyName(), com.saitech.pos.util.FeatureFlags.getBrandName()) : com.saitech.pos.util.FeatureFlags.getBrandName();
        h += lh(NAME_SZ) + lh(SMALL_SZ) * 3 + 3f; // name + 3 meta lines
        h += lh(BODY_SZ + 1f) + 3f; // doc title

        // meta fields
        for (var field : doc.infoFields()) {
            if (field.value() == null || field.value().isBlank() || "-".equals(field.value().trim())) {
                continue;
            }
            h += wrapText(field.label() + ": " + field.value(), f.body, SMALL_SZ, CONTENT_W).size() * lh(SMALL_SZ);
        }

        // items
        if (doc.hasTable()) {
            h += lh(SMALL_SZ) + 4f; // header
            ResolvedIndices idx = resolveIndices(doc);
            float[] ws = colWidths();
            for (List<String> row : doc.rows()) {
                String itemDetail = idx.nameIdx >= 0 && row.size() > idx.nameIdx ? row.get(idx.nameIdx) : (!row.isEmpty() ? row.get(0) : "-");
                String qty        = idx.qtyIdx >= 0 && row.size() > idx.qtyIdx ? row.get(idx.qtyIdx) : "";
                String col0 = itemDetail.split("\n")[0] + (!qty.isBlank() ? " (x" + qty.trim() + ")" : "");
                h += wrapText(col0, f.body, SMALL_SZ, ws[0] - 2f).size() * lh(SMALL_SZ) + 1f;
            }
        }
        // totals
        h += doc.totals().size() * lh(SMALL_SZ);
        h += lh(TOTAL_SZ) + lh(SMALL_SZ) * 2 + 6f; // grand total + words

        // footer
        h += lh(SMALL_SZ) * 6; // terms + footer + thank you + date
        h += 8f * 7;            // 7 dividers × ~8pt each
        return h;
    }

    // ─── Layout Helpers ──────────────────────────────────────────────────

    /** Fixed column widths for 3-column thermal table (total = CONTENT_W) */
    private static float[] colWidths() {
        float c2 = 50f, c1 = 42f, c0 = CONTENT_W - c1 - c2;
        return new float[]{c0, c1, c2};
    }

    private static float drawThreeCol(PDPageContentStream cs, PDFont font, float sz, Color color,
                                      float y, float[] ws, String c0, String c1, String c2)
            throws IOException {
        float x = MARGIN;
        // col 0: left-align
        txt(cs, font, sz, color, x, y, c0);
        // col 1: right-align (rate)
        rtxt(cs, font, sz, color, x + ws[0] + ws[1], y, c1);
        // col 2: right-align (amount)
        rtxt(cs, font, sz, color, MARGIN + CONTENT_W, y, c2);
        return y - lh(sz);
    }

    private static float labelValueLine(PDPageContentStream cs, Fonts f, float sz,
                                        float y, String label, String value) throws IOException {
        txt(cs, f.bold, sz, BLACK, MARGIN, y, label);
        rtxt(cs, f.bold, sz, BLACK, MARGIN + CONTENT_W, y, value);
        return y - lh(sz);
    }

    private static float centred(PDPageContentStream cs, PDFont font, float sz, Color color,
                                 float y, String text) throws IOException {
        String s = san(nul(text, ""));
        float tw = tw(font, sz, s);
        float x = MARGIN + (CONTENT_W - tw) / 2f;
        return txt(cs, font, sz, color, x, y, s);
    }

    private static float left(PDPageContentStream cs, PDFont font, float sz, Color color,
                              float y, String text) throws IOException {
        return txt(cs, font, sz, color, MARGIN, y, text);
    }

    private static float drawDivider(PDPageContentStream cs, float y) throws IOException {
        y -= 3f;
        String dash = "- - - - - - - - - - - - - - - - - - - - - - - - - - - -";
        txt(cs, null, SMALL_SZ, GREY, MARGIN, y, ""); // ensure state is clean
        // Draw as dashes using repeated short string segments that fit
        float x = MARGIN;
        cs.beginText();
        cs.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, SMALL_SZ);
        cs.setNonStrokingColor(GREY);
        cs.newLineAtOffset(x, y);
        // Trim dash string to fit within content width
        String d = dash;
        while (!d.isEmpty()) {
            try {
                float w = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD
                        .getStringWidth(d) / 1000f * SMALL_SZ;
                if (w <= CONTENT_W) break;
                d = d.substring(0, d.length() - 1).trim();
            } catch (Exception e) { break; }
        }
        cs.showText(d);
        cs.endText();
        return y - lh(SMALL_SZ);
    }

    // ─── Draw Primitives ─────────────────────────────────────────────────

    private static float txt(PDPageContentStream cs, PDFont font, float sz, Color c,
                             float x, float y, String raw) throws IOException {
        if (font == null) return y;
        String s = san(nul(raw, ""));
        if (s.isEmpty()) return y - lh(sz);
        PdfFontSupport.showHeavyText(cs, font, sz, c, x, y, s);
        return y - lh(sz);
    }

    private static void rtxt(PDPageContentStream cs, PDFont font, float sz, Color c,
                              float rx, float y, String raw) throws IOException {
        String s = san(nul(raw, ""));
        if (s.isEmpty() || font == null) return;
        txt(cs, font, sz, c, rx - tw(font, sz, s), y, s);
    }

    // ─── Text Measurement & Wrapping ─────────────────────────────────────

    private static float tw(PDFont font, float sz, String t) throws IOException {
        try { return font.getStringWidth(san(nul(t, ""))) / 1000f * sz; }
        catch (Exception ignored) { return t.length() * sz * 0.45f; }
    }

    private static float lh(float sz) { return sz + LINE_GAP; }

    private static List<String> wrapText(String raw, PDFont font, float sz, float maxW)
            throws IOException {
        String s = san(nul(raw, "")).replace('\r', ' ');
        List<String> out = new ArrayList<>();
        for (String p : s.split("\n")) wrapPara(p, font, sz, maxW, out);
        if (out.isEmpty()) out.add("");
        return out;
    }

    private static void wrapPara(String para, PDFont font, float sz, float mw, List<String> out)
            throws IOException {
        String s = para == null ? "" : para.trim();
        if (s.isEmpty()) { out.add(""); return; }
        StringBuilder cur = new StringBuilder();
        for (String word : s.split("\\s+")) {
            if (cur.length() == 0) { appendW(font, sz, mw, out, cur, word); continue; }
            String cand = cur + " " + word;
            if (tw(font, sz, cand) <= mw) cur.append(' ').append(word);
            else { out.add(cur.toString()); cur.setLength(0); appendW(font, sz, mw, out, cur, word); }
        }
        if (cur.length() > 0) out.add(cur.toString());
    }

    private static void appendW(PDFont font, float sz, float mw, List<String> out,
                                 StringBuilder cur, String word) throws IOException {
        if (tw(font, sz, word) <= mw) { cur.append(word); return; }
        StringBuilder frag = new StringBuilder();
        for (char ch : word.toCharArray()) {
            if (tw(font, sz, frag + String.valueOf(ch)) > mw && frag.length() > 0) {
                out.add(frag.toString()); frag.setLength(0);
            }
            frag.append(ch);
        }
        cur.append(frag);
    }

    // ─── Amount In Words (Indian system, simple) ──────────────────────────

    private static String amountInWords(java.math.BigDecimal amount) {
        if (amount == null) return "";
        try {
            long rupees = amount.longValue();
            if (rupees < 0 || rupees > 9_99_99_999L) return "";
            return toWords(rupees) + " Rupees";
        } catch (Exception e) { return ""; }
    }

    private static final String[] ONES = {
        "", "One","Two","Three","Four","Five","Six","Seven","Eight","Nine",
        "Ten","Eleven","Twelve","Thirteen","Fourteen","Fifteen","Sixteen",
        "Seventeen","Eighteen","Nineteen"
    };
    private static final String[] TENS = {
        "","","Twenty","Thirty","Forty","Fifty","Sixty","Seventy","Eighty","Ninety"
    };

    private static String toWords(long n) {
        if (n == 0) return "Zero";
        StringBuilder sb = new StringBuilder();
        if (n >= 1_00_00_000) { sb.append(toWords(n / 1_00_00_000)).append(" Crore "); n %= 1_00_00_000; }
        if (n >= 1_00_000)   { sb.append(toWords(n / 1_00_000)).append(" Lakh ");   n %= 1_00_000;   }
        if (n >= 1_000)      { sb.append(toWords(n / 1_000)).append(" Thousand "); n %= 1_000;      }
        if (n >= 100)        { sb.append(toWords(n / 100)).append(" Hundred ");    n %= 100;        }
        if (n >= 20)         { sb.append(TENS[(int)(n/10)]); if (n%10 != 0) sb.append("-").append(ONES[(int)(n%10)]); }
        else if (n > 0)      { sb.append(ONES[(int) n]); }
        return sb.toString().trim();
    }

    // ─── Util ─────────────────────────────────────────────────────────────

    private static String nul(String v, String fb) { return (v == null || v.isBlank()) ? fb : v.trim(); }

    private static String san(String v) {
        if (v == null) return "";
        StringBuilder sb = new StringBuilder();
        for (char c : v.toCharArray())
            if (!Character.isISOControl(c) || c == '\t' || c == '\n') sb.append(c == '\t' ? ' ' : c);
        return sb.toString();
    }

    // ─── Inner Types ─────────────────────────────────────────────────────

    private record Fonts(PDFont body, PDFont bold) {
        static Fonts load(PDDocument pdf) throws IOException {
            PDFont print = PdfFontSupport.loadBold(pdf);
            return new Fonts(print, print);
        }
    }
}
