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
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates searchable, fully-vectorised A4/A4-Landscape PDF reports.
 * No rasterisation — every glyph is rendered as selectable vector text.
 * Bold font is used for column headers and emphasis rows.
 */
public final class ReportPdfExporter {

    private static final float TITLE_SIZE = 23f, BODY_SIZE = 8.25f;
    private static final float SMALL_SIZE = 7.5f, HDR_SIZE  = 8.25f, LBL_SIZE = 7.2f;
    private static final float LINE_GAP   = 3.2f, MARGIN    = 28f;
    private static final float CPX = 6f, CPY = 7f, SECT_PAD = 10f;

    private static final Color HDR_FILL = new Color(245, 248, 250), ROW_ALT  = new Color(251, 253, 254);
    private static final Color BOX_FILL = new Color(246, 249, 251), BORDER   = new Color(217, 227, 234);
    private static final Color RULE     = new Color(217, 227, 234), ACCENT   = new Color(31, 95, 139);
    private static final Color INK      = new Color(22, 50, 71),    MUTED    = new Color(96, 114, 132);

    private ReportPdfExporter() {}

    // ─── Public API ───────────────────────────────────────────────────────

    public static void export(ReportPrintDocument doc, CompanySettings settings, File file)
            throws IOException {
        if (doc == null || file == null) throw new IllegalArgumentException("Null args");
        try (PDDocument pdf = new PDDocument()) {
            Fonts f      = Fonts.load(pdf);
            PageSpec spec = resolvePageSpec(doc);
            List<Float>   cw   = computeColWidths(doc.headers(), doc.rows(), spec.tableW());
            List<Boolean> nums = numericCols(doc.headers());

            int pn = 1;
            PageCtx pg = newPage(pdf, spec, doc, settings, f, cw, pn, true);

            int ri = 0;
            for (List<String> row : doc.rows()) {
                RowLayout rl = rowLayout(row, cw, f.body, BODY_SIZE);
                if (pg.y() - rl.h() < spec.footerTop()) {
                    pg.close(); pg = newPage(pdf, spec, doc, settings, f, cw, ++pn, false);
                }
                drawRow(pg.cs(), pg.y(), spec, row, rl, cw, nums, f, ri++);
                pg.down(rl.h());
            }
            pg.close();
            pdf.save(file);
        }
    }

    // ─── Page ─────────────────────────────────────────────────────────────

    private static PageCtx newPage(PDDocument pdf, PageSpec spec, ReportPrintDocument doc,
                                   CompanySettings settings, Fonts f,
                                   List<Float> cw, int pn, boolean first) throws IOException {
        PDPage pg = new PDPage(spec.pageSize());
        pdf.addPage(pg);
        PDPageContentStream cs = new PDPageContentStream(pdf, pg);
        float y = spec.pageSize().getHeight() - MARGIN;
        y = drawHeader(cs, settings, doc, spec, f, y, pn, first);
        y -= 10f;
        y = drawTableHeader(cs, spec, doc.headers(), cw, f, y);
        drawPageFtr(cs, spec, doc, f, pn);
        return new PageCtx(cs, y);
    }

    // ─── Header ──────────────────────────────────────────────────────────

    private static float drawHeader(PDPageContentStream cs, CompanySettings settings,
                                    ReportPrintDocument doc, PageSpec spec, Fonts f,
                                    float y, int pn, boolean first) throws IOException {
        // Accent bar
        cs.setNonStrokingColor(ACCENT); cs.addRect(MARGIN, y + 4f, spec.tableW(), 7f); cs.fill();
        y -= 2f;

        // Shop name
        String pharmacyName = settings != null && settings.getPharmacyName() != null
                && !settings.getPharmacyName().isBlank() ? settings.getPharmacyName() : com.saitech.pos.util.FeatureFlags.getBrandName();
        y = txt(cs, f.bold, TITLE_SIZE, INK, MARGIN, y, pharmacyName);

        String addr = settings != null ? nul(settings.getFullAddress(), "") : "";
        if (!addr.isBlank()) y = wrap(cs, f.body, SMALL_SIZE, MUTED, MARGIN, y - 1f, spec.tableW(), addr);

        String contact = join(settings != null ? settings.getPhone() : null,
                settings != null ? settings.getEmail() : null,
                settings != null ? settings.getWebsite() : null);
        if (!contact.isBlank()) y = wrap(cs, f.body, SMALL_SIZE, MUTED, MARGIN, y - 1f, spec.tableW(), contact);

        String compliance = join(settings != null ? settings.getRegulatoryLine() : null,
                settings != null ? settings.getEffectiveFssai() : null);
        if (!compliance.isBlank()) y = wrap(cs, f.body, SMALL_SIZE, MUTED, MARGIN, y - 1f, spec.tableW(), compliance);

        y -= 5f; hLine(cs, MARGIN, y, spec.tableW(), RULE); y -= 8f;

        // Report title
        y = txt(cs, f.bold, 12f, INK, MARGIN, y, nul(doc.title(), "Operational Report").toUpperCase());
        rtxt(cs, f.body, SMALL_SIZE, MUTED, spec.pageSize().getWidth() - MARGIN, y + lh(12f), "Page " + pn);

        // Meta info box
        List<String> meta = new ArrayList<>();
        if (first) {
            meta.add("Workspace: " + nul(doc.workspace(), "Operations"));
            meta.add("Period: "    + nul(doc.periodLabel(), "-"));
            meta.add("Generated: " + fmtDt(doc.generatedAt()));
            meta.add("Prepared by: " + nul(doc.generatedBy(), "System"));
            if (doc.activeFilter() != null && !doc.activeFilter().isBlank())
                meta.add("Filter: " + doc.activeFilter().trim());
            if (doc.summary() != null && !doc.summary().isBlank())
                meta.add("Summary: " + doc.summary());
        } else {
            meta.add("Continuation — " + nul(doc.title(), "Report"));
            meta.add("Period: " + nul(doc.periodLabel(), "-") + "  |  Page " + pn);
        }

        y -= 7f;
        y = drawMetaBox(cs, f, spec, y, meta);
        return y - 6f;
    }

