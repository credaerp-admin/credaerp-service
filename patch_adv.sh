cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/AdvanceOrderFormController.java
+++ src/main/java/com/saitech/pos/controller/AdvanceOrderFormController.java
@@ -101,6 +101,9 @@
             gstRegTypeCombo.setValue("Consumer");
         }
         requiredByDatePicker.setValue(LocalDate.now().plusDays(3));
+        if (stateCodeField != null) {
+            stateCodeField.setText(com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings().getStateCode());
+        }
         addMedicineRow(); // start with one row
     }
INNER
patch src/main/java/com/saitech/pos/controller/AdvanceOrderFormController.java < patch.diff
