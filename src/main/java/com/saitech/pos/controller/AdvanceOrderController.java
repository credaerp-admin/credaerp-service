package com.saitech.pos.controller;

import com.saitech.pos.dao.AdvanceOrderDAO;
import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.HeldSaleDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ItemVariantDAO;
import com.saitech.pos.model.AdvanceOrder;
import com.saitech.pos.model.AdvanceOrderItem;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.HeldSale;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.util.AdvanceOrderWorkflowUtil;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.PosWorkflowContext;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.SalePaymentUtil;
import javafx.animation.PauseTransition;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TableView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.Button;
import javafx.scene.control.TableCell;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Optional;
import java.util.ResourceBundle;

/**
 * Controller for the Advance Orders Management screen.
 *
 * <p>Features:
 * <ul>
 *   <li>Tabbed view: Pending | Procurement Needed | Ready for Pickup | All Orders</li>
 *   <li>Inline order creation form with live stock check per medicine</li>
 *   <li>Per-row actions: View Details, Mark Ready, Convert to POS, Cancel, Expire</li>
 *   <li>Server-side pagination + search debounce</li>
 *   <li>Auto-refresh every 60 seconds</li>
 * </ul>
 * </p>
 */
public class AdvanceOrderController implements Initializable {

    private static final Logger logger = LoggerFactory.getLogger(AdvanceOrderController.class);
    private static final int PAGE_SIZE = 12;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy");
    private static final DateTimeFormatter DT_FMT   = DateTimeFormatter.ofPattern("dd-MMM-yy HH:mm");

    // ── FXML Injections ────────────────────────────────────────────────────
    @FXML private VBox rootPane;
    @FXML private Label subHeaderLabel;
    @FXML private Label pendingCountBadge;
    @FXML private Label readyCountBadge;
    @FXML private ToggleGroup tabToggleGroup;
    @FXML private ToggleButton tabPending;
    @FXML private ToggleButton tabProcurement;
    @FXML private ToggleButton tabReady;
    @FXML private ToggleButton tabAll;
    @FXML private TextField searchField;
    @FXML private TableView<AdvanceOrder> ordersTable;
    @FXML private TableColumn<AdvanceOrder, String> colOrderNo;
    @FXML private TableColumn<AdvanceOrder, String> colCustomer;
    @FXML private TableColumn<AdvanceOrder, String> colMedicines;
    @FXML private TableColumn<AdvanceOrder, String> colRequiredBy;
    @FXML private TableColumn<AdvanceOrder, String> colStatus;
    @FXML private TableColumn<AdvanceOrder, String> colAdvancePaid;
    @FXML private TableColumn<AdvanceOrder, String> colCreatedAt;
    @FXML private TableColumn<AdvanceOrder, Void>   colActions;
    @FXML private Button prevPageBtn;
    @FXML private Button nextPageBtn;
    @FXML private Label pageInfoLabel;
    @FXML private Button newOrderBtn;

    // ── DAOs ───────────────────────────────────────────────────────────────
    private final AdvanceOrderDAO advanceOrderDAO = new AdvanceOrderDAO();
    private final ItemDAO         itemDAO         = new ItemDAO();
    private final ItemVariantDAO  variantDAO      = new ItemVariantDAO();
    private final CustomerDAO     customerDAO     = new CustomerDAO();
    private final HeldSaleDAO     heldSaleDAO     = new HeldSaleDAO();

    // ── State ───────────────────────────────────────────────────────────────
    private final ObservableList<AdvanceOrder> orders = FXCollections.observableArrayList();
    private int currentPage    = 0;
    private int totalCount     = 0;
    private String currentTab  = "ALL";
    private boolean loading    = false;

    private final PauseTransition searchDebounce = new PauseTransition(Duration.millis(400));
    private javafx.animation.Timeline autoRefresh;

