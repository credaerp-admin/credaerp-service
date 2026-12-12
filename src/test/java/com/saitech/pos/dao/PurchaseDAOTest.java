package com.saitech.pos.dao;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.User;
import com.saitech.pos.service.GeneralLedgerService;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PurchaseDAOTest {

    private PurchaseDAO purchaseDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<SessionManager> mockedSessionManager;
    private MockedStatic<TenantContext> mockedTenantContext;
    private MockedStatic<GeneralLedgerService> mockedGlService;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedSessionManager = mockStatic(SessionManager.class);
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedGlService = mockStatic(GeneralLedgerService.class);
        // Stub GL posting as a no-op — the mock connection has no real GL accounts
        mockedGlService.when(() -> GeneralLedgerService.tryPostPurchaseVoucher(
                any(), any(), anyInt())).then(inv -> null);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        
        User mockUser = new User();
        mockUser.setId(1);
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(mockUser);
        mockedSessionManager.when(SessionManager::isTrainingMode).thenReturn(false);
        mockedSessionManager.when(SessionManager::getBaseTenantId).thenReturn(1);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        // ── Pre-seed CompanySettingsDAO static cache (tenant 1) ──────────────
        // This prevents getCachedSettings() from making its own DB call inside
        // savePurchase(), which would consume ResultSet tokens from the shared mock.
        seedCompanySettingsCache(1);

        // ── Common mock behavior for DB interactions ──────────────────────────
        // ResultSet call sequence (in order of execution in savePurchase path):
        //  1. psInvoice.getGeneratedKeys() -> rs.next() = true  -> getInt(1) = 1 (invoiceId)
        //  2. psInvoice.getGeneratedKeys() -> rs.next() = false (end of keys)
        //  3. upsertItemBatch SELECT -> rs.next() = false (no existing batch, go to INSERT)
        //  4. upsertItemBatch INSERT RETURNING -> rs.next() = true -> getInt(1) = 501 (batchId)
        //  5. upsertItemBatch INSERT RETURNING -> rs.next() = false (end)
        when(mockConnection.getAutoCommit()).thenReturn(true);
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false, true, false);
        when(mockResultSet.getInt(1)).thenReturn(1, 501);
        when(mockResultSet.getInt("id")).thenReturn(501);

        purchaseDAO = new PurchaseDAO();
        // Default to successful batch execution to avoid NPE in ensureBatchUpdateSucceeded
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});

        // Mock internal DAOs to isolate database queries
        GstFilingPeriodDAO filingPeriodDAO = mock(GstFilingPeriodDAO.class);
        DayClosureDAO dayClosureDAO = mock(DayClosureDAO.class);
        YearEndDAO yearEndDAO = mock(YearEndDAO.class);
        VendorDAO vendorDAO = mock(VendorDAO.class);
        CompanySettingsDAO companySettingsDAO = mock(CompanySettingsDAO.class);
        VendorLedgerDAO vendorLedgerDAO = mock(VendorLedgerDAO.class);
        ShortageDAO shortageDAO = mock(ShortageDAO.class);
        AdvanceOrderDAO advanceOrderDAO = mock(AdvanceOrderDAO.class);
        AuditDAO auditDAO = mock(AuditDAO.class);

        when(filingPeriodDAO.isPeriodLocked(any())).thenReturn(false);
        when(dayClosureDAO.isDateClosed(any())).thenReturn(false);
        when(yearEndDAO.isYearClosed(any())).thenReturn(false);
        when(vendorDAO.getVendorById(anyInt())).thenReturn(new com.saitech.pos.model.Vendor());
        when(vendorDAO.syncOutstandingBalance(any(), anyInt())).thenReturn(true);
        when(companySettingsDAO.getSettings()).thenReturn(new com.saitech.pos.model.CompanySettings());
        when(vendorLedgerDAO.postEntry(any(), any())).thenReturn(true);
        when(shortageDAO.fulfillShortagesFromPurchase(any(), anyInt(), anyInt(), any())).thenReturn(Collections.emptyList());

        setField(purchaseDAO, "filingPeriodDAO", filingPeriodDAO);
        setField(purchaseDAO, "dayClosureDAO", dayClosureDAO);
        setField(purchaseDAO, "yearEndDAO", yearEndDAO);
        setField(purchaseDAO, "vendorDAO", vendorDAO);
        setField(purchaseDAO, "companySettingsDAO", companySettingsDAO);
        setField(purchaseDAO, "vendorLedgerDAO", vendorLedgerDAO);
        setField(purchaseDAO, "shortageDAO", shortageDAO);
        setField(purchaseDAO, "advanceOrderDAO", advanceOrderDAO);
        setField(purchaseDAO, "auditDAO", auditDAO);
    }

    private void setField(Object target, String fieldName, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(target, value);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Pre-seed the CompanySettingsDAO static tenant cache so that getCachedSettings()
     * never hits the database during unit tests (avoiding ResultSet token exhaustion).
     */
    @SuppressWarnings("unchecked")
    private void seedCompanySettingsCache(int tenantId) {
        try {
            CompanySettings settings = new CompanySettings();
            settings.setValuationMethod("WEIGHTED_AVERAGE");
            settings.setCompositionScheme(false);
            settings.setGstRegistered(true);
            settings.setFinancialYearStart(4);

            Field cacheField = CompanySettingsDAO.class.getDeclaredField("tenantCache");
            cacheField.setAccessible(true);
            Map<Integer, CompanySettings> cache = (Map<Integer, CompanySettings>) cacheField.get(null);
            cache.put(tenantId, settings);

            Field expiryField = CompanySettingsDAO.class.getDeclaredField("cacheExpiryMap");
            expiryField.setAccessible(true);
            Map<Integer, Long> expiryMap = (Map<Integer, Long>) expiryField.get(null);
            // Set expiry 1 hour in the future so the cache is always valid during the test
            expiryMap.put(tenantId, System.currentTimeMillis() + 3_600_000L);
        } catch (Exception e) {
            throw new RuntimeException("Failed to seed CompanySettingsDAO cache for test isolation", e);
        }
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedSessionManager.close();
        mockedTenantContext.close();
        mockedGlService.close();
    }

    @Test
    void testSavePurchase_Success() throws SQLException {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setInvoiceNo("PUR-001");
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setTotalAmount(new BigDecimal("500.00"));
        invoice.setNetAmount(new BigDecimal("550.00"));
        invoice.setTaxAmount(new BigDecimal("50.00"));
        
        PurchaseItem item = new PurchaseItem();
        item.setItemId(1);
        item.setBatchNo("B123");
        item.setHsnCode("12345678");
        item.setExpiryDate(LocalDate.now().plusYears(2));
        item.setQuantity(100);
        item.setFreeQuantity(10); // 10 free items
        item.setPurchaseRate(new BigDecimal("5.00"));
        item.setMrp(new BigDecimal("7.00"));
        invoice.setItems(Collections.singletonList(item));

        int result = purchaseDAO.savePurchase(invoice);

        assertEquals(1, result);
        verify(mockConnection).setAutoCommit(false);
        verify(mockConnection).commit();
        
        // Verify total stock calculation (qty + freeQty)
        // Note: item_batch is psBatch, item is psUpdateMaster
        verify(mockPreparedStatement, atLeastOnce()).setInt(anyInt(), eq(110));
    }

    @Test
    void testSavePurchase_RejectsInvalidLineValues() throws SQLException {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setInvoiceNo("PUR-002");
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setTotalAmount(new BigDecimal("0.00"));
        invoice.setNetAmount(new BigDecimal("0.00"));
        invoice.setTaxAmount(BigDecimal.ZERO);

        PurchaseItem item = new PurchaseItem();
        item.setItemId(1);
        item.setBatchNo(" ");
        item.setExpiryDate(LocalDate.now().minusMonths(1)); // Valid date but other fields invalid
        item.setQuantity(0);
        item.setFreeQuantity(-1);
        item.setPurchaseRate(BigDecimal.ZERO);
        item.setMrp(new BigDecimal("-1.00"));
        item.setDiscountPercent(new BigDecimal("101.00"));
        invoice.setItems(Collections.singletonList(item));

        int result = purchaseDAO.savePurchase(invoice);

        assertEquals(0, result);
        verify(mockConnection).setAutoCommit(false);
        verify(mockConnection, times(1)).rollback(); // Only one rollback from the wrapper
        verify(mockConnection, never()).commit();
    }

    @Test
    void testSavePurchase_VariantStockInward_Success() throws SQLException {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setInvoiceNo("PUR-VAR-001");
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setTotalAmount(new BigDecimal("1200.00"));
        invoice.setNetAmount(new BigDecimal("1260.00"));
        invoice.setTaxAmount(new BigDecimal("60.00"));

        PurchaseItem item = new PurchaseItem();
        item.setItemId(10);
        item.setVariantId(42);
        item.setItemName("Cotton Shirt [L / Blue]");
        item.setBatchNo("SHIRT-BLU-L");
        item.setHsnCode("620520");
        item.setExpiryDate(LocalDate.now().plusYears(2));
        item.setQuantity(24);
        item.setFreeQuantity(0);
        item.setPurchaseRate(new BigDecimal("50.00"));
        item.setMrp(new BigDecimal("99.00"));
        invoice.setItems(Collections.singletonList(item));

        int result = purchaseDAO.savePurchase(invoice);

        assertEquals(1, result);
        verify(mockConnection).setAutoCommit(false);
        verify(mockConnection).commit();

        // Verify variantId was set on psItem
        verify(mockPreparedStatement).setObject(eq(4), eq(42));
        // Verify variant stock adjustment was called with variantId 42 and qty 24
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(24));
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(2), eq(42));
    }
}
