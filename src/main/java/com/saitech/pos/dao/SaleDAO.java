package com.saitech.pos.dao;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.PharmacyQuantityUtil;
import com.saitech.pos.util.SalePaymentUtil;
import com.saitech.pos.util.CashTenderUtil;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.GstEInvoiceUtil;
import com.saitech.pos.dao.InventoryLedgerDAO;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.event.SaleCompletedEvent;
import com.saitech.pos.util.EventBus;
import com.saitech.pos.service.GeneralLedgerService;
import com.saitech.pos.service.ScheduledDrugRegisterService;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Date;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SaleDAO {

    private static final Logger logger = LoggerFactory.getLogger(SaleDAO.class);
    private AuditDAO auditDAO = new AuditDAO();
    private GstFilingPeriodDAO filingPeriodDAO = new GstFilingPeriodDAO();
    private DayClosureDAO dayClosureDAO = new DayClosureDAO();
    private YearEndDAO yearEndDAO = new YearEndDAO();
    private CustomerLedgerDAO customerLedgerDAO = new CustomerLedgerDAO();

    /** Finds an official invoice created from a retail-assistant request. */
    public int findInvoiceIdByAssistantRequestId(Connection conn, java.util.UUID requestId) throws SQLException {
        if (conn == null || requestId == null) return 0;
        String sql = "SELECT id FROM sales_invoice WHERE tenant_id = ? AND assistant_request_id = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setObject(2, requestId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public int saveSaleTransaction(Connection conn, SaleInvoice invoice) throws SQLException {
        if (invoice == null || invoice.getItems() == null || invoice.getItems().isEmpty()) {
            logger.warn("Validation failed: Sale invoice must have items.");
            return 0;
        }
        invoice.setIdempotentReplay(false);
        if (invoice.getInvoiceDate() == null) {
            logger.warn("Validation failed: Sale invoice date is required.");
            return 0;
        }
        // A desktop crash can occur after the official invoice commit but before
        // the assistant queue row is acknowledged. Reuse the existing invoice
        // instead of charging stock and creating a second invoice.
        if (invoice.getAssistantRequestId() != null) {
            int existingId = findInvoiceIdByAssistantRequestId(conn, invoice.getAssistantRequestId());
            if (existingId > 0) {
                try (PreparedStatement existing = conn.prepareStatement(
                        "SELECT invoice_no FROM sales_invoice WHERE id = ? AND tenant_id = ?")) {
                    existing.setInt(1, existingId);
                    existing.setInt(2, TenantContext.getCurrentTenantId());
                    try (ResultSet rs = existing.executeQuery()) {
                        if (rs.next()) invoice.setInvoiceNo(rs.getString("invoice_no"));
                    }
                }
                invoice.setId(existingId);
                invoice.setIdempotentReplay(true);
                return existingId;
            }
        }
        if (filingPeriodDAO.isPeriodLocked(conn, invoice.getInvoiceDate().toLocalDate())) {
            throw new IllegalStateException("GST Period is locked. No new sales allowed for this date.");
        }
        if (dayClosureDAO.isDateClosed(conn, invoice.getInvoiceDate().toLocalDate())) {
            throw new IllegalStateException("The selected date is already closed for day closure. No new sales allowed.");
        }
        if (yearEndDAO.isYearClosed(conn, invoice.getInvoiceDate().toLocalDate())) {
            throw new IllegalStateException("The financial year for this date is already closed. No new sales allowed.");
        }
        for (SaleItem item : invoice.getItems()) {
            if (item.getItemId() <= 0 || (item.getQuantity() <= 0 && item.getLooseQuantity() <= 0)) {
                logger.warn("Validation failed: Invalid item ID or quantity in invoice.");
                return 0;
            }
        }
        List<SalePayment> normalizedPayments = SalePaymentUtil.normalize(invoice.getPayments());
        BigDecimal netAmount = SalePaymentUtil.zero(invoice.getNetAmount());
        BigDecimal appliedCreditForValidation = SalePaymentUtil.zero(invoice.getAppliedCreditAmount());
        BigDecimal loyaltyForValidation = SalePaymentUtil.zero(invoice.getLoyaltyAmountRedeemed());
        BigDecimal paymentTotal = SalePaymentUtil.total(normalizedPayments);
        BigDecimal alternatePayable = netAmount.subtract(appliedCreditForValidation)
                .subtract(loyaltyForValidation).max(BigDecimal.ZERO);
        if (!normalizedPayments.isEmpty()
                && paymentTotal.compareTo(netAmount) != 0
                && paymentTotal.compareTo(alternatePayable) != 0) {
            logger.warn("Validation failed: Payment total does not match invoice net amount.");
            return 0;
        }
        BigDecimal calculatedLinesNet = invoice.getItems().stream()
                .map(i -> i.getNetAmount() != null ? i.getNetAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        
        // H6 Audit Fix: Do NOT round to 0 decimals in the DB — store full precision (2 decimals)
        // for GST compliance and let the receipt printer show the rounded display value.
        BigDecimal headerNet = calculatedLinesNet.setScale(2, RoundingMode.HALF_UP);
        BigDecimal roundOff = headerNet.subtract(calculatedLinesNet);

        invoice.setNetAmount(headerNet);
        invoice.setRoundOff(roundOff);

        BigDecimal recordedCashReceived = CashTenderUtil.money(invoice.getCashReceived());
        BigDecimal recordedChangeDue = CashTenderUtil.money(invoice.getChangeDue());
        // Preserve compatibility for non-POS sale paths created before cash
        // tender audit fields existed: an unapplied cash tender means exact cash.
        if (SalePaymentUtil.amountForMode(normalizedPayments, "Cash").compareTo(BigDecimal.ZERO) > 0
                && recordedCashReceived.compareTo(BigDecimal.ZERO) == 0
                && recordedChangeDue.compareTo(BigDecimal.ZERO) == 0) {
            recordedCashReceived = SalePaymentUtil.amountForMode(normalizedPayments, "Cash");
        }
        CashTenderUtil.Result cashTender = CashTenderUtil.calculate(normalizedPayments, recordedCashReceived);
        String cashTenderError = CashTenderUtil.validationMessage(cashTender);
        if (cashTenderError != null) {
            throw new IllegalStateException("Invalid cash tender: " + cashTenderError);
        }
        if (recordedChangeDue.compareTo(cashTender.changeDue()) != 0) {
            throw new IllegalStateException("Invalid cash tender: change due does not match cash received and cash due.");
        }
        invoice.setCashReceived(cashTender.cashReceived());
        invoice.setChangeDue(cashTender.changeDue());

        BigDecimal appliedCreditAmount = SalePaymentUtil.zero(invoice.getAppliedCreditAmount());
        BigDecimal loyaltyAmount = SalePaymentUtil.zero(invoice.getLoyaltyAmountRedeemed());
        BigDecimal accountCreditAmount = normalizedPayments.isEmpty()
                ? ("Credit".equalsIgnoreCase(invoice.getPaymentMode()) ? headerNet : BigDecimal.ZERO)
                : SalePaymentUtil.amountForMode(normalizedPayments, "Credit");
        BigDecimal totalSettledByCredit = appliedCreditAmount.add(loyaltyAmount).add(accountCreditAmount);
        BigDecimal paidAmount = headerNet.subtract(totalSettledByCredit).max(BigDecimal.ZERO);
        // Credit-note redemption is already settled. Only an explicit CREDIT
        // tender remains outstanding on the customer account.
        BigDecimal balanceAmount = accountCreditAmount.max(BigDecimal.ZERO);
        invoice.setPayments(normalizedPayments);
        invoice.setPaymentMode(normalizedPayments.isEmpty() && appliedCreditAmount.compareTo(BigDecimal.ZERO) > 0
                ? "CREDIT_NOTE"
                : SalePaymentUtil.summaryMode(normalizedPayments, invoice.getPaymentMode()));
        invoice.setPaymentStatus(SalePaymentUtil.determinePaymentStatus(normalizedPayments, headerNet));
        invoice.setPaidAmount(paidAmount);
        invoice.setBalanceAmount(balanceAmount);
        invoice.setPaymentStatus(accountCreditAmount.compareTo(BigDecimal.ZERO) <= 0
                ? "Paid"
                : accountCreditAmount.compareTo(headerNet) >= 0 ? "Pending" : "Partial");

        // Gap Fix: Unregistered Retail Shop GST Suppression
        // If the tenant is not GST registered, they cannot collect tax (must issue Bill of Supply).
        // The tax components are zeroed out, and the base taxable amount absorbs the entire net amount.
        com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        if (cs != null && !cs.isGstRegistered()) {
            invoice.setTaxAmount(BigDecimal.ZERO);
            invoice.setCgstAmount(BigDecimal.ZERO);
            invoice.setSgstAmount(BigDecimal.ZERO);
            invoice.setIgstAmount(BigDecimal.ZERO);
            invoice.setTaxableAmount(invoice.getNetAmount());
            if (invoice.getItems() != null) {
                for (SaleItem item : invoice.getItems()) {
                    item.setTaxAmount(BigDecimal.ZERO);
                    item.setCgstAmount(BigDecimal.ZERO);
                    item.setSgstAmount(BigDecimal.ZERO);
                    item.setIgstAmount(BigDecimal.ZERO);
                    item.setCessAmount(BigDecimal.ZERO);
                    item.setTaxableValue(item.getNetAmount());
                    item.setTaxPercent(BigDecimal.ZERO);
                }
            }
        }

        applyComplianceDefaults(invoice);
        applyRetailInvoiceSnapshots(conn, invoice);

        int invoiceId = 0;
        validateCustomerCreditLimit(conn, invoice);

        // Generate invoice number and write it back to the invoice object so the
        // caller (print flow) can read it without a separate DB round-trip.
        String invoiceNo = generateInvoiceNo(conn);
        invoice.setInvoiceNo(invoiceNo);

                // Phase 2: E-Invoice Readiness
                // H2 Audit Fix: Use cached settings to avoid DB hit on every transaction
                com.saitech.pos.model.CompanySettings settings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
                if (settings != null && settings.isEInvoiceEnabled() &&
                        invoice.getCustomerGstin() != null && !invoice.getCustomerGstin().isBlank()) {
                    invoice.setIrnStatus("PENDING");
                }

                String sqlInvoice = "INSERT INTO sales_invoice (" +
                        "invoice_no, customer_id, doctor_name, invoice_date, document_type, supply_type, place_of_supply_state_code, is_reverse_charge, filing_period, " +
                        "total_amount, discount_amount, taxable_amount, " +
                        "cgst_amount, sgst_amount, igst_amount, tax_amount, net_amount, " +
                        "payment_mode, payment_status, billing_mode, sales_channel, credit_due_date, status, notes, created_by, " +
                        "applied_credit_note_no, applied_credit_amount, reissued_credit_note_no, reissued_credit_amount, " +
                        "loyalty_points_redeemed, loyalty_amount_redeemed, " +
                        "paid_amount, balance_amount, " +
                        "transaction_id, terminal_id, payment_response, round_off, tenant_id, " +
                        "original_invoice_no, original_invoice_date, is_amendment, " +
                        "irn, ack_no, ack_date, signed_qr_code, transporter_id, transporter_name, vehicle_no, distance, " +
                        "irn_status, irn_error_msg, irn_retry_count, last_retry_at, exchange_linked_invoice_id, assistant_request_id, " +
                        "recipient_email, recipient_mobile, supply_date_time, eway_bill_no, transporter_gstin, applied_promotions_summary, promo_discount_total) " +
                        "VALUES (" + String.join(", ", java.util.Collections.nCopies(62, "?")) + ")";
                try (PreparedStatement psInvoice = conn.prepareStatement(sqlInvoice, Statement.RETURN_GENERATED_KEYS)) {
                    int paramIndex = 1;
                    psInvoice.setString(paramIndex++, invoiceNo);
                    psInvoice.setObject(paramIndex++, invoice.getCustomerId() > 0 ? invoice.getCustomerId() : null);
                    psInvoice.setString(paramIndex++, invoice.getDoctorName());
                    psInvoice.setTimestamp(paramIndex++, Timestamp.valueOf(invoice.getInvoiceDate()));
                    psInvoice.setString(paramIndex++, invoice.getDocumentType());
                    psInvoice.setString(paramIndex++, invoice.getSupplyType());
                    psInvoice.setString(paramIndex++, invoice.getPlaceOfSupplyStateCode());
                    psInvoice.setBoolean(paramIndex++, invoice.isReverseCharge());
                    psInvoice.setString(paramIndex++, invoice.getFilingPeriod());
                    psInvoice.setBigDecimal(paramIndex++, invoice.getTotalAmount() != null ? invoice.getTotalAmount() : BigDecimal.ZERO);
                    psInvoice.setBigDecimal(paramIndex++, invoice.getDiscountAmount() != null ? invoice.getDiscountAmount() : BigDecimal.ZERO);
                    psInvoice.setBigDecimal(paramIndex++, invoice.getTaxableAmount() != null ? invoice.getTaxableAmount() : BigDecimal.ZERO);
                    psInvoice.setBigDecimal(paramIndex++, invoice.getCgstAmount() != null ? invoice.getCgstAmount() : BigDecimal.ZERO);
                    psInvoice.setBigDecimal(paramIndex++, invoice.getSgstAmount() != null ? invoice.getSgstAmount() : BigDecimal.ZERO);
                    psInvoice.setBigDecimal(paramIndex++, invoice.getIgstAmount() != null ? invoice.getIgstAmount() : BigDecimal.ZERO);
                    psInvoice.setBigDecimal(paramIndex++, invoice.getTaxAmount() != null ? invoice.getTaxAmount() : BigDecimal.ZERO);
                    psInvoice.setBigDecimal(paramIndex++, invoice.getNetAmount() != null ? invoice.getNetAmount() : BigDecimal.ZERO);
                    psInvoice.setString(paramIndex++, invoice.getPaymentMode());
                    psInvoice.setString(paramIndex++, invoice.getPaymentStatus());
                    psInvoice.setString(paramIndex++, normalizeBillingMode(invoice.getBillingMode()));
                    psInvoice.setString(paramIndex++, normalizeSalesChannel(invoice.getSalesChannel()));
                    psInvoice.setObject(paramIndex++, invoice.getCreditDueDate() != null
                            ? Date.valueOf(invoice.getCreditDueDate()) : null);
                    psInvoice.setString(paramIndex++, invoice.getStatus());
                    psInvoice.setString(paramIndex++, invoice.getNotes());
                    psInvoice.setInt(paramIndex++, SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1);

                    psInvoice.setString(paramIndex++, invoice.getAppliedCreditNoteNo());
                    psInvoice.setBigDecimal(paramIndex++, invoice.getAppliedCreditAmount() != null ? invoice.getAppliedCreditAmount() : BigDecimal.ZERO);
                    psInvoice.setString(paramIndex++, invoice.getReissuedCreditNoteNo());
                    psInvoice.setBigDecimal(paramIndex++, invoice.getReissuedCreditAmount() != null ? invoice.getReissuedCreditAmount() : BigDecimal.ZERO);

                    psInvoice.setInt(paramIndex++, invoice.getLoyaltyPointsRedeemed());
                    psInvoice.setBigDecimal(paramIndex++, invoice.getLoyaltyAmountRedeemed() != null ? invoice.getLoyaltyAmountRedeemed() : BigDecimal.ZERO);

                    psInvoice.setBigDecimal(paramIndex++, invoice.getPaidAmount() != null ? invoice.getPaidAmount() : BigDecimal.ZERO);
                    psInvoice.setBigDecimal(paramIndex++, invoice.getBalanceAmount() != null ? invoice.getBalanceAmount() : BigDecimal.ZERO);
                    psInvoice.setString(paramIndex++, invoice.getTransactionId());
                    psInvoice.setString(paramIndex++, invoice.getTerminalId());
                    psInvoice.setString(paramIndex++, invoice.getPaymentResponse());
                    psInvoice.setBigDecimal(paramIndex++, invoice.getRoundOff() != null ? invoice.getRoundOff() : BigDecimal.ZERO); // round_off
                    psInvoice.setInt(paramIndex++, TenantContext.getCurrentTenantId());
                    psInvoice.setString(paramIndex++, invoice.getOriginalInvoiceNo());
                    psInvoice.setTimestamp(paramIndex++, invoice.getOriginalInvoiceDate() != null ? Timestamp.valueOf(invoice.getOriginalInvoiceDate()) : null);
                    psInvoice.setBoolean(paramIndex++, invoice.isAmendment());
                    psInvoice.setString(paramIndex++, invoice.getIrn());
                    psInvoice.setString(paramIndex++, invoice.getAckNo());
                    psInvoice.setTimestamp(paramIndex++, invoice.getAckDate() != null ? Timestamp.valueOf(invoice.getAckDate()) : null);
                    psInvoice.setString(paramIndex++, invoice.getSignedQrCode());
                    psInvoice.setString(paramIndex++, invoice.getTransporterId());
                    psInvoice.setString(paramIndex++, invoice.getTransporterName());
                    psInvoice.setString(paramIndex++, invoice.getVehicleNo());
                    psInvoice.setBigDecimal(paramIndex++, invoice.getDistance());
                    psInvoice.setString(paramIndex++, invoice.getIrnStatus());
                    psInvoice.setString(paramIndex++, invoice.getIrnErrorMsg());
                    psInvoice.setInt(paramIndex++, invoice.getIrnRetryCount());
                    psInvoice.setTimestamp(paramIndex++, invoice.getLastRetryAt() != null ? Timestamp.valueOf(invoice.getLastRetryAt()) : null);
                    psInvoice.setObject(paramIndex++, invoice.getExchangeLinkedInvoiceId() != null && invoice.getExchangeLinkedInvoiceId() > 0 ? invoice.getExchangeLinkedInvoiceId() : null);
                    psInvoice.setObject(paramIndex++, invoice.getAssistantRequestId());
                    psInvoice.setString(paramIndex++, invoice.getRecipientEmail());
                    psInvoice.setString(paramIndex++, invoice.getRecipientMobile());
                    psInvoice.setTimestamp(paramIndex++, invoice.getSupplyDateTime() != null ? Timestamp.valueOf(invoice.getSupplyDateTime()) : null);
                    psInvoice.setString(paramIndex++, invoice.getEwayBillNo());
                    psInvoice.setString(paramIndex++, invoice.getTransporterGstin());
                    psInvoice.setString(paramIndex++, invoice.getAppliedPromotionsSummary());
                    psInvoice.setBigDecimal(paramIndex++, invoice.getPromoDiscountTotal() != null ? invoice.getPromoDiscountTotal() : BigDecimal.ZERO);

                    psInvoice.executeUpdate();

                    try (ResultSet generatedKeys = psInvoice.getGeneratedKeys()) {
                        if (generatedKeys.next()) {
                            invoiceId = generatedKeys.getInt(1);
                        }
                    }

                    try (PreparedStatement cashPs = conn.prepareStatement(
                            "UPDATE sales_invoice SET cash_received = ?, change_due = ? WHERE id = ? AND tenant_id = ?")) {
                        cashPs.setBigDecimal(1, invoice.getCashReceived());
                        cashPs.setBigDecimal(2, invoice.getChangeDue());
                        cashPs.setInt(3, invoiceId);
                        cashPs.setInt(4, TenantContext.getCurrentTenantId());
                        if (cashPs.executeUpdate() != 1) {
                            throw new SQLException("Unable to persist cash tender details for invoice " + invoiceId);
                        }
                    }
                }

                // Insert items with all fields including rate and purchase_rate_at_sale
                String sqlItem = "INSERT INTO sales_item (" +
                        "sales_id, item_id, batch_id, variant_id, batch_no, hsn_code, expiry_date, quantity, loose_quantity, unit_ratio, " +
                        "rate, mrp, item_price, discount_percent, scheme_discount_percent, flat_discount, discount_amount, taxable_value, " +
                        "tax_percent, gst_supply_category, cgst_amount, sgst_amount, igst_amount, is_interstate, tax_amount, net_amount, purchase_rate, free_quantity, cess_amount, tenant_id, pack_size, sale_pack_price, unit_sale_price, net_quantity_units, purchase_rate_at_sale, promotion_offer_id, promotion_name, promotion_discount_amount) " +
                        "VALUES (" + String.join(", ", java.util.Collections.nCopies(38, "?")) + ")";

                try (PreparedStatement psItem = conn.prepareStatement(sqlItem);
                     PreparedStatement psLedger = conn.prepareStatement(InventoryLedgerDAO.SQL_INSERT)) {

                    int tenantId = TenantContext.getCurrentTenantId();
                    for (SaleItem item : invoice.getItems()) {
                        int batchId = item.getBatchId() > 0
                                ? item.getBatchId()
                                : resolveCurrentBatchId(conn, item.getItemId(), item.getBatchNo(), tenantId);
                        item.setBatchId(batchId);

                        BigDecimal packSize = PharmacyQuantityUtil.effectiveStockMultiplier(
                                item.getPackSize(), item.getUnitRatio(), item.getNetContent(), null);
                        item.setPackSize(packSize);
                        item.setUnitRatio(packSize);
                        BigDecimal salePackPrice = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
                        BigDecimal unitSalePrice = packSize.compareTo(BigDecimal.ZERO) > 0 ? salePackPrice.divide(packSize, 4, java.math.RoundingMode.HALF_UP) : salePackPrice;
                        BigDecimal netQuantityUnits = new BigDecimal(item.getTotalPieces());

                        // Resolve effective purchase rate (item -> batch -> master fallback)
                        BigDecimal effectivePurchaseRate = item.getPurchaseRate();
                        if (effectivePurchaseRate == null || effectivePurchaseRate.compareTo(BigDecimal.ZERO) <= 0) {
                            if (batchId > 0) {
                                String qb = "SELECT purchase_rate FROM item_batch WHERE id = ? AND tenant_id = ?";
                                try (PreparedStatement psB = conn.prepareStatement(qb)) {
                                    psB.setInt(1, batchId);
                                    psB.setInt(2, tenantId);
                                    try (ResultSet rsB = psB.executeQuery()) {
                                        if (rsB.next()) {
                                            effectivePurchaseRate = rsB.getBigDecimal("purchase_rate");
                                        }
                                    }
                                } catch (Exception ignored) {}
                            }
                            if (effectivePurchaseRate == null || effectivePurchaseRate.compareTo(BigDecimal.ZERO) <= 0) {
                                String qi = "SELECT purchase_rate FROM item WHERE id = ? AND tenant_id = ?";
                                try (PreparedStatement psI = conn.prepareStatement(qi)) {
                                    psI.setInt(1, item.getItemId());
                                    psI.setInt(2, tenantId);
                                    try (ResultSet rsI = psI.executeQuery()) {
                                        if (rsI.next()) {
                                            effectivePurchaseRate = rsI.getBigDecimal("purchase_rate");
                                        }
                                    }
                                } catch (Exception ignored) {}
                            }
                        }
                        if (effectivePurchaseRate == null || effectivePurchaseRate.compareTo(BigDecimal.ZERO) < 0) {
                            effectivePurchaseRate = BigDecimal.ZERO;
                        }

                        int paramIndex = 1;
                        psItem.setInt(paramIndex++, invoiceId);
                        psItem.setInt(paramIndex++, item.getItemId());
                        psItem.setObject(paramIndex++, batchId > 0 ? batchId : null);
                        psItem.setObject(paramIndex++, item.getVariantId() != null && item.getVariantId() > 0 ? item.getVariantId() : null);
                        psItem.setString(paramIndex++, item.getBatchNo());
                        psItem.setString(paramIndex++, item.getHsnCode());
                        psItem.setDate(paramIndex++, item.getExpiryDate() != null ? Date.valueOf(item.getExpiryDate()) : null);
                        psItem.setInt(paramIndex++, item.getQuantity());
                        psItem.setInt(paramIndex++, item.getLooseQuantity());
                        psItem.setBigDecimal(paramIndex++, item.getUnitRatio() != null ? item.getUnitRatio() : BigDecimal.ONE);
                        BigDecimal rate = item.getItemPrice() != null ? item.getItemPrice() :
                                (item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, rate);
                        psItem.setBigDecimal(paramIndex++, item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, item.getItemPrice() != null ? item.getItemPrice() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, item.getDiscountPercent() != null ? item.getDiscountPercent() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, item.getSchemeDiscountPercent() != null ? item.getSchemeDiscountPercent() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, item.getFlatDiscount() != null ? item.getFlatDiscount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, item.getDiscountAmount() != null ? item.getDiscountAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, item.getTaxableValue() != null ? item.getTaxableValue() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO);
                        psItem.setString(paramIndex++, GstComplianceUtil.resolveSupplyCategory(item.getGstSupplyCategory()));
                        psItem.setBigDecimal(paramIndex++, item.getCgstAmount() != null ? item.getCgstAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, item.getSgstAmount() != null ? item.getSgstAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, item.getIgstAmount() != null ? item.getIgstAmount() : BigDecimal.ZERO);
                        psItem.setBoolean(paramIndex++, item.isInterstate());
                        psItem.setBigDecimal(paramIndex++, item.getTaxAmount() != null ? item.getTaxAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, item.getNetAmount() != null ? item.getNetAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(paramIndex++, effectivePurchaseRate);
                        psItem.setInt(paramIndex++, item.getFreeQuantity());
                        psItem.setBigDecimal(paramIndex++, item.getCessAmount() != null ? item.getCessAmount() : BigDecimal.ZERO);
                        psItem.setInt(paramIndex++, tenantId);
                        psItem.setBigDecimal(paramIndex++, packSize);
                        psItem.setBigDecimal(paramIndex++, salePackPrice);
                        psItem.setBigDecimal(paramIndex++, unitSalePrice);
                        psItem.setBigDecimal(paramIndex++, netQuantityUnits);
                        psItem.setBigDecimal(paramIndex++, effectivePurchaseRate);
                        psItem.setObject(paramIndex++, item.getPromotionOfferId() != null && item.getPromotionOfferId() > 0 ? item.getPromotionOfferId() : null);
                        psItem.setString(paramIndex++, item.getPromotionName());
                        psItem.setBigDecimal(paramIndex++, item.getPromotionDiscountAmount() != null ? item.getPromotionDiscountAmount() : BigDecimal.ZERO);
                        psItem.executeUpdate();

                        // Update batch/variant stock (total deduction = calculated pieces)
                        int totalDeduction = item.getTotalPieces();
                        if (item.getVariantId() != null && item.getVariantId() > 0) {
                            adjustVariantQuantity(conn, item.getVariantId(), -totalDeduction, tenantId);
                        } else {
                            ensureUpdateSucceeded(adjustBatchQuantity(conn, batchId, item.getItemId(), item.getBatchNo(),
                                    -totalDeduction, tenantId), "sale batch stock deduction");
                        }
                        BigDecimal unitPurchaseCost = (effectivePurchaseRate.compareTo(BigDecimal.ZERO) > 0 && packSize.compareTo(BigDecimal.ZERO) > 0)
                                ? effectivePurchaseRate.divide(packSize, 4, java.math.RoundingMode.HALF_UP)
                                : effectivePurchaseRate;
                        InventoryLedgerDAO.bindLedgerBatch(psLedger, 1, item.getItemId(),
                                batchId > 0 ? batchId : null,
                                item.getVariantId() != null && item.getVariantId() > 0 ? item.getVariantId() : null,
                                item.getBatchNo(), "SALE", invoiceNo, -totalDeduction, unitPurchaseCost);
                        psLedger.executeUpdate();
                    }
                }

                saveInvoicePayments(conn, invoiceId, invoice.getPayments());

                // Update item master stock
                updateItemStock(conn, invoice.getItems());

                // Note: Controlled-drug compliance registers are handled by ScheduledDrugRegisterService.postSaleEntries at the service layer.
                // recordControlledDispensing(conn, invoiceId, invoice, invoiceNo);

                // Update customer loyalty points if applicable
                if (invoice.getCustomerId() > 0) {
                    updateLoyaltyPoints(conn, invoice.getCustomerId(), invoice.getNetAmount());
                    if (invoice.getLoyaltyPointsRedeemed() > 0) {
                        deductLoyaltyPoints(conn, invoice.getCustomerId(), invoice.getLoyaltyPointsRedeemed());
                    }
                }

                // Financial Integration: Post to Customer Ledger (SSOT)
                if (invoice.getCustomerId() > 0) {
                    // 1. Post the Sale (Debit)
                    com.saitech.pos.model.CustomerLedgerEntry saleEntry = com.saitech.pos.model.CustomerLedgerEntry.builder()
                            .customerId(invoice.getCustomerId())
                            .transactionDate(invoice.getInvoiceDate().toLocalDate())
                            .transactionType("SALE")
                            .referenceId(invoiceId)
                            .referenceNo(invoiceNo)
                            .debitAmount(invoice.getNetAmount())
                            .creditAmount(BigDecimal.ZERO)
                            .notes("Sales Invoice recording")
                            .build();
                    customerLedgerDAO.postEntry(conn, saleEntry);

                    // 2. Post actual new customer payments (Cash, UPI, Card, etc.).
                    BigDecimal customerReceiptAmount = SalePaymentUtil.normalize(invoice.getPayments()).stream()
                            .filter(p -> !"Credit".equalsIgnoreCase(p.getPaymentMode()))
                            .filter(p -> !SalePaymentUtil.isAdvanceMode(p.getPaymentMode()))
                            .map(SalePayment::getAmount)
                            .filter(a -> a != null)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    if (customerReceiptAmount.compareTo(BigDecimal.ZERO) > 0) {
                        com.saitech.pos.model.CustomerLedgerEntry paymentEntry = com.saitech.pos.model.CustomerLedgerEntry.builder()
                                .customerId(invoice.getCustomerId())
                                .transactionDate(invoice.getInvoiceDate().toLocalDate())
                                .transactionType("PAYMENT")
                                .referenceId(invoiceId)
                                .referenceNo(invoiceNo)
                                .debitAmount(BigDecimal.ZERO)
                                .creditAmount(customerReceiptAmount)
                                .notes("Auto-payment for sales invoice")
                                .build();
                        customerLedgerDAO.postEntry(conn, paymentEntry);
                    }

                    // 3. Post Advance Order deposit applied specifically to this invoice.
                    // Advance deposits are held in advance_order and GL until billed here.
                    BigDecimal advanceAppliedAmount = SalePaymentUtil.normalize(invoice.getPayments()).stream()
                            .filter(p -> SalePaymentUtil.isAdvanceMode(p.getPaymentMode()))
                            .map(SalePayment::getAmount)
                            .filter(a -> a != null)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    if (advanceAppliedAmount.compareTo(BigDecimal.ZERO) <= 0
                            && invoice.getAppliedAdvanceAmount() != null
                            && invoice.getAppliedAdvanceAmount().compareTo(BigDecimal.ZERO) > 0) {
                        advanceAppliedAmount = invoice.getAppliedAdvanceAmount();
                    }
                    if (advanceAppliedAmount.compareTo(BigDecimal.ZERO) > 0) {
                        com.saitech.pos.model.CustomerLedgerEntry advanceEntry = com.saitech.pos.model.CustomerLedgerEntry.builder()
                                .customerId(invoice.getCustomerId())
                                .transactionDate(invoice.getInvoiceDate().toLocalDate())
                                .transactionType("ADVANCE_ADJUSTMENT")
                                .referenceId(invoiceId)
                                .referenceNo(invoiceNo)
                                .debitAmount(BigDecimal.ZERO)
                                .creditAmount(advanceAppliedAmount)
                                .notes("Advance applied from order "
                                        + (invoice.getAdvanceOrderNo() != null ? invoice.getAdvanceOrderNo() : ""))
                                .build();
                        customerLedgerDAO.postEntry(conn, advanceEntry);
                    }

                    // Note: Credit note returns are already credited to customer_ledger as SALE_RETURN
                    // at return time. The SALE debit above naturally absorbs that credit in the customer's
                    // running balance. Posting a separate credit here would duplicate the credit.

                    if (invoice.getLoyaltyAmountRedeemed() != null
                            && invoice.getLoyaltyAmountRedeemed().compareTo(BigDecimal.ZERO) > 0) {
                        com.saitech.pos.model.CustomerLedgerEntry loyaltyEntry = com.saitech.pos.model.CustomerLedgerEntry.builder()
                                .customerId(invoice.getCustomerId())
                                .transactionDate(invoice.getInvoiceDate().toLocalDate())
                                .transactionType("LOYALTY_REDEMPTION")
                                .referenceId(invoiceId)
                                .referenceNo(invoiceNo)
                                .debitAmount(BigDecimal.ZERO)
                                .creditAmount(invoice.getLoyaltyAmountRedeemed())
                                .notes("Redeemed loyalty value")
                                .build();
                        customerLedgerDAO.postEntry(conn, loyaltyEntry);
                    }
                    
                    // Balance sync is handled automatically inside customerLedgerDAO.postEntry() (SSOT Fix)
                }

                // Deduct from Credit Note if applied
                if (invoice.getAppliedCreditNoteNo() != null && !invoice.getAppliedCreditNoteNo().isEmpty() &&
                        invoice.getAppliedCreditAmount() != null && invoice.getAppliedCreditAmount().compareTo(BigDecimal.ZERO) > 0) {
                    SaleReturn reissuedCreditNote = redeemAppliedCredit(conn, invoice, invoiceId, invoiceNo);
                    if (reissuedCreditNote != null) {
                        invoice.setReissuedCreditNote(reissuedCreditNote);
                        updateReissuedCreditTracking(conn, invoiceId, reissuedCreditNote);
                    }
                }

                GeneralLedgerService.tryPostSaleVoucher(conn, invoice, invoiceId, invoiceNo);

                // Mandatory audit trail for regulatory compliance; this must commit or roll back with the sale.
                auditDAO.log(conn, "sales_invoice", invoiceId, "INSERT",
                        "Sale invoice " + invoiceNo + " created for Rs. " + invoice.getNetAmount() +
                                " | Customer: " + (invoice.getCustomerName() != null ? invoice.getCustomerName() : "Walk-in"));

                return invoiceId;
    }
    
    public int saveSale(SaleInvoice invoice) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int id = saveSaleTransaction(conn, invoice);
                conn.commit();
                return id;
            } catch (Exception e) {
                conn.rollback();
                logger.error("Error saving sale", e);
                return 0;
            }
        } catch (SQLException e) {
            logger.error("Database connection error while saving sale", e);
            return 0;
        }
    }

    private void updateItemStock(Connection conn, List<SaleItem> items) throws SQLException {
        String sql = "UPDATE item SET current_stock = current_stock - ? " +
                "WHERE id = ? AND tenant_id = ? AND current_stock >= ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (SaleItem item : items) {
                int totalDeduction = item.getTotalPieces();
                ps.setInt(1, totalDeduction);
                ps.setInt(2, item.getItemId());
                ps.setInt(3, TenantContext.getCurrentTenantId());
                ps.setInt(4, totalDeduction);
                if (ps.executeUpdate() != 1) {
                    throw new SQLException("Insufficient master stock for item " + item.getItemId());
                }
            }
        }
    }

    private void recordControlledDispensing(Connection conn, int invoiceId, SaleInvoice invoice, String invoiceNo)
            throws SQLException {
        String lookupSql = "SELECT i.name AS item_name, ds.name AS schedule_name, c.id AS customer_id, " +
                "c.name AS customer_name, c.phone AS customer_phone, c.address AS customer_address " +
                "FROM item i " +
                "LEFT JOIN drug_schedule ds ON i.drug_schedule_id = ds.id AND ds.tenant_id = ? " +
                "LEFT JOIN customer c ON c.id = ? AND c.tenant_id = ? " +
                "WHERE i.id = ? AND i.tenant_id = ?";
        String insertNarcoticsSql = "INSERT INTO narcotics_register (" +
                "sale_invoice_id, item_id, item_name, batch_no, quantity, customer_id, customer_name, " +
                "customer_address, doctor_name, doctor_registration_no, doctor_address, prescription_date, dispensed_by, notes, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        String insertH1Sql = "INSERT INTO h1_dispensing_register (" +
                "sale_invoice_id, item_id, item_name, batch_no, quantity, customer_id, customer_name, customer_phone, " +
                "customer_address, doctor_name, doctor_registration_no, doctor_address, dispensed_by, notes, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement lookupPs = conn.prepareStatement(lookupSql);
             PreparedStatement insertNarcoticsPs = conn.prepareStatement(insertNarcoticsSql);
             PreparedStatement insertH1Ps = conn.prepareStatement(insertH1Sql)) {
            DoctorComplianceInfo doctorInfo = null;
            for (SaleItem item : invoice.getItems()) {
                lookupPs.setInt(1, TenantContext.getCurrentTenantId());
                lookupPs.setObject(2, invoice.getCustomerId() > 0 ? invoice.getCustomerId() : null);
                lookupPs.setInt(3, TenantContext.getCurrentTenantId());
                lookupPs.setInt(4, item.getItemId());
                lookupPs.setInt(5, TenantContext.getCurrentTenantId());

                try (ResultSet rs = lookupPs.executeQuery()) {
                    if (!rs.next()) {
                        continue;
                    }
                    String scheduleName = rs.getString("schedule_name");
                    if (!"X".equalsIgnoreCase(scheduleName) && !"H1".equalsIgnoreCase(scheduleName)) {
                        continue;
                    }
                    validateControlledCustomer(scheduleName, invoice, rs);
                    if (doctorInfo == null) {
                        doctorInfo = resolveDoctorComplianceInfo(conn, invoice.getDoctorName(), scheduleName);
                    }
                    if ("X".equalsIgnoreCase(scheduleName)) {
                        insertNarcoticsPs.setInt(1, invoiceId);
                        insertNarcoticsPs.setInt(2, item.getItemId());
                        insertNarcoticsPs.setString(3, rs.getString("item_name"));
                        insertNarcoticsPs.setString(4, item.getBatchNo());
                        insertNarcoticsPs.setInt(5, item.getQuantity());
                        insertNarcoticsPs.setInt(6, rs.getInt("customer_id"));
                        insertNarcoticsPs.setString(7, rs.getString("customer_name"));
                        insertNarcoticsPs.setString(8, rs.getString("customer_address"));
                        insertNarcoticsPs.setString(9, doctorInfo.name);
                        insertNarcoticsPs.setString(10, doctorInfo.registrationNo);
                        insertNarcoticsPs.setString(11, doctorInfo.address);
                        insertNarcoticsPs.setDate(12, invoice.getInvoiceDate() != null
                                ? Date.valueOf(invoice.getInvoiceDate().toLocalDate()) : null);
                        insertNarcoticsPs.setInt(13, SessionManager.getCurrentUser() != null
                                ? SessionManager.getCurrentUser().getId() : 1);
                        insertNarcoticsPs.setString(14, "Recorded during invoice " + invoiceNo);
                        insertNarcoticsPs.setInt(15, TenantContext.getCurrentTenantId());
                        insertNarcoticsPs.addBatch();
                    } else {
                        insertH1Ps.setInt(1, invoiceId);
                        insertH1Ps.setInt(2, item.getItemId());
                        insertH1Ps.setString(3, rs.getString("item_name"));
                        insertH1Ps.setString(4, item.getBatchNo());
                        insertH1Ps.setInt(5, item.getQuantity());
                        insertH1Ps.setInt(6, rs.getInt("customer_id"));
                        insertH1Ps.setString(7, rs.getString("customer_name"));
                        insertH1Ps.setString(8, rs.getString("customer_phone"));
                        insertH1Ps.setString(9, rs.getString("customer_address"));
                        insertH1Ps.setString(10, doctorInfo.name);
                        insertH1Ps.setString(11, doctorInfo.registrationNo);
                        insertH1Ps.setString(12, doctorInfo.address);
                        insertH1Ps.setInt(13, SessionManager.getCurrentUser() != null
                                ? SessionManager.getCurrentUser().getId() : 1);
                        insertH1Ps.setString(14, "Recorded during invoice " + invoiceNo);
                        insertH1Ps.setInt(15, TenantContext.getCurrentTenantId());
                        insertH1Ps.addBatch();
                    }
                }
            }
            insertNarcoticsPs.executeBatch();
            insertH1Ps.executeBatch();
        }
    }

    private void validateControlledCustomer(String scheduleName, SaleInvoice invoice, ResultSet rs) throws SQLException {
        if (invoice.getCustomerId() <= 0 || rs.getObject("customer_id") == null) {
            throw new SQLException("Schedule " + scheduleName + " sale requires a valid patient/customer record.");
        }
        if (rs.getString("customer_name") == null || rs.getString("customer_name").isBlank()) {
            throw new SQLException("Schedule " + scheduleName + " sale requires patient name.");
        }
        if (rs.getString("customer_address") == null || rs.getString("customer_address").isBlank()) {
            throw new SQLException("Schedule " + scheduleName + " sale requires patient address.");
        }
    }

    private DoctorComplianceInfo resolveDoctorComplianceInfo(Connection conn, String doctorName, String scheduleName) throws SQLException {
        if (doctorName == null || doctorName.trim().isEmpty()) {
            throw new SQLException("Schedule " + scheduleName + " sale requires prescribing doctor details.");
        }
        String sql = "SELECT name, registration_no, address FROM doctor " +
                "WHERE tenant_id = ? AND LOWER(name) = LOWER(?) AND COALESCE(is_active, TRUE) = TRUE ORDER BY id LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, doctorName.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Schedule " + scheduleName + " sale requires the prescribing doctor to exist in Doctor Master.");
                }
                String registrationNo = rs.getString("registration_no");
                String address = rs.getString("address");
                if (registrationNo == null || registrationNo.isBlank()) {
                    throw new SQLException("Schedule " + scheduleName + " sale requires doctor registration number in Doctor Master.");
                }
                if (address == null || address.isBlank()) {
                    throw new SQLException("Schedule " + scheduleName + " sale requires doctor address in Doctor Master.");
                }
                return new DoctorComplianceInfo(rs.getString("name"), registrationNo, address);
            }
        }
    }

    private void deductLoyaltyPoints(Connection conn, int customerId, int points) throws SQLException {
        String sql = "UPDATE customer SET loyalty_points = loyalty_points - ? WHERE id = ? AND tenant_id = ? AND loyalty_points >= ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, points);
            ps.setInt(2, customerId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, points);
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Insufficient loyalty points for redemption for customer " + customerId);
            }
        }
    }

    private void updateLoyaltyPoints(Connection conn, int customerId, BigDecimal amount) throws SQLException {
        CompanySettings settings = CompanySettingsDAO.getCachedSettings();
        if (settings == null || !settings.isLoyaltyEnabled()) {
            return;
        }

        int pointsPer100 = Math.max(settings.getLoyaltyPointsPer100(), 0);
        int points = amount.divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).intValue() * pointsPer100;
        if (points <= 0) {
            return;
        }
        String sql = "UPDATE customer SET loyalty_points = loyalty_points + ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, points);
            ps.setInt(2, customerId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to update loyalty points for customer " + customerId);
            }
        }
    }

    private void saveInvoicePayments(Connection conn, int invoiceId, List<SalePayment> payments) throws SQLException {
        List<SalePayment> normalizedPayments = SalePaymentUtil.normalize(payments);
        if (normalizedPayments.isEmpty()) {
            return;
        }
        String sql = "INSERT INTO sales_invoice_payment (sales_invoice_id, line_no, payment_mode, amount, transaction_id, terminal_id, payment_response, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int lineNo = 1;
            for (SalePayment payment : normalizedPayments) {
                ps.setInt(1, invoiceId);
                ps.setInt(2, lineNo++);
                ps.setString(3, payment.getPaymentMode());
                ps.setBigDecimal(4, SalePaymentUtil.zero(payment.getAmount()));
                ps.setString(5, payment.getTransactionId());
                ps.setString(6, payment.getTerminalId());
                ps.setString(7, payment.getPaymentResponse());
                ps.setInt(8, TenantContext.getCurrentTenantId());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /**
     * SSOT Fix: Posts a SALE_CANCEL customer ledger reversal entry for the
     * outstanding balance that is being written off by the cancellation.
     * customerLedgerDAO.postEntry() automatically syncs customer.credit_balance.
     *
     * @param amount the negated invoiceBalance passed by the caller (negate again → positive credit)
     */
    private void updateCustomerCreditBalance(Connection conn, int customerId, BigDecimal amount) throws SQLException {
        BigDecimal creditAmount = amount.negate(); // caller passes invoiceBalance.negate(); reverse to get positive credit
        com.saitech.pos.model.CustomerLedgerEntry cancelEntry = com.saitech.pos.model.CustomerLedgerEntry.builder()
                .customerId(customerId)
                .transactionDate(LocalDate.now())
                .transactionType("SALE_CANCEL")
                .debitAmount(BigDecimal.ZERO)
                .creditAmount(creditAmount)
                .notes("Sale cancellation – outstanding balance reversal")
                .build();
        customerLedgerDAO.postEntry(conn, cancelEntry);
    }

    private void validateCustomerCreditLimit(Connection conn, SaleInvoice invoice) throws SQLException {
        if (invoice == null || invoice.getCustomerId() <= 0) {
            return;
        }
        BigDecimal incrementalReceivable = invoice.getBalanceAmount() != null ? invoice.getBalanceAmount() : BigDecimal.ZERO;
        if (incrementalReceivable.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        String sql = "SELECT name, COALESCE(credit_limit, 0) AS credit_limit, " +
                "COALESCE(current_balance, credit_balance, 0) AS outstanding_for_limit " +
                "FROM customer WHERE id = ? AND tenant_id = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoice.getCustomerId());
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return;
                }
                BigDecimal creditLimit = JdbcUtil.safeGetBigDecimal(rs, "credit_limit");
                if (creditLimit == null || creditLimit.compareTo(BigDecimal.ZERO) <= 0) {
                    return;
                }
                BigDecimal currentOutstanding = JdbcUtil.safeGetBigDecimal(rs, "outstanding_for_limit");
                BigDecimal projectedOutstanding = currentOutstanding.add(incrementalReceivable);
                if (projectedOutstanding.compareTo(creditLimit) > 0) {
                    throw new SQLException("Credit limit exceeded for customer '" + JdbcUtil.safeGetString(rs, "name")
                            + "'. Limit: Rs. " + creditLimit + ", projected outstanding: Rs. " + projectedOutstanding + ".");
                }
            }
        }
    }

    private String generateInvoiceNo(Connection conn) throws SQLException {
        com.saitech.pos.model.CompanySettings settings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        String prefix = (settings != null && settings.getInvoicePrefix() != null && !settings.getInvoicePrefix().isBlank()) 
                        ? settings.getInvoicePrefix() : Constants.INVOICE_PREFIX;
        return generateSequentialInvoiceNo(conn, "SALE", withTrainingPrefix(prefix));
    }

    /**
     * Generate sequential invoice number per financial year.
     * Format: {prefix}{FY}/NNNN (e.g., SALE-2526/0001)
     * Uses database-level locking for concurrency safety.
     */
    private String generateSequentialInvoiceNo(Connection conn, String counterType, String prefix) throws SQLException {
        String financialYear = getCurrentFinancialYear();
        int tenantId = TenantContext.getCurrentTenantId();

        // Atomic UPSERT to prevent race conditions during multi-user initialization of new FY counters.
        String upsertSql = "INSERT INTO invoice_counter (counter_type, financial_year, last_number, prefix, tenant_id) " +
                "VALUES (?, ?, 1, ?, ?) " +
                "ON CONFLICT (counter_type, financial_year, tenant_id) " +
                "DO UPDATE SET last_number = invoice_counter.last_number + 1 " +
                "RETURNING last_number";

        try (PreparedStatement ps = conn.prepareStatement(upsertSql)) {

            ps.setString(1, counterType);
            ps.setString(2, financialYear);
            ps.setString(3, prefix);
            ps.setInt(4, tenantId);

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int nextNumber = rs.getInt("last_number");
                    return prefix + financialYear + "/" + String.format("%04d", nextNumber);
                }
            }
        }
        throw new SQLException("Invoice counter did not return a number for " + counterType + "/" + financialYear);
    }

    private String withTrainingPrefix(String prefix) {
        if (!SessionManager.isTrainingMode() || prefix == null || prefix.isBlank() || prefix.startsWith("TRN-")) {
            return prefix;
        }
        return "TRN-" + prefix;
    }

    /**
     * Get current financial year string (e.g., "2526" for Apr 2025 - Mar 2026).
     */
    private String getCurrentFinancialYear() {
        LocalDateTime now = LocalDateTime.now();
        int year = now.getYear();
        int month = now.getMonthValue();
        // Financial year starts in April (month 4)
        if (month < 4) {
            return String.format("%02d%02d", (year - 1) % 100, year % 100);
        } else {
            return String.format("%02d%02d", year % 100, (year + 1) % 100);
        }
    }

    public List<SaleInvoice> getTodaySales() {
        return getTodaySales(0);
    }

    public List<SaleInvoice> getTodaySales(int limit) {
        List<SaleInvoice> invoices = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT s.*, c.name as customer_name, c.phone as customer_phone, " +
                "c.address as customer_address, c.gst_no as customer_gstin, u.username as created_by_username FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id " +
                "LEFT JOIN app_user u ON s.created_by = u.id AND u.tenant_id = s.tenant_id " +
                "WHERE s.invoice_date >= CURRENT_DATE AND s.invoice_date < CURRENT_DATE + INTERVAL '1 day' AND s.tenant_id = ? " +
                "AND (s.status IS NULL OR s.status != 'Cancelled') " +
                "ORDER BY s.invoice_date DESC");
        if (limit > 0) {
            sql.append(" LIMIT ?");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            if (limit > 0) {
                ps.setInt(2, limit);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    invoices.add(mapResultSetToSaleInvoice(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving invoices by date range", e);
        }
        return invoices;
    }

    public SaleInvoice getInvoiceById(int id) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return getInvoiceById(conn, id);
        } catch (SQLException e) {
            logger.error("Error retrieving invoice by ID: {}", id, e);
        }
        return null;
    }

    public SaleInvoice getInvoiceById(Connection conn, int id) throws SQLException {
        String sql = "SELECT s.*, c.name as customer_name, c.phone as customer_phone, " +
                "c.address as customer_address, c.gst_no as customer_gstin, u.username as created_by_username FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id " +
                "LEFT JOIN app_user u ON s.created_by = u.id AND u.tenant_id = s.tenant_id " +
                "WHERE s.id = ? AND s.tenant_id = ?";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    SaleInvoice invoice = mapResultSetToSaleInvoice(rs);
                    invoice.setItems(getItemsForInvoice(conn, id));
                    invoice.setPayments(getPaymentsForInvoice(conn, id));
                    return invoice;
                }
            }
        }
        return null;
    }

    public SaleInvoice getInvoiceByNo(String invoiceNo) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return getInvoiceByNo(conn, invoiceNo);
        } catch (SQLException e) {
            logger.error("Error retrieving invoice by number: {}", invoiceNo, e);
        }
        return null;
    }

    public SaleInvoice getInvoiceByNo(Connection conn, String invoiceNo) throws SQLException {
        String sql = "SELECT s.*, c.name as customer_name, c.phone as customer_phone, " +
                "c.address as customer_address, c.gst_no as customer_gstin, u.username as created_by_username FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id " +
                "LEFT JOIN app_user u ON s.created_by = u.id AND u.tenant_id = s.tenant_id " +
                "WHERE s.invoice_no = ? AND s.tenant_id = ?";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, invoiceNo);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    SaleInvoice invoice = mapResultSetToSaleInvoice(rs);
                    invoice.setItems(getItemsForInvoice(conn, invoice.getId()));
                    invoice.setPayments(getPaymentsForInvoice(conn, invoice.getId()));
                    return invoice;
                }
            }
        }
        return null;
    }

    private List<SaleItem> getItemsForInvoice(Connection conn, int invoiceId) throws SQLException {
        List<SaleItem> items = new ArrayList<>();
        String sql = "SELECT si.*, i.cess_percent AS item_cess_percent, i.is_loose_sale, i.name as item_name, i.generic_name, i.net_content, COALESCE(m.name, '') as manufacturer_name, iv.variant_name, COALESCE(NULLIF(iv.sku, ''), NULLIF(iv.barcode, ''), NULLIF(i.barcode, '')) AS catalog_sku, u.unit_code " +
                "FROM sales_item si " +
                "JOIN item i ON si.item_id = i.id " +
                "LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id " +
                "LEFT JOIN item_variant iv ON si.variant_id = iv.id " +
                "LEFT JOIN manufacturer m ON i.manufacturer_id = m.id AND m.tenant_id = i.tenant_id " +
                "WHERE si.sales_id = ? AND si.tenant_id = ? AND i.tenant_id = ?";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SaleItem item = new SaleItem();
                    item.setId(JdbcUtil.safeGetInt(rs, "id"));
                    item.setSalesId(JdbcUtil.safeGetInt(rs, "sales_id"));
                    item.setItemId(JdbcUtil.safeGetInt(rs, "item_id"));
                    item.setBatchId(JdbcUtil.safeGetInt(rs, "batch_id"));
                    item.setVariantId(JdbcUtil.safeGetInteger(rs, "variant_id"));
                    item.setVariantName(JdbcUtil.safeGetString(rs, "variant_name"));
                    item.setSku(JdbcUtil.safeGetString(rs, "catalog_sku"));
                    item.setItemName(JdbcUtil.safeGetString(rs, "item_name"));
                    item.setGenericName(JdbcUtil.safeGetString(rs, "generic_name"));
                    
                    String netContent = JdbcUtil.safeGetString(rs, "net_content");
                    String unitCode = JdbcUtil.safeGetString(rs, "unit_code");
                    item.setNetContent(com.saitech.pos.model.Item.formatPackingDisplay(netContent, unitCode));
                    item.setManufacturerName(JdbcUtil.safeGetString(rs, "manufacturer_name"));
                    item.setBatchNo(JdbcUtil.safeGetString(rs, "batch_no"));
                    item.setHsnCode(JdbcUtil.safeGetString(rs, "hsn_code"));
                    item.setExpiryDate(JdbcUtil.safeGetLocalDate(rs, "expiry_date"));
                    item.setQuantity(JdbcUtil.safeGetInt(rs, "quantity"));
                    item.setLooseQuantity(JdbcUtil.safeGetInt(rs, "loose_quantity"));
                    item.setUnitRatio(JdbcUtil.safeGetBigDecimal(rs, "unit_ratio"));
                    item.setLoose(JdbcUtil.safeGetBoolean(rs, "is_loose_sale")
                            && com.saitech.pos.model.Item.isLooseSaleEligible(unitCode, netContent));

                    // Rate column maps to selling price
                    item.setItemPrice(JdbcUtil.safeGetBigDecimal(rs, "rate"));

                    item.setMrp(JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    item.setDiscountPercent(JdbcUtil.safeGetBigDecimal(rs, "discount_percent"));
                    item.setSchemeDiscountPercent(JdbcUtil.safeGetBigDecimal(rs, "scheme_discount_percent"));
                    item.setFlatDiscount(JdbcUtil.safeGetBigDecimal(rs, "flat_discount"));
                    item.setPromotionOfferId(JdbcUtil.safeGetInteger(rs, "promotion_offer_id"));
                    item.setPromotionName(JdbcUtil.safeGetString(rs, "promotion_name"));
                    item.setPromotionDiscountAmount(JdbcUtil.safeGetBigDecimal(rs, "promotion_discount_amount"));
                    item.setDiscountAmount(JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    item.setTaxableValue(JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
                    item.setTaxPercent(JdbcUtil.safeGetBigDecimal(rs, "tax_percent"));
                    item.setGstSupplyCategory(GstComplianceUtil.resolveSupplyCategory(JdbcUtil.safeGetString(rs, "gst_supply_category")));
                    item.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
                    item.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
                    item.setIgstAmount(JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
                    item.setInterstate(JdbcUtil.safeGetBoolean(rs, "is_interstate"));
                    item.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                    item.setCessAmount(JdbcUtil.safeGetBigDecimal(rs, "cess_amount"));
                    item.setCessPercent(JdbcUtil.safeGetBigDecimal(rs, "item_cess_percent"));
                    item.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    item.setPurchaseRate(JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"));
                    item.setFreeQuantity(JdbcUtil.safeGetInt(rs, "free_quantity"));
                    items.add(item);
                }
            }
        }
        return items;
    }

    private List<SalePayment> getPaymentsForInvoice(Connection conn, int invoiceId) throws SQLException {
        List<SalePayment> payments = new ArrayList<>();
        String sql = "SELECT payment_mode, amount, transaction_id, terminal_id, payment_response " +
                "FROM sales_invoice_payment WHERE sales_invoice_id = ? AND tenant_id = ? ORDER BY line_no, id";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    payments.add(new SalePayment(
                            rs.getString("payment_mode"),
                            JdbcUtil.safeGetBigDecimal(rs, "amount"),
                            rs.getString("transaction_id"),
                            rs.getString("terminal_id"),
                            rs.getString("payment_response")));
                }
            }
        }
        return payments;
    }

    private SaleInvoice mapResultSetToSaleInvoice(ResultSet rs) throws SQLException {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setId(JdbcUtil.safeGetInt(rs, "id"));
        invoice.setInvoiceNo(JdbcUtil.safeGetString(rs, "invoice_no"));
        invoice.setCustomerId(JdbcUtil.safeGetInt(rs, "customer_id"));
        invoice.setCustomerName(JdbcUtil.safeGetString(rs, "customer_name"));
        invoice.setCustomerPhone(JdbcUtil.safeGetString(rs, "customer_phone"));
        invoice.setCustomerAddress(JdbcUtil.safeGetString(rs, "customer_address"));
        invoice.setCustomerGstin(JdbcUtil.safeGetString(rs, "customer_gstin"));
        invoice.setDoctorName(JdbcUtil.safeGetString(rs, "doctor_name"));
        invoice.setInvoiceDate(JdbcUtil.safeGetLocalDateTime(rs, "invoice_date"));
        invoice.setDocumentType(JdbcUtil.safeGetString(rs, "document_type"));
        invoice.setSupplyType(JdbcUtil.safeGetString(rs, "supply_type"));
        invoice.setPlaceOfSupplyStateCode(JdbcUtil.safeGetString(rs, "place_of_supply_state_code"));
        invoice.setReverseCharge(JdbcUtil.safeGetBoolean(rs, "is_reverse_charge"));
        invoice.setFilingPeriod(JdbcUtil.safeGetString(rs, "filing_period"));
        invoice.setTotalAmount(JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
        invoice.setDiscountAmount(JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
        invoice.setPromoDiscountTotal(JdbcUtil.safeGetBigDecimal(rs, "promo_discount_total"));
        invoice.setAppliedPromotionsSummary(JdbcUtil.safeGetString(rs, "applied_promotions_summary"));
        invoice.setTaxableAmount(JdbcUtil.safeGetBigDecimal(rs, "taxable_amount"));
        invoice.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
        invoice.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
        invoice.setIgstAmount(JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
        invoice.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
        invoice.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
        invoice.setPaymentMode(JdbcUtil.safeGetString(rs, "payment_mode"));
        invoice.setPaymentStatus(JdbcUtil.safeGetString(rs, "payment_status"));
        String billingMode = JdbcUtil.safeGetString(rs, "billing_mode");
        invoice.setBillingMode(billingMode == null || billingMode.isBlank() ? "NORMAL" : billingMode);
        String salesChannel = JdbcUtil.safeGetString(rs, "sales_channel");
        invoice.setSalesChannel(salesChannel == null || salesChannel.isBlank() ? "RETAIL" : salesChannel);
        invoice.setCreditDueDate(JdbcUtil.safeGetLocalDate(rs, "credit_due_date"));
        invoice.setStatus(JdbcUtil.safeGetString(rs, "status"));
        invoice.setAppliedCreditNoteNo(JdbcUtil.safeGetString(rs, "applied_credit_note_no"));
        invoice.setAppliedCreditAmount(JdbcUtil.safeGetBigDecimal(rs, "applied_credit_amount"));
        invoice.setReissuedCreditNoteNo(JdbcUtil.safeGetString(rs, "reissued_credit_note_no"));
        invoice.setReissuedCreditAmount(JdbcUtil.safeGetBigDecimal(rs, "reissued_credit_amount"));
        invoice.setNotes(JdbcUtil.safeGetString(rs, "notes"));
        invoice.setCreatedBy(JdbcUtil.safeGetInt(rs, "created_by"));
        invoice.setPaidAmount(JdbcUtil.safeGetBigDecimal(rs, "paid_amount"));
        invoice.setBalanceAmount(JdbcUtil.safeGetBigDecimal(rs, "balance_amount"));
        invoice.setCashReceived(JdbcUtil.safeGetBigDecimal(rs, "cash_received"));
        invoice.setChangeDue(JdbcUtil.safeGetBigDecimal(rs, "change_due"));
        invoice.setItemCount(JdbcUtil.safeGetInt(rs, "item_count"));
        invoice.setCreatedByUsername(JdbcUtil.safeGetString(rs, "created_by_username"));
        invoice.setCreatedAt(JdbcUtil.safeGetString(rs, "created_at"));
        invoice.setTransactionId(JdbcUtil.safeGetString(rs, "transaction_id"));
        invoice.setTerminalId(JdbcUtil.safeGetString(rs, "terminal_id"));
        String referenceId = JdbcUtil.safeGetString(rs, "transaction_id");
        if (referenceId == null || referenceId.isBlank()) {
            referenceId = JdbcUtil.safeGetString(rs, "invoice_no");
        }
        invoice.setReferenceId(referenceId);
        invoice.setPaymentResponse(JdbcUtil.safeGetString(rs, "payment_response"));
        invoice.setRoundOff(JdbcUtil.safeGetBigDecimal(rs, "round_off"));
        invoice.setOriginalInvoiceNo(JdbcUtil.safeGetString(rs, "original_invoice_no"));
        invoice.setOriginalInvoiceDate(JdbcUtil.safeGetLocalDateTime(rs, "original_invoice_date"));
        invoice.setAmendment(JdbcUtil.safeGetBoolean(rs, "is_amendment"));
        invoice.setIrn(JdbcUtil.safeGetString(rs, "irn"));
        invoice.setAckNo(JdbcUtil.safeGetString(rs, "ack_no"));
        invoice.setAckDate(JdbcUtil.safeGetLocalDateTime(rs, "ack_date"));
        invoice.setSignedQrCode(JdbcUtil.safeGetString(rs, "signed_qr_code"));
        invoice.setTransporterId(JdbcUtil.safeGetString(rs, "transporter_id"));
        invoice.setTransporterName(JdbcUtil.safeGetString(rs, "transporter_name"));
        invoice.setVehicleNo(JdbcUtil.safeGetString(rs, "vehicle_no"));
        invoice.setDistance(JdbcUtil.safeGetBigDecimal(rs, "distance"));
        invoice.setIrnStatus(JdbcUtil.safeGetString(rs, "irn_status"));
        invoice.setIrnErrorMsg(JdbcUtil.safeGetString(rs, "irn_error_msg"));
        invoice.setIrnRetryCount(rs.getInt("irn_retry_count"));
        invoice.setLastRetryAt(JdbcUtil.safeGetLocalDateTime(rs, "last_retry_at"));
        invoice.setLocked(rs.getBoolean("locked"));
        invoice.setRecipientEmail(JdbcUtil.safeGetString(rs, "recipient_email"));
        invoice.setRecipientMobile(JdbcUtil.safeGetString(rs, "recipient_mobile"));
        invoice.setSupplyDateTime(JdbcUtil.safeGetLocalDateTime(rs, "supply_date_time"));
        invoice.setEwayBillNo(JdbcUtil.safeGetString(rs, "eway_bill_no"));
        invoice.setTransporterGstin(JdbcUtil.safeGetString(rs, "transporter_gstin"));
        return invoice;
    }

    private void applyComplianceDefaults(SaleInvoice invoice) {
        CompanySettings settings = CompanySettingsDAO.getCachedSettings();
        String companyStateCode = settings != null ? settings.getStateCode() : "";
        String customerStateCode = "";
        if (invoice.getCustomerId() > 0) {
            Customer customer = new CustomerDAO().getCustomerById(invoice.getCustomerId());
            if (customer != null) {
                customerStateCode = customer.getStateCode();
            }
        }
        invoice.setDocumentType(GstComplianceUtil.trimToEmpty(invoice.getDocumentType()).isEmpty() ? "INV" : invoice.getDocumentType());
        invoice.setSupplyType(GstComplianceUtil.trimToEmpty(invoice.getSupplyType()).isEmpty()
                ? GstComplianceUtil.deriveSupplyType(invoice.getCustomerGstin())
                : invoice.getSupplyType());
        invoice.setPlaceOfSupplyStateCode(GstComplianceUtil.resolvePlaceOfSupplyStateCode(
                invoice.getPlaceOfSupplyStateCode(),
                invoice.getCustomerGstin(),
                customerStateCode.isBlank() ? companyStateCode : customerStateCode
        ));
        invoice.setFilingPeriod(GstComplianceUtil.deriveFilingPeriod(invoice.getInvoiceDate()));
    }

    private void applyRetailInvoiceSnapshots(Connection conn, SaleInvoice invoice) throws SQLException {
        String mode = normalizeBillingMode(invoice.getBillingMode());
        invoice.setBillingMode(mode);

        String channel = normalizeSalesChannel(invoice.getSalesChannel());
        int creditPeriodDays = 0;
        if (invoice.getCustomerId() > 0) {
            String sql = "SELECT customer_type, COALESCE(credit_period_days, 0) AS credit_period_days "
                    + "FROM customer WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, invoice.getCustomerId());
                ps.setInt(2, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        if (invoice.getSalesChannel() == null || invoice.getSalesChannel().isBlank()) {
                            channel = normalizeSalesChannel(rs.getString("customer_type"));
                        }
                        creditPeriodDays = Math.max(0, rs.getInt("credit_period_days"));
                    }
                }
            }
        }
        invoice.setSalesChannel(channel);
        if (invoice.getCreditDueDate() == null
                && invoice.getBalanceAmount() != null
                && invoice.getBalanceAmount().compareTo(BigDecimal.ZERO) > 0
                && creditPeriodDays > 0
                && invoice.getInvoiceDate() != null) {
            invoice.setCreditDueDate(invoice.getInvoiceDate().toLocalDate().plusDays(creditPeriodDays));
        }
    }

    private static String normalizeBillingMode(String mode) {
        return "SMART".equalsIgnoreCase(mode) ? "SMART" : "NORMAL";
    }

    private static String normalizeSalesChannel(String channel) {
        return "WHOLESALE".equalsIgnoreCase(channel)
                || "B2B".equalsIgnoreCase(channel)
                || "DISTRIBUTOR".equalsIgnoreCase(channel)
                ? "WHOLESALE" : "RETAIL";
    }

    public boolean cancelInvoice(int invoiceId, String reason) {
        String finalReason = (reason == null || reason.trim().isEmpty()) ? "Invoice cancelled" : reason.trim();
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
                conn.setAutoCommit(false);

                // Check if locked
                String checkSql = "SELECT locked, invoice_no FROM sales_invoice WHERE id = ? AND tenant_id = ?";
                try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
                    ps.setInt(1, invoiceId);
                    ps.setInt(2, TenantContext.getCurrentTenantId());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next() && rs.getBoolean("locked")) {
                            logger.warn("Prevented cancellation of locked invoice: {}", rs.getString("invoice_no"));
                            return false;
                        }
                    }
                }

                SaleInvoice invoice = getInvoiceById(conn, invoiceId);
                if (invoice == null || "Cancelled".equals(invoice.getStatus()))
                    return false;

                if (invoice.getInvoiceDate() != null && filingPeriodDAO.isPeriodLocked(conn, invoice.getInvoiceDate().toLocalDate())) {
                    throw new IllegalStateException("Cannot modify data in filed GST period");
                }

                if (invoice.getInvoiceDate() != null && dayClosureDAO.isDateClosed(conn, invoice.getInvoiceDate().toLocalDate())) {
                    throw new IllegalStateException("Cannot modify data for a closed day closure period.");
                }

                String sqlStatus = "UPDATE sales_invoice SET status = 'Cancelled', notes = notes || ? WHERE id = ? AND tenant_id = ?";
                try (PreparedStatement ps = conn.prepareStatement(sqlStatus)) {
                    ps.setString(1, "\n[Cancellation Reason: " + finalReason + "]");
                    ps.setInt(2, invoiceId);
                    ps.setInt(3, TenantContext.getCurrentTenantId());
                    ensureUpdateSucceeded(ps.executeUpdate(), "invoice cancellation");
                }

                // Requirement: Regulatory Audit Log for Cancellation
                new AuditDAO().log(conn, "sales_invoice", invoiceId, "CANCEL", "Reason: " + finalReason);
                for (SaleItem item : invoice.getItems()) {
                    // IMPORTANT: If items were already returned, those quantities were already restored.
                    // We must only restore the quantities that were NOT already returned.
                    int alreadyReturnedPieces = 0;

                    alreadyReturnedPieces = calculateReturnedStockUnits(conn, item.getId(), TenantContext.getCurrentTenantId());

                    int totalPiecesSold = item.getTotalPieces();
                    int totalPiecesToRestore = Math.max(totalPiecesSold - alreadyReturnedPieces, 0);

                    if (totalPiecesToRestore > 0) {
                        int tenantId = TenantContext.getCurrentTenantId();
                        Integer variantId = item.getVariantId();
                        boolean variantLine = variantId != null && variantId > 0;
                        if (variantLine) {
                            adjustVariantQuantity(conn, variantId, totalPiecesToRestore, tenantId);
                        } else {
                            ensureUpdateSucceeded(adjustBatchQuantity(conn, item.getBatchId(), item.getItemId(),
                                    item.getBatchNo(), totalPiecesToRestore, tenantId),
                                    "sale cancellation stock restoration");
                        }

                        String sqlItem = "UPDATE item SET current_stock = current_stock + ? WHERE id = ? AND tenant_id = ?";
                        try (PreparedStatement ps = conn.prepareStatement(sqlItem)) {
                            ps.setInt(1, totalPiecesToRestore);
                            ps.setInt(2, item.getItemId());
                            ps.setInt(3, tenantId);
                            ensureUpdateSucceeded(ps.executeUpdate(), "sale cancellation master stock restoration");
                        }

                        BigDecimal packSize = PharmacyQuantityUtil.effectiveStockMultiplier(
                                item.getPackSize(), item.getUnitRatio(), item.getNetContent(), null);
                        BigDecimal unitPurchaseCost = (item.getPurchaseRate() != null && packSize.compareTo(BigDecimal.ZERO) > 0)
                                ? item.getPurchaseRate().divide(packSize, 4, java.math.RoundingMode.HALF_UP)
                                : (item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO);

                        try (PreparedStatement psLedger = conn.prepareStatement(InventoryLedgerDAO.SQL_INSERT)) {
                            if (variantLine) {
                                InventoryLedgerDAO.bindLedgerVariant(psLedger, 1, item.getItemId(), variantId,
                                        "SALE_CANCEL", invoice.getInvoiceNo(), totalPiecesToRestore, unitPurchaseCost);
                            } else {
                                InventoryLedgerDAO.bindLedgerBatch(psLedger, 1, item.getItemId(),
                                        item.getBatchId() > 0 ? item.getBatchId() : null, item.getBatchNo(),
                                        "SALE_CANCEL", invoice.getInvoiceNo(), totalPiecesToRestore, unitPurchaseCost);
                            }
                            psLedger.executeUpdate();
                        }
                    }
                }

                BigDecimal invoiceBalance = invoice.getBalanceAmount() != null
                        ? invoice.getBalanceAmount()
                        : invoice.getCreditPaymentAmount();
                if (invoice.getCustomerId() > 0 && invoiceBalance.compareTo(BigDecimal.ZERO) > 0) {
                    updateCustomerCreditBalance(conn, invoice.getCustomerId(), invoiceBalance.negate());
                }

                if (invoice.getCustomerId() > 0 && invoice.getNetAmount() != null && invoice.getNetAmount().compareTo(BigDecimal.ZERO) > 0) {
                    reverseLoyaltyPoints(conn, invoice.getCustomerId(), invoice.getNetAmount());
                }

                if (invoice.getAppliedCreditNoteNo() != null && !invoice.getAppliedCreditNoteNo().isBlank()
                        && invoice.getAppliedCreditAmount() != null
                        && invoice.getAppliedCreditAmount().compareTo(BigDecimal.ZERO) > 0) {
                    if (invoice.getReissuedCreditNoteNo() != null && !invoice.getReissuedCreditNoteNo().isBlank()
                            && invoice.getReissuedCreditAmount() != null
                            && invoice.getReissuedCreditAmount().compareTo(BigDecimal.ZERO) > 0) {
                        voidReissuedCredit(conn, invoiceId, invoice.getReissuedCreditNoteNo(), invoice.getReissuedCreditAmount());
                        restoreAppliedCredit(conn, invoice.getAppliedCreditNoteNo(),
                                invoice.getAppliedCreditAmount().add(invoice.getReissuedCreditAmount()));
                    } else {
                        restoreAppliedCredit(conn, invoice.getAppliedCreditNoteNo(), invoice.getAppliedCreditAmount());
                    }
                }

                // ── Statutory register: void H1/narcotics entries for cancelled invoice ──
                // Delegates to ScheduledDrugRegisterService which soft-voids Active entries
                // AND appends an immutable VOID counter-entry for audit trail.
                int cancelUserId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1;
                ScheduledDrugRegisterService.postCancellationVoid(conn, invoiceId, finalReason, cancelUserId);

                // GL-2 Fix: Post reversal voucher to balance the original sale GL entry
                GeneralLedgerService.tryPostSaleCancellationVoucher(conn, invoice, invoiceId, invoice.getInvoiceNo());

                conn.commit();
                
                // pg_notify for event-driven dashboard refresh
                try (Statement notifyStmt = conn.createStatement()) {
                    notifyStmt.execute("NOTIFY dashboard_refresh");
                } catch (Exception e) {
                    logger.warn("pg_notify failed: {}", e.getMessage());
                }
                // H1 Fix: invalidate dashboard cache after cancellation
                com.saitech.pos.util.DashboardCache.invalidate(TenantContext.getCurrentTenantId());
                com.saitech.pos.util.QueryResultCache.getInstance().invalidateTenant(TenantContext.getCurrentTenantId());
                return true;
            } catch (SQLException e) {
                try {
                    conn.rollback();
                    logger.warn("Transaction rolled back for Invoice Cancellation: {}", invoiceId);
                } catch (SQLException ex) {
                    logger.error("Error during transaction rollback in cancelInvoice", ex);
                }
                logger.error("Database error cancelling invoice: {}", invoiceId, e);
                return false;
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException autoCommitEx) {
                    logger.error("Failed to restore auto-commit", autoCommitEx);
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to obtain database connection for invoice cancellation", e);
            return false;
        }
    }

    public List<SaleInvoice> getInvoicesByDateRange(LocalDateTime start, LocalDateTime end) {
        List<SaleInvoice> invoices = new ArrayList<>();
        String sql = "SELECT s.*, c.name as customer_name, c.phone as customer_phone, c.address as customer_address, " +
                "c.gst_no as customer_gstin, u.username as created_by_username FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id " +
                "LEFT JOIN app_user u ON s.created_by = u.id AND u.tenant_id = s.tenant_id " +
                "WHERE (s.invoice_date BETWEEN ? AND ?) AND s.tenant_id = ? " +
                "ORDER BY s.invoice_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start));
            ps.setTimestamp(2, Timestamp.valueOf(end));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SaleInvoice invoice = mapResultSetToSaleInvoice(rs);
                    // N+1 Vulnerability Fixed: Do NOT fetch items and payments in list-view bulk loads.
                    // If a report requires item details, use ExtendedReportDAO or a batched join to prevent DB lockups.
                    invoices.add(invoice);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving invoices by date range: {} to {}", start, end, e);
        }
        return invoices;
    }

    public List<SaleInvoice> getInvoicesPage(String query, LocalDateTime start, LocalDateTime end, int offset, int limit) {
        List<SaleInvoice> invoices = new ArrayList<>();
        StringBuilder sql = new StringBuilder(
                "SELECT s.*, c.name as customer_name, c.phone as customer_phone, c.address as customer_address, " +
                "c.gst_no as customer_gstin, u.username as created_by_username, " +
                "  (SELECT COUNT(*) FROM sales_item si WHERE si.sales_id = s.id AND si.tenant_id = s.tenant_id) as item_count " +
                "FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id " +
                "LEFT JOIN app_user u ON s.created_by = u.id AND u.tenant_id = s.tenant_id " +
                "WHERE s.tenant_id = ? AND s.invoice_date BETWEEN ? AND ? ");
        
        if (query != null && !query.trim().isEmpty()) {
            sql.append("AND (s.invoice_no ILIKE ? OR c.name ILIKE ?) ");
        }
        
        sql.append("ORDER BY s.invoice_date DESC LIMIT ? OFFSET ?");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            ps.setTimestamp(idx++, Timestamp.valueOf(start));
            ps.setTimestamp(idx++, Timestamp.valueOf(end));
            
            if (query != null && !query.trim().isEmpty()) {
                String q = "%" + query.trim() + "%";
                ps.setString(idx++, q);
                ps.setString(idx++, q);
            }
            
            ps.setInt(idx++, limit);
            ps.setInt(idx++, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    invoices.add(mapResultSetToSaleInvoice(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching paginated invoices", e);
        }
        return invoices;
    }

    public int getInvoiceCount(String query, LocalDateTime start, LocalDateTime end) {
        StringBuilder sql = new StringBuilder(
                "SELECT COUNT(*) FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id " +
                "WHERE s.tenant_id = ? AND s.invoice_date BETWEEN ? AND ? ");
        
        if (query != null && !query.trim().isEmpty()) {
            sql.append("AND (s.invoice_no ILIKE ? OR c.name ILIKE ?) ");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            ps.setTimestamp(idx++, Timestamp.valueOf(start));
            ps.setTimestamp(idx++, Timestamp.valueOf(end));
            
            if (query != null && !query.trim().isEmpty()) {
                String q = "%" + query.trim() + "%";
                ps.setString(idx++, q);
                ps.setString(idx++, q);
            }

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting invoices", e);
        }
        return 0;
    }

    public Map<String, BigDecimal> getInvoiceTotals(String query, LocalDateTime start, LocalDateTime end) {
        Map<String, BigDecimal> totals = new HashMap<>();
        totals.put("total_taxable", BigDecimal.ZERO);
        totals.put("total_net", BigDecimal.ZERO);
        totals.put("total_tax", BigDecimal.ZERO);
        totals.put("total_cash", BigDecimal.ZERO);
        totals.put("total_card", BigDecimal.ZERO);
        totals.put("total_upi", BigDecimal.ZERO);
        totals.put("total_credit", BigDecimal.ZERO);

        // Audit-Grade Day Book Query:
        // 1. Join with aggregated payment modes from sales_invoice_payment for true multi-mode split.
        // 2. Use 'balance_amount' from sales_invoice to track actual Credit/Outstanding.
        StringBuilder sql = new StringBuilder(
                "SELECT " +
                "  COALESCE(SUM(s.taxable_amount), 0) as total_taxable, " +
                "  COALESCE(SUM(s.net_amount), 0) as total_net, " +
                "  COALESCE(SUM(s.tax_amount), 0) as total_tax, " +
                "  COALESCE(SUM(s.balance_amount), 0) as total_credit, " +
                "  COALESCE(SUM(p.cash), 0) as total_cash, " +
                "  COALESCE(SUM(p.card), 0) as total_card, " +
                "  COALESCE(SUM(p.upi), 0) as total_upi " +
                "FROM sales_invoice s " +
                "LEFT JOIN (" +
                "  SELECT sales_invoice_id, " +
                "    SUM(CASE WHEN payment_mode ILIKE 'Cash' THEN amount ELSE 0 END) as cash, " +
                "    SUM(CASE WHEN payment_mode ILIKE 'Card' THEN amount ELSE 0 END) as card, " +
                "    SUM(CASE WHEN payment_mode ILIKE 'UPI' THEN amount ELSE 0 END) as upi " +
                "  FROM sales_invoice_payment " +
                "  WHERE tenant_id = ? " +
                "  GROUP BY sales_invoice_id " +
                ") p ON s.id = p.sales_invoice_id " +
                "LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id " +
                "WHERE s.tenant_id = ? AND s.invoice_date BETWEEN ? AND ? AND (s.status != 'Cancelled' OR s.status IS NULL) ");
        
        if (query != null && !query.trim().isEmpty()) {
            sql.append("AND (s.invoice_no ILIKE ? OR c.name ILIKE ?) ");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(idx++, tenantId);
            ps.setInt(idx++, tenantId);
            ps.setTimestamp(idx++, Timestamp.valueOf(start));
            ps.setTimestamp(idx++, Timestamp.valueOf(end));
            
            if (query != null && !query.trim().isEmpty()) {
                String q = "%" + query.trim() + "%";
                ps.setString(idx++, q);
                ps.setString(idx++, q);
            }

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    totals.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    totals.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    totals.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    totals.put("total_cash", JdbcUtil.safeGetBigDecimal(rs, "total_cash"));
                    totals.put("total_card", JdbcUtil.safeGetBigDecimal(rs, "total_card"));
                    totals.put("total_upi", JdbcUtil.safeGetBigDecimal(rs, "total_upi"));
                    totals.put("total_credit", JdbcUtil.safeGetBigDecimal(rs, "total_credit"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error calculating audit-grade invoice totals", e);
        }
        return totals;
    }
    public List<Map<String, Object>> getItemWiseSalesSummary(LocalDateTime start, LocalDateTime end) {
        List<Map<String, Object>> results = new ArrayList<>();
        boolean withVariants = com.saitech.pos.util.Capabilities.supportsVariants();
        String itemExpr = withVariants
                ? "CASE WHEN iv.id IS NOT NULL THEN i.name || ' (' || COALESCE(NULLIF(TRIM(iv.variant_name), ''), CONCAT_WS(' / ', NULLIF(iv.size, ''), NULLIF(iv.color, ''))) || ')' ELSE i.name END"
                : "i.name";
        String variantJoin = withVariants
                ? "LEFT JOIN item_variant iv ON si.variant_id = iv.id AND iv.tenant_id = si.tenant_id "
                : "";
        String sql = "SELECT " +
                     "  " + itemExpr + " as item_name, " +
                     "  SUM(COALESCE(si.quantity, 0)) as total_qty, " +
                     "  SUM((COALESCE(si.quantity, 0) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0)) as net_content, " +
                     "  AVG(COALESCE(si.rate, 0)) as avg_rate, " +
                     "  SUM(si.net_amount) as total_net, " +
                     "  si.tax_percent, " +
                     "  SUM(si.tax_amount) as total_tax " +
                     "FROM sales_item si " +
                     "JOIN sales_invoice s ON si.sales_id = s.id AND si.tenant_id = s.tenant_id " +
                     "JOIN item i ON si.item_id = i.id AND si.tenant_id = i.tenant_id " +
                     variantJoin +
                     "WHERE s.invoice_date BETWEEN ? AND ? AND s.tenant_id = ? AND si.tenant_id = ? AND (s.status != 'Cancelled' OR s.status IS NULL) " +
                     "GROUP BY " + itemExpr + ", si.tax_percent " +
                     "ORDER BY total_net DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, Timestamp.valueOf(start));
            ps.setTimestamp(2, Timestamp.valueOf(end));
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("item_name", rs.getString("item_name"));
                    map.put("total_qty", rs.getBigDecimal("total_qty"));
                    map.put("net_content", rs.getBigDecimal("net_content"));
                    map.put("avg_rate", rs.getBigDecimal("avg_rate"));
                    map.put("total_net", rs.getBigDecimal("total_net"));
                    map.put("tax_percent", rs.getBigDecimal("tax_percent"));
                    map.put("total_tax", rs.getBigDecimal("total_tax"));
                    results.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating item-wise sales summary", e);
        }
        return results;
    }

    public boolean saveReturn(SaleReturn sr, boolean isPartial) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            boolean saved = saveReturnTransaction(conn, sr, isPartial);
            if (saved) {
                conn.commit();
                invalidateSaleCachesAfterCommit();
            } else {
                conn.rollback();
            }
            return saved;
        } catch (SQLException e) {
            logger.error("Database error saving sale return: {}", sr != null ? sr.getReturnNo() : null, e);
            return false;
        }
    }

    /**
     * Saves a return using the caller's transaction. This is used by exchange
     * processing so the credit note and replacement sale cannot commit only
     * one side of the exchange.
     */
    public boolean saveReturnTransaction(Connection conn, SaleReturn sr, boolean isPartial) {
        if (conn == null) {
            logger.warn("Validation failed: connection is required for sale return transaction.");
            return false;
        }
        if (sr == null || sr.getSalesId() <= 0 || sr.getItems() == null || sr.getItems().isEmpty()) {
            logger.warn("Validation failed: sale return must include an original sale and at least one item.");
            return false;
        }
        for (SaleReturnItem item : sr.getItems()) {
            if (item == null || item.getItemId() <= 0
                    || (item.getQuantity() <= 0 && item.getLooseQuantity() <= 0)
                    || requiresBatchIdentityForReturn(item)) {
                logger.warn("Validation failed: sale return item payload is incomplete.");
                return false;
            }
        }

        String sqlReturn = "INSERT INTO sales_return (return_no, sales_id, return_date, total_amount, tax_amount, " +
                "cgst_amount, sgst_amount, igst_amount, net_amount, round_off, redeemable_amount, refund_mode, refund_amount, credit_status, reason, created_by, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        String sqlItem = "INSERT INTO sales_return_item (return_id, sales_item_id, variant_id, item_id, batch_id, batch_no, quantity, loose_quantity, free_quantity, unit_ratio, rate, price, discount_amount, taxable_value, tax_percent, gst_supply_category, tax_amount, cgst_amount, sgst_amount, igst_amount, net_amount, cess_amount, tenant_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        String sqlItemStock = "UPDATE item SET current_stock = current_stock + ? WHERE id = ? AND tenant_id = ?";

        try {
            validateReturnQuantities(conn, sr);

            // Gap Fix: Unregistered Retail Shop GST Suppression
            // If the tenant is not GST registered, they cannot issue tax credit notes.
            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            if (cs != null && !cs.isGstRegistered()) {
                sr.setTaxAmount(BigDecimal.ZERO);
                sr.setCgstAmount(BigDecimal.ZERO);
                sr.setSgstAmount(BigDecimal.ZERO);
                sr.setIgstAmount(BigDecimal.ZERO);
                sr.setTotalAmount(sr.getNetAmount());
                if (sr.getItems() != null) {
                    for (SaleReturnItem item : sr.getItems()) {
                        item.setTaxAmount(BigDecimal.ZERO);
                        item.setCgstAmount(BigDecimal.ZERO);
                        item.setSgstAmount(BigDecimal.ZERO);
                        item.setIgstAmount(BigDecimal.ZERO);
                        item.setCessAmount(BigDecimal.ZERO);
                        item.setTaxableValue(item.getNetAmount());
                        item.setTaxPercent(BigDecimal.ZERO);
                    }
                }
            }

            if (sr.getReturnDate() != null && filingPeriodDAO.isPeriodLocked(conn, sr.getReturnDate().toLocalDate())) {
                throw new IllegalStateException("GST Period is locked. No sales returns allowed for this date.");
            }
            if (sr.getReturnDate() != null && dayClosureDAO.isDateClosed(conn, sr.getReturnDate().toLocalDate())) {
                throw new IllegalStateException("The selected date is already closed for day closure. No sales returns allowed.");
            }
            if (sr.getReturnDate() != null && yearEndDAO.isYearClosed(conn, sr.getReturnDate().toLocalDate())) {
                throw new IllegalStateException("The financial year for this date is already closed. No sales returns allowed.");
            }

            // Statutory time limit for GST Credit Note: Nov 30th of the following Financial Year
            SaleInvoice originalInvoice = getInvoiceById(conn, sr.getSalesId());
            if (originalInvoice != null && originalInvoice.getInvoiceDate() != null) {
                LocalDate invoiceDate = originalInvoice.getInvoiceDate().toLocalDate();
                int invoiceYear = invoiceDate.getYear();
                int invoiceMonth = invoiceDate.getMonthValue();
                int endOfFyYear = (invoiceMonth >= 4) ? invoiceYear + 1 : invoiceYear;
                LocalDate limitDate = LocalDate.of(endOfFyYear, 11, 30);
                
                LocalDate returnDate = sr.getReturnDate() != null ? sr.getReturnDate().toLocalDate() : LocalDate.now();
                if (returnDate.isAfter(limitDate)) {
                    throw new IllegalStateException("Statutory time limit exceeded: Cannot issue a GST Credit Note after Nov 30th of the following Financial Year (Limit: " + limitDate + ").");
                }
            }

            SaleFinancialContext saleContext = getSaleFinancialContext(conn, sr.getSalesId());
            if (saleContext == null) {
                throw new SQLException("Original sale not found for return processing.");
            }

            BigDecimal outstandingBeforeReturn = SalePaymentUtil.zero(saleContext.balanceAmount);
            BigDecimal adjustedAgainstReceivable = sr.getNetAmount().min(outstandingBeforeReturn);
            BigDecimal netAvailableForRefund = sr.getNetAmount().subtract(adjustedAgainstReceivable).max(BigDecimal.ZERO);
            
            // Logic Hardening: If immediate refund requested (Cash/UPI), the credit note is automatically 'Adjusted' (Consumed)
            String refundMode = sr.getRefundMode() != null ? sr.getRefundMode() : "CREDIT_NOTE";
            boolean isCreditNote = "CREDIT_NOTE".equalsIgnoreCase(refundMode) || "Credit Note".equalsIgnoreCase(refundMode);
            if (isCreditNote) {
                refundMode = "CREDIT_NOTE";
                sr.setRefundMode("CREDIT_NOTE");
            }
            BigDecimal redeemableAmount = isCreditNote ? netAvailableForRefund : BigDecimal.ZERO;
            BigDecimal actualRefundAmount = isCreditNote ? BigDecimal.ZERO : netAvailableForRefund;
            
            String creditStatus = redeemableAmount.compareTo(BigDecimal.ZERO) > 0 ? "Available" : "Adjusted";
            sr.setRedeemableAmount(redeemableAmount);
            sr.setRefundAmount(actualRefundAmount);
            sr.setCreditStatus(creditStatus);

            // Generate professional sequential return number if it's the default format
            String returnNo = sr.getReturnNo();
            if (returnNo == null || returnNo.trim().isEmpty()) {
                com.saitech.pos.model.CompanySettings settings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
                String prefix = (settings != null && settings.getReturnPrefix() != null && !settings.getReturnPrefix().isBlank()) 
                                ? settings.getReturnPrefix() : "S-RET-";
                returnNo = generateSequentialInvoiceNo(conn, "SALE_RETURN", withTrainingPrefix(prefix));
            }
            sr.setReturnNo(returnNo);

            try (PreparedStatement psReturn = conn.prepareStatement(sqlReturn, Statement.RETURN_GENERATED_KEYS)) {
                psReturn.setString(1, returnNo);
                psReturn.setInt(2, sr.getSalesId());
                psReturn.setTimestamp(3, Timestamp.valueOf(sr.getReturnDate() != null ? sr.getReturnDate() : LocalDateTime.now()));
                psReturn.setBigDecimal(4, sr.getTotalAmount());
                psReturn.setBigDecimal(5, sr.getTaxAmount());
                psReturn.setBigDecimal(6, sr.getCgstAmount());
                psReturn.setBigDecimal(7, sr.getSgstAmount());
                psReturn.setBigDecimal(8, sr.getIgstAmount());
                psReturn.setBigDecimal(9, sr.getNetAmount());
                psReturn.setBigDecimal(10, sr.getRoundOff() != null ? sr.getRoundOff() : BigDecimal.ZERO);
                psReturn.setBigDecimal(11, redeemableAmount);
                psReturn.setString(12, refundMode);
                psReturn.setBigDecimal(13, actualRefundAmount);
                psReturn.setString(14, creditStatus);
                psReturn.setString(15, sr.getReason());
                psReturn.setInt(16, SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1);
                psReturn.setInt(17, TenantContext.getCurrentTenantId());
                psReturn.executeUpdate();

                int returnId = 0;
                try (ResultSet generatedKeys = psReturn.getGeneratedKeys()) {
                    if (generatedKeys.next()) {
                        returnId = generatedKeys.getInt(1);
                    }
                }

                if (returnId == 0) {
                    throw new SQLException("Failed to generate return ID.");
                }

                // Requirement: Regulatory Audit Log for Sales Return / Credit Note
                new AuditDAO().log(conn, "sales_return", returnId, "SAVE", 
                    "Return " + returnNo + " / Credit Note for Sales ID: " + sr.getSalesId());

                try (PreparedStatement psItem = conn.prepareStatement(sqlItem);
                     PreparedStatement psItemStock = conn.prepareStatement(sqlItemStock);
                     PreparedStatement psLedger = conn.prepareStatement(InventoryLedgerDAO.SQL_INSERT)) {

                    int tenantId = TenantContext.getCurrentTenantId();
                    LocalDate inventoryEligibilityDate = LocalDate.now();
                    for (SaleReturnItem item : sr.getItems()) {
                        Integer variantId = item.getVariantId();
                        boolean variantLine = variantId != null && variantId > 0;
                        int batchId = variantLine
                                ? 0
                                : (item.getBatchId() > 0
                                        ? item.getBatchId()
                                        : resolveSaleBatchId(conn, item.getSalesItemId(), tenantId, item.getItemId(), item.getBatchNo()));
                        item.setBatchId(batchId);
                        psItem.setInt(1, returnId);
                        psItem.setInt(2, item.getSalesItemId());
                        psItem.setObject(3, variantLine ? variantId : null);
                        psItem.setInt(4, item.getItemId());
                        psItem.setObject(5, batchId > 0 ? batchId : null);
                        psItem.setString(6, item.getBatchNo());
                        psItem.setInt(7, item.getQuantity());
                        psItem.setInt(8, item.getLooseQuantity());
                        psItem.setInt(9, item.getFreeQuantity());
                        BigDecimal stockMultiplier = PharmacyQuantityUtil.effectiveStockMultiplier(
                                null, item.getUnitRatio(), item.getNetContent(), null);
                        item.setUnitRatio(stockMultiplier);
                        psItem.setBigDecimal(10, stockMultiplier);
                        psItem.setBigDecimal(11, item.getMrp());
                        psItem.setBigDecimal(12, item.getPrice());
                        psItem.setBigDecimal(13, item.getDiscountAmount());
                        psItem.setBigDecimal(14, item.getTaxableValue());
                        psItem.setBigDecimal(15, item.getTaxPercent());
                        psItem.setString(16, GstComplianceUtil.resolveSupplyCategory(item.getGstSupplyCategory()));
                        psItem.setBigDecimal(17, item.getTaxAmount());
                        psItem.setBigDecimal(18, item.getCgstAmount());
                        psItem.setBigDecimal(19, item.getSgstAmount());
                        psItem.setBigDecimal(20, item.getIgstAmount());
                        psItem.setBigDecimal(21, item.getNetAmount());
                        psItem.setBigDecimal(22, item.getCessAmount() != null ? item.getCessAmount() : BigDecimal.ZERO);
                        psItem.setInt(23, tenantId);
                        psItem.executeUpdate();

                        int totalPiecesToRestore = item.getTotalPieces();
                        boolean hasBatchReference = batchId > 0
                                || (item.getBatchNo() != null && !item.getBatchNo().isBlank());
                        boolean restoreToSellableStock = variantLine
                                || (!hasBatchReference && !Capabilities.requiresBatchTracking())
                                || (hasBatchReference && isReturnBatchSellable(conn, batchId, item.getItemId(),
                                item.getBatchNo(), inventoryEligibilityDate, tenantId));
                        if (variantLine) {
                            adjustVariantQuantity(conn, variantId, totalPiecesToRestore, tenantId);
                        } else if (restoreToSellableStock && hasBatchReference) {
                            ensureUpdateSucceeded(adjustBatchQuantity(conn, batchId, item.getItemId(),
                                    item.getBatchNo(), totalPiecesToRestore, tenantId),
                                    "sale return batch stock restoration");
                        }

                        if (restoreToSellableStock) {
                            psItemStock.setInt(1, totalPiecesToRestore);
                            psItemStock.setInt(2, item.getItemId());
                            psItemStock.setInt(3, tenantId);
                            ensureUpdateSucceeded(psItemStock.executeUpdate(), "sale return item stock restoration");

                            if (variantLine) {
                                InventoryLedgerDAO.bindLedgerVariant(psLedger, 1, item.getItemId(), variantId,
                                        "SALE_RETURN", returnNo, totalPiecesToRestore, null);
                            } else {
                                InventoryLedgerDAO.bindLedgerBatch(psLedger, 1, item.getItemId(),
                                        batchId > 0 ? batchId : null, item.getBatchNo(),
                                        "SALE_RETURN", returnNo, totalPiecesToRestore, null);
                            }
                            psLedger.executeUpdate();
                        } else {
                            new AuditDAO().log(conn, "sales_return", returnId, "NON_SELLABLE_STOCK",
                                    "Returned item " + item.getItemName()
                                            + " was financially credited but not restored to sellable stock because the batch is expired or non-sellable.");
                        }
                    }
                }

                // Financial Integrity: Post to Customer Ledger (SSOT)
                if (saleContext.customerId > 0) {
                    com.saitech.pos.model.CustomerLedgerEntry returnEntry = com.saitech.pos.model.CustomerLedgerEntry.builder()
                            .customerId(saleContext.customerId)
                            .transactionDate(sr.getReturnDate() != null ? sr.getReturnDate().toLocalDate() : LocalDate.now())
                            .transactionType("SALE_RETURN")
                            .referenceId(returnId)
                            .referenceNo(returnNo)
                            .debitAmount(BigDecimal.ZERO)
                            .creditAmount(sr.getNetAmount().subtract(sr.getRefundAmount() != null
                                    ? sr.getRefundAmount() : BigDecimal.ZERO).max(BigDecimal.ZERO))
                            .notes("Sales Return / Credit Note recording")
                            .build();
                    customerLedgerDAO.postEntry(conn, returnEntry);
                    
                    // Reduce specific invoice balance for bill-wise tracking
                    if (adjustedAgainstReceivable.compareTo(BigDecimal.ZERO) > 0) {
                        reduceSalesInvoiceBalance(conn, sr.getSalesId(), adjustedAgainstReceivable);
                    }
                    // Balance sync handled automatically by customerLedgerDAO.postEntry() above (SSOT Fix)
                }

                // Reverse loyalty points for the returned amount
                if (saleContext.customerId > 0 && sr.getNetAmount().compareTo(BigDecimal.ZERO) > 0) {
                    reverseLoyaltyPoints(conn, saleContext.customerId, sr.getNetAmount());
                }

                String sqlUpdateInvoice = "UPDATE sales_invoice SET status = ? WHERE id = ? AND tenant_id = ?";
                try (PreparedStatement ps = conn.prepareStatement(sqlUpdateInvoice)) {
                    ps.setString(1, isPartial ? "Partial Return" : "Returned");
                    ps.setInt(2, sr.getSalesId());
                    ps.setInt(3, TenantContext.getCurrentTenantId());
                    ps.executeUpdate();
                }

                GeneralLedgerService.tryPostSaleReturnVoucher(conn, sr, returnId, returnNo);

                // ── Statutory register: post reversal counter-entries for returned items ──
                // Inserts negative-quantity counter rows in H1/narcotics registers.
                // Original entries are preserved (DB rule blocks DELETE).
                sr.setId(returnId);
                ScheduledDrugRegisterService.postReturnReversal(conn, sr, returnId);

                // pg_notify for event-driven dashboard refresh
                try (Statement notifyStmt = conn.createStatement()) {
                    notifyStmt.execute("NOTIFY dashboard_refresh");
                } catch (Exception e) {
                    logger.warn("pg_notify failed: {}", e.getMessage());
                }
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error saving sale return: {}", sr.getReturnNo(), e);
            return false;
        }
    }

    /** Invalidates read caches only after the caller has committed the return transaction. */
    public static void invalidateSaleCachesAfterCommit() {
        com.saitech.pos.util.DashboardCache.invalidate(TenantContext.getCurrentTenantId());
        com.saitech.pos.util.QueryResultCache.getInstance().invalidateTenant(TenantContext.getCurrentTenantId());
    }

    public List<SaleReturnItem> getReturnItems(int returnId) {
        List<SaleReturnItem> items = new ArrayList<>();
        String sql = "SELECT sri.*, i.name as item_name, i.net_content, m.name as manufacturer_name, " +
                "si.expiry_date as sold_expiry_date, iv.variant_name " +
                "FROM sales_return_item sri " +
                "JOIN item i ON sri.item_id = i.id AND i.tenant_id = sri.tenant_id " +
                "LEFT JOIN manufacturer m ON i.manufacturer_id = m.id AND m.tenant_id = sri.tenant_id " +
                "LEFT JOIN sales_item si ON sri.sales_item_id = si.id AND si.tenant_id = sri.tenant_id " +
                "LEFT JOIN item_variant iv ON sri.variant_id = iv.id AND iv.tenant_id = sri.tenant_id " +
                "WHERE sri.return_id = ? AND sri.tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
            PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, returnId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SaleReturnItem item = new SaleReturnItem();
                    item.setId(rs.getInt("id"));
                    item.setReturnId(rs.getInt("return_id"));
                    item.setSalesItemId(rs.getInt("sales_item_id"));
                    item.setItemId(rs.getInt("item_id"));
                    item.setBatchId(JdbcUtil.safeGetInt(rs, "batch_id"));
                    item.setVariantId(JdbcUtil.safeGetInteger(rs, "variant_id"));
                    item.setVariantName(JdbcUtil.safeGetString(rs, "variant_name"));
                    item.setItemName(rs.getString("item_name"));
                    item.setManufacturerName(JdbcUtil.safeGetString(rs, "manufacturer_name"));
                    item.setNetContent(JdbcUtil.safeGetString(rs, "net_content"));
                    item.setBatchNo(rs.getString("batch_no"));
                    item.setExpiryDate(JdbcUtil.safeGetLocalDate(rs, "sold_expiry_date"));
                    item.setQuantity(rs.getInt("quantity"));
                    item.setLooseQuantity(rs.getInt("loose_quantity"));
                    item.setFreeQuantity(rs.getInt("free_quantity"));
                    item.setUnitRatio(JdbcUtil.safeGetBigDecimal(rs, "unit_ratio"));
                    item.setMrp(JdbcUtil.safeGetBigDecimal(rs, "rate"));
                    item.setPrice(JdbcUtil.safeGetBigDecimal(rs, "price"));
                    item.setDiscountAmount(JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    item.setTaxableValue(JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
                    item.setTaxPercent(JdbcUtil.safeGetBigDecimal(rs, "tax_percent"));
                    item.setGstSupplyCategory(GstComplianceUtil.resolveSupplyCategory(JdbcUtil.safeGetString(rs, "gst_supply_category")));
                    item.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                    item.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
                    item.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
                    item.setIgstAmount(JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
                    item.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    items.add(item);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving return items for returnId {}", returnId, e);
        }
        return items;
    }

    public List<SaleReturn> getAllReturns() {
        List<SaleReturn> returns = new ArrayList<>();
        String sql = "SELECT sr.*, si.invoice_no as sales_invoice_no, si.customer_id as customer_id, c.phone as customer_phone, u.username as created_by_username FROM sales_return sr " +
                        "JOIN sales_invoice si ON sr.sales_id = si.id AND si.tenant_id = sr.tenant_id " +
                        "LEFT JOIN customer c ON c.id = si.customer_id AND c.tenant_id = si.tenant_id " +
                        "LEFT JOIN app_user u ON sr.created_by = u.id AND u.tenant_id = sr.tenant_id " +
                "WHERE sr.tenant_id = ? " +
                "ORDER BY sr.return_date DESC";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                SaleReturn r = new SaleReturn();
                r.setId(rs.getInt("id"));
                r.setReturnNo(rs.getString("return_no"));
                r.setSalesId(rs.getInt("sales_id"));
                r.setSalesInvoiceNo(rs.getString("sales_invoice_no"));
                r.setCustomerId(JdbcUtil.safeGetInt(rs, "customer_id"));
                r.setCustomerPhone(JdbcUtil.safeGetString(rs, "customer_phone"));
                r.setReturnDate(JdbcUtil.safeGetLocalDateTime(rs, "return_date"));
                r.setTotalAmount(JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
                r.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                r.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
                r.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
                r.setIgstAmount(JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
                r.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                r.setRoundOff(JdbcUtil.safeGetBigDecimal(rs, "round_off"));
                r.setRedeemableAmount(JdbcUtil.safeGetBigDecimal(rs, "redeemable_amount"));
                r.setRefundMode(JdbcUtil.safeGetString(rs, "refund_mode"));
                r.setCreditStatus(rs.getString("credit_status"));
                r.setReason(rs.getString("reason"));
                r.setCreatedBy(rs.getInt("created_by"));
                returns.add(r);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving all sale returns", e);
        }
        return returns;
    }

    public List<SaleReturn> getReturnsPage(String query, int offset, int limit) {
        List<SaleReturn> returns = new ArrayList<>();
        StringBuilder sql = new StringBuilder(
                "SELECT sr.*, si.invoice_no as sales_invoice_no, si.customer_id as customer_id, c.phone as customer_phone, u.username as created_by_username FROM sales_return sr " +
                        "JOIN sales_invoice si ON sr.sales_id = si.id AND si.tenant_id = sr.tenant_id " +
                        "LEFT JOIN customer c ON c.id = si.customer_id AND c.tenant_id = si.tenant_id " +
                        "LEFT JOIN app_user u ON sr.created_by = u.id AND u.tenant_id = sr.tenant_id " +
                        "WHERE sr.tenant_id = ? ");

        if (query != null && !query.trim().isEmpty()) {
            sql.append("AND (sr.return_no ILIKE ? OR si.invoice_no ILIKE ?) ");
        }

        sql.append("ORDER BY sr.return_date DESC, sr.id DESC LIMIT ? OFFSET ?");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            if (query != null && !query.trim().isEmpty()) {
                String q = "%" + query.trim() + "%";
                ps.setString(idx++, q);
                ps.setString(idx++, q);
            }
            ps.setInt(idx++, limit);
            ps.setInt(idx, Math.max(offset, 0));

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    returns.add(mapResultSetToSaleReturn(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving paginated sale returns", e);
        }
        return returns;
    }

    public int getReturnCount(String query) {
        StringBuilder sql = new StringBuilder(
                "SELECT COUNT(*) FROM sales_return sr " +
                        "JOIN sales_invoice si ON sr.sales_id = si.id AND si.tenant_id = sr.tenant_id " +
                        "WHERE sr.tenant_id = ? ");

        if (query != null && !query.trim().isEmpty()) {
            sql.append("AND (sr.return_no ILIKE ? OR si.invoice_no ILIKE ?) ");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            if (query != null && !query.trim().isEmpty()) {
                String q = "%" + query.trim() + "%";
                ps.setString(idx++, q);
                ps.setString(idx, q);
            }

            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error counting sale returns", e);
        }
        return 0;
    }

    public SaleReturn getCreditNoteByNo(String returnNo) {
        String sql = "SELECT sr.*, si.invoice_no AS sales_invoice_no, si.customer_id AS customer_id, c.phone AS customer_phone, u.username AS created_by_username FROM sales_return sr " +
                "LEFT JOIN sales_invoice si ON sr.sales_id = si.id AND si.tenant_id = sr.tenant_id " +
                "LEFT JOIN customer c ON c.id = si.customer_id AND c.tenant_id = si.tenant_id " +
                "LEFT JOIN app_user u ON sr.created_by = u.id AND u.tenant_id = sr.tenant_id " +
                "WHERE sr.return_no = ? AND sr.credit_status = 'Available' AND sr.redeemable_amount > 0 AND sr.tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, returnNo);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    SaleReturn r = new SaleReturn();
                    r.setId(rs.getInt("id"));
                    r.setReturnNo(rs.getString("return_no"));
                    r.setSalesId(rs.getInt("sales_id"));
                    r.setSalesInvoiceNo(rs.getString("sales_invoice_no"));
                    r.setCustomerId(JdbcUtil.safeGetInt(rs, "customer_id"));
                    r.setCustomerPhone(JdbcUtil.safeGetString(rs, "customer_phone"));
                    r.setReturnDate(JdbcUtil.safeGetLocalDateTime(rs, "return_date"));
                    r.setTotalAmount(JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
                    r.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                    r.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
                    r.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
                    r.setIgstAmount(JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
                    r.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    r.setRoundOff(JdbcUtil.safeGetBigDecimal(rs, "round_off"));
                    r.setRedeemableAmount(JdbcUtil.safeGetBigDecimal(rs, "redeemable_amount"));
                    r.setCreditStatus(rs.getString("credit_status"));
                    r.setCreatedBy(rs.getInt("created_by"));
                    r.setCreatedByUsername(JdbcUtil.safeGetString(rs, "created_by_username"));
                    return r;
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving credit note by number: {}", returnNo, e);
        }
        return null;
    }

    private SaleReturn mapResultSetToSaleReturn(ResultSet rs) throws SQLException {
        SaleReturn r = new SaleReturn();
        r.setId(rs.getInt("id"));
        r.setReturnNo(rs.getString("return_no"));
        r.setSalesId(rs.getInt("sales_id"));
        r.setSalesInvoiceNo(rs.getString("sales_invoice_no"));
        r.setCustomerId(JdbcUtil.safeGetInt(rs, "customer_id"));
        r.setCustomerPhone(JdbcUtil.safeGetString(rs, "customer_phone"));
        r.setReturnDate(JdbcUtil.safeGetLocalDateTime(rs, "return_date"));
        r.setTotalAmount(JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
        r.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
        r.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
        r.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
        r.setIgstAmount(JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
        r.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
        r.setRoundOff(JdbcUtil.safeGetBigDecimal(rs, "round_off"));
        r.setRedeemableAmount(JdbcUtil.safeGetBigDecimal(rs, "redeemable_amount"));
        r.setRefundMode(JdbcUtil.safeGetString(rs, "refund_mode"));
        r.setCreditStatus(rs.getString("credit_status"));
        r.setReason(rs.getString("reason"));
        r.setCreatedBy(rs.getInt("created_by"));
        r.setCreatedByUsername(JdbcUtil.safeGetString(rs, "created_by_username"));
        return r;
    }
    private void validateReturnQuantities(Connection conn, SaleReturn sr) throws SQLException {
        String sql = "SELECT COALESCE(si.quantity, 0) AS quantity, COALESCE(si.loose_quantity, 0) AS loose_quantity, "
                + "COALESCE(si.free_quantity, 0) AS free_quantity, COALESCE(si.unit_ratio, 1) AS unit_ratio, "
                + "i.net_content, u.unit_code "
                + "FROM sales_item si "
                + "JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id "
                + "LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id "
                + "WHERE si.id = ? AND si.sales_id = ? AND si.tenant_id = ? FOR UPDATE OF si";
        String resolveSql = "SELECT id FROM sales_item WHERE sales_id = ? AND item_id = ? "
                + "AND tenant_id = ? AND (? IS NULL OR batch_no = ?) ORDER BY id LIMIT 1 FOR UPDATE";
        try (PreparedStatement itemPs = conn.prepareStatement(sql);
             PreparedStatement resolvePs = conn.prepareStatement(resolveSql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            for (SaleReturnItem item : sr.getItems()) {
                if (item.getSalesItemId() <= 0) {
                    resolvePs.setInt(1, sr.getSalesId());
                    resolvePs.setInt(2, item.getItemId());
                    resolvePs.setInt(3, tenantId);
                    resolvePs.setString(4, item.getBatchNo());
                    resolvePs.setString(5, item.getBatchNo());
                    try (ResultSet resolved = resolvePs.executeQuery()) {
                        if (!resolved.next()) {
                            throw new SQLException("Each sales return line must reference the original sale line.");
                        }
                        item.setSalesItemId(resolved.getInt(1));
                    }
                }
                itemPs.setInt(1, item.getSalesItemId());
                itemPs.setInt(2, sr.getSalesId());
                itemPs.setInt(3, tenantId);
                try (ResultSet rs = itemPs.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("Sales return line does not belong to the selected invoice.");
                    }
                    String netContent = JdbcUtil.safeGetString(rs, "net_content");
                    String unitCode = JdbcUtil.safeGetString(rs, "unit_code");
                    String packingDisplay = com.saitech.pos.model.Item.formatPackingDisplay(netContent, unitCode);
                    BigDecimal ratio = PharmacyQuantityUtil.effectiveStockMultiplier(
                            null, defaultDecimal(rs.getBigDecimal("unit_ratio"), BigDecimal.ONE), packingDisplay, unitCode);
                    item.setUnitRatio(ratio);
                    item.setNetContent(packingDisplay);
                    BigDecimal sold = BigDecimal.valueOf(PharmacyQuantityUtil.computeStockUnits(
                            rs.getInt("quantity"), rs.getInt("free_quantity"), rs.getInt("loose_quantity"),
                            ratio, packingDisplay, unitCode));
                    BigDecimal prior = BigDecimal.valueOf(calculateReturnedStockUnits(conn, item.getSalesItemId(), tenantId));
                    BigDecimal requested = BigDecimal.valueOf(item.getTotalPieces());
                    if (requested.compareTo(BigDecimal.ZERO) <= 0 || requested.compareTo(sold.subtract(prior).max(BigDecimal.ZERO)) > 0) {
                        throw new SQLException("Requested return quantity exceeds the remaining quantity for sales line " + item.getSalesItemId());
                    }
                }
            }
        }
    }

    public int getAlreadyReturnedQuantity(int salesItemId) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return calculateReturnedStockUnits(conn, salesItemId, TenantContext.getCurrentTenantId());
        } catch (SQLException e) {
            logger.error("Error checking returned quantity for sales item: {}", salesItemId, e);
        }
        return 0;
    }

    private int calculateReturnedStockUnits(Connection conn, int salesItemId, int tenantId) throws SQLException {
        String sql = "SELECT COALESCE(sri.quantity, 0) AS quantity, COALESCE(sri.loose_quantity, 0) AS loose_quantity, "
                + "COALESCE(sri.free_quantity, 0) AS free_quantity, COALESCE(sri.unit_ratio, si.unit_ratio, 1) AS unit_ratio, "
                + "i.net_content, u.unit_code "
                + "FROM sales_return_item sri "
                + "JOIN sales_item si ON sri.sales_item_id = si.id AND si.tenant_id = sri.tenant_id "
                + "JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id "
                + "LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id "
                + "WHERE sri.sales_item_id = ? AND sri.tenant_id = ?";
        int total = 0;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, salesItemId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String netContent = JdbcUtil.safeGetString(rs, "net_content");
                    String unitCode = JdbcUtil.safeGetString(rs, "unit_code");
                    total += PharmacyQuantityUtil.computeStockUnits(
                            rs.getInt("quantity"), rs.getInt("free_quantity"), rs.getInt("loose_quantity"),
                            JdbcUtil.safeGetBigDecimal(rs, "unit_ratio"),
                            com.saitech.pos.model.Item.formatPackingDisplay(netContent, unitCode), unitCode);
                }
            }
        }
        return total;
    }

    private int resolveCurrentBatchId(Connection conn, int itemId, String batchNo, int tenantId) throws SQLException {
        if (itemId <= 0 || batchNo == null || batchNo.isBlank()) {
            return 0;
        }
        String sql = "SELECT id FROM item_batch WHERE item_id = ? AND batch_no = ? AND tenant_id = ? " +
                "ORDER BY expiry_date ASC NULLS LAST, created_at ASC NULLS LAST, id ASC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, itemId);
            ps.setString(2, batchNo);
            ps.setInt(3, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt("id");
                }
            }
        }
        return 0;
    }

    static boolean requiresBatchIdentityForReturn(SaleReturnItem item) {
        if (item == null) return true;
        boolean variantLine = item.getVariantId() != null && item.getVariantId() > 0;
        boolean hasBatchReference = item.getBatchId() > 0
                || (item.getBatchNo() != null && !item.getBatchNo().trim().isEmpty());
        return !variantLine && Capabilities.requiresBatchTracking() && !hasBatchReference;
    }

    private boolean isReturnBatchSellable(Connection conn, int batchId, int itemId, String batchNo,
                                          LocalDate returnDate, int tenantId) throws SQLException {
        if (batchId <= 0 && (batchNo == null || batchNo.isBlank())) {
            return true;
        }
        String sql = batchId > 0
                ? "SELECT expiry_date FROM item_batch WHERE id = ? AND tenant_id = ?"
                : "SELECT expiry_date FROM item_batch WHERE item_id = ? AND batch_no = ? AND tenant_id = ? " +
                "ORDER BY expiry_date ASC NULLS LAST, created_at ASC NULLS LAST, id ASC LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            if (batchId > 0) {
                ps.setInt(1, batchId);
                ps.setInt(2, tenantId);
            } else {
                ps.setInt(1, itemId);
                ps.setString(2, batchNo);
                ps.setInt(3, tenantId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return false;
                }
                Date expiryDate = rs.getDate("expiry_date");
                LocalDate effectiveDate = returnDate != null ? returnDate : LocalDate.now();
                return expiryDate == null || !expiryDate.toLocalDate().isBefore(effectiveDate);
            }
        }
    }

    private int resolveSaleBatchId(Connection conn, int salesItemId, int tenantId, int itemId, String batchNo)
            throws SQLException {
        if (salesItemId > 0) {
            String sql = "SELECT batch_id FROM sales_item WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, salesItemId);
                ps.setInt(2, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        int batchId = JdbcUtil.safeGetInt(rs, "batch_id");
                        if (batchId > 0) {
                            return batchId;
                        }
                    }
                }
            }
        }
        return resolveCurrentBatchId(conn, itemId, batchNo, tenantId);
    }

    private int adjustBatchQuantity(Connection conn, int batchId, int itemId, String batchNo,
                                    int quantityChange, int tenantId) throws SQLException {
        if (quantityChange == 0) {
            return 1;
        }
        int absoluteQty = Math.abs(quantityChange);
        boolean deducting = quantityChange < 0;

        String sql;
        if (batchId > 0) {
            sql = deducting
                    ? "UPDATE item_batch SET quantity = quantity - ? WHERE id = ? AND tenant_id = ? AND quantity >= ?"
                    : "UPDATE item_batch SET quantity = quantity + ? WHERE id = ? AND tenant_id = ?";
        } else {
            sql = deducting
                    ? "WITH candidate AS (" +
                        "SELECT id FROM item_batch " +
                        "WHERE item_id = ? AND tenant_id = ? AND (? IS NULL OR batch_no = ?) " +
                        "  AND quantity >= ? AND (expiry_date IS NULL OR expiry_date >= CURRENT_DATE) " +
                        "ORDER BY expiry_date ASC NULLS LAST, created_at ASC NULLS LAST, id ASC " +
                        "FOR UPDATE LIMIT 1" +
                        ") UPDATE item_batch b SET quantity = b.quantity - ? FROM candidate c WHERE b.id = c.id"
                    : "WITH candidate AS (" +
                        "SELECT id FROM item_batch " +
                        "WHERE item_id = ? AND tenant_id = ? AND (? IS NULL OR batch_no = ?) " +
                        "ORDER BY expiry_date ASC NULLS LAST, created_at ASC NULLS LAST, id ASC " +
                        "FOR UPDATE LIMIT 1" +
                        ") UPDATE item_batch b SET quantity = b.quantity + ? FROM candidate c WHERE b.id = c.id";
        }

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            if (batchId > 0) {
                ps.setInt(1, absoluteQty);
                ps.setInt(2, batchId);
                ps.setInt(3, tenantId);
                if (deducting) {
                    ps.setInt(4, absoluteQty);
                }
            } else {
                String normalizedBatch = batchNo != null && !batchNo.isBlank() ? batchNo : null;
                ps.setInt(1, itemId);
                ps.setInt(2, tenantId);
                ps.setString(3, normalizedBatch);
                ps.setString(4, normalizedBatch);
                if (deducting) {
                    ps.setInt(5, absoluteQty);
                    ps.setInt(6, absoluteQty);
                } else {
                    ps.setInt(5, absoluteQty);
                }
            }
            return ps.executeUpdate();
        }
    }

    private void adjustVariantQuantity(Connection conn, int variantId, int quantityChange, int tenantId) throws SQLException {
        if (quantityChange == 0) return;
        int absoluteQty = Math.abs(quantityChange);
        boolean deducting = quantityChange < 0;
        String sql = deducting
                ? "UPDATE item_variant SET current_stock = current_stock - ? WHERE id = ? AND tenant_id = ? AND current_stock >= ?"
                : "UPDATE item_variant SET current_stock = current_stock + ? WHERE id = ? AND tenant_id = ?";
        
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, absoluteQty);
            ps.setInt(2, variantId);
            ps.setInt(3, tenantId);
            if (deducting) {
                ps.setInt(4, absoluteQty);
            }
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to adjust variant stock for variant ID: " + variantId + " due to insufficient or missing record.");
            }
        }
    }

    private void ensureUpdateSucceeded(int updatedRows, String operation) throws SQLException {
        if (updatedRows == 0) {
            throw new SQLException("Unable to complete " + operation + " due to insufficient or missing stock records.");
        }
    }

    private void ensureBatchAdjustmentSucceeded(int[] results, String operation) throws SQLException {
        if (results == null || results.length == 0) return;
        for (int result : results) {
            if (result == 0 || result == Statement.EXECUTE_FAILED) {
                throw new SQLException("Unable to complete " + operation + " due to insufficient or missing stock records.");
            }
        }
    }

    private SaleFinancialContext getSaleFinancialContext(Connection conn, int salesId) throws SQLException {
        String sql = "SELECT customer_id, payment_mode, balance_amount FROM sales_invoice WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, salesId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                int customerId = rs.getInt("customer_id");
                if (rs.wasNull()) {
                    customerId = 0;
                }
                return new SaleFinancialContext(customerId, rs.getString("payment_mode"),
                        JdbcUtil.safeGetBigDecimal(rs, "balance_amount"));
            }
        }
    }

    private void reduceSalesInvoiceBalance(Connection conn, int salesId, BigDecimal adjustmentAmount) throws SQLException {
        if (adjustmentAmount == null || adjustmentAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        String sql = "UPDATE sales_invoice SET balance_amount = GREATEST(balance_amount - ?, 0), " +
                "payment_status = CASE " +
                "WHEN GREATEST(balance_amount - ?, 0) <= 0 THEN 'Paid' " +
                "WHEN paid_amount > 0 THEN 'Partial' " +
                "ELSE 'Pending' END " +
                "WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, adjustmentAmount);
            ps.setBigDecimal(2, adjustmentAmount);
            ps.setInt(3, salesId);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to reduce outstanding balance for sale " + salesId);
            }
        }
    }

    private void reverseLoyaltyPoints(Connection conn, int customerId, BigDecimal amount) throws SQLException {
        com.saitech.pos.model.CompanySettings settings = new com.saitech.pos.dao.CompanySettingsDAO().getSettings();
        if (settings == null || !settings.isLoyaltyEnabled()) {
            return;
        }
        int pointsPer100 = Math.max(settings.getLoyaltyPointsPer100(), 0);
        int points = amount.divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).intValue() * pointsPer100;
        if (points <= 0) {
            return;
        }
        String sql = "UPDATE customer SET loyalty_points = GREATEST(loyalty_points - ?, 0) WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, points);
            ps.setInt(2, customerId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to reverse loyalty points for customer " + customerId);
            }
        }
    }

    private void restoreAppliedCredit(Connection conn, String creditNoteNo, BigDecimal amount) throws SQLException {
        String sql = "UPDATE sales_return SET redeemable_amount = redeemable_amount + ?, credit_status = 'Available' " +
                "WHERE return_no = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, amount);
            ps.setString(2, creditNoteNo);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to restore applied credit note " + creditNoteNo);
            }
        }
    }

    private SaleReturn redeemAppliedCredit(Connection conn, SaleInvoice invoice, int invoiceId, String invoiceNo) throws SQLException {
        String sqlSelect = "SELECT id, redeemable_amount, credit_status, sales_id, return_date, total_amount, tax_amount, " +
                "cgst_amount, sgst_amount, igst_amount, net_amount, reason, created_by " +
                "FROM sales_return WHERE return_no = ? AND tenant_id = ? FOR UPDATE";
        try (PreparedStatement psSelect = conn.prepareStatement(sqlSelect)) {
            psSelect.setString(1, invoice.getAppliedCreditNoteNo());
            psSelect.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = psSelect.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Unable to find credit note " + invoice.getAppliedCreditNoteNo());
                }
                BigDecimal availableAmount = JdbcUtil.safeGetBigDecimal(rs, "redeemable_amount");
                String currentStatus = rs.getString("credit_status");
                if (!"Available".equalsIgnoreCase(currentStatus) || availableAmount.compareTo(invoice.getAppliedCreditAmount()) < 0) {
                    throw new SQLException("Unable to redeem credit note " + invoice.getAppliedCreditNoteNo());
                }

                BigDecimal remainingAmount = availableAmount.subtract(invoice.getAppliedCreditAmount());
                markOriginalCreditRedeemed(conn, invoice.getAppliedCreditNoteNo());
                if (remainingAmount.compareTo(BigDecimal.ZERO) <= 0) {
                    invoice.setReissuedCreditNoteNo(null);
                    invoice.setReissuedCreditAmount(BigDecimal.ZERO);
                    return null;
                }
                SaleReturn carryForwardNote = createCarryForwardCreditNote(conn, invoiceId, invoiceNo,
                        invoice.getAppliedCreditNoteNo(), remainingAmount);
                invoice.setReissuedCreditNoteNo(carryForwardNote.getReturnNo());
                invoice.setReissuedCreditAmount(remainingAmount);
                return carryForwardNote;
            }
        }
    }

    private void markOriginalCreditRedeemed(Connection conn, String creditNoteNo) throws SQLException {
        String sql = "UPDATE sales_return SET redeemable_amount = 0, credit_status = 'Redeemed' " +
                "WHERE return_no = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, creditNoteNo);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to finalize redeemed credit note " + creditNoteNo);
            }
        }
    }

    private SaleReturn createCarryForwardCreditNote(Connection conn, int salesInvoiceId, String salesInvoiceNo,
                                                    String originalCreditNoteNo, BigDecimal remainingAmount) throws SQLException {
        String returnNo = generateSequentialInvoiceNo(conn, "SALE_CREDIT_NOTE", withTrainingPrefix("S-CN-"));
        String reason = "Carry-forward balance reissued from credit note " + originalCreditNoteNo +
                " after redemption on invoice " + salesInvoiceNo;
        String sql = "INSERT INTO sales_return (return_no, sales_id, return_date, total_amount, tax_amount, " +
                "cgst_amount, sgst_amount, igst_amount, net_amount, round_off, redeemable_amount, refund_mode, refund_amount, credit_status, reason, created_by, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'Available', ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            LocalDateTime now = LocalDateTime.now();
            ps.setString(1, returnNo);
            ps.setInt(2, salesInvoiceId);
            ps.setTimestamp(3, Timestamp.valueOf(now));
            ps.setBigDecimal(4, remainingAmount);
            ps.setBigDecimal(5, BigDecimal.ZERO); // tax_amount
            ps.setBigDecimal(6, BigDecimal.ZERO); // cgst_amount
            ps.setBigDecimal(7, BigDecimal.ZERO); // sgst_amount
            ps.setBigDecimal(8, BigDecimal.ZERO); // igst_amount
            ps.setBigDecimal(9, remainingAmount); // net_amount
            ps.setBigDecimal(10, BigDecimal.ZERO); // round_off
            ps.setBigDecimal(11, remainingAmount); // redeemable_amount
            ps.setString(12, "CREDIT_NOTE"); // refund_mode
            ps.setBigDecimal(13, BigDecimal.ZERO); // refund_amount
            ps.setString(14, reason);
            ps.setInt(15, SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1);
            ps.setInt(16, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to create carry-forward credit note for " + originalCreditNoteNo);
            }
            SaleReturn carryForward = new SaleReturn();
            carryForward.setReturnNo(returnNo);
            carryForward.setSalesId(salesInvoiceId);
            carryForward.setSalesInvoiceNo(salesInvoiceNo);
            carryForward.setReturnDate(now);
            carryForward.setTotalAmount(remainingAmount);
            carryForward.setTaxAmount(BigDecimal.ZERO);
            carryForward.setCgstAmount(BigDecimal.ZERO);
            carryForward.setSgstAmount(BigDecimal.ZERO);
            carryForward.setNetAmount(remainingAmount);
            carryForward.setRedeemableAmount(remainingAmount);
            carryForward.setCreditStatus("Available");
            carryForward.setReason(reason);
            return carryForward;
        }
    }

    private void updateReissuedCreditTracking(Connection conn, int invoiceId, SaleReturn carryForwardNote) throws SQLException {
        String sql = "UPDATE sales_invoice SET reissued_credit_note_no = ?, reissued_credit_amount = ? " +
                "WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, carryForwardNote.getReturnNo());
            ps.setBigDecimal(2, carryForwardNote.getRedeemableAmount());
            ps.setInt(3, invoiceId);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to link carry-forward credit note to invoice " + invoiceId);
            }
        }
    }

    private void voidReissuedCredit(Connection conn, int invoiceId, String creditNoteNo, BigDecimal expectedAmount) throws SQLException {
        String sqlSelect = "SELECT redeemable_amount, credit_status FROM sales_return WHERE return_no = ? AND tenant_id = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sqlSelect)) {
            ps.setString(1, creditNoteNo);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Carry-forward credit note " + creditNoteNo + " was not found.");
                }
                BigDecimal currentAmount = JdbcUtil.safeGetBigDecimal(rs, "redeemable_amount");
                String currentStatus = rs.getString("credit_status");
                if (!"Available".equalsIgnoreCase(currentStatus) || currentAmount.compareTo(expectedAmount) != 0) {
                    throw new SQLException("Invoice " + invoiceId + " cannot be cancelled because carry-forward credit note " +
                            creditNoteNo + " has already been used or modified.");
                }
            }
        }

        String sqlVoid = "UPDATE sales_return SET redeemable_amount = 0, credit_status = 'Voided' WHERE return_no = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sqlVoid)) {
            ps.setString(1, creditNoteNo);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to void carry-forward credit note " + creditNoteNo);
            }
        }
    }

    private void voidControlledDispensingRecords(Connection conn, int invoiceId, String reason) throws SQLException {
        voidControlledRegister(conn,
                "UPDATE narcotics_register SET record_status = 'Voided', voided_at = CURRENT_TIMESTAMP, " +
                        "void_reason = ? WHERE sale_invoice_id = ? AND tenant_id = ? AND record_status = 'Active'",
                invoiceId, reason);
        voidControlledRegister(conn,
                "UPDATE h1_dispensing_register SET record_status = 'Voided', voided_at = CURRENT_TIMESTAMP, " +
                        "void_reason = ? WHERE sale_invoice_id = ? AND tenant_id = ? AND record_status = 'Active'",
                invoiceId, reason);
    }

    private void voidControlledRegister(Connection conn, String sql, int invoiceId, String reason) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, reason);
            ps.setInt(2, invoiceId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        }
    }

    private static BigDecimal defaultDecimal(BigDecimal value, BigDecimal fallback) {
        return value != null ? value : fallback;
    }

    private static class SaleFinancialContext {
        final int customerId;
        final String paymentMode;
        final BigDecimal balanceAmount;
        SaleFinancialContext(int customerId, String paymentMode, BigDecimal balanceAmount) {
            this.customerId = customerId;
            this.paymentMode = paymentMode;
            this.balanceAmount = balanceAmount;
        }
    }
    private static class DoctorComplianceInfo {
        final String name;
        final String registrationNo;
        final String address;
        DoctorComplianceInfo(String name, String registrationNo, String address) {
            this.name = name;
            this.registrationNo = registrationNo;
            this.address = address;
        }
    }
    public List<SaleInvoice> getRecentB2BInvoices(int limit) {
        List<SaleInvoice> invoices = new ArrayList<>();
        String sql = "SELECT s.*, c.name as customer_name, c.phone as customer_phone, " +
                "c.address as customer_address, c.gst_no as customer_gstin, u.username as created_by_username FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id " +
                "LEFT JOIN app_user u ON s.created_by = u.id AND u.tenant_id = s.tenant_id " +
                "WHERE c.gst_no IS NOT NULL AND c.gst_no != '' AND s.tenant_id = ? " +
                "ORDER BY s.invoice_date DESC LIMIT ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    invoices.add(mapResultSetToSaleInvoice(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving recent B2B invoices", e);
        }
        return invoices;
    }

    public void updateIrnStatus(int invoiceId, String status, String errorMsg) {
        String sql = "UPDATE sales_invoice SET irn_status = ?, irn_error_msg = ?, last_retry_at = CURRENT_TIMESTAMP " +
                     "WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setString(2, errorMsg);
            ps.setInt(3, invoiceId);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error updating IRN status for invoice {}", invoiceId, e);
        }
    }

    /**
     * Retrieves hourly billing summary (00:00 to 23:00) for a given number of days.
     * days = 0 means today only, days = 7 means last 7 days, days = 30 means last 30 days.
     * Returns a linked map with key as formatted hour string (e.g. "09:00", "10:00") and value as total net amount.
     */
    public Map<String, BigDecimal> getHourlySalesVelocity(int days) {
        Map<String, BigDecimal> hourlyMap = new java.util.LinkedHashMap<>();
        // Pre-fill common retail hours 08:00 - 22:00 for smooth visualization
        for (int h = 8; h <= 22; h++) {
            hourlyMap.put(String.format("%02d:00", h), BigDecimal.ZERO);
        }

        String sql;
        if (days <= 0) {
            sql = "SELECT EXTRACT(HOUR FROM invoice_date)::int AS hr, COALESCE(SUM(net_amount), 0) AS total " +
                  "FROM sales_invoice " +
                  "WHERE tenant_id = ? AND DATE(invoice_date) = CURRENT_DATE AND (status IS NULL OR status != 'CANCELLED') " +
                  "GROUP BY hr ORDER BY hr";
        } else {
            sql = "SELECT EXTRACT(HOUR FROM invoice_date)::int AS hr, COALESCE(SUM(net_amount), 0) AS total " +
                  "FROM sales_invoice " +
                  "WHERE tenant_id = ? AND invoice_date >= CURRENT_DATE - (? * INTERVAL '1 day') AND (status IS NULL OR status != 'CANCELLED') " +
                  "GROUP BY hr ORDER BY hr";
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            if (days > 0) {
                ps.setInt(2, days);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int hr = rs.getInt("hr");
                    BigDecimal total = JdbcUtil.safeGetBigDecimal(rs, "total");
                    hourlyMap.put(String.format("%02d:00", hr), total != null ? total : BigDecimal.ZERO);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving hourly sales velocity for days: {}", days, e);
        }
        return hourlyMap;
    }
}
