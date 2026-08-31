package com.saitech.pos.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GstDueDateServiceTest {

    @Test
    void allowedPeriodsExposeMonthlyOrQuarterlySelectorsByScheme() {
        List<String> monthly = GstDueDateService.allowedPeriods("MONTHLY");
        assertTrue(monthly.get(0).matches("\\d{4}-\\d{2}"));

        List<String> qrmp = GstDueDateService.allowedPeriods("QRMP");
        assertTrue(qrmp.stream().anyMatch(p -> p.matches("\\d{4}-Q[1-4]")));

        List<String> composition = GstDueDateService.allowedPeriods("COMPOSITION");
        assertTrue(composition.stream().anyMatch(p -> p.matches("\\d{4}-Q[1-4]")));
        assertTrue(composition.stream().anyMatch(p -> p.endsWith("-FY")));
    }

    @Test
    void qrmpGstr3bDueDayFallsBackConservativelyWhenStateUnknown() {
        assertEquals(24, GstDueDateService.qrmpGstr3bDueDayForState(null));
        assertEquals(24, GstDueDateService.qrmpGstr3bDueDayForState(""));
    }

    @Test
    void qrmpGstr3bDueDayUsesKnownStateGroups() {
        assertEquals(22, GstDueDateService.qrmpGstr3bDueDayForState("27"));
        assertEquals(24, GstDueDateService.qrmpGstr3bDueDayForState("19"));
    }

    @Test
    void qrmpPmt06FallsOnTwentyFifthOfFollowingMonth() {
        List<GstDueDateService.DueDateAlert> alerts =
                GstDueDateService.getInstance().getUpcomingDueDates(
                        GstDueDateService.FilingScheme.QRMP, LocalDate.of(2026, 8, 31));

        assertTrue(alerts.stream().anyMatch(a ->
                "PMT-06".equals(a.returnType())
                        && LocalDate.of(2026, 9, 25).equals(a.dueDate())
                        && a.description().contains("Aug 2026")));
    }
}
