cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/dao/ShortageDAO.java
+++ src/main/java/com/saitech/pos/dao/ShortageDAO.java
@@ -211,6 +211,19 @@
         return null;
     }
 
+    public boolean revertShortageToPending(int shortageId) {
+        String sql = "UPDATE shortage SET status = 'Pending', vendor_id = NULL, order_ref = NULL, ordered_at = NULL " +
+                "WHERE id = ? AND tenant_id = ?";
+        try (Connection conn = DatabaseUtil.getConnection();
+             PreparedStatement ps = conn.prepareStatement(sql)) {
+            ps.setInt(1, shortageId);
+            ps.setInt(2, TenantContext.getCurrentTenantId());
+            return ps.executeUpdate() > 0;
+        } catch (SQLException e) {
+            logger.error("Error reverting shortage to pending", e);
+            return false;
+        }
+    }
+
     public boolean markShortageReceived(int shortageId, int receivedQty, int invoiceId, Connection txConn) throws SQLException {
         String sql = "UPDATE shortage SET " +
INNER
patch src/main/java/com/saitech/pos/dao/ShortageDAO.java < patch.diff
