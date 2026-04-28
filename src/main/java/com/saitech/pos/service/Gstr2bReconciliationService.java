package com.saitech.pos.service;

import com.saitech.pos.dao.GstReconciliationDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class Gstr2bReconciliationService {
    private static final Logger logger = LoggerFactory.getLogger(Gstr2bReconciliationService.class);
    
    private final GstReconciliationDAO reconciliationDAO;

    public Gstr2bReconciliationService(GstReconciliationDAO reconciliationDAO) {
        this.reconciliationDAO = reconciliationDAO;
    }

    public ReconResult reconcile(String taxPeriod) {
        try {
            List<Map<String, Object>> rows = reconciliationDAO.getGstr2bReconciliation(taxPeriod);
            
            Map<String, List<Map<String, Object>>> grouped = rows.stream()
                    .collect(Collectors.groupingBy(r -> (String) r.get("status")));
            
            ReconResult result = new ReconResult();
            result.setDetails(rows);
            result.setMatchedCount(count(grouped, "MATCHED"));
            result.setMissingInBooksCount(count(grouped, "MISSING_IN_BOOKS"));
            result.setMissingIn2bCount(count(grouped, "MISSING_IN_2B"));
            result.setMismatchCount(count(grouped, "VALUE_MISMATCH"));
            
            return result;
        } catch (SQLException e) {
            logger.error("Failed to run GSTR-2B reconciliation for {}", taxPeriod, e);
            return null;
        }
    }

    private int count(Map<String, List<Map<String, Object>>> grouped, String status) {
        return grouped.containsKey(status) ? grouped.get(status).size() : 0;
    }

    public static class ReconResult {
        private List<Map<String, Object>> details;
        private int matchedCount;
        private int missingInBooksCount;
        private int missingIn2bCount;
        private int mismatchCount;

        public List<Map<String, Object>> getDetails() { return details; }
        public void setDetails(List<Map<String, Object>> details) { this.details = details; }
        public int getMatchedCount() { return matchedCount; }
        public void setMatchedCount(int matchedCount) { this.matchedCount = matchedCount; }
        public int getMissingInBooksCount() { return missingInBooksCount; }
        public void setMissingInBooksCount(int missingInBooksCount) { this.missingInBooksCount = missingInBooksCount; }
        public int getMissingIn2bCount() { return missingIn2bCount; }
        public void setMissingIn2bCount(int missingIn2bCount) { this.missingIn2bCount = missingIn2bCount; }
        public int getMismatchCount() { return mismatchCount; }
        public void setMismatchCount(int mismatchCount) { this.mismatchCount = mismatchCount; }
    }
}
