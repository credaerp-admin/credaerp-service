package com.saitech.pos.util;

import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import javafx.embed.swing.JFXPanel;
import javafx.scene.Node;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import static org.junit.jupiter.api.Assertions.*;

public class PrinterUtilTest {
    
    @BeforeAll
    public static void setup() {
        new JFXPanel(); // Init JFX
    }

    @Test
    public void testCreateInvoiceContent() {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("TEST-001");
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setTotalAmount(new BigDecimal("100.00"));
        invoice.setNetAmount(new BigDecimal("100.00"));
        invoice.setTaxAmount(BigDecimal.ZERO);
        invoice.setDiscountAmount(BigDecimal.ZERO);
        
        SaleItem item = new SaleItem();
        item.setItemName("Test Item");
        item.setQuantity(1);
        item.setMrp(new BigDecimal("100.00"));
        item.setNetAmount(new BigDecimal("100.00"));
        invoice.setItems(Collections.singletonList(item));

        Node node = PrinterUtil.createInvoiceContent(invoice);
        assertNotNull(node);
    }

    @Test
    public void testChoosePdfFileUsesTempFallbackInTestMode() throws Exception {
        String original = System.getProperty("pos.test.mode");
        System.setProperty("pos.test.mode", "true");
        try {
            java.lang.reflect.Method method = PrinterUtil.class.getDeclaredMethod("choosePdfFile", String.class);
            method.setAccessible(true);
            java.io.File file = (java.io.File) method.invoke(null, "Payment Receipt");
            assertNotNull(file);
            assertTrue(file.getName().startsWith("Payment_Receipt_"));
            assertTrue(file.getName().endsWith(".pdf"));
        } finally {
            if (original == null) {
                System.clearProperty("pos.test.mode");
            } else {
                System.setProperty("pos.test.mode", original);
            }
        }
    }
}
