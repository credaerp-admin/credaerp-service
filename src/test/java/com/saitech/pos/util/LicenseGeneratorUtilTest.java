package com.saitech.pos.util;

import org.junit.jupiter.api.Test;
import java.lang.reflect.Method;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;

public class LicenseGeneratorUtilTest {
    @Test
    public void testSignRsa() throws Exception {
        String data = "test_payload";
        Method method = LicenseGeneratorUtil.class.getDeclaredMethod("signRsa", String.class);
        method.setAccessible(true);
        String signature = (String) method.invoke(null, data);
        
        assertNotNull(signature);
        assertFalse(signature.isEmpty());
    }
}
