package com.saitech.pos.service;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ItemVariantDAO;
import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.RetailAssistantBill;
import com.saitech.pos.model.RetailAssistantBillLine;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.util.FeatureFlags;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RetailAssistantBillConversionServiceTest {
    private ItemDAO itemDAO;
    private ItemVariantDAO variantDAO;
    private CustomerDAO customerDAO;
    private SaleService saleService;
    private TaxCalculationService taxService;

    @BeforeEach
    void retailMode() {
        FeatureFlags.init(BusinessVertical.CLOTHING);
        itemDAO = mock(ItemDAO.class);
        variantDAO = mock(ItemVariantDAO.class);
        customerDAO = mock(CustomerDAO.class);
        saleService = mock(SaleService.class);
        taxService = mock(TaxCalculationService.class);
    }

    @AfterEach
    void restoreDefaultMode() {
        FeatureFlags.init(BusinessVertical.PHARMACY);
    }

    @Test
    void matchesExistingCustomerByNormalizedPhoneAndConvertsBarcodeItem() {
        Item item = item(7, "TSHIRT-001", "T-Shirt", new BigDecimal("500"));
        Customer customer = customer(21, "Saikat", "9876543210");
        when(itemDAO.findByBarcode("TSHIRT-001")).thenReturn(item);
        when(customerDAO.getCustomerByNormalizedPhone("9876543210")).thenReturn(customer);
        when(taxService.calculate(any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(new TaxCalculationService.TaxBreakdown(
                        new BigDecimal("500"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, new BigDecimal("500"), BigDecimal.ZERO));
        when(saleService.processSale(any(SaleInvoice.class), eq(false))).thenReturn(44);

        RetailAssistantBillConversionService service = new RetailAssistantBillConversionService(
                itemDAO, variantDAO, customerDAO, saleService, taxService);
        SaleInvoice invoice = service.convert(bill("+91 98765-43210", "New spelling"),
                new RetailAssistantConversionDecision(
                        RetailAssistantConversionDecision.AUTO_CUSTOMER_ID,
                        List.of(payment("Cash", "500")), new BigDecimal("500"), BigDecimal.ZERO, "test"));

        assertEquals(21, invoice.getCustomerId());
        assertEquals("Saikat", invoice.getCustomerName());
        assertEquals(1, invoice.getItems().size());
        assertEquals(7, invoice.getItems().get(0).getItemId());
        verify(customerDAO, never()).saveCustomer(any());
        verify(saleService).processSale(any(SaleInvoice.class), eq(false));
    }

    @Test
    void createsCustomerWhenPhoneIsNewBeforeOfficialSale() {
        Item item = item(7, "TSHIRT-001", "T-Shirt", new BigDecimal("500"));
        when(itemDAO.findByBarcode("TSHIRT-001")).thenReturn(item);
        when(customerDAO.getCustomerByNormalizedPhone("9876543210")).thenReturn(null);
        when(customerDAO.saveCustomer(any(Customer.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, Customer.class).setId(32);
            return true;
        });
        when(taxService.calculate(any(), any(), anyBoolean(), anyBoolean(), any()))
                .thenReturn(new TaxCalculationService.TaxBreakdown(
                        new BigDecimal("500"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, new BigDecimal("500"), BigDecimal.ZERO));
        when(saleService.processSale(any(SaleInvoice.class), eq(false))).thenReturn(45);

        RetailAssistantBillConversionService service = new RetailAssistantBillConversionService(
                itemDAO, variantDAO, customerDAO, saleService, taxService);
        SaleInvoice invoice = service.convert(bill("9876543210", "New Customer"),
                new RetailAssistantConversionDecision(
                        RetailAssistantConversionDecision.AUTO_CUSTOMER_ID,
                        List.of(payment("Cash", "500")), new BigDecimal("500"), BigDecimal.ZERO, "test"));

        assertEquals(32, invoice.getCustomerId());
        assertEquals("New Customer", invoice.getCustomerName());
        verify(customerDAO).saveCustomer(any(Customer.class));
        assertNotNull(invoice.getItems());
    }

    private static RetailAssistantBill bill(String phone, String name) {
        return RetailAssistantBill.builder()
                .customerPhone(phone)
                .customerName(name)
                .lines(List.of(RetailAssistantBillLine.builder()
                        .barcode("TSHIRT-001")
                        .quantity(BigDecimal.ONE)
                        .mrp(new BigDecimal("500"))
                        .enteredSalePrice(new BigDecimal("500"))
                        .discountPercent(BigDecimal.ZERO)
                        .build()))
                .build();
    }

    private static Item item(int id, String barcode, String name, BigDecimal mrp) {
        Item item = new Item();
        item.setId(id);
        item.setBarcode(barcode);
        item.setName(name);
        item.setMrp(mrp);
        item.setTaxPercentage(BigDecimal.ZERO);
        item.setCessPercent(BigDecimal.ZERO);
        item.setGstSupplyCategory("TAXABLE");
        return item;
    }

    private static Customer customer(int id, String name, String phone) {
        Customer customer = new Customer();
        customer.setId(id);
        customer.setName(name);
        customer.setPhone(phone);
        customer.setCustomerType("RETAIL");
        return customer;
    }

    private static SalePayment payment(String mode, String amount) {
        return new SalePayment(mode, new BigDecimal(amount), null, null, null);
    }
}
