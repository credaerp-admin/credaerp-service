package com.saitech.pos.controller;

import com.saitech.pos.dao.RetailAssistantBillDAO;
import com.saitech.pos.dao.HeldSaleDAO;
import com.saitech.pos.model.RetailAssistantBill;
import com.saitech.pos.model.RetailAssistantBillLine;
import com.saitech.pos.model.HeldSale;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.service.FirebaseEmailPasswordTokenProvider;
import com.saitech.pos.service.FirebaseRetailAssistantFirestoreClient;
import com.saitech.pos.service.FirebaseStoreSetupClient;
import com.saitech.pos.service.RetailAssistantBillConversionService;
import com.saitech.pos.service.RetailAssistantCloudClient;
import com.saitech.pos.service.RetailAssistantCloudException;
import com.saitech.pos.service.RetailAssistantConversionDecision;
import com.saitech.pos.service.RetailAssistantSyncCoordinator;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.LicenseManager;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.PosWorkflowContext;
import com.saitech.pos.util.print.RetailAssistantProvisionalPrintLayout;
import com.saitech.pos.dao.RetailAssistantCloudIdentityDAO;
import com.saitech.pos.dao.RetailAssistantFirebaseSessionDAO;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.Priority;
import javafx.geometry.Insets;

import java.math.BigDecimal;
import java.net.URL;
import java.util.List;
import java.util.ResourceBundle;
import java.util.UUID;

/** Owner-only review surface for retail provisional assistant bills. */
public class RetailAssistantBillsController implements Initializable {
    @FXML private TableView<RetailAssistantBill> billTable;
    @FXML private TableColumn<RetailAssistantBill, String> capturedCol;
    @FXML private TableColumn<RetailAssistantBill, String> customerCol;
    @FXML private TableColumn<RetailAssistantBill, String> phoneCol;
    @FXML private TableColumn<RetailAssistantBill, BigDecimal> amountCol;
    @FXML private TableColumn<RetailAssistantBill, String> statusCol;
    @FXML private TableColumn<RetailAssistantBill, String> assistantCol;
    @FXML private TableView<RetailAssistantBill> historyTable;
    @FXML private TableColumn<RetailAssistantBill, String> historyCapturedCol;
    @FXML private TableColumn<RetailAssistantBill, String> historyAssistantCol;
    @FXML private TableColumn<RetailAssistantBill, String> historyDeviceCol;
    @FXML private TableColumn<RetailAssistantBill, String> historyCustomerCol;
    @FXML private TableColumn<RetailAssistantBill, BigDecimal> historyAmountCol;
    @FXML private TableColumn<RetailAssistantBill, String> historyStatusCol;
    @FXML private TableView<RetailAssistantBillDAO.AssistantPerformance> performanceTable;
    @FXML private TableColumn<RetailAssistantBillDAO.AssistantPerformance, String> performanceAssistantCol;
    @FXML private TableColumn<RetailAssistantBillDAO.AssistantPerformance, String> performanceDeviceCol;
    @FXML private TableColumn<RetailAssistantBillDAO.AssistantPerformance, Number> performanceBillsCol;
    @FXML private TableColumn<RetailAssistantBillDAO.AssistantPerformance, Number> performanceCompletedCol;
    @FXML private TableColumn<RetailAssistantBillDAO.AssistantPerformance, BigDecimal> performanceValueCol;
    @FXML private Label performanceSummaryLabel;
    @FXML private Label detailsLabel;
    @FXML private Label transportLabel;
    @FXML private Label cloudIdentityLabel;
    @FXML private Label queueBadge;
    @FXML private Button copyCloudIdentityBtn;
    @FXML private Button connectFirebaseBtn;
    @FXML private Button setupAssistantBtn;
    @FXML private Button refreshBtn;
    @FXML private Button convertBtn;
    @FXML private Button rejectBtn;
    @FXML private Button retryAckBtn;
    @FXML private Button pdfBtn;

    private final RetailAssistantBillDAO billDAO = new RetailAssistantBillDAO();
    private final RetailAssistantCloudIdentityDAO identityDAO = new RetailAssistantCloudIdentityDAO();
    private final RetailAssistantFirebaseSessionDAO firebaseSessionDAO = new RetailAssistantFirebaseSessionDAO();
    private final HeldSaleDAO heldSaleDAO = new HeldSaleDAO();
    private RetailAssistantSyncCoordinator coordinator;
    private UUID activeCloudIdentity;
    private String licenseSubject;
    private String licenseKeyDigest;
    private long configuredMobileUsers;

