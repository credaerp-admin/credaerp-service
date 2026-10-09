package com.saitech.pos.util;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Central GST period parser/formatter.
 *
 * Supported internal period keys:
 *  - Monthly: YYYY-MM
 *  - GST quarter: YYYY-Q1/Q2/Q3/Q4 where Q1=Apr-Jun, Q2=Jul-Sep, Q3=Oct-Dec, Q4=Jan-Mar
 *  - Financial year: YYYY-FY where YYYY is FY start year, e.g. 2026-FY = Apr 2026-Mar 2027
 *
 * Portal-period convention for generated return JSON uses the month ending the selected period:
 *  - Monthly Aug 2026 -> 082026
 *  - QRMP Apr-Jun 2026 -> 062026
 *  - FY 2026-27 -> 032027
 */
public final class GstPeriodUtil {
    private GstPeriodUtil() {}

    public record DateRange(LocalDate start, LocalDate end) {
        public String startMonthKey() {
            return start.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"));
        }
    }

    public static DateRange parseRange(String periodKey) {
        if (periodKey == null || periodKey.isBlank()) {
            YearMonth current = YearMonth.now();
            return new DateRange(current.atDay(1), current.atEndOfMonth());
        }
        String p = periodKey.trim().toUpperCase(Locale.ROOT);
        if (p.endsWith("-Q1")) {
            int y = Integer.parseInt(p.substring(0, 4));
            return new DateRange(LocalDate.of(y, 4, 1), LocalDate.of(y, 6, 30));
        }
        if (p.endsWith("-Q2")) {
            int y = Integer.parseInt(p.substring(0, 4));
            return new DateRange(LocalDate.of(y, 7, 1), LocalDate.of(y, 9, 30));
        }
        if (p.endsWith("-Q3")) {
            int y = Integer.parseInt(p.substring(0, 4));
            return new DateRange(LocalDate.of(y, 10, 1), LocalDate.of(y, 12, 31));
        }
        if (p.endsWith("-Q4")) {
            int y = Integer.parseInt(p.substring(0, 4));
            return new DateRange(LocalDate.of(y + 1, 1, 1), LocalDate.of(y + 1, 3, 31));
        }
        if (p.endsWith("-FY")) {
            int y = Integer.parseInt(p.substring(0, 4));
            return new DateRange(LocalDate.of(y, 4, 1), LocalDate.of(y + 1, 3, 31));
        }

        YearMonth ym = YearMonth.parse(periodKey);
        return new DateRange(ym.atDay(1), ym.atEndOfMonth());
    }

    public static String toPortalPeriod(LocalDate periodEnd) {
        return periodEnd.format(java.time.format.DateTimeFormatter.ofPattern("MMyyyy"));
    }

    public static String toSnapshotPeriod(LocalDate periodEnd) {
        return periodEnd.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM"));
    }

    /** Returns the QRMP quarter key when the range is exactly one GST quarter. */
    public static String quarterForRange(LocalDate start, LocalDate end) {
        if (start == null || end == null) return null;
        int year = start.getYear();
        String quarter;
        if (start.getMonthValue() == 4 && end.equals(LocalDate.of(year, 6, 30))) quarter = year + "-Q1";
        else if (start.getMonthValue() == 7 && end.equals(LocalDate.of(year, 9, 30))) quarter = year + "-Q2";
        else if (start.getMonthValue() == 10 && end.equals(LocalDate.of(year, 12, 31))) quarter = year + "-Q3";
        else if (start.getMonthValue() == 1 && end.equals(LocalDate.of(year, 3, 31))) quarter = (year - 1) + "-Q4";
        else return null;
        return parseRange(quarter).start().equals(start) ? quarter : null;
    }

    public static String nextPeriod(String periodKey) {
        if (periodKey == null || periodKey.isBlank()) return periodKey;
        String p = periodKey.trim().toUpperCase(Locale.ROOT);
        if (p.endsWith("-Q1")) return p.substring(0, 4) + "-Q2";
        if (p.endsWith("-Q2")) return p.substring(0, 4) + "-Q3";
        if (p.endsWith("-Q3")) return p.substring(0, 4) + "-Q4";
        if (p.endsWith("-Q4")) return (Integer.parseInt(p.substring(0, 4)) + 1) + "-Q1";
        if (p.endsWith("-FY")) return (Integer.parseInt(p.substring(0, 4)) + 1) + "-FY";
        return YearMonth.parse(periodKey).plusMonths(1).toString();
    }

    public static String financialYear(String periodKey) {
        DateRange range = parseRange(periodKey);
        int y = range.start().getMonthValue() >= 4 ? range.start().getYear() : range.start().getYear() - 1;
        return y + "-" + (y + 1);
    }

    public static List<String> monthKeys(String periodKey) {
        DateRange range = parseRange(periodKey);
        List<String> months = new ArrayList<>();
        YearMonth cursor = YearMonth.from(range.start());
        YearMonth end = YearMonth.from(range.end());
        while (!cursor.isAfter(end)) {
            months.add(cursor.toString());
            cursor = cursor.plusMonths(1);
        }
        return months;
    }

    public static boolean isQuarter(String periodKey) {
        return periodKey != null && periodKey.toUpperCase(Locale.ROOT).matches("\\d{4}-Q[1-4]");
    }

    public static boolean isFinancialYear(String periodKey) {
        return periodKey != null && periodKey.toUpperCase(Locale.ROOT).matches("\\d{4}-FY");
    }
}
