package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saitech.pos.dao.Gst2bImportDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Gstr2bImportService {
    private static final Logger logger = LoggerFactory.getLogger(Gstr2bImportService.class);
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    
    private final Gst2bImportDAO importDAO;
    private final ObjectMapper mapper = new ObjectMapper();

    public Gstr2bImportService() {
        this.importDAO = new Gst2bImportDAO();
    }

    public Gstr2bImportService(Gst2bImportDAO importDAO) {
        this.importDAO = importDAO;
    }

    public record ImportSummary(int recordCount, String status, String message, String taxPeriod, int importedRows) {}

    public void importJson(File jsonFile) throws Exception {
        importGstr2bJson(jsonFile, "UNKNOWN");
    }

    public ImportSummary importGstr2bJson(File jsonFile, String taxPeriod) throws Exception {
        JsonNode root = mapper.readTree(jsonFile);
        String gstin = root.path("gstin").asText();
        
        List<Map<String, Object>> records = new ArrayList<>();
        
        // Parse B2B
        JsonNode b2b = root.path("b2b");
        if (b2b.isArray()) {
            for (JsonNode supplierNode : b2b) {
                String supplierGstin = supplierNode.path("ctin").asText();
                JsonNode invs = supplierNode.path("inv");
                if (invs.isArray()) {
                    for (JsonNode inv : invs) {
                        records.add(parseInvoice(gstin, supplierGstin, inv));
                    }
                }
            }
        }
        
        // Parse CDNR (Credit/Debit Notes)
        JsonNode cdnr = root.path("cdnr");
        if (cdnr.isArray()) {
            for (JsonNode supplierNode : cdnr) {
                String supplierGstin = supplierNode.path("ctin").asText();
                JsonNode nts = supplierNode.path("nt");
                if (nts.isArray()) {
                    for (JsonNode nt : nts) {
                        records.add(parseNote(gstin, supplierGstin, nt));
                    }
                }
            }
        }

        if (!records.isEmpty()) {
            // Infer tax period if unknown
            String period = taxPeriod;
            if ("UNKNOWN".equals(period) && records.get(0).get("invoice_date") != null) {
                LocalDate date = (LocalDate) records.get(0).get("invoice_date");
                period = String.format("%d-%02d", date.getYear(), date.getMonthValue());
            }

            if (!"UNKNOWN".equals(period)) {
                importDAO.deleteByPeriod(period);
            }
            
            importDAO.saveImportBatch(records);
            logger.info("Imported {} records from GSTR-2B JSON: {}", records.size(), jsonFile.getName());
            return new ImportSummary(records.size(), "SUCCESS", "Successfully imported " + records.size() + " records.", taxPeriod, records.size());
        } else {
            return new ImportSummary(0, "EMPTY", "No valid B2B or CDNR records found in JSON.", taxPeriod, 0);
        }
    }

    private Map<String, Object> parseInvoice(String gstin, String supplierGstin, JsonNode inv) {
        Map<String, Object> map = new HashMap<>();
        map.put("gstin", gstin);
        map.put("supplier_gstin", supplierGstin);
        map.put("invoice_no", inv.path("inum").asText());
        map.put("invoice_date", LocalDate.parse(inv.path("idt").asText(), DATE_FORMATTER));
        
        BigDecimal taxable = BigDecimal.ZERO;
        BigDecimal iamt = BigDecimal.ZERO;
        BigDecimal camt = BigDecimal.ZERO;
        BigDecimal samt = BigDecimal.ZERO;
        
        JsonNode itms = inv.path("itms");
        if (itms.isArray()) {
            for (JsonNode itm : itms) {
                JsonNode det = itm.path("itm_det");
                taxable = taxable.add(new BigDecimal(det.path("txval").asText("0")));
                iamt = iamt.add(new BigDecimal(det.path("iamt").asText("0")));
                camt = camt.add(new BigDecimal(det.path("camt").asText("0")));
                samt = samt.add(new BigDecimal(det.path("samt").asText("0")));
            }
        }
        
        map.put("taxable_value", taxable);
        map.put("igst", iamt);
        map.put("cgst", camt);
        map.put("sgst", samt);
        map.put("source_json", inv.toString());
        
        return map;
    }

    private Map<String, Object> parseNote(String gstin, String supplierGstin, JsonNode nt) {
        Map<String, Object> map = new HashMap<>();
        map.put("gstin", gstin);
        map.put("supplier_gstin", supplierGstin);
        map.put("invoice_no", nt.path("nt_num").asText());
        map.put("invoice_date", LocalDate.parse(nt.path("nt_dt").asText(), DATE_FORMATTER));
        
        BigDecimal taxable = BigDecimal.ZERO;
        BigDecimal iamt = BigDecimal.ZERO;
        BigDecimal camt = BigDecimal.ZERO;
        BigDecimal samt = BigDecimal.ZERO;
        
        // GSTR-2B Notes usually have negative impact if it's a credit note, 
        // but the JSON values are usually absolute. 
        // We'll store them as is for matching.
        JsonNode itms = nt.path("itms");
        if (itms.isArray()) {
            for (JsonNode itm : itms) {
                JsonNode det = itm.path("itm_det");
                taxable = taxable.add(new BigDecimal(det.path("txval").asText("0")));
                iamt = iamt.add(new BigDecimal(det.path("iamt").asText("0")));
                camt = camt.add(new BigDecimal(det.path("camt").asText("0")));
                samt = samt.add(new BigDecimal(det.path("samt").asText("0")));
            }
        }
        
        map.put("taxable_value", taxable);
        map.put("igst", iamt);
        map.put("cgst", camt);
        map.put("sgst", samt);
        map.put("source_json", nt.toString());
        
        return map;
    }
}
