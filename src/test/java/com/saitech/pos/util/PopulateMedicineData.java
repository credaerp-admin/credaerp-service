package com.saitech.pos.util;

import java.util.HashMap;
import java.util.Map;

public class PopulateMedicineData {
    public static void main(String[] args) {
        System.out.println("Starting Bulk Data Population...");
        
        CSVImporter importer = new CSVImporter();
        String csvPath = "/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/tools/data/medicines.csv";
        
        // Mapping based on medicines.csv header:
        // id,name,price(₹),Is_discontinued,manufacturer_name,type,pack_size_label,short_composition1,short_composition2
        Map<String, String> mapping = new HashMap<>();
        mapping.put("brand_name", "1");
        mapping.put("mrp", "2");
        mapping.put("manufacturer_name", "4");
        mapping.put("category_name", "5");
        mapping.put("pack_size_label", "6");
        mapping.put("generic_name", "7,8"); // Join both composition columns
        mapping.put("hsn_code", "3004");     // Literal default
        mapping.put("drug_schedule", "H");   // Literal default

        long start = System.currentTimeMillis();
        boolean success = importer.importMedicines(csvPath, mapping, count -> {
            System.out.println("Imported " + count + " records...");
        });

        long end = System.currentTimeMillis();
        if (success) {
            System.out.println("Data population completed successfully in " + (end - start) / 1000 + " seconds.");
        } else {
            System.err.println("Data population failed. Check logs.");
        }
    }
}
