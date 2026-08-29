cat << 'INNER' > patch.diff
--- src/main/resources/fxml/gst_filing.fxml
+++ src/main/resources/fxml/gst_filing.fxml
@@ -56,12 +56,17 @@
 
                         <!-- GSTR-3B Net Liability Card -->
                         <VBox GridPane.columnIndex="2" styleClass="report-workspace-card" style="-fx-padding: 15; -fx-background-color: rgba(15, 118, 110, 0.05);">
-                            <Label text="Net Tax Liability (3B)" style="-fx-font-weight: bold; -fx-text-fill: -t-text-muted;" />
+                            <HBox alignment="CENTER_LEFT" spacing="10">
+                                <Label text="Net Tax Liability (3B)" style="-fx-font-weight: bold; -fx-text-fill: -t-text-muted;" HBox.hgrow="ALWAYS" />
+                                <Region HBox.hgrow="ALWAYS"/>
+                                <Button fx:id="adjustItcBtn" text="✎ Set Opening ITC" onAction="#handleAdjustItc" style="-fx-background-color: transparent; -fx-text-fill: -color-primary; -fx-padding: 0; -fx-font-size: 11px; -fx-underline: true;" />
+                            </HBox>
                             <HBox alignment="BOTTOM_LEFT" spacing="10">
                                 <Label fx:id="netLiabilityLabel" text="0.00" style="-fx-font-size: 24px; -fx-font-weight: 800; -fx-text-fill: -color-primary;" />
                                 <Label text="Payable" style="-fx-font-size: 11px; -fx-padding: 0 0 5 0; -fx-text-fill: -t-text-muted;" />
                             </HBox>
+                            <Label fx:id="openingItcLabel" text="Opening ITC: 0.00" style="-fx-font-size: 12px; -fx-text-fill: -t-text-muted; -fx-padding: 5 0 0 0;" />
                         </VBox>
                     </GridPane>
                     
INNER
patch src/main/resources/fxml/gst_filing.fxml < patch.diff
