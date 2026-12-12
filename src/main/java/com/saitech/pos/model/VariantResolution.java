package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Result of a barcode lookup that resolves to a specific item variation.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VariantResolution {
    private Item item;
    private ItemVariant variant;
    private List<ItemVariant> availableVariants = List.of();

    public VariantResolution(Item item, ItemVariant variant) {
        this.item = item;
        this.variant = variant;
        this.availableVariants = List.of();
    }
}
