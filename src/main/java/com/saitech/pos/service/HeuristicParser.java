package com.saitech.pos.service;

import com.saitech.pos.model.InvoiceExtractedData;
import com.saitech.pos.model.InvoiceLineItem;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class HeuristicParser {

    private static final Pattern GSTIN_PATTERN = Pattern.compile(
            "\\b[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z][Zz][0-9A-Z]\\b"
    );

    private static final Pattern INVOICE_NO_PATTERN = Pattern.compile(
            "(?i)(?:invoice\\s*no|bill\\s*no|document\\s*no|inv\\s*no|invoice|inv|bill)\\s*[:\\-#\\s]+([A-Za-z0-9/\\-_]+)"
    );

    // Matches DD/MM/YYYY, DD-MM-YYYY, YYYY-MM-DD
    private static final Pattern DATE_PATTERN = Pattern.compile(
            "\\b(\\d{1,2}[/\\-]\\d{1,2}[/\\-]\\d{2,4})\\b|\\b(\\d{4}[/\\-]\\d{1,2}[/\\-]\\d{1,2})\\b"
    );

    // Matches pharma expiry dates like 12/28, 05-27, EXP: 10/30
    private static final Pattern EXPIRY_PATTERN = Pattern.compile(
            "\\b(0[1-9]|1[0-2])[/\\-]([2-9]\\d)\\b|\\b(0[1-9]|1[0-2])[/\\-]20([2-9]\\d)\\b"
    );

    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?i)(?:phone|mobile|mob|contact|tel|telephone)\\s*[:\\-#\\s]+(\\+?[0-9\\s\\-]{8,15})"
    );

    public static InvoiceExtractedData parseRawText(String text) {
        InvoiceExtractedData data = new InvoiceExtractedData();
        if (text == null || text.isBlank()) {
            return data;
        }

        // 1. Extract GSTIN
        Matcher gstinMatcher = GSTIN_PATTERN.matcher(text);
        if (gstinMatcher.find()) {
            data.setVendorGstin(gstinMatcher.group(0).toUpperCase());
        }

        // 2. Extract Invoice Number
        Matcher invMatcher = INVOICE_NO_PATTERN.matcher(text);
        if (invMatcher.find()) {
            data.setInvoiceNumber(invMatcher.group(1));
        } else {
            // Fallback: look for lines containing "Inv" or "Bill" and some digits
            String[] lines = text.split("\\n");
            for (String line : lines) {
                if (line.toLowerCase().contains("inv") || line.toLowerCase().contains("bill")) {
                    Pattern fallbackInv = Pattern.compile("\\b[A-Za-z0-9/\\-_]{4,15}\\b");
                    Matcher fm = fallbackInv.matcher(line);
                    while (fm.find()) {
                        String match = fm.group();
                        if (match.matches(".*\\d.*") && !match.equalsIgnoreCase("invoice") && !match.equalsIgnoreCase("bill")) {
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
            data.setInvoiceDate(dateMatcher.group(0));
        }

        // 3b. Extract Phone
        Matcher phoneMatcher = PHONE_PATTERN.matcher(text);
        if (phoneMatcher.find()) {
            data.setVendorPhone(com.saitech.pos.util.GstComplianceUtil.cleanPhoneNumber(phoneMatcher.group(1)));
        }

        // 4. Extract Vendor Name (Heuristic: usually the first non-empty line of the text)
        String[] lines = text.split("\\n");
        for (String line : lines) {
            String clean = line.trim();
            if (clean.length() > 3 
                && !clean.toLowerCase().contains("invoice") 
                && !clean.toLowerCase().contains("tax") 
                && !clean.toLowerCase().contains("gstin")
                && !clean.toLowerCase().contains("phone")
                && !clean.toLowerCase().contains("mobile")
                && !clean.matches("\\d+")
                && !clean.contains(":") ) {
                data.setVendorName(clean);
                break;
            }
        }
        if (data.getVendorName() == null || data.getVendorName().isBlank()) {
            data.setVendorName("Unknown Vendor");
        }

        // 5. Extract Line Items (Heuristic Table Parser)
        List<InvoiceLineItem> items = new ArrayList<>();
        
        // Scan lines for potential product entries
        for (String line : lines) {
            String clean = line.trim();
            if (clean.length() < 10) continue;
            
            // Check if this line looks like an item row:
            // Typically has an item name (text) followed by numbers (quantities, rate, mrp, GST%)
            // Example: "Paracetamol 650mg 300160 EXP: 12/28 100 8.50 12.00 12%"
            
            // Let's count numbers in the line
            String[] parts = clean.split("\\s+");
            int numberCount = 0;
            for (String p : parts) {
                if (isNumeric(p.replaceAll("[%₹,]", ""))) {
                    numberCount++;
                }
            }
            
            // If the line has at least 3 numbers, it could be a row
            if (numberCount >= 3) {
                InvoiceLineItem item = tryParseLine(parts);
                if (item != null) {
                    items.add(item);
                }
            }
        }
        
        data.setItems(items);
        return data;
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
                // Ensure next part is not an expiry date or a standard label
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

            // Skip already parsed non-numeric fields if encountered again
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
                    // Skip tokens that look numeric but BigDecimal can't parse (e.g. "D" suffix)
                }
            }
        }

        if (numbers.size() < 2) {
            return null; // Need at least qty and rate/mrp
        }

        InvoiceLineItem item = new InvoiceLineItem();
        item.setItemName(itemName);
        item.setBatchNo(cleanedBatchNo != null ? cleanedBatchNo : "BATCH-1");
        item.setExpiryDate(cleanedExpiryDate != null ? cleanedExpiryDate : "12/28");

        // Heuristic mapping of extracted numbers:
        // Number 1: usually Quantity (integer)
        // Number 2: usually Rate or MRP
        // Number 3: usually MRP or Rate
        // Number 4: Tax %
        
        try {
            int qty = numbers.get(0).intValue();
            item.setQuantity(qty > 0 ? qty : 1);

            if (numbers.size() == 2) {
                // Rate and MRP are same or we default MRP = Rate
                BigDecimal val = numbers.get(1);
                item.setPtr(val);
                item.setPurchaseRate(val);
                item.setMrp(val);
            } else if (numbers.size() == 3) {
                BigDecimal rate = numbers.get(1);
                BigDecimal mrp = numbers.get(2);
                // MRP is usually larger than purchase rate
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
                // Estimate CGST/SGST as half of GST %
                BigDecimal halfTax = tax.divide(BigDecimal.valueOf(2), 2, BigDecimal.ROUND_HALF_UP);
                item.setCgstPercent(halfTax);
                item.setSgstPercent(halfTax);
            }
        } catch (Exception e) {
            // Safe fallback
            item.setQuantity(1);
            item.setPurchaseRate(BigDecimal.ZERO);
            item.setMrp(BigDecimal.ZERO);
        }

        return item;
    }
}
