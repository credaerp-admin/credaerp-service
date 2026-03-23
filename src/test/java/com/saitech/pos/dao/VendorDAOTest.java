package com.saitech.pos.dao;

import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class VendorDAOTest {

    private VendorDAO vendorDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);

        vendorDAO = new VendorDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetAllVendors() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("name")).thenReturn("Vendor A");

        List<Vendor> vendors = vendorDAO.getAllVendors();

        assertFalse(vendors.isEmpty());
        assertEquals("Vendor A", vendors.get(0).getName());
    }

    @Test
    void testSaveVendor_Update() throws SQLException {
        Vendor vendor = new Vendor();
        vendor.setId(1);
        vendor.setName("Updated Vendor");

        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        boolean success = vendorDAO.saveVendor(vendor);
        assertTrue(success);
        verify(mockPreparedStatement).executeUpdate();
    }

    @Test
    void testUpdateOutstandingBalance() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        boolean success = vendorDAO.updateOutstandingBalance(1, new java.math.BigDecimal("100.00"));

        assertTrue(success);
        verify(mockPreparedStatement).executeUpdate();
    }

    @Test
    void testSaveVendorUpdateDoesNotMutateOpeningBalance() throws SQLException {
        Vendor vendor = new Vendor();
        vendor.setId(7);
        vendor.setName("Existing Vendor");
        vendor.setOpeningBalance(new java.math.BigDecimal("250.00"));
        vendor.setCreditLimit(new java.math.BigDecimal("5000.00"));

        AtomicReference<String> capturedSql = new AtomicReference<>();
        when(mockConnection.prepareStatement(anyString())).thenAnswer(invocation -> {
            capturedSql.set(invocation.getArgument(0));
            return mockPreparedStatement;
        });
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        boolean success = vendorDAO.saveVendor(vendor);

        assertTrue(success);
        assertNotNull(capturedSql.get());
        assertFalse(capturedSql.get().contains("opening_balance"));
    }
}
