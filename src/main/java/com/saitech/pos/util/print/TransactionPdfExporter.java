package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;

import java.awt.Color;
import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates industry-standard, fully-vectorised A4 PDFs for all transaction types.
 * No rasterisation / no snapshots — every character is drawn as searchable vector text.
 */
public final class TransactionPdfExporter {

    private static final float SHOP_SIZE  = 23f, TITLE_SIZE  = 12f, BODY_SIZE = 8.25f;
    private static final float SMALL_SIZE = 7.5f, HDR_SIZE   = 8.25f, LBL_SIZE = 7.2f;
    private static final float EMPH_SIZE  = 20f;
    private static final float MARGIN     = 28f, LINE_GAP = 3.2f;
    private static final float CPX        = 6f,  CPY = 7f, INFO_GAP = 8f;
    private static final float FOOT_SPACE = 32f, SIG_H = 72f;

    private static final Color HDR_FILL  = new Color(245, 248, 250), ROW_ALT   = new Color(251, 253, 254);
    private static final Color BOX_FILL  = new Color(246, 249, 251), NOTICE_BG = new Color(255, 248, 244);
    private static final Color BORDER    = new Color(217, 227, 234), RULE      = new Color(217, 227, 234);
    private static final Color INK       = new Color(0, 0, 0),       MUTED     = new Color(0, 0, 0);

    private TransactionPdfExporter() {}

    // ─── Public API ────────────────────────────────────────────────────────

    public static void export(TransactionPrintDocument doc, CompanySettings settings, File file)
            throws IOException {
        if (doc == null || file == null) throw new IllegalArgumentException("Null args");
        try (PDDocument pdf = new PDDocument()) {
            Fonts f = Fonts.load(pdf);
            float avail = PDRectangle.A4.getWidth() - MARGIN * 2;
            List<Float> cw = normWidths(doc.columns(), avail);
            int pn = 1;
            PageCtx pg = newPage(pdf, settings, doc, f, cw, pn, true);

            if (doc.hasTable()) {
                for (int ri = 0; ri < doc.rows().size(); ri++) {
                    RowLayout rl = rowLayout(doc.rows().get(ri), cw, f.body, BODY_SIZE);
                    if (pg.y() - rl.h() < MARGIN + FOOT_SPACE + 130f) {
                        pg.close(); pg = newPage(pdf, settings, doc, f, cw, ++pn, false);
                    }
                    drawDataRow(pg.cs(), pg.y(), doc.rows().get(ri), cw, rl, doc.columns(), f, ri);
                    pg.down(rl.h());
                }
            }
            float fh = footerH(doc, f);
            if (pg.y() - fh < MARGIN + FOOT_SPACE) {
                pg.close(); pg = newPage(pdf, settings, doc, f, cw, ++pn, false);
            }
            float y = pg.y();
            y = drawTotals(pg.cs(), doc, f, y);
            y = drawNotice(pg.cs(), doc, f, y);
            y = drawNotes(pg.cs(), doc, f, y);
            drawSig(pg.cs(), settings, f, y);
            pg.close();
            pdf.save(file);
        }
    }

    // ─── Page ────────────────────────────────────────────────────────────

    private static PageCtx newPage(PDDocument pdf, CompanySettings s, TransactionPrintDocument doc,
                                   Fonts f, List<Float> cw, int pn, boolean first) throws IOException {
        PDPage pg = new PDPage(PDRectangle.A4);
        pdf.addPage(pg);
        PDPageContentStream cs = new PDPageContentStream(pdf, pg);
        float y = pg.getMediaBox().getHeight() - MARGIN;
        y = drawHeader(cs, s, doc, f, y, pn, first);
        if (!doc.infoFields().isEmpty()) { y -= 7f; y = drawInfoGrid(cs, doc.infoFields(), f, y, first); }
        if (doc.hasTable()) {
            y -= 10f;
            y = txt(cs, f.bold, 10f, INK, MARGIN, y, doc.tableTitle());
            y -= 4f;
            List<String> hdrVals = doc.columns().stream().map(TransactionPrintDocument.Column::title).toList();
            RowLayout hl = rowLayout(hdrVals, cw, f.bold, HDR_SIZE);
            y = drawHdrRow(cs, y, cw, hl, f);
        }
        drawPageFtr(cs, f, pn);
        return new PageCtx(cs, y - 1f);
    }