    private static float drawMetaBox(PDPageContentStream cs, Fonts f, PageSpec spec,
                                     float topY, List<String> lines) throws IOException {
        List<List<String>> wrapped = new ArrayList<>();
        for (String l : lines) wrapped.add(wrapText(l, f.body, SMALL_SIZE, spec.tableW() - SECT_PAD * 2));
        int total = wrapped.stream().mapToInt(List::size).sum();
        float h = total * lh(SMALL_SIZE) + 16f;
        fillStroke(cs, MARGIN, topY - h, spec.tableW(), h, BOX_FILL, BORDER);
        float y = topY - 10f;
        for (List<String> wl : wrapped)
            for (String sl : wl) y = txt(cs, f.body, SMALL_SIZE, MUTED, MARGIN + SECT_PAD, y, sl);
        return topY - h;
    }

    // ─── Table Header ────────────────────────────────────────────────────

    private static float drawTableHeader(PDPageContentStream cs, PageSpec spec,
                                         List<String> headers, List<Float> cw, Fonts f, float y)
            throws IOException {
        RowLayout hl = rowLayout(headers, cw, f.bold, HDR_SIZE);
        cs.setNonStrokingColor(HDR_FILL); cs.addRect(MARGIN, y - hl.h(), spec.tableW(), hl.h()); cs.fill();
        float x = MARGIN;
        for (int i = 0; i < cw.size(); i++) {
            float w = cw.get(i);
            cellBorder(cs, x, y, w, hl.h());
            cellTxt(cs, x, y, w, hl.h(), hl.lines().get(i), f.bold, HDR_SIZE, INK, false);
            x += w;
        }
        return y - hl.h();
    }

    // ─── Data Row ─────────────────────────────────────────────────────────

    private static void drawRow(PDPageContentStream cs, float rowTop, PageSpec spec,
                                List<String> row, RowLayout rl, List<Float> cw,
                                List<Boolean> nums, Fonts f, int ri) throws IOException {
        if (ri % 2 == 1) {
            cs.setNonStrokingColor(ROW_ALT);
            cs.addRect(MARGIN, rowTop - rl.h(), spec.tableW(), rl.h()); cs.fill();
        }
        float x = MARGIN;
        for (int i = 0; i < cw.size(); i++) {
            float w = cw.get(i);
            cellBorder(cs, x, rowTop, w, rl.h());
            boolean right = i < nums.size() && nums.get(i);
            String raw = i < row.size() ? row.get(i) : "";
            searchableCellTxt(cs, x, rowTop, raw, f.body, BODY_SIZE);
            cellTxt(cs, x, rowTop, w, rl.h(), rl.lines().get(i), f.body, BODY_SIZE, INK, right);
            x += w;
        }
    }

    // ─── Page Footer ─────────────────────────────────────────────────────

