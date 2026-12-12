package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;

final class GstInvoiceHtmlRenderer {
    private static final String TEMPLATE_PATH = "/templates/gst_invoice_template.html";

    private GstInvoiceHtmlRenderer() {
    }

    static String render(GstInvoiceDocument document, CompanySettings settings) {
        GstInvoiceDocument doc = document != null ? document : GstInvoiceDocumentFactory.from(null, settings);
        String template = loadTemplate();
        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        boolean smartRetail = doc.isSmartRetail();
        String rateLabel = "WHOLESALE".equalsIgnoreCase(doc.salesChannel()) ? "Wholesale Rate" : "Sale Price";

        // ── table header ──────────────────────────────────────────────────────
        String tableHeader;
        if (isPharmacy) {
            tableHeader = "<thead><tr>"
                    + "<th style=\"width:3%\">Sr.</th>"
                    + "<th style=\"width:22%\">Item Name</th>"
                    + "<th style=\"width:7%\">Manuf.</th>"
                    + "<th style=\"width:8%\">Packing</th>"
                    + "<th style=\"width:8%\">Batch</th>"
                    + "<th style=\"width:6%\">Exp</th>"
                    + "<th class=\"num\" style=\"width:8%\">MRP</th>"
                    + "<th class=\"num\" style=\"width:5%\">QTY.</th>"
                    + "<th class=\"num\" style=\"width:6%\">Disc.</th>"
                    + "<th class=\"num\" style=\"width:8%\">D.Price</th>"
                    + "<th class=\"num\" style=\"width:5%\">GST%</th>"
                    + "<th class=\"num\" style=\"width:9%\">Amount</th>"
                    + "</tr></thead>";
        } else if (smartRetail) {
            tableHeader = "<thead><tr>"
                    + "<th style=\"width:4%\">Sr.</th>"
                    + "<th style=\"width:36%\">Item / Variant</th>"
                    + "<th style=\"width:14%\">SKU</th>"
                    + "<th class=\"num\" style=\"width:8%\">QTY.</th>"
                    + "<th class=\"num\" style=\"width:11%\">" + rateLabel + "</th>"
                    + "<th class=\"num\" style=\"width:7%\">Disc.</th>"
                    + "<th class=\"num\" style=\"width:8%\">GST%</th>"
                    + "<th class=\"num\" style=\"width:12%\">Amount</th>"
                    + "</tr></thead>";
        } else {
            tableHeader = "<thead><tr>"
                    + "<th style=\"width:4%\">Sr.</th>"
                    + "<th style=\"width:35%\">Item Name</th>"
                    + "<th style=\"width:8%\">HSN</th>"
                    + "<th class=\"num\" style=\"width:7%\">QTY.</th>"
                    + "<th style=\"width:8%\">Pack Size</th>"
                    + "<th class=\"num\" style=\"width:9%\">Sale Price</th>"
                    + "<th class=\"num\" style=\"width:6%\">Disc.</th>"
                    + "<th class=\"num\" style=\"width:9%\">D.Price</th>"
                    + "<th class=\"num\" style=\"width:6%\">GST%</th>"
                    + "<th class=\"num\" style=\"width:9%\">Amount</th>"
                    + "</tr></thead>";
        }

        // ── phone / email display ─────────────────────────────────────────────
        String phone = doc.header().phone();
        String email = doc.header().email();
        String contactLine = "";
        if (!"-".equals(phone)) contactLine += "Phone: " + phone;
        if (!"-".equals(email)) contactLine += (contactLine.isEmpty() ? "" : " &nbsp;|&nbsp; ") + "Email: " + email;

        // ── net payable display ───────────────────────────────────────────────
        String netPayable = "Rs.&nbsp;" + GstInvoiceSupport.currencyHtml(doc.summary().grandTotal());

        return template
                .replace("{{layout_class}}", isThermal(settings) ? "thermal" : "a4")
                .replace("{{document_title}}", GstInvoiceSupport.html(doc.title()))
                .replace("{{pharmacy_name}}", GstInvoiceSupport.html(doc.header().pharmacyName()))
                .replace("{{pharmacy_address}}", GstInvoiceSupport.html(doc.header().address()))
                .replace("{{pharmacy_phone}}", contactLine)
                .replace("{{pharmacy_email}}", "")
                .replace("{{pharmacy_gstin}}", GstInvoiceSupport.html(doc.header().gstin()))
                .replace("{{drug_licenses}}", GstInvoiceSupport.html(joinLicenses(doc)))
                .replace("{{license_bar_html}}", licenseBarHtml(doc, settings))
                .replace("{{customer_html}}", customerHtml(doc))
                .replace("{{metadata_html}}", metadataHtml(doc))
                .replace("{{qr_block}}", qrBlockHtml(doc))
                .replace("{{table_header}}", tableHeader)
        .replace("{{item_rows}}", itemRows(doc))
                .replace("{{summary_html}}", summaryHtml(doc))
                .replace("{{net_payable_html}}", netPayable)
                .replace("{{amount_in_words}}", GstInvoiceSupport.html(doc.summary().amountInWords()))
                .replace("{{terms_conditions}}", GstInvoiceSupport.html(doc.footer().termsAndConditions()))
                .replace("{{return_policy}}", GstInvoiceSupport.html(doc.footer().returnPolicy()))
                .replace("{{signature_label}}", GstInvoiceSupport.html(doc.footer().signatureLabel()))
                .replace("{{signature_value}}", GstInvoiceSupport.html(doc.footer().signatureValue()))
                .replace("Powered by CredaERP", GstInvoiceSupport.html(com.saitech.pos.util.FeatureFlags.getBrandName()))
                .replace("{{einvoice_html}}", eInvoiceHtml(doc));
    }

