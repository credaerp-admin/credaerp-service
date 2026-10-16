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
    public void testGetStockMultiplierAndEffectivePackSize() {
        Item item = new Item();
        item.setRatio(new BigDecimal("1"));
        item.setNetContent("120 TAB");
        item.setUnitCode("TAB");
        assertEquals(new BigDecimal("120"), item.getEffectivePackSize());
        assertEquals(new BigDecimal("120"), item.getStockMultiplier());

        // Januvia case: 7 tabs per strip
        Item januvia = new Item();
        januvia.setNetContent("strip of 7 tablets");
        januvia.setRatio(BigDecimal.ONE);
        assertEquals(new BigDecimal("7"), januvia.getEffectivePackSize());

        // 10's case
        Item strip10 = new Item();
        strip10.setNetContent("10'S");
        strip10.setRatio(BigDecimal.ONE);
        assertEquals(new BigDecimal("10"), strip10.getEffectivePackSize());

        Item strengthWithPack = new Item();
        strengthWithPack.setNetContent("500 MG 10 TAB");
        strengthWithPack.setRatio(BigDecimal.ONE);
        assertEquals(new BigDecimal("10"), strengthWithPack.getEffectivePackSize());

        // Liquid / bottle case (should not multiply by volume)
        Item syrup = new Item();
        syrup.setNetContent("400 ML");
        syrup.setUnitCode("ML");
        syrup.setPackSize(new BigDecimal("400"));
        syrup.setRatio(BigDecimal.ONE);
        assertEquals(BigDecimal.ONE, syrup.getEffectivePackSize());
    }
}
