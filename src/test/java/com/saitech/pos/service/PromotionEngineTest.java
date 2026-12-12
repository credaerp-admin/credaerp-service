package com.saitech.pos.service;

import com.saitech.pos.model.PromotionOffer;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class PromotionEngineTest {

    @AfterEach
    void cleanupTenantAndCache() {
        TenantContext.clear();
        PromotionEngine.getInstance().invalidateCache();
    }

    private SaleItem createSaleItem(int itemId, String name, int qty, BigDecimal mrp) {
        SaleItem item = new SaleItem();
        item.setItemId(itemId);
        item.setItemName(name);
        item.setQuantity(qty);
        item.setMrp(mrp);
        item.setUnitRatio(BigDecimal.ONE);
        return item;
    }

    @Test
    @DisplayName("PromotionOffer date, overnight time window, and weekday validation logic")
    void testOfferValidity() {
        LocalDate monday = LocalDate.of(2026, 12, 7);
        PromotionOffer offer = new PromotionOffer();
        offer.setActive(true);
        offer.setStartDate(monday.minusDays(1));
        offer.setEndDate(monday.plusDays(5));
        offer.setApplicableDays("ALL");

        assertTrue(offer.isCurrentlyValid(monday, null));

        // Expired
        offer.setEndDate(monday.minusDays(1));
        assertFalse(offer.isCurrentlyValid(monday, null));

        // Upcoming
        offer.setStartDate(monday.plusDays(2));
        offer.setEndDate(monday.plusDays(10));
        assertFalse(offer.isCurrentlyValid(monday, null));

        // Weekday + overnight happy hour (22:00 to 02:00)
        offer.setStartDate(monday.minusDays(1));
        offer.setEndDate(monday.plusDays(5));
        offer.setApplicableDays("MON,WED");
        offer.setStartTime(LocalTime.of(22, 0));
        offer.setEndTime(LocalTime.of(2, 0));

        assertTrue(offer.isCurrentlyValid(monday, LocalTime.of(23, 0)));
        assertTrue(offer.isCurrentlyValid(monday, LocalTime.of(1, 30)));
        assertFalse(offer.isCurrentlyValid(monday, LocalTime.of(15, 0)));
        assertFalse(offer.isCurrentlyValid(monday.with(TemporalAdjusters.next(DayOfWeek.TUESDAY)), LocalTime.of(23, 0)));
    }

    @Test
    @DisplayName("BOGO Offer assigns free units, totalPieces, offer attribution, and savings")
    void testBogoEvaluation() {
        LocalDate evalDate = LocalDate.of(2026, 12, 7);
        PromotionOffer bogo = new PromotionOffer();
        bogo.setId(11);
        bogo.setName("Test BOGO");
        bogo.setOfferType(PromotionOffer.OfferType.BOGO);
        bogo.setAppliesTo(PromotionOffer.AppliesTo.ALL_ITEMS);
        bogo.setStartDate(evalDate.minusDays(1));
        bogo.setActive(true);

        SaleItem item = createSaleItem(101, "Test Medicine", 3, new BigDecimal("100.00"));
        List<SaleItem> cart = new ArrayList<>(List.of(item));

        PromotionEngine.PromotionResult result = PromotionEngine.getInstance().applyPromotions(
                cart, List.of(bogo), evalDate, LocalTime.NOON);

        assertEquals(3, item.getFreeQuantity());
        assertEquals(6, item.getTotalPieces());
        assertEquals(11, item.getPromotionOfferId());
        assertEquals("Test BOGO", item.getPromotionName());
        assertEquals(0, new BigDecimal("300.00").compareTo(item.getPromotionDiscountAmount()));
        assertEquals(0, new BigDecimal("300.00").compareTo(result.getTotalOfferSavings()));
        assertEquals("Test BOGO", result.getFormattedSummary());
    }

    @Test
    @DisplayName("Quantity Discount Offer respects effective pack count and computes scheme% and savings")
    void testQuantityDiscountEvaluation() {
        LocalDate evalDate = LocalDate.of(2026, 12, 7);
        PromotionOffer discountOffer = new PromotionOffer();
        discountOffer.setId(12);
        discountOffer.setName("Buy 3 Get 30% Off");
        discountOffer.setOfferType(PromotionOffer.OfferType.BUY_X_GET_DISCOUNT_PERCENT);
        discountOffer.setAppliesTo(PromotionOffer.AppliesTo.ALL_ITEMS);
        discountOffer.setBuyQuantity(3);
        discountOffer.setDiscountPercent(new BigDecimal("30.00"));
        discountOffer.setActive(true);

        // Eligible pack qty = 4 >= 3
        SaleItem item = createSaleItem(102, "Shampoo Bottle", 4, new BigDecimal("250.00"));
        PromotionEngine.PromotionResult result = PromotionEngine.getInstance().applyPromotions(
                List.of(item), List.of(discountOffer), evalDate, LocalTime.NOON);

        assertEquals(0, new BigDecimal("30.00").compareTo(item.getSchemeDiscountPercent()));
        assertEquals(0, new BigDecimal("300.00").compareTo(item.getPromotionDiscountAmount()));
        assertEquals(0, new BigDecimal("300.00").compareTo(result.getTotalOfferSavings()));

        // Loose fractional sale (5 out of 10 = 0.5 pack) must NOT qualify for Buy 1 offer
        PromotionOffer minOnePack = new PromotionOffer();
        minOnePack.setId(13);
        minOnePack.setName("Buy 1 Pack Get 10% Off");
        minOnePack.setOfferType(PromotionOffer.OfferType.BUY_X_GET_DISCOUNT_PERCENT);
        minOnePack.setAppliesTo(PromotionOffer.AppliesTo.ALL_ITEMS);
        minOnePack.setBuyQuantity(1);
        minOnePack.setDiscountPercent(new BigDecimal("10.00"));
        minOnePack.setActive(true);

        SaleItem halfStrip = createSaleItem(103, "Painkiller Strip", 0, new BigDecimal("100.00"));
        halfStrip.setUnitRatio(new BigDecimal("10"));
        halfStrip.setLooseQuantity(5);

        PromotionEngine.PromotionResult halfResult = PromotionEngine.getInstance().applyPromotions(
                List.of(halfStrip), List.of(minOnePack), evalDate, LocalTime.NOON);
        assertEquals(0, BigDecimal.ZERO.compareTo(halfStrip.getSchemeDiscountPercent()));
        assertEquals(0, BigDecimal.ZERO.compareTo(halfResult.getTotalOfferSavings()));
    }

    @Test
    @DisplayName("FLAT_DISCOUNT honors minBillAmount and allocates proportionally across bill lines")
    void testFlatDiscountCartAllocationAndMinBillThreshold() {
        LocalDate evalDate = LocalDate.of(2026, 12, 7);
        PromotionOffer cartFlat = new PromotionOffer();
        cartFlat.setId(21);
        cartFlat.setName("Festive Rs 300 Off");
        cartFlat.setOfferType(PromotionOffer.OfferType.FLAT_DISCOUNT);
        cartFlat.setAppliesTo(PromotionOffer.AppliesTo.ALL_ITEMS);
        cartFlat.setFlatDiscountAmount(new BigDecimal("300.00"));
        cartFlat.setMinBillAmount(new BigDecimal("1000.00"));
        cartFlat.setActive(true);

        // Below Rs. 1000 threshold -> no discount
        SaleItem cheapItem = createSaleItem(201, "T-Shirt", 1, new BigDecimal("800.00"));
        PromotionEngine.PromotionResult belowRes = PromotionEngine.getInstance().applyPromotions(
                List.of(cheapItem), List.of(cartFlat), evalDate, LocalTime.NOON);
        assertEquals(0, BigDecimal.ZERO.compareTo(cheapItem.getFlatDiscount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(belowRes.getTotalOfferSavings()));

        // Above Rs. 1000 threshold -> proportional Rs 200 + Rs 100 split on 1000 + 500 gross
        SaleItem line1 = createSaleItem(201, "Kurta", 1, new BigDecimal("1000.00"));
        SaleItem line2 = createSaleItem(202, "Scarf", 1, new BigDecimal("500.00"));
        PromotionEngine.PromotionResult res = PromotionEngine.getInstance().applyPromotions(
                List.of(line1, line2), List.of(cartFlat), evalDate, LocalTime.NOON);

        assertEquals(0, new BigDecimal("200.00").compareTo(line1.getFlatDiscount()));
        assertEquals(0, new BigDecimal("100.00").compareTo(line2.getFlatDiscount()));
        assertEquals(0, new BigDecimal("300.00").compareTo(res.getTotalOfferSavings()));
        assertEquals(21, line1.getPromotionOfferId());
        assertEquals("Festive Rs 300 Off", res.getFormattedSummary());
    }

    @Test
    @DisplayName("FLAT_DISCOUNT on specific item supports per-unit (buyQty=1) and set-based (buyQty=2) modes")
    void testFlatDiscountItemScoped() {
        LocalDate evalDate = LocalDate.of(2026, 12, 7);
        PromotionOffer setFlat = new PromotionOffer();
        setFlat.setId(22);
        setFlat.setName("Buy 2 Save Rs 150");
        setFlat.setOfferType(PromotionOffer.OfferType.FLAT_DISCOUNT);
        setFlat.setAppliesTo(PromotionOffer.AppliesTo.SPECIFIC_ITEM);
        setFlat.setTargetIds(List.of(301));
        setFlat.setBuyQuantity(2);
        setFlat.setFlatDiscountAmount(new BigDecimal("150.00"));
        setFlat.setActive(true);

        SaleItem shirts = createSaleItem(301, "Formal Shirt", 5, new BigDecimal("999.00"));
        PromotionEngine.PromotionResult res = PromotionEngine.getInstance().applyPromotions(
                List.of(shirts), List.of(setFlat), evalDate, LocalTime.NOON);

        // 5 / 2 = 2 complete sets -> Rs. 300.00 flat discount
        assertEquals(0, new BigDecimal("300.00").compareTo(shirts.getFlatDiscount()));
        assertEquals(0, new BigDecimal("300.00").compareTo(res.getTotalOfferSavings()));
    }

    @Test
    @DisplayName("Higher priority non-stackable offer wins; stackable offer combines cleanly")
    void testPriorityAndStackability() {
        LocalDate evalDate = LocalDate.of(2026, 12, 7);

        PromotionOffer lowPrioBogo = new PromotionOffer();
        lowPrioBogo.setId(31);
        lowPrioBogo.setName("BOGO Low");
        lowPrioBogo.setOfferType(PromotionOffer.OfferType.BOGO);
        lowPrioBogo.setAppliesTo(PromotionOffer.AppliesTo.ALL_ITEMS);
        lowPrioBogo.setPriority(1);
        lowPrioBogo.setStackable(false);
        lowPrioBogo.setActive(true);

        PromotionOffer highPrioFlat = new PromotionOffer();
        highPrioFlat.setId(32);
        highPrioFlat.setName("Rs 100 Off High");
        highPrioFlat.setOfferType(PromotionOffer.OfferType.FLAT_DISCOUNT);
        highPrioFlat.setAppliesTo(PromotionOffer.AppliesTo.ALL_ITEMS);
        highPrioFlat.setFlatDiscountAmount(new BigDecimal("100.00"));
        highPrioFlat.setPriority(10);
        highPrioFlat.setStackable(false);
        highPrioFlat.setActive(true);

        SaleItem item = createSaleItem(401, "Jacket", 1, new BigDecimal("1200.00"));
        PromotionEngine.PromotionResult nonStackRes = PromotionEngine.getInstance().applyPromotions(
                List.of(item), List.of(lowPrioBogo, highPrioFlat), evalDate, LocalTime.NOON);

        assertEquals(0, new BigDecimal("100.00").compareTo(item.getFlatDiscount()));
        assertEquals(0, item.getFreeQuantity());
        assertEquals(32, item.getPromotionOfferId());
        assertEquals("Rs 100 Off High", nonStackRes.getFormattedSummary());

        // Now mark high-priority offer as stackable -> both apply
        highPrioFlat.setStackable(true);
        PromotionEngine.PromotionResult stackRes = PromotionEngine.getInstance().applyPromotions(
                List.of(item), List.of(lowPrioBogo, highPrioFlat), evalDate, LocalTime.NOON);
        assertEquals(0, new BigDecimal("100.00").compareTo(item.getFlatDiscount()));
        assertEquals(1, item.getFreeQuantity());
        assertTrue(stackRes.getAppliedOfferNames().contains("Rs 100 Off High"));
        assertTrue(stackRes.getAppliedOfferNames().contains("BOGO Low"));
    }

    @Test
    @DisplayName("Buy X Get Y Free assigns free units across variant rows respecting available stock headroom")
    void testStockAwareVariantFreeUnitAssignment() {
        LocalDate evalDate = LocalDate.of(2026, 12, 7);
        PromotionOffer buy2Get1 = new PromotionOffer();
        buy2Get1.setId(41);
        buy2Get1.setName("Buy 2 Get 1 Variant Mix");
        buy2Get1.setOfferType(PromotionOffer.OfferType.BUY_X_GET_Y_FREE);
        buy2Get1.setAppliesTo(PromotionOffer.AppliesTo.SPECIFIC_ITEM);
        buy2Get1.setTargetIds(List.of(501));
        buy2Get1.setBuyQuantity(2);
        buy2Get1.setGetQuantity(1);
        buy2Get1.setActive(true);

        // Two size variants of parent item 501: total billed = 1 + 1 = 2
        // Variant M has headroom 5, Variant L has headroom 0 (only 1 piece in stock which is billed)
        SaleItem varM = createSaleItem(501, "Kurti - M", 1, new BigDecimal("800.00"));
        varM.setVariantId(5001);
        varM.setAvailableQuantity(6);

        SaleItem varL = createSaleItem(501, "Kurti - L", 1, new BigDecimal("800.00"));
        varL.setVariantId(5002);
        varL.setAvailableQuantity(1);

        PromotionEngine.PromotionResult res = PromotionEngine.getInstance().applyPromotions(
                List.of(varM, varL), List.of(buy2Get1), evalDate, LocalTime.NOON);

        assertEquals(1, varM.getFreeQuantity());
        assertEquals(0, varL.getFreeQuantity());
        assertEquals(1, res.getTotalFreeQuantity());
    }

    @Test
    @DisplayName("Tenant-scoped offer cache isolates active promotions between tenants")
    void testMultiTenantCacheIsolation() throws Exception {
        LocalDate evalDate = LocalDate.of(2026, 12, 7);
        PromotionEngine engine = PromotionEngine.getInstance();
        engine.invalidateCache();

        java.sql.Connection mockConn = org.mockito.Mockito.mock(java.sql.Connection.class);
        java.sql.PreparedStatement stmt1 = org.mockito.Mockito.mock(java.sql.PreparedStatement.class);
        java.sql.PreparedStatement stmt2 = org.mockito.Mockito.mock(java.sql.PreparedStatement.class);
        java.sql.PreparedStatement targetStmt = org.mockito.Mockito.mock(java.sql.PreparedStatement.class);
        java.sql.ResultSet rs1 = org.mockito.Mockito.mock(java.sql.ResultSet.class);
        java.sql.ResultSet rs2 = org.mockito.Mockito.mock(java.sql.ResultSet.class);
        java.sql.ResultSet emptyTargetRs = org.mockito.Mockito.mock(java.sql.ResultSet.class);

        try (org.mockito.MockedStatic<com.saitech.pos.util.DatabaseUtil> dbUtil =
                     org.mockito.Mockito.mockStatic(com.saitech.pos.util.DatabaseUtil.class)) {
            dbUtil.when(com.saitech.pos.util.DatabaseUtil::getConnection).thenReturn(mockConn);
            org.mockito.Mockito.when(mockConn.prepareStatement(org.mockito.ArgumentMatchers.contains("FROM promotion_offer")))
                    .thenReturn(stmt1, stmt2);
            org.mockito.Mockito.when(mockConn.prepareStatement(org.mockito.ArgumentMatchers.contains("FROM promotion_offer_target")))
                    .thenReturn(targetStmt);
            org.mockito.Mockito.when(targetStmt.executeQuery()).thenReturn(emptyTargetRs);
            org.mockito.Mockito.when(emptyTargetRs.next()).thenReturn(false);

            org.mockito.Mockito.when(stmt1.executeQuery()).thenReturn(rs1);
            org.mockito.Mockito.when(rs1.next()).thenReturn(true, false);
            org.mockito.Mockito.when(rs1.getInt("id")).thenReturn(1001);
            org.mockito.Mockito.when(rs1.getString("name")).thenReturn("Tenant 1 Flat 100");
            org.mockito.Mockito.when(rs1.getString("offer_type")).thenReturn("FLAT_DISCOUNT");
            org.mockito.Mockito.when(rs1.getString("applies_to")).thenReturn("ALL_ITEMS");
            org.mockito.Mockito.when(rs1.getInt("buy_quantity")).thenReturn(1);
            org.mockito.Mockito.when(rs1.getInt("get_quantity")).thenReturn(0);
            org.mockito.Mockito.when(rs1.getBigDecimal("flat_discount_amount")).thenReturn(new BigDecimal("100.00"));
            org.mockito.Mockito.when(rs1.getString("applicable_days")).thenReturn("ALL");
            org.mockito.Mockito.when(rs1.getBoolean("is_active")).thenReturn(true);
            org.mockito.Mockito.when(rs1.getInt("tenant_id")).thenReturn(1);

            org.mockito.Mockito.when(stmt2.executeQuery()).thenReturn(rs2);
            org.mockito.Mockito.when(rs2.next()).thenReturn(true, false);
            org.mockito.Mockito.when(rs2.getInt("id")).thenReturn(2002);
            org.mockito.Mockito.when(rs2.getString("name")).thenReturn("Tenant 2 BOGO");
            org.mockito.Mockito.when(rs2.getString("offer_type")).thenReturn("BOGO");
            org.mockito.Mockito.when(rs2.getString("applies_to")).thenReturn("ALL_ITEMS");
            org.mockito.Mockito.when(rs2.getInt("buy_quantity")).thenReturn(1);
            org.mockito.Mockito.when(rs2.getInt("get_quantity")).thenReturn(1);
            org.mockito.Mockito.when(rs2.getString("applicable_days")).thenReturn("ALL");
            org.mockito.Mockito.when(rs2.getBoolean("is_active")).thenReturn(true);
            org.mockito.Mockito.when(rs2.getInt("tenant_id")).thenReturn(2);

            TenantContext.setCurrentTenantId(1);
            SaleItem t1Item = createSaleItem(10, "Shirt", 1, new BigDecimal("500.00"));
            PromotionEngine.PromotionResult t1Res = engine.applyPromotions(List.of(t1Item), evalDate, LocalTime.NOON);
            assertEquals("Tenant 1 Flat 100", t1Res.getFormattedSummary());
            assertEquals(0, t1Item.getFreeQuantity());
            assertEquals(0, new BigDecimal("100.00").compareTo(t1Item.getFlatDiscount()));

            TenantContext.setCurrentTenantId(2);
            SaleItem t2Item = createSaleItem(10, "Shirt", 1, new BigDecimal("500.00"));
            PromotionEngine.PromotionResult t2Res = engine.applyPromotions(List.of(t2Item), evalDate, LocalTime.NOON);
            assertEquals("Tenant 2 BOGO", t2Res.getFormattedSummary());
            assertEquals(1, t2Item.getFreeQuantity());
            assertEquals(0, BigDecimal.ZERO.compareTo(t2Item.getFlatDiscount()));

            // Tenant 1 remains cached with its own offer without querying DB again
            TenantContext.setCurrentTenantId(1);
            SaleItem t1Cached = createSaleItem(10, "Shirt", 1, new BigDecimal("500.00"));
            PromotionEngine.PromotionResult t1CachedRes = engine.applyPromotions(List.of(t1Cached), evalDate, LocalTime.NOON);
            assertEquals("Tenant 1 Flat 100", t1CachedRes.getFormattedSummary());
            org.mockito.Mockito.verify(mockConn, org.mockito.Mockito.times(2))
                    .prepareStatement(org.mockito.ArgumentMatchers.contains("FROM promotion_offer"));
        }
    }
}
