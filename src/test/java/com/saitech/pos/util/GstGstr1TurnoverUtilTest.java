package com.saitech.pos.util;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GstGstr1TurnoverUtilTest {

    @Test
    void netOutwardTaxable_subtractsCdnrAndSkipsDocRows() {
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("B2CS", "100"));
        rows.add(row("CDNR", "30"));
        rows.add(row("DOC", "999"));
        rows.add(row("NIL_RATED", "50"));
        assertEquals(new BigDecimal("70"), GstGstr1TurnoverUtil.netOutwardTaxableFromGstr1Rows(rows));
    }

    private static Map<String, Object> row(String section, String taxable) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("section", section);
        m.put("taxable_value", new BigDecimal(taxable));
        return m;
    }
}
