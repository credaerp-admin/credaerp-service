package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

final class GstInvoiceHtmlRenderer {
    private static final String TEMPLATE_PATH = "/templates/gst_invoice_template.html";
    private static final String FALLBACK_TEMPLATE = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="UTF-8">
                <title>{{document_title}}</title>
                <style>
                    * { box-sizing: border-box; }
                    body {
                        margin: 0;
                        padding: 16px;
                        background: #f2f4f7;
                        color: #111;
                        font-family: "Courier New", monospace;
                    }
                    .invoice {
                        max-width: 900px;
                        margin: 0 auto;
                        background: #fff;
                        border: 1px solid #111;
                    }
                    .thermal .invoice {
                        max-width: 78mm;
                    }
                    .row {
                        display: grid;
                        border-top: 1px solid #111;
                    }
                    .row:first-child {
                        border-top: 0;
                    }
                    .title-row {
                        text-align: center;
                        font-family: Arial, sans-serif;
                        font-size: 13px;
                        font-weight: 700;
                        padding: 6px 8px;
                        letter-spacing: 0.04em;
                    }
                    .header-row {
                        grid-template-columns: 1fr 280px;
                    }
                    .party-row {
                        grid-template-columns: 1fr 280px;
                    }
                    .bottom-row {
                        grid-template-columns: 1fr 280px;
                    }
                    .thermal .header-row,
                    .thermal .party-row,
                    .thermal .bottom-row {
                        grid-template-columns: 1fr;
                    }
                    .cell {
                        padding: 6px 8px;
                        min-width: 0;
                    }
                    .cell.right-split {
                        border-left: 1px solid #111;
                    }
                    .pharmacy-name {
                        font-family: Arial, sans-serif;
                        font-size: 16px;
                        font-weight: 700;
                        text-transform: uppercase;
                        line-height: 1.2;
                        margin-bottom: 3px;
                    }
                    .muted {
                        font-size: 11px;
                        line-height: 1.35;
                    }
                    .kv {
                        display: grid;
                        grid-template-columns: 92px 1fr;
                        gap: 8px;
                        font-size: 11px;
                        line-height: 1.35;
                        margin-bottom: 2px;
                    }
                    .kv strong {
                        font-weight: 700;
                    }
                    table {
                        width: 100%;
                        border-collapse: collapse;
                        table-layout: fixed;
                        font-size: 10.5px;
                    }
                    thead th {
                        border-top: 1px solid #111;
                        border-bottom: 1px solid #111;
                        border-right: 1px solid #111;
                        padding: 5px 4px;
                        text-align: left;
                        font-weight: 700;
                    }
                    thead th:last-child {
                        border-right: 0;
                    }
                    tbody td {
                        border-top: 1px solid #111;
                        border-right: 1px solid #111;
                        padding: 4px 4px;
                        vertical-align: top;
                        word-break: break-word;
                    }
                    tbody td:last-child {
                        border-right: 0;
                    }
                    .num {
                        text-align: right;
                    }
                    .note-line {
                        font-size: 10.5px;
                        line-height: 1.35;
                        margin-bottom: 4px;
                    }
                    .summary-row {
                        display: grid;
                        grid-template-columns: 100px 1fr;
                        gap: 8px;
                        font-size: 11px;
                        margin-bottom: 3px;
                    }
                    .summary-row strong:last-child {
                        text-align: right;
                    }
                    .grand {
                        font-family: Arial, sans-serif;
                        font-size: 16px;
                        font-weight: 700;
                    }
                    .signature-row {
                        display: grid;
                        grid-template-columns: 1fr auto;
                        gap: 16px;
                        border-top: 1px solid #111;
                        padding: 8px;
                        font-size: 11px;
                    }
                    .signature-row .right {
                        text-align: right;
                    }
                    .einvoice-row {
                        grid-template-columns: 1fr 100px;
                        font-size: 10px;
                        background: #fafafa;
                    }
                    @page {
                        size: A4;
                        margin: 8mm;
                    }
                </style>
            </head>
            <body class="{{layout_class}}">
                <div class="invoice">
                    <div class="title-row">{{document_title}}</div>

