package com.saitech.pos.util;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.*;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Printer utility that dynamically loads pharmacy details from CompanySettingsDAO.
 * No more hardcoded pharmacy names/addresses.
 */
public class PrinterUtil {
    private static final Logger logger = LoggerFactory.getLogger(PrinterUtil.class);
    private static final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();

    private static CompanySettings getCompanySettings() {
        return settingsDAO.getSettings();
    }

    private static Printer findPrinterByName(String name) {
        if (name == null || name.isEmpty()) return Printer.getDefaultPrinter();
        for (Printer printer : Printer.getAllPrinters()) {
            if (printer.getName().equalsIgnoreCase(name)) {
                return printer;
            }
        }
        return Printer.getDefaultPrinter();
    }

    public static void printInvoice(SaleInvoice invoice) {
        CompanySettings cs = getCompanySettings();

        StringBuilder sb = new StringBuilder();

        // --- HEADER (Dynamic) ---
        if (cs.isPrintLogo() && cs.getLogoPath() != null) {
            // Logo printing logic would go here if using GraphicsContext, 
            // but for simple text, we just print the name.
        }
        sb.append(String.format("%35s\n", cs.getPharmacyName()));
        sb.append(String.format("%40s\n", cs.getFullAddress()));
        
        if (cs.isPrintLicense()) {
            sb.append(cs.getRegulatoryLine()).append("\n");
        }
        if (cs.getEffectiveFssai() != null && cs.isPrintLicense()) {
            sb.append(cs.getEffectiveFssai());
        }
        if (cs.getPhone() != null) sb.append("   Ph: ").append(cs.getPhone());
        sb.append("\n");
        sb.append("--------------------------------------------------\n");
        sb.append("Tax-Invoice / Cash Memo\n");
        sb.append("--------------------------------------------------\n");

        // --- INVOICE & PATIENT INFO ---
        sb.append("Inv No : ").append(invoice.getInvoiceNo()).append("\n");
        sb.append("Date   : ")
                .append(invoice.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy hh:mm a")))
                .append("\n");
        sb.append("Patient: ").append(invoice.getCustomerName() != null ? invoice.getCustomerName() : "Walk-in Patient")
                .append("\n");
        sb.append("Doctor : ").append(invoice.getDoctorName() != null ? invoice.getDoctorName() : "Dr. General")
                .append("\n");

        // --- ITEM HEADERS ---
        sb.append("--------------------------------------------------\n");
        sb.append(String.format("%-18s %11s %4s %6s %7s\n", "Item Name / HSN", "Batch/Exp", "Qty", "MRP", "Amount"));
        sb.append("--------------------------------------------------\n");

        BigDecimal totalCgst = BigDecimal.ZERO;
        BigDecimal totalSgst = BigDecimal.ZERO;

        // --- LINE ITEMS ---
        if (invoice.getItems() != null) {
            for (SaleItem item : invoice.getItems()) {
                String itemName = item.getItemName() != null ? item.getItemName() : "Unknown";
                String hsnCode = item.getHsnCode() != null ? item.getHsnCode() : "N/A";

                if (itemName.length() > 25)
                    itemName = itemName.substring(0, 25);
                sb.append(itemName).append(" / ").append(hsnCode).append("\n");

                String batchExp = String.format("%s/%s",
                        (item.getBatchNo() != null ? item.getBatchNo() : "N/A"),
                        (item.getExpiryDate() != null
                                ? item.getExpiryDate().format(DateTimeFormatter.ofPattern("MM/yy"))
                                : ""));

                sb.append(String.format("  %-16s %11s %4d %6.2f %7.2f\n",
                        "",
                        batchExp,
                        item.getQuantity(),
                        item.getMrp(),
                        item.getNetAmount()));

                BigDecimal itemTax = item.getTaxAmount() != null ? item.getTaxAmount() : BigDecimal.ZERO;
                BigDecimal halfTax = itemTax.divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
                totalCgst = totalCgst.add(halfTax);
                totalSgst = totalSgst.add(halfTax);
            }
        }

        // --- TOTALS ---
        sb.append("--------------------------------------------------\n");
        sb.append(String.format("%-38s %9.2f\n", "Sub Total:", invoice.getTotalAmount()));
        sb.append(String.format("%-38s %9.2f\n", "Discount:", invoice.getDiscountAmount()));
        sb.append(String.format("%-38s %9.2f\n", "Total GST Amount:", invoice.getTaxAmount()));
        sb.append("--------------------------------------------------\n");
        sb.append(String.format("%-35s %12s\n", "NET PAYABLE:", "Rs. " + invoice.getNetAmount()));
        sb.append("--------------------------------------------------\n");

        // --- GST SUMMARY ---
        sb.append("GST SUMMARY (Included in MRP)\n");
        sb.append(String.format("%-20s : Rs. %6.2f\n", "CGST", totalCgst));
        sb.append(String.format("%-20s : Rs. %6.2f\n", "SGST", totalSgst));
        sb.append("--------------------------------------------------\n");

        // --- FOOTER & COMPLIANCE (Dynamic) ---
        sb.append("Amount saved on this bill: Rs. ").append(invoice.getDiscountAmount()).append("\n\n");
        sb.append("Mode of Payment: ").append(invoice.getPaymentMode() != null ? invoice.getPaymentMode() : "Cash")
                .append("\n");
        sb.append("Billed By: ").append(
                        SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getUsername() : "Pharmacist")
                .append("\n\n");
        sb.append("   *** SCHEDULE H DRUGS STRICTLY REQUIRE RX ***\n");
        sb.append("         * Medicines once sold will not *\n");
        sb.append("             * be taken back * \n");
        sb.append("--------------------------------------------------\n");
        if (cs.getReceiptFooter() != null) {
            sb.append("           ").append(cs.getReceiptFooter()).append(" \n");
        } else {
            sb.append("           Get Well Soon! \n");
        }
        sb.append("--------------------------------------------------\n\n\n");

        printContent(sb.toString());
    }

    /**
     * Prints a test page to verify printer settings
     */
    public static void printTestPage(String testContent) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n\n");
        sb.append("========================================\n");
        sb.append("         PRINTER TEST PAGE\n");
        sb.append("========================================\n\n");
        sb.append(testContent);
        sb.append("\n\n");
        sb.append("========================================\n");
        sb.append("      Printer Test Completed\n");
        sb.append("========================================\n\n");

        printContent(sb.toString());
    }

