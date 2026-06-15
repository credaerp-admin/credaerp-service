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
        when(itemDAO.getAllItems()).thenReturn(mockDbItems);

        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("paracetamol 650mg"); // lower case

        resolutionService.resolveItems(Collections.singletonList(line));

        assertEquals("MATCHED", line.getStatus());
        assertEquals(101, line.getMatchedItemId());
        assertEquals("Paracetamol 650mg", line.getMatchedItemName());
        assertEquals(0, new BigDecimal("12.00").compareTo(line.getTaxPercent()));
    }

    @Test
    void testFuzzyMatchHighConfidence() {
        when(itemDAO.getAllItems()).thenReturn(mockDbItems);

        InvoiceLineItem line = new InvoiceLineItem();
        line.setItemName("Paracetam0l 650mg"); // slight typo '0' instead of 'o'

        resolutionService.resolveItems(Collections.singletonList(line));

        assertEquals("MATCHED", line.getStatus());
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