                    <div class="row header-row">
                        <div class="cell">
                            <div class="pharmacy-name">{{pharmacy_name}}</div>
                            <div class="muted">{{pharmacy_address}}</div>
                            <div class="muted">Phone : {{pharmacy_phone}}</div>
                            <div class="muted">Email : {{pharmacy_email}}</div>
                            <div class="muted">GSTIN : {{pharmacy_gstin}}</div>
                            <div class="muted">DL No. : {{drug_licenses}}</div>
                        </div>
                        <div class="cell right-split">
                            {{metadata_html}}
                        </div>
                    </div>

                    <div class="row party-row">
                        <div class="cell">
                            {{customer_html}}
                        </div>
                        <div class="cell right-split">
                            <div class="kv"><strong>BILL TYPE</strong><span>GST INVOICE</span></div>
                        </div>
                    </div>

                    {{einvoice_html}}

                    <table>
                        {{table_header}}
                        <tbody>{{item_rows}}</tbody>
                    </table>

                    <div class="row bottom-row">
                        <div class="cell">
                            <div class="note-line"><strong>Amount in Words :</strong> {{amount_in_words}}</div>
                            <div class="note-line"><strong>Terms &amp; Conditions :</strong> {{terms_conditions}}</div>
                            <div class="note-line"><strong>Return Policy :</strong> {{return_policy}}</div>
                        </div>
                        <div class="cell right-split">
                            {{summary_html}}
                        </div>
                    </div>

