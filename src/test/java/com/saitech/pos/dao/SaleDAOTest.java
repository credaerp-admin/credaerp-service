package com.saitech.pos.dao;

import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.model.SaleReturnItem;
import com.saitech.pos.util.FeatureFlags;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SaleDAOTest {

    @Test
    void batchlessParentReturnsAreAllowedOnlyForNonBatchTrackedVerticals() {
        BusinessVertical previous = FeatureFlags.getVertical();
        try {
            SaleReturnItem parentItem = new SaleReturnItem();
            parentItem.setItemId(10);
            parentItem.setQuantity(1);

            FeatureFlags.init(BusinessVertical.CLOTHING);
            assertFalse(SaleDAO.requiresBatchIdentityForReturn(parentItem));

            FeatureFlags.init(BusinessVertical.PHARMACY);
            assertTrue(SaleDAO.requiresBatchIdentityForReturn(parentItem));

            parentItem.setBatchNo("BATCH-1");
            assertFalse(SaleDAO.requiresBatchIdentityForReturn(parentItem));
        } finally {
            FeatureFlags.init(previous);
        }
    }
}