    private static void drawPageFtr(PDPageContentStream cs, PageSpec spec,
                                    ReportPrintDocument doc, Fonts f, int pn) throws IOException {
        float fy = MARGIN - 4f;
        hLine(cs, MARGIN, fy + 12f, spec.tableW(), RULE);
        txt(cs, f.body, SMALL_SIZE, MUTED, MARGIN, fy + 5f,
                "Computer generated report  |  " + nul(doc.title(), "Report") + "  |  Page " + pn);
        rtxt(cs, f.body, SMALL_SIZE, MUTED, spec.pageSize().getWidth() - MARGIN, fy + 5f,
                "Generated: " + fmtDt(doc.generatedAt() != null ? doc.generatedAt() : LocalDateTime.now()));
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
        cs.beginText(); cs.setFont(font, sz); cs.setNonStrokingColor(c);
        cs.newLineAtOffset(x, y); cs.showText(s); cs.endText();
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

    // ─── Row Layout ──────────────────────────────────────────────────────

    private static RowLayout rowLayout(List<String> row, List<Float> cw, PDFont font, float sz)
            throws IOException {
        List<List<String>> all = new ArrayList<>();
        float maxH = 0;
        for (int i = 0; i < cw.size(); i++) {
            List<String> lines = wrapText(i < row.size() ? row.get(i) : "", font, sz, cw.get(i) - CPX * 2);
            all.add(lines); maxH = Math.max(maxH, cellH(lines.size(), sz));
        }
        return new RowLayout(all, maxH);
    }

    // ─── Column Width Calculation ─────────────────────────────────────────

    private static List<Float> computeColWidths(List<String> headers, List<List<String>> rows,
                                                float avail) {
        List<Float> ws = new ArrayList<>();
        if (headers == null || headers.isEmpty()) return ws;
        int sample = Math.min(rows.size(), 80);
        for (int i = 0; i < headers.size(); i++) {
            String h = headers.get(i);
            int maxCh = h != null ? h.length() : 10;
            for (int r = 0; r < sample; r++) {
                List<String> row = rows.get(r);
                if (i < row.size() && row.get(i) != null)
                    maxCh = Math.max(maxCh, Math.min(42, row.get(i).length()));
            }
            float w;
            if (isDetail(h))  w = clamp(maxCh * 6.3f + 26f, 145f, 250f);
            else if (isNum(h)) w = clamp(maxCh * 5.2f + 20f,  82f, 118f);
            else               w = clamp(maxCh * 5.8f + 22f, 102f, 175f);
            ws.add(w);
        }
        normalise(ws, headers, avail);
        return ws;
    }

    private static void normalise(List<Float> ws, List<String> headers, float avail) {
        float total = sum(ws);
        if (total < avail) {
            float extra = (avail - total) / ws.size();
            for (int i = 0; i < ws.size(); i++) ws.set(i, ws.get(i) + extra);
            return;
        }
        while (total > avail + 0.5f) {
            float shrink = 0;
            for (int i = 0; i < ws.size(); i++) shrink += Math.max(0, ws.get(i) - minW(headers.get(i)));
            if (shrink <= 0) break;
            float over = total - avail;
            for (int i = 0; i < ws.size(); i++) {
                float cur = ws.get(i), cs2 = Math.max(0, cur - minW(headers.get(i)));
                if (cs2 <= 0) continue;
                ws.set(i, Math.max(minW(headers.get(i)), cur - over * (cs2 / shrink)));
            }
            total = sum(ws);
        }
    }

    private static List<Boolean> numericCols(List<String> headers) {
        List<Boolean> r = new ArrayList<>();
        for (String h : headers) r.add(isNum(h));
        return r;
    }

    private static boolean isNum(String h) {
        if (h == null) return false;
        String n = h.trim().toLowerCase();
        return n.contains("qty") || n.contains("amount") || n.contains("value") || n.contains("tax")
                || n.contains("gst") || n.contains("rate") || n.contains("mrp")
                || n.contains("discount") || n.contains("balance") || n.contains("stock")
                || n.contains("count") || n.contains("net") || n.contains("total");
    }

    private static boolean isDetail(String h) {
        if (h == null) return false;
        String n = h.trim().toLowerCase();
        return n.contains("item") || n.contains("medicine") || n.contains("name")
                || n.contains("vendor") || n.contains("customer") || n.contains("doctor")
                || n.contains("description") || n.contains("generic") || n.contains("invoice");
    }

    private static float minW(String h) {
        if (isDetail(h)) return 132f; if (isNum(h)) return 78f; return 94f;
    }

    private static float sum(List<Float> ws) { float t = 0; for (float w : ws) t += w; return t; }

    private static float clamp(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }

    // ─── Page Spec ────────────────────────────────────────────────────────

    private static PageSpec resolvePageSpec(ReportPrintDocument doc) {
        boolean landscape = doc.headers().size() >= 7;
        PDRectangle size = landscape
                ? new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth())
                : PDRectangle.A4;
        return new PageSpec(size, size.getWidth() - MARGIN * 2, MARGIN + 28f);
    }

    private record PageSpec(PDRectangle pageSize, float tableW, float footerTop) {}

    // ─── Util ─────────────────────────────────────────────────────────────

    private static String join(String... vals) {
        List<String> p = new ArrayList<>();
        for (String v : vals) if (v != null && !v.isBlank()) p.add(v.trim());
        return String.join("  |  ", p);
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

    private static String fmtDt(LocalDateTime dt) {
        return dt != null ? dt.format(DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a")) : "-";
    }

    // ─── Inner Types ─────────────────────────────────────────────────────

    private record RowLayout(List<List<String>> lines, float h) {}

    private record Fonts(PDFont body, PDFont bold) {
        static Fonts load(PDDocument pdf) throws IOException {
            return new Fonts(PdfFontSupport.loadRegular(pdf), PdfFontSupport.loadBold(pdf));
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
