package com.saitech.pos.service;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ScheduledDrugRegisterServiceTest {

    private MockedStatic<TenantContext> mockedTenantContext;
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
    }

    @AfterEach
    void tearDown() {
        mockedTenantContext.close();
    }

    @Test
    void testValidatePreSaleMissingFields() {
        SaleInvoice invoice = new SaleInvoice();
        List<SaleItem> items = new ArrayList<>();
        
        SaleItem item = new SaleItem();
        item.setItemName("Tramadol");
        item.setDrugScheduleName("H1");
        item.setBatchNo(""); // Missing batch no
        items.add(item);
        invoice.setItems(items);

        // Missing doctor, patient name, doctor reg, etc.
        List<String> errors = ScheduledDrugRegisterService.validatePreSale(invoice);
        assertFalse(errors.isEmpty());
        assertTrue(errors.stream().anyMatch(e -> e.contains("Batch number is mandatory")));
        assertTrue(errors.stream().anyMatch(e -> e.contains("doctor name is mandatory")));
        assertTrue(errors.stream().anyMatch(e -> e.contains("Patient name is mandatory")));
    }

    @Test
    void testValidatePreSaleSuccess() {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setDoctorName("Dr. Smith");
        invoice.setDoctorRegistrationNo("REG12345");
        invoice.setPatientName("John Doe");
        invoice.setCustomerAddress("123 Street");
        invoice.setRxNumber("RX-789");
        invoice.setPrescriptionDate(LocalDate.now());

        List<SaleItem> items = new ArrayList<>();
        SaleItem item = new SaleItem();
        item.setItemName("Tramadol");
        item.setItemId(101);
        item.setDrugScheduleName("H");
        item.setBatchNo("B123");
        items.add(item);
        invoice.setItems(items);

        List<String> errors = ScheduledDrugRegisterService.validatePreSale(invoice);
        assertTrue(errors.isEmpty(), "Should not have any errors when all fields are provided");
    }

    @Test
    void testPostSaleEntries() throws SQLException {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setCreatedBy(1);
        invoice.setInvoiceNo("INV-001");
        invoice.setPatientName("John Doe");
        invoice.setCustomerName("John Doe");
        invoice.setDoctorName("Dr. Smith");
        invoice.setDoctorRegistrationNo("REG12345");
        invoice.setCustomerAddress("123 Street");
        invoice.setRxNumber("RX-001");
        invoice.setPrescriptionDate(LocalDate.now());

        List<SaleItem> items = new ArrayList<>();
        SaleItem item = new SaleItem();
        item.setItemId(101);
        item.setItemName("Tramadol");
        item.setDrugScheduleName("H1");
        item.setBatchNo("B123");
        item.setQuantity(5);
        items.add(item);
        invoice.setItems(items);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockResultSet.next()).thenReturn(true);

        ScheduledDrugRegisterService.postSaleEntries(mockConnection, invoice, 100);

        // Verify that the insert statement was prepared and executed
        verify(mockConnection, atLeastOnce()).prepareStatement(anyString());
        verify(mockPreparedStatement, atLeastOnce()).executeUpdate();
    }

    @Test
    void testPostCancellationVoid() throws SQLException {
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt(1)).thenReturn(1);

        ScheduledDrugRegisterService.postCancellationVoid(mockConnection, 100, "Cancelled", 1);

        // Verify UPDATE query is executed for soft voiding
        verify(mockConnection, atLeastOnce()).prepareStatement(anyString());
        verify(mockPreparedStatement, atLeastOnce()).executeUpdate();
    }
}
