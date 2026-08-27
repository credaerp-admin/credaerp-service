cat << 'INNER' > patch.diff
--- src/main/resources/fxml/purchase_order_history.fxml
+++ src/main/resources/fxml/purchase_order_history.fxml
@@ -37,6 +37,8 @@
     <!-- Main Content Table -->
         <VBox spacing="15" HBox.hgrow="ALWAYS" styleClass="kpi-card" style="-fx-padding: 20;">
             <HBox alignment="CENTER_LEFT" spacing="15">
                 <Label text="Pending Procurement Orders" style="-fx-font-weight: 800;" HBox.hgrow="ALWAYS"/>
+                <Button text="🖨 Print PO" onAction="#handlePrintPO" styleClass="action-button, secondary"/>
+                <Button text="↩ Revert to Shortage (Edit)" onAction="#handleRevertItem" styleClass="action-button, danger"/>
                 <Button text="📥 Receive Against PO" onAction="#handleReceiveAgainstPO" styleClass="action-button, success" style="-fx-font-weight: bold;"/>
             </HBox>
INNER
patch src/main/resources/fxml/purchase_order_history.fxml < patch.diff