    /**
     * Prints a simple text message
     */
    public static void printMessage(String message) {
        printContent(message);
    }

    /**
     * Internal method to handle actual printing
     */
    private static void printContent(String content) {
        CompanySettings cs = getCompanySettings();
        Printer printer = findPrinterByName(cs.getDefaultPrinterName());
        
        if (printer == null) {
            logger.error("No printer found on the system.");
            return;
        }

        PrinterJob job = PrinterJob.createPrinterJob(printer);
        
        if (job != null) {
            boolean proceed = true;
            // Only show dialog if NOT in silent mode
            if (!cs.isSilentPrint()) {
                proceed = job.showPrintDialog(null);
            }

            if (proceed) {
                Text printNode = new Text(content);
                int fontSize = cs.getPrintFontSize() > 0 ? cs.getPrintFontSize() : 10;
                printNode.setFont(Font.font("Monospaced", fontSize));

                // Configure page layout based on paper size
                javafx.print.PageLayout layout = job.getJobSettings().getPageLayout();
                if (cs.getPaperSize() != null && cs.getPaperSize().contains("Thermal")) {
                    // Custom handling for thermal could go here if needed, 
                    // though usually default layout for thermal driver works.
                }

                boolean success = job.printPage(printNode);
                if (success) {
                    job.endJob();
                    logger.info("Print job completed successfully (Silent: " + cs.isSilentPrint() + ")");
                } else {
                    logger.error("Failed to print job.");
                }
            } else {
                logger.debug("Print job cancelled by user or dialog.");
            }
        }
    }

