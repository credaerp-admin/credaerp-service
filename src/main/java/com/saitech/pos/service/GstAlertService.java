package com.saitech.pos.service;

import com.saitech.pos.dao.TaxReportDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class GstAlertService {
    private static final Logger logger = LoggerFactory.getLogger(GstAlertService.class);
    
    private final TaxReportDAO taxReportDAO;
    private final Gstr2bReconciliationService reconService;

    public GstAlertService(TaxReportDAO taxReportDAO, Gstr2bReconciliationService reconService) {
        this.taxReportDAO = taxReportDAO;
        this.reconService = reconService;
    }

    public List<String> getActiveAlerts() {
        List<String> alerts = new ArrayList<>();
        LocalDate today = LocalDate.now();
        String currentPeriod = today.toString().substring(0, 7);

        // 1. Check for ITC Mismatches in current period
        Gstr2bReconciliationService.ReconResult recon = reconService.reconcile(currentPeriod);
        if (recon != null && (recon.getMismatchCount() > 0 || recon.getMissingIn2bCount() > 0)) {
            alerts.add("ITC Mismatch: " + (recon.getMismatchCount() + recon.getMissingIn2bCount()) + " invoices missing/mismatched in GSTR-2B.");
        }

        // 2. Check for Diagnostics Errors
        LocalDate monthStart = today.withDayOfMonth(1);
        List<Map<String, Object>> issues = taxReportDAO.getGstDiagnosticIssues(monthStart, today);
        long errorCount = issues.stream().filter(i -> "ERROR".equals(i.get("severity"))).count();
        if (errorCount > 0) {
            alerts.add("Compliance Alert: " + errorCount + " critical GST errors found in current month sales.");
        }

        // 3. High Returns Alert (>10% of sales)
        // Implementation would compare sales vs returns volumes

        return alerts;
    }
}