    // ── Header / QR ──────────────────────────────────────────────────────────

    private static String qrBlockHtml(GstInvoiceDocument doc) {
        if (doc.eInvoice() == null || !doc.eInvoice().isPresent()) return "";
        String code = doc.eInvoice().signedQrCode();
        if (code == null || "-".equals(code)) return "";
        String base64 = com.saitech.pos.util.GstEInvoiceUtil.generateQrCodeBase64(code, 80, 80);
        if (base64 == null) return "";
        return "<div class=\"qr-block\"><img src=\"data:image/png;base64," + base64 + "\" alt=\"QR\"/></div>";
    }

    private static String eInvoiceHtml(GstInvoiceDocument doc) {
        if (doc.eInvoice() == null || !doc.eInvoice().isPresent()) return "";
        String irn = doc.eInvoice().irn();
        if (irn == null || "-".equals(irn)) return "";
        String ackPart = "";
        if (doc.eInvoice().ackNo() != null && !"-".equals(doc.eInvoice().ackNo())) {
            ackPart = " &nbsp;|&nbsp; <strong>Ack No:</strong> " + GstInvoiceSupport.html(doc.eInvoice().ackNo())
                    + " &nbsp;|&nbsp; <strong>Date:</strong> " + GstInvoiceSupport.html(doc.eInvoice().ackDate());
        }
        return "<div class=\"einvoice-row\"><div><strong>IRN:</strong> "
                + GstInvoiceSupport.html(irn) + ackPart + "</div><div></div></div>";
    }

    // ── License bar ──────────────────────────────────────────────────────────