    // ─── Header ──────────────────────────────────────────────────────────

    private static float drawHeader(PDPageContentStream cs, CompanySettings s,
                                    TransactionPrintDocument doc, Fonts f,
                                    float y, int pn, boolean first) throws IOException {
        Color accent = accentColor(doc.accentColor());
        float w = PDRectangle.A4.getWidth() - MARGIN * 2;
        cs.setNonStrokingColor(accent); cs.addRect(MARGIN, y - 4f, w, 4f); cs.fill();
        y -= (SHOP_SIZE + 6f);
        y = txt(cs, f.bold, SHOP_SIZE, INK, MARGIN, y, safe(s, CompanySettings::getPharmacyName, com.saitech.pos.util.FeatureFlags.getBrandName()));
        String addr = safe(s, CompanySettings::getFullAddress, "");
        if (!addr.isBlank()) y = wrap(cs, f.body, SMALL_SIZE, MUTED, MARGIN, y - 1f, w, addr);
        String contact = join(s != null ? s.getPhone() : null, s != null ? s.getEmail() : null,
                s != null ? s.getWebsite() : null);
        if (!contact.isBlank()) y = wrap(cs, f.body, SMALL_SIZE, MUTED, MARGIN, y - 1f, w, contact);
        String compliance = s != null ? safe(s, CompanySettings::getRegulatoryLine, "") : "";
        if (!compliance.isBlank()) y = wrap(cs, f.body, SMALL_SIZE, MUTED, MARGIN, y - 1f, w, compliance);
        y -= 5f; hLine(cs, MARGIN, y, w, RULE); y -= 8f;
        y = txt(cs, f.bold, TITLE_SIZE, INK, MARGIN, y, doc.title().toUpperCase());
        rtxt(cs, f.body, SMALL_SIZE, MUTED, PDRectangle.A4.getWidth() - MARGIN, y + lh(TITLE_SIZE), "Page " + pn);
        if (!first) { y -= 3f; y = wrap(cs, f.body, SMALL_SIZE, MUTED, MARGIN, y, w, "Continued from previous page."); }
        return y;
    }

    // ─── Info Grid ───────────────────────────────────────────────────────

    private static float drawInfoGrid(PDPageContentStream cs,
                                      List<TransactionPrintDocument.InfoField> fields,
                                      Fonts f, float topY, boolean first) throws IOException {
        List<TransactionPrintDocument.InfoField> filtered = fields.stream()
                .filter(fld -> fld != null && fld.value() != null && !fld.value().isBlank() && !"-".equals(fld.value().trim()))
                .toList();
        List<TransactionPrintDocument.InfoField> vis = filtered;
        if (!first && filtered.size() > 4) {
            vis = new ArrayList<>(filtered.subList(0, 4));
            vis.add(new TransactionPrintDocument.InfoField("Status", "Continuation page"));
        }
        float tableW = PDRectangle.A4.getWidth() - MARGIN * 2;
        float colW = (tableW - INFO_GAP) / 2f;
        float y = topY;
        for (int i = 0; i < vis.size(); i += 2) {
            var L = vis.get(i); var R = i + 1 < vis.size() ? vis.get(i + 1) : null;
            BoxLayout lb = bxl(L, colW, f), rb = R != null ? bxl(R, colW, f) : null;
            float rh = Math.max(lb.h(), rb != null ? rb.h() : lb.h());
            drawBox(cs, lb, f, MARGIN, y, colW, rh);
            if (rb != null) drawBox(cs, rb, f, MARGIN + colW + INFO_GAP, y, colW, rh);
            y -= rh + 6f;
        }
        return y;
    }

