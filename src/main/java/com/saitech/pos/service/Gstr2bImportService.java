package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saitech.pos.dao.Gst2bImportDAO;
import com.saitech.pos.dao.GstPortalImportDAO;
import com.saitech.pos.model.GstPortalImportBatch;
import com.saitech.pos.model.GstPortalPurchaseDoc;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import java.io.File;
import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Imports the GSTN GSTR-2B JSON format, including QRMP quarterly files. */
public class Gstr2bImportService {
    private static final Logger logger = LoggerFactory.getLogger(Gstr2bImportService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter GSTN_DATE = DateTimeFormatter.ofPattern("dd-MM-uuuu");
    private static final String SOURCE_TYPE = "GSTR2B";
    private static final String IMPORT_TYPE = "GSTR2B_JSON";

    private final Gst2bImportDAO importDAO;
    private final GstPortalImportDAO portalDAO;

    public Gstr2bImportService() {
        this(new Gst2bImportDAO(), new GstPortalImportDAO());
    }

    public Gstr2bImportService(Gst2bImportDAO importDAO) {
        this(importDAO, new GstPortalImportDAO());
    }

    public Gstr2bImportService(Gst2bImportDAO importDAO, GstPortalImportDAO portalDAO) {
        this.importDAO = importDAO;
        this.portalDAO = portalDAO;
    }

    public record ImportSummary(int recordCount, String status, String message, String taxPeriod, int importedRows) {}

    public void importJson(File jsonFile) throws Exception {
        importGstr2bJson(jsonFile, "UNKNOWN");
    }

    public ImportSummary importGstr2bJson(File jsonFile, String fallbackTaxPeriod) throws Exception {
        JsonNode root = MAPPER.readTree(jsonFile);
        JsonNode data = root.path("data").isObject() ? root.path("data") : root;
        JsonNode docdata = data.path("docdata").isObject() ? data.path("docdata") : data;
        String gstin = firstText(data, root, "gstin");
        String taxPeriod = resolveTaxPeriod(data, fallbackTaxPeriod);
        List<GstPortalPurchaseDoc> docs = new ArrayList<>();
        List<Map<String, Object>> legacyRecords = new ArrayList<>();

        collectDocuments(docdata.path("b2b"), "B2B", "inv", gstin, taxPeriod, docs, legacyRecords);
        collectDocuments(docdata.path("cdnr"), "CDNR", "nt", gstin, taxPeriod, docs, legacyRecords);

        if (docs.isEmpty()) {
            return new ImportSummary(0, "EMPTY", "No B2B or CDNR documents found in the selected GSTR-2B JSON.", taxPeriod, 0);
        }

        int tenantId = TenantContext.getCurrentTenantId();
        Integer importedBy = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null;
        GstPortalImportBatch batch = new GstPortalImportBatch();
        batch.setTenantId(tenantId);
        batch.setTaxPeriod(taxPeriod);
        batch.setImportType(IMPORT_TYPE);
        batch.setSourceFilename(jsonFile.getName());
        batch.setStatus("PROCESSING");
        batch.setTotalRows(docs.size());
        batch.setImportedBy(importedBy);
        int batchId = portalDAO.createImportBatch(batch);

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean autoCommit = conn.getAutoCommit();
            try {
                conn.setAutoCommit(false);
                for (GstPortalPurchaseDoc doc : docs) {
                    doc.setTenantId(tenantId);
                    doc.setBatchId(batchId);
                    doc.setTaxPeriod(taxPeriod);
                    doc.setSourceType(SOURCE_TYPE);
                }
                portalDAO.deletePortalPurchaseDocsForPeriod(conn, taxPeriod, SOURCE_TYPE);
                portalDAO.insertPortalPurchaseDocs(conn, docs);
                portalDAO.upsertPortalImportMetadata(conn, taxPeriod, LocalDateTime.now());
                portalDAO.markBatchCompleted(conn, batchId, docs.size(), docs.size(), 0);
                conn.commit();
            } catch (Exception e) {
                try { conn.rollback(); } catch (Exception rollbackError) { logger.warn("Unable to roll back GSTR-2B import", rollbackError); }
                portalDAO.markBatchFailed(batchId, docs.size(), 0, docs.size(), e.getMessage());
                throw e;
            } finally {
                try { conn.setAutoCommit(autoCommit); } catch (Exception ignored) { }
            }
        }

        // Keep the legacy summary table populated for existing dashboard/report queries.
        importDAO.deleteByPeriod(taxPeriod);
        importDAO.saveImportBatch(legacyRecords);
        logger.info("Imported {} GSTR-2B documents for {} from {}", docs.size(), taxPeriod, jsonFile.getName());
        return new ImportSummary(docs.size(), "SUCCESS", "Successfully imported " + docs.size() + " GSTR-2B documents.", taxPeriod, docs.size());
    }

