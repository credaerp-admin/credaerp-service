package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GstComplianceUtilTest {

    @Test
    void testIsValidHsn() {
        assertTrue(GstComplianceUtil.isValidHsn("1234"));
        assertTrue(GstComplianceUtil.isValidHsn("123456"));
        assertTrue(GstComplianceUtil.isValidHsn("12345678"));
        assertFalse(GstComplianceUtil.isValidHsn("123"));
        assertFalse(GstComplianceUtil.isValidHsn("12345"));
        assertFalse(GstComplianceUtil.isValidHsn("ABCDEFGH"));
        assertFalse(GstComplianceUtil.isValidHsn(""));
        assertFalse(GstComplianceUtil.isValidHsn(null));
    }

    @Test
    void testVerifyGstinChecksum() {
        // Valid GSTINs (calculated using the algorithm)
        assertTrue(GstComplianceUtil.verifyGstinChecksum("27AABCU9603R1ZN")); 
        assertTrue(GstComplianceUtil.verifyGstinChecksum("27AAACR1215Q1Z9"));
        
        // Invalid Checksums
        assertFalse(GstComplianceUtil.verifyGstinChecksum("27AABCU9603R1ZM")); // Changed N to M
        assertFalse(GstComplianceUtil.verifyGstinChecksum("27AAACR1215Q1ZS")); // Changed 9 to S
        
        // Invalid Formats
        assertFalse(GstComplianceUtil.verifyGstinChecksum("27AABCU9603R1Z")); // Too short
        assertFalse(GstComplianceUtil.verifyGstinChecksum("27AABCU9603R1ZMM")); // Too long
    }

    @Test
    void testResolveRegistrationType() {
        assertEquals(GstComplianceUtil.REGISTRATION_REGISTERED, 
            GstComplianceUtil.resolveRegistrationType(GstComplianceUtil.REGISTRATION_UNREGISTERED, "27AABCU9603R1ZM"));
        
        assertEquals(GstComplianceUtil.REGISTRATION_UNREGISTERED, 
            GstComplianceUtil.resolveRegistrationType(GstComplianceUtil.REGISTRATION_UNREGISTERED, ""));
            
        assertEquals(GstComplianceUtil.REGISTRATION_COMPOSITION, 
            GstComplianceUtil.resolveRegistrationType(GstComplianceUtil.REGISTRATION_COMPOSITION, "27AABCU9603R1ZM"));
    }

    @Test
    void testExtractStateCodeFromGstin() {
        assertEquals("27", GstComplianceUtil.extractStateCodeFromGstin("27AABCU9603R1ZM"));
        assertEquals("", GstComplianceUtil.extractStateCodeFromGstin("ABC"));
    }
}