                    <div class="signature-row">
                        <div>For : {{signature_value}}</div>
                        <div class="right">{{signature_label}}</div>
                    </div>
                </div>
            </body>
            </html>
            """;

    private GstInvoiceHtmlRenderer() {
    }

    static String render(GstInvoiceDocument document, CompanySettings settings) {
        GstInvoiceDocument safeDocument = document != null ? document : GstInvoiceDocumentFactory.from(null, settings);
        String template = loadTemplate();

        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        String tableHeader;
        if (isPharmacy) {
            tableHeader = "<thead>\n" +
                    "                <tr>\n" +
                    "                    <th style=\"width:3%\">#</th>\n" +
                    "                    <th style=\"width:20%\">DESCRIPTION</th>\n" +
                    "                    <th style=\"width:6%\">HSN</th>\n" +
                    "                    <th style=\"width:8%\">MFG</th>\n" +
                    "                    <th class=\"num\" style=\"width:5%\">QTY</th>\n" +
                    "                    <th style=\"width:6%\">PACK SIZE</th>\n" +
                    "                    <th style=\"width:8%\">BATCH</th>\n" +
                    "                    <th style=\"width:7%\">EXPDT</th>\n" +
                    "                    <th class=\"num\" style=\"width:7%\">MRP</th>\n" +
                    "                    <th class=\"num\" style=\"width:5%\">DISC%</th>\n" +
                    "                    <th class=\"num\" style=\"width:5%\">CGST%</th>\n" +
                    "                    <th class=\"num\" style=\"width:5%\">SGST%</th>\n" +
                    "                    <th class=\"num\" style=\"width:5%\">IGST%</th>\n" +
                    "                    <th class=\"num\" style=\"width:10%\">AMOUNT</th>\n" +
                    "                </tr>\n" +
                    "            </thead>";
        } else {
            tableHeader = "<thead>\n" +
                    "                <tr>\n" +
                    "                    <th style=\"width:4%\">#</th>\n" +
                    "                    <th style=\"width:34%\">DESCRIPTION</th>\n" +
                    "                    <th style=\"width:8%\">HSN</th>\n" +
                    "                    <th class=\"num\" style=\"width:6%\">QTY</th>\n" +
                    "                    <th style=\"width:6%\">PACK SIZE</th>\n" +
                    "                    <th class=\"num\" style=\"width:8%\">MRP</th>\n" +
                    "                    <th class=\"num\" style=\"width:6%\">DISC%</th>\n" +
                    "                    <th class=\"num\" style=\"width:6%\">CGST%</th>\n" +
                    "                    <th class=\"num\" style=\"width:6%\">SGST%</th>\n" +
                    "                    <th class=\"num\" style=\"width:6%\">IGST%</th>\n" +
                    "                    <th class=\"num\" style=\"width:10%\">AMOUNT</th>\n" +
                    "                </tr>\n" +
                    "            </thead>";
        }

        return template
                .replace("{{layout_class}}", isThermal(settings) ? "thermal" : "a4")
                .replace("{{document_title}}", GstInvoiceSupport.html(safeDocument.title()))
                .replace("{{pharmacy_name}}", GstInvoiceSupport.html(safeDocument.header().pharmacyName()))
                .replace("{{pharmacy_address}}", GstInvoiceSupport.html(safeDocument.header().address()))
                .replace("{{pharmacy_phone}}", GstInvoiceSupport.html(safeDocument.header().phone()))
                .replace("{{pharmacy_email}}", GstInvoiceSupport.html(safeDocument.header().email()))
                .replace("{{pharmacy_gstin}}", GstInvoiceSupport.html(safeDocument.header().gstin()))
                .replace("{{drug_licenses}}", GstInvoiceSupport.html(joinLicenses(safeDocument)))
                .replace("{{customer_html}}", customerHtml(safeDocument))
                .replace("{{metadata_html}}", metadataHtml(safeDocument))
                .replace("{{table_header}}", tableHeader)
                .replace("{{item_rows}}", itemRows(safeDocument))
                .replace("{{summary_html}}", summaryHtml(safeDocument))
                .replace("{{amount_in_words}}", GstInvoiceSupport.html(safeDocument.summary().amountInWords()))
                .replace("{{terms_conditions}}", GstInvoiceSupport.html(safeDocument.footer().termsAndConditions()))
                .replace("{{return_policy}}", GstInvoiceSupport.html(safeDocument.footer().returnPolicy()))
                .replace("{{signature_label}}", GstInvoiceSupport.html(safeDocument.footer().signatureLabel()))
                .replace("{{signature_value}}", GstInvoiceSupport.html(safeDocument.footer().signatureValue()))
                .replace("{{einvoice_html}}", eInvoiceHtml(safeDocument));
    }

    private static String eInvoiceHtml(GstInvoiceDocument document) {
        if (!document.eInvoice().isPresent()) {
            return "";
        }

        String qrImg = "";
        if (document.eInvoice().signedQrCode() != null && !"-".equals(document.eInvoice().signedQrCode())) {
            String base64 = com.saitech.pos.util.GstEInvoiceUtil.generateQrCodeBase64(document.eInvoice().signedQrCode(), 100, 100);
            if (base64 != null) {
                qrImg = "<img src=\"data:image/png;base64," + base64 + "\" style=\"width:80px;height:80px;\" alt=\"QR\" />";
            }
        }

        return "<div class=\"row einvoice-row\">"
                + "<div class=\"cell\">"
                + "<div class=\"muted\" style=\"word-break: break-all;\"><strong>IRN:</strong> " + GstInvoiceSupport.html(document.eInvoice().irn()) + "</div>"
                + (document.eInvoice().ackNo() != null && !"-".equals(document.eInvoice().ackNo())
                    ? ("<div class=\"muted\"><strong>Ack No:</strong> " + GstInvoiceSupport.html(document.eInvoice().ackNo()) + " | <strong>Date:</strong> " + GstInvoiceSupport.html(document.eInvoice().ackDate()) + "</div>")
                    : "")
                + "</div>"
                + "<div class=\"cell right-split\" style=\"text-align:center; padding: 2px;\">" + qrImg + "</div>"
                + "</div>";
    }

    private static boolean isThermal(CompanySettings settings) {
        String paperSize = settings != null ? settings.getPaperSize() : null;
        return paperSize != null && paperSize.toLowerCase().startsWith("thermal");
    }

    private static String customerHtml(GstInvoiceDocument document) {
        return kv("Name", document.customer().name())
                + kv("Address", document.customer().address())
                + kv("Mobile", document.customer().mobile())
                + kv("GSTIN", document.customer().gstin())
                + kv("Doctor", document.customer().doctorName())
                + kv("POS", document.customer().placeOfSupply());
    }

    private static String metadataHtml(GstInvoiceDocument document) {
        return kv("Invoice No", document.metadata().invoiceNumber())
                + kv("Issued At", document.metadata().issuedAt())
                + kv("Doc Type", document.metadata().documentType())
                + kv("Reverse Chg", document.metadata().reverseCharge())
                + kv("Cashier", document.metadata().cashierName())
                + kv("Reference ID", document.metadata().referenceId());
    }

    private static String itemRows(GstInvoiceDocument document) {
        StringBuilder rows = new StringBuilder();
        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        for (GstInvoiceDocument.ItemLine item : document.items()) {
            rows.append("<tr>")
                    .append(cell(String.valueOf(item.serialNo()), false))
                    .append(cell(item.itemName() + (item.netContent() != null && !item.netContent().equals("-") ? " (" + item.netContent() + ")" : ""), false))
                    .append(cell(item.hsnCode(), false));
            
            if (isPharmacy) {
                rows.append(cell(item.manufacturerName(), false));
            }
            
            rows.append(cell(item.quantityText(), true))
                    .append(cell(shortUnit(item.unitText()), false));
            
            if (isPharmacy) {
                rows.append(cell(item.batchNumber(), false))
                        .append(cell(item.expiryDate(), false));
            }
            
            rows.append(cellHtml(GstInvoiceSupport.currencyHtml(item.mrp()), true))
                    .append(cell(percentText(item.discountDisplay()), true))
                    .append(cell(percentText(item.cgstRate()), true))
                    .append(cell(percentText(item.sgstRate()), true))
                    .append(cell(percentText(item.igstRate()), true))
                    .append(cellHtml(GstInvoiceSupport.currencyHtml(item.finalAmount()), true))
                    .append("</tr>");
        }
        if (rows.isEmpty()) {
            rows.append("<tr><td colspan=\"").append(isPharmacy ? "14" : "11").append("\">No billed items available.</td></tr>");
        }
        return rows.toString();
    }

    private static String summaryHtml(GstInvoiceDocument document) {
        GstInvoiceDocument.SummarySection summary = document.summary();
        return total("NO OF ITEMS", String.valueOf(summary.totalItems()))
                + total("MRP VALUE", GstInvoiceSupport.currencyHtml(summary.totalMrpValue()))
                + total("DISCOUNT", GstInvoiceSupport.currencyHtml(summary.totalDiscount()))
                + total("TAXABLE", GstInvoiceSupport.currencyHtml(summary.taxableAmount()))
                + total("CGST", GstInvoiceSupport.currencyHtml(summary.cgstTotal()))
                + total("SGST", GstInvoiceSupport.currencyHtml(summary.sgstTotal()))
                + total("IGST", GstInvoiceSupport.currencyHtml(summary.igstTotal()))
                + total("ROUND OFF", GstInvoiceSupport.currencyHtml(summary.roundOff()))
                + "<div class=\"summary-row grand\"><strong>NET VALUE</strong><strong>" + GstInvoiceSupport.currencyHtml(summary.grandTotal()) + "</strong></div>";
    }

    private static String kv(String label, String value) {
        return "<div class=\"kv\"><strong>" + GstInvoiceSupport.html(label) + "</strong><span>" + GstInvoiceSupport.html(value) + "</span></div>";
    }

    private static String total(String label, String valueHtml) {
        return "<div class=\"summary-row\"><strong>" + GstInvoiceSupport.html(label) + "</strong><strong>" + valueHtml + "</strong></div>";
    }

    private static String cell(String value, boolean numeric) {
        return "<td" + (numeric ? " class=\"num\"" : "") + ">" + GstInvoiceSupport.html(value) + "</td>";
    }

    private static String cellHtml(String valueHtml, boolean numeric) {
        return "<td" + (numeric ? " class=\"num\"" : "") + ">" + valueHtml + "</td>";
    }

    private static String joinLicenses(GstInvoiceDocument document) {
        return document.header().drugLicenses().isEmpty()
                ? "-"
                : String.join(" | ", document.header().drugLicenses());
    }

    private static String shortUnit(String unit) {
        String safe = GstInvoiceSupport.safe(unit, "Unit").toUpperCase();
        return safe
                .replace("STRIP + PCS", "STR+PCS")
                .replace("STRIP", "STR")
                .replace("PIECES", "PCS")
                .replace("PIECE", "PCS")
                .replace("UNITS", "UNIT");
    }

    private static String percentText(String value) {
        String safe = GstInvoiceSupport.safe(value, "0");
        return safe.endsWith("%") ? safe.substring(0, safe.length() - 1) : safe;
    }

    private static String percentText(java.math.BigDecimal value) {
        return GstInvoiceSupport.amount(value).stripTrailingZeros().toPlainString();
    }

    private static String loadTemplate() {
        try (InputStream stream = GstInvoiceHtmlRenderer.class.getResourceAsStream(TEMPLATE_PATH)) {
            if (stream == null) {
                return FALLBACK_TEMPLATE;
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return FALLBACK_TEMPLATE;
        }
    }
}
