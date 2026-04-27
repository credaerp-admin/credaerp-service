package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Result of a barcode lookup that resolves to a specific item variation.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class VariantResolution {
    private Item item;
    private ItemVariant variant;
}
