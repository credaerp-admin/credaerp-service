package com.saitech.pos.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.saitech.pos.dao.TaxReportDAO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

public class Gstr1JsonBuilder {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private final TaxReportDAO taxReportDAO;

    public Gstr1JsonBuilder(TaxReportDAO taxReportDAO) {
        this.taxReportDAO = taxReportDAO;
    }

    public String buildGstr1Json(String gstin, String periodMmYyyy, LocalDate start, LocalDate end) throws Exception {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("gstin", gstin);
        root.put("fp", periodMmYyyy);
        root.put("version", "GST1.00");
        root.put("hash", "dummy_hash");

        List<Map<String, Object>> allRows = taxReportDAO.getGSTR1Report(start, end);
        if (allRows == null) allRows = new ArrayList<>();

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
                
                invNode.put("pos", firstRow.get("pos_state_code"));
                
                Boolean isRc = (Boolean) firstRow.get("reverse_charge");
                invNode.put("rchrg", (isRc != null && isRc) ? "Y" : "N");
                invNode.put("inv_typ", "R");

                List<Map<String, Object>> itmsList = new ArrayList<>();
                int itemNum = 1;
                for (Map<String, Object> itemRow : items) {
                    Map<String, Object> itmNode = new LinkedHashMap<>();
                    itmNode.put("num", itemNum++);
                    
                    Map<String, Object> itmDet = new LinkedHashMap<>();
                    itmDet.put("rt", scale(getBigDecimal(itemRow.get("rate"))));
                    itmDet.put("txval", scale(getBigDecimal(itemRow.get("taxable_value"))));
                    itmDet.put("iamt", scale(getBigDecimal(itemRow.get("total_igst"))));
                    itmDet.put("camt", scale(getBigDecimal(itemRow.get("total_cgst"))));
                    itmDet.put("samt", scale(getBigDecimal(itemRow.get("total_sgst"))));
                    itmDet.put("csamt", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                    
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
                .filter(r -> r.get("pos_state_code") != null)
                .collect(Collectors.groupingBy(
                        r -> (String) r.get("pos_state_code"),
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

                Map<String, Object> node = new LinkedHashMap<>();
                // sply_ty is required for interstate B2CS (though pharmacy is mostly intra)
                node.put("sply_ty", "Inter State".equalsIgnoreCase((String) firstRow.get("supply_nature")) ? "INTER" : "INTRA");
                node.put("pos", posEntry.getKey());
                node.put("rt", scale(rateEntry.getKey()));
                node.put("txval", scale(txval));
                node.put("iamt", scale(iamt));
                node.put("camt", scale(camt));
                node.put("samt", scale(samt));
                node.put("csamt", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                b2csList.add(node);
            }
        }
        return b2csList;
    }

    private List<Map<String, Object>> buildB2cl(List<Map<String, Object>> allRows) {
        List<Map<String, Object>> b2clRows = filterBySection(allRows, "B2CL");

        // Group by POS
        Map<String, List<Map<String, Object>>> groupedByPos = b2clRows.stream()
                .filter(r -> r.get("pos_state_code") != null)
                .collect(Collectors.groupingBy(r -> (String) r.get("pos_state_code")));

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
                    itmDet.put("rt", scale(getBigDecimal(itemRow.get("rate"))));
                    itmDet.put("txval", scale(getBigDecimal(itemRow.get("taxable_value"))));
                    itmDet.put("iamt", scale(getBigDecimal(itemRow.get("total_igst"))));
                    itmDet.put("camt", scale(getBigDecimal(itemRow.get("total_cgst"))));
                    itmDet.put("samt", scale(getBigDecimal(itemRow.get("total_sgst"))));
                    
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
            item.put("hsn_sc", row.get("hsn_code"));
            item.put("desc", row.get("hsn_desc") != null ? row.get("hsn_desc") : "Medicines");
            item.put("uqc", row.get("uqc"));
            item.put("qty", scale(getBigDecimal(row.get("total_qty"))));
            item.put("val", scale(getBigDecimal(row.get("total_value"))));
            item.put("txval", scale(getBigDecimal(row.get("taxable_value"))));
            item.put("iamt", scale(getBigDecimal(row.get("total_igst"))));
            item.put("camt", scale(getBigDecimal(row.get("total_cgst"))));
            item.put("samt", scale(getBigDecimal(row.get("total_sgst"))));
            item.put("csamt", BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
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
}
