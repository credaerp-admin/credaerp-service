cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/CustomerFormController.java
+++ src/main/java/com/saitech/pos/controller/CustomerFormController.java
@@ -79,9 +79,12 @@
                             GstComplianceUtil.REGISTRATION_CONSUMER
                     )
             );
-            gstRegistrationTypeComboBox.setValue(GstComplianceUtil.REGISTRATION_UNREGISTERED);
+            gstRegistrationTypeComboBox.setValue(GstComplianceUtil.REGISTRATION_CONSUMER);
         }
         if (gstNoField != null) {
             gstNoField.textProperty().addListener((obs, oldValue, newValue) -> applyDerivedComplianceFields());
         }
+        if (stateCodeField != null) {
+            stateCodeField.setText(com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings().getStateCode());
+        }
         applyTerminology();
     }
INNER
patch src/main/java/com/saitech/pos/controller/CustomerFormController.java < patch.diff
