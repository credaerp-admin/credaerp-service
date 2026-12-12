package com.saitech.pos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.saitech.pos.dao.*;
import com.saitech.pos.model.*;
import com.saitech.pos.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Service for generating reports and handling data mapping.
 * Extracted from ReportsController to decouple UI from business/data logic.
 */
public class ReportGenerationService {
    private static final Logger logger = LoggerFactory.getLogger(ReportGenerationService.class);
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private ExtendedReportDAO extendedReportDAO;
    private TaxReportDAO taxReportDAO;
    private SaleDAO saleDAO;
    private PurchaseDAO purchaseDAO;
    private ItemDAO itemDAO;
    private GstPortalImportDAO gstPortalImportDAO;
    private AnalyticsDAO analyticsDAO;
    private GstFiledReturnDAO gstFiledReturnDAO;
    private GstFilingPeriodDAO gstFilingPeriodDAO;
    private GstComplianceDAO gstComplianceDAO;
    private CompanySettingsDAO companySettingsDAO;
    private H1RegisterDAO h1RegisterDAO;
    private GeneralLedgerService generalLedgerService;
    private DayClosureDAO dayClosureDAO;

    public ReportGenerationService() {
        this(new ExtendedReportDAO(), new TaxReportDAO(), new SaleDAO(), new PurchaseDAO(), 
             new ItemDAO(), new GstPortalImportDAO(), new AnalyticsDAO(), new GstFiledReturnDAO(), 
             new GstFilingPeriodDAO(), new GstComplianceDAO(), new CompanySettingsDAO(), 
             new H1RegisterDAO(), new GeneralLedgerService(), new DayClosureDAO());
    }

    public ReportGenerationService(ExtendedReportDAO extendedReportDAO, TaxReportDAO taxReportDAO, 
                                 SaleDAO saleDAO, PurchaseDAO purchaseDAO, ItemDAO itemDAO, 
                                 GstPortalImportDAO gstPortalImportDAO, AnalyticsDAO analyticsDAO, 
                                 GstFiledReturnDAO gstFiledReturnDAO, GstFilingPeriodDAO gstFilingPeriodDAO, 
                                 GstComplianceDAO gstComplianceDAO, CompanySettingsDAO companySettingsDAO, 
                                 H1RegisterDAO h1RegisterDAO, GeneralLedgerService generalLedgerService,
                                 DayClosureDAO dayClosureDAO) {
        this.extendedReportDAO = extendedReportDAO;
        this.taxReportDAO = taxReportDAO;
        this.saleDAO = saleDAO;
        this.purchaseDAO = purchaseDAO;
        this.itemDAO = itemDAO;
        this.gstPortalImportDAO = gstPortalImportDAO;
        this.analyticsDAO = analyticsDAO;
        this.gstFiledReturnDAO = gstFiledReturnDAO;
        this.gstFilingPeriodDAO = gstFilingPeriodDAO;
        this.gstComplianceDAO = gstComplianceDAO;
        this.companySettingsDAO = companySettingsDAO;
        this.h1RegisterDAO = h1RegisterDAO;
        this.generalLedgerService = generalLedgerService;
        this.dayClosureDAO = dayClosureDAO;
    }

    public static class ReportResult {
        public final List<List<String>> data;
        public final Map<List<String>, ReportMetadata> metadata;
        public final Map<String, Object> summary;

        public ReportResult(List<List<String>> data, Map<List<String>, ReportMetadata> metadata) {
            this(data, metadata, new HashMap<>());
        }

        public ReportResult(List<List<String>> data, Map<List<String>, ReportMetadata> metadata, Map<String, Object> summary) {
            this.data = data;
            this.metadata = metadata;
            this.summary = summary;
        }
    }

    public record ReportMetadata(Integer id, String type, Map<String, Object> extra) {}

    /**
     * Fetches and maps extended report data based on the provided meta.
     */
    public ReportResult generateExtendedReport(ExtendedReportMeta meta, LocalDate sDate, LocalDate eDate) {
        if ("trialBalance".equals(meta.key())) {
            return generalLedgerService.getTrialBalanceReport(sDate, eDate);
        }
        if ("glVoucherRegister".equals(meta.key())) {
            return generalLedgerService.getGlVoucherRegisterReport(sDate, eDate);
        }
        if ("balanceSheet".equals(meta.key())) {
            return generalLedgerService.getBalanceSheetReport(eDate);
        }

        List<Map<String, Object>> records = switch (meta.key()) {
            case "salesSummary" -> extendedReportDAO.getSalesSummary(sDate, eDate);
            case "purchaseSummary" -> extendedReportDAO.getPurchaseSummary(sDate, eDate);
            case "itemWisePurchase" -> extendedReportDAO.getItemWisePurchaseSummary(sDate, eDate);
            case "salesReturnSummary" -> extendedReportDAO.getSalesReturnSummary(sDate, eDate);
            case "purchaseReturnSummary" -> extendedReportDAO.getPurchaseReturnSummary(sDate, eDate);
            case "itemWiseSalesReturn" -> extendedReportDAO.getItemWiseSalesReturn(sDate, eDate);
            case "itemWisePurchaseReturn" -> extendedReportDAO.getItemWisePurchaseReturn(sDate, eDate);
            case "brandSales" -> extendedReportDAO.getBrandWiseSales(sDate, eDate);
            case "categorySales" -> extendedReportDAO.getCategoryWiseSales(sDate, eDate);
            case "advanceOrderFulfillment" -> extendedReportDAO.getAdvanceOrderFulfillmentReport(sDate, eDate);
            case "purchaseOrderAdjustment" -> extendedReportDAO.getPurchaseOrderAdjustments(sDate, eDate);
            case "freeQty" -> extendedReportDAO.getFreeQuantitySummary(sDate, eDate);
            case "promotionSummary" -> extendedReportDAO.getPromotionPerformanceReport(sDate, eDate);
            case "salesDiscountAudit" -> extendedReportDAO.getSalesDiscountAndFreeReport(sDate, eDate);
            case "groupwiseStockValue" -> extendedReportDAO.getGroupwiseStockValue();
            case "vendorwiseStock" -> extendedReportDAO.getVendorwiseStock();
            case "inventoryAging" -> extendedReportDAO.getInventoryAgingReport();
            case "movementAnalysisExtended" -> extendedReportDAO.getInventoryMovementAnalysis();
            case "stockRegister" -> extendedReportDAO.getStockRegister(sDate, eDate);
            case "customerLedger" -> extendedReportDAO.getCustomerLedger(sDate, eDate);
            case "customerReceipts" -> extendedReportDAO.getCustomerReceiptsReport(sDate, eDate);
            case "vendorLedger" -> extendedReportDAO.getVendorLedger(sDate, eDate);
            case "hRegister" -> extendedReportDAO.getScheduleHRegister(sDate, eDate);
            case "denominationBreakdown" -> {
                yield generateDenominationReport(0).data.stream()
                        .map(row -> {
                            Map<String, Object> m = new HashMap<>();
                            m.put("note", row.get(0));
                            m.put("count", row.get(1));
                            m.put("total", row.get(2));
                            return m;
                        }).collect(Collectors.toList());
            }
            default -> Collections.emptyList();
        };

        return mapExtendedRecordsToData(records, meta.columns());
    }