    private static String licenseBarHtml(GstInvoiceDocument doc, CompanySettings settings) {
        StringBuilder sb = new StringBuilder("<div class=\"license-bar\">");
        String gstin = doc.header().gstin();
        if (!"-".equals(gstin)) sb.append("<span><strong>GSTIN:</strong> ").append(GstInvoiceSupport.html(gstin)).append("</span>");
        for (String lic : doc.header().drugLicenses()) {
            sb.append("<span><strong>DL:</strong> ").append(GstInvoiceSupport.html(lic)).append("</span>");
        }
        if (settings != null) {
            String fssai = settings.getEffectiveFssai();
            if (fssai != null && !fssai.isBlank()) {
                sb.append("<span><strong>FSSAI:</strong> ").append(GstInvoiceSupport.html(fssai)).append("</span>");
            }
            String pan = settings.getPanNo();
            if (pan != null && !pan.isBlank()) {
                sb.append("<span><strong>PAN:</strong> ").append(GstInvoiceSupport.html(pan)).append("</span>");
            }
            String udyam = settings.getUdyamNo();
            if (udyam != null && !udyam.isBlank()) {
                sb.append("<span><strong>Udyam:</strong> ").append(GstInvoiceSupport.html(udyam)).append("</span>");
            }
            String tradeLic = settings.getTradeLicenseNo();
            if (tradeLic != null && !tradeLic.isBlank()) {
                sb.append("<span><strong>Trade Lic:</strong> ").append(GstInvoiceSupport.html(tradeLic)).append("</span>");
            }
        }
        sb.append("</div>");
        return sb.toString();
    }

    // ── Customer (patient) row ────────────────────────────────────────────────

    private static String customerHtml(GstInvoiceDocument doc) {
        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        StringBuilder sb = new StringBuilder();
        sb.append(pf(isPharmacy ? "PATIENT NAME" : "CUSTOMER", doc.customer().name()));
        if (!"-".equals(doc.customer().mobile()))
            sb.append(pf("M", doc.customer().mobile()));
        if (isPharmacy && !"-".equals(doc.customer().doctorName()))
            sb.append(pf("REF. BY", doc.customer().doctorName()));
        if (!"-".equals(doc.customer().gstin()))
            sb.append(pf("GSTIN", doc.customer().gstin()));
        if (!"-".equals(doc.customer().placeOfSupply()))
            sb.append(pf("POS", doc.customer().placeOfSupply()));
        return sb.toString();
    }

    private static String pf(String label, String value) {
        return "<span class=\"pf\"><strong>" + GstInvoiceSupport.html(label) + "</strong>"
                + GstInvoiceSupport.html(value) + "</span>";
    }

    // ── Metadata (right of header) ────────────────────────────────────────────

    private static String metadataHtml(GstInvoiceDocument doc) {
        StringBuilder sb = new StringBuilder();
        sb.append(invField("Bill No", doc.metadata().invoiceNumber()));
        sb.append(invField("Payment", doc.metadata().paymentMode()));
        String status = doc.metadata().paymentStatus();
        if (status != null && !status.isBlank()) {
            sb.append(invField("Status", status.toUpperCase()));
        }
        if (doc.metadata().balanceDue().compareTo(BigDecimal.ZERO) > 0) {
            sb.append(invField("Balance Due", "Rs. " + GstInvoiceSupport.currency(doc.metadata().balanceDue())));
            if (!"-".equals(doc.metadata().creditDueDate())) {
                sb.append(invField("Due Date", doc.metadata().creditDueDate()));
            }
        }
        sb.append(invField("Bill Type", billType(doc.metadata().documentType())));
        sb.append(invField("Date", doc.metadata().issuedAt()));
        if (!"-".equals(doc.metadata().cashierName()))
            sb.append(invField("Cashier", doc.metadata().cashierName()));
        return sb.toString();
    }

    private static String billType(String documentType) {
        return switch (documentType == null ? "" : documentType.trim().toUpperCase()) {
            case "INV", "B2B", "B2C" -> "GST Invoice";
            case "CN", "CREDIT_NOTE" -> "Credit Note";
            case "DN", "DEBIT_NOTE" -> "Debit Note";
            default -> GstInvoiceSupport.safe(documentType, "GST Invoice");
        };
    }

    private static String invField(String label, String value) {
        return "<div class=\"inv-field\"><strong>" + GstInvoiceSupport.html(label) + ":</strong> "
                + GstInvoiceSupport.html(value) + "</div>";
    }

    // ── Item rows ─────────────────────────────────────────────────────────────

