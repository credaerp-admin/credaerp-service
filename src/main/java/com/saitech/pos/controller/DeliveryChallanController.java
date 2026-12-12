package com.saitech.pos.controller;

import com.saitech.pos.dao.DeliveryChallanDAO;
import com.saitech.pos.model.DeliveryChallan;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Capabilities;

import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

/**
 * Controller for the Delivery Challan list screen (delivery_challan.fxml).
 *
 * <p>Features:
 * <ul>
 *   <li>Searchable, filterable table of all challans for the current tenant</li>
 *   <li>Status filter (All / DRAFT / DISPATCHED / INVOICED / RETURNED / CANCELLED)</li>
 *   <li>Date range filter</li>
 *   <li>Per-row actions: View, Dispatch, Print, Cancel</li>
 *   <li>KPI badges: Open (Draft+Dispatched) | Invoiced counts</li>
 * </ul>
 */
public class DeliveryChallanController implements Initializable {

    private static final Logger logger = LoggerFactory.getLogger(DeliveryChallanController.class);
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    // ── Injected UI ───────────────────────────────────────────────────────

    @FXML private VBox    rootPane;
    @FXML private Label   subHeaderLabel;
    @FXML private Label   openCountBadge;
    @FXML private Label   invoicedCountBadge;
    @FXML private Button  newChallanBtn;

    @FXML private TextField  searchField;
    @FXML private ComboBox<String> statusFilter;
    @FXML private DatePicker fromDate;
    @FXML private DatePicker toDate;
    @FXML private Button  searchBtn;
    @FXML private Button  clearBtn;

    @FXML private TableView<DeliveryChallan> challanTable;
    @FXML private TableColumn<DeliveryChallan, String> colChallanNo;
    @FXML private TableColumn<DeliveryChallan, String> colDate;
    @FXML private TableColumn<DeliveryChallan, String> colType;
    @FXML private TableColumn<DeliveryChallan, String> colCustomer;
    @FXML private TableColumn<DeliveryChallan, String> colItems;
    @FXML private TableColumn<DeliveryChallan, String> colValue;
    @FXML private TableColumn<DeliveryChallan, String> colStatus;
    @FXML private TableColumn<DeliveryChallan, Void>   colActions;

    @FXML private Label statusLabel;
    @FXML private Label totalLabel;

    // ── State ─────────────────────────────────────────────────────────────

    private final DeliveryChallanDAO dao = new DeliveryChallanDAO();
    private final ObservableList<DeliveryChallan> allChallans  = FXCollections.observableArrayList();
    private final ObservableList<DeliveryChallan> displayRows  = FXCollections.observableArrayList();

    // ── Init ──────────────────────────────────────────────────────────────

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        // Guard: only available for verticals that support delivery challans
        if (!Capabilities.supportsDeliveryChallan()) {
            if (rootPane != null) rootPane.setDisable(true);
            if (statusLabel != null) statusLabel.setText("Delivery Challan is not enabled for this business vertical.");
            return;
        }

