package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saitech.pos.dao.GstPortalImportDAO;
import com.saitech.pos.model.GstPortalImportBatch;
import com.saitech.pos.model.GstPortalPurchaseDoc;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * IMS import is intentionally tolerant: portal payload shape has changed over time and differs across exports.
 * We normalize to gst_portal_purchase_doc with source_type=IMS and capture recipient-side action in ims_action.
 */
public class ImsImportService {
    private static final Logger logger = LoggerFactory.getLogger(ImsImportService.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String IMPORT_TYPE = "IMS_JSON";
    private static final String SOURCE_TYPE = "IMS";
    private static final List<DateTimeFormatter> DATE_FORMATTERS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd-MM-uuuu"),
            DateTimeFormatter.ofPattern("dd/MM/uuuu"),
            DateTimeFormatter.ofPattern("uuuu/MM/dd"));

    private final GstPortalImportDAO gstPortalImportDAO = new GstPortalImportDAO();

    public record ImportSummary(int batchId, String taxPeriod, int importedRows) {}

    public ImportSummary importImsJson(File file, String fallbackTaxPeriod) throws Exception {
        JsonNode root = OBJECT_MAPPER.readTree(file);
        String taxPeriod = resolveTaxPeriod(root, fallbackTaxPeriod);
        List<GstPortalPurchaseDoc> docs = collectPurchaseDocs(root, taxPeriod);
        int tenantId = TenantContext.getCurrentTenantId();
        Integer importedBy = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null;
        String checksum = sha256Hex(file);

        GstPortalImportBatch batch = new GstPortalImportBatch();
        batch.setTenantId(tenantId);
        batch.setTaxPeriod(taxPeriod);
        batch.setImportType(IMPORT_TYPE);
        batch.setSourceFilename(file.getName());
        batch.setSourceChecksum(checksum);
        batch.setStatus("PROCESSING");
        batch.setImportedBy(importedBy);

        int batchId = gstPortalImportDAO.createImportBatch(batch);
        if (docs.isEmpty()) {
            String message = "No recognizable IMS invoice records were found in the selected JSON file.";
            gstPortalImportDAO.markBatchFailed(batchId, 0, 0, 0, message);
            throw new IllegalArgumentException(message);
        }

        Connection conn = null;
        boolean originalAutoCommit = true;
        try {
            conn = DatabaseUtil.getConnection();
            originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            for (GstPortalPurchaseDoc doc : docs) {
                doc.setTenantId(tenantId);
                doc.setBatchId(batchId);
                doc.setTaxPeriod(taxPeriod);
                doc.setSourceType(SOURCE_TYPE);
            }

            gstPortalImportDAO.deletePortalPurchaseDocsForPeriod(conn, taxPeriod, SOURCE_TYPE);
            int insertedRows = gstPortalImportDAO.insertPortalPurchaseDocs(conn, docs);
            gstPortalImportDAO.upsertImsImportMetadata(conn, taxPeriod, LocalDateTime.now());
            gstPortalImportDAO.markBatchCompleted(conn, batchId, docs.size(), insertedRows, 0);
            conn.commit();
            return new ImportSummary(batchId, taxPeriod, insertedRows);
        } catch (Exception ex) {
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    logger.error("Failed to rollback IMS import batch {}", batchId, rollbackEx);
                }
            }
            gstPortalImportDAO.markBatchFailed(batchId, docs.size(), 0, docs.size(), truncateMessage(ex.getMessage()));
            throw ex;
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                    conn.close();
                } catch (SQLException closeEx) {
                    logger.error("Failed to close connection after IMS import", closeEx);
                }
            }
        }
    }

    private List<GstPortalPurchaseDoc> collectPurchaseDocs(JsonNode root, String taxPeriod) {
        List<GstPortalPurchaseDoc> docs = new ArrayList<>();
        traverseNode(root, taxPeriod, null, new SupplierContext(null, null, null, null), docs);
        return docs;
    }

    private void traverseNode(JsonNode node, String taxPeriod, String sectionHint, SupplierContext context, List<GstPortalPurchaseDoc> docs) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                traverseNode(child, taxPeriod, sectionHint, context, docs);
            }
            return;
        }
        if (!node.isObject()) {
            return;
        }

        SupplierContext nextContext = context.merge(node);
        if (looksLikePurchaseDocument(node)) {
            GstPortalPurchaseDoc doc = mapPortalPurchaseDoc(node, taxPeriod, normalizeSection(sectionHint), nextContext);
            if (doc != null) {
                docs.add(doc);
            }
        }

        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String childSection = normalizeSection(entry.getKey());
            if (isDetailOnlyNode(entry.getKey())) {
                continue;
            }
            traverseNode(entry.getValue(), taxPeriod, childSection != null ? childSection : sectionHint, nextContext, docs);
        }
    }

    private GstPortalPurchaseDoc mapPortalPurchaseDoc(JsonNode node, String taxPeriod, String section, SupplierContext context) {
        String documentNumber = normalizeText(firstText(node, "inum", "docnum", "doc_no", "doc_number", "document_number", "inv_no", "invnum", "ntnum"));
        LocalDate documentDate = parseDate(firstText(node, "idt", "docdt", "doc_date", "document_date", "inv_date", "nt_dt"));
        if (documentNumber == null || documentDate == null) {
            return null;
        }

        Amounts directAmounts = extractDirectAmounts(node);
        Amounts itemAmounts = extractItemAmounts(node);
        Amounts amounts = directAmounts.overlay(itemAmounts);

        String supplierGstin = normalizeGstin(firstText(node, "ctin", "gstin", "supplier_gstin"), context.supplierGstin());
        String supplierName = normalizeText(firstText(node, "trdnm", "trade_name", "supplier_name", "lglnm", "legal_name"));
        if (supplierName == null) {
            supplierName = context.supplierName();
        }

        String posStateCode = normalizeStateCode(firstText(node, "pos", "place_of_supply", "pos_state_code"), context.posStateCode());
        boolean reverseCharge = parseBoolean(firstText(node, "rchrg", "reverse_charge", "is_reverse_charge"));
        String documentType = normalizeDocumentType(node, section);
        String itcAvailability = normalizeText(firstText(node, "itc_avl", "itc_eligibility", "itc_availability", "eligibility"), context.itcAvailability());
        String imsAction = normalizeImsAction(firstText(node, "ims_action", "action", "actn", "recipient_action", "rcpt_action"), context.imsAction());

        GstPortalPurchaseDoc doc = new GstPortalPurchaseDoc();
        doc.setTaxPeriod(taxPeriod);
        doc.setSourceType(SOURCE_TYPE);
        doc.setPortalSection(section != null ? section : "IMS");
        doc.setSupplierGstin(supplierGstin);
        doc.setSupplierName(supplierName);
        doc.setDocumentType(documentType);
        doc.setDocumentNumber(documentNumber);
        doc.setDocumentDate(documentDate);
        doc.setPosStateCode(posStateCode);
        doc.setReverseCharge(reverseCharge);
        doc.setTaxableValue(amounts.taxableValue());
        doc.setCgstAmount(amounts.cgstAmount());
        doc.setSgstAmount(amounts.sgstAmount());
        doc.setIgstAmount(amounts.igstAmount());
        doc.setCessAmount(amounts.cessAmount());
        doc.setTotalTax(amounts.totalTax());
        doc.setTotalValue(amounts.totalValue());
        doc.setItcAvailability(itcAvailability);
        doc.setImsAction(imsAction);
        doc.setRawPayload(node.toString());
        return doc;
    }

    private boolean looksLikePurchaseDocument(JsonNode node) {
        String documentNumber = firstText(node, "inum", "docnum", "doc_no", "doc_number", "document_number", "inv_no", "invnum", "ntnum");
        String documentDate = firstText(node, "idt", "docdt", "doc_date", "document_date", "inv_date", "nt_dt");
        return documentNumber != null && !documentNumber.isBlank()
                && documentDate != null && !documentDate.isBlank()
                && (node.has("itms") || node.has("items") || node.has("val") || node.has("txval") || node.has("taxable_value"));
    }

    private Amounts extractDirectAmounts(JsonNode node) {
        BigDecimal taxableValue = firstDecimal(node, "txval", "taxable_value");
        BigDecimal cgstAmount = firstDecimal(node, "camt", "cgst", "cgst_amount");
        BigDecimal sgstAmount = firstDecimal(node, "samt", "sgst", "sgst_amount");
        BigDecimal igstAmount = firstDecimal(node, "iamt", "igst", "igst_amount");
        BigDecimal cessAmount = firstDecimal(node, "csamt", "cess", "cess_amount");
        BigDecimal totalTax = sum(cgstAmount, sgstAmount, igstAmount, cessAmount);
        BigDecimal totalValue = firstDecimal(node, "val", "totval", "total_value");
        if (totalValue.compareTo(BigDecimal.ZERO) <= 0) {
            totalValue = taxableValue.add(totalTax);
        }
        return new Amounts(taxableValue, cgstAmount, sgstAmount, igstAmount, cessAmount, totalTax, totalValue);
    }

    private Amounts extractItemAmounts(JsonNode node) {
        JsonNode itemsNode = firstNode(node, "itms", "items");
        if (itemsNode == null || !itemsNode.isArray()) {
            return Amounts.zero();
        }

        BigDecimal taxableValue = BigDecimal.ZERO;
        BigDecimal cgstAmount = BigDecimal.ZERO;
        BigDecimal sgstAmount = BigDecimal.ZERO;
        BigDecimal igstAmount = BigDecimal.ZERO;
        BigDecimal cessAmount = BigDecimal.ZERO;

        for (JsonNode itemNode : itemsNode) {
            JsonNode detailNode = firstNode(itemNode, "itm_det", "item_det", "details");
            JsonNode effectiveNode = detailNode != null ? detailNode : itemNode;
            taxableValue = taxableValue.add(firstDecimal(effectiveNode, "txval", "taxable_value"));
            cgstAmount = cgstAmount.add(firstDecimal(effectiveNode, "camt", "cgst", "cgst_amount"));
            sgstAmount = sgstAmount.add(firstDecimal(effectiveNode, "samt", "sgst", "sgst_amount"));
            igstAmount = igstAmount.add(firstDecimal(effectiveNode, "iamt", "igst", "igst_amount"));
            cessAmount = cessAmount.add(firstDecimal(effectiveNode, "csamt", "cess", "cess_amount"));
        }

        BigDecimal totalTax = sum(cgstAmount, sgstAmount, igstAmount, cessAmount);
        return new Amounts(taxableValue, cgstAmount, sgstAmount, igstAmount, cessAmount, totalTax, taxableValue.add(totalTax));
    }

    private String resolveTaxPeriod(JsonNode root, String fallbackTaxPeriod) {
        String resolved = normalizeTaxPeriod(firstText(root, "rtnprd", "fp", "tax_period", "taxperiod", "return_period"));
        if (resolved != null) {
            return resolved;
        }
        String nestedResolved = searchTaxPeriod(root);
        if (nestedResolved != null) {
            return nestedResolved;
        }
        String fallback = normalizeTaxPeriod(fallbackTaxPeriod);
        if (fallback != null) {
            return fallback;
        }
        throw new IllegalArgumentException("Unable to determine tax period from the selected IMS JSON.");
    }

    private String searchTaxPeriod(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isObject()) {
            String direct = normalizeTaxPeriod(firstText(node, "rtnprd", "fp", "tax_period", "taxperiod", "return_period"));
            if (direct != null) {
                return direct;
            }
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                String found = searchTaxPeriod(entry.getValue());
                if (found != null) {
                    return found;
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                String found = searchTaxPeriod(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static String normalizeTaxPeriod(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT).replace('/', '-');
        if (value.matches("\\d{4}-\\d{2}")) {
            return value;
        }
        if (value.matches("\\d{6}")) {
            String month = value.substring(0, 2);
            String year = value.substring(2);
            return year + "-" + month;
        }
        if (value.matches("\\d{2}-\\d{4}")) {
            return value.substring(3) + "-" + value.substring(0, 2);
        }
        if (value.matches("[A-Z]{3}-\\d{4}")) {
            try {
                YearMonth yearMonth = YearMonth.parse("01-" + value, DateTimeFormatter.ofPattern("dd-MMM-uuuu", Locale.ENGLISH));
                return yearMonth.toString();
            } catch (DateTimeParseException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String normalizeSection(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (value.equals("INV") || value.equals("INVOICES") || value.equals("ITMS") || value.equals("ITEMS")) {
            return null;
        }
        return value;
    }

    private static String normalizeDocumentType(JsonNode node, String section) {
        String explicit = normalizeText(firstText(node, "document_type", "doc_typ", "doctype", "typ", "ntty"));
        if (explicit != null) {
            return explicit.toUpperCase(Locale.ROOT);
        }
        String normalizedSection = section != null ? section.toUpperCase(Locale.ROOT) : "";
        if (normalizedSection.startsWith("CDN")) {
            return "CREDIT_NOTE";
        }
        return "INVOICE";
    }

    private static String normalizeImsAction(String preferred, String fallback) {
        String raw = normalizeText(preferred, fallback);
        if (raw == null) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "A", "ACCEPT", "ACCEPTED" -> "ACCEPTED";
            case "R", "REJECT", "REJECTED" -> "REJECTED";
            case "P", "PENDING" -> "PENDING";
            case "N", "NOT_ELIGIBLE", "INELIGIBLE" -> "NOT_ELIGIBLE";
            case "NONE", "NA" -> "NONE";
            default -> value;
        };
    }

    private static String firstText(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode child = node.get(fieldName);
            if (child != null && !child.isNull()) {
                String text = child.asText();
                if (text != null && !text.isBlank() && !"null".equalsIgnoreCase(text.trim())) {
                    return text.trim();
                }
            }
        }
        return null;
    }

    private static JsonNode firstNode(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode child = node.get(fieldName);
            if (child != null && !child.isNull()) {
                return child;
            }
        }
        return null;
    }

    private static BigDecimal firstDecimal(JsonNode node, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode child = node.get(fieldName);
            if (child == null || child.isNull()) {
                continue;
            }
            BigDecimal value = toBigDecimal(child.asText());
            if (value != null) {
                return value;
            }
        }
        return BigDecimal.ZERO;
    }

    private static BigDecimal toBigDecimal(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(raw.trim()).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        for (DateTimeFormatter formatter : DATE_FORMATTERS) {
            try {
                return LocalDate.parse(raw.trim(), formatter);
            } catch (DateTimeParseException ignored) {
                // Try the next supported format.
            }
        }
        return null;
    }

    private static boolean parseBoolean(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return normalized.equals("Y") || normalized.equals("YES") || normalized.equals("TRUE") || normalized.equals("1");
    }

    private static boolean isDetailOnlyNode(String fieldName) {
        String normalized = fieldName == null ? "" : fieldName.trim().toLowerCase(Locale.ROOT);
        return normalized.equals("itm_det") || normalized.equals("item_det") || normalized.equals("details");
    }

    private static String normalizeText(String preferred, String fallback) {
        String value = normalizeText(preferred);
        return value != null ? value : normalizeText(fallback);
    }

    private static String normalizeText(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        return value.isBlank() ? null : value;
    }

    private static String normalizeGstin(String preferred, String fallback) {
        String value = normalizeText(preferred, fallback);
        return value != null ? value.toUpperCase(Locale.ROOT) : null;
    }

    private static String normalizeStateCode(String preferred, String fallback) {
        String value = normalizeText(preferred, fallback);
        if (value == null) {
            return null;
        }
        String digits = value.replaceAll("[^0-9]", "");
        if (digits.length() >= 2) {
            return digits.substring(0, 2);
        }
        return value.length() >= 2 ? value.substring(0, 2).toUpperCase(Locale.ROOT) : value.toUpperCase(Locale.ROOT);
    }

    private static BigDecimal sum(BigDecimal... amounts) {
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal amount : amounts) {
            if (amount != null) {
                total = total.add(amount);
            }
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    private static String truncateMessage(String message) {
        if (message == null || message.isBlank()) {
            return "Unknown import error";
        }
        return message.length() > 900 ? message.substring(0, 900) : message;
    }

    private static String sha256Hex(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                md.update(buffer, 0, read);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private record SupplierContext(String supplierGstin, String supplierName, String itcAvailability, String posStateCode, String imsAction) {
        private SupplierContext(String supplierGstin, String supplierName, String itcAvailability, String posStateCode) {
            this(supplierGstin, supplierName, itcAvailability, posStateCode, null);
        }

        private SupplierContext merge(JsonNode node) {
            return new SupplierContext(
                    normalizeText(firstText(node, "ctin", "gstin", "supplier_gstin"), supplierGstin),
                    normalizeText(firstText(node, "trdnm", "trade_name", "supplier_name", "lglnm", "legal_name"), supplierName),
                    normalizeText(firstText(node, "itc_avl", "itc_eligibility", "itc_availability", "eligibility"), itcAvailability),
                    normalizeStateCode(firstText(node, "pos", "place_of_supply", "pos_state_code"), posStateCode),
                    normalizeImsAction(firstText(node, "ims_action", "action", "actn", "recipient_action", "rcpt_action"), imsAction));
        }
    }

    private record Amounts(BigDecimal taxableValue, BigDecimal cgstAmount, BigDecimal sgstAmount, BigDecimal igstAmount, BigDecimal cessAmount, BigDecimal totalTax, BigDecimal totalValue) {
        private static Amounts zero() {
            return new Amounts(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }

        private Amounts overlay(Amounts fallback) {
            BigDecimal taxable = positiveOrElse(taxableValue, fallback.taxableValue);
            BigDecimal cgst = positiveOrElse(cgstAmount, fallback.cgstAmount);
            BigDecimal sgst = positiveOrElse(sgstAmount, fallback.sgstAmount);
            BigDecimal igst = positiveOrElse(igstAmount, fallback.igstAmount);
            BigDecimal cess = positiveOrElse(cessAmount, fallback.cessAmount);
            BigDecimal tax = positiveOrElse(totalTax, fallback.totalTax);
            if (tax.compareTo(BigDecimal.ZERO) <= 0) {
                tax = cgst.add(sgst).add(igst).add(cess);
            }
            BigDecimal total = positiveOrElse(totalValue, fallback.totalValue);
            if (total.compareTo(BigDecimal.ZERO) <= 0) {
                total = taxable.add(tax);
            }
            return new Amounts(scale(taxable), scale(cgst), scale(sgst), scale(igst), scale(cess), scale(tax), scale(total));
        }

        private static BigDecimal positiveOrElse(BigDecimal preferred, BigDecimal fallback) {
            if (preferred != null && preferred.compareTo(BigDecimal.ZERO) > 0) {
                return preferred;
            }
            return fallback != null ? fallback : BigDecimal.ZERO;
        }

        private static BigDecimal scale(BigDecimal value) {
            return Objects.requireNonNullElse(value, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        }
    }
}

