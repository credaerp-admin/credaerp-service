package com.saitech.pos.util;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AlertUtil {
    private static final Logger logger = LoggerFactory.getLogger(AlertUtil.class);

    public static void showInfo(String title, String message) {
        if ("true".equals(System.getProperty("pos.test.mode"))) {
            logger.info("Skipping showInfo alert in test mode: {} - {}", title, message);
            return;
        }
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        UiUtil.styleAlert(AlertUtil.class, alert);
        alert.showAndWait();
    }

    public static void showWarning(String title, String message) {
        if ("true".equals(System.getProperty("pos.test.mode"))) {
            logger.info("Skipping showWarning alert in test mode: {} - {}", title, message);
            return;
        }
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        UiUtil.styleAlert(AlertUtil.class, alert);
        alert.showAndWait();
    }

    public static void showError(String title, String message) {
        logger.error("Displaying error alert: {} - {}", title, message);
        if ("true".equals(System.getProperty("pos.test.mode"))) {
            logger.info("Skipping showError alert in test mode: {} - {}", title, message);
            return;
        }
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        UiUtil.styleAlert(AlertUtil.class, alert);
        alert.showAndWait();
    }

    public static boolean showConfirm(String title, String header, String message) {
        if ("true".equals(System.getProperty("pos.test.mode"))) {
            logger.info("Skipping showConfirm alert in test mode: {} - {} - {}", title, header, message);
            return true;
        }
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle(title);
        alert.setHeaderText(header);
        alert.setContentText(message);
        UiUtil.styleAlert(AlertUtil.class, alert);
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }
}
