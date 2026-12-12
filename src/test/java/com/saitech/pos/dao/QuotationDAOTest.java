package com.saitech.pos.dao;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Quotation;
import com.saitech.pos.model.QuotationItem;
import com.saitech.pos.util.print.QuotationPrintLayout;
import com.saitech.pos.util.print.TransactionPrintDocument;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QuotationDAOTest {

    private final QuotationDAO quotationDAO = new QuotationDAO();

    @Test
    void createQuotationRejectsNullOrEmptyItems() {
        assertThrows(IllegalArgumentException.class, () -> quotationDAO.createQuotation(null));

        Quotation q1 = Quotation.builder().items(null).build();
        assertThrows(IllegalArgumentException.class, () -> quotationDAO.createQuotation(q1));

        Quotation q2 = Quotation.builder().items(new ArrayList<>()).build();
        assertThrows(IllegalArgumentException.class, () -> quotationDAO.createQuotation(q2));
    }

    @Test
    void testQuotationPrintLayoutDocument() {
        Quotation quote = Quotation.builder()
                .id(101)
                .quotationNo("QT-2526/0001")
                .quotationType("QUOTATION")
                .customerName("Metro Fashion Retailers")
                .customerPhone("9876543210")
                .customerGstin("19AAAAA0000A1Z5")
                .quotationDate(LocalDateTime.of(2026, 11, 23, 14, 30))
                .validUntilDate(LocalDate.of(2026, 12, 8))
                .totalAmount(new BigDecimal("10000.00"))
                .discountAmount(new BigDecimal("1000.00"))
                .taxableAmount(new BigDecimal("9000.00"))
                .cgstAmount(new BigDecimal("225.00"))
                .sgstAmount(new BigDecimal("225.00"))
                .netAmount(new BigDecimal("9450.00"))
                .status("ACTIVE")
                .notes("Valid for 15 days")
                .items(List.of(
                        QuotationItem.builder()
                                .itemId(10)
                                .variantId(50)
                                .itemName("Linen Formal Shirt - L / Navy")
                                .hsnCode("6205")
                                .quantity(10)
                                .rate(new BigDecimal("1000.00"))
                                .mrp(new BigDecimal("1200.00"))
                                .discountPercent(new BigDecimal("10.0"))
                                .taxPercent(new BigDecimal("5.0"))
                                .netAmount(new BigDecimal("9450.00"))
                                .build()
                ))
                .build();

        CompanySettings settings = new CompanySettings();
        settings.setPharmacyName("Creda Fashion Wholesale");

        TransactionPrintDocument doc = QuotationPrintLayout.document(quote, settings);
        assertNotNull(doc);
        assertEquals("QUOTATION / ESTIMATE", doc.title());
        assertEquals(quote.getNetAmount(), doc.emphasisValue());
        assertEquals(1, doc.rows().size());
        assertEquals("Linen Formal Shirt - L / Navy", doc.rows().get(0).get(1));
    }

    @Test
    void testProformaInvoicePrintLayoutDocument() {
        Quotation pi = Quotation.builder()
                .id(102)
                .quotationNo("PI-2526/0002")
                .quotationType("PROFORMA")
                .customerName("Roy Garments & Textiles")
                .customerPhone("9830098300")
                .quotationDate(LocalDateTime.now())
                .validUntilDate(LocalDate.now().plusDays(30))
                .totalAmount(new BigDecimal("50000.00"))
                .taxableAmount(new BigDecimal("50000.00"))
                .netAmount(new BigDecimal("52500.00"))
                .status("ACTIVE")
                .items(List.of(
                        QuotationItem.builder()
                                .itemId(12)
                                .itemName("Cotton Denim Jeans")
                                .quantity(50)
                                .rate(new BigDecimal("1000.00"))
                                .taxPercent(new BigDecimal("5.0"))
                                .netAmount(new BigDecimal("52500.00"))
                                .build()
                ))
                .build();

        CompanySettings settings = new CompanySettings();
        TransactionPrintDocument doc = QuotationPrintLayout.document(pi, settings);
        assertNotNull(doc);
        assertEquals("PROFORMA INVOICE", doc.title());
        assertEquals(new BigDecimal("52500.00"), doc.emphasisValue());
    }
}
