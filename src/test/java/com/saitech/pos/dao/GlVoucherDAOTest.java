package com.saitech.pos.dao;

import org.junit.jupiter.api.Test;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

public class GlVoucherDAOTest {

    @Test
    public void testInsertVoucherIfAbsent_UsesIdempotency() throws SQLException {
        // P0-3: Verify insertVoucherIfAbsent idempotency
        // The DAO method must use ON CONFLICT DO NOTHING to prevent duplicate GL postings.
        GlVoucherDAO dao = new GlVoucherDAO();
        Connection mockConn = mock(Connection.class);
        PreparedStatement mockPs = mock(PreparedStatement.class);
        ResultSet mockRs = mock(ResultSet.class);

        when(mockConn.prepareStatement(anyString())).thenReturn(mockPs);
        when(mockPs.executeQuery()).thenReturn(mockRs);
        when(mockRs.next()).thenReturn(true);
        when(mockRs.getInt(1)).thenReturn(999);

        GlVoucherDAO.GlLine line = new GlVoucherDAO.GlLine(1, new BigDecimal("100.00"), new BigDecimal("100.00"), "Notes");

        Integer resultId = dao.insertVoucherIfAbsent(mockConn, 1, LocalDate.now(), "SALE", "Narration", "SALE_INV_01", 1, "Ref123", 1, Collections.singletonList(line));

        assertEquals(999, resultId);
        
        // Verify the SQL uses ON CONFLICT DO NOTHING to ensure idempotency
        verify(mockConn).prepareStatement(argThat(sql -> 
            sql != null && sql.contains("ON CONFLICT") && sql.contains("DO NOTHING")
        ));
    }
}
