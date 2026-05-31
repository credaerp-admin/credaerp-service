package com.saitech.pos.dao;

import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.service.GeneralLedgerService;
import com.saitech.pos.util.DatabaseUtil;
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
import java.time.LocalDateTime;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TransactionRollbackTest {

    private SaleDAO saleDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    private MockedStatic<SessionManager> mockedSessionManager;
    private MockedStatic<GeneralLedgerService> mockedGlService;

    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws Exception {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedGlService = mockStatic(GeneralLedgerService.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);

        com.saitech.pos.model.User mockUser = new com.saitech.pos.model.User();
        mockUser.setId(1);
        mockedSessionManager = mockStatic(SessionManager.class);
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(mockUser);
        mockedSessionManager.when(SessionManager::isTrainingMode).thenReturn(false);

        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);

        // Silence GL posting — real GL lookup would fail against mock connection
        mockedGlService.when(() -> GeneralLedgerService.tryPostSaleVoucher(
                any(Connection.class), any(), anyInt(), anyString()))
                .then(inv -> null);

        saleDAO = new SaleDAO();

        // ── Inject mock child DAOs to prevent real-DB calls ─────────────────
        // Without this, DayClosureDAO/YearEndDAO/GstFilingPeriodDAO would issue
        // SELECT queries against the mock connection and return wrong values
        // (today's date IS already closed in the real DB from previous tests).
        GstFilingPeriodDAO mockFilingPeriodDAO = mock(GstFilingPeriodDAO.class);
        DayClosureDAO mockDayClosureDAO = mock(DayClosureDAO.class);
        YearEndDAO mockYearEndDAO = mock(YearEndDAO.class);
        CustomerLedgerDAO mockCustomerLedgerDAO = mock(CustomerLedgerDAO.class);
        AuditDAO mockAuditDAO = mock(AuditDAO.class);

        // Stub the 2-arg (Connection, LocalDate) overloads used by SaleDAO.saveSaleTransaction
        when(mockFilingPeriodDAO.isPeriodLocked(any(Connection.class), any(LocalDate.class))).thenReturn(false);
        when(mockDayClosureDAO.isDateClosed(any(Connection.class), any(LocalDate.class))).thenReturn(false);
        when(mockYearEndDAO.isYearClosed(any(Connection.class), any(LocalDate.class))).thenReturn(false);
        when(mockCustomerLedgerDAO.postEntry(any(Connection.class), any())).thenReturn(true);

        injectField(saleDAO, "filingPeriodDAO", mockFilingPeriodDAO);
        injectField(saleDAO, "dayClosureDAO", mockDayClosureDAO);
        injectField(saleDAO, "yearEndDAO", mockYearEndDAO);
        injectField(saleDAO, "customerLedgerDAO", mockCustomerLedgerDAO);
        injectField(saleDAO, "auditDAO", mockAuditDAO);
    }

    private void injectField(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }

    @AfterEach
    void tearDown() {
        mockedGlService.close();
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
        mockedSessionManager.close();
    }

    @Test
    void testSaveSale_RollbackOnItemFailure() throws SQLException {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setNetAmount(new BigDecimal("100.00"));
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setItems(new ArrayList<>());

        SaleItem item = new SaleItem();
        item.setItemId(1);
        item.setQuantity(5);
        invoice.getItems().add(item);

        // Mock success for invoice insert, then failure for subsequent operations (like item insert)
        when(mockPreparedStatement.executeUpdate()).thenReturn(1).thenThrow(new SQLException("Item insert failure"));
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(500); // Invoice ID

        int invoiceId = saleDAO.saveSale(invoice);

        assertEquals(0, invoiceId, "Sale should fail if item processing fails");
        verify(mockConnection, times(1)).setAutoCommit(false);
        verify(mockConnection).rollback();
    }

    @Test
    void testSaveSale_CommitOnSuccess() throws SQLException {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setNetAmount(new BigDecimal("100.00"));
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setItems(new ArrayList<>());
        SaleItem item = new SaleItem();
        item.setItemId(1);
        item.setQuantity(1);
        invoice.getItems().add(item);

        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(500);
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});

        int invoiceId = saleDAO.saveSale(invoice);

        assertEquals(500, invoiceId);
        verify(mockConnection, times(1)).setAutoCommit(false);
        verify(mockConnection, times(1)).commit();
    }
}
