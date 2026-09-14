package com.saitech.pos.service;

import com.saitech.pos.dto.DashboardSummary;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import com.saitech.pos.dao.TaxReportDAO;
import java.util.Map;

import java.time.format.DateTimeFormatter;
import com.saitech.pos.dao.GstFilingPeriodDAO;

public class CADashboardService {
    private static final Logger logger = LoggerFactory.getLogger(CADashboardService.class);

    private TaxReportDAO taxReportDAO = new TaxReportDAO();
    private GstFilingPeriodDAO gstFilingPeriodDAO = new GstFilingPeriodDAO();

    public DashboardSummary getSummary(LocalDate start, LocalDate end) {
        DashboardSummary summary = new DashboardSummary();
        
        Map<String, BigDecimal> gstSummary = taxReportDAO.getGSTOverallSummary(start, end);
        summary.setTotalSales(gstSummary.getOrDefault("total_sales", BigDecimal.ZERO));
        summary.setOutputTax(gstSummary.getOrDefault("total_tax", BigDecimal.ZERO));
        summary.setCgstTotal(gstSummary.getOrDefault("total_cgst", BigDecimal.ZERO));
        summary.setSgstTotal(gstSummary.getOrDefault("total_sgst", BigDecimal.ZERO));
        summary.setIgstTotal(gstSummary.getOrDefault("total_igst", BigDecimal.ZERO));

        Map<String, BigDecimal> itcSummary = taxReportDAO.getITCOverallSummary(start, end);
        summary.setTotalPurchase(itcSummary.getOrDefault("total_purchase", BigDecimal.ZERO));
        summary.setItcAvailable(itcSummary.getOrDefault("itc_available", BigDecimal.ZERO));
        summary.setItcReversed(itcSummary.getOrDefault("itc_reversed", BigDecimal.ZERO));

        String taxPeriod = start.format(DateTimeFormatter.ofPattern("yyyy-MM"));
        // Try to handle QRMP quarters if the date range covers a full 3 months
        if (start.getDayOfMonth() == 1 && end.getDayOfMonth() == end.lengthOfMonth() 
            && (end.getMonthValue() - start.getMonthValue() == 2 || end.getMonthValue() - start.getMonthValue() == -10)) {
            
            if (start.getMonthValue() == 4) {
                taxPeriod = start.getYear() + "-Q1";
            } else if (start.getMonthValue() == 7) {
                taxPeriod = start.getYear() + "-Q2";
            } else if (start.getMonthValue() == 10) {
                taxPeriod = start.getYear() + "-Q3";
            } else if (start.getMonthValue() == 1) {
                taxPeriod = (start.getYear() - 1) + "-Q4";
            }
        }
        
        Map<String, Object> periodInfo = gstFilingPeriodDAO.getPeriod(taxPeriod);
        BigDecimal openingItc = BigDecimal.ZERO;
        String arn = null;
        if (periodInfo != null) {
            BigDecimal itc = (BigDecimal) periodInfo.get("opening_itc_balance");
            if (itc != null) {
                openingItc = itc;
            }
            arn = (String) periodInfo.get("arn");
        }
        summary.setOpeningItc(openingItc);
        summary.setArn(arn);

        BigDecimal totalItc = summary.getItcAvailable().add(openingItc);

        BigDecimal netPayable = summary.getOutputTax()
                .subtract(totalItc)
                .add(summary.getItcReversed())
                .max(BigDecimal.ZERO);
        summary.setNetPayable(netPayable);

        return summary;
    }

    public java.util.List<Map<String, Object>> getTrendData(LocalDate start, LocalDate end) {
        return taxReportDAO.getTrendData(start, end);
    }

    public java.util.List<Map<String, Object>> getDiagnostics(LocalDate start, LocalDate end) {
        return taxReportDAO.getGstDiagnosticIssues(start, end);
    }
}