    private static String itemRows(GstInvoiceDocument doc) {
        StringBuilder rows = new StringBuilder();
        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        boolean smartRetail = doc.isSmartRetail();
        for (GstInvoiceDocument.ItemLine item : doc.items()) {
            // GST% = CGST + SGST (or IGST if interstate)
            BigDecimal gstRate = item.igstRate().compareTo(BigDecimal.ZERO) > 0
                    ? item.igstRate()
                    : item.cgstRate().add(item.sgstRate());
            String dPrice = computeDPrice(item);
            rows.append("<tr>");
            rows.append(cell(String.valueOf(item.serialNo()), false));

            if (isPharmacy) {
                rows.append(cell(item.itemName(), false));
                rows.append(cell(item.manufacturerName(), false));
                rows.append(cell(item.netContent(), false));
                rows.append(cell(item.batchNumber(), false));
                rows.append(cell(item.expiryDate(), false));
                rows.append(cellHtml(GstInvoiceSupport.currencyHtml(item.mrp()), true));
                rows.append(cell(item.quantityText(), true));
                rows.append(cell(discDisplay(item.discountDisplay()), true));
                rows.append(cell(dPrice, true));
                rows.append(cell(pct(gstRate), true));
                rows.append(cellHtml(GstInvoiceSupport.currencyHtml(item.finalAmount()), true));
            } else if (smartRetail) {
                rows.append(cell(item.itemName(), false));
                rows.append(cell(item.sku(), false));
                rows.append(cell(item.quantityText(), true));
                rows.append(cellHtml(GstInvoiceSupport.currencyHtml(item.mrp()), true));
                rows.append(cell(discDisplay(item.discountDisplay()), true));
                rows.append(cell(pct(gstRate), true));
                rows.append(cellHtml(GstInvoiceSupport.currencyHtml(item.finalAmount()), true));
            } else {
                rows.append(cell(item.itemName() + (item.netContent() != null && !item.netContent().equals("-")
                        ? " (" + item.netContent() + ")" : ""), false));
                rows.append(cell(item.hsnCode(), false));
                rows.append(cell(item.quantityText(), true));
                rows.append(cell(shortUnit(item.unitText()), false));
                rows.append(cellHtml(GstInvoiceSupport.currencyHtml(item.mrp()), true));
                rows.append(cell(discDisplay(item.discountDisplay()), true));
                rows.append(cell(dPrice, true));
                rows.append(cell(pct(gstRate), true));
                rows.append(cellHtml(GstInvoiceSupport.currencyHtml(item.finalAmount()), true));
            }
            rows.append("</tr>");
        }
        if (rows.isEmpty()) {
            int cols = isPharmacy ? 12 : smartRetail ? 8 : 10;
            rows.append("<tr><td colspan=\"").append(cols).append("\">No billed items available.</td></tr>");
        }
        return rows.toString();
    }

