package com.saitech.pos.util;

import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;

import java.io.PrintWriter;
import java.io.StringWriter;

public class GlobalExceptionHandler implements Thread.UncaughtExceptionHandler {


    @Override
    public void uncaughtException(Thread t, Throwable e) {
        // During JavaFX shutdown, Prism can dispose its graphics pipeline
        // before a final Glass input/layout callback runs. Do not log that
        // framework teardown race as a CredaERP failure or open a dialog after
        // the JavaFX toolkit has already started stopping.
        if ("true".equals(System.getProperty("pos.shutting.down"))) {
            return;
        }

        AppLogger.logCritical("UncaughtException", "Uncaught exception in thread: " + t.getName(), e);

        // Always defer the dialog until the current JavaFX pulse has finished.
        // Showing a nested modal dialog from a Timeline/layout callback causes
        // "showAndWait is not allowed during animation or layout processing".
        Platform.runLater(() -> showErrorDialog(e));
    }

    private void showErrorDialog(Throwable e) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("System Error");
        alert.setHeaderText("An unexpected error occurred");
        alert.setContentText("The system encountered an unexpected issue. The error has been logged. \n\n" +
                "Error: " + e.getLocalizedMessage());

        // Create expandable Exception.
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        e.printStackTrace(pw);
        String exceptionText = sw.toString();

        Label label = new Label("The exception stacktrace was:");

        TextArea textArea = new TextArea(exceptionText);
        textArea.setEditable(false);
        textArea.setWrapText(true);

        textArea.setMaxWidth(Double.MAX_VALUE);
        textArea.setMaxHeight(Double.MAX_VALUE);
        GridPane.setVgrow(textArea, Priority.ALWAYS);
        GridPane.setHgrow(textArea, Priority.ALWAYS);

        GridPane expContent = new GridPane();
        expContent.setMaxWidth(Double.MAX_VALUE);
        expContent.add(label, 0, 0);
        expContent.add(textArea, 0, 1);

        // Set expandable Exception into the dialog pane.
        alert.getDialogPane().setExpandableContent(expContent);

        alert.show();
    }
}
