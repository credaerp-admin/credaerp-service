package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public final class MigrationExporter {
    private static final Logger logger = LoggerFactory.getLogger(MigrationExporter.class);

    private MigrationExporter() {}

    private static String escapeCsv(String value) {
        if (value == null) return "";
        value = value.replace("\"", "\"\"");
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value + "\"";
        }
        return value;
    }

    private static String escapeCsv(java.math.BigDecimal value) {
        return value == null ? "" : value.toString();
    }

    private static String escapeCsv(java.sql.Date value) {
        if (value == null) return "";
        java.time.LocalDate date = value.toLocalDate();
        return String.format("%02d/%04d", date.getMonthValue(), date.getYear());
    }

    public static void exportInventory(File file) throws SQLException, java.io.IOException {
        String sql = "SELECT i.name, b.batch_no, b.expiry_date, b.quantity, b.purchase_rate, b.mrp " +
                "FROM item_batch b " +
                "JOIN item i ON b.item_id = i.id " +
                "WHERE b.tenant_id = ? AND b.quantity > 0 " +
                "ORDER BY i.name, b.expiry_date";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             PrintWriter writer = new PrintWriter(new BufferedWriter(new FileWriter(file)))) {
            
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                writer.println("Item Name,Batch Number,Expiry Date,Quantity,Purchase Rate,MRP");
                while (rs.next()) {
                    StringBuilder sb = new StringBuilder();
                    sb.append(escapeCsv(rs.getString("name"))).append(",");
                    sb.append(escapeCsv(rs.getString("batch_no"))).append(",");
                    sb.append(escapeCsv(rs.getDate("expiry_date"))).append(",");
                    sb.append(rs.getInt("quantity")).append(",");
                    sb.append(escapeCsv(rs.getBigDecimal("purchase_rate"))).append(",");
                    sb.append(escapeCsv(rs.getBigDecimal("mrp")));
                    writer.println(sb.toString());
                }
            }
        }
    }

    public static void exportCustomers(File file) throws SQLException, java.io.IOException {
        String sql = "SELECT name, phone, outstanding_balance " +
                "FROM customer " +
                "WHERE tenant_id = ? " +
                "ORDER BY name";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             PrintWriter writer = new PrintWriter(new BufferedWriter(new FileWriter(file)))) {
            
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                writer.println("Customer Name,Phone Number,Pending Balance Amount");
                while (rs.next()) {
                    StringBuilder sb = new StringBuilder();
                    sb.append(escapeCsv(rs.getString("name"))).append(",");
                    sb.append(escapeCsv(rs.getString("phone"))).append(",");
                    sb.append(escapeCsv(rs.getBigDecimal("outstanding_balance")));
                    writer.println(sb.toString());
                }
            }
        }
    }

    public static void exportVendors(File file) throws SQLException, java.io.IOException {
        String sql = "SELECT name, phone, outstanding_balance " +
                "FROM vendor " +
                "WHERE tenant_id = ? " +
                "ORDER BY name";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             PrintWriter writer = new PrintWriter(new BufferedWriter(new FileWriter(file)))) {
            
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                writer.println("Supplier Name,Phone Number,Pending Balance Amount");
                while (rs.next()) {
                    StringBuilder sb = new StringBuilder();
                    sb.append(escapeCsv(rs.getString("name"))).append(",");
                    sb.append(escapeCsv(rs.getString("phone"))).append(",");
                    sb.append(escapeCsv(rs.getBigDecimal("outstanding_balance")));
                    writer.println(sb.toString());
                }
            }
        }
    }
}