    public ReportResult generateDenominationReport(int closureId) {
        List<List<String>> data = new ArrayList<>();
        DayClosure closure = null;
        if (closureId > 0) {
            closure = dayClosureDAO.getClosureById(closureId);
        } else {
            List<DayClosure> recent = dayClosureDAO.getRecentClosures(1);
            if (!recent.isEmpty()) closure = recent.get(0);
        }
        if (closure != null && closure.getDenominationJson() != null && !closure.getDenominationJson().isBlank()) {
            try {
                JsonNode root = JSON_MAPPER.readTree(closure.getDenominationJson());
                if (root.isArray()) {
                    for (JsonNode node : root) {
                        data.add(Arrays.asList(
                            node.path("note").asText("-"),
                            node.path("count").asText("0"),
                            node.path("total").asText("0")
                        ));
                    }
                }
            } catch (Exception e) {
                logger.error("Failed to parse denomination JSON", e);
            }
        }
        return new ReportResult(data, new HashMap<>());
    }

    /**
     * Generates Expiry Monitoring report.
     */
    public ReportResult generateExpiryReport() {
        List<ItemBatch> batches = itemDAO.getExpiringSoonBatches(90);
        List<List<String>> data = new ArrayList<>();
        for (ItemBatch b : batches) {
            BigDecimal effectivePackSize = b.getEffectivePackSize();
            BigDecimal packs = (effectivePackSize != null && effectivePackSize.compareTo(BigDecimal.ONE) > 0)
                    ? new BigDecimal(b.getQuantity()).divide(effectivePackSize, 4, java.math.RoundingMode.HALF_UP)
                    : new BigDecimal(b.getQuantity());
            BigDecimal mrpValue = b.getMrp() != null ? b.getMrp().multiply(packs) : BigDecimal.ZERO;

            List<String> row = Arrays.asList(
                b.getItemName(), b.getNetContent(), b.getBatchNo(), String.valueOf(b.getQuantity()),
                b.getExpiryDate().format(DateTimeFormatter.ofPattern("MM/yy")),
                formatAmount(mrpValue),
                b.getExpiryDate().isBefore(LocalDate.now()) ? "EXPIRED" : "WARNING"
            );
            data.add(row);
        }
        return new ReportResult(data, new HashMap<>());
    }

    /**
     * Generates GSTR-2B Reconciliation report.
     */
    public ReportResult generateGstr2Report(LocalDate s, LocalDate e) {
        List<Map<String, Object>> recs = extendedReportDAO.getPurchaseReconciliationReport(s, e);
        return mapExtendedRecordsToData(recs, new ReportColumn[]{
            new ReportColumn("Status", "status", 0.087, ColumnType.TEXT),
            new ReportColumn("Bucket", "bucket", 0.174, ColumnType.TEXT),
            new ReportColumn("Books Ref", "books_invoice_no", 0.122, ColumnType.TEXT),
            new ReportColumn("Supplier Inv", "supplier_invoice_no", 0.122, ColumnType.TEXT),
            new ReportColumn("Date", "invoice_date", 0.087, ColumnType.DATE),
            new ReportColumn("Vendor", "vendor_name", 0.174, ColumnType.TEXT),
            new ReportColumn("GSTIN", "vendor_gstin", 0.122, ColumnType.TEXT),
            new ReportColumn("POS", "pos_state_code", 0.07, ColumnType.TEXT),
            new ReportColumn("Taxable", "taxable_value", 0.104, ColumnType.AMOUNT),
            new ReportColumn("Tax", "tax_amount", 0.096, ColumnType.AMOUNT),
            new ReportColumn("Total", "total_amount", 0.104, ColumnType.AMOUNT),
            new ReportColumn("Tax Diff", "tax_diff", 0.12, ColumnType.AMOUNT),
            new ReportColumn("Action", "action_needed", 0.243, ColumnType.TEXT)
        });
    }

