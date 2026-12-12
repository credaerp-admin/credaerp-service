package com.saitech.pos.controller;

import com.saitech.pos.model.Shortage;
import com.saitech.pos.model.Vendor;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ShortageControllerTest {

    @Test
    void groupShortagesByVendorSurvivesShortageFieldMutationsAndSupportsModelFallback() {
        Shortage mutatedAfterMapPut = new Shortage();
        mutatedAfterMapPut.setId(10);
        mutatedAfterMapPut.setItemId(101);
        mutatedAfterMapPut.setItemName("SILOTIME 8 TABLET");
        mutatedAfterMapPut.setRequestedQty(5);

        Vendor vendor = new Vendor();
        vendor.setId(7);
        vendor.setName("Sri Pharmacy Pvt Ltd");

        Map<Shortage, Vendor> map = new IdentityHashMap<>();
        map.put(mutatedAfterMapPut, vendor);
        // Simulate SearchableVendorCell & Qty edits mutating Lombok @Data fields after map.put
        mutatedAfterMapPut.setVendorId(vendor.getId());
        mutatedAfterMapPut.setVendorName(vendor.getName());
        mutatedAfterMapPut.setRequestedQty(10);

        Shortage unrenderedWithVendorId = new Shortage();
        unrenderedWithVendorId.setId(11);
        unrenderedWithVendorId.setItemId(102);
        unrenderedWithVendorId.setItemName("Dolo 650");
        unrenderedWithVendorId.setVendorId(7);
        unrenderedWithVendorId.setVendorName("Sri Pharmacy Pvt Ltd");

        Map<Vendor, List<Shortage>> grouped = ShortageController.groupShortagesByVendor(
                List.of(mutatedAfterMapPut, unrenderedWithVendorId), map);

        assertEquals(1, grouped.size());
        assertEquals(2, grouped.get(vendor).size());
    }
}
