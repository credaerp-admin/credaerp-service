package com.saitech.pos.service;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.VariantResolution;
import com.saitech.pos.util.Gs1BarcodeUtil;
import java.util.List;

public class BarcodeProcessingService {

    private final ItemDAO itemDAO = new ItemDAO();

    public static class BarcodeResult {
        public final VariantResolution variantResolution;
        public final Item item;
        public final List<Item> multipleItems;
        public final Gs1BarcodeUtil.Parsed gs1;

        public BarcodeResult(VariantResolution variantResolution, Item item, List<Item> multipleItems) {
            this(variantResolution, item, multipleItems, null);
        }

        public BarcodeResult(VariantResolution variantResolution, Item item, List<Item> multipleItems,
                             Gs1BarcodeUtil.Parsed gs1) {
            this.variantResolution = variantResolution;
            this.item = item;
            this.multipleItems = multipleItems;
            this.gs1 = gs1;
        }
    }

    public BarcodeResult processBarcode(String input) {
        if (input == null || input.trim().length() < 3) {
            return new BarcodeResult(null, null, null);
        }
        input = input.trim();

        Gs1BarcodeUtil.Parsed gs1 = Gs1BarcodeUtil.parse(input).orElse(null);
        String lookupValue = gs1 != null ? gs1.gtin() : input;

        // Future: GS1/EAN-13 weight-embedded parsing logic goes here.
        
        // 1. Try specific variant barcode (Highest Priority for Retail)
        VariantResolution resolution = gs1 == null ? itemDAO.findVariantByBarcode(input) : null;
        if (resolution != null) {
            return new BarcodeResult(resolution, null, null);
        }

        // 2. Try parent item barcode
        Item item = itemDAO.findByBarcode(lookupValue);
        if (item == null && gs1 != null) {
            String compact = gs1.gtin().replaceFirst("^0+", "");
            item = itemDAO.findByBarcode(compact);
        }
        if (item != null) {
            return new BarcodeResult(null, item, null, gs1);
        }

        // 3. Search by name or generic text
        List<Item> items = itemDAO.searchItems(input);
        if (items.isEmpty()) {
            return new BarcodeResult(null, null, null);
        }
        if (items.size() == 1) {
            return new BarcodeResult(null, items.get(0), null, gs1);
        }

        return new BarcodeResult(null, null, items);
    }
}
