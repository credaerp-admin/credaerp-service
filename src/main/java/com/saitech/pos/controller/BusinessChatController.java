package com.saitech.pos.controller;

import com.saitech.pos.service.BusinessChatService;
import com.saitech.pos.util.AppExecutor;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.net.URL;
import java.util.ResourceBundle;

public class BusinessChatController implements Initializable {
    @FXML private VBox messagesBox;
    @FXML private TextField questionField;
    @FXML private Button askButton;
    @FXML private Label statusLabel;
    @FXML private ScrollPane messagesScroll;

    private final BusinessChatService chatService = new BusinessChatService();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        addMessage("assistant", "Namaste / Nomoshkar 👋\nI am your Store AI Business Assistant, tailored for Owner, Cashier, Manager & CA.\n\n• Owner: Ask 'business overview' or 'profit'\n• Cashier: Ask 'Paracetamol stock' or 'substitute of Dolo 650'\n• Manager: Ask 'low stock' or 'what should I order'\n• CA: Ask 'this month GST' or 'day closure'\n\nType in English, Hinglish, or Banglish.");
        messagesScroll.setFitToWidth(true);
        messagesScroll.setPannable(true);
        messagesBox.setFillWidth(true);
    }

    @FXML private void ask() {
        String question = questionField.getText();
        if (question == null || question.isBlank() || askButton.isDisabled()) return;
        addMessage("user", question.trim());
        questionField.clear();
        askButton.setDisable(true);
        statusLabel.setText("Checking data...");
        AppExecutor.execute(() -> {
            BusinessChatService.ChatResponse response = chatService.answer(question);
            Platform.runLater(() -> {
                addMessage(response.error() ? "error" : "assistant", response.text());
                askButton.setDisable(false);
                statusLabel.setText(response.error() ? "Check database" : "Ready");
            });
        });
    }

    @FXML private void clearChat() {
        messagesBox.getChildren().clear();
        addMessage("assistant", "Chat cleared. Ask me about sales, stock, expiry, invoices, GST, or profit.");
    }

    @FXML private void useExample(javafx.event.ActionEvent event) {
        if (event.getSource() instanceof Button button) {
            questionField.setText(button.getText());
            questionField.requestFocus();
        }
    }

    private void addMessage(String role, String text) {
        Label message = new Label(text);
        message.setWrapText(true);
        message.setMaxWidth(Double.MAX_VALUE);
        message.getStyleClass().add("chat-message");
        message.getStyleClass().add("chat-" + role);
        messagesBox.getChildren().add(message);
        Platform.runLater(() -> messagesScroll.setVvalue(1.0));
    }
}
