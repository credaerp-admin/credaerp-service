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

public class CADashboardService {
    private static final Logger logger = LoggerFactory.getLogger(CADashboardService.class);

    private TaxReportDAO taxReportDAO = new TaxReportDAO();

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

        BigDecimal netPayable = summary.getOutputTax()
                .subtract(summary.getItcAvailable())
                .add(summary.getItcReversed())
                .max(BigDecimal.ZERO);
        summary.setNetPayable(netPayable);

        return summary;
    }
}