    /**
     * Creates a printable node from invoice content (for print preview)
     */
    @SuppressWarnings("unchecked")
    public static javafx.scene.Node createInvoiceContent(SaleInvoice invoice) {
        CompanySettings cs = getCompanySettings();

        javafx.scene.layout.VBox content = new javafx.scene.layout.VBox(10);
        content.setStyle("-fx-background-color: white; -fx-padding: 30; -fx-font-family: 'Arial';");
        content.setPrefWidth(700);

        // Header (Dynamic)
        javafx.scene.control.Label title = new javafx.scene.control.Label(cs.getPharmacyName());
        title.setStyle("-fx-font-size: 24px; -fx-font-weight: bold; -fx-text-fill: #2c3e50;");
        title.setAlignment(javafx.geometry.Pos.CENTER);
        title.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.control.Label address = new javafx.scene.control.Label(cs.getFullAddress());
        address.setStyle("-fx-font-size: 12px;");
        address.setAlignment(javafx.geometry.Pos.CENTER);
        address.setMaxWidth(Double.MAX_VALUE);

        String contactLine = "";
        if (cs.getPhone() != null) contactLine += "Tel: " + cs.getPhone();
        if (cs.getEmail() != null) contactLine += " | Email: " + cs.getEmail();
        javafx.scene.control.Label contact = new javafx.scene.control.Label(contactLine);
        contact.setStyle("-fx-font-size: 11px;");
        contact.setAlignment(javafx.geometry.Pos.CENTER);
        contact.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.control.Label license = new javafx.scene.control.Label(cs.getRegulatoryLine() +
                (cs.getFssai() != null ? " | " + cs.getFssai() : ""));
        license.setStyle("-fx-font-size: 10px; -fx-text-fill: #7f8c8d;");
        license.setAlignment(javafx.geometry.Pos.CENTER);
        license.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.control.Separator sep1 = new javafx.scene.control.Separator();
        sep1.setStyle("-fx-background-color: #34495e; -fx-padding: 5 0;");

        javafx.scene.control.Label invoiceTitle = new javafx.scene.control.Label("TAX INVOICE / CASH MEMO");
        invoiceTitle.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #27ae60;");
        invoiceTitle.setAlignment(javafx.geometry.Pos.CENTER);
        invoiceTitle.setMaxWidth(Double.MAX_VALUE);

        // --- Bill Info (Grid) ---
        javafx.scene.layout.GridPane billGrid = new javafx.scene.layout.GridPane();
        billGrid.setHgap(40);
        billGrid.setVgap(8);
        billGrid.setStyle("-fx-padding: 10 0;");

        addGridText(billGrid, 0, 0, "Invoice No:", invoice.getInvoiceNo());
        addGridText(billGrid, 1, 0, "Date:", invoice.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")));
        addGridText(billGrid, 0, 1, "Patient:", invoice.getCustomerName() != null ? invoice.getCustomerName() : "Walk-in");
        addGridText(billGrid, 1, 1, "Doctor:", invoice.getDoctorName() != null ? invoice.getDoctorName() : "General");

        // --- Items Table ---
        javafx.scene.control.TableView<SaleItem> table = new javafx.scene.control.TableView<>();
        table.setPrefHeight(400);
        table.setStyle("-fx-font-size: 12px;");

        javafx.scene.control.TableColumn<SaleItem, String> nameCol = new javafx.scene.control.TableColumn<>("Item Name / HSN");
        nameCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(data.getValue().getItemName() + " / " + data.getValue().getHsnCode()));
        nameCol.setPrefWidth(220);

        javafx.scene.control.TableColumn<SaleItem, String> batchCol = new javafx.scene.control.TableColumn<>("Batch/Exp");
        batchCol.setCellValueFactory(data -> new javafx.beans.property.SimpleStringProperty(data.getValue().getBatchNo() + " / " + (data.getValue().getExpiryDate() != null ? data.getValue().getExpiryDate().format(DateTimeFormatter.ofPattern("MM/yy")) : "")));
        batchCol.setPrefWidth(100);

        javafx.scene.control.TableColumn<SaleItem, Integer> qtyCol = new javafx.scene.control.TableColumn<>("Qty");
        qtyCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("quantity"));
        qtyCol.setPrefWidth(50);

