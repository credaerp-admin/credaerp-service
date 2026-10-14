package com.saitech.pos.model;

import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

public class ItemTest {

    @Test
    public void testGetPackingDisplay() {
        Item item1 = new Item();
        item1.setNetContent("10");
        item1.setUnitCode("TABS");
        assertEquals("10 TABS", item1.getPackingDisplay());

        Item item2 = new Item();
        item2.setNetContent("10 TABS");
        item2.setUnitCode("TAB");
        assertEquals("10 TABS", item2.getPackingDisplay());

        Item item3 = new Item();
        item3.setNetContent("400 ML");
        item3.setUnitCode("ML");
        assertEquals("400 ML", item3.getPackingDisplay());

        Item item4 = new Item();
        item4.setNetContent("");
        item4.setUnitCode("BOTTLE");
        assertEquals("BOTTLE", item4.getPackingDisplay());
    }

    @Test
    public void testGetStockMultiplier() {
        Item item = new Item();
        item.setRatio(new BigDecimal("1"));
        item.setNetContent("120 TAB");
        item.setUnitCode("TAB");
        
        // When loose sale is false, stock multiplier is just the unit ratio (e.g. 1.0)
        item.setLooseSale(false);
        assertEquals(new BigDecimal("1"), item.getStockMultiplier());

        // When loose sale is true, stock multiplier parses the pack size
        item.setLooseSale(true);
        assertEquals(new BigDecimal("120"), item.getStockMultiplier());
    }
}
