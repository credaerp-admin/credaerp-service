package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.SalePaymentUtil;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

final class GstInvoiceDocumentFactory {
    private GstInvoiceDocumentFactory() {
    }

    static GstInvoiceDocument from(SaleInvoice invoice, CompanySettings settings) {
        SaleInvoice safeInvoice = invoice != null ? invoice : new SaleInvoice();
        CompanySettings safeSettings = settings != null ? settings : new CompanySettings();

        List<String> drugLicenses = new ArrayList<>();
        if (safeSettings.getDlNo1() != null && !safeSettings.getDlNo1().isBlank()) {
            drugLicenses.add(safeSettings.getDlNo1().trim());
        }
        if (safeSettings.getDlNo2() != null && !safeSettings.getDlNo2().isBlank()) {
            drugLicenses.add(safeSettings.getDlNo2().trim());
        }
        if (drugLicenses.isEmpty() && safeSettings.getDrugLicenseNo() != null && !safeSettings.getDrugLicenseNo().isBlank()) {
            drugLicenses.add(safeSettings.getDrugLicenseNo().trim());
        }

        List<GstInvoiceDocument.ItemLine> lines = new ArrayList<>();
        BigDecimal totalMrpValue = BigDecimal.ZERO;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal taxableAmount = BigDecimal.ZERO;
        BigDecimal cgstTotal = BigDecimal.ZERO;
        BigDecimal sgstTotal = BigDecimal.ZERO;
        BigDecimal igstTotal = BigDecimal.ZERO;

        List<SaleItem> items = safeInvoice.getItems() != null ? safeInvoice.getItems() : List.of();
        for (int index = 0; index < items.size(); index++) {
            SaleItem item = items.get(index);
            BigDecimal chargeableQty = chargeableQuantity(item);
            BigDecimal itemTotal = GstInvoiceSupport.amount(item.getMrp()).multiply(chargeableQty).setScale(2, RoundingMode.HALF_UP);
            BigDecimal discountValue = resolveDiscount(item, itemTotal);
            BigDecimal taxableValue = resolveStoredAmount(item.getTaxableValue(),
                    resolveStoredAmount(item.getItemPrice(), itemTotal.subtract(discountValue))).setScale(2, RoundingMode.HALF_UP);
            BigDecimal cgstRate = BigDecimal.ZERO;
            BigDecimal sgstRate = BigDecimal.ZERO;
            BigDecimal igstRate = BigDecimal.ZERO;
            if (item.isInterstate()) {
                igstRate = GstInvoiceSupport.amount(item.getTaxPercent());
            } else {
                cgstRate = halfTaxRate(item.getTaxPercent());
                sgstRate = halfTaxRate(item.getTaxPercent());
            }
            // Fallback: taxPercent was 0 or not stored at billing time — back-derive the
            // effective GST rate from the stored CGST/SGST/IGST amounts so the % column
            // shows the correct value instead of 0%.
            if (cgstRate.compareTo(BigDecimal.ZERO) == 0
                    && igstRate.compareTo(BigDecimal.ZERO) == 0
                    && taxableValue.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal storedCgst = GstInvoiceSupport.amount(item.getCgstAmount());
                BigDecimal storedSgst = GstInvoiceSupport.amount(item.getSgstAmount());
                BigDecimal storedIgst = GstInvoiceSupport.amount(item.getIgstAmount());
                if (storedCgst.compareTo(BigDecimal.ZERO) > 0
                        || storedSgst.compareTo(BigDecimal.ZERO) > 0) {
                    cgstRate = storedCgst.multiply(new BigDecimal("100"))
                            .divide(taxableValue, 2, RoundingMode.HALF_UP);
                    sgstRate = storedSgst.multiply(new BigDecimal("100"))
                            .divide(taxableValue, 2, RoundingMode.HALF_UP);
                } else if (storedIgst.compareTo(BigDecimal.ZERO) > 0) {
                    igstRate = storedIgst.multiply(new BigDecimal("100"))
                            .divide(taxableValue, 2, RoundingMode.HALF_UP);
                }
            }
            
            BigDecimal cgstAmount = resolveTaxComponent(item.getCgstAmount(), taxableValue, cgstRate);
            BigDecimal sgstAmount = resolveTaxComponent(item.getSgstAmount(), taxableValue, sgstRate);
            BigDecimal igstAmount = resolveTaxComponent(item.getIgstAmount(), taxableValue, igstRate);
            BigDecimal finalAmount = resolveStoredAmount(item.getNetAmount(),
                    taxableValue.add(cgstAmount).add(sgstAmount).add(igstAmount)).setScale(2, RoundingMode.HALF_UP);

            totalMrpValue = totalMrpValue.add(itemTotal);
            totalDiscount = totalDiscount.add(discountValue);
            taxableAmount = taxableAmount.add(taxableValue);
            cgstTotal = cgstTotal.add(cgstAmount);
            sgstTotal = sgstTotal.add(sgstAmount);
            igstTotal = igstTotal.add(igstAmount);

            String displayName = item.getItemName();
            if (item.getVariantName() != null && !item.getVariantName().isEmpty()) {
                displayName += " [" + item.getVariantName() + "]";
            }

            lines.add(new GstInvoiceDocument.ItemLine(
                    index + 1,
                    GstInvoiceSupport.safe(displayName, "Item"),
                    GstInvoiceSupport.safe(item.getHsnCode(), "-"),
                    GstInvoiceSupport.safe(item.getManufacturerName(), "-"),
                    GstInvoiceSupport.safe(item.getNetContent(), "-"),
                    quantityDisplay(item),
                    unitDisplay(item),
                    firstNonBlank(item.getSku(), item.getBarcode()),
                    GstInvoiceSupport.safe(item.getBatchNo(), "-"),
                    GstInvoiceSupport.formatExpiry(item.getExpiryDate()),
                    itemTotal,
                    item.getMrp(),
                    discountDisplay(item, itemTotal, discountValue),
                    discountValue,
                    taxableValue,
                    cgstRate,
                    sgstRate,
                    igstRate,
                    finalAmount));
        }

        BigDecimal grandTotal = GstInvoiceSupport.amount(safeInvoice.getNetAmount());
        if (grandTotal.compareTo(BigDecimal.ZERO) <= 0) {
            grandTotal = taxableAmount.add(cgstTotal).add(sgstTotal).add(igstTotal).add(GstInvoiceSupport.amount(safeInvoice.getRoundOff()));
        }

        String status = safeInvoice.getPaymentStatus();
        if (status == null || status.isBlank()) {
            status = (safeInvoice.getBalanceAmount() != null && safeInvoice.getBalanceAmount().compareTo(BigDecimal.ZERO) > 0)
                    ? "Pending" : "Paid";
        }
        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        String billingMode = safeInvoice.getBillingMode();
        String salesChannel = safeInvoice.getSalesChannel();
        // SMART controls the compact retail columns, not the customer-facing
        // document name.
        String docTitle = "GST Invoice";

        return new GstInvoiceDocument(
                docTitle,
                new GstInvoiceDocument.HeaderSection(
                        safeSettings.getPharmacyName(),
                        safeSettings.getFullAddress(),
                        firstNonBlank(safeSettings.getPhone(), safeSettings.getMobile()),
                        safeSettings.getEmail(),
                        safeSettings.getEffectiveGstin(),
                        drugLicenses),
                new GstInvoiceDocument.CustomerSection(
                        safeInvoice.getCustomerName(),
                        safeInvoice.getCustomerAddress(),
                        safeInvoice.getCustomerPhone(),
                        safeInvoice.getCustomerGstin(),
                        safeInvoice.getDoctorName(),
                        GstComplianceUtil.formatPlaceOfSupply(safeInvoice.getPlaceOfSupplyStateCode())),
                new GstInvoiceDocument.MetadataSection(
                        safeInvoice.getInvoiceNo(),
                        GstInvoiceSupport.formatDateTime(safeInvoice.getInvoiceDate()),
                        firstNonBlank(safeInvoice.getCreatedByUsername(), "System"),
                        firstNonBlank(safeInvoice.getReferenceId(), safeInvoice.getTransactionId(), safeInvoice.getInvoiceNo()),
                        firstNonBlank(safeInvoice.getDocumentType(), "INV"),
                        paymentDisplay(safeInvoice),
                        safeInvoice.isReverseCharge() ? "Yes" : "No",
                        status,
                        GstInvoiceSupport.amount(safeInvoice.getPaidAmount()),
                        GstInvoiceSupport.amount(safeInvoice.getBalanceAmount()),
                        safeInvoice.getCreditDueDate() != null
                                ? safeInvoice.getCreditDueDate().toString() : null),
                lines,
                new GstInvoiceDocument.SummarySection(
                        lines.size(),
                        totalMrpValue.setScale(2, RoundingMode.HALF_UP),
                        totalDiscount.setScale(2, RoundingMode.HALF_UP),
                        taxableAmount.setScale(2, RoundingMode.HALF_UP),
                        cgstTotal.setScale(2, RoundingMode.HALF_UP),
                        sgstTotal.setScale(2, RoundingMode.HALF_UP),
                        igstTotal.setScale(2, RoundingMode.HALF_UP),
                        GstInvoiceSupport.amount(safeInvoice.getRoundOff()).setScale(2, RoundingMode.HALF_UP),
                        grandTotal.setScale(2, RoundingMode.HALF_UP),
                        GstInvoiceSupport.amountInWords(grandTotal)),
                new GstInvoiceDocument.FooterSection(
                        firstNonBlank(safeSettings.getTermsConditions(),
                                "Goods once sold will be replaced only as per applicable law and store policy."),
                        com.saitech.pos.util.FeatureFlags.isPharmacy()
                                ? "Batch-sensitive medicines are accepted for return only with valid bill, sealed condition, and within the store's approved return window."
                                : "Goods once sold are eligible for exchange/return within 7 days of purchase in their original packaging and unused condition.",
                        "Authorised Signatory",
                        firstNonBlank(safeSettings.getPharmacyName(), "Authorised Signatory")),
                new GstInvoiceDocument.EInvoiceSection(
                        safeInvoice.getIrn(),
                        safeInvoice.getAckNo(),
                        safeInvoice.getAckDate() != null ? GstInvoiceSupport.formatDateTime(safeInvoice.getAckDate()) : null,
                        safeInvoice.getSignedQrCode()),
                billingMode,
                salesChannel);
    }

