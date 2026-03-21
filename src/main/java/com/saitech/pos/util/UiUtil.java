package com.saitech.pos.util;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.DialogPane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;

public final class UiUtil {
    private static final Logger logger = LoggerFactory.getLogger(UiUtil.class);
    private static final String APP_STYLESHEET = "/css/style.css";

    private UiUtil() {
    }

    public static Scene createStyledScene(Class<?> resourceClass, Parent root) {
        Scene scene = new Scene(root);
        String stylesheet = resolveStylesheet(resourceClass);
        if (stylesheet != null
                && !scene.getStylesheets().contains(stylesheet)
                && !root.getStylesheets().contains(stylesheet)) {
            scene.getStylesheets().add(stylesheet);
        }
        return scene;
    }

    public static void applyAppStyles(Class<?> resourceClass, Scene scene) {
        if (scene == null) {
            return;
        }

        String stylesheet = resolveStylesheet(resourceClass);
        if (stylesheet != null && !scene.getStylesheets().contains(stylesheet)) {
            scene.getStylesheets().add(stylesheet);
        }
    }

    public static void styleAlert(Class<?> resourceClass, Alert alert) {
        if (alert == null) {
            return;
        }

        Window activeWindow = getActiveWindow();
        if (activeWindow != null) {
            try {
                alert.initOwner(activeWindow);
            } catch (IllegalStateException ignored) {
                // Dialog owner cannot be changed once attached or visible.
            }
        }

        DialogPane dialogPane = alert.getDialogPane();
        if (dialogPane == null) {
            return;
        }

        String stylesheet = resolveStylesheet(resourceClass);
        if (stylesheet != null && !dialogPane.getStylesheets().contains(stylesheet)) {
            dialogPane.getStylesheets().add(stylesheet);
        }
    }

    public static void configureModal(Stage stage, Window owner) {
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        } else {
            stage.initModality(Modality.APPLICATION_MODAL);
        }
    }

    public static Window getActiveWindow() {
        return Window.getWindows().stream()
                .filter(Window::isShowing)
                .filter(Window::isFocused)
                .findFirst()
                .orElseGet(() -> Window.getWindows().stream()
                        .filter(Window::isShowing)
                        .findFirst()
                        .orElse(null));
    }

    private static String resolveStylesheet(Class<?> resourceClass) {
        URL stylesheetUrl = resourceClass.getResource(APP_STYLESHEET);
        if (stylesheetUrl == null) {
            logger.warn("Shared stylesheet {} not found", APP_STYLESHEET);
            return null;
        }
        return stylesheetUrl.toExternalForm();
    }
}