    private static BoxLayout bxl(TransactionPrintDocument.InfoField field, float cw, Fonts f) throws IOException {
        List<String> lines = wrapText(field.value(), f.body, BODY_SIZE, cw - 16f);
        float h = 8f + lh(LBL_SIZE) + 3f + lines.size() * lh(BODY_SIZE) + 7f;
        return new BoxLayout(field.label(), lines, h);
    }

    private static void drawBox(PDPageContentStream cs, BoxLayout box, Fonts f,
                                float x, float topY, float w, float h) throws IOException {
        fillStroke(cs, x, topY - h, w, h, BOX_FILL, BORDER);
        float ty = topY - 9f;
        ty = txt(cs, f.bold, LBL_SIZE, MUTED, x + 8f, ty, box.label().toUpperCase());
        ty -= 2f;
        for (String line : box.lines()) ty = txt(cs, f.body, BODY_SIZE, INK, x + 8f, ty, line);
    }

    // ─── Table Rows ──────────────────────────────────────────────────────

    private static float drawHdrRow(PDPageContentStream cs, float topY, List<Float> ws,
                                    RowLayout rl, Fonts f) throws IOException {
        cs.setNonStrokingColor(HDR_FILL); cs.addRect(MARGIN, topY - rl.h(), sum(ws), rl.h()); cs.fill();
        float x = MARGIN;
        for (int i = 0; i < ws.size(); i++) {
            float w = ws.get(i);
            cellBorder(cs, x, topY, w, rl.h());
            cellTxt(cs, x, topY, w, rl.h(), rl.lines().get(i), f.bold, HDR_SIZE, MUTED, false);
            x += w;
        }
        return topY - rl.h();
    }

    private static void drawDataRow(PDPageContentStream cs, float topY, List<String> row,
                                    List<Float> ws, RowLayout rl, List<TransactionPrintDocument.Column> cols,
                                    Fonts f, int ri) throws IOException {
        if (ri % 2 == 1) { cs.setNonStrokingColor(ROW_ALT); cs.addRect(MARGIN, topY - rl.h(), sum(ws), rl.h()); cs.fill(); }
        float x = MARGIN;
        for (int i = 0; i < ws.size(); i++) {
            float w = ws.get(i);
            cellBorder(cs, x, topY, w, rl.h());
            boolean num = i < cols.size() && cols.get(i).numeric();
            String raw = i < row.size() ? row.get(i) : "";
            searchableCellTxt(cs, x, topY, raw, f.body, BODY_SIZE);
            cellTxt(cs, x, topY, w, rl.h(), rl.lines().get(i), f.body, BODY_SIZE, INK, num);
            x += w;
        }
    }

    // ─── Totals ──────────────────────────────────────────────────────────

    private static float drawTotals(PDPageContentStream cs, TransactionPrintDocument doc,
                                    Fonts f, float topY) throws IOException {
        float tableW = PDRectangle.A4.getWidth() - MARGIN * 2;
        float bw = Math.min(tableW, 240f), bx = PDRectangle.A4.getWidth() - MARGIN - bw;
        float rh = lh(BODY_SIZE) + 4f;
        float bh = 12f + doc.totals().size() * rh + 2f + lh(SMALL_SIZE) + lh(EMPH_SIZE) + 14f;
        fillStroke(cs, bx, topY - bh, bw, bh, BOX_FILL, BORDER);
        float y = topY - 12f;
        for (var tl : doc.totals()) {
            txt(cs, f.body, BODY_SIZE, MUTED, bx + 10f, y, tl.label());
            rtxt(cs, f.body, BODY_SIZE, INK, bx + bw - 10f, y, PrintDesignSupport.formatCurrency(tl.amount()));
            y -= rh;
        }
        if (!doc.totals().isEmpty()) { hLine(cs, bx + 10f, y + rh / 2, bw - 20f, RULE); y -= 4f; }
        txt(cs, f.bold, SMALL_SIZE, MUTED, bx + 10f, y, doc.emphasisLabel().toUpperCase());
        y -= lh(SMALL_SIZE) + 1f;
        rtxt(cs, f.bold, EMPH_SIZE, INK, bx + bw - 10f, y, PrintDesignSupport.formatCurrency(doc.emphasisValue()));
        return topY - bh - 12f;
    }

