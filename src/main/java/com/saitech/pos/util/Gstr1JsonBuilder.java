package com.saitech.pos.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.saitech.pos.dao.TaxReportDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class Gstr1JsonBuilder {

    private static final Logger logger = LoggerFactory.getLogger(Gstr1JsonBuilder.class);
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private final TaxReportDAO taxReportDAO;

    public Gstr1JsonBuilder(TaxReportDAO taxReportDAO) {
        this.taxReportDAO = taxReportDAO;
    }

    public String buildGstr1Json(String gstin, String periodMmYyyy, LocalDate start, LocalDate end) throws Exception {
        return buildGstr1Json(gstin, periodMmYyyy, start, end, Set.of());
    }

    /**
     * Builds a GSTR-1 upload JSON while excluding B2B invoices for months already
     * furnished through IFF under QRMP. Month keys use yyyy-MM.
     */
    public String buildGstr1Json(String gstin, String periodMmYyyy, LocalDate start, LocalDate end,
                                 Set<String> iffFurnishedMonthKeys) throws Exception {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("gstin", gstin);
        
        // Format: MMyyyy for GST Portal
        String portalFp = periodMmYyyy;
        if (periodMmYyyy.length() == 6 && periodMmYyyy.startsWith("20")) {
            portalFp = periodMmYyyy.substring(4) + periodMmYyyy.substring(0, 4);
        }
        root.put("fp", portalFp);
        
        List<Map<String, Object>> allRows = taxReportDAO.getGSTR1Report(start, end);
        if (allRows == null) allRows = new ArrayList<>();
        allRows = excludeIffFurnishedB2bRows(allRows, iffFurnishedMonthKeys);

        // Rule 9 aggregate turnover: net outward taxable (sales sections add; CDNR/CDNUR subtract) — same basis as filing recon.
        BigDecimal curGt = GstGstr1TurnoverUtil.netOutwardTaxableFromGstr1Rows(allRows);
        
        BigDecimal gt = taxReportDAO.getPreviousFinancialYearTurnover(start);
        
        root.put("gt", scale(gt));
        root.put("cur_gt", scale(curGt));

        List<Map<String, Object>> hsnRows = taxReportDAO.getHSNSummary(start, end);
        if (hsnRows == null) hsnRows = new ArrayList<>();

        root.put("b2b", buildB2b(allRows));
        root.put("b2cs", buildB2cs(allRows));
        root.put("b2cl", buildB2cl(allRows));
        root.put("cdnr", buildCdnr(allRows));
        root.put("cdnur", buildCdnur(allRows));
        root.put("hsn", buildHsn(hsnRows));
        root.put("nil", buildNil(allRows));

        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        return mapper.writeValueAsString(root);
    }

    public String buildIffJson(String gstin, String periodMmYyyy, LocalDate start, LocalDate end) throws Exception {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("gstin", gstin);

        String portalFp = periodMmYyyy;
        if (periodMmYyyy.length() == 6 && periodMmYyyy.startsWith("20")) {
            portalFp = periodMmYyyy.substring(4) + periodMmYyyy.substring(0, 4);
        }
        root.put("fp", portalFp);

        List<Map<String, Object>> allRows = taxReportDAO.getGSTR1Report(start, end);
        if (allRows == null) allRows = new ArrayList<>();

        List<Map<String, Object>> iffRows = allRows.stream()
                .filter(r -> "B2B".equalsIgnoreCase((String) r.get("section")) || "CDNR".equalsIgnoreCase((String) r.get("section")))
                .collect(Collectors.toList());
        BigDecimal curGt = GstGstr1TurnoverUtil.netOutwardTaxableFromGstr1Rows(iffRows);
        BigDecimal gt = taxReportDAO.getPreviousFinancialYearTurnover(start);

        root.put("gt", scale(gt));
        root.put("cur_gt", scale(curGt));
        
        List<Map<String, Object>> b2bList = buildB2b(iffRows);
        if (!b2bList.isEmpty()) {
            root.put("b2b", b2bList);
        }
        
        List<Map<String, Object>> cdnrList = buildCdnr(iffRows);
        if (!cdnrList.isEmpty()) {
            root.put("cdnr", cdnrList);
        }

        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        return mapper.writeValueAsString(root);
    }

    private List<Map<String, Object>> buildB2b(List<Map<String, Object>> allRows) {
        List<Map<String, Object>> b2bRows = filterBySection(allRows, "B2B");

        // Group by Customer GSTIN (ctin)
        Map<String, List<Map<String, Object>>> groupedByGstin = b2bRows.stream()
                .filter(r -> r.get("gstin") != null && !((String) r.get("gstin")).trim().isEmpty())
                .collect(Collectors.groupingBy(r -> (String) r.get("gstin")));

        List<Map<String, Object>> b2bList = new ArrayList<>();

        for (Map.Entry<String, List<Map<String, Object>>> entry : groupedByGstin.entrySet()) {
            Map<String, Object> customerNode = new LinkedHashMap<>();
            customerNode.put("ctin", entry.getKey());

            // Group by Invoice Number
            Map<String, List<Map<String, Object>>> groupedByInvoice = entry.getValue().stream()
                    .collect(Collectors.groupingBy(r -> (String) r.get("invoice_no")));

            List<Map<String, Object>> invList = new ArrayList<>();
            for (Map.Entry<String, List<Map<String, Object>>> invEntry : groupedByInvoice.entrySet()) {
                List<Map<String, Object>> items = invEntry.getValue();
                Map<String, Object> firstRow = items.get(0);

                Map<String, Object> invNode = new LinkedHashMap<>();
                invNode.put("inum", invEntry.getKey());
                invNode.put("idt", formatDate(firstRow.get("invoice_date")));
                
                // Invoice total value is the sum of total_value for all items in this invoice
                BigDecimal totalVal = items.stream()
                        .map(r -> getBigDecimal(r.get("total_value")))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                invNode.put("val", scale(totalVal));
                
                invNode.put("pos", firstRow.get("pos_state"));
                
                invNode.put("rchrg", normalizeReverseCharge(firstRow.get("reverse_charge")));
                invNode.put("inv_typ", "R");

                List<Map<String, Object>> itmsList = new ArrayList<>();
                int itemNum = 1;
                for (Map<String, Object> itemRow : items) {
                    Map<String, Object> itmNode = new LinkedHashMap<>();
                    itmNode.put("num", itemNum++);
                    
                    Map<String, Object> itmDet = new LinkedHashMap<>();
                    BigDecimal rt = scale(getBigDecimal(itemRow.get("rate")));
                    BigDecimal txval = scale(getBigDecimal(itemRow.get("taxable_value")));
                    BigDecimal iamt = scale(getBigDecimal(itemRow.get("total_igst")));
                    BigDecimal camt = scale(getBigDecimal(itemRow.get("total_cgst")));
                    BigDecimal samt = scale(getBigDecimal(itemRow.get("total_sgst")));

                    GstGstr1TurnoverUtil.warnIfIntraStateCgstSgstMismatch(logger, iamt, camt, samt, "GSTR1 JSON B2B line");

                    itmDet.put("rt", rt);
                    itmDet.put("txval", txval);
                    itmDet.put("iamt", iamt);
                    itmDet.put("camt", camt);
                    itmDet.put("samt", samt);
                    itmDet.put("csamt", scaledCess(itemRow.get("cess_amount")));
                    
                    itmNode.put("itm_det", itmDet);
                    itmsList.add(itmNode);
                }
                invNode.put("itms", itmsList);
                invList.add(invNode);
            }
            customerNode.put("inv", invList);
            b2bList.add(customerNode);
        }
        return b2bList;
    }

    private List<Map<String, Object>> buildB2cs(List<Map<String, Object>> allRows) {
        List<Map<String, Object>> b2csRows = filterBySection(allRows, "B2CS");
        
        // Group by POS and Rate to comply with GST filing requirements
        Map<String, Map<BigDecimal, List<Map<String, Object>>>> grouped = b2csRows.stream()
                .filter(r -> r.get("pos_state") != null)
                .collect(Collectors.groupingBy(
                        r -> (String) r.get("pos_state"),
                        Collectors.groupingBy(r -> getBigDecimal(r.get("rate")))
                ));

        List<Map<String, Object>> b2csList = new ArrayList<>();
        for (Map.Entry<String, Map<BigDecimal, List<Map<String, Object>>>> posEntry : grouped.entrySet()) {
            for (Map.Entry<BigDecimal, List<Map<String, Object>>> rateEntry : posEntry.getValue().entrySet()) {
                List<Map<String, Object>> rows = rateEntry.getValue();
                Map<String, Object> firstRow = rows.get(0);
                
                BigDecimal txval = rows.stream().map(r -> getBigDecimal(r.get("taxable_value"))).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal iamt = rows.stream().map(r -> getBigDecimal(r.get("total_igst"))).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal camt = rows.stream().map(r -> getBigDecimal(r.get("total_cgst"))).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal samt = rows.stream().map(r -> getBigDecimal(r.get("total_sgst"))).reduce(BigDecimal.ZERO, BigDecimal::add);

                GstGstr1TurnoverUtil.warnIfIntraStateCgstSgstMismatch(logger, iamt, camt, samt, "GSTR1 JSON B2CS aggregate");

                Map<String, Object> node = new LinkedHashMap<>();
                // sply_ty is required for interstate B2CS (though pharmacy is mostly intra)
                node.put("sply_ty", "Inter State".equalsIgnoreCase((String) firstRow.get("supply_nature")) ? "INTER" : "INTRA");
                node.put("pos", posEntry.getKey());
                node.put("rt", scale(rateEntry.getKey()));
                node.put("txval", scale(txval));
                node.put("iamt", scale(iamt));
                node.put("camt", scale(camt));
                node.put("samt", scale(samt));
                BigDecimal cs = rows.stream().map(r -> getBigDecimal(r.get("cess_amount"))).reduce(BigDecimal.ZERO, BigDecimal::add);
                node.put("csamt", scale(cs));
                b2csList.add(node);
            }
        }
        return b2csList;
    }

    private List<Map<String, Object>> buildB2cl(List<Map<String, Object>> allRows) {
        List<Map<String, Object>> b2clRows = filterBySection(allRows, "B2CL");

        // Group by POS
        Map<String, List<Map<String, Object>>> groupedByPos = b2clRows.stream()
                .filter(r -> r.get("pos_state") != null)
                .collect(Collectors.groupingBy(r -> (String) r.get("pos_state")));

        List<Map<String, Object>> b2clList = new ArrayList<>();

        for (Map.Entry<String, List<Map<String, Object>>> entry : groupedByPos.entrySet()) {
            Map<String, Object> posNode = new LinkedHashMap<>();
            posNode.put("pos", entry.getKey());

            // Group by Invoice
            Map<String, List<Map<String, Object>>> groupedByInvoice = entry.getValue().stream()
                    .collect(Collectors.groupingBy(r -> (String) r.get("invoice_no")));

            List<Map<String, Object>> invList = new ArrayList<>();
            for (Map.Entry<String, List<Map<String, Object>>> invEntry : groupedByInvoice.entrySet()) {
                List<Map<String, Object>> items = invEntry.getValue();
                Map<String, Object> firstRow = items.get(0);

                Map<String, Object> invNode = new LinkedHashMap<>();
                invNode.put("inum", invEntry.getKey());
                invNode.put("idt", formatDate(firstRow.get("invoice_date")));
                
                BigDecimal totalVal = items.stream()
                        .map(r -> getBigDecimal(r.get("total_value")))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                invNode.put("val", scale(totalVal));

                List<Map<String, Object>> itmsList = new ArrayList<>();
                int itemNum = 1;
                for (Map<String, Object> itemRow : items) {
                    Map<String, Object> itmNode = new LinkedHashMap<>();
                    itmNode.put("num", itemNum++);
                    
                    Map<String, Object> itmDet = new LinkedHashMap<>();
                    itmDet.put("rt", scale(getBigDecimal(itemRow.get("rate"))));
                    itmDet.put("txval", scale(getBigDecimal(itemRow.get("taxable_value"))));
                    itmDet.put("iamt", scale(getBigDecimal(itemRow.get("total_igst"))));
                    // B2CL is interstate, so usually no CGST/SGST, but we map it if present per strict schema
                    itmNode.put("itm_det", itmDet);
                    itmsList.add(itmNode);
                }
                invNode.put("itms", itmsList);
                invList.add(invNode);
            }
            posNode.put("inv", invList);
            b2clList.add(posNode);
        }
        return b2clList;
    }

    private List<Map<String, Object>> buildCdnr(List<Map<String, Object>> allRows) {
        List<Map<String, Object>> cdnrRows = filterBySection(allRows, "CDNR");

        Map<String, List<Map<String, Object>>> groupedByGstin = cdnrRows.stream()
                .filter(r -> r.get("gstin") != null && !((String) r.get("gstin")).trim().isEmpty())
                .collect(Collectors.groupingBy(r -> (String) r.get("gstin")));

        List<Map<String, Object>> cdnrList = new ArrayList<>();

        for (Map.Entry<String, List<Map<String, Object>>> entry : groupedByGstin.entrySet()) {
            Map<String, Object> customerNode = new LinkedHashMap<>();
            customerNode.put("ctin", entry.getKey());

            Map<String, List<Map<String, Object>>> groupedByNote = entry.getValue().stream()
                    .collect(Collectors.groupingBy(r -> (String) r.get("invoice_no")));

            List<Map<String, Object>> ntList = new ArrayList<>();
            for (Map.Entry<String, List<Map<String, Object>>> ntEntry : groupedByNote.entrySet()) {
                List<Map<String, Object>> items = ntEntry.getValue();
                Map<String, Object> firstRow = items.get(0);

                Map<String, Object> ntNode = new LinkedHashMap<>();
                ntNode.put("nt_num", ntEntry.getKey());
                ntNode.put("nt_dt", formatDate(firstRow.get("invoice_date")));
                // Assume Credit Note for returns
                ntNode.put("ntty", "C"); 
                
                BigDecimal totalVal = items.stream()
                        .map(r -> getBigDecimal(r.get("total_value")))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                ntNode.put("val", scale(totalVal));

                List<Map<String, Object>> itmsList = new ArrayList<>();
                int itemNum = 1;
                for (Map<String, Object> itemRow : items) {
                    Map<String, Object> itmNode = new LinkedHashMap<>();
                    itmNode.put("num", itemNum++);
                    
                    Map<String, Object> itmDet = new LinkedHashMap<>();
                    BigDecimal rt = scale(getBigDecimal(itemRow.get("rate")));
                    BigDecimal txval = scale(getBigDecimal(itemRow.get("taxable_value")));
                    BigDecimal iamt = scale(getBigDecimal(itemRow.get("total_igst")));
                    BigDecimal camt = scale(getBigDecimal(itemRow.get("total_cgst")));
                    BigDecimal samt = scale(getBigDecimal(itemRow.get("total_sgst")));

                    GstGstr1TurnoverUtil.warnIfIntraStateCgstSgstMismatch(logger, iamt, camt, samt, "GSTR1 JSON CDNR line");

                    itmDet.put("rt", rt);
                    itmDet.put("txval", txval);
                    itmDet.put("iamt", iamt);
                    itmDet.put("camt", camt);
                    itmDet.put("samt", samt);
                    itmDet.put("csamt", scaledCess(itemRow.get("cess_amount")));
                    
                    itmNode.put("itm_det", itmDet);
                    itmsList.add(itmNode);
                }
                ntNode.put("itms", itmsList);
                ntList.add(ntNode);
            }
            customerNode.put("nt", ntList);
            cdnrList.add(customerNode);
        }
        return cdnrList;
    }

    private List<Map<String, Object>> buildCdnur(List<Map<String, Object>> allRows) {
        List<Map<String, Object>> cdnurRows = filterBySection(allRows, "CDNUR");
        // Similar structure to B2CL but for notes. 
        // Typically grouped by note.
        List<Map<String, Object>> cdnurList = new ArrayList<>();
        
        Map<String, List<Map<String, Object>>> groupedByNote = cdnurRows.stream()
                .collect(Collectors.groupingBy(r -> (String) r.get("invoice_no")));

        for (Map.Entry<String, List<Map<String, Object>>> ntEntry : groupedByNote.entrySet()) {
            List<Map<String, Object>> items = ntEntry.getValue();
            Map<String, Object> firstRow = items.get(0);

            Map<String, Object> ntNode = new LinkedHashMap<>();
            ntNode.put("typ", "B2CL"); // Can be B2CL or EXPW
            ntNode.put("nt_num", ntEntry.getKey());
            ntNode.put("nt_dt", formatDate(firstRow.get("invoice_date")));
            ntNode.put("ntty", "C"); 
            
            BigDecimal totalVal = items.stream()
                    .map(r -> getBigDecimal(r.get("total_value")))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            ntNode.put("val", scale(totalVal));

            List<Map<String, Object>> itmsList = new ArrayList<>();
            int itemNum = 1;
            for (Map<String, Object> itemRow : items) {
                Map<String, Object> itmNode = new LinkedHashMap<>();
                itmNode.put("num", itemNum++);
                
                Map<String, Object> itmDet = new LinkedHashMap<>();
                itmDet.put("rt", scale(getBigDecimal(itemRow.get("rate"))));
                itmDet.put("txval", scale(getBigDecimal(itemRow.get("taxable_value"))));
                itmDet.put("iamt", scale(getBigDecimal(itemRow.get("total_igst"))));
                
                itmNode.put("itm_det", itmDet);
                itmsList.add(itmNode);
            }
            ntNode.put("itms", itmsList);
            cdnurList.add(ntNode);
        }

        return cdnurList;
    }

    private Map<String, Object> buildHsn(List<Map<String, Object>> hsnRows) {
        Map<String, Object> hsnNode = new LinkedHashMap<>();
        List<Map<String, Object>> dataList = new ArrayList<>();

        int num = 1;
        for (Map<String, Object> row : hsnRows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("num", num++);
            item.put("hsn_sc", row.get("hsn"));
            item.put("desc", firstNonBlank(row.get("hsn_description"), row.get("item_name"), "Medicines"));
            item.put("uqc", normalizeUqc((String) row.get("uqc")));
            item.put("qty", scale(getBigDecimal(row.get("unit_qty"))));
            item.put("val", scale(getBigDecimal(row.get("total"))));
            item.put("txval", scale(getBigDecimal(row.get("taxable_value"))));
            
            BigDecimal iamt = scale(getBigDecimal(row.get("igst")));
            BigDecimal camt = scale(getBigDecimal(row.get("cgst")));
            BigDecimal samt = scale(getBigDecimal(row.get("sgst")));

            GstGstr1TurnoverUtil.warnIfIntraStateCgstSgstMismatch(logger, iamt, camt, samt, "GSTR1 JSON HSN row");

            item.put("iamt", iamt);
            item.put("camt", camt);
            item.put("samt", samt);
            item.put("csamt", scaledCess(row.get("cess_amount")));
            dataList.add(item);
        }

        hsnNode.put("data", dataList);
        return hsnNode;
    }

    private Map<String, Object> buildNil(List<Map<String, Object>> allRows) {
        List<Map<String, Object>> nilRows = filterBySection(allRows, "NIL_RATED");
        List<Map<String, Object>> exemptRows = filterBySection(allRows, "EXEMPT");
        
        Map<String, Object> nilNode = new LinkedHashMap<>();
        List<Map<String, Object>> invList = new ArrayList<>();

        // Group by intra/inter state. The prompt simplifies this to INTRA.
        BigDecimal nilAmt = nilRows.stream().map(r -> getBigDecimal(r.get("taxable_value"))).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal exptAmt = exemptRows.stream().map(r -> getBigDecimal(r.get("taxable_value"))).reduce(BigDecimal.ZERO, BigDecimal::add);

        if (nilAmt.compareTo(BigDecimal.ZERO) > 0 || exptAmt.compareTo(BigDecimal.ZERO) > 0) {
            Map<String, Object> intraNode = new LinkedHashMap<>();
            intraNode.put("sply_ty", "INTRA");
            intraNode.put("nil_amt", scale(nilAmt));
            intraNode.put("expt_amt", scale(exptAmt));
            intraNode.put("ngsup_amt", scale(BigDecimal.ZERO));
            invList.add(intraNode);
        }

        nilNode.put("inv", invList);
        return nilNode;
    }

    private List<Map<String, Object>> filterBySection(List<Map<String, Object>> allRows, String section) {
        return allRows.stream()
                .filter(r -> section.equalsIgnoreCase((String) r.get("section")))
                .collect(Collectors.toList());
    }

    private List<Map<String, Object>> excludeIffFurnishedB2bRows(List<Map<String, Object>> allRows,
                                                                 Set<String> iffFurnishedMonthKeys) {
        if (iffFurnishedMonthKeys == null || iffFurnishedMonthKeys.isEmpty()) {
            return allRows;
        }
        return allRows.stream()
                .filter(row -> {
                    String section = row.get("section") != null ? row.get("section").toString() : "";
                    if (!"B2B".equalsIgnoreCase(section)) return true;
                    String monthKey = monthKey(row.get("invoice_date"));
                    return monthKey.isBlank() || !iffFurnishedMonthKeys.contains(monthKey);
                })
                .collect(Collectors.toList());
    }

    private String monthKey(Object dateObj) {
        if (dateObj instanceof LocalDate d) return d.toString().substring(0, 7);
        if (dateObj instanceof java.sql.Date d) return d.toLocalDate().toString().substring(0, 7);
        if (dateObj != null && dateObj.toString().length() >= 7) return dateObj.toString().substring(0, 7);
        return "";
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

    private BigDecimal scaledCess(Object raw) {
        return scale(getBigDecimal(raw));
    }

    private String formatDate(Object dateObj) {
        if (dateObj == null) return "";
        if (dateObj instanceof LocalDate) {
            return ((LocalDate) dateObj).format(DATE_FORMATTER);
        }
        if (dateObj instanceof java.sql.Date) {
            return ((java.sql.Date) dateObj).toLocalDate().format(DATE_FORMATTER);
        }
        return dateObj.toString();
    }

    private String normalizeUqc(String uqc) {
        if (uqc == null) return "OTH";
        String normalized = uqc.toUpperCase().trim();
        if (normalized.contains("STRIP")) return "STR";
        if (normalized.contains("BOTTLE")) return "BOT";
        if (normalized.contains("BOX")) return "BOX";
        if (normalized.contains("NOS") || normalized.contains("UNIT") || normalized.contains("PIECE")) return "NOS";
        if (normalized.contains("KG")) return "KGS";
        if (normalized.contains("GM")) return "GMS";
        if (normalized.contains("ML")) return "MLT";
        if (normalized.contains("LTR")) return "LTR";
        return "OTH";
    }

    private String normalizeReverseCharge(Object raw) {
        if (raw instanceof Boolean b) return b ? "Y" : "N";
        if (raw == null) return "N";
        String v = raw.toString().trim();
        return "Y".equalsIgnoreCase(v) || "TRUE".equalsIgnoreCase(v) || "1".equals(v) ? "Y" : "N";
    }

    private String firstNonBlank(Object... values) {
        for (Object value : values) {
            if (value == null) continue;
            String text = value.toString().trim();
            if (!text.isEmpty()) return text;
        }
        return "";
    }
}
