package com.saitech.pos.dao;

import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.PharmacyQuantityUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.service.GstComplianceService;
import com.saitech.pos.service.GeneralLedgerService;
import com.saitech.pos.model.CompanySettings;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Date;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PurchaseDAO {
    private static final Logger logger = LoggerFactory.getLogger(PurchaseDAO.class);
    private AuditDAO auditDAO = new AuditDAO();
    private VendorDAO vendorDAO = new VendorDAO();
    private ShortageDAO shortageDAO = new ShortageDAO();
    private AdvanceOrderDAO advanceOrderDAO = new AdvanceOrderDAO();
    private GstFilingPeriodDAO filingPeriodDAO = new GstFilingPeriodDAO();
    private DayClosureDAO dayClosureDAO = new DayClosureDAO();
    private YearEndDAO yearEndDAO = new YearEndDAO();
    private GstComplianceService gstComplianceService = new GstComplianceService();
    private CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();
    private VendorLedgerDAO vendorLedgerDAO = new VendorLedgerDAO();

    public int savePurchase(PurchaseInvoice invoice) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
                conn.setAutoCommit(false);
                int invoiceId = savePurchase(conn, invoice);
                if (invoiceId > 0) {
                    conn.commit();
                    
                    // pg_notify for event-driven dashboard refresh
                    try (Statement notifyStmt = conn.createStatement()) {
                        notifyStmt.execute("NOTIFY dashboard_refresh");
                    } catch (Exception e) {
                        logger.warn("pg_notify failed: {}", e.getMessage());
                    }

                    // H1 Fix: Invalidate dashboard cache so next load reflects this purchase immediately.
                    com.saitech.pos.util.DashboardCache.invalidate(TenantContext.getCurrentTenantId());
                    com.saitech.pos.util.QueryResultCache.getInstance().invalidateTenant(TenantContext.getCurrentTenantId());
                    ItemDAO.invalidateItemCaches();
                    return invoiceId;
                } else {
                    conn.rollback();
                    return 0;
                }
            } catch (Throwable t) {
                logger.error("Critical error saving purchase invoice", t);
                try {
                    conn.rollback();
                } catch (SQLException ex) {
                    logger.error("Rollback failed", ex);
                }
                return 0;
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException ex) {
                    logger.error("Failed to restore auto-commit", ex);
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to obtain database connection for purchase", e);
            return 0;
        }
    }

    public int savePurchase(Connection conn, PurchaseInvoice invoice) throws SQLException {
        if (invoice == null || invoice.getItems() == null || invoice.getItems().isEmpty()) {
            logger.warn("Validation failed: Purchase invoice must contain at least one item.");
            return 0;
        }
        if (invoice.getInvoiceDate() == null) {
            logger.warn("Validation failed: Purchase invoice date is required.");
            return 0;
        }
        if (filingPeriodDAO.isPeriodLocked(conn, invoice.getInvoiceDate())) {
            throw new IllegalStateException("GST Period is locked. No new purchases allowed for this date.");
        }
        if (dayClosureDAO.isDateClosed(conn, invoice.getInvoiceDate())) {
            throw new IllegalStateException("The selected date is already closed for day closure. No new purchases allowed.");
        }
        if (yearEndDAO.isYearClosed(conn, invoice.getInvoiceDate())) {
            throw new IllegalStateException("The financial year for this date is already closed. No new purchases allowed.");
        }


        BigDecimal calculatedLinesNet = invoice.getItems().stream()
                .map(i -> i.getNetAmount() != null ? i.getNetAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal otherCharges = invoice.getOtherCharges() != null ? invoice.getOtherCharges() : BigDecimal.ZERO;
        BigDecimal unroundedTotal = calculatedLinesNet.add(otherCharges);
        BigDecimal headerNet = unroundedTotal.setScale(0, RoundingMode.HALF_UP);
        BigDecimal roundOff = headerNet.subtract(unroundedTotal);
        
        invoice.setNetAmount(headerNet);
        invoice.setRoundOff(roundOff);

        normalizePaymentFields(invoice);
        applyComplianceDefaults(invoice);
        int invoiceId = 0;
        boolean batchTrackingRequired = Capabilities.requiresBatchTracking();
        boolean expiryTrackingRequired = Capabilities.requiresExpiryTracking();

        try {
            // Insert Purchase Invoice
            String sqlInvoice = "INSERT INTO purchase_invoice (invoice_no, vendor_invoice_no, vendor_id, invoice_date, place_of_supply_state_code, is_reverse_charge, filing_period, itc_eligibility, total_amount, " +
                    "tax_amount, cgst_amount, sgst_amount, igst_amount, discount_percent, discount_amount, other_charges, other_charges_reason, net_amount, round_off, payment_mode, payment_status, paid_amount, balance_amount, notes, created_by, tenant_id, " +
                    "vendor_gstin_at_entry, vendor_type_at_entry, gst_applicable, rcm_applicable, rcm_tax_payable, itc_eligible, itc_blocked_reason, purchase_category, purchase_order_ref) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            String invNo = invoice.getInvoiceNo();
            if (invNo == null || invNo.trim().isEmpty() || invNo.startsWith("PO-")) {
                com.saitech.pos.model.CompanySettings settings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
                String prefix = (settings != null && settings.getPurchasePrefix() != null && !settings.getPurchasePrefix().isBlank()) 
                                ? settings.getPurchasePrefix() : "PUR-";
                invNo = generateSequentialInvoiceNo(conn, "PURCHASE", withTrainingPrefix(prefix));
            }
            invoice.setInvoiceNo(invNo);

            // H2 Fix: Enforce Composition Scheme ITC blocking
            com.saitech.pos.model.CompanySettings settings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            if (settings != null && settings.isCompositionScheme()) {
                invoice.setItcEligible(false);
                invoice.setItcBlockedReason("Composition Scheme");
                for (PurchaseItem item : invoice.getItems()) {
                    item.setItcEligibility("INELIGIBLE");
                    item.setBlockedReason("Composition Scheme");
                }
            }

            try (PreparedStatement psInvoice = conn.prepareStatement(sqlInvoice, PreparedStatement.RETURN_GENERATED_KEYS)) {
                psInvoice.setString(1, invNo);
                psInvoice.setString(2, invoice.getVendorInvoiceNo());
                psInvoice.setObject(3, invoice.getVendorId() > 0 ? invoice.getVendorId() : null);
                psInvoice.setDate(4, Date.valueOf(invoice.getInvoiceDate()));
                psInvoice.setString(5, invoice.getPlaceOfSupplyStateCode());
                psInvoice.setBoolean(6, invoice.isReverseCharge());
                psInvoice.setString(7, invoice.getFilingPeriod());
                psInvoice.setString(8, invoice.getItcEligibility() != null ? invoice.getItcEligibility() : "ELIGIBLE");
                psInvoice.setBigDecimal(9, invoice.getTotalAmount());
                psInvoice.setBigDecimal(10, invoice.getTaxAmount());
                psInvoice.setBigDecimal(11, invoice.getCgstAmount() != null ? invoice.getCgstAmount() : BigDecimal.ZERO);
                psInvoice.setBigDecimal(12, invoice.getSgstAmount() != null ? invoice.getSgstAmount() : BigDecimal.ZERO);
                psInvoice.setBigDecimal(13, invoice.getIgstAmount() != null ? invoice.getIgstAmount() : BigDecimal.ZERO);
                psInvoice.setBigDecimal(14, invoice.getDiscountPercent() != null ? invoice.getDiscountPercent() : BigDecimal.ZERO);
                psInvoice.setBigDecimal(15, invoice.getDiscountAmount() != null ? invoice.getDiscountAmount() : BigDecimal.ZERO);
                psInvoice.setBigDecimal(16, invoice.getOtherCharges() != null ? invoice.getOtherCharges() : BigDecimal.ZERO);
                psInvoice.setString(17, invoice.getOtherChargesReason());
                psInvoice.setBigDecimal(18, invoice.getNetAmount());
                psInvoice.setBigDecimal(19, invoice.getRoundOff() != null ? invoice.getRoundOff() : BigDecimal.ZERO);
                psInvoice.setString(20, invoice.getPaymentMode());
                psInvoice.setString(21, invoice.getPaymentStatus());
                psInvoice.setBigDecimal(22, invoice.getPaidAmount() != null ? invoice.getPaidAmount() : BigDecimal.ZERO);
                psInvoice.setBigDecimal(23, invoice.getBalanceAmount() != null ? invoice.getBalanceAmount() : BigDecimal.ZERO);
                psInvoice.setString(24, invoice.getNotes());
                psInvoice.setInt(25, SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1);
                psInvoice.setInt(26, TenantContext.getCurrentTenantId());
                // New compliance fields
                psInvoice.setString(27, invoice.getVendorGstinAtEntry());
                psInvoice.setString(28, invoice.getVendorTypeAtEntry());
                psInvoice.setBoolean(29, invoice.isGstApplicable());
                psInvoice.setBoolean(30, invoice.isRcmApplicable());
                psInvoice.setBigDecimal(31, invoice.getRcmTaxPayable() != null ? invoice.getRcmTaxPayable() : BigDecimal.ZERO);
                psInvoice.setBoolean(32, invoice.isItcEligible());
                psInvoice.setString(33, invoice.getItcBlockedReason());
                psInvoice.setString(34, invoice.getPurchaseCategory());
                psInvoice.setString(35, invoice.getPurchaseOrderRef());
                psInvoice.executeUpdate();

                try (ResultSet rs = psInvoice.getGeneratedKeys()) {
                    if (rs.next()) {
                        invoiceId = rs.getInt(1);
                    }
                }
            }

            // Insert Purchase Items mapping
            String sqlItem = "INSERT INTO purchase_item (purchase_id, item_id, batch_id, variant_id, item_name, batch_no, hsn_code, expiry_date, quantity, " +
                    "loose_quantity, free_quantity, unit_ratio, rate, purchase_rate, mrp, tax_percent, cgst_amount, sgst_amount, igst_amount, is_interstate, itc_eligibility, blocked_reason, tax_amount, net_amount, discount_percent, discount_amount, scheme_discount_percent, cess_amount, tenant_id, landed_cost, pack_size, purchase_pack_price, unit_purchase_price, net_quantity_units) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            // Update item master stock total (Weighted Average Costing with zero-rate adoption)
            // Preserve existing retail/wholesale prices unless explicit >0 rates are supplied on purchase.
            String sqlUpdateMasterStock = "UPDATE item SET " +
                    "purchase_rate = CASE WHEN COALESCE(purchase_rate, 0) = 0 THEN ? WHEN current_stock + ? > 0 THEN ((current_stock * purchase_rate) + (? * ?)) / (current_stock + ?) ELSE ? END, " +
                    "current_stock = current_stock + ?, " +
                    "mrp = CASE WHEN ? > 0 THEN ? ELSE mrp END, " +
                    "selling_rate = CASE WHEN ? > 0 THEN ? ELSE selling_rate END, " +
                    "wholesale_rate = CASE WHEN ? > 0 THEN ? ELSE wholesale_rate END, " +
                    "pack_size = ?, ratio = ? WHERE id = ? AND tenant_id = ?";
            GstItcLedgerDAO gstItcLedgerDAO = new GstItcLedgerDAO();
            try (PreparedStatement psItem = conn.prepareStatement(sqlItem, Statement.RETURN_GENERATED_KEYS);
                 PreparedStatement psUpdateMaster = conn.prepareStatement(sqlUpdateMasterStock);
                 PreparedStatement psLedger = conn.prepareStatement(InventoryLedgerDAO.SQL_INSERT)) {
                int tenantId = TenantContext.getCurrentTenantId();
                Integer vendorId = invoice.getVendorId() > 0 ? invoice.getVendorId() : null;

                for (PurchaseItem item : invoice.getItems()) {
                    if (item.getItemId() <= 0
                            || (item.getQuantity() <= 0 && item.getLooseQuantity() <= 0)
                            || item.getFreeQuantity() < 0
                            || zero(item.getPurchaseRate()).compareTo(BigDecimal.ZERO) <= 0
                            || zero(item.getMrp()).compareTo(BigDecimal.ZERO) < 0
                            || zero(item.getDiscountPercent()).compareTo(BigDecimal.ZERO) < 0
                            || zero(item.getDiscountPercent()).compareTo(new BigDecimal("100")) > 0
                            || zero(item.getTaxPercent()).compareTo(BigDecimal.ZERO) < 0) {
                        logger.warn("Validation failed: invalid purchase item payload for invoice {}", invoice.getInvoiceNo());
                        return 0;
                    }
                    if (batchTrackingRequired && (item.getBatchNo() == null || item.getBatchNo().trim().isEmpty())) {
                        logger.warn("Validation failed: batch number required for item {}", item.getItemId());
                        return 0;
                    }
                    if (expiryTrackingRequired && item.getExpiryDate() == null) {
                        logger.warn("Validation failed: expiry date required for item {}", item.getItemId());
                        return 0;
                    }
                    item.setBatchNo(resolveEffectiveBatchNo(item));
                    BigDecimal packSize = PharmacyQuantityUtil.effectiveStockMultiplier(
                            item.getPackSize(), item.getUnitRatio(), item.getNetContent(), null);
                    item.setPackSize(packSize);
                    item.setUnitRatio(packSize);
                    BigDecimal requestedNetQuantity = item.getNetQuantityUnits();
                    int totalStockPieces = requestedNetQuantity != null && requestedNetQuantity.compareTo(BigDecimal.ZERO) > 0
                            ? requestedNetQuantity.setScale(0, java.math.RoundingMode.HALF_UP).intValue()
                            : item.getTotalPieces();
                    if (totalStockPieces <= 0) {
                        throw new SQLException("Purchase quantity must result in positive stock for item " + item.getItemName());
                    }
                    BigDecimal batchRate = effectiveBatchRate(item);
                    int batchId = upsertItemBatch(conn, item, vendorId, tenantId, totalStockPieces, batchRate);
                    item.setBatchId(batchId);
                    item.setVendorId(vendorId != null ? vendorId : 0);

                    BigDecimal purchasePackPrice = zero(item.getPurchaseRate());
                    BigDecimal unitPurchasePrice = packSize.compareTo(BigDecimal.ZERO) > 0 ? purchasePackPrice.divide(packSize, 4, java.math.RoundingMode.HALF_UP) : purchasePackPrice;
                    BigDecimal netQuantityUnits = requestedNetQuantity != null && requestedNetQuantity.compareTo(BigDecimal.ZERO) > 0
                            ? requestedNetQuantity : new BigDecimal(totalStockPieces);

                    psItem.setInt(1, invoiceId);
                    psItem.setInt(2, item.getItemId());
                    psItem.setObject(3, batchId > 0 ? batchId : null);
                    psItem.setObject(4, item.getVariantId() != null && item.getVariantId() > 0 ? item.getVariantId() : null);
                    psItem.setString(5, item.getItemName());
                    psItem.setString(6, item.getBatchNo());
                    psItem.setString(7, item.getHsnCode());
                    psItem.setDate(8, item.getExpiryDate() != null ? Date.valueOf(item.getExpiryDate()) : null);
                    psItem.setInt(9, item.getQuantity());
                    psItem.setInt(10, item.getLooseQuantity());
                    psItem.setInt(11, item.getFreeQuantity());
                    psItem.setBigDecimal(12, item.getUnitRatio() != null ? item.getUnitRatio() : BigDecimal.ONE);
                    BigDecimal ptrValue = (item.getPtr() != null && item.getPtr().compareTo(BigDecimal.ZERO) > 0) ? item.getPtr() : item.getPurchaseRate();
                    psItem.setBigDecimal(13, zero(ptrValue));
                    psItem.setBigDecimal(14, zero(item.getPurchaseRate()));
                    psItem.setBigDecimal(15, zero(item.getMrp()));
                    psItem.setBigDecimal(16, zero(item.getTaxPercent()));
                    psItem.setBigDecimal(17, zero(item.getCgstAmount()));
                    psItem.setBigDecimal(18, zero(item.getSgstAmount()));
                    psItem.setBigDecimal(19, zero(item.getIgstAmount()));
                    psItem.setBoolean(20, item.isInterstate());
                    psItem.setString(21, item.getItcEligibility() != null ? item.getItcEligibility() : "ELIGIBLE");
                    psItem.setString(22, item.getBlockedReason());
                    psItem.setBigDecimal(23, zero(item.getTaxAmount()));
                    psItem.setBigDecimal(24, zero(item.getNetAmount()));
                    psItem.setBigDecimal(25, zero(item.getDiscountPercent()));
                    psItem.setBigDecimal(26, zero(item.getDiscountAmount()));
                    psItem.setBigDecimal(27, zero(item.getSchemeDiscountPercent()));
                    psItem.setBigDecimal(28, zero(item.getCessAmount()));
                    psItem.setInt(29, tenantId);
                    psItem.setBigDecimal(30, zero(item.getLandedCost()));
                    psItem.setBigDecimal(31, packSize);
                    psItem.setBigDecimal(32, purchasePackPrice);
                    psItem.setBigDecimal(33, unitPurchasePrice);
                    psItem.setBigDecimal(34, netQuantityUnits);
                    psItem.executeUpdate();

                    int purchaseItemId = 0;
                    try (ResultSet generatedKeys = psItem.getGeneratedKeys()) {
                        if (generatedKeys.next()) {
                            purchaseItemId = generatedKeys.getInt(1);
                        }
                    }
                    item.setId(purchaseItemId);

                    // Record entry into canonical GST ITC Ledger
                    com.saitech.pos.model.GstItcLedger itcEntry = new com.saitech.pos.model.GstItcLedger();
                    itcEntry.setTenantId(tenantId);
                    itcEntry.setPurchaseInvoiceId(invoiceId);
                    itcEntry.setPurchaseItemId(purchaseItemId);
                    String taxPeriod = invoice.getInvoiceDate() != null ? invoice.getInvoiceDate().toString().substring(0, 7) : "";
                    itcEntry.setTaxPeriod(taxPeriod);
                    itcEntry.setItcEligibility(item.getItcEligibility() != null ? item.getItcEligibility() : "ELIGIBLE");
                    itcEntry.setTaxableValue(zero(item.getNetAmount()).subtract(zero(item.getTaxAmount())).subtract(zero(item.getCessAmount())));
                    itcEntry.setCgstAmount(zero(item.getCgstAmount()));
                    itcEntry.setSgstAmount(zero(item.getSgstAmount()));
                    itcEntry.setIgstAmount(zero(item.getIgstAmount()));
                    itcEntry.setCessAmount(zero(item.getCessAmount()));
                    itcEntry.setTaxAmount(zero(item.getTaxAmount()));
                    itcEntry.setSourceType("BOOKS");
                    gstItcLedgerDAO.recordItcEntry(conn, itcEntry);

                    if (item.getVariantId() != null && item.getVariantId() > 0) {
                        adjustVariantQuantity(conn, item.getVariantId(), totalStockPieces, tenantId);
                        updateVariantRates(conn, item.getVariantId(), totalStockPieces, batchRate,
                                zero(item.getMrp()), item.getSellingRate(), item.getWholesaleRate(), tenantId);
                    }

                    BigDecimal lineMrp = zero(item.getMrp());
                    BigDecimal lineSelling = zero(item.getSellingRate());
                    BigDecimal lineWholesale = zero(item.getWholesaleRate());
                    psUpdateMaster.setBigDecimal(1, batchRate);
                    psUpdateMaster.setInt(2, totalStockPieces);
                    psUpdateMaster.setInt(3, totalStockPieces);
                    psUpdateMaster.setBigDecimal(4, batchRate);
                    psUpdateMaster.setInt(5, totalStockPieces);
                    psUpdateMaster.setBigDecimal(6, batchRate);
                    psUpdateMaster.setInt(7, totalStockPieces);
                    psUpdateMaster.setBigDecimal(8, lineMrp);
                    psUpdateMaster.setBigDecimal(9, lineMrp);
                    psUpdateMaster.setBigDecimal(10, lineSelling);
                    psUpdateMaster.setBigDecimal(11, lineSelling);
                    psUpdateMaster.setBigDecimal(12, lineWholesale);
                    psUpdateMaster.setBigDecimal(13, lineWholesale);
                    psUpdateMaster.setBigDecimal(14, packSize);
                    psUpdateMaster.setBigDecimal(15, packSize);
                    psUpdateMaster.setInt(16, item.getItemId());
                    psUpdateMaster.setInt(17, tenantId);
                    ensureUpdateSucceeded(psUpdateMaster.executeUpdate(), "purchase item stock update");

                    InventoryLedgerDAO.bindLedgerBatch(psLedger, 1, item.getItemId(), batchId,
                            item.getVariantId() != null && item.getVariantId() > 0 ? item.getVariantId() : null,
                            item.getBatchNo(), "PURCHASE", invoice.getInvoiceNo(), totalStockPieces, unitPurchasePrice);
                    psLedger.executeUpdate();
                }
            }

            com.saitech.pos.model.VendorLedgerEntry ledgerEntry = new com.saitech.pos.model.VendorLedgerEntry();
            ledgerEntry.setTenantId(TenantContext.getCurrentTenantId());
            ledgerEntry.setVendorId(invoice.getVendorId());
            ledgerEntry.setTransactionDate(invoice.getInvoiceDate());
            ledgerEntry.setTransactionType("PURCHASE");
            ledgerEntry.setReferenceId(invoiceId);
            ledgerEntry.setReferenceNo(invoice.getInvoiceNo());
            ledgerEntry.setDebitAmount(BigDecimal.ZERO);
            ledgerEntry.setCreditAmount(invoice.getNetAmount() != null ? invoice.getNetAmount() : BigDecimal.ZERO);
            ledgerEntry.setRunningBalance(BigDecimal.ZERO);
            ledgerEntry.setNotes("Purchase Invoice recording");
            ledgerEntry.setCreatedAt(java.time.LocalDateTime.now());
            ledgerEntry.setCreatedBy(invoice.getCreatedBy() > 0 ? invoice.getCreatedBy() : (SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null));
            
            if (!vendorLedgerDAO.postEntry(conn, ledgerEntry)) {
                throw new SQLException("Failed to post purchase to vendor ledger");
            }

            // 2. Handle immediate payment if applicable (Cash purchase)
            if (invoice.getPaidAmount() != null && invoice.getPaidAmount().compareTo(BigDecimal.ZERO) > 0) {
                com.saitech.pos.model.VendorLedgerEntry paymentEntry = new com.saitech.pos.model.VendorLedgerEntry();
                paymentEntry.setTenantId(TenantContext.getCurrentTenantId());
                paymentEntry.setVendorId(invoice.getVendorId());
                paymentEntry.setTransactionDate(invoice.getInvoiceDate());
                paymentEntry.setTransactionType("PAYMENT");
                paymentEntry.setReferenceId(invoiceId);
                paymentEntry.setReferenceNo(invoice.getInvoiceNo());
                paymentEntry.setDebitAmount(invoice.getPaidAmount());
                paymentEntry.setCreditAmount(BigDecimal.ZERO);
                paymentEntry.setRunningBalance(BigDecimal.ZERO);
                paymentEntry.setNotes("Auto-payment for purchase invoice");
                paymentEntry.setCreatedAt(java.time.LocalDateTime.now());
                paymentEntry.setCreatedBy(invoice.getCreatedBy() > 0 ? invoice.getCreatedBy() : (SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null));
                vendorLedgerDAO.postEntry(conn, paymentEntry);
            }

            List<ShortageDAO.FulfillmentAllocation> allocations = List.of();
            if (invoice.getVendorId() > 0) {
                if (!vendorDAO.syncOutstandingBalance(conn, invoice.getVendorId())) {
                    throw new SQLException("Unable to sync vendor outstanding balance for vendor " + invoice.getVendorId());
                }
                allocations = shortageDAO.fulfillShortagesFromPurchase(conn, invoice.getVendorId(), invoiceId,
                        invoice.getItems(), invoice.getPurchaseOrderRef());
            }
            advanceOrderDAO.syncFromProcurementReceipts(conn, invoiceId, allocations);

            auditDAO.log(conn, "purchase_invoice", invoiceId, "INSERT",
                    "Purchase invoice " + invoice.getInvoiceNo() + " entered for Rs. " + invoice.getNetAmount());

            GeneralLedgerService.tryPostPurchaseVoucher(conn, invoice, invoiceId);
            return invoiceId;
        } catch (SQLException e) {
            logger.error("Error saving purchase invoice", e);
            throw e;
        }
    }

    public List<PurchaseInvoice> getInvoicesByDateRange(LocalDateTime start, LocalDateTime end) {
        return getPurchaseInvoicesPage("", start, end, 0, Integer.MAX_VALUE);
    }

    public int getInvoiceCount(String query, LocalDateTime start, LocalDateTime end) {
        boolean hasQuery = query != null && !query.trim().isEmpty();
        StringBuilder sql = new StringBuilder(
                "SELECT COUNT(*) FROM purchase_invoice p " +
                "LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "WHERE p.invoice_date BETWEEN ? AND ? AND p.tenant_id = ? ");
        if (hasQuery) {
            sql.append("AND (p.invoice_no ILIKE ? OR v.name ILIKE ?) ");
        }
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setTimestamp(idx++, Timestamp.valueOf(start));
            ps.setTimestamp(idx++, Timestamp.valueOf(end));
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            if (hasQuery) {
                String q = "%" + query.trim() + "%";
                ps.setString(idx++, q);
                ps.setString(idx, q);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting purchase invoices", e);
        }
        return 0;
    }

    public Map<String, BigDecimal> getPurchaseInvoiceTotals(String query, LocalDateTime start, LocalDateTime end) {
        Map<String, BigDecimal> totals = new HashMap<>();
        boolean hasQuery = query != null && !query.trim().isEmpty();
        StringBuilder sql = new StringBuilder(
                "SELECT " +
                "SUM(COALESCE(p.total_amount, 0)) as total_gross, " +
                "SUM(COALESCE(p.discount_amount, 0)) as total_discount, " +
                "SUM(COALESCE(p.tax_amount, 0)) as total_tax, " +
                "SUM(COALESCE(p.net_amount, 0)) as total_net " +
                "FROM purchase_invoice p " +
                "LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "WHERE p.invoice_date BETWEEN ? AND ? AND p.tenant_id = ? ");
        if (hasQuery) {
            sql.append("AND (p.invoice_no ILIKE ? OR v.name ILIKE ?) ");
        }
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setTimestamp(idx++, Timestamp.valueOf(start));
            ps.setTimestamp(idx++, Timestamp.valueOf(end));
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            if (hasQuery) {
                String q = "%" + query.trim() + "%";
                ps.setString(idx++, q);
                ps.setString(idx, q);
            }
            
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal totalGross = rs.getBigDecimal("total_gross") != null ? rs.getBigDecimal("total_gross") : BigDecimal.ZERO;
                    BigDecimal totalDiscount = rs.getBigDecimal("total_discount") != null ? rs.getBigDecimal("total_discount") : BigDecimal.ZERO;
                    totals.put("total_gross", totalGross);
                    totals.put("total_discount", totalDiscount);
                    BigDecimal totalTax = rs.getBigDecimal("total_tax") != null ? rs.getBigDecimal("total_tax") : BigDecimal.ZERO;
                    BigDecimal totalNet = rs.getBigDecimal("total_net") != null ? rs.getBigDecimal("total_net") : BigDecimal.ZERO;
                    totals.put("total_taxable", totalNet.subtract(totalTax));  // net_amount - tax_amount = true taxable
                    totals.put("total_tax", totalTax);
                    totals.put("total_net", totalNet);
                }
            }
        } catch (SQLException e) {
            logger.error("Error calculating purchase totals", e);
        }
        return totals;
    }

    public List<PurchaseInvoice> getPurchaseInvoicesPage(String query, LocalDateTime start, LocalDateTime end, int offset, int limit) {
        List<PurchaseInvoice> invoices = new ArrayList<>();
        boolean hasQuery = query != null && !query.trim().isEmpty();
        StringBuilder sql = new StringBuilder(
                "SELECT p.*, v.name as vendor_name, " +
                "  (SELECT COUNT(*) FROM purchase_item pi WHERE pi.purchase_id = p.id AND pi.tenant_id = p.tenant_id) as item_count " +
                "FROM purchase_invoice p " +
                "LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "WHERE p.invoice_date BETWEEN ? AND ? AND p.tenant_id = ? ");
        if (hasQuery) {
            sql.append("AND (p.invoice_no ILIKE ? OR v.name ILIKE ?) ");
        }
        sql.append("ORDER BY p.invoice_date DESC LIMIT ? OFFSET ?");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setTimestamp(idx++, Timestamp.valueOf(start));
            ps.setTimestamp(idx++, Timestamp.valueOf(end));
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            if (hasQuery) {
                String q = "%" + query.trim() + "%";
                ps.setString(idx++, q);
                ps.setString(idx++, q);
            }
            ps.setInt(idx++, limit);
            ps.setInt(idx, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PurchaseInvoice invoice = mapResultSetToPurchaseInvoice(rs);
                    // Do NOT fetch items here for the list view to avoid N+1 problem
                    invoices.add(invoice);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching purchase invoices page", e);
        }
        return invoices;
    }

    public PurchaseInvoice getInvoiceById(int id) {
        String sql = "SELECT p.*, v.name as vendor_name, v.gst_no as vendor_gstin, " +
                "  (SELECT COUNT(*) FROM purchase_item pi WHERE pi.purchase_id = p.id AND pi.tenant_id = p.tenant_id) as item_count " +
                "FROM purchase_invoice p " +
                "LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "WHERE p.id = ? AND p.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    PurchaseInvoice invoice = mapResultSetToPurchaseInvoice(rs);
                    invoice.setVendorGstin(JdbcUtil.safeGetString(rs, "vendor_gstin"));
                    return invoice;
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving purchase invoice by ID: {}", id, e);
        }
        return null;
    }

    public List<PurchaseItem> getInvoiceItems(int invoiceId) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return getItemsForPurchaseInvoice(conn, invoiceId);
        } catch (SQLException e) {
            logger.error("Error fetching items for purchase invoice ID: {}", invoiceId, e);
            return new ArrayList<>();
        }
    }

    public PurchaseInvoice getInvoiceByNo(String invoiceNo) {
        String sql = "SELECT p.*, v.name as vendor_name, " +
                "  (SELECT COUNT(*) FROM purchase_item pi WHERE pi.purchase_id = p.id AND pi.tenant_id = p.tenant_id) as item_count " +
                "FROM purchase_invoice p " +
                "LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "WHERE p.invoice_no = ? AND p.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, invoiceNo);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    PurchaseInvoice invoice = mapResultSetToPurchaseInvoice(rs);
                    invoice.setItems(getItemsForPurchaseInvoice(conn, invoice.getId()));
                    return invoice;
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving purchase invoice by number: {}", invoiceNo, e);
        }
        return null;
    }

    public boolean existsByVendorInvoiceNo(String vendorInvoiceNo, int vendorId) {
        if (vendorInvoiceNo == null || vendorInvoiceNo.trim().isEmpty()) return false;
        String sql = "SELECT 1 FROM purchase_invoice WHERE tenant_id = ? "
                + "AND UPPER(TRIM(COALESCE(vendor_invoice_no, invoice_no))) = UPPER(TRIM(?)) "
                + "AND ((? > 0 AND vendor_id = ?) OR (? <= 0 AND vendor_id IS NULL)) LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, vendorInvoiceNo.trim());
            ps.setInt(3, vendorId);
            ps.setInt(4, vendorId);
            ps.setInt(5, vendorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            logger.error("Error checking duplicate vendor invoice: {}", vendorInvoiceNo, e);
            return false;
        }
    }

    /** Returns the existing purchase id for an idempotent procurement retry. */
    public int findIdByVendorInvoiceNo(String vendorInvoiceNo, int vendorId) {
        if (vendorInvoiceNo == null || vendorInvoiceNo.trim().isEmpty()) return 0;
        String sql = "SELECT id FROM purchase_invoice WHERE tenant_id = ? "
                + "AND UPPER(TRIM(COALESCE(vendor_invoice_no, invoice_no))) = UPPER(TRIM(?)) "
                + "AND ((? > 0 AND vendor_id = ?) OR (? <= 0 AND vendor_id IS NULL)) ORDER BY id LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, vendorInvoiceNo.trim());
            ps.setInt(3, vendorId);
            ps.setInt(4, vendorId);
            ps.setInt(5, vendorId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            logger.error("Error finding duplicate vendor invoice: {}", vendorInvoiceNo, e);
            return 0;
        }
    }

    private PurchaseInvoice mapResultSetToPurchaseInvoice(ResultSet rs) throws SQLException {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setId(JdbcUtil.safeGetInt(rs, "id"));
        invoice.setInvoiceNo(JdbcUtil.safeGetString(rs, "invoice_no"));
        invoice.setVendorInvoiceNo(JdbcUtil.safeGetString(rs, "vendor_invoice_no"));
        invoice.setVendorId(JdbcUtil.safeGetInt(rs, "vendor_id"));
        invoice.setVendorName(JdbcUtil.safeGetString(rs, "vendor_name"));
        invoice.setInvoiceDate(JdbcUtil.safeGetLocalDate(rs, "invoice_date"));
        invoice.setPlaceOfSupplyStateCode(JdbcUtil.safeGetString(rs, "place_of_supply_state_code"));
        invoice.setReverseCharge(JdbcUtil.safeGetBoolean(rs, "is_reverse_charge"));
        invoice.setFilingPeriod(JdbcUtil.safeGetString(rs, "filing_period"));
        invoice.setTotalAmount(JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
        invoice.setDiscountPercent(JdbcUtil.safeGetBigDecimal(rs, "discount_percent"));
        invoice.setDiscountAmount(JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
        invoice.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
        invoice.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
        invoice.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
        invoice.setIgstAmount(JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
        invoice.setOtherCharges(JdbcUtil.safeGetBigDecimal(rs, "other_charges"));
        invoice.setOtherChargesReason(JdbcUtil.safeGetString(rs, "other_charges_reason"));
        invoice.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
        invoice.setRoundOff(JdbcUtil.safeGetBigDecimal(rs, "round_off"));
        invoice.setPaymentMode(JdbcUtil.safeGetString(rs, "payment_mode"));
        invoice.setPaymentStatus(JdbcUtil.safeGetString(rs, "payment_status"));
        invoice.setPaidAmount(JdbcUtil.safeGetBigDecimal(rs, "paid_amount"));
        invoice.setBalanceAmount(JdbcUtil.safeGetBigDecimal(rs, "balance_amount"));
        invoice.setNotes(JdbcUtil.safeGetString(rs, "notes"));
        invoice.setItemCount(JdbcUtil.safeGetInt(rs, "item_count"));
        invoice.setItcEligibility(JdbcUtil.safeGetString(rs, "itc_eligibility"));
        // Multi-vertical GST compliance fields
        invoice.setVendorGstinAtEntry(JdbcUtil.safeGetString(rs, "vendor_gstin_at_entry"));
        invoice.setVendorTypeAtEntry(JdbcUtil.safeGetString(rs, "vendor_type_at_entry"));
        invoice.setGstApplicable(JdbcUtil.safeGetBoolean(rs, "gst_applicable"));
        invoice.setRcmApplicable(JdbcUtil.safeGetBoolean(rs, "rcm_applicable"));
        invoice.setRcmTaxPayable(JdbcUtil.safeGetBigDecimal(rs, "rcm_tax_payable"));
        invoice.setItcEligible(JdbcUtil.safeGetBoolean(rs, "itc_eligible"));
        invoice.setItcBlockedReason(JdbcUtil.safeGetString(rs, "itc_blocked_reason"));
        invoice.setPurchaseCategory(JdbcUtil.safeGetString(rs, "purchase_category"));
        invoice.setPurchaseOrderRef(JdbcUtil.safeGetString(rs, "purchase_order_ref"));
        return invoice;
    }

    private void applyComplianceDefaults(PurchaseInvoice invoice) {
        String vendorInvoiceNo = GstComplianceUtil.trimToEmpty(invoice.getVendorInvoiceNo());
        if (vendorInvoiceNo.isEmpty()) {
            vendorInvoiceNo = GstComplianceUtil.trimToEmpty(invoice.getInvoiceNo());
        }
        invoice.setVendorInvoiceNo(vendorInvoiceNo);
        invoice.setFilingPeriod(GstComplianceUtil.deriveFilingPeriod(invoice.getInvoiceDate()));
        if (invoice.getVendorId() > 0) {
            Vendor vendor = vendorDAO.getVendorById(invoice.getVendorId());
            if (vendor != null) {
                invoice.setPlaceOfSupplyStateCode(GstComplianceUtil.resolvePlaceOfSupplyStateCode(
                        invoice.getPlaceOfSupplyStateCode(),
                        vendor.getGstNo(),
                        vendor.getStateCode()
                ));
            }
        }

        // ── Multi-vertical GST compliance ──
        Vendor vendor = invoice.getVendorId() > 0 ? vendorDAO.getVendorById(invoice.getVendorId()) : null;
        CompanySettings settings = companySettingsDAO.getSettings();
        gstComplianceService.applyComplianceDefaults(invoice, vendor, settings);
    }

    private List<PurchaseItem> getItemsForPurchaseInvoice(Connection conn, int invoiceId) throws SQLException {
        List<PurchaseItem> items = new ArrayList<>();
        String sql = "SELECT pi.*, " +
                "COALESCE(i.name, pi.item_name) || COALESCE(' [' || iv.variant_name || ']', '') as display_name, " +
                "i.generic_name, COALESCE(pi.unit_ratio, i.ratio, 1) as unit_ratio, " +
                "COALESCE(adj.adjusted_qty, 0) as adjusted_qty, " +
                "COALESCE(adj.adjusted_free_qty, 0) as adjusted_free_qty, " +
                "GREATEST(pi.quantity - COALESCE(adj.adjusted_qty, 0), 0) as eligible_qty, " +
                "GREATEST(((pi.quantity * COALESCE(NULLIF(pi.unit_ratio, 0), i.ratio, 1)::int) + COALESCE(pi.loose_quantity, 0)) - COALESCE(adj.adjusted_base_units, 0), 0) as eligible_base_units, " +
                "GREATEST(pi.free_quantity - COALESCE(adj.adjusted_free_qty, 0), 0) as eligible_free_qty, " +
                "COALESCE(iv.current_stock, ib.quantity, 0) as physical_stock, ib.vendor_id, v.name as vendor_name, " +
                "i.net_content, u.unit_code " +
                "FROM purchase_item pi " +
                "LEFT JOIN item i ON pi.item_id = i.id AND i.tenant_id = pi.tenant_id " +
                "LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id " +
                "LEFT JOIN item_variant iv ON pi.variant_id = iv.id AND iv.tenant_id = pi.tenant_id " +
                "LEFT JOIN item_batch ib ON pi.batch_id = ib.id AND pi.tenant_id = ib.tenant_id " +
                "LEFT JOIN vendor v ON ib.vendor_id = v.id AND v.tenant_id = ib.tenant_id " +
                "LEFT JOIN (" +
                "    SELECT pri.purchase_item_id, " +
                "           SUM(pri.quantity) as adjusted_qty, " +
                "           SUM((pri.quantity * COALESCE(NULLIF(pri.unit_ratio, 0), 1)::int) + COALESCE(pri.loose_quantity, 0)) as adjusted_base_units, " +
                "           SUM(pri.free_quantity) as adjusted_free_qty " +
                "    FROM purchase_return_item pri " +
                "    JOIN purchase_return pr ON pr.id = pri.return_id AND pr.tenant_id = pri.tenant_id " +
                "    WHERE pri.tenant_id = ? " +
                "    GROUP BY pri.purchase_item_id" +
                ") adj ON adj.purchase_item_id = pi.id " +
                "WHERE pi.purchase_id = ? AND pi.tenant_id = ? AND (i.id IS NULL OR i.tenant_id = ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, invoiceId);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PurchaseItem item = new PurchaseItem();
                    item.setId(JdbcUtil.safeGetInt(rs, "id"));
                    item.setPurchaseId(JdbcUtil.safeGetInt(rs, "purchase_id"));
                    item.setItemId(JdbcUtil.safeGetInt(rs, "item_id"));
                    item.setBatchId(JdbcUtil.safeGetInt(rs, "batch_id"));
                    item.setVariantId(JdbcUtil.safeGetInteger(rs, "variant_id"));
                    item.setItemName(JdbcUtil.safeGetString(rs, "display_name"));
                    item.setGenericName(JdbcUtil.safeGetString(rs, "generic_name"));
                    item.setBatchNo(JdbcUtil.safeGetString(rs, "batch_no"));
                    item.setHsnCode(JdbcUtil.safeGetString(rs, "hsn_code"));
                    item.setExpiryDate(JdbcUtil.safeGetLocalDate(rs, "expiry_date"));
                    item.setQuantity(JdbcUtil.safeGetInt(rs, "quantity"));
                    item.setLooseQuantity(JdbcUtil.safeGetInt(rs, "loose_quantity"));
                    item.setFreeQuantity(JdbcUtil.safeGetInt(rs, "free_quantity"));
                    item.setUnitRatio(JdbcUtil.safeGetBigDecimal(rs, "unit_ratio"));
                    
                    String netContent = JdbcUtil.safeGetString(rs, "net_content");
                    String unitCode = JdbcUtil.safeGetString(rs, "unit_code");
                    item.setNetContent(com.saitech.pos.model.Item.formatPackingDisplay(netContent, unitCode));
                    
                    // Rate stores PTR; purchase_rate stores effective discounted ex-GST rate
                    BigDecimal dbRate = JdbcUtil.safeGetBigDecimal(rs, "rate");
                    BigDecimal dbPurRate = JdbcUtil.safeGetBigDecimal(rs, "purchase_rate");
                    item.setPtr(dbRate != null ? dbRate : BigDecimal.ZERO);
                    item.setPurchaseRate(dbPurRate != null && dbPurRate.compareTo(BigDecimal.ZERO) > 0 ? dbPurRate : (dbRate != null ? dbRate : BigDecimal.ZERO));
                    item.setMrp(JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    
                    // Safe mapping for newly tracking fields
                    item.setDiscountPercent(JdbcUtil.safeGetBigDecimal(rs, "discount_percent"));
                    item.setSchemeDiscountPercent(JdbcUtil.safeGetBigDecimal(rs, "scheme_discount_percent"));
                    item.setDiscountAmount(JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    item.setTaxPercent(JdbcUtil.safeGetBigDecimal(rs, "tax_percent"));
                    item.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
                    item.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
                    item.setIgstAmount(JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
                    item.setInterstate(JdbcUtil.safeGetBoolean(rs, "is_interstate"));
                    item.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                    item.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    
                    item.setAdjustedQuantity(JdbcUtil.safeGetInt(rs, "adjusted_qty"));
                    item.setAvailableQuantity(JdbcUtil.safeGetInt(rs, "eligible_qty"));
                    item.setAvailableBaseUnits(JdbcUtil.safeGetInt(rs, "eligible_base_units"));
                    item.setEligibleFreeQty(JdbcUtil.safeGetInt(rs, "eligible_free_qty"));
                    item.setPhysicalStock(JdbcUtil.safeGetInt(rs, "physical_stock"));
                    item.setVendorId(JdbcUtil.safeGetInt(rs, "vendor_id"));
                    item.setVendorName(JdbcUtil.safeGetString(rs, "vendor_name"));
                    item.setItcEligibility(JdbcUtil.safeGetString(rs, "itc_eligibility"));
                    item.setBlockedReason(JdbcUtil.safeGetString(rs, "blocked_reason"));
                    
                    items.add(item);
                }
            }
        }
        return items;
    }
    

    private BigDecimal zero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private BigDecimal effectiveBatchRate(PurchaseItem item) {
        // For non-GST registered buyers, GST paid on purchase is irrecoverable (no ITC).
        // The full GST-inclusive amount is the true cost of goods.
        com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        boolean buyerGstRegistered = cs != null && cs.isGstRegistered();

        // A landed cost is only a valid ex-GST inventory cost when ITC can be
        // recovered. For non-GST buyers the invoice total, including GST, is
        // the cost even when an older record contains a taxable landed_cost.
        BigDecimal landedCost = zero(item.getLandedCost());
        if (buyerGstRegistered && landedCost.compareTo(BigDecimal.ZERO) > 0
                && "ELIGIBLE".equalsIgnoreCase(item.getItcEligibility())) {
            return landedCost;
        }

        int qty = item.getQuantity() > 0 ? item.getQuantity() : 1;

        if (buyerGstRegistered) {
            // GST-registered: cost = taxable value (GST recovered via ITC)
            BigDecimal taxableValue = zero(item.getNetAmount()).subtract(zero(item.getTaxAmount()));
            if (taxableValue.compareTo(BigDecimal.ZERO) > 0 && qty > 0) {
                return taxableValue.divide(BigDecimal.valueOf(qty), 4, java.math.RoundingMode.HALF_UP);
            }
        } else {
            // Non-GST registered: cost = full GST-inclusive price (no ITC)
            BigDecimal netAmount = zero(item.getNetAmount());
            if (netAmount.compareTo(BigDecimal.ZERO) > 0 && qty > 0) {
                return netAmount.divide(BigDecimal.valueOf(qty), 4, java.math.RoundingMode.HALF_UP);
            }
        }

        // Final fallback to raw purchase rate
        return zero(item.getPurchaseRate());
    }

    private String resolveEffectiveBatchNo(PurchaseItem item) {
        String batchNo = item.getBatchNo() != null ? item.getBatchNo().trim() : "";
        if (!batchNo.isEmpty()) {
            return batchNo;
        }
        if (item.getVariantId() != null && item.getVariantId() > 0) {
            return "OPEN-" + item.getItemId() + "-V" + item.getVariantId();
        }
        return "OPEN-" + item.getItemId();
    }

    public int upsertItemBatch(Connection conn, PurchaseItem item, Integer vendorId, int tenantId,
                                int quantityToAdd, BigDecimal purchaseRate) throws SQLException {
        String selectSql = "SELECT id, quantity, purchase_rate FROM item_batch " +
                "WHERE item_id = ? AND batch_no = ? AND tenant_id = ? " +
                "AND ((vendor_id IS NULL AND ? IS NULL) OR vendor_id = ?) FOR UPDATE";
        try (PreparedStatement selectPs = conn.prepareStatement(selectSql)) {
            selectPs.setInt(1, item.getItemId());
            selectPs.setString(2, item.getBatchNo());
            selectPs.setInt(3, tenantId);
            if (vendorId != null) {
                selectPs.setInt(4, vendorId);
                selectPs.setInt(5, vendorId);
            } else {
                selectPs.setNull(4, Types.INTEGER);
                selectPs.setNull(5, Types.INTEGER);
            }
            try (ResultSet rs = selectPs.executeQuery()) {
                if (rs.next()) {
                    // Batch already exists — always update (merge) regardless of rate difference.
                    // Use weighted average costing (WAC) to recalculate the stored purchase rate.
                    int batchId = rs.getInt("id");
                    int existingQty = rs.getInt("quantity");
                    BigDecimal existingRate = JdbcUtil.safeGetBigDecimal(rs, "purchase_rate");

                    BigDecimal newTotalQty = BigDecimal.valueOf(existingQty + quantityToAdd);
                    BigDecimal wacRate;
                    if (newTotalQty.compareTo(BigDecimal.ZERO) > 0) {
                        wacRate = existingRate.multiply(BigDecimal.valueOf(existingQty))
                                .add(purchaseRate.multiply(BigDecimal.valueOf(quantityToAdd)))
                                .divide(newTotalQty, 4, RoundingMode.HALF_UP);
                    } else {
                        wacRate = purchaseRate;
                    }

                    BigDecimal effectiveBatchPackSize = item.getPackSize() != null && item.getPackSize().compareTo(BigDecimal.ZERO) > 0
                            ? item.getPackSize()
                            : (item.getUnitRatio() != null && item.getUnitRatio().compareTo(BigDecimal.ZERO) > 0
                                ? item.getUnitRatio() : BigDecimal.ONE);
                    BigDecimal incomingMrp = zero(item.getMrp());
                    String updateSql = "UPDATE item_batch SET quantity = quantity + ?, purchase_rate = ?, expiry_date = ?, " +
                            "mrp = CASE WHEN ? > 0 THEN ? ELSE mrp END, pack_size = ? " +
                            "WHERE id = ? AND tenant_id = ?";
                    try (PreparedStatement updatePs = conn.prepareStatement(updateSql)) {
                        updatePs.setInt(1, quantityToAdd);
                        updatePs.setBigDecimal(2, wacRate);
                        updatePs.setDate(3, item.getExpiryDate() != null ? Date.valueOf(item.getExpiryDate()) : null);
                        updatePs.setBigDecimal(4, incomingMrp);
                        updatePs.setBigDecimal(5, incomingMrp);
                        updatePs.setBigDecimal(6, effectiveBatchPackSize);
                        updatePs.setInt(7, batchId);
                        updatePs.setInt(8, tenantId);
                        ensureUpdateSucceeded(updatePs.executeUpdate(), "batch stock merge");
                    }
                    return batchId;
                }
            }
        }

        String insertSql = "INSERT INTO item_batch (item_id, batch_no, expiry_date, quantity, purchase_rate, mrp, vendor_id, tenant_id, pack_size) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id";
        try (PreparedStatement insertPs = conn.prepareStatement(insertSql)) {
            insertPs.setInt(1, item.getItemId());
            insertPs.setString(2, item.getBatchNo());
            insertPs.setDate(3, item.getExpiryDate() != null ? Date.valueOf(item.getExpiryDate()) : null);
            insertPs.setInt(4, quantityToAdd);
            insertPs.setBigDecimal(5, purchaseRate);
            insertPs.setBigDecimal(6, zero(item.getMrp()));
            if (vendorId != null) {
                insertPs.setInt(7, vendorId);
            } else {
                insertPs.setNull(7, Types.INTEGER);
            }
            insertPs.setInt(8, tenantId);
            BigDecimal effectiveBatchPackSize = item.getPackSize() != null && item.getPackSize().compareTo(BigDecimal.ZERO) > 0
                    ? item.getPackSize()
                    : (item.getUnitRatio() != null && item.getUnitRatio().compareTo(BigDecimal.ZERO) > 0
                        ? item.getUnitRatio() : BigDecimal.ONE);
            insertPs.setBigDecimal(9, effectiveBatchPackSize);
            try (ResultSet rs = insertPs.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("Unable to persist item batch for purchase line " + item.getItemId());
    }


    private void ensureUpdateSucceeded(int updatedRows, String operation) throws SQLException {
        if (updatedRows == 0) {
            throw new SQLException("Unable to complete " + operation + " due to missing inventory records.");
        }
    }

    private void updateVariantRates(Connection conn, int variantId, int quantityAdded,
                                    BigDecimal purchaseRate, BigDecimal mrp, int tenantId) throws SQLException {
        updateVariantRates(conn, variantId, quantityAdded, purchaseRate, mrp, null, null, tenantId);
    }

    private void updateVariantRates(Connection conn, int variantId, int quantityAdded,
                                    BigDecimal purchaseRate, BigDecimal mrp,
                                    BigDecimal sellingRate, BigDecimal wholesaleRate,
                                    int tenantId) throws SQLException {
        BigDecimal safeRate = zero(purchaseRate);
        BigDecimal safeMrp = zero(mrp);
        BigDecimal safeSelling = zero(sellingRate);
        BigDecimal safeWholesale = zero(wholesaleRate);
        if (safeRate.compareTo(BigDecimal.ZERO) <= 0
                && safeMrp.compareTo(BigDecimal.ZERO) <= 0
                && safeSelling.compareTo(BigDecimal.ZERO) <= 0
                && safeWholesale.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        // Note: adjustVariantQuantity has already added quantityAdded to current_stock,
        // so prior stock = GREATEST(current_stock - quantityAdded, 0).
        String updateSql = "UPDATE item_variant SET " +
                "purchase_rate = CASE WHEN ? <= 0 THEN purchase_rate " +
                "  WHEN COALESCE(purchase_rate, 0) = 0 THEN ? " +
                "  WHEN current_stock > 0 THEN ((GREATEST(current_stock - ?, 0) * purchase_rate) + (? * ?)) / current_stock " +
                "  ELSE ? END, " +
                "mrp = CASE WHEN ? > 0 THEN ? ELSE mrp END, " +
                "selling_rate = CASE WHEN ? > 0 THEN ? " +
                "  WHEN COALESCE(selling_rate, 0) <= 0 AND ? > 0 THEN ? " +
                "  ELSE selling_rate END, " +
                "wholesale_rate = CASE WHEN ? > 0 THEN ? ELSE wholesale_rate END " +
                "WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
            int i = 1;
            ps.setBigDecimal(i++, safeRate);
            ps.setBigDecimal(i++, safeRate);
            ps.setInt(i++, quantityAdded);
            ps.setInt(i++, quantityAdded);
            ps.setBigDecimal(i++, safeRate);
            ps.setBigDecimal(i++, safeRate);
            ps.setBigDecimal(i++, safeMrp);
            ps.setBigDecimal(i++, safeMrp);
            ps.setBigDecimal(i++, safeSelling);
            ps.setBigDecimal(i++, safeSelling);
            ps.setBigDecimal(i++, safeMrp);
            ps.setBigDecimal(i++, safeMrp);
            ps.setBigDecimal(i++, safeWholesale);
            ps.setBigDecimal(i++, safeWholesale);
            ps.setInt(i++, variantId);
            ps.setInt(i++, tenantId);
            ps.executeUpdate();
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
                throw new SQLException("Unable to adjust variant stock for variant ID: " + variantId);
            }
        }
    }

    private void normalizePaymentFields(PurchaseInvoice invoice) {
        BigDecimal netAmount = zero(invoice.getNetAmount());
        BigDecimal paidAmount = zero(invoice.getPaidAmount());
        BigDecimal balanceAmount = invoice.getBalanceAmount();
        String status = invoice.getPaymentStatus() != null ? invoice.getPaymentStatus().trim() : "";

        if ("Paid".equalsIgnoreCase(status)) {
            paidAmount = netAmount;
            balanceAmount = BigDecimal.ZERO;
            status = "Paid";
        } else if ("Partial".equalsIgnoreCase(status) || "Partially Paid".equalsIgnoreCase(status)) {
            if (balanceAmount == null) {
                balanceAmount = netAmount.subtract(paidAmount);
            } else {
                paidAmount = netAmount.subtract(balanceAmount);
            }
            status = "Partial";
        } else {
            paidAmount = BigDecimal.ZERO;
            balanceAmount = netAmount;
            status = "Pending";
        }

        if (paidAmount.compareTo(BigDecimal.ZERO) < 0) {
            paidAmount = BigDecimal.ZERO;
        }
        if (paidAmount.compareTo(netAmount) > 0) {
            paidAmount = netAmount;
        }
        if (balanceAmount == null) {
            balanceAmount = netAmount.subtract(paidAmount);
        }
        if (balanceAmount.compareTo(BigDecimal.ZERO) < 0) {
            balanceAmount = BigDecimal.ZERO;
        }
        if (balanceAmount.compareTo(netAmount) > 0) {
            balanceAmount = netAmount;
        }
        if (paidAmount.add(balanceAmount).compareTo(netAmount) != 0) {
            balanceAmount = netAmount.subtract(paidAmount).max(BigDecimal.ZERO);
        }
        paidAmount = netAmount.subtract(balanceAmount).max(BigDecimal.ZERO);
        if (balanceAmount.compareTo(BigDecimal.ZERO) == 0) {
            status = "Paid";
        } else if (paidAmount.compareTo(BigDecimal.ZERO) > 0) {
            status = "Partial";
        } else {
            status = "Pending";
        }

        invoice.setPaidAmount(paidAmount);
        invoice.setBalanceAmount(balanceAmount);
        invoice.setPaymentStatus(status);
    }

    private void ensureBatchUpdateSucceeded(int[] results, String operation) throws SQLException {
        if (results == null) return;
        for (int result : results) {
            if (result == 0) {
                throw new SQLException("Unable to complete " + operation + " due to missing inventory records.");
            }
        }
    }

    private String generateSequentialInvoiceNo(Connection conn, String counterType, String prefix) throws SQLException {
        String financialYear = getCurrentFinancialYear();
        int tenantId = TenantContext.getCurrentTenantId();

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
        throw new SQLException("Purchase counter did not return a number for " + counterType + "/" + financialYear);
    }

    private String withTrainingPrefix(String prefix) {
        if (!SessionManager.isTrainingMode() || prefix == null || prefix.isBlank() || prefix.startsWith("TRN-")) {
            return prefix;
        }
        return "TRN-" + prefix;
    }

    public List<PurchaseInvoice> getInvoicesByCriteria(String query, java.time.LocalDate start, java.time.LocalDate end) {
        List<PurchaseInvoice> invoices = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT p.*, v.name as vendor_name, " +
                "  (SELECT COUNT(*) FROM purchase_item pi WHERE pi.purchase_id = p.id AND pi.tenant_id = p.tenant_id) as item_count " +
                "FROM purchase_invoice p " +
                "LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "WHERE p.tenant_id = ? ");
        
        if (start != null) sql.append(" AND p.invoice_date >= ? ");
        if (end != null) sql.append(" AND p.invoice_date <= ? ");
        if (query != null && !query.trim().isEmpty()) {
            sql.append(" AND (p.invoice_no ILIKE ? OR v.name ILIKE ?) ");
        }
        sql.append(" ORDER BY p.invoice_date DESC, p.id DESC");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int paramIdx = 1;
            ps.setInt(paramIdx++, TenantContext.getCurrentTenantId());
            if (start != null) ps.setDate(paramIdx++, Date.valueOf(start));
            if (end != null) ps.setDate(paramIdx++, Date.valueOf(end));
            if (query != null && !query.trim().isEmpty()) {
                String q = "%" + query.trim() + "%";
                ps.setString(paramIdx++, q);
                ps.setString(paramIdx++, q);
            }
            
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PurchaseInvoice invoice = mapResultSetToPurchaseInvoice(rs);
                    // Items can be loaded on demand or here
                    invoices.add(invoice);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving purchase invoices by criteria", e);
        }
        return invoices;
    }

    public List<PurchaseItem> getItemsByPurchaseId(int purchaseId) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return getItemsForPurchaseInvoice(conn, purchaseId);
        } catch (SQLException e) {
            logger.error("Error retrieving items for purchase ID: {}", purchaseId, e);
            return new ArrayList<>();
        }
    }

    public List<PurchaseInvoice> getPendingInvoicesByVendor(int vendorId) {
        List<PurchaseInvoice> invoices = new ArrayList<>();
        String sql = "SELECT p.*, v.name as vendor_name FROM purchase_invoice p " +
                "LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "WHERE p.vendor_id = ? AND p.balance_amount != 0 AND p.tenant_id = ? " +
                "ORDER BY p.invoice_date ASC";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, vendorId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    invoices.add(mapResultSetToPurchaseInvoice(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching pending invoices for vendor: " + vendorId, e);
        }
        return invoices;
    }

    private String getCurrentFinancialYear() {
        LocalDateTime now = LocalDateTime.now();
        int year = now.getYear();
        int month = now.getMonthValue();
        if (month < 4) return String.format("%02d%02d", (year - 1) % 100, year % 100);
        else return String.format("%02d%02d", year % 100, (year + 1) % 100);
    }
}