    // ─── Notice / Notes ──────────────────────────────────────────────────

    private static float drawNotice(PDPageContentStream cs, TransactionPrintDocument doc,
                                    Fonts f, float topY) throws IOException {
        if (!doc.hasNotice()) return topY;
        float w = PDRectangle.A4.getWidth() - MARGIN * 2;
        List<String> bl = wrapText(doc.noticeBody(), f.body, SMALL_SIZE, w - 18f);
        float h = 12f + lh(HDR_SIZE) + 4f + bl.size() * lh(SMALL_SIZE) + 10f;
        fillStroke(cs, MARGIN, topY - h, w, h, NOTICE_BG, BORDER);
        float y = topY - 11f;
        y = txt(cs, f.bold, HDR_SIZE, INK, MARGIN + 10f, y, doc.noticeTitle());
        y -= 3f;
        for (String l : bl) y = txt(cs, f.body, SMALL_SIZE, INK, MARGIN + 10f, y, l);
        return topY - h - 10f;
    }

    private static float drawNotes(PDPageContentStream cs, TransactionPrintDocument doc,
                                   Fonts f, float topY) throws IOException {
        if (!doc.hasNotes()) return topY;
        float w = PDRectangle.A4.getWidth() - MARGIN * 2;
        List<String> lines = new ArrayList<>();
        for (String n : doc.noteLines()) lines.addAll(wrapText(n, f.body, SMALL_SIZE, w - 18f));
        float h = 12f + lh(HDR_SIZE) + 4f + lines.size() * lh(SMALL_SIZE) + 10f;
        fillStroke(cs, MARGIN, topY - h, w, h, BOX_FILL, BORDER);
        float y = topY - 11f;
        y = txt(cs, f.bold, HDR_SIZE, INK, MARGIN + 10f, y, doc.notesTitle());
        y -= 3f;
        for (String l : lines) y = txt(cs, f.body, SMALL_SIZE, MUTED, MARGIN + 10f, y, l);
        return topY - h - 10f;
    }

    // ─── Signature ───────────────────────────────────────────────────────

    private static void drawSig(PDPageContentStream cs, CompanySettings s, Fonts f, float topY)
            throws IOException {
        float w = 200f, x = PDRectangle.A4.getWidth() - MARGIN - w;
        float bt = Math.max(topY, MARGIN + FOOT_SPACE + SIG_H);
        fillStroke(cs, x, bt - SIG_H, w, SIG_H, BOX_FILL, BORDER);
        float y = bt - 12f;
        y = txt(cs, f.bold, HDR_SIZE, INK, x + 10f, y, "AUTHORISED SIGNATORY");
        txt(cs, f.body, SMALL_SIZE, MUTED, x + 10f, y - 2f, safe(s, CompanySettings::getPharmacyName, "Pharmacist / Owner"));
        float ly = bt - SIG_H + 18f;
        hLine(cs, x + 10f, ly, w - 20f, RULE);
        txt(cs, f.body, SMALL_SIZE, MUTED, x + 10f, ly - 7f, "Signature");
    }

    // ─── Page Footer ─────────────────────────────────────────────────────

