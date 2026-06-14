package com.saitech.pos.dao;

import com.saitech.pos.model.Tax;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.QueryResultCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class CacheInvalidationTest {

    private TaxDAO taxDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        QueryResultCache.getInstance().clearAll();
        
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);

        taxDAO = new TaxDAO();
        // TaxDAO has a class-level STATIC_CACHE; clear it so every test starts from an empty cache
        taxDAO.invalidateTaxCache();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
        QueryResultCache.getInstance().clearAll();
    }

    @Test
    void testTaxCacheHit() throws SQLException {
        // Setup database result
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("name")).thenReturn("GST 18%");
        when(mockResultSet.getBigDecimal("percentage")).thenReturn(new BigDecimal("18.00"));

        // First call - should hit DB
        List<Tax> results1 = taxDAO.getAll();
        assertEquals(1, results1.size());
        verify(mockConnection, times(1)).prepareStatement(anyString());

        // Second call - should hit CACHE, NOT DB
        List<Tax> results2 = taxDAO.getAll();
        assertEquals(1, results2.size());
        // Still only 1 call to prepareStatement total
        verify(mockConnection, times(1)).prepareStatement(anyString());
    }

    @Test
    void testTaxCacheInvalidationOnSave() throws SQLException {
        // Setup database result for getAll
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("name")).thenReturn("GST 18%");

        // Cache it
        taxDAO.getAll();
        verify(mockConnection, times(1)).prepareStatement(anyString());

        // Setup for save (INSERT)
        Tax newTax = new Tax();
        newTax.setName("GST 5%");
        newTax.setPercentage(new BigDecimal("5.00"));
        
        PreparedStatement mockInsertPs = mock(PreparedStatement.class);
        ResultSet mockKeysRs = mock(ResultSet.class);
        
        when(mockConnection.prepareStatement(contains("INSERT"), eq(Statement.RETURN_GENERATED_KEYS))).thenReturn(mockInsertPs);
        when(mockInsertPs.executeUpdate()).thenReturn(1);
        when(mockInsertPs.getGeneratedKeys()).thenReturn(mockKeysRs);
        when(mockKeysRs.next()).thenReturn(true);
        when(mockKeysRs.getInt(1)).thenReturn(5);

        // Save should invalidate cache
        taxDAO.save(newTax);

        // Third call - should hit DB again because cache was invalidated
        when(mockResultSet.next()).thenReturn(true, false); // Reset RS for another run
        taxDAO.getAll();
        
        // Total DB calls for SELECT should be 2 now
        verify(mockConnection, times(2)).prepareStatement(argThat(s -> s.contains("SELECT")));
    }
}
