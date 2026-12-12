package com.saitech.pos.service;

import com.saitech.pos.model.InvoiceExtractedData;
import com.saitech.pos.model.InvoiceLineItem;
import com.saitech.pos.util.PharmacyQuantityUtil;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class HeuristicParser {

    private static final Pattern GSTIN_PATTERN = Pattern.compile(
            "\\b[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z][Zz][0-9A-Z]\\b"
    );

    private static final Pattern INVOICE_NO_PATTERN = Pattern.compile(
            "(?i)(?:invoice\\s*no\\.?|bill\\s*no\\.?|document\\s*no\\.?|inv\\s*no\\.?|invoice|inv|bill)\\s*[:\\-#\\s]+([A-Za-z0-9/\\-_]+)"
    );

    // Matches DD/MM/YYYY, DD-MM-YYYY, YYYY-MM-DD, and d-MMM-yy / dd-MMM-yyyy (e.g. 3-Jul-26)
    private static final Pattern DATE_PATTERN = Pattern.compile(
            "\\b(\\d{1,2}[/\\-]\\d{1,2}[/\\-]\\d{2,4})\\b"
                    + "|\\b(\\d{4}[/\\-]\\d{1,2}[/\\-]\\d{1,2})\\b"
                    + "|\\b(\\d{1,2}[\\-\\s](?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*[\\-\\s]\\d{2,4})\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern EWAY_BILL_PATTERN = Pattern.compile(
            "(?i)e[\\-\\s]?way\\s*bill\\s*(?:no\\.?|number)?\\s*[:\\-#\\s]*([0-9]{10,15})"
    );

    // Matches pharma expiry dates like 12/28, 05-27, EXP: 10/30
    private static final Pattern EXPIRY_PATTERN = Pattern.compile(
            "\\b(0[1-9]|1[0-2])[/\\-]([2-9]\\d)\\b|\\b(0[1-9]|1[0-2])[/\\-]20([2-9]\\d)\\b"
    );

    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?i)(?:phone|mobile|mob|contact|tel|telephone)\\s*[:\\-#\\s]+(\\+?[0-9\\s\\-]{8,15})"
    );

    // Matches Tally / B2B table lines with UOM:
    // [SlNo] Description [HSN] Qty UOM Rate [per UOM] Amount
    private static final Pattern TALLY_UOM_ROW_PATTERN = Pattern.compile(
            "^(?:(\\d{1,3})\\s+)?(.+?)\\s+"
                    + "(?:(\\d{4,8})\\s+)?"
                    + "(\\d+(?:,\\d{3})*(?:\\.\\d+)?)\\s*"
                    + "(KGS?|NOS|PCS?|MTRS?|LTRS?|LITRES?|SETS?|PAIRS?|DOZ(?:EN)?|BOX(?:ES)?|ROLLS?|PKTS?)\\s+"
                    + "(\\d+(?:,\\d{3})*(?:\\.\\d+)?)\\s*"
                    + "(?:(?:KGS?|NOS|PCS?|MTRS?|LTRS?|LITRES?|SETS?|PAIRS?|DOZ(?:EN)?|BOX(?:ES)?|ROLLS?|PKTS?)\\s+)?"
                    + "(\\d+(?:,\\d{3})*(?:\\.\\d+)?)$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern RATE_OF_DUTY_PATTERN = Pattern.compile(
            "(?i)rate\\s*of\\s*(?:duty|tax|gst)\\s*[:\\-]?\\s*(\\d+(?:\\.\\d+)?)\\s*%?"
    );

    private static final Pattern TAX_HEADER_RATE_PATTERN = Pattern.compile(
            "(?i)(?:OUTPUT\\s+)?(?:IGST|CGST|SGST)\\s*@?\\s*(\\d+(?:\\.\\d+)?)\\s*%?.*?(\\d+(?:,\\d{3})*(?:\\.\\d+)?)\\s*$"
    );

    private static final Pattern OTHER_CHARGES_PATTERN = Pattern.compile(
            "(?i)^(BUNDLING CHARGES|PACKING CHARGES|FREIGHT CHARGES|FREIGHT|TRANSPORT CHARGES|DELIVERY CHARGES|HANDLING CHARGES|LOADING CHARGES|COURIER CHARGES|OTHER CHARGES)\\s+([\\-+]?\\d+(?:,\\d{3})*(?:\\.\\d+)?)\\s*$"
    );

    private static final Pattern ROUND_OFF_PATTERN = Pattern.compile(
            "(?i)^(?:ROUND\\s*OFF|ROUNDING)\\s*[:\\-]?\\s*\\(?\\s*([\\-+]?\\d+(?:\\.\\d+)?)\\s*\\)?\\s*$"
    );

    private static final Pattern HSN_SUMMARY_ROW_PATTERN = Pattern.compile(
            "^(\\d{4,8})\\s+\\d+(?:,\\d{3})*(?:\\.\\d+)?\\s+(\\d+(?:\\.\\d+)?)\\s*%.*$"
    );

    private static final Pattern RIGHTMOST_AMOUNT_PATTERN = Pattern.compile(
            "([₹Rs.\\s]*)?(\\d+(?:,\\d{3})*(?:\\.\\d{1,2}))\\s*$"
    );

    public static String extractEWayBillNo(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher m = EWAY_BILL_PATTERN.matcher(text);
        if (m.find()) {
            return m.group(1).trim();
        }
        return null;
    }

    public static InvoiceExtractedData parseRawText(String text) {
        InvoiceExtractedData data = new InvoiceExtractedData();
        if (text == null || text.isBlank()) {
            return data;
        }

        // 1. Extract GSTIN
        Matcher gstinMatcher = GSTIN_PATTERN.matcher(text);
        if (gstinMatcher.find()) {
            data.setVendorGstin(gstinMatcher.group(0).toUpperCase(Locale.ENGLISH));
        }

        String eWayBill = extractEWayBillNo(text);
        if (eWayBill != null) {
            data.setEWayBillNo(eWayBill);
        }

        // 2. Extract Invoice Number
        Matcher invMatcher = INVOICE_NO_PATTERN.matcher(text);
        while (invMatcher.find()) {
            String candidate = invMatcher.group(1);
            if (candidate != null && !candidate.equalsIgnoreCase("No") && !candidate.equalsIgnoreCase("No.")
                    && candidate.matches(".*\\d.*") && !candidate.equals(eWayBill)) {
                data.setInvoiceNumber(candidate);
                break;
            }
        }
        String[] lines = text.split("\\r?\\n");
        if (data.getInvoiceNumber() == null) {
            for (int idx = 0; idx < lines.length; idx++) {
                String line = lines[idx];
                String lowerLine = line.toLowerCase(Locale.ENGLISH);
                if (lowerLine.contains("invoice no") || lowerLine.contains("inv no") || lowerLine.contains("bill no")) {
                    String window = idx + 1 < lines.length ? line + " " + lines[idx + 1] : line;
                    Pattern fallbackInv = Pattern.compile("\\b[A-Za-z0-9/\\-_]{4,24}\\b");
                    Matcher fm = fallbackInv.matcher(window);
                    while (fm.find()) {
                        String match = fm.group();
                        if (match.matches(".*\\d.*")
                                && !match.equals(eWayBill)
                                && !match.matches("\\d{10,15}")
                                && !match.equalsIgnoreCase("invoice")
                                && !match.equalsIgnoreCase("bill")) {
                            data.setInvoiceNumber(match);
                            break;
                        }
                    }
                }
                if (data.getInvoiceNumber() != null) break;
            }
        }

        // 3. Extract Invoice Date
        Matcher dateMatcher = DATE_PATTERN.matcher(text);
        if (dateMatcher.find()) {
            data.setInvoiceDate(dateMatcher.group(0).trim());
        }

        // 3b. Extract Phone
        Matcher phoneMatcher = PHONE_PATTERN.matcher(text);
        if (phoneMatcher.find()) {
            data.setVendorPhone(com.saitech.pos.util.GstComplianceUtil.cleanPhoneNumber(phoneMatcher.group(1)));
        }

        // 4. Extract Vendor Name (first plausible organization line)
        for (String line : lines) {
            String clean = line.trim();
            String lower = clean.toLowerCase(Locale.ENGLISH);
            if (clean.length() > 3
                    && !lower.contains("invoice")
                    && !lower.contains("tax")
                    && !lower.contains("gstin")
                    && !lower.contains("phone")
                    && !lower.contains("mobile")
                    && !lower.contains("original for")
                    && !lower.contains("duplicate for")
                    && !lower.contains("e-way")
                    && !clean.matches("\\d+")
                    && !clean.contains(":")) {
                data.setVendorName(clean);
                break;
            }
        }
        if (data.getVendorName() == null || data.getVendorName().isBlank()) {
            data.setVendorName("Unknown Vendor");
        }

        // 5. Extract Line Items + Financial Summary
        List<InvoiceLineItem> items = new ArrayList<>();
        Map<String, BigDecimal> hsnTaxMap = new HashMap<>();
        InvoiceLineItem lastTallyItem = null;
        BigDecimal defaultInvoiceTaxPct = BigDecimal.ZERO;
        boolean defaultTaxIsIgst = false;
        BigDecimal accumulatedTax = BigDecimal.ZERO;
        BigDecimal accumulatedOtherCharges = BigDecimal.ZERO;
        StringBuilder otherChargesReasons = new StringBuilder();
        boolean inHsnSummarySection = false;
        boolean inFooterDeclaration = false;

        for (String rawLine : lines) {
            String clean = rawLine.trim();
            if (clean.isEmpty()) {
                continue;
            }
            String lower = clean.toLowerCase(Locale.ENGLISH);

            // Detect HSN Summary section (after goods table)
            if (lower.startsWith("hsn/sac") && lower.contains("taxable")) {
                inHsnSummarySection = true;
                lastTallyItem = null;
                continue;
            }
            if (lower.startsWith("amount chargeable") || lower.startsWith("tax amount (in words)")
                    || lower.startsWith("company's pan") || lower.startsWith("declaration")) {
                inFooterDeclaration = true;
                lastTallyItem = null;
                continue;
            }

            if (inHsnSummarySection) {
                Matcher hsnRow = HSN_SUMMARY_ROW_PATTERN.matcher(clean);
                if (hsnRow.matches()) {
                    try {
                        hsnTaxMap.put(hsnRow.group(1), new BigDecimal(hsnRow.group(2)));
                    } catch (NumberFormatException ignored) {}
                }
                continue;
            }
            if (inFooterDeclaration) {
                continue;
            }

            // Capture tax lines (e.g. OUTPUT IGST@5% 3,390.28)
            Matcher taxLineMatcher = TAX_HEADER_RATE_PATTERN.matcher(clean);
            if (taxLineMatcher.find() && (lower.contains("igst") || lower.contains("cgst") || lower.contains("sgst"))) {
                lastTallyItem = null;
                try {
                    BigDecimal ratePct = new BigDecimal(taxLineMatcher.group(1));
                    BigDecimal taxAmt = new BigDecimal(taxLineMatcher.group(2).replace(",", ""));
                    accumulatedTax = accumulatedTax.add(taxAmt);
                    if (lower.contains("igst")) {
                        defaultTaxIsIgst = true;
                        defaultInvoiceTaxPct = ratePct;
                    } else if (!defaultTaxIsIgst) {
                        defaultInvoiceTaxPct = ratePct.multiply(BigDecimal.valueOf(2));
                    }
                } catch (NumberFormatException ignored) {}
                continue;
            }

            // Capture post-tax charges (e.g. BUNDLING CHARGES 1,200.00)
            Matcher otherMatcher = OTHER_CHARGES_PATTERN.matcher(clean);
            if (otherMatcher.matches()) {
                lastTallyItem = null;
                try {
                    BigDecimal amt = new BigDecimal(otherMatcher.group(2).replace(",", ""));
                    accumulatedOtherCharges = accumulatedOtherCharges.add(amt);
                    if (otherChargesReasons.length() > 0) {
                        otherChargesReasons.append(", ");
                    }
                    otherChargesReasons.append(otherMatcher.group(1).trim());
                } catch (NumberFormatException ignored) {}
                continue;
            }

            // Capture Round Off (e.g. Round Off 0.47)
            Matcher roundMatcher = ROUND_OFF_PATTERN.matcher(clean);
            if (roundMatcher.matches()) {
                lastTallyItem = null;
                try {
                    BigDecimal ro = new BigDecimal(roundMatcher.group(1));
                    if (clean.contains("(-)")) {
                        ro = ro.negate();
                    }
                    data.setRoundOff(ro);
                } catch (NumberFormatException ignored) {}
                continue;
            }

            // Capture Grand Total line (skip Brought Forward / Carried Over lines)
            if (lower.startsWith("total ") || lower.equals("total") || lower.startsWith("grand total")) {
                lastTallyItem = null;
                Matcher totMatcher = RIGHTMOST_AMOUNT_PATTERN.matcher(clean);
                if (totMatcher.find()) {
                    try {
                        BigDecimal gt = new BigDecimal(totMatcher.group(2).replace(",", ""));
                        if (gt.compareTo(data.getGrandTotal()) >= 0) {
                            data.setGrandTotal(gt);
                        }
                    } catch (NumberFormatException ignored) {}
                }
                continue;
            }

            if (isNonItemNoiseLine(lower)) {
                lastTallyItem = null;
                continue;
            }

            // Try Tally / B2B UOM row pattern first
            InvoiceLineItem tallyItem = tryParseTallyUomRow(clean);
            if (tallyItem != null) {
                items.add(tallyItem);
                lastTallyItem = tallyItem;
                continue;
            }

            // Check if this is a multi-line spec or duty continuation of the previous Tally row
            if (lastTallyItem != null) {
                Matcher dutyMatcher = RATE_OF_DUTY_PATTERN.matcher(clean);
                if (dutyMatcher.find()) {
                    try {
                        BigDecimal pct = new BigDecimal(dutyMatcher.group(1));
                        lastTallyItem.setTaxPercent(pct);
                    } catch (NumberFormatException ignored) {}
                    continue;
                }
                if (shouldMergeContinuationLine(clean, lower)) {
                    String currentName = lastTallyItem.getItemName() != null ? lastTallyItem.getItemName() : "";
                    if (!currentName.contains(" - ")) {
                        lastTallyItem.setItemName((currentName + " - " + clean).trim());
                    } else {
                        lastTallyItem.setItemName((currentName + " " + clean).trim());
                    }
                    continue;
                }
            }

            lastTallyItem = null;
            if (clean.length() < 10) {
                continue;
            }

            // Fallback: existing single-line parser (pharmacy / simple 1-line invoices)
            String[] parts = clean.split("\\s+");
            int numberCount = 0;
            for (String p : parts) {
                if (isNumeric(p.replaceAll("[%₹,]", ""))) {
                    numberCount++;
                }
            }
            if (numberCount >= 3) {
                InvoiceLineItem item = tryParseLine(parts);
                if (item != null) {
                    items.add(item);
                }
            }
        }

        // Backfill missing GST % on extracted items from HSN summary or invoice header IGST/CGST@X%
        for (InvoiceLineItem item : items) {
            if (item.getTaxPercent() == null || item.getTaxPercent().compareTo(BigDecimal.ZERO) == 0) {
                BigDecimal hsnPct = item.getHsnCode() != null ? hsnTaxMap.get(item.getHsnCode()) : null;
                BigDecimal resolvedPct = hsnPct != null ? hsnPct : defaultInvoiceTaxPct;
                if (resolvedPct != null && resolvedPct.compareTo(BigDecimal.ZERO) > 0) {
                    item.setTaxPercent(resolvedPct);
                }
            }
            applySplitTaxRates(item, defaultTaxIsIgst);
        }

        data.setItems(items);
        if (accumulatedTax.compareTo(BigDecimal.ZERO) > 0) {
            data.setTaxAmount(accumulatedTax);
        }
        if (accumulatedOtherCharges.compareTo(BigDecimal.ZERO) > 0) {
            data.setOtherCharges(accumulatedOtherCharges);
            data.setOtherChargesReason(otherChargesReasons.toString());
        }
        return data;
    }

    private static boolean isNonItemNoiseLine(String lower) {
        return lower.contains("brought forward")
                || lower.contains("carried over")
                || lower.contains("continued to page")
                || lower.startsWith("sl no")
                || lower.startsWith("description of goods")
                || lower.contains("gstin/uin")
                || lower.startsWith("invoice no")
                || lower.startsWith("buyer (bill to)")
                || lower.startsWith("consignee (ship to)");
    }

    private static final Pattern STANDALONE_AMOUNT_LINE_PATTERN = Pattern.compile(
            "^[₹Rs.\\s]*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})\\s*$"
    );

    private static boolean shouldMergeContinuationLine(String clean, String lower) {
        if (clean.isEmpty() || clean.length() > 70) {
            return false;
        }
        if (lower.startsWith("page ") || lower.contains("e-way") || lower.contains("state name")
                || lower.contains("sub total") || lower.contains("subtotal")) {
            return false;
        }
        if (STANDALONE_AMOUNT_LINE_PATTERN.matcher(clean).matches() || clean.matches("^\\d+(?:\\.\\d+)?\\s*%$")) {
            return false;
        }
        return !clean.contains(":");
    }

    private static InvoiceLineItem tryParseTallyUomRow(String cleanLine) {
        Matcher m = TALLY_UOM_ROW_PATTERN.matcher(cleanLine);
        if (!m.matches()) {
            return null;
        }
        String rawDesc = m.group(2) != null ? m.group(2).trim() : "";
        String lowerDesc = rawDesc.toLowerCase(Locale.ENGLISH);
        if (rawDesc.isEmpty() || lowerDesc.contains("total") || lowerDesc.contains("brought forward")
                || lowerDesc.contains("carried over") || lowerDesc.contains("bundling")) {
            return null;
        }

        try {
            String hsn = m.group(3);
            BigDecimal qty = new BigDecimal(m.group(4).replace(",", ""));
            String rawUom = m.group(5) != null ? m.group(5).trim().toUpperCase(Locale.ENGLISH) : "PCS";
            BigDecimal rate = new BigDecimal(m.group(6).replace(",", ""));
            BigDecimal amount = new BigDecimal(m.group(7).replace(",", ""));

            // Guard against mis-matching summary totals: qty * rate should roughly align with amount
            if (qty.compareTo(BigDecimal.ZERO) <= 0 || rate.compareTo(BigDecimal.ZERO) <= 0) {
                return null;
            }
            BigDecimal expectedAmt = qty.multiply(rate).setScale(2, RoundingMode.HALF_UP);
            if (amount.compareTo(BigDecimal.ZERO) > 0 && expectedAmt.subtract(amount).abs().compareTo(new BigDecimal("5.00")) > 0) {
                // Might have trade discount, allow only if amount <= expectedAmt
                if (amount.compareTo(expectedAmt) > 0) {
                    return null;
                }
            }

            InvoiceLineItem item = new InvoiceLineItem();
            item.setItemName(rawDesc);
            if (hsn != null && !hsn.isBlank()) {
                item.setHsnCode(hsn.trim());
            }
            String normalizedUom = normalizeUomCode(rawUom);
            item.setUom(normalizedUom);
            item.setDecimalQuantity(qty);
            BigDecimal mult = PharmacyQuantityUtil.subUnitMultiplierForUom(normalizedUom);
            item.setEffectivePackSize(mult);
            item.setPackSize(mult);
            item.setPtr(rate);
            item.setPurchaseRate(rate);
            item.setMrp(BigDecimal.ZERO);
            return item;
        } catch (Exception e) {
            return null;
        }
    }

    private static String normalizeUomCode(String uom) {
        if (uom == null || uom.isBlank()) return "PCS";
        String u = uom.trim().toUpperCase(Locale.ENGLISH);
        if (u.equals("KG") || u.equals("KGS")) return "KGS";
        if (u.equals("PC") || u.equals("PCS")) return "PCS";
        if (u.equals("MTR") || u.equals("MTRS")) return "MTR";
        if (u.equals("LTR") || u.equals("LTRS") || u.equals("LITRE") || u.equals("LITRES")) return "LTR";
        if (u.equals("SETS")) return "SET";
        if (u.equals("PAIRS")) return "PAIR";
        if (u.equals("BOXES")) return "BOX";
        if (u.equals("PKTS")) return "PKT";
        return u;
    }

    private static void applySplitTaxRates(InvoiceLineItem item, boolean isIgst) {
        BigDecimal tax = item.getTaxPercent();
        if (tax == null || tax.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        if (isIgst) {
            item.setIgstPercent(tax);
            item.setCgstPercent(BigDecimal.ZERO);
            item.setSgstPercent(BigDecimal.ZERO);
        } else {
            BigDecimal halfTax = tax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
            item.setCgstPercent(halfTax);
            item.setSgstPercent(halfTax);
            item.setIgstPercent(BigDecimal.ZERO);
        }
    }

    private static boolean isNumeric(String str) {
        if (str == null || str.isBlank()) return false;
        try {
            new BigDecimal(str);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static InvoiceLineItem tryParseLine(String[] parts) {
        String rawExpiryPart = null;
        String cleanedExpiryDate = null;
        String rawBatchPart = null;
        String cleanedBatchNo = null;

        // 1. Scan all parts to extract expiry date and batch code first
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i];
            String cleanP = p.trim();
            if (cleanP.isEmpty()) continue;

            // Try to match expiry pattern
            Matcher expMatcher = EXPIRY_PATTERN.matcher(cleanP);
            if (expMatcher.find()) {
                rawExpiryPart = p;
                cleanedExpiryDate = expMatcher.group(0);
            }

            // Heuristic for Batch number:
            String lowerP = cleanP.toLowerCase().replaceAll("[:\\-#]", "");
            if ((lowerP.equals("batch") || lowerP.equals("bno") || lowerP.equals("bn") || lowerP.equals("batchno")) 
                && i + 1 < parts.length) {
                String nextP = parts[i + 1].trim();
                if (!EXPIRY_PATTERN.matcher(nextP).find() && !nextP.toLowerCase().contains("total") && nextP.length() >= 2) {
                    rawBatchPart = parts[i + 1];
                    cleanedBatchNo = nextP.replaceAll("[:\\-#]", "");
                }
            }

            // Another heuristic: batch number starts with batch: or b.no:
            if (rawBatchPart == null) {
                String lowerP2 = cleanP.toLowerCase();
                if (lowerP2.startsWith("batch:") || lowerP2.startsWith("b.no:") || lowerP2.startsWith("b/no:") || lowerP2.startsWith("b/n:")) {
                    int colonIdx = cleanP.indexOf(':');
                    if (colonIdx != -1 && colonIdx + 1 < cleanP.length()) {
                        rawBatchPart = p;
                        cleanedBatchNo = cleanP.substring(colonIdx + 1).trim().replaceAll("[:\\-#]", "");
                    }
                }
            }

            // Fallback default batch pattern: alphanumeric string of length 4 to 12 containing both letters and numbers
            if (rawBatchPart == null && cleanP.matches("(?=.*[A-Za-z])(?=.*\\d)[A-Za-z0-9\\-_]{4,12}")) {
                String lowerP3 = cleanP.toLowerCase();
                if (!lowerP3.endsWith("mg") && !lowerP3.endsWith("ml") && !lowerP3.endsWith("mcg") && !lowerP3.endsWith("g")) {
                    rawBatchPart = p;
                    cleanedBatchNo = cleanP;
                }
            }
        }

        // Find where the numeric values start
        int numberStartIdx = -1;
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].replaceAll("[%₹,]", "");
            if (isNumeric(p) && !p.contains("/") && !p.equals(rawBatchPart) && !p.equals(rawExpiryPart)) {
                numberStartIdx = i;
                break;
            }
        }

        if (numberStartIdx <= 0) {
            return null; // No item name before numbers
        }

        // Build item name from parts before the first number, excluding labels, expiry and batch info
        StringBuilder nameBuilder = new StringBuilder();
        for (int i = 0; i < numberStartIdx; i++) {
            String p = parts[i];
            String lower = p.toLowerCase();

            if (rawExpiryPart != null && p.equals(rawExpiryPart)) {
                continue;
            }
            if (rawBatchPart != null && p.equals(rawBatchPart)) {
                continue;
            }
            if (lower.equals("exp:") || lower.equals("exp") || lower.equals("expiry") ||
                lower.equals("batch:") || lower.equals("batch") || lower.equals("b.no:") || lower.equals("b.no")) {
                continue;
            }

            nameBuilder.append(p).append(" ");
        }
        String itemName = nameBuilder.toString().trim();

        // Avoid common header/footer lines
        String lowerName = itemName.toLowerCase();
        if (lowerName.contains("total") || lowerName.contains("subtotal") || lowerName.contains("gstin") || lowerName.contains("invoice") || lowerName.contains("cgst") || lowerName.contains("sgst") || lowerName.contains("tax")) {
            return null;
        }

        // Parse numeric values from the remaining parts
        List<BigDecimal> numbers = new ArrayList<>();

        for (int i = numberStartIdx; i < parts.length; i++) {
            String p = parts[i];
            String cleanNum = p.replaceAll("[%₹,]", "");

            if (rawExpiryPart != null && p.equals(rawExpiryPart)) {
                continue;
            }
            if (rawBatchPart != null && p.equals(rawBatchPart)) {
                continue;
            }

            if (isNumeric(cleanNum)) {
                try {
                    numbers.add(new BigDecimal(cleanNum));
                } catch (NumberFormatException ignored) {
                }
            }
        }

        if (numbers.size() < 2) {
            return null; // Need at least qty and rate/mrp
        }

        InvoiceLineItem item = new InvoiceLineItem();
        item.setItemName(itemName);
        if (cleanedBatchNo != null) item.setBatchNo(cleanedBatchNo);
        if (cleanedExpiryDate != null) item.setExpiryDate(cleanedExpiryDate);

        try {
            BigDecimal qtyBd = numbers.get(0);
            item.setDecimalQuantity(qtyBd.compareTo(BigDecimal.ZERO) > 0 ? qtyBd : BigDecimal.ONE);

            if (numbers.size() == 2) {
                BigDecimal val = numbers.get(1);
                item.setPtr(val);
                item.setPurchaseRate(val);
                item.setMrp(val);
            } else if (numbers.size() == 3) {
                BigDecimal rate = numbers.get(1);
                BigDecimal mrp = numbers.get(2);
                if (rate.compareTo(mrp) > 0) {
                    item.setPtr(mrp);
                    item.setPurchaseRate(mrp);
                    item.setMrp(rate);
                } else {
                    item.setPtr(rate);
                    item.setPurchaseRate(rate);
                    item.setMrp(mrp);
                }
            } else if (numbers.size() >= 4) {
                BigDecimal rate = numbers.get(1);
                BigDecimal mrp = numbers.get(2);
                BigDecimal tax = numbers.get(3);

                if (rate.compareTo(mrp) > 0) {
                    item.setPtr(mrp);
                    item.setPurchaseRate(mrp);
                    item.setMrp(rate);
                } else {
                    item.setPtr(rate);
                    item.setPurchaseRate(rate);
                    item.setMrp(mrp);
                }
                item.setTaxPercent(tax);
                BigDecimal halfTax = tax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
                item.setCgstPercent(halfTax);
                item.setSgstPercent(halfTax);
            }
        } catch (Exception e) {
            item.setQuantity(1);
            item.setPurchaseRate(BigDecimal.ZERO);
            item.setMrp(BigDecimal.ZERO);
        }

        return item;
    }
}
