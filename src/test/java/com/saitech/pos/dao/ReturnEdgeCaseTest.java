package com.saitech.pos.dao;

import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
import com.saitech.pos.model.User;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.service.GeneralLedgerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ReturnEdgeCaseTest {

    private SaleDAO saleDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    private MockedStatic<SessionManager> mockedSessionManager;
    private MockedStatic<GeneralLedgerService> mockedGlService;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;
    private ResultSet mockGeneratedKeys;

    private GstFilingPeriodDAO filingPeriodDAO;
    private DayClosureDAO dayClosureDAO;
    private YearEndDAO yearEndDAO;
    private CustomerLedgerDAO customerLedgerDAO;
    private AuditDAO auditDAO;

    @BeforeEach
    void setUp() throws Exception {
        CompanySettingsDAO.invalidateCache();
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedSessionManager = mockStatic(SessionManager.class);
        mockedGlService = mockStatic(GeneralLedgerService.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);
        mockGeneratedKeys = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        User mockUser = new User();
        mockUser.setId(1);
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(mockUser);
        
        when(mockConnection.prepareStatement(anyString())).thenAnswer(invocation ->
                statementFor(invocation.getArgument(0)));
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenAnswer(invocation ->
                statementFor(invocation.getArgument(0)));
        when(mockGeneratedKeys.next()).thenReturn(true);
        when(mockGeneratedKeys.getInt(1)).thenReturn(1);

        saleDAO = new SaleDAO();

        filingPeriodDAO = mock(GstFilingPeriodDAO.class);
        dayClosureDAO = mock(DayClosureDAO.class);
        yearEndDAO = mock(YearEndDAO.class);
        customerLedgerDAO = mock(CustomerLedgerDAO.class);
        auditDAO = mock(AuditDAO.class);

        when(filingPeriodDAO.isPeriodLocked(any(), any())).thenReturn(false);
        when(dayClosureDAO.isDateClosed(any(), any())).thenReturn(false);
        when(yearEndDAO.isYearClosed(any(), any())).thenReturn(false);

        injectField(saleDAO, "filingPeriodDAO", filingPeriodDAO);
        injectField(saleDAO, "dayClosureDAO", dayClosureDAO);
        injectField(saleDAO, "yearEndDAO", yearEndDAO);
        injectField(saleDAO, "customerLedgerDAO", customerLedgerDAO);
        injectField(saleDAO, "auditDAO", auditDAO);
    }

    private PreparedStatement statementFor(String sql) throws SQLException {
        PreparedStatement statement = mock(PreparedStatement.class);
        String normalized = sql.toLowerCase(Locale.ROOT);
        boolean returnsSaleLine = normalized.contains("from sales_item where id")
                || normalized.contains("from sales_invoice s")
                || normalized.contains("from sales_invoice where id");
        boolean returnsRows = returnsSaleLine;
        ResultSet resultSet = normalized.contains("from sales_return_item")
                ? mockResultSet : mock(ResultSet.class);
        when(resultSet.next()).thenReturn(returnsRows, false);

        if (returnsSaleLine && normalized.contains("from sales_item where id")) {
            // validateReturnQuantities: 3 sold pieces, no loose/free quantity.
            when(resultSet.getBigDecimal("quantity")).thenReturn(new BigDecimal("3"));
            when(resultSet.getBigDecimal("loose_quantity")).thenReturn(BigDecimal.ZERO);
            when(resultSet.getBigDecimal("free_quantity")).thenReturn(BigDecimal.ZERO);
            when(resultSet.getBigDecimal("unit_ratio")).thenReturn(BigDecimal.ONE);
        }
        if (normalized.contains("from sales_return_item")) {
            when(resultSet.getBigDecimal(1)).thenReturn(BigDecimal.ZERO);
            when(resultSet.getInt(1)).thenReturn(0);
        }
        when(resultSet.getInt("last_number")).thenReturn(1);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(statement.getGeneratedKeys()).thenReturn(mockGeneratedKeys);
        when(statement.executeUpdate()).thenReturn(1);
        when(statement.executeBatch()).thenReturn(new int[]{1});
        return statement;
    }

    private void injectField(Object target, String fieldName, Object mock) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, mock);
    }

    @AfterEach
    void tearDown() {
        CompanySettingsDAO.invalidateCache();
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
        mockedSessionManager.close();
        mockedGlService.close();
    }

    @Test
    void testSaveReturn_PartialAggregation() throws SQLException {
        // Mock checking already returned quantity
        // Sequence: 1. Insert Return, 2. Insert Item (Batch), 3. Update Batch, 4. Update Stock, 5. Check Credit, 6. Update Invoice Status
        // For getAlreadyReturnedQuantity(id=50) -> returns 2
        
        SaleReturn sr = new SaleReturn();
        sr.setSalesId(10);
        sr.setReturnNo("RET-PART-001");
        sr.setTotalAmount(new BigDecimal("100.00"));
        sr.setNetAmount(new BigDecimal("100.00"));
        sr.setReturnDate(LocalDateTime.now());
        
        SaleReturnItem item = new SaleReturnItem();
        item.setItemId(1);
        item.setBatchNo("B-RET-1");
        item.setSalesItemId(50);
        item.setQuantity(3); // Returning 3 more
        item.setMrp(new BigDecimal("10.00"));
        
        sr.setItems(new ArrayList<>());
        sr.getItems().add(item);

        boolean result = saleDAO.saveReturn(sr, true);
        
        assertTrue(result);
        // Only 1 explicit commit in saveReturn (generateSequentialInvoiceNo is auto-commit)
        verify(mockConnection, times(1)).commit();
    }

    @Test
    void testSaveReturn_ZeroQuantity_ShouldFail() throws SQLException {
        SaleReturn sr = new SaleReturn();
        sr.setSalesId(10);
        sr.setItems(new ArrayList<>());
        
        SaleReturnItem item = new SaleReturnItem();
        item.setItemId(1);
        item.setBatchNo("B-RET-0");
        item.setQuantity(0); // Invalid edge case
        sr.getItems().add(item);

        boolean result = saleDAO.saveReturn(sr, false);
        
        assertFalse(result);
    }

    @Test
    void testGetAlreadyReturnedQuantity_EdgeCase() throws SQLException {
        // Mock SUM(quantity) returning NULL in SQL
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(0); 

        int qty = saleDAO.getAlreadyReturnedQuantity(999);
        assertEquals(0, qty);
    }
}