    private static void drawPageFtr(PDPageContentStream cs, Fonts f, int pn) throws IOException {
        float fy = MARGIN - 4f;
        hLine(cs, MARGIN, fy + 12f, PDRectangle.A4.getWidth() - MARGIN * 2, RULE);
        txt(cs, f.body, SMALL_SIZE, MUTED, MARGIN, fy + 5f,
                "Computer generated — not valid without authorised signature  |  Page " + pn);
        rtxt(cs, f.body, SMALL_SIZE, MUTED, PDRectangle.A4.getWidth() - MARGIN, fy + 5f,
                "Printed: " + PrintDesignSupport.formatDate(LocalDateTime.now()));
    }

    // ─── Cell Primitives ─────────────────────────────────────────────────

    private static void cellBorder(PDPageContentStream cs, float x, float ty, float w, float h)
            throws IOException { cs.setStrokingColor(BORDER); cs.addRect(x, ty - h, w, h); cs.stroke(); }

    private static void cellTxt(PDPageContentStream cs, float x, float ty, float w, float h,
                                 List<String> lines, PDFont font, float sz, Color color, boolean right)
            throws IOException {
        float y = ty - CPY - sz;
        for (String l : lines) {
            if (y < ty - h + CPY) break;
            float tx = right ? x + w - CPX - tw(font, sz, l) : x + CPX;
            txt(cs, font, sz, color, tx, y, l);
            y -= lh(sz);
        }
    }

    private static void searchableCellTxt(PDPageContentStream cs, float x, float ty,
                                          String raw, PDFont font, float sz) throws IOException {
        String s = flattenSearchableText(raw);
        if (s.isBlank()) return;
        cs.saveGraphicsState();
        cs.beginText();
        cs.setFont(font, sz);
        cs.setRenderingMode(RenderingMode.NEITHER);
        cs.newLineAtOffset(x + CPX, ty - CPY - sz);
        cs.showText(s);
        cs.endText();
        cs.restoreGraphicsState();
    }

    // ─── Draw Primitives ─────────────────────────────────────────────────

    private static float txt(PDPageContentStream cs, PDFont font, float sz, Color c,
                             float x, float y, String raw) throws IOException {
        String s = san(nul(raw, "-"));
        PdfFontSupport.showHeavyText(cs, font, sz, c, x, y, s);
        return y - lh(sz);
    }

    private static float wrap(PDPageContentStream cs, PDFont font, float sz, Color c,
                              float x, float y, float mw, String raw) throws IOException {
        for (String l : wrapText(raw, font, sz, mw)) y = txt(cs, font, sz, c, x, y, l);
        return y;
    }

    private static void rtxt(PDPageContentStream cs, PDFont font, float sz, Color c,
                              float rx, float y, String raw) throws IOException {
        String s = san(nul(raw, "-"));
        txt(cs, font, sz, c, rx - tw(font, sz, s), y, s);
    }

    private static void hLine(PDPageContentStream cs, float x, float y, float w, Color c)
            throws IOException { cs.setStrokingColor(c); cs.moveTo(x, y); cs.lineTo(x + w, y); cs.stroke(); }

    private static void fillStroke(PDPageContentStream cs, float x, float y, float w, float h,
                                   Color fill, Color stroke) throws IOException {
        cs.setNonStrokingColor(fill); cs.addRect(x, y, w, h); cs.fill();
        cs.setStrokingColor(stroke); cs.addRect(x, y, w, h); cs.stroke();
    }

    // ─── Text Measurement & Wrapping ─────────────────────────────────────

    private static float tw(PDFont font, float sz, String t) throws IOException {
        try { return font.getStringWidth(san(nul(t, ""))) / 1000f * sz; }
        catch (Exception e) { return t.length() * sz * 0.5f; }
    }

    private static float lh(float sz) { return sz + LINE_GAP; }

    private static float cellH(int n, float sz) { return n * lh(sz) + CPY * 2; }

