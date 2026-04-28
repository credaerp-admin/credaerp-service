package com.saitech.pos.service;

import com.saitech.pos.dao.TaxReportDAO;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GstValidationService {
    private static final Logger logger = LoggerFactory.getLogger(GstValidationService.class);
    private final TaxReportDAO taxReportDAO;

    // Standard GSTIN format regex (e.g., 27AAAAA0000A1Z5)
    private static final Pattern GSTIN_PATTERN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z]{1}[1-9A-Z]{1}Z[0-9A-Z]{1}$");

    public GstValidationService() {
        this.taxReportDAO = new TaxReportDAO();
    }

    public List<ValidationIssue> runValidations(LocalDate startDate, LocalDate endDate) {
        List<ValidationIssue> issues = new ArrayList<>();
        logger.info("Running GST Validations for period {} to {}", startDate, endDate);

        validateOutwardSupplies(startDate, endDate, issues);
        // Additional inward checks or GSTR-2B recon checks can be added here
        
        return issues;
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
                    
                    // GSTIN validation for B2B
                    if (gstin == null || gstin.trim().isEmpty()) {
                        issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                                "Missing GSTIN for B2B transaction", invoiceNo, "GSTR-1 B2B"));
                    } else if (!GSTIN_PATTERN.matcher(gstin.trim()).matches()) {
                        issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                                "Invalid GSTIN format: " + gstin, invoiceNo, "GSTR-1 B2B"));
                    }
                }
                
                // Tax vs POS mismatch validation
                String supplyNature = (String) sale.get("supply_nature");
                java.math.BigDecimal igst = (java.math.BigDecimal) sale.getOrDefault("igst", java.math.BigDecimal.ZERO);
                java.math.BigDecimal cgst = (java.math.BigDecimal) sale.getOrDefault("cgst", java.math.BigDecimal.ZERO);
                
                if ("INTRA".equals(supplyNature) && igst.compareTo(java.math.BigDecimal.ZERO) > 0) {
                    issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                            "IGST charged on Intra-state supply", String.valueOf(sale.get("invoice_no")), "GSTR-1"));
                } else if ("INTER".equals(supplyNature) && cgst.compareTo(java.math.BigDecimal.ZERO) > 0) {
                    issues.add(new ValidationIssue(ValidationIssue.Severity.ERROR, 
                            "CGST/SGST charged on Inter-state supply", String.valueOf(sale.get("invoice_no")), "GSTR-1"));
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
}