    public ReportResult generateDoctorReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> docs = analyticsDAO.getDoctorPerformance(s, e);
        List<List<String>> data = docs.stream().map(d -> Arrays.asList(
            Objects.toString(d.get("doctor"), "Unknown"),
            Objects.toString(d.get("visit_count"), "0"),
            formatAmount(d.get("total_net")),
            formatAmount(d.get("apv"))
        )).collect(Collectors.toList());
        return new ReportResult(data, new HashMap<>());
    }

    public ReportResult generateItemWiseReport(LocalDateTime sDT, LocalDateTime eDT) {
        List<Map<String, Object>> items = saleDAO.getItemWiseSalesSummary(sDT, eDT);
        List<List<String>> data = items.stream().map(i -> Arrays.asList(
            (String) i.get("item_name"),
            formatQuantity(i.get("total_qty")),
            formatQuantity(i.get("net_content")),
            formatAmount(i.get("avg_rate")),
            formatAmount(i.get("total_net")),
            formatAmount(i.get("total_tax"))
        )).collect(Collectors.toList());
        return new ReportResult(data, new HashMap<>());
    }

    public ReportResult generateStockValueReport() {
        List<Map<String, Object>> valuations = extendedReportDAO.getItemWiseStockValuationReport();
        List<List<String>> data = valuations.stream().map(r -> Arrays.asList(
            Objects.toString(r.get("item_name"), ""),
            asBigDecimal(r.get("stock_qty")).stripTrailingZeros().toPlainString(),
            formatAmount(r.get("avg_purchase_rate")),
            formatAmount(r.get("cost_value")),
            formatAmount(r.get("mrp_value"))
        )).collect(Collectors.toList());
        return new ReportResult(data, new HashMap<>());
    }

    public ReportResult generateCreditNoteReport() {
        return generateCreditNoteReport(null, null);
    }

    public ReportResult generateCreditNoteReport(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> recs = analyticsDAO.getCreditNotes(startDate, endDate);
        List<List<String>> data = recs.stream().map(r -> Arrays.asList(
            Objects.toString(r.get("return_no"), "-"),
            formatD(r.get("date")),
            Objects.toString(r.get("customer"), "-"),
            formatAmount(r.get("total_amount")),
            formatAmount(r.get("amount")),
            Objects.toString(r.get("status"), "-")
        )).collect(Collectors.toList());
        return new ReportResult(data, new HashMap<>());
    }

    public ReportResult generateReorderReport() {
        List<Map<String, Object>> items = analyticsDAO.getReorderList();
        List<List<String>> data = items.stream().map(i -> Arrays.asList(
            Objects.toString(i.get("name"), "-"),
            Objects.toString(i.get("category"), "-"),
            Objects.toString(i.get("manufacturer"), "-"),
            Objects.toString(i.get("stock"), "0"),
            Objects.toString(i.get("reorder_level"), "0"),
            Objects.toString(i.get("suggested_order"), "0"),
            Objects.toString(i.get("priority"), "-" )
        )).collect(Collectors.toList());
        return new ReportResult(data, new HashMap<>());
    }

    public ReportResult generateGstr2SummaryReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> recs = extendedReportDAO.getPurchaseReconciliationReport(s, e);
        return new ReportResult(mapGstr2SummaryToRows(recs), new HashMap<>());
    }

    public ReportResult generateTaxSummaryReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> recs = taxReportDAO.getGSTSummaryReport(s, e);
        return new ReportResult(mapTaxSummaryToRows(recs), new HashMap<>());
    }

    public ReportResult generateGstr2SupplierSummaryReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> recs = extendedReportDAO.getPurchaseReconciliationReport(s, e);
        return new ReportResult(mapGstr2SupplierSummaryToRows(recs), new HashMap<>());
    }

    public ReportResult generateImsReviewReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> docs = gstPortalImportDAO.getImportedImsDocs(s, e);
        return mapImsRecordsToReportResult(docs);
    }

    public ReportResult generateGstr3bTieOutReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> rows = extendedReportDAO.getGstr3bTieOutReport(s, e);
        return new ReportResult(mapGstr3bTieOutToRows(rows), new HashMap<>());
    }

    public ReportResult generateGstr3bDraftReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> rows = extendedReportDAO.getGstr3bDraftBooksReport(s, e);
        return mapGstr3bDraftToReportResult(rows);
    }

    public ReportResult generateGstr3bFiledVsBooksReport(LocalDate s, LocalDate e) {
        String taxPeriod = internalTaxPeriod(s, e);
        Map<String, Object> filed = gstFiledReturnDAO.getLatestFiledReturn(taxPeriod, "GSTR3B");
        if (filed == null) return null;

        Map<String, Map<String, BigDecimal>> filedTables = new HashMap<>();
        try {
            ObjectNode root = (ObjectNode) JSON_MAPPER.readTree(Objects.toString(filed.get("payload_text"), "{}"));
            ObjectNode tables = root.hasNonNull("tables") && root.get("tables").isObject() ? (ObjectNode) root.get("tables") : JSON_MAPPER.createObjectNode();
            Iterator<String> keys = tables.fieldNames();
            while (keys.hasNext()) {
                String key = keys.next();
                ObjectNode vals = tables.get(key).isObject() ? (ObjectNode) tables.get(key) : null;
                if (vals == null) continue;
                Map<String, BigDecimal> m = new HashMap<>();
                m.put("taxable_value", asBigDecimal(vals.hasNonNull("taxable_value") ? vals.get("taxable_value").asText() : null));
                m.put("total_tax", asBigDecimal(vals.hasNonNull("total_tax") ? vals.get("total_tax").asText() : null));
                filedTables.put(key.trim(), m);
            }
        } catch (Exception ex) { return null; }

        List<Map<String, Object>> books = extendedReportDAO.getGstr3bDraftBooksReport(s, e);
        Set<String> seen = new HashSet<>();
        List<List<String>> out = new ArrayList<>();
        String arn = Objects.toString(filed.get("arn"), "").trim();
        String note = arn.isBlank() ? "Filed summary imported" : ("ARN: " + arn);

        for (Map<String, Object> row : books) {
            String table = Objects.toString(row.get("table_code"), "").trim();
            if (table.isBlank() || "REF".equalsIgnoreCase(table)) continue;
            seen.add(table);
            BigDecimal bTaxable = asBigDecimal(row.get("taxable_value"));
            BigDecimal bTax = asBigDecimal(row.get("total_tax"));
            Map<String, BigDecimal> fVals = filedTables.getOrDefault(table, Map.of());
            BigDecimal fTaxable = fVals.getOrDefault("taxable_value", BigDecimal.ZERO);
            BigDecimal fTax = fVals.getOrDefault("total_tax", BigDecimal.ZERO);
            out.add(Arrays.asList(table, Objects.toString(row.get("metric"), "-"), formatAmount(bTaxable), formatAmount(bTax), formatAmount(fTaxable), formatAmount(fTax), formatAmount(bTaxable.subtract(fTaxable)), formatAmount(bTax.subtract(fTax)), note));
        }

        for (Map.Entry<String, Map<String, BigDecimal>> entry : filedTables.entrySet()) {
            if (seen.contains(entry.getKey())) continue;
            BigDecimal fTaxable = entry.getValue().getOrDefault("taxable_value", BigDecimal.ZERO);
            BigDecimal fTax = entry.getValue().getOrDefault("total_tax", BigDecimal.ZERO);
            out.add(Arrays.asList(entry.getKey(), "Filed-only", formatAmount(BigDecimal.ZERO), formatAmount(BigDecimal.ZERO), formatAmount(fTaxable), formatAmount(fTax), formatAmount(BigDecimal.ZERO.subtract(fTaxable)), formatAmount(BigDecimal.ZERO.subtract(fTax)), note));
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("filedAt", filed.get("filed_at"));
        summary.put("arn", arn);
        return new ReportResult(out, new HashMap<>(), summary);
    }

    public ReportResult generateGstr1FiledVsBooksReport(LocalDate s, LocalDate e) {
        String taxPeriod = internalTaxPeriod(s, e);
        Map<String, Object> filed = gstFiledReturnDAO.getLatestFiledReturn(taxPeriod, "GSTR1");
        if (filed == null) return null;

        Map<String, BigDecimal> filedTaxable = new HashMap<>(), filedTax = new HashMap<>();
        Map<String, Integer> filedDocs = new HashMap<>();
        try {
            JsonNode root = JSON_MAPPER.readTree(Objects.toString(filed.get("payload_text"), "{}"));
            JsonNode sections = root != null && root.hasNonNull("sections") ? root.get("sections") : null;
            if (sections != null && sections.isObject()) {
                Iterator<String> it = sections.fieldNames();
                while (it.hasNext()) {
                    String sec = it.next();
                    JsonNode v = sections.get(sec);
                    if (v == null || !v.isObject()) continue;
                    String key = sec.trim().toUpperCase(Locale.ROOT);
                    filedDocs.put(key, v.hasNonNull("docs") ? v.get("docs").asInt() : 0);
                    filedTaxable.put(key, asBigDecimal(v.hasNonNull("taxable_value") ? v.get("taxable_value").asText() : null));
                    filedTax.put(key, asBigDecimal(v.hasNonNull("total_tax") ? v.get("total_tax").asText() : null));
                }
            } else if (root != null && root.hasNonNull("rows") && root.get("rows").isArray()) {
                for (JsonNode r : root.get("rows")) {
                    String sec = r.hasNonNull("section") ? r.get("section").asText() : "";
                    String key = sec.trim().toUpperCase(Locale.ROOT);
                    filedDocs.put(key, r.hasNonNull("docs") ? r.get("docs").asInt() : 0);
                    filedTaxable.put(key, asBigDecimal(r.hasNonNull("taxable_value") ? r.get("taxable_value").asText() : null));
                    filedTax.put(key, asBigDecimal(r.hasNonNull("total_tax") ? r.get("total_tax").asText() : null));
                }
            }
        } catch (Exception ex) { return null; }

        Map<String, Map<String, Object>> books = new HashMap<>();
        for (Map<String, Object> row : taxReportDAO.getGSTR1Report(s, e)) {
            String sec = Objects.toString(row.get("section"), "").trim().toUpperCase(Locale.ROOT);
            if (sec.isEmpty()) continue;
            Map<String, Object> b = books.computeIfAbsent(sec, k -> {
                Map<String, Object> m = new HashMap<>();
                m.put("docs", 0); m.put("taxable", BigDecimal.ZERO); m.put("tax", BigDecimal.ZERO);
                return m;
            });
            b.put("docs", (int)b.get("docs") + asInt(row.get("document_count")));
            b.put("taxable", ((BigDecimal)b.get("taxable")).add(asBigDecimal(row.get("taxable_value"))));
            b.put("tax", ((BigDecimal)b.get("tax")).add(asBigDecimal(row.get("total_tax"))));
        }

        Set<String> allSecs = new TreeSet<>(books.keySet());
        allSecs.addAll(filedTaxable.keySet());
        List<List<String>> out = new ArrayList<>();
        String arn = Objects.toString(filed.get("arn"), "").trim();
        String note = arn.isBlank() ? "Filed summary imported" : ("ARN: " + arn);

        for (String sec : allSecs) {
            Map<String, Object> b = books.getOrDefault(sec, Map.of("docs", 0, "taxable", BigDecimal.ZERO, "tax", BigDecimal.ZERO));
            int bDocs = (int)b.get("docs"), fDocs = filedDocs.getOrDefault(sec, 0);
            BigDecimal bTaxable = (BigDecimal)b.get("taxable"), fTaxable = filedTaxable.getOrDefault(sec, BigDecimal.ZERO);
            BigDecimal bTax = (BigDecimal)b.get("tax"), fTax = filedTaxable.getOrDefault(sec, BigDecimal.ZERO);
            out.add(Arrays.asList(sec, String.valueOf(bDocs), formatAmount(bTaxable), formatAmount(bTax), String.valueOf(fDocs), formatAmount(fTaxable), formatAmount(fTax), formatAmount(bTaxable.subtract(fTaxable)), formatAmount(bTax.subtract(fTax)), note));
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("filedAt", filed.get("filed_at"));
        summary.put("arn", arn);
        return new ReportResult(out, new HashMap<>(), summary);
    }

    public ReportResult generateGstPeriodOverviewReport(LocalDate s, LocalDate e) {
        String taxPeriod = internalTaxPeriod(s, e);
        Map<String, Object> period = gstFilingPeriodDAO.getPeriod(taxPeriod);
        if (period == null) {
            gstFilingPeriodDAO.upsertPeriod(taxPeriod);
            period = gstFilingPeriodDAO.getPeriod(taxPeriod);
        }

        int outwardRows = taxReportDAO.getGSTR1ReportCount(s, e);
        int inwardInvoices = purchaseDAO.getInvoiceCount("", s.atStartOfDay(), e.atTime(23, 59, 59));
        int portal2bDocs = gstPortalImportDAO.countImportedPurchaseDocs(s, e);
        int imsDocs = gstPortalImportDAO.countImportedImsDocs(s, e);
        int taxIntegrityIssues = extendedReportDAO.getTaxIntegrityReport(s, e).size();
        long reconReview = extendedReportDAO.getPurchaseReconciliationReport(s, e).stream().filter(row -> !"READY".equalsIgnoreCase(Objects.toString(row.get("status"), ""))).count();
        int missingHsnRows = (int) taxReportDAO.getHSNSummary(s, e).stream().filter(r -> "UNSPECIFIED".equalsIgnoreCase(Objects.toString(r.get("hsn"), ""))).count();

        Map<String, Object> latestFiled3b = gstFiledReturnDAO.getLatestFiledReturn(taxPeriod, "GSTR3B");
        String filed3bInfo = latestFiled3b != null ? ("Imported " + formatDT(latestFiled3b.get("created_at")) + (Objects.toString(latestFiled3b.get("arn"), "").isEmpty() ? "" : " | ARN " + latestFiled3b.get("arn"))) : "Not imported";
        Map<String, Object> latestFiled1 = gstFiledReturnDAO.getLatestFiledReturn(taxPeriod, "GSTR1");
        String filed1Info = latestFiled1 != null ? ("Imported " + formatDT(latestFiled1.get("created_at")) + (Objects.toString(latestFiled1.get("arn"), "").isEmpty() ? "" : " | ARN " + latestFiled1.get("arn"))) : "Not imported";

        List<List<String>> out = new ArrayList<>();
        out.add(Arrays.asList("Tax Period", taxPeriod, GstPeriodUtil.isQuarter(taxPeriod) ? "Quarterly GST return period" : "Monthly GST return period"));
        out.add(Arrays.asList("GSTR-1 Status", Objects.toString(period != null ? period.get("gstr1_status") : "OPEN", "OPEN"), "OPEN / EXPORTED"));
        out.add(Arrays.asList("GSTR-3B Status", Objects.toString(period != null ? period.get("gstr3b_status") : "OPEN", "OPEN"), "OPEN / WORKING / FILED"));
        out.add(Arrays.asList("Portal GSTR-2B Imported", formatDT(period != null ? period.get("portal_2b_imported_at") : null), "Import from GST Portal"));
        out.add(Arrays.asList("Filed 1 Summary", filed1Info, "Comparison vs books GSTR-1"));
        out.add(Arrays.asList("Filed 3B Summary", filed3bInfo, "Comparison vs books GSTR-3B"));
        out.add(Arrays.asList("Outward Lines (Books)", String.valueOf(outwardRows), "GSTR-1 rows"));
        out.add(Arrays.asList("Inward Invoices (Books)", String.valueOf(inwardInvoices), "Purchase invoices in books"));
        out.add(Arrays.asList("Recon Review Invoices", String.valueOf(reconReview), "Not READY in GSTR-2B recon"));
        out.add(Arrays.asList("Tax Integrity Issues", String.valueOf(taxIntegrityIssues), "Potential filing blockers"));
        out.add(Arrays.asList("Missing HSN Rows", String.valueOf(missingHsnRows), "HSN hygiene issues"));

        return new ReportResult(out, new HashMap<>());
    }

    public ReportResult generateGstReadinessReport(LocalDate s, LocalDate e) {
        String taxPeriod = internalTaxPeriod(s, e);
        CompanySettings cs = companySettingsDAO.getSettings();
        List<List<String>> rows = new ArrayList<>();
        String gstin = cs != null ? Objects.toString(cs.getGstin(), cs.getGstNo() != null ? cs.getGstNo() : "") : "";
        String stateCode = cs != null ? Objects.toString(cs.getStateCode(), "") : "";

        rows.add(Arrays.asList((cs != null && cs.isGstRegistered()) ? "OK" : "HIGH", "Company GST registration", (cs != null && cs.isGstRegistered()) ? "GST Registered: Yes" : "GST Registered: No", "Check Settings."));
        rows.add(Arrays.asList(GstComplianceUtil.isValidOptionalGstin(gstin) && !gstin.isEmpty() ? "OK" : "HIGH", "Company GSTIN", gstin.isEmpty() ? "Missing" : "GSTIN: " + gstin, "Update GSTIN in Settings."));
        rows.add(Arrays.asList(GstComplianceUtil.isValidOptionalStateCode(stateCode) && !stateCode.isEmpty() ? "OK" : "HIGH", "Company State Code", stateCode.isEmpty() ? "Missing" : "State: " + stateCode, "Update State Code in Settings."));

        int portal2bDocs = gstPortalImportDAO.countImportedPurchaseDocs(s, e);
        rows.add(Arrays.asList(portal2bDocs > 0 ? "OK" : "WARN", "Portal 2B import", portal2bDocs + " docs", "Import GSTR-2B JSON."));
        
        long reviewCount = extendedReportDAO.getPurchaseReconciliationReport(s, e).stream().filter(r -> !"READY".equalsIgnoreCase(Objects.toString(r.get("status"), ""))).count();
        rows.add(Arrays.asList(reviewCount == 0 ? "OK" : "HIGH", "Inward recon blockers", "Review rows: " + reviewCount, "Clear mismatches in GSTR-2B Recon."));

        long missingHsn = taxReportDAO.getHSNSummary(s, e).stream().filter(r -> "UNSPECIFIED".equalsIgnoreCase(Objects.toString(r.get("hsn"), ""))).count();
        rows.add(Arrays.asList(missingHsn == 0 ? "OK" : "WARN", "HSN hygiene", "Missing HSN: " + missingHsn, "Fix items in HSN Summary."));

        return new ReportResult(rows, new HashMap<>());
    }

    public ReportResult generateGstImportHistoryReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> batches = gstComplianceDAO.getImportBatchHistory(s, e);
        return new ReportResult(mapGstImportHistoryToData(batches), new HashMap<>());
    }

    public ReportResult generateGstSnapshotsReport(LocalDate s, LocalDate e) {
        List<Map<String, Object>> snaps = gstComplianceDAO.getFilingSnapshots(s, e);
        return new ReportResult(mapGstSnapshotsToData(snaps), new HashMap<>());
    }

    /**
     * Handles paginated data fetching for large registers.
     */
    public ReportResult generatePaginatedReportPage(String id, LocalDate sD, LocalDate eD, LocalDateTime sDT, LocalDateTime eDT, int offset, int limit) {
        List<List<String>> data = switch (id) {
            case "DAY_BOOK" -> mapInvoicesToData(saleDAO.getInvoicesPage("", sDT, eDT, offset, limit));
            case "SALES_REGISTER" -> mapSalesInvoicesToData(saleDAO.getInvoicesPage("", sDT, eDT, offset, limit));
            case "PURCHASE_REGISTER" -> mapPurchaseInvoicesToData(purchaseDAO.getPurchaseInvoicesPage("", sDT, eDT, offset, limit));
            case "MOVEMENT_ANALYSIS" -> mapMovementToData(analyticsDAO.getMovementAnalysisPage(sD, eD, offset, limit));
            case "RETURNS_REGISTER" -> mapGenericMapToData(analyticsDAO.getReturnsRegisterPage(sD, eD, offset, limit), new String[]{"no", "ref_invoice", "date", "type", "total_net", "reason"});
            case "SCHEDULE_H1" -> mapGenericMapToData(h1RegisterDAO.getH1RecordsPage(sDT, eDT, offset, limit), new String[]{"invoice_date", "item_name", "batch_no", "net_content", "customer_name", "doctor_name", "quantity"});
            case "NARCOTICS_REGISTER" -> mapGenericMapToData(h1RegisterDAO.getNarcoticsRecordsPage(sDT, eDT, offset, limit), new String[]{"dispensed_at", "item_name", "net_content", "quantity", "customer_name", "doctor_name", "doctor_registration_no"});
            case "GSTR1" -> mapGstr1ToData(taxReportDAO.getGSTR1ReportPage(sD, eD, offset, limit));
            case "HSN_SUMMARY" -> mapHsnToData(taxReportDAO.getHSNSummaryPage(sD, eD, offset, limit));
            case "HSN_INWARD" -> mapHsnInwardToData(taxReportDAO.getHsnInwardSummaryPage(sD, eD, offset, limit));
            case "PROFIT_LOSS" -> mapProfitLossToData(analyticsDAO.getProfitLossPage(sDT, eDT, offset, limit));
            default -> Collections.emptyList();
        };
        return new ReportResult(data, new HashMap<>());
    }

    public int getPaginatedReportCount(String id, LocalDate sD, LocalDate eD, LocalDateTime sDT, LocalDateTime eDT) {
        return switch (id) {
            case "DAY_BOOK", "SALES_REGISTER" -> saleDAO.getInvoiceCount("", sDT, eDT);
            case "PURCHASE_REGISTER" -> purchaseDAO.getInvoiceCount("", sDT, eDT);
            case "MOVEMENT_ANALYSIS" -> analyticsDAO.getMovementAnalysisCount();
            case "RETURNS_REGISTER" -> analyticsDAO.getReturnsRegisterCount(sD, eD);
            case "SCHEDULE_H1" -> h1RegisterDAO.getH1RecordsCount(sDT, eDT);
            case "NARCOTICS_REGISTER" -> h1RegisterDAO.getNarcoticsRecordsCount(sDT, eDT);
            case "GSTR1" -> taxReportDAO.getGSTR1ReportCount(sD, eD);
            case "HSN_SUMMARY" -> taxReportDAO.getHSNSummaryCount(sD, eD);
            case "HSN_INWARD" -> taxReportDAO.getHsnInwardSummaryCount(sD, eD);
            case "PROFIT_LOSS" -> analyticsDAO.getProfitLossCount(sDT, eDT);
            default -> 0;
        };
    }

    public List<List<String>> getGstr1SectionSummary(LocalDate sD, LocalDate eD) {
        class Summary {
            int docs;
            BigDecimal taxable = BigDecimal.ZERO, tax = BigDecimal.ZERO, total = BigDecimal.ZERO;
        }
        Map<String, Summary> grouped = new HashMap<>();
        for (Map<String, Object> row : taxReportDAO.getGSTR1Report(sD, eD)) {
            String section = Objects.toString(row.get("section"), "").trim();
            if (section.isEmpty() || "DOC".equalsIgnoreCase(section)) continue;
            String supply = Objects.toString(row.get("supply_nature"), "-").trim();
            String rate = Objects.toString(row.get("rate"), "0").trim();
            String key = section + "||" + supply + "||" + rate;
            Summary s = grouped.computeIfAbsent(key, k -> new Summary());
            s.docs += asInt(row.get("document_count"));
            s.taxable = s.taxable.add(asBigDecimal(row.get("taxable_value")));
            s.tax = s.tax.add(asBigDecimal(row.get("total_tax")));
            BigDecimal totalValue = asBigDecimal(row.get("total_value"));
            if (totalValue.compareTo(BigDecimal.ZERO) == 0) totalValue = asBigDecimal(row.get("total_invoice_value"));
            s.total = s.total.add(totalValue);
        }
        return grouped.entrySet().stream().sorted((a, b) -> {
            String[] ak = a.getKey().split("\\|\\|", 3), bk = b.getKey().split("\\|\\|", 3);
            int sCmp = Integer.compare(sectionRank(ak[0]), sectionRank(bk[0]));
            return sCmp != 0 ? sCmp : ak[1].compareToIgnoreCase(bk[1]);
        }).map(e -> {
            String[] parts = e.getKey().split("\\|\\|", 3);
            Summary s = e.getValue();
            return Arrays.asList(parts[0], parts[1], parts[2], String.valueOf(s.docs), formatAmount(s.taxable), formatAmount(s.tax), formatAmount(s.total));
        }).collect(Collectors.toList());
    }

    public List<List<String>> getGstr1SectionRowsForExport(List<Map<String, Object>> list, String section) {
        String target = section != null ? section.trim().toUpperCase(Locale.ROOT) : "";
        if (target.isEmpty()) return Collections.emptyList();
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> row : list) {
            String sec = Objects.toString(row.get("section"), "").trim().toUpperCase(Locale.ROOT);
            if (!target.equals(sec)) continue;
            String invNo = Objects.toString(row.get("invoice_no"), "-"), recipient = Objects.toString(row.get("recipient_name"), "-"), gstin = Objects.toString(row.get("gstin"), "");
            String pos = GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), ""));
            String supply = Objects.toString(row.get("supply_nature"), "-"), rate = plainNumber(row.get("rate")), taxable = plainNumber(row.get("taxable_value")), tax = plainNumber(row.get("total_tax")), invVal = plainNumber(row.get("total_invoice_value")), totalVal = plainNumber(row.get("total_value")), docs = Objects.toString(row.get("document_count"), "0");

            if ("B2CS".equals(target)) out.add(Arrays.asList(pos, supply, rate, docs, taxable, tax, totalVal.equals("0.00") ? invVal : totalVal));
            else if ("B2CL".equals(target)) out.add(Arrays.asList(invNo, formatD(row.get("invoice_date")), pos, supply, rate, taxable, tax, invVal));
            else if ("CDNUR".equals(target)) out.add(Arrays.asList(recipient, invNo, formatD(row.get("invoice_date")), pos, supply, rate, taxable, tax, totalVal));
            else if ("CDNR".equals(target)) out.add(Arrays.asList(gstin, recipient, invNo, formatD(row.get("invoice_date")), pos, supply, rate, taxable, tax, totalVal));
            else out.add(Arrays.asList(gstin, recipient, invNo, formatD(row.get("invoice_date")), pos, supply, rate, taxable, tax, invVal));
        }
        return out;
    }

    public List<List<String>> getGstr1NonTaxableSummary(LocalDate sD, LocalDate eD) {
        List<Map<String, Object>> list = taxReportDAO.getGSTR1Report(sD, eD);
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> row : list) {
            String sec = Objects.toString(row.get("section"), "").trim().toUpperCase(Locale.ROOT);
            if (!("NIL_RATED".equals(sec) || "EXEMPT".equals(sec) || "NON_GST".equals(sec))) continue;
            String pos = GstComplianceUtil.formatPlaceOfSupply(Objects.toString(row.get("pos_state_code"), ""));
            out.add(Arrays.asList(sec, pos, Objects.toString(row.get("supply_nature"), "-"), Objects.toString(row.get("document_count"), "0"), plainNumber(row.get("taxable_value"))));
        }
        return out;
    }

    public List<List<String>> getGstr1DocSummary(LocalDate sD, LocalDate eD) {
        List<Map<String, Object>> list = taxReportDAO.getGSTR1Report(sD, eD);
        List<List<String>> out = new ArrayList<>();
        for (Map<String, Object> row : list) {
            String sec = Objects.toString(row.get("section"), "").trim().toUpperCase(Locale.ROOT);
            if (!"DOC".equals(sec)) continue;
            String docType = Objects.toString(row.get("invoice_no"), "-"), range = Objects.toString(row.get("recipient_name"), "-"), supply = Objects.toString(row.get("supply_nature"), "");
            String from = "-", to = "-";
            int arrow = range.indexOf("->");
            if (arrow >= 0) { from = range.substring(0, arrow).trim(); to = range.substring(arrow + 2).trim(); }
            int totalDocs = parseDocCount(supply, "Total"), cancelledDocs = parseDocCount(supply, "Cancelled"), net = asInt(row.get("document_count"));
            out.add(Arrays.asList(docType, from, to, String.valueOf(totalDocs), String.valueOf(cancelledDocs), String.valueOf(net)));
        }
        return out;
    }

    // --- Private Mapping Helpers ---

    private int parseDocCount(String supply, String key) {
        if (supply == null) return 0;
        String normalized = supply.replace("|", " ").trim();
        String[] parts = normalized.split("\\s+");
        for (int i = 0; i < parts.length - 1; i++) {
            if (key.equalsIgnoreCase(parts[i])) { try { return Integer.parseInt(parts[i + 1].trim()); } catch (Exception ignored) {} }
        }
        return 0;
    }

    private int sectionRank(String section) {
        return switch (section == null ? "" : section.trim().toUpperCase(Locale.ROOT)) { case "B2B" -> 1; case "B2CL" -> 2; case "B2CS" -> 3; case "CDNR" -> 4; case "CDNUR" -> 5; case "NIL_RATED" -> 6; case "EXEMPT" -> 7; case "NON_GST" -> 8; default -> 9; };
    }

    private List<List<String>> mapInvoicesToData(List<SaleInvoice> invs) {
        return invs.stream().map(i -> Arrays.asList(i.getInvoiceNo(), formatDT(i.getInvoiceDate()), i.getCustomerName(), i.getPaymentSummary(), formatAmount(i.getTaxAmount()), formatAmount(i.getNetAmount()))).collect(Collectors.toList());
    }

    private List<List<String>> mapSalesInvoicesToData(List<SaleInvoice> invs) {
        return invs.stream().map(i -> Arrays.asList(i.getInvoiceNo(), formatD(i.getInvoiceDate()), i.getCustomerName(), i.getCustomerPhone(), i.getDoctorName(), formatAmount(i.getTotalAmount()), formatAmount(i.getDiscountAmount()), formatAmount(i.getNetAmount()))).collect(Collectors.toList());
    }

    private List<List<String>> mapPurchaseInvoicesToData(List<PurchaseInvoice> invs) {
        return invs.stream().map(i -> Arrays.asList(i.getInvoiceNo(), i.getVendorName(), formatD(i.getInvoiceDate()), formatAmount(i.getTotalAmount()), formatAmount(i.getTaxAmount()), formatAmount(i.getRoundOff()), formatAmount(i.getNetAmount()))).collect(Collectors.toList());
    }

    private List<List<String>> mapMovementToData(List<Map<String, Object>> recs) {
        return recs.stream().map(r -> Arrays.asList(
                Objects.toString(r.get("name"), ""),
                formatQuantity(r.get("current_stock")),
                formatQuantity(r.get("qty_sold")),
                formatQuantity(r.get("avg_daily_sales")),
                Objects.toString(r.get("status"), "")
        )).collect(Collectors.toList());
    }

    private List<List<String>> mapGstr1ToData(List<Map<String, Object>> recs) {
        return recs.stream().map(r -> Arrays.asList(Objects.toString(r.get("section"), ""), Objects.toString(r.get("gstin"), ""), Objects.toString(r.get("recipient_name"), ""), Objects.toString(r.get("invoice_no"), ""), formatD(r.get("invoice_date")), GstComplianceUtil.formatPlaceOfSupply(Objects.toString(r.get("pos_state_code"), "")), Objects.toString(r.get("supply_nature"), ""), plainNumber(r.get("rate")), plainNumber(r.get("taxable_value")), plainNumber(r.get("total_tax")), plainNumber(r.get("total_invoice_value")))).collect(Collectors.toList());
    }

    private List<List<String>> mapHsnToData(List<Map<String, Object>> recs) {
        return recs.stream().map(r -> Arrays.asList(Objects.toString(r.get("classification"), ""), Objects.toString(r.get("hsn"), ""), Objects.toString(r.get("description"), ""), Objects.toString(r.get("item_name"), ""), Objects.toString(r.get("uqc"), ""), formatQuantity(r.get("qty")), formatQuantity(r.get("net_content")), formatAmount(r.get("taxable_value")), formatAmount(r.get("igst")), formatAmount(r.get("cgst")), formatAmount(r.get("sgst")), formatAmount(r.get("total_tax")), formatAmount(r.get("total_value")))).collect(Collectors.toList());
    }

    private List<List<String>> mapHsnInwardToData(List<Map<String, Object>> recs) {
        return recs.stream().map(r -> Arrays.asList(Objects.toString(r.get("hsn"), ""), Objects.toString(r.get("description"), ""), Objects.toString(r.get("item_name"), ""), Objects.toString(r.get("uqc"), ""), formatQuantity(r.get("qty")), formatQuantity(r.get("net_content")), formatAmount(r.get("taxable_value")), formatAmount(r.get("igst")), formatAmount(r.get("cgst")), formatAmount(r.get("sgst")), formatAmount(r.get("total_tax")), formatAmount(r.get("total_value")))).collect(Collectors.toList());
    }

    private List<List<String>> mapPlToData(List<Map<String, Object>> recs) {
        return recs.stream().map(r -> Arrays.asList(Objects.toString(r.get("ref_no"), ""), Objects.toString(r.get("type"), ""), formatDT(r.get("date")), formatAmount(r.get("revenue")), formatAmount(r.get("cost")), formatAmount(r.get("profit")))).collect(Collectors.toList());
    }

    private List<List<String>> mapGenericMapToData(List<Map<String, Object>> recs, String[] keys) {
        return recs.stream().map(r -> {
            List<String> row = new ArrayList<>();
            for (String k : keys) {
                Object v = r.get(k);
                if (k.contains("date") || k.contains("at")) row.add(formatDT(v));
                else if (k.contains("net") || k.contains("amount") || k.contains("value")) row.add(formatAmount(v));
                else row.add(Objects.toString(v, "-"));
            }
            return row;
        }).collect(Collectors.toList());
    }

    /**
     * Maps P&L page rows (from AnalyticsDAO) to the 6-column table layout:
     * col 0 = Ref, col 1 = Type, col 2 = Date (DATETIME),
     * col 3 = Rev (taxable ex-GST, AMOUNT), col 4 = Cost (COGS ex-GST, AMOUNT), col 5 = Profit (AMOUNT)
     * Both Rev and Cost are ex-GST so the margin/profit figure is correct.
     */
    private List<List<String>> mapProfitLossToData(List<Map<String, Object>> rows) {
        return rows.stream().map(r -> Arrays.asList(
                Objects.toString(r.get("ref"), "-"),
                Objects.toString(r.get("type"), "-"),
                formatDT(r.get("date")),
                formatAmount(r.get("total_taxable")),  // Rev = taxable value ex-GST
                formatAmount(r.get("cost")),            // Cost = COGS ex-GST
                formatAmount(r.get("profit"))           // Profit = Rev - Cost (both ex-GST)
        )).collect(Collectors.toList());
    }


    private List<List<String>> mapGstImportHistoryToData(List<Map<String, Object>> list) {
        return list.stream().map(r -> Arrays.asList(Objects.toString(r.get("batch_id"), "-"), formatDT(r.get("created_at")), Objects.toString(r.get("return_type"), "-"), Objects.toString(r.get("tax_period"), "-"), Objects.toString(r.get("source"), "-"), Objects.toString(r.get("doc_count"), "0"), Objects.toString(r.get("status"), "-"))).collect(Collectors.toList());
    }

    private List<List<String>> mapGstSnapshotsToData(List<Map<String, Object>> list) {
        return list.stream().map(r -> Arrays.asList(Objects.toString(r.get("tax_period"), "-"), Objects.toString(r.get("return_type"), "-"), formatDT(r.get("created_at")), Objects.toString(r.get("arn"), "-"), formatAmount(r.get("taxable_value")), formatAmount(r.get("total_tax")), Objects.toString(r.get("status"), "-"))).collect(Collectors.toList());
    }

    private List<List<String>> mapGstr2SummaryToRows(List<Map<String, Object>> list) {
        class Summary {
            int docs;
            BigDecimal taxable = BigDecimal.ZERO, tax = BigDecimal.ZERO, total = BigDecimal.ZERO;
        }
        Map<String, Summary> grouped = new HashMap<>();
        for (Map<String, Object> row : list) {
            String status = Objects.toString(row.get("status"), "-").trim();
            String bucket = Objects.toString(row.get("bucket"), "-").trim();
            String key = status + "||" + bucket;
            Summary s = grouped.computeIfAbsent(key, k -> new Summary());
            s.docs++;
            s.taxable = s.taxable.add(asBigDecimal(row.get("taxable_value")));
            s.tax = s.tax.add(asBigDecimal(row.get("tax_amount")));
            s.total = s.total.add(asBigDecimal(row.get("total_amount")));
        }
        return grouped.entrySet().stream().sorted((a, b) -> {
            String[] ak = a.getKey().split("\\|\\|", 2), bk = b.getKey().split("\\|\\|", 2);
            int sCmp = Integer.compare(statusRank(ak[0]), statusRank(bk[0]));
            return sCmp != 0 ? sCmp : ak[1].compareToIgnoreCase(bk[1]);
        }).map(entry -> {
            String[] parts = entry.getKey().split("\\|\\|", 2);
            Summary s = entry.getValue();
            return Arrays.asList(parts[0], parts[1], String.valueOf(s.docs), formatAmount(s.taxable), formatAmount(s.tax), formatAmount(s.total), gstr2BucketNote(parts[1]));
        }).collect(Collectors.toList());
    }

    List<List<String>> mapTaxSummaryToRows(List<Map<String, Object>> list) {
        return list.stream().map(r -> Arrays.asList(Objects.toString(r.get("rate"), "0") + "%", formatAmount(r.get("taxable_value")), formatAmount(r.get("total_tax")), formatAmount(r.get("total_value")))).collect(Collectors.toList());
    }

    private List<List<String>> mapGstr2SupplierSummaryToRows(List<Map<String, Object>> list) {
        class SupplierSummary {
            String supplierName, gstin;
            int docs, review, ready;
            BigDecimal taxable = BigDecimal.ZERO, tax = BigDecimal.ZERO, total = BigDecimal.ZERO;
        }
        Map<String, SupplierSummary> grouped = new HashMap<>();
        for (Map<String, Object> row : list) {
            String name = Objects.toString(row.get("vendor_name"), "-").trim(), gstin = Objects.toString(row.get("vendor_gstin"), "NO_GSTIN").trim();
            String key = gstin + "||" + name;
            SupplierSummary s = grouped.computeIfAbsent(key, k -> { SupplierSummary ss = new SupplierSummary(); ss.supplierName = name; ss.gstin = gstin; return ss; });
            s.docs++;
            if ("READY".equalsIgnoreCase(Objects.toString(row.get("status"), ""))) s.ready++; else s.review++;
            s.taxable = s.taxable.add(asBigDecimal(row.get("taxable_value")));
            s.tax = s.tax.add(asBigDecimal(row.get("tax_amount")));
            s.total = s.total.add(asBigDecimal(row.get("total_amount")));
        }
        return grouped.values().stream().sorted((a, b) -> Integer.compare(b.review, a.review)).map(s -> Arrays.asList(s.supplierName, s.gstin, String.valueOf(s.docs), String.valueOf(s.ready), String.valueOf(s.review), formatAmount(s.taxable), formatAmount(s.tax), formatAmount(s.total))).collect(Collectors.toList());
    }

    private ReportResult mapImsRecordsToReportResult(List<Map<String, Object>> docs) {
        List<List<String>> data = new ArrayList<>();
        Map<List<String>, ReportMetadata> metadata = new IdentityHashMap<>();
        for (Map<String, Object> row : docs) {
            List<String> rowData = Arrays.asList(Objects.toString(row.get("gstin"), "-"), Objects.toString(row.get("trade_name"), "-"), Objects.toString(row.get("doc_num"), "-"), Objects.toString(row.get("doc_date"), "-"), Objects.toString(row.get("doc_type"), "-"), formatAmount(row.get("taxable_value")), formatAmount(row.get("total_tax")), Objects.toString(row.get("ims_action"), "PENDING"));
            data.add(rowData);
            metadata.put(rowData, new ReportMetadata((Integer) row.get("id"), "IMS_DOC", null));
        }
        return new ReportResult(data, metadata);
    }

    private List<List<String>> mapGstr3bTieOutToRows(List<Map<String, Object>> list) {
        return list.stream().map(m -> Arrays.asList(Objects.toString(m.get("metric"), "-"), formatAmount(m.get("books_value")), formatAmount(m.get("portal_value")), formatAmount(m.get("delta")), Objects.toString(m.get("note"), "-"))).collect(Collectors.toList());
    }

    private ReportResult mapGstr3bDraftToReportResult(List<Map<String, Object>> list) {
        List<List<String>> data = new ArrayList<>();
        Map<List<String>, ReportMetadata> metadata = new IdentityHashMap<>();
        for (Map<String, Object> m : list) {
            List<String> row = Arrays.asList(Objects.toString(m.get("table_code"), "-"), Objects.toString(m.get("metric"), "-"), formatVal(m.get("taxable_value"), ColumnType.AMOUNT), formatVal(m.get("igst"), ColumnType.AMOUNT), formatVal(m.get("cgst"), ColumnType.AMOUNT), formatVal(m.get("sgst"), ColumnType.AMOUNT), formatVal(m.get("total_tax"), ColumnType.AMOUNT), Objects.toString(m.get("note"), "-"));
            data.add(row);
            metadata.put(row, new ReportMetadata(null, "GSTR3B_TABLE", Map.of("table_code", Objects.toString(m.get("table_code"), ""))));
        }
        return new ReportResult(data, metadata);
    }

    private static final DateTimeFormatter EXPIRY_DATE_FORMAT = DateTimeFormatter.ofPattern("MM/yy");

    private ReportResult mapExtendedRecordsToData(List<Map<String, Object>> recs, ReportColumn[] cols) {
        List<List<String>> data = new ArrayList<>();
        Map<List<String>, ReportMetadata> metadata = new IdentityHashMap<>();
        for (Map<String, Object> r : recs) {
            List<String> row = new ArrayList<>();
            for (ReportColumn c : cols) {
                if (c.type() == ColumnType.EXPIRY_DATE || isExpiryColumn(c)) {
                    row.add(formatExpiry(r.get(c.key())));
                } else {
                    row.add(formatVal(r.get(c.key()), c.type()));
                }
            }
            data.add(row);
            if (r.containsKey("purchase_id") && r.get("purchase_id") != null) metadata.put(row, new ReportMetadata((Integer) r.get("purchase_id"), "PURCHASE", null));
            else if (r.containsKey("sales_invoice_id") && r.get("sales_invoice_id") != null) metadata.put(row, new ReportMetadata((Integer) r.get("sales_invoice_id"), "SALE", null));
            else if (r.containsKey("id") && r.get("id") != null) metadata.put(row, new ReportMetadata((Integer) r.get("id"), Objects.toString(r.get("type"), "SALE"), null));
        }
        return new ReportResult(data, metadata);
    }

    private boolean isExpiryColumn(ReportColumn c) {
        if (c == null) return false;
        String key = c.key() != null ? c.key().toLowerCase() : "";
        String title = c.title() != null ? c.title().toLowerCase() : "";
        return key.contains("expiry") || title.contains("expiry");
    }

    // --- Helper Methods ---

    private int statusRank(String status) {
        return switch (Objects.toString(status, "").toUpperCase()) { case "READY" -> 1; case "REVIEW" -> 2; case "MISMATCH" -> 3; case "MISSING_IN_BOOKS" -> 4; case "MISSING_ON_PORTAL" -> 5; default -> 9; };
    }

    private String gstr2BucketNote(String bucket) {
        return switch (Objects.toString(bucket, "").toUpperCase()) { case "MATCHED" -> "Perfect match found."; case "PROBABLE_MATCH" -> "Values match but dates/invoice nos slightly differ."; case "MISMATCH" -> "Significant value difference found."; case "MISSING_IN_BOOKS" -> "Exists on portal but not in your records."; case "MISSING_ON_PORTAL" -> "Recorded in books but not on portal."; default -> "-"; };
    }

    private BigDecimal asBigDecimal(Object v) {
        if (v == null) return BigDecimal.ZERO;
        if (v instanceof BigDecimal) return (BigDecimal) v;
        try { return new BigDecimal(v.toString()); } catch (Exception e) { return BigDecimal.ZERO; }
    }

    private int asInt(Object v) {
        if (v == null) return 0;
        if (v instanceof Number) return ((Number) v).intValue();
        try { return Integer.parseInt(v.toString()); } catch (Exception e) { return 0; }
    }

    private String plainNumber(Object v) {
        if (v == null) return "0.00";
        if (v instanceof BigDecimal) return ((BigDecimal) v).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
        try { return new BigDecimal(v.toString()).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(); } catch (Exception e) { return "0.00"; }
    }

    private String formatVal(Object v, ColumnType t) {
        if (v == null) return "-";
        return switch (t) {
            case DATE -> formatD(v);
            case EXPIRY_DATE -> formatExpiry(v);
            case DATETIME -> formatDT(v);
            case AMOUNT -> formatAmount(v);
            case QTY -> formatQuantity(v);
            case INTEGER -> v.toString();
            default -> v.toString();
        };
    }

    private String formatExpiry(Object v) {
        if (v == null) return "-";
        if (v instanceof LocalDate) return ((LocalDate) v).format(EXPIRY_DATE_FORMAT);
        if (v instanceof java.sql.Date) return ((java.sql.Date) v).toLocalDate().format(EXPIRY_DATE_FORMAT);
        if (v instanceof LocalDateTime) return ((LocalDateTime) v).toLocalDate().format(EXPIRY_DATE_FORMAT);
        String s = v.toString().trim();
        if (s.isBlank() || s.equals("-")) return "-";
        if (s.matches("\\d{2}/\\d{2}")) return s;
        try { return LocalDate.parse(s).format(EXPIRY_DATE_FORMAT); } catch (Exception ignored) {}
        try { return LocalDate.parse(s, DateTimeFormatter.ofPattern("dd-MM-yyyy")).format(EXPIRY_DATE_FORMAT); } catch (Exception ignored) {}
        return s;
    }

    private String formatAmount(Object v) {
        BigDecimal bd = (v instanceof BigDecimal) ? (BigDecimal) v : (v instanceof Number ? new BigDecimal(v.toString()) : BigDecimal.ZERO);
        return String.format("Rs. %,.2f", bd);
    }

    private String formatQuantity(Object v) {
        if (v == null) return "0";
        if (v instanceof Number) return String.valueOf(((Number) v).intValue());
        return v.toString();
    }

    private String formatD(Object v) {
        if (v == null) return "-";
        if (v instanceof LocalDate) return ((LocalDate) v).format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        if (v instanceof LocalDateTime) return ((LocalDateTime) v).format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        if (v instanceof java.sql.Date) return ((java.sql.Date) v).toLocalDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        if (v instanceof java.sql.Timestamp) return ((java.sql.Timestamp) v).toLocalDateTime().format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        if (v instanceof java.util.Date) return new java.sql.Date(((java.util.Date) v).getTime()).toLocalDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy"));
        return String.valueOf(v);
    }

    private String formatDT(Object v) {
        if (v == null) return "-";
        if (v instanceof LocalDateTime) return ((LocalDateTime) v).format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
        if (v instanceof java.sql.Timestamp) return ((java.sql.Timestamp) v).toLocalDateTime().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
        if (v instanceof java.util.Date) return new java.sql.Timestamp(((java.util.Date)v).getTime()).toLocalDateTime().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
        return String.valueOf(v);
    }

    private String internalTaxPeriod(LocalDate start, LocalDate end) {
        String quarter = GstPeriodUtil.quarterForRange(start, end);
        return quarter != null ? quarter : YearMonth.from(start).toString();
    }
}