    private static List<String> wrapText(String raw, PDFont font, float sz, float maxW)
            throws IOException {
        String s = san(nul(raw, "-")).replace('\r', ' ');
        List<String> out = new ArrayList<>();
        for (String p : s.split("\n")) wrapPara(p, font, sz, maxW, out);
        if (out.isEmpty()) out.add("-");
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

    // ─── Row / Width Helpers ─────────────────────────────────────────────

    private static RowLayout rowLayout(List<String> row, List<Float> ws, PDFont font, float sz)
            throws IOException {
        List<List<String>> all = new ArrayList<>();
        float maxH = 0;
        for (int i = 0; i < ws.size(); i++) {
            List<String> lines = wrapText(i < row.size() ? row.get(i) : "", font, sz, ws.get(i) - CPX * 2);
            all.add(lines);
            maxH = Math.max(maxH, cellH(lines.size(), sz));
        }
        return new RowLayout(all, maxH);
    }

    private static List<Float> normWidths(List<TransactionPrintDocument.Column> cols, float avail) {
        List<Float> ws = new ArrayList<>();
        if (cols == null || cols.isEmpty()) return ws;
        float total = 0; for (var c : cols) total += (float) c.widthWeight();
        for (var c : cols) ws.add((float) (c.widthWeight() / total) * avail);
        return ws;
    }

    private static float sum(List<Float> ws) { float t = 0; for (float w : ws) t += w; return t; }

    private static float footerH(TransactionPrintDocument doc, Fonts f) throws IOException {
        float h = 100f + SIG_H, mw = PDRectangle.A4.getWidth() - MARGIN * 2 - 18f;
        if (doc.hasNotice()) h += 22f + wrapText(doc.noticeBody(), f.body, SMALL_SIZE, mw).size() * lh(SMALL_SIZE);
        if (doc.hasNotes()) {
            int cnt = 0;
            for (String n : doc.noteLines()) cnt += wrapText(n, f.body, SMALL_SIZE, mw).size();
            h += 22f + cnt * lh(SMALL_SIZE);
        }
        return h;
    }

    // ─── Util ─────────────────────────────────────────────────────────────

    private static String join(String... vals) {
        List<String> p = new ArrayList<>();
        for (String v : vals) if (v != null && !v.isBlank()) p.add(v.trim());
        return String.join("  |  ", p);
    }

    @FunctionalInterface private interface Getter { String get(CompanySettings s); }

    private static String safe(CompanySettings s, Getter fn, String fb) {
        if (s == null) return fb; String v = fn.get(s); return (v == null || v.isBlank()) ? fb : v.trim();
    }

    private static String nul(String v, String fb) { return (v == null || v.isBlank()) ? fb : v.trim(); }

    private static String san(String v) {
        if (v == null) return "";
        StringBuilder sb = new StringBuilder();
        for (char c : v.toCharArray())
            if (!Character.isISOControl(c) || c == '\t' || c == '\n') sb.append(c == '\t' ? ' ' : c);
        return sb.toString();
    }

    private static String flattenSearchableText(String raw) {
        return san(nul(raw, "")).replace('\n', ' ').replaceAll("\\s+", " ").trim();
    }

    private static Color accentColor(String hex) {
        try { return hex != null ? Color.decode(hex) : INK; } catch (NumberFormatException e) { return INK; }
    }

    // ─── Inner Types ─────────────────────────────────────────────────────

    private record RowLayout(List<List<String>> lines, float h) {}
    private record BoxLayout(String label, List<String> lines, float h) {}

    private record Fonts(PDFont body, PDFont bold) {
        static Fonts load(PDDocument pdf) throws IOException {
            PDFont print = PdfFontSupport.loadBold(pdf);
            return new Fonts(print, print);
        }
    }

    private static final class PageCtx {
        private final PDPageContentStream cs; private float y;
        PageCtx(PDPageContentStream cs, float y) { this.cs = cs; this.y = y; }
        PDPageContentStream cs() { return cs; }
        float y() { return y; }
        void down(float d) { y -= d; }
        void close() throws IOException { cs.close(); }
    }
}
