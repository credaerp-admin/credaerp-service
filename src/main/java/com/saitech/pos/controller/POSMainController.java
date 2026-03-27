package com.saitech.pos.controller;

import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tab;
import javafx.scene.layout.StackPane;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.ResourceBundle;

public class POSMainController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(POSMainController.class);

    @FXML
    private TabPane posTabPane;
    @FXML
    private Tab billingTab;
    @FXML
    private Tab modifyInvoiceTab;
    @FXML
    private Tab returnTab;
    @FXML
    private Tab modifyReturnTab;
    @FXML
    private Tab reprintTab;
    @FXML
    private Tab customerTab;

    private InvoiceHistoryController modifyInvoiceTabPageController;
    private SalesReturnController returnTabPageController;
    private ReturnHistoryController modifyReturnTabPageController;
    private CustomerMasterController customerTabPageController;
    private final Map<Tab, Boolean> loadedTabs = new HashMap<>();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        initializeTabPlaceholders();
        Platform.runLater(() -> ensureTabLoaded(billingTab));

        posTabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
            ensureTabLoaded(newTab);
            if (newTab == modifyInvoiceTab && modifyInvoiceTabPageController != null) {
                modifyInvoiceTabPageController.handleSearch();
            } else if (newTab == modifyReturnTab && modifyReturnTabPageController != null) {
                modifyReturnTabPageController.handleSearch();
            } else if (newTab == customerTab && customerTabPageController != null) {
                customerTabPageController.handleSearch();
            }
        });
    }

    public void switchToReturnTab(String invoiceNo) {
        ensureTabLoaded(returnTab);
        posTabPane.getSelectionModel().select(returnTab);
        if (returnTabPageController != null) {
            returnTabPageController.loadInvoice(invoiceNo);
        }
    }

    private void initializeTabPlaceholders() {
        setLoadingPlaceholder(billingTab, "Loading billing workspace...");
        setLoadingPlaceholder(modifyInvoiceTab, "Open to load invoice history");
        setLoadingPlaceholder(returnTab, "Open to load return billing");
        setLoadingPlaceholder(modifyReturnTab, "Open to load return history");
        setLoadingPlaceholder(customerTab, "Open to load customer master");
    }

    private void ensureTabLoaded(Tab tab) {
        if (tab == null || Boolean.TRUE.equals(loadedTabs.get(tab))) {
            return;
        }

        String fxml = resolveFxml(tab);
        if (fxml == null) {
            return;
        }

        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/" + fxml));
            Parent content = loader.load();
            tab.setContent(content);
            wireController(tab, loader.getController());
            loadedTabs.put(tab, true);
        } catch (IOException e) {
            logger.error("Failed to lazy-load POS tab {}", tab.getText(), e);
        }
    }

    private void setLoadingPlaceholder(Tab tab, String text) {
        if (tab == null || tab.getContent() != null) {
            return;
        }
        Label label = new Label(text);
        label.setStyle("-fx-text-fill: #64748b; -fx-font-size: 14px;");
        ProgressIndicator progress = new ProgressIndicator();
        progress.setPrefSize(36, 36);
        progress.setMaxSize(36, 36);
        progress.setVisible(tab == billingTab);
        StackPane wrapper = new StackPane(new javafx.scene.layout.VBox(12, progress, label));
        wrapper.setStyle("-fx-background-color: -t-bg;");
        tab.setContent(wrapper);
    }

    private String resolveFxml(Tab tab) {
        if (tab == billingTab) {
            return "pos_billing.fxml";
        }
        if (tab == modifyInvoiceTab) {
            return "invoice_history.fxml";
        }
        if (tab == returnTab) {
            return "sales_return.fxml";
        }
        if (tab == modifyReturnTab) {
            return "return_history.fxml";
        }
        if (tab == customerTab) {
            return "customer.fxml";
        }
        return null;
    }

    private void wireController(Tab tab, Object controller) {
        if (tab == modifyInvoiceTab && controller instanceof InvoiceHistoryController invoiceHistoryController) {
            modifyInvoiceTabPageController = invoiceHistoryController;
            modifyInvoiceTabPageController.setParentController(this);
        } else if (tab == returnTab && controller instanceof SalesReturnController salesReturnController) {
            returnTabPageController = salesReturnController;
        } else if (tab == modifyReturnTab && controller instanceof ReturnHistoryController returnHistoryController) {
            modifyReturnTabPageController = returnHistoryController;
        } else if (tab == customerTab && controller instanceof CustomerMasterController customerMasterController) {
            customerTabPageController = customerMasterController;
        }
    }
}