    @Override public void initialize(URL url, ResourceBundle rb) {
        capturedCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(
                d.getValue().getCapturedAt() == null ? "" : d.getValue().getCapturedAt().toString()));
        customerCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().getCustomerName()));
        phoneCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().getCustomerPhone()));
        amountCol.setCellValueFactory(d -> new javafx.beans.property.SimpleObjectProperty<>(d.getValue().getNetAmount()));
        statusCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().getStatus()));
        assistantCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(assistantLabel(d.getValue())));
        configureHistoryColumns();
        configurePerformanceColumns();
        billTable.getSelectionModel().selectedItemProperty().addListener((o, old, value) -> showDetails(value));
        initializeCloudIdentity();
        configureTransport();
        refresh();
    }

    private void initializeCloudIdentity() {
        try {
            activeCloudIdentity = identityDAO.getOrCreateActiveKey();
            licenseSubject = LicenseManager.getCloudLicenseSubject();
            licenseKeyDigest = LicenseManager.getLicenseKeyDigest();
            cloudIdentityLabel.setText(activeCloudIdentity.toString());
            copyCloudIdentityBtn.setDisable(false);
        } catch (RuntimeException e) {
            cloudIdentityLabel.setText("Unavailable until a tenant is active");
            copyCloudIdentityBtn.setDisable(true);
        }
    }

    @FXML private void copyCloudIdentity() {
        if (activeCloudIdentity == null) return;
        // Recompute at copy time so an activated/renewed retail license is
        // reflected even when the screen was opened before license loading
        // completed. The subject is generated by the signed desktop license;
        // operators must never type it manually.
        licenseSubject = LicenseManager.getCloudLicenseSubject();
        licenseKeyDigest = LicenseManager.getLicenseKeyDigest();
        if (licenseSubject == null || licenseSubject.isBlank()) {
            transportLabel.setText("Setup values unavailable: activate a valid retail license first.");
            return;
        }
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString("STORE_ID=" + activeCloudIdentity
                + "\nLICENSE_SUBJECT=" + licenseSubject
                + "\nLICENSE_KEY_DIGEST=" + (licenseKeyDigest == null ? "" : licenseKeyDigest));
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        transportLabel.setText("Firebase setup values copied: Store ID, license subject, and key digest.");
    }

    private void configureTransport() {
        if (!LicenseManager.isLicenseValid()) {
            transportLabel.setText("Cloud transport disabled: the active CredaERP license is not valid.");
            return;
        }
        licenseSubject = LicenseManager.getCloudLicenseSubject();
        if (licenseSubject == null || licenseSubject.isBlank()) {
            transportLabel.setText("Cloud transport disabled: license identity is unavailable.");
            return;
        }
        String projectId = Constants.RETAIL_ASSISTANT_FIREBASE_PROJECT_ID;
        String apiKey = Constants.RETAIL_ASSISTANT_FIREBASE_WEB_API_KEY;
        if (projectId == null || projectId.isBlank() || apiKey == null || apiKey.isBlank()) {
            transportLabel.setText("Cloud transport is not configured. Add the Firebase project ID and Web API key to release configuration.");
            return;
        }
        RetailAssistantFirebaseSessionDAO.Session saved = firebaseSessionDAO.load(activeCloudIdentity);
        if (saved == null) {
            connectFirebaseBtn.setText("Connect store");
            transportLabel.setText("Connect this desktop to the owner Firebase account once to load assistant bills.");
            return;
        }
        connectFirebaseBtn.setText("Change account");
        createCoordinator(projectId, apiKey, saved.email(), null);
        transportLabel.setText("Connected to Firebase. Pulling bills for this store…");
    }

    @FXML private void connectFirebase() {
        if (activeCloudIdentity == null || !LicenseManager.isLicenseValid()) {
            transportLabel.setText("Activate a valid retail license before connecting the store.");
            return;
        }
        String projectId = Constants.RETAIL_ASSISTANT_FIREBASE_PROJECT_ID;
        String apiKey = Constants.RETAIL_ASSISTANT_FIREBASE_WEB_API_KEY;
        if (projectId == null || projectId.isBlank() || apiKey == null || apiKey.isBlank()) {
            transportLabel.setText("Firebase is not configured in this CredaERP release.");
            return;
        }
        TextField email = new TextField();
        email.setPromptText("owner@example.com");
        RetailAssistantFirebaseSessionDAO.Session saved = firebaseSessionDAO.load(activeCloudIdentity);
        if (saved != null) email.setText(saved.email());
        PasswordField password = new PasswordField();
        password.setPromptText("Firebase password");
        Label note = new Label("Used once to connect this desktop. The password is never saved.");
        note.setWrapText(true);
        note.setStyle("-fx-text-fill: #64748b; -fx-font-size: 11px;");
        VBox content = new VBox(10,
                new Label("Owner Firebase account"), email,
                new Label("Password"), password, note);
        content.setPadding(new Insets(8, 4, 4, 4));
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Connect Assistant Bills");
        dialog.setHeaderText("Connect this desktop to the owner store");
        dialog.getDialogPane().setContent(content);
        ButtonType connect = new ButtonType("Connect store", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(connect, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(connect).disableProperty().bind(
                email.textProperty().isEmpty().or(password.textProperty().isEmpty()));
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != connect) return;
        String ownerEmail = email.getText().trim();
        String ownerPassword = password.getText();
        createCoordinator(projectId, apiKey, ownerEmail, ownerPassword);
        transportLabel.setText("Connected to Firebase. Pulling bills for this store…");
        refresh();
    }

    @FXML private void setupAssistant() {
        if (activeCloudIdentity == null || !LicenseManager.isLicenseValid()) {
            transportLabel.setText("Activate a valid retail license before setting up store mobile access.");
            return;
        }
        String projectId = Constants.RETAIL_ASSISTANT_FIREBASE_PROJECT_ID;
        String apiKey = Constants.RETAIL_ASSISTANT_FIREBASE_WEB_API_KEY;
        if (projectId == null || projectId.isBlank() || apiKey == null || apiKey.isBlank()) {
            transportLabel.setText("Firebase is not configured in this CredaERP release.");
            return;
        }
        TextField ownerEmail = new TextField();
        ownerEmail.setPromptText("owner@example.com");
        PasswordField ownerPassword = new PasswordField();
        PasswordField assistantPassword = new PasswordField();
        TextField assistantEmail = new TextField();
        assistantEmail.setPromptText("assistant@example.com");
        CheckBox useOwnerAccount = new CheckBox("Use the owner account on mobile (single-owner store)");
        TextField deviceId = new TextField("store-mobile");
        deviceId.setPromptText("Example: counter-phone");
        Label deviceHint = new Label("Suggested device name; change it only when setting up another phone.");
        deviceHint.setWrapText(true);
        deviceHint.setStyle("-fx-text-fill: #64748b; -fx-font-size: 11px;");
        Label note = new Label("The owner account must already be connected to this store. Add one separate mobile account per assistant; repeat this setup for additional assistants. Passwords are used only for Firebase sign-in and are never saved.");
        note.setWrapText(true);
        note.setStyle("-fx-text-fill: #64748b; -fx-font-size: 11px;");
        GridPane grid = new GridPane();
        grid.setHgap(12); grid.setVgap(9); grid.setPadding(new Insets(8, 4, 4, 4));
        ColumnConstraints labelColumn = new ColumnConstraints();
        labelColumn.setMinWidth(145);
        ColumnConstraints inputColumn = new ColumnConstraints();
        inputColumn.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labelColumn, inputColumn);
        grid.add(new Label("Owner account"), 0, 0, 2, 1);
        grid.addRow(1, new Label("Email"), ownerEmail);
        grid.addRow(2, new Label("Password"), ownerPassword);
        grid.add(new Separator(), 0, 3, 2, 1);
        grid.add(new Label("Mobile app account"), 0, 4, 2, 1);
        grid.addRow(5, new Label("Email"), assistantEmail);
        grid.addRow(6, new Label("Password"), assistantPassword);
        grid.add(useOwnerAccount, 0, 7, 2, 1);
        grid.add(new Label("Mobile device name"), 0, 8);
        grid.add(deviceId, 1, 8);
        grid.add(deviceHint, 1, 9);
        grid.add(note, 0, 10, 2, 1);
        ownerEmail.textProperty().addListener((o, oldValue, newValue) -> {
            if (useOwnerAccount.isSelected()) assistantEmail.setText(newValue);
        });
        ownerPassword.textProperty().addListener((o, oldValue, newValue) -> {
            if (useOwnerAccount.isSelected()) assistantPassword.setText(newValue);
        });
        useOwnerAccount.selectedProperty().addListener((o, wasSelected, selected) -> {
            assistantEmail.setDisable(selected);
            assistantPassword.setDisable(selected);
            if (selected) {
                assistantEmail.setText(ownerEmail.getText());
                assistantPassword.setText(ownerPassword.getText());
            }
        });
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Set up store mobile access");
        dialog.setHeaderText("Connect a mobile user to this store");
        dialog.getDialogPane().setContent(grid);
        ButtonType save = new ButtonType("Save mobile access", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(save).disableProperty().bind(
                ownerEmail.textProperty().isEmpty().or(ownerPassword.textProperty().isEmpty())
                        .or(assistantEmail.textProperty().isEmpty()).or(assistantPassword.textProperty().isEmpty())
                        .or(deviceId.textProperty().isEmpty()));
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != save) return;

        String project = projectId.trim();
        String key = apiKey.trim();
        String ownerMail = ownerEmail.getText().trim();
        String ownerPass = ownerPassword.getText();
        String assistantMail = assistantEmail.getText().trim();
        String assistantPass = useOwnerAccount.isSelected() ? ownerPass : assistantPassword.getText();
        String scannerId = deviceId.getText().trim();
        transportLabel.setText("Saving mobile access and binding the device…");
        setupAssistantBtn.setDisable(true);
        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override protected Void call() throws Exception {
                FirebaseEmailPasswordTokenProvider tokens = new FirebaseEmailPasswordTokenProvider(
                        key, () -> new FirebaseEmailPasswordTokenProvider.Credentials(ownerMail, ownerPass));
                FirebaseStoreSetupClient setup = new FirebaseStoreSetupClient(project, key, activeCloudIdentity, tokens);
                setup.provisionAssistant(assistantMail, assistantPass, scannerId, ownerMail);
                configuredMobileUsers = setup.listMembers().stream().filter(m -> m.active() && !"owner".equals(m.role())).count();
                return null;
            }
            @Override protected void succeeded() {
                setupAssistantBtn.setDisable(false);
                transportLabel.setText("Mobile access is ready. " + configuredMobileUsers + " assistant account"
                        + (configuredMobileUsers == 1 ? "" : "s") + " configured. Sign in with " + assistantMail + ".");
            }
            @Override protected void failed() {
                setupAssistantBtn.setDisable(false);
                Throwable error = getException();
                transportLabel.setText("Mobile access setup failed: " + (error == null ? "unknown error" : error.getMessage()));
            }
        });
    }

    private void createCoordinator(String projectId, String apiKey, String email, String password) {
        FirebaseEmailPasswordTokenProvider.SessionStore store = new FirebaseEmailPasswordTokenProvider.SessionStore() {
            @Override public FirebaseEmailPasswordTokenProvider.Session load() {
                RetailAssistantFirebaseSessionDAO.Session s = firebaseSessionDAO.load(activeCloudIdentity);
                return s == null ? null : new FirebaseEmailPasswordTokenProvider.Session(s.email(), s.refreshToken());
            }
            @Override public void save(String savedEmail, String refreshToken) {
                firebaseSessionDAO.save(activeCloudIdentity, savedEmail, refreshToken);
            }
            @Override public void clear() { firebaseSessionDAO.clear(activeCloudIdentity); }
        };
        java.util.function.Supplier<FirebaseEmailPasswordTokenProvider.Credentials> credentials = null;
        if (password != null && !password.isBlank()) {
            credentials = () -> new FirebaseEmailPasswordTokenProvider.Credentials(email, password);
        }
        FirebaseEmailPasswordTokenProvider tokenProvider = new FirebaseEmailPasswordTokenProvider(apiKey, credentials, store);
        RetailAssistantCloudClient cloud = new FirebaseRetailAssistantFirestoreClient(
                projectId.trim(), activeCloudIdentity, tokenProvider, licenseSubject);
        coordinator = new RetailAssistantSyncCoordinator(cloud);
    }

    @FXML private void refresh() {
        if (coordinator == null) { loadLocalBills(); return; }
        setBusy(true);
        AppExecutor.runTask(new javafx.concurrent.Task<RetailAssistantSyncCoordinator.PullResult>() {
            @Override protected RetailAssistantSyncCoordinator.PullResult call() throws Exception {
                try { coordinator.retryCompletedCloudAcknowledgements(200); } catch (Exception ignored) { }
                return coordinator.pullPending();
            }
            @Override protected void succeeded() { loadLocalBills(); }
            @Override protected void failed() {
                String message = getException() == null ? "unknown error" : getException().getMessage();
                transportLabel.setText("Cloud pull failed: " + message + ". Use Connect store if the session expired.");
                loadLocalBills();
            }
        });
    }

    private void loadLocalBills() {
        AppExecutor.runTask(new javafx.concurrent.Task<List<RetailAssistantBill>>() {
            @Override protected List<RetailAssistantBill> call() { return billDAO.findPending(200); }
            @Override protected void succeeded() {
                List<RetailAssistantBill> bills = getValue();
                billTable.setItems(FXCollections.observableArrayList(bills));
                if (queueBadge != null) queueBadge.setText(bills.size() + " pending");
                loadHistoryAndPerformance();
                if (coordinator != null) transportLabel.setText("Connected to Firebase. " + bills.size() + " pending bill" + (bills.size() == 1 ? "" : "s") + ".");
                setBusy(false);
            }
            @Override protected void failed() { setBusy(false); AlertUtil.showError("Assistant Bills", "Could not load pending bills."); }
        });
    }

    private void configureHistoryColumns() {
        historyCapturedCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(
                d.getValue().getCapturedAt() == null ? "" : d.getValue().getCapturedAt().toString()));
        historyAssistantCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(assistantLabel(d.getValue())));
        historyDeviceCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().getDeviceId()));
        historyCustomerCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().getCustomerName()));
        historyAmountCol.setCellValueFactory(d -> new javafx.beans.property.SimpleObjectProperty<>(d.getValue().getNetAmount()));
        historyStatusCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().getStatus()));
    }

    private void configurePerformanceColumns() {
        performanceAssistantCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(
                d.getValue().assistantEmail() + "\n" + d.getValue().assistantUserId()));
        performanceDeviceCol.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(d.getValue().deviceId()));
        performanceBillsCol.setCellValueFactory(d -> new javafx.beans.property.SimpleLongProperty(d.getValue().billCount()).asObject());
        performanceCompletedCol.setCellValueFactory(d -> new javafx.beans.property.SimpleLongProperty(d.getValue().completedCount()).asObject());
        performanceValueCol.setCellValueFactory(d -> new javafx.beans.property.SimpleObjectProperty<>(d.getValue().totalValue()));
    }

    private void loadHistoryAndPerformance() {
        AppExecutor.runTask(new javafx.concurrent.Task<List<Object>>() {
            @Override protected List<Object> call() {
                List<Object> result = new java.util.ArrayList<>();
                result.add(billDAO.findHistory(5000));
                result.add(billDAO.findPerformance());
                return result;
            }
            @Override protected void succeeded() {
                @SuppressWarnings("unchecked") List<RetailAssistantBill> history = (List<RetailAssistantBill>) getValue().get(0);
                @SuppressWarnings("unchecked") List<RetailAssistantBillDAO.AssistantPerformance> performance =
                        (List<RetailAssistantBillDAO.AssistantPerformance>) getValue().get(1);
                historyTable.setItems(FXCollections.observableArrayList(history));
                performanceTable.setItems(FXCollections.observableArrayList(performance));
                long completed = performance.stream().mapToLong(RetailAssistantBillDAO.AssistantPerformance::completedCount).sum();
                BigDecimal total = performance.stream().map(RetailAssistantBillDAO.AssistantPerformance::totalValue)
                        .filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
                performanceSummaryLabel.setText(performance.size() + " mobile user" + (performance.size() == 1 ? "" : "s")
                        + " • " + completed + " completed sale" + (completed == 1 ? "" : "s")
                        + " • Rs. " + money(total) + " completed value");
            }
        });
    }

    private static String assistantLabel(RetailAssistantBill bill) {
        if (bill == null) return "";
        String email = bill.getAssistantEmail();
        if (email != null && !email.isBlank()) return email;
        return bill.getAssistantUserId() == null || bill.getAssistantUserId().isBlank()
                ? "Unknown mobile user" : bill.getAssistantUserId();
    }

    @FXML private void convertSelected() {
        RetailAssistantBill bill = billTable.getSelectionModel().getSelectedItem();
        if (bill == null) { AlertUtil.showError("Assistant Bills", "Select a provisional bill first."); return; }
        if (coordinator == null) { AlertUtil.showError("Assistant Bills", "Cloud transport is not configured."); return; }
        prepareAndOpenPos(bill);
    }

    private void prepareAndOpenPos(RetailAssistantBill bill) {
        setBusy(true);
        AppExecutor.runTask(new javafx.concurrent.Task<Integer>() {
            @Override protected Integer call() throws Exception {
                if (!coordinator.claim(bill.getRequestId())) {
                    throw new IllegalStateException("This bill was already claimed or is no longer available.");
                }
                try {
                    HeldSale held = new RetailAssistantBillConversionService().preparePosHeldSale(bill);
                    heldSaleDAO.saveHeldSale(held);
                    return held.getId();
                } catch (Exception preparationFailure) {
                    try { coordinator.retry(bill.getRequestId()); } catch (Exception ignored) { }
                    throw preparationFailure;
                }
            }
            @Override protected void succeeded() {
                setBusy(false);
                PosWorkflowContext.queueHeldSaleResume(getValue());
                PosWorkflowContext.queueAssistantRequest(bill.getRequestId());
                javafx.scene.Node posButton = refreshBtn.getScene() == null ? null : refreshBtn.getScene().lookup("#posNavBtn");
                if (posButton instanceof Button button) button.fire();
                else AlertUtil.showInfo("Assistant Bills", "The bill is prepared as a held POS bill. Open POS Terminal to continue.");
            }
            @Override protected void failed() {
                setBusy(false);
                AlertUtil.showError("Assistant Bills", getException() == null ? "Could not prepare the POS bill." : getException().getMessage());
                refresh();
            }
        });
    }

    @FXML private void exportSelectedPdf() {
        RetailAssistantBill bill = billTable.getSelectionModel().getSelectedItem();
        if (bill == null) { AlertUtil.showError("Assistant Bills", "Select a provisional bill first."); return; }
        PrinterUtil.exportTransactionToPdf(RetailAssistantProvisionalPrintLayout.document(bill), null, ok -> { });
    }

    private void selectCustomerAndPayment(RetailAssistantBill bill) {
        try {
            PaymentDecision payment = paymentDialog(bill);
            if (payment == null) return;
            if (!coordinator.claim(bill.getRequestId())) {
                AlertUtil.showError("Assistant Bills", "This bill was already claimed or is no longer available.");
                refresh();
                return;
            }
            RetailAssistantConversionDecision decision = new RetailAssistantConversionDecision(
                    RetailAssistantConversionDecision.AUTO_CUSTOMER_ID,
                    payment.payments(), payment.cashReceived(), payment.changeDue(), "Owner reviewed");
            setBusy(true);
            AppExecutor.runTask(new javafx.concurrent.Task<com.saitech.pos.model.SaleInvoice>() {
                @Override protected com.saitech.pos.model.SaleInvoice call() throws Exception {
                    return coordinator.convertClaimed(bill.getRequestId(), decision, new RetailAssistantBillConversionService());
                }
                @Override protected void succeeded() { setBusy(false); AlertUtil.showInfo("Assistant Bills", "Official invoice " + getValue().getInvoiceNo() + " created."); refresh(); }
                @Override protected void failed() { setBusy(false); AlertUtil.showError("Assistant Bills", getException().getMessage()); refresh(); }
            });
        } catch (Exception e) { AlertUtil.showError("Assistant Bills", "Could not start official invoice conversion."); }
    }

    private PaymentDecision paymentDialog(RetailAssistantBill bill) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Confirm payment");
        dialog.setHeaderText("Official total: Rs. " + money(bill.getNetAmount()));
        ComboBox<String> mode = new ComboBox<>(FXCollections.observableArrayList("Cash", "Card", "UPI", "Credit"));
        mode.getSelectionModel().select("Cash");
        TextField received = new TextField(money(bill.getNetAmount()));
        GridPane grid = new GridPane(); grid.setHgap(10); grid.setVgap(10);
        grid.addRow(0, new Label("Payment mode"), mode); grid.addRow(1, new Label("Cash received"), received);
        dialog.getDialogPane().setContent(grid); dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return null;
        try {
            BigDecimal total = bill.getNetAmount().setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal cash = new BigDecimal(received.getText().trim()).setScale(2, java.math.RoundingMode.HALF_UP);
            boolean cashMode = "Cash".equals(mode.getValue());
            if (cashMode && cash.compareTo(total) < 0) {
                AlertUtil.showError("Assistant Bills", "Cash received cannot be less than the official total.");
                return null;
            }
            BigDecimal change = cashMode ? cash.subtract(total).max(BigDecimal.ZERO) : BigDecimal.ZERO;
            return new PaymentDecision(List.of(new SalePayment(mode.getValue(), total, null, null, null)),
                    cashMode ? cash : BigDecimal.ZERO, change);
        } catch (NumberFormatException e) { AlertUtil.showError("Assistant Bills", "Enter a valid cash amount."); return null; }
    }

    @FXML private void rejectSelected() {
        RetailAssistantBill bill = billTable.getSelectionModel().getSelectedItem();
        if (bill == null || coordinator == null) return;
        TextInputDialog reason = new TextInputDialog(); reason.setTitle("Reject provisional bill"); reason.setHeaderText("Reason is required");
        reason.showAndWait().filter(s -> !s.isBlank()).ifPresent(value -> {
            try { coordinator.reject(bill.getRequestId(), value.trim()); refresh(); } catch (Exception e) { AlertUtil.showError("Assistant Bills", e.getMessage()); }
        });
    }

    @FXML private void retryAcknowledgements() {
        if (coordinator == null) return;
        AppExecutor.runTask(new javafx.concurrent.Task<Integer>() {
            @Override protected Integer call() throws Exception { return coordinator.retryCompletedCloudAcknowledgements(200); }
            @Override protected void succeeded() { transportLabel.setText(getValue() + " cloud acknowledgements retried."); }
            @Override protected void failed() { AlertUtil.showError("Assistant Bills", getException().getMessage()); }
        });
    }

    private void showDetails(RetailAssistantBill bill) {
        if (bill == null) { detailsLabel.setText("Select a provisional bill to review."); return; }
        BigDecimal lineDiscount = bill.getLines().stream()
                .map(line -> line.getDiscountAmount() == null ? BigDecimal.ZERO : line.getDiscountAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        StringBuilder text = new StringBuilder("Request: ").append(bill.getRequestId()).append("\n");
        for (RetailAssistantBillLine line : bill.getLines()) {
            text.append(line.getItemName()).append(" | ").append(line.getBarcode()).append(" | qty ").append(line.getQuantity())
                    .append(" | MRP Rs. ").append(money(line.getMrp())).append(" | sale Rs. ").append(money(line.getEnteredSalePrice()))
                    .append(" | discount ").append(line.getDiscountPercent()).append("%\n");
        }
        text.append("\nSubtotal: Rs. ").append(money(bill.getSubtotal()))
                .append("\nProduct discounts: Rs. ").append(money(lineDiscount))
                .append("\nWhole bill discount: Rs. ").append(money(bill.getBasketDiscountAmount()))
                .append("\nProvisional total: Rs. ").append(money(bill.getNetAmount()));
        detailsLabel.setText(text.toString());
    }
    private void setBusy(boolean busy) { refreshBtn.setDisable(busy); convertBtn.setDisable(busy); rejectBtn.setDisable(busy); }
    private static String money(BigDecimal value) { return value == null ? "0.00" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(); }
    private record PaymentDecision(List<SalePayment> payments, BigDecimal cashReceived, BigDecimal changeDue) {}
}
