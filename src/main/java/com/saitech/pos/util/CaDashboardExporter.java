package com.saitech.pos.util;

import com.saitech.pos.dto.DashboardSummary;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.util.ArrayList;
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
     * Exports dashboard data to a ZIP file containing multiple CSVs.
     */
    public static void exportToZip(File target, String monthYear, 
                                   DashboardSummary summary,
                                   List<Map<String, Object>> gstSummaryData) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(target);
             ZipOutputStream zos = new ZipOutputStream(fos, StandardCharsets.UTF_8)) {
            
            // Write manifest
            String manifest = generateManifest(monthYear, summary);
            writeTextEntry(zos, "manifest.txt", manifest);
            
            // Write KPI summary
            String kpiCsv = generateKpiCsv(summary);
            writeCsvEntry(zos, "KPI_Summary.csv", kpiCsv);
            
            // Write GST summary table
            String gstCsv = generateGstSummaryCsv(gstSummaryData);
            writeCsvEntry(zos, "GST_Summary.csv", gstCsv);
            
            // Write tax breakdown
            String taxCsv = generateTaxBreakdownCsv(summary);
            writeCsvEntry(zos, "Tax_Breakdown.csv", taxCsv);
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

    private static String generateManifest(String monthYear, DashboardSummary summary) {
        return "CA DASHBOARD EXPORT REPORT\n" +
               "=========================\n" +
               "Export Date: " + LocalDate.now() + "\n" +
               "Period: " + monthYear + "\n" +
               "\n" +
               "Contents:\n" +
               "- KPI_Summary.csv: Key Performance Indicators\n" +
               "- GST_Summary.csv: GST summary by rate\n" +
               "- Tax_Breakdown.csv: Detailed tax calculations\n" +
               "\n" +
               "IMPORTANT NOTES:\n" +
               "- All amounts are in Indian Rupees (₹)\n" +
               "- This report is for reference only\n" +
               "- Official GST returns should be filed through GSTR portal\n" +
               "- Report Date: " + LocalDate.now() + " at " + java.time.LocalTime.now().withNano(0) + "\n";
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

