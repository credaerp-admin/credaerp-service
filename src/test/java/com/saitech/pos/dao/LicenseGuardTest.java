package com.saitech.pos.dao;

import com.saitech.pos.model.LicenseInfo;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class LicenseGuardTest {

    private LicenseDAO licenseDAO;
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
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockConnection.getAutoCommit()).thenReturn(true);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);

        licenseDAO = new LicenseDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetActiveLicense_ExpiredState() throws SQLException {
        // Mock a license that expired yesterday
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getDate("expiry_date")).thenReturn(java.sql.Date.valueOf(LocalDate.now().minusDays(1)));
        when(mockResultSet.getString("pharmacy_name")).thenReturn("Test Pharma");

        LicenseInfo license = licenseDAO.getActiveLicense();
        
        assertNotNull(license);
        assertTrue(license.getExpiryDate().isBefore(LocalDate.now()), "License should be reported as expired");
    }

    @Test
    void testGetActiveLicense_NotFound_ShouldReturnNull() throws SQLException {
        when(mockResultSet.next()).thenReturn(false);
        LicenseInfo license = licenseDAO.getActiveLicense();
        assertNull(license, "Should return null if no license is configured");
    }

    @Test
    void testSaveLicense_Persistence() throws SQLException {
        LicenseInfo info = new LicenseInfo();
        info.setPharmacyName("New Lab");
        info.setExpiryDate(LocalDate.now().plusYears(1));
        info.setLicenseKey("KEY-123");
        
        // Mock success for delete and insert
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        
        boolean success = licenseDAO.saveLicense(info);
        
        assertTrue(success);
        verify(mockConnection).setAutoCommit(false);
        verify(mockConnection).commit();
    }
}