        setupStatusFilter();
        setupTable();
        loadData();
    }

    private void setupStatusFilter() {
        statusFilter.setItems(FXCollections.observableArrayList(
                "All Statuses", "DRAFT", "DISPATCHED", "PARTIALLY_INVOICED",
                "INVOICED", "RETURNED", "CANCELLED"));
        statusFilter.getSelectionModel().selectFirst();
    }

    private void setupTable() {
        colChallanNo.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getChallanNo()));
        colDate.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().getChallanDate() != null
                        ? c.getValue().getChallanDate().format(DATE_FMT) : ""));
        colType.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getChallanType()));
        colCustomer.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getCustomerName()));
        colItems.setCellValueFactory(c -> new SimpleStringProperty(
                String.valueOf(c.getValue().getItems() != null ? c.getValue().getItems().size() : 0)));
        colValue.setCellValueFactory(c -> new SimpleStringProperty(
                "₹" + (c.getValue().getTotalValue() != null
                        ? c.getValue().getTotalValue().toPlainString() : "0.00")));

        // Status badge cell
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getStatus()));
        colStatus.setCellFactory(col -> new TableCell<>() {
            @Override protected void updateItem(String s, boolean empty) {
                super.updateItem(s, empty);
                if (empty || s == null) { setText(null); setStyle(""); return; }
                setText(s);
                String style = switch (s) {
                    case "DRAFT"              -> "-fx-background-color:#fef3c7; -fx-text-fill:#92400e;";
                    case "DISPATCHED"         -> "-fx-background-color:#dbeafe; -fx-text-fill:#1e40af;";
                    case "PARTIALLY_INVOICED" -> "-fx-background-color:#fce7f3; -fx-text-fill:#9d174d;";
                    case "INVOICED"           -> "-fx-background-color:#d1fae5; -fx-text-fill:#065f46;";
                    case "RETURNED"           -> "-fx-background-color:#f1f5f9; -fx-text-fill:#475569;";
                    case "CANCELLED"          -> "-fx-background-color:#fee2e2; -fx-text-fill:#991b1b;";
                    default                   -> "";
                };
                setStyle(style + "-fx-padding:3 10; -fx-background-radius:20; -fx-font-weight:700; -fx-font-size:11px;");
                setAlignment(Pos.CENTER);
            }
        });

        // Action buttons cell
        colActions.setCellFactory(col -> new TableCell<>() {
            private final Button viewBtn     = new Button("👁 View");
            private final Button dispatchBtn = new Button("🚛 Dispatch");
            private final Button linkInvBtn  = new Button("🔗 Link Inv");
            private final Button printBtn    = new Button("🖨 Print");
            {
                viewBtn.setStyle("-fx-background-color:#e0f2fe; -fx-text-fill:#0369a1; "
                        + "-fx-font-weight:700; -fx-padding:3 8; -fx-background-radius:6; -fx-cursor:hand;");
                dispatchBtn.setStyle("-fx-background-color:#d1fae5; -fx-text-fill:#065f46; "
                        + "-fx-font-weight:700; -fx-padding:3 8; -fx-background-radius:6; -fx-cursor:hand;");
                linkInvBtn.setStyle("-fx-background-color:#ede9fe; -fx-text-fill:#5b21b6; "
                        + "-fx-font-weight:700; -fx-padding:3 8; -fx-background-radius:6; -fx-cursor:hand;");
                printBtn.setStyle("-fx-background-color:#f1f5f9; -fx-text-fill:#475569; "
                        + "-fx-font-weight:700; -fx-padding:3 8; -fx-background-radius:6; -fx-cursor:hand;");
                viewBtn.setOnAction(e -> openChallanForm(getTableView().getItems().get(getIndex()), false));
                dispatchBtn.setOnAction(e -> handleDispatch(getTableView().getItems().get(getIndex())));
                linkInvBtn.setOnAction(e -> handleLinkInvoice(getTableView().getItems().get(getIndex())));
                printBtn.setOnAction(e -> handlePrint(getTableView().getItems().get(getIndex())));
            }
            @Override protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) { setGraphic(null); return; }
                DeliveryChallan dc = getTableView().getItems().get(getIndex());
                boolean isDraft = "DRAFT".equals(dc.getStatus());
                boolean canLink = ("DISPATCHED".equals(dc.getStatus()) || "PARTIALLY_INVOICED".equals(dc.getStatus()))
                        && dc.getSaleId() == null;
                dispatchBtn.setVisible(isDraft);
                dispatchBtn.setManaged(isDraft);
                linkInvBtn.setVisible(canLink);
                linkInvBtn.setManaged(canLink);
                HBox box = new HBox(6, viewBtn, dispatchBtn, linkInvBtn, printBtn);
                box.setAlignment(Pos.CENTER);
                setGraphic(box);
            }
        });

        challanTable.setItems(displayRows);
    }

    // ── Data Loading ──────────────────────────────────────────────────────

    private void loadData() {
        setStatus("Loading…");
        AppExecutor.runTask(new javafx.concurrent.Task<List<DeliveryChallan>>() {
            @Override protected List<DeliveryChallan> call() { return dao.getAllChallans(); }
            @Override protected void succeeded() {
                allChallans.setAll(getValue());
                applyFilter();
                updateBadges();
                setStatus("Loaded " + allChallans.size() + " challans");
            }
            @Override protected void failed() {
                setStatus("Error loading challans: " + getException().getMessage());
                logger.error("Error loading challans", getException());
            }
        });
    }

    private void applyFilter() {
        String query    = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase();
        String statusSel = statusFilter.getValue();
        LocalDate from  = fromDate.getValue();
        LocalDate to    = toDate.getValue();

        List<DeliveryChallan> filtered = allChallans.stream()
                .filter(dc -> {
                    if (!query.isEmpty()) {
                        boolean match = (dc.getChallanNo() != null && dc.getChallanNo().toLowerCase().contains(query))
                                || (dc.getCustomerName() != null && dc.getCustomerName().toLowerCase().contains(query));
                        if (!match) return false;
                    }
                    if (statusSel != null && !statusSel.startsWith("All")) {
                        if (!statusSel.equals(dc.getStatus())) return false;
                    }
                    if (from != null && dc.getChallanDate() != null && dc.getChallanDate().isBefore(from)) return false;
                    if (to != null && dc.getChallanDate() != null && dc.getChallanDate().isAfter(to)) return false;
                    return true;
                })
                .collect(Collectors.toList());

        displayRows.setAll(filtered);

        BigDecimal totalVal = filtered.stream()
                .map(dc -> dc.getTotalValue() != null ? dc.getTotalValue() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal approvalQty = filtered.stream()
                .filter(dc -> "DISPATCHED".equals(dc.getStatus()) || "PARTIALLY_INVOICED".equals(dc.getStatus()))
                .map(dc -> dc.getTotalQty() != null ? dc.getTotalQty() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        totalLabel.setText(filtered.size() + " challans · ₹" + totalVal.toPlainString()
                + " · Out on Approval: " + approvalQty.stripTrailingZeros().toPlainString() + " pcs");
    }

    private void updateBadges() {
        long open = allChallans.stream()
                .filter(dc -> "DRAFT".equals(dc.getStatus()) || "DISPATCHED".equals(dc.getStatus())
                        || "PARTIALLY_INVOICED".equals(dc.getStatus()))
                .count();
        long invoiced = allChallans.stream()
                .filter(dc -> "INVOICED".equals(dc.getStatus()))
                .count();
        Platform.runLater(() -> {
            openCountBadge.setText(String.valueOf(open));
            invoicedCountBadge.setText(String.valueOf(invoiced));
        });
    }

    // ── Handlers ──────────────────────────────────────────────────────────

    @FXML private void handleNewChallan() { openChallanForm(null, true); }

    @FXML private void handleSearch() { applyFilter(); }

    @FXML private void handleClear() {
        searchField.clear();
        statusFilter.getSelectionModel().selectFirst();
        fromDate.setValue(null);
        toDate.setValue(null);
        applyFilter();
    }

    private void handleDispatch(DeliveryChallan dc) {
        boolean confirmed = AlertUtil.showConfirm("Dispatch Challan",
                "Confirm Dispatch",
                "Mark challan " + dc.getChallanNo() + " as DISPATCHED?\nThis means goods have left the store.");
        if (!confirmed) return;
        AppExecutor.runTask(new javafx.concurrent.Task<Boolean>() {
            @Override protected Boolean call() { return dao.updateStatus(dc.getId(), "DISPATCHED"); }
            @Override protected void succeeded() {
                if (getValue()) {
                    AlertUtil.showInfo("Dispatched", "Challan " + dc.getChallanNo() + " marked as DISPATCHED.");
                    loadData();
                } else {
                    AlertUtil.showError("Error", "Could not update challan status.");
                }
            }
            @Override protected void failed() {
                AlertUtil.showError("Error", "Failed to dispatch: " + getException().getMessage());
            }
        });
    }

    private void handleLinkInvoice(DeliveryChallan dc) {
        TextInputDialog dlg = new TextInputDialog();
        dlg.setTitle("Link Tax Invoice");
        dlg.setHeaderText("Link challan " + dc.getChallanNo() + " to a Tax Invoice");
        dlg.setContentText("Invoice No:");
        dlg.showAndWait().ifPresent(invNo -> {
            String trimmed = invNo.trim();
            if (trimmed.isEmpty()) return;
            AppExecutor.runTask(new javafx.concurrent.Task<Boolean>() {
                @Override protected Boolean call() {
                    Integer saleId = dao.findSaleIdByInvoiceNo(trimmed);
                    if (saleId == null) {
                        throw new IllegalStateException("No active Tax Invoice found with number: " + trimmed);
                    }
                    return dao.linkToSale(dc.getId(), saleId);
                }
                @Override protected void succeeded() {
                    if (getValue()) {
                        AlertUtil.showInfo("Invoiced", "Challan " + dc.getChallanNo() + " linked to invoice " + trimmed + " and marked INVOICED.");
                        loadData();
                    } else {
                        AlertUtil.showError("Error", "Could not link challan to invoice " + trimmed + ".");
                    }
                }
                @Override protected void failed() {
                    Throwable ex = getException();
                    AlertUtil.showError("Link Failed", ex != null ? ex.getMessage() : "Could not link invoice.");
                }
            });
        });
    }

    private void handlePrint(DeliveryChallan dc) {
        // Load full challan with items for print
        AppExecutor.runTask(new javafx.concurrent.Task<DeliveryChallan>() {
            @Override protected DeliveryChallan call() { return dao.getChallanById(dc.getId()); }
            @Override protected void succeeded() {
                DeliveryChallan full = getValue();
                if (full != null) {
                    com.saitech.pos.util.print.DeliveryChallanPrintLayout.print(full);
                    dao.markPrinted(full.getId());
                } else {
                    AlertUtil.showError("Error", "Could not load challan details for printing.");
                }
            }
            @Override protected void failed() {
                AlertUtil.showError("Error", "Print failed: " + getException().getMessage());
            }
        });
    }

    private void openChallanForm(DeliveryChallan existing, boolean isNew) {
        try {
            FXMLLoader loader = new FXMLLoader(
                    getClass().getResource("/fxml/delivery_challan_form.fxml"));
            Parent root = loader.load();
            DeliveryChallanFormController ctrl = loader.getController();
            ctrl.initForm(existing, isNew);

            Stage stage = new Stage();
            stage.setTitle(isNew ? "New Delivery Challan" : "Challan — " + existing.getChallanNo());
            stage.initModality(Modality.APPLICATION_MODAL);
            Window owner = rootPane.getScene() != null ? rootPane.getScene().getWindow() : null;
            if (owner != null) stage.initOwner(owner);
            stage.setScene(new Scene(root));
            stage.setResizable(true);
            stage.showAndWait();

            // Refresh after dialog closes (save may have occurred)
            loadData();
        } catch (IOException ex) {
            logger.error("Failed to open delivery challan form", ex);
            AlertUtil.showError("Error", "Could not open challan form: " + ex.getMessage());
        }
    }

    // ── Utility ───────────────────────────────────────────────────────────

    private void setStatus(String msg) {
        Platform.runLater(() -> { if (statusLabel != null) statusLabel.setText(msg); });
    }
}
