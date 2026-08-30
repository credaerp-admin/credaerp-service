cat << 'INNER' > patch.diff
--- src/main/resources/fxml/main.fxml
+++ src/main/resources/fxml/main.fxml
@@ -19,6 +19,7 @@
                 <Label fx:id="taglineLabel" text="Multi-Vertical Retail POS" style="-fx-text-fill: -t-text-muted; -fx-font-size: 12px; -fx-font-weight: 600; -fx-padding: 3 0 0 0;" />
                 <Region HBox.hgrow="ALWAYS" />
                 <HBox spacing="15" alignment="CENTER">
+                    <Button fx:id="updateBtn" managed="false" visible="false" styleClass="btn-warning" text="✨ Update Available" onAction="#handleApplyUpdate"/>
                     <Label fx:id="trainingModeBadge" managed="false" styleClass="training-mode-badge" text="TRAINING SANDBOX" visible="false" />
                     <ToggleButton fx:id="trainingModeToggle" onAction="#toggleTrainingMode" styleClass="mode-toggle-button" text="Training Mode" />
                     <Label fx:id="dateLabel" style="-fx-text-fill: -t-text-muted; -fx-font-size: 13px; -fx-font-weight: 600;" />
INNER
patch src/main/resources/fxml/main.fxml < patch.diff