    private void collectDocuments(JsonNode suppliers, String section, String arrayName, String gstin,
                                  String taxPeriod, List<GstPortalPurchaseDoc> docs,
                                  List<Map<String, Object>> legacyRecords) {
        if (!suppliers.isArray()) return;
        for (JsonNode supplier : suppliers) {
            String supplierGstin = supplier.path("ctin").asText("");
            String supplierName = supplier.path("trdnm").asText("");
            JsonNode documents = supplier.path(arrayName);
            if (!documents.isArray()) continue;
            for (JsonNode document : documents) {
                GstPortalPurchaseDoc doc = mapDocument(document, section, supplierGstin, supplierName, taxPeriod);
                docs.add(doc);
                legacyRecords.add(toLegacyRecord(gstin, doc));
            }
        }
    }

    private GstPortalPurchaseDoc mapDocument(JsonNode node, String section, String supplierGstin,
                                             String supplierName, String taxPeriod) {
        boolean creditNote = "CDNR".equals(section) && "C".equalsIgnoreCase(node.path("typ").asText());
        BigDecimal sign = creditNote ? BigDecimal.valueOf(-1) : BigDecimal.ONE;
        Amounts amounts = readAmounts(node).signed(sign);

        GstPortalPurchaseDoc doc = new GstPortalPurchaseDoc();
        doc.setTaxPeriod(taxPeriod);
        doc.setPortalSection(section);
        doc.setSupplierGstin(supplierGstin);
        doc.setSupplierName(supplierName);
        doc.setDocumentType("CDNR".equals(section) ? "CDN" : "INV");
        doc.setDocumentNumber(firstText(node, "inum", "ntnum", "nt_num"));
        doc.setDocumentDate(parseDate(firstText(node, "dt", "idt", "nt_dt")));
        doc.setPosStateCode(node.path("pos").asText(null));
        doc.setReverseCharge("Y".equalsIgnoreCase(node.path("rev").asText()));
        doc.setTaxableValue(amounts.taxable());
        doc.setCgstAmount(amounts.cgst());
        doc.setSgstAmount(amounts.sgst());
        doc.setIgstAmount(amounts.igst());
        doc.setCessAmount(amounts.cess());
        doc.setTotalTax(amounts.totalTax());
        doc.setTotalValue(amounts.totalValue());
        doc.setItcAvailability(node.path("itcavl").asText(null));
        doc.setImsAction(node.path("imsStatus").asText(null));
        doc.setRawPayload(node.toString());
        return doc;
    }

    private Map<String, Object> toLegacyRecord(String gstin, GstPortalPurchaseDoc doc) {
        return Map.ofEntries(
                Map.entry("gstin", gstin),
                Map.entry("supplier_gstin", safe(doc.getSupplierGstin())),
                Map.entry("invoice_no", safe(doc.getDocumentNumber())),
                Map.entry("invoice_date", doc.getDocumentDate()),
                Map.entry("taxable_value", zero(doc.getTaxableValue())),
                Map.entry("cgst", zero(doc.getCgstAmount())),
                Map.entry("sgst", zero(doc.getSgstAmount())),
                Map.entry("igst", zero(doc.getIgstAmount())),
                Map.entry("source_json", safe(doc.getRawPayload())));
    }

