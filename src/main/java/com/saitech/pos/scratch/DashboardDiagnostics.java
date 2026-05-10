package com.saitech.pos.scratch;

import com.saitech.pos.dao.DashboardDAO;
import com.saitech.pos.model.DashboardStats;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.DatabaseUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DashboardDiagnostics {
    private static final Logger logger = LoggerFactory.getLogger(DashboardDiagnostics.class);

    public static void main(String[] args) {
        DashboardDAO dao = new DashboardDAO();
        logger.info("Running Dashboard Diagnostics for Tenant 1...");
        
        // Use ScopedValue for the diagnostic run
        TenantContext.runWithTenant(1, () -> {
            try {
                DashboardStats stats = dao.getDashboardStats();
                System.out.println("--- Dashboard Stats for Tenant 1 ---");
                System.out.println("Total Items: " + stats.getTotalItems());
                System.out.println("Today Sale: " + stats.getTodaySale());
                System.out.println("Month Sale: " + stats.getMonthSale());
                System.out.println("Total Customers: " + stats.getTotalCustomers());
                System.out.println("Monthly Sales Map Size: " + (stats.getMonthlySales() != null ? stats.getMonthlySales().size() : "NULL"));
                if (stats.getMonthlySales() != null) {
                    stats.getMonthlySales().forEach((k, v) -> System.out.println("  " + k + ": " + v));
                }
                System.out.println("------------------------------------");
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }
}