    private static BigDecimal chargeableQuantity(SaleItem item) {
        BigDecimal unitRatio = item != null ? item.getUnitRatio() : BigDecimal.ONE;
        if (unitRatio == null || unitRatio.compareTo(BigDecimal.ZERO) <= 0) {
            unitRatio = BigDecimal.ONE;
        }
        BigDecimal packQty = BigDecimal.valueOf(item != null ? item.getQuantity() : 0);
        BigDecimal looseQty = BigDecimal.valueOf(item != null ? item.getLooseQuantity() : 0);
        return packQty.add(looseQty.divide(unitRatio, 4, RoundingMode.HALF_UP));
    }

    private static String paymentDisplay(SaleInvoice invoice) {
        List<String> tenders = new ArrayList<>();
        if (invoice.getAppliedCreditAmount() != null
                && invoice.getAppliedCreditAmount().compareTo(BigDecimal.ZERO) > 0) {
            tenders.add("Credit Note");
        }
        for (com.saitech.pos.model.SalePayment payment : SalePaymentUtil.normalize(invoice.getPayments())) {
            if (payment.getPaymentMode() != null && !payment.getPaymentMode().isBlank()
                    && !"CREDIT_NOTE".equalsIgnoreCase(payment.getPaymentMode())
                    && !"CREDIT NOTE".equalsIgnoreCase(payment.getPaymentMode())
                    && tenders.stream().noneMatch(existing -> existing.equalsIgnoreCase(payment.getPaymentMode()))) {
                tenders.add(payment.getPaymentMode());
            }
        }
        if (tenders.isEmpty() && invoice.getAppliedCreditAmount().compareTo(BigDecimal.ZERO) <= 0
                && invoice.getPaymentMode() != null && !invoice.getPaymentMode().isBlank()
                && !"CREDIT_NOTE".equalsIgnoreCase(invoice.getPaymentMode())) {
            tenders.add(invoice.getPaymentMode());
        }
        return tenders.isEmpty() ? "-" : String.join(" + ", tenders);
    }

