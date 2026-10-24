package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.GstQrmpActionDAO;
import com.saitech.pos.dao.TaxReportDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.GstPeriodUtil;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GstValidationService {
    private static final Logger logger = LoggerFactory.getLogger(GstValidationService.class);
    private final TaxReportDAO taxReportDAO;
    private final com.saitech.pos.dao.GstValidationDAO validationDAO;
    private final CompanySettingsDAO companySettingsDAO;
    private final GstQrmpActionDAO qrmpActionDAO;
    private final CADashboardService dashboardService;

    // Standard GSTIN format regex (e.g., 27AAAAA0000A1Z5)
    private static final Pattern GSTIN_PATTERN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z]{1}[1-9A-Z]{1}Z[0-9A-Z]{1}$");

    public GstValidationService() {
        this.taxReportDAO = new TaxReportDAO();
        this.validationDAO = new com.saitech.pos.dao.GstValidationDAO();
        this.companySettingsDAO = new CompanySettingsDAO();
        this.qrmpActionDAO = new GstQrmpActionDAO();
        this.dashboardService = new CADashboardService();
    }

    public List<ValidationIssue> runFullFilingValidation(String taxPeriod) {
        GstPeriodUtil.DateRange range = GstPeriodUtil.parseRange(taxPeriod);
        return validatePeriod(taxPeriod, range.start(), range.end());
    }

    public List<ValidationIssue> validatePeriod(String taxPeriod, LocalDate startDate, LocalDate endDate) {
        logger.info("Running GST filing validation for period: {} ({} to {})", taxPeriod, startDate, endDate);
        GstPeriodUtil.DateRange range = (startDate == null || endDate == null) ? GstPeriodUtil.parseRange(taxPeriod) : null;
        LocalDate start = (startDate != null) ? startDate : range.start();
        LocalDate end = (endDate != null) ? endDate : range.end();

        // Clear existing open issues for this period to avoid duplicates
        validationDAO.clearOpenIssues(taxPeriod);

        // Run all validations
        List<ValidationIssue> issues = runValidations(taxPeriod, start, end);

        // Persist issues to database for the Correction Center
        for (ValidationIssue issue : issues) {
            Map<String, Object> issueMap = new HashMap<>();
            issueMap.put("issue_type", deriveIssueType(issue));
            issueMap.put("severity", issue.getSeverity().name());
            issueMap.put("invoice_type", deriveInvoiceType(issue));
            issueMap.put("invoice_id", deriveInvoiceId(issue)); // This might need more logic
            issueMap.put("reference_no", issue.getReferenceId());
            issueMap.put("message", issue.getMessage());
            issueMap.put("tax_period", taxPeriod);
            validationDAO.saveIssue(issueMap);
        }

        return issues;
    }

    private String deriveIssueType(ValidationIssue issue) {
        String msg = issue.getMessage().toUpperCase();
        String ctx = issue.getContext() != null ? issue.getContext().toUpperCase() : "";
        if (ctx.contains("PMT06") || ctx.contains("PMT-06") || msg.contains("PMT-06") || msg.contains("PMT06")) return "QRMP_PMT06_TRACE";
        if (msg.contains("MISSING IN GSTR-2B")) return "MISSING_IN_2B";
        if (msg.contains("GSTIN FORMAT")) return "INVALID_GSTIN";
        if (msg.contains("GSTIN/POS MISMATCH")) return "GSTIN_POS_MISMATCH";
        if (msg.contains("INVALID TAX SPLIT")) return "WRONG_TAX_TYPE";
        if (msg.contains("MISSING HSN")) return "MISSING_HSN";
        if (msg.contains("MISMATCH")) return "VALUE_MISMATCH";
        return "GENERAL_ISSUE";
    }

    private String deriveInvoiceType(ValidationIssue issue) {
        String ctx = issue.getContext().toUpperCase();
        if (ctx.contains("PURCHASE") || ctx.contains("GSTR-2B")) return "PURCHASE";
        if (ctx.contains("SALE") || ctx.contains("GSTR-1")) return "SALE";
        return "OTHER";
    }

    private Integer deriveInvoiceId(ValidationIssue issue) {
        return issue.getEntityId();
    }

    public List<ValidationIssue> runValidations(LocalDate startDate, LocalDate endDate) {
        return runValidations(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM").format(startDate), startDate, endDate);
    }

    public List<ValidationIssue> runValidations(String taxPeriod, LocalDate startDate, LocalDate endDate) {
        List<ValidationIssue> issues = new ArrayList<>();
        logger.info("Running GST Validations for period {} to {}", startDate, endDate);

        validateOutwardSupplies(startDate, endDate, issues);
        runReconValidations(taxPeriod, issues);
        validateQrmpActionTraceability(taxPeriod, issues);
        compareGstr1And3b(startDate, endDate, issues);
        validateGstr1InternalConsistency(startDate, endDate, issues);
        reconcileGstr1WithSalesRegister(startDate, endDate, issues);
        reconcileGstr3bWithSalesRegister(startDate, endDate, issues);
        
        return issues;
    }

    private void validateQrmpActionTraceability(String taxPeriod, List<ValidationIssue> issues) {
        if (!GstPeriodUtil.isQuarter(taxPeriod)) return;
        try {
            CompanySettings settings = companySettingsDAO.getSettings();
            String scheme = settings != null && settings.getGstFilingScheme() != null
                    ? settings.getGstFilingScheme().toUpperCase() : "MONTHLY";
            if (!"QRMP".equals(scheme)) return;

            String gstin = settings != null && settings.getGstin() != null ? settings.getGstin() : "YOUR_GSTIN";
            List<String> months = GstPeriodUtil.monthKeys(taxPeriod);
            for (int i = 0; i < Math.min(2, months.size()); i++) {
                String month = months.get(i);
                validateIffTrace(taxPeriod, month, gstin, issues);
                validatePmt06Trace(taxPeriod, month, gstin, issues);
            }
        } catch (Exception e) {
            logger.error("Error validating QRMP action traceability", e);
        }
    }

    private void validateIffTrace(String quarterPeriod, String month, String gstin, List<ValidationIssue> issues) {
        Optional<Map<String, Object>> action = qrmpActionDAO.getAction(gstin, quarterPeriod, month, "IFF");
        YearMonth ym = YearMonth.parse(month);
        boolean hasB2b = false;
        for (Map<String, Object> row : taxReportDAO.getGSTR1Report(ym.atDay(1), ym.atEndOfMonth())) {
            String section = String.valueOf(row.get("section"));
            if ("B2B".equals(section) || "B2BA".equals(section)) {
                hasB2b = true;
                break;
            }
        }

        if (hasB2b && action.isEmpty()) {
            issues.add(new ValidationIssue(ValidationIssue.Severity.WARNING,
                    "QRMP IFF decision not logged for " + month + ". Mark it FILED with ARN if uploaded, or SKIPPED if intentionally included in quarterly GSTR-1.",
                    month, "QRMP IFF Traceability"));
        }
    }

    private void validatePmt06Trace(String quarterPeriod, String month, String gstin, List<ValidationIssue> issues) {
        BigDecimal calculated = expectedPmt06Amount(month);
        Optional<Map<String, Object>> action = qrmpActionDAO.getAction(gstin, quarterPeriod, month, "PMT06");
        if (action.isEmpty()) {
            issues.add(new ValidationIssue(calculated.compareTo(BigDecimal.ZERO) > 0
                            ? ValidationIssue.Severity.ERROR : ValidationIssue.Severity.WARNING,
                    "QRMP PMT-06 payment/no-payment decision not logged for " + month
                            + ". Calculated cash payable from books: ₹" + calculated + ".",
                    month, "QRMP PMT-06 Traceability"));
            return;
        }

        String status = String.valueOf(action.get().get("status"));
        BigDecimal portal = (BigDecimal) action.get().get("portal_amount");
        BigDecimal paid = (BigDecimal) action.get().getOrDefault("paid_amount", BigDecimal.ZERO);
        if (paid == null) paid = BigDecimal.ZERO;
        if ("RECONCILED".equals(status)) {
            return;
        }
        if ("NO_PAYMENT".equals(status) && calculated.compareTo(BigDecimal.ZERO) > 0) {
            issues.add(new ValidationIssue(ValidationIssue.Severity.WARNING,
                    "PMT-06 marked NO_PAYMENT for " + month + " but CredaERP calculated ₹" + calculated
                            + " payable. Confirm ledger balance/portal reason in notes.",
                    month, "QRMP PMT-06 Traceability"));
        } else if ("PARTIAL_PAID".equals(status)) {
            BigDecimal basis = portal != null ? portal : calculated;
            issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR,
                    "PMT-06 is partially paid for " + month + ". CredaERP calculated ₹" + calculated
                            + (portal != null ? ", GST portal expected ₹" + portal : "")
                            + ", paid ₹" + paid + ". Balance on logged basis: ₹" + basis.subtract(paid).max(BigDecimal.ZERO)
                            + ". Resolve by paying another PMT-06 challan, confirming cash ledger adjustment, or settling while filing quarterly GSTR-3B.",
                    month, "QRMP PMT-06 Traceability"));
        } else if ("EXCESS_PAID".equals(status)) {
            issues.add(new ValidationIssue(ValidationIssue.Severity.WARNING,
                    "PMT-06 paid amount for " + month + " is higher than the logged portal expected basis. CredaERP calculated ₹"
                            + calculated + (portal != null ? ", GST portal expected ₹" + portal : "")
                            + ", paid ₹" + paid + ". Confirm cash ledger treatment before GSTR-3B.",
                    month, "QRMP PMT-06 Traceability"));
        } else if ("PAID".equals(status) && paid.compareTo(calculated) != 0) {
            issues.add(new ValidationIssue(ValidationIssue.Severity.WARNING,
                    "PMT-06 paid amount for " + month + " differs from CredaERP calculated amount. Calculated ₹"
                            + calculated + ", paid ₹" + paid + ". Verify GST portal cash/ITC ledger before GSTR-3B.",
                    month, "QRMP PMT-06 Traceability"));
        }

        if (portal != null && portal.compareTo(calculated) != 0) {
            issues.add(new ValidationIssue(ValidationIssue.Severity.WARNING,
                    "GST portal expected PMT-06 amount for " + month + " differs from CredaERP books. CredaERP ₹"
                            + calculated + ", portal expected ₹" + portal
                            + ". Reconcile FSM vs SAM method, electronic cash/credit ledger, imported GSTR-2B, and missing sales/purchase entries before filing.",
                    month, "QRMP PMT-06 Traceability"));
        }
    }

    private BigDecimal expectedPmt06Amount(String month) {
        YearMonth ym = YearMonth.parse(month);
        com.saitech.pos.dto.DashboardSummary summary = dashboardService.getSummary(ym.atDay(1), ym.atEndOfMonth());
        BigDecimal eligibleItc = summary.getItcAvailable().add(summary.getOpeningItc()).subtract(summary.getItcReversed());
        return summary.getOutputTax().subtract(eligibleItc).max(BigDecimal.ZERO);
    }

    private void validateOutwardSupplies(LocalDate startDate, LocalDate endDate, List<ValidationIssue> issues) {
        // Fetch GSTR-1 Sales
        List<Map<String, Object>> gstr1Sales = taxReportDAO.getGSTR1Report(startDate, endDate);
        if (gstr1Sales != null) {
            for (Map<String, Object> sale : gstr1Sales) {
                String section = (String) sale.get("section");
                if ("B2B".equals(section) || "B2BA".equals(section)) {
                    String invoiceNo = String.valueOf(sale.get("invoice_no"));
                    String gstin = (String) sale.get("gstin");
                    Integer invoiceId = (Integer) sale.get("sales_invoice_id");
                    
                    // GSTIN validation for B2B
                    if (gstin == null || gstin.trim().isEmpty()) {
                        issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                                "Missing GSTIN for B2B transaction", invoiceNo, "GSTR-1 B2B", invoiceId));
                    } else if (!GSTIN_PATTERN.matcher(gstin.trim()).matches()) {
                        issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                                "Invalid GSTIN format: " + gstin, invoiceNo, "GSTR-1 B2B", invoiceId));
                    }
                }
                
                // Tax vs POS mismatch validation
                String supplyNature = (String) sale.get("supply_nature");
                java.math.BigDecimal igst = (java.math.BigDecimal) sale.getOrDefault("igst", java.math.BigDecimal.ZERO);
                java.math.BigDecimal cgst = (java.math.BigDecimal) sale.getOrDefault("cgst", java.math.BigDecimal.ZERO);
                java.math.BigDecimal sgst = (java.math.BigDecimal) sale.getOrDefault("sgst", java.math.BigDecimal.ZERO);
                String invoiceNo = String.valueOf(sale.get("invoice_no"));
                String gstin = (String) sale.get("gstin");
                String posState = (String) sale.get("place_of_supply");
                Integer invoiceId = (Integer) sale.get("sales_invoice_id");

                if ("INTRA".equals(supplyNature)) {
                    if (igst.compareTo(java.math.BigDecimal.ZERO) > 0) {
                        issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                                "Invalid Tax Split: IGST charged on Intra-state supply", invoiceNo, "GSTR-1", invoiceId));
                    }
                } else if ("INTER".equals(supplyNature)) {
                    if (cgst.compareTo(java.math.BigDecimal.ZERO) > 0 || sgst.compareTo(java.math.BigDecimal.ZERO) > 0) {
                        issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                                "Invalid Tax Split: CGST/SGST charged on Inter-state supply", invoiceNo, "GSTR-1", invoiceId));
                    }
                }

                // Rule 3: IF GSTIN present -> State must match POS logic
                if (gstin != null && !gstin.trim().isEmpty() && GSTIN_PATTERN.matcher(gstin.trim()).matches()) {
                    String stateFromGstin = gstin.substring(0, 2);
                    if (posState != null && !posState.isEmpty()) {
                        String normalizedPos = posState.replaceAll("[^0-9]", "");
                        if (normalizedPos.length() >= 2) {
                            normalizedPos = normalizedPos.substring(normalizedPos.length() - 2);
                            if (!stateFromGstin.equals(normalizedPos)) {
                                issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                                        "GSTIN/POS Mismatch: GSTIN state (" + stateFromGstin + ") does not match Place of Supply (" + normalizedPos + ")", 
                                        invoiceNo, "GSTR-1"));
                            }
                        }
                    }
                }
            }
        }

        // Fetch HSN summary to check for missing HSNs
        List<Map<String, Object>> hsnSummary = taxReportDAO.getHSNSummary(startDate, endDate);
        if (hsnSummary != null) {
            for (Map<String, Object> hsnData : hsnSummary) {
                String hsnCode = (String) hsnData.get("hsn");
                String itemName = (String) hsnData.get("item_name");
                
                if (hsnCode == null || hsnCode.trim().isEmpty() || "-".equals(hsnCode.trim()) || "UNSPECIFIED".equals(hsnCode)) {
                    issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                            "Missing HSN code for item: " + itemName, "GSTR-1 HSN", "Item: " + itemName));
                }
            }
        }
    }

    private void runReconValidations(String taxPeriod, List<ValidationIssue> issues) {
        try {
            com.saitech.pos.dao.GstReconciliationDAO reconDao = new com.saitech.pos.dao.GstReconciliationDAO();
            List<Map<String, Object>> reconResults = reconDao.getGstr2bReconciliation(taxPeriod);
            for (Map<String, Object> row : reconResults) {
                String status = (String) row.get("status");
                String matchKey = (String) row.get("inv_no");
                String gstin = (String) row.get("gstin");
                Integer purchaseId = (Integer) row.get("purchase_id");
                
                if ("MISSING_IN_2B".equals(status)) {
                    issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                            "ITC claimed but missing in GSTR-2B — Supplier may not have filed (Supplier: " + gstin + ")", 
                            matchKey, "GSTR-2B Recon", purchaseId));
                } else if ("TOLERABLE_MISMATCH".equals(status)) {
                    String reason = (String) row.getOrDefault("mismatch_reason", "Value differs from GSTR-2B");
                    issues.add(new ValidationIssue(ValidationIssue.Severity.WARNING, 
                            "Tolerable mismatch — " + reason + " (Supplier: " + gstin + ")", 
                            matchKey, "GSTR-2B Recon", purchaseId));
                } else if ("VALUE_MISMATCH".equals(status)) {
                    issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                            "Genuine value mismatch between Books and GSTR-2B — Verify with supplier (Supplier: " + gstin + ")", 
                            matchKey, "GSTR-2B Recon", purchaseId));
                }
            }
        } catch (Exception e) {
            logger.error("Error running recon validations", e);
        }
    }

    private void compareGstr1And3b(LocalDate startDate, LocalDate endDate, List<ValidationIssue> issues) {
        try {
            String fp = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM").format(startDate);
            
            // Calculate GSTR-1 Total (B2B + B2C + CDNR)
            List<Map<String, Object>> gstr1Sales = taxReportDAO.getGSTR1Report(startDate, endDate);
            java.math.BigDecimal gstr1TotalTax = java.math.BigDecimal.ZERO;
            java.math.BigDecimal gstr1TotalTaxable = java.math.BigDecimal.ZERO;
            if (gstr1Sales != null) {
                for (Map<String, Object> sale : gstr1Sales) {
                    String section = (String) sale.get("section");
                    if (section == null || section.equals("DOC") || section.equals("SUMMARY")) {
                        continue;
                    }
                    java.math.BigDecimal tax = (java.math.BigDecimal) sale.getOrDefault("total_tax", java.math.BigDecimal.ZERO);
                    java.math.BigDecimal txval = (java.math.BigDecimal) sale.getOrDefault("taxable_value", java.math.BigDecimal.ZERO);

                    if ("CDNR".equals(section) || "CDNUR".equals(section)) {
                        gstr1TotalTax = gstr1TotalTax.subtract(tax);
                        gstr1TotalTaxable = gstr1TotalTaxable.subtract(txval);
                    } else {
                        gstr1TotalTax = gstr1TotalTax.add(tax);
                        gstr1TotalTaxable = gstr1TotalTaxable.add(txval);
                    }
                }
            }

            // Calculate GSTR-3B Total for 3.1(a) + 3.1(b)
            List<Map<String, Object>> gstr3bReport = taxReportDAO.getGstr3bReport(startDate, endDate, fp);
            java.math.BigDecimal gstr3bTotalTax = java.math.BigDecimal.ZERO;
            java.math.BigDecimal gstr3bTotalTaxable = java.math.BigDecimal.ZERO;
            if (gstr3bReport != null) {
                for (Map<String, Object> row : gstr3bReport) {
                    String tableCode = (String) row.get("table_code");
                    if ("3.1(a)".equals(tableCode) || "3.1(b)".equals(tableCode)) {
                        java.math.BigDecimal tax = (java.math.BigDecimal) row.getOrDefault("total_tax", java.math.BigDecimal.ZERO);
                        java.math.BigDecimal txval = (java.math.BigDecimal) row.getOrDefault("taxable_value", java.math.BigDecimal.ZERO);
                        gstr3bTotalTax = gstr3bTotalTax.add(tax);
                        gstr3bTotalTaxable = gstr3bTotalTaxable.add(txval);
                    }
                }
            }

            // Rule 1: No zero filing if book sales exist
            if (gstr1TotalTaxable.compareTo(java.math.BigDecimal.ZERO) > 0 && gstr3bTotalTaxable.compareTo(java.math.BigDecimal.ZERO) == 0) {
                issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                        "Critical Mismatch: GSTR-3B shows ZERO sales but Books/GSTR-1 show taxable transactions.", 
                        "Data Continuity", "GSTR-3B Section 3.1"));
            }

            // Rule 2: Compare Totals (Difference check) - MUST MATCH (Strict Error)
            java.math.BigDecimal difference = gstr1TotalTax.subtract(gstr3bTotalTax).abs();
            if (difference.compareTo(new java.math.BigDecimal("0.01")) > 0) {
                issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                        String.format("Critical Compliance Mismatch: GSTR-1 Outward Tax (%.2f) differs from GSTR-3B (%.2f) by %.2f", 
                        gstr1TotalTax, gstr3bTotalTax, difference), 
                        "Cross-Check", "GSTR-1 vs 3B"));
            }
        } catch (Exception e) {
            logger.error("Error comparing GSTR-1 and 3B", e);
        }
    }

    private void validateGstr1InternalConsistency(LocalDate startDate, LocalDate endDate, List<ValidationIssue> issues) {
        try {
            List<Map<String, Object>> gstr1Rows = taxReportDAO.getGSTR1Report(startDate, endDate);
            List<Map<String, Object>> hsnRows = taxReportDAO.getHSNSummary(startDate, endDate);

            java.math.BigDecimal gstr1TotalTax = java.math.BigDecimal.ZERO;
            if (gstr1Rows != null) {
                for (Map<String, Object> row : gstr1Rows) {
                    String section = (String) row.get("section");
                    if (section == null || section.equals("DOC") || section.equals("SUMMARY")) {
                        continue;
                    }
                    java.math.BigDecimal tax = (java.math.BigDecimal) row.getOrDefault("total_tax", java.math.BigDecimal.ZERO);
                    if ("CDNR".equals(section) || "CDNUR".equals(section)) {
                        gstr1TotalTax = gstr1TotalTax.subtract(tax);
                    } else {
                        gstr1TotalTax = gstr1TotalTax.add(tax);
                    }
                }
            }

            java.math.BigDecimal hsnTotalTax = java.math.BigDecimal.ZERO;
            if (hsnRows != null) {
                for (Map<String, Object> row : hsnRows) {
                    hsnTotalTax = hsnTotalTax.add((java.math.BigDecimal) row.getOrDefault("total_tax", java.math.BigDecimal.ZERO));
                }
            }

            if (gstr1TotalTax.subtract(hsnTotalTax).abs().compareTo(new java.math.BigDecimal("0.01")) > 0) {
                issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR,
                        String.format("GSTR-1 Sectional Total Tax (%.2f) mismatch with HSN Summary Total Tax (%.2f)", 
                        gstr1TotalTax, hsnTotalTax), "GSTR-1 vs HSN", "Consistency Check"));
            }
        } catch (Exception e) {
            logger.error("Error in GSTR-1 internal consistency check", e);
        }
    }

    private void reconcileGstr1WithSalesRegister(LocalDate startDate, LocalDate endDate, List<ValidationIssue> issues) {
        try {
            // Get total tax from Sales Register (Sales Item)
            List<Map<String, Object>> summary = taxReportDAO.getGSTSummaryReport(startDate, endDate);
            java.math.BigDecimal salesRegisterTotalTax = java.math.BigDecimal.ZERO;
            if (summary != null) {
                for (Map<String, Object> row : summary) {
                    salesRegisterTotalTax = salesRegisterTotalTax.add((java.math.BigDecimal) row.getOrDefault("total_tax", java.math.BigDecimal.ZERO));
                }
            }

            // Get total tax from GSTR-1
            List<Map<String, Object>> gstr1Rows = taxReportDAO.getGSTR1Report(startDate, endDate);
            java.math.BigDecimal gstr1TotalTax = java.math.BigDecimal.ZERO;
            if (gstr1Rows != null) {
                for (Map<String, Object> row : gstr1Rows) {
                    String section = (String) row.get("section");
                    if (section == null || section.equals("DOC") || section.equals("SUMMARY")) {
                        continue;
                    }
                    java.math.BigDecimal tax = (java.math.BigDecimal) row.getOrDefault("total_tax", java.math.BigDecimal.ZERO);
                    if ("CDNR".equals(section) || "CDNUR".equals(section)) {
                        gstr1TotalTax = gstr1TotalTax.subtract(tax);
                    } else {
                        gstr1TotalTax = gstr1TotalTax.add(tax);
                    }
                }
            }

            if (gstr1TotalTax.subtract(salesRegisterTotalTax).abs().compareTo(new java.math.BigDecimal("0.01")) > 0) {
                issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR,
                        String.format("GSTR-1 Total Tax (%.2f) mismatch with Sales Register Total Tax (%.2f)", 
                        gstr1TotalTax, salesRegisterTotalTax), "GSTR-1 vs Sales Register", "Reconciliation"));
            }
        } catch (Exception e) {
            logger.error("Error in GSTR-1 vs Sales Register reconciliation", e);
        }
    }

    private void reconcileGstr3bWithSalesRegister(LocalDate startDate, LocalDate endDate, List<ValidationIssue> issues) {
        try {
            String fp = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM").format(startDate);
            
            // Get total tax from Sales Register (Sales Item)
            List<Map<String, Object>> summary = taxReportDAO.getGSTSummaryReport(startDate, endDate);
            java.math.BigDecimal salesRegisterTotalTax = java.math.BigDecimal.ZERO;
            if (summary != null) {
                for (Map<String, Object> row : summary) {
                    salesRegisterTotalTax = salesRegisterTotalTax.add((java.math.BigDecimal) row.getOrDefault("total_tax", java.math.BigDecimal.ZERO));
                }
            }

            // Get total tax from GSTR-3B (3.1a + 3.1b + 3.1c + 3.1e)
            List<Map<String, Object>> gstr3bReport = taxReportDAO.getGstr3bReport(startDate, endDate, fp);
            java.math.BigDecimal gstr3bTotalTax = java.math.BigDecimal.ZERO;
            if (gstr3bReport != null) {
                for (Map<String, Object> row : gstr3bReport) {
                    String tableCode = (String) row.get("table_code");
                    if (tableCode != null && tableCode.startsWith("3.1") && !tableCode.equals("3.1(d)")) {
                        gstr3bTotalTax = gstr3bTotalTax.add((java.math.BigDecimal) row.getOrDefault("total_tax", java.math.BigDecimal.ZERO));
                    }
                }
            }

            if (gstr3bTotalTax.subtract(salesRegisterTotalTax).abs().compareTo(new java.math.BigDecimal("0.01")) > 0) {
                issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR,
                        String.format("Critical Mismatch: GSTR-3B Outward Tax (%.2f) does not reconcile with Sales Register (%.2f)", 
                        gstr3bTotalTax, salesRegisterTotalTax), "GSTR-3B vs Sales Register", "Reconciliation"));
            }
        } catch (Exception e) {
            logger.error("Error in GSTR-3B vs Sales Register reconciliation", e);
        }
    }
}
