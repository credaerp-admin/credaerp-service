package com.saitech.pos.controller;

import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tab;
import javafx.geometry.Pos;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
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
    private boolean initialTabLoadScheduled;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        initializeTabPlaceholders();
        scheduleInitialTabLoad();

        posTabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
            updateScannerManagerState();
            ensureTabLoaded(newTab);
            refreshTabLayout(newTab);
            if (newTab == modifyInvoiceTab && modifyInvoiceTabPageController != null) {
                modifyInvoiceTabPageController.handleSearch();
            } else if (newTab == modifyReturnTab && modifyReturnTabPageController != null) {
                modifyReturnTabPageController.handleSearch();
            } else if (newTab == customerTab && customerTabPageController != null) {
                customerTabPageController.handleSearch();
            }
        });

        // Track when this entire POS view is shown/hidden by the main dashboard
        posTabPane.sceneProperty().addListener((obs, oldScene, newScene) -> updateScannerManagerState());
    }

    private void updateScannerManagerState() {
        boolean isPosVisible = posTabPane.getScene() != null;
        boolean isBillingTab = posTabPane.getSelectionModel().getSelectedItem() == billingTab;
        com.saitech.pos.service.ScannerManager.getInstance().setBillingScreenActive(isPosVisible && isBillingTab);
    }

    public void switchToReturnTab(String invoiceNo) {
        ensureTabLoaded(returnTab);
        posTabPane.getSelectionModel().select(returnTab);
        if (returnTabPageController != null) {
            returnTabPageController.loadInvoice(invoiceNo);
        }
    }

    private void initializeTabPlaceholders() {
        setTabPlaceholder(modifyInvoiceTab, "Open to load invoice history");
        setTabPlaceholder(returnTab, "Open to load return billing");
        setTabPlaceholder(modifyReturnTab, "Open to load return history");
        setTabPlaceholder(customerTab, "Open to load customer master");
    }

    private void scheduleInitialTabLoad() {
        if (initialTabLoadScheduled) {
            return;
        }
        initialTabLoadScheduled = true;
        Runnable loader = () -> Platform.runLater(this::loadInitiallySelectedTabWhenReady);
        posTabPane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                loader.run();
            }
        });
        if (posTabPane.getScene() != null) {
            loader.run();
        }
    }

    private void loadInitiallySelectedTabWhenReady() {
        if (posTabPane == null) {
            return;
        }
        if (posTabPane.getWidth() <= 0 || posTabPane.getHeight() <= 0) {
            Platform.runLater(this::loadInitiallySelectedTabWhenReady);
            return;
        }

        Tab selectedTab = posTabPane.getSelectionModel().getSelectedItem();
        if (selectedTab == null) {
            selectedTab = billingTab;
            posTabPane.getSelectionModel().select(billingTab);
        }

        ensureTabLoaded(selectedTab);
        refreshTabLayout(selectedTab);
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
            loader.setClassLoader(getClass().getClassLoader());
            Parent content = loader.load();
            tab.setContent(content);
            wireController(tab, loader.getController());
            loadedTabs.put(tab, true);
            refreshTabLayout(tab);
        } catch (IOException e) {
            logger.error("Failed to lazy-load POS tab {}", tab.getText(), e);
        }
    }

    private void setTabPlaceholder(Tab tab, String text) {
        if (tab == null || tab.getContent() != null) {
            return;
        }
        Label label = new Label(text);
        label.setStyle("-fx-text-fill: #64748b; -fx-font-size: 14px;");
        VBox body = new VBox(label);
        body.setAlignment(Pos.CENTER);
        StackPane wrapper = new StackPane(body);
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

    private void refreshTabLayout(Tab tab) {
        if (tab == null) {
            return;
        }
        Parent content = (Parent) tab.getContent();
        if (content == null) {
            return;
        }

        Platform.runLater(() -> {
            if (content instanceof Region region) {
                region.setMinSize(Region.USE_COMPUTED_SIZE, Region.USE_COMPUTED_SIZE);
                region.setPrefSize(Region.USE_COMPUTED_SIZE, Region.USE_COMPUTED_SIZE);
                region.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
            }
            content.applyCss();
            content.requestLayout();
            content.layout();
            posTabPane.requestLayout();
            posTabPane.layout();
        });
    }
}
