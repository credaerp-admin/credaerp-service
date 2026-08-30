cat << 'INNER' > patch.diff
--- src/main/resources/fxml/masters.fxml
+++ src/main/resources/fxml/masters.fxml
@@ -21,6 +21,12 @@
             <Label text="Manage pharmacy name, GSTIN, address, and license details" wrapText="true" style="-fx-text-fill: -color-text-muted;" />
         </VBox>
 
+        <!-- Software Updates -->
+        <VBox fx:id="updateSetupCard" spacing="10" styleClass="kpi-card" prefWidth="250" style="-fx-padding: 20; -fx-cursor: hand;" onMouseClicked="#handleCheckForUpdates">
+            <Label text="🔄 Software Updates" style="-fx-font-weight: 800; -fx-font-size: 16px; -fx-text-fill: -color-primary;" />
+            <Label text="Check for new versions and apply the latest system patches" wrapText="true" style="-fx-text-fill: -color-text-muted;" />
+        </VBox>
+
         <!-- Tax Rates (GST) -->
         <VBox fx:id="taxSetupCard" spacing="10" styleClass="kpi-card" prefWidth="250" style="-fx-padding: 20; -fx-cursor: hand;" onMouseClicked="#handleTaxSetup">
             <Label text="📊 GST &amp; Tax Settings" style="-fx-font-weight: 800; -fx-font-size: 16px; -fx-text-fill: -color-primary;" />
INNER
patch src/main/resources/fxml/masters.fxml < patch.diff
