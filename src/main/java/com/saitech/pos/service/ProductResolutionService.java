package com.saitech.pos.service;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.InvoiceLineItem;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ProductResolutionService {
    private static final Logger logger = LoggerFactory.getLogger(ProductResolutionService.class);
    private ItemDAO itemDAO;

    public ProductResolutionService() {
        this.itemDAO = new ItemDAO();
    }

    public ProductResolutionService(ItemDAO itemDAO) {
        this.itemDAO = itemDAO;
    }

    public void resolveItems(List<InvoiceLineItem> extractedItems) {
        if (extractedItems == null || extractedItems.isEmpty()) {
            return;
        }

        for (InvoiceLineItem extItem : extractedItems) {
            resolveSingleItem(extItem);
        }
    }

    private void resolveSingleItem(InvoiceLineItem extItem) {
        String name = extItem.getItemName();
        if (name == null || name.trim().isEmpty()) {
            extItem.setStatus("UNRESOLVED");
            return;
        }

        String trimmedName = name.trim();

        boolean hasBarcode = extItem.getBarcode() != null && !extItem.getBarcode().trim().isEmpty();
        if (hasBarcode) {
            try {
                Item barcodeMatch = itemDAO.findByBarcode(extItem.getBarcode().trim());
                if (barcodeMatch != null) {
                    applyMatch(extItem, barcodeMatch, "MATCHED");
                    return;
                }
            } catch (Exception e) {
                logger.warn("Error during barcode resolution for '{}': {}", extItem.getBarcode(), e.getMessage());
            }
        }

        // An unknown printed barcode is a strong identity signal. Do not link it
        // to an exact-name item: the same name can exist in another pack,
        // strength, manufacturer, or variant. The operator must explicitly link
        // it or create the new inventory item.
        if (hasBarcode) {
            extItem.setStatus("NEW");
            extItem.setMatchedItemId(0);
            extItem.setMatchedItemName(null);
            return;
        }

        // 1. Try Exact Name Match (case-insensitive via DB)
        try {
            Item exactMatch = itemDAO.findExactByName(trimmedName);
            if (exactMatch != null) {
                applyMatch(extItem, exactMatch, "MATCHED");
                return;
            }
        } catch (Exception e) {
            logger.warn("Error during exact item match for '{}': {}", trimmedName, e.getMessage());
        }

        // 2. Try Trigram / DB Candidate Fuzzy Matching
        Item bestMatch = null;
        double highestSimilarity = 0.0;

        try {
            List<Item> candidates = itemDAO.findResolutionCandidates(trimmedName, 10);
            if (candidates == null || candidates.isEmpty()) {
                candidates = itemDAO.getAllItems();
            }
            for (Item item : candidates) {
                double similarity = getSimilarity(trimmedName, item.getName());
                if (similarity > highestSimilarity) {
                    highestSimilarity = similarity;
                    bestMatch = item;
                }
            }
        } catch (Exception e) {
            logger.warn("Error querying resolution candidates for '{}': {}", trimmedName, e.getMessage());
        }

        // Any name-only match requires operator confirmation; only exact names and barcodes auto-link.
        if (bestMatch != null && highestSimilarity >= 0.85) {
            applyMatch(extItem, bestMatch, "FUZZY");
        } else if (bestMatch != null && highestSimilarity >= 0.70) {
            applyMatch(extItem, bestMatch, "FUZZY");
        } else {
            extItem.setStatus("NEW"); // Item doesn't exist, will be created on compile
            extItem.setMatchedItemId(0);
            extItem.setMatchedItemName(null);
        }
    }

    private void applyMatch(InvoiceLineItem extItem, Item match, String status) {
        extItem.setMatchedItemId(match.getId());
        extItem.setMatchedItemName(match.getName());
        // A parent-item match is not enough for apparel/accessories.  OCR may
        // identify the correct style while extracting a different size or
        // colour from the supplier invoice.  Keep the suggested parent, but
        // force the operator through the existing confirmation flow so the
        // correct variant (or a deliberate new variant) is selected.
        boolean hasVariantAttributes = (extItem.getSize() != null && !extItem.getSize().trim().isEmpty())
                || (extItem.getColor() != null && !extItem.getColor().trim().isEmpty());
        extItem.setStatus(hasVariantAttributes ? "FUZZY" : status);

        // Populate default tax details if missing from invoice
        if (extItem.getTaxPercent() == null || extItem.getTaxPercent().signum() == 0) {
            extItem.setTaxPercent(match.getTaxPercentage());
        }
        // Populate default HSN details if missing from invoice
        if (extItem.getHsnCode() == null || extItem.getHsnCode().trim().isEmpty()) {
            extItem.setHsnCode(match.getHsnCode());
        }

        // Net Qty Translation
        java.math.BigDecimal ratio = match.getEffectivePackSize();
        if (ratio != null && ratio.compareTo(java.math.BigDecimal.ONE) > 0) {
            extItem.setEffectivePackSize(ratio);
        }
    }

    /**
     * Compute Levenshtein distance similarity (0.0 to 1.0)
     */
    public static double getSimilarity(String s1, String s2) {
        if (s1 == null || s2 == null) return 0.0;
        s1 = s1.trim().toLowerCase();
        s2 = s2.trim().toLowerCase();
        if (s1.equals(s2)) return 1.0;

        int maxLength = Math.max(s1.length(), s2.length());
        if (maxLength == 0) return 1.0;

        int distance = computeLevenshteinDistance(s1, s2);
        return 1.0 - ((double) distance) / maxLength;
    }

    private static int computeLevenshteinDistance(String lhs, String rhs) {
        int len0 = lhs.length() + 1;
        int len1 = rhs.length() + 1;

        int[] cost = new int[len0];
        int[] newcost = new int[len0];

        for (int i = 0; i < len0; i++) cost[i] = i;

        for (int j = 1; j < len1; j++) {
            newcost[0] = j;
            for (int i = 1; i < len0; i++) {
                int match = (lhs.charAt(i - 1) == rhs.charAt(j - 1)) ? 0 : 1;
                int cost_replace = cost[i - 1] + match;
                int cost_insert = cost[i] + 1;
                int cost_delete = newcost[i - 1] + 1;
                newcost[i] = Math.min(Math.min(cost_insert, cost_delete), cost_replace);
            }
            int[] swap = cost;
            cost = newcost;
            newcost = swap;
        }
        return cost[len0 - 1];
    }
}
