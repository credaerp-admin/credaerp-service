package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.DeliveryChallan;
import com.saitech.pos.model.DeliveryChallanItem;

import javafx.scene.Node;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Print layout for Delivery Challan documents (Phase 6).
 *
 * <p>Generates a non-fiscal dispatch document showing:
 * <ul>
 *   <li>Company header + challan number, date, type</li>
 *   <li>Party/customer details and ship-to address</li>
 *   <li>Transport information (transporter, vehicle, LR no)</li>
 *   <li>Items table with qty, unit, rate, amount columns</li>
 *   <li>Totals + "NOT A TAX INVOICE" footer disclaimer</li>
 * </ul>
 */
public final class DeliveryChallanPrintLayout {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy");

    private DeliveryChallanPrintLayout() { }

    // ── Document builder ───────────────────────────────────────────────────

    public static TransactionPrintDocument document(DeliveryChallan dc, CompanySettings cs) {
        // Info fields (header section)
        List<TransactionPrintDocument.InfoField> info = new ArrayList<>();
        info.add(field("Challan No",   dc.getChallanNo()));
        info.add(field("Date",         dc.getChallanDate() != null ? dc.getChallanDate().format(DATE_FMT) : "-"));
        info.add(field("Type",         humanType(dc.getChallanType())));
        info.add(field("Status",       dc.getStatus() != null ? dc.getStatus() : "DRAFT"));
        info.add(field("Party",        PrintDesignSupport.safe(dc.getCustomerName(), "Walk-in")));
        if (dc.getShipToAddress() != null && !dc.getShipToAddress().isBlank()) {
            info.add(field("Ship To",  dc.getShipToAddress()));
        }
        if (dc.getCustomerGstin() != null && !dc.getCustomerGstin().isBlank()) {
            info.add(field("GSTIN",    dc.getCustomerGstin()));
        }
        if (dc.getTransporterName() != null && !dc.getTransporterName().isBlank()) {
            info.add(field("Transporter", dc.getTransporterName()));
        }
        if (dc.getVehicleNo() != null && !dc.getVehicleNo().isBlank()) {
            info.add(field("Vehicle No",  dc.getVehicleNo()));
        }
        if (dc.getLrNo() != null && !dc.getLrNo().isBlank()) {
            info.add(field("LR No",   dc.getLrNo()));
        }

        // Columns
        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column("Sr.",            28,  false),
                new TransactionPrintDocument.Column("Item / Variant", 200, false),
                new TransactionPrintDocument.Column("HSN",            60,  false),
                new TransactionPrintDocument.Column("Qty",            55,  true),
                new TransactionPrintDocument.Column("Unit",           50,  false),
                new TransactionPrintDocument.Column("Rate",           70,  true),
                new TransactionPrintDocument.Column("Amount",         80,  true)
        );

        // Rows
        List<List<String>> rows = new ArrayList<>();
        int sr = 1;
        if (dc.getItems() != null) {
            for (DeliveryChallanItem item : dc.getItems()) {
                String itemLabel = PrintDesignSupport.safe(item.getItemName(), "Item");
                if (item.getVariantName() != null && !item.getVariantName().isBlank()) {
                    itemLabel += " [" + item.getVariantName() + "]";
                }
                rows.add(List.of(
                        String.valueOf(sr++),
                        itemLabel,
                        PrintDesignSupport.safe(item.getHsnCode(), "-"),
                        item.getQty()    != null ? item.getQty().setScale(2, RoundingMode.HALF_UP).toPlainString()  : "0",
                        PrintDesignSupport.safe(item.getUnitCode(), "PCS"),
                        item.getRate()   != null ? item.getRate().setScale(2, RoundingMode.HALF_UP).toPlainString() : "0.00",
                        item.getAmount() != null ? item.getAmount().setScale(2, RoundingMode.HALF_UP).toPlainString() : "0.00"
                ));
            }
        }

        // Totals
        List<TransactionPrintDocument.TotalLine> totals = new ArrayList<>();
        if (dc.getTotalQty() != null && dc.getTotalQty().compareTo(BigDecimal.ZERO) > 0) {
            totals.add(new TransactionPrintDocument.TotalLine(
                    "Total Qty", dc.getTotalQty().setScale(2, RoundingMode.HALF_UP)));
        }

        // Notes
        List<String> notes = new ArrayList<>();
        notes.add("** NOT A TAX INVOICE — DELIVERY CHALLAN ONLY **");
        notes.add("Goods dispatched for approval/return. GST will be charged on the final invoice.");
        if (dc.getNotes() != null && !dc.getNotes().isBlank()) {
            notes.add("Note: " + dc.getNotes());
        }

        return new TransactionPrintDocument(
                "DELIVERY CHALLAN",
                PrintDesignSupport.accentInfo(),
                info,
                "Dispatched Items",
                columns,
                rows,
                totals,
                "Total Value",
                dc.getTotalValue() != null ? dc.getTotalValue() : BigDecimal.ZERO,
                "Important",
                "This is a non-fiscal delivery document. No GST is levied on this challan.",
                "Remarks",
                notes,
                null
        );
    }

    public static List<Node> buildPages(DeliveryChallan dc, CompanySettings cs) {
        return TransactionPrintLayout.buildPages(document(dc, cs), cs);
    }

    public static Node build(DeliveryChallan dc, CompanySettings cs) {
        return TransactionPrintLayout.buildPreview(document(dc, cs), cs);
    }

    /**
     * Convenience: delegates to {@link com.saitech.pos.util.PrinterUtil#printDeliveryChallan}.
     */
    public static void print(DeliveryChallan dc) {
        com.saitech.pos.util.PrinterUtil.printDeliveryChallan(dc);
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private static TransactionPrintDocument.InfoField field(String label, String value) {
        return new TransactionPrintDocument.InfoField(label, value != null ? value : "-");
    }

    private static String humanType(String type) {
        if (type == null) return "Delivery";
        return switch (type) {
            case "APPROVAL"  -> "For Approval";
            case "RETURN"    -> "Return";
            case "JOB_WORK"  -> "Job Work";
            default          -> type;
        };
    }
}
