package com.saitech.pos.service;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.VariantResolution;
import java.util.List;

public class BarcodeProcessingService {

    private final ItemDAO itemDAO = new ItemDAO();

    public static class BarcodeResult {
        public final VariantResolution variantResolution;
        public final Item item;
        public final List<Item> multipleItems;

        public BarcodeResult(VariantResolution variantResolution, Item item, List<Item> multipleItems) {
            this.variantResolution = variantResolution;
            this.item = item;
            this.multipleItems = multipleItems;
        }
    }

    public BarcodeResult processBarcode(String input) {
        if (input == null || input.trim().length() < 3) {
            return new BarcodeResult(null, null, null);
        }
        input = input.trim();

        // Future: GS1/EAN-13 weight-embedded parsing logic goes here.
        
        // 1. Try specific variant barcode (Highest Priority for Retail)
        VariantResolution resolution = itemDAO.findVariantByBarcode(input);
        if (resolution != null) {
            return new BarcodeResult(resolution, null, null);
        }

        // 2. Try parent item barcode
        Item item = itemDAO.findByBarcode(input);
        if (item != null) {
            return new BarcodeResult(null, item, null);
        }

        // 3. Search by name or generic text
        List<Item> items = itemDAO.searchItems(input);
        if (items.isEmpty()) {
            return new BarcodeResult(null, null, null);
        }
        if (items.size() == 1) {
            return new BarcodeResult(null, items.get(0), null);
        }

        return new BarcodeResult(null, null, items);
    }
}
