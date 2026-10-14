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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class SalesReturnLogicTest {

    private SaleDAO saleDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<SessionManager> mockedSessionManager;
    private MockedStatic<TenantContext> mockedTenantContext;
    private MockedStatic<GeneralLedgerService> mockedGlService;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;
    private ResultSet mockGeneratedKeys;

    @BeforeEach
    void setUp() throws SQLException {
        CompanySettingsDAO.invalidateCache();
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedSessionManager = mockStatic(SessionManager.class);
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedGlService = mockStatic(GeneralLedgerService.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);
        mockGeneratedKeys = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        
        User mockUser = new User();
        mockUser.setId(1);
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(mockUser);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockGeneratedKeys);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});
        when(mockGeneratedKeys.next()).thenReturn(true);
        when(mockGeneratedKeys.getInt(1)).thenReturn(501);

        saleDAO = new SaleDAO();
    }

    @AfterEach
    void tearDown() {
        CompanySettingsDAO.invalidateCache();
        mockedDatabaseUtil.close();
        mockedSessionManager.close();
        mockedTenantContext.close();
        mockedGlService.close();
    }

    @Test
    void testSaveReturn_CreditSale_BalanceDeduction() throws SQLException {
        // Setup SaleReturn
        SaleReturn sr = new SaleReturn();
        sr.setSalesId(101);
        sr.setReturnNo("RET-TEST-001");
        sr.setNetAmount(new BigDecimal("200.00"));
        sr.setTotalAmount(new BigDecimal("180.00"));
        sr.setTaxAmount(new BigDecimal("20.00"));
        sr.setReturnDate(LocalDateTime.now());
        
        SaleReturnItem item = new SaleReturnItem();
        item.setItemId(1);
        item.setSalesItemId(1);
        item.setBatchNo("B123");
        item.setQuantity(2);
        item.setPrice(new BigDecimal("100.00"));
        item.setMrp(new BigDecimal("100.00"));
        item.setNetAmount(new BigDecimal("200.00"));
        sr.setItems(Collections.singletonList(item));

        ResultSet mockSaleContext = mock(ResultSet.class);
        ResultSet mockSettings = mock(ResultSet.class);
        
        PreparedStatement mockSaleInvoiceLookupStmt = mock(PreparedStatement.class);
        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("SELECT") && sql.contains("sales_invoice")))).thenReturn(mockSaleInvoiceLookupStmt);
        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("SELECT") && sql.contains("sales_invoice")), anyInt())).thenReturn(mockSaleInvoiceLookupStmt);
        when(mockSaleInvoiceLookupStmt.executeQuery()).thenReturn(mockSaleContext);
        
        when(mockPreparedStatement.executeQuery()).thenReturn(mockSettings);
        when(mockSaleContext.next()).thenReturn(true);
        when(mockSaleContext.getInt("customer_id")).thenReturn(50);
        when(mockSaleContext.getString("payment_mode")).thenReturn("Credit");
        when(mockSaleContext.getBigDecimal("balance_amount")).thenReturn(new BigDecimal("250.00"));
        when(mockSettings.next()).thenReturn(false);

        PreparedStatement itemPs = mock(PreparedStatement.class);
        ResultSet itemRs = mock(ResultSet.class);
        when(itemRs.next()).thenReturn(true);
        when(itemRs.getBigDecimal("quantity")).thenReturn(new BigDecimal("10"));
        when(itemRs.getBigDecimal("loose_quantity")).thenReturn(BigDecimal.ZERO);
        when(itemRs.getBigDecimal("free_quantity")).thenReturn(BigDecimal.ZERO);
        when(itemRs.getBigDecimal("unit_ratio")).thenReturn(BigDecimal.ONE);
        when(itemPs.executeQuery()).thenReturn(itemRs);
        PreparedStatement priorPs = mock(PreparedStatement.class);
        ResultSet priorRs = mock(ResultSet.class);
        when(priorRs.next()).thenReturn(true);
        when(priorRs.getBigDecimal(1)).thenReturn(BigDecimal.ZERO);
        when(priorPs.executeQuery()).thenReturn(priorRs);
        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("FROM sales_item")))).thenReturn(itemPs);
        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("sales_return_item")))).thenReturn(priorPs);

        // Execute
        boolean result = saleDAO.saveReturn(sr, false);

        // Verify
        assertTrue(result);
        verify(mockConnection, atLeastOnce()).setAutoCommit(false);
        verify(mockConnection).commit();
        
        // Verify customer balance deduction
        verify(mockPreparedStatement, atLeastOnce()).setBigDecimal(eq(1), eq(new BigDecimal("200.00")));
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(50));
        
        // Verify stock update (quantity is added back)
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(2)); // batch qty increase
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(2)); // item stock increase
    }

    @Test
    void testSaveReturn_PartialReturn_StatusUpdate() throws SQLException {
        SaleReturn sr = new SaleReturn();
        sr.setSalesId(101);
        sr.setReturnNo("RET-TEST-002");
        sr.setNetAmount(new BigDecimal("50.00"));
        sr.setReturnDate(LocalDateTime.now());
        SaleReturnItem item = new SaleReturnItem();
        item.setItemId(1);
        item.setSalesItemId(1);
        item.setBatchNo("B123");
        item.setQuantity(1);
        item.setPrice(new BigDecimal("50.00"));
        item.setMrp(new BigDecimal("50.00"));
        item.setNetAmount(new BigDecimal("50.00"));
        sr.setItems(Collections.singletonList(item));

        ResultSet mockSaleContext = mock(ResultSet.class);
        PreparedStatement mockSaleInvoiceLookupStmt = mock(PreparedStatement.class);
        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("SELECT") && sql.contains("sales_invoice")))).thenReturn(mockSaleInvoiceLookupStmt);
        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("SELECT") && sql.contains("sales_invoice")), anyInt())).thenReturn(mockSaleInvoiceLookupStmt);
        when(mockSaleInvoiceLookupStmt.executeQuery()).thenReturn(mockSaleContext);
        
        when(mockSaleContext.next()).thenReturn(true);
        when(mockSaleContext.getInt("customer_id")).thenReturn(0);
        when(mockSaleContext.getString("payment_mode")).thenReturn("Cash");
        when(mockSaleContext.getBigDecimal("balance_amount")).thenReturn(BigDecimal.ZERO);

        PreparedStatement itemPs = mock(PreparedStatement.class);
        ResultSet itemRs = mock(ResultSet.class);
        when(itemRs.next()).thenReturn(true);
        when(itemRs.getBigDecimal("quantity")).thenReturn(new BigDecimal("10"));
        when(itemRs.getBigDecimal("loose_quantity")).thenReturn(BigDecimal.ZERO);
        when(itemRs.getBigDecimal("free_quantity")).thenReturn(BigDecimal.ZERO);
        when(itemRs.getBigDecimal("unit_ratio")).thenReturn(BigDecimal.ONE);
        when(itemPs.executeQuery()).thenReturn(itemRs);
        PreparedStatement priorPs = mock(PreparedStatement.class);
        ResultSet priorRs = mock(ResultSet.class);
        when(priorRs.next()).thenReturn(true);
        when(priorRs.getBigDecimal(1)).thenReturn(BigDecimal.ZERO);
        when(priorPs.executeQuery()).thenReturn(priorRs);
        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("FROM sales_item")))).thenReturn(itemPs);
        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("sales_return_item")))).thenReturn(priorPs);

        // Execute partial return
        boolean result = saleDAO.saveReturn(sr, true);

        assertTrue(result);
        // Verify invoice status updated to "Partial Return"
        verify(mockPreparedStatement, atLeastOnce()).setString(eq(1), eq("Partial Return"));
    }
}
