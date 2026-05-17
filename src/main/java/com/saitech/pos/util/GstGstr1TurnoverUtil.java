package com.saitech.pos.util;

import org.slf4j.Logger;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Net outward taxable turnover from GSTR-1 section rows — aligned with books reconciliation
 * (credit / debit note sections reduce net supply). Matches the net logic used in
 * {@code GstFilingController} for portal vs books comparison.
 */
public final class GstGstr1TurnoverUtil {

    private GstGstr1TurnoverUtil() {
    }

    /**
     * Net taxable value for aggregate turnover (cur_gt style): outward sections add,
     * CDNR/CDNUR subtract; DOC/SUMMARY/NIL_RATED/EXEMPT/NON_GST are excluded from this subtotal.
     */
    public static BigDecimal netOutwardTaxableFromGstr1Rows(List<Map<String, Object>> rows) {
        if (rows == null || rows.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal net = BigDecimal.ZERO;
        for (Map<String, Object> r : rows) {
            Object secObj = r.get("section");
            String section = secObj != null ? secObj.toString().trim().toUpperCase(Locale.ROOT) : "";
            if (section.isEmpty()) {
                continue;
            }
            BigDecimal taxable = toBigDecimal(r.get("taxable_value"));
            if ("CDNR".equals(section) || "CDNUR".equals(section)) {
                net = net.subtract(taxable);
            } else if ("DOC".equals(section) || "SUMMARY".equals(section)
                    || "NIL_RATED".equals(section) || "EXEMPT".equals(section) || "NON_GST".equals(section)) {
                // Non-additive / narrative — excluded from this turnover subtotal
            } else {
                net = net.add(taxable);
            }
        }
        return net;
    }

    public static BigDecimal toBigDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return BigDecimal.valueOf(((Number) value).doubleValue());
        }
        try {
            return new BigDecimal(value.toString().trim());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    /**
     * Logs CGST/SGST asymmetry on intra-state supplies without altering book values (ERP-grade fidelity).
     */
    public static void warnIfIntraStateCgstSgstMismatch(Logger log, BigDecimal igst, BigDecimal cgst, BigDecimal sgst, String context) {
        if (log == null || igst == null || cgst == null || sgst == null) {
            return;
        }
        if (igst.compareTo(BigDecimal.ZERO) == 0 && cgst.compareTo(sgst) != 0) {
            log.warn("GST intra-state CGST/SGST mismatch in {} — cgst={} sgst={} (keeping book values; correct source line items)",
                    context, cgst, sgst);
        }
    }
}
