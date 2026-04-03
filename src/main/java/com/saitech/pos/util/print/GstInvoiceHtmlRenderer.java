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
                    body { font-family: Arial, sans-serif; margin: 0; padding: 24px; color: #1e293b; background: #f8fafc; }
                    .invoice { max-width: 960px; margin: 0 auto; background: #fff; border: 1px solid #e2e8f0; border-radius: 14px; padding: 24px; }
                    .thermal .invoice { max-width: 78mm; padding: 12px; border-radius: 8px; }
                    .header, .meta-grid, .summary-grid, .footer-grid { display: grid; gap: 16px; }
                    .header { grid-template-columns: 1.7fr 1fr; align-items: start; }
                    .meta-grid, .summary-grid, .footer-grid { grid-template-columns: repeat(2, 1fr); }
                    .thermal .header, .thermal .meta-grid, .thermal .summary-grid, .thermal .footer-grid { grid-template-columns: 1fr; }
                    .section { border: 1px solid #e2e8f0; border-radius: 12px; padding: 14px 16px; background: #fff; }
                    .section h3 { margin: 0 0 10px; font-size: 14px; color: #0f766e; }
                    .pharmacy { font-size: 28px; font-weight: 700; }
                    .thermal .pharmacy { font-size: 18px; }
                    .muted { color: #64748b; font-size: 12px; line-height: 1.5; }
                    .chip { display: inline-block; padding: 8px 14px; border-radius: 999px; background: #0f766e; color: white; font-size: 11px; font-weight: 700; }
                    table { width: 100%; border-collapse: collapse; font-size: 12px; }
                    .thermal table { font-size: 10px; }
                    th, td { border: 1px solid #e2e8f0; padding: 8px; vertical-align: top; text-align: left; }
                    th { background: #f8fafc; }
                    td.num, th.num { text-align: right; }
                    .kv { margin-bottom: 8px; }
                    .kv strong { display: block; color: #64748b; font-size: 11px; margin-bottom: 2px; }
                    .total-row { display: flex; justify-content: space-between; gap: 16px; margin-bottom: 8px; }
                    .grand { font-size: 20px; font-weight: 700; color: #0f766e; }
                    .formula { margin-bottom: 8px; font-size: 12px; }
                    @page { size: A4; margin: 10mm; }
                </style>
            </head>
            <body class="{{layout_class}}">
                <div class="invoice">
                    <div class="section">
                        <div class="header">
                            <div>
                                <div class="pharmacy">{{pharmacy_name}}</div>
                                <div class="muted">{{pharmacy_address}}</div>
                                <div class="muted">Phone: {{pharmacy_phone}} | Email: {{pharmacy_email}}</div>
                                <div class="muted">GSTIN: {{pharmacy_gstin}}</div>
                                <div class="muted">Drug Licences: {{drug_licenses}}</div>
                            </div>
                            <div style="text-align:right;">
                                <div class="chip">{{document_title}}</div>
                            </div>
                        </div>
                    </div>
                    <div class="meta-grid" style="margin-top:16px;">
                        <div class="section">
                            <h3>Customer Details</h3>
                            {{customer_html}}
                        </div>
                        <div class="section">
                            <h3>Invoice Metadata</h3>
                            {{metadata_html}}
                        </div>
                    </div>
                    <div class="section" style="margin-top:16px;">
                        <h3>Item Table</h3>
                        <table>
                            <thead>
                                <tr>
                                <th>Sr</th>
                                <th>Description</th>
                                <th>HSN</th>
                                <th>Mfg</th>
                                <th class="num">Qty</th>
                                <th>Unit</th>
                                <th>Batch</th>
                                <th>Expdt</th>
                                <th class="num">MRP</th>
                                <th class="num">Disc %</th>
                                <th class="num">CGST %</th>
                                <th class="num">SGST %</th>
                                <th class="num">Amount</th>
                                </tr>
                            </thead>
                            <tbody>{{item_rows}}</tbody>
                        </table>
                    </div>
                    <div class="summary-grid" style="margin-top:16px;">
                        <div class="section">
                            <h3>Calculation Engine</h3>
                            <div class="formula">Item Total = MRP × Qty</div>
                            <div class="formula">Taxable Value = Item Total - Discount</div>
                            <div class="formula">CGST = Taxable Value × (rate/2)</div>
                            <div class="formula">SGST = Taxable Value × (rate/2)</div>
                            <div class="formula">Final Amount = Taxable Value + CGST + SGST</div>
                        </div>
                        <div class="section">
                            <h3>Summary Section</h3>
                            {{summary_html}}
                        </div>
                    </div>
                    <div class="footer-grid" style="margin-top:16px;">
                        <div class="section">
                            <h3>Footer</h3>
                            <div class="kv"><strong>Amount In Words</strong>{{amount_in_words}}</div>
                            <div class="kv"><strong>Terms &amp; Conditions</strong>{{terms_conditions}}</div>
                            <div class="kv"><strong>Return Policy</strong>{{return_policy}}</div>
                        </div>
                        <div class="section">
                            <h3>Signature</h3>
                            <div style="height:56px;"></div>
                            <div><strong>{{signature_value}}</strong></div>
                            <div class="muted">{{signature_label}}</div>
                        </div>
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
                .replace("{{item_rows}}", itemRows(safeDocument))
                .replace("{{summary_html}}", summaryHtml(safeDocument))
                .replace("{{amount_in_words}}", GstInvoiceSupport.html(safeDocument.summary().amountInWords()))
                .replace("{{terms_conditions}}", GstInvoiceSupport.html(safeDocument.footer().termsAndConditions()))
                .replace("{{return_policy}}", GstInvoiceSupport.html(safeDocument.footer().returnPolicy()))
                .replace("{{signature_label}}", GstInvoiceSupport.html(safeDocument.footer().signatureLabel()))
                .replace("{{signature_value}}", GstInvoiceSupport.html(safeDocument.footer().signatureValue()));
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
                + kv("Doctor", document.customer().doctorName());
    }

    private static String metadataHtml(GstInvoiceDocument document) {
        return kv("Invoice No", document.metadata().invoiceNumber())
                + kv("Issued At", document.metadata().issuedAt())
                + kv("Cashier", document.metadata().cashierName())
                + kv("Reference ID", document.metadata().referenceId());
    }

    private static String itemRows(GstInvoiceDocument document) {
        StringBuilder rows = new StringBuilder();
        for (GstInvoiceDocument.ItemLine item : document.items()) {
            rows.append("<tr>")
                    .append(cell(String.valueOf(item.serialNo()), false))
                    .append(cell(item.itemName(), false))
                    .append(cell(item.hsnCode(), false))
                    .append(cell(item.manufacturerName(), false))
                    .append(cell(item.quantityText(), true))
                    .append(cell(shortUnit(item.unitText()), false))
                    .append(cell(item.batchNumber(), false))
                    .append(cell(item.expiryDate(), false))
                    .append(cellHtml(GstInvoiceSupport.currencyHtml(item.mrp()), true))
                    .append(cell(percentText(item.discountDisplay()), true))
                    .append(cell(percentText(item.cgstRate()), true))
                    .append(cell(percentText(item.sgstRate()), true))
                    .append(cellHtml(GstInvoiceSupport.currencyHtml(item.finalAmount()), true))
                    .append("</tr>");
        }
        if (rows.isEmpty()) {
            rows.append("<tr><td colspan=\"13\">No billed items available.</td></tr>");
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
