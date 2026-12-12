package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dto.einvoice.EInvoiceRequest;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

class EInvoiceJsonBuilderServiceTest {

    @Test
    void buildEInvoiceRequestPreservesFreeQtyAndExGstTotAmtDiscountInvariant() throws Exception {
        CompanySettings settings = new CompanySettings();
        settings.setGstin("27ABCDE1234F1Z5");
        settings.setPharmacyName("Creda Retail Store");
        settings.setAddressLine1("MG Road");
        settings.setCity("Mumbai");
        settings.setPincode("400001");
        settings.setStateCode("27");

        SaleItem item = new SaleItem();
        item.setItemName("Designer Shirt");
        item.setHsnCode("6205");
        item.setQuantity(2);
        item.setFreeQuantity(2);
        item.setUnitRatio(BigDecimal.ONE);
        item.setMrp(new BigDecimal("1180.00")); // Gross inclusive = 2360.00; ex-GST @18% = 2000.00
        item.setTaxPercent(new BigDecimal("18.00"));
        // After Rs. 236.00 incl discount -> net = 2124.00 -> taxable = 1800.00, tax = 324.00
        item.setTaxableValue(new BigDecimal("1800.00"));
        item.setCgstAmount(new BigDecimal("162.00"));
        item.setSgstAmount(new BigDecimal("162.00"));
        item.setIgstAmount(BigDecimal.ZERO);
        item.setNetAmount(new BigDecimal("2124.00"));

        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("INV-EINV-01");
        invoice.setInvoiceDate(LocalDateTime.of(2026, 12, 7, 10, 0));
        invoice.setCustomerGstin("27XYZAB5678C1Z2");
        invoice.setCustomerName("B2B Buyer Pvt Ltd");
        invoice.setPlaceOfSupplyStateCode("27");
        invoice.setItems(List.of(item));
        invoice.setTaxableAmount(new BigDecimal("1800.00"));
        invoice.setCgstAmount(new BigDecimal("162.00"));
        invoice.setSgstAmount(new BigDecimal("162.00"));
        invoice.setIgstAmount(BigDecimal.ZERO);
        invoice.setNetAmount(new BigDecimal("2124.00"));

        try (MockedConstruction<CompanySettingsDAO> ignored = Mockito.mockConstruction(
                CompanySettingsDAO.class,
                (mock, ctx) -> when(mock.getSettings()).thenReturn(settings))) {

            EInvoiceJsonBuilderService builder = new EInvoiceJsonBuilderService();
            EInvoiceRequest req = builder.buildEInvoiceRequest(invoice);

            assertEquals(1, req.getItemList().size());
            EInvoiceRequest.Item ei = req.getItemList().get(0);
            assertEquals(new BigDecimal("2.00"), ei.getQty());
            assertEquals(new BigDecimal("2"), ei.getFreeQty());
            assertEquals(new BigDecimal("1000.00"), ei.getUnitPrice());
            assertEquals(new BigDecimal("2000.00"), ei.getTotAmt());
            assertEquals(new BigDecimal("200.00"), ei.getDiscount());
            assertEquals(new BigDecimal("1800.00"), ei.getAssAmt());
            assertEquals(ei.getAssAmt(), ei.getTotAmt().subtract(ei.getDiscount()));
        }
    }
}
