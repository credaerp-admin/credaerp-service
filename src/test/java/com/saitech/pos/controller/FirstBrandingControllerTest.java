package com.saitech.pos.controller;

import com.saitech.pos.model.BusinessProfile;
import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.model.ProductProfile;
import com.saitech.pos.util.FeatureFlags;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FirstBrandingControllerTest {

    @AfterEach
    void cleanupProperties() {
        System.clearProperty("creda.vertical");
        System.clearProperty("creda.product");
        FeatureFlags.init(BusinessVertical.PHARMACY);
    }

    @Test
    void testResolveSelectedVerticalForCredaRetailClothingAndJewellery() {
        assertEquals(BusinessVertical.JEWELLERY,
                FirstBrandingController.resolveSelectedVertical(
                        ProductProfile.CREDARetail, BusinessVertical.JEWELLERY, true, null));

        assertEquals(BusinessVertical.CLOTHING,
                FirstBrandingController.resolveSelectedVertical(
                        ProductProfile.CREDARetail, BusinessVertical.CLOTHING, true, null));

        assertEquals(BusinessVertical.PHARMACY,
                FirstBrandingController.resolveSelectedVertical(
                        ProductProfile.CREDARX, BusinessVertical.JEWELLERY, false, null));

        assertEquals(BusinessVertical.JEWELLERY,
                FirstBrandingController.resolveSelectedVertical(
                        ProductProfile.CREDARetail, BusinessVertical.CLOTHING, false, "JEWELLERY"));
    }

    @Test
    void testFeatureFlagsInitHonorsCredaVerticalProperty() {
        System.setProperty("creda.product", "credaretail");
        System.setProperty("creda.vertical", "JEWELLERY");

        BusinessProfile profile = new BusinessProfile();
        profile.setProductProfile(ProductProfile.CREDARetail);
        profile.setVertical(BusinessVertical.CLOTHING);

        FeatureFlags.init(profile);
        assertEquals(ProductProfile.CREDARetail, FeatureFlags.getProductProfile());
        assertEquals(BusinessVertical.JEWELLERY, FeatureFlags.getVertical());
        assertTrue(FeatureFlags.isJewellery());
    }
}
