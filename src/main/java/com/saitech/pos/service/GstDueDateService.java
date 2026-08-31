package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.GstPeriodUtil;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * GstDueDateService — Indian GST Filing Due Date Engine
 *
 * Encodes CBIC filing due dates for:
 *  • Regular Monthly taxpayers (turnover > ₹5 Cr)
 *  • QRMP scheme (Quarterly Return, Monthly Payment — turnover ≤ ₹5 Cr)
 *  • Composition scheme (CMP-08 quarterly — turnover ≤ ₹1.5 Cr)
 *
 * Reference: CGST Act 2017, Rules 59, 61, 80 and CBIC circulars.
 */
public class GstDueDateService {

    public enum FilingScheme { MONTHLY, QRMP, COMPOSITION }

    public record DueDateAlert(String returnType, LocalDate dueDate, String description,
                               boolean isOverdue, boolean isDueSoon) {}

    private static GstDueDateService instance;
    public static synchronized GstDueDateService getInstance() {
        if (instance == null) instance = new GstDueDateService();
        return instance;
    }

    /** Returns the current filing scheme from company settings. */
    public FilingScheme getCurrentScheme() {
        try {
            CompanySettings s = new CompanySettingsDAO().getSettings();
            if (s == null) return FilingScheme.MONTHLY;
            return parseScheme(s.getGstFilingScheme());
        } catch (Exception e) {
            return FilingScheme.MONTHLY;
        }
    }

    public static FilingScheme parseScheme(String scheme) {
        if ("COMPOSITION".equalsIgnoreCase(scheme)) return FilingScheme.COMPOSITION;
        if ("QRMP".equalsIgnoreCase(scheme)) return FilingScheme.QRMP;
        return FilingScheme.MONTHLY;
    }

    /** Returns upcoming + recently overdue GST filing due dates for the current scheme. */
    public List<DueDateAlert> getUpcomingDueDates() {
        return getUpcomingDueDates(getCurrentScheme(), LocalDate.now());
    }

    public List<DueDateAlert> getUpcomingDueDates(FilingScheme scheme, LocalDate today) {
        List<DueDateAlert> alerts = new ArrayList<>();
        LocalDate lookAhead = today.plusDays(30);
        switch (scheme) {
            case MONTHLY     -> buildMonthlyDueDates(alerts, today, lookAhead);
            case QRMP        -> buildQrmpDueDates(alerts, today, lookAhead);
            case COMPOSITION -> buildCompositionDueDates(alerts, today, lookAhead);
        }
        return alerts;
    }

    /** Returns human-readable label for a scheme code. */
    public static String schemeLabel(String scheme) {
        if (scheme == null) return "Regular (Monthly)";
        return switch (scheme.toUpperCase()) {
            case "QRMP"        -> "QRMP Scheme (Quarterly Return, Monthly Payment)";
            case "COMPOSITION" -> "Composition Scheme (CMP-08 Quarterly)";
            default            -> "Regular (Monthly)";
        };
    }

    /**
     * Returns the list of period strings allowed for a given scheme.
     * MONTHLY → last 24 months + annual; QRMP/COMPOSITION → quarters + annual.
     */
    public static List<String> allowedPeriods(String scheme) {
        List<String> periods = new ArrayList<>();
        YearMonth current = YearMonth.now();

        if ("QRMP".equalsIgnoreCase(scheme) || "COMPOSITION".equalsIgnoreCase(scheme)) {
            YearMonth m = current;
            for (int i = 0; i < 8; i++) {
                int yr = m.getYear();
                int mo = m.getMonthValue();
                String quarter;
                if      (mo >= 4 && mo <= 6)  quarter = yr + "-Q1";
                else if (mo >= 7 && mo <= 9)  quarter = yr + "-Q2";
                else if (mo >= 10)             quarter = yr + "-Q3";
                else                           quarter = (yr - 1) + "-Q4";
                if (!periods.contains(quarter)) periods.add(quarter);
                m = m.minusMonths(3);
            }
        } else {
            for (int i = 0; i < 24; i++) periods.add(current.minusMonths(i).toString());
        }

        int yr = current.getYear();
        periods.add(yr + "-FY");
        periods.add((yr - 1) + "-FY");
        return periods;
    }

    public static GstPeriodUtil.DateRange rangeForPeriod(String periodKey) {
        return GstPeriodUtil.parseRange(periodKey);
    }

    // ── Private due date builders ──────────────────────────────────────────────

    /** GSTR-1: 11th, GSTR-3B: 20th of next month. GSTR-9: 31st Dec. */
    private void buildMonthlyDueDates(List<DueDateAlert> alerts, LocalDate today, LocalDate lookAhead) {
        for (int i = 0; i <= 2; i++) {
            YearMonth period = YearMonth.now().minusMonths(i);
            LocalDate gstr1  = period.plusMonths(1).atDay(11);
            LocalDate gstr3b = period.plusMonths(1).atDay(20);
            String lbl = period.format(DateTimeFormatter.ofPattern("MMM yyyy"));
            if (inWindow(gstr1, today, lookAhead))
                alerts.add(buildAlert("GSTR-1", gstr1, "GSTR-1 for " + lbl + " — Outward Supplies", today));
            if (inWindow(gstr3b, today, lookAhead))
                alerts.add(buildAlert("GSTR-3B", gstr3b, "GSTR-3B for " + lbl + " — Summary Return + Tax Payment", today));
        }
        addGstr9(alerts, today, lookAhead);
    }

