package com.saitech.pos.util;

import com.saitech.pos.util.MedicineHsnAutoFillUtil.HsnSuggestion;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

public class BackfillMedicineHsnData {
    public static void main(String[] args) throws Exception {
        int updated = 0;
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement select = conn.prepareStatement(
                    "SELECT id, brand_name, generic_name, category_name, hsn_code FROM medicine_master " +
                            "WHERE length(regexp_replace(coalesce(hsn_code,''),'[^0-9]','','g')) < 8");
                 PreparedStatement update = conn.prepareStatement(
                         "UPDATE medicine_master SET hsn_code = ? WHERE id = ?")) {
                try (ResultSet rs = select.executeQuery()) {
                    while (rs.next()) {
                        int id = rs.getInt("id");
                        HsnSuggestion suggestion = MedicineHsnAutoFillUtil.suggest(
                                rs.getString("hsn_code"),
                                rs.getString("category_name"),
                                rs.getString("generic_name"),
                                rs.getString("brand_name"));
                        if (suggestion.hsnCode() != null && suggestion.hsnCode().length() == 8) {
                            update.setString(1, suggestion.hsnCode());
                            update.setInt(2, id);
                            update.addBatch();
                            updated++;
                        }
                    }
                }
                update.executeBatch();
            }
            conn.commit();
        }
        System.out.println("Backfilled medicine_master HSN rows: " + updated);
    }
}
