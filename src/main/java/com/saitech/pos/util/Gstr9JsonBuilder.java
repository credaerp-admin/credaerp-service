package com.saitech.pos.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.saitech.pos.dao.YearEndDAO;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

public class Gstr9JsonBuilder {
    
    public String buildGstr9Json(String gstin, String fp, YearEndDAO.GstAnnualSummary summary) throws Exception {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("gstin", gstin);
        root.put("ret_period", fp);
        
        // Table 4: Details of advances, inward and outward supplies on which tax is payable
        Map<String, Object> table4 = new LinkedHashMap<>();
        Map<String, Object> b2b = new LinkedHashMap<>();
        b2b.put("txval", scale(summary.salesTaxable()));
        b2b.put("iamt", scale(summary.salesIgst()));
        b2b.put("camt", scale(summary.salesCgst()));
        b2b.put("samt", scale(summary.salesSgst()));
        b2b.put("csamt", scale(BigDecimal.ZERO));
        table4.put("b2b", b2b);
        root.put("table4", table4);
        
        // Table 6: Details of ITC availed
        Map<String, Object> table6 = new LinkedHashMap<>();
        Map<String, Object> itc = new LinkedHashMap<>();
        itc.put("iamt", scale(summary.purchaseIgst()));
        itc.put("camt", scale(summary.purchaseCgst()));
        itc.put("samt", scale(summary.purchaseSgst()));
        itc.put("csamt", scale(BigDecimal.ZERO));
        table6.put("itc_3b", itc); // Simulated Table 6(A)
        table6.put("itc_avail", scale(summary.itcAvailable()));
        table6.put("itc_claim", scale(summary.itcClaimed()));
        root.put("table6", table6);
        
        // Table 8: Other ITC related information
        Map<String, Object> table8 = new LinkedHashMap<>();
        table8.put("itc_2a", scale(summary.itcAvailable())); // Simulated 8A
        root.put("table8", table8);
        
        root.put("annual_turnover", scale(summary.annualTurnover()));
        
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        return mapper.writeValueAsString(root);
    }
    
    private BigDecimal scale(BigDecimal value) {
        if (value == null) return BigDecimal.ZERO.setScale(2);
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