        javafx.scene.control.TableColumn<SaleItem, BigDecimal> mrpCol = new javafx.scene.control.TableColumn<>("MRP");
        mrpCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("mrp"));
        mrpCol.setPrefWidth(80);

        javafx.scene.control.TableColumn<SaleItem, BigDecimal> netCol = new javafx.scene.control.TableColumn<>("Amount");
        netCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("netAmount"));
        netCol.setPrefWidth(90);

        table.getColumns().addAll(nameCol, batchCol, qtyCol, mrpCol, netCol);
        if (invoice.getItems() != null) table.getItems().addAll(invoice.getItems());

        // --- Totals Section ---
        javafx.scene.layout.VBox totalsBox = new javafx.scene.layout.VBox(5);
        totalsBox.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        totalsBox.setStyle("-fx-padding: 15 0;");

        totalsBox.getChildren().add(new javafx.scene.control.Label(String.format("Sub Total: Rs. %,.2f", invoice.getTotalAmount())));
        totalsBox.getChildren().add(new javafx.scene.control.Label(String.format("Discount: Rs. %,.2f", invoice.getDiscountAmount())));
        totalsBox.getChildren().add(new javafx.scene.control.Label(String.format("GST Included: Rs. %,.2f", invoice.getTaxAmount())));
        
        if (invoice.getAppliedCreditAmount() != null && invoice.getAppliedCreditAmount().compareTo(BigDecimal.ZERO) > 0) {
            javafx.scene.control.Label creditLbl = new javafx.scene.control.Label(String.format("Credit Applied: - Rs. %,.2f", invoice.getAppliedCreditAmount()));
            creditLbl.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
            totalsBox.getChildren().add(creditLbl);
        }

        javafx.scene.control.Label netPayable = new javafx.scene.control.Label(String.format("NET PAYABLE: Rs. %,.2f", invoice.getNetAmount()));
        netPayable.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: #2c3e50;");
        totalsBox.getChildren().add(netPayable);

        // --- Footer ---
        javafx.scene.control.Label footerMsg = new javafx.scene.control.Label(
            "Mode: " + invoice.getPaymentMode() + " | Billed By: " + 
            (SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getUsername() : "Pharmacist") + 
            "\n*** Medicines once sold will not be taken back ***\n" + 
            (cs.getReceiptFooter() != null ? cs.getReceiptFooter() : "Get Well Soon!")
        );
        footerMsg.setStyle("-fx-font-size: 11px; -fx-text-fill: #7f8c8d;");
        footerMsg.setAlignment(javafx.geometry.Pos.CENTER);
        footerMsg.setMaxWidth(Double.MAX_VALUE);

        content.getChildren().addAll(title, address, contact, license, sep1, invoiceTitle, billGrid, table, totalsBox, new javafx.scene.control.Separator(), footerMsg);

        return content;
    }

    private static void addGridText(javafx.scene.layout.GridPane grid, int col, int row, String label, String value) {
        javafx.scene.control.Label lbl = new javafx.scene.control.Label(label);
        lbl.setStyle("-fx-font-weight: bold; -fx-text-fill: #7f8c8d;");
        grid.add(lbl, col * 2, row);
        grid.add(new javafx.scene.control.Label(value), (col * 2) + 1, row);
    }

    public static void printCreditNote(com.saitech.pos.model.SaleReturn sr, String customerName) {
        javafx.scene.Node printNode = createCreditNoteContent(sr, customerName);
        printVisualNode(printNode, "Credit Note");
    }

    @SuppressWarnings("unchecked")
    public static javafx.scene.Node createCreditNoteContent(com.saitech.pos.model.SaleReturn sr, String customerName) {
        CompanySettings cs = getCompanySettings();

        javafx.scene.layout.VBox content = new javafx.scene.layout.VBox(10);
        content.setStyle("-fx-background-color: white; -fx-padding: 30; -fx-font-family: 'Arial';");
        content.setPrefWidth(700);

        // --- Same Clean Header as Invoice ---
        javafx.scene.control.Label title = new javafx.scene.control.Label(cs.getPharmacyName());
        title.setStyle("-fx-font-size: 24px; -fx-font-weight: bold; -fx-text-fill: #2c3e50;");
        title.setAlignment(javafx.geometry.Pos.CENTER);
        title.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.control.Label address = new javafx.scene.control.Label(cs.getFullAddress());
        address.setStyle("-fx-font-size: 12px;");
        address.setAlignment(javafx.geometry.Pos.CENTER);
        address.setMaxWidth(Double.MAX_VALUE);

        String contactLine = "";
        if (cs.getPhone() != null) contactLine += "Tel: " + cs.getPhone();
        if (cs.getEmail() != null) contactLine += " | Email: " + cs.getEmail();
        javafx.scene.control.Label contact = new javafx.scene.control.Label(contactLine);
        contact.setStyle("-fx-font-size: 11px;");
        contact.setAlignment(javafx.geometry.Pos.CENTER);
        contact.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.control.Label license = new javafx.scene.control.Label(cs.getRegulatoryLine() +
                (cs.getFssai() != null ? " | " + cs.getFssai() : ""));
        license.setStyle("-fx-font-size: 10px; -fx-text-fill: #7f8c8d;");
        license.setAlignment(javafx.geometry.Pos.CENTER);
        license.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.control.Separator sep1 = new javafx.scene.control.Separator();
        sep1.setStyle("-fx-background-color: #34495e; -fx-padding: 5 0;");

        javafx.scene.control.Label docType = new javafx.scene.control.Label("CREDIT NOTE / RETURN MEMO");
        docType.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #e74c3c;");
        docType.setAlignment(javafx.geometry.Pos.CENTER);
        docType.setMaxWidth(Double.MAX_VALUE);

        // Credit Note Info (Vertical Layout to prevent overlapping)
        javafx.scene.layout.VBox infoBox = new javafx.scene.layout.VBox(8);
        infoBox.setStyle("-fx-padding: 15 0;");

        addInfoLine(infoBox, "Return No:", sr.getReturnNo() != null ? sr.getReturnNo() : "N/A");
        addInfoLine(infoBox, "Original Invoice:", sr.getSalesInvoiceNo() != null ? sr.getSalesInvoiceNo() : "N/A");
        addInfoLine(infoBox, "Date:", sr.getReturnDate() != null ? sr.getReturnDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy hh:mm a")) : "N/A");
        addInfoLine(infoBox, "Patient / Customer:", customerName != null ? customerName : "Walk-in Patient");
        
        if (sr.getReason() != null && !sr.getReason().isEmpty()) {
            addInfoLine(infoBox, "Reason for Return:", sr.getReason());
        }

        // Items Table
        javafx.scene.control.TableView<com.saitech.pos.model.SaleReturnItem> table = new javafx.scene.control.TableView<>();
        table.setStyle("-fx-font-size: 14px; -fx-selection-bar: #ecf0f1;");
        table.setPrefHeight(250);

        javafx.scene.control.TableColumn<com.saitech.pos.model.SaleReturnItem, String> nameCol = new javafx.scene.control.TableColumn<>("Item Name");
        nameCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("itemName"));
        nameCol.setPrefWidth(200);

        javafx.scene.control.TableColumn<com.saitech.pos.model.SaleReturnItem, String> batchCol = new javafx.scene.control.TableColumn<>("Batch");
        batchCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("batchNo"));
        batchCol.setPrefWidth(100);

        javafx.scene.control.TableColumn<com.saitech.pos.model.SaleReturnItem, Integer> qtyCol = new javafx.scene.control.TableColumn<>("Qty");
        qtyCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("quantity"));
        qtyCol.setPrefWidth(60);

        javafx.scene.control.TableColumn<com.saitech.pos.model.SaleReturnItem, BigDecimal> rateCol = new javafx.scene.control.TableColumn<>("Rate");
        rateCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("mrp"));
        rateCol.setPrefWidth(80);

        javafx.scene.control.TableColumn<com.saitech.pos.model.SaleReturnItem, BigDecimal> amtCol = new javafx.scene.control.TableColumn<>("Amount");
        amtCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("netAmount"));
        amtCol.setPrefWidth(100);

        table.getColumns().addAll(nameCol, batchCol, qtyCol, rateCol, amtCol);
        if (sr.getItems() != null) {
            table.getItems().addAll(sr.getItems());
        }

        // Totals Box
        javafx.scene.layout.VBox totalsBox = new javafx.scene.layout.VBox(10);
        totalsBox.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);
        totalsBox.setStyle("-fx-padding: 20 0;");
        
        // Changed Rupee symbol to Rs. to prevent Box rendering issues on certain un-mapped system fonts
        javafx.scene.control.Label grandTotalLabel = new javafx.scene.control.Label(String.format("TOTAL CREDITED: Rs. %.2f", sr.getNetAmount()));
        grandTotalLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: #e74c3c;");
        totalsBox.getChildren().addAll(grandTotalLabel);

        content.getChildren().addAll(
                title, address, contact, license, sep1,
                docType,
                infoBox,
                table,
                totalsBox
        );

        // Footer
        javafx.scene.control.Label noticeLabel = new javafx.scene.control.Label("*** THIS IS NOT A CASH REFUND ***\nKeep this note safe for future purchases");
        noticeLabel.setStyle("-fx-font-size: 12px; -fx-text-fill: #e74c3c; -fx-font-weight: bold; -fx-alignment: center;");
        
        javafx.scene.layout.VBox footerBox = new javafx.scene.layout.VBox(5, new javafx.scene.control.Separator(), noticeLabel);
        footerBox.setAlignment(javafx.geometry.Pos.CENTER);
        
        if (cs.getReceiptFooter() != null) {
            javafx.scene.control.Label footer = new javafx.scene.control.Label(cs.getReceiptFooter());
            footer.setStyle("-fx-font-size: 14px; -fx-text-fill: #7f8c8d;");
            footerBox.getChildren().add(footer);
        }

        content.getChildren().add(footerBox);

        return content;
    }

    public static void printPurchaseInvoice(PurchaseInvoice invoice) {
        javafx.scene.Node printNode = createPurchaseInvoiceContent(invoice);
        printVisualNode(printNode, "Purchase Invoice");
    }


    @SuppressWarnings("unchecked")
    public static javafx.scene.Node createPurchaseInvoiceContent(PurchaseInvoice invoice) {
        CompanySettings cs = getCompanySettings();
        javafx.scene.layout.VBox content = new javafx.scene.layout.VBox(10);
        content.setStyle("-fx-background-color: white; -fx-padding: 30; -fx-font-family: 'Arial';");
        content.setPrefWidth(700);

        javafx.scene.control.Label title = new javafx.scene.control.Label(cs.getPharmacyName());
        title.setStyle("-fx-font-size: 22px; -fx-font-weight: bold;");
        title.setAlignment(javafx.geometry.Pos.CENTER);
        title.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.control.Label docType = new javafx.scene.control.Label("PURCHASE INVOICE RECORD");
        docType.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #2980b9;");
        docType.setAlignment(javafx.geometry.Pos.CENTER);
        docType.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(20);
        grid.setVgap(5);
        addGridText(grid, 0, 0, "Invoice No:", invoice.getInvoiceNo());
        addGridText(grid, 1, 0, "Date:", invoice.getInvoiceDate().toString());
        addGridText(grid, 0, 1, "Vendor:", invoice.getVendorName());

        javafx.scene.control.TableView<PurchaseItem> table = new javafx.scene.control.TableView<>();
        table.setPrefHeight(300);
        
        javafx.scene.control.TableColumn<PurchaseItem, String> nameCol = new javafx.scene.control.TableColumn<>("Item");
        nameCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("itemName"));
        nameCol.setPrefWidth(250);

        javafx.scene.control.TableColumn<PurchaseItem, String> batchCol = new javafx.scene.control.TableColumn<>("Batch");
        batchCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("batchNo"));
        batchCol.setPrefWidth(100);

        javafx.scene.control.TableColumn<PurchaseItem, Integer> qtyCol = new javafx.scene.control.TableColumn<>("Qty");
        qtyCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("quantity"));
        qtyCol.setPrefWidth(60);

        javafx.scene.control.TableColumn<PurchaseItem, BigDecimal> rateCol = new javafx.scene.control.TableColumn<>("Rate");
        rateCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("purchaseRate"));
        rateCol.setPrefWidth(100);

        javafx.scene.control.TableColumn<PurchaseItem, BigDecimal> amtCol = new javafx.scene.control.TableColumn<>("Amount");
        amtCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("netAmount"));
        amtCol.setPrefWidth(100);

        table.getColumns().addAll(nameCol, batchCol, qtyCol, rateCol, amtCol);
        if (invoice.getItems() != null) table.getItems().addAll(invoice.getItems());

        javafx.scene.control.Label totalLbl = new javafx.scene.control.Label(String.format("NET AMOUNT: Rs. %.2f", invoice.getNetAmount()));
        totalLbl.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        content.getChildren().addAll(title, docType, new javafx.scene.control.Separator(), grid, table, totalLbl);
        return content;
    }

    public static void printPurchaseReturn(PurchaseReturn returnNote) {
        javafx.scene.Node printNode = createPurchaseReturnContent(returnNote);
        printVisualNode(printNode, "Purchase Return");
    }

    @SuppressWarnings("unchecked")
    public static javafx.scene.Node createPurchaseReturnContent(PurchaseReturn sr) {
        CompanySettings cs = getCompanySettings();
        javafx.scene.layout.VBox content = new javafx.scene.layout.VBox(10);
        content.setStyle("-fx-background-color: white; -fx-padding: 30; -fx-font-family: 'Arial';");
        content.setPrefWidth(700);

        javafx.scene.control.Label title = new javafx.scene.control.Label(cs.getPharmacyName());
        title.setStyle("-fx-font-size: 22px; -fx-font-weight: bold;");
        title.setAlignment(javafx.geometry.Pos.CENTER);
        title.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.control.Label docType = new javafx.scene.control.Label("PURCHASE RETURN / DEBIT NOTE");
        docType.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #e67e22;");
        docType.setAlignment(javafx.geometry.Pos.CENTER);
        docType.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(20);
        grid.setVgap(5);
        addGridText(grid, 0, 0, "Return No:", sr.getReturnNo());
        addGridText(grid, 1, 0, "Ref Purchase ID:", String.valueOf(sr.getPurchaseId()));
        addGridText(grid, 0, 1, "Vendor:", sr.getVendorName());
        addGridText(grid, 1, 1, "Date:", sr.getReturnDate().toString());

        javafx.scene.control.TableView<PurchaseReturnItem> table = new javafx.scene.control.TableView<>();
        table.setPrefHeight(300);
        
        javafx.scene.control.TableColumn<PurchaseReturnItem, String> nameCol = new javafx.scene.control.TableColumn<>("Item");
        nameCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("itemName"));
        nameCol.setPrefWidth(250);

        javafx.scene.control.TableColumn<PurchaseReturnItem, String> batchCol = new javafx.scene.control.TableColumn<>("Batch");
        batchCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("batchNo"));
        batchCol.setPrefWidth(100);

        javafx.scene.control.TableColumn<PurchaseReturnItem, Integer> qtyCol = new javafx.scene.control.TableColumn<>("Qty");
        qtyCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("quantity"));
        qtyCol.setPrefWidth(60);

        javafx.scene.control.TableColumn<PurchaseReturnItem, BigDecimal> amtCol = new javafx.scene.control.TableColumn<>("Amount");
        amtCol.setCellValueFactory(new javafx.scene.control.cell.PropertyValueFactory<>("netAmount"));
        amtCol.setPrefWidth(100);

        table.getColumns().addAll(nameCol, batchCol, qtyCol, amtCol);
        if (sr.getItems() != null) table.getItems().addAll(sr.getItems());

        javafx.scene.control.Label totalLbl = new javafx.scene.control.Label(String.format("TOTAL RETURN AMOUNT: Rs. %.2f", sr.getNetAmount()));
        totalLbl.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #c0392b;");

        content.getChildren().addAll(title, docType, new javafx.scene.control.Separator(), grid, table, totalLbl);
        return content;
    }

    /**
     * Internal helper to print a visual node respecting silent mode settings
     */
    private static void printVisualNode(javafx.scene.Node node, String jobName) {
        CompanySettings cs = getCompanySettings();
        Printer printer = findPrinterByName(cs.getDefaultPrinterName());
        
        if (printer == null) {
            logger.error("No printer found on the system for " + jobName);
            return;
        }

        PrinterJob job = PrinterJob.createPrinterJob(printer);
        if (job != null) {
            boolean proceed = true;
            if (!cs.isSilentPrint()) {
                proceed = job.showPrintDialog(null);
            }

            if (proceed) {
                boolean success = job.printPage(node);
                if (success) {
                    job.endJob();
                    logger.info(jobName + " print job completed successfully.");
                } else {
                    logger.error("Failed to print " + jobName);
                }
            } else {
                logger.debug(jobName + " print job cancelled.");
            }
        }
    }

    private static void addInfoLine(javafx.scene.layout.VBox box, String labelText, String valueText) {
        javafx.scene.layout.HBox line = new javafx.scene.layout.HBox(10);
        javafx.scene.control.Label label = new javafx.scene.control.Label(labelText);
        label.setStyle("-fx-font-size: 14px; -fx-text-fill: #7f8c8d; -fx-font-weight: bold;");
        label.setMinWidth(150);
        
        javafx.scene.control.Label value = new javafx.scene.control.Label(valueText);
        value.setStyle("-fx-font-size: 14px; -fx-text-fill: #2c3e50; -fx-font-weight: bold;");
        value.setWrapText(true);
        
        line.getChildren().addAll(label, value);
        box.getChildren().add(line);
    }
}