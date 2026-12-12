package com.saitech.pos.test.dao;

import com.saitech.pos.dao.AnalyticsDAO;
import com.saitech.pos.dao.DashboardDAO;
import com.saitech.pos.dao.ExtendedReportDAO;
import com.saitech.pos.dao.PromotionDAO;
import com.saitech.pos.dao.RetailAnalyticsDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.dao.TaxReportDAO;
import com.saitech.pos.model.PromotionOffer;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.service.PromotionEngine;
import com.saitech.pos.service.TaxCalculationService;
import com.saitech.pos.test.DayClosureTestBase;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Promotion Engine End-to-End PostgreSQL Integration Tests")
public class PromotionEndToEndIntegrationTest extends DayClosureTestBase {

    private int customerId;
    private int categoryId;
    private int itemId;
    private int batchId;

    @BeforeEach
    @Override
    public void setupTest() {
        super.setupTest();
        PromotionEngine.getInstance().invalidateCache();
        try {
            createTestUser();
            setupRetailFixture();
        } catch (SQLException e) {
            throw new RuntimeException("Failed setting up promotion integration fixture", e);
        }
    }

    private void setupRetailFixture() throws SQLException {
        try (Connection conn = DatabaseUtil.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM promotion_offer_target WHERE tenant_id = ?")) {
                ps.setInt(1, TENANT_ID);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM promotion_offer WHERE tenant_id = ?")) {
                ps.setInt(1, TENANT_ID);
                ps.executeUpdate();
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO customer (name, phone, tenant_id) VALUES ('Promo Customer', '9876500001', ?) " +
                    "ON CONFLICT (tenant_id, phone) WHERE phone IS NOT NULL AND phone <> '' DO UPDATE SET name = EXCLUDED.name RETURNING id")) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    customerId = rs.getInt(1);
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO category (name, tenant_id) VALUES ('Promo Ethnic Wear', ?) " +
                    "ON CONFLICT (tenant_id, name) DO UPDATE SET name = EXCLUDED.name RETURNING id")) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    categoryId = rs.getInt(1);
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO item (name, category_id, hsn_code, current_stock, mrp, purchase_rate, selling_rate, ratio, pack_size, tenant_id) " +
                    "VALUES ('Silk Kurta', ?, '6204', 20, 1000.00, 400.00, 1000.00, 1, 1, ?) RETURNING id")) {
                ps.setInt(1, categoryId);
                ps.setInt(2, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    itemId = rs.getInt(1);
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO item_batch (item_id, batch_no, expiry_date, quantity, mrp, purchase_rate, tenant_id) " +
                    "VALUES (?, 'B-PROMO-1', CURRENT_DATE + 365, 20, 1000.00, 400.00, ?) RETURNING id")) {
                ps.setInt(1, itemId);
                ps.setInt(2, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    batchId = rs.getInt(1);
                }
            }
        }
    }

    @Test
    @DisplayName("Full Flow: Offer Save -> PromotionEngine -> SaleDAO Attribution -> HSN -> Reports -> P&L -> Retail Views")
    void promotionSalePersistsAttributionAndFlowsToGstReportsPnlAndDashboardViews() throws Exception {
        TenantContext.setCurrentTenantId(TENANT_ID);
        LocalDate today = LocalDate.now();
        PromotionDAO promoDAO = new PromotionDAO();

        // 1. Save a stackable BOGO Category offer + a store-wide FLAT Rs. 100 Off offer (min bill Rs. 1,000)
        PromotionOffer bogo = new PromotionOffer();
        bogo.setName("Ethnic BOGO");
        bogo.setOfferType(PromotionOffer.OfferType.BOGO);
        bogo.setAppliesTo(PromotionOffer.AppliesTo.CATEGORY);
        bogo.setTargetIds(List.of(categoryId));
        bogo.setStartDate(today.minusDays(1));
        bogo.setEndDate(today.plusDays(7));
        bogo.setApplicableDays("ALL");
        bogo.setPriority(20);
        bogo.setStackable(true);
        bogo.setActive(true);
        assertTrue(promoDAO.saveOffer(bogo));
        assertTrue(bogo.getId() > 0);

        PromotionOffer flat = new PromotionOffer();
        flat.setName("Bill Flat 100");
        flat.setOfferType(PromotionOffer.OfferType.FLAT_DISCOUNT);
        flat.setAppliesTo(PromotionOffer.AppliesTo.ALL_ITEMS);
        flat.setFlatDiscountAmount(new BigDecimal("100.00"));
        flat.setMinBillAmount(new BigDecimal("1000.00"));
        flat.setStartDate(today.minusDays(1));
        flat.setEndDate(today.plusDays(7));
        flat.setApplicableDays("ALL");
        flat.setPriority(10);
        flat.setStackable(false);
        flat.setActive(true);
        assertTrue(promoDAO.saveOffer(flat));

        PromotionEngine.getInstance().invalidateTenantCache(TENANT_ID);

        // 2. Evaluate PromotionEngine against DB-loaded offers: qty=1 @ Rs. 1000 -> +1 free (Rs. 1000) + Rs. 100 flat
        SaleItem line = new SaleItem();
        line.setItemId(itemId);
        line.setBatchId(batchId);
        line.setBatchNo("B-PROMO-1");
        line.setItemName("Silk Kurta");
        line.setHsnCode("6204");
        line.setQuantity(1);
        line.setUnitRatio(BigDecimal.ONE);
        line.setMrp(new BigDecimal("1000.00"));
        line.setPurchaseRate(new BigDecimal("400.00"));
        line.setTaxPercent(new BigDecimal("5.00"));

        PromotionEngine.PromotionResult promoResult = PromotionEngine.getInstance()
                .applyPromotions(List.of(line), today, LocalTime.NOON);

        assertEquals(1, line.getFreeQuantity());
        assertEquals(0, new BigDecimal("100.00").compareTo(line.getFlatDiscount()));
        assertEquals(0, new BigDecimal("1100.00").compareTo(promoResult.getTotalOfferSavings()));
        assertTrue(promoResult.getFormattedSummary().contains("Ethnic BOGO"));
        assertTrue(promoResult.getFormattedSummary().contains("Bill Flat 100"));

        // Calculate GST on post-discount net amount = 1000 - 100 = 900.00 @ 5% inclusive
        TaxCalculationService.TaxBreakdown tax = new TaxCalculationService()
                .calculate(new BigDecimal("900.00"), new BigDecimal("5.00"), false, true, BigDecimal.ZERO);
        line.setDiscountAmount(line.getFlatDiscount());
        line.setItemPrice(tax.getTaxableValue());
        line.setTaxableValue(tax.getTaxableValue());
        line.setCgstAmount(tax.getCgst());
        line.setSgstAmount(tax.getSgst());
        line.setIgstAmount(BigDecimal.ZERO);
        line.setTaxAmount(tax.getTotalTax());
        line.setNetAmount(tax.getNetAmount());

        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("INV-PROMO-E2E-1");
        invoice.setInvoiceDate(LocalDateTime.of(today, LocalTime.NOON));
        invoice.setCustomerId(customerId);
        invoice.setTotalAmount(new BigDecimal("1000.00"));
        invoice.setDiscountAmount(new BigDecimal("100.00"));
        invoice.setPromoDiscountTotal(promoResult.getTotalOfferSavings().setScale(2, RoundingMode.HALF_UP));
        invoice.setAppliedPromotionsSummary(promoResult.getFormattedSummary());
        invoice.setTaxableAmount(tax.getTaxableValue());
        invoice.setCgstAmount(tax.getCgst());
        invoice.setSgstAmount(tax.getSgst());
        invoice.setIgstAmount(BigDecimal.ZERO);
        invoice.setTaxAmount(tax.getTotalTax());
        invoice.setNetAmount(tax.getNetAmount());
        invoice.setPaymentMode("Cash");
        invoice.setCreatedBy(TEST_USER_ID);
        invoice.setItems(List.of(line));

        SalePayment pay = new SalePayment();
        pay.setPaymentMode("Cash");
        pay.setAmount(tax.getNetAmount());
        invoice.setPayments(List.of(pay));

        SaleDAO saleDAO = new SaleDAO();
        int invoiceId = saleDAO.saveSale(invoice);
        assertTrue(invoiceId > 0);

        // 3. Verify SaleDAO hydration & physical stock deduction (20 - (1 paid + 1 free) = 18)
        SaleInvoice loaded = saleDAO.getInvoiceById(invoiceId);
        assertNotNull(loaded);
        assertEquals(promoResult.getFormattedSummary(), loaded.getAppliedPromotionsSummary());
        assertEquals(0, new BigDecimal("1100.00").compareTo(loaded.getPromoDiscountTotal()));
        assertEquals(1, loaded.getItems().size());
        SaleItem loadedLine = loaded.getItems().get(0);
        assertEquals(1, loadedLine.getFreeQuantity());
        assertEquals(0, new BigDecimal("100.00").compareTo(loadedLine.getFlatDiscount()));
        assertNotNull(loadedLine.getPromotionOfferId());

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT current_stock FROM item WHERE id = ?")) {
            ps.setInt(1, itemId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(18, rs.getInt(1), "Paid + free units must both be deducted from stock");
            }
        }

        // 4. Verify TaxReportDAO HSN Summary counts paid + free units (total_pieces = 2)
        TaxReportDAO taxReportDAO = new TaxReportDAO();
        List<Map<String, Object>> hsnRows = taxReportDAO.getHSNSummary(today, today);
        assertEquals(1, hsnRows.size());
        assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) hsnRows.get(0).get("unit_qty")));
        assertEquals(0, new BigDecimal("2").compareTo((BigDecimal) hsnRows.get(0).get("total_pieces")));
        assertEquals(0, tax.getTaxableValue().compareTo((BigDecimal) hsnRows.get(0).get("taxable_value")));

        // 5. Verify ExtendedReportDAO promotion reports
        ExtendedReportDAO extDAO = new ExtendedReportDAO();
        List<Map<String, Object>> promoSummary = extDAO.getPromotionPerformanceReport(today, today);
        assertFalse(promoSummary.isEmpty());
        assertEquals(0, new BigDecimal("400.00").compareTo((BigDecimal) promoSummary.get(0).get("free_stock_cost")));
        assertEquals(0, new BigDecimal("1100.00").compareTo((BigDecimal) promoSummary.get(0).get("promo_savings")));

        List<Map<String, Object>> auditRows = extDAO.getSalesDiscountAndFreeReport(today, today);
        assertEquals(1, auditRows.size());
        assertEquals(0, new BigDecimal("1").compareTo((BigDecimal) auditRows.get(0).get("free_qty")));

        // 6. Verify AnalyticsDAO P&L counts both paid + free COGS (2 * 400 = 800.00)
        AnalyticsDAO analyticsDAO = new AnalyticsDAO();
        Map<String, BigDecimal> pnl = analyticsDAO.getProfitLossSummary(
                today.atStartOfDay(), today.atTime(23, 59, 59));
        BigDecimal expectedGrossProfit = tax.getTaxableValue().subtract(new BigDecimal("800.00"));
        assertEquals(0, expectedGrossProfit.compareTo(pnl.get("grossProfit")));
        assertEquals(0, new BigDecimal("100.00").compareTo(pnl.get("totalDiscount")));

        // 7. Verify RetailAnalyticsDAO views & Dashboard MV include free_quantity (2 units, COGS = 800)
        RetailAnalyticsDAO retailDAO = new RetailAnalyticsDAO();
        List<List<String>> seasonal = retailDAO.getSeasonalCategoryReport(today, today);
        assertEquals(1, seasonal.size());
        assertEquals("Promo Ethnic Wear", seasonal.get(0).get(1));
        // Net Revenue = 900.00, COGS = 2 * 400 = 800.00 -> Gross Profit = 100.00
        assertTrue(seasonal.get(0).get(4).startsWith("2"), "Units sold must include free unit: " + seasonal.get(0));
        assertTrue(seasonal.get(0).get(6).contains("100.00"), "Gross profit must deduct free unit COGS: " + seasonal.get(0));

        DatabaseUtil.refreshDashboardMaterializedView(false);
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT (top_items_json ->> 'Silk Kurta')::int FROM mvw_dashboard_stats WHERE tenant_id = ?")) {
            ps.setInt(1, TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt(1), "Top-selling dashboard item must count paid + free units");
            }
        }
    }
}