    // D.Price = MRP * (1 - disc%) — shows discounted rate per pack
    private static String computeDPrice(GstInvoiceDocument.ItemLine item) {
        try {
            BigDecimal mrp = item.mrp();
            String discStr = item.discountDisplay();
            if (discStr == null || discStr.equals("-") || discStr.equals("0") || discStr.equals("0.00")
                    || discStr.equals("0.00%") || discStr.equals("0%")) {
                return GstInvoiceSupport.currency(mrp);
            }
            String clean = discStr.replace("%", "").trim();
            BigDecimal discPct = new BigDecimal(clean);
            BigDecimal dPrice = mrp.multiply(BigDecimal.ONE.subtract(discPct.divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP)));
            return GstInvoiceSupport.currency(dPrice);
        } catch (Exception e) {
            return GstInvoiceSupport.currency(item.mrp());
        }
    }

    // ── Summary (middle footer panel) ─────────────────────────────────────────

    private static String summaryHtml(GstInvoiceDocument doc) {
        GstInvoiceDocument.SummarySection s = doc.summary();
        StringBuilder sb = new StringBuilder();
        sb.append(taxLine("CGST", GstInvoiceSupport.currencyHtml(s.cgstTotal())));
        sb.append(taxLine("SGST", GstInvoiceSupport.currencyHtml(s.sgstTotal())));
        if (s.igstTotal().compareTo(BigDecimal.ZERO) > 0)
            sb.append(taxLine("IGST", GstInvoiceSupport.currencyHtml(s.igstTotal())));
        sb.append(taxLine("Total GST", GstInvoiceSupport.currencyHtml(
                s.cgstTotal().add(s.sgstTotal()).add(s.igstTotal()))));
        sb.append("<hr style=\"border:none;border-top:1px solid #ccc;margin:4px 0;\"/>");
        sb.append(countLine("Total Item(s)", String.valueOf(s.totalItems())));
        sb.append(countLine(com.saitech.pos.util.FeatureFlags.isPharmacy() ? "Total MRP" : "Total Sale Value",
                GstInvoiceSupport.currencyHtml(s.totalMrpValue())));
        if (s.totalDiscount().compareTo(BigDecimal.ZERO) != 0)
            sb.append(countLine("Discount", GstInvoiceSupport.currencyHtml(s.totalDiscount())));
        sb.append(countLine("Round off", GstInvoiceSupport.currencyHtml(s.roundOff())));
        if (doc.metadata().balanceDue().compareTo(BigDecimal.ZERO) > 0) {
            sb.append("<hr style=\"border:none;border-top:1px solid #ccc;margin:4px 0;\"/>");
            sb.append(countLine("Paid Amount", GstInvoiceSupport.currencyHtml(doc.metadata().paidAmount())));
            sb.append(countLine("Balance Due", "<strong style=\"color:#c0392b;\">" + GstInvoiceSupport.currencyHtml(doc.metadata().balanceDue()) + "</strong>"));
        } else if ("Paid".equalsIgnoreCase(doc.metadata().paymentStatus()) && doc.metadata().paidAmount().compareTo(BigDecimal.ZERO) > 0) {
            sb.append("<hr style=\"border:none;border-top:1px solid #ccc;margin:4px 0;\"/>");
            sb.append(countLine("Payment Status", "<strong style=\"color:#27ae60;\">PAID IN FULL</strong>"));
        }
        return sb.toString();
    }

    private static String taxLine(String label, String valueHtml) {
        return "<div class=\"tax-line\"><span>" + GstInvoiceSupport.html(label) + "</span><strong>" + valueHtml + "</strong></div>";
    }

    private static String countLine(String label, String valueHtml) {
        return "<div class=\"count-line\"><span>" + GstInvoiceSupport.html(label) + "</span><span>" + valueHtml + "</span></div>";
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static String joinLicenses(GstInvoiceDocument doc) {
        return doc.header().drugLicenses().isEmpty() ? "-" : String.join(" | ", doc.header().drugLicenses());
    }

    private static boolean isThermal(CompanySettings settings) {
        String ps = settings != null ? settings.getPaperSize() : null;
        return ps != null && ps.toLowerCase().startsWith("thermal");
    }

    private static String cell(String value, boolean numeric) {
        return "<td" + (numeric ? " class=\"num\"" : "") + ">" + GstInvoiceSupport.html(value) + "</td>";
    }

    private static String cellHtml(String html, boolean numeric) {
        return "<td" + (numeric ? " class=\"num\"" : "") + ">" + html + "</td>";
    }

    private static String shortUnit(String unit) {
        String safe = GstInvoiceSupport.safe(unit, "Unit").toUpperCase();
        return safe.replace("STRIP + PCS", "STR+PCS").replace("STRIP", "STR")
                .replace("PIECES", "PCS").replace("PIECE", "PCS").replace("UNITS", "UNIT");
    }

    private static String pct(BigDecimal value) {
        return GstInvoiceSupport.amount(value).stripTrailingZeros().toPlainString() + "%";
    }

    private static String discDisplay(String raw) {
        if (raw == null || raw.equals("-")) return "0.00%";
        return raw.endsWith("%") ? raw : raw + "%";
    }

    private static String loadTemplate() {
        try (InputStream stream = GstInvoiceHtmlRenderer.class.getResourceAsStream(TEMPLATE_PATH)) {
            if (stream == null) return "<html><body>Template not found.</body></html>";
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return "<html><body>Template load error.</body></html>";
        }
    }
}
