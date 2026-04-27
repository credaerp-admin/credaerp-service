package com.saitech.pos.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.saitech.pos.dao.TaxReportDAO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

public class Gstr3bJsonBuilder {

    private final TaxReportDAO taxReportDAO;

    public Gstr3bJsonBuilder(TaxReportDAO taxReportDAO) {
        this.taxReportDAO = taxReportDAO;
    }

    public String buildGstr3bJson(String gstin, String periodMmYyyy, LocalDate start, LocalDate end) throws Exception {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("gstin", gstin);
        root.put("ret_period", periodMmYyyy);

        List<Map<String, Object>> reportRows = taxReportDAO.getGstr3bReport(start, end);
        if (reportRows == null) reportRows = new ArrayList<>();

        root.put("sup_details", buildSupplies(reportRows));
        root.put("itc_details", buildItc(reportRows));

        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        return mapper.writeValueAsString(root);
    }

    private Map<String, Object> buildSupplies(List<Map<String, Object>> reportRows) {
        Map<String, Object> supDetails = new LinkedHashMap<>();

        // 3.1(a) Outward taxable supplies
        supDetails.put("osup_det", getValuesByTableCode(reportRows, "3.1(a)"));
        // 3.1(b) Outward taxable supplies (zero rated)
        supDetails.put("osup_zero", getValuesByTableCode(reportRows, "3.1(b)"));
        // 3.1(c) Other outward supplies (Nil rated, exempted)
        supDetails.put("osup_nil_exmp", getValuesByTableCode(reportRows, "3.1(c)"));
        // 3.1(d) Inward supplies (liable to reverse charge)
        supDetails.put("isup_rev", getValuesByTableCode(reportRows, "3.1(d)"));
        // 3.1(e) Non-GST outward supplies
        supDetails.put("osup_nongst", getValuesByTableCode(reportRows, "3.1(e)"));

        return supDetails;
    }

    private Map<String, Object> buildItc(List<Map<String, Object>> reportRows) {
        Map<String, Object> itcDetails = new LinkedHashMap<>();

        // 4(A) ITC Available
        List<Map<String, Object>> itcAvl = new ArrayList<>();
        // In GSTR-3B JSON, 4(A)(5) is often index 4 in a list or specific key
        itcAvl.add(getValuesByTableCode(reportRows, "4(A)(5)"));
        itcDetails.put("itc_avl", itcAvl);

        // 4(B) ITC Reversed
        List<Map<String, Object>> itcRev = new ArrayList<>();
        itcRev.add(getValuesByTableCode(reportRows, "4(B)"));
        itcDetails.put("itc_rev", itcRev);

        // 4(D) Ineligible ITC
        List<Map<String, Object>> itcInelg = new ArrayList<>();
        itcInelg.add(getValuesByTableCode(reportRows, "4(D)"));
        itcDetails.put("itc_inelg", itcInelg);

        return itcDetails;
    }

    private Map<String, Object> getValuesByTableCode(List<Map<String, Object>> rows, String code) {
        Map<String, Object> values = new LinkedHashMap<>();
        Map<String, Object> row = rows.stream()
                .filter(r -> code.equals(r.get("table_code")))
                .findFirst()
                .orElse(null);

        if (row != null) {
            values.put("txval", scale(getBigDecimal(row.get("taxable_value"))));
            values.put("iamt", scale(getBigDecimal(row.get("igst"))));
            values.put("camt", scale(getBigDecimal(row.get("cgst"))));
            values.put("samt", scale(getBigDecimal(row.get("sgst"))));
            values.put("csamt", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        } else {
            values.put("txval", scale(BigDecimal.ZERO));
            values.put("iamt", scale(BigDecimal.ZERO));
            values.put("camt", scale(BigDecimal.ZERO));
            values.put("samt", scale(BigDecimal.ZERO));
            values.put("csamt", scale(BigDecimal.ZERO));
        }
        return values;
    }

    private BigDecimal getBigDecimal(Object value) {
        if (value == null) return BigDecimal.ZERO;
        if (value instanceof BigDecimal) return (BigDecimal) value;
        if (value instanceof Number) return new BigDecimal(((Number) value).doubleValue());
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private BigDecimal scale(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
