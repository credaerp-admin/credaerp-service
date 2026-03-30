package com.saitech.pos.util;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.HBox;
import javafx.scene.Parent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * Non-blocking export status popup used for long-running PDF generation.
 */
public final class ExportStatusPopup {
    private static final Duration AUTO_HIDE_DELAY = Duration.seconds(4);

    private ExportStatusPopup() {
    }

    public static Handle showProgress(String title, String message) {
        FxHandle handle = new FxHandle();
        Platform.runLater(() -> handle.show(title, message));
        return handle;
    }

    public interface Handle {
        void success(String title, String message);
        void error(String title, String message);
        void close();
    }

    private static final class FxHandle implements Handle {
        private Popup popup;
        private Label titleLabel;
        private Label messageLabel;
        private Label badgeLabel;
        private ProgressIndicator progressIndicator;
        private PauseTransition autoHide;
        private Window owner;

        private void show(String title, String message) {
            owner = UiUtil.getActiveWindow();
            if (owner == null) {
                return;
            }

            popup = new Popup();
            popup.setAutoHide(false);
            popup.setHideOnEscape(false);

            progressIndicator = new ProgressIndicator();
            progressIndicator.setPrefSize(28, 28);
            progressIndicator.setMaxSize(28, 28);

            badgeLabel = new Label("WORKING");
            badgeLabel.setStyle("-fx-background-color: #1d4ed8;" +
                    "-fx-background-radius: 999;" +
                    "-fx-padding: 4 10;" +
                    "-fx-text-fill: white;" +
                    "-fx-font-size: 10px;" +
                    "-fx-font-weight: bold;");

            titleLabel = new Label(title);
            titleLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #163247;");
            titleLabel.setWrapText(true);

            messageLabel = new Label(message);
            messageLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: #475569;");
            messageLabel.setWrapText(true);

            VBox textBox = new VBox(4, titleLabel, messageLabel);
            HBox.setHgrow(textBox, Priority.ALWAYS);

            HBox body = new HBox(12, progressIndicator, textBox, badgeLabel);
            body.setAlignment(Pos.CENTER_LEFT);

            StackPane root = new StackPane(body);
            root.setPadding(new Insets(14, 16, 14, 16));
            root.setPrefWidth(360);
            root.setMaxWidth(360);
            root.setStyle("-fx-background-color: white;" +
                    "-fx-border-color: #d9e3ea;" +
                    "-fx-border-radius: 14;" +
                    "-fx-background-radius: 14;" +
                    "-fx-effect: dropshadow(gaussian, rgba(15,23,42,0.16), 22, 0.2, 0, 6);");

            popup.getContent().add(root);
            popup.show(owner);
            position();
        }

        @Override
        public void success(String title, String message) {
            Platform.runLater(() -> finish(title, message, "DONE", "#15803d"));
        }

        @Override
        public void error(String title, String message) {
            Platform.runLater(() -> finish(title, message, "FAILED", "#b91c1c"));
        }

        @Override
        public void close() {
            Platform.runLater(this::hideNow);
        }

        private void finish(String title, String message, String badge, String color) {
            if (popup == null || !popup.isShowing()) {
                return;
            }

            titleLabel.setText(title);
            messageLabel.setText(message);
            badgeLabel.setText(badge);
            badgeLabel.setStyle("-fx-background-color: " + color + ";" +
                    "-fx-background-radius: 999;" +
                    "-fx-padding: 4 10;" +
                    "-fx-text-fill: white;" +
                    "-fx-font-size: 10px;" +
                    "-fx-font-weight: bold;");
            progressIndicator.setVisible(false);
            progressIndicator.setManaged(false);
            position();
            scheduleHide();
        }

        private void scheduleHide() {
            if (autoHide != null) {
                autoHide.stop();
            }
            autoHide = new PauseTransition(AUTO_HIDE_DELAY);
            autoHide.setOnFinished(event -> hideNow());
            autoHide.playFromStart();
        }

        private void hideNow() {
            if (autoHide != null) {
                autoHide.stop();
                autoHide = null;
            }
            if (popup != null) {
                popup.hide();
                popup = null;
            }
        }

        private void position() {
            if (popup == null || owner == null || !popup.isShowing()) {
                return;
            }
            popup.getContent().forEach(node -> {
                node.applyCss();
                if (node instanceof Parent parent) {
                    parent.layout();
                }
            });
            double popupWidth = popup.getWidth() > 0 ? popup.getWidth() : 360;
            double x = owner.getX() + owner.getWidth() - popupWidth - 24;
            double y = owner.getY() + owner.getHeight() - 110;
            popup.setX(Math.max(owner.getX() + 16, x));
            popup.setY(Math.max(owner.getY() + 16, y));
        }
    }
}
