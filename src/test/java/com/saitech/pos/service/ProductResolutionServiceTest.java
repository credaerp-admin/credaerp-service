package com.saitech.pos.service;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.InvoiceLineItem;
import com.saitech.pos.model.Item;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductResolutionServiceTest {

    @Mock
    private ItemDAO itemDAO;

    @InjectMocks
    private ProductResolutionService resolutionService;

    private List<Item> mockDbItems;

    @BeforeEach
    void setUp() {
        Item item1 = new Item();
        item1.setId(101);
        item1.setName("Paracetamol 650mg");
        item1.setTaxPercentage(new BigDecimal("12.00"));

        Item item2 = new Item();
        item2.setId(102);
        item2.setName("Amoxicillin 500mg");
        item2.setTaxPercentage(new BigDecimal("18.00"));

        mockDbItems = Arrays.asList(item1, item2);
    }

    @Test
    void testExactMatch() {
        when(itemDAO.findExactByName("paracetamol 650mg")).thenReturn(mockDbItems.get(0));

        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("paracetamol 650mg"); // lower case

        resolutionService.resolveItems(Collections.singletonList(line));

        assertEquals("MATCHED", line.getStatus());
        assertEquals(101, line.getMatchedItemId());
        assertEquals("Paracetamol 650mg", line.getMatchedItemName());
        assertEquals(0, new BigDecimal("12.00").compareTo(line.getTaxPercent()));
    }

    @Test
    void testBarcodeMatchWinsOverNameSimilarity() {
        Item barcodeItem = new Item();
        barcodeItem.setId(103);
        barcodeItem.setName("Different Display Name");
        barcodeItem.setTaxPercentage(new BigDecimal("5.00"));
        when(itemDAO.findByBarcode("8901234567890")).thenReturn(barcodeItem);

        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("OCR noise");
        line.setBarcode("8901234567890");

        resolutionService.resolveItems(Collections.singletonList(line));

        assertEquals("MATCHED", line.getStatus());
        assertEquals(103, line.getMatchedItemId());
        assertEquals("Different Display Name", line.getMatchedItemName());
    }

    @Test
    void exactParentMatchWithSizeRequiresVariantConfirmation() {
        Item shirt = new Item();
        shirt.setId(105);
        shirt.setName("Classic Shirt");
        when(itemDAO.findExactByName("classic shirt")).thenReturn(shirt);

        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("classic shirt");
        line.setSize("XL");

        resolutionService.resolveItems(Collections.singletonList(line));

        assertEquals("FUZZY", line.getStatus());
        assertEquals(105, line.getMatchedItemId());
        assertEquals("Classic Shirt", line.getMatchedItemName());
    }

    @Test
    void unknownBarcodeDoesNotReuseSameNameItem() {
        Item sameNameItem = new Item();
        sameNameItem.setId(104);
        sameNameItem.setName("Paracetamol 650mg");
        when(itemDAO.findByBarcode("8900000000000")).thenReturn(null);

        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("Paracetamol 650mg");
        line.setBarcode("8900000000000");

        resolutionService.resolveItems(Collections.singletonList(line));

        assertEquals("NEW", line.getStatus());
        assertEquals(0, line.getMatchedItemId());
        assertNull(line.getMatchedItemName());
        verify(itemDAO, never()).findExactByName("Paracetamol 650mg");
    }

    @Test
    void testHighSimilarityNameMatchRequiresUserConfirmation() {
        when(itemDAO.getAllItems()).thenReturn(mockDbItems);

        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("Paracetam0l 650mg"); // slight typo '0' instead of 'o'

        resolutionService.resolveItems(Collections.singletonList(line));

        assertEquals("FUZZY", line.getStatus());
        assertEquals(101, line.getMatchedItemId());
        assertEquals("Paracetamol 650mg", line.getMatchedItemName());
    }

    @Test
    void testFuzzyMatchLowConfidence() {
        when(itemDAO.getAllItems()).thenReturn(mockDbItems);

        InvoiceLineItem line = new InvoiceLineItem();
        // Lower similarity, but close enough to flag as FUZZY (similarity >= 0.70)
        line.setItemName("Paraceta 650m"); 

        resolutionService.resolveItems(Collections.singletonList(line));

        assertEquals("FUZZY", line.getStatus());
        assertEquals(101, line.getMatchedItemId());
    }

    @Test
    void testNoMatchNewProduct() {
        when(itemDAO.getAllItems()).thenReturn(mockDbItems);

        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("Vitamin C 1000mg");

        resolutionService.resolveItems(Collections.singletonList(line));

        assertEquals("NEW", line.getStatus());
        assertEquals(0, line.getMatchedItemId());
        assertNull(line.getMatchedItemName());
    }
}
