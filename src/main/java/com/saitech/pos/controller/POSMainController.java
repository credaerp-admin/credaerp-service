package com.saitech.pos.controller;

import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.TabPane;
import javafx.scene.control.Tab;
import java.net.URL;
import java.util.ResourceBundle;

public class POSMainController implements Initializable {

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

    @FXML
    private InvoiceHistoryController modifyInvoiceTabPageController;
    @FXML
    private SalesReturnController returnTabPageController;
    @FXML
    private ReturnHistoryController modifyReturnTabPageController;
    @FXML
    private CustomerMasterController customerTabPageController;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        // Initialize child controllers with parent reference
        if (modifyInvoiceTabPageController != null) {
            modifyInvoiceTabPageController.setParentController(this);
        }

        posTabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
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
        posTabPane.getSelectionModel().select(returnTab);
        if (returnTabPageController != null) {
            returnTabPageController.loadInvoice(invoiceNo);
        }
    }
}
