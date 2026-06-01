package com.saitech.pos.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.saitech.pos.dao.TaxReportDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class Gstr3bJsonBuilder {

    private static final Logger logger = LoggerFactory.getLogger(Gstr3bJsonBuilder.class);
    private final TaxReportDAO taxReportDAO;

    public Gstr3bJsonBuilder(TaxReportDAO taxReportDAO) {
        this.taxReportDAO = taxReportDAO;
    }

    public String buildGstr3bJson(String gstin, String portalPeriod, LocalDate start, LocalDate end, String internalFilingPeriod) throws Exception {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("gstin", gstin);
        // Format: MMyyyy for GST Portal
        String portalFp = portalPeriod;
        if (portalPeriod.length() == 6 && portalPeriod.startsWith("20")) {
            portalFp = portalPeriod.substring(4) + portalPeriod.substring(0, 4);
        }
        root.put("ret_period", portalFp);

        List<Map<String, Object>> reportRows = taxReportDAO.getGstr3bReport(start, end, internalFilingPeriod);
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
        itcAvl.add(getValuesByTableCode(reportRows, "4(A)(3)", "ISRC"));
        itcAvl.add(getValuesByTableCode(reportRows, "4(A)(5)", "OTH"));
        itcDetails.put("itc_avl", itcAvl);

        // 4(B) ITC Reversed
        List<Map<String, Object>> itcRev = new ArrayList<>();
        itcRev.add(getValuesByTableCode(reportRows, "4(B)", "REVT"));
        itcDetails.put("itc_rev", itcRev);

        // 4(D) Ineligible ITC
        List<Map<String, Object>> itcInelg = new ArrayList<>();
        itcInelg.add(getValuesByTableCode(reportRows, "4(D)", "INELG"));
        itcDetails.put("itc_inelg", itcInelg);

        return itcDetails;
    }

    private Map<String, Object> getValuesByTableCode(List<Map<String, Object>> rows, String code) {
        return getValuesByTableCode(rows, code, null);
    }

    private Map<String, Object> getValuesByTableCode(List<Map<String, Object>> rows, String code, String type) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (type != null) {
            values.put("ty", type);
        }
        
        Map<String, Object> row = rows.stream()
                .filter(r -> code.equals(r.get("table_code")))
                .findFirst()
                .orElse(null);

        if (row != null) {
            BigDecimal txval = scale(getBigDecimal(row.get("taxable_value")));
            BigDecimal iamt = scale(getBigDecimal(row.get("igst")));
            BigDecimal camt = scale(getBigDecimal(row.get("cgst")));
            BigDecimal samt = scale(getBigDecimal(row.get("sgst")));
            BigDecimal csamt = scale(getBigDecimal(row.getOrDefault("cess_amount", row.get("cess"))));

            GstGstr1TurnoverUtil.warnIfIntraStateCgstSgstMismatch(logger, iamt, camt, samt, "GSTR3B JSON supply row");

            values.put("txval", txval);
            values.put("iamt", iamt);
            values.put("camt", camt);
            values.put("samt", samt);
            values.put("csamt", csamt);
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
