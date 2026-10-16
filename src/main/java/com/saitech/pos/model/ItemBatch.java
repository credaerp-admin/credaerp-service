package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ItemBatch {
    private int id;
    private int itemId;
    private String itemName;
    private int vendorId;
    private String vendorName;
    private String batchNo;
    private LocalDate expiryDate;
    private int quantity;
    private BigDecimal purchaseRate;
    private BigDecimal mrp;
    private String netContent;
    private String createdAt;
    private BigDecimal packSize;

    public String getFormattedExpiryDate() {
        return expiryDate != null ? expiryDate.format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")) : "";
    }

    public BigDecimal getEffectivePackSize() {
        if (packSize != null && packSize.compareTo(BigDecimal.ONE) > 0) {
            return packSize;
        }
        if (netContent != null && !netContent.isBlank()) {
            String evidence = netContent.trim();
            java.util.regex.Matcher m1 = java.util.regex.Pattern.compile("(?:\\d+\\s*[xX*]\\s*)(\\d+(?:\\.\\d+)?)").matcher(evidence);
            if (m1.find()) {
                try { return new BigDecimal(m1.group(1)); } catch (Exception ignored) {}
            }
            java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(evidence);
            if (m2.find()) {
                try {
                    BigDecimal ps = new BigDecimal(m2.group(1));
                    if (ps.compareTo(BigDecimal.ZERO) > 0) return ps;
                } catch (Exception ignored) {}
            }
        }
        return BigDecimal.ONE;
    }
}