    /** PMT-06: 25th of the following month. GSTR-1/IFF: 13th after period. GSTR-3B: 22nd/24th state-wise; 24th is conservative fallback. */
    private void buildQrmpDueDates(List<DueDateAlert> alerts, LocalDate today, LocalDate lookAhead) {
        for (int i = 0; i <= 2; i++) {
            YearMonth period = YearMonth.from(today).minusMonths(i);
            LocalDate pmt06 = period.plusMonths(1).atDay(25);
            if (inWindow(pmt06, today, lookAhead)) {
                String lbl = period.format(DateTimeFormatter.ofPattern("MMM yyyy"));
                alerts.add(buildAlert("PMT-06", pmt06, "PMT-06 Monthly Tax Challan for " + lbl, today));
            }
        }
        for (int q = 0; q < 4; q++) {
            LocalDate qEnd   = findQuarterEnd(today, q);
            LocalDate gstr1  = qEnd.plusDays(13);
            LocalDate gstr3b = qEnd.plusDays(resolveQrmpGstr3bDueDay());
            String qlbl = getQuarterLabel(qEnd);
            if (inWindow(gstr1, today, lookAhead))
                alerts.add(buildAlert("GSTR-1 (IFF)", gstr1, "GSTR-1/IFF for " + qlbl + " — Quarterly Outward Supplies", today));
            if (inWindow(gstr3b, today, lookAhead))
                alerts.add(buildAlert("GSTR-3B", gstr3b, "GSTR-3B for " + qlbl + " — Quarterly Summary Return", today));
        }
        addGstr9(alerts, today, lookAhead);
    }

    private int resolveQrmpGstr3bDueDay() {
        try {
            CompanySettings s = new CompanySettingsDAO().getSettings();
            String stateCode = s != null ? s.getStateCode() : null;
            return qrmpGstr3bDueDayForState(stateCode);
        } catch (Exception e) {
            return 24;
        }
    }

    /**
     * GST portal FAQ states QRMP GSTR-3B is due on 22nd/24th of the month
     * following the quarter as notified for different States/UTs. Use 24th when
     * state is unavailable to avoid under-warning taxpayers.
     */
    public static int qrmpGstr3bDueDayForState(String stateCode) {
        if (stateCode == null || stateCode.isBlank()) return 24;
        String s = stateCode.replaceAll("[^0-9]", "");
        if (s.length() > 2) s = s.substring(0, 2);
        return switch (s) {
            // Group A commonly notified for 22nd.
            case "01", "02", "03", "04", "05", "06", "07", "08", "09",
                 "10", "21", "22", "23", "24", "25", "26", "27" -> 22;
            default -> 24;
        };
    }

    /** CMP-08: 18th of next month after quarter. GSTR-4: 30th June. */
    private void buildCompositionDueDates(List<DueDateAlert> alerts, LocalDate today, LocalDate lookAhead) {
        for (int q = 0; q < 4; q++) {
            LocalDate qEnd  = findQuarterEnd(today, q);
            LocalDate cmp08 = qEnd.plusDays(18);
            if (inWindow(cmp08, today, lookAhead))
                alerts.add(buildAlert("CMP-08", cmp08, "CMP-08 Quarterly Return for " + getQuarterLabel(qEnd), today));
        }
        // GSTR-4 annual return due date is currently 30 June of following FY.
        LocalDate gstr4 = LocalDate.of(today.getYear(), 6, 30);
        if (gstr4.isBefore(today)) gstr4 = LocalDate.of(today.getYear() + 1, 6, 30);
        if (inWindow(gstr4, today, lookAhead)) {
            int fy = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
            alerts.add(buildAlert("GSTR-4", gstr4, "GSTR-4 Annual Return for FY " + fy + "-" + (fy + 1), today));
        }
    }

    private void addGstr9(List<DueDateAlert> alerts, LocalDate today, LocalDate lookAhead) {
        LocalDate gstr9 = LocalDate.of(today.getYear(), 12, 31);
        if (inWindow(gstr9, today, lookAhead)) {
            int fy = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
            alerts.add(buildAlert("GSTR-9", gstr9, "GSTR-9 Annual Return for FY " + fy + "-" + (fy + 1), today));
        }
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private boolean inWindow(LocalDate date, LocalDate today, LocalDate lookAhead) {
        return !date.isBefore(today.minusDays(15)) && !date.isAfter(lookAhead);
    }

    private DueDateAlert buildAlert(String type, LocalDate due, String desc, LocalDate today) {
        return new DueDateAlert(type, due, desc, due.isBefore(today), !due.isBefore(today) && !due.isAfter(today.plusDays(7)));
    }

    /** Returns end date of the Indian GST quarter that is {@code quartersAgo} before today. */
    private LocalDate findQuarterEnd(LocalDate today, int quartersAgo) {
        int month = today.getMonthValue();
        int year  = today.getYear();
        int qem   = (month <= 3) ? 3 : (month <= 6) ? 6 : (month <= 9) ? 9 : 12;
        int qey   = year;
        for (int i = 0; i < quartersAgo; i++) {
            qem -= 3;
            if (qem <= 0) { qem += 12; qey--; }
        }
        return YearMonth.of(qey, qem).atEndOfMonth();
    }

    private String getQuarterLabel(LocalDate quarterEnd) {
        return switch (quarterEnd.getMonthValue()) {
            case 3  -> "Jan-Mar " + quarterEnd.getYear() + " (Q4)";
            case 6  -> "Apr-Jun " + quarterEnd.getYear() + " (Q1)";
            case 9  -> "Jul-Sep " + quarterEnd.getYear() + " (Q2)";
            case 12 -> "Oct-Dec " + quarterEnd.getYear() + " (Q3)";
            default -> quarterEnd.toString();
        };
    }
}
