package com.saitech.pos.model;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * Data model for Dashboard statistics.
 * Refactored to support multi-phase population in DashboardDAO.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DashboardStats {
    private int totalItems;
    private int lowStockItems;
    private BigDecimal todaySale = BigDecimal.ZERO;        // taxable (ex-GST) — used internally for profit %
    private BigDecimal todaySaleNet = BigDecimal.ZERO;     // net (incl. GST) — shown on Today's Sale card
    private BigDecimal todayPurchase = BigDecimal.ZERO;    // net (incl. GST) — what was paid to vendor
    private BigDecimal monthSale = BigDecimal.ZERO;       // taxable value (ex-GST) — used for margin %
    private BigDecimal monthSaleNet = BigDecimal.ZERO;    // net amount (incl. GST) — shown on dashboard card
    private BigDecimal monthPurchase = BigDecimal.ZERO;
    private BigDecimal cashInHand = BigDecimal.ZERO;
    private BigDecimal bankBalance = BigDecimal.ZERO;
    private int totalCustomers;
    private int totalVendors;
    private Map<String, BigDecimal> monthlySales = new HashMap<>();
    private Map<String, BigDecimal> paymentModeSplit = new HashMap<>();
    private int expiredItems;
    private int expiringSoonItems;
    private BigDecimal grossProfit = BigDecimal.ZERO;
    private BigDecimal expiryValueRisk = BigDecimal.ZERO;
    private int heldSalesCount;
    private BigDecimal heldSalesValue = BigDecimal.ZERO;
    private int advanceOrdersActive;
    private int advanceOrdersReady;
}