package com.saitech.pos.dao;

import com.saitech.pos.model.*;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.service.GeneralLedgerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.Collections;
import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PurchaseReturnLogicTest {

    private PurchaseReturnDAO purchaseReturnDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<SessionManager> mockedSessionManager;
    private MockedStatic<TenantContext> mockedTenantContext;
    private MockedStatic<GeneralLedgerService> mockedGlService;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws Exception {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedSessionManager = mockStatic(SessionManager.class);
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedGlService = mockStatic(GeneralLedgerService.class);

        mockConnection = mock(Connection.class);
        
        // Preflight Prepared Statement & ResultSet (unlocked / open)
        PreparedStatement preFlightPs = mock(PreparedStatement.class);
        ResultSet preFlightRs = mock(ResultSet.class);
        when(preFlightRs.next()).thenReturn(false);
        when(preFlightPs.executeQuery()).thenReturn(preFlightRs);

        // Quantity Check Prepared Statement & ResultSet
        PreparedStatement qtyPs = mock(PreparedStatement.class);
        ResultSet qtyRs = mock(ResultSet.class);
        when(qtyRs.next()).thenReturn(true, false);
        // The arithmetic query returns NUMERIC; mirror the production JDBC type.
        when(qtyRs.getBigDecimal("invoiced_qty")).thenReturn(new BigDecimal("10"));
        when(qtyRs.getBigDecimal("adjusted_qty")).thenReturn(BigDecimal.ZERO);
        when(qtyPs.executeQuery()).thenReturn(qtyRs);

        // Counter Prepared Statement & ResultSet
        PreparedStatement counterPs = mock(PreparedStatement.class);
        ResultSet counterRs = mock(ResultSet.class);
        when(counterRs.next()).thenReturn(true, false);
        when(counterRs.getInt("last_number")).thenReturn(1);
        when(counterPs.executeQuery()).thenReturn(counterRs);

        // Default Prepared Statement (Generated Keys & other writes)
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt(1)).thenReturn(999); // returnId
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        
        User mockUser = new User();
        mockUser.setId(1);
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(mockUser);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        // Direct prepared statements appropriately based on SQL queries
        when(mockConnection.prepareStatement(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("gst_filing_period") || sql.contains("day_closure") || sql.contains("financial_year_closure")) {
                return preFlightPs;
            }
            if (sql.contains("invoiced_qty")) {
                return qtyPs;
            }
            if (sql.contains("invoice_counter")) {
                return counterPs;
            }
            return mockPreparedStatement;
        });

        when(mockConnection.prepareStatement(anyString(), anyInt())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("gst_filing_period") || sql.contains("day_closure") || sql.contains("financial_year_closure")) {
                return preFlightPs;
            }
            if (sql.contains("invoiced_qty")) {
                return qtyPs;
            }
            if (sql.contains("invoice_counter")) {
                return counterPs;
            }
            return mockPreparedStatement;
        });

        purchaseReturnDAO = new PurchaseReturnDAO();
        // This test isolates return orchestration. Keep the ledger boundary
        // mocked so a JDBC ResultSet fixture is not mistaken for a live ledger.
        VendorLedgerDAO vendorLedgerDAO = mock(VendorLedgerDAO.class);
        when(vendorLedgerDAO.postEntry(any(Connection.class), any(VendorLedgerEntry.class))).thenReturn(true);
        Field ledgerField = PurchaseReturnDAO.class.getDeclaredField("vendorLedgerDAO");
        ledgerField.setAccessible(true);
        ledgerField.set(purchaseReturnDAO, vendorLedgerDAO);
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedSessionManager.close();
        mockedTenantContext.close();
        mockedGlService.close();
    }

    @Test
    void testSaveReturn_VendorBalanceDeduction() throws SQLException {
        // Setup PurchaseReturn
        PurchaseReturn pr = new PurchaseReturn();
        pr.setVendorId(200);
        pr.setReturnDate(LocalDateTime.now());
        pr.setNetAmount(new BigDecimal("500.00"));
        pr.setTotalAmount(new BigDecimal("450.00"));
        pr.setTaxAmount(new BigDecimal("50.00"));
        pr.setPurchaseId(50);
        
        PurchaseReturnItem item = new PurchaseReturnItem();
        item.setPurchaseItemId(501);
        item.setItemId(10);
        item.setBatchNo("BATCH-X");
        item.setQuantity(5);
        item.setNetAmount(new BigDecimal("500.00"));
        pr.setItems(Collections.singletonList(item));

        // Execute
        int result = purchaseReturnDAO.saveReturn(pr);

        // Verify
        assertTrue(result > 0);
        verify(mockConnection, atLeastOnce()).setAutoCommit(false);
        // Only 1 explicit commit() is called in saveReturn (the sequence generation uses auto-commit)
        verify(mockConnection, times(1)).commit();
        
        // Verify stock deduction (quantity is subtracted)
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(5)); 
        
        // Verify vendor balance update check (via mockPreparedStatement)
        verify(mockPreparedStatement, atLeastOnce()).setBigDecimal(anyInt(), eq(new BigDecimal("500.00")));
    }
}
