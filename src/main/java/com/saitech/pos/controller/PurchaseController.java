package com.saitech.pos.controller;

import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ItemVariantDAO;
import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.service.TaxCalculationService;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.PharmacyQuantityUtil;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.TableFormatUtil;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.model.Vendor;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import javafx.concurrent.Task;
import javafx.animation.PauseTransition;
import javafx.util.Duration;

import org.controlsfx.control.textfield.TextFields;
import javafx.beans.property.SimpleStringProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.geometry.Insets;
import javafx.geometry.Pos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

public class PurchaseController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(PurchaseController.class);
    private static final int VENDOR_LOOKUP_LIMIT = 30;
    private static final int MIN_VENDOR_SEARCH_LENGTH = 2;
    private static final DateTimeFormatter EXPIRY_MONTH_YEAR_FORMATTER = DateTimeFormatter.ofPattern("MM/yy");

    @FXML
    private ComboBox<Vendor> vendorComboBox;
    @FXML
    private ComboBox<String> paymentModeComboBox;
    @FXML
    private ComboBox<String> paymentStatusComboBox;
    @FXML
    private TextField invoiceNoField;
    @FXML
    private DatePicker invoiceDatePicker;
    @FXML
    private Label subtotalLabel;
    @FXML
    private Label taxLabel;
    @FXML
    private TextField otherChargesField;
    @FXML
    private TextField otherChargesReasonField;
    @FXML
    private Label roundOffLabel;
    @FXML
    private ProgressIndicator purchaseProgress;
    @FXML
    private ComboBox<String> taxModeComboBox;
    @FXML
    private Label netTotalLabel;
    @FXML
    private HBox partialPaymentHBox;
    @FXML
    private TextField paidAmountField;
    @FXML
    private Label balanceAmountLabel;
    @FXML
    private Button savePurchaseBtn;
    @FXML
    private Button scanInvoicesBtn;
    @FXML
    private HBox poReferenceBanner;
    @FXML
    private Label poRefLabel;
    @FXML
    private Label poItemsLabel;

    /** Persisted on the receipt so PO fulfilment is explicit, not inferred. */
    private String currentPoReference;

    @FXML
    private TextField itemSearchField;
    @FXML
    private Button newItemBtn;
    @FXML
    private TextField batchField;
    @FXML
    private VBox batchFieldBox;
    @FXML
    private TextField expiryField;
    @FXML
    private VBox expiryFieldBox;
    @FXML
    private TextField qtyField;
    @FXML
    private TextField freeQtyField;
    @FXML
    private TextField netRateField;
    /** Compatibility alias for older automation and integrations. */
    @FXML
    private TextField rateField;
    @FXML
    private TextField mrpField;
    @FXML
    private TextField ptrField;
    @FXML
    private TextField tradeDiscountField;
    @FXML
    private TextField cashDiscountField;
    @FXML
    private TextField vendorMrpDiscountField;
    @FXML
    private TextField cgstPercentField;
    @FXML
    private TextField sgstPercentField;
    @FXML
    private TextField igstPercentField;
    @FXML
    private TextField looseQtyField;
    @FXML
    private Button addPurchaseItemBtn;

    @FXML
    public TableView<PurchaseItem> purchaseTable;
    @FXML
    private TableColumn<PurchaseItem, String> itemNameCol;
    @FXML
    private TableColumn<PurchaseItem, String> batchCol;
    @FXML
    private TableColumn<PurchaseItem, String> expiryCol;
    @FXML
    private TableColumn<PurchaseItem, String> qtyCol;
    @FXML
    private TableColumn<PurchaseItem, String> looseQtyCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> rateCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> mrpCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> ptrCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> discountCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> cgstCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> sgstCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> igstCol;
    @FXML
    private TableColumn<PurchaseItem, BigDecimal> netCol;
    @FXML
    private TableColumn<PurchaseItem, Integer> freeQtyCol;
    @FXML
    private TableColumn<PurchaseItem, Void> actionCol;
    @FXML
    private TabPane procurementTabPane;
    @FXML
    private Label itemRatioLabel;
    @FXML
    private TextField packSizeField;
    @FXML
    private Label purchasePlaceOfSupplyLabel;
    @FXML
    private Label purchaseTaxTypeLabel;

    @FXML
    private ComboBox<String> itcEligibilityComboBox;
    @FXML
    private TableColumn<PurchaseItem, String> itcEligibilityCol;
    @FXML
    private Button variantBtn;
    @FXML
    private Label purchaseSubHeaderLabel;
    @FXML
    private Label ptrLabel;
    @FXML
    private Label tradeDiscLabel;
    @FXML
    private VBox mrpDiscBox;
    @FXML
    private Label entryTipLabel;

    private final TaxCalculationService taxCalculationService = new TaxCalculationService();
    private final SaleDAO saleDAO = new SaleDAO();
    private ItemDAO itemDAO = new ItemDAO();
    private ItemVariantDAO itemVariantDAO = new ItemVariantDAO();
    private VendorDAO vendorDAO = new VendorDAO();
    private PurchaseDAO purchaseDAO = new PurchaseDAO();
    private DayClosureDAO dayClosureDAO = new DayClosureDAO();
    private com.saitech.pos.dao.CompanySettingsDAO companySettingsDAO = new com.saitech.pos.dao.CompanySettingsDAO();
    private com.saitech.pos.dao.TaxDAO taxDAO = new com.saitech.pos.dao.TaxDAO();
    public ObservableList<PurchaseItem> purchaseItems = FXCollections.observableArrayList();
    private Item selectedItem = null;
    private ItemVariant selectedVariant = null;
    private com.saitech.pos.model.Tax defaultTax = null;
    private boolean isItemSelectionActive = false;
    private boolean defaultTaxLoadInProgress = false;
    private Integer pendingDefaultTaxItemId = null;
    private Integer pendingVendorSelectionId = null;
    private boolean isInterstatePurchase = false;
    private boolean itemSearchInternalUpdate = false;
    private boolean purchaseRateManuallyOverridden = false;
    private boolean netRateProgrammaticUpdate = false;
    private final AtomicLong vendorSearchRequestVersion = new AtomicLong();
    private final PauseTransition vendorSearchDebounce = new PauseTransition(Duration.millis(250));
    private boolean vendorEditorInternalUpdate = false;
    private final java.util.function.Consumer<com.saitech.pos.event.ProcurementBarcodeInputEvent> remoteProcurementBarcodeListener =
            this::handleRemoteProcurementBarcode;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        // There is one canonical rate input. Keep the historical field name
        // as an alias so older selectors cannot silently address null.
        if (rateField == null) {
            rateField = netRateField;
        }
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(com.saitech.pos.util.Permission.PURCHASE, procurementTabPane)) return;
        com.saitech.pos.util.EventBus.subscribe(com.saitech.pos.event.ProcurementBarcodeInputEvent.class,
                remoteProcurementBarcodeListener);
        setupTable();
        setupExpiryField();
        setupVendorComboBox();
        loadVendors();
        setupAutoCompletion();
        
        paymentModeComboBox.setItems(FXCollections.observableArrayList("Cash", "Card", "UPI", "Bank Transfer", "Credit"));
        paymentModeComboBox.getSelectionModel().selectFirst();
        
        if (paymentStatusComboBox != null) {
            paymentStatusComboBox.setItems(FXCollections.observableArrayList("Pending", "Paid", "Partially Paid"));
            paymentStatusComboBox.setValue("Paid");
        }
        
        if (itcEligibilityComboBox != null) {
            itcEligibilityComboBox.setItems(FXCollections.observableArrayList("ELIGIBLE", "BLOCKED", "REVERSED"));
            itcEligibilityComboBox.setValue("ELIGIBLE");
        }

        taxModeComboBox.setItems(FXCollections.observableArrayList("Exclusive", "Inclusive"));
        taxModeComboBox.getSelectionModel().select("Inclusive"); // Default to Inclusive

        paymentStatusComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            togglePartialPaymentFields(newVal);
        });

        paidAmountField.textProperty().addListener((obs, oldVal, newVal) -> {
            calculateBalance();
        });

        netRateField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (netRateProgrammaticUpdate || isItemSelectionActive) {
                return;
            }
            purchaseRateManuallyOverridden = newVal != null && !newVal.trim().isEmpty();
            if (purchaseRateManuallyOverridden) {
                try {
                    BigDecimal netRate = new BigDecimal(newVal.trim());
                    String ptrStr = ptrField != null ? ptrField.getText() : null;
                    if (ptrStr != null && !ptrStr.trim().isEmpty() && (tradeDiscountField == null || !tradeDiscountField.isFocused())) {
                        BigDecimal ptr = new BigDecimal(ptrStr.trim());
                        if (ptr.compareTo(BigDecimal.ZERO) > 0) {
                            BigDecimal cgstPct = parseOptionalNonNegativeBigDecimal(cgstPercentField != null ? cgstPercentField.getText() : null, "CGST");
                            BigDecimal sgstPct = parseOptionalNonNegativeBigDecimal(sgstPercentField != null ? sgstPercentField.getText() : null, "SGST");
                            BigDecimal igstPct = parseOptionalNonNegativeBigDecimal(igstPercentField != null ? igstPercentField.getText() : null, "IGST");
                            BigDecimal taxPercent = cgstPct.add(sgstPct).add(igstPct);
                            BigDecimal taxDivisor = BigDecimal.ONE.add(taxPercent.divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP));
                            BigDecimal taxableRate = netRate.divide(taxDivisor, 4, RoundingMode.HALF_UP);
                            if (ptr.compareTo(taxableRate) >= 0) {
                                BigDecimal tradeDisc = ptr.subtract(taxableRate).divide(ptr, 4, RoundingMode.HALF_UP).multiply(new BigDecimal("100"));
                                if (tradeDiscountField != null) {
                                    tradeDiscountField.setText(tradeDisc.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
                                }
                            }
                        }
                    } else if (vendorMrpDiscountField != null && !vendorMrpDiscountField.isFocused()) {
                        String mrpStr = mrpField != null ? mrpField.getText() : null;
                        if (mrpStr != null && !mrpStr.trim().isEmpty()) {
                            BigDecimal mrp = new BigDecimal(mrpStr.trim());
                            if (mrp.compareTo(BigDecimal.ZERO) > 0) {
                                BigDecimal disc = mrp.subtract(netRate).divide(mrp, 4, java.math.RoundingMode.HALF_UP).multiply(new BigDecimal("100"));
                                vendorMrpDiscountField.setText(disc.setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
                            }
                        }
                    }
                } catch (Exception e) {
                    // Ignore while typing
                }
            }
        });

        // Auto-calculate purchase rate when PTR, Trade Discount, MRP, MRP Discount, or Tax changes
        if (ptrField != null) {
            ptrField.textProperty().addListener((obs, oldVal, newVal) -> autoCalculatePurchaseRate());
        }
        if (tradeDiscountField != null) {
            tradeDiscountField.textProperty().addListener((obs, oldVal, newVal) -> autoCalculatePurchaseRate());
        }
        vendorMrpDiscountField.textProperty().addListener((obs, oldVal, newVal) -> autoCalculatePurchaseRate());
        mrpField.textProperty().addListener((obs, oldVal, newVal) -> autoCalculatePurchaseRate());
        cgstPercentField.textProperty().addListener((obs, oldVal, newVal) -> autoCalculatePurchaseRate());
        sgstPercentField.textProperty().addListener((obs, oldVal, newVal) -> autoCalculatePurchaseRate());
        igstPercentField.textProperty().addListener((obs, oldVal, newVal) -> autoCalculatePurchaseRate());

        // Pre-load default tax in the background so screen open is not blocked on a DB call.
        loadDefaultTaxAsync();

        // High-Speed UX: Enter key navigation
        qtyField.setOnAction(e -> addPurchaseItem());
        setupItemEntryKeyboardFlow();

        // Auto-calculate Pcs = Qty × Ratio whenever qty changes
        qtyField.textProperty().addListener((obs, oldVal, newVal) -> autoCalculatePcs());

        // Update totals when other charges or discount change
        otherChargesField.textProperty().addListener((obs, oldVal, newVal) -> updateTotals());
        cashDiscountField.textProperty().addListener((obs, oldVal, newVal) -> updateTotals());

        // Initialize with a new purchase
        newPurchase();
        applyCapabilityGuards();
    }

    private void handleRemoteProcurementBarcode(com.saitech.pos.event.ProcurementBarcodeInputEvent event) {
        if (event == null || itemSearchField == null || itemSearchField.isDisabled()) return;
        itemSearchInternalUpdate = true;
        itemSearchField.setText(event.barcode());
        itemSearchInternalUpdate = false;
        itemSearchField.requestFocus();
        itemSearchField.positionCaret(itemSearchField.getText().length());
        try {
            Item existing = itemDAO.findByBarcode(event.barcode());
            if (existing == null && !FeatureFlags.isPharmacy()) {
                com.saitech.pos.model.VariantResolution variant = itemDAO.findVariantByBarcode(event.barcode());
                existing = variant != null ? variant.getItem() : null;
            }
            if (existing == null) {
                handleCreateNewItem();
            } else {
                onItemSelected(existing);
            }
        } catch (Exception e) {
            logger.warn("Mobile procurement barcode lookup failed for {}: {}", event.barcode(), e.getMessage());
            handleItemSelection();
        }
    }

    private void applyCapabilityGuards() {
        boolean batchTrackingRequired = Capabilities.requiresBatchTracking();
        boolean expiryTrackingRequired = Capabilities.requiresExpiryTracking();
        boolean variantsSupported = Capabilities.supportsVariants();

        if (batchFieldBox != null) {
            batchFieldBox.setVisible(batchTrackingRequired);
            batchFieldBox.setManaged(batchTrackingRequired);
        }
        if (expiryFieldBox != null) {
            expiryFieldBox.setVisible(expiryTrackingRequired);
            expiryFieldBox.setManaged(expiryTrackingRequired);
        }
        if (batchCol != null) {
            batchCol.setVisible(batchTrackingRequired);
        }
        if (expiryCol != null) {
            expiryCol.setVisible(expiryTrackingRequired);
        }
        if (variantBtn != null) {
            variantBtn.setVisible(variantsSupported);
            variantBtn.setManaged(variantsSupported);
        }

        boolean isPharmacy = FeatureFlags.isPharmacy();
        if (purchaseSubHeaderLabel != null) {
            purchaseSubHeaderLabel.setText(isPharmacy
                    ? "Log vendor bills and update inventory batches"
                    : "Log supplier bills and update stock & variants");
        }
        if (ptrLabel != null) {
            ptrLabel.setText(isPharmacy ? "PTR (ex-GST)" : "COST RATE (ex-GST)");
        }
        if (ptrCol != null) {
            ptrCol.setText(isPharmacy ? "PTR" : "Cost Rate");
        }
        if (tradeDiscLabel != null) {
            tradeDiscLabel.setText(isPharmacy ? "TRADE DISC%" : "DISC %");
        }
        if (mrpDiscBox != null) {
            mrpDiscBox.setVisible(isPharmacy);
            mrpDiscBox.setManaged(isPharmacy);
        }
        if (entryTipLabel != null) {
            entryTipLabel.setText(isPharmacy
                    ? "💡 Branded/Ethical: Enter PTR & Trade Disc % → calculates Taxable Rate & Net Rate. Generic/PCD: Enter MRP & MRP Disc %. Or enter Net Rate directly from distributor bill."
                    : "💡 Enter Cost Rate (ex-GST) & Disc % — or enter Net Rate (incl. GST) directly from supplier bill. Use 'Sizes / Matrix' for multi-size bulk entry.");
        }
    }

    private void setupItemEntryKeyboardFlow() {
        if (sgstPercentField != null) {
            sgstPercentField.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.TAB && !event.isShiftDown()) {
                    focusAddPurchaseButton();
                    event.consume();
                }
            });
            sgstPercentField.setOnAction(event -> focusAddPurchaseButton());
        }

        if (addPurchaseItemBtn != null) {
            addPurchaseItemBtn.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
                if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                    addPurchaseItem();
                    event.consume();
                }
            });
        }
    }

    private void focusAddPurchaseButton() {
        if (addPurchaseItemBtn == null) {
            return;
        }
        Platform.runLater(() -> {
            addPurchaseItemBtn.requestFocus();
            addPurchaseItemBtn.arm();
            addPurchaseItemBtn.disarm();
        });
    }

    private void autoCalculatePurchaseRate() {
        if (isItemSelectionActive || purchaseRateManuallyOverridden) {
            return;
        }
        try {
            BigDecimal cgstPct = parseOptionalNonNegativeBigDecimal(cgstPercentField != null ? cgstPercentField.getText() : null, "CGST");
            BigDecimal sgstPct = parseOptionalNonNegativeBigDecimal(sgstPercentField != null ? sgstPercentField.getText() : null, "SGST");
            BigDecimal igstPct = parseOptionalNonNegativeBigDecimal(igstPercentField != null ? igstPercentField.getText() : null, "IGST");
            BigDecimal taxPercent = cgstPct.add(sgstPct).add(igstPct);
            BigDecimal taxMultiplier = BigDecimal.ONE.add(taxPercent.divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP));

            String ptrText = ptrField != null ? ptrField.getText() : null;
            if (ptrText != null && !ptrText.trim().isEmpty()) {
                BigDecimal ptr = new BigDecimal(ptrText.trim());
                if (ptr.compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal tradeDisc = tradeDiscountField != null ? parseOptionalPercent(tradeDiscountField.getText(), "Trade discount") : BigDecimal.ZERO;
                    BigDecimal discMultiplier = new BigDecimal("100").subtract(tradeDisc).divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
                    BigDecimal taxableRate = ptr.multiply(discMultiplier);
                    BigDecimal netRate = taxableRate.multiply(taxMultiplier);
                    setNetRateFieldValue(netRate.setScale(2, RoundingMode.HALF_UP).toPlainString(), false);
                    return;
                }
            }

            String mrpText = mrpField != null ? mrpField.getText() : null;
            if (mrpText == null || mrpText.trim().isEmpty()) {
                setNetRateFieldValue("", false);
                return;
            }

            BigDecimal mrp = new BigDecimal(mrpText.trim());
            if (mrp.compareTo(BigDecimal.ZERO) <= 0) {
                setNetRateFieldValue("", false);
                return;
            }

            BigDecimal vendorDiscount = parseOptionalPercent(vendorMrpDiscountField != null ? vendorMrpDiscountField.getText() : null, "Vendor MRP discount");

            // Show inclusive net rate (what pharmacy actually pays vendor)
            BigDecimal netRate = netRateFromMrp(mrp, vendorDiscount);
            setNetRateFieldValue(netRate.setScale(2, RoundingMode.HALF_UP).toPlainString(), false);
        } catch (Exception e) {
            // Only log, don't show alert during auto-calc as user might be mid-typing
            logger.debug("Auto-calculation skip: " + e.getMessage());
        }
    }

    // Procurement Handlers
    @FXML
    private void handlePurchaseOrder() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/shortage.fxml"));
            VBox page = loader.load();
            Stage stage = new Stage();
            String planningTitle = FeatureFlags.isPharmacy() ? "Shortage / Procurement Planning" : "Shortage / Purchase Planning";
            stage.setTitle(planningTitle);
            stage.initModality(Modality.WINDOW_MODAL);
            stage.initOwner(purchaseTable.getScene().getWindow());
            stage.setScene(UiUtil.createStyledScene(getClass(), page));
            stage.show();
        } catch (Exception e) {
            logger.error("Error opening Shortage UI", e);
            showAlert("Error", "Could not open Shortage management: " + e.getMessage());
        }
    }

    @FXML
    private void handlePurchaseReturn() {
        if (!dayClosureDAO.hasActiveShift()) {
            MainController.showShiftRequiredAndOpenDayClosure(dayClosureDAO.getTransactionBlockMessage());
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/purchase_return.fxml"));
            Parent page = loader.load();
            Stage dialogStage = new Stage();
            String returnTitle = FeatureFlags.isPharmacy() ? "Procurement Return / Debit Note" : "Purchase Return / Debit Note";
            dialogStage.setTitle(returnTitle);
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(purchaseTable.getScene().getWindow());
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Purchase Return", e);
            String errorPrefix = FeatureFlags.isPharmacy() ? "Procurement" : "Purchase";
            showAlert("Error", "Could not open " + errorPrefix + " Return: " + e.getMessage());
        }
    }

    @FXML
    private void handleDebitNote() {
        if (!dayClosureDAO.hasActiveShift()) {
            MainController.showShiftRequiredAndOpenDayClosure(dayClosureDAO.getTransactionBlockMessage());
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/debit_note.fxml"));
            Parent page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Debit Note");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            dialogStage.initOwner(purchaseTable.getScene().getWindow());
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Debit Note", e);
            showAlert("Error", "Could not open Debit Note: " + e.getMessage());
        }
    }

    @FXML
    private void handleInvoiceRegister() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/purchase_invoice_history.fxml"));
            Parent page = loader.load();
            String title = FeatureFlags.isPharmacy() ? "Procurement Invoice Register" : "Purchase Invoice Register";
            contentAreaLoad(title, page);
        } catch (Exception e) {
            logger.error("Error opening Invoice Register", e);
            showAlert("Error", "Could not open Invoice Register: " + e.getMessage());
        }
    }

    @FXML
    private void handleReturnRegister() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/purchase_return_history.fxml"));
            Parent page = loader.load();
            String title = FeatureFlags.isPharmacy() ? "Procurement Adjustment Register" : "Purchase Adjustment Register";
            contentAreaLoad(title, page);
        } catch (Exception e) {
            logger.error("Error opening Return Register", e);
            showAlert("Error", "Could not open Return Register: " + e.getMessage());
        }
    }

    @FXML
    private void handleOrderRegister() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/purchase_order_history.fxml"));
            Parent page = loader.load();
            String title = FeatureFlags.isPharmacy() ? "Procurement Order Register" : "Purchase Order Register";
            contentAreaLoad(title, page);
        } catch (Exception e) {
            logger.error("Error opening Order Register", e);
            showAlert("Error", "Could not open Order Register: " + e.getMessage());
        }
    }

    @FXML
    private void handleVendorPayment() {
        if (!dayClosureDAO.hasActiveShift()) {
            MainController.showShiftRequiredAndOpenDayClosure(dayClosureDAO.getTransactionBlockMessage());
            return;
        }
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/vendor_payment.fxml"));
            Parent page = loader.load();
            Stage stage = new Stage();
            stage.setTitle("Vendor Payment");
            stage.initModality(Modality.WINDOW_MODAL);
            stage.initOwner(purchaseTable.getScene().getWindow());
            stage.setScene(UiUtil.createStyledScene(getClass(), page));
            stage.showAndWait();
        } catch (Exception e) {
            logger.error("Error opening Vendor Payment", e);
            showAlert("Error", "Could not open Vendor Payment: " + e.getMessage());
        }
    }

    @FXML
    private void handleVendorMaster() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/vendor.fxml"));
            Parent page = loader.load();
            contentAreaLoad("Vendor Master", page);
        } catch (Exception e) {
            logger.error("Error opening Vendor Master", e);
            showAlert("Error", "Could not open Vendor Master: " + e.getMessage());
        }
    }

    private void contentAreaLoad(String title, Parent page) {
        Stage stage = new Stage();
        stage.initModality(Modality.WINDOW_MODAL);
        stage.initOwner(purchaseTable.getScene().getWindow());
        stage.setTitle(title);
        Scene scene = UiUtil.createStyledScene(getClass(), page);
        stage.setScene(scene);
        stage.show();
    }

    private void setupTable() {
        TableFormatUtil.configureStandardTable(purchaseTable);
        purchaseTable.setItems(purchaseItems);

        // Proportional binding for columns
        purchaseTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        
        itemNameCol.setPrefWidth(250);
        batchCol.setPrefWidth(100);
        expiryCol.setPrefWidth(90);
        qtyCol.setMinWidth(40);
        qtyCol.setPrefWidth(60);
        looseQtyCol.setMinWidth(40);
        looseQtyCol.setPrefWidth(60);
        freeQtyCol.setMinWidth(40);
        freeQtyCol.setPrefWidth(60);
        mrpCol.setPrefWidth(90);
        rateCol.setPrefWidth(90);
        cgstCol.setMinWidth(40);
        cgstCol.setPrefWidth(60);
        sgstCol.setMinWidth(40);
        sgstCol.setPrefWidth(60);
        igstCol.setMinWidth(40);
        igstCol.setPrefWidth(60);
        itcEligibilityCol.setMinWidth(40);
        itcEligibilityCol.setPrefWidth(60);
        netCol.setPrefWidth(100);
        
        actionCol.setMinWidth(35);
        actionCol.setPrefWidth(35);
        actionCol.setMaxWidth(35);

        com.saitech.pos.model.ColumnType textType = com.saitech.pos.model.ColumnType.TEXT;
        TableFormatUtil.setupRichCellFactory(itemNameCol, textType);

        if (!purchaseTable.getStyleClass().contains("entry-ledger-table")) {
            purchaseTable.getStyleClass().add("entry-ledger-table");
        }

        // Table Columns Mapping
        itemNameCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getItemName() != null ?
                        cellData.getValue().getItemName() : ""));
        
        itemNameCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    PurchaseItem pi = getTableView().getItems().get(getIndex());
                    VBox vBox = new VBox(1);
                    vBox.setAlignment(Pos.CENTER_LEFT);
                    vBox.setPadding(new Insets(0, 5, 0, 5));
                    Label nameLbl = new Label(pi.getItemName());
                    nameLbl.setStyle("-fx-font-weight: bold;");
                    nameLbl.setWrapText(true);
                    Label genericLbl = new Label(pi.getGenericName());
                    genericLbl.setStyle("-fx-font-size: 10px; -fx-text-fill: gray; -fx-font-style: italic;");
                    genericLbl.setWrapText(true);
                    
                    if (pi.getGenericName() != null && !pi.getGenericName().isEmpty()) {
                        vBox.getChildren().addAll(nameLbl, genericLbl);
                    } else {
                        vBox.getChildren().add(nameLbl);
                    }
                    setGraphic(vBox);
                }
            }
        });


        batchCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty(cellData.getValue().getBatchNo()));
        batchCol.setStyle("-fx-alignment: CENTER;");

        expiryCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getExpiryDate() != null ?
                        formatExpiryMonthYear(cellData.getValue().getExpiryDate()) : ""));
        expiryCol.setStyle("-fx-alignment: CENTER;");
        qtyCol.setCellValueFactory(cellData -> {
            PurchaseItem pi = cellData.getValue();
            BigDecimal ratio = pi.getUnitRatio();
            if (ratio != null && ratio.compareTo(BigDecimal.valueOf(100)) >= 0) {
                BigDecimal effPacks = effectivePacks(pi).stripTrailingZeros();
                return new SimpleStringProperty(effPacks.toPlainString());
            }
            return new SimpleStringProperty(String.valueOf(pi.getTotalPieces()));
        });
        qtyCol.setStyle("-fx-alignment: CENTER; -fx-font-weight: bold;");
        looseQtyCol.setCellValueFactory(cellData -> {
            BigDecimal ratio = cellData.getValue().getUnitRatio();
            return new javafx.beans.property.SimpleStringProperty(ratio != null ? ratio.stripTrailingZeros().toPlainString() : "1");
        });
        looseQtyCol.setStyle("-fx-alignment: CENTER; -fx-text-fill: -t-text-muted;");
        freeQtyCol.setCellValueFactory(new PropertyValueFactory<>("freeQuantity"));
        freeQtyCol.setStyle("-fx-alignment: CENTER;");
        rateCol.setCellValueFactory(new PropertyValueFactory<>("purchaseRate"));
        rateCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        rateCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                } else {
                    PurchaseItem pi = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                            ? getTableView().getItems().get(getIndex()) : null;
                    BigDecimal val = pi != null && pi.getPurchaseRate() != null ? pi.getPurchaseRate() : item;
                    setText(val != null ? String.format("%.2f", val) : "0.00");
                }
            }
        });

        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        mrpCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        mrpCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                } else {
                    PurchaseItem pi = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                            ? getTableView().getItems().get(getIndex()) : null;
                    BigDecimal val = pi != null && pi.getMrp() != null ? pi.getMrp() : item;
                    setText(val != null ? String.format("%.2f", val) : "0.00");
                }
            }
        });

        if (ptrCol != null) {
            ptrCol.setCellValueFactory(new PropertyValueFactory<>("ptr"));
            ptrCol.setStyle("-fx-alignment: CENTER-RIGHT;");
            ptrCol.setCellFactory(col -> new TableCell<>() {
                @Override
                protected void updateItem(BigDecimal item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty) {
                        setText(null);
                    } else {
                        PurchaseItem pi = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                                ? getTableView().getItems().get(getIndex()) : null;
                        BigDecimal val = pi != null && pi.getPtr() != null ? pi.getPtr() : item;
                        setText(val != null && val.compareTo(BigDecimal.ZERO) > 0 ? String.format("%.2f", val) : "-");
                    }
                }
            });
        }

        purchaseTable.setEditable(true);
        for (TableColumn<PurchaseItem, ?> col : purchaseTable.getColumns()) {
            col.setEditable(false);
        }

        if (discountCol != null) {
            discountCol.setEditable(true);
            discountCol.setCellValueFactory(new PropertyValueFactory<>("discountPercent"));
            discountCol.setStyle("-fx-alignment: CENTER-RIGHT; -fx-font-weight: bold;");
            discountCol.setCellFactory(col -> new TableCell<>() {
                private final TextField editField = new TextField();
                private boolean canceling = false;
                private boolean committing = false;

                {
                    editField.setStyle("-fx-alignment: CENTER-RIGHT; -fx-padding: 2 4;");
                    editField.setOnAction(e -> commitFromField());
                    editField.setOnKeyPressed(e -> {
                        if (e.getCode() == KeyCode.ESCAPE) {
                            canceling = true;
                            cancelEdit();
                            e.consume();
                        }
                    });
                    editField.focusedProperty().addListener((obs, wasFocused, isNowFocused) -> {
                        if (!isNowFocused && isEditing() && !canceling && !committing) {
                            commitFromField();
                        }
                    });
                    setOnMouseClicked(event -> {
                        if (!isEmpty() && !isEditing() && event.getButton() == javafx.scene.input.MouseButton.PRIMARY) {
                            int rowIdx = getIndex();
                            Platform.runLater(() -> {
                                TableView<PurchaseItem> tv = getTableView();
                                if (tv != null && rowIdx >= 0 && rowIdx < tv.getItems().size() && !isEditing()) {
                                    tv.edit(rowIdx, getTableColumn());
                                }
                            });
                        }
                    });
                }

                private String formatDisplay(BigDecimal val) {
                    return (val != null && val.compareTo(BigDecimal.ZERO) > 0)
                            ? String.format("%.2f%%", val)
                            : "-";
                }

                private void commitFromField() {
                    if (committing || !isEditing()) {
                        return;
                    }
                    committing = true;
                    try {
                        BigDecimal parsed = parseEditableDiscountPercent(editField.getText());
                        commitEdit(parsed);
                    } catch (IllegalArgumentException ex) {
                        canceling = true;
                        cancelEdit();
                        Platform.runLater(() -> showAlert("Validation Error", ex.getMessage()));
                    } finally {
                        committing = false;
                    }
                }

                @Override
                public void startEdit() {
                    if (!isEditable() || !getTableView().isEditable() || !getTableColumn().isEditable()) {
                        return;
                    }
                    super.startEdit();
                    canceling = false;
                    committing = false;
                    PurchaseItem pi = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                            ? getTableView().getItems().get(getIndex()) : null;
                    BigDecimal current = pi != null && pi.getDiscountPercent() != null ? pi.getDiscountPercent() : BigDecimal.ZERO;
                    editField.setText(current.compareTo(BigDecimal.ZERO) > 0
                            ? current.stripTrailingZeros().toPlainString()
                            : "");
                    setText(null);
                    setGraphic(editField);
                    Platform.runLater(() -> {
                        editField.requestFocus();
                        editField.selectAll();
                    });
                }

                @Override
                public void cancelEdit() {
                    super.cancelEdit();
                    PurchaseItem pi = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                            ? getTableView().getItems().get(getIndex()) : null;
                    setGraphic(null);
                    setText(formatDisplay(pi != null ? pi.getDiscountPercent() : getItem()));
                }

                @Override
                protected void updateItem(BigDecimal item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty) {
                        setText(null);
                        setGraphic(null);
                        setTooltip(null);
                        setCursor(javafx.scene.Cursor.DEFAULT);
                    } else if (isEditing()) {
                        setText(null);
                        setGraphic(editField);
                    } else {
                        PurchaseItem pi = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                                ? getTableView().getItems().get(getIndex()) : null;
                        BigDecimal val = pi != null && pi.getDiscountPercent() != null ? pi.getDiscountPercent() : item;
                        setGraphic(null);
                        setText(formatDisplay(val));
                        setCursor(javafx.scene.Cursor.HAND);
                        if (getTooltip() == null) {
                            setTooltip(new Tooltip("Click to edit item Disc%"));
                        }
                    }
                }
            });
            discountCol.setOnEditCommit(event -> {
                PurchaseItem pi = event.getRowValue();
                if (pi == null) {
                    return;
                }
                applyLineItemDiscountPercent(pi, event.getNewValue());
                updateTotals();
            });
        }

        cgstCol.setCellValueFactory(new PropertyValueFactory<>("cgstAmount"));
        cgstCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        cgstCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                } else {
                    PurchaseItem pi = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                            ? getTableView().getItems().get(getIndex()) : null;
                    BigDecimal val = pi != null && pi.getCgstAmount() != null ? pi.getCgstAmount() : item;
                    setText(val != null ? String.format("%.2f", val) : "0.00");
                }
            }
        });

        sgstCol.setCellValueFactory(new PropertyValueFactory<>("sgstAmount"));
        sgstCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        sgstCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                } else {
                    PurchaseItem pi = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                            ? getTableView().getItems().get(getIndex()) : null;
                    BigDecimal val = pi != null && pi.getSgstAmount() != null ? pi.getSgstAmount() : item;
                    setText(val != null ? String.format("%.2f", val) : "0.00");
                }
            }
        });

        igstCol.setCellValueFactory(new PropertyValueFactory<>("igstAmount"));
        igstCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        igstCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                } else {
                    PurchaseItem pi = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                            ? getTableView().getItems().get(getIndex()) : null;
                    BigDecimal val = pi != null && pi.getIgstAmount() != null ? pi.getIgstAmount() : item;
                    setText(val != null ? String.format("%.2f", val) : "0.00");
                }
            }
        });
        
        itcEligibilityCol.setCellValueFactory(new PropertyValueFactory<>("itcEligibility"));
        itcEligibilityCol.setStyle("-fx-alignment: CENTER;");

        netCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        netCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        netCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setText(null);
                } else {
                    PurchaseItem pi = (getIndex() >= 0 && getIndex() < getTableView().getItems().size())
                            ? getTableView().getItems().get(getIndex()) : null;
                    BigDecimal val = pi != null && pi.getNetAmount() != null ? pi.getNetAmount() : item;
                    setText(val != null ? String.format("%.2f", val) : "0.00");
                }
            }
        });

        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button deleteBtn = new Button("✖");
            {
                deleteBtn.setStyle(
                        "-fx-background-color: #EF4444; -fx-text-fill: white; -fx-padding: 3 4; -fx-cursor: hand; -fx-font-size: 10px;");
                deleteBtn.setOnAction(evt -> {
                    PurchaseItem item = getTableView().getItems().get(getIndex());
                    purchaseItems.remove(item);
                    updateTotals();
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : deleteBtn);
            }
        });
    }

    private void setupExpiryField() {
        if (expiryField == null) {
            return;
        }
        expiryField.setTextFormatter(new TextFormatter<>(change -> {
            String newText = change.getControlNewText();
            if (newText == null || newText.isEmpty()) {
                return change;
            }
            String digitsOnly = newText.replaceAll("[^0-9]", "");
            if (digitsOnly.length() > 4) {
                return null;
            }
            String formatted = digitsOnly.length() <= 2
                    ? digitsOnly
                    : digitsOnly.substring(0, 2) + "/" + digitsOnly.substring(2);
            change.setRange(0, change.getControlText().length());
            change.setText(formatted);
            change.setCaretPosition(formatted.length());
            change.setAnchor(formatted.length());
            return change;
        }));
        expiryField.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused) {
                normalizeExpiryFieldDisplay();
            }
        });
        expiryField.setOnAction(event -> {
            normalizeExpiryFieldDisplay();
            qtyField.requestFocus();
        });
    }

    private void normalizeExpiryFieldDisplay() {
        if (expiryField == null || expiryField.getText() == null || expiryField.getText().isBlank()) {
            return;
        }
        try {
            expiryField.setText(formatExpiryMonthYear(parseExpiryMonthYear(expiryField.getText())));
        } catch (IllegalArgumentException ignored) {
            // Preserve the typed value; validation alerts are shown only when saving the line item.
        }
    }

    private void loadVendors() {
        loadVendorOptions("");
    }

    private void loadVendorOptions(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (!query.isEmpty() && query.length() < MIN_VENDOR_SEARCH_LENGTH) {
            return;
        }

        long requestVersion = vendorSearchRequestVersion.incrementAndGet();
        if (vendorComboBox.getItems().isEmpty() && query.isEmpty()) {
            vendorComboBox.setPromptText("Loading vendors...");
        }

        Task<List<Vendor>> loadTask = new Task<>() {
            @Override
            protected List<Vendor> call() throws Exception {
                if (query.isEmpty()) {
                    return vendorDAO.getVendorsPage(null, 0, VENDOR_LOOKUP_LIMIT);
                }
                return vendorDAO.searchVendors(query, VENDOR_LOOKUP_LIMIT);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != vendorSearchRequestVersion.get()) {
                    return;
                }
                Vendor currentSelection = vendorComboBox.getValue();
                List<Vendor> options = new ArrayList<>(getValue());
                mergeVendorOption(options, currentSelection);
                vendorComboBox.setItems(FXCollections.observableArrayList(options));
                if (currentSelection != null) {
                    selectVendor(upsertVendorOption(currentSelection));
                }
                vendorComboBox.setPromptText("Select Vendor");
                applyPendingVendorSelection();
                if (vendorComboBox.getEditor().isFocused() && !vendorComboBox.getItems().isEmpty() && !vendorComboBox.isShowing()) {
                    vendorComboBox.show();
                }
            }

            @Override
            protected void failed() {
                if (requestVersion != vendorSearchRequestVersion.get()) {
                    return;
                }
                vendorComboBox.setPromptText("Select Vendor");
                logger.error("Failed to load vendors", getException());
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void loadDefaultTaxAsync() {
        if (defaultTax != null || defaultTaxLoadInProgress) {
            return;
        }

        defaultTaxLoadInProgress = true;
        Task<com.saitech.pos.model.Tax> loadTask = new Task<>() {
            @Override
            protected com.saitech.pos.model.Tax call() throws Exception {
                return taxDAO.getDefaultTax();
            }

            @Override
            protected void succeeded() {
                defaultTaxLoadInProgress = false;
                defaultTax = getValue();
                if (defaultTax != null) {
                    logger.info("Default tax loaded: {} ({}%)", defaultTax.getName(), defaultTax.getPercentage());
                    applyPendingDefaultTaxIfNeeded();
                } else {
                    logger.warn("No default tax configured in Tax master.");
                }
            }

            @Override
            protected void failed() {
                defaultTaxLoadInProgress = false;
                logger.error("Error loading default tax", getException());
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void setupVendorComboBox() {
        vendorComboBox.setEditable(true);
        vendorComboBox.getEditor().setPromptText("Type vendor name or phone");
        vendorSearchDebounce.setOnFinished(event -> loadVendorOptions(vendorComboBox.getEditor().getText()));

        vendorComboBox.setConverter(new StringConverter<Vendor>() {
            @Override
            public String toString(Vendor v) {
                return v == null ? "" : v.getName();
            }

            @Override
            public Vendor fromString(String string) {
                if (string == null || string.trim().isEmpty()) {
                    return null;
                }
                return vendorComboBox.getItems().stream()
                        .filter(v -> v.getName() != null && v.getName().equalsIgnoreCase(string.trim()))
                        .findFirst()
                        .orElse(null);
            }
        });

        vendorComboBox.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Vendor item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.getName());
            }
        });

        vendorComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                syncVendorEditorText(newVal.getName());
            }
        });

        vendorComboBox.getEditor().textProperty().addListener((obs, oldText, newText) -> {
            if (vendorEditorInternalUpdate) {
                return;
            }
            Vendor selected = vendorComboBox.getValue();
            String trimmed = newText == null ? "" : newText.trim();
            if (selected != null && selected.getName() != null && selected.getName().equalsIgnoreCase(trimmed)) {
                return;
            }
            if (selected != null) {
                vendorComboBox.getSelectionModel().clearSelection();
            }
            if (trimmed.isEmpty() || trimmed.length() >= MIN_VENDOR_SEARCH_LENGTH) {
                vendorSearchDebounce.playFromStart();
            }
            if (!vendorComboBox.isShowing() && vendorComboBox.getEditor().isFocused() && !vendorComboBox.isDisabled()) {
                vendorComboBox.show();
            }
        });

        vendorComboBox.getEditor().focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused) {
                String text = vendorComboBox.getEditor().getText();
                Vendor current = vendorComboBox.getValue();
                
                // If text is empty, clear the selection
                if (text == null || text.trim().isEmpty()) {
                    vendorComboBox.setValue(null);
                    syncVendorEditorText("");
                    return;
                }
                
                // If matches current selection, perfect
                if (current != null && current.getName() != null && current.getName().equalsIgnoreCase(text.trim())) {
                    return;
                }
                
                // Try to find a new match
                Vendor match = findVendorMatch(vendorComboBox.getItems(), text);
                if (match != null) {
                    selectVendor(match);
                } else if (current != null) {
                    // Critical Fix: If we already have a selection, and user clicks away without a clear match,
                    // revert text to the selected vendor's name instead of clearing the whole selection.
                    syncVendorEditorText(current.getName());
                } else {
                    // No match and no prior selection
                    vendorComboBox.setValue(null);
                    syncVendorEditorText("");
                }
            }
        });
    }

    private static class ItemSuggestion {
        Item item;
        String displayText;
        ItemSuggestion(Item item, String displayText) {
            this.item = item;
            this.displayText = displayText;
        }
        @Override
        public String toString() {
            return displayText;
        }
    }

    private void setupAutoCompletion() {
        invoiceDatePicker.setValue(LocalDate.now());
        itemSearchField.textProperty().addListener((obs, oldText, newText) -> {
            if (itemSearchInternalUpdate || selectedItem == null) {
                return;
            }
            if (!itemSearchField.isFocused()) {
                return;
            }
            String currentText = newText == null ? "" : newText.trim();
            if (!isSelectedItemDisplayText(currentText, selectedItem)) {
                selectedItem = null;
            }
        });

        // Basic auto-complete logic using robust Item wrapper
        org.controlsfx.control.textfield.AutoCompletionBinding<ItemSuggestion> binding = TextFields
                .bindAutoCompletion(itemSearchField, param -> {
                    return itemDAO.searchItems(param.getUserText()).stream()
                            .map(item -> {
                                StringBuilder sb = new StringBuilder(item.getName());
                                String generic = item.getGenericName();
                                if (generic != null && !generic.trim().isEmpty()) {
                                    sb.append(" [").append(generic.trim()).append("]");
                                }
                                String barcode = item.getBarcode();
                                if (barcode != null && !barcode.trim().isEmpty()) {
                                    sb.append(" (").append(barcode.trim()).append(")");
                                }
                                return new ItemSuggestion(item, sb.toString());
                            })
                            .collect(java.util.stream.Collectors.toList());
                });

        // Trigger item selection when a suggestion is clicked - 100% accurate object binding
        binding.setOnAutoCompleted(event -> {
            if (event.getCompletion() != null && event.getCompletion().item != null) {
                // Ensure UI operations are on FX Application Thread if needed, though this event is already on it
                onItemSelected(event.getCompletion().item);
            }
        });

        // Also trigger when user presses Enter without selecting from dropdown
        itemSearchField.setOnAction(event -> handleItemSelection());
    }

    @FXML
    private void handleNewVendor() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/vendor_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            dialogStage.setTitle("Add New Vendor");
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            UiUtil.configureResponsiveModal(dialogStage, vendorComboBox.getScene().getWindow(), 750, 650);

            VendorFormController controller = loader.getController();
            dialogStage.showAndWait();

            if (controller.isSaveClicked()) {
                loadVendors();
            }
        } catch (Exception e) {
            logger.error("Error opening Vendor Form", e);
            showAlert("Error", "Could not open form: " + e.getMessage());
        }
    }

    private void handleItemSelection() {
        String input = itemSearchField.getText();
        if (input == null || input.isEmpty())
            return;

        setUIBusy(true);

        Task<Item> lookupTask = new Task<>() {
            private java.util.List<Item> multipleItemsResult = null;
            private ItemVariant scannedVariant = null;

            @Override
            protected Item call() throws Exception {
                // Try barcode first
                if (input.contains("(") && input.endsWith(")")) {
                    String barcode = input.substring(input.lastIndexOf("(") + 1, input.lastIndexOf(")"));
                    Item item = itemDAO.findByBarcode(barcode);
                    if (item != null) return item;
                }

                Item item = itemDAO.findByBarcode(input);
                if (item != null) return item;

                if (!FeatureFlags.isPharmacy()) {
                    com.saitech.pos.model.VariantResolution res = itemDAO.findVariantByBarcode(input);
                    if (res != null && res.getItem() != null) {
                        scannedVariant = res.getVariant();
                        return res.getItem();
                    }
                }

                java.util.List<Item> items = itemDAO.searchItems(input);
                if (items.isEmpty()) return null;
                if (items.size() == 1) return items.get(0);

                multipleItemsResult = items;
                return null;
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                Item item = getValue();
                if (item != null) {
                    if (scannedVariant != null) {
                        onItemSelected(item, true);
                        selectedVariant = scannedVariant;
                        setItemSearchDisplaySafe(buildSelectedItemDisplay(item) + " [" + scannedVariant.getVariantName() + "]");
                        applySelectedVariantPricing(item, scannedVariant);
                        qtyField.requestFocus();
                    } else {
                        onItemSelected(item);
                    }
                } else if (multipleItemsResult != null) {
                    showItemSelectionDialog(multipleItemsResult);
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error looking up item", getException());
            }
        };
        AppExecutor.runTask(lookupTask);
    }

    static BigDecimal resolveDefaultExGstCostRate(Item item, BigDecimal taxMultiplier, boolean isPharmacy) {
        if (item == null) {
            return BigDecimal.ZERO;
        }
        if (item.getPurchaseRate() != null && item.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0) {
            return item.getPurchaseRate().setScale(2, RoundingMode.HALF_UP);
        }
        if (isPharmacy && item.getMrp() != null && item.getMrp().compareTo(BigDecimal.ZERO) > 0) {
            // In Indian pharma, statutory retailer margin is 20% on non-scheduled / 16% on DPCO drugs:
            // PTR ex-GST = (MRP / (1 + GST%)) * 0.80
            BigDecimal divisor = (taxMultiplier != null && taxMultiplier.compareTo(BigDecimal.ZERO) > 0)
                    ? taxMultiplier : BigDecimal.ONE;
            BigDecimal exGstMrp = item.getMrp().divide(divisor, 4, RoundingMode.HALF_UP);
            return exGstMrp.multiply(new BigDecimal("0.80")).setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO;
    }

    private void setItemSearchDisplaySafe(String text) {
        itemSearchInternalUpdate = true;
        try {
            itemSearchField.setText(text);
        } finally {
            itemSearchInternalUpdate = false;
        }
    }

    private void applySelectedVariantPricing(Item item, ItemVariant variant) {
        if (variant == null) {
            return;
        }
        if (variant.getMrp() != null && variant.getMrp().compareTo(BigDecimal.ZERO) > 0) {
            mrpField.setText(variant.getMrp().toPlainString());
        }
        if (variant.getPurchaseRate() != null && variant.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal exGst = variant.getPurchaseRate().setScale(2, RoundingMode.HALF_UP);
            if (ptrField != null) {
                ptrField.setText(exGst.toPlainString());
            }
            if (tradeDiscountField != null) {
                tradeDiscountField.setText("0");
            }
            BigDecimal itemTax = item != null && item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO;
            BigDecimal incRate = exGst.multiply(BigDecimal.ONE.add(itemTax.divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP)))
                    .setScale(2, RoundingMode.HALF_UP);
            setNetRateFieldValue(incRate.toPlainString(), false);
        }
    }

    private void onItemSelected(Item item) {
        onItemSelected(item, false);
    }

    private void onItemSelected(Item item, boolean skipVariantPopup) {
        if (item == null) return;
        this.selectedItem = item;
        this.isItemSelectionActive = true;
        pendingDefaultTaxItemId = null;
        try {
            logger.info("Item selected: {} (ID: {}, MRP: {}, Tax%: {})", item.getName(), item.getId(), item.getMrp(), item.getTaxPercentage());
            setItemSearchDisplaySafe(buildSelectedItemDisplay(item));
            
            // Populate MRP from item master
            mrpField.setText(item.getMrp() != null ? item.getMrp().toPlainString() : "0.00");
            
            BigDecimal taxPct = item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO;
            BigDecimal taxMultiplier = BigDecimal.ONE.add(taxPct.divide(new BigDecimal("100"), 4, java.math.RoundingMode.HALF_UP));

            BigDecimal resolvedCost = resolveDefaultExGstCostRate(item, taxMultiplier, FeatureFlags.isPharmacy());
            if (resolvedCost.compareTo(BigDecimal.ZERO) > 0) {
                if (ptrField != null) {
                    ptrField.setText(resolvedCost.toPlainString());
                }
                if (tradeDiscountField != null) {
                    tradeDiscountField.setText("0");
                }
                BigDecimal incRate = resolvedCost.multiply(taxMultiplier).setScale(2, RoundingMode.HALF_UP);
                setNetRateFieldValue(incRate.toPlainString(), false);
            } else {
                if (ptrField != null) ptrField.clear();
                if (tradeDiscountField != null) tradeDiscountField.clear();
                setNetRateFieldValue("0.00", false);
            }

            BigDecimal packSizeBD = item.getEffectivePackSize();
            if (itemRatioLabel != null) {
                itemRatioLabel.setText("Pack Size: " + item.getPackingDisplay());
            }
            if (packSizeField != null) {
                packSizeField.setText(packSizeBD.compareTo(BigDecimal.ZERO) > 0
                        ? packSizeBD.stripTrailingZeros().toPlainString()
                        : "1");
            }

            // For continuous weight/length units (KGS=1000, MTR=100), default entry qty to 1 unit;
            // For pharmacy/discrete packs, default Net Qty to 1 Pack Size (e.g. 15 tablets).
            if (PharmacyQuantityUtil.isDecimalUom(item.getUnitCode()) && packSizeBD.compareTo(BigDecimal.valueOf(100)) >= 0) {
                qtyField.setText("1");
            } else {
                int defaultNetQty = packSizeBD.compareTo(BigDecimal.ZERO) > 0 ? packSizeBD.intValue() : 1;
                qtyField.setText(String.valueOf(defaultNetQty));
            }
            
            // Resolve tax percentage: item's own tax → default tax → zero
            BigDecimal totalTaxPct = item.getTaxPercentage();
            if (totalTaxPct == null || totalTaxPct.compareTo(BigDecimal.ZERO) == 0) {
                if (defaultTax != null && defaultTax.getPercentage() != null) {
                    totalTaxPct = defaultTax.getPercentage();
                    logger.info("Using default tax: {} ({}%)", defaultTax.getName(), totalTaxPct);
                } else {
                    pendingDefaultTaxItemId = item.getId();
                    loadDefaultTaxAsync();
                    logger.warn("Default tax is not ready yet. CGST/SGST will stay at 0 until the background lookup finishes.");
                }
            }
            
            if (totalTaxPct == null) totalTaxPct = BigDecimal.ZERO;
            applyTaxPercentageFields(totalTaxPct);

            // Retail Vertical: Handle Variants
            this.selectedVariant = null;
            if (!skipVariantPopup && Capabilities.supportsVariants()) {
                List<ItemVariant> variants = itemVariantDAO.findByItemId(item.getId());
                if (variants != null && !variants.isEmpty()) {
                    showVariantSelector(item, variants);
                }
            }
            
            if (Capabilities.requiresBatchTracking()) {
                batchField.requestFocus();
            } else {
                qtyField.requestFocus();
            }
        } finally {
            this.isItemSelectionActive = false;
        }
    }

    @FXML
    private void handleOpenVariantSelector() {
        if (selectedItem == null) {
            showAlert("No Item Selected", "Please select an item first to choose variants.");
            return;
        }
        if (!Capabilities.supportsVariants()) {
            return;
        }
        List<ItemVariant> variants = itemVariantDAO.findByItemId(selectedItem.getId());
        if (variants == null || variants.isEmpty()) {
            showAlert("No Variants", "This item does not have any variants defined.");
            return;
        }
        showVariantSelector(selectedItem, variants);
    }

    private void showVariantSelector(Item item, List<ItemVariant> variants) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/variant_selector.fxml"));
            Parent root = loader.load();
            VariantSelectorController controller = loader.getController();
            controller.init(item, variants);
            BigDecimal defaultCost = (ptrField != null && !ptrField.getText().trim().isEmpty())
                    ? parseSafeBigDecimal(ptrField.getText())
                    : (item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO);
            BigDecimal defaultMrp = (mrpField != null && !mrpField.getText().trim().isEmpty())
                    ? parseSafeBigDecimal(mrpField.getText())
                    : (item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
            controller.setPurchaseMode(true, defaultCost, defaultMrp);
            controller.setBulkModeDefault(true);

            Stage stage = new Stage();
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.setTitle("Select Variant / Size-Run - " + item.getName());
            stage.setScene(UiUtil.createStyledScene(getClass(), root));
            stage.showAndWait();

            // Wholesale Size-Run Matrix: bulk items entered with quantities & per-variant cost/MRP
            Map<ItemVariant, VariantSelectorController.BulkVariantSelection> bulkPurchaseMap =
                    controller.getSelectedPurchaseVariants();
            if (bulkPurchaseMap != null && !bulkPurchaseMap.isEmpty()) {
                handleBulkVariantAdd(item, bulkPurchaseMap);
                return;
            }

            this.selectedVariant = controller.getSelectedVariant();
            if (selectedVariant != null) {
                setItemSearchDisplaySafe(buildSelectedItemDisplay(item) + " [" + selectedVariant.getVariantName() + "]");
                applySelectedVariantPricing(item, selectedVariant);
            }
        } catch (Exception e) {
            logger.error("Error opening Variant Selector", e);
        }
    }

    private void handleBulkVariantAdd(Item item, Map<ItemVariant, VariantSelectorController.BulkVariantSelection> bulkMap) {
        if (item == null || bulkMap == null || bulkMap.isEmpty()) {
            return;
        }

        BigDecimal ratio = resolveEffectivePackSize(item);
        int packSize = ratio.intValue();

        BigDecimal fallbackMrp = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
        if (mrpField != null && !mrpField.getText().trim().isEmpty()) {
            BigDecimal parsed = parseSafeBigDecimal(mrpField.getText());
            if (parsed.compareTo(BigDecimal.ZERO) > 0) {
                fallbackMrp = parsed;
            }
        }

        BigDecimal fallbackPtr = (ptrField != null && !ptrField.getText().trim().isEmpty())
                ? parseSafeBigDecimal(ptrField.getText())
                : BigDecimal.ZERO;
        BigDecimal fallbackInclusiveRate = BigDecimal.ZERO;
        if (netRateField != null && !netRateField.getText().trim().isEmpty()) {
            BigDecimal parsedRate = parseSafeBigDecimal(netRateField.getText());
            if (parsedRate.compareTo(BigDecimal.ZERO) > 0) {
                fallbackInclusiveRate = parsedRate;
            }
        }
        BigDecimal fallbackMasterPurchase = (item.getPurchaseRate() != null && item.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0)
                ? item.getPurchaseRate()
                : BigDecimal.ZERO;

        BigDecimal tradeDiscount = (tradeDiscountField != null && !tradeDiscountField.getText().trim().isEmpty())
                ? parseOptionalPercent(tradeDiscountField.getText(), "Trade discount")
                : BigDecimal.ZERO;

        BigDecimal cgstPct = parseOptionalNonNegativeBigDecimal(cgstPercentField != null ? cgstPercentField.getText() : null, "CGST percent");
        BigDecimal sgstPct = parseOptionalNonNegativeBigDecimal(sgstPercentField != null ? sgstPercentField.getText() : null, "SGST percent");
        BigDecimal igstPct = parseOptionalNonNegativeBigDecimal(igstPercentField != null ? igstPercentField.getText() : null, "IGST percent");
        BigDecimal taxPercent = cgstPct.add(sgstPct).add(igstPct);

        if (taxPercent.compareTo(BigDecimal.ZERO) == 0 && item.getTaxPercentage() != null) {
            taxPercent = item.getTaxPercentage();
            if (isInterstatePurchase) {
                igstPct = taxPercent;
            } else {
                cgstPct = taxPercent.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
                sgstPct = taxPercent.subtract(cgstPct);
            }
        }

        LocalDate expiryDate = null;
        if (expiryField != null && expiryField.getText() != null && !expiryField.getText().trim().isEmpty()) {
            try {
                expiryDate = parseExpiryMonthYear(expiryField.getText());
            } catch (Exception ignored) {}
        }

        String itcEligibility = itcEligibilityComboBox != null && itcEligibilityComboBox.getValue() != null
                ? itcEligibilityComboBox.getValue()
                : "ELIGIBLE";

        int itemsAdded = 0;
        for (Map.Entry<ItemVariant, VariantSelectorController.BulkVariantSelection> entry : bulkMap.entrySet()) {
            ItemVariant variant = entry.getKey();
            VariantSelectorController.BulkVariantSelection sel = entry.getValue();
            int qty = sel != null ? sel.quantity() : 0;
            if (qty <= 0) continue;

            int netQtyUnits = qty;
            int quantity = packSize > 0 ? netQtyUnits / packSize : netQtyUnits;
            int looseQuantity = packSize > 0 ? netQtyUnits % packSize : 0;

            BigDecimal mrp = (sel.mrp() != null && sel.mrp().compareTo(BigDecimal.ZERO) > 0)
                    ? sel.mrp()
                    : ((variant.getMrp() != null && variant.getMrp().compareTo(BigDecimal.ZERO) > 0)
                        ? variant.getMrp()
                        : fallbackMrp);

            // Resolve ex-GST purchase rate: prefer matrix-edited rate, then variant, then form/master
            BigDecimal purchaseRate;
            if (sel.purchaseRate() != null && sel.purchaseRate().compareTo(BigDecimal.ZERO) > 0) {
                purchaseRate = sel.purchaseRate();
            } else if (variant.getPurchaseRate() != null && variant.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0) {
                purchaseRate = variant.getPurchaseRate();
            } else if (fallbackPtr.compareTo(BigDecimal.ZERO) > 0) {
                purchaseRate = fallbackPtr;
            } else if (fallbackMasterPurchase.compareTo(BigDecimal.ZERO) > 0) {
                purchaseRate = fallbackMasterPurchase;
            } else if (fallbackInclusiveRate.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal divisor = BigDecimal.ONE.add(taxPercent.divide(new BigDecimal("100"), 6, RoundingMode.HALF_UP));
                purchaseRate = divisor.compareTo(BigDecimal.ZERO) > 0
                        ? fallbackInclusiveRate.divide(divisor, 2, RoundingMode.HALF_UP)
                        : fallbackInclusiveRate;
            } else {
                showAlert("Purchase Rate Required",
                        "Please enter Cost Rate (ex-GST) for " + variant.getVariantName() + ".");
                return;
            }

            if (mrp.compareTo(BigDecimal.ZERO) <= 0) {
                mrp = resolveDefaultLineMrp(mrp, purchaseRate, FeatureFlags.isPharmacy());
            }

            String batchNo = "";
            if (variant.getSku() != null && !variant.getSku().isBlank()) {
                batchNo = variant.getSku();
            } else if (variant.getBarcode() != null && !variant.getBarcode().isBlank()) {
                batchNo = variant.getBarcode();
            } else if (batchField != null && !batchField.getText().trim().isEmpty()) {
                batchNo = batchField.getText().trim();
            }

            PurchaseItem pi = new PurchaseItem();
            pi.setInterstate(isInterstatePurchase);
            pi.setItemId(item.getId());
            pi.setVariantId(variant.getId());
            pi.setItemName(item.getName() + " [" + variant.getVariantName() + "]");
            pi.setGenericName(item.getGenericName());
            pi.setBatchNo(batchNo);
            pi.setHsnCode(item.getHsnCode());
            pi.setExpiryDate(expiryDate);
            pi.setQuantity(quantity);
            pi.setLooseQuantity(looseQuantity);
            pi.setNetQuantityUnits(new BigDecimal(netQtyUnits));
            pi.setPackSize(ratio);
            pi.setItcEligibility(itcEligibility);
            pi.setUnitRatio(ratio);
            pi.setFreeQuantity(0);
            pi.setMrp(mrp);
            pi.setPtr(purchaseRate);
            pi.setDiscountAmount(BigDecimal.ZERO);
            pi.setTaxPercent(taxPercent);
            pi.setPurchaseRate(purchaseRate);
            applyLineItemDiscountPercent(pi, tradeDiscount);
            pi.setCessPercent(item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO);

            BigDecimal totalPacks = effectivePacks(pi);
            BigDecimal itemGrossBase = pi.getPurchaseRate().multiply(totalPacks);
            BigDecimal cessPct = pi.getCessPercent() != null ? pi.getCessPercent() : BigDecimal.ZERO;
            TaxCalculationService.TaxBreakdown initialBreakdown = taxCalculationService.calculate(
                    itemGrossBase,
                    taxPercent,
                    isInterstatePurchase,
                    false,
                    cessPct);
            pi.setCgstAmount(initialBreakdown.getCgst());
            pi.setSgstAmount(initialBreakdown.getSgst());
            pi.setIgstAmount(initialBreakdown.getIgst());
            pi.setTaxAmount(initialBreakdown.getTotalTax());
            pi.setCessAmount(initialBreakdown.getCessAmount());
            pi.setNetAmount(initialBreakdown.getNetAmount());

            purchaseItems.add(pi);
            itemsAdded++;
        }

        if (itemsAdded > 0) {
            updateTotals();
            clearItemForm();
        }
    }

    private void applyPendingDefaultTaxIfNeeded() {
        if (selectedItem == null || pendingDefaultTaxItemId == null || defaultTax == null || defaultTax.getPercentage() == null) {
            return;
        }
        if (selectedItem.getId() != pendingDefaultTaxItemId) {
            return;
        }
        // Auto-fill taxes if master defines them
        if (parseSafeBigDecimal(cgstPercentField.getText()).compareTo(BigDecimal.ZERO) > 0 || 
            parseSafeBigDecimal(sgstPercentField.getText()).compareTo(BigDecimal.ZERO) > 0) {
            taxModeComboBox.getSelectionModel().select("Inclusive");
        }
        applyTaxPercentageFields(defaultTax.getPercentage());
        pendingDefaultTaxItemId = null;
    }

    private void applyTaxPercentageFields(BigDecimal totalTaxPct) {
        BigDecimal normalizedTax = totalTaxPct != null ? totalTaxPct : BigDecimal.ZERO;
        
        if (isInterstatePurchase) {
            cgstPercentField.setText("0");
            sgstPercentField.setText("0");
            igstPercentField.setText(normalizedTax.stripTrailingZeros().toPlainString());
            logger.info("Auto-populated (Interstate): MRP={}, IGST={}%", mrpField.getText(), normalizedTax);
        } else {
            BigDecimal halfTaxValue = normalizedTax.divide(new BigDecimal("2"), 4, RoundingMode.HALF_UP).stripTrailingZeros();
            String halfTax = halfTaxValue.toPlainString();
            cgstPercentField.setText(halfTax);
            sgstPercentField.setText(halfTax);
            igstPercentField.setText("0");
            logger.info("Auto-populated (Intrastate): MRP={}, CGST={}%, SGST={}%", mrpField.getText(), halfTax, halfTax);
        }
    }

    /**
     * Auto-calculates Pcs = Qty × Item Ratio.
     * Called on item selection and whenever qtyField changes.
     * E.g. 1 strip of 10 tabs → Pcs = 10; 2 strips → Pcs = 20.
     */
    private void autoCalculatePcs() {
        if (looseQtyField == null) {
            return;
        }
        if (selectedItem == null) {
            looseQtyField.clear();
            return;
        }
        try {
            String qtyText = qtyField.getText();
            if (qtyText == null || qtyText.trim().isEmpty()) {
                looseQtyField.clear();
                return;
            }
            // Use getStockMultiplier() instead of getUnitRatio() to correctly reflect Net Content (e.g. 15 for a strip of 15)
            BigDecimal ratio = selectedItem.getStockMultiplier();
            BigDecimal val = new java.math.BigDecimal(qtyText.trim());
            int strips = val.intValue();
            BigDecimal fractionalPart = val.subtract(java.math.BigDecimal.valueOf(strips));
            int pieces = fractionalPart.multiply(ratio).setScale(0, java.math.RoundingMode.HALF_UP).intValue();
            
            int packedPcs = java.math.BigDecimal.valueOf(strips).multiply(ratio).setScale(0, java.math.RoundingMode.HALF_UP).intValue();
            looseQtyField.setText(String.valueOf(packedPcs + pieces));
        } catch (NumberFormatException e) {
            // User is still typing — do not interrupt
        }
    }

    private int calculatePackedPieces(int quantity, BigDecimal ratio) {
        return new BigDecimal(quantity)
                .multiply(ratio != null ? ratio : BigDecimal.ONE)
                .setScale(0, RoundingMode.HALF_UP)
                .intValue();
    }

    private int resolveAdditionalLoosePieces(int quantity, BigDecimal ratio) {
        if (looseQtyField == null) {
            return 0;
        }
        int enteredPieces = parseOptionalNonNegativeInt(looseQtyField.getText(), "Pcs");
        if (enteredPieces == 0) {
            return 0;
        }
        int packedPieces = calculatePackedPieces(quantity, ratio);
        if (enteredPieces < packedPieces) {
            throw new IllegalArgumentException(
                    "Pcs cannot be less than the packed quantity (" + packedPieces + ") for the selected item.");
        }
        return enteredPieces - packedPieces;
    }

    private void showItemSelectionDialog(java.util.List<Item> items) {
        ChoiceDialog<Item> dialog = new ChoiceDialog<>(items.get(0), items);
        dialog.setTitle("Select Item");
        dialog.setHeaderText("Multiple items found");
        dialog.setContentText("Choose the item:");

        Optional<Item> result = dialog.showAndWait();
        result.ifPresent(this::onItemSelected);
    }

    @FXML
    public void addPurchaseItem() {
        if (!dayClosureDAO.hasActiveShift()) {
            MainController.showShiftRequiredAndOpenDayClosure(dayClosureDAO.getTransactionBlockMessage());
            return;
        }
        try {
            if (selectedItem == null) {
                recoverSelectedItemFromSearchText();
            }
            if (selectedItem == null) {
                showAlert("Validation Error", "Please select an item first. Type and select from the dropdown.");
                return;
            }

            if (Capabilities.supportsVariants() && selectedVariant == null) {
                java.util.List<ItemVariant> variants = itemVariantDAO.getVariantsByItem(selectedItem.getId());
                if (variants != null && !variants.isEmpty()) {
                    showAlert("Validation Error", "Please select a variant (Size/Color) for this item before adding.");
                    return;
                }
            }

            boolean requiresBatchTracking = Capabilities.requiresBatchTracking();
            boolean requiresExpiryTracking = Capabilities.requiresExpiryTracking();

            if (requiresBatchTracking && batchField.getText().trim().isEmpty()) {
                showAlert("Validation Error", "Please enter batch number");
                return;
            }

            if (requiresExpiryTracking && (expiryField.getText() == null || expiryField.getText().trim().isEmpty())) {
                showAlert("Validation Error", "Please enter expiry in MM/YY format.");
                return;
            }

            if (qtyField.getText().trim().isEmpty()) {
                showAlert("Validation Error", "Please enter quantity");
                return;
            }

            String qtyInput = qtyField.getText().trim();
            BigDecimal ratio = resolveEffectivePackSize(selectedItem); // pack size e.g. 15 for Dolo 650, 1000 for KGS
            boolean isDecimalMeasurement = ratio.compareTo(BigDecimal.valueOf(100)) >= 0
                    || PharmacyQuantityUtil.isDecimalUom(selectedItem.getUnitCode());
            ParsedQuantitySplit split = parsePurchaseQuantityInput(qtyInput, ratio, isDecimalMeasurement);
            int netQtyUnits = split.netQtyUnits();
            int quantity = split.quantity();
            int looseQuantity = split.looseQuantity();
            if (netQtyUnits <= 0) {
                showAlert("Validation Error", "Net Quantity must be greater than 0");
                return;
            }

            int freeQuantity = parseOptionalNonNegativeInt(freeQtyField.getText(), "Free quantity");
            BigDecimal mrp = mrpField.getText().trim().isEmpty()
                    ? BigDecimal.ZERO
                    : parseOptionalNonNegativeBigDecimal(mrpField.getText(), "MRP");
            BigDecimal vendorMrpDiscount = parseOptionalPercent(vendorMrpDiscountField != null ? vendorMrpDiscountField.getText() : null, "Vendor MRP discount");
            BigDecimal cgstPct = parseOptionalNonNegativeBigDecimal(cgstPercentField.getText(), "CGST percent");
            BigDecimal sgstPct = parseOptionalNonNegativeBigDecimal(sgstPercentField.getText(), "SGST percent");
            BigDecimal igstPct = parseOptionalNonNegativeBigDecimal(igstPercentField.getText(), "IGST percent");
            BigDecimal taxPercent = cgstPct.add(sgstPct).add(igstPct);

            BigDecimal ptr = (ptrField != null && !ptrField.getText().trim().isEmpty())
                    ? parseOptionalNonNegativeBigDecimal(ptrField.getText(), "PTR")
                    : BigDecimal.ZERO;
            BigDecimal tradeDiscount = (tradeDiscountField != null && !tradeDiscountField.getText().trim().isEmpty())
                    ? parseOptionalPercent(tradeDiscountField.getText(), "Trade discount")
                    : BigDecimal.ZERO;

            BigDecimal purchaseRate;
            if (ptr.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal multiplier = new BigDecimal("100").subtract(tradeDiscount)
                        .divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
                purchaseRate = ptr.multiply(multiplier).setScale(2, RoundingMode.HALF_UP);
            } else {
                purchaseRate = resolvePurchaseRate(netRateField != null ? netRateField.getText() : "", mrp, vendorMrpDiscount, taxPercent);
                ptr = purchaseRate;
                tradeDiscount = vendorMrpDiscount;
            }

            if (mrp.compareTo(BigDecimal.ZERO) <= 0) {
                mrp = resolveDefaultLineMrp(mrp, purchaseRate, FeatureFlags.isPharmacy());
            }

            LocalDate expiryDate = null;
            if (expiryField.getText() != null && !expiryField.getText().trim().isEmpty()) {
                expiryDate = parseExpiryMonthYear(expiryField.getText());
            }
            LocalDate invoiceDate = invoiceDatePicker.getValue();
            if (invoiceDate == null) {
                invoiceDate = LocalDate.now();
            }

            if (expiryDate != null && expiryDate.isBefore(invoiceDate)) {
                showAlert("Validation Error", "Expiry date cannot be earlier than the invoice date.");
                return;
            }

            if (expiryDate != null && expiryDate.isBefore(invoiceDate.plusMonths(3))) {
                Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
                alert.setTitle("Short Expiry Warning");
                alert.setHeaderText("Item expires in less than 3 months.");
                alert.setContentText("Are you sure you want to procure this short-expiry item?");
                Optional<ButtonType> result = alert.showAndWait();
                if (result.isPresent() && result.get() != ButtonType.OK) {
                    return;
                }
            }

            PurchaseItem pi = new PurchaseItem();
            pi.setInterstate(isInterstatePurchase);
            pi.setItemId(selectedItem.getId());
            if (selectedVariant != null) {
                pi.setVariantId(selectedVariant.getId());
            }
            pi.setItemName(selectedVariant != null ? selectedItem.getName() + " [" + selectedVariant.getVariantName() + "]" : selectedItem.getName());
            pi.setGenericName(selectedItem.getGenericName());
            String enteredBatch = batchField.getText() != null ? batchField.getText().trim() : "";
            if (enteredBatch.isEmpty() && selectedVariant != null) {
                enteredBatch = selectedVariant.getSku() != null && !selectedVariant.getSku().isBlank()
                        ? selectedVariant.getSku()
                        : (selectedVariant.getBarcode() != null ? selectedVariant.getBarcode() : "");
            }
            pi.setBatchNo(requiresBatchTracking ? batchField.getText().trim() : enteredBatch);
            pi.setHsnCode(selectedItem.getHsnCode());
            pi.setExpiryDate(expiryDate);
            pi.setQuantity(quantity);
            pi.setLooseQuantity(looseQuantity);
            pi.setNetQuantityUnits(new BigDecimal(netQtyUnits));
            pi.setPackSize(ratio);
            pi.setItcEligibility(itcEligibilityComboBox.getValue() != null ? itcEligibilityComboBox.getValue() : "ELIGIBLE");
            
            // Multiplier logic
            pi.setUnitRatio(ratio);
            pi.setFreeQuantity(freeQuantity);
            pi.setMrp(mrp);
            pi.setPtr(ptr);
            pi.setDiscountPercent(tradeDiscount);
            pi.setTaxPercent(taxPercent);
            pi.setPurchaseRate(purchaseRate);
            pi.setCessPercent(selectedItem.getCessPercent() != null ? selectedItem.getCessPercent() : BigDecimal.ZERO);

            BigDecimal totalPacks = effectivePacks(pi);
            BigDecimal discountPerPack = ptr.subtract(purchaseRate);
            pi.setDiscountAmount(discountPerPack.compareTo(BigDecimal.ZERO) > 0 ? discountPerPack.multiply(totalPacks).setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO);
            BigDecimal itemGrossBase = purchaseRate.multiply(totalPacks);
            BigDecimal cessPct = pi.getCessPercent() != null ? pi.getCessPercent() : BigDecimal.ZERO;
            TaxCalculationService.TaxBreakdown initialBreakdown = taxCalculationService.calculate(
                    itemGrossBase,
                    taxPercent,
                    isInterstatePurchase,
                    false,
                    cessPct);
            pi.setCgstAmount(initialBreakdown.getCgst());
            pi.setSgstAmount(initialBreakdown.getSgst());
            pi.setIgstAmount(initialBreakdown.getIgst());
            pi.setTaxAmount(initialBreakdown.getTotalTax());
            pi.setCessAmount(initialBreakdown.getCessAmount());
            pi.setNetAmount(initialBreakdown.getNetAmount());

            purchaseItems.add(pi);
            updateTotals();

            // Clear item-entry fields (do not clear invoice-level otherCharges / roundOff)
            clearItemForm();

        } catch (IllegalArgumentException e) {
            showAlert("Validation Error", e.getMessage());
        } catch (Exception e) {
            logger.error("Error adding purchase item", e);
            showAlert("Error", "Error adding item: " + e.getMessage());
        }
    }

    public record ParsedQuantitySplit(int quantity, int looseQuantity, int netQtyUnits) {}

    /**
     * Parses manual procurement quantity input:
     * - "2+5" / "2/5": explicit packs + loose sub-units
     * - Decimal measurement (ratio >= 100 e.g. KGS=1000, MTR=100): "100.75" -> 100 packs + 750 loose = 100750 base units
     * - Discrete items: plain integer units split by packSize
     */
    static ParsedQuantitySplit parsePurchaseQuantityInput(String qtyInput, BigDecimal ratio, boolean isDecimalMeasurement) {
        String trimmed = qtyInput != null ? qtyInput.trim() : "";
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Please enter quantity");
        }
        int packSize = ratio != null && ratio.compareTo(BigDecimal.ZERO) > 0 ? ratio.intValue() : 1;
        if (trimmed.contains("+") || trimmed.contains("/")) {
            String sep = trimmed.contains("+") ? "\\+" : "/";
            String[] parts = trimmed.split(sep);
            int q = Integer.parseInt(parts[0].trim());
            int loose = Integer.parseInt(parts[1].trim());
            int net = q * packSize + loose;
            return new ParsedQuantitySplit(q, loose, net);
        }
        if (isDecimalMeasurement && packSize > 1) {
            BigDecimal entered = new BigDecimal(trimmed);
            int net = entered.multiply(BigDecimal.valueOf(packSize)).setScale(0, RoundingMode.HALF_UP).intValue();
            int q = net / packSize;
            int loose = net % packSize;
            return new ParsedQuantitySplit(q, loose, net);
        }
        int net = Integer.parseInt(trimmed);
        int q = packSize > 0 ? net / packSize : net;
        int loose = packSize > 0 ? net % packSize : 0;
        return new ParsedQuantitySplit(q, loose, net);
    }

    @FXML
    private void handleCreateNewItem() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/item_form.fxml"));
            VBox page = loader.load();
            Stage dialogStage = new Stage();
            boolean isPharmacy = FeatureFlags.isPharmacy();
            dialogStage.setTitle(isPharmacy ? "Add New Medicine" : "Add New Item");
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            UiUtil.configureResponsiveModal(dialogStage, itemSearchField.getScene().getWindow(), 880, 660);

            ItemFormController controller = loader.getController();
            Item prefill = new Item();
            String typedName = itemSearchField.getText() != null ? itemSearchField.getText().trim() : "";
            if (!typedName.isEmpty()) {
                int parenIdx = typedName.indexOf('(');
                if (parenIdx > 0) {
                    typedName = typedName.substring(0, parenIdx).trim();
                }
                if (typedName.matches("[0-9A-Za-z-]{6,}")) {
                    prefill.setBarcode(typedName);
                } else {
                    prefill.setName(typedName.toUpperCase());
                }
            }
            BigDecimal typedPtr = parseSafeBigDecimal(ptrField != null ? ptrField.getText() : "");
            BigDecimal typedMrp = parseSafeBigDecimal(mrpField != null ? mrpField.getText() : "");
            if (typedPtr.compareTo(BigDecimal.ZERO) > 0) {
                prefill.setPurchaseRate(typedPtr);
                if (typedMrp.compareTo(BigDecimal.ZERO) <= 0) {
                    typedMrp = typedPtr;
                }
            }
            if (typedMrp.compareTo(BigDecimal.ZERO) > 0) {
                prefill.setMrp(typedMrp);
                prefill.setSellingRate(typedMrp);
                prefill.setWholesaleRate(typedMrp);
            }
            BigDecimal typedPackSize = parseSafeBigDecimal(packSizeField != null ? packSizeField.getText() : "");
            if (typedPackSize.compareTo(BigDecimal.ZERO) > 0) {
                prefill.setPackSize(typedPackSize);
                prefill.setRatio(typedPackSize);
            }
            BigDecimal typedTax = parseSafeBigDecimal(cgstPercentField.getText())
                    .add(parseSafeBigDecimal(sgstPercentField.getText()))
                    .add(parseSafeBigDecimal(igstPercentField.getText()));
            if (typedTax.compareTo(BigDecimal.ZERO) > 0) {
                prefill.setTaxPercentage(typedTax);
            }
            controller.setItem(prefill);

            dialogStage.showAndWait();

            if (controller.isSaveClicked() && controller.getCurrentItem() != null) {
                Item saved = controller.getCurrentItem();
                Item reloaded = saved.getId() > 0 ? itemDAO.getItemById(saved.getId()) : saved;
                if (reloaded == null) {
                    reloaded = saved;
                }
                onItemSelected(reloaded);
            }
        } catch (Exception e) {
            logger.error("Error opening inline Item Form", e);
            showAlert("Error", "Could not open new item form: " + e.getMessage());
        }
    }

    private void clearItemForm() {
        itemSearchInternalUpdate = true;
        try {
            itemSearchField.clear();
        } finally {
            itemSearchInternalUpdate = false;
        }
        batchField.clear();
        expiryField.clear();
        qtyField.clear();
        if (packSizeField != null) packSizeField.clear();
        if (itemRatioLabel != null) itemRatioLabel.setText("Pack Size: —");
        setNetRateFieldValue("", false);
        mrpField.clear();
        if (ptrField != null) ptrField.clear();
        if (tradeDiscountField != null) tradeDiscountField.clear();
        vendorMrpDiscountField.clear();
        selectedItem = null;
        selectedVariant = null;
        Platform.runLater(() -> {
            itemSearchField.requestFocus();
            itemSearchField.positionCaret(itemSearchField.getText() != null ? itemSearchField.getText().length() : 0);
        });
    }

    /**
     * Resolves the effective pack size for a purchase line: prefers the user-edited
     * {@code packSizeField} value when present, otherwise falls back to {@code item.getStockMultiplier()}.
     */
    private BigDecimal resolveEffectivePackSize(Item item) {
        if (packSizeField != null && packSizeField.getText() != null && !packSizeField.getText().trim().isEmpty()) {
            try {
                BigDecimal entered = new BigDecimal(packSizeField.getText().trim());
                if (entered.compareTo(BigDecimal.ONE) < 0) {
                    throw new IllegalArgumentException("Pack Size must be 1 or greater.");
                }
                return entered;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Pack Size must be a valid positive number.");
            }
        }
        return (item != null && item.getStockMultiplier() != null && item.getStockMultiplier().compareTo(BigDecimal.ZERO) > 0)
                ? item.getStockMultiplier()
                : BigDecimal.ONE;
    }

    private boolean isSelectedItemDisplayText(String typedText, Item item) {
        if (item == null) {
            return false;
        }
        String expected = buildSelectedItemDisplay(item);
        return normalizeSearchText(typedText).equals(normalizeSearchText(expected));
    }

    private String normalizeSearchText(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().replaceAll("\\s+", " ").toLowerCase();
    }

    private void recoverSelectedItemFromSearchText() {
        String input = itemSearchField == null ? null : itemSearchField.getText();
        if (input == null || input.trim().isEmpty()) {
            return;
        }

        String trimmedInput = input.trim();
        Item resolvedItem = null;
        if (trimmedInput.contains("(") && trimmedInput.endsWith(")")) {
            String barcode = trimmedInput.substring(trimmedInput.lastIndexOf("(") + 1, trimmedInput.length() - 1).trim();
            if (!barcode.isEmpty()) {
                resolvedItem = itemDAO.findByBarcode(barcode);
            }
        }
        if (resolvedItem == null) {
            resolvedItem = itemDAO.findByBarcode(trimmedInput);
        }
        if (resolvedItem == null) {
            List<Item> candidates = itemDAO.searchItems(trimmedInput);
            for (Item candidate : candidates) {
                if (isSelectedItemDisplayText(trimmedInput, candidate)) {
                    resolvedItem = candidate;
                    break;
                }
            }
        }
        if (resolvedItem != null) {
            selectedItem = resolvedItem;
        }
    }





    static int parseRequiredPositiveInt(String text, String fieldName) {
        try {
            int value = Integer.parseInt(text.trim());
            if (value <= 0) {
                throw new IllegalArgumentException(fieldName + " must be greater than zero.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldName + " must be a valid whole number.");
        }
    }

    static int parseOptionalNonNegativeInt(String text, String fieldName) {
        if (text == null || text.trim().isEmpty()) {
            return 0;
        }
        try {
            int value = Integer.parseInt(text.trim());
            if (value < 0) {
                throw new IllegalArgumentException(fieldName + " cannot be negative.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldName + " must be a valid whole number.");
        }
    }

    static BigDecimal parseRequiredPositiveBigDecimal(String text, String fieldName) {
        try {
            BigDecimal value = new BigDecimal(text.trim());
            if (value.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException(fieldName + " must be greater than zero.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldName + " must be a valid number.");
        }
    }

    static BigDecimal parseOptionalNonNegativeBigDecimal(String text, String fieldName) {
        if (text == null || text.trim().isEmpty()) {
            return BigDecimal.ZERO;
        }
        try {
            BigDecimal value = new BigDecimal(text.trim());
            if (value.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException(fieldName + " cannot be negative.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldName + " must be a valid number.");
        }
    }

    static BigDecimal parseOptionalPercent(String text, String fieldName) {
        BigDecimal value = parseOptionalNonNegativeBigDecimal(text, fieldName);
        if (value.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException(fieldName + " cannot exceed 100.");
        }
        return value;
    }

    static BigDecimal parseEditableDiscountPercent(String text) {
        if (text == null) {
            return BigDecimal.ZERO;
        }
        String normalized = text.trim();
        if (normalized.endsWith("%")) {
            normalized = normalized.substring(0, normalized.length() - 1).trim();
        }
        if (normalized.isEmpty() || "-".equals(normalized)) {
            return BigDecimal.ZERO;
        }
        return parseOptionalPercent(normalized, "Discount %");
    }

    static BigDecimal calculateDiscountedRate(BigDecimal baseRate, BigDecimal discountPercent) {
        BigDecimal safeBase = baseRate != null ? baseRate : BigDecimal.ZERO;
        BigDecimal disc = discountPercent != null ? discountPercent : BigDecimal.ZERO;
        if (disc.compareTo(BigDecimal.ZERO) < 0) {
            disc = BigDecimal.ZERO;
        } else if (disc.compareTo(new BigDecimal("100")) > 0) {
            disc = new BigDecimal("100");
        }
        BigDecimal multiplier = new BigDecimal("100").subtract(disc)
                .divide(new BigDecimal("100"), 6, RoundingMode.HALF_UP);
        return safeBase.multiply(multiplier).setScale(2, RoundingMode.HALF_UP);
    }

    static void applyLineItemDiscountPercent(PurchaseItem item, BigDecimal discountPercent) {
        if (item == null) {
            return;
        }
        BigDecimal disc = discountPercent != null ? discountPercent : BigDecimal.ZERO;
        if (disc.compareTo(BigDecimal.ZERO) < 0 || disc.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException("Discount % must be between 0 and 100.");
        }
        BigDecimal basePtr = (item.getPtr() != null && item.getPtr().compareTo(BigDecimal.ZERO) > 0)
                ? item.getPtr()
                : (item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO);
        item.setPtr(basePtr);
        item.setDiscountPercent(disc.setScale(2, RoundingMode.HALF_UP));
        item.setPurchaseRate(calculateDiscountedRate(basePtr, disc));
    }

    static BigDecimal resolveDefaultLineMrp(BigDecimal enteredMrp, BigDecimal purchaseRate, boolean isPharmacy) {
        if (enteredMrp != null && enteredMrp.compareTo(BigDecimal.ZERO) > 0) {
            return enteredMrp;
        }
        return isPharmacy && purchaseRate != null ? purchaseRate : BigDecimal.ZERO;
    }

    static LocalDate parseExpiryMonthYear(String text) {
        if (text == null || text.trim().isEmpty()) {
            throw new IllegalArgumentException("Expiry must be entered in MM/YY format.");
        }
        String normalized = text.trim().replace('-', '/');
        String[] parts = normalized.split("/");
        if (parts.length != 2) {
            throw new IllegalArgumentException("Expiry must be entered in MM/YY format.");
        }
        try {
            int month = Integer.parseInt(parts[0]);
            if (month < 1 || month > 12) {
                throw new IllegalArgumentException("Expiry month must be between 01 and 12.");
            }
            String yearPart = parts[1].trim();
            if (yearPart.length() != 2) {
                throw new IllegalArgumentException("Expiry must be entered in MM/YY format.");
            }
            int year = 2000 + Integer.parseInt(yearPart);
            return YearMonth.of(year, month).atEndOfMonth();
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Expiry must be entered in MM/YY format.");
        }
    }

    static String formatExpiryMonthYear(LocalDate expiryDate) {
        return expiryDate != null ? expiryDate.format(EXPIRY_MONTH_YEAR_FORMATTER) : "";
    }

    static BigDecimal calculatePurchaseRateFromMrp(BigDecimal mrp, BigDecimal vendorDiscountPercent, BigDecimal taxPercent) {
        if (mrp == null || mrp.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("MRP must be greater than zero.");
        }
        BigDecimal discount = vendorDiscountPercent == null ? BigDecimal.ZERO : vendorDiscountPercent;
        BigDecimal tax     = taxPercent == null ? BigDecimal.ZERO : taxPercent;

        if (discount.compareTo(BigDecimal.ZERO) < 0 || discount.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException("Vendor MRP discount cannot exceed 100.");
        }

        // MRP is GST-inclusive (printed on box).
        // Vendor discount is applied on MRP → the effective purchase price is also inclusive.
        // effective inclusive price = MRP × (1 - discount%)
        //
        // Our purchase_rate column stores the EX-GST (taxable) value because
        // TaxCalculationService adds GST on top when building the invoice total.
        // So we must strip GST out here:
        //
        //   purchase_rate (ex-GST) = MRP × (1 - discount%) / (1 + GST%)
        //
        // Example: MRP 300, 25% discount, 5% GST
        //   Inclusive price  = 300 × 0.75       = 225.00
        //   Ex-GST rate      = 225 / 1.05        = 214.29  ← stored in purchase_rate
        //   GST (5% on base) = 214.29 × 0.05    =  10.71
        //   Net paid         = 214.29 + 10.71    = 225.00  ✓
        //
        // NOTE: The UI companion method netRateFromMrp() shows 225.00 to the user
        // so they always see the GST-inclusive amount, not the confusing ex-GST base.
        BigDecimal taxDivisor = BigDecimal.ONE.add(
                tax.divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP));
        BigDecimal inclusivePrice = mrp.multiply(
                new BigDecimal("100").subtract(discount)
                        .divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP));
        return inclusivePrice.divide(taxDivisor, 2, RoundingMode.HALF_UP);
    }

    /**
     * Returns the GST-inclusive net purchase price the pharmacy actually pays the vendor.
     * This is what is shown to the user in the "Net Rate" display field.
     *   netRate = MRP × (1 - vendorDiscount%)
     */
    static BigDecimal netRateFromMrp(BigDecimal mrp, BigDecimal vendorDiscountPercent) {
        if (mrp == null || mrp.compareTo(BigDecimal.ZERO) <= 0) return BigDecimal.ZERO;
        BigDecimal discount = vendorDiscountPercent == null ? BigDecimal.ZERO : vendorDiscountPercent;
        BigDecimal multiplier = new BigDecimal("100").subtract(discount)
                .divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
        return mrp.multiply(multiplier).setScale(2, RoundingMode.HALF_UP);
    }


    static BigDecimal resolvePurchaseRate(String netRateText, BigDecimal ptr, BigDecimal tradeDiscountPercent, BigDecimal mrp, BigDecimal vendorDiscountPercent, BigDecimal taxPercent) {
        if (ptr != null && ptr.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal disc = tradeDiscountPercent == null ? BigDecimal.ZERO : tradeDiscountPercent;
            BigDecimal multiplier = new BigDecimal("100").subtract(disc)
                    .divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP);
            return ptr.multiply(multiplier).setScale(2, RoundingMode.HALF_UP);
        }
        return resolvePurchaseRate(netRateText, mrp, vendorDiscountPercent, taxPercent);
    }

    static BigDecimal resolvePurchaseRate(String netRateText, BigDecimal mrp, BigDecimal vendorDiscountPercent, BigDecimal taxPercent) {
        BigDecimal netRate = null;
        if (netRateText != null && !netRateText.trim().isEmpty()) {
            netRate = parseRequiredPositiveBigDecimal(netRateText, "Purchase rate (Net)");
        } else if (mrp != null && mrp.compareTo(BigDecimal.ZERO) > 0) {
            netRate = netRateFromMrp(mrp, vendorDiscountPercent);
        }
        
        if (netRate == null) {
            throw new IllegalArgumentException("Please enter Net Rate or provide MRP with vendor discount.");
        }
        
        // Convert to ex-GST base rate for internal storage
        BigDecimal taxDivisor = BigDecimal.ONE.add(
                (taxPercent == null ? BigDecimal.ZERO : taxPercent).divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP));
        return netRate.divide(taxDivisor, 2, RoundingMode.HALF_UP);
    }

    @FXML
    private void handleCalculateRateFromMrp() {
        try {
            BigDecimal mrp = parseRequiredPositiveBigDecimal(mrpField.getText(), "MRP");
            BigDecimal vendorDiscount = parseOptionalPercent(vendorMrpDiscountField.getText(), "Vendor MRP discount");

            // Show inclusive net rate to user
            BigDecimal netRate = netRateFromMrp(mrp, vendorDiscount);
            setNetRateFieldValue(netRate.setScale(2, RoundingMode.HALF_UP).toPlainString(), false);
        } catch (IllegalArgumentException e) {
            showAlert("Validation Error", e.getMessage());
        }
    }

    private void setNetRateFieldValue(String value, boolean manualOverride) {
        netRateProgrammaticUpdate = true;
        try {
            if (netRateField != null) {
                netRateField.setText(value);
            }
        } finally {
            netRateProgrammaticUpdate = false;
        }
        purchaseRateManuallyOverridden = manualOverride && value != null && !value.trim().isEmpty();
    }

    private BigDecimal parseSafeBigDecimal(String text) {
        if (text == null || text.trim().isEmpty()) return BigDecimal.ZERO;
        try { return new BigDecimal(text.trim()); } catch (NumberFormatException e) { return BigDecimal.ZERO; }
    }

    private static BigDecimal effectivePacks(PurchaseItem item) {
        if (item == null) {
            return BigDecimal.ZERO;
        }
        BigDecimal ratio = item.getUnitRatio() != null && item.getUnitRatio().compareTo(BigDecimal.ONE) > 0
                ? item.getUnitRatio()
                : (item.getPackSize() != null && item.getPackSize().compareTo(BigDecimal.ZERO) > 0
                    ? item.getPackSize()
                    : BigDecimal.ONE);
        BigDecimal netUnits = PharmacyQuantityUtil.computeNetQuantityUnits(item.getQuantity(), item.getLooseQuantity(), ratio);
        return netUnits.divide(ratio, 8, RoundingMode.HALF_UP);
    }

    private void updateTotals() {
        BigDecimal grossTaxableTotal = BigDecimal.ZERO;
        
        // Step 1: Calculate Gross Taxable Base for all items
        for (PurchaseItem item : purchaseItems) {
            BigDecimal totalPacks = effectivePacks(item);
            BigDecimal itemGrossBase = item.getPurchaseRate().multiply(totalPacks);
            grossTaxableTotal = grossTaxableTotal.add(itemGrossBase);
        }

        BigDecimal cashDiscount = parseSafeBigDecimal(cashDiscountField.getText());
        
        // Prevent discount exceeding total
        if (cashDiscount.compareTo(grossTaxableTotal) > 0) {
            cashDiscount = grossTaxableTotal;
        }

        BigDecimal totalTax = BigDecimal.ZERO;
        BigDecimal totalSubtotal = BigDecimal.ZERO;
        BigDecimal sumLineNet = BigDecimal.ZERO;

        // Step 2: Proportional Allocation and Tax Calculation
        for (PurchaseItem item : purchaseItems) {
            BigDecimal totalPacks = effectivePacks(item);
            BigDecimal itemGrossBase = item.getPurchaseRate().multiply(totalPacks);
            
            BigDecimal allocatedDiscount = BigDecimal.ZERO;
            if (grossTaxableTotal.compareTo(BigDecimal.ZERO) > 0) {
                allocatedDiscount = itemGrossBase.multiply(cashDiscount)
                        .divide(grossTaxableTotal, 8, RoundingMode.HALF_UP);
            }
            
            BigDecimal adjustedTaxableValue = itemGrossBase.subtract(allocatedDiscount);
            
            BigDecimal cessPct = item.getCessPercent() != null ? item.getCessPercent() : BigDecimal.ZERO;
            TaxCalculationService.TaxBreakdown breakdown = taxCalculationService.calculate(
                    adjustedTaxableValue,
                    item.getTaxPercent(),
                    isInterstatePurchase,
                    false,
                    cessPct);
            
            // Update Item state (transient/calculated fields)
            item.setDiscountAmount(allocatedDiscount);
            item.setCgstAmount(breakdown.getCgst());
            item.setSgstAmount(breakdown.getSgst());
            item.setIgstAmount(breakdown.getIgst());
            item.setTaxAmount(breakdown.getTotalTax());
            item.setCessAmount(breakdown.getCessAmount());
            item.setNetAmount(breakdown.getNetAmount());
            
            // Landed Cost at pack level
            BigDecimal effectivePacks = totalPacks.add(BigDecimal.valueOf(item.getFreeQuantity()));
            if (effectivePacks.compareTo(BigDecimal.ZERO) > 0) {
                CompanySettings settings = null;
                try {
                    if (com.saitech.pos.util.TenantContext.getOptionalTenantId() != null) {
                        settings = CompanySettingsDAO.getCachedSettings();
                    }
                } catch (Exception ignored) {
                }
                boolean buyerGstRegistered = settings != null && settings.isGstRegistered();
                boolean itcEligible = "ELIGIBLE".equalsIgnoreCase(item.getItcEligibility());
                if (buyerGstRegistered && itcEligible) {
                    item.setLandedCost(breakdown.getTaxableValue().divide(effectivePacks, 4, RoundingMode.HALF_UP));
                } else {
                    item.setLandedCost(breakdown.getNetAmount().divide(effectivePacks, 4, RoundingMode.HALF_UP));
                }
            } else {
                item.setLandedCost(BigDecimal.ZERO);
            }
            
            totalSubtotal = totalSubtotal.add(itemGrossBase);
            totalTax = totalTax.add(breakdown.getTotalTax()).add(breakdown.getCessAmount());
            sumLineNet = sumLineNet.add(breakdown.getNetAmount());
        }

        BigDecimal otherCharges = parseSafeBigDecimal(otherChargesField.getText());
        BigDecimal unroundedTotal = sumLineNet.add(otherCharges);
        BigDecimal netTotal = unroundedTotal.setScale(0, RoundingMode.HALF_UP);
        BigDecimal roundOff = netTotal.subtract(unroundedTotal);

        subtotalLabel.setText(String.format("Rs. %,.2f", totalSubtotal));
        taxLabel.setText(String.format("Rs. %,.2f", totalTax));
        if (roundOffLabel != null) roundOffLabel.setText(String.format("%,.2f", roundOff));
        netTotalLabel.setText(String.format("Rs. %,.2f", netTotal));
        
        purchaseTable.refresh(); // Ensure table shows updated per-item amounts

        calculateBalance();
    }

    private void togglePartialPaymentFields(String status) {
        boolean isPartial = "Partial".equalsIgnoreCase(status) || "Partially Paid".equalsIgnoreCase(status);
        if (partialPaymentHBox != null) {
            partialPaymentHBox.setVisible(isPartial);
            partialPaymentHBox.setManaged(isPartial);
        }
        
        BigDecimal netTotal = getNetTotal();
        if ("Paid".equals(status)) {
            paidAmountField.setText(netTotal.toPlainString());
        } else if ("Pending".equals(status)) {
            paidAmountField.setText("0.00");
        } else if (isPartial && parseSafeBigDecimal(paidAmountField.getText()).compareTo(netTotal) >= 0) {
            paidAmountField.clear();
        }
        calculateBalance();
    }

    private void calculateBalance() {
        try {
            BigDecimal netTotal = getNetTotal();
            BigDecimal paid = parseSafeBigDecimal(paidAmountField.getText());
            BigDecimal balance = netTotal.subtract(paid);
            balanceAmountLabel.setText(String.format("Rs. %,.2f", balance));
        } catch (Exception e) {
            balanceAmountLabel.setText("Rs. 0.00");
        }
    }

    private BigDecimal getNetTotal() {
        try {
            String text = netTotalLabel.getText().replace("Rs. ", "").replace(",", "");
            return new BigDecimal(text);
        } catch (Exception e) {
            return BigDecimal.ZERO;
        }
    }

    @FXML
    public void savePurchase() {
        if (!dayClosureDAO.hasActiveShift()) {
            MainController.showShiftRequiredAndOpenDayClosure(dayClosureDAO.getTransactionBlockMessage());
            return;
        }
        if (purchaseItems.isEmpty()) {
            showAlert("Validation Error", "No items in purchase invoice.");
            return;
        }

        if (vendorComboBox.getValue() == null) {
            showAlert("Validation Error", "Please select a vendor.");
            return;
        }

        if (!validateGstCompliance()) {
            return;
        }

        final Vendor selectedVendor = vendorComboBox.getValue();
        final String invoiceNo = invoiceNoField.getText() != null ? invoiceNoField.getText().trim() : "";
        if (invoiceNo.isEmpty()) {
            showAlert("Validation Error", "Vendor Invoice Number is mandatory.");
            invoiceNoField.requestFocus();
            return;
        }
        final LocalDate invoiceDate = invoiceDatePicker.getValue();
        final String paymentMode = paymentModeComboBox.getValue() != null ? paymentModeComboBox.getValue() : "Cash";
        final String paymentStatus = paymentStatusComboBox.getValue() != null ? paymentStatusComboBox.getValue() : "Paid";
        final java.util.List<PurchaseItem> invoiceItems = new java.util.ArrayList<>(purchaseItems);
        final BigDecimal enteredPaidAmount = parseSafeBigDecimal(paidAmountField.getText());
        final BigDecimal otherCharges = parseSafeBigDecimal(otherChargesField.getText());
        final String ocReason = otherChargesReasonField.getText() != null ? otherChargesReasonField.getText().trim() : "";

        if (otherCharges.compareTo(BigDecimal.ZERO) > 0 && ocReason.isEmpty()) {
            showAlert("Audit Requirement", "Please provide a reason for 'Other Charges' for audit logging.");
            return;
        }
        if (invoiceDate == null) {
            showAlert("Validation Error", "Please select the vendor invoice date.");
            return;
        }

        setUIBusy(true);

        Task<Integer> saveTask = new Task<>() {
            @Override
            protected Integer call() throws Exception {
                com.saitech.pos.model.PurchaseInvoice invoice = new com.saitech.pos.model.PurchaseInvoice();
                invoice.setInvoiceNo(invoiceNo);
                invoice.setVendorInvoiceNo(invoiceNo);
                invoice.setInvoiceDate(invoiceDate);
                invoice.setPaymentMode(paymentMode);
                invoice.setPaymentStatus(paymentStatus);
                invoice.setVendorId(selectedVendor.getId());
                invoice.setVendorName(selectedVendor.getName());
                invoice.setPurchaseOrderRef(currentPoReference);
                invoice.setItems(invoiceItems);
                invoice.setOtherCharges(otherCharges);
                invoice.setOtherChargesReason(ocReason);

                BigDecimal baseTotal = BigDecimal.ZERO;
                BigDecimal totalTax = BigDecimal.ZERO;
                BigDecimal totalDiscount = BigDecimal.ZERO;
                BigDecimal totalCgst = BigDecimal.ZERO;
                BigDecimal totalSgst = BigDecimal.ZERO;
                BigDecimal totalIgst = BigDecimal.ZERO;

                for (PurchaseItem pi : invoiceItems) {
                    baseTotal = baseTotal.add(pi.getPurchaseRate().multiply(effectivePacks(pi)));
                    totalTax = totalTax.add(pi.getTaxAmount());
                    totalDiscount = totalDiscount.add(pi.getDiscountAmount() != null ? pi.getDiscountAmount() : BigDecimal.ZERO);
                    totalCgst = totalCgst.add(pi.getCgstAmount() != null ? pi.getCgstAmount() : BigDecimal.ZERO);
                    totalSgst = totalSgst.add(pi.getSgstAmount() != null ? pi.getSgstAmount() : BigDecimal.ZERO);
                    totalIgst = totalIgst.add(pi.getIgstAmount() != null ? pi.getIgstAmount() : BigDecimal.ZERO);
                }

                BigDecimal rawNetTotal = baseTotal.subtract(totalDiscount).add(totalTax).add(otherCharges);
                BigDecimal netTotal = rawNetTotal.setScale(0, RoundingMode.HALF_UP);
                BigDecimal roundOff = netTotal.subtract(rawNetTotal);

                invoice.setTotalAmount(baseTotal);
                invoice.setTaxAmount(totalTax);
                invoice.setCgstAmount(totalCgst);
                invoice.setSgstAmount(totalSgst);
                invoice.setIgstAmount(totalIgst);
                invoice.setDiscountAmount(totalDiscount);
                invoice.setNetAmount(netTotal);
                invoice.setOtherCharges(otherCharges);
                invoice.setRoundOff(roundOff);
                
                if (baseTotal.compareTo(BigDecimal.ZERO) > 0) {
                    invoice.setDiscountPercent(totalDiscount.multiply(new BigDecimal("100")).divide(baseTotal, 2, RoundingMode.HALF_UP));
                } else {
                    invoice.setDiscountPercent(BigDecimal.ZERO);
                }

                BigDecimal paid = enteredPaidAmount;
                if ("Paid".equals(paymentStatus)) {
                    paid = netTotal;
                } else if ("Pending".equals(paymentStatus)) {
                    paid = BigDecimal.ZERO;
                }

                if (paid.compareTo(BigDecimal.ZERO) < 0 || paid.compareTo(netTotal) > 0) {
                    throw new IllegalArgumentException("Paid amount must be between 0 and the net amount.");
                }
                if (("Partial".equalsIgnoreCase(paymentStatus) || "Partially Paid".equalsIgnoreCase(paymentStatus))
                        && (paid.compareTo(BigDecimal.ZERO) <= 0 || paid.compareTo(netTotal) >= 0)) {
                    throw new IllegalArgumentException("Partial payment requires a paid amount greater than 0 and less than the net amount.");
                }

                invoice.setPaidAmount(paid);
                invoice.setBalanceAmount(netTotal.subtract(paid));

                return purchaseDAO.savePurchase(invoice);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                int result = getValue();
                if (result > 0) {
                    showAlert("Success", "Procurement invoice saved and stock updated.");
                    newPurchase();
                } else {
                    showAlert("Error", "Error occurred while saving procurement invoice.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error saving purchase", getException());
                showAlert("Error", "Failed to save purchase: " + getException().getMessage());
            }
        };
        AppExecutor.runTask(saveTask);
    }

    private boolean validateGstCompliance() {
        Vendor vendor = vendorComboBox.getValue();
        boolean isB2B = false;
        if (vendor != null) {
            String regType = GstComplianceUtil.trimToEmpty(vendor.getGstRegistrationType());
            isB2B = vendor.isRegistered() || List.of(GstComplianceUtil.REGISTRATION_REGISTERED, GstComplianceUtil.REGISTRATION_COMPOSITION, GstComplianceUtil.REGISTRATION_SEZ).contains(regType);
        }

        // HSN is optional for purchases. Validate only when the user supplies a
        // value, so missing HSN never blocks either B2B or B2C procurement.
        for (PurchaseItem item : purchaseItems) {
            String hsn = GstComplianceUtil.trimToEmpty(item.getHsnCode());
            if (!hsn.isEmpty() && !GstComplianceUtil.isValidHsn(hsn)) {
                showAlert("Invalid HSN", "HSN code for '" + item.getItemName() + "' is invalid. HSN must be 4, 6, or 8 digits.");
                return false;
            }
        }

        // 2. Validate Vendor GSTIN for B2B
        if (vendor != null) {
            String gstin = GstComplianceUtil.trimToEmpty(vendor.getGstNo());

            if (isB2B && gstin.isEmpty()) {
                showAlert("Validation Error", "GSTIN is mandatory for B2B vendors. Vendor '" + vendor.getName() + "' is marked as Registered but has no GSTIN.");
                return false;
            } else if (!gstin.isEmpty() && !GstComplianceUtil.isValidOptionalGstin(gstin)) {
                showAlert("Invalid GSTIN", "GSTIN '" + gstin + "' for vendor '" + vendor.getName() + "' is invalid (format/checksum).");
                return false;
            }
            
            // 3. Tax Split vs Interstate Logic
            // isInterstatePurchase is a field in PurchaseController
            for (PurchaseItem item : purchaseItems) {
                if (isInterstatePurchase) {
                    if (item.getIgstAmount().compareTo(BigDecimal.ZERO) == 0 && item.getTaxAmount().compareTo(BigDecimal.ZERO) > 0) {
                        showAlert("Tax Logic Mismatch", "Interstate purchase detected, but item '" + item.getItemName() + "' has no IGST.");
                        return false;
                    }
                } else {
                    if (item.getIgstAmount().compareTo(BigDecimal.ZERO) > 0) {
                        showAlert("Tax Logic Mismatch", "Intrastate purchase detected, but item '" + item.getItemName() + "' has IGST instead of CGST/SGST.");
                        return false;
                    }
                }
            }
        }

        return true;
    }

    private void setUIBusy(boolean busy) {
        if (purchaseProgress != null) purchaseProgress.setVisible(busy);
        if (savePurchaseBtn != null) savePurchaseBtn.setDisable(busy);
        itemSearchField.setDisable(busy);
    }

    /**
     * Pre-fill the procurement entry form when receiving against a Purchase Order.
     * Called by PurchaseOrderHistoryController after opening purchase.fxml.
     */
    public void prefillFromPurchaseOrder(String orderRef, Vendor vendor, java.util.List<Shortage> poItems) {
        logger.info("Pre-filling procurement entry for PO: {} with {} items", orderRef, poItems.size());
        currentPoReference = orderRef;

        // Select vendor in ComboBox
        if (vendor != null) {
            selectVendor(upsertVendorOption(vendor));
        }

        // Show PO reference banner
        if (poReferenceBanner != null) {
            poReferenceBanner.setVisible(true);
            poReferenceBanner.setManaged(true);
        }
        if (poRefLabel != null) {
            poRefLabel.setText("📦 Receiving Against PO: " + orderRef);
        }
        if (poItemsLabel != null) {
            StringBuilder sb = new StringBuilder("Expected items: ");
            for (int i = 0; i < poItems.size(); i++) {
                Shortage s = poItems.get(i);
                int outstanding = Math.max(0, s.getRequestedQty() - s.getFulfilledQty());
                if (outstanding <= 0) continue;
                if (i > 0) sb.append(" • ");
                sb.append(s.getItemName()).append(" (qty: ").append(outstanding).append(")");
            }
            poItemsLabel.setText(sb.toString());
        }

        // Focus on item search for quick entry
        itemSearchField.requestFocus();
    }

    @FXML
    private void clearPoReference() {
        currentPoReference = null;
        if (poReferenceBanner != null) {
            poReferenceBanner.setVisible(false);
            poReferenceBanner.setManaged(false);
        }
    }

    @FXML
    private void newPurchase() {
        currentPoReference = null;
        purchaseItems.clear();
        updateTotals();
        invoiceNoField.setText("");
        pendingVendorSelectionId = null;
        vendorComboBox.getSelectionModel().clearSelection();
        syncVendorEditorText("");
        if (paymentModeComboBox != null) paymentModeComboBox.getSelectionModel().selectFirst();
        if (paymentStatusComboBox != null) paymentStatusComboBox.setValue("Paid");
        if (paidAmountField != null) paidAmountField.setText("");
        if (balanceAmountLabel != null) balanceAmountLabel.setText("Rs. 0.00");
        if (otherChargesField != null) otherChargesField.clear();
        if (otherChargesReasonField != null) otherChargesReasonField.clear();
        if (roundOffLabel != null) roundOffLabel.setText("0.00");
        invoiceDatePicker.setValue(LocalDate.now());
        clearPoReference();
        clearItemForm();
        refreshScanButtonState();
    }

    private void refreshScanButtonState() {
        if (scanInvoicesBtn != null) {
            com.saitech.pos.model.CompanySettings settings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            boolean hasKey = settings != null && settings.getGeminiApiKey() != null && !settings.getGeminiApiKey().trim().isEmpty();
            scanInvoicesBtn.setDisable(false);
            if (!hasKey) {
                scanInvoicesBtn.setTooltip(new Tooltip("Digital PDFs scan offline anytime. Configure Gemini API Key in Settings to scan photo/image bills."));
            } else {
                scanInvoicesBtn.setTooltip(null);
            }
        }
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private boolean showConfirmation(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        Optional<ButtonType> result = alert.showAndWait();
        return result.isPresent() && result.get() == ButtonType.OK;
    }

    private String buildSelectedItemDisplay(Item item) {
        if (item == null) {
            return "";
        }
        String barcode = item.getBarcode() != null ? item.getBarcode().trim() : "";
        return item.getName() + (barcode.isEmpty() ? "" : " (" + barcode + ")");
    }

    private void applyPendingVendorSelection() {
        if (pendingVendorSelectionId == null) {
            return;
        }
        for (Vendor vendor : vendorComboBox.getItems()) {
            if (vendor.getId() == pendingVendorSelectionId) {
                selectVendor(vendor);
                pendingVendorSelectionId = null;
                return;
            }
        }

        int vendorId = pendingVendorSelectionId;
        Task<Vendor> loadVendorTask = new Task<>() {
            @Override
            protected Vendor call() {
                return vendorDAO.getVendorById(vendorId);
            }

            @Override
            protected void succeeded() {
                if (pendingVendorSelectionId == null || pendingVendorSelectionId != vendorId) {
                    return;
                }
                Vendor vendor = getValue();
                if (vendor != null) {
                    selectVendor(upsertVendorOption(vendor));
                    pendingVendorSelectionId = null;
                }
            }

            @Override
            protected void failed() {
                if (pendingVendorSelectionId != null && pendingVendorSelectionId == vendorId) {
                    logger.error("Failed to load pending vendor {}", vendorId, getException());
                }
            }
        };
        AppExecutor.runTask(loadVendorTask);
    }

    private Vendor upsertVendorOption(Vendor vendor) {
        if (vendor == null) {
            return null;
        }
        for (Vendor option : vendorComboBox.getItems()) {
            if (option.getId() == vendor.getId()) {
                return option;
            }
        }
        vendorComboBox.getItems().add(0, vendor);
        return vendor;
    }

    private void mergeVendorOption(List<Vendor> options, Vendor vendor) {
        if (vendor == null) {
            return;
        }
        boolean exists = options.stream().anyMatch(option -> option.getId() == vendor.getId());
        if (!exists) {
            options.add(0, vendor);
        }
    }

    private void selectVendor(Vendor vendor) {
        if (vendor == null) {
            return;
        }
        vendorComboBox.getSelectionModel().select(vendor);
        syncVendorEditorText(vendor.getName());
        detectInterstatePurchase(vendor);
    }

    private void detectInterstatePurchase(Vendor vendor) {
        String companyState = null;
        try {
            com.saitech.pos.model.CompanySettings settings = companySettingsDAO.getSettings();
            if (settings != null && settings.getStateCode() != null) {
                companyState = settings.getStateCode().trim();
            }
        } catch (Exception e) {
            logger.warn("Could not retrieve company state code", e);
        }

        String vendorState = vendor.getStateCode() != null ? vendor.getStateCode().trim() : null;
        isInterstatePurchase = (companyState != null && vendorState != null && !companyState.equalsIgnoreCase(vendorState));

        // Toggle UI fields based on interstate detection
        cgstPercentField.setDisable(isInterstatePurchase);
        sgstPercentField.setDisable(isInterstatePurchase);
        igstPercentField.setDisable(!isInterstatePurchase);

        if (isInterstatePurchase) {
            cgstPercentField.setText("0");
            sgstPercentField.setText("0");
        } else {
            igstPercentField.setText("0");
        }
        
        refreshTaxColumnVisibility();
        updatePlaceOfSupplyIndicator();
    }

    private void refreshTaxColumnVisibility() {
        if (cgstCol != null) cgstCol.setVisible(!isInterstatePurchase);
        if (sgstCol != null) sgstCol.setVisible(!isInterstatePurchase);
        if (igstCol != null) igstCol.setVisible(isInterstatePurchase);
        
        // Also toggle entry fields visibility if needed (though they are disabled by current logic)
    }

    private void updatePlaceOfSupplyIndicator() {
        if (purchasePlaceOfSupplyLabel == null || purchaseTaxTypeLabel == null) return;
        
        Vendor vendor = vendorComboBox.getValue();
        if (vendor == null) {
            purchasePlaceOfSupplyLabel.setVisible(false);
            purchaseTaxTypeLabel.setVisible(false);
            return;
        }

        String stateCode = vendor.getStateCode() != null ? vendor.getStateCode().trim() : null;
        if (stateCode == null || stateCode.isEmpty()) {
            stateCode = GstComplianceUtil.extractStateCodeFromGstin(vendor.getGstNo());
        }

        if (stateCode != null && !stateCode.isEmpty()) {
            String posText = GstComplianceUtil.formatPlaceOfSupply(stateCode);
            purchasePlaceOfSupplyLabel.setText("POS: " + posText);
            purchasePlaceOfSupplyLabel.setVisible(true);
            
            purchaseTaxTypeLabel.setText(isInterstatePurchase ? "INTER-STATE" : "INTRA-STATE");
            purchaseTaxTypeLabel.setStyle(isInterstatePurchase 
                ? "-fx-text-fill: -t-danger; -fx-font-weight: bold;" 
                : "-fx-text-fill: -t-success; -fx-font-weight: bold;");
            purchaseTaxTypeLabel.setVisible(true);
        } else {
            purchasePlaceOfSupplyLabel.setVisible(false);
            purchaseTaxTypeLabel.setVisible(false);
        }
    }

    private void syncVendorEditorText(String text) {
        if (!vendorComboBox.isEditable()) {
            return;
        }
        vendorEditorInternalUpdate = true;
        try {
            vendorComboBox.getEditor().setText(text == null ? "" : text);
            vendorComboBox.getEditor().positionCaret(vendorComboBox.getEditor().getText().length());
        } finally {
            vendorEditorInternalUpdate = false;
        }
    }

    private Vendor findVendorMatch(List<Vendor> vendors, String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return vendors.stream()
                .filter(v -> v.getName() != null && v.getName().equalsIgnoreCase(trimmed))
                .findFirst()
                .orElse(null);
    }

    @FXML
    private void handleScanInvoices() {
        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Select Vendor Invoice Files (Photos or PDFs)");
        fileChooser.getExtensionFilters().addAll(
                new javafx.stage.FileChooser.ExtensionFilter("Invoice Files (*.pdf, *.jpg, *.jpeg, *.png, *.webp)", "*.pdf", "*.jpg", "*.jpeg", "*.png", "*.webp"),
                new javafx.stage.FileChooser.ExtensionFilter("PDF Files (*.pdf)", "*.pdf"),
                new javafx.stage.FileChooser.ExtensionFilter("Image Files (*.jpg, *.jpeg, *.png, *.webp)", "*.jpg", "*.jpeg", "*.png", "*.webp")
        );
        
        List<java.io.File> selectedFiles = fileChooser.showOpenMultipleDialog(purchaseTable.getScene().getWindow());
        if (selectedFiles == null || selectedFiles.isEmpty()) {
            return;
        }

        setUIBusy(true);

        javafx.concurrent.Task<List<com.saitech.pos.model.InvoiceExtractedData>> scanTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<com.saitech.pos.model.InvoiceExtractedData> call() throws Exception {
                com.saitech.pos.service.InvoiceScannerService scannerService = new com.saitech.pos.service.InvoiceScannerService();
                List<com.saitech.pos.model.InvoiceExtractedData> results = new ArrayList<>();
                List<String> errors = new ArrayList<>();

                for (java.io.File file : selectedFiles) {
                    try {
                        com.saitech.pos.model.InvoiceExtractedData data = scannerService.scanInvoice(file);
                        if (data != null) {
                            results.add(data);
                        }
                    } catch (Exception e) {
                        logger.error("Error scanning file: " + file.getName(), e);
                        errors.add(file.getName() + ": " + e.getMessage());
                    }
                }

                if (!errors.isEmpty()) {
                    throw new RuntimeException(String.join("\n", errors));
                }

                return results;
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                List<com.saitech.pos.model.InvoiceExtractedData> results = getValue();
                if (results == null || results.isEmpty()) {
                    showAlert("Scanning Failed", "No invoice details could be extracted.");
                    return;
                }
                openInvoiceReviewScreen(results);
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                Throwable exception = getException();
                String message = exception != null ? exception.getMessage() : "Unknown error";
                showAlert("Scanning Warning/Error", "Errors occurred during scanning:\n" + message);
            }
        };

        com.saitech.pos.util.AppExecutor.runTask(scanTask);
    }

    private void openInvoiceReviewScreen(List<com.saitech.pos.model.InvoiceExtractedData> dataList) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/invoice_review.fxml"));
            VBox page = loader.load();
            Stage stage = new Stage();
            stage.setTitle("Verify Extracted Invoice Bills");
            stage.initModality(Modality.WINDOW_MODAL);
            stage.initOwner(purchaseTable.getScene().getWindow());
            stage.setScene(com.saitech.pos.util.UiUtil.createStyledScene(getClass(), page));
            
            InvoiceReviewController controller = loader.getController();
            controller.setInvoices(dataList);
            
            stage.showAndWait();
            newPurchase();
        } catch (Exception e) {
            logger.error("Error opening Invoice Review UI", e);
            showAlert("Error", "Could not open Invoice Review Panel: " + e.getMessage());
        }
    }
}
