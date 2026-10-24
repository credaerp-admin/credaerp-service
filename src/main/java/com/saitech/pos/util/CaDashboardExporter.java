package com.saitech.pos.util;

import com.saitech.pos.dao.GlAccountDAO;
import com.saitech.pos.dao.YearEndDAO;
import com.saitech.pos.dto.DashboardSummary;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exports CA Dashboard data to CSV and ZIP formats.
 * Includes KPIs, GST summary, and diagnostic information.
 */
public final class CaDashboardExporter {

    private CaDashboardExporter() {
    }

    /**
     * Shows file chooser and exports dashboard data to ZIP file.
     */
    public static File exportDashboardToZip(Window owner, String monthYear, 
                                           DashboardSummary summary,
                                           List<Map<String, Object>> gstSummaryData) throws IOException {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export CA Dashboard Report");
        chooser.setInitialFileName("CA_Dashboard_" + monthYear + ".zip");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("ZIP Files", "*.zip"),
                new FileChooser.ExtensionFilter("All Files", "*.*")
        );
        
        File selectedFile = chooser.showSaveDialog(owner);
        if (selectedFile != null) {
            exportToZip(selectedFile, monthYear, summary, gstSummaryData);
            return selectedFile;
        }
        return null;
    }

    /**
     * Exports dashboard data to a ZIP (backward-compatible — no P&L or Trial Balance).
     */
    public static void exportToZip(File target, String monthYear,
                                   DashboardSummary summary,
                                   List<Map<String, Object>> gstSummaryData) throws IOException {
        exportToZip(target, monthYear, summary, gstSummaryData, null, null);
    }

    /**
     * Full CA Pack export — GST Summary, KPIs, Tax Breakdown, P&L Statement, Trial Balance.
     * Pass null for pnl or trialBalance to omit those files from the ZIP.
     */
    public static void exportToZip(File target, String monthYear,
                                   DashboardSummary summary,
                                   List<Map<String, Object>> gstSummaryData,
                                   YearEndDAO.ProfitAndLossStatement pnl,
                                   List<GlAccountDAO.TrialBalanceLine> trialBalance) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(target);
             ZipOutputStream zos = new ZipOutputStream(fos, StandardCharsets.UTF_8)) {

            writeTextEntry(zos, "manifest.txt", generateManifest(monthYear, summary, pnl != null, trialBalance != null));
            writeCsvEntry(zos, "KPI_Summary.csv", generateKpiCsv(summary));
            writeCsvEntry(zos, "GST_Summary.csv", generateGstSummaryCsv(gstSummaryData));
            writeCsvEntry(zos, "Tax_Breakdown.csv", generateTaxBreakdownCsv(summary));
            if (pnl != null) writeCsvEntry(zos, "PnL_Statement.csv", generatePnlCsv(pnl));
            if (trialBalance != null && !trialBalance.isEmpty())
                writeCsvEntry(zos, "Trial_Balance.csv", generateTrialBalanceCsv(trialBalance));
        }
    }

    /**
     * Exports dashboard data to a single CSV file.
     */
    public static File exportDashboardToCsv(Window owner, String monthYear,
                                            DashboardSummary summary,
                                            List<Map<String, Object>> gstSummaryData) throws IOException {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export CA Dashboard to CSV");
        chooser.setInitialFileName("CA_Dashboard_" + monthYear + ".csv");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("CSV Files", "*.csv"),
                new FileChooser.ExtensionFilter("All Files", "*.*")
        );
        
        File selectedFile = chooser.showSaveDialog(owner);
        if (selectedFile != null) {
            String csv = generateCompleteCsv(monthYear, summary, gstSummaryData);
            writeToFile(selectedFile, csv);
            return selectedFile;
        }
        return null;
    }

    /**
     * Generate comprehensive JSON export (for integration with external systems).
     */
    public static String generateJsonExport(String monthYear, DashboardSummary summary,
                                           List<Map<String, Object>> gstSummaryData) {
        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append("  \"exportDate\": \"").append(LocalDate.now()).append("\",\n");
        json.append("  \"period\": \"").append(monthYear).append("\",\n");
        
        json.append("  \"summary\": {\n");
        json.append("    \"totalSales\": ").append(summary.getTotalSales()).append(",\n");
        json.append("    \"totalPurchase\": ").append(summary.getTotalPurchase()).append(",\n");
        json.append("    \"outputTax\": ").append(summary.getOutputTax()).append(",\n");
        json.append("    \"cgstTotal\": ").append(summary.getCgstTotal()).append(",\n");
        json.append("    \"sgstTotal\": ").append(summary.getSgstTotal()).append(",\n");
        json.append("    \"igstTotal\": ").append(summary.getIgstTotal()).append(",\n");
        json.append("    \"itcAvailable\": ").append(summary.getItcAvailable()).append(",\n");
        json.append("    \"itcReversed\": ").append(summary.getItcReversed()).append(",\n");
        json.append("    \"netPayable\": ").append(summary.getNetPayable()).append("\n");
        json.append("  },\n");
        
        json.append("  \"gstSummary\": [\n");
        for (int i = 0; i < gstSummaryData.size(); i++) {
            Map<String, Object> row = gstSummaryData.get(i);
            json.append("    {\n");
            json.append("      \"rate\": \"").append(row.get("rate")).append("%\",\n");
            json.append("      \"taxableValue\": ").append(row.get("taxable_value")).append(",\n");
            json.append("      \"cgst\": ").append(row.get("cgst")).append(",\n");
            json.append("      \"sgst\": ").append(row.get("sgst")).append(",\n");
            json.append("      \"igst\": ").append(row.get("igst")).append(",\n");
            json.append("      \"totalTax\": ").append(row.get("total_tax")).append("\n");
            json.append("    }");
            if (i < gstSummaryData.size() - 1) json.append(",");
            json.append("\n");
        }
        json.append("  ]\n");
        json.append("}\n");
        
        return json.toString();
    }

    private static String generateManifest(String monthYear, DashboardSummary summary,
                                           boolean hasPnl, boolean hasTrialBalance) {
        StringBuilder sb = new StringBuilder();
        sb.append("CA DASHBOARD EXPORT REPORT\n=========================\n");
        sb.append("Export Date : ").append(LocalDate.now()).append("\n");
        sb.append("Period      : ").append(monthYear).append("\n\n");
        sb.append("Contents:\n");
        sb.append("  manifest.txt     — this file\n");
        sb.append("  KPI_Summary.csv  — Key GST performance indicators\n");
        sb.append("  GST_Summary.csv  — Rate-wise GST summary\n");
        sb.append("  Tax_Breakdown.csv— Intrastate vs. Interstate split\n");
        if (hasPnl)         sb.append("  PnL_Statement.csv — Profit & Loss Statement\n");
        if (hasTrialBalance) sb.append("  Trial_Balance.csv — Trial Balance (non-zero accounts)\n");
        sb.append("\nIMPORTANT NOTES:\n");
        sb.append("  - All amounts are in Indian Rupees (INR)\n");
        sb.append("  - P&L marked '(Estimated)' is a working estimate for an open FY\n");
        sb.append("  - Official GST returns must be filed through the GST portal\n");
        sb.append("  - Generated at: ").append(java.time.LocalDateTime.now().withNano(0)).append("\n");
        return sb.toString();
    }

    private static String generatePnlCsv(YearEndDAO.ProfitAndLossStatement pl) {
        StringBuilder csv = new StringBuilder();
        csv.append("\"PROFIT & LOSS STATEMENT\",\"").append(pl.financialYearLabel()).append("\"\n\n");
        csv.append("\"TRADING ACCOUNT\"\n");
        csv.append("\"Item\",\"Amount (INR)\"\n");
        csv.append("\"Opening Stock\",\"").append(formatAmount(pl.openingStockValue())).append("\"\n");
        csv.append("\"Net Purchases\",\"").append(formatAmount(pl.totalPurchases().subtract(pl.purchaseReturns()))).append("\"\n");
        csv.append("\"Less: Closing Stock\",\"").append(formatAmount(pl.closingStockValue())).append("\"\n");
        csv.append("\"Cost of Goods Sold\",\"").append(formatAmount(pl.costOfGoodsSold())).append("\"\n");
        csv.append("\"Net Sales\",\"").append(formatAmount(pl.totalSales().subtract(pl.salesReturns()))).append("\"\n");
        csv.append("\"GROSS PROFIT\",\"").append(formatAmount(pl.grossProfit())).append("\"\n\n");
        csv.append("\"P&L ACCOUNT\"\n");
        csv.append("\"Gross Profit b/d\",\"").append(formatAmount(pl.grossProfit())).append("\"\n");
        csv.append("\"Salaries & Wages\",\"").append(formatAmount(pl.salariesAndWages())).append("\"\n");
        csv.append("\"Rent\",\"").append(formatAmount(pl.rentExpense())).append("\"\n");
        csv.append("\"Utilities\",\"").append(formatAmount(pl.utilitiesExpense())).append("\"\n");
        csv.append("\"Freight & Carriage\",\"").append(formatAmount(pl.freightAndCarriage())).append("\"\n");
        csv.append("\"Repairs & Maintenance\",\"").append(formatAmount(pl.repairsAndMaintenance())).append("\"\n");
        csv.append("\"Advertising\",\"").append(formatAmount(pl.advertisingExpense())).append("\"\n");
        csv.append("\"Bank Charges\",\"").append(formatAmount(pl.bankCharges())).append("\"\n");
        csv.append("\"Discount Allowed\",\"").append(formatAmount(pl.discountAllowed())).append("\"\n");
        csv.append("\"Round-off\",\"").append(formatAmount(pl.roundOffExpense())).append("\"\n");
        csv.append("\"Petty Expenses\",\"").append(formatAmount(pl.pettyExpenses())).append("\"\n");
        csv.append("\"Other Expenses\",\"").append(formatAmount(pl.otherExpenses())).append("\"\n");
        csv.append("\"Total Operating Expenses\",\"").append(formatAmount(pl.totalOperatingExpenses())).append("\"\n");
        csv.append("\"Interest Income\",\"").append(formatAmount(pl.interestIncome())).append("\"\n");
        csv.append("\"Other Income\",\"").append(formatAmount(pl.otherIncome())).append("\"\n");
        csv.append("\"NET PROFIT BEFORE TAX\",\"").append(formatAmount(pl.netProfitBeforeTax())).append("\"\n");
        csv.append("\"Income Tax Provision (to be provided by CA)\",\"0.00\"\n");
        return csv.toString();
    }

    private static String generateTrialBalanceCsv(List<GlAccountDAO.TrialBalanceLine> lines) {
        StringBuilder csv = new StringBuilder();
        csv.append("\"Type\",\"Code\",\"Account Name\",\"Opening Dr\",\"Opening Cr\",");
        csv.append("\"Period Debits\",\"Period Credits\",\"Closing Dr\",\"Closing Cr\"\n");
        for (GlAccountDAO.TrialBalanceLine l : lines) {
            csv.append("\"").append(l.accountType()).append("\",");
            csv.append("\"").append(l.accountCode()).append("\",");
            csv.append("\"").append(l.accountName().replace("\"", "\"\"")).append("\",");
            csv.append("\"").append(formatAmount(l.openingDebit())).append("\",");
            csv.append("\"").append(formatAmount(l.openingCredit())).append("\",");
            csv.append("\"").append(formatAmount(l.periodDebits())).append("\",");
            csv.append("\"").append(formatAmount(l.periodCredits())).append("\",");
            csv.append("\"").append(formatAmount(l.closingDebit())).append("\",");
            csv.append("\"").append(formatAmount(l.closingCredit())).append("\"\n");
        }
        // Totals row
        BigDecimal totObDr  = lines.stream().map(GlAccountDAO.TrialBalanceLine::openingDebit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totObCr  = lines.stream().map(GlAccountDAO.TrialBalanceLine::openingCredit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totPDr   = lines.stream().map(GlAccountDAO.TrialBalanceLine::periodDebits).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totPCr   = lines.stream().map(GlAccountDAO.TrialBalanceLine::periodCredits).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totClDr  = lines.stream().map(GlAccountDAO.TrialBalanceLine::closingDebit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totClCr  = lines.stream().map(GlAccountDAO.TrialBalanceLine::closingCredit).reduce(BigDecimal.ZERO, BigDecimal::add);
        csv.append("\"TOTAL\",\"\",\"\",");
        csv.append("\"").append(formatAmount(totObDr)).append("\",");
        csv.append("\"").append(formatAmount(totObCr)).append("\",");
        csv.append("\"").append(formatAmount(totPDr)).append("\",");
        csv.append("\"").append(formatAmount(totPCr)).append("\",");
        csv.append("\"").append(formatAmount(totClDr)).append("\",");
        csv.append("\"").append(formatAmount(totClCr)).append("\"\n");
        return csv.toString();
    }

    private static String generateKpiCsv(DashboardSummary summary) {
        StringBuilder csv = new StringBuilder();
        csv.append("\"KPI\",\"Amount\",\"Currency\"\n");
        csv.append("\"Total Sales\",\"").append(formatAmount(summary.getTotalSales())).append("\",\"₹\"\n");
        csv.append("\"Total Purchase\",\"").append(formatAmount(summary.getTotalPurchase())).append("\",\"₹\"\n");
        csv.append("\"Output Tax (CGST+SGST+IGST)\",\"").append(formatAmount(summary.getOutputTax())).append("\",\"₹\"\n");
        csv.append("\"CGST Total\",\"").append(formatAmount(summary.getCgstTotal())).append("\",\"₹\"\n");
        csv.append("\"SGST Total\",\"").append(formatAmount(summary.getSgstTotal())).append("\",\"₹\"\n");
        csv.append("\"IGST Total\",\"").append(formatAmount(summary.getIgstTotal())).append("\",\"₹\"\n");
        csv.append("\"ITC Available\",\"").append(formatAmount(summary.getItcAvailable())).append("\",\"₹\"\n");
        csv.append("\"ITC Reversed\",\"").append(formatAmount(summary.getItcReversed())).append("\",\"₹\"\n");
        csv.append("\"Net Payable / (Refund)\",\"").append(formatAmount(summary.getNetPayable())).append("\",\"₹\"\n");
        return csv.toString();
    }

    private static String generateGstSummaryCsv(List<Map<String, Object>> gstSummaryData) {
        StringBuilder csv = new StringBuilder();
        csv.append("\"GST Rate\",\"Taxable Value\",\"CGST\",\"SGST\",\"IGST\",\"Total Tax\"\n");
        
        for (Map<String, Object> row : gstSummaryData) {
            csv.append("\"").append(row.get("rate")).append("%\",");
            csv.append("\"").append(formatAmount((BigDecimal) row.get("taxable_value"))).append("\",");
            csv.append("\"").append(formatAmount((BigDecimal) row.get("cgst"))).append("\",");
            csv.append("\"").append(formatAmount((BigDecimal) row.get("sgst"))).append("\",");
            csv.append("\"").append(formatAmount((BigDecimal) row.get("igst"))).append("\",");
            csv.append("\"").append(formatAmount((BigDecimal) row.get("total_tax"))).append("\"\n");
        }
        
        return csv.toString();
    }

    private static String generateTaxBreakdownCsv(DashboardSummary summary) {
        StringBuilder csv = new StringBuilder();
        csv.append("\"Tax Type\",\"Intrastate (CGST+SGST)\",\"Interstate (IGST)\",\"Total\",\"Ratio\"\n");
        
        BigDecimal interstateTotal = summary.getCgstTotal().add(summary.getSgstTotal());
        BigDecimal igstTotal = summary.getIgstTotal();
        BigDecimal totalTax = summary.getOutputTax();
        
        BigDecimal interstateRatio = totalTax.compareTo(BigDecimal.ZERO) > 0 
            ? interstateTotal.divide(totalTax, 4, java.math.RoundingMode.HALF_UP).multiply(new BigDecimal("100"))
            : BigDecimal.ZERO;
        BigDecimal igstRatio = totalTax.compareTo(BigDecimal.ZERO) > 0
            ? igstTotal.divide(totalTax, 4, java.math.RoundingMode.HALF_UP).multiply(new BigDecimal("100"))
            : BigDecimal.ZERO;
        
        csv.append("\"Output Tax Distribution\",\"").append(formatAmount(interstateTotal)).append("\",");
        csv.append("\"").append(formatAmount(igstTotal)).append("\",");
        csv.append("\"").append(formatAmount(totalTax)).append("\",\"-\"\n");
        csv.append("\"Tax Share %\",\"").append(interstateRatio.setScale(2, java.math.RoundingMode.HALF_UP)).append("%\",");
        csv.append("\"").append(igstRatio.setScale(2, java.math.RoundingMode.HALF_UP)).append("%\",");
        csv.append("\"100.00%\",\"-\"\n");
        
        return csv.toString();
    }

    private static String generateCompleteCsv(String monthYear, DashboardSummary summary,
                                              List<Map<String, Object>> gstSummaryData) {
        StringBuilder csv = new StringBuilder();
        
        // Header
        csv.append("CA DASHBOARD REPORT - ").append(monthYear).append("\n");
        csv.append("Export Date: ").append(LocalDate.now()).append("\n");
        csv.append("\n");
        
        // KPIs
        csv.append("KEY PERFORMANCE INDICATORS\n");
        csv.append("KPI,Amount,Currency\n");
        csv.append("Total Sales,").append(formatAmount(summary.getTotalSales())).append(",₹\n");
        csv.append("Total Purchase,").append(formatAmount(summary.getTotalPurchase())).append(",₹\n");
        csv.append("Output Tax,").append(formatAmount(summary.getOutputTax())).append(",₹\n");
        csv.append("ITC Available,").append(formatAmount(summary.getItcAvailable())).append(",₹\n");
        csv.append("ITC Reversed,").append(formatAmount(summary.getItcReversed())).append(",₹\n");
        csv.append("Net Payable,").append(formatAmount(summary.getNetPayable())).append(",₹\n");
        csv.append("\n");
        
        // GST Summary
        csv.append("GST SUMMARY BY RATE\n");
        csv.append("GST Rate,Taxable Value,CGST,SGST,IGST,Total Tax\n");
        for (Map<String, Object> row : gstSummaryData) {
            csv.append(row.get("rate")).append("%,");
            csv.append(formatAmount((BigDecimal) row.get("taxable_value"))).append(",");
            csv.append(formatAmount((BigDecimal) row.get("cgst"))).append(",");
            csv.append(formatAmount((BigDecimal) row.get("sgst"))).append(",");
            csv.append(formatAmount((BigDecimal) row.get("igst"))).append(",");
            csv.append(formatAmount((BigDecimal) row.get("total_tax"))).append("\n");
        }
        
        return csv.toString();
    }

    private static void writeCsvEntry(ZipOutputStream zos, String entryName, String csvContent) throws IOException {
        zos.putNextEntry(new ZipEntry(entryName));
        zos.write(csvContent.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static void writeTextEntry(ZipOutputStream zos, String entryName, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(entryName));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static void writeToFile(File file, String content) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(file);
             OutputStreamWriter writer = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            writer.write(content);
        }
    }

    private static String formatAmount(BigDecimal amount) {
        if (amount == null) {
            return "0.00";
        }
        return String.format("%.2f", amount);
    }
}