    private Amounts readAmounts(JsonNode node) {
        BigDecimal taxable = decimal(node, "txval", "taxable_value");
        BigDecimal cgst = decimal(node, "cgst", "camt", "cgst_amount");
        BigDecimal sgst = decimal(node, "sgst", "samt", "sgst_amount");
        BigDecimal igst = decimal(node, "igst", "iamt", "igst_amount");
        BigDecimal cess = decimal(node, "cess", "csamt", "cess_amount");
        JsonNode items = node.path("items").isArray() ? node.path("items") : node.path("itms");
        if (items.isArray() && taxable.signum() == 0 && cgst.signum() == 0 && sgst.signum() == 0 && igst.signum() == 0 && cess.signum() == 0) {
            for (JsonNode item : items) {
                JsonNode detail = item.has("itm_det") ? item.path("itm_det") : item;
                taxable = taxable.add(decimal(detail, "txval", "taxable_value"));
                cgst = cgst.add(decimal(detail, "cgst", "camt", "cgst_amount"));
                sgst = sgst.add(decimal(detail, "sgst", "samt", "sgst_amount"));
                igst = igst.add(decimal(detail, "igst", "iamt", "igst_amount"));
                cess = cess.add(decimal(detail, "cess", "csamt", "cess_amount"));
            }
        }
        BigDecimal totalTax = cgst.add(sgst).add(igst).add(cess);
        BigDecimal totalValue = decimal(node, "val", "total_value");
        if (totalValue.signum() == 0) totalValue = taxable.add(totalTax);
        return new Amounts(taxable, cgst, sgst, igst, cess, totalTax, totalValue);
    }

    private String resolveTaxPeriod(JsonNode data, String fallback) {
        if (fallback != null && !fallback.isBlank() && !"UNKNOWN".equalsIgnoreCase(fallback)) return fallback.trim();
        String portalPeriod = data.path("rtnprd").asText("");
        if (portalPeriod.matches("\\d{6}")) {
            int month = Integer.parseInt(portalPeriod.substring(0, 2));
            int year = Integer.parseInt(portalPeriod.substring(2));
            return YearMonth.of(year, month).toString();
        }
        throw new IllegalArgumentException("Unable to determine the GSTR-2B tax period.");
    }

    private LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) return null;
        for (DateTimeFormatter formatter : List.of(GSTN_DATE, DateTimeFormatter.ISO_LOCAL_DATE)) {
            try { return LocalDate.parse(value, formatter); } catch (DateTimeParseException ignored) { }
        }
        throw new IllegalArgumentException("Unsupported GSTR-2B document date: " + value);
    }

    private BigDecimal decimal(JsonNode node, String... names) {
        for (String name : names) {
            JsonNode value = node.get(name);
            if (value != null && !value.isNull() && !value.asText().isBlank()) {
                try { return new BigDecimal(value.asText()); } catch (NumberFormatException ignored) { }
            }
        }
        return BigDecimal.ZERO;
    }

    private String firstText(JsonNode primary, JsonNode secondary, String name) {
        String value = primary.path(name).asText("");
        return !value.isBlank() ? value : secondary.path(name).asText("");
    }

    private String firstText(JsonNode node, String... names) {
        for (String name : names) {
            String value = node.path(name).asText("");
            if (!value.isBlank()) return value;
        }
        return "";
    }

    private String safe(String value) { return value == null ? "" : value; }
    private BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    private record Amounts(BigDecimal taxable, BigDecimal cgst, BigDecimal sgst, BigDecimal igst,
                           BigDecimal cess, BigDecimal totalTax, BigDecimal totalValue) {
        private Amounts signed(BigDecimal sign) {
            return new Amounts(taxable.multiply(sign), cgst.multiply(sign), sgst.multiply(sign),
                    igst.multiply(sign), cess.multiply(sign), totalTax.multiply(sign), totalValue.multiply(sign));
        }
    }
}
