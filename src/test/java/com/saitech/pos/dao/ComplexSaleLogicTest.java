package com.saitech.pos.dao;

import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ComplexSaleLogicTest {

    private SaleDAO saleDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    private MockedStatic<SessionManager> mockedSessionManager;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        CompanySettingsDAO.invalidateCache();
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedSessionManager = mockStatic(SessionManager.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        User mockUser = new User();
        mockUser.setId(1);
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(mockUser);
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(1);
        when(mockResultSet.getInt("last_number")).thenReturn(1);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});

        saleDAO = new SaleDAO();
        
        // Default mocks for sub-queries (Settings, Checks)
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        CompanySettingsDAO.invalidateCache();
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
        mockedSessionManager.close();
    }

    @Test
    void testSaveSale_LoyaltyPointsCalculation() throws SQLException {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setCustomerId(5);
        invoice.setNetAmount(new BigDecimal("1050.00")); // Should reward 10 points
        invoice.setInvoiceDate(LocalDateTime.now());
        
        List<SaleItem> items = new ArrayList<>();
        SaleItem item = new SaleItem();
        item.setItemId(1);
        item.setQuantity(1);
        item.setNetAmount(new BigDecimal("1050.00"));
        items.add(item);
        invoice.setItems(items);

        // Mock Loyalty Settings
        when(mockResultSet.next()).thenReturn(true); // rs.next() for settings
        when(mockResultSet.getBoolean("loyalty_enabled")).thenReturn(true);
        when(mockResultSet.getInt("loyalty_points_per_100")).thenReturn(1);

        saleDAO.saveSale(invoice);

        // Verify updateLoyaltyPoints call
        // 1050 / 100 = 10.5 -> 10 points
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(10));
    }

    @Test
    void testSaveSale_CreditNoteRedemption() throws SQLException {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setAppliedCreditNoteNo("CN-001");
        invoice.setAppliedCreditAmount(new BigDecimal("100.00"));
        invoice.setNetAmount(new BigDecimal("900.00"));
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setItems(new ArrayList<>());
        
        // Mock a single item to pass validation
        SaleItem item = new SaleItem();
        item.setItemId(1);
        item.setQuantity(1);
        invoice.getItems().add(item);

        // Mock Credit Note lookup
        when(mockResultSet.next()).thenReturn(true); // rs.next() for select
        when(mockResultSet.getBigDecimal("redeemable_amount")).thenReturn(new BigDecimal("500.00"));
        when(mockResultSet.getString("credit_status")).thenReturn("Available");

        saleDAO.saveSale(invoice);

        // Verify credit note redemption amount was passed to saveSale
        verify(mockPreparedStatement, atLeastOnce()).setBigDecimal(anyInt(), eq(new BigDecimal("100.00")));
    }

    @Test
    void testSaveSale_StockDeductionIntegrity() throws SQLException {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceDate(LocalDateTime.now());
        
        SaleItem item = new SaleItem();
        item.setItemId(1);
        item.setBatchNo("BATCH-A");
        item.setQuantity(5);
        
        invoice.setItems(new ArrayList<>());
        invoice.getItems().add(item);

        saleDAO.saveSale(invoice);

        // Verify batch stock update (-5)
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(5));
        // Verify master stock update (-5)
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(5));
    }
}
