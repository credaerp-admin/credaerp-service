package com.saitech.pos.util;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GstPeriodUtilTest {

    @Test
    void parsesMonthlyQuarterAndFinancialYearRanges() {
        assertEquals(new GstPeriodUtil.DateRange(LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 31)),
                GstPeriodUtil.parseRange("2026-08"));

        assertEquals(new GstPeriodUtil.DateRange(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 6, 30)),
                GstPeriodUtil.parseRange("2026-Q1"));

        assertEquals(new GstPeriodUtil.DateRange(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 3, 31)),
                GstPeriodUtil.parseRange("2026-Q4"));

        assertEquals(new GstPeriodUtil.DateRange(LocalDate.of(2026, 4, 1), LocalDate.of(2027, 3, 31)),
                GstPeriodUtil.parseRange("2026-FY"));
    }

    @Test
    void expandsQuarterAndFinancialYearToMonthKeys() {
        assertEquals(List.of("2026-04", "2026-05", "2026-06"), GstPeriodUtil.monthKeys("2026-Q1"));
        assertEquals("2026-04", GstPeriodUtil.monthKeys("2026-FY").get(0));
        assertEquals("2027-03", GstPeriodUtil.monthKeys("2026-FY").get(11));
    }

    @Test
    void formatsSnapshotAndPortalPeriodsFromPeriodEnd() {
        LocalDate quarterEnd = LocalDate.of(2026, 6, 30);
        assertEquals("202606", GstPeriodUtil.toSnapshotPeriod(quarterEnd));
        assertEquals("062026", GstPeriodUtil.toPortalPeriod(quarterEnd));
        assertEquals("2026-Q1", GstPeriodUtil.quarterForRange(
                LocalDate.of(2026, 4, 1), LocalDate.of(2026, 6, 30)));
    }

    @Test
    void computesNextPeriodForMonthlyQuarterAndFy() {
        assertEquals("2026-09", GstPeriodUtil.nextPeriod("2026-08"));
        assertEquals("2026-Q2", GstPeriodUtil.nextPeriod("2026-Q1"));
        assertEquals("2027-Q1", GstPeriodUtil.nextPeriod("2026-Q4"));
        assertEquals("2027-FY", GstPeriodUtil.nextPeriod("2026-FY"));
    }

    @Test
    void classifiesPeriodTypes() {
        assertTrue(GstPeriodUtil.isQuarter("2026-Q3"));
        assertTrue(GstPeriodUtil.isFinancialYear("2026-FY"));
    }
}
