package com.saitech.pos.controller;

import com.saitech.pos.dao.DrugScheduleDAO;
import com.saitech.pos.dao.AdvanceOrderDAO;
import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.DoctorDAO;
import com.saitech.pos.dao.HeldSaleDAO;
import com.saitech.pos.dao.RetailAssistantBillDAO;
import com.saitech.pos.dao.HsnMasterDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ItemVariantDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.util.AppExecutor;
import java.util.Map;
import java.util.UUID;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.dao.AnalyticsDAO;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.HeldSale;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.AdvanceOrder;
import com.saitech.pos.model.AdvanceOrderItem;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.SalePaymentUtil;
import com.saitech.pos.util.CashTenderUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AdvanceOrderWorkflowUtil;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.PosWorkflowContext;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.PharmacyQuantityUtil;
import com.saitech.pos.util.Gs1BarcodeUtil;
import com.saitech.pos.util.TableFormatUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.concurrent.Task;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.Scene;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.converter.IntegerStringConverter;
import org.controlsfx.control.textfield.TextFields;
import javafx.geometry.Insets;
import javafx.geometry.Pos;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;
import com.saitech.pos.service.*;
import com.saitech.pos.service.payment.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class POSController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(POSController.class);
    private final TaxCalculationService taxCalculationService = new TaxCalculationService();
    /** Guards the whole checkout transaction, including integrated payment and printing. */
    private final AtomicBoolean saveInProgress = new AtomicBoolean(false);

    @FXML
    private TextField searchField;
    @FXML
    private TextField doctorNameField;
    @FXML
    private TextField creditNoteField;
    @FXML
    private TableView<SaleItem> billTable;
    @FXML
    private CheckBox smartBillingToggle;
    @FXML
    private DatePicker billingDatePicker;
    @FXML
    private Label backdatedBadgeLabel;
    @FXML
    private TableColumn<SaleItem, String> itemNameCol;
    @FXML
    private TableColumn<SaleItem, String> variantCol;
    @FXML
    private TableColumn<SaleItem, String> hsnCol;
    @FXML
    private TableColumn<SaleItem, String> rackCol;
    @FXML
    private TableColumn<SaleItem, String> batchCol;

    @FXML
    private TableColumn<SaleItem, LocalDate> expiryCol;
    @FXML
    private TableColumn<SaleItem, String> qtyCol;
    @FXML
    private TableColumn<SaleItem, String> freeQtyCol;
    @FXML
    private TableColumn<SaleItem, String> looseQtyCol;
    @FXML
    private TableColumn<SaleItem, BigDecimal> tagMrpCol; // Printed tag MRP (Retail only)
    @FXML
    private TableColumn<SaleItem, BigDecimal> mrpCol; // MRP in Pharmacy; Sale Price in Retail
    @FXML
    private TableColumn<SaleItem, String> discCol; // Item-level discount %
    @FXML
    private TableColumn<SaleItem, BigDecimal> itemPriceCol; // Base price (excl tax)
    @FXML
    private TableColumn<SaleItem, BigDecimal> cgstCol; // Combined GST percentage shown in the item grid
    @FXML
    private TableColumn<SaleItem, BigDecimal> sgstCol; // Retained for FXML compatibility; hidden in the item grid
    @FXML
    private TableColumn<SaleItem, BigDecimal> igstCol; // IGST amount
    @FXML
    private TableColumn<SaleItem, BigDecimal> netCol; // Net amount after tax
    @FXML
    private TableColumn<SaleItem, Void> actionCol;

    @FXML
    private TextField cashDiscountField;
    @FXML
    private Label totalTaxableLabel; // Total taxable value
    @FXML
    private Label totalCgstLabel; // Total CGST
    @FXML
    private Label totalSgstLabel; // Total SGST
    @FXML
    private Label totalIgstLabel; // Total IGST
    @FXML
    private Label totalMrpLabel; // Total MRP
    @FXML
    private Label netTotalLabel; // Final bill amount
    @FXML
    private Label itemCountLabel;
    @FXML
    private Label posPlaceOfSupplyLabel;
    @FXML
    private Label posTaxTypeLabel;
    @FXML
    private VBox promoStatusBox;
    @FXML
    private Label promoOfferNamesLabel;
    @FXML
    private Label promoSavingsLabel;

    @FXML
    private VBox walkInBox;
    @FXML
    private VBox customerInfoBox;
    @FXML
    private Label customerNameLabel;
    @FXML
    private Label walkInTitleLabel, walkInSubtitleLabel;
    @FXML
    private Button posSelectCustomerBtn;
    @FXML
    private Label customerPhoneLabel;
    @FXML
    private Label customerOutstandingLabel;
    @FXML
    private Label customerLocationLabel;

    @FXML
    private ToggleButton cashBtn;
    @FXML
    private ToggleButton cardBtn;
    @FXML
    private ToggleButton upiBtn;
    @FXML
    private ToggleButton creditBtn;
    @FXML
    private ToggleGroup paymentGroup;
    @FXML
    private Button splitPaymentBtn;
    @FXML
    private Label paymentSummaryLabel;
    @FXML
    private VBox cashTenderBox;
    @FXML
    private TextField cashReceivedField;
    @FXML
    private Label changeDueLabel;
    private BigDecimal lastSuggestedCashReceived;

    // Transport Details (Phase 2)
    private String transporterId;
    private String transporterName;
    private String vehicleNo;
    private BigDecimal transportDistance;
    private String ewayBillNo;

    @FXML
    private VBox creditBox;
    @FXML
    private Label availableCreditLabel;
    @FXML
    private Label appliedCreditLabel;
    @FXML
    private ProgressIndicator posProgress;
    @FXML
    private Label posStatusLabel;
    @FXML
    private Button saveBtn;
    @FXML
    private Button holdBillBtn;
    @FXML
    private Button resumeBillBtn;
    @FXML
    private HBox exchangeBox;
    @FXML
    private Button exchangeBtn;
    @FXML
    private Button quotationBtn;

    private String activeAppliedPromotionsSummary = "";
    private BigDecimal activePromoSavingsTotal = BigDecimal.ZERO;

    private final POSCartService cartService = new POSCartService();
    private ObservableList<SaleItem> billItems = cartService.getBillItems();
    private final BarcodeProcessingService barcodeProcessingService = new BarcodeProcessingService();
    private ItemDAO itemDAO = new ItemDAO();
    private CustomerDAO customerDAO = new CustomerDAO();
    private DoctorDAO doctorDAO = new DoctorDAO();
    private SaleDAO saleDAO = new SaleDAO();
    private ItemVariantDAO variantDAO = new ItemVariantDAO();
    private com.saitech.pos.dao.QuotationDAO quotationDAO = new com.saitech.pos.dao.QuotationDAO();
    private AnalyticsDAO analyticsDAO = new AnalyticsDAO();
    private com.saitech.pos.dao.CompanySettingsDAO companySettingsDAO = new com.saitech.pos.dao.CompanySettingsDAO();
    private HeldSaleDAO heldSaleDAO = new HeldSaleDAO();
    private UUID activeAssistantRequestId;
    private AdvanceOrderDAO advanceOrderDAO = new AdvanceOrderDAO();
    private DrugScheduleDAO scheduleDAO = new DrugScheduleDAO();
    private com.saitech.pos.dao.DayClosureDAO dayClosureDAO = new com.saitech.pos.dao.DayClosureDAO();
    private com.saitech.pos.dao.ShortageDAO shortageDAO = new com.saitech.pos.dao.ShortageDAO();
    private String paymentMode = "Cash";
    private List<SalePayment> configuredPayments = new ArrayList<>();
    @FXML
    private Label customerPointsLabel;
    @FXML
    private Button redeemPointsBtn;
    @FXML
    private VBox loyaltyStatusBox;
    @FXML
    private Label appliedLoyaltyPointsLabel;
    @FXML
    private Label appliedLoyaltyValueLabel;
    private Customer selectedCustomer = null;
    private SaleItem guidedEditItem = null;
    private SaleReturn appliedCreditNote = null;
    private BigDecimal appliedCreditAmountVal = BigDecimal.ZERO;

    // Loyalty Redemption State
    private int appliedLoyaltyPoints = 0;
    private BigDecimal appliedLoyaltyAmountVal = BigDecimal.ZERO;
    private boolean loyaltyEnabledCache = false;
    private CompanySettings loyaltySettingsCache = new CompanySettings();
    private final AtomicLong creditNoteLookupRequestVersion = new AtomicLong();
    private Integer activeAdvanceOrderId;
    private String activeAdvanceOrderNo;
    private BigDecimal activeAdvanceAmountPaid = BigDecimal.ZERO;
    private Integer loadedQuotationId = null;
    private String loadedQuotationNo = null;
    private boolean regulatoryWarningShownForCurrentBill = false;
    private javafx.scene.control.Alert activeRegulatoryAlert;
    private String activeRemoteCheckoutDeviceId;
    private String activeRemoteInvoiceNo;
    private Alert activeRemoteBillAlert;
    private Stage activeRemoteInvoicePreview;

    private static class HeldSaleResumeContext {
        final HeldSale heldSale;
        final Customer customer;
        final SaleReturn creditNote;

        HeldSaleResumeContext(HeldSale heldSale, Customer customer, SaleReturn creditNote) {
            this.heldSale = heldSale;
            this.customer = customer;
            this.creditNote = creditNote;
        }
    }

    private static class SaveBillResult {
        final SaleInvoice invoice;
        final String warningMessage;

        SaveBillResult(SaleInvoice invoice, String warningMessage) {
            this.invoice = invoice;
            this.warningMessage = warningMessage;
        }
    }

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTableColumns();
        billTable.setItems(billItems);
        billTable.setEditable(true);

        // Gate all loyalty UI based on admin setting (load asynchronously to avoid
        // blocking UI)
        if (customerPointsLabel != null) {
            customerPointsLabel.setVisible(false);
            customerPointsLabel.setManaged(false);
        }
        if (redeemPointsBtn != null) {
            redeemPointsBtn.setVisible(false);
            redeemPointsBtn.setManaged(false);
        }
        if (loyaltyStatusBox != null) {
            loyaltyStatusBox.setVisible(false);
            loyaltyStatusBox.setManaged(false);
        }

        javafx.concurrent.Task<CompanySettings> loyaltyTask = new javafx.concurrent.Task<>() {
            @Override
            protected CompanySettings call() {
                CompanySettings settings = companySettingsDAO.getSettings();
                return settings != null ? settings : new CompanySettings();
            }

            @Override
            protected void succeeded() {
                loyaltySettingsCache = getValue();
                loyaltyEnabledCache = loyaltySettingsCache.isLoyaltyEnabled();
                boolean enabled = loyaltyEnabledCache;
                if (customerPointsLabel != null) {
                    customerPointsLabel.setVisible(enabled);
                    customerPointsLabel.setManaged(enabled);
                }
                if (redeemPointsBtn != null) {
                    redeemPointsBtn.setVisible(enabled);
                    redeemPointsBtn.setManaged(enabled);
                }
            }
        };
        AppExecutor.runTask(loyaltyTask);

        // Enable keyboard shortcuts
        billTable.addEventFilter(KeyEvent.KEY_PRESSED, this::handleTableKeyPress);

        // Feature Guards
        if (doctorNameField != null) {
            doctorNameField.setVisible(FeatureFlags.isPharmacy());
            doctorNameField.setManaged(FeatureFlags.isPharmacy());
        }

        if (smartBillingToggle != null) {
            boolean isRetailVertical = !FeatureFlags.isPharmacy();
            smartBillingToggle.setSelected(isRetailVertical);
            smartBillingToggle.setVisible(isRetailVertical);
            smartBillingToggle.setManaged(isRetailVertical);
            toggleBillingMode(); // Initialize visibility based on vertical
        }

        initializeBillingDatePicker();

        // Auto-complete for search field (minimum 3 characters) with asynchronous
        // lookups
        TextFields.bindAutoCompletion(searchField, param -> {
            String text = param.getUserText();
            if (text.length() < 2) {
                return new ArrayList<Item>();
            }

            // Note: ControlsFX's AutoCompletionBinding has built-in support for suggestions
            // but we can provide a list that is fetched in the background if we want,
            // OR we can just rely on the DAO being fast.
            // However, to be "as async as possible", we should perform the DAO search
            // in a way that doesn't block the UI thread during the suggestion calculation.
            // ControlsFX calls this callback on a background thread by default if
            // using the default suggestion provider, but let's be explicit and
            // ensure we aren't doing blocking work on the FX thread.

            return itemDAO.searchItems(text);
        }, new javafx.util.StringConverter<Item>() {
            @Override
            public String toString(Item item) {
                if (item == null)
                    return "";
                String display = item.getName();
                if (item.getGenericName() != null && !item.getGenericName().isEmpty()) {
                    display += " [" + item.getGenericName() + "]";
                }
                if (item.getRackName() != null && !item.getRackName().isEmpty()) {
                    display += " (Rack: " + item.getRackName() + ")";
                }
                if (item.getBarcode() != null && !item.getBarcode().isEmpty()) {
                    display += " {" + item.getBarcode() + "}";
                }
                return display;
            }

            @Override
            public Item fromString(String string) {
                return null;
            }
        }).setOnAutoCompleted(event -> {
            Item selected = event.getCompletion();
            if (selected != null) {
                addSelectedItemToBill(selected);
            }
        });

        // Add item on Enter
        searchField.setOnAction(e -> addItemByInput());

        // Recalculate totals when bill changes
        billItems.addListener((ListChangeListener<SaleItem>) c -> updateTotals());
        cashDiscountField.textProperty().addListener((obs, oldVal, newVal) -> updateTotals());
        if (cashReceivedField != null) {
            cashReceivedField.textProperty().addListener((obs, oldVal, newVal) -> updateCashChangeDisplay());
        }

        syncPaymentToggleSelection();
        refreshPaymentSummary();

        // Global keyboard shortcuts
        searchField.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                newScene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                    if (event.getCode() == KeyCode.F2 || (event.isAltDown() && event.getCode() == KeyCode.N)) {
                        newBill();
                        event.consume();
                    } else if (event.getCode() == KeyCode.F3 || event.getCode() == KeyCode.F1) {
                        searchField.requestFocus();
                        event.consume();
                    } else if (event.getCode() == KeyCode.F5) {
                        selectCustomer();
                        event.consume();
                    } else if (event.isAltDown() && event.getCode() == KeyCode.M) {
                        handlePaymentToggle();
                        event.consume();
                    } else if (event.getCode() == KeyCode.F12) {
                        saveBill();
                        event.consume();
                    } else if (event.isAltDown() && event.getCode() == KeyCode.H) {
                        handleHoldBill();
                        event.consume();
                    } else if (event.isAltDown() && event.getCode() == KeyCode.R) {
                        handleResumeHeldBill();
                        event.consume();
                    } else if (event.isAltDown() && event.getCode() == KeyCode.D) {
                        promptBulkDiscount();
                        event.consume();
                    } else if (event.getCode() == KeyCode.ESCAPE) {
                        searchField.clear();
                        event.consume();
                    }
                });
            }
        });

        // Layout Pulse: Ensure terminal is fully expanded on initial load
        Platform.runLater(() -> {
            billTable.requestLayout();
            searchField.requestFocus();
            autoResumePendingHeldSale();
        });

        // Auto-resume queued held sales when POS tab becomes visible (e.g. after
        // Advance Order conversion)
        billTable.visibleProperty().addListener((obs, wasVisible, isNowVisible) -> {
            if (Boolean.TRUE.equals(isNowVisible)) {
                Platform.runLater(this::autoResumePendingHeldSale);
            }
        });
        // Also listen for parent visibility changes (tab switching)
        billTable.parentProperty().addListener((obs, oldParent, newParent) -> {
            if (newParent != null) {
                newParent.visibleProperty().addListener((o2, was2, now2) -> {
                    if (Boolean.TRUE.equals(now2)) {
                        Platform.runLater(this::autoResumePendingHeldSale);
                    }
                });
            }
        });

        if (exchangeBox != null) {
            exchangeBox.setManaged(Capabilities.supportsExchangeWorkflow());
            exchangeBox.setVisible(Capabilities.supportsExchangeWorkflow());
        }

        // Apply Terminology
        applyTerminology();

        // ===== MOBILE SCANNER COMPANION =====
        // Subscribe to events dispatched from paired phones over LAN WebSocket
        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.RemoteScanEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.RemoteScanEvent.class, this::handleRemoteScan);
                
        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.ClearCartEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.ClearCartEvent.class, e -> {
                    resetBillState();
                    broadcastCartState();
                });
                
        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.RemoveCartItemEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.RemoveCartItemEvent.class, this::handleRemoveCartItemEvent);
                
        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.CatalogSyncRequestEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.CatalogSyncRequestEvent.class, this::handleCatalogSyncRequest);
                
        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.CheckoutRequestEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.CheckoutRequestEvent.class, this::handleCheckoutRequest);

        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.SaveQuotationRequestEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.SaveQuotationRequestEvent.class, this::handleSaveQuotationRequest);

        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.CreateAdvanceOrderRequestEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.CreateAdvanceOrderRequestEvent.class, this::handleCreateAdvanceOrderRequest);
                
        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.UpdateItemDiscountEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.UpdateItemDiscountEvent.class, this::handleUpdateItemDiscountEvent);

        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.UpdateAllDiscountsEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.UpdateAllDiscountsEvent.class, this::handleUpdateAllDiscountsEvent);
                
        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.UpdateItemQtyEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.UpdateItemQtyEvent.class, this::handleUpdateItemQtyEvent);
                
        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.StockQueryEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.StockQueryEvent.class, this::handleStockQueryRequest);
                
        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.DismissWarningEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.DismissWarningEvent.class, this::handleDismissWarning);

        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.MobileBillAcknowledgedEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.MobileBillAcknowledgedEvent.class,
                this::handleMobileBillAcknowledged);

        com.saitech.pos.util.EventBus.clear(com.saitech.pos.event.MobileBillActionEvent.class);
        com.saitech.pos.util.EventBus.subscribe(
                com.saitech.pos.event.MobileBillActionEvent.class,
                this::handleMobileBillAction);
                
        setupScannerStatusRefresh();
    }

    private void applyTerminology() {
        String customerTerm = FeatureFlags.getCustomerTerm();
        String itemTerm = FeatureFlags.getItemTerm();

        if (posSelectCustomerBtn != null)
            posSelectCustomerBtn.setText("👤 Select " + customerTerm);
        if (itemNameCol != null)
            itemNameCol.setText(itemTerm + " Name");

        if (walkInTitleLabel != null)
            walkInTitleLabel.setText(customerTerm + " Not Selected");
        if (walkInSubtitleLabel != null)
            walkInSubtitleLabel.setText("Select " + customerTerm.toLowerCase() + " or choose Skip to Walk-in");

        if (searchField != null) {
            if (smartBillingToggle != null && smartBillingToggle.isSelected()) {
                searchField.setPromptText("Smart Scan (Barcode/SKU)...");
            } else {
                searchField.setPromptText("Scan Barcode or Type " + itemTerm + " Name...");
            }
        }
    }

    private void addSelectedItemToBill(Item item) {
        addSelectedItemToBill(item, null);
    }

    private void addSelectedItemToBill(Item item, Gs1BarcodeUtil.Parsed gs1) {
        if (item != null) {
            if (gs1 == null && (Capabilities.supportsVariants() || smartBillingToggle.isSelected())) {
                // If it's a direct SKU barcode scan, we should resolve variant instantly
                String input = searchField.getText().trim();
                ItemVariant skuResolvedVariant = variantDAO.getVariantBySku(input);
                if (skuResolvedVariant != null) {
                    addItemToBill(item, null, skuResolvedVariant);
                    searchField.clear();
                    return;
                }

                List<ItemVariant> variants = variantDAO.getVariantsByItem(item.getId());
                if (!variants.isEmpty()) {
                    VariantSelectionResult selection = showVariantSelectionDialog(item, variants);
                    if (selection != null) {
                        if (selection.bulkQuantities() != null && !selection.bulkQuantities().isEmpty()) {
                            for (Map.Entry<ItemVariant, Integer> entry : selection.bulkQuantities().entrySet()) {
                                if (entry.getValue() > 0) {
                                    addItemToBill(item, null, entry.getKey(), entry.getValue());
                                }
                            }
                            searchField.clear();
                            rearmBarcodeScanner(true);
                        } else if (selection.singleVariant() != null) {
                            addItemToBill(item, null, selection.singleVariant(), 1);
                        }
                        return;
                    } else {
                        rearmBarcodeScanner(true);
                        return;
                    }
                }
            }

            Task<List<ItemBatch>> loadBatchesTask = new Task<>() {
                @Override
                protected List<ItemBatch> call() throws Exception {
                    return itemDAO.getBatchesForSale(item.getId(), activeAdvanceOrderId);
                }

                @Override
                protected void succeeded() {
                    List<ItemBatch> batches = getValue();
                    List<ItemBatch> sellableBatches = filterSellableBatches(batches, LocalDate.now());
                    if (gs1 != null) {
                        ItemBatch exactBatch = sellableBatches.stream()
                                .filter(batch -> gs1.batch().equalsIgnoreCase(batch.getBatchNo()))
                                .findFirst().orElse(null);
                        if (exactBatch == null) {
                            showAlert("Scanned batch " + gs1.batch() + " was not found or is not sellable for "
                                    + item.getName() + ".", Alert.AlertType.WARNING);
                            rearmBarcodeScanner(true);
                        } else {
                            addItemToBill(item, exactBatch, null);
                        }
                    } else if (sellableBatches.isEmpty()) {
                        handleNoSellableBatches(item, true);
                    } else if (sellableBatches.size() == 1) {
                        // Only one sellable batch — add directly (no interruption)
                        addItemToBill(item, sellableBatches.get(0), null);
                    } else {
                        // Multiple batches with different MRP/purchase rate — let pharmacist choose
                        showBatchSelectionDialog(item, sellableBatches);
                    }
                }
            };
            AppExecutor.runTask(loadBatchesTask);
        }
    }

    private record VariantSelectionResult(ItemVariant singleVariant, Map<ItemVariant, Integer> bulkQuantities) {}

    private VariantSelectionResult showVariantSelectionDialog(Item item, List<ItemVariant> variants) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/variant_selector.fxml"));
            VBox root = loader.load();
            VariantSelectorController controller = loader.getController();
            controller.init(item, variants);

            Stage stage = new Stage();
            stage.setTitle("Select Variant - " + item.getName());
            stage.initModality(javafx.stage.Modality.APPLICATION_MODAL);
            stage.initOwner(searchField.getScene().getWindow());
            stage.setScene(new Scene(root));
            stage.showAndWait();

            if (!controller.getSelectedVariantQuantities().isEmpty()) {
                return new VariantSelectionResult(null, controller.getSelectedVariantQuantities());
            } else if (controller.getSelectedVariant() != null) {
                return new VariantSelectionResult(controller.getSelectedVariant(), null);
            }
            return null;
        } catch (Exception e) {
            logger.error("Error showing variant selector", e);
            return null;
        }
    }

    static boolean isBatchSellable(ItemBatch batch, LocalDate today) {
        if (batch == null || batch.getQuantity() <= 0) {
            return false;
        }
        LocalDate expiryDate = batch.getExpiryDate();
        return expiryDate == null || !expiryDate.isBefore(today);
    }

    static boolean exceedsAvailableQuantity(int requestedQuantity, int availableQuantity) {
        return requestedQuantity > availableQuantity;
    }

    /**
     * Resolves the per-pack unit count for a SaleItem.
     * Option A locks ratio=1 for all items, so unitRatio on SaleItem is always 1.
     * The actual count ("7 TABS" -> 7) is parsed from netContent as a fallback.
     */
    private int parsePackCount(SaleItem si) {
        return com.saitech.pos.util.PharmacyQuantityUtil.effectiveStockMultiplier(
                null, si.getUnitRatio(), si.getNetContent(), null)
                .setScale(0, RoundingMode.HALF_UP)
                .intValue();
    }

    public static List<ItemBatch> filterSellableBatches(List<ItemBatch> batches, LocalDate today) {
        if (batches == null || batches.isEmpty()) {
            return new ArrayList<>();
        }
        return batches.stream()
                .filter(batch -> isBatchSellable(batch, today))
                .toList();
    }

    private boolean sameBatchSelection(SaleItem saleItem, ItemBatch batch) {
        if (saleItem == null || batch == null) {
            return false;
        }
        if (saleItem.getBatchId() > 0 && batch.getId() > 0) {
            return saleItem.getBatchId() == batch.getId();
        }
        return Objects.equals(saleItem.getBatchNo(), batch.getBatchNo());
    }

    private void handlePaymentToggle() {
        String[] modes = { "Cash", "Card", "UPI", "Credit" };
        int currentIndex = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equalsIgnoreCase(paymentMode)) {
                currentIndex = (i + 1) % modes.length;
                break;
            }
        }
        String newMode = modes[currentIndex];
        applySinglePaymentMode(newMode);

        // Requirement: Silent toggle for speed. Update label instead of Alert.
        if (paymentSummaryLabel != null) {
            paymentSummaryLabel.setText("Active Mode: " + newMode.toUpperCase());
            paymentSummaryLabel.setStyle("-fx-text-fill: -color-primary; -fx-font-weight: 800;");
        }
    }

    @FXML
    private void toggleBillingMode() {
        boolean smart = smartBillingToggle.isSelected();

        // Toggle Column Visibility
        if (variantCol != null) {
            variantCol.setVisible(smart && Capabilities.supportsVariants());
        }

        // Hide Pharmacy specific columns in Smart Mode
        if (batchCol != null)
            batchCol.setVisible(!smart && Capabilities.requiresBatchTracking());
        if (expiryCol != null)
            expiryCol.setVisible(!smart && Capabilities.requiresExpiryTracking());
        if (hsnCol != null)
            hsnCol.setVisible(true); // GST HSN code stays visible in all billing modes
        if (rackCol != null)
            rackCol.setVisible(true); // Requirement: Rack should be visible even in smart mode
        if (looseQtyCol != null)
            looseQtyCol.setVisible(true); // Pack Size always visible

        // Toggle Doctor field visibility in header
        if (doctorNameField != null) {
            doctorNameField.setVisible(!smart && FeatureFlags.isPharmacy());
            doctorNameField.setManaged(!smart && FeatureFlags.isPharmacy());
        }

        if (smart) {
            searchField.setPromptText("Smart Scan (Barcode/SKU)...");
        } else {
            searchField.setPromptText("Scan Barcode or Type " + FeatureFlags.getItemTerm() + " Name...");
        }

        billTable.requestLayout();
    }

    static String resolveBillingRateColumnTitle(boolean isPharmacy, boolean isWholesaleCustomer) {
        if (isPharmacy) {
            return "MRP";
        }
        return isWholesaleCustomer ? "Wholesale Price" : "Sale Price";
    }

    private void updatePricingModeHeader() {
        if (mrpCol == null) {
            return;
        }
        boolean isWholesale = selectedCustomer != null
                && "WHOLESALE".equalsIgnoreCase(selectedCustomer.getCustomerType());
        mrpCol.setText(resolveBillingRateColumnTitle(FeatureFlags.isPharmacy(), isWholesale));
    }

    private void setupTableColumns() {
        billTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);

        itemNameCol.setPrefWidth(210);
        hsnCol.setPrefWidth(95);
        rackCol.setPrefWidth(85);
        batchCol.setPrefWidth(85);
        expiryCol.setPrefWidth(70);
        qtyCol.setPrefWidth(60);
        looseQtyCol.setMinWidth(55);
        looseQtyCol.setPrefWidth(70);
        if (tagMrpCol != null) {
            tagMrpCol.setPrefWidth(75);
            tagMrpCol.setVisible(!FeatureFlags.isPharmacy());
        }
        mrpCol.setPrefWidth(85);
        updatePricingModeHeader();
        discCol.setMinWidth(60);
        discCol.setPrefWidth(75);
        cgstCol.setMinWidth(55);
        cgstCol.setPrefWidth(65);
        sgstCol.setMinWidth(0);
        sgstCol.setPrefWidth(0);
        netCol.setPrefWidth(95);
        
        actionCol.setMinWidth(35);
        actionCol.setPrefWidth(35);
        actionCol.setMaxWidth(35);

        com.saitech.pos.model.ColumnType textType = com.saitech.pos.model.ColumnType.TEXT;
        TableFormatUtil.setupRichCellFactory(itemNameCol, textType);

        if (variantCol != null) {
            variantCol.setCellValueFactory(new PropertyValueFactory<>("variantName"));
        }

        if (!billTable.getStyleClass().contains("entry-ledger-table")) {
            billTable.getStyleClass().add("entry-ledger-table");
        }

        itemNameCol.setCellValueFactory(cellData -> {
            SaleItem item = cellData.getValue();
            return new SimpleStringProperty(item.getItemName());
        });
        itemNameCol.setCellFactory(tc -> new TableCell<SaleItem, String>() {
            private final VBox container = new VBox(1);
            private final Label brandLabel = new Label();
            private final Label saltLabel = new Label();
            {
                brandLabel.getStyleClass().add("ledger-item-name");
                saltLabel.getStyleClass().add("ledger-item-salt");
                container.setAlignment(Pos.CENTER_LEFT);
                container.setPadding(new Insets(0, 0, 0, 0));
                brandLabel.setWrapText(true);
                saltLabel.setWrapText(true);
                brandLabel.prefWidthProperty().bind(tc.widthProperty().subtract(15));
                saltLabel.prefWidthProperty().bind(tc.widthProperty().subtract(15));
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                } else {
                    SaleItem si = getTableView().getItems().get(getIndex());
                    String packInfo = (si.getNetContent() != null && !si.getNetContent().isBlank()) ? " (" + si.getNetContent() + ")" : "";
                    brandLabel.setText(si.getItemName() + packInfo);
                    String genericName = si.getGenericName() != null ? si.getGenericName().trim() : "";
                    container.getChildren().setAll(brandLabel);
                    if (!genericName.isEmpty()) {
                        saltLabel.setText(genericName);
                        container.getChildren().add(saltLabel);
                    }
                    setGraphic(container);
                }
            }
        });

        hsnCol.setCellValueFactory(new PropertyValueFactory<>("hsnCode"));
        hsnCol.setStyle("-fx-alignment: CENTER;");
        hsnCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                String normalizedHsn = HsnMasterDAO.normalizeHsnCode(item);
                setText(normalizedHsn.isBlank() ? "-" : normalizedHsn);
                setGraphic(null);
            }
        });

        rackCol.setCellValueFactory(cellData -> new SimpleStringProperty(
                cellData.getValue().getRackName() != null ? cellData.getValue().getRackName() : ""));
        rackCol.setStyle("-fx-alignment: CENTER; -fx-font-weight: bold; -fx-text-fill: -t-primary;");
        rackCol.setCellFactory(column -> new TableCell<SaleItem, String>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                } else if (item == null || item.isBlank()) {
                    setText("-");
                } else {
                    setText(item);
                }
            }
        });

        batchCol.setCellValueFactory(new PropertyValueFactory<>("batchNo"));
        batchCol.setStyle("-fx-alignment: CENTER;");
        expiryCol.setCellValueFactory(new PropertyValueFactory<>("expiryDate"));
        expiryCol.setStyle("-fx-alignment: CENTER;");
        expiryCol.setCellFactory(column -> new TableCell<SaleItem, LocalDate>() {
            private final DateTimeFormatter formatter = DateTimeFormatter.ofPattern("MM/yy");

            @Override
            protected void updateItem(LocalDate item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item.format(formatter));
                    if (item.isBefore(LocalDate.now())) {
                        setStyle("-fx-text-fill: red; -fx-font-weight: bold;");
                    } else if (item.isBefore(LocalDate.now().plusMonths(3))) {
                        setStyle("-fx-text-fill: orange;");
                    } else {
                        setStyle("");
                    }
                }
            }
        });

        // Qty Column — shows TOTAL UNITS for discrete packs (e.g. 7 tabs), or decimal measurement (e.g. 0.5, 100.75) for KGS/MTR/LTR
        qtyCol.setCellValueFactory(cellData -> {
            SaleItem si = cellData.getValue();
            BigDecimal ratio = si.getUnitRatio();
            if (ratio != null && ratio.compareTo(BigDecimal.valueOf(100)) >= 0) {
                BigDecimal effPacks = PharmacyQuantityUtil.computeEffectivePackCount(
                        si.getQuantity(), si.getLooseQuantity(), ratio).stripTrailingZeros();
                return new SimpleStringProperty(effPacks.toPlainString());
            }
            int packCount = parsePackCount(si);
            int totalUnits = si.getQuantity() * packCount + si.getLooseQuantity();
            return new SimpleStringProperty(String.valueOf(totalUnits));
        });
        qtyCol.setStyle("-fx-alignment: CENTER;");
        qtyCol.setCellFactory(TextFieldTableCell.forTableColumn());
        qtyCol.setOnEditCommit(event -> {
            SaleItem item = event.getRowValue();
            String input = event.getNewValue();
            if (input == null || input.trim().isEmpty())
                return;

            try {
                BigDecimal ratio = item.getUnitRatio();
                boolean isDecimalMeasurement = ratio != null && ratio.compareTo(BigDecimal.valueOf(100)) >= 0;
                int strips;
                int pieces;

                if (input.contains("+")) {
                    // "2+5" -> 2 strips + 5 loose pieces directly
                    String[] parts = input.split("\\+");
                    strips = Integer.parseInt(parts[0].trim());
                    pieces = Integer.parseInt(parts[1].trim());
                } else if (isDecimalMeasurement) {
                    int ratioInt = ratio.intValue();
                    BigDecimal entered = new BigDecimal(input.trim());
                    int totalBaseUnits = entered.multiply(ratio).setScale(0, RoundingMode.HALF_UP).intValue();
                    strips = totalBaseUnits / ratioInt;
                    pieces = totalBaseUnits % ratioInt;
                } else {
                    // Plain number = total units; back-calculate using pack count from netContent
                    int totalUnits = (int) Double.parseDouble(input.trim());
                    int packCount = parsePackCount(item); // e.g. 7 for "7 TABS" Januvia
                    if (packCount > 1) {
                        strips = totalUnits / packCount;
                        pieces = totalUnits % packCount;
                    } else {
                        strips = totalUnits;
                        pieces = 0;
                    }
                }

                if (strips <= 0 && pieces <= 0) {
                    billItems.remove(item);
                } else {
                    if (pieces > 0 && !item.allowsLooseSale() && !isDecimalMeasurement) {
                        int packSize = Math.max(1, parsePackCount(item));
                        showAlert("Loose sale is disabled for this item. Quantity must be a multiple of "
                                        + packSize + " (for example " + packSize + ", " + (packSize * 2) + ").",
                                Alert.AlertType.WARNING);
                        return;
                    }
                    int prevQty = item.getQuantity();
                    int prevLoose = item.getLooseQuantity();
                    item.setQuantity(Math.max(0, strips));
                    item.setLooseQuantity(Math.max(0, pieces));
                    updateTotals();
                    int totalPieces = item.getTotalPieces();
                    if (exceedsAvailableQuantity(totalPieces, item.getAvailableQuantity())) {
                        item.setQuantity(prevQty);
                        item.setLooseQuantity(prevLoose);
                        updateTotals();
                        String availDisplay = isDecimalMeasurement
                                ? BigDecimal.valueOf(item.getAvailableQuantity()).divide(ratio, 3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
                                : String.valueOf(item.getAvailableQuantity());
                        String freeHint = item.getFreeQuantity() > 0 ? " (inclusive of promotional free units)" : "";
                        showAlert(
                                "Cannot bill more than available stock (" + availDisplay + ")" + freeHint,
                                Alert.AlertType.WARNING);
                    }
                }
            } catch (Exception e) {
                showAlert("Invalid quantity format. Use 1, 0.5, 1.5, or 1+5", Alert.AlertType.ERROR);
            }
            billTable.refresh();
            // POS edits are authoritative too; keep every paired mobile cart in sync.
            broadcastCartState();
            // Focus moves to Disc% cell; search field is re-armed after disc commit
            Platform.runLater(() -> focusBillCellForEditing(item, discCol));
        });

        // Free Qty Column — shows promotional gratis units if any (e.g. "+1 FREE")
        if (freeQtyCol != null) {
            freeQtyCol.setVisible(false);
            freeQtyCol.setCellValueFactory(cellData -> {
                int freeQty = cellData.getValue().getFreeQuantity();
                return new SimpleStringProperty(freeQty > 0 ? "+" + freeQty : "-");
            });
            freeQtyCol.setStyle("-fx-alignment: CENTER; -fx-font-weight: bold; -fx-text-fill: -t-success;");
        }

        // Pack Size Column — shows netContent (e.g. "10 TABS", "400 ML", "1x10 CAP")
        looseQtyCol.setCellValueFactory(cellData -> {
            String nc = cellData.getValue().getNetContent();
            return new SimpleStringProperty(nc != null && !nc.isBlank() ? nc : "-");
        });
        looseQtyCol.setStyle("-fx-alignment: CENTER; -fx-font-weight: bold; -fx-text-fill: -t-primary;");
        // Non-editable display column

        if (tagMrpCol != null) {
            tagMrpCol.setCellValueFactory(new PropertyValueFactory<>("tagMrp"));
            tagMrpCol.setStyle("-fx-alignment: CENTER-RIGHT;");
            tagMrpCol.setCellFactory(column -> new TableCell<SaleItem, BigDecimal>() {
                {
                    getStyleClass().add("numeric-cell");
                }

                @Override
                protected void updateItem(BigDecimal item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty || item == null) {
                        setText(null);
                    } else if (!FeatureFlags.isPharmacy() && item.compareTo(BigDecimal.ZERO) <= 0) {
                        setText("-");
                    } else {
                        setText(String.format("%,.2f", item));
                    }
                }
            });
        }

        // MRP / Sale Price Column
        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        mrpCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        mrpCol.setCellFactory(column -> new TableCell<SaleItem, BigDecimal>() {
            {
                getStyleClass().add("numeric-cell");
            }

            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format("%,.2f", item));
                }
            }
        });

        // Discount Percent Column (shows manual disc% or active promotional scheme% / flat Rs.)
        discCol.setGraphic(createDiscHeaderGraphic());
        discCol.setText("");
        discCol.setCellValueFactory(cellData -> {
            SaleItem row = cellData.getValue();
            BigDecimal dp = row.getDiscountPercent() != null ? row.getDiscountPercent() : BigDecimal.ZERO;
            BigDecimal sp = row.getSchemeDiscountPercent() != null ? row.getSchemeDiscountPercent() : BigDecimal.ZERO;
            BigDecimal flat = row.getFlatDiscount() != null ? row.getFlatDiscount() : BigDecimal.ZERO;
            if (sp.compareTo(dp) > 0) {
                String pctText = sp.stripTrailingZeros().toPlainString() + "% Offer";
                return new SimpleStringProperty(flat.compareTo(BigDecimal.ZERO) > 0
                        ? pctText + " + ₹" + flat.stripTrailingZeros().toPlainString()
                        : pctText);
            }
            if (dp.compareTo(BigDecimal.ZERO) > 0) {
                return new SimpleStringProperty(dp.stripTrailingZeros().toPlainString());
            }
            if (flat.compareTo(BigDecimal.ZERO) > 0) {
                return new SimpleStringProperty("Flat ₹" + flat.stripTrailingZeros().toPlainString());
            }
            return new SimpleStringProperty("");
        });
        discCol.setStyle("-fx-alignment: CENTER; -fx-font-weight: bold; -fx-text-fill: -t-danger;");
        discCol.setCellFactory(TextFieldTableCell.forTableColumn());
        discCol.setOnEditCommit(event -> {
            SaleItem item = event.getRowValue();
            String newVal = event.getNewValue();
            try {
                if (newVal == null || newVal.trim().isEmpty()) {
                    item.setDiscountPercent(BigDecimal.ZERO);
                } else {
                    String cleaned = newVal.trim().replace("%", "").replaceAll("(?i)offer", "").trim();
                    BigDecimal dp = new BigDecimal(cleaned);
                    if (dp.compareTo(BigDecimal.ZERO) < 0)
                        dp = BigDecimal.ZERO;
                    if (dp.compareTo(new BigDecimal(100)) > 0)
                        dp = new BigDecimal(100);
                    item.setDiscountPercent(dp);
                }
                updateTotals();
                billTable.refresh();
                billTable.getSelectionModel().clearSelection();
                rearmBarcodeScanner(false);
                // Publish local POS discount edits to the mobile cart.
                broadcastCartState();
            } catch (Exception e) {
                billTable.refresh();
            }
        });

        // Item Price Column (Base price before tax)
        itemPriceCol.setCellValueFactory(new PropertyValueFactory<>("itemPrice"));
        itemPriceCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        itemPriceCol.setCellFactory(column -> new TableCell<SaleItem, BigDecimal>() {
            {
                getStyleClass().add("numeric-cell");
            }

            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format("%,.2f", item));
                }
            }
        });

        // The item grid shows the applicable GST rate only. The exact CGST/SGST
        // amounts remain in Billing Breakdown below and in the invoice model.
        cgstCol.setText("GST %");
        cgstCol.setCellValueFactory(cell -> new javafx.beans.property.SimpleObjectProperty<>(
                displayGstPercent(cell.getValue())));
        cgstCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        cgstCol.setCellFactory(column -> new TableCell<SaleItem, BigDecimal>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format("%,.2f", item));
                }
            }
        });

        // SGST is intentionally hidden from the item grid. Its amount is still
        // calculated and displayed in the Billing Breakdown section.
        sgstCol.setVisible(false);
        if (igstCol != null) {
            // GST % is the single tax column for both intra-state and
            // interstate sales; do not expose a separate IGST amount column.
            igstCol.setVisible(false);
        }

        // Display line value after line-level discount, but before basket-level
        // Cash Disc. The underlying SaleItem.netAmount remains the financially
        // correct basket-discounted value used by checkout and invoicing.
        netCol.setCellValueFactory(cell -> new javafx.beans.property.SimpleObjectProperty<>(
                displayLineNetBeforeBasketDiscount(cell.getValue())));
        netCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        netCol.setCellFactory(column -> new TableCell<SaleItem, BigDecimal>() {
            {
                getStyleClass().add("numeric-cell");
            }

            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format("%,.2f", item));
                }
            }
        });

        actionCol.setCellFactory(param -> new TableCell<SaleItem, Void>() {
            private final Button removeBtn = new Button("X");
            {
                removeBtn.setStyle(
                        "-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-weight: 900; -fx-cursor: hand; -fx-padding: 2 8;");
                removeBtn.setOnAction(event -> {
                    SaleItem item = getTableView().getItems().get(getIndex());
                    removeItemFromBill(item);
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    setGraphic(removeBtn);
                }
            }
        });
    }

    private void recalculateItemTaxes(SaleItem item) {
        BigDecimal totalUnits = PharmacyQuantityUtil.computeNetQuantityUnits(
                item.getQuantity(),
                item.getLooseQuantity(),
                item.getUnitRatio());
        BigDecimal mrpValue = PharmacyQuantityUtil.calculateTotalValue(
                item.getMrp(),
                item.getQuantity(),
                item.getLooseQuantity(),
                item.getUnitRatio());

        // In the new architecture, we preserve per-item discount if already set
        // item.setDiscountAmount(BigDecimal.ZERO);
        // item.setDiscountPercent(BigDecimal.ZERO);
        item.setSchemeDiscountPercent(BigDecimal.ZERO);

        boolean isInterstate = detectInterstate();
        String supplyCategory = GstComplianceUtil.resolveSupplyCategory(item.getGstSupplyCategory());
        boolean taxableSupply = GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE.equals(supplyCategory);

        BigDecimal effectiveTaxPercent = taxableSupply
                ? (item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO)
                : BigDecimal.ZERO;
        BigDecimal cessPct = taxableSupply
                ? (item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO)
                : BigDecimal.ZERO;

        BigDecimal userDiscPercent = item.getDiscountPercent() != null ? item.getDiscountPercent() : BigDecimal.ZERO;
        BigDecimal schemeDiscPercent = item.getSchemeDiscountPercent() != null ? item.getSchemeDiscountPercent() : BigDecimal.ZERO;
        BigDecimal effectiveDiscPercent = userDiscPercent.max(schemeDiscPercent); // Take best discount
        BigDecimal flatDisc = item.getFlatDiscount() != null ? item.getFlatDiscount() : BigDecimal.ZERO;
        BigDecimal totalDisc = mrpValue.multiply(effectiveDiscPercent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                .add(flatDisc);
        item.setDiscountAmount(totalDisc);
        BigDecimal discountedMrp = mrpValue.subtract(totalDisc);

        // Dynamic Apparel / Clothing GST Slab Switching
        // Only active for verticals supporting variants (Clothing) and HSN chapters 61, 62, 63
        effectiveTaxPercent = resolveDynamicApparelTaxPercent(item, discountedMrp, effectiveTaxPercent, taxableSupply);

        // Calculate Gross Tax (before invoice-level discount)
        TaxCalculationService.TaxBreakdown breakdown = taxCalculationService.calculate(
                discountedMrp,
                effectiveTaxPercent,
                isInterstate,
                true,
                cessPct);

        item.setItemPrice(breakdown.getTaxableValue());
        item.setCgstAmount(breakdown.getCgst());
        item.setSgstAmount(breakdown.getSgst());
        item.setIgstAmount(breakdown.getIgst());
        item.setTaxableValue(breakdown.getTaxableValue());
        item.setTaxAmount(breakdown.getTotalTax());
        item.setCessAmount(breakdown.getCessAmount());
        item.setNetAmount(breakdown.getNetAmount());
        item.setInterstate(isInterstate);

        if (!taxableSupply) {
            item.setTaxPercent(BigDecimal.ZERO);
        }
    }

    /**
     * Evaluates dynamic Apparel GST Slab (e.g. <= Rs. 2500 -> 5%, > Rs. 2500 -> 18%) against the
     * post-discount net transaction value per unit supplied (inclusive of promotional free units).
     */
    static BigDecimal resolveDynamicApparelTaxPercent(SaleItem item,
                                                    BigDecimal netLineValue,
                                                    BigDecimal currentTaxPercent,
                                                    boolean taxableSupply) {
        if (!taxableSupply || item == null || !com.saitech.pos.util.Capabilities.supportsVariants()) {
            return taxableSupply ? currentTaxPercent : BigDecimal.ZERO;
        }
        CompanySettings compSettings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        if (compSettings == null || !compSettings.isApparelGstSlabEnabled()) {
            return currentTaxPercent;
        }
        String hsn = item.getHsnCode() != null ? item.getHsnCode().trim() : "";
        if (hsn.isEmpty() || hsn.startsWith("61") || hsn.startsWith("62") || hsn.startsWith("63")) {
            BigDecimal effectiveCount = PharmacyQuantityUtil.computeEffectivePackCount(
                    item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio());
            BigDecimal suppliedUnits = effectiveCount.add(BigDecimal.valueOf(Math.max(0, item.getFreeQuantity())));
            BigDecimal pieces = suppliedUnits.compareTo(BigDecimal.ZERO) > 0 ? suppliedUnits : BigDecimal.ONE;
            BigDecimal safeNet = netLineValue != null ? netLineValue : BigDecimal.ZERO;
            BigDecimal pieceNetPrice = safeNet.divide(pieces, 2, RoundingMode.HALF_UP);
            BigDecimal thresh = compSettings.getApparelSlabThreshold() != null
                    ? compSettings.getApparelSlabThreshold() : new BigDecimal("2500.00");
            BigDecimal resolved = pieceNetPrice.compareTo(thresh) > 0
                    ? (compSettings.getApparelHigherTaxPercent() != null ? compSettings.getApparelHigherTaxPercent() : new BigDecimal("18.00"))
                    : (compSettings.getApparelLowerTaxPercent() != null ? compSettings.getApparelLowerTaxPercent() : new BigDecimal("5.00"));
            item.setTaxPercent(resolved);
            return resolved;
        }
        return currentTaxPercent;
    }

    /**
     * Resolves the printed tag MRP for display in Retail POS.
     */
    public static BigDecimal resolveTagMrp(Item item, ItemVariant variant, ItemBatch batch) {
        if (variant != null && variant.getMrp() != null && variant.getMrp().compareTo(BigDecimal.ZERO) > 0) {
            return variant.getMrp();
        }
        if (batch != null && batch.getMrp() != null && batch.getMrp().compareTo(BigDecimal.ZERO) > 0) {
            return batch.getMrp();
        }
        return item != null && item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
    }

    /**
     * Resolves the unit billing & discount rate:
     * - Pharmacy: MRP (batch MRP or item MRP).
     * - Retail: Wholesale rate (if wholesale customer), else Sale Price (sellingRate), falling back to MRP.
     */
    public static BigDecimal resolveEffectiveBillingRate(Item item, ItemVariant variant, ItemBatch batch, boolean isWholesaleCust) {
        if (FeatureFlags.isPharmacy()) {
            if (batch != null && batch.getMrp() != null) {
                return batch.getMrp();
            }
            return item != null && item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
        }
        if (isWholesaleCust) {
            if (variant != null && variant.getWholesaleRate() != null && variant.getWholesaleRate().compareTo(BigDecimal.ZERO) > 0) {
                return variant.getWholesaleRate();
            }
            if (item != null && item.getWholesaleRate() != null && item.getWholesaleRate().compareTo(BigDecimal.ZERO) > 0) {
                return item.getWholesaleRate();
            }
        }
        if (variant != null) {
            if (variant.getSellingRate() != null && variant.getSellingRate().compareTo(BigDecimal.ZERO) > 0) {
                return variant.getSellingRate();
            }
            if (variant.getMrp() != null && variant.getMrp().compareTo(BigDecimal.ZERO) > 0) {
                return variant.getMrp();
            }
        }
        if (item != null && item.getSellingRate() != null && item.getSellingRate().compareTo(BigDecimal.ZERO) > 0) {
            return item.getSellingRate();
        }
        return resolveTagMrp(item, variant, batch);
    }

    public static boolean isUnpricedSaleBlocked(BigDecimal resolvedRate, boolean isPharmacy) {
        return !isPharmacy && (resolvedRate == null || resolvedRate.compareTo(BigDecimal.ZERO) <= 0);
    }

    public static String buildUnpricedItemBlockMessage(Item item, ItemVariant variant, boolean isWholesaleCust) {
        String itemName = (item != null && item.getName() != null && !item.getName().isBlank())
                ? item.getName()
                : "this product";
        String displayLabel = itemName;
        if (variant != null && variant.getDisplayLabel() != null && !variant.getDisplayLabel().isBlank()) {
            displayLabel += " [" + variant.getDisplayLabel() + "]";
        }
        String requiredRate = isWholesaleCust ? "Wholesale Rate / Sale Price" : "Sale Price (or MRP)";
        return "Cannot bill \"" + displayLabel + "\" because its " + requiredRate + " is not set (Rs. 0.00).\n\n"
                + "What to do first before selling this product:\n"
                + "1. Go to Inventory Management and filter by \"Needs Pricing\" (or search \"" + itemName + "\").\n"
                + "2. Click Edit (✎) on \"" + itemName + "\".\n"
                + "3. Enter the " + requiredRate + " and save, then add/scan this product again.";
    }

    /**
     * Detect whether the current sale is inter-state based on company state vs
     * customer state.
     * Returns true if POS state differs from company state (IGST applies).
     * Falls back to the customer's GSTIN state code when the customer master state
     * is blank.
     */
    private boolean detectInterstate() {
        String companyState = resolveCompanyStateCodeForTax();
        String customerState = resolveCustomerStateCodeForTax();
        if (companyState == null || companyState.isEmpty() || customerState == null || customerState.isEmpty()) {
            return false;
        }

        return !companyState.equalsIgnoreCase(customerState);
    }

    private void refreshTaxColumnVisibility() {
        boolean isInterstate = detectInterstate();
        // The item grid deliberately has one tax column: total GST percentage.
        // Do not hide it for interstate sales and do not expose CGST/SGST/IGST
        // amount columns here; the exact amounts remain in Billing Breakdown.
        if (cgstCol != null) {
            cgstCol.setText("GST %");
            cgstCol.setVisible(true);
        }
        if (sgstCol != null)
            sgstCol.setVisible(false);
        if (igstCol != null)
            igstCol.setVisible(false);

        // Update Total Labels Opacity/Visibility
        if (totalCgstLabel != null)
            totalCgstLabel.setOpacity(isInterstate ? 0.3 : 1.0);
        if (totalSgstLabel != null)
            totalSgstLabel.setOpacity(isInterstate ? 0.3 : 1.0);
        if (totalIgstLabel != null)
            totalIgstLabel.setOpacity(isInterstate ? 1.0 : 0.3);
    }

    private BigDecimal displayGstPercent(SaleItem item) {
        if (item == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal configuredRate = item.getTaxPercent();
        if (configuredRate != null && configuredRate.signum() >= 0) {
            return configuredRate.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal taxable = item.getTaxableValue() != null ? item.getTaxableValue() : BigDecimal.ZERO;
        BigDecimal tax = safe(item.getCgstAmount()).add(safe(item.getSgstAmount())).add(safe(item.getIgstAmount()));
        return taxable.signum() > 0
                ? tax.multiply(BigDecimal.valueOf(100)).divide(taxable, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
    }

    private BigDecimal displayLineNetBeforeBasketDiscount(SaleItem item) {
        BigDecimal currentNet = item != null ? safe(item.getNetAmount()) : BigDecimal.ZERO;
        BigDecimal basketDiscount = parseSafeBigDecimal(cashDiscountField != null ? cashDiscountField.getText() : "0");
        if (item == null || basketDiscount.signum() <= 0 || billItems == null || billItems.isEmpty()) {
            return currentNet.setScale(2, RoundingMode.HALF_UP);
        }

        BigDecimal totalGross = billItems.stream()
                .map(this::displayGrossMrp)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalGross.signum() <= 0) {
            return currentNet.setScale(2, RoundingMode.HALF_UP);
        }

        BigDecimal effectiveBasketDiscount = basketDiscount.min(totalGross);
        BigDecimal itemGross = displayGrossMrp(item);
        BigDecimal allocatedBasketDiscount = effectiveBasketDiscount.multiply(itemGross)
                .divide(totalGross, 8, RoundingMode.HALF_UP);
        return currentNet.add(allocatedBasketDiscount).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal displayGrossMrp(SaleItem item) {
        if (item == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal mrp = safe(item.getMrp());
        BigDecimal packs = PharmacyQuantityUtil.computeEffectivePackCount(
                item.getQuantity(), item.getLooseQuantity(), item.getPackSize());
        return mrp.multiply(packs);
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private void updatePlaceOfSupplyIndicator() {
        if (posPlaceOfSupplyLabel == null || posTaxTypeLabel == null)
            return;

        String stateCode = resolveCustomerStateCodeForTax();
        if (stateCode == null || stateCode.isEmpty()) {
            posPlaceOfSupplyLabel.setText("POS: --");
            posTaxTypeLabel.setText("INTRA-STATE");
            posTaxTypeLabel.setStyle("-fx-text-fill: -t-success; -fx-font-weight: bold;");
            return;
        }

        String posText = GstComplianceUtil.formatPlaceOfSupply(stateCode);
        posPlaceOfSupplyLabel.setText("POS: " + posText);

        boolean isInterstate = detectInterstate();
        if (isInterstate) {
            posTaxTypeLabel.setText("INTER-STATE");
            posTaxTypeLabel.setStyle("-fx-text-fill: -t-danger; -fx-font-weight: bold;");
        } else {
            posTaxTypeLabel.setText("INTRA-STATE");
            posTaxTypeLabel.setStyle("-fx-text-fill: -t-success; -fx-font-weight: bold;");
        }
    }

    private String resolveCompanyStateCodeForTax() {
        try {
            CompanySettings settings = companySettingsDAO.getSettings();
            if (settings == null) {
                return "";
            }
            return GstComplianceUtil.normalizeStateCode(settings.getStateCode());
        } catch (Exception e) {
            logger.warn("Could not retrieve company state code for GST detection", e);
            return "";
        }
    }

    private String resolveCustomerStateCodeForTax() {
        if (selectedCustomer == null) {
            return "";
        }
        String stateCode = GstComplianceUtil.normalizeStateCode(selectedCustomer.getStateCode());
        if (!stateCode.isBlank()) {
            return stateCode;
        }
        return GstComplianceUtil.extractStateCodeFromGstin(selectedCustomer.getGstNo());
    }

    private void handleTableKeyPress(KeyEvent event) {
        if (event.getCode() == KeyCode.DELETE) {
            SaleItem selectedItem = billTable.getSelectionModel().getSelectedItem();
            if (selectedItem != null) {
                removeItemFromBill(selectedItem);
            }
        }
    }

    /** Removes an item through the desktop POS and synchronizes paired mobiles. */
    private void removeItemFromBill(SaleItem item) {
        if (item == null || !billItems.remove(item)) {
            return;
        }
        updateTotals();
        if (billTable != null) {
            billTable.refresh();
        }
        broadcastCartState();
    }

    @FXML
    private void addItemByInput() {
        String input = searchField.getText().trim();
        if (input.isEmpty()) {
            return;
        }

        if (input.length() < 3) {
            showAlert("Please type at least 3 characters to search", Alert.AlertType.INFORMATION);
            return;
        }

        setUIBusy(true);

        Task<BarcodeProcessingService.BarcodeResult> findItemTask = new Task<>() {
            @Override
            protected BarcodeProcessingService.BarcodeResult call() throws Exception {
                return barcodeProcessingService.processBarcode(input);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                BarcodeProcessingService.BarcodeResult result = getValue();
                if (result.variantResolution != null) {
                    // Direct Resolution: Add to bill skipping variant selector
                    addItemToBill(result.variantResolution.getItem(), null, result.variantResolution.getVariant());
                } else if (result.item != null) {
                    addSelectedItemToBill(result.item, result.gs1);
                } else if (result.multipleItems != null) {
                    showItemSelectionDialog(result.multipleItems);
                } else {
                    showAlert("No items found", Alert.AlertType.WARNING);
                    rearmBarcodeScanner(true);
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error searching for item", getException());
            }
        };

        AppExecutor.runTask(findItemTask);
    }

    private void addItemToBill(Item item, ItemBatch batch, ItemVariant variant) {
        addItemToBill(item, batch, variant, 1);
    }

    private void addItemToBill(Item item, ItemBatch batch, ItemVariant variant, int initialQty) {
        // Industry Standard: Check if a shift is started
        if (!dayClosureDAO.hasActiveShift()) {
            MainController.showShiftRequiredAndOpenDayClosure(dayClosureDAO.getTransactionBlockMessage());
            clearPendingRemoteCheckout();
            return;
        }

        if (batch != null && !isBatchSellable(batch, java.time.LocalDate.now())) {
            showAlert("Expired batch " + batch.getBatchNo()
                    + " cannot be billed from POS. Use the expiry workflow to quarantine or process it.",
                    Alert.AlertType.ERROR);
            rearmBarcodeScanner(true);
            return;
        }

        Optional<SaleItem> existing = billItems.stream()
                .filter(si -> si.getItemId() == item.getId() &&
                        (batch == null || sameBatchSelection(si, batch)) &&
                        (variant == null || (si.getVariantId() != null && si.getVariantId().equals(variant.getId()))))
                .findFirst();

        if (existing.isPresent()) {
            SaleItem existingItem = existing.get();
            // Refresh pack-size and loose-sale eligibility from live item master / batch.
            // If pack_size was changed in Inventory since this item was added to the
            // bill, the new value takes effect the next time the barcode is scanned.
            BigDecimal effPack = (batch != null && batch.getEffectivePackSize().compareTo(BigDecimal.ONE) > 0)
                    ? batch.getEffectivePackSize()
                    : item.getEffectivePackSize();
            existingItem.setUnitRatio(effPack);
            existingItem.setNetContent(item.getPackingDisplay());
            existingItem.setLoose(item.isLooseSale() && item.isLooseSaleEligible());

            int prevQty = existingItem.getQuantity();
            int addQty = Math.max(1, initialQty);
            int requestedTotalPieces = (prevQty + addQty) * existingItem.getUnitRatio().intValue()
                    + existingItem.getLooseQuantity() + existingItem.getFreeQuantity();

            if (exceedsAvailableQuantity(requestedTotalPieces, existingItem.getAvailableQuantity())) {
                String stockAlertMsg = (existingItem.getVariantId() != null || !Capabilities.requiresBatchTracking())
                        ? "Cannot bill more than available stock (" + existingItem.getAvailableQuantity()
                                + ") for " + existingItem.getItemName() + "."
                        : "Cannot bill more than available batch stock (" + existingItem.getAvailableQuantity()
                                + ") for batch " + existingItem.getBatchNo() + " (inclusive of free items).";
                showAlert(stockAlertMsg, Alert.AlertType.WARNING);
                rearmBarcodeScanner(true);
                return;
            }
            existingItem.setQuantity(prevQty + addQty);
            recalculateItemTaxes(existingItem);
            updateTotals();
            if (exceedsAvailableQuantity(existingItem.getTotalPieces(), existingItem.getAvailableQuantity())) {
                existingItem.setQuantity(prevQty);
                updateTotals();
                billTable.refresh();
                showAlert("Cannot add item because promotional free units would exceed available stock ("
                                + existingItem.getAvailableQuantity() + ") for " + existingItem.getItemName() + ".",
                        Alert.AlertType.WARNING);
                rearmBarcodeScanner(true);
                return;
            }
            billTable.refresh();
        } else {
            boolean isWholesaleCust = selectedCustomer != null
                    && "WHOLESALE".equalsIgnoreCase(selectedCustomer.getCustomerType())
                    && com.saitech.pos.util.Capabilities.supportsPartyPricing();
            BigDecimal billingRate = resolveEffectiveBillingRate(item, variant, batch, isWholesaleCust);
            if (isUnpricedSaleBlocked(billingRate, FeatureFlags.isPharmacy())) {
                showAlert(buildUnpricedItemBlockMessage(item, variant, isWholesaleCust), Alert.AlertType.WARNING);
                rearmBarcodeScanner(true);
                return;
            }

            BigDecimal costBasis = (variant != null && variant.getPurchaseRate() != null && variant.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0)
                    ? variant.getPurchaseRate()
                    : ((batch != null && batch.getPurchaseRate() != null && batch.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0)
                        ? batch.getPurchaseRate()
                        : item.getPurchaseRate());
            if (!FeatureFlags.isPharmacy() && costBasis != null && costBasis.compareTo(BigDecimal.ZERO) > 0
                    && billingRate.compareTo(costBasis) < 0) {
                showScannerNotification("⚠️ Margin Alert: Billing price Rs. " + String.format("%.2f", billingRate)
                        + " is below purchase cost Rs. " + String.format("%.2f", costBasis) + " for " + item.getName(), false);
            }

            checkRegulatoryWarnings(item, false);
            
            SaleItem saleItem = new SaleItem();
            saleItem.setItemId(item.getId());
            saleItem.setBarcode(variant != null && variant.getBarcode() != null
                    ? variant.getBarcode() : item.getBarcode());
            saleItem.setVariantId(variant != null ? variant.getId() : null);
            saleItem.setTagMrp(resolveTagMrp(item, variant, batch));
            saleItem.setMrp(billingRate);
            if (variant != null) {
                saleItem.setVariantName(variant.getDisplayLabel());
                saleItem.setItemName(item.getName() + " [" + variant.getDisplayLabel() + "]");
                saleItem.setBatchNo(variant.getSku() != null ? variant.getSku() : "");
                saleItem.setPurchaseRate(variant.getPurchaseRate());
                saleItem.setAvailableQuantity(variant.getCurrentStock());
            } else {
                saleItem.setItemName(item.getName());
                saleItem.setBatchNo(batch != null ? batch.getBatchNo() : "");
                saleItem.setPurchaseRate(batch != null ? batch.getPurchaseRate() : item.getPurchaseRate());
                saleItem.setAvailableQuantity(batch != null ? batch.getQuantity() : Integer.MAX_VALUE);
            }
            saleItem.setGenericName(item.getGenericName());
            saleItem.setRackName(item.getRackName());
            saleItem.setManufacturerName(item.getManufacturerName());
            saleItem.setNetContent(item.getPackingDisplay());

            saleItem.setVendorName(batch != null ? batch.getVendorName() : null);
            saleItem.setHsnCode(item.getHsnCode());
            saleItem.setExpiryDate(batch != null ? batch.getExpiryDate() : null);
            BigDecimal effectivePack = (batch != null && batch.getEffectivePackSize().compareTo(BigDecimal.ONE) > 0)
                    ? batch.getEffectivePackSize()
                    : item.getEffectivePackSize();
            saleItem.setUnitRatio(effectivePack);
            if (effectivePack.compareTo(BigDecimal.valueOf(100)) >= 0
                    && saleItem.getAvailableQuantity() > 0
                    && saleItem.getAvailableQuantity() < effectivePack.intValue()) {
                saleItem.setQuantity(0);
                saleItem.setLooseQuantity(saleItem.getAvailableQuantity());
            } else {
                saleItem.setQuantity(Math.max(1, initialQty));
                saleItem.setLooseQuantity(0);
            }
            saleItem.setLoose((item.isLooseSale() && item.isLooseSaleEligible())
                    || effectivePack.compareTo(BigDecimal.valueOf(100)) >= 0);
            saleItem.setDiscountPercent(BigDecimal.ZERO);
            saleItem.setTaxPercent(item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO);
            saleItem.setCessPercent(item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO);
            saleItem.setGstSupplyCategory(item.getTaxType() != null
                    ? item.getTaxType()
                    : GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);

            // Initialize fields
            saleItem.setItemPrice(BigDecimal.ZERO);
            saleItem.setCgstAmount(BigDecimal.ZERO);
            saleItem.setSgstAmount(BigDecimal.ZERO);
            saleItem.setTaxableValue(BigDecimal.ZERO);
            saleItem.setTaxAmount(BigDecimal.ZERO);
            saleItem.setPrescriptionRequired(item.isPrescriptionRequired());
            saleItem.setDrugScheduleName(item.getDrugScheduleName());

            recalculateItemTaxes(saleItem);
            billItems.add(saleItem);
        }
        updateTotals();
        if (existing.isEmpty() && !billItems.isEmpty()) {
            SaleItem newlyAdded = billItems.get(billItems.size() - 1);
            if (exceedsAvailableQuantity(newlyAdded.getTotalPieces(), newlyAdded.getAvailableQuantity())) {
                billItems.remove(newlyAdded);
                updateTotals();
                billTable.refresh();
                showAlert("Cannot add item because promotional free units would exceed available stock ("
                                + newlyAdded.getAvailableQuantity() + ") for " + newlyAdded.getItemName() + ".",
                        Alert.AlertType.WARNING);
                rearmBarcodeScanner(true);
                return;
            }
        }
        SaleItem targetItem = existing
                .orElseGet(() -> billItems.isEmpty() ? null : billItems.get(billItems.size() - 1));
        int rowIndex = targetItem != null ? billItems.indexOf(targetItem) : -1;
        if (targetItem != null) {
            guidedEditItem = targetItem;
            searchField.clear();
            focusBillCellForEditing(targetItem, qtyCol);
        } else {
            Platform.runLater(() -> {
                if (rowIndex >= 0) {
                    billTable.scrollTo(rowIndex);
                }
            });
            rearmBarcodeScanner(true);
        }
    }

    private void showItemSelectionDialog(List<Item> items) {
        ChoiceDialog<Item> dialog = new ChoiceDialog<>(items.get(0), items);
        dialog.setTitle("Select Item");
        dialog.setHeaderText("Multiple items found");
        dialog.setContentText("Choose the item:");
        Optional<Item> selectedItem = dialog.showAndWait();
        if (selectedItem.isPresent()) {
            addSelectedItemToBill(selectedItem.get());
        } else {
            rearmBarcodeScanner(true);
        }
    }

    private void showBatchSelectionDialog(Item item, List<ItemBatch> batches) {
        Dialog<ItemBatch> dialog = new Dialog<>();
        dialog.setTitle("Select Batch");
        dialog.setHeaderText("Select batch for " + item.getName());
        ButtonType selectButtonType = new ButtonType("Select", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(selectButtonType, ButtonType.CANCEL);
        ListView<ItemBatch> listView = new ListView<>();
        listView.setItems(FXCollections.observableArrayList(batches));
        listView.setCellFactory(lv -> new ListCell<ItemBatch>() {
            @Override
            protected void updateItem(ItemBatch batch, boolean empty) {
                super.updateItem(batch, empty);
                if (empty || batch == null) {
                    setText(null);
                } else {
                    BigDecimal taxRate = item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO;
                    boolean isInterstate = detectInterstate();
                    TaxCalculationService.TaxBreakdown bd = taxCalculationService.calculate(
                            batch.getMrp(), taxRate, isInterstate, true,
                            item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO);
                    String vendorLabel = batch.getVendorName() != null && !batch.getVendorName().isBlank()
                            ? batch.getVendorName()
                            : "Legacy/Unassigned";

                    String taxLabel;
                    if (isInterstate) {
                        taxLabel = String.format("IGST: Rs. %,.2f", bd.getIgst());
                    } else {
                        taxLabel = String.format("CGST: Rs. %,.2f | SGST: Rs. %,.2f", bd.getCgst(), bd.getSgst());
                    }

                    String expStr = batch.getExpiryDate() != null ? batch.getExpiryDate().format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")) : "-";
                    setText(String.format(
                            "Batch: %s | Vendor: %s | Exp: %s | Qty: %d | MRP: Rs. %,.2f | Price: Rs. %,.2f | %s",
                            batch.getBatchNo(), vendorLabel, expStr, batch.getQuantity(),
                            batch.getMrp(), bd.getTaxableValue(), taxLabel));
                }
            }
        });
        dialog.getDialogPane().setContent(listView);
        dialog.setResultConverter(dialogButton -> {
            if (dialogButton == selectButtonType) {
                return listView.getSelectionModel().getSelectedItem();
            }
            return null;
        });
        Optional<ItemBatch> selectedBatch = dialog.showAndWait();
        if (selectedBatch.isPresent()) {
            addItemToBill(item, selectedBatch.get(), null);
        } else {
            rearmBarcodeScanner(true);
        }
    }


    public record CartTotalsSummary(BigDecimal totalGrossMrp, BigDecimal totalTaxable, BigDecimal totalCgst,
                             BigDecimal totalSgst, BigDecimal totalIgst, BigDecimal totalNet) {}

    /**
     * Computes line-level discounts (max of manual% and promo scheme% + promo flat Rs. + proportional global cash discount),
     * re-evaluates dynamic Apparel GST slabs on net transaction value, and back-calculates taxes.
     */
    public static CartTotalsSummary recalculateCartLines(List<SaleItem> items,
                                                  BigDecimal cashDiscountInput,
                                                  boolean isInterstate,
                                                  TaxCalculationService taxService) {
        BigDecimal totalGrossMrp = (items == null ? List.<SaleItem>of() : items).stream()
                .map(item -> {
                    BigDecimal totalPacks = PharmacyQuantityUtil.computeEffectivePackCount(
                            item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio());
                    BigDecimal mrp = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
                    return mrp.multiply(totalPacks);
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal cashDiscount = cashDiscountInput != null && cashDiscountInput.compareTo(BigDecimal.ZERO) > 0
                ? cashDiscountInput : BigDecimal.ZERO;
        if (cashDiscount.compareTo(totalGrossMrp) > 0) {
            cashDiscount = totalGrossMrp;
        }

        BigDecimal totalTaxable = BigDecimal.ZERO;
        BigDecimal totalCgst = BigDecimal.ZERO;
        BigDecimal totalSgst = BigDecimal.ZERO;
        BigDecimal totalIgst = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;

        if (items == null) {
            return new CartTotalsSummary(totalGrossMrp, totalTaxable, totalCgst, totalSgst, totalIgst, totalNet);
        }

        for (SaleItem item : items) {
            BigDecimal totalPacks = PharmacyQuantityUtil.computeEffectivePackCount(
                    item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio());
            BigDecimal mrp = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
            BigDecimal itemGrossMrp = mrp.multiply(totalPacks);

            // Apply per-item discount: higher of manual% or scheme%, PLUS any flat promotional discount
            BigDecimal itemDiscPct = (item.getDiscountPercent() != null ? item.getDiscountPercent() : BigDecimal.ZERO)
                    .max(item.getSchemeDiscountPercent() != null ? item.getSchemeDiscountPercent() : BigDecimal.ZERO);
            BigDecimal flatDisc = item.getFlatDiscount() != null && item.getFlatDiscount().compareTo(BigDecimal.ZERO) > 0
                    ? item.getFlatDiscount() : BigDecimal.ZERO;
            BigDecimal itemLevelDisc = itemGrossMrp.multiply(itemDiscPct)
                    .divide(new BigDecimal(100), 8, RoundingMode.HALF_UP)
                    .add(flatDisc)
                    .min(itemGrossMrp);
            BigDecimal itemAfterItemDisc = itemGrossMrp.subtract(itemLevelDisc);

            BigDecimal allocatedGlobalDiscount = BigDecimal.ZERO;
            if (totalGrossMrp.compareTo(BigDecimal.ZERO) > 0 && cashDiscount.compareTo(BigDecimal.ZERO) > 0) {
                allocatedGlobalDiscount = itemGrossMrp.multiply(cashDiscount)
                        .divide(totalGrossMrp, 8, RoundingMode.HALF_UP);
            }

            BigDecimal totalAllowedGlobal = allocatedGlobalDiscount.min(itemAfterItemDisc);
            BigDecimal itemAdjustedNet = itemAfterItemDisc.subtract(totalAllowedGlobal).max(BigDecimal.ZERO);

            String supplyCategory = GstComplianceUtil.resolveSupplyCategory(item.getGstSupplyCategory());
            boolean taxableSupply = GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE.equals(supplyCategory);
            BigDecimal lineTaxPct = taxableSupply
                    ? (item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO)
                    : BigDecimal.ZERO;
            // Re-evaluate dynamic Apparel GST slab on final post-discount net transaction value
            lineTaxPct = resolveDynamicApparelTaxPercent(item, itemAdjustedNet, lineTaxPct, taxableSupply);

            BigDecimal cessPct = taxableSupply
                    ? (item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO)
                    : BigDecimal.ZERO;

            TaxCalculationService.TaxBreakdown breakdown = taxService.calculate(
                    itemAdjustedNet,
                    lineTaxPct,
                    isInterstate,
                    true,
                    cessPct);

            item.setDiscountAmount(itemLevelDisc.add(totalAllowedGlobal));
            item.setTaxableValue(breakdown.getTaxableValue());
            item.setItemPrice(breakdown.getTaxableValue());
            item.setCgstAmount(breakdown.getCgst());
            item.setSgstAmount(breakdown.getSgst());
            item.setIgstAmount(breakdown.getIgst());
            item.setTaxAmount(breakdown.getTotalTax());
            item.setCessAmount(breakdown.getCessAmount());
            item.setNetAmount(breakdown.getNetAmount());
            item.setInterstate(isInterstate);
            if (!taxableSupply) {
                item.setTaxPercent(BigDecimal.ZERO);
            }

            totalTaxable = totalTaxable.add(breakdown.getTaxableValue());
            totalCgst = totalCgst.add(breakdown.getCgst());
            totalSgst = totalSgst.add(breakdown.getSgst());
            totalIgst = totalIgst.add(breakdown.getIgst());
            totalNet = totalNet.add(breakdown.getNetAmount());
        }

        return new CartTotalsSummary(totalGrossMrp, totalTaxable, totalCgst, totalSgst, totalIgst, totalNet);
    }

    private void updatePromoBanner(com.saitech.pos.service.PromotionEngine.PromotionResult promoResult) {
        if (promoStatusBox == null) return;
        boolean hasOffers = promoResult != null && !promoResult.getAppliedOfferNames().isEmpty();
        promoStatusBox.setVisible(hasOffers);
        promoStatusBox.setManaged(hasOffers);
        if (hasOffers) {
            if (promoOfferNamesLabel != null) {
                promoOfferNamesLabel.setText(promoResult.getFormattedSummary());
            }
            if (promoSavingsLabel != null) {
                BigDecimal savings = promoResult.getTotalOfferSavings() != null
                        ? promoResult.getTotalOfferSavings().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
                StringBuilder sb = new StringBuilder("Promo Savings: Rs. ")
                        .append(String.format("%,.2f", savings));
                if (promoResult.getTotalFreeQuantity() > 0) {
                    sb.append(" (+").append(promoResult.getTotalFreeQuantity()).append(" Free)");
                }
                promoSavingsLabel.setText(sb.toString());
            }
        }
    }

    private void updateTotals() {
        LocalDate effectiveDate = getSelectedBillingDate();
        java.time.LocalTime effectiveTime = java.time.LocalTime.now();

        com.saitech.pos.service.PromotionEngine.PromotionResult promoResult = null;
        try {
            promoResult = com.saitech.pos.service.PromotionEngine.getInstance()
                    .applyPromotions(billItems, effectiveDate, effectiveTime);
        } catch (Exception e) {
            logger.warn("Could not apply promotion offers", e);
        }

        if (promoResult != null && !promoResult.getAppliedOfferNames().isEmpty()) {
            activeAppliedPromotionsSummary = promoResult.getFormattedSummary();
            activePromoSavingsTotal = promoResult.getTotalOfferSavings() != null
                    ? promoResult.getTotalOfferSavings().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        } else {
            activeAppliedPromotionsSummary = "";
            activePromoSavingsTotal = BigDecimal.ZERO;
        }
        updatePromoBanner(promoResult);

        // Dynamically toggle Free column: only visible when at least one item receives free promotional units
        if (freeQtyCol != null) {
            boolean hasFreeItem = billItems != null && billItems.stream().anyMatch(item -> item.getFreeQuantity() > 0);
            freeQtyCol.setVisible(hasFreeItem);
        }

        BigDecimal cashDiscount = parseSafeBigDecimal(cashDiscountField != null ? cashDiscountField.getText() : "0");
        CartTotalsSummary summary = recalculateCartLines(billItems, cashDiscount, detectInterstate(), taxCalculationService);

        BigDecimal totalGrossMrp = summary.totalGrossMrp();
        BigDecimal totalTaxable = summary.totalTaxable();
        BigDecimal totalCgst = summary.totalCgst();
        BigDecimal totalSgst = summary.totalSgst();
        BigDecimal totalIgst = summary.totalIgst();
        BigDecimal totalNet = summary.totalNet();

        refreshTaxColumnVisibility();
        updatePlaceOfSupplyIndicator();

        if (totalMrpLabel != null)
            totalMrpLabel.setText(String.format("Rs. %,.2f", totalGrossMrp));
        if (totalTaxableLabel != null)
            totalTaxableLabel.setText(String.format("Rs. %,.2f", totalTaxable));
        if (totalCgstLabel != null)
            totalCgstLabel.setText(String.format("Rs. %,.2f", totalCgst));
        if (totalSgstLabel != null)
            totalSgstLabel.setText(String.format("Rs. %,.2f", totalSgst));

        if (totalIgstLabel != null)
            totalIgstLabel.setText(String.format("Rs. %,.2f", totalIgst));

        // Hide/Show labels based on interstate logic (optional refinement)
        if (totalIgst.compareTo(BigDecimal.ZERO) > 0) {
            if (totalCgstLabel != null)
                totalCgstLabel.setOpacity(0.5);
            if (totalSgstLabel != null)
                totalSgstLabel.setOpacity(0.5);
            if (totalIgstLabel != null)
                totalIgstLabel.setOpacity(1.0);
        } else {
            if (totalCgstLabel != null)
                totalCgstLabel.setOpacity(1.0);
            if (totalSgstLabel != null)
                totalSgstLabel.setOpacity(1.0);
            if (totalIgstLabel != null)
                totalIgstLabel.setOpacity(0.5);
        }

        BigDecimal netTotal = totalNet;

        // Dynamically re-cap applied credit in case items were removed from the bill
        if (appliedCreditNote != null) {
            appliedCreditAmountVal = appliedCreditNote.getRedeemableAmount().min(netTotal);
        }

        // Deduct applied credit
        if (appliedCreditNote != null && appliedCreditAmountVal.compareTo(BigDecimal.ZERO) > 0) {
            if (appliedCreditLabel != null) {
                appliedCreditLabel.setText(String.format("Rs. %,.2f", appliedCreditAmountVal));
            }
            netTotal = netTotal.subtract(appliedCreditAmountVal);
        } else if (appliedCreditLabel != null) {
            appliedCreditLabel.setText("Rs. 0.00");
        }

        BigDecimal displayNetTotal = netTotal;
        if (activeAdvanceAmountPaid != null && activeAdvanceAmountPaid.compareTo(BigDecimal.ZERO) > 0) {
            displayNetTotal = displayNetTotal.subtract(activeAdvanceAmountPaid).max(BigDecimal.ZERO);
        }

        if (netTotalLabel != null)
            netTotalLabel.setText(String.format("Rs. %,.2f", displayNetTotal));
        if (itemCountLabel != null)
            itemCountLabel.setText(String.valueOf(billItems.size()));

        // Keep the line Net Amount synchronized with the checkout summary after
        // basket-level discount changes.
        if (billTable != null) {
            billTable.refresh();
        }
        refreshPaymentSummary();
    }

    @FXML
    private void selectCustomer() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/customer_select.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Select Patient / Customer");
            javafx.stage.Window owner = (searchField != null && searchField.getScene() != null)
                    ? searchField.getScene().getWindow()
                    : com.saitech.pos.util.UiUtil.getActiveWindow();
            com.saitech.pos.util.UiUtil.configureModal(dialogStage, owner);
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);

            CustomerSelectController controller = loader.getController();
            dialogStage.showAndWait();

            Customer customer = controller.getSelectedCustomer();
            if (customer != null) {
                setSelectedCustomer(customer);
            }
        } catch (IOException e) {
            logger.error("Error opening customer selection dialog", e);
            showAlert("Error opening customer selection", Alert.AlertType.ERROR);
        }
    }

    public static boolean isRegisteredCustomer(Customer customer) {
        return customer != null && customer.getId() > 0;
    }

    public static String validateWalkInCheckoutRestrictions(Customer customer, List<SalePayment> payments) {
        if (SalePaymentUtil.hasMode(payments, "Credit") && !isRegisteredCustomer(customer)) {
            return "Please select a registered customer before billing on Credit.";
        }
        return null;
    }

    private void setSelectedCustomer(Customer customer) {
        this.selectedCustomer = customer;
        boolean registered = isRegisteredCustomer(customer);
        boolean isWholesale = registered && "WHOLESALE".equalsIgnoreCase(customer.getCustomerType());
        if (customerNameLabel != null) {
            customerNameLabel.setText(isWholesale ? customer.getName() + " [WHOLESALE]" : customer.getName());
        }
        if (customerPhoneLabel != null) {
            customerPhoneLabel.setText(registered
                    ? (customer.getPhone() != null ? customer.getPhone() : "N/A")
                    : "Walk-in Sale (No credit / loyalty)");
        }
        String addrPart   = (customer.getAddress() != null && !customer.getAddress().isBlank()) ? customer.getAddress().trim() : null;
        String pinPart    = (customer.getPincode() != null && !customer.getPincode().isBlank()) ? customer.getPincode().trim() : null;
        String location;
        if (addrPart != null && pinPart != null)       location = addrPart + ", " + pinPart;
        else if (addrPart != null)                      location = addrPart;
        else if (pinPart != null)                       location = pinPart;
        else                                            location = "";
        if (customerLocationLabel != null) {
            customerLocationLabel.setText(location);
            customerLocationLabel.setVisible(!location.isBlank());
            customerLocationLabel.setManaged(!location.isBlank());
        }
        if (customer.getDoctorName() != null && !customer.getDoctorName().isEmpty()) {
            doctorNameField.setText(customer.getDoctorName());
        }

        // Display Loyalty Points — visible only when loyalty is admin-enabled AND customer is registered
        boolean loyaltyOn = loyaltyEnabledCache && registered;
        if (customerPointsLabel != null) {
            customerPointsLabel.setText("Points: " + customer.getLoyaltyPoints());
            customerPointsLabel.setVisible(loyaltyOn);
            customerPointsLabel.setManaged(loyaltyOn);
        }
        if (redeemPointsBtn != null) {
            redeemPointsBtn.setVisible(loyaltyOn);
            redeemPointsBtn.setManaged(loyaltyOn);
        }
        cancelRedemption(); // Reset any redemption when customer changes

        if (registered && customer.getCreditBalance() != null && customer.getCreditBalance().compareTo(BigDecimal.ZERO) > 0) {
            customerOutstandingLabel.setText(String.format("Debt: Rs. %,.2f", customer.getCreditBalance()));
            customerOutstandingLabel.setVisible(true);
        } else {
            customerOutstandingLabel.setVisible(false);
        }

        customerInfoBox.setVisible(true);
        customerInfoBox.setManaged(true);
        if (walkInBox != null) {
            walkInBox.setVisible(false);
            walkInBox.setManaged(false);
        }
        updatePricingModeHeader();

        // When switching to a wholesale customer (or back to retail), recompute rates for party pricing
        if (com.saitech.pos.util.Capabilities.supportsPartyPricing() && !billItems.isEmpty()) {
            boolean pricingChanged = false;
            for (SaleItem si : billItems) {
                if (si.getVariantId() != null && si.getVariantId() > 0) {
                    ItemVariant v = variantDAO.getVariantById(si.getVariantId());
                    Item it = itemDAO.getItemById(si.getItemId());
                    if (v != null && it != null) {
                        BigDecimal previousRate = si.getMrp();
                        si.setTagMrp(resolveTagMrp(it, v, null));
                        si.setMrp(resolveEffectiveBillingRate(it, v, null, isWholesale));
                        pricingChanged = pricingChanged || !Objects.equals(previousRate, si.getMrp());
                        recalculateItemTaxes(si);
                    }
                } else if (si.getItemId() > 0) {
                    Item it = itemDAO.getItemById(si.getItemId());
                    if (it != null) {
                        BigDecimal previousRate = si.getMrp();
                        si.setTagMrp(resolveTagMrp(it, null, null));
                        si.setMrp(resolveEffectiveBillingRate(it, null, null, isWholesale));
                        pricingChanged = pricingChanged || !Objects.equals(previousRate, si.getMrp());
                        recalculateItemTaxes(si);
                    }
                }
            }
            if (billTable != null) billTable.refresh();
            broadcastCartState();
            updateTotals();

            if (pricingChanged) {
                String pricingMode = isWholesale ? "wholesale" : "retail";
                showAlert("" + pricingMode.substring(0, 1).toUpperCase() + pricingMode.substring(1)
                        + " pricing has been applied to the cart.\n\n"
                        + "Please review the updated rates, discounts and total before choosing Save & Print.",
                        Alert.AlertType.INFORMATION);
            }
        }

        // Notify connected mobile devices about the customer selection and pricing mode
        {
            com.saitech.pos.service.ScannerWebSocketServer ws =
                    com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
            if (ws != null && ws.getConnectedDeviceCount() > 0) {
                ws.broadcastCustomerSelected(
                        customer.getId(),
                        customer.getName() != null ? customer.getName() : "Walk-in",
                        customer.getCustomerType() != null ? customer.getCustomerType() : "",
                        isWholesale);
            }
        }

        updateTotals();
    }

    @FXML
    private void setPaymentModeCash() {
        applySinglePaymentMode("Cash");
    }

    @FXML
    private void setPaymentModeCard() {
        applySinglePaymentMode("Card");
    }

    @FXML
    private void setPaymentModeUPI() {
        applySinglePaymentMode("UPI");
    }

    @FXML
    private void setPaymentModeCredit() {
        applySinglePaymentMode("Credit");
    }

    @FXML
    private void configureSplitTender() {
        BigDecimal currentNetTotal = calculateCurrentNetTotal();
        if (currentNetTotal.compareTo(BigDecimal.ZERO) <= 0) {
            showAlert("Add items before configuring split tender.", Alert.AlertType.WARNING);
            return;
        }
        BigDecimal advanceApplied = SalePaymentUtil.amountForMode(configuredPayments, SalePaymentUtil.MODE_ADVANCE);
        if (advanceApplied.compareTo(BigDecimal.ZERO) <= 0
                && activeAdvanceAmountPaid != null
                && activeAdvanceAmountPaid.compareTo(BigDecimal.ZERO) > 0) {
            advanceApplied = activeAdvanceAmountPaid.min(currentNetTotal);
        }
        BigDecimal payableAmount = currentNetTotal.subtract(advanceApplied).max(BigDecimal.ZERO);
        final BigDecimal advanceAppliedForSplit = advanceApplied;

        Dialog<List<SalePayment>> dialog = new Dialog<>();
        dialog.setTitle("Split Tender");
        dialog.setHeaderText("Configure how this bill will be settled");
        dialog.getDialogPane().getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
        dialog.getDialogPane().setId("splitTenderDialog");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        TextField cashField = createPaymentAmountField(prefillAmount("Cash", payableAmount));
        TextField cardField = createPaymentAmountField(prefillAmount("Card", BigDecimal.ZERO));
        TextField upiField = createPaymentAmountField(prefillAmount("UPI", BigDecimal.ZERO));
        TextField creditField = createPaymentAmountField(prefillAmount("Credit", BigDecimal.ZERO));
        Label totalLabel = new Label();
        Label errorLabel = new Label();
        cashField.setId("splitTenderCashField");
        cardField.setId("splitTenderCardField");
        upiField.setId("splitTenderUpiField");
        creditField.setId("splitTenderCreditField");
        totalLabel.setId("splitTenderConfiguredTotalLabel");
        errorLabel.setId("splitTenderErrorLabel");
        errorLabel.setStyle("-fx-text-fill: -t-danger; -fx-font-size: 11px;");

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.addRow(0, new Label("Cash"), cashField);
        grid.addRow(1, new Label("Card"), cardField);
        grid.addRow(2, new Label("UPI"), upiField);
        grid.addRow(3, new Label("Credit"), creditField);

        String headerText;
        if (advanceApplied.compareTo(BigDecimal.ZERO) > 0) {
            headerText = String.format("Bill Total: Rs. %,.2f | Advance Paid: Rs. %,.2f | Payable: Rs. %,.2f", 
                    currentNetTotal, advanceApplied, payableAmount);
        } else {
            headerText = String.format("Amount payable: Rs. %,.2f", currentNetTotal);
        }

        VBox content = new VBox(12,
                new Label(headerText),
                grid,
                totalLabel,
                errorLabel,
                new Label("Use a single mode for a normal checkout, or split across multiple tenders."));
        dialog.getDialogPane().setContent(content);

        Runnable refreshTotals = () -> {
            BigDecimal configuredTenderTotal = parseAmount(cashField.getText())
                    .add(parseAmount(cardField.getText()))
                    .add(parseAmount(upiField.getText()))
                    .add(parseAmount(creditField.getText()));
            BigDecimal configuredTotal = configuredTenderTotal.add(advanceAppliedForSplit);
            totalLabel.setText(advanceAppliedForSplit.compareTo(BigDecimal.ZERO) > 0
                    ? String.format("Configured total: Rs. %,.2f (includes advance Rs. %,.2f)",
                            configuredTotal, advanceAppliedForSplit)
                    : String.format("Configured total: Rs. %,.2f", configuredTotal));
            totalLabel.setStyle(configuredTotal.compareTo(currentNetTotal) == 0
                    ? "-fx-text-fill: -t-success; -fx-font-weight: 700;"
                    : "-fx-text-fill: -t-danger; -fx-font-weight: 700;");
        };
        cashField.textProperty().addListener((obs, oldVal, newVal) -> refreshTotals.run());
        cardField.textProperty().addListener((obs, oldVal, newVal) -> refreshTotals.run());
        upiField.textProperty().addListener((obs, oldVal, newVal) -> refreshTotals.run());
        creditField.textProperty().addListener((obs, oldVal, newVal) -> refreshTotals.run());
        refreshTotals.run();

        Button okButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        okButton.setId("splitTenderConfirmBtn");
        okButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            List<SalePayment> payments = buildSplitTenderPayments(advanceAppliedForSplit,
                    new SalePayment("Cash", parseAmount(cashField.getText()), null, null, null),
                    new SalePayment("Card", parseAmount(cardField.getText()), null, null, null),
                    new SalePayment("UPI", parseAmount(upiField.getText()), null, null, null),
                    new SalePayment("Credit", parseAmount(creditField.getText()), null, null, null));
            BigDecimal configuredTotal = SalePaymentUtil.total(payments);
            if (payments.isEmpty()) {
                errorLabel.setText("Enter at least one tender amount.");
                event.consume();
                return;
            }
            if (configuredTotal.compareTo(currentNetTotal) != 0) {
                errorLabel.setText(String.format("Tender total must match Rs. %,.2f exactly.", currentNetTotal));
                event.consume();
                return;
            }
            if (SalePaymentUtil.hasMode(payments, "Credit") && !isRegisteredCustomer(selectedCustomer)) {
                errorLabel.setText("Select a registered customer before using credit tender.");
                event.consume();
            }
        });

        dialog.setResultConverter(buttonType -> {
            if (buttonType != ButtonType.OK) {
                return null;
            }
            return buildSplitTenderPayments(advanceAppliedForSplit,
                    new SalePayment("Cash", parseAmount(cashField.getText()), null, null, null),
                    new SalePayment("Card", parseAmount(cardField.getText()), null, null, null),
                    new SalePayment("UPI", parseAmount(upiField.getText()), null, null, null),
                    new SalePayment("Credit", parseAmount(creditField.getText()), null, null, null));
        });

        dialog.showAndWait().ifPresent(this::applyConfiguredPayments);
    }

    @FXML
    private void handleApplyCreditNote() {
        String noteNo = creditNoteField.getText() != null ? creditNoteField.getText().trim() : "";
        if (noteNo.isEmpty()) {
            showAlert("Please enter a credit note number", Alert.AlertType.WARNING);
            return;
        }

        final long requestVersion = creditNoteLookupRequestVersion.incrementAndGet();
        setUIBusy(true);

        Task<SaleReturn> loadCreditNoteTask = new Task<>() {
            @Override
            protected SaleReturn call() {
                return saleDAO.getCreditNoteByNo(noteNo);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != creditNoteLookupRequestVersion.get()) {
                    return;
                }
                setUIBusy(false);
                SaleReturn note = getValue();
                if (note == null) {
                    showAlert("Invalid or already redeemed Credit Note number.", Alert.AlertType.ERROR);
                    clearAppliedCreditNote();
                    return;
                }
                if (!ensureCreditNoteCustomerContext(note)) {
                    return;
                }

                appliedCreditNote = note;
                BigDecimal currentNet = billItems.stream()
                        .map(SaleItem::getNetAmount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                appliedCreditAmountVal = note.getRedeemableAmount().min(currentNet);
                logger.debug(
                        "Applied credit note {} for customer {} with available {} and current net {}. Applied amount={}",
                        note.getReturnNo(), note.getCustomerId(), note.getRedeemableAmount(), currentNet,
                        appliedCreditAmountVal);

                if (creditBox != null) {
                    creditBox.setVisible(true);
                    creditBox.setManaged(true);
                }
                showAlert("Credit Note Applied: Rs. " + appliedCreditAmountVal, Alert.AlertType.INFORMATION);
                updateTotals();
            }

            @Override
            protected void failed() {
                if (requestVersion != creditNoteLookupRequestVersion.get()) {
                    return;
                }
                setUIBusy(false);
                logger.error("Error applying credit note {}", noteNo, getException());
                showAlert("Could not validate the credit note.", Alert.AlertType.ERROR);
            }
        };
        AppExecutor.runTask(loadCreditNoteTask);
    }

    boolean ensureCreditNoteCustomerContext(SaleReturn note) {
        if (note == null || note.getCustomerId() <= 0) {
            return true;
        }
        if (selectedCustomer != null) {
            if (selectedCustomer.getId() == note.getCustomerId()) {
                return true;
            }
            showAlert("This credit note belongs to another customer. Please use the original customer account.",
                    Alert.AlertType.ERROR);
            clearAppliedCreditNote();
            return false;
        }

        Customer creditCustomer = customerDAO.getCustomerById(note.getCustomerId());
        if (creditCustomer == null) {
            showAlert("Could not load the customer linked to this credit note.", Alert.AlertType.ERROR);
            clearAppliedCreditNote();
            return false;
        }
        setSelectedCustomer(creditCustomer);
        return true;
    }

    @FXML
    private void handleRedeemPoints() {
        if (!isRegisteredCustomer(selectedCustomer)) {
            showAlert("Loyalty points are only available for registered customers.", Alert.AlertType.WARNING);
            return;
        }

        if (!loyaltyEnabledCache) {
            showAlert("Loyalty program is currently disabled in system settings.", Alert.AlertType.WARNING);
            return;
        }

        int minimumRedeemPoints = getLoyaltyMinimumRedeemPoints();
        if (selectedCustomer.getLoyaltyPoints() < minimumRedeemPoints) {
            showAlert("Insufficient points. Minimum " + minimumRedeemPoints + " points required to redeem.",
                    Alert.AlertType.WARNING);
            return;
        }

        // Open input dialog for points to redeem
        TextInputDialog dialog = new TextInputDialog(String.valueOf(selectedCustomer.getLoyaltyPoints()));
        dialog.setTitle("Redeem Loyalty Points");
        dialog.setHeaderText("Available: " + selectedCustomer.getLoyaltyPoints() + " points");
        dialog.setContentText("Enter points to redeem:");

        dialog.showAndWait().ifPresent(input -> {
            try {
                int pointsToRedeem = Integer.parseInt(input.trim());
                if (pointsToRedeem <= 0) {
                    showAlert("Please enter a positive number of points.", Alert.AlertType.WARNING);
                    return;
                }
                if (pointsToRedeem > selectedCustomer.getLoyaltyPoints()) {
                    showAlert("Cannot redeem more than available points (" + selectedCustomer.getLoyaltyPoints() + ").",
                            Alert.AlertType.WARNING);
                    return;
                }
                if (pointsToRedeem < minimumRedeemPoints) {
                    showAlert("Minimum " + minimumRedeemPoints + " points must be redeemed.", Alert.AlertType.WARNING);
                    return;
                }

                BigDecimal valuePerPoint = getLoyaltyValuePerPoint();
                BigDecimal redemptionValue = valuePerPoint.multiply(BigDecimal.valueOf(pointsToRedeem));

                // Cap redemption at bill net amount
                BigDecimal currentNet = billItems.stream().map(SaleItem::getNetAmount).reduce(BigDecimal.ZERO,
                        BigDecimal::add);
                if (redemptionValue.compareTo(currentNet) > 0) {
                    redemptionValue = currentNet;
                    // Adjust points accordingly if possible or just cap value
                }

                appliedLoyaltyPoints = pointsToRedeem;
                appliedLoyaltyAmountVal = redemptionValue;

                loyaltyStatusBox.setVisible(true);
                loyaltyStatusBox.setManaged(true);
                appliedLoyaltyPointsLabel.setText("Points Used: " + appliedLoyaltyPoints);
                appliedLoyaltyValueLabel.setText(String.format("Deduction: Rs. %,.2f", appliedLoyaltyAmountVal));

                updateTotals();
                showAlert("Loyalty Points Applied: Rs. " + appliedLoyaltyAmountVal, Alert.AlertType.INFORMATION);

            } catch (NumberFormatException e) {
                showAlert("Invalid point amount.", Alert.AlertType.ERROR);
            }
        });
    }

    @FXML
    private void cancelRedemption() {
        appliedLoyaltyPoints = 0;
        appliedLoyaltyAmountVal = BigDecimal.ZERO;
        if (loyaltyStatusBox != null) {
            loyaltyStatusBox.setVisible(false);
            loyaltyStatusBox.setManaged(false);
        }
        updateTotals();
    }

    /**
     * Returns true only when the admin has enabled the loyalty program in Settings.
     */
    private boolean isLoyaltyEnabled() {
        return loyaltyEnabledCache;
    }

    private int getLoyaltyMinimumRedeemPoints() {
        return loyaltySettingsCache != null ? loyaltySettingsCache.getLoyaltyMinimumRedeemPoints() : 100;
    }

    private BigDecimal getLoyaltyValuePerPoint() {
        if (loyaltySettingsCache == null || loyaltySettingsCache.getLoyaltyValuePerPoint() == null) {
            return BigDecimal.ONE;
        }
        return loyaltySettingsCache.getLoyaltyValuePerPoint();
    }

    private boolean ensureCustomerSelectedForSave() {
        if (selectedCustomer != null) {
            return true;
        }

        // Selecting a customer can change every cart rate (for example, from
        // retail to wholesale). Customer selection is therefore a separate
        // user action; never continue the original Save & Print click after
        // opening this dialog.
        selectCustomer();
        if (selectedCustomer == null) {
            showAlert("Please select a patient / customer before saving the bill.",
                    Alert.AlertType.WARNING);
        }

        // selectCustomer() uses showAndWait(), so a customer selected in that
        // dialog is available immediately. The old code always returned false
        // here, forcing a second Save click and making the first checkout look
        // like it had been lost.
        return selectedCustomer != null;
    }

    @FXML
    private void saveBill() {
        if (saveBtn != null && saveBtn.isDisabled()) {
            logger.warn("Save is already in progress. Ignoring duplicate save request.");
            return;
        }
        
        // Industry Standard: Check if a shift is started (Secondary Safety Check)
        if (!dayClosureDAO.hasActiveShift()) {
            MainController.showShiftRequiredAndOpenDayClosure(dayClosureDAO.getTransactionBlockMessage());
            return;
        }

        if (billItems.isEmpty()) {
            showAlert("No items in bill", Alert.AlertType.WARNING);
            clearPendingRemoteCheckout();
            return;
        }

        if (!validateBillingDateForCheckout()) {
            clearPendingRemoteCheckout();
            return;
        }

        String stockValidationError = validateCurrentBillStock();
        if (stockValidationError != null) {
            showAlert(stockValidationError, Alert.AlertType.WARNING);
            sendRemoteBillingError(stockValidationError);
            clearPendingRemoteCheckout();
            return;
        }

        if (!FeatureFlags.isPharmacy()) {
            for (SaleItem si : billItems) {
                if (si.getMrp() == null || si.getMrp().compareTo(BigDecimal.ZERO) <= 0) {
                    String pricingMsg = "Cannot complete bill because \"" + si.getItemName()
                            + "\" has no Sale Price / MRP set (Rs. 0.00).\n\n"
                            + "What to do first: Remove this item from the bill, open Inventory Management (filter: 'Needs Pricing'), set its Sale Price / Wholesale Rate / MRP, then re-add it.";
                    showAlert(pricingMsg, Alert.AlertType.WARNING);
                    sendRemoteBillingError(pricingMsg);
                    clearPendingRemoteCheckout();
                    return;
                }
            }
        }

        if (!validateGstCompliance()) {
            clearPendingRemoteCheckout();
            return;
        }

        // Resolve the customer before doctor/prescription validation. Both
        // dialogs can be required for a pharmacy sale; showing them in a
        // deterministic order prevents the first Save & Print click from
        // ending in an apparently empty state.
        if (!ensureCustomerSelectedForSave()) {
            clearPendingRemoteCheckout();
            return;
        }

        if (!validateControlledSaleCompliance()) {
            clearPendingRemoteCheckout();
            return;
        }

        BigDecimal netAmount = calculateCurrentNetTotal();
        List<SalePayment> payments = buildActivePayments(netAmount);

        String walkInRestriction = validateWalkInCheckoutRestrictions(selectedCustomer, payments);
        if (walkInRestriction != null) {
            showAlert(walkInRestriction, Alert.AlertType.WARNING);
            sendRemoteBillingError(walkInRestriction);
            clearPendingRemoteCheckout();
            return;
        }

        if (!payments.isEmpty() && SalePaymentUtil.total(payments).compareTo(netAmount) != 0) {
            showAlert("Configured payment split no longer matches the bill total. Please reconfigure split tender.",
                    Alert.AlertType.WARNING);
            configureSplitTender();
            clearPendingRemoteCheckout();
            return;
        }

        CashTenderUtil.Result cashTender = CashTenderUtil.calculate(payments,
                parseSafeBigDecimal(cashReceivedField != null ? cashReceivedField.getText() : "0"));
        String cashValidation = CashTenderUtil.validationMessage(cashTender);
        if (cashValidation != null) {
            showAlert(cashValidation, Alert.AlertType.WARNING);
            if (cashReceivedField != null) {
                cashReceivedField.requestFocus();
                cashReceivedField.selectAll();
            }
            clearPendingRemoteCheckout();
            return;
        }

        logger.info("POS BILL_SAVE status=started items={} customerId={} paymentMode={} netAmount={}",
                billItems.size(),
                selectedCustomer != null ? selectedCustomer.getId() : 0,
                SalePaymentUtil.summaryMode(payments, paymentMode),
                netAmount);

        PaymentService paymentService = getIntegratedPaymentService(payments);

        if (paymentService instanceof ManualPaymentService) {
            executeSaveTask(payments, null, cashTender.cashReceived(), cashTender.changeDue());
        } else {
            processIntegratedPayment(paymentService, payments, cashTender.cashReceived(), cashTender.changeDue());
        }
    }

    @FXML
    public void handleSaveQuotation() {
        if (billItems.isEmpty()) {
            showRecallQuotationDialog();
            return;
        }

        List<String> choices = List.of(
                "Quotation / Estimate (QT)",
                "Proforma Invoice (PI)",
                "Recall / Convert Existing Quote or PI"
        );
        ChoiceDialog<String> choiceDialog = new ChoiceDialog<>(choices.get(0), choices);
        choiceDialog.setTitle("Quotation & Proforma Management");
        choiceDialog.setHeaderText("Create formal price estimate or proforma document.\nThis does NOT deduct inventory or post financial debt.");
        choiceDialog.setContentText("Select Action:");
        if (searchField != null && searchField.getScene() != null && searchField.getScene().getWindow() != null) {
            choiceDialog.initOwner(searchField.getScene().getWindow());
        }

        Optional<String> choiceResult = choiceDialog.showAndWait();
        if (choiceResult.isEmpty()) return;

        String selectedChoice = choiceResult.get();
        if (selectedChoice.contains("Recall")) {
            showRecallQuotationDialog();
            return;
        }

        boolean isProforma = selectedChoice.contains("Proforma");
        String docType = isProforma ? "PROFORMA" : "QUOTATION";

        TextInputDialog notesDialog = new TextInputDialog("Valid for 15 days");
        notesDialog.setTitle("Quotation Details");
        notesDialog.setHeaderText((isProforma ? "Proforma Invoice" : "Quotation") + " for "
                + (selectedCustomer != null ? selectedCustomer.getName() : "Walk-in Buyer"));
        notesDialog.setContentText("Terms / Notes:");
        if (searchField != null && searchField.getScene() != null && searchField.getScene().getWindow() != null) {
            notesDialog.initOwner(searchField.getScene().getWindow());
        }

        Optional<String> notesResult = notesDialog.showAndWait();
        String notes = notesResult.orElse("Valid for 15 days");

        Customer cust = selectedCustomer;
        executeSaveQuotation(docType,
                cust != null ? cust.getPhone() : "",
                cust != null ? cust.getName() : "Walk-in Customer",
                cust != null ? cust.getGstNo() : "",
                notes,
                true);
    }

    public void executeSaveQuotation(String docType, String customerPhone, String customerName, String customerGstin, String notes, boolean showDesktopDialog) {
        if (billItems.isEmpty()) return;

        boolean isProforma = "PROFORMA".equalsIgnoreCase(docType);
        Customer cust = selectedCustomer;

        String finalCustName = customerName != null && !customerName.isBlank()
                ? customerName.trim()
                : (cust != null ? cust.getName() : "Walk-in Customer");
        String finalCustPhone = customerPhone != null && !customerPhone.isBlank()
                ? customerPhone.trim()
                : (cust != null ? cust.getPhone() : "");
        String finalCustGstin = customerGstin != null && !customerGstin.isBlank()
                ? customerGstin.trim()
                : (cust != null ? cust.getGstNo() : "");
        String finalNotes = notes != null && !notes.isBlank() ? notes.trim() : "Valid for 15 days";

        com.saitech.pos.model.Quotation quote = com.saitech.pos.model.Quotation.builder()
                .quotationType(docType)
                .customerId(cust != null ? cust.getId() : 0)
                .customerName(finalCustName)
                .customerPhone(finalCustPhone)
                .customerAddress(cust != null ? cust.getAddress() : "")
                .customerGstin(finalCustGstin)
                .quotationDate(LocalDateTime.now())
                .validUntilDate(LocalDate.now().plusDays(15))
                .status("ACTIVE")
                .notes(finalNotes)
                .build();

        BigDecimal totalGross = BigDecimal.ZERO;
        BigDecimal totalDisc = BigDecimal.ZERO;
        BigDecimal totalTaxable = BigDecimal.ZERO;
        BigDecimal totalCgst = BigDecimal.ZERO;
        BigDecimal totalSgst = BigDecimal.ZERO;
        BigDecimal totalIgst = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;

        List<com.saitech.pos.model.QuotationItem> qItems = new ArrayList<>();
        for (SaleItem si : billItems) {
            com.saitech.pos.model.QuotationItem qi = com.saitech.pos.model.QuotationItem.builder()
                    .itemId(si.getItemId())
                    .variantId(si.getVariantId())
                    .itemName(si.getItemName())
                    .barcode(si.getBarcode())
                    .sku(si.getBatchNo())
                    .hsnCode(si.getHsnCode())
                    .quantity(Math.max(1, si.getQuantity()))
                    .mrp(si.getMrp())
                    .rate(si.getItemPrice() != null && si.getItemPrice().compareTo(BigDecimal.ZERO) > 0 ? si.getItemPrice() : si.getMrp())
                    .discountPercent(si.getDiscountPercent())
                    .discountAmount(si.getDiscountAmount())
                    .taxableValue(si.getTaxableValue())
                    .taxPercent(si.getTaxPercent())
                    .cgstAmount(si.getCgstAmount())
                    .sgstAmount(si.getSgstAmount())
                    .igstAmount(si.getIgstAmount())
                    .taxAmount(si.getTaxAmount())
                    .netAmount(si.getNetAmount())
                    .build();

            qItems.add(qi);

            totalGross = totalGross.add(si.getMrp().multiply(new BigDecimal(qi.getQuantity())));
            totalDisc = totalDisc.add(si.getDiscountAmount());
            totalTaxable = totalTaxable.add(si.getTaxableValue());
            totalCgst = totalCgst.add(si.getCgstAmount());
            totalSgst = totalSgst.add(si.getSgstAmount());
            totalIgst = totalIgst.add(si.getIgstAmount());
            totalTax = totalTax.add(si.getTaxAmount());
            totalNet = totalNet.add(si.getNetAmount());
        }

        quote.setItems(qItems);
        quote.setTotalAmount(totalGross);
        quote.setDiscountAmount(totalDisc);
        quote.setTaxableAmount(totalTaxable);
        quote.setCgstAmount(totalCgst);
        quote.setSgstAmount(totalSgst);
        quote.setIgstAmount(totalIgst);
        quote.setTaxAmount(totalTax);
        quote.setNetAmount(totalNet);

        try {
            int quoteId = quotationDAO.createQuotation(quote);
            if (quoteId > 0) {
                // Broadcast to mobile app over WebSocket with PDF and WhatsApp message
                try {
                    com.saitech.pos.service.ScannerWebSocketServer ws =
                            com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
                    if (ws != null) {
                        CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
                        String businessName = cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()
                                ? cs.getPharmacyName() : "Our Store";
                        String recipientName = quote.getCustomerName() != null && !quote.getCustomerName().isBlank()
                                ? quote.getCustomerName() : "Customer";
                        String whatsappMessage = "Dear " + recipientName
                                + ",\n\nThank you for your enquiry at *" + businessName
                                + "*. Please find your " + (isProforma ? "Proforma Invoice" : "Quotation")
                                + " attached.\n\nTotal Amount: Rs. " + String.format("%.2f", quote.getNetAmount().doubleValue())
                                + "\nQuote No: " + quote.getQuotationNo()
                                + "\nValid Until: " + (quote.getValidUntilDate() != null ? quote.getValidUntilDate().toString() : "N/A")
                                + "\n\nRegards,\n" + businessName;

                        String pdfBase64 = null;
                        java.io.File pdfFile = PrinterUtil.generateQuotationPdfTempFile(quote);
                        if (pdfFile != null && pdfFile.exists()) {
                            byte[] fileBytes = java.nio.file.Files.readAllBytes(pdfFile.toPath());
                            pdfBase64 = java.util.Base64.getEncoder().encodeToString(fileBytes);
                        }
                        ws.broadcastQuotationSaved(quote.getQuotationNo(), quote.getQuotationType(),
                                quote.getNetAmount().doubleValue(), "", pdfBase64,
                                quote.getCustomerName(), quote.getCustomerPhone(), whatsappMessage);
                    }
                } catch (Exception wsEx) {
                    logger.error("Failed to broadcast quotation to mobile", wsEx);
                }

                if (showDesktopDialog) {
                    Alert confirmPrint = new Alert(Alert.AlertType.CONFIRMATION);
                    confirmPrint.setTitle("Quotation Saved");
                    confirmPrint.setHeaderText((isProforma ? "Proforma Invoice " : "Quotation ") + quote.getQuotationNo() + " Created!");
                    confirmPrint.setContentText("Party: " + quote.getCustomerName() + "\n"
                            + "Total Amount: ₹ " + quote.getNetAmount().setScale(2, RoundingMode.HALF_UP) + "\n\n"
                            + "This quotation is saved without stock deduction and can be converted to bill later.\n"
                            + "Would you like to print or view the PDF preview now?");
                    ButtonType printBtn = new ButtonType("Print / Preview", ButtonBar.ButtonData.YES);
                    ButtonType keepCartBtn = new ButtonType("Keep Cart", ButtonBar.ButtonData.NO);
                    ButtonType newBillBtn = new ButtonType("New Bill", ButtonBar.ButtonData.OTHER);
                    confirmPrint.getButtonTypes().setAll(printBtn, keepCartBtn, newBillBtn);

                    Optional<ButtonType> printChoice = confirmPrint.showAndWait();
                    if (printChoice.isPresent() && printChoice.get() == printBtn) {
                        PrinterUtil.printQuotation(quote, null);
                    } else if (printChoice.isPresent() && printChoice.get() == newBillBtn) {
                        newBill();
                    }
                }
            } else {
                if (showDesktopDialog) {
                    showAlert("Failed to save quotation. Please check database logs.", Alert.AlertType.ERROR);
                }
            }
        } catch (Exception ex) {
            logger.error("Error creating quotation", ex);
            if (showDesktopDialog) {
                showAlert("Error creating quotation: " + ex.getMessage(), Alert.AlertType.ERROR);
            }
        }
    }

    private void handleSaveQuotationRequest(com.saitech.pos.event.SaveQuotationRequestEvent event) {
        logger.info("Remote save quotation requested: type={}, customer={}", event.quotationType(), event.customerName());
        javafx.application.Platform.runLater(() -> {
            if (billItems.isEmpty()) {
                com.saitech.pos.service.ScannerWebSocketServer ws =
                        com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
                if (ws != null) {
                    ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                            "ERROR", m -> m.put("message", "Cart is empty — add items before creating a quotation.")));
                }
                return;
            }
            executeSaveQuotation(
                    event.quotationType() != null ? event.quotationType() : "QUOTATION",
                    event.customerPhone(),
                    event.customerName(),
                    event.customerGstin(),
                    event.notes(),
                    false
            );
        });
    }

    public void showRecallQuotationDialog() {
        setUIBusy(true);
        Task<List<com.saitech.pos.model.Quotation>> task = new Task<>() {
            @Override
            protected List<com.saitech.pos.model.Quotation> call() {
                return quotationDAO.getRecentQuotations(50);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                List<com.saitech.pos.model.Quotation> quotes = getValue();
                if (quotes == null || quotes.isEmpty()) {
                    showAlert("No quotations or proforma invoices found.", Alert.AlertType.INFORMATION);
                    return;
                }
                showQuotationPicker(quotes);
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error loading quotations", getException());
                showAlert("Could not load quotations: " + getException().getMessage(), Alert.AlertType.ERROR);
            }
        };
        AppExecutor.runTask(task);
    }

    private void showQuotationPicker(List<com.saitech.pos.model.Quotation> quotes) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Recall Quotation / Proforma Invoice");
        dialog.setHeaderText("Select an existing Quotation or Proforma Invoice to recall into POS cart or print.");
        if (searchField != null && searchField.getScene() != null && searchField.getScene().getWindow() != null) {
            dialog.initOwner(searchField.getScene().getWindow());
        }

        TableView<com.saitech.pos.model.Quotation> table = new TableView<>(FXCollections.observableArrayList(quotes));
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPrefHeight(340);
        table.setPrefWidth(680);

        TableColumn<com.saitech.pos.model.Quotation, String> noCol = new TableColumn<>("Doc No");
        noCol.setPrefWidth(120);
        noCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getQuotationNo()));

        TableColumn<com.saitech.pos.model.Quotation, String> typeCol = new TableColumn<>("Type");
        typeCol.setPrefWidth(90);
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getQuotationType()));

        TableColumn<com.saitech.pos.model.Quotation, String> dateCol = new TableColumn<>("Date");
        dateCol.setPrefWidth(120);
        dateCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getQuotationDate() != null ? c.getValue().getQuotationDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")) : "-"));

        TableColumn<com.saitech.pos.model.Quotation, String> partyCol = new TableColumn<>("Party");
        partyCol.setPrefWidth(150);
        partyCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getCustomerName() != null ? c.getValue().getCustomerName() : "Walk-in"));

        TableColumn<com.saitech.pos.model.Quotation, String> amountCol = new TableColumn<>("Net Amount");
        amountCol.setPrefWidth(100);
        amountCol.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getNetAmount() != null ? "₹ " + c.getValue().getNetAmount().setScale(2, RoundingMode.HALF_UP) : "₹ 0.00"));

        TableColumn<com.saitech.pos.model.Quotation, String> statusCol = new TableColumn<>("Status");
        statusCol.setPrefWidth(80);
        statusCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getStatus() != null ? c.getValue().getStatus() : "ACTIVE"));

        table.getColumns().addAll(noCol, typeCol, dateCol, partyCol, amountCol, statusCol);
        table.getSelectionModel().selectFirst();

        ButtonType convertBtnType = new ButtonType("Load into Cart / Convert", ButtonBar.ButtonData.OK_DONE);
        ButtonType printBtnType = new ButtonType("Print / PDF", ButtonBar.ButtonData.OTHER);
        ButtonType closeBtnType = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);

        dialog.getDialogPane().getButtonTypes().addAll(convertBtnType, printBtnType, closeBtnType);

        Button okBtn = (Button) dialog.getDialogPane().lookupButton(convertBtnType);
        okBtn.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        Button prtBtn = (Button) dialog.getDialogPane().lookupButton(printBtnType);
        prtBtn.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());

        VBox box = new VBox(10, new Label("Quotations are non-posting price estimates. When converted, stock and receivables are applied upon bill save."), table);
        dialog.getDialogPane().setContent(box);

        Optional<ButtonType> result = dialog.showAndWait();
        if (result.isEmpty()) return;

        com.saitech.pos.model.Quotation selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) return;

        if (result.get() == printBtnType) {
            com.saitech.pos.model.Quotation fullQuote = quotationDAO.getQuotationById(selected.getId());
            if (fullQuote != null) {
                PrinterUtil.printQuotation(fullQuote, null);
            }
        } else if (result.get() == convertBtnType) {
            convertQuotationToCart(selected.getId());
        }
    }

    private void convertQuotationToCart(int quoteId) {
        if (!billItems.isEmpty()) {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "This will replace current items in cart with quotation items. Continue?", ButtonType.YES, ButtonType.NO);
            if (alert.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
                return;
            }
        }

        com.saitech.pos.model.Quotation quote = quotationDAO.getQuotationById(quoteId);
        if (quote == null || quote.getItems() == null || quote.getItems().isEmpty()) {
            showAlert("Quotation has no items or could not be loaded.", Alert.AlertType.ERROR);
            return;
        }

        resetBillState();
        loadedQuotationId = quote.getId();
        loadedQuotationNo = quote.getQuotationNo();

        // Restore Customer
        if (quote.getCustomerId() > 0) {
            Customer cust = customerDAO.getCustomerById(quote.getCustomerId());
            if (cust != null) {
                setSelectedCustomer(cust);
            } else {
                Customer temp = new Customer();
                temp.setId(quote.getCustomerId());
                temp.setName(quote.getCustomerName());
                temp.setPhone(quote.getCustomerPhone());
                temp.setGstNo(quote.getCustomerGstin());
                setSelectedCustomer(temp);
            }
        } else if (quote.getCustomerName() != null && !quote.getCustomerName().isBlank()) {
            Customer temp = new Customer();
            temp.setId(0);
            temp.setName(quote.getCustomerName());
            temp.setPhone(quote.getCustomerPhone());
            temp.setGstNo(quote.getCustomerGstin());
            setSelectedCustomer(temp);
        }

        // Restore Items
        for (com.saitech.pos.model.QuotationItem qi : quote.getItems()) {
            SaleItem si = new SaleItem();
            si.setItemId(qi.getItemId());
            si.setVariantId(qi.getVariantId());
            si.setItemName(qi.getItemName());
            si.setBarcode(qi.getBarcode());
            si.setBatchNo(qi.getSku());
            si.setHsnCode(qi.getHsnCode());
            si.setQuantity(Math.max(1, qi.getQuantity()));
            si.setMrp(qi.getMrp() != null ? qi.getMrp() : BigDecimal.ZERO);
            si.setItemPrice(qi.getRate() != null ? qi.getRate() : si.getMrp());
            si.setDiscountPercent(qi.getDiscountPercent() != null ? qi.getDiscountPercent() : BigDecimal.ZERO);
            si.setDiscountAmount(qi.getDiscountAmount() != null ? qi.getDiscountAmount() : BigDecimal.ZERO);
            si.setTaxPercent(qi.getTaxPercent() != null ? qi.getTaxPercent() : BigDecimal.ZERO);
            si.setTaxableValue(qi.getTaxableValue() != null ? qi.getTaxableValue() : BigDecimal.ZERO);
            si.setCgstAmount(qi.getCgstAmount() != null ? qi.getCgstAmount() : BigDecimal.ZERO);
            si.setSgstAmount(qi.getSgstAmount() != null ? qi.getSgstAmount() : BigDecimal.ZERO);
            si.setIgstAmount(qi.getIgstAmount() != null ? qi.getIgstAmount() : BigDecimal.ZERO);
            si.setTaxAmount(qi.getTaxAmount() != null ? qi.getTaxAmount() : BigDecimal.ZERO);
            si.setNetAmount(qi.getNetAmount() != null ? qi.getNetAmount() : BigDecimal.ZERO);

            if (qi.getItemId() > 0) {
                try {
                    Item master = itemDAO.getItemById(qi.getItemId());
                    if (master != null) {
                        si.setAvailableQuantity(master.getCurrentStock());
                        si.setRackName(master.getRackName());
                        si.setNetContent(master.getPackingDisplay());
                    }
                } catch (Exception ignored) {}
            }
            billItems.add(si);
        }

        updateTotals();
        broadcastCartState();
        showAlert("Quotation " + quote.getQuotationNo() + " loaded into cart!\n"
                + "Items: " + quote.getItems().size() + "\n"
                + "Total: ₹ " + quote.getNetAmount().setScale(2, RoundingMode.HALF_UP) + "\n\n"
                + "When this bill is saved, " + quote.getQuotationNo() + " will be automatically marked as CONVERTED.", Alert.AlertType.INFORMATION);
    }

    /**
     * Rechecks live stock before payment/save starts. The quantity stored on a
     * SaleItem is only a snapshot from when it was added to the cart; another
     * terminal, user, or background process may have changed stock since then.
     */
    private String validateCurrentBillStock() {
        Map<String, Integer> requestedByStockKey = new java.util.LinkedHashMap<>();
        Map<String, String> itemNameByStockKey = new java.util.LinkedHashMap<>();
        Map<String, Integer> availableByStockKey = new java.util.LinkedHashMap<>();

        for (SaleItem saleItem : billItems) {
            int requestedPieces = Math.max(0, saleItem.getTotalPieces());
            String stockKey;
            int availablePieces;

            if (saleItem.getVariantId() != null && saleItem.getVariantId() > 0) {
                stockKey = "VARIANT:" + saleItem.getVariantId();
                ItemVariant variant = variantDAO.getVariantById(saleItem.getVariantId());
                availablePieces = variant != null ? Math.max(0, variant.getCurrentStock()) : 0;
            } else if (saleItem.getBatchId() > 0 || (saleItem.getBatchNo() != null && !saleItem.getBatchNo().isBlank())) {
                stockKey = saleItem.getBatchId() > 0
                        ? "BATCH:" + saleItem.getBatchId()
                        : "BATCH:" + saleItem.getItemId() + ":" + saleItem.getBatchNo();
                availablePieces = resolveCurrentSellableBatchStock(saleItem);
            } else {
                stockKey = "ITEM:" + saleItem.getItemId();
                Item currentItem = itemDAO.getItemById(saleItem.getItemId());
                availablePieces = currentItem != null ? Math.max(0, currentItem.getCurrentStock()) : 0;
            }

            requestedByStockKey.merge(stockKey, requestedPieces, Integer::sum);
            itemNameByStockKey.putIfAbsent(stockKey,
                    saleItem.getItemName() != null ? saleItem.getItemName() : "Selected item");
            availableByStockKey.putIfAbsent(stockKey, availablePieces);
        }

        for (Map.Entry<String, Integer> entry : requestedByStockKey.entrySet()) {
            int available = availableByStockKey.getOrDefault(entry.getKey(), 0);
            if (entry.getValue() > available) {
                return "Cannot complete bill for '" + itemNameByStockKey.get(entry.getKey())
                        + "'.\n\nRequested: " + entry.getValue()
                        + " pieces\nAvailable: " + available
                        + " pieces\n\nPlease reduce the quantity or refresh the stock before billing.";
            }
        }
        return null;
    }

    private int resolveCurrentSellableBatchStock(SaleItem saleItem) {
        List<ItemBatch> sellableBatches = filterSellableBatches(
                itemDAO.getBatchesForSale(saleItem.getItemId(), activeAdvanceOrderId), LocalDate.now());
        return sellableBatches.stream()
                .filter(batch -> (saleItem.getBatchId() > 0 && batch.getId() == saleItem.getBatchId())
                        || (saleItem.getBatchId() <= 0 && Objects.equals(batch.getBatchNo(), saleItem.getBatchNo())))
                .mapToInt(batch -> Math.max(0, batch.getQuantity()))
                .findFirst()
                .orElse(0);
    }

    private void sendRemoteBillingError(String message) {
        if (activeRemoteCheckoutDeviceId == null) {
            return;
        }
        com.saitech.pos.service.ScannerWebSocketServer ws =
                com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
        if (ws != null) {
            ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                    "ERROR", m -> m.put("message", message)));
        }
    }

    private boolean validateGstCompliance() {
        // HSN is optional. When supplied, retain format validation so an entered
        // code is not silently saved in an invalid form.
        for (SaleItem item : billItems) {
            String hsn = GstComplianceUtil.trimToEmpty(item.getHsnCode());
            if (!hsn.isEmpty() && !GstComplianceUtil.isValidHsn(hsn)) {
                showAlert("Invalid HSN format for '" + item.getItemName() + "'. HSN must be 4, 6, or 8 digits.",
                        Alert.AlertType.ERROR);
                return false;
            }
        }

        // 2. Validate Customer GSTIN for B2B
        if (selectedCustomer != null) {
            String regType = GstComplianceUtil.trimToEmpty(selectedCustomer.getGstRegistrationType());
            String gstin = GstComplianceUtil.trimToEmpty(selectedCustomer.getGstNo());

            boolean isB2B = List.of(GstComplianceUtil.REGISTRATION_REGISTERED,
                    GstComplianceUtil.REGISTRATION_COMPOSITION, GstComplianceUtil.REGISTRATION_SEZ).contains(regType);
            if (isB2B && gstin.isEmpty()) {
                showAlert(
                        "GSTIN is mandatory for B2B sales. Selected customer '" + selectedCustomer.getName()
                                + "' has no GSTIN.",
                        Alert.AlertType.ERROR);
                return false;
            }
            if (!gstin.isEmpty() && !GstComplianceUtil.isValidOptionalGstin(gstin)) {
                showAlert(
                        "The GSTIN '" + gstin + "' for customer '" + selectedCustomer.getName()
                                + "' is invalid (format/checksum).",
                        Alert.AlertType.ERROR);
                return false;
            }

            // 3. Place of Supply vs Tax Split Validation
            boolean isInterstate = detectInterstate();
            for (SaleItem item : billItems) {
                if (isInterstate) {
                    if (item.getIgstAmount().compareTo(BigDecimal.ZERO) == 0
                            && item.getTaxAmount().compareTo(BigDecimal.ZERO) > 0) {
                        showAlert(
                                "Tax split mismatch: Interstate sale detected, but item '" + item.getItemName()
                                        + "' has no IGST.",
                                Alert.AlertType.ERROR);
                        return false;
                    }
                } else {
                    if (item.getIgstAmount().compareTo(BigDecimal.ZERO) > 0) {
                        showAlert(
                                "Tax split mismatch: Intrastate sale detected, but item '" + item.getItemName()
                                        + "' has IGST instead of CGST/SGST.",
                                Alert.AlertType.ERROR);
                        return false;
                    }
                }
            }
        }

        // 4. E-Way Bill Compliance (threshold >= ₹50,000)
        BigDecimal currentNet = calculateCurrentNetTotal();
        if (currentNet.compareTo(new BigDecimal("50000")) >= 0) {
            promptTransportDetailsIfThresholdMet(currentNet);
        }

        return true;
    }

    /**
     * In-flight transport and E-Way bill prompt for high-value sales (>= ₹50,000)
     * Keeps standard POS screen clean while capturing transport details when legally required.
     */
    private void promptTransportDetailsIfThresholdMet(BigDecimal netAmount) {
        if (ewayBillNo != null && !ewayBillNo.isBlank()
                || vehicleNo != null && !vehicleNo.isBlank()
                || transporterName != null && !transporterName.isBlank()) {
            return; // Details already filled
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("E-Way Bill & Transport Notice");
        dialog.setHeaderText("Invoice Total is ₹ " + netAmount.setScale(2, RoundingMode.HALF_UP)
                + " (≥ ₹ 50,000 Statutory Threshold).\n"
                + "Under GST Rule 138, consignment movements exceeding ₹50,000 require an E-Way Bill.\n"
                + "Provide transport details below, or proceed if over-the-counter hand delivery.");

        ButtonType saveBtnType = new ButtonType("Save Transport Info", ButtonBar.ButtonData.OK_DONE);
        ButtonType skipBtnType = new ButtonType("Over-The-Counter / Skip", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBtnType, skipBtnType);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(12);
        grid.setPadding(new javafx.geometry.Insets(15, 20, 10, 20));

        TextField vehicleField = new TextField();
        vehicleField.setPromptText("e.g. MH02AB1234");
        TextField transporterField = new TextField();
        transporterField.setPromptText("e.g. VRL Logistics / GSTIN");
        TextField ewayField = new TextField();
        ewayField.setPromptText("12-digit E-Way Bill Number");

        grid.add(new Label("Vehicle Number:"), 0, 0);
        grid.add(vehicleField, 1, 0);
        grid.add(new Label("Transporter / Agency:"), 0, 1);
        grid.add(transporterField, 1, 1);
        grid.add(new Label("E-Way Bill No:"), 0, 2);
        grid.add(ewayField, 1, 2);

        dialog.getDialogPane().setContent(grid);
        if (searchField != null && searchField.getScene() != null && searchField.getScene().getWindow() != null) {
            dialog.initOwner(searchField.getScene().getWindow());
        }

        java.util.Optional<ButtonType> result = dialog.showAndWait();
        if (result.isPresent() && result.get() == saveBtnType) {
            if (!vehicleField.getText().trim().isEmpty()) {
                this.vehicleNo = vehicleField.getText().trim();
            }
            if (!transporterField.getText().trim().isEmpty()) {
                this.transporterName = transporterField.getText().trim();
            }
            if (!ewayField.getText().trim().isEmpty()) {
                this.ewayBillNo = ewayField.getText().trim();
            }
        }
    }

    private boolean validateControlledSaleCompliance() {
        // Doctor/prescription compliance is pharmacy-only. Retail bills,
        // including bills resumed from CredaERP Assistant, must never prompt
        // for a doctor name merely because the shared POS controller has a
        // doctor field in its FXML.
        if (!FeatureFlags.isPharmacy()) {
            return true;
        }

        boolean requiresPrescription = billItems.stream().anyMatch(SaleItem::isPrescriptionRequired);
        
        String doctorName = doctorNameField != null ? doctorNameField.getText().trim() : "";
        if (doctorName.isEmpty()) {
            javafx.scene.control.TextInputDialog dialog = new javafx.scene.control.TextInputDialog("Self");
            dialog.setTitle("Doctor Name");
            dialog.setHeaderText(requiresPrescription ? "Doctor details are mandatory for prescription medicines." : "Doctor name is not provided.");
            dialog.setContentText("Enter Doctor Name (or 'Self'):");
            java.util.Optional<String> result = dialog.showAndWait();
            if (result.isPresent() && !result.get().trim().isEmpty()) {
                doctorName = result.get().trim();
                if (doctorNameField != null) {
                    doctorNameField.setText(doctorName);
                }
            } else {
                if (doctorNameField != null) {
                    doctorNameField.requestFocus();
                }
                return false;
            }
        }
        
        for (SaleItem billItem : billItems) {
            if (!billItem.isPrescriptionRequired()) {
                continue;
            }

            String scheduleName = normalizeScheduleName(billItem.getDrugScheduleName());
            if (!"H1".equalsIgnoreCase(scheduleName) && !"X".equalsIgnoreCase(scheduleName)) {
                continue;
            }

            Customer customer = resolveSelectedCustomerForCompliance();
            if (customer == null) {
                selectCustomer();
                customer = resolveSelectedCustomerForCompliance();
                if (customer == null) {
                    showAlert(
                            "Schedule " + scheduleName
                                    + " sale requires a registered customer/patient record before billing.",
                            Alert.AlertType.WARNING);
                    return false;
                }
            }
            if (customer.getAddress() == null || customer.getAddress().trim().isEmpty()) {
                showAlert("Selected customer is missing address. Update Customer Master before billing Schedule "
                        + scheduleName + " medicines.", Alert.AlertType.WARNING);
                return false;
            }

            final com.saitech.pos.model.Doctor doctor;
            try {
                doctor = doctorDAO.findByNameExact(doctorName);
            } catch (RuntimeException e) {
                logger.error("Error validating doctor master data for POS sale", e);
                showAlert("Could not validate doctor master data. Please try again.", Alert.AlertType.ERROR);
                return false;
            }
            if (doctor == null) {
                showAlert("Doctor '" + doctorName + "' must exist in Doctor Master before billing Schedule "
                        + scheduleName + " medicines.", Alert.AlertType.WARNING);
                return false;
            }
            if (doctor.getRegistrationNo() == null || doctor.getRegistrationNo().trim().isEmpty()
                    || doctor.getAddress() == null || doctor.getAddress().trim().isEmpty()) {
                showAlert("Doctor Master entry for '" + doctorName
                        + "' is incomplete. Registration number and address are required for Schedule "
                        + scheduleName + " sales.", Alert.AlertType.WARNING);
                return false;
            }
        }
        return true;
    }

    private Customer resolveSelectedCustomerForCompliance() {
        return selectedCustomer;
    }

    private String normalizeScheduleName(String scheduleName) {
        if (scheduleName == null) {
            return "";
        }
        return scheduleName.trim()
                .toUpperCase()
                .replace("SCHEDULE", "")
                .replace("-", "")
                .replace(" ", "");
    }

    private void processIntegratedPayment(PaymentService paymentService, List<SalePayment> payments,
            BigDecimal cashReceived, BigDecimal changeDue) {
        if (selectedCustomer == null) {
            showAlert("Please select a patient / customer before saving the bill.",
                    Alert.AlertType.WARNING);
            return;
        }

        setUIBusy(true);

        String integratedMode = null;
        BigDecimal paymentAmount = BigDecimal.ZERO;

        for (SalePayment p : payments) {
            PaymentService service = PaymentServiceFactory.getPaymentService(p.getPaymentMode());
            if (service != null && service.getClass().equals(paymentService.getClass())) {
                integratedMode = p.getPaymentMode();
                paymentAmount = p.getAmount();
                break;
            }
        }

        if (integratedMode == null || paymentAmount == null || paymentAmount.compareTo(BigDecimal.ZERO) <= 0) {
            executeSaveTask(payments, null, cashReceived, changeDue);
            return;
        }

        PaymentRequest request = PaymentRequest.builder()
                .invoiceNo("PENDING-" + System.currentTimeMillis())
                .amount(paymentAmount)
                .paymentMode(integratedMode)
                .customerName(selectedCustomer.getName())
                .customerPhone(selectedCustomer.getPhone())
                .build();

        String finalIntegratedMode = integratedMode;
        Task<PaymentResponse> paymentTask = new Task<>() {
            @Override
            protected PaymentResponse call() throws Exception {
                updateMessage("Communicating with " + finalIntegratedMode + " Terminal...");
                return paymentService.processPayment(request);
            }

            @Override
            protected void succeeded() {
                PaymentResponse response = getValue();
                if (response != null && response.isSuccess()) {
                    executeSaveTask(attachIntegratedResponse(payments, finalIntegratedMode, response), response,
                            cashReceived, changeDue);
                } else {
                    setUIBusy(false);
                    showAlert(
                            "Payment Failed: "
                                    + (response != null ? response.getMessage() : "No response from payment terminal"),
                            Alert.AlertType.ERROR);
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error in integrated payment", getException());
                showAlert("Error connecting to payment terminal: " + getException().getMessage(),
                        Alert.AlertType.ERROR);
            }
        };

        // Bind status message to label
        if (posStatusLabel != null) {
            posStatusLabel.textProperty().bind(paymentTask.messageProperty());
            posStatusLabel.setVisible(true);
        }
        if (posProgress != null)
            posProgress.setVisible(true);
        AppExecutor.runTask(paymentTask);
    }

    private void executeSaveTask(final List<SalePayment> payments, final PaymentResponse paymentResponse,
            final BigDecimal cashReceived, final BigDecimal changeDue) {
        final Customer customerSnapshot = selectedCustomer;
        if (customerSnapshot == null) {
            showAlert("Please select a patient / customer before saving the bill.",
                    Alert.AlertType.WARNING);
            return;
        }

        if (!saveInProgress.compareAndSet(false, true)) {
            logger.warn("Save is already in progress. Ignoring duplicate checkout request.");
            return;
        }

        setUIBusy(true);

        final String doctorNameSnapshot = doctorNameField != null ? doctorNameField.getText().trim() : "";
        final SaleReturn appliedCreditNoteSnapshot = appliedCreditNote;
        final BigDecimal appliedCreditSnapshot = appliedCreditAmountVal != null ? appliedCreditAmountVal
                : BigDecimal.ZERO;
        final int appliedLoyaltyPointsSnapshot = appliedLoyaltyPoints;
        final BigDecimal appliedLoyaltySnapshot = appliedLoyaltyAmountVal != null ? appliedLoyaltyAmountVal
                : BigDecimal.ZERO;
        final String paymentModeSnapshot = paymentMode;
        final UUID assistantRequestIdSnapshot = activeAssistantRequestId;
        final List<SalePayment> paymentSnapshot = cloneSalePayments(payments);
        final List<SaleItem> billItemSnapshot = cloneSaleItems(billItems);

        BigDecimal totalAmount_ = BigDecimal.ZERO;
        BigDecimal totalDiscount_ = BigDecimal.ZERO;
        BigDecimal netAmountBeforeCredit_ = BigDecimal.ZERO;
        BigDecimal totalCgst_ = BigDecimal.ZERO;
        BigDecimal totalSgst_ = BigDecimal.ZERO;
        BigDecimal totalIgst_ = BigDecimal.ZERO;
        BigDecimal totalCess_ = BigDecimal.ZERO;

        for (SaleItem item : billItemSnapshot) {
            BigDecimal totalPacks = new BigDecimal(item.getQuantity())
                    .add(item.getUnitRatio().compareTo(BigDecimal.ZERO) > 0
                            ? new BigDecimal(item.getLooseQuantity()).divide(item.getUnitRatio(), 8,
                                    RoundingMode.HALF_UP)
                            : BigDecimal.ZERO);
            totalAmount_ = totalAmount_.add(item.getMrp().multiply(totalPacks));
            totalDiscount_ = totalDiscount_.add(item.getDiscountAmount());
            netAmountBeforeCredit_ = netAmountBeforeCredit_.add(item.getNetAmount());
            totalCgst_ = totalCgst_.add(item.getCgstAmount());
            totalSgst_ = totalSgst_.add(item.getSgstAmount());
            totalIgst_ = totalIgst_.add(item.getIgstAmount());
            totalCess_ = totalCess_.add(item.getCessAmount() != null ? item.getCessAmount() : BigDecimal.ZERO);
        }

        final BigDecimal totalAmount = totalAmount_;
        final BigDecimal totalDiscount = totalDiscount_;
        final BigDecimal netAmountBeforeCredit = netAmountBeforeCredit_;
        final BigDecimal totalCgst = totalCgst_;
        final BigDecimal totalSgst = totalSgst_;
        final BigDecimal totalIgst = totalIgst_;
        final BigDecimal totalCess = totalCess_;
        final BigDecimal totalTaxAmount = totalCgst.add(totalSgst).add(totalIgst);

        final BigDecimal appliedCredit = appliedCreditSnapshot;
        final BigDecimal appliedLoyalty = appliedLoyaltySnapshot;

        final Integer advanceOrderIdSnapshot = activeAdvanceOrderId;
        final String advanceOrderNoSnapshot = activeAdvanceOrderNo;
        final BigDecimal advancePaidSnapshot = activeAdvanceAmountPaid;
        final Integer loadedQuotationIdSnapshot = loadedQuotationId;
        final String loadedQuotationNoSnapshot = loadedQuotationNo;
        final String billingModeSnapshot = smartBillingToggle != null && smartBillingToggle.isSelected()
                ? "SMART" : "NORMAL";
        final String salesChannelSnapshot = customerSnapshot != null
                && "WHOLESALE".equalsIgnoreCase(customerSnapshot.getCustomerType())
                ? "WHOLESALE" : "RETAIL";
        final LocalDate selectedDateSnapshot = getSelectedBillingDate();
        final LocalDateTime billingDateTimeSnapshot = resolveBillingDateTime(selectedDateSnapshot);
        final boolean isBackdatedSnapshot = selectedDateSnapshot != null && selectedDateSnapshot.isBefore(LocalDate.now());

        final String promoSummarySnapshot = activeAppliedPromotionsSummary != null && !activeAppliedPromotionsSummary.isBlank()
                ? activeAppliedPromotionsSummary : null;
        final BigDecimal promoSavingsSnapshot = activePromoSavingsTotal != null ? activePromoSavingsTotal : BigDecimal.ZERO;

        Task<SaveBillResult> saveTask = new Task<>() {
            @Override
            protected SaveBillResult call() throws Exception {
                updateMessage("Preparing bill transaction…");
                SaleInvoice invoice = new SaleInvoice();
                invoice.setInvoiceDate(billingDateTimeSnapshot);
                invoice.setCustomerId(customerSnapshot.getId());
                invoice.setCustomerName(customerSnapshot.getName());
                invoice.setCustomerPhone(customerSnapshot.getPhone());
                invoice.setCustomerAddress(customerSnapshot.getAddress());
                invoice.setCustomerGstin(customerSnapshot.getGstNo());
                invoice.setBillingMode(billingModeSnapshot);
                invoice.setSalesChannel(salesChannelSnapshot);
                if (customerSnapshot.getCreditPeriodDays() > 0) {
                    invoice.setCreditDueDate(billingDateTimeSnapshot.toLocalDate()
                            .plusDays(customerSnapshot.getCreditPeriodDays()));
                }
                invoice.setDoctorName(doctorNameSnapshot);
                invoice.setCreatedByUsername(SessionManager.getCurrentUser() != null
                        ? SessionManager.getCurrentUser().getUsername()
                        : null);

                // Set Integrated Payment Details
                if (paymentResponse != null) {
                    invoice.setTransactionId(paymentResponse.getTransactionId());
                    invoice.setTerminalId(paymentResponse.getTerminalId());
                    invoice.setPaymentResponse(paymentResponse.getGatewayResponse());
                }
                invoice.setReferenceId(paymentResponse != null && paymentResponse.getTransactionId() != null
                        && !paymentResponse.getTransactionId().isBlank()
                                ? paymentResponse.getTransactionId()
                                : "POS-" + System.currentTimeMillis());
                invoice.setAssistantRequestId(assistantRequestIdSnapshot);

                // Phase 2: Transport Details
                invoice.setTransporterId(transporterId);
                invoice.setTransporterName(transporterName);
                invoice.setVehicleNo(vehicleNo);
                invoice.setDistance(transportDistance);
                invoice.setEwayBillNo(ewayBillNo);

                // Manual Credit Redemption Tracking
                if (appliedCreditNoteSnapshot != null && appliedCreditSnapshot.compareTo(BigDecimal.ZERO) > 0) {
                    invoice.setAppliedCreditNoteNo(appliedCreditNoteSnapshot.getReturnNo());
                    invoice.setAppliedCreditAmount(appliedCreditSnapshot);
                }

                // Loyalty Redemption Tracking
                if (appliedLoyaltyPointsSnapshot > 0 && appliedLoyaltySnapshot.compareTo(BigDecimal.ZERO) > 0) {
                    invoice.setLoyaltyPointsRedeemed(appliedLoyaltyPointsSnapshot);
                    invoice.setLoyaltyAmountRedeemed(appliedLoyaltySnapshot);
                }

                invoice.setTotalAmount(totalAmount);
                invoice.setDiscountAmount(totalDiscount);
                invoice.setAppliedPromotionsSummary(promoSummarySnapshot);
                invoice.setPromoDiscountTotal(promoSavingsSnapshot);
                invoice.setTaxableAmount(netAmountBeforeCredit.subtract(totalTaxAmount).subtract(totalCess));
                invoice.setCgstAmount(totalCgst);
                invoice.setSgstAmount(totalSgst);
                invoice.setIgstAmount(totalIgst);
                invoice.setTaxAmount(totalTaxAmount);

                BigDecimal roundedNet = computeInvoiceNetAmount(netAmountBeforeCredit, appliedCredit, appliedLoyalty);
                invoice.setNetAmount(roundedNet);
                invoice.setRoundOff(
                        roundedNet.subtract(netAmountBeforeCredit.subtract(appliedCredit).subtract(appliedLoyalty)));
                invoice.setAdvanceOrderNo(advanceOrderNoSnapshot);
                invoice.setAppliedAdvanceAmount(advancePaidSnapshot);
                invoice.setPaymentMode(SalePaymentUtil.summaryMode(paymentSnapshot, paymentModeSnapshot));
                invoice.setPaymentStatus(
                        SalePaymentUtil.determinePaymentStatus(paymentSnapshot, invoice.getNetAmount()));
                invoice.setNotes("Generated from POS Terminal"
                        + (isBackdatedSnapshot ? " | [BACKDATED BILL: " + selectedDateSnapshot + "]" : "")
                        + (appliedCredit.compareTo(BigDecimal.ZERO) > 0 ? " | Credit Applied: Rs. " + appliedCredit
                                : ""));
                invoice.setPayments(paymentSnapshot);
                invoice.setItems(billItemSnapshot);
                invoice.setCreatedBy(
                        SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0);

                // Compute paidAmount and balanceAmount so the GL voucher Dr side is correct.
                // paidAmount = sum of all non-Credit payment entries (cash/UPI/card actually collected).
                // balanceAmount = what the customer still owes (credit sales).
                BigDecimal paidAmt = SalePaymentUtil.normalize(paymentSnapshot).stream()
                        .filter(p -> !"Credit".equalsIgnoreCase(p.getPaymentMode()))
                        .map(com.saitech.pos.model.SalePayment::getAmount)
                        .filter(a -> a != null)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                invoice.setPaidAmount(paidAmt);
                BigDecimal balAmt = roundedNet.subtract(paidAmt).max(BigDecimal.ZERO);
                invoice.setBalanceAmount(balAmt);
                invoice.setCashReceived(CashTenderUtil.money(cashReceived));
                invoice.setChangeDue(CashTenderUtil.money(changeDue));

                updateMessage("Saving bill and updating stock…");
                int invoiceId = new com.saitech.pos.service.SaleService().processSale(invoice, false);
                if (invoiceId > 0 && assistantRequestIdSnapshot != null) {
                    new RetailAssistantBillDAO().markCompleted(assistantRequestIdSnapshot, invoiceId, invoice.getInvoiceNo());
                }
                if (invoiceId > 0) {
                    // Analytics refresh is now handled hourly by DashboardController
                }
                if (invoiceId <= 0) {
                    return new SaveBillResult(null, null);
                }
                updateMessage("Finalizing invoice and print data…");
                if (invoice.getReissuedCreditNoteNo() != null && !invoice.getReissuedCreditNoteNo().isBlank()
                        && invoice.getReissuedCreditNote() == null) {
                    invoice.setReissuedCreditNote(saleDAO.getCreditNoteByNo(invoice.getReissuedCreditNoteNo()));
                }
                String warningMessage = finalizeAdvanceOrderConversion(
                        advanceOrderIdSnapshot,
                        advanceOrderNoSnapshot,
                        invoiceId);

                if (invoiceId > 0 && loadedQuotationIdSnapshot != null && loadedQuotationIdSnapshot > 0) {
                    try {
                        quotationDAO.markAsConverted(loadedQuotationIdSnapshot, invoiceId);
                        logger.info("Quotation {} marked converted to invoice {}", loadedQuotationNoSnapshot, invoiceId);
                    } catch (Exception ex) {
                        logger.error("Failed to mark quotation as converted", ex);
                    }
                }
                return new SaveBillResult(invoice, warningMessage);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                saveInProgress.set(false);
                SaveBillResult result = getValue();
                SaleInvoice savedInvoice = result != null ? result.invoice : null;
                if (savedInvoice != null && savedInvoice.getId() > 0) {
                    boolean remoteCheckout = activeRemoteCheckoutDeviceId != null;
                    String confirmationMessage;
                    Alert.AlertType confirmationType;
                    if (result != null && result.warningMessage != null && !result.warningMessage.isBlank()) {
                        confirmationMessage = result.warningMessage;
                        confirmationType = Alert.AlertType.WARNING;
                    } else if (savedInvoice.getReissuedCreditNoteNo() != null
                            && !savedInvoice.getReissuedCreditNoteNo().isBlank()
                            && savedInvoice.getReissuedCreditAmount() != null
                            && savedInvoice.getReissuedCreditAmount().compareTo(BigDecimal.ZERO) > 0) {
                        confirmationMessage = "Bill saved. Remaining credit of Rs. " + savedInvoice.getReissuedCreditAmount() +
                                " reissued as credit note " + savedInvoice.getReissuedCreditNoteNo() + ".";
                        confirmationType = Alert.AlertType.INFORMATION;
                    } else {
                        confirmationMessage = "Bill saved successfully!";
                        confirmationType = Alert.AlertType.INFORMATION;
                    }
                    if (remoteCheckout) {
                        activeRemoteInvoiceNo = savedInvoice.getInvoiceNo() != null
                                ? savedInvoice.getInvoiceNo() : String.valueOf(savedInvoice.getId());
                        showRemoteBillSavedAlert(confirmationMessage, confirmationType);
                        // Create the desktop preview before notifying mobile so
                        // a fast mobile print/share action can always close it.
                        printBillAsync(savedInvoice);
                        // Register/show the alert before broadcasting so a very
                        // fast mobile acknowledgement cannot arrive too early.
                        notifyScannerBillSaved(savedInvoice);
                    } else {
                        showAlert(confirmationMessage, confirmationType);
                        notifyScannerBillSaved(savedInvoice);
                        printBillAsync(savedInvoice);
                    }
                    if ("PENDING".equals(savedInvoice.getIrnStatus())) {
                        new com.saitech.pos.service.IRNQueueService().processInvoice(savedInvoice);
                    }
                    newBill();
                } else {
                    clearPendingRemoteCheckout();
                    showAlert("Error saving bill", Alert.AlertType.ERROR);
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                saveInProgress.set(false);
                clearPendingRemoteCheckout();
                Throwable e = getException();
                logger.error("Error saving bill", e);

                if (paymentResponse != null && paymentResponse.isSuccess()) {
                    String msg = "⚠️ CRITICAL RECONCILIATION REQUIRED!\n\n"
                            + "The payment was SUCCESSFUL at the terminal, but the bill could NOT be saved to the database.\n\n"
                            + "Transaction ID: " + paymentResponse.getTransactionId() + "\n"
                            + "Terminal ID: " + paymentResponse.getTerminalId() + "\n"
                            + "Amount: Rs. " + netAmountBeforeCredit.subtract(appliedCredit).subtract(appliedLoyalty)
                            + "\n\n"
                            + "Error: " + e.getMessage() + "\n\n"
                            + "Please take a screenshot of this message and manually record the sale if retry fails.";
                    showAlert(msg, Alert.AlertType.ERROR);
                } else {
                    showAlert("Error saving bill: " + e.getMessage(), Alert.AlertType.ERROR);
                }
            }

            @Override
            protected void cancelled() {
                setUIBusy(false);
                saveInProgress.set(false);
                clearPendingRemoteCheckout();
                showAlert("Bill saving was cancelled. No invoice was created.", Alert.AlertType.WARNING);
            }
        };

        if (posStatusLabel != null) {
            posStatusLabel.textProperty().bind(saveTask.messageProperty());
            posStatusLabel.setVisible(true);
        }
        AppExecutor.executeDbTask(saveTask);
    }

    private PaymentService getIntegratedPaymentService(List<SalePayment> payments) {
        if (payments == null || payments.isEmpty()) {
            return new ManualPaymentService();
        }
        for (SalePayment payment : payments) {
            PaymentService service = PaymentServiceFactory.getPaymentService(payment.getPaymentMode());
            if (!(service instanceof ManualPaymentService)) {
                return service;
            }
        }
        return new ManualPaymentService();
    }

    private List<SalePayment> attachIntegratedResponse(List<SalePayment> payments, String paymentMode,
            PaymentResponse response) {
        List<SalePayment> updated = cloneSalePayments(payments);
        for (SalePayment payment : updated) {
            if (paymentMode.equalsIgnoreCase(payment.getPaymentMode())) {
                payment.setTransactionId(response.getTransactionId());
                payment.setTerminalId(response.getTerminalId());
                payment.setPaymentResponse(response.getGatewayResponse());
                break;
            }
        }
        return updated;
    }

    private void applySinglePaymentMode(String mode) {
        configuredPayments.clear();
        paymentMode = mode;
        syncPaymentToggleSelection();
        refreshPaymentSummary();
    }

    private void applyConfiguredPayments(List<SalePayment> payments) {
        configuredPayments = cloneSalePayments(SalePaymentUtil.normalize(payments));
        paymentMode = SalePaymentUtil.summaryMode(configuredPayments, paymentMode);
        syncPaymentToggleSelection();
        refreshPaymentSummary();
    }

    private List<SalePayment> buildActivePayments(BigDecimal netAmount) {
        if (!configuredPayments.isEmpty()) {
            return cloneSalePayments(configuredPayments);
        }
        if (netAmount == null || netAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return new ArrayList<>();
        }
        if (activeAdvanceAmountPaid != null && activeAdvanceAmountPaid.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal advanceApplied = activeAdvanceAmountPaid.min(netAmount);
            BigDecimal remaining = netAmount.subtract(advanceApplied).max(BigDecimal.ZERO);
            SalePayment remainingPayment = new SalePayment(paymentMode, remaining, null, null, null);
            return buildSplitTenderPayments(advanceApplied, remainingPayment);
        }
        return new ArrayList<>(List.of(new SalePayment(paymentMode, netAmount, null, null, null)));
    }

    private String prefillAmount(String mode, BigDecimal defaultAmount) {
        if (configuredPayments.isEmpty()) {
            return mode.equalsIgnoreCase(paymentMode) ? defaultAmount.toPlainString() : "";
        }
        BigDecimal amount = SalePaymentUtil.amountForMode(configuredPayments, mode);
        
        // Auto-fill the missing balance into Cash to save cashier time
        if ("Cash".equalsIgnoreCase(mode)) {
            BigDecimal configuredTotal = SalePaymentUtil.total(configuredPayments);
            BigDecimal currentNetTotal = calculateCurrentNetTotal();
            if (configuredTotal.compareTo(currentNetTotal) < 0) {
                amount = amount.add(currentNetTotal.subtract(configuredTotal));
            }
        }
        
        return amount.compareTo(BigDecimal.ZERO) > 0 ? amount.toPlainString() : "";
    }

    private TextField createPaymentAmountField(String value) {
        TextField field = new TextField(value);
        field.setPromptText("0.00");
        return field;
    }

    private List<SalePayment> buildSplitTenderPayments(BigDecimal advanceApplied, SalePayment... tenders) {
        List<SalePayment> payments = new ArrayList<>();
        if (advanceApplied != null && advanceApplied.compareTo(BigDecimal.ZERO) > 0) {
            payments.add(new SalePayment(SalePaymentUtil.MODE_ADVANCE, advanceApplied, null, null, null));
        }
        if (tenders != null) {
            payments.addAll(List.of(tenders));
        }
        return SalePaymentUtil.normalize(payments);
    }

    private BigDecimal parseAmount(String value) {
        if (value == null || value.isBlank()) {
            return BigDecimal.ZERO;
        }
        try {
            BigDecimal amount = new BigDecimal(value.trim());
            return amount.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : amount.setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            return BigDecimal.ZERO;
        }
    }

    @FXML
    private void handleHoldBill() {
        if (billItems.isEmpty()) {
            showAlert("No items in bill to hold.", Alert.AlertType.WARNING);
            return;
        }

        HeldSale heldSale = buildHeldSaleSnapshot();
        setUIBusy(true);

        Task<String> holdTask = new Task<>() {
            @Override
            protected String call() {
                return heldSaleDAO.saveHeldSale(heldSale);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                showAlert("Bill held successfully as " + getValue() + ".", Alert.AlertType.INFORMATION);
                newBill();
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error holding bill", getException());
                showAlert("Could not hold the bill: " + getException().getMessage(), Alert.AlertType.ERROR);
            }
        };

        AppExecutor.runTask(holdTask);
    }

    @FXML
    private void handleExchange() {
        try {
            javafx.fxml.FXMLLoader loader = new javafx.fxml.FXMLLoader(
                    getClass().getResource("/fxml/sale_exchange.fxml"));
            javafx.scene.Parent root = loader.load();
            javafx.stage.Stage stage = new javafx.stage.Stage();
            stage.setTitle("Sale Exchange");
            stage.setScene(new javafx.scene.Scene(root, 1000, 700));
            stage.initModality(javafx.stage.Modality.APPLICATION_MODAL);
            stage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Sale Exchange", e);
            showAlert("Could not open Exchange window: " + e.getMessage(), Alert.AlertType.ERROR);
        }
    }

    @FXML
    private void handleResumeHeldBill() {
        if (!billItems.isEmpty()) {
            Alert replaceAlert = new Alert(Alert.AlertType.CONFIRMATION);
            replaceAlert.setTitle("Resume Held Bill");
            replaceAlert.setHeaderText(null);
            replaceAlert.setContentText("This will replace the current bill in progress. Continue?");
            Optional<ButtonType> choice = replaceAlert.showAndWait();
            if (choice.isEmpty() || choice.get() != ButtonType.OK) {
                return;
            }
        }

        setUIBusy(true);
        Task<List<HeldSale>> loadTask = new Task<>() {
            @Override
            protected List<HeldSale> call() {
                return heldSaleDAO.getHeldSales();
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                List<HeldSale> heldSales = getValue();
                if (heldSales == null || heldSales.isEmpty()) {
                    showAlert("No held bills available to resume.", Alert.AlertType.INFORMATION);
                    return;
                }

                HeldSale selected = showHeldBillPicker(heldSales);
                if (selected != null) {
                    resumeHeldBill(selected.getId());
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error loading held bills", getException());
                showAlert("Could not load held bills: " + getException().getMessage(), Alert.AlertType.ERROR);
            }
        };

        AppExecutor.runTask(loadTask);
    }

    private void resumeHeldBill(int heldSaleId) {
        setUIBusy(true);
        Task<HeldSaleResumeContext> resumeTask = new Task<>() {
            @Override
            protected HeldSaleResumeContext call() throws Exception {
                HeldSale heldSale = heldSaleDAO.resumeHeldSale(heldSaleId);
                if (heldSale == null) {
                    return null;
                }

                Customer customer = null;
                if (heldSale.getCustomerId() > 0) {
                    customer = customerDAO.getCustomerById(heldSale.getCustomerId());
                }

                SaleReturn creditNote = null;
                if (heldSale.getAppliedCreditNoteNo() != null && !heldSale.getAppliedCreditNoteNo().isBlank()) {
                    creditNote = saleDAO.getCreditNoteByNo(heldSale.getAppliedCreditNoteNo());
                }
                return new HeldSaleResumeContext(heldSale, customer, creditNote);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                HeldSaleResumeContext context = getValue();
                if (context == null || context.heldSale == null) {
                    showAlert("The selected held bill is no longer available.", Alert.AlertType.WARNING);
                    return;
                }
                applyHeldSale(context);
                showAlert("Resumed held bill " + context.heldSale.getHoldNo() + ".", Alert.AlertType.INFORMATION);
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error resuming held bill", getException());
                showAlert("Could not resume the held bill: " + getException().getMessage(), Alert.AlertType.ERROR);
            }
        };

        AppExecutor.runTask(resumeTask);
    }

    private void setUIBusy(boolean busy) {
        if (posProgress != null)
            posProgress.setVisible(busy);
        if (posStatusLabel != null) {
            posStatusLabel.setVisible(busy);
            if (!busy)
                posStatusLabel.textProperty().unbind();
        }
        saveBtn.setDisable(busy);
        if (holdBillBtn != null) {
            holdBillBtn.setDisable(busy);
        }
        if (resumeBillBtn != null) {
            resumeBillBtn.setDisable(busy);
        }
        if (exchangeBtn != null) {
            exchangeBtn.setDisable(busy);
        }
        if (splitPaymentBtn != null) {
            splitPaymentBtn.setDisable(busy);
        }
        // Do NOT disable searchField — it causes focus to jump away mid-typing
        if (billTable != null)
            billTable.setDisable(busy);
        if (doctorNameField != null)
            doctorNameField.setDisable(busy);
        if (creditNoteField != null)
            creditNoteField.setDisable(busy);
        if (cashBtn != null)
            cashBtn.setDisable(busy);
        if (cashReceivedField != null)
            cashReceivedField.setDisable(busy);
        if (cardBtn != null)
            cardBtn.setDisable(busy);
        if (upiBtn != null)
            upiBtn.setDisable(busy);
        if (creditBtn != null)
            creditBtn.setDisable(busy);
        if (redeemPointsBtn != null)
            redeemPointsBtn.setDisable(busy);
    }

    @FXML
    private void printBill() {
        if (billItems.isEmpty()) {
            showAlert("No items to print", Alert.AlertType.WARNING);
            return;
        }
        saveBill();
    }

    private void printBillAsync(SaleInvoice invoice) {
        if ("true".equals(System.getProperty("pos.test.mode"))) {
            logger.info("Skipping print preview in test mode for invoice {}",
                    invoice != null ? invoice.getInvoiceNo() : null);
            return;
        }
        if (invoice != null) {
            // Always let the cashier review the completed invoice first. From
            // this preview they can print, save a PDF, send it to WhatsApp, or
            // close it without triggering an unexpected printer/PDF fallback.
            showPrintPreview(invoice);
            if (invoice.getReissuedCreditNote() != null) {
                showCreditNotePreview(invoice.getReissuedCreditNote(), invoice.getCustomerName(), invoice.getCustomerPhone());
            }
        }
    }

    private void showPrintPreview(SaleInvoice invoice) {
        try {
            Stage previewStage = new Stage();
            previewStage.setTitle("Print Preview - Invoice " + invoice.getInvoiceNo());
            previewStage.initModality(Modality.WINDOW_MODAL);

            // Safely resolve the owner window — searchField may not be in a Scene
            // if the billing tab is not currently active (e.g. user switched tabs or
            // the print was triggered remotely from the mobile scanner).
            Window ownerWindow = null;
            if (searchField != null && searchField.getScene() != null) {
                ownerWindow = searchField.getScene().getWindow();
            }
            if (ownerWindow == null) {
                // Fall back: grab the first visible JavaFX stage
                ownerWindow = Stage.getWindows().stream()
                        .filter(Window::isShowing)
                        .findFirst()
                        .orElse(null);
            }
            if (ownerWindow != null) {
                previewStage.initOwner(ownerWindow);
            }

            boolean thermalPreview = PrinterUtil.usesThermalPaper();
            Node previewContent = PrinterUtil.createInvoiceContent(invoice);
            if (thermalPreview) {
                HBox centeredRoll = new HBox(previewContent);
                centeredRoll.setAlignment(Pos.TOP_CENTER);
                centeredRoll.setPadding(new Insets(12));
                centeredRoll.setStyle("-fx-background-color: #252525;");
                previewContent = centeredRoll;
            }

            ScrollPane scrollPane = new ScrollPane(previewContent);
            scrollPane.setFitToWidth(!thermalPreview);
            scrollPane.setFitToHeight(false);
            scrollPane.setStyle(thermalPreview
                    ? "-fx-background-color: #252525;"
                    : "-fx-background-color: white;");

            Button printButton = new Button("🖨️ Print");
            printButton.setStyle(
                    "-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            printButton.setOnAction(e -> {
                PrinterUtil.printInvoice(invoice);
                previewStage.close();
            });

            Button savePdfButton = new Button("Save PDF");
            savePdfButton.setStyle(
                    "-fx-background-color: #1f5f8b; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            savePdfButton.setOnAction(e -> {
                savePdfButton.setDisable(true);
                PrinterUtil.exportInvoiceToPdf(invoice, exported -> savePdfButton.setDisable(false));
            });

            Button whatsappButton = new Button("Send to WhatsApp");
            whatsappButton.setStyle(
                    "-fx-background-color: #25D366; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            whatsappButton.setOnAction(e -> com.saitech.pos.util.WhatsAppUtil.sendInvoiceViaWhatsApp(invoice));

            Button closeButton = new Button("Close");
            closeButton.setStyle(
                    "-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            closeButton.setOnAction(e -> previewStage.close());

            HBox buttonBar = new HBox(20, printButton, savePdfButton, whatsappButton, closeButton);
            buttonBar.setAlignment(Pos.CENTER);
            buttonBar.setPadding(new Insets(15));
            buttonBar.setStyle("-fx-background-color: #f5f5f5;");

            UiUtil.showResponsivePreviewModal(previewStage, ownerWindow, scrollPane, buttonBar,
                    "Print Preview - Invoice " + invoice.getInvoiceNo());

            if (activeRemoteCheckoutDeviceId != null
                    && activeRemoteInvoiceNo != null
                    && activeRemoteInvoiceNo.equals(invoice.getInvoiceNo())) {
                activeRemoteInvoicePreview = previewStage;
                previewStage.setOnHidden(event -> {
                    if (activeRemoteInvoicePreview == previewStage) {
                        activeRemoteInvoicePreview = null;
                    }
                });
            }
            previewStage.show();
        } catch (Exception e) {
            logger.error("Error showing print preview", e);
            showAlert("Error showing print preview", Alert.AlertType.ERROR);
        }
    }

    private void showCreditNotePreview(SaleReturn creditNote, String customerName, String customerPhone) {
        try {
            Stage previewStage = new Stage();
            Window ownerWindow = searchField != null && searchField.getScene() != null
                    ? searchField.getScene().getWindow() : null;

            VBox previewContent = (VBox) PrinterUtil.createCreditNoteContent(creditNote, null);

            ScrollPane scrollPane = new ScrollPane(previewContent);
            scrollPane.setFitToWidth(true);
            scrollPane.setStyle("-fx-background-color: white;");

            Button printButton = new Button("🖨️ Print Credit Note");
            printButton.setStyle(
                    "-fx-background-color: #c0392b; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            printButton.setOnAction(e -> {
                PrinterUtil.printCreditNote(creditNote, null);
                previewStage.close();
            });

            Button savePdfButton = new Button("Save PDF");
            savePdfButton.setStyle(
                    "-fx-background-color: #1f5f8b; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            savePdfButton.setOnAction(e -> {
                savePdfButton.setDisable(true);
                PrinterUtil.exportCreditNoteToPdf(creditNote, null, exported -> savePdfButton.setDisable(false));
            });

            Button whatsappButton = new Button("Send to WhatsApp");
            whatsappButton.setStyle(
                    "-fx-background-color: #25D366; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            whatsappButton.setOnAction(e -> com.saitech.pos.util.WhatsAppUtil.sendCreditNoteViaWhatsApp(
                    creditNote,
                    customerName,
                    customerPhone));

            Button closeButton = new Button("Close");
            closeButton.setStyle(
                    "-fx-background-color: #34495e; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            closeButton.setOnAction(e -> previewStage.close());

            HBox buttonBar = new HBox(20, printButton, savePdfButton, whatsappButton, closeButton);
            buttonBar.setAlignment(Pos.CENTER);
            buttonBar.setPadding(new Insets(15));
            buttonBar.setStyle("-fx-background-color: #f5f5f5;");

            UiUtil.showResponsivePreviewModal(previewStage, ownerWindow, scrollPane, buttonBar,
                    "Print Preview - Credit Note " + creditNote.getReturnNo());
            previewStage.show();
        } catch (Exception e) {
            logger.error("Error showing credit note preview", e);
            showAlert("Error showing carry-forward credit note preview", Alert.AlertType.ERROR);
        }
    }

    private HeldSale buildHeldSaleSnapshot() {
        HeldSale heldSale = new HeldSale();
        heldSale.setCustomerId(selectedCustomer != null ? selectedCustomer.getId() : 0);
        heldSale.setCustomerName(selectedCustomer != null ? selectedCustomer.getName() : null);
        heldSale.setCustomerPhone(selectedCustomer != null ? selectedCustomer.getPhone() : null);
        heldSale.setDoctorName(doctorNameField != null ? doctorNameField.getText() : null);
        heldSale.setPaymentMode(paymentMode);
        heldSale.setPayments(buildActivePayments(calculateCurrentNetTotal()));
        heldSale.setAppliedCreditNoteNo(appliedCreditNote != null ? appliedCreditNote.getReturnNo() : null);
        heldSale.setAppliedCreditAmount(appliedCreditAmountVal != null ? appliedCreditAmountVal : BigDecimal.ZERO);
        heldSale.setItemCount(billItems.size());
        heldSale.setTotalAmount(calculateCurrentNetTotal());
        heldSale.setNotes(buildHeldSaleNotes());
        heldSale.setCreatedBy(SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0);
        heldSale.setHeldAt(LocalDateTime.now());
        heldSale.setItems(cloneSaleItems(billItems));
        return heldSale;
    }

    private HeldSale showHeldBillPicker(List<HeldSale> heldSales) {
        Dialog<HeldSale> dialog = new Dialog<>();
        dialog.setTitle("Resume Held Bill");
        dialog.setHeaderText("Select a held bill to resume");
        dialog.getDialogPane().getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
        dialog.getDialogPane().setId("heldBillsDialog");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        TableView<HeldSale> table = new TableView<>(FXCollections.observableArrayList(heldSales));
        table.setId("heldBillsTable");
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
        table.setPrefHeight(320);

        TableColumn<HeldSale, String> holdNoCol = new TableColumn<>("Hold No");
        holdNoCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getHoldNo()));

        TableColumn<HeldSale, String> customerCol = new TableColumn<>("Customer");
        customerCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getCustomerName() != null ? cell.getValue().getCustomerName() : "Walk-in"));

        TableColumn<HeldSale, String> totalCol = new TableColumn<>("Amount");
        totalCol.setCellValueFactory(cell -> new SimpleStringProperty(
                String.format("Rs. %,.2f", cell.getValue().getTotalAmount() != null ? cell.getValue().getTotalAmount()
                        : BigDecimal.ZERO)));

        TableColumn<HeldSale, String> heldAtCol = new TableColumn<>("Held At");
        heldAtCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getHeldAt() != null
                        ? cell.getValue().getHeldAt().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))
                        : "-"));

        table.getColumns().addAll(holdNoCol, customerCol, totalCol, heldAtCol);
        if (!heldSales.isEmpty()) {
            table.getSelectionModel().selectFirst();
        }
        table.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && table.getSelectionModel().getSelectedItem() != null) {
                dialog.setResult(table.getSelectionModel().getSelectedItem());
                dialog.close();
            }
        });

        VBox content = new VBox(12);
        content.getChildren().addAll(
                new Label("Held bills remain outside stock and payment posting until resumed and saved."),
                table);
        dialog.getDialogPane().setContent(content);

        Button okButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        okButton.setId("resumeHeldBillConfirmBtn");
        okButton.setText("Resume Selected");
        okButton.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());

        dialog.setResultConverter(
                buttonType -> buttonType == ButtonType.OK ? table.getSelectionModel().getSelectedItem() : null);
        return dialog.showAndWait().orElse(null);
    }

    private void applyHeldSale(HeldSale heldSale) {
        applyHeldSale(new HeldSaleResumeContext(heldSale, null, null));
    }

    private void applyHeldSale(HeldSaleResumeContext context) {
        HeldSale heldSale = context.heldSale;
        resetBillState();
        
        // Restore transient fields (rackName, netContent) that are not stored in held_sale_item table
        List<SaleItem> clonedItems = cloneSaleItems(heldSale.getItems());
        for (SaleItem item : clonedItems) {
            if (item.getItemId() > 0) {
                try {
                    Item master = itemDAO.getItemById(item.getItemId());
                    if (master != null) {
                        item.setRackName(master.getRackName());
                        item.setNetContent(master.getPackingDisplay());
                    }
                } catch (Exception e) { /* ignore */ }
            }
        }
        
        billItems.setAll(clonedItems);
        rememberAdvanceOrderReference(heldSale.getNotes());
        BigDecimal assistantBasketDiscount = extractAssistantBasketDiscount(heldSale.getNotes());
        if (cashDiscountField != null) {
            cashDiscountField.setText(assistantBasketDiscount.signum() > 0
                    ? assistantBasketDiscount.setScale(2, RoundingMode.HALF_UP).toPlainString() : "0");
        }

        if (heldSale.getCustomerId() > 0) {
            Customer customer = context.customer;
            if (customer == null) {
                customer = new Customer();
                customer.setId(0);
                customer.setName(heldSale.getCustomerName() != null ? heldSale.getCustomerName()
                        : "Customer #" + heldSale.getCustomerId());
                customer.setPhone(heldSale.getCustomerPhone());
            }
            setSelectedCustomer(customer);
        } else if (heldSale.getCustomerName() != null && !heldSale.getCustomerName().isBlank()) {
            Customer walkInWithDetails = new Customer();
            walkInWithDetails.setId(0);
            walkInWithDetails.setName(heldSale.getCustomerName());
            walkInWithDetails.setPhone(heldSale.getCustomerPhone());
            setSelectedCustomer(walkInWithDetails);
        }

        if (doctorNameField != null) {
            doctorNameField.setText(heldSale.getDoctorName() != null ? heldSale.getDoctorName() : "");
        }

        restoreHeldPayments(heldSale);
        restoreHeldCredit(heldSale, context.creditNote);
        updateTotals();

        if (searchField != null) {
            searchField.requestFocus();
        }
    }

    private BigDecimal extractAssistantBasketDiscount(String notes) {
        if (notes == null || notes.isBlank()) return BigDecimal.ZERO;
        String marker = "|BASKET_DISCOUNT:";
        int start = notes.indexOf(marker);
        if (start < 0) return BigDecimal.ZERO;
        String value = notes.substring(start + marker.length()).split("\\|", 2)[0].trim();
        try {
            return new BigDecimal(value).max(BigDecimal.ZERO);
        } catch (NumberFormatException ignored) {
            return BigDecimal.ZERO;
        }
    }

    private void restoreHeldCredit(HeldSale heldSale) {
        restoreHeldCredit(heldSale, null);
    }

    private void restoreHeldCredit(HeldSale heldSale, SaleReturn note) {
        clearAppliedCreditNote();

        if (heldSale.getAppliedCreditNoteNo() == null || heldSale.getAppliedCreditNoteNo().isBlank()) {
            return;
        }

        if (creditNoteField != null) {
            creditNoteField.setText(heldSale.getAppliedCreditNoteNo());
        }

        if (note == null) {
            showAlert("Held bill resumed, but credit note " + heldSale.getAppliedCreditNoteNo()
                    + " is no longer redeemable.", Alert.AlertType.WARNING);
            return;
        }

        appliedCreditNote = note;
        BigDecimal requestedCredit = heldSale.getAppliedCreditAmount() != null ? heldSale.getAppliedCreditAmount()
                : BigDecimal.ZERO;
        appliedCreditAmountVal = requestedCredit.min(note.getRedeemableAmount()).min(calculateCurrentNetTotal());
        if (appliedCreditAmountVal.compareTo(BigDecimal.ZERO) > 0 && creditBox != null) {
            creditBox.setVisible(true);
            creditBox.setManaged(true);
        }
    }

    private List<SaleItem> cloneSaleItems(List<SaleItem> items) {
        List<SaleItem> clones = new ArrayList<>();
        if (items == null) {
            return clones;
        }
        for (SaleItem item : items) {
            clones.add(cloneSaleItem(item));
        }
        return clones;
    }

    private List<SalePayment> cloneSalePayments(List<SalePayment> payments) {
        List<SalePayment> clones = new ArrayList<>();
        if (payments == null) {
            return clones;
        }
        for (SalePayment payment : payments) {
            if (payment == null) {
                continue;
            }
            clones.add(new SalePayment(
                    payment.getPaymentMode(),
                    payment.getAmount(),
                    payment.getTransactionId(),
                    payment.getTerminalId(),
                    payment.getPaymentResponse()));
        }
        return clones;
    }

    private SaleItem cloneSaleItem(SaleItem item) {
        SaleItem clone = new SaleItem();
        clone.setId(item.getId());
        clone.setSalesId(item.getSalesId());
        clone.setItemId(item.getItemId());
        clone.setBarcode(item.getBarcode());
        clone.setBatchId(item.getBatchId());
        clone.setItemName(item.getItemName());
        clone.setGenericName(item.getGenericName());
        clone.setRackName(item.getRackName());
        clone.setNetContent(item.getNetContent());
        clone.setManufacturerName(item.getManufacturerName());
        clone.setVendorName(item.getVendorName());
        clone.setBatchNo(item.getBatchNo());
        clone.setHsnCode(item.getHsnCode());
        clone.setExpiryDate(item.getExpiryDate());
        clone.setQuantity(item.getQuantity());
        clone.setLooseQuantity(item.getLooseQuantity());
        clone.setFreeQuantity(item.getFreeQuantity());
        clone.setUnitRatio(item.getUnitRatio());
        clone.setMrp(item.getMrp());
        clone.setItemPrice(item.getItemPrice());
        clone.setDiscountPercent(item.getDiscountPercent());
        clone.setSchemeDiscountPercent(item.getSchemeDiscountPercent());
        clone.setFlatDiscount(item.getFlatDiscount());
        clone.setDiscountAmount(item.getDiscountAmount());
        clone.setPromotionOfferId(item.getPromotionOfferId());
        clone.setPromotionName(item.getPromotionName());
        clone.setPromotionDiscountAmount(item.getPromotionDiscountAmount());
        clone.setTaxableValue(item.getTaxableValue());
        clone.setTaxPercent(item.getTaxPercent());
        clone.setGstSupplyCategory(item.getGstSupplyCategory());
        clone.setCgstAmount(item.getCgstAmount());
        clone.setSgstAmount(item.getSgstAmount());
        clone.setIgstAmount(item.getIgstAmount());
        clone.setInterstate(item.isInterstate());
        clone.setTaxAmount(item.getTaxAmount());
        clone.setCessPercent(item.getCessPercent());
        clone.setCessAmount(item.getCessAmount());
        clone.setNetAmount(item.getNetAmount());
        clone.setPurchaseRate(item.getPurchaseRate());
        clone.setAvailableQuantity(item.getAvailableQuantity());
        clone.setPrescriptionRequired(item.isPrescriptionRequired());
        clone.setDrugScheduleName(item.getDrugScheduleName());
        return clone;
    }

    private void clearAppliedCreditNote() {
        appliedCreditNote = null;
        appliedCreditAmountVal = BigDecimal.ZERO;
        if (creditBox != null) {
            creditBox.setVisible(false);
            creditBox.setManaged(false);
        }
        if (creditNoteField != null) {
            creditNoteField.clear();
        }
        updateTotals();
    }

    private BigDecimal calculateCurrentNetTotal() {
        BigDecimal grossTotal = billItems.stream()
                .map(item -> item.getNetAmount() != null ? item.getNetAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal appliedCredit = appliedCreditAmountVal != null ? appliedCreditAmountVal : BigDecimal.ZERO;
        BigDecimal appliedLoyalty = appliedLoyaltyAmountVal != null ? appliedLoyaltyAmountVal : BigDecimal.ZERO;
        return computeInvoiceNetAmount(grossTotal, appliedCredit, appliedLoyalty);
    }

    static BigDecimal computeInvoiceNetAmount(BigDecimal grossTotal, BigDecimal appliedCredit,
            BigDecimal appliedLoyalty) {
        BigDecimal rawNet = SalePaymentUtil.zero(grossTotal)
                .subtract(SalePaymentUtil.zero(appliedCredit))
                .subtract(SalePaymentUtil.zero(appliedLoyalty))
                .max(BigDecimal.ZERO);
        return rawNet.setScale(2, RoundingMode.HALF_UP);
    }

    private void restorePaymentMode(String mode) {
        configuredPayments.clear();
        if (cashReceivedField != null) {
            cashReceivedField.clear();
        }
        lastSuggestedCashReceived = null;
        paymentMode = mode != null && !mode.isBlank() ? mode : "Cash";
        syncPaymentToggleSelection();
        refreshPaymentSummary();
    }

    private void restoreHeldPayments(HeldSale heldSale) {
        configuredPayments = cloneSalePayments(SalePaymentUtil.normalize(heldSale.getPayments()));
        paymentMode = SalePaymentUtil.summaryMode(configuredPayments, heldSale.getPaymentMode());
        syncPaymentToggleSelection();
        refreshPaymentSummary();
    }

    private void syncPaymentToggleSelection() {
        if ("Split".equalsIgnoreCase(paymentMode)) {
            if (paymentGroup != null) {
                paymentGroup.selectToggle(null);
            } else {
                if (cashBtn != null)
                    cashBtn.setSelected(false);
                if (cardBtn != null)
                    cardBtn.setSelected(false);
                if (upiBtn != null)
                    upiBtn.setSelected(false);
                if (creditBtn != null)
                    creditBtn.setSelected(false);
            }
            return;
        }
        if (cashBtn != null) {
            cashBtn.setSelected("Cash".equalsIgnoreCase(paymentMode));
        }
        if (cardBtn != null) {
            cardBtn.setSelected("Card".equalsIgnoreCase(paymentMode));
        }
        if (upiBtn != null) {
            upiBtn.setSelected("UPI".equalsIgnoreCase(paymentMode));
        }
        if (creditBtn != null) {
            creditBtn.setSelected("Credit".equalsIgnoreCase(paymentMode));
        }
    }

    private void refreshPaymentSummary() {
        if (paymentSummaryLabel == null) {
            return;
        }
        BigDecimal currentTotal = calculateCurrentNetTotal();
        String appliedCreditSummary = appliedCreditAmountVal != null
                && appliedCreditAmountVal.compareTo(BigDecimal.ZERO) > 0
                ? "Credit Note Rs. " + String.format("%,.2f", appliedCreditAmountVal)
                : "";
        if (!configuredPayments.isEmpty()) {
            BigDecimal configuredTotal = SalePaymentUtil.total(configuredPayments);
            String suffix = configuredTotal.compareTo(currentTotal) == 0
                    ? ""
                    : String.format(" | Reconfigure for Rs. %,.2f", currentTotal);
            String tenderSummary = SalePaymentUtil.summarize(configuredPayments, paymentMode);
            paymentSummaryLabel.setText(appliedCreditSummary.isBlank()
                    ? tenderSummary + suffix
                    : appliedCreditSummary + " + " + tenderSummary + suffix);
        } else if (currentTotal.compareTo(BigDecimal.ZERO) > 0) {
            String tenderSummary = SalePaymentUtil.summarize(buildActivePayments(currentTotal), paymentMode);
            paymentSummaryLabel.setText(appliedCreditSummary.isBlank()
                    ? tenderSummary
                    : appliedCreditSummary + " + " + tenderSummary);
        } else if (!appliedCreditSummary.isBlank()) {
            paymentSummaryLabel.setText(appliedCreditSummary);
        } else {
            paymentSummaryLabel.setText("Select payment mode");
        }
        if (splitPaymentBtn != null) {
            splitPaymentBtn.setText(configuredPayments.isEmpty() ? "SPLIT TENDER" : "EDIT SPLIT");
        }
        updateCashChangeDisplay();
    }

    private void updateCashChangeDisplay() {
        if (cashReceivedField == null || cashTenderBox == null) {
            return;
        }
        BigDecimal currentTotal = calculateCurrentNetTotal();
        List<SalePayment> activePayments = buildActivePayments(currentTotal);
        BigDecimal cashDue = SalePaymentUtil.amountForMode(activePayments, "Cash")
                .setScale(2, RoundingMode.HALF_UP);
        boolean hasCash = cashDue.compareTo(BigDecimal.ZERO) > 0;
        cashTenderBox.setVisible(hasCash);
        cashTenderBox.setManaged(hasCash);
        if (!hasCash) {
            cashReceivedField.clear();
            lastSuggestedCashReceived = null;
            if (changeDueLabel != null) {
                changeDueLabel.setText("Change due: Rs. 0.00");
            }
            return;
        }

        BigDecimal currentReceived = parseSafeBigDecimal(cashReceivedField.getText());
        if (cashReceivedField.getText() == null || cashReceivedField.getText().isBlank()
                || (lastSuggestedCashReceived != null && currentReceived.compareTo(lastSuggestedCashReceived) == 0)) {
            String suggested = cashDue.setScale(2, RoundingMode.HALF_UP).toPlainString();
            if (!suggested.equals(cashReceivedField.getText())) {
                cashReceivedField.setText(suggested);
            }
            currentReceived = cashDue;
            lastSuggestedCashReceived = cashDue;
        } else {
            lastSuggestedCashReceived = null;
        }

        BigDecimal change = currentReceived.subtract(cashDue);
        if (change.compareTo(BigDecimal.ZERO) >= 0) {
            changeDueLabel.setText(String.format("Change due: Rs. %,.2f", change));
            changeDueLabel.setStyle("-fx-font-weight: 800; -fx-text-fill: -t-success;");
        } else {
            changeDueLabel.setText(String.format("Short by: Rs. %,.2f", change.abs()));
            changeDueLabel.setStyle("-fx-font-weight: 800; -fx-text-fill: -t-danger;");
        }
    }

    private void checkRegulatoryWarnings(Item item, boolean isRemote) {
        if (isRemote) {
            return;
        }
        if (!FeatureFlags.isPharmacy() || item == null || !item.isPrescriptionRequired()) {
            return;
        }

        String schedule = item.getDrugScheduleName() != null ? item.getDrugScheduleName() : "Rx";
        Map<String, String> warnings = scheduleDAO.getScheduleWarnings();
        String warningMsg = warnings.getOrDefault(schedule,
                "This is a prescription-only medicine. Please verify the doctor's prescription before dispensing.");

        boolean isScheduleX = "X".equalsIgnoreCase(schedule);

        if (isScheduleX && doctorNameField != null && doctorNameField.getText().trim().isEmpty()) {
            if (!isRemote) {
                showAlert("🛑 Schedule X Enforcement: Doctor details are MANDATORY for this medicine.",
                        Alert.AlertType.ERROR);
                doctorNameField.requestFocus();
            }
            // For remote, the mobile app will enforce it during checkout.
        }

        if (!regulatoryWarningShownForCurrentBill) {
            Alert alert = new Alert(isScheduleX ? Alert.AlertType.WARNING : Alert.AlertType.INFORMATION);
            alert.setTitle(isScheduleX ? "CRITICAL REGULATORY WARNING - SCHEDULE X" : "Regulatory Warning - Schedule " + schedule);
            alert.setHeaderText((isScheduleX ? "Narcotic / Psychotropic Substance: " : "Prescription Required: ") + item.getName());
            alert.setContentText(warningMsg + (isScheduleX ? "\n\nDISPENSING WITHOUT VALID RX AND SIGNATURE IS A CRIMINAL OFFENSE." : ""));
            
            if (isRemote) {
                com.saitech.pos.service.ScannerWebSocketServer ws =
                    com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
                if (ws != null) {
                    ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                        "REGULATORY_WARNING", m -> {
                            m.put("schedule", schedule);
                            m.put("title", alert.getTitle());
                            m.put("itemName", item.getName());
                            m.put("message", alert.getContentText());
                            m.put("requiresDoctor", isScheduleX);
                        }));
                }
            } else {
                if (isScheduleX) {
                    alert.showAndWait();
                } else {
                    alert.show();
                }
            }
            
            regulatoryWarningShownForCurrentBill = true;
        }
    }

    private void handleDismissWarning(com.saitech.pos.event.DismissWarningEvent event) {
        if (activeRegulatoryAlert != null && activeRegulatoryAlert.isShowing()) {
            activeRegulatoryAlert.setResult(javafx.scene.control.ButtonType.OK);
            activeRegulatoryAlert.close();
            activeRegulatoryAlert = null;
        }
    }

    // ── Back-Dated Billing Helpers ────────────────────────────────────────

    private void initializeBillingDatePicker() {
        if (billingDatePicker == null) return;
        billingDatePicker.setValue(LocalDate.now());
        boolean canBackdate = SessionManager.isSeniorStaff();
        billingDatePicker.setDisable(!canBackdate);
        billingDatePicker.setEditable(false);
        billingDatePicker.setDayCellFactory(picker -> new DateCell() {
            @Override
            public void updateItem(LocalDate date, boolean empty) {
                super.updateItem(date, empty);
                if (empty || date == null) return;
                if (date.isAfter(LocalDate.now())) {
                    setDisable(true);
                    setStyle("-fx-background-color: #f1f5f9; -fx-text-fill: #94a3b8;");
                }
            }
        });
        billingDatePicker.valueProperty().addListener((obs, oldVal, newVal) -> {
            updateBackdatedBadge(newVal);
            if (billItems != null && !billItems.isEmpty()) {
                updateTotals();
                if (billTable != null) billTable.refresh();
            }
        });
        updateBackdatedBadge(billingDatePicker.getValue());
    }

    private void updateBackdatedBadge(LocalDate selectedDate) {
        if (backdatedBadgeLabel == null) return;
        boolean backdated = selectedDate != null && selectedDate.isBefore(LocalDate.now());
        backdatedBadgeLabel.setVisible(backdated);
        backdatedBadgeLabel.setManaged(backdated);
    }

    private LocalDate getSelectedBillingDate() {
        return (billingDatePicker != null && billingDatePicker.getValue() != null)
                ? billingDatePicker.getValue()
                : LocalDate.now();
    }

    /**
     * Resolves the billing timestamp for a selected {@link LocalDate}.
     * Rejects future dates and preserves current wall-clock time on the selected date.
     */
    static LocalDateTime resolveBillingDateTime(LocalDate selectedDate) {
        LocalDate today = LocalDate.now();
        if (selectedDate == null || selectedDate.equals(today)) {
            return LocalDateTime.now();
        }
        if (selectedDate.isAfter(today)) {
            throw new IllegalArgumentException("Future billing dates are not allowed: " + selectedDate);
        }
        return LocalDateTime.of(selectedDate, java.time.LocalTime.now());
    }

    private boolean validateBillingDateForCheckout() {
        LocalDate selectedDate = getSelectedBillingDate();
        LocalDate today = LocalDate.now();
        if (selectedDate.isAfter(today)) {
            showAlert("Future billing date is not allowed. Please select today or an earlier open date.",
                    Alert.AlertType.WARNING);
            return false;
        }
        if (selectedDate.isBefore(today)) {
            if (!SessionManager.isSeniorStaff()) {
                showAlert("Only Admin or Manager users are permitted to create back-dated bills.",
                        Alert.AlertType.WARNING);
                return false;
            }
            if (dayClosureDAO.isDateClosed(selectedDate)) {
                showAlert("Cannot bill on " + selectedDate + ": Day Closure is already CLOSED for this date.",
                        Alert.AlertType.WARNING);
                return false;
            }
            if (new com.saitech.pos.dao.GstFilingPeriodDAO().isPeriodLocked(selectedDate)) {
                showAlert("Cannot bill on " + selectedDate + ": GST Filing Period for this month is already locked.",
                        Alert.AlertType.WARNING);
                return false;
            }
            if (new com.saitech.pos.dao.YearEndDAO().isYearClosed(selectedDate)) {
                showAlert("Cannot bill on " + selectedDate + ": Financial Year for this date is closed.",
                        Alert.AlertType.WARNING);
                return false;
            }
            boolean confirmed = AlertUtil.showConfirm(
                    "Confirm Back-Dated Bill",
                    "Back-Dated Billing (" + selectedDate + ")",
                    "You are about to generate a tax invoice dated " + selectedDate + " (instead of today " + today + ").\nContinue?");
            if (!confirmed) {
                return false;
            }
        }
        return true;
    }

    private void resetBillState() {
        billItems.clear();
        activeAppliedPromotionsSummary = "";
        activePromoSavingsTotal = BigDecimal.ZERO;
        updatePromoBanner(null);
        if (billingDatePicker != null) {
            billingDatePicker.setValue(LocalDate.now());
            updateBackdatedBadge(LocalDate.now());
        }
        if (doctorNameField != null) {
            doctorNameField.clear();
        }
        if (creditNoteField != null) {
            creditNoteField.clear();
        }
        if (cashDiscountField != null) {
            // Cash discount is part of the current bill state and must not
            // leak into the next bill after Cancel/New Bill.
            cashDiscountField.clear();
        }
        selectedCustomer = null;
        updatePricingModeHeader();
        // Reset wholesale mode on mobile when customer is cleared
        {
            com.saitech.pos.service.ScannerWebSocketServer ws =
                    com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
            if (ws != null && ws.getConnectedDeviceCount() > 0) {
                ws.broadcastCustomerSelected(0, "Walk-in", "", false);
            }
        }

        appliedCreditNote = null;
        appliedCreditAmountVal = BigDecimal.ZERO;
        configuredPayments.clear();
        activeAdvanceOrderId = null;
        activeAdvanceOrderNo = null;
        activeAdvanceAmountPaid = BigDecimal.ZERO;
        loadedQuotationId = null;
        loadedQuotationNo = null;
        regulatoryWarningShownForCurrentBill = false;
        if (freeQtyCol != null) {
            freeQtyCol.setVisible(false);
        }

        // Reset Transport Details (Phase 2)
        transporterId = null;
        transporterName = null;
        vehicleNo = null;
        transportDistance = null;
        ewayBillNo = null;
        if (customerInfoBox != null) {
            customerInfoBox.setVisible(false);
            customerInfoBox.setManaged(false);
        }
        if (walkInBox != null) {
            walkInBox.setVisible(true);
            walkInBox.setManaged(true);
        }
        if (creditBox != null) {
            creditBox.setVisible(false);
            creditBox.setManaged(false);
        }
        if (customerNameLabel != null) {
            customerNameLabel.setText("Customer Not Selected");
        }
        if (customerPhoneLabel != null) {
            customerPhoneLabel.setText("Select customer before saving");
        }
        if (customerLocationLabel != null) {
            customerLocationLabel.setText("Registered patient / customer is required");
        }
        if (customerOutstandingLabel != null) {
            customerOutstandingLabel.setVisible(false);
        }
        restorePaymentMode("Cash");
        broadcastCartState();
    }

    private void autoResumePendingHeldSale() {
        activeAssistantRequestId = PosWorkflowContext.consumeAssistantRequest();
        Integer pendingHeldSaleId = PosWorkflowContext.consumePendingHeldSaleId();
        if (pendingHeldSaleId != null && pendingHeldSaleId > 0) {
            resumeHeldBill(pendingHeldSaleId);
        }
    }

    private String buildHeldSaleNotes() {
        if (activeAdvanceOrderId != null && activeAdvanceOrderId > 0
                && activeAdvanceOrderNo != null && !activeAdvanceOrderNo.isBlank()) {
            return AdvanceOrderWorkflowUtil.formatHoldNotes(activeAdvanceOrderId, activeAdvanceOrderNo);
        }
        if (activeAdvanceOrderNo != null && !activeAdvanceOrderNo.isBlank()) {
            return "Advance Order: " + activeAdvanceOrderNo;
        }
        return "Held from POS terminal";
    }

    private void rememberAdvanceOrderReference(String notes) {
        AdvanceOrderWorkflowUtil.AdvanceOrderReference reference = AdvanceOrderWorkflowUtil.extractReference(notes);
        activeAdvanceOrderId = reference.orderId();
        activeAdvanceOrderNo = reference.orderNo();
        if (activeAdvanceOrderId != null && activeAdvanceOrderId > 0) {
            activeAdvanceAmountPaid = advanceOrderDAO.getPaidAmountById(activeAdvanceOrderId);
        } else {
            activeAdvanceAmountPaid = BigDecimal.ZERO;
        }
    }

    private String finalizeAdvanceOrderConversion(Integer orderId, String orderNo, int invoiceId) {
        if (invoiceId <= 0) {
            return null;
        }
        boolean hasOrderId = orderId != null && orderId > 0;
        boolean hasOrderNo = orderNo != null && !orderNo.isBlank();
        if (!hasOrderId && !hasOrderNo) {
            return null;
        }
        boolean converted = advanceOrderDAO.markConvertedByReference(orderId, orderNo, invoiceId);
        if (converted) {
            return null;
        }
        return "Bill saved, but the linked advance order could not be marked as converted automatically. Verify it in Advance Orders.";
    }

    @FXML
    private void newBill() {
        resetBillState();
        updateTotals();
        rearmBarcodeScanner(false);
    }

    @FXML
    private void cancelBill() {
        BigDecimal cashDiscount = parseSafeBigDecimal(
                cashDiscountField != null ? cashDiscountField.getText() : "0");
        boolean hasBillState = !billItems.isEmpty()
                || cashDiscount.signum() != 0
                || selectedCustomer != null
                || (creditNoteField != null && !creditNoteField.getText().trim().isEmpty())
                || !configuredPayments.isEmpty()
                || activeAdvanceOrderId != null
                || activeAdvanceOrderNo != null;
        if (hasBillState) {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("Cancel Bill");
            alert.setHeaderText(null);
            alert.setContentText("Are you sure you want to cancel this bill?");
            Optional<ButtonType> result = alert.showAndWait();
            if (result.isPresent() && result.get() == ButtonType.OK) {
                newBill();
            }
        }
    }

    @FXML
    private void addItemManually() {
        showItemSearchDialog();
    }

    private void showItemSearchDialog() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/item_search.fxml"));
            DialogPane dialogPane = loader.load();
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle("Search Items");
            dialog.setDialogPane(dialogPane);
            ItemSearchController controller = loader.getController();
            Optional<ButtonType> result = dialog.showAndWait();
            if (result.isPresent() && result.get() == ButtonType.OK) {
                Item selectedItem = controller.getSelectedItem();
                if (selectedItem != null) {
                    List<ItemBatch> batches = itemDAO.getBatchesForSale(selectedItem.getId(), activeAdvanceOrderId);
                    List<ItemBatch> sellableBatches = filterSellableBatches(batches, LocalDate.now());
                    if (sellableBatches.isEmpty()) {
                        handleNoSellableBatches(selectedItem, false);
                    } else if (sellableBatches.size() > 1) {
                        showBatchSelectionDialog(selectedItem, sellableBatches);
                    } else {
                        addItemToBill(selectedItem, sellableBatches.get(0), null);
                    }
                }
            }
        } catch (IOException e) {
            logger.error("Error opening item search dialog", e);
            showAlert("Error opening item search", Alert.AlertType.ERROR);
        }
    }
    
    private void handleNoSellableBatches(Item item, boolean isBarcodeScanner) {
        List<ItemBatch> allBatches = itemDAO.getBatchesForItem(item.getId());
        List<ItemBatch> physicalSellable = filterSellableBatches(allBatches, LocalDate.now());
        
        if (!physicalSellable.isEmpty()) {
            com.saitech.pos.dao.UnblockResult result = advanceOrderDAO.findBlockingOrder(item.getId());
            if (result != null && result.success) {
                Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
                alert.setTitle("Stock Blocked by Advance Order");
                alert.setHeaderText("Qty already blocked in advance order");
                alert.setContentText(String.format(
                        "The stock for '%s' is blocked by Advance Order #%s (Customer: %s).\n\n" +
                        "No payment has been made on this order yet.\n\n" +
                        "Would you like to unblock this stock (which will mark the advance order item as out-of-stock and create a shortage ticket) and proceed with this POS sale?",
                        item.getName(), result.orderNo, result.customerName));
                        
                Optional<ButtonType> opt = alert.showAndWait();
                if (opt.isPresent() && opt.get() == ButtonType.OK) {
                    if (advanceOrderDAO.unblockOrder(item.getId(), result.aoId, result.aoiId, result.unblockedQty)) {
                        List<ItemBatch> newBatches = itemDAO.getBatchesForSale(item.getId(), activeAdvanceOrderId);
                        List<ItemBatch> newSellable = filterSellableBatches(newBatches, LocalDate.now());
                        if (!newSellable.isEmpty()) {
                            if (newSellable.size() == 1) {
                                addItemToBill(item, newSellable.get(0), null);
                            } else {
                                showBatchSelectionDialog(item, newSellable);
                            }
                        } else {
                            showAlert("Could not resolve stock after unblocking.", Alert.AlertType.ERROR);
                        }
                    } else {
                        showAlert("Failed to unblock order in database.", Alert.AlertType.ERROR);
                    }
                }
                if (isBarcodeScanner) rearmBarcodeScanner(true);
                return;
            } else {
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Stock Blocked");
                alert.setHeaderText("Stock is completely blocked by paid Advance Orders.");
                alert.setContentText("You cannot sell this item unless you fulfill or cancel the advance order.");
                alert.showAndWait();
                if (isBarcodeScanner) rearmBarcodeScanner(true);
                return;
            }
        }
        
        if (allBatches.isEmpty() || physicalSellable.isEmpty()) {
            showStockOutAlert(item);
        } else {
            showExpiredBatchUnavailableAlert(item);
        }
        if (isBarcodeScanner) rearmBarcodeScanner(true);
    }

    private void showStockOutAlert(Item item) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Stock Out");
        alert.setHeaderText("No stock available for: " + item.getName());
        alert.setContentText("Would you like to record this as a shortage?");

        ButtonType recordButton = new ButtonType("Record Shortage");
        ButtonType cancelButton = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);

        alert.getButtonTypes().setAll(recordButton, cancelButton);

        alert.showAndWait().ifPresent(type -> {
            if (type == recordButton) {
                recordShortage(item);
            }
        });
    }

    private void showExpiredBatchUnavailableAlert(Item item) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Expired Stock");
        alert.setHeaderText("Only expired stock is available for: " + item.getName());
        alert.setContentText(
                "Expired batches cannot be billed from POS. Process them through the expiry workflow first.");
        alert.showAndWait();
    }

    private void recordShortage(Item item) {
        TextInputDialog dialog = new TextInputDialog("1");
        dialog.setTitle("Record Shortage");
        dialog.setHeaderText("Item: " + item.getName());
        dialog.setContentText("Enter requested quantity:");

        dialog.showAndWait().ifPresent(qtyStr -> {
            try {
                int qty = Integer.parseInt(qtyStr);
                if (qty > 0) {
                    shortageDAO.addToShortage(item.getId(), qty);
                    showAlert("Shortage recorded successfully.", Alert.AlertType.INFORMATION);
                }
            } catch (NumberFormatException e) {
                showAlert("Invalid quantity.", Alert.AlertType.ERROR);
            }
        });
    }

    private void showAlert(String message, Alert.AlertType type) {
        Alert alert = new Alert(type);
        alert.setTitle(type == Alert.AlertType.ERROR ? "Error" : "Information");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void rearmBarcodeScanner(boolean clearSearchText) {
        Platform.runLater(() -> {
            if (searchField == null) {
                return;
            }
            if (clearSearchText) {
                searchField.clear();
            }
            searchField.requestFocus();
            searchField.positionCaret(searchField.getText().length());
        });
    }

    private TableCell<SaleItem, Integer> createIntegerEntryEditCell() {
        return new TableCell<>() {
            private final TextField editor = createInlineCellEditor(Pos.CENTER);

            {
                setPadding(new Insets(1, 2, 1, 2));
                editor.prefWidthProperty().bind(widthProperty().subtract(4));
                editor.setOnAction(event -> commitEditorValue());
                editor.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
                    if (!isFocused && isEditing()) {
                        commitEditorValue();
                    }
                });
                editor.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                    if (event.getCode() == KeyCode.ESCAPE) {
                        cancelEdit();
                        event.consume();
                    }
                });
            }

            @Override
            public void startEdit() {
                if (isEmpty()) {
                    return;
                }
                super.startEdit();
                editor.setText(getItem() != null ? String.valueOf(getItem()) : "0");
                setText(null);
                setGraphic(editor);
                setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                Platform.runLater(() -> {
                    editor.requestFocus();
                    editor.positionCaret(editor.getText() != null ? editor.getText().length() : 0);
                    editor.deselect();
                });
            }

            @Override
            public void cancelEdit() {
                super.cancelEdit();
                setGraphic(null);
                setText(getItem() != null ? String.valueOf(getItem()) : "0");
                setContentDisplay(ContentDisplay.TEXT_ONLY);
            }

            @Override
            protected void updateItem(Integer item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                    setGraphic(null);
                } else if (isEditing()) {
                    editor.setText(item != null ? String.valueOf(item) : "0");
                    setText(null);
                    setGraphic(editor);
                    setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                } else {
                    setText(item != null ? String.valueOf(item) : "0");
                    setGraphic(null);
                    setContentDisplay(ContentDisplay.TEXT_ONLY);
                }
            }

            private void commitEditorValue() {
                try {
                    Integer value = new IntegerStringConverter()
                            .fromString(editor.getText() != null ? editor.getText().trim() : "0");
                    commitEdit(value != null ? value : 0);
                } catch (Exception e) {
                    cancelEdit();
                }
            }
        };
    }

    private TableCell<SaleItem, BigDecimal> createDiscountEntryEditCell() {
        return new TableCell<>() {
            private final TextField editor = createInlineCellEditor(Pos.CENTER_RIGHT);

            {
                setPadding(new Insets(1, 2, 1, 2));
                editor.prefWidthProperty().bind(widthProperty().subtract(4));
                editor.setOnAction(event -> commitEditorValue());
                editor.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
                    if (!isFocused && isEditing()) {
                        commitEditorValue();
                    }
                });
                editor.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                    if (event.getCode() == KeyCode.ESCAPE) {
                        cancelEdit();
                        event.consume();
                    }
                });
            }

            @Override
            public void startEdit() {
                if (isEmpty()) {
                    return;
                }
                super.startEdit();
                editor.setText(formatDiscountValue(getItem()));
                setText(null);
                setGraphic(editor);
                setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                Platform.runLater(() -> {
                    editor.requestFocus();
                    editor.positionCaret(editor.getText() != null ? editor.getText().length() : 0);
                    editor.deselect();
                });
            }

            @Override
            public void cancelEdit() {
                super.cancelEdit();
                setGraphic(null);
                setText(formatDiscountValue(getItem()));
                setContentDisplay(ContentDisplay.TEXT_ONLY);
            }

            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                    setGraphic(null);
                } else if (isEditing()) {
                    editor.setText(formatDiscountValue(item));
                    setText(null);
                    setGraphic(editor);
                    setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
                } else {
                    setText(formatDiscountValue(item));
                    setGraphic(null);
                    setContentDisplay(ContentDisplay.TEXT_ONLY);
                }
            }

            private void commitEditorValue() {
                try {
                    String rawText = editor.getText() != null ? editor.getText().trim() : "";
                    BigDecimal value = rawText.isEmpty() ? BigDecimal.ZERO : new BigDecimal(rawText);
                    commitEdit(value);
                } catch (Exception e) {
                    cancelEdit();
                }
            }
        };
    }

    private TextField createInlineCellEditor(Pos alignment) {
        TextField editor = new TextField();
        editor.getStyleClass().add("table-inline-editor");
        editor.setAlignment(alignment);
        editor.setPrefColumnCount(4);
        editor.setMinWidth(0);
        editor.setMaxWidth(Double.MAX_VALUE);
        return editor;
    }

    private String formatDiscountValue(BigDecimal value) {
        if (value == null || value.compareTo(BigDecimal.ZERO) == 0) {
            return "0";
        }
        return value.stripTrailingZeros().toPlainString();
    }

    private void focusBillCellForEditing(SaleItem item, TableColumn<SaleItem, ?> column) {
        if (item == null || column == null || billTable == null) {
            return;
        }
        Platform.runLater(() -> {
            int rowIndex = billItems.indexOf(item);
            if (rowIndex < 0) {
                return;
            }
            billTable.scrollTo(rowIndex);
            
            // Allow TableView refresh to complete UI layout
            javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(javafx.util.Duration.millis(50));
            pause.setOnFinished(e -> {
                billTable.getSelectionModel().clearSelection();
                billTable.getFocusModel().focus(rowIndex, column);
                billTable.edit(rowIndex, column);
                
                Platform.runLater(() -> {
                    Node editor = billTable.lookup(".text-field");
                    if (editor instanceof TextField textField) {
                        textField.requestFocus();
                        textField.positionCaret(textField.getText() != null ? textField.getText().length() : 0);
                        textField.deselect();
                    }
                });
            });
            pause.play();
        });
    }

    @FXML

    private BigDecimal parseSafeBigDecimal(String text) {
        if (text == null || text.trim().isEmpty())
            return BigDecimal.ZERO;
        try {
            return new BigDecimal(text.trim());
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    // =========================================================================
    // MOBILE SCANNER COMPANION — Remote Scan Handlers
    // =========================================================================

    /** FXML-injected fields for the scanner status pill in the POS header. */
    @FXML private javafx.scene.control.Label scannerStatusLabel;
    @FXML private javafx.scene.control.Label scannerStatusIcon;

    /**
     * Polls the scanner device count every 3 s and updates the header status pill.
     */
    private void setupScannerStatusRefresh() {
        javafx.animation.Timeline timeline = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.seconds(3),
                        e -> updateScannerStatusBar()));
        timeline.setCycleCount(javafx.animation.Animation.INDEFINITE);
        timeline.play();
        updateScannerStatusBar(); // immediate first update
    }

    private void updateScannerStatusBar() {
        long count = com.saitech.pos.service.ScannerManager.getInstance().getConnectedDeviceCount();
        if (scannerStatusLabel != null) {
            if (count == 0) {
                scannerStatusLabel.setText("No scanner");
                scannerStatusLabel.setStyle("-fx-text-fill: #9ca3af;");
                if (scannerStatusIcon != null) scannerStatusIcon.setStyle("-fx-opacity: 0.45;");
            } else {
                scannerStatusLabel.setText(count + " scanner" + (count == 1 ? "" : "s") + " live");
                scannerStatusLabel.setStyle("-fx-text-fill: #059669; -fx-font-weight: bold;");
                if (scannerStatusIcon != null) scannerStatusIcon.setStyle("-fx-opacity: 1.0;");
            }
        }
    }

    /** Opens the scanner pairing dialog (PIN + QR code). */
    @FXML
    private void openScannerPairingDialog() {
        try {
            javafx.fxml.FXMLLoader loader = new javafx.fxml.FXMLLoader(
                    getClass().getResource("/fxml/scanner_pairing_dialog.fxml"));
            loader.setClassLoader(getClass().getClassLoader());
            javafx.scene.Parent root = loader.load();
            javafx.stage.Stage dialog = new javafx.stage.Stage();
            dialog.setTitle("Mobile Scanner Pairing");
            dialog.initModality(javafx.stage.Modality.APPLICATION_MODAL);
            dialog.setScene(new javafx.scene.Scene(root));
            dialog.setResizable(false);
            ScannerPairingController ctrl = loader.getController();
            dialog.setOnHidden(e -> ctrl.cleanup());
            dialog.show();
        } catch (Exception e) {
            logger.error("Error opening scanner pairing dialog", e);
        }
    }

    /**
     * Handles a {@link com.saitech.pos.event.RemoteScanEvent} arriving from a paired phone.
     * Looks up the item in the DB off-thread, adds it to the cart on the UI thread,
     * and broadcasts the updated cart state back to all phones.
     */
    private void handleRemoteScan(com.saitech.pos.event.RemoteScanEvent event) {
        String barcode = event.barcode();
        Gs1BarcodeUtil.Parsed gs1 = Gs1BarcodeUtil.parse(barcode).orElse(null);
        int looseQty = Math.max(0, event.looseQuantity()); // loose units sent from mobile
        boolean isLooseMode = looseQty > 0;
        int qty = isLooseMode ? 0 : Math.max(1, event.quantity()); // 0 packs when loose mode
        logger.info("Remote scan: barcode={}, qty={}, looseQty={}, device={}", barcode, qty, looseQty, event.deviceId());

        AppExecutor.runTask(new Task<com.saitech.pos.model.VariantResolution>() {
            @Override
            protected com.saitech.pos.model.VariantResolution call() {
                // 1. Try variant barcode / SKU first if retail vertical or variantId provided
                if (event.variantId() != null && event.variantId() > 0) {
                    ItemVariant v = variantDAO.getVariantById(event.variantId());
                    if (v != null) {
                        Item it = itemDAO.getItemById(v.getItemId());
                        if (it != null) return new com.saitech.pos.model.VariantResolution(it, v);
                    }
                }
                com.saitech.pos.model.VariantResolution res = gs1 == null ? itemDAO.findVariantByBarcode(barcode) : null;
                if (res != null) {
                    return res;
                }

                // 2. Base item lookup
                String lookup = gs1 != null ? gs1.gtin() : barcode;
                Item item = itemDAO.findByBarcode(lookup);
                if (item == null && gs1 != null) {
                    item = itemDAO.findByBarcode(lookup.replaceFirst("^0+", ""));
                }
                if (item == null) {
                    return null;
                }
                if (com.saitech.pos.util.Capabilities.supportsVariants()) {
                    java.util.List<ItemVariant> variants = variantDAO.findByItemId(item.getId());
                    if (variants != null && !variants.isEmpty()) {
                        return new com.saitech.pos.model.VariantResolution(item, null, variants);
                    }
                }
                return new com.saitech.pos.model.VariantResolution(item, null);
            }

            @Override
            protected void succeeded() {
                com.saitech.pos.model.VariantResolution resolution = getValue();
                Item item = resolution != null ? resolution.getItem() : null;
                ItemVariant variant = resolution != null ? resolution.getVariant() : null;
                java.util.List<ItemVariant> availableVariants = resolution != null ? resolution.getAvailableVariants() : java.util.List.of();
                com.saitech.pos.service.ScannerWebSocketServer ws =
                        com.saitech.pos.service.ScannerManager.getInstance().getWsServer();

                // 1. Shift validation — sends proper SHIFT_CLOSED type so phone shows correct UI
                if (!dayClosureDAO.hasActiveShift()) {
                    if (ws != null) ws.broadcastShiftClosed();
                    showScannerNotification("⚠️ Till is closed", false);
                    MainController.showShiftRequiredAndOpenDayClosure(dayClosureDAO.getTransactionBlockMessage());
                    return;
                }

                // 2. Item not found
                if (item == null) {
                    logger.warn("Remote scan: no item for barcode {}", barcode);
                    if (ws != null) {
                        ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                                "ITEM_NOT_FOUND", m -> {
                                    m.put("barcode", barcode);
                                    m.put("message", "Item not found: " + barcode);
                                }));
                    }
                    showScannerNotification("⚠️ Not found: " + barcode, false);
                    return;
                }

                // 3. Variant flow vs Standard Item flow
                if (variant != null) {
                    // Mobile-only variant stock guard
                    int variantStock = Math.max(0, variant.getCurrentStock());
                    long alreadyInCart = billItems.stream()
                            .filter(si -> si.getItemId() == item.getId()
                                    && si.getVariantId() != null
                                    && si.getVariantId().equals(variant.getId()))
                            .mapToLong(si -> (long) si.getTotalPieces())
                            .sum();
                    long requestedStock = alreadyInCart + (long) Math.max(1, qty);
                    if (variantStock <= 0 || requestedStock > variantStock) {
                        String message = variantStock <= 0
                                ? "Variant out of stock: " + item.getName() + " [" + variant.getDisplayLabel() + "]"
                                : "Insufficient stock for " + item.getName() + " [" + variant.getDisplayLabel() + "]. Available: " + variantStock;
                        logger.warn("Remote scan rejected for variant: barcode={}, variant={}, available={}, requested={}",
                                barcode, variant.getDisplayLabel(), variantStock, requestedStock);
                        if (ws != null) {
                            ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                                    "ERROR", m -> {
                                        m.put("barcode", barcode);
                                        m.put("message", message);
                                    }));
                        }
                        showScannerNotification("⚠️ " + message, false);
                        return;
                    }

                    Optional<SaleItem> existingVariantItem = billItems.stream()
                            .filter(si -> si.getItemId() == item.getId()
                                    && si.getVariantId() != null
                                    && si.getVariantId().equals(variant.getId()))
                            .findFirst();

                    if (existingVariantItem.isPresent()) {
                        SaleItem existingItem = existingVariantItem.get();
                        existingItem.setQuantity(existingItem.getQuantity() + Math.max(1, qty));
                        recalculateItemTaxes(existingItem);
                        int idx = billItems.indexOf(existingItem);
                        billItems.set(idx, existingItem);
                    } else {
                        boolean isWholesaleCust = selectedCustomer != null
                                && "WHOLESALE".equalsIgnoreCase(selectedCustomer.getCustomerType())
                                && com.saitech.pos.util.Capabilities.supportsPartyPricing();
                        BigDecimal billingRate = resolveEffectiveBillingRate(item, variant, null, isWholesaleCust);
                        if (isUnpricedSaleBlocked(billingRate, FeatureFlags.isPharmacy())) {
                            String msg = buildUnpricedItemBlockMessage(item, variant, isWholesaleCust);
                            if (ws != null) {
                                ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                                        "ERROR", m -> {
                                            m.put("barcode", barcode);
                                            m.put("message", msg);
                                        }));
                            }
                            showScannerNotification("⚠️ Selling price not set for " + item.getName() + " [" + variant.getDisplayLabel() + "]", false);
                            showAlert(msg, Alert.AlertType.WARNING);
                            return;
                        }
                        SaleItem saleItem = new SaleItem();
                        saleItem.setItemId(item.getId());
                        saleItem.setBarcode(variant.getBarcode() != null ? variant.getBarcode() : item.getBarcode());
                        saleItem.setVariantId(variant.getId());
                        saleItem.setVariantName(variant.getDisplayLabel());
                        saleItem.setItemName(item.getName() + " [" + variant.getDisplayLabel() + "]");
                        saleItem.setBatchNo(variant.getSku() != null ? variant.getSku() : "");
                        saleItem.setTagMrp(resolveTagMrp(item, variant, null));
                        saleItem.setMrp(billingRate);
                        saleItem.setPurchaseRate(variant.getPurchaseRate());
                        saleItem.setAvailableQuantity(variant.getCurrentStock());
                        saleItem.setGenericName(item.getGenericName());
                        saleItem.setRackName(item.getRackName());
                        saleItem.setManufacturerName(item.getManufacturerName());
                        saleItem.setNetContent(item.getPackingDisplay());
                        saleItem.setHsnCode(item.getHsnCode());
                        saleItem.setQuantity(Math.max(1, qty));
                        saleItem.setLooseQuantity(0);
                        saleItem.setLoose(false);
                        saleItem.setUnitRatio(BigDecimal.ONE);
                        saleItem.setDiscountPercent(BigDecimal.ZERO);
                        saleItem.setTaxPercent(item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO);
                        saleItem.setCessPercent(item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO);
                        saleItem.setGstSupplyCategory(item.getTaxType() != null ? item.getTaxType() : GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);
                        saleItem.setItemPrice(BigDecimal.ZERO);
                        saleItem.setCgstAmount(BigDecimal.ZERO);
                        saleItem.setSgstAmount(BigDecimal.ZERO);
                        saleItem.setTaxableValue(BigDecimal.ZERO);
                        saleItem.setTaxAmount(BigDecimal.ZERO);
                        saleItem.setPrescriptionRequired(false);

                        recalculateItemTaxes(saleItem);
                        billItems.add(saleItem);
                    }
                    billTable.refresh();
                    updateTotals();

                    if (ws != null) {
                        final String finalItemName = item.getName() + " [" + variant.getDisplayLabel() + "]";
                        ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                                "ITEM_FOUND", m -> {
                                    m.put("barcode", barcode);
                                    m.put("itemName", finalItemName);
                                    m.put("packSize", "Piece");
                                    m.put("packCount", 1);
                                    m.put("allowLooseSale", false);
                                    boolean isWholesaleRemote = selectedCustomer != null
                                            && "WHOLESALE".equalsIgnoreCase(selectedCustomer.getCustomerType())
                                            && com.saitech.pos.util.Capabilities.supportsPartyPricing();
                                    BigDecimal effectiveRate = resolveEffectiveBillingRate(item, variant, null, isWholesaleRemote);
                                    m.put("mrp", effectiveRate != null ? effectiveRate.toPlainString() : "0");
                                    BigDecimal tagMrp = resolveTagMrp(item, variant, null);
                                    m.put("tagMrp", tagMrp != null ? tagMrp.toPlainString() : "0");
                                    m.put("qty", qty);
                                }));
                        broadcastCartState();
                    }
                    showScannerNotification("📱 " + item.getName() + " [" + variant.getDisplayLabel() + "] ×" + qty, true);
                    return;
                }

                if (availableVariants != null && !availableVariants.isEmpty()) {
                    if (ws != null) {
                        ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                                "VARIANT_SELECTION_REQUIRED", m -> {
                                    m.put("barcode", barcode);
                                    m.put("qty", qty);
                                    com.fasterxml.jackson.databind.node.ObjectNode itemNode = m.putObject("item");
                                    itemNode.put("id", item.getId());
                                    itemNode.put("barcode", item.getBarcode() != null ? item.getBarcode() : barcode);
                                    itemNode.put("name", item.getName());
                                    itemNode.put("mrp", item.getMrp() != null ? item.getMrp().toPlainString() : "0");
                                    itemNode.put("sellingRate", item.getSellingRate() != null ? item.getSellingRate().toPlainString() : "0");
                                    itemNode.put("taxPercent", item.getTaxPercentage() != null ? item.getTaxPercentage().toPlainString() : "0");
                                    itemNode.put("unitCode", item.getUnitCode() != null ? item.getUnitCode() : "");
                                    itemNode.put("category", item.getCategoryName() != null ? item.getCategoryName() : "");
                                    itemNode.put("availableNetQty", Math.max(0, item.getCurrentStock()));
                                    itemNode.put("packSize", Math.max(1, item.getEffectivePackSize().setScale(0, RoundingMode.HALF_UP).intValue()));
                                    itemNode.put("allowLooseSale", item.isLooseSale() && item.isLooseSaleEligible());
                                    itemNode.put("packingDisplay", item.getPackingDisplay() != null ? item.getPackingDisplay() : "");
                                    com.fasterxml.jackson.databind.node.ArrayNode varArr = m.putArray("variants");
                                    for (ItemVariant v : availableVariants) {
                                        com.fasterxml.jackson.databind.node.ObjectNode vn = varArr.addObject();
                                        vn.put("id", v.getId());
                                        vn.put("variantName", v.getDisplayLabel());
                                        vn.put("sku", v.getSku() != null ? v.getSku() : "");
                                        vn.put("size", v.getSize() != null ? v.getSize() : "");
                                        vn.put("color", v.getColor() != null ? v.getColor() : "");
                                        vn.put("barcode", v.getBarcode() != null ? v.getBarcode() : "");
                                        vn.put("mrp", v.getMrp() != null ? v.getMrp().toPlainString() : "0");
                                        vn.put("sellingPrice", v.getSellingRate() != null ? v.getSellingRate().toPlainString() : "0");
                                        vn.put("currentStock", v.getCurrentStock() != null ? v.getCurrentStock() : 0);
                                    }
                                }));
                    }
                    showScannerNotification("👕 Select Size/Color on mobile: " + item.getName(), true);
                    return;
                }

                // 4. Standard Item / Batch resolution (Pharmacy & Non-variant)
                java.util.List<ItemBatch> batches = itemDAO.getBatchesForSale(item.getId(), activeAdvanceOrderId);
                java.util.List<ItemBatch> sellable = filterSellableBatches(batches, java.time.LocalDate.now());
                ItemBatch scannedBatch = gs1 == null ? null : sellable.stream()
                        .filter(candidate -> gs1.batch().equalsIgnoreCase(candidate.getBatchNo()))
                        .findFirst().orElse(null);
                ItemBatch requestedBatch = event.batchNo() == null || event.batchNo().isBlank()
                        ? null
                        : sellable.stream()
                        .filter(candidate -> event.batchNo().equalsIgnoreCase(candidate.getBatchNo()))
                        .findFirst().orElse(null);
                if (event.batchNo() != null && !event.batchNo().isBlank() && requestedBatch == null) {
                    String message = "Batch " + event.batchNo() + " was not found or is not available for " + item.getName();
                    if (ws != null) {
                        ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage("ERROR", m -> {
                            m.put("barcode", barcode);
                            m.put("message", message);
                        }));
                    }
                    showScannerNotification("⚠️ " + message, false);
                    return;
                }
                if (gs1 != null && scannedBatch == null) {
                    String message = "Scanned batch " + gs1.batch() + " was not found or is not sellable for "
                            + item.getName();
                    if (ws != null) {
                        ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                                "ERROR", m -> {
                                    m.put("barcode", barcode);
                                    m.put("message", message);
                                }));
                    }
                    showScannerNotification("⚠️ " + message, false);
                    return;
                }
                ItemBatch batch = requestedBatch != null
                        ? requestedBatch
                        : (gs1 != null ? scannedBatch : (sellable.isEmpty() ? null : sellable.get(0)));

                // Mobile-only stock guard rail.
                long availableStock;
                long alreadyInCart;
                if (batch != null) {
                    availableStock = sellable.stream()
                            .filter(b -> (b.getId() > 0 && b.getId() == batch.getId())
                                    || Objects.equals(b.getBatchNo(), batch.getBatchNo()))
                            .mapToLong(b -> Math.max(0, b.getQuantity()))
                            .sum();
                    alreadyInCart = billItems.stream()
                            .filter(si -> si.getItemId() == item.getId() && sameBatchSelection(si, batch))
                            .mapToLong(si -> (long) si.getTotalPieces())
                            .sum();
                } else {
                    availableStock = !batches.isEmpty()
                            ? sellable.stream().mapToLong(b -> Math.max(0, b.getQuantity())).sum()
                            : Math.max(0, item.getCurrentStock());
                    alreadyInCart = billItems.stream()
                            .filter(si -> si.getItemId() == item.getId())
                            .mapToLong(si -> (long) si.getTotalPieces())
                            .sum();
                }
                int packCount = Math.max(1, item.getEffectivePackSize().setScale(0, RoundingMode.HALF_UP).intValue());
                long requestedStock = isLooseMode
                        ? alreadyInCart + looseQty
                        : alreadyInCart + (long) Math.max(1, qty) * packCount;
                if (availableStock <= 0 || requestedStock > availableStock) {
                    String message = availableStock <= 0
                            ? "Product is out of stock: " + item.getName()
                            : "Insufficient stock for " + item.getName()
                                    + ". Available: " + availableStock
                                    + (batch != null ? " in batch " + batch.getBatchNo() : "");
                    logger.warn("Remote scan rejected by stock guard: barcode={}, item={}, batch={}, available={}, requested={}, device={}",
                            barcode, item.getName(), batch != null ? batch.getBatchNo() : "any",
                            availableStock, requestedStock, event.deviceId());
                    if (ws != null) {
                        ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                                "ERROR", m -> {
                                    m.put("barcode", barcode);
                                    m.put("message", message);
                                }));
                    }
                    showScannerNotification("⚠️ " + message, false);
                    return;
                }

                boolean isWholesaleRemote = selectedCustomer != null
                        && "WHOLESALE".equalsIgnoreCase(selectedCustomer.getCustomerType())
                        && com.saitech.pos.util.Capabilities.supportsPartyPricing();
                BigDecimal remoteBillingRate = resolveEffectiveBillingRate(item, null, batch, isWholesaleRemote);
                if (isUnpricedSaleBlocked(remoteBillingRate, FeatureFlags.isPharmacy())) {
                    String msg = buildUnpricedItemBlockMessage(item, null, isWholesaleRemote);
                    if (ws != null) {
                        ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                                "ERROR", m -> {
                                    m.put("barcode", barcode);
                                    m.put("message", msg);
                                }));
                    }
                    showScannerNotification("⚠️ Selling price not set for " + item.getName(), false);
                    showAlert(msg, Alert.AlertType.WARNING);
                    return;
                }

                // 5. Full SaleItem construction
                Optional<SaleItem> existing = billItems.stream()
                        .filter(si -> si.getItemId() == item.getId()
                                && (batch == null || sameBatchSelection(si, batch)))
                        .findFirst();

                if (existing.isPresent()) {
                    SaleItem existingItem = existing.get();
                    BigDecimal effPack = (batch != null && batch.getEffectivePackSize().compareTo(BigDecimal.ONE) > 0)
                            ? batch.getEffectivePackSize()
                            : item.getEffectivePackSize();
                    existingItem.setUnitRatio(effPack);
                    existingItem.setNetContent(item.getPackingDisplay());
                    existingItem.setLoose(item.isLooseSale() && item.isLooseSaleEligible());
                    existingItem.setTagMrp(resolveTagMrp(item, null, batch));
                    existingItem.setMrp(remoteBillingRate);
                    existingItem.setQuantity(existingItem.getQuantity() + Math.max(1, qty));
                    if (isLooseMode) {
                        existingItem.setLooseQuantity(existingItem.getLooseQuantity() + looseQty);
                        existingItem.setQuantity(0);
                    }
                    recalculateItemTaxes(existingItem);
                    int idx = billItems.indexOf(existingItem);
                    billItems.set(idx, existingItem);
                } else {
                    checkRegulatoryWarnings(item, true);
                    
                    SaleItem saleItem = new SaleItem();
                    saleItem.setItemId(item.getId());
                    saleItem.setBarcode(barcode);
                    saleItem.setItemName(item.getName());
                    saleItem.setGenericName(item.getGenericName());
                    saleItem.setHsnCode(item.getHsnCode());
                    saleItem.setRackName(item.getRackName());
                    saleItem.setManufacturerName(item.getManufacturerName());
                    saleItem.setNetContent(item.getPackingDisplay());
                    saleItem.setGstSupplyCategory(item.getTaxType() != null
                            ? item.getTaxType() : GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);
                    saleItem.setTagMrp(resolveTagMrp(item, null, batch));
                    saleItem.setMrp(remoteBillingRate);
                    if (batch != null) {
                        saleItem.setBatchId(batch.getId());
                        saleItem.setBatchNo(batch.getBatchNo());
                        saleItem.setExpiryDate(batch.getExpiryDate());
                        saleItem.setPurchaseRate(batch.getPurchaseRate() != null ? batch.getPurchaseRate() : BigDecimal.ZERO);
                        saleItem.setVendorName(batch.getVendorName());
                        saleItem.setAvailableQuantity(batch.getQuantity());
                    } else {
                        saleItem.setPurchaseRate(item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO);
                        saleItem.setAvailableQuantity(Integer.MAX_VALUE);
                    }
                    BigDecimal effPack = (batch != null && batch.getEffectivePackSize().compareTo(BigDecimal.ONE) > 0)
                            ? batch.getEffectivePackSize()
                            : item.getEffectivePackSize();
                    saleItem.setUnitRatio(effPack);
                    saleItem.setQuantity(isLooseMode ? 0 : Math.max(1, qty));
                    saleItem.setLooseQuantity(isLooseMode ? looseQty : 0);
                    saleItem.setLoose(item.isLooseSale() && item.isLooseSaleEligible());
                    saleItem.setDiscountPercent(BigDecimal.ZERO);
                    saleItem.setTaxPercent(item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO);
                    saleItem.setCessPercent(item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO);
                    saleItem.setItemPrice(BigDecimal.ZERO);
                    saleItem.setCgstAmount(BigDecimal.ZERO);
                    saleItem.setSgstAmount(BigDecimal.ZERO);
                    saleItem.setTaxableValue(BigDecimal.ZERO);
                    saleItem.setTaxAmount(BigDecimal.ZERO);
                    saleItem.setPrescriptionRequired(item.isPrescriptionRequired());
                    saleItem.setDrugScheduleName(item.getDrugScheduleName());
                    recalculateItemTaxes(saleItem);
                    billItems.add(saleItem);
                }
                billTable.refresh();
                updateTotals();

                // 6. Acknowledge to phones
                if (ws != null) {
                    final String itemName = item.getName();
                    final String packDisplay = item.getPackingDisplay() != null ? item.getPackingDisplay() : "";
                    ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                            "ITEM_FOUND", m -> {
                                SaleItem acknowledged = billItems.stream()
                                        .filter(si -> si.getItemId() == item.getId()
                                                && (batch == null || sameBatchSelection(si, batch)))
                                        .findFirst().orElse(null);
                                m.put("barcode", barcode);
                                m.put("itemName", itemName);
                                m.put("packSize", packDisplay);
                                m.put("packCount", Math.max(1, item.getEffectivePackSize().setScale(0, RoundingMode.HALF_UP).intValue()));
                                m.put("allowLooseSale", item.isLooseSale() && item.isLooseSaleEligible());
                                m.put("mrp", item.getMrp() != null ? item.getMrp().toPlainString() : "0");
                                m.put("lineTotal", acknowledged != null && acknowledged.getNetAmount() != null
                                        ? acknowledged.getNetAmount().toPlainString() : "0");
                                m.put("qty", qty);
                            }));
                    broadcastCartState();
                }
                showScannerNotification("📱 " + item.getName() + " ×" + qty, true);
            }

            @Override
            protected void failed() {
                logger.error("Remote scan DB lookup failed for barcode {}", barcode, getException());
            }
        });
    }

    /** Handles a remote remove-item event from a phone using the catalog barcode. */
    private void handleRemoveCartItemEvent(com.saitech.pos.event.RemoveCartItemEvent event) {
        billItems.removeIf(si -> matchesRemoteBarcode(si, event.barcode()));
        updateTotals();
        broadcastCartState();
    }

    private void handleUpdateItemDiscountEvent(com.saitech.pos.event.UpdateItemDiscountEvent event) {
        for (SaleItem si : billItems) {
            if (matchesRemoteBarcode(si, event.barcode())) {
                si.setDiscountPercent(event.discountPercent());
                break;
            }
        }
        updateTotals();
        billTable.refresh();
        broadcastCartState();
    }

    private void handleUpdateAllDiscountsEvent(com.saitech.pos.event.UpdateAllDiscountsEvent event) {
        applyBulkLineItemDiscount(event.discountPercent());
    }

    public void applyBulkLineItemDiscount(BigDecimal discountPercent) {
        if (discountPercent == null) {
            return;
        }
        BigDecimal clamped = discountPercent.max(BigDecimal.ZERO).min(BigDecimal.valueOf(100));
        for (SaleItem si : billItems) {
            si.setDiscountPercent(clamped);
        }
        updateTotals();
        billTable.refresh();
        broadcastCartState();
    }

    @FXML
    public void promptBulkDiscount() {
        if (billItems.isEmpty()) {
            showAlert("No items in bill to apply discount", Alert.AlertType.WARNING);
            return;
        }

        TextInputDialog dialog = new TextInputDialog("");
        dialog.setTitle("Apply Discount to All Items");
        dialog.setHeaderText("Set line-item discount % for all " + billItems.size() + " items in bill.\n(Individual line item discounts will be updated; Cash/Global discount is unaffected.)");
        dialog.setContentText("Discount % (0 - 100):");

        java.util.Optional<String> result = dialog.showAndWait();
        result.ifPresent(input -> {
            String trimmed = input.trim();
            if (trimmed.isEmpty()) {
                return;
            }
            try {
                BigDecimal discount = new BigDecimal(trimmed);
                if (discount.compareTo(BigDecimal.ZERO) < 0 || discount.compareTo(BigDecimal.valueOf(100)) > 0) {
                    showAlert("Discount percent must be between 0 and 100.", Alert.AlertType.WARNING);
                    return;
                }
                applyBulkLineItemDiscount(discount);
            } catch (NumberFormatException e) {
                showAlert("Please enter a valid numeric discount percentage.", Alert.AlertType.ERROR);
            }
        });
    }

    private Node createDiscHeaderGraphic() {
        Label label = new Label("Disc%");
        label.setStyle("-fx-font-weight: bold;");
        Button btn = new Button("⚡");
        btn.setTooltip(new Tooltip("Apply discount % to all items (Alt+D)"));
        btn.setStyle("-fx-padding: 1 5; -fx-font-size: 10px; -fx-cursor: hand; -fx-background-color: #f59e0b; -fx-text-fill: white; -fx-background-radius: 3; -fx-font-weight: bold;");
        btn.setOnAction(e -> {
            e.consume();
            promptBulkDiscount();
        });
        javafx.scene.layout.HBox box = new javafx.scene.layout.HBox(4, label, btn);
        box.setAlignment(javafx.geometry.Pos.CENTER);
        return box;
    }

    private void handleUpdateItemQtyEvent(com.saitech.pos.event.UpdateItemQtyEvent event) {
        for (SaleItem si : billItems) {
            if (matchesRemoteBarcode(si, event.barcode())) {
                if (event.totalUnits()) {
                    int packCount = Math.max(1, parsePackCount(si));
                    int loose = event.qty() % packCount;
                    if (loose > 0 && !si.allowsLooseSale()) {
                        int packSize = Math.max(1, parsePackCount(si));
                        sendRemoteQuantityError(event, "Loose sale is disabled for " + si.getItemName()
                                + ". Quantity must be a multiple of " + packSize + ".");
                        return;
                    }
                    si.setQuantity(event.qty() / packCount);
                    si.setLooseQuantity(loose);
                } else {
                    // Compatibility with older mobile clients that sent package qty.
                    si.setQuantity(event.qty());
                }
                // Recalculate price, tax and net amount using the same logic as
                // the local POS quantity editor (including loose pieces).
                recalculateItemTaxes(si);
                break;
            }
        }
        updateTotals();
        billTable.refresh();
        broadcastCartState();
    }

    private boolean matchesRemoteBarcode(SaleItem item, String barcode) {
        if (barcode == null || barcode.isBlank()) return false;
        return barcode.equals(item.getBarcode())
                || barcode.equals(item.getBatchNo())
                || barcode.equals(item.getHsnCode());
    }

    private void sendRemoteQuantityError(com.saitech.pos.event.UpdateItemQtyEvent event, String message) {
        com.saitech.pos.service.ScannerWebSocketServer ws =
                com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
        if (ws != null) {
            ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage("ERROR", m -> {
                m.put("barcode", event.barcode());
                m.put("message", message);
            }));
        }
        showScannerNotification("⚠️ " + message, false);
    }

    /**
     * Handles a catalog sync request from a newly-connected phone.
     * Sends the full item list as a CATALOG_SYNC message to that phone.
     */
    
    private void handleStockQueryRequest(com.saitech.pos.event.StockQueryEvent event) {
        AppExecutor.runTask(new Task<java.util.Map<String, Object>>() {
            @Override
            protected java.util.Map<String, Object> call() {
                java.util.List<Item> searchResult = itemDAO.searchItems(event.barcode());
                if (searchResult.isEmpty()) return null;
                Item matched = searchResult.get(0);
                java.util.List<com.saitech.pos.model.ItemBatch> batches = filterSellableBatches(
                        itemDAO.getBatchesForSale(matched.getId(), null), java.time.LocalDate.now());
                java.util.List<com.saitech.pos.model.ItemVariant> variants = variantDAO.findByItemId(matched.getId());
                java.util.Map<String, Object> res = new java.util.HashMap<>();
                res.put("item", matched);
                res.put("batches", batches);
                res.put("variants", variants);
                // Compute effective sellable stock: use batch sum when batches exist
                // so the mobile UI shows the same stock figure that the scan guard uses.
                long sellableStock = !batches.isEmpty()
                        ? batches.stream().mapToLong(b -> Math.max(0, b.getQuantity())).sum()
                        : Math.max(0, matched.getCurrentStock());
                res.put("sellableStock", sellableStock);
                return res;
            }

            @Override
            protected void succeeded() {
                java.util.Map<String, Object> result = getValue();
                com.saitech.pos.service.ScannerWebSocketServer ws =
                        com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
                if (ws == null || !event.requesterConn().isOpen()) return;
                
                try {
                    com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                    com.fasterxml.jackson.databind.node.ObjectNode root = om.createObjectNode();
                    root.put("type", "STOCK_RESULT");
                    root.put("barcode", event.barcode());
                    
                    if (result != null) {
                        Item item = (Item) result.get("item");
                        long sellableStock = (long) result.get("sellableStock");
                        com.fasterxml.jackson.databind.node.ObjectNode itemNode = root.putObject("item");
                        itemNode.put("id", item.getId());
                        itemNode.put("name", item.getName());
                        itemNode.put("barcode", item.getBarcode());
                        itemNode.put("category", item.getCategoryName());
                        // Send sellableStock (sum of active sellable batches) so the
                        // displayed stock matches what the scan guard actually enforces.
                        itemNode.put("currentStock", sellableStock);
                        itemNode.put("mrp", item.getMrp() != null ? item.getMrp().toPlainString() : "0");
                        itemNode.put("packSize", Math.max(1, item.getEffectivePackSize().setScale(0, RoundingMode.HALF_UP).intValue()));
                        itemNode.put("allowLooseSale", item.isLooseSale() && item.isLooseSaleEligible());
                        itemNode.put("packingDisplay", item.getPackingDisplay() != null ? item.getPackingDisplay() : "");
                        
                        @SuppressWarnings("unchecked")
                        java.util.List<com.saitech.pos.model.ItemBatch> batches = (java.util.List<com.saitech.pos.model.ItemBatch>) result.get("batches");
                        com.fasterxml.jackson.databind.node.ArrayNode batchArr = root.putArray("batches");
                        for (com.saitech.pos.model.ItemBatch b : batches) {
                            com.fasterxml.jackson.databind.node.ObjectNode bn = batchArr.addObject();
                            bn.put("batchNo", b.getBatchNo());
                            bn.put("expiry", b.getExpiryDate() != null ? b.getExpiryDate().toString() : "");
                            bn.put("stock", b.getQuantity());
                            bn.put("mrp", b.getMrp() != null ? b.getMrp().toPlainString() : "0");
                        }

                        @SuppressWarnings("unchecked")
                        java.util.List<com.saitech.pos.model.ItemVariant> variantsList = (java.util.List<com.saitech.pos.model.ItemVariant>) result.get("variants");
                        com.fasterxml.jackson.databind.node.ArrayNode variantArr = root.putArray("variants");
                        if (variantsList != null) {
                            for (com.saitech.pos.model.ItemVariant v : variantsList) {
                                com.fasterxml.jackson.databind.node.ObjectNode vn = variantArr.addObject();
                                vn.put("id", v.getId());
                                vn.put("variantName", v.getDisplayLabel());
                                vn.put("sku", v.getSku() != null ? v.getSku() : "");
                                vn.put("size", v.getSize() != null ? v.getSize() : "");
                                vn.put("color", v.getColor() != null ? v.getColor() : "");
                                vn.put("barcode", v.getBarcode() != null ? v.getBarcode() : "");
                                vn.put("mrp", v.getMrp() != null ? v.getMrp().toPlainString() : "0");
                                vn.put("sellingPrice", v.getSellingRate() != null ? v.getSellingRate().toPlainString() : "0");
                                vn.put("currentStock", v.getCurrentStock() != null ? v.getCurrentStock() : 0);
                            }
                        }
                    } else {
                        root.putNull("item");
                    }
                    
                    ws.send(event.requesterConn(), om.writeValueAsString(root));
                } catch (Exception e) {
                    logger.error("Failed to send stock result", e);
                }
            }
        });
    }


    private void handleCatalogSyncRequest(com.saitech.pos.event.CatalogSyncRequestEvent event) {
        AppExecutor.runTask(new Task<java.util.List<Item>>() {
            @Override
            protected java.util.List<Item> call() {
                // Return all active items for the mobile scanner catalog
                return itemDAO.getAllItemsFresh();
            }

            @Override
            protected void succeeded() {
                java.util.List<Item> items = getValue();
                com.saitech.pos.service.ScannerWebSocketServer ws =
                        com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
                if (ws == null || !event.requesterConn().isOpen()) return;
                try {
                    com.fasterxml.jackson.databind.ObjectMapper om =
                            new com.fasterxml.jackson.databind.ObjectMapper();
                    com.fasterxml.jackson.databind.node.ObjectNode root = om.createObjectNode();
                    root.put("type", "CATALOG_SYNC");
                    com.fasterxml.jackson.databind.node.ArrayNode arr = root.putArray("items");
                    for (Item item : items) {
                        com.fasterxml.jackson.databind.node.ObjectNode n = arr.addObject();
                        n.put("id",         item.getId());
                        n.put("barcode",    item.getBarcode()       != null ? item.getBarcode()       : "");
                        n.put("name",       item.getName());
                        n.put("mrp",        item.getMrp()           != null ? item.getMrp().toPlainString()           : "0");
                        n.put("sellingRate", item.getSellingRate()  != null ? item.getSellingRate().toPlainString()   : "0");
                        n.put("taxPercent", item.getTaxPercentage() != null ? item.getTaxPercentage().toPlainString() : "0");
                        n.put("unitCode",   item.getUnitCode()      != null ? item.getUnitCode()      : "");
                        n.put("category",   item.getCategoryName()  != null ? item.getCategoryName()  : "");
                        n.put("availableNetQty", Math.max(0, item.getCurrentStock()));
                        int packCount = Math.max(1, item.getEffectivePackSize().setScale(0, RoundingMode.HALF_UP).intValue());
                        n.put("packSize",   packCount);
                        n.put("allowLooseSale", item.isLooseSale() && item.isLooseSaleEligible());
                        n.put("packingDisplay", item.getPackingDisplay() != null ? item.getPackingDisplay() : "");
                    }
                    root.put("syncedAt", java.time.Instant.now().toString());
                    ws.send(event.requesterConn(), om.writeValueAsString(root));
                    logger.info("Catalog sync sent: {} items to {}", items.size(),
                            event.requesterConn().getRemoteSocketAddress());
                } catch (Exception e) {
                    logger.error("Catalog sync failed", e);
                }
            }
        });
    }

    /**
     * Broadcasts the current cart state (item list + grand total) to all connected phones.
     * Called after every scan, removal, or clear action.
     */
    private void broadcastCartState() {
        com.saitech.pos.service.ScannerWebSocketServer ws =
                com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
        if (ws == null || ws.getConnectedDeviceCount() == 0) return;

        java.util.List<java.util.Map<String, Object>> cartData = billItems.stream().map(si -> {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("barcode", si.getBarcode() != null ? si.getBarcode()
                    : (si.getBatchNo() != null ? si.getBatchNo() : ""));
            m.put("name",    si.getItemName() != null ? si.getItemName() : "");
            m.put("qty",     si.getQuantity());
            m.put("netQty",  si.getTotalPieces());
            m.put("packSize", si.getUnitRatio());
            m.put("allowLooseSale", si.allowsLooseSale());
            m.put("mrp",     si.getMrp());
            m.put("tagMrp",  si.getTagMrp() != null ? si.getTagMrp() : si.getMrp());
            m.put("lineTotal", si.getNetAmount());
            m.put("discountPercent", si.getDiscountPercent());
            m.put("variantName", si.getVariantName() != null ? si.getVariantName() : "");
            m.put("variantId",   si.getVariantId() != null ? si.getVariantId() : 0);
            m.put("freeQty", si.getFreeQuantity());
            m.put("schemeDiscountPercent", si.getSchemeDiscountPercent());
            return m;
        }).toList();

        double total = billItems.stream()
                .mapToDouble(si -> si.getNetAmount() != null ? si.getNetAmount().doubleValue() : 0)
                .sum();

        ws.broadcast(ws.buildCartStateMessage(cartData, total));
    }

    /**
     * Shows a transient scan notification on the existing {@code posStatusLabel}.
     */
    private void showScannerNotification(String message, boolean success) {
        if (posStatusLabel != null) {
            posStatusLabel.setText(message);
            posStatusLabel.setStyle(success
                    ? "-fx-text-fill: #059669; -fx-font-weight: bold;"
                    : "-fx-text-fill: #dc2626; -fx-font-weight: bold;");
            javafx.animation.PauseTransition pause =
                    new javafx.animation.PauseTransition(javafx.util.Duration.seconds(3));
            pause.setOnFinished(e -> {
                if (posStatusLabel != null) {
                    posStatusLabel.setText("");
                    posStatusLabel.setStyle("");
                }
            });
            pause.play();
        }
    }

    /**
     * Handles a remote checkout request from a paired phone.
     *
     * <p>Applies the requested payment mode, then runs the existing save workflow.
     * After a successful save the invoice number is broadcast back to all phones
     * as a BILL_GENERATED message so the cashier sees a confirmation on the device.</p>
     *
     * <p>All GST compliance checks (HSN, shift, etc.) that are already part of
     * {@link #saveBill()} still run — this method simply drives the same code path.</p>
     */
    private void handleCheckoutRequest(com.saitech.pos.event.CheckoutRequestEvent event) {
        logger.info("Remote checkout: device={}, paymentMode={}", event.deviceId(), event.paymentMode());

        if (billItems.isEmpty()) {
            com.saitech.pos.service.ScannerWebSocketServer ws =
                    com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
            if (ws != null) {
                ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                        "ERROR", m -> m.put("message", "Cart is empty — add items before checkout.")));
            }
            return;
        }

        // Apply Credit Note if specified from mobile
        if (event.creditNoteNo() != null && !event.creditNoteNo().isBlank()) {
            String noteNo = event.creditNoteNo().trim();
            SaleReturn note = saleDAO.getCreditNoteByNo(noteNo);
            if (note == null || note.getRedeemableAmount().compareTo(BigDecimal.ZERO) <= 0) {
                com.saitech.pos.service.ScannerWebSocketServer ws =
                        com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
                if (ws != null) {
                    ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                            "ERROR", m -> m.put("message", "Invalid or already redeemed Credit Note: " + noteNo)));
                }
                return;
            }
            if (!ensureCreditNoteCustomerContext(note)) {
                return;
            }
            appliedCreditNote = note;
            if (creditNoteField != null) {
                creditNoteField.setText(note.getReturnNo());
            }
            if (creditBox != null) {
                creditBox.setVisible(true);
                creditBox.setManaged(true);
            }
            updateTotals();
        }

        // Apply payment mode from phone (Cash / Card / UPI / Credit / Credit Note)
        String mode = event.paymentMode();
        switch (mode.toLowerCase()) {
            case "card" -> setPaymentModeCard();
            case "upi"  -> setPaymentModeUPI();
            case "credit" -> setPaymentModeCredit();
            case "credit note", "credit_note" -> applySinglePaymentMode("Credit Note");
            default     -> setPaymentModeCash();
        }

        // Apply customer by phone if provided
        if (event.customerPhone() != null && !event.customerPhone().isBlank()) {
            Customer customer = customerDAO.getCustomerByPhone(event.customerPhone().trim());
            if (customer != null) {
                if (event.customerName() != null && !event.customerName().isBlank() && 
                    !event.customerName().trim().equalsIgnoreCase(customer.getName())) {
                    customer.setName(event.customerName().trim());
                    customerDAO.saveCustomer(customer);
                }
                setSelectedCustomer(customer);
            } else {
                Customer newCust = new Customer();
                newCust.setPhone(event.customerPhone().trim());
                newCust.setName(event.customerName() != null && !event.customerName().isBlank() ? event.customerName().trim() : "Walk-in Customer"); 
                customerDAO.saveCustomer(newCust);
                setSelectedCustomer(newCust);
            }
        }

        // Mobile checkout defaults an unspecified doctor to Self. Keep the
        // fallback here as well so older clients cannot trigger the POS prompt.
        if (doctorNameField != null) {
            String remoteDoctor = event.doctorName() == null || event.doctorName().isBlank()
                    ? "Self"
                    : event.doctorName().trim();
            doctorNameField.setText(remoteDoctor);
        }

        // Apply discount if provided
        if (event.discountAmount() != null && event.discountAmount() > 0 && cashDiscountField != null) {
            cashDiscountField.setText(String.format("%.2f", event.discountAmount()));
            updateTotals();
        }

        // Delegate to the standard save workflow (includes all compliance checks)
        // We hook into the save result by subscribing to the saved invoice via a one-shot listener
        // on the bill-save event, but the simplest integration is to patch executeSaveTask's
        // succeeded() block — instead, we wrap saveBill() and broadcast after it completes.
        // Since broadcastBillGenerated() is called from executeSaveTask.succeeded(), we
        // patch it there. For now we call saveBill() directly; the broadcast is wired below.
        activeRemoteCheckoutDeviceId = event.deviceId();
        saveBill();
    }

    private void handleCreateAdvanceOrderRequest(com.saitech.pos.event.CreateAdvanceOrderRequestEvent event) {
        logger.info("Remote advance order request: device={}, customer={}, phone={}, advancePaid={}, mode={}",
                event.deviceId(), event.customerName(), event.customerPhone(), event.advanceAmountPaid(), event.paymentMode());

        com.saitech.pos.service.ScannerWebSocketServer ws =
                com.saitech.pos.service.ScannerManager.getInstance().getWsServer();

        // 1. Validate customer
        String customerPhone = event.customerPhone() != null ? event.customerPhone().trim() : "";
        String customerName = event.customerName() != null ? event.customerName().trim() : "";
        if (customerName.isBlank()) {
            if (ws != null) {
                ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                        "ERROR", m -> m.put("message", "Customer Name is required for Advance Orders.")));
            }
            return;
        }

        // 2. Resolve items: Check if mobile provided specific advance order items (itemsJson)
        List<AdvanceOrderItem> aoiList = new ArrayList<>();
        BigDecimal computedTotal = BigDecimal.ZERO;

        if (event.itemsJson() != null && !event.itemsJson().isBlank()) {
            try {
                com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
                com.fasterxml.jackson.databind.JsonNode itemsArray = om.readTree(event.itemsJson());
                if (itemsArray.isArray() && !itemsArray.isEmpty()) {
                    for (com.fasterxml.jackson.databind.JsonNode itemNode : itemsArray) {
                        int itemId = itemNode.path("itemId").asInt(0);
                        if (itemId <= 0 && itemNode.has("id")) {
                            itemId = itemNode.path("id").asInt(0);
                        }
                        String itemName = itemNode.path("itemName").asText("").trim();
                        if (itemName.isEmpty() && itemNode.has("name")) {
                            itemName = itemNode.path("name").asText("").trim();
                        }
                        String barcode = itemNode.path("barcode").asText("").trim();
                        int qty = Math.max(1, itemNode.path("quantity").asInt(1));
                        double mrpVal = itemNode.path("unitMrp").asDouble(0.0);
                        if (mrpVal <= 0 && itemNode.has("mrp")) {
                            mrpVal = itemNode.path("mrp").asDouble(0.0);
                        }
                        BigDecimal unitMrp = BigDecimal.valueOf(mrpVal);

                        if (itemId <= 0 && !barcode.isEmpty()) {
                            Item resolved = itemDAO.findByBarcode(barcode);
                            if (resolved != null) {
                                itemId = resolved.getId();
                                if (itemName.isEmpty()) itemName = resolved.getName();
                                if (unitMrp.compareTo(BigDecimal.ZERO) <= 0 && resolved.getMrp() != null) {
                                    unitMrp = resolved.getMrp();
                                }
                            }
                        }
                        if (itemId <= 0 && !itemName.isEmpty()) {
                            Item exact = itemDAO.findExactByName(itemName);
                            if (exact != null) {
                                itemId = exact.getId();
                                if (unitMrp.compareTo(BigDecimal.ZERO) <= 0 && exact.getMrp() != null) {
                                    unitMrp = exact.getMrp();
                                }
                            }
                        }

                        if (itemId > 0) {
                            AdvanceOrderItem aoi = new AdvanceOrderItem();
                            aoi.setItemId(itemId);
                            aoi.setItemName(itemName);
                            int variantId = itemNode.path("variantId").asInt(0);
                            if (variantId > 0) {
                                aoi.setVariantId(variantId);
                            }
                            String variantName = itemNode.path("variantName").asText("").trim();
                            if (!variantName.isEmpty()) {
                                aoi.setVariantName(variantName);
                            }
                            aoi.setQuantity(qty);
                            aoi.setUnitMrp(unitMrp);
                            aoiList.add(aoi);
                            computedTotal = computedTotal.add(unitMrp.multiply(BigDecimal.valueOf(qty)));
                        } else {
                            logger.warn("Could not resolve itemId for advance order item '{}' (barcode: '{}')", itemName, barcode);
                        }
                    }
                }
            } catch (Exception ex) {
                logger.error("Error parsing itemsJson from mobile advance order", ex);
            }
        }

        // Fallback to active desktop billItems if no mobile itemsJson was supplied
        if (aoiList.isEmpty()) {
            if (billItems.isEmpty()) {
                if (ws != null) {
                    String emptyMsg = FeatureFlags.isPharmacy()
                            ? "No medicines specified for the advance order."
                            : "No items specified for the advance order.";
                    ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                            "ERROR", m -> m.put("message", emptyMsg)));
                }
                return;
            }
            for (SaleItem si : billItems) {
                AdvanceOrderItem aoi = new AdvanceOrderItem();
                aoi.setItemId(si.getItemId());
                aoi.setItemName(si.getItemName());
                if (si.getVariantId() != null && si.getVariantId() > 0) {
                    aoi.setVariantId(si.getVariantId());
                    aoi.setVariantName(si.getVariantName());
                }
                aoi.setQuantity(si.getQuantity());
                aoi.setUnitMrp(si.getMrp() != null ? si.getMrp() : BigDecimal.ZERO);
                aoiList.add(aoi);
                if (si.getNetAmount() != null) {
                    computedTotal = computedTotal.add(si.getNetAmount());
                }
            }
        }

        final List<AdvanceOrderItem> finalAoiList = aoiList;
        final BigDecimal grandTotal = computedTotal;

        AppExecutor.runTask(new Task<AdvanceOrder>() {
            @Override
            protected AdvanceOrder call() throws Exception {
                // Ensure customer exists or create new
                Customer customer = null;
                if (!customerPhone.isEmpty()) {
                    customer = customerDAO.getCustomerByPhone(customerPhone);
                }
                if (customer == null) {
                    customer = new Customer();
                    customer.setName(customerName);
                    customer.setPhone(customerPhone);
                    try {
                        customerDAO.saveCustomer(customer);
                    } catch (Exception e) {
                        logger.warn("Could not save customer for advance order", e);
                    }
                } else if (!customerName.equalsIgnoreCase(customer.getName()) && !customerName.isBlank()) {
                    customer.setName(customerName);
                    try {
                        customerDAO.saveCustomer(customer);
                    } catch (Exception e) {
                        logger.warn("Could not update customer name", e);
                    }
                }

                // Build AdvanceOrder model
                AdvanceOrder order = new AdvanceOrder();
                if (customer != null && customer.getId() > 0) {
                    order.setCustomerId(customer.getId());
                }
                order.setCustomerName(customerName);
                order.setCustomerPhone(customerPhone);
                order.setDoctorName(event.doctorName() != null && !event.doctorName().isBlank() ? event.doctorName().trim() : "Self");
                order.setPrescriptionNo(event.prescriptionNo() != null ? event.prescriptionNo().trim() : null);

                if (event.requiredByDate() != null && !event.requiredByDate().isBlank()) {
                    try {
                        order.setRequiredByDate(LocalDate.parse(event.requiredByDate().trim()));
                    } catch (Exception ex) {
                        order.setRequiredByDate(LocalDate.now().plusDays(1));
                    }
                } else {
                    order.setRequiredByDate(LocalDate.now().plusDays(1));
                }

                BigDecimal advancePaid = event.advanceAmountPaid() != null && event.advanceAmountPaid() > 0
                        ? BigDecimal.valueOf(event.advanceAmountPaid())
                        : BigDecimal.ZERO;
                order.setAdvanceAmountPaid(advancePaid);
                order.setPaymentMode(event.paymentMode() != null && !event.paymentMode().isBlank() ? event.paymentMode() : "Cash");
                order.setNotes(event.notes() != null && !event.notes().isBlank() ? event.notes().trim() : "Mobile App Order");
                order.setEstimatedTotalAmount(grandTotal);
                order.setItems(finalAoiList);

                String orderNo = advanceOrderDAO.createAdvanceOrder(order);
                if (orderNo == null) {
                    throw new RuntimeException("Failed to save advance order in database.");
                }
                return advanceOrderDAO.getAdvanceOrderByNo(orderNo);
            }

            @Override
            protected void succeeded() {
                AdvanceOrder savedOrder = getValue();
                if (savedOrder == null) {
                    if (ws != null) {
                        ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                                "ERROR", m -> m.put("message", "Failed to retrieve saved advance order.")));
                    }
                    return;
                }

                // Clear POS cart on desktop only if billItems were used
                if (event.itemsJson() == null || event.itemsJson().isBlank()) {
                    resetBillState();
                    broadcastCartState();
                }

                // Generate PDF and WhatsApp message
                String orderNo = savedOrder.getOrderNo();
                double total = savedOrder.getEstimatedTotalAmount() != null ? savedOrder.getEstimatedTotalAmount().doubleValue() : 0.0;
                double advPaid = savedOrder.getAdvanceAmountPaid() != null ? savedOrder.getAdvanceAmountPaid().doubleValue() : 0.0;
                double balance = Math.max(0.0, total - advPaid);

                com.saitech.pos.model.CompanySettings cs =
                        com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
                String businessName = cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()
                        ? cs.getPharmacyName() : "CredaRX Pharmacy";
                String recipientName = savedOrder.getCustomerName() != null && !savedOrder.getCustomerName().isBlank()
                        ? savedOrder.getCustomerName() : "Customer";

                String whatsappMessage = "Dear " + recipientName
                        + ",\n\nYour advance order *" + orderNo + "* has been successfully registered at *" + businessName
                        + "*.\n\nEstimated Total: Rs. " + String.format("%.2f", total)
                        + "\nAdvance Paid: Rs. " + String.format("%.2f", advPaid)
                        + "\nBalance Due: Rs. " + String.format("%.2f", balance)
                        + (savedOrder.getRequiredByDate() != null ? "\nExpected By: " + savedOrder.getRequiredByDate().format(DateTimeFormatter.ofPattern("dd-MMM-yyyy")) : "")
                        + "\n\nPlease find your advance order receipt attached."
                        + "\n\nRegards,\n" + businessName;

                String pdfBase64 = null;
                try {
                    java.io.File pdfFile = PrinterUtil.generateAdvanceOrderPdfTempFile(savedOrder);
                    if (pdfFile != null && pdfFile.exists()) {
                        byte[] fileBytes = java.nio.file.Files.readAllBytes(pdfFile.toPath());
                        pdfBase64 = java.util.Base64.getEncoder().encodeToString(fileBytes);
                    }
                } catch (Exception e) {
                    logger.error("Failed to generate advance order PDF for mobile share", e);
                }

                // Generate thermal receipt text
                StringBuilder sb = new StringBuilder();
                sb.append("      ADVANCE ORDER RECEIPT      \n");
                sb.append("--------------------------------\n");
                sb.append("Order No : ").append(orderNo).append("\n");
                sb.append("Customer : ").append(savedOrder.getCustomerName()).append("\n");
                if (savedOrder.getCustomerPhone() != null && !savedOrder.getCustomerPhone().isBlank()) {
                    sb.append("Phone    : ").append(savedOrder.getCustomerPhone()).append("\n");
                }
                sb.append("Date     : ").append(LocalDate.now().format(DateTimeFormatter.ofPattern("dd-MMM-yyyy"))).append("\n");
                sb.append("--------------------------------\n");
                if (savedOrder.getItems() != null) {
                    for (AdvanceOrderItem itm : savedOrder.getItems()) {
                        double itemTot = (itm.getUnitMrp() != null ? itm.getUnitMrp() : BigDecimal.ZERO)
                                .multiply(BigDecimal.valueOf(itm.getQuantity())).doubleValue();
                        sb.append(String.format("%-18s %3d  %7.2f\n",
                                itm.getItemName().length() > 18 ? itm.getItemName().substring(0, 18) : itm.getItemName(),
                                itm.getQuantity(),
                                itemTot));
                    }
                }
                sb.append("--------------------------------\n");
                sb.append(String.format("Total Amount : Rs. %10.2f\n", total));
                sb.append(String.format("Advance Paid : Rs. %10.2f\n", advPaid));
                sb.append(String.format("Balance Due  : Rs. %10.2f\n", balance));
                sb.append("--------------------------------\n");
                sb.append(" Thank you! Track with Order No \n");

                if (ws != null) {
                    ws.broadcastAdvanceOrderCreated(orderNo, total, advPaid, balance, sb.toString(),
                            pdfBase64, savedOrder.getCustomerName(), savedOrder.getCustomerPhone(), whatsappMessage);
                }

                showScannerNotification("📋 Advance Order created: " + orderNo, true);
            }

            @Override
            protected void failed() {
                logger.error("Failed to create remote advance order", getException());
                if (ws != null) {
                    ws.broadcast(com.saitech.pos.service.ScannerWebSocketServer.buildMessage(
                            "ERROR", m -> m.put("message", "Error: " + getException().getMessage())));
                }
            }
        });
    }

    private void handleMobileBillAcknowledged(com.saitech.pos.event.MobileBillAcknowledgedEvent event) {
        if (activeRemoteCheckoutDeviceId == null
                || activeRemoteInvoiceNo == null
                || !activeRemoteCheckoutDeviceId.equals(event.deviceId())
                || !activeRemoteInvoiceNo.equals(event.invoiceNo())) {
            return;
        }
        Platform.runLater(this::closeRemoteBillUi);
    }

    private void handleMobileBillAction(com.saitech.pos.event.MobileBillActionEvent event) {
        if (com.saitech.pos.service.RemoteBillingSessionService.getInstance().handlesInvoice(event.invoiceNo())) {
            return;
        }
        if (activeRemoteCheckoutDeviceId == null
                || activeRemoteInvoiceNo == null
                || !activeRemoteCheckoutDeviceId.equals(event.deviceId())
                || !activeRemoteInvoiceNo.equals(event.invoiceNo())) {
            return;
        }
        // BILL_ACTION is sent for Print, Share, and Close.  Treat all three
        // identically from the terminal's perspective: the phone has taken
        // ownership of the receipt and both desktop popups can be dismissed.
        Platform.runLater(this::closeRemoteBillUi);
    }

    private void closeRemoteBillUi() {
        Alert billAlert = activeRemoteBillAlert;
        activeRemoteBillAlert = null;
        if (billAlert != null) {
            billAlert.close();
        }
        if (activeRemoteInvoicePreview != null) {
            activeRemoteInvoicePreview.close();
            activeRemoteInvoicePreview = null;
        }
        activeRemoteCheckoutDeviceId = null;
        activeRemoteInvoiceNo = null;
    }

    private void clearPendingRemoteCheckout() {
        if (activeRemoteBillAlert == null) {
            activeRemoteCheckoutDeviceId = null;
            activeRemoteInvoiceNo = null;
        }
    }

    private void showRemoteBillSavedAlert(String message, Alert.AlertType type) {
        Alert alert = new Alert(type);
        alert.setTitle("Bill Saved");
        alert.setHeaderText(null);
        alert.setContentText(message);
        activeRemoteBillAlert = alert;
        alert.setOnHidden(event -> {
            if (activeRemoteBillAlert == alert) {
                activeRemoteBillAlert = null;
                activeRemoteCheckoutDeviceId = null;
                activeRemoteInvoiceNo = null;
                closeRemoteInvoicePreview();
            }
        });
        alert.show();
    }

    private void closeRemoteInvoicePreview() {
        if (activeRemoteInvoicePreview != null) {
            activeRemoteInvoicePreview.close();
            activeRemoteInvoicePreview = null;
        }
    }

    /**
     * Called from {@link #executeSaveTask} after a bill is successfully saved.
     * Broadcasts the invoice number to all paired phones so they show a confirmation.
     */
    void notifyScannerBillSaved(com.saitech.pos.model.SaleInvoice savedInvoice) {
        com.saitech.pos.service.ScannerWebSocketServer ws =
                com.saitech.pos.service.ScannerManager.getInstance().getWsServer();
        if (ws != null) {
            String invoiceNo = savedInvoice.getInvoiceNo() != null ? savedInvoice.getInvoiceNo() : String.valueOf(savedInvoice.getId());
            double grandTotal = savedInvoice.getNetAmount() != null ? savedInvoice.getNetAmount().doubleValue() : 0.0;
            
            StringBuilder sb = new StringBuilder();
            sb.append("🧾 *Invoice:* #").append(invoiceNo).append("\n");
            sb.append("🏢 *CredaERP Pharmacy*\n");
            sb.append("-----------------------\n");
            try {
                // Use the UI's billItems which is still intact at this point
                for (com.saitech.pos.model.SaleItem item : billItems) {
                    sb.append(item.getQuantity()).append("x ").append(item.getItemName())
                      .append(" - Rs.").append(item.getNetAmount()).append("\n");
                }
            } catch (Exception e) {}
            sb.append("-----------------------\n");
            sb.append("💰 *Total:* Rs.").append(String.format("%.2f", grandTotal)).append("\n");
            sb.append("\nThank you for your visit! Have a great day.");
            com.saitech.pos.model.CompanySettings settings =
                    com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            String businessName = settings != null && settings.getPharmacyName() != null
                    && !settings.getPharmacyName().isBlank()
                    ? settings.getPharmacyName() : "Our Store";
            String recipientName = savedInvoice.getCustomerName() != null
                    && !savedInvoice.getCustomerName().isBlank()
                    ? savedInvoice.getCustomerName() : "Customer";
            String whatsappMessage = "Dear " + recipientName
                    + ",\n\nThank you for your purchase at *" + businessName
                    + "*. Please find your invoice attached.\n\nTotal Amount: Rs. "
                    + String.format("%.2f", grandTotal) + "\nInvoice No: " + invoiceNo
                    + "\n\nRegards,\n" + businessName;
            String pdfBase64 = null;
            try {
                java.io.File pdfFile = com.saitech.pos.util.PrinterUtil.generateInvoicePdfTempFile(savedInvoice);
                if (pdfFile != null && pdfFile.exists()) {
                    byte[] fileBytes = java.nio.file.Files.readAllBytes(pdfFile.toPath());
                    pdfBase64 = java.util.Base64.getEncoder().encodeToString(fileBytes);
                }
            } catch (Exception e) {
                logger.error("Failed to generate PDF for mobile share", e);
            }
            
            ws.broadcastBillGenerated(invoiceNo, grandTotal, sb.toString(), pdfBase64,
                    savedInvoice.getCustomerName(), savedInvoice.getCustomerPhone(), whatsappMessage);
        }
    }
}