    // ═══════════════════════════════════════════════════════════════════════
    // INITIALIZE
    // ═══════════════════════════════════════════════════════════════════════

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.SALES, rootPane)
                || !com.saitech.pos.util.LicenseManager.hasFeature(
                com.saitech.pos.model.LicenseFeature.ADVANCE_ORDERS)) return;
        if (!FeatureFlags.isPharmacy()) {
            if (subHeaderLabel != null) {
                subHeaderLabel.setText("Manage customer future item bookings & pre-orders — track fulfillment, procurement, and collection");
            }
            if (colMedicines != null) {
                colMedicines.setText("Items / Variants");
            }
        }
        setupTable();
        setupSearch();
        setupTabs();
        setupAutoRefresh();
        loadOrders();
    }

    private void setupTabs() {
        if (tabToggleGroup != null) {
            tabToggleGroup.selectedToggleProperty().addListener((obs, oldT, newT) -> {
                if (newT == null) {
                    if (oldT != null) oldT.setSelected(true);
                    return;
                }
                if      (newT == tabPending)    currentTab = AdvanceOrderDAO.STATUS_PENDING;
                else if (newT == tabProcurement) currentTab = "PROCUREMENT";  // pseudo-filter
                else if (newT == tabReady)      currentTab = AdvanceOrderDAO.STATUS_READY_FOR_PICKUP;
                else                            currentTab = "ALL";
                currentPage = 0;
                loadOrders();
            });
        }
        if (tabAll != null) tabAll.setSelected(true);
    }

    private void setupSearch() {
        if (searchField == null) return;
        searchField.textProperty().addListener((obs, o, n) -> {
            searchDebounce.setOnFinished(e -> { currentPage = 0; loadOrders(); });
            searchDebounce.playFromStart();
        });
    }

    private void setupTable() {
        if (ordersTable == null) return;
        ordersTable.setPlaceholder(new Label("No advance orders found."));
        ordersTable.setItems(orders);
        ordersTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);

        colOrderNo.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getOrderNo()));
        colOrderNo.setCellFactory(col -> new TableCell<>() {
            private final javafx.scene.text.Text text = new javafx.scene.text.Text();
            {
                text.wrappingWidthProperty().bind(col.widthProperty().subtract(10));
                text.setStyle("-fx-fill: -t-text-primary;");
            }
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); }
                else { text.setText(item); setGraphic(text); }
            }
        });
        colCustomer.setCellValueFactory(c -> {
            AdvanceOrder o = c.getValue();
            String phone = o.getCustomerPhone() != null && !o.getCustomerPhone().isBlank()
                    ? " • " + o.getCustomerPhone() : "";
            return new SimpleStringProperty(o.getCustomerName() + phone);
        });
        colMedicines.setCellValueFactory(c -> {
            List<AdvanceOrderItem> items = c.getValue().getItems();
            if (items == null || items.isEmpty()) return new SimpleStringProperty("Loading...");
            return new SimpleStringProperty(items.stream()
                .map(i -> {
                    String variantPart = (i.getVariantName() != null && !i.getVariantName().isBlank())
                            ? " [" + i.getVariantName() + "]" : "";
                    return i.getItemName() + variantPart + " (" + i.getQuantity() + ")";
                })
                .collect(java.util.stream.Collectors.joining("\n")));
        });
        colMedicines.setCellFactory(col -> new TableCell<>() {
            private final javafx.scene.text.Text text = new javafx.scene.text.Text();
            {
                text.wrappingWidthProperty().bind(col.widthProperty().subtract(10));
                text.setStyle("-fx-fill: -t-text-primary;");
            }
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setGraphic(null); }
                else { text.setText(item); setGraphic(text); }
            }
        });
        colRequiredBy.setCellValueFactory(c -> {
            LocalDate d = c.getValue().getRequiredByDate();
            return new SimpleStringProperty(d != null ? d.format(DATE_FMT) : "—");
        });
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getStatusDisplay()));
        colStatus.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); setGraphic(null); return; }
                Label badge = new Label(item);
                badge.setPadding(new Insets(3, 10, 3, 10));
                badge.setStyle("-fx-font-size:10px; -fx-font-weight:800; -fx-background-radius:999;");
                AdvanceOrder ao = getTableRow() != null ? (AdvanceOrder) getTableRow().getItem() : null;
                if (ao != null) badge.getStyleClass().add(ao.getStatusStyleClass());
                setGraphic(badge);
                setText(null);
            }
        });
        colAdvancePaid.setCellValueFactory(c -> {
            BigDecimal amt = c.getValue().getAdvanceAmountPaid();
            if (amt == null || amt.compareTo(BigDecimal.ZERO) == 0) return new SimpleStringProperty("—");
            return new SimpleStringProperty("Rs. " + String.format("%,.2f", amt));
        });
        colCreatedAt.setCellValueFactory(c -> {
            if (c.getValue().getCreatedAt() == null) return new SimpleStringProperty("—");
            return new SimpleStringProperty(c.getValue().getCreatedAt().toLocalDate().format(DATE_FMT));
        });

        colActions.setCellFactory(col -> new TableCell<>() {
            private final VBox box = buildActionBox();

            @Override protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                } else {
                    updateActions((AdvanceOrder) getTableRow().getItem(), box);
                    setGraphic(box);
                }
            }

            private VBox buildActionBox() {
                VBox vb = new VBox(5); // Stacked vertically with comfortable spacing
                vb.setAlignment(Pos.CENTER);
                return vb;
            }

            private void updateActions(AdvanceOrder o, VBox vb) {
                vb.getChildren().clear();
                if (o.isActive()) {
                    if (o.isReadyForConversion()) {
                        Button convertBtn = smallBtn("🛒 Convert", "-fx-background-color:#10b981; -fx-text-fill:white;", "Convert to POS Bill");
                        convertBtn.setOnAction(e -> handleConvertToSale(o));
                        vb.getChildren().add(convertBtn);
                    }
                    Button readyBtn = smallBtn("✅ Ready", "-fx-background-color:#1066c2; -fx-text-fill:white;", "Mark as Ready for Pickup");
                    readyBtn.setOnAction(e -> handleMarkReady(o));
                    readyBtn.setDisable(!AdvanceOrderDAO.STATUS_STOCK_AVAILABLE.equals(o.getStatus()));

                    Button printBtn = smallBtn("🖨️ Print", "-fx-background-color:#f1f5f9; -fx-text-fill:#334155; -fx-border-color:#cbd5e1; -fx-border-radius:8;", "Print Advance Order Copy");
                    printBtn.setOnAction(e -> handlePrint(o));

                    Button cancelBtn = smallBtn("❌ Cancel", "-fx-background-color:#fef2f2; -fx-text-fill:#ef4444; -fx-border-color:#fecaca; -fx-border-radius:8;", "Cancel Order");
                    cancelBtn.setOnAction(e -> handleCancel(o));

                    Button expireBtn = smallBtn("⏰ Expire", "-fx-background-color:#f1f5f9; -fx-text-fill:#64748b; -fx-border-color:#cbd5e1; -fx-border-radius:8;", "Mark as Expired");
                    expireBtn.setOnAction(e -> handleExpire(o));

                    vb.getChildren().addAll(readyBtn, printBtn, cancelBtn, expireBtn);
                } else {
                    Button printBtn = smallBtn("🖨️ Print", "-fx-background-color:#f1f5f9; -fx-text-fill:#334155; -fx-border-color:#cbd5e1; -fx-border-radius:8;", "Print Order Copy");
                    printBtn.setOnAction(e -> handlePrint(o));

                    Label done = new Label(o.getStatusDisplay());
                    done.setStyle("-fx-font-size:11px; -fx-text-fill:#64748b; -fx-font-weight:600;");
                    vb.getChildren().addAll(done, printBtn);
                }
            }

            private Button smallBtn(String text, String style, String tooltip) {
                Button b = new Button(text);
                b.setStyle(style + " -fx-font-size:12px; -fx-font-weight:700; -fx-padding:6 10; " +
                        "-fx-background-radius:8; -fx-cursor:hand; -fx-pref-width: 90px;"); // Added fixed width so they align well vertically
                if (tooltip != null) b.setTooltip(new Tooltip(tooltip));
                
                // Add hover effect via listeners (since we are using inline styles)
                String baseStyle = b.getStyle();
                b.setOnMouseEntered(e -> b.setStyle(baseStyle + " -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.15), 4, 0, 0, 2); -fx-opacity: 0.9;"));
                b.setOnMouseExited(e -> b.setStyle(baseStyle));
                
                return b;
            }
        });
    }

    private void setupAutoRefresh() {
        autoRefresh = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(Duration.minutes(1), e -> {
                    loadOrders();
                    refreshBadges();
                }));
        autoRefresh.setCycleCount(javafx.animation.Animation.INDEFINITE);

        if (rootPane != null) {
            rootPane.sceneProperty().addListener((obs, o, n) -> {
                if (n != null) autoRefresh.play();
                else           autoRefresh.stop();
            });
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // DATA LOADING
    // ═══════════════════════════════════════════════════════════════════════

    private void loadOrders() {
        if (loading) return;
        loading = true;
        if (ordersTable != null) ordersTable.setDisable(true);

        String statusFilter = resolveStatusFilter();
        String search = searchField != null ? searchField.getText() : null;
        int offset = currentPage * PAGE_SIZE;

        AppExecutor.runTask(new javafx.concurrent.Task<Map<String, Object>>() {
            @Override protected Map<String, Object> call() {
                Map<String, Object> result = new HashMap<>();
                result.put("count", advanceOrderDAO.getAdvanceOrdersCount(statusFilter, search));
                result.put("orders", advanceOrderDAO.getAdvanceOrders(statusFilter, search, offset, PAGE_SIZE));
                return result;
            }

            @Override protected void succeeded() {
                @SuppressWarnings("unchecked")
                List<AdvanceOrder> list = (List<AdvanceOrder>) getValue().get("orders");
                totalCount = (int) getValue().get("count");
                orders.setAll(list != null ? list : Collections.emptyList());
                updatePagination();
                refreshBadges();
                loading = false;
                if (ordersTable != null) ordersTable.setDisable(false);
            }

            @Override protected void failed() {
                logger.error("Failed to load advance orders", getException());
                loading = false;
                if (ordersTable != null) ordersTable.setDisable(false);
            }
        });
    }

    private String resolveStatusFilter() {
        return switch (currentTab) {
            case "PROCUREMENT" -> "PROCUREMENT";
            case "ALL"         -> null;
            default            -> currentTab;
        };
    }

    private void refreshBadges() {
        AppExecutor.runTask(new javafx.concurrent.Task<int[]>() {
            @Override protected int[] call() { return advanceOrderDAO.getAdvanceOrderStats(); }
            @Override protected void succeeded() {
                int[] stats = getValue();
                if (pendingCountBadge != null)
                    pendingCountBadge.setText(stats[0] > 0 ? String.valueOf(stats[0]) : "");
                if (readyCountBadge != null)
                    readyCountBadge.setText(stats[1] > 0 ? String.valueOf(stats[1]) : "");
            }
        });
    }

    private void updatePagination() {
        int totalPages = Math.max(1, (int) Math.ceil((double) totalCount / PAGE_SIZE));
        if (pageInfoLabel != null)
            pageInfoLabel.setText("Page " + (currentPage + 1) + " of " + totalPages +
                    " (" + totalCount + " orders)");
        if (prevPageBtn != null) prevPageBtn.setDisable(currentPage <= 0);
        if (nextPageBtn != null) nextPageBtn.setDisable((currentPage + 1) >= totalPages);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ACTION HANDLERS
    // ═══════════════════════════════════════════════════════════════════════

    @FXML
    private void handleNewOrder() {
        openNewOrderForm();
    }

    @FXML
    private void handlePrevPage() {
        if (currentPage > 0) { currentPage--; loadOrders(); }
    }

    @FXML
    private void handleNextPage() {
        int totalPages = (int) Math.ceil((double) totalCount / PAGE_SIZE);
        if (currentPage + 1 < totalPages) { currentPage++; loadOrders(); }
    }

    private void handleMarkReady(AdvanceOrder order) {
        String itemTermPlural = FeatureFlags.isPharmacy() ? "medicines" : "items";
        boolean confirmed = AlertUtil.showConfirm("Mark Ready for Pickup",
                "Mark order " + order.getOrderNo() + " as 'Ready for Pickup'?",
                "This indicates all " + itemTermPlural + " are available and the customer can be notified.");
        if (!confirmed) return;

        AppExecutor.runTask(new javafx.concurrent.Task<Boolean>() {
            @Override protected Boolean call() { return advanceOrderDAO.markReadyForPickup(order.getId()); }
            @Override protected void succeeded() {
                if (Boolean.TRUE.equals(getValue())) {
                    AlertUtil.showInfo("Order Updated", "Order " + order.getOrderNo() + " is now Ready for Pickup.");
                    loadOrders();
                } else {
                    AlertUtil.showError("Update Failed", "Could not update order status. Please try again.");
                }
            }
            @Override protected void failed() {
                AlertUtil.showError("Error", "Failed to update order: " + getException().getMessage());
            }
        });
    }

    private void handleCancel(AdvanceOrder order) {
        if (order.getAdvanceAmountPaid() != null && order.getAdvanceAmountPaid().compareTo(BigDecimal.ZERO) > 0) {
            handlePaidCancelWithRefund(order);
            return;
        }

        boolean confirmed = AlertUtil.showConfirm("Cancel Order",
                "Cancel advance order " + order.getOrderNo() + "?",
                "Reserved stock will be released. This action cannot be undone.");
        if (!confirmed) return;

        AppExecutor.runTask(new javafx.concurrent.Task<Boolean>() {
            @Override protected Boolean call() {
                return advanceOrderDAO.cancelOrder(order.getId(), "Manual cancellation by pharmacist");
            }
            @Override protected void succeeded() {
                if (Boolean.TRUE.equals(getValue())) {
                    AlertUtil.showInfo("Order Cancelled", "Order " + order.getOrderNo() + " has been cancelled and stock released.");
                    loadOrders();
                } else {
                    AlertUtil.showError("Cancel Failed", "Could not cancel order " + order.getOrderNo() + ".");
                }
            }
            @Override protected void failed() {
                AlertUtil.showError("Error", "Could not cancel order: " + getException().getMessage());
            }
        });
    }

    private void handlePaidCancelWithRefund(AdvanceOrder order) {
        BigDecimal refundableAmount = advanceOrderDAO.getRefundableAmount(order.getId());
        if (refundableAmount.compareTo(BigDecimal.ZERO) <= 0) {
            AlertUtil.showError("Refund Not Available",
                    "This paid advance order has no refundable balance. Please verify accounting before cancelling.");
            return;
        }

        Optional<PaidRefundRequest> request = showPaidRefundDialog(order, refundableAmount);
        if (request.isEmpty()) {
            return;
        }

        PaidRefundRequest refund = request.get();
        AppExecutor.runTask(new javafx.concurrent.Task<Boolean>() {
            @Override protected Boolean call() {
                return advanceOrderDAO.cancelPaidOrderWithRefund(order.getId(), refund.amount(),
                        refund.mode(), refund.referenceNo(), refund.reason());
            }
            @Override protected void succeeded() {
                if (Boolean.TRUE.equals(getValue())) {
                    AlertUtil.showInfo("Order Cancelled & Refunded",
                            "Order " + order.getOrderNo() + " has been cancelled and Rs. "
                                    + refund.amount() + " refunded via " + refund.mode() + ".");
                    loadOrders();
                } else {
                    AlertUtil.showError("Cancel Failed",
                            "Could not cancel and refund order " + order.getOrderNo()
                                    + ". Please verify refund/accounting settings.");
                }
            }
            @Override protected void failed() {
                AlertUtil.showError("Error", "Could not cancel paid order: " + getException().getMessage());
            }
        });
    }

    private Optional<PaidRefundRequest> showPaidRefundDialog(AdvanceOrder order, BigDecimal refundableAmount) {
        Dialog<PaidRefundRequest> dialog = new Dialog<>();
        dialog.setTitle("Cancel Paid Advance Order");
        dialog.setHeaderText("Refund required for " + order.getOrderNo());
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        TextField paidField = new TextField(formatAmount(order.getAdvanceAmountPaid()));
        paidField.setEditable(false);
        TextField refundField = new TextField(refundableAmount.setScale(2, RoundingMode.HALF_UP).toPlainString());
        refundField.setEditable(false);
        ComboBox<String> modeCombo = new ComboBox<>(FXCollections.observableArrayList(
                "Cash", "UPI", "Card", "Net Banking", "Cheque"));
        modeCombo.setValue(order.getPaymentMode() != null && !order.getPaymentMode().isBlank()
                ? order.getPaymentMode()
                : "Cash");
        TextField referenceField = new TextField();
        referenceField.setPromptText("UPI / card / cheque / bank reference");
        TextArea reasonArea = new TextArea();
        reasonArea.setPromptText("Reason for cancellation/refund");
        reasonArea.setPrefRowCount(3);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.addRow(0, new Label("Paid Amount"), paidField);
        grid.addRow(1, new Label("Refund Amount"), refundField);
        grid.addRow(2, new Label("Refund Mode"), modeCombo);
        grid.addRow(3, new Label("Reference No."), referenceField);
        grid.addRow(4, new Label("Reason"), reasonArea);
        dialog.getDialogPane().setContent(grid);

        Button okButton = (Button) dialog.getDialogPane().lookupButton(ButtonType.OK);
        okButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (modeCombo.getValue() == null || modeCombo.getValue().isBlank()) {
                AlertUtil.showError("Refund Mode Required", "Please select a refund mode.");
                event.consume();
                return;
            }
            if (reasonArea.getText() == null || reasonArea.getText().trim().isBlank()) {
                AlertUtil.showError("Reason Required", "Please enter a cancellation/refund reason.");
                event.consume();
            }
        });

        dialog.setResultConverter(buttonType -> {
            if (buttonType != ButtonType.OK) {
                return null;
            }
            return new PaidRefundRequest(
                    refundableAmount,
                    modeCombo.getValue(),
                    referenceField.getText() != null ? referenceField.getText().trim() : "",
                    reasonArea.getText() != null ? reasonArea.getText().trim() : "");
        });
        return dialog.showAndWait();
    }

    private String formatAmount(BigDecimal amount) {
        return amount != null ? amount.setScale(2, RoundingMode.HALF_UP).toPlainString() : "0.00";
    }

    private void handleExpire(AdvanceOrder order) {
        boolean confirmed = AlertUtil.showConfirm("Expire Order",
                "Mark order " + order.getOrderNo() + " as Expired?",
                "Use this when the customer did not arrive to collect. Reserved stock will be released.");
        if (!confirmed) return;

        AppExecutor.runTask(new javafx.concurrent.Task<Boolean>() {
            @Override protected Boolean call() { return advanceOrderDAO.expireOrder(order.getId()); }
            @Override protected void succeeded() {
                if (Boolean.TRUE.equals(getValue())) {
                    AlertUtil.showInfo("Order Expired", "Order " + order.getOrderNo() + " marked as expired. Stock released.");
                    loadOrders();
                } else {
                    AlertUtil.showError("Expire Failed", "Could not expire order " + order.getOrderNo() + ".");
                }
            }
            @Override protected void failed() {
                AlertUtil.showError("Error", "Could not expire order: " + getException().getMessage());
            }
        });
    }

    private void handlePrint(AdvanceOrder order) {
        AppExecutor.runTask(new javafx.concurrent.Task<AdvanceOrder>() {
            @Override protected AdvanceOrder call() {
                return advanceOrderDAO.getAdvanceOrderById(order.getId());
            }
            @Override protected void succeeded() {
                AdvanceOrder fullOrder = getValue();
                if (fullOrder != null) {
                    PrinterUtil.printAdvanceOrder(fullOrder);
                } else {
                    AlertUtil.showError("Print Error", "Could not load order details for printing.");
                }
            }
            @Override protected void failed() {
                AlertUtil.showError("Error", "Print job failed: " + getException().getMessage());
            }
        });
    }

    /**
     * Converts an advance order into a Held Sale and navigates to the POS terminal.
     * The pharmacist can then complete the sale normally.
     */
    private void handleConvertToSale(AdvanceOrder order) {
        String itemTermPlural = FeatureFlags.isPharmacy() ? "medicines" : "items";
        boolean confirmed = AlertUtil.showConfirm("Convert to Sale",
                "Convert advance order " + order.getOrderNo() + " to a POS sale?",
                "The POS terminal will open with all " + itemTermPlural + " pre-filled. " +
                "Complete the sale normally and the order will be marked as converted.");
        if (!confirmed) return;

        // Load full order with items
        AppExecutor.runTask(new javafx.concurrent.Task<AdvanceOrder>() {
            @Override protected AdvanceOrder call() {
                return advanceOrderDAO.getAdvanceOrderById(order.getId());
            }
            @Override protected void succeeded() {
                AdvanceOrder fullOrder = getValue();
                if (fullOrder == null || fullOrder.getItems() == null || fullOrder.getItems().isEmpty()) {
                    AlertUtil.showError("Error", "Could not load order details.");
                    return;
                }
                buildHeldSaleAndOpenPOS(fullOrder);
            }
            @Override protected void failed() {
                AlertUtil.showError("Error", "Failed to load order: " + getException().getMessage());
            }
        });
    }

    /**
     * Builds a {@link HeldSale} from the advance order items and opens the POS terminal
     * with those items pre-loaded via the resume-held-sale mechanism.
     */
    private void buildHeldSaleAndOpenPOS(AdvanceOrder order) {
        AppExecutor.runTask(new javafx.concurrent.Task<HeldSale>() {
            @Override
            protected HeldSale call() {
                HeldSale heldSale = buildHeldSale(order);
                heldSaleDAO.saveHeldSale(heldSale);
                return heldSale;
            }

            @Override
            protected void succeeded() {
                HeldSale heldSale = getValue();
                if (heldSale == null || heldSale.getId() <= 0) {
                    AlertUtil.showError("Error", "Could not prepare the POS bill for this advance order.");
                    return;
                }
                PosWorkflowContext.queueHeldSaleResume(heldSale.getId());
                openPosWithPendingHeldSale(order, heldSale);
            }

            @Override
            protected void failed() {
                logger.error("Error creating held sale from advance order", getException());
                AlertUtil.showError("Error", "Could not open POS with order items: " + getException().getMessage());
            }
        });
    }

    private HeldSale buildHeldSale(AdvanceOrder order) {
        HeldSale held = new HeldSale();
        held.setCustomerId(order.getCustomerId());
        held.setCustomerName(order.getCustomerName());
        held.setCustomerPhone(order.getCustomerPhone());
        held.setDoctorName(order.getDoctorName());
        held.setNotes(AdvanceOrderWorkflowUtil.formatHoldNotes(order.getId(), order.getOrderNo()));

        List<SaleItem> saleItems = buildSaleItemsFromAdvanceOrder(order);
        if (saleItems.isEmpty()) {
            throw new IllegalStateException("No billable items are available for this advance order.");
        }
        held.setItems(saleItems);
        held.setItemCount(saleItems.size());

        BigDecimal totalAmount = saleItems.stream()
                .map(item -> item.getNetAmount() != null ? item.getNetAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(0, RoundingMode.HALF_UP);
        held.setTotalAmount(totalAmount);

        List<SalePayment> payments = buildAdvancePayments(order, totalAmount);
        held.setPayments(payments);
        if (payments.size() > 1) {
            held.setPaymentMode("Split");
        } else if (payments.size() == 1) {
            held.setPaymentMode(payments.get(0).getPaymentMode());
        } else {
            held.setPaymentMode(order.getPaymentMode() != null && !order.getPaymentMode().isBlank()
                    ? order.getPaymentMode()
                    : "Cash");
        }

        return held;
    }

    private List<SaleItem> buildSaleItemsFromAdvanceOrder(AdvanceOrder order) {
        List<SaleItem> saleItems = new ArrayList<>();
        boolean wholesaleCustomer = isWholesaleCustomer(order);
        for (AdvanceOrderItem orderItem : order.getItems()) {
            if (!orderItem.isActive()) {
                continue;
            }
            saleItems.addAll(expandOrderItemToSaleItems(order.getId(), orderItem, wholesaleCustomer));
        }
        return saleItems;
    }

    private boolean isWholesaleCustomer(AdvanceOrder order) {
        if (FeatureFlags.isPharmacy() || order == null || order.getCustomerId() <= 0) {
            return false;
        }
        Customer customer = customerDAO.getCustomerById(order.getCustomerId());
        return customer != null && "WHOLESALE".equalsIgnoreCase(customer.getCustomerType());
    }

    private List<SaleItem> expandOrderItemToSaleItems(int advanceOrderId, AdvanceOrderItem orderItem,
                                                      boolean wholesaleCustomer) {
        if (orderItem.getItemId() <= 0) {
            throw new IllegalStateException("Advance order item " + orderItem.getItemName() + " is not linked to item master.");
        }

        Item item = itemDAO.getItemById(orderItem.getItemId());
        if (item == null) {
            throw new IllegalStateException("Item " + orderItem.getItemName() + " is no longer available in item master.");
        }

        if (!FeatureFlags.isPharmacy()) {
            ItemVariant variant = (orderItem.getVariantId() != null && orderItem.getVariantId() > 0)
                    ? variantDAO.getVariantById(orderItem.getVariantId())
                    : null;
            if (variant != null) {
                int avail = variant.getCurrentStock() != null ? variant.getCurrentStock() : 0;
                if (avail < orderItem.getQuantity()) {
                    throw new IllegalStateException("Insufficient stock for " + item.getName()
                            + " [" + variant.getDisplayLabel() + "]: available " + avail
                            + ", ordered " + orderItem.getQuantity() + ".");
                }
                return List.of(createSaleItemForRetail(item, variant, orderItem.getQuantity(), wholesaleCustomer));
            }
            List<ItemBatch> batches = itemDAO.getBatchesForSale(orderItem.getItemId(), advanceOrderId).stream()
                    .filter(batch -> POSController.isBatchSellable(batch, LocalDate.now()))
                    .toList();
            if (batches.isEmpty()) {
                int avail = item.getCurrentStock();
                if (avail < orderItem.getQuantity()) {
                    throw new IllegalStateException("Insufficient stock for " + item.getName()
                            + ": available " + avail + ", ordered " + orderItem.getQuantity() + ".");
                }
                return List.of(createSaleItemForRetail(item, null, orderItem.getQuantity(), wholesaleCustomer));
            }
        }

        List<ItemBatch> sellableBatches = itemDAO.getBatchesForSale(orderItem.getItemId(), advanceOrderId).stream()
                .filter(batch -> POSController.isBatchSellable(batch, LocalDate.now()))
                .toList();

        int remainingQty = orderItem.getQuantity();
        List<SaleItem> saleItems = new ArrayList<>();
        Map<Integer, Integer> remainingBatchQuantities = new LinkedHashMap<>();
        Map<Integer, ItemBatch> sellableBatchesById = new LinkedHashMap<>();
        for (ItemBatch batch : sellableBatches) {
            sellableBatchesById.put(batch.getId(), batch);
            remainingBatchQuantities.put(batch.getId(), batch.getQuantity());
        }

        if (orderItem.getProcurementReceipts() != null) {
            for (var receipt : orderItem.getProcurementReceipts()) {
                if (remainingQty <= 0) {
                    break;
                }
                if (receipt == null || receipt.getBatchId() == null || receipt.getBatchId() <= 0 || receipt.getQuantityReceived() <= 0) {
                    continue;
                }
                ItemBatch batch = sellableBatchesById.get(receipt.getBatchId());
                Integer batchAvailable = remainingBatchQuantities.get(receipt.getBatchId());
                if (batch == null || batchAvailable == null || batchAvailable <= 0) {
                    continue;
                }
                int allocatedQty = Math.min(remainingQty, Math.min(receipt.getQuantityReceived(), batchAvailable));
                if (allocatedQty <= 0) {
                    continue;
                }
                saleItems.add(createSaleItemFromBatch(item, batch, allocatedQty, wholesaleCustomer));
                remainingBatchQuantities.put(receipt.getBatchId(), batchAvailable - allocatedQty);
                remainingQty -= allocatedQty;
            }
        }

        for (ItemBatch batch : sellableBatches) {
            if (remainingQty <= 0) {
                break;
            }
            int batchAvailable = remainingBatchQuantities.getOrDefault(batch.getId(), 0);
            int allocatedQty = Math.min(remainingQty, batchAvailable);
            if (allocatedQty <= 0) {
                continue;
            }
            saleItems.add(createSaleItemFromBatch(item, batch, allocatedQty, wholesaleCustomer));
            remainingBatchQuantities.put(batch.getId(), batchAvailable - allocatedQty);
            remainingQty -= allocatedQty;
        }

        if (remainingQty > 0) {
            throw new IllegalStateException("Insufficient sellable stock to convert item " + item.getName()
                    + " for quantity " + orderItem.getQuantity() + ".");
        }

        return saleItems;
    }

    private SaleItem createSaleItemFromBatch(Item item, ItemBatch batch, int quantity,
                                             boolean wholesaleCustomer) {
        SaleItem saleItem = new SaleItem();
        saleItem.setItemId(item.getId());
        saleItem.setBatchId(batch.getId());
        saleItem.setItemName(item.getName());
        saleItem.setGenericName(item.getGenericName());
        saleItem.setRackName(item.getRackName());
        saleItem.setManufacturerName(item.getManufacturerName());
        saleItem.setVendorName(batch.getVendorName());
        saleItem.setBatchNo(batch.getBatchNo());
        saleItem.setHsnCode(item.getHsnCode());
        saleItem.setExpiryDate(batch.getExpiryDate());
        BigDecimal ratio = item.getStockMultiplier();
        if (ratio == null || ratio.compareTo(BigDecimal.ZERO) <= 0) {
            ratio = BigDecimal.ONE;
        }
        int packSize = ratio.intValue();
        int packs = quantity / packSize;
        int loose = quantity % packSize;

        saleItem.setQuantity(packs);
        saleItem.setLooseQuantity(loose);
        saleItem.setUnitRatio(ratio);
        saleItem.setNetContent(item.getPackingDisplay());
        if (FeatureFlags.isPharmacy()) {
            saleItem.setMrp(batch.getMrp() != null
                    ? batch.getMrp()
                    : (item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO));
        } else {
            saleItem.setBarcode(item.getBarcode());
            saleItem.setTagMrp(POSController.resolveTagMrp(item, null, batch));
            saleItem.setMrp(POSController.resolveEffectiveBillingRate(item, null, batch, wholesaleCustomer));
        }
        saleItem.setPurchaseRate(batch.getPurchaseRate() != null
                ? batch.getPurchaseRate()
                : (item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO));
        saleItem.setAvailableQuantity(batch.getQuantity());
        saleItem.setDiscountPercent(BigDecimal.ZERO);
        saleItem.setTaxPercent(item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO);
        saleItem.setGstSupplyCategory(item.getTaxType() != null
                ? item.getTaxType()
                : GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);
        saleItem.setItemPrice(BigDecimal.ZERO);
        saleItem.setCgstAmount(BigDecimal.ZERO);
        saleItem.setSgstAmount(BigDecimal.ZERO);
        saleItem.setTaxableValue(BigDecimal.ZERO);
        saleItem.setTaxAmount(BigDecimal.ZERO);
        saleItem.setPrescriptionRequired(item.isPrescriptionRequired());
        saleItem.setDrugScheduleName(item.getDrugScheduleName());
        recalculateSaleItemPricing(saleItem);
        return saleItem;
    }

    private SaleItem createSaleItemForRetail(Item item, ItemVariant variant, int quantity,
                                             boolean wholesaleCustomer) {
        SaleItem saleItem = new SaleItem();
        saleItem.setItemId(item.getId());
        saleItem.setBarcode(variant != null && variant.getBarcode() != null ? variant.getBarcode() : item.getBarcode());
        if (variant != null) {
            saleItem.setVariantId(variant.getId());
            saleItem.setVariantName(variant.getDisplayLabel());
            saleItem.setItemName(item.getName() + " [" + variant.getDisplayLabel() + "]");
            saleItem.setBatchNo(variant.getSku() != null ? variant.getSku() : "");
            saleItem.setPurchaseRate(variant.getPurchaseRate() != null ? variant.getPurchaseRate() : BigDecimal.ZERO);
            saleItem.setAvailableQuantity(variant.getCurrentStock() != null ? variant.getCurrentStock() : 0);
        } else {
            saleItem.setItemName(item.getName());
            saleItem.setBatchNo("");
            saleItem.setPurchaseRate(item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO);
            saleItem.setAvailableQuantity(item.getCurrentStock());
        }
        saleItem.setTagMrp(POSController.resolveTagMrp(item, variant, null));
        saleItem.setMrp(POSController.resolveEffectiveBillingRate(item, variant, null, wholesaleCustomer));
        saleItem.setRackName(item.getRackName());
        saleItem.setManufacturerName(item.getManufacturerName());
        saleItem.setHsnCode(item.getHsnCode());
        saleItem.setQuantity(Math.max(1, quantity));
        saleItem.setLooseQuantity(0);
        saleItem.setUnitRatio(BigDecimal.ONE);
        saleItem.setNetContent(item.getPackingDisplay());
        saleItem.setDiscountPercent(BigDecimal.ZERO);
        saleItem.setTaxPercent(item.getTaxPercentage() != null ? item.getTaxPercentage() : BigDecimal.ZERO);
        saleItem.setGstSupplyCategory(item.getTaxType() != null
                ? item.getTaxType()
                : GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);
        saleItem.setItemPrice(BigDecimal.ZERO);
        saleItem.setCgstAmount(BigDecimal.ZERO);
        saleItem.setSgstAmount(BigDecimal.ZERO);
        saleItem.setTaxableValue(BigDecimal.ZERO);
        saleItem.setTaxAmount(BigDecimal.ZERO);
        recalculateSaleItemPricing(saleItem);
        return saleItem;
    }

    private void recalculateSaleItemPricing(SaleItem saleItem) {
        BigDecimal mrpValue = com.saitech.pos.util.PharmacyQuantityUtil.calculateTotalValue(
                saleItem.getMrp(), saleItem.getQuantity(), saleItem.getLooseQuantity(), saleItem.getUnitRatio());
        BigDecimal discountAmount = mrpValue.multiply(saleItem.getDiscountPercent())
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        saleItem.setDiscountAmount(discountAmount);

        BigDecimal expectedNetAmount = mrpValue.subtract(discountAmount);
        BigDecimal taxPercent = saleItem.getTaxPercent() != null ? saleItem.getTaxPercent() : BigDecimal.ZERO;

        // Use centralized TaxCalculationService for consistent IGST/CGST/SGST handling
        com.saitech.pos.service.TaxCalculationService taxCalc = new com.saitech.pos.service.TaxCalculationService();
        com.saitech.pos.service.TaxCalculationService.TaxBreakdown breakdown = taxCalc.calculate(
                expectedNetAmount,
                taxPercent,
                false, // Advance orders default to intra-state; POS recalculates on conversion
                true   // Inclusive (MRP-based)
        );

        saleItem.setItemPrice(breakdown.getTaxableValue());
        saleItem.setTaxableValue(breakdown.getTaxableValue());
        saleItem.setCgstAmount(breakdown.getCgst());
        saleItem.setSgstAmount(breakdown.getSgst());
        saleItem.setIgstAmount(breakdown.getIgst());
        saleItem.setTaxAmount(breakdown.getTotalTax());
        saleItem.setNetAmount(breakdown.getNetAmount());
    }

    private List<SalePayment> buildAdvancePayments(AdvanceOrder order, BigDecimal totalAmount) {
        List<SalePayment> payments = new ArrayList<>();
        BigDecimal advanceAmount = order.getAdvanceAmountPaid() != null
                ? order.getAdvanceAmountPaid().max(BigDecimal.ZERO)
                : BigDecimal.ZERO;
        if (advanceAmount.compareTo(BigDecimal.ZERO) <= 0 || totalAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return payments;
        }

        BigDecimal appliedAdvance = advanceAmount.min(totalAmount);
        payments.add(new SalePayment(SalePaymentUtil.MODE_ADVANCE, appliedAdvance, null, null, null));

        return payments;
    }

    private void openPosWithPendingHeldSale(AdvanceOrder order, HeldSale heldSale) {
        if (rootPane != null && rootPane.getScene() != null) {
            javafx.scene.Node posBtn = rootPane.getScene().lookup("#posNavBtn");
            if (posBtn instanceof Button btn) {
                btn.fire();
                logger.info("Advance order {} prepared as held sale {} and queued for POS resume.",
                        order.getOrderNo(), heldSale.getHoldNo());
                return;
            }
        }
        logger.warn("Advance order {} was prepared as held sale {}, but POS navigation button was unavailable.",
                order.getOrderNo(), heldSale.getHoldNo());
        AlertUtil.showInfo("Open POS",
                "Advance order " + order.getOrderNo() + " is queued as held bill " + heldSale.getHoldNo()
                        + ". Open POS Terminal to continue.");
    }

    // ═══════════════════════════════════════════════════════════════════════
    // NEW ORDER FORM (Modal)
    // ═══════════════════════════════════════════════════════════════════════

    private void openNewOrderForm() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/advance_order_form.fxml"));
            loader.setClassLoader(getClass().getClassLoader());
            Parent root = loader.load();
            AdvanceOrderFormController formCtrl = loader.getController();
            formCtrl.setOnSaved(() -> {
                loadOrders();
                refreshBadges();
            });

            Stage stage = new Stage();
            stage.setTitle("New Advance Order");
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.setScene(new Scene(root));
            stage.setMinWidth(760);
            stage.setMinHeight(580);
            stage.showAndWait();
        } catch (IOException e) {
            logger.error("Could not open advance order form", e);
            AlertUtil.showError("Error", "Could not open the new order form.");
        }
    }

    private record PaidRefundRequest(BigDecimal amount, String mode, String referenceNo, String reason) {
    }
}
