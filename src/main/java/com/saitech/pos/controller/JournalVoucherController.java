package com.saitech.pos.controller;

import com.saitech.pos.dao.GlAccountDAO;
import com.saitech.pos.dao.GlVoucherDAO;
import com.saitech.pos.service.GeneralLedgerService;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.util.StringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;

public class JournalVoucherController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(JournalVoucherController.class);

    @FXML private DatePicker voucherDate;
    @FXML private TextField narrationField;
    @FXML private TableView<JVLineModel> linesTable;
    @FXML private TableColumn<JVLineModel, String> accountCol;
    @FXML private TableColumn<JVLineModel, String> debitCol;
    @FXML private TableColumn<JVLineModel, String> creditCol;
    @FXML private TableColumn<JVLineModel, String> notesCol;
    @FXML private TableColumn<JVLineModel, Void> actionCol;
    @FXML private Label totalDebitLabel;
    @FXML private Label totalCreditLabel;
    @FXML private Label balanceWarningLabel;
    @FXML private Button saveButton;

    private ObservableList<JVLineModel> lines = FXCollections.observableArrayList();
    private Map<String, Integer> accountMap;

    public static class JVLineModel {
        public StringProperty account = new SimpleStringProperty("");
        public StringProperty debit = new SimpleStringProperty("0.00");
        public StringProperty credit = new SimpleStringProperty("0.00");
        public StringProperty notes = new SimpleStringProperty("");

        public BigDecimal getDebitValue() {
            try { return new BigDecimal(debit.get()); } catch (Exception e) { return BigDecimal.ZERO; }
        }
        public BigDecimal getCreditValue() {
            try { return new BigDecimal(credit.get()); } catch (Exception e) { return BigDecimal.ZERO; }
        }
    }

    @FXML private javafx.scene.layout.BorderPane rootPane;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(com.saitech.pos.util.Permission.JOURNAL_VOUCHER, rootPane)) return;
        voucherDate.setValue(LocalDate.now());
        
        accountCol.setCellValueFactory(data -> data.getValue().account);
        debitCol.setCellValueFactory(data -> data.getValue().debit);
        creditCol.setCellValueFactory(data -> data.getValue().credit);
        notesCol.setCellValueFactory(data -> data.getValue().notes);

        debitCol.setCellFactory(TextFieldTableCell.forTableColumn());
        creditCol.setCellFactory(TextFieldTableCell.forTableColumn());
        notesCol.setCellFactory(TextFieldTableCell.forTableColumn());

        // Account column needs a ComboBox, but for simplicity we'll use a TextField with validation for now
        // A better approach is ComboBoxTableCell, but TextField is safer if there are thousands of accounts
        accountCol.setCellFactory(TextFieldTableCell.forTableColumn());
        accountCol.setOnEditCommit(e -> e.getRowValue().account.set(e.getNewValue()));

        debitCol.setOnEditCommit(e -> {
            e.getRowValue().debit.set(e.getNewValue());
            recalculateTotals();
        });

        creditCol.setOnEditCommit(e -> {
            e.getRowValue().credit.set(e.getNewValue());
            recalculateTotals();
        });

        notesCol.setOnEditCommit(e -> e.getRowValue().notes.set(e.getNewValue()));

        actionCol.setCellFactory(col -> new TableCell<>() {
            private final Button removeBtn = new Button("Remove");
            {
                removeBtn.getStyleClass().add("btn-danger");
                removeBtn.setOnAction(e -> {
                    lines.remove(getIndex());
                    recalculateTotals();
                });
            }
            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) setGraphic(null);
                else setGraphic(removeBtn);
            }
        });

        linesTable.setItems(lines);
        
        loadAccounts();
    }

    private void loadAccounts() {
        AppExecutor.execute(() -> {
            try (Connection conn = DatabaseUtil.getConnection()) {
                accountMap = new GlAccountDAO().loadCodeToId(conn, TenantContext.getCurrentTenantId());
            } catch (Exception e) {
                logger.error("Failed to load accounts", e);
            }
        });
    }

    @FXML
    private void handleAddLine() {
        lines.add(new JVLineModel());
    }

    private void recalculateTotals() {
        BigDecimal dr = BigDecimal.ZERO;
        BigDecimal cr = BigDecimal.ZERO;
        for (JVLineModel l : lines) {
            dr = dr.add(l.getDebitValue());
            cr = cr.add(l.getCreditValue());
        }
        totalDebitLabel.setText(String.format("%.2f", dr));
        totalCreditLabel.setText(String.format("%.2f", cr));
        
        boolean balanced = dr.compareTo(cr) == 0 && dr.compareTo(BigDecimal.ZERO) > 0;
        balanceWarningLabel.setVisible(!balanced);
        balanceWarningLabel.setManaged(!balanced);
        saveButton.setDisable(!balanced);
    }

    @FXML
    private void handleCancel() {
        lines.clear();
        narrationField.clear();
        voucherDate.setValue(LocalDate.now());
        recalculateTotals();
        AlertUtil.showInfo("Cancelled", "Form cleared.");
    }

    @FXML
    private void handleSave() {
        if (voucherDate.getValue() == null) {
            AlertUtil.showError("Validation", "Voucher Date is required.");
            return;
        }
        if (lines.isEmpty()) {
            AlertUtil.showError("Validation", "Add at least one line.");
            return;
        }

        recalculateTotals();
        if (saveButton.isDisabled()) {
            AlertUtil.showError("Validation", "Voucher is not balanced.");
            return;
        }

        List<GlVoucherDAO.GlLine> glLines = new ArrayList<>();
        for (JVLineModel l : lines) {
            String accCode = l.account.get().trim();
            if (accountMap == null || !accountMap.containsKey(accCode)) {
                AlertUtil.showError("Validation", "Invalid Account Code: " + accCode + "\nPlease enter a valid GL Account Code (e.g. CASH, BANK, etc).");
                return;
            }
            int accId = accountMap.get(accCode);
            glLines.add(new GlVoucherDAO.GlLine(accId, l.getDebitValue(), l.getCreditValue(), l.notes.get()));
        }

        int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1;
        String narration = narrationField.getText() == null ? "" : narrationField.getText();

        AppExecutor.execute(() -> {
            try (Connection conn = DatabaseUtil.getConnection()) {
                conn.setAutoCommit(false);
                GeneralLedgerService.tryPostManualJournalVoucher(conn, voucherDate.getValue(), narration, glLines, userId);
                conn.commit();
                Platform.runLater(() -> {
                    AlertUtil.showInfo("Success", "Journal Voucher posted successfully.");
                    handleCancel();
                });
            } catch (Exception e) {
                logger.error("Failed to post JV", e);
                Platform.runLater(() -> AlertUtil.showError("Error", "Failed to post Journal Voucher: " + e.getMessage()));
            }
        });
    }
}
