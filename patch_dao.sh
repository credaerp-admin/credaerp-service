cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/dao/GstFilingPeriodDAO.java
+++ src/main/java/com/saitech/pos/dao/GstFilingPeriodDAO.java
@@ -213,6 +213,19 @@
             }
         } catch (SQLException e) {
             logger.error("Failed to carry forward ITC", e);
+        }
+    }
+
+    public void setOpeningItc(String period, java.math.BigDecimal openingBalance) {
+        String sql = "INSERT INTO gst_filing_period (tenant_id, financial_year, tax_period, opening_itc_balance, updated_at) " +
+                     "VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP) " +
+                     "ON CONFLICT (tenant_id, tax_period) DO UPDATE SET opening_itc_balance = EXCLUDED.opening_itc_balance, updated_at = CURRENT_TIMESTAMP";
+        try (Connection conn = DatabaseUtil.getConnection();
+             PreparedStatement ps = conn.prepareStatement(sql)) {
+            ps.setInt(1, TenantContext.getCurrentTenantId());
+            ps.setString(2, deriveFinancialYear(period));
+            ps.setString(3, period);
+            ps.setBigDecimal(4, openingBalance);
+            ps.executeUpdate();
+        } catch (SQLException e) {
+            logger.error("Failed to set opening ITC", e);
         }
     }
INNER
patch src/main/java/com/saitech/pos/dao/GstFilingPeriodDAO.java < patch.diff