    private static BigDecimal resolveDiscount(SaleItem item, BigDecimal itemTotal) {
        BigDecimal discount = GstInvoiceSupport.amount(item.getDiscountAmount());
        if (discount.compareTo(BigDecimal.ZERO) > 0) {
            return discount.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal percent = GstInvoiceSupport.amount(item.getDiscountPercent());
        if (percent.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return itemTotal.multiply(percent).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal halfTaxRate(BigDecimal taxPercent) {
        return GstInvoiceSupport.amount(taxPercent).divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal resolveTaxComponent(BigDecimal existingAmount, BigDecimal taxableValue, BigDecimal rate) {
        BigDecimal amount = GstInvoiceSupport.amount(existingAmount);
        if (amount.compareTo(BigDecimal.ZERO) > 0) {
            return amount.setScale(2, RoundingMode.HALF_UP);
        }
        if (taxableValue.compareTo(BigDecimal.ZERO) <= 0 || rate.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return taxableValue.multiply(rate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal resolveStoredAmount(BigDecimal existingAmount, BigDecimal fallbackAmount) {
        BigDecimal amount = GstInvoiceSupport.amount(existingAmount);
        if (amount.compareTo(BigDecimal.ZERO) > 0) {
            return amount;
        }
        return GstInvoiceSupport.amount(fallbackAmount);
    }

    private static String quantityDisplay(SaleItem item) {
        if (item == null) return "0";
        BigDecimal unitRatio = item.getUnitRatio();
        if (unitRatio == null || unitRatio.compareTo(BigDecimal.ZERO) <= 0) unitRatio = BigDecimal.ONE;

        if (unitRatio.compareTo(BigDecimal.valueOf(100)) >= 0) {
            BigDecimal effPacks = com.saitech.pos.util.PharmacyQuantityUtil.computeEffectivePackCount(
                    item.getQuantity(), item.getLooseQuantity(), unitRatio).stripTrailingZeros();
            if (item.getFreeQuantity() > 0) {
                return effPacks.toPlainString() + " (+" + item.getFreeQuantity() + " Free)";
            }
            return effPacks.toPlainString();
        }

        int packCount;
        if (unitRatio.compareTo(BigDecimal.ONE) > 0) {
            packCount = unitRatio.intValue();
        } else {
            // Option A: ratio locked to 1; parse count from netContent ("7 TABS" -> 7, "400 ML" -> 1)
            packCount = parsePackCountFromNetContent(item.getNetContent());
        }
        int totalUnits = item.getQuantity() * packCount + item.getLooseQuantity();
        if (item.getFreeQuantity() > 0) {
            int freeUnits = item.getFreeQuantity() * packCount;
            return totalUnits + " (+" + freeUnits + " Free)";
        }
        return String.valueOf(totalUnits);
    }

    /** Parses unit count from pack-size text. Volume units (ML) return 1. */
    private static int parsePackCountFromNetContent(String nc) {
        if (nc == null || nc.isBlank()) return 1;
        String s = nc.trim().toUpperCase();
        if (s.matches(".*\\b(ML|MCG|MG/ML)\\b.*")) return 1;
        java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("\\d+\\s*[Xx]\\s*(\\d+)").matcher(s);
        if (m.find()) {
            int c = Integer.parseInt(m.group(1));
            if (c > 1) return c;
        }
        m = java.util.regex.Pattern.compile("^(\\d+(?:\\.\\d+)?)").matcher(s);
        if (m.find()) {
            int c = (int) Double.parseDouble(m.group(1));
            if (c > 1) return c;
        }
        return 1;
    }


    private static String unitDisplay(SaleItem item) {
        // Show pack size description from netContent (e.g. "10 TABS", "400 ML", "1x10 CAP")
        String netContent = item != null ? item.getNetContent() : null;
        if (netContent != null && !netContent.isBlank()) {
            return netContent;
        }
        // Fallback if netContent not populated
        BigDecimal unitRatio = item != null ? item.getUnitRatio() : BigDecimal.ONE;
        if (unitRatio != null && unitRatio.compareTo(BigDecimal.ONE) > 0) {
            return unitRatio.stripTrailingZeros().toPlainString() + " units";
        }
        return "Unit";
    }

    private static String discountDisplay(SaleItem item, BigDecimal itemTotal, BigDecimal discountValue) {
        BigDecimal manualPct = GstInvoiceSupport.amount(item.getDiscountPercent());
        BigDecimal schemePct = GstInvoiceSupport.amount(item.getSchemeDiscountPercent());
        BigDecimal percent = manualPct.max(schemePct);
        if (percent.compareTo(BigDecimal.ZERO) > 0) {
            return percent.stripTrailingZeros().toPlainString() + "%";
        }
        BigDecimal flat = GstInvoiceSupport.amount(item.getFlatDiscount());
        if (flat.compareTo(BigDecimal.ZERO) > 0) {
            return "Rs. " + flat.setScale(2, RoundingMode.HALF_UP).toPlainString();
        }
        return "0%";
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
