package com.saitech.pos.util.print;

import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.util.FeatureFlags;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetailInvoiceDocumentTest {
    @AfterEach
    void restorePharmacy() {
        FeatureFlags.init(BusinessVertical.PHARMACY);
    }

    @Test
    void smartRetailDocumentPrintsSkuInsteadOfBatchNumber() {
        FeatureFlags.init(BusinessVertical.CLOTHING);
        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("RET-PRINT-001");
        invoice.setBillingMode("SMART");
        invoice.setSalesChannel("RETAIL");

        SaleItem item = new SaleItem();
        item.setItemName("Cotton Shirt");
        item.setSku("TSH-L-BLU");
        item.setBatchNo("LEGACY-BATCH");
        item.setQuantity(2);
        item.setMrp(new BigDecimal("899"));
        item.setNetAmount(new BigDecimal("1798"));
        invoice.setItems(List.of(item));

        TransactionPrintDocument document = SaleInvoicePrintLayout.document(invoice, null);

        assertEquals("SKU", document.columns().get(2).title());
        assertEquals("TSH-L-BLU", document.rows().get(0).get(2));
    }

    @Test
    void normalRetailHtmlLabelsBillingRateAsSalePrice() {
        FeatureFlags.init(BusinessVertical.CLOTHING);
        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("RET-HTML-001");
        invoice.setBillingMode("NORMAL");
        invoice.setSalesChannel("RETAIL");

        SaleItem item = new SaleItem();
        item.setItemName("Cotton Shirt");
        item.setMrp(new BigDecimal("899"));
        item.setQuantity(1);
        item.setNetAmount(new BigDecimal("899"));
        invoice.setItems(List.of(item));

        String html = SaleInvoicePrintLayout.html(invoice, null);

        assertTrue(html.contains(">Sale Price</th>"));
    }
}
