package com.saitech.pos.service;

import com.saitech.pos.dao.TaxReportDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class GstDiagnosticService {
    private static final Logger logger = LoggerFactory.getLogger(GstDiagnosticService.class);
    
    private final TaxReportDAO taxReportDAO;

    public GstDiagnosticService(TaxReportDAO taxReportDAO) {
        this.taxReportDAO = taxReportDAO;
    }

    public DiagnosticResult runHealthCheck(LocalDate start, LocalDate end) {
        List<Map<String, Object>> issues = taxReportDAO.getGstDiagnosticIssues(start, end);
        
        DiagnosticResult result = new DiagnosticResult();
        result.setIssues(issues);
        result.setErrorCount((int) issues.stream().filter(i -> "ERROR".equals(i.get("severity"))).count());
        result.setWarningCount((int) issues.stream().filter(i -> "WARNING".equals(i.get("severity"))).count());
        
        return result;
    }

    public static class DiagnosticResult {
        private List<Map<String, Object>> issues;
        private int errorCount;
        private int warningCount;

        public List<Map<String, Object>> getIssues() { return issues; }
        public void setIssues(List<Map<String, Object>> issues) { this.issues = issues; }
        public int getErrorCount() { return errorCount; }
        public void setErrorCount(int errorCount) { this.errorCount = errorCount; }
        public int getWarningCount() { return warningCount; }
        public void setWarningCount(int warningCount) { this.warningCount = warningCount; }
        
        public boolean hasErrors() { return errorCount > 0; }
    }
}
