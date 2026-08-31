package com.saitech.pos.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saitech.pos.dao.TaxReportDAO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class Gstr1JsonBuilderTest {

    @Test
    void buildsPortalJsonWhenReverseChargeComesFromDaoAsString() throws Exception {
        TaxReportDAO dao = mock(TaxReportDAO.class);
        LocalDate start = LocalDate.of(2026, 8, 1);
        LocalDate end = LocalDate.of(2026, 8, 31);

        when(dao.getPreviousFinancialYearTurnover(start)).thenReturn(new BigDecimal("100000.00"));
        when(dao.getHSNSummary(start, end)).thenReturn(List.of());
        when(dao.getGSTR1Report(start, end)).thenReturn(List.of(Map.ofEntries(
                Map.entry("section", "B2B"),
                Map.entry("gstin", "27AABCE2207R1Z5"),
                Map.entry("invoice_no", "INV001"),
                Map.entry("invoice_date", LocalDate.of(2026, 8, 15)),
                Map.entry("total_value", new BigDecimal("1180.00")),
                Map.entry("pos_state", "27"),
                Map.entry("reverse_charge", "N"),
                Map.entry("rate", new BigDecimal("18.00")),
                Map.entry("taxable_value", new BigDecimal("1000.00")),
                Map.entry("total_igst", BigDecimal.ZERO),
                Map.entry("total_cgst", new BigDecimal("90.00")),
                Map.entry("total_sgst", new BigDecimal("90.00")),
                Map.entry("cess_amount", BigDecimal.ZERO)
        )));

        String json = new Gstr1JsonBuilder(dao).buildGstr1Json("27AHQPA7588L1ZJ", "202608", start, end);

        GstPortalJsonValidator.requireUploadReady("GSTR1", json);
        JsonNode root = new ObjectMapper().readTree(json);
        assertEquals("082026", root.path("fp").asText());
        assertEquals("N", root.path("b2b").get(0).path("inv").get(0).path("rchrg").asText());
        assertTrue(GstPortalJsonValidator.validate("GSTR1", json).isEmpty());
    }

    @Test
    void quarterlyGstr1ExcludesB2bInvoicesAlreadyFurnishedThroughIff() throws Exception {
        TaxReportDAO dao = mock(TaxReportDAO.class);
        LocalDate start = LocalDate.of(2026, 7, 1);
        LocalDate end = LocalDate.of(2026, 9, 30);

        when(dao.getPreviousFinancialYearTurnover(start)).thenReturn(new BigDecimal("100000.00"));
        when(dao.getHSNSummary(start, end)).thenReturn(List.of());
        when(dao.getGSTR1Report(start, end)).thenReturn(List.of(
                b2bRow("IFF-JULY", LocalDate.of(2026, 7, 10)),
                b2bRow("QUARTER-SEPT", LocalDate.of(2026, 9, 10))
        ));

        String json = new Gstr1JsonBuilder(dao)
                .buildGstr1Json("27AHQPA7588L1ZJ", "202609", start, end, Set.of("2026-07"));

        GstPortalJsonValidator.requireUploadReady("GSTR1", json);
        JsonNode invoices = new ObjectMapper().readTree(json).path("b2b").get(0).path("inv");
        assertEquals(1, invoices.size());
        assertEquals("QUARTER-SEPT", invoices.get(0).path("inum").asText());
    }

    private Map<String, Object> b2bRow(String invoiceNo, LocalDate invoiceDate) {
        return Map.ofEntries(
                Map.entry("section", "B2B"),
                Map.entry("gstin", "27AABCE2207R1Z5"),
                Map.entry("invoice_no", invoiceNo),
                Map.entry("invoice_date", invoiceDate),
                Map.entry("total_value", new BigDecimal("1180.00")),
                Map.entry("pos_state", "27"),
                Map.entry("reverse_charge", "N"),
                Map.entry("rate", new BigDecimal("18.00")),
                Map.entry("taxable_value", new BigDecimal("1000.00")),
                Map.entry("total_igst", BigDecimal.ZERO),
                Map.entry("total_cgst", new BigDecimal("90.00")),
                Map.entry("total_sgst", new BigDecimal("90.00")),
                Map.entry("cess_amount", BigDecimal.ZERO)
        );
    }
}
