package com.saitech.pos.dao;

import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.PurchaseReturnItem;
import com.saitech.pos.model.VendorLedgerEntry;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.PharmacyQuantityUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import com.saitech.pos.dao.InventoryLedgerDAO;
import com.saitech.pos.service.GeneralLedgerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PurchaseReturnDAO {
    private static final Logger logger = LoggerFactory.getLogger(PurchaseReturnDAO.class);
    private GstFilingPeriodDAO filingPeriodDAO = new GstFilingPeriodDAO();
    private DayClosureDAO dayClosureDAO = new DayClosureDAO();
    private YearEndDAO yearEndDAO = new YearEndDAO();
    private VendorDAO vendorDAO = new VendorDAO();
    private VendorLedgerDAO vendorLedgerDAO = new VendorLedgerDAO();

    public int saveReturn(PurchaseReturn pReturn) {
        if (pReturn == null || pReturn.getItems() == null || pReturn.getItems().isEmpty()) {
            logger.warn("Validation failed: Purchase return must contain at least one item.");
            return 0;
        }

        int returnId = 0;

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            if (pReturn.getReturnDate() != null && filingPeriodDAO.isPeriodLocked(conn, pReturn.getReturnDate().toLocalDate())) {
                throw new IllegalStateException("GST Period is locked. No returns allowed for this date.");
            }
            if (pReturn.getReturnDate() != null && dayClosureDAO.isDateClosed(conn, pReturn.getReturnDate().toLocalDate())) {
                throw new IllegalStateException("The selected date is already closed for day closure. No returns allowed.");
            }
            if (pReturn.getReturnDate() != null && yearEndDAO.isYearClosed(conn, pReturn.getReturnDate().toLocalDate())) {
                throw new IllegalStateException("The financial year for this date is already closed. No returns allowed.");
            }

            // Statutory time limit for GST Debit Note: Nov 30th of the following Financial Year
            if (pReturn.getPurchaseId() > 0) {
                PurchaseDAO purchaseDAO = new PurchaseDAO();
                com.saitech.pos.model.PurchaseInvoice originalInvoice = purchaseDAO.getInvoiceById(pReturn.getPurchaseId());
                if (originalInvoice != null && originalInvoice.getInvoiceDate() != null) {
                    java.time.LocalDate invoiceDate = originalInvoice.getInvoiceDate();
                    int invoiceYear = invoiceDate.getYear();
                    int invoiceMonth = invoiceDate.getMonthValue();
                    int endOfFyYear = (invoiceMonth >= 4) ? invoiceYear + 1 : invoiceYear;
                    java.time.LocalDate limitDate = java.time.LocalDate.of(endOfFyYear, 11, 30);
                    
                    java.time.LocalDate returnDate = pReturn.getReturnDate() != null ? pReturn.getReturnDate().toLocalDate() : java.time.LocalDate.now();
                    if (returnDate.isAfter(limitDate)) {
                        throw new IllegalStateException("Statutory time limit exceeded: Cannot issue a GST Debit Note after Nov 30th of the following Financial Year (Limit: " + limitDate + ").");
                    }
                }
            }

            try {
                String documentType = resolveDocumentType(pReturn);
                String issueType = resolveIssueType(pReturn);
                String claimStatus = resolveClaimStatus(pReturn);
                boolean financialImpactApplied = shouldApplyFinancialImpact(documentType, claimStatus, pReturn.isUpdateInventory());
                pReturn.setDocumentType(documentType);
                pReturn.setIssueType(issueType);
                pReturn.setClaimStatus(claimStatus);
                validateAdjustableQuantities(conn, pReturn);

                // 1. Insert Purchase Return
                String sqlReturn = "INSERT INTO purchase_return (return_no, purchase_id, vendor_id, return_date, " +
                        "total_amount, tax_amount, cgst_amount, sgst_amount, igst_amount, net_amount, round_off, document_type, issue_type, claim_status, reason, inventory_updated, financial_impact_applied, created_by, tenant_id) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

                // Generate sequential document number if not provided.
                String rtnNo = pReturn.getReturnNo();
                if (rtnNo == null || rtnNo.trim().isEmpty() || rtnNo.startsWith("RTN-1")
                        || "Auto-generated on save".equalsIgnoreCase(rtnNo)) {
                    String counterType = "Purchase Return".equalsIgnoreCase(documentType) ? "PURCHASE_RETURN" : "DEBIT_NOTE";
                    String prefix = "Purchase Return".equalsIgnoreCase(documentType) ? "RET-" : "DN-";
                    prefix = withTrainingPrefix(prefix);
                    rtnNo = generateSequentialInvoiceNo(conn, counterType, prefix);
                }
                pReturn.setReturnNo(rtnNo);

                try (PreparedStatement psReturn = conn.prepareStatement(sqlReturn, Statement.RETURN_GENERATED_KEYS)) {
                    psReturn.setString(1, rtnNo);
                    psReturn.setObject(2, pReturn.getPurchaseId() > 0 ? pReturn.getPurchaseId() : null);
                    psReturn.setInt(3, pReturn.getVendorId());
                    psReturn.setTimestamp(4, Timestamp.valueOf(pReturn.getReturnDate() != null ? pReturn.getReturnDate() : LocalDateTime.now()));
                    psReturn.setBigDecimal(5, pReturn.getTotalAmount());
                    psReturn.setBigDecimal(6, pReturn.getTaxAmount());
                    psReturn.setBigDecimal(7, pReturn.getCgstAmount() != null ? pReturn.getCgstAmount() : BigDecimal.ZERO);
                    psReturn.setBigDecimal(8, pReturn.getSgstAmount() != null ? pReturn.getSgstAmount() : BigDecimal.ZERO);
                    psReturn.setBigDecimal(9, pReturn.getIgstAmount() != null ? pReturn.getIgstAmount() : BigDecimal.ZERO);
                    psReturn.setBigDecimal(10, pReturn.getNetAmount());
                    psReturn.setBigDecimal(11, pReturn.getRoundOff() != null ? pReturn.getRoundOff() : BigDecimal.ZERO);
                    psReturn.setString(12, documentType);
                    psReturn.setString(13, issueType);
                    psReturn.setString(14, claimStatus);
                    psReturn.setString(15, pReturn.getReason());
                    psReturn.setBoolean(16, pReturn.isUpdateInventory());
                    psReturn.setBoolean(17, financialImpactApplied);
                    psReturn.setInt(18, pReturn.getCreatedBy());
                    psReturn.setInt(19, TenantContext.getCurrentTenantId());
                    psReturn.executeUpdate();

                    try (ResultSet generatedKeys = psReturn.getGeneratedKeys()) {
                        if (generatedKeys.next()) {
                            returnId = generatedKeys.getInt(1);
                        }
                    }
                }

                // Requirement: Regulatory Audit Log for Procurement Returns / Debit Notes
                new AuditDAO().log(conn, "purchase_return", returnId, "SAVE",
                    documentType + " " + rtnNo + " for Vendor ID: " + pReturn.getVendorId());

                // 2. Prepare statements for items and stock update
                String sqlItem = "INSERT INTO purchase_return_item (return_id, purchase_item_id, item_id, variant_id, batch_id, batch_no, " +
                        "quantity, loose_quantity, free_quantity, unit_ratio, rate, discount_amount, taxable_value, tax_amount, cgst_amount, sgst_amount, igst_amount, net_amount, cess_amount, tenant_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
                String sqlUpdateBatchById = "UPDATE item_batch SET quantity = quantity - ? WHERE id = ? AND tenant_id = ? AND quantity >= ?";
                String sqlUpdateBatchByKey = "UPDATE item_batch SET quantity = quantity - ? WHERE id = (" +
                        "SELECT id FROM item_batch WHERE item_id = ? AND batch_no = ? AND tenant_id = ? ORDER BY id LIMIT 1" +
                        ") AND quantity >= ?";
                String sqlUpdateVariant = "UPDATE item_variant SET current_stock = current_stock - ? WHERE id = ? AND tenant_id = ? AND current_stock >= ?";

                String sqlUpdateMaster = "UPDATE item SET current_stock = current_stock - ? WHERE id = ? AND tenant_id = ? AND current_stock >= ?";

                try (PreparedStatement psItem = conn.prepareStatement(sqlItem);
                     PreparedStatement psUpdateMaster = conn.prepareStatement(sqlUpdateMaster);
                     PreparedStatement psUpdateVariant = conn.prepareStatement(sqlUpdateVariant);
                     PreparedStatement psLedger = conn.prepareStatement(InventoryLedgerDAO.SQL_INSERT);
                     PreparedStatement psBatchById = conn.prepareStatement(sqlUpdateBatchById);
                     PreparedStatement psBatchByKey = conn.prepareStatement(sqlUpdateBatchByKey)) {

                    int tenantId = TenantContext.getCurrentTenantId();
                    for (PurchaseReturnItem item : pReturn.getItems()) {
                        Integer variantId = item.getVariantId();
                        boolean variantLine = variantId != null && variantId > 0;
                        int batchId = variantLine
                                ? 0
                                : (item.getBatchId() > 0
                                        ? item.getBatchId()
                                        : resolvePurchaseBatchId(conn, item.getPurchaseItemId(), tenantId));
                        item.setBatchId(batchId);
                        item.setUnitRatio(resolvePurchaseReturnStockMultiplier(conn, item, tenantId));

                        psItem.setInt(1, returnId);
                        psItem.setObject(2, item.getPurchaseItemId() > 0 ? item.getPurchaseItemId() : null);
                        psItem.setInt(3, item.getItemId());
                        psItem.setObject(4, variantLine ? variantId : null);
                        psItem.setObject(5, batchId > 0 ? batchId : null);
                        psItem.setString(6, item.getBatchNo());
                        psItem.setInt(7, item.getQuantity());
                        psItem.setInt(8, item.getLooseQuantity());
                        psItem.setInt(9, item.getFreeQuantity());
                        psItem.setBigDecimal(10, item.getUnitRatio() != null ? item.getUnitRatio() : BigDecimal.ONE);
                        psItem.setBigDecimal(11, item.getRate());
                        psItem.setBigDecimal(12, item.getDiscountAmount());
                        psItem.setBigDecimal(13, item.getTaxableValue());
                        psItem.setBigDecimal(14, item.getTaxAmount());
                        psItem.setBigDecimal(15, item.getCgstAmount() != null ? item.getCgstAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(16, item.getSgstAmount() != null ? item.getSgstAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(17, item.getIgstAmount() != null ? item.getIgstAmount() : BigDecimal.ZERO);
                        psItem.setBigDecimal(18, item.getNetAmount());
                        psItem.setBigDecimal(19, item.getCessAmount() != null ? item.getCessAmount() : BigDecimal.ZERO);
                        psItem.setInt(20, tenantId);
                        psItem.executeUpdate();

                        int totalPiecesToDeduct = item.getTotalPieces();
                        if (pReturn.isUpdateInventory()) {
                            if (variantLine) {
                                psUpdateVariant.setInt(1, totalPiecesToDeduct);
                                psUpdateVariant.setInt(2, variantId);
                                psUpdateVariant.setInt(3, tenantId);
                                psUpdateVariant.setInt(4, totalPiecesToDeduct);
                                ensureUpdateSucceeded(psUpdateVariant.executeUpdate(), "purchase return variant stock deduction");
                            } else {
                                int batchUpdateCount;
                                if (batchId > 0) {
                                    psBatchById.setInt(1, totalPiecesToDeduct);
                                    psBatchById.setInt(2, batchId);
                                    psBatchById.setInt(3, tenantId);
                                    psBatchById.setInt(4, totalPiecesToDeduct);
                                    batchUpdateCount = psBatchById.executeUpdate();
                                } else {
                                    psBatchByKey.setInt(1, totalPiecesToDeduct);
                                    psBatchByKey.setInt(2, item.getItemId());
                                    psBatchByKey.setString(3, item.getBatchNo());
                                    psBatchByKey.setInt(4, tenantId);
                                    psBatchByKey.setInt(5, totalPiecesToDeduct);
                                    batchUpdateCount = psBatchByKey.executeUpdate();
                                }
                                ensureUpdateSucceeded(batchUpdateCount, "purchase return batch stock deduction");
                            }
                        }

                        psUpdateMaster.setInt(1, totalPiecesToDeduct);
                        psUpdateMaster.setInt(2, item.getItemId());
                        psUpdateMaster.setInt(3, tenantId);
                        psUpdateMaster.setInt(4, totalPiecesToDeduct);
                        if (pReturn.isUpdateInventory()) {
                            ensureUpdateSucceeded(psUpdateMaster.executeUpdate(), "purchase return item stock deduction");
                            if (variantLine) {
                                InventoryLedgerDAO.bindLedgerVariant(psLedger, 1, item.getItemId(), variantId,
                                        "PURCHASE_RETURN", pReturn.getReturnNo(), -totalPiecesToDeduct, null);
                            } else {
                                InventoryLedgerDAO.bindLedgerBatch(psLedger, 1, item.getItemId(),
                                        batchId > 0 ? batchId : null, item.getBatchNo(),
                                        "PURCHASE_RETURN", pReturn.getReturnNo(), -totalPiecesToDeduct, null);
                            }
                            psLedger.executeUpdate();
                        }
                    }
                }

                if (financialImpactApplied) {
                    applyPurchaseAdjustmentToInvoice(conn, pReturn.getPurchaseId(), pReturn.getNetAmount());
                    
                    // Post to Vendor Ledger (SSOT for financial position)
                    com.saitech.pos.model.VendorLedgerEntry ledgerEntry = new com.saitech.pos.model.VendorLedgerEntry();
                    ledgerEntry.setTenantId(TenantContext.getCurrentTenantId());
                    ledgerEntry.setVendorId(pReturn.getVendorId());
                    ledgerEntry.setTransactionDate(pReturn.getReturnDate() != null ? pReturn.getReturnDate().toLocalDate() : LocalDate.now());
                    ledgerEntry.setTransactionType("PURCHASE_RETURN");
                    ledgerEntry.setReferenceId(returnId);
                    ledgerEntry.setReferenceNo(pReturn.getReturnNo());
                    ledgerEntry.setDebitAmount(pReturn.getNetAmount() != null ? pReturn.getNetAmount() : BigDecimal.ZERO);
                    ledgerEntry.setCreditAmount(BigDecimal.ZERO);
                    ledgerEntry.setRunningBalance(BigDecimal.ZERO);
                    ledgerEntry.setNotes("Purchase Return recording [" + pReturn.getDocumentType() + "]");
                    ledgerEntry.setCreatedAt(java.time.LocalDateTime.now());
                    ledgerEntry.setCreatedBy(pReturn.getCreatedBy() > 0 ? pReturn.getCreatedBy() : (SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null));
                    
                    if (!vendorLedgerDAO.postEntry(conn, ledgerEntry)) {
                        throw new SQLException("Failed to post return to vendor ledger");
                    }
                    
                    syncVendorOutstandingBalance(conn, pReturn.getVendorId());

                    GeneralLedgerService.tryPostPurchaseReturnVoucher(conn, pReturn, returnId);
                }

                conn.commit();
                
                // pg_notify for event-driven dashboard refresh
                try (Statement notifyStmt = conn.createStatement()) {
                    notifyStmt.execute("NOTIFY dashboard_refresh");
                } catch (Exception e) {
                    logger.warn("pg_notify failed: {}", e.getMessage());
                }

                return returnId;
            } catch (SQLException e) {
                try {
                    conn.rollback();
                    logger.warn("Transaction rolled back for Purchase Return: {}", pReturn.getReturnNo());
                } catch (SQLException ex) {
                    logger.error("Error during transaction rollback", ex);
                }
                throw e;
            } finally {
                try {
                    conn.setAutoCommit(previousAutoCommit);
                } catch (SQLException e) {
                    logger.warn("Could not restore auto-commit after saveReturn", e);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error saving purchase return: {}", pReturn.getReturnNo(), e);
            return 0;
        }
    }
    public java.util.List<PurchaseReturn> getReturnsByCriteria(String query, LocalDate start, LocalDate end) {
        return getReturnsPageByCriteria(query, start, end, 0, Integer.MAX_VALUE);
    }

    public java.util.List<PurchaseReturn> getReturnsPageByCriteria(String query, LocalDate start, LocalDate end, int offset, int limit) {
        java.util.List<PurchaseReturn> returns = new java.util.ArrayList<>();
        if (limit <= 0) {
            return returns;
        }

        StringBuilder sql = buildReturnsByCriteriaSql(query, start, end, false);
        sql.append(" LIMIT ? OFFSET ?");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int paramIdx = bindReturnsByCriteriaParams(ps, query, start, end);
            ps.setInt(paramIdx++, limit);
            ps.setInt(paramIdx, Math.max(0, offset));

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    returns.add(mapResultSetToPurchaseReturn(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving paginated purchase returns by criteria", e);
        }
        return returns;
    }

    public int getReturnsCountByCriteria(String query, LocalDate start, LocalDate end) {
        StringBuilder sql = buildReturnsByCriteriaSql(query, start, end, true);

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            bindReturnsByCriteriaParams(ps, query, start, end);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            logger.error("Error counting purchase returns by criteria", e);
        }
        return 0;
    }

    private StringBuilder buildReturnsByCriteriaSql(String query, LocalDate start, LocalDate end, boolean countOnly) {
        StringBuilder sql = new StringBuilder();
        if (countOnly) {
            sql.append("SELECT COUNT(*) ");
        } else {
            sql.append("SELECT r.*, v.name as vendor_name, p.invoice_no as purchase_invoice_no ");
        }
        sql.append("FROM purchase_return r ")
                .append("LEFT JOIN vendor v ON r.vendor_id = v.id AND v.tenant_id = r.tenant_id ")
                .append("LEFT JOIN purchase_invoice p ON r.purchase_id = p.id AND p.tenant_id = r.tenant_id ")
                .append("WHERE r.tenant_id = ? ");

        if (start != null) {
            sql.append(" AND r.return_date >= ? ");
        }
        if (end != null) {
            sql.append(" AND r.return_date < ? ");
        }
        if (query != null && !query.trim().isEmpty()) {
            sql.append(" AND (r.return_no ILIKE ? OR v.name ILIKE ? OR COALESCE(p.invoice_no, '') ILIKE ? ")
                    .append("OR COALESCE(r.document_type, '') ILIKE ? OR COALESCE(r.claim_status, '') ILIKE ? OR COALESCE(r.issue_type, '') ILIKE ?) ");
        }
        if (!countOnly) {
            sql.append(" ORDER BY r.return_date DESC, r.id DESC");
        }
        return sql;
    }

    private int bindReturnsByCriteriaParams(PreparedStatement ps, String query, LocalDate start, LocalDate end) throws SQLException {
        int paramIdx = 1;
        ps.setInt(paramIdx++, TenantContext.getCurrentTenantId());
        if (start != null) {
            ps.setTimestamp(paramIdx++, Timestamp.valueOf(start.atStartOfDay()));
        }
        if (end != null) {
            ps.setTimestamp(paramIdx++, Timestamp.valueOf(end.plusDays(1).atStartOfDay()));
        }
        if (query != null && !query.trim().isEmpty()) {
            String q = "%" + query.trim() + "%";
            ps.setString(paramIdx++, q);
            ps.setString(paramIdx++, q);
            ps.setString(paramIdx++, q);
            ps.setString(paramIdx++, q);
            ps.setString(paramIdx++, q);
            ps.setString(paramIdx++, q);
        }
        return paramIdx;
    }

    private PurchaseReturn mapResultSetToPurchaseReturn(ResultSet rs) throws SQLException {
        PurchaseReturn pReturn = new PurchaseReturn();
        pReturn.setId(JdbcUtil.safeGetInt(rs, "id"));
        pReturn.setReturnNo(JdbcUtil.safeGetString(rs, "return_no"));
        pReturn.setPurchaseId(JdbcUtil.safeGetInt(rs, "purchase_id"));
        pReturn.setPurchaseInvoiceNo(JdbcUtil.safeGetString(rs, "purchase_invoice_no"));
        pReturn.setVendorId(JdbcUtil.safeGetInt(rs, "vendor_id"));
        pReturn.setVendorName(JdbcUtil.safeGetString(rs, "vendor_name"));
        pReturn.setReturnDate(JdbcUtil.safeGetLocalDateTime(rs, "return_date"));
        pReturn.setTotalAmount(JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
        pReturn.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
        pReturn.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
        pReturn.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
        pReturn.setIgstAmount(JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
        pReturn.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
        pReturn.setRoundOff(JdbcUtil.safeGetBigDecimal(rs, "round_off"));
        pReturn.setDocumentType(JdbcUtil.safeGetString(rs, "document_type"));
        pReturn.setIssueType(JdbcUtil.safeGetString(rs, "issue_type"));
        pReturn.setClaimStatus(JdbcUtil.safeGetString(rs, "claim_status"));
        pReturn.setReason(JdbcUtil.safeGetString(rs, "reason"));
        pReturn.setCreatedBy(JdbcUtil.safeGetInt(rs, "created_by"));
        pReturn.setUpdateInventory(JdbcUtil.safeGetBoolean(rs, "inventory_updated"));
        pReturn.setFinancialImpactApplied(JdbcUtil.safeGetBoolean(rs, "financial_impact_applied"));
        return pReturn;
    }

    public boolean updateClaimStatus(int returnId, String claimStatus) {
        if (claimStatus == null || claimStatus.isBlank()) {
            return false;
        }

        String selectSql = "SELECT purchase_id, vendor_id, net_amount, financial_impact_applied " +
                "FROM purchase_return WHERE id = ? AND tenant_id = ? AND document_type = 'Debit Note'";
        String updateSql = "UPDATE purchase_return SET claim_status = ?, financial_impact_applied = ? " +
                "WHERE id = ? AND tenant_id = ? AND document_type = 'Debit Note'";

        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);

            int purchaseId;
            int vendorId;
            BigDecimal netAmount;
            boolean alreadyApplied;
            try (PreparedStatement selectPs = conn.prepareStatement(selectSql)) {
                selectPs.setInt(1, returnId);
                selectPs.setInt(2, TenantContext.getCurrentTenantId());
                try (ResultSet rs = selectPs.executeQuery()) {
                    if (!rs.next()) {
                        conn.rollback();
                        return false;
                    }
                    purchaseId = rs.getInt("purchase_id");
                    vendorId = rs.getInt("vendor_id");
                    netAmount = JdbcUtil.safeGetBigDecimal(rs, "net_amount");
                    alreadyApplied = rs.getBoolean("financial_impact_applied");
                }
            }

            boolean applyFinancialImpactNow = !alreadyApplied && isClaimFinanciallySettled(claimStatus);
            if (applyFinancialImpactNow) {
                applyPurchaseAdjustmentToInvoice(conn, purchaseId, netAmount);
                syncVendorOutstandingBalance(conn, vendorId);
                PurchaseReturn pr = getReturnById(conn, returnId);
                if (pr != null) {
                    VendorLedgerEntry ledgerEntry = new VendorLedgerEntry();
                    ledgerEntry.setTenantId(TenantContext.getCurrentTenantId());
                    ledgerEntry.setVendorId(vendorId);
                    ledgerEntry.setTransactionDate(pr.getReturnDate() != null ? pr.getReturnDate().toLocalDate() : LocalDate.now());
                    ledgerEntry.setTransactionType("PURCHASE_RETURN");
                    ledgerEntry.setReferenceId(returnId);
                    ledgerEntry.setReferenceNo(pr.getReturnNo());
                    ledgerEntry.setDebitAmount(netAmount != null ? netAmount : BigDecimal.ZERO);
                    ledgerEntry.setCreditAmount(BigDecimal.ZERO);
                    ledgerEntry.setRunningBalance(BigDecimal.ZERO);
                    ledgerEntry.setNotes("Deferred debit note claim settled");
                    ledgerEntry.setCreatedAt(java.time.LocalDateTime.now());
                    ledgerEntry.setCreatedBy(pr.getCreatedBy() > 0 ? pr.getCreatedBy() : (SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null));
                    if (!vendorLedgerDAO.postEntry(conn, ledgerEntry)) {
                        throw new SQLException("Failed to post deferred debit note to vendor ledger");
                    }

                    // Post deferred Debit Note to General Ledger.
                    com.saitech.pos.service.GeneralLedgerService.tryPostPurchaseReturnVoucher(conn, pr, returnId);
                }
            }

            try (PreparedStatement updatePs = conn.prepareStatement(updateSql)) {
                updatePs.setString(1, claimStatus);
                updatePs.setBoolean(2, alreadyApplied || applyFinancialImpactNow);
                updatePs.setInt(3, returnId);
                updatePs.setInt(4, TenantContext.getCurrentTenantId());
                boolean updated = updatePs.executeUpdate() > 0;
                if (!updated) {
                    conn.rollback();
                    return false;
                }
            }

            conn.commit();
            return true;
        } catch (SQLException e) {
            logger.error("Error updating debit note claim status for return {}", returnId, e);
            return false;
        }
    }

    public java.util.List<PurchaseReturnItem> getReturnItems(int returnId) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return getReturnItems(conn, returnId);
        } catch (SQLException e) {
            logger.error("Error retrieving return items for return {}", returnId, e);
            return new java.util.ArrayList<>();
        }
    }

    public java.util.List<PurchaseReturnItem> getReturnItems(Connection conn, int returnId) throws SQLException {
        java.util.List<PurchaseReturnItem> items = new java.util.ArrayList<>();
        String sql = "SELECT ri.*, i.name as item_name, iv.variant_name FROM purchase_return_item ri " +
                "JOIN item i ON ri.item_id = i.id AND i.tenant_id = ri.tenant_id " +
                "LEFT JOIN item_variant iv ON ri.variant_id = iv.id AND iv.tenant_id = ri.tenant_id " +
                "WHERE ri.return_id = ? AND ri.tenant_id = ?";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, returnId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PurchaseReturnItem item = new PurchaseReturnItem();
                    item.setId(JdbcUtil.safeGetInt(rs, "id"));
                    item.setReturnId(JdbcUtil.safeGetInt(rs, "return_id"));
                    item.setPurchaseItemId(JdbcUtil.safeGetInt(rs, "purchase_item_id"));
                    item.setItemId(JdbcUtil.safeGetInt(rs, "item_id"));
                    item.setBatchId(JdbcUtil.safeGetInt(rs, "batch_id"));
                    item.setVariantId(JdbcUtil.safeGetInteger(rs, "variant_id"));
                    item.setVariantName(JdbcUtil.safeGetString(rs, "variant_name"));
                    item.setItemName(JdbcUtil.safeGetString(rs, "item_name"));
                    item.setBatchNo(JdbcUtil.safeGetString(rs, "batch_no"));
                    item.setQuantity(JdbcUtil.safeGetInt(rs, "quantity"));
                    item.setLooseQuantity(JdbcUtil.safeGetInt(rs, "loose_quantity"));
                    item.setFreeQuantity(JdbcUtil.safeGetInt(rs, "free_quantity"));
                    item.setUnitRatio(JdbcUtil.safeGetBigDecimal(rs, "unit_ratio"));
                    item.setRate(JdbcUtil.safeGetBigDecimal(rs, "rate"));
                    item.setDiscountAmount(JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    item.setTaxableValue(JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
                    item.setTaxAmount(JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                    item.setCgstAmount(JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
                    item.setSgstAmount(JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
                    item.setIgstAmount(JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
                    item.setNetAmount(JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    item.setCessAmount(JdbcUtil.safeGetBigDecimal(rs, "cess_amount"));
                    items.add(item);
                }
            }
        }
        return items;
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
        throw new SQLException("Purchase return counter did not return a number for " + counterType + "/" + financialYear);
    }

    private String getCurrentFinancialYear() {
        LocalDateTime now = LocalDateTime.now();
        int year = now.getYear();
        int month = now.getMonthValue();
        if (month < 4) return String.format("%02d%02d", (year - 1) % 100, year % 100);
        else return String.format("%02d%02d", year % 100, (year + 1) % 100);
    }

    private String withTrainingPrefix(String prefix) {
        if (!SessionManager.isTrainingMode() || prefix == null || prefix.isBlank() || prefix.startsWith("TRN-")) {
            return prefix;
        }
        return "TRN-" + prefix;
    }

    private int resolvePurchaseBatchId(Connection conn, int purchaseItemId, int tenantId) throws SQLException {
        if (purchaseItemId <= 0) {
            return 0;
        }
        String sql = "SELECT pi.batch_id, pi.item_id, pi.batch_no, p.vendor_id " +
                "FROM purchase_item pi " +
                "LEFT JOIN purchase_invoice p ON p.id = pi.purchase_id AND p.tenant_id = pi.tenant_id " +
                "WHERE pi.id = ? AND pi.tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, purchaseItemId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int batchId = JdbcUtil.safeGetInt(rs, "batch_id");
                    if (batchId > 0) {
                        return batchId;
                    }
                    Integer vendorId = JdbcUtil.safeGetInt(rs, "vendor_id");
                    if (rs.wasNull()) {
                        vendorId = null;
                    }
                    return findBatchIdByVendorScope(conn, JdbcUtil.safeGetInt(rs, "item_id"),
                            JdbcUtil.safeGetString(rs, "batch_no"), vendorId, tenantId);
                }
            }
        }
        return 0;
    }

    private int findBatchIdByVendorScope(Connection conn, int itemId, String batchNo, Integer vendorId, int tenantId)
            throws SQLException {
        if (itemId <= 0 || batchNo == null || batchNo.isBlank()) {
            return 0;
        }
        String sql = "SELECT id FROM item_batch WHERE item_id = ? AND batch_no = ? AND tenant_id = ? " +
                "AND ((vendor_id IS NULL AND ? IS NULL) OR vendor_id = ?) ORDER BY id LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, itemId);
            ps.setString(2, batchNo);
            ps.setInt(3, tenantId);
            if (vendorId != null) {
                ps.setInt(4, vendorId);
                ps.setInt(5, vendorId);
            } else {
                ps.setNull(4, Types.INTEGER);
                ps.setNull(5, Types.INTEGER);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return JdbcUtil.safeGetInt(rs, "id");
                }
            }
        }
        return 0;
    }

    private void ensureUpdateSucceeded(int updatedRows, String operation) throws SQLException {
        if (updatedRows == 0) {
            throw new SQLException("Unable to complete " + operation + " due to insufficient or missing stock records.");
        }
    }

    private void validateAdjustableQuantities(Connection conn, PurchaseReturn pReturn) throws SQLException {
        if (pReturn.getPurchaseId() <= 0) {
            throw new SQLException("Purchase return or debit note must reference a purchase invoice.");
        }
        String sql = "SELECT COALESCE(pi.quantity, 0) AS quantity, COALESCE(pi.loose_quantity, 0) AS loose_quantity, " +
                "COALESCE(pi.free_quantity, 0) AS free_quantity, COALESCE(pi.unit_ratio, 1) AS unit_ratio, " +
                "i.net_content, u.unit_code " +
                "FROM purchase_item pi " +
                "JOIN item i ON pi.item_id = i.id AND i.tenant_id = pi.tenant_id " +
                "LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id " +
                "WHERE pi.id = ? AND pi.purchase_id = ? AND pi.tenant_id = ? FOR UPDATE OF pi";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            for (PurchaseReturnItem item : pReturn.getItems()) {
                if (item.getPurchaseItemId() <= 0 || item.getTotalPieces() <= 0) {
                    throw new SQLException("Each purchase adjustment item must contain a valid purchase line and quantity.");
                }
                ps.setInt(1, item.getPurchaseItemId());
                ps.setInt(2, pReturn.getPurchaseId());
                ps.setInt(3, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("Purchase line " + item.getPurchaseItemId() + " was not found for the selected invoice.");
                    }
                    String netContent = JdbcUtil.safeGetString(rs, "net_content");
                    String unitCode = JdbcUtil.safeGetString(rs, "unit_code");
                    String packingDisplay = com.saitech.pos.model.Item.formatPackingDisplay(netContent, unitCode);
                    BigDecimal multiplier = PharmacyQuantityUtil.effectiveStockMultiplier(
                            null, JdbcUtil.safeGetBigDecimal(rs, "unit_ratio"), packingDisplay, unitCode);
                    item.setUnitRatio(multiplier);
                    BigDecimal invoicedQty = BigDecimal.valueOf(PharmacyQuantityUtil.computeStockUnits(
                            rs.getInt("quantity"), rs.getInt("free_quantity"), rs.getInt("loose_quantity"),
                            multiplier, packingDisplay, unitCode));
                    BigDecimal adjustedQty = BigDecimal.valueOf(calculateAdjustedPurchaseReturnUnits(
                            conn, item.getPurchaseItemId(), tenantId, packingDisplay, unitCode));
                    BigDecimal availableQty = invoicedQty.subtract(adjustedQty).max(BigDecimal.ZERO);
                    if (BigDecimal.valueOf(item.getTotalPieces()).compareTo(availableQty) > 0) {
                        throw new SQLException("Requested quantity for item " + item.getItemId()
                                + " exceeds remaining eligible quantity (" + availableQty + ").");
                    }
                }
            }
        }
    }

    private BigDecimal resolvePurchaseReturnStockMultiplier(Connection conn, PurchaseReturnItem item, int tenantId)
            throws SQLException {
        String sql = "SELECT COALESCE(pi.unit_ratio, 1) AS unit_ratio, i.net_content, u.unit_code " +
                "FROM purchase_item pi " +
                "JOIN item i ON pi.item_id = i.id AND i.tenant_id = pi.tenant_id " +
                "LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id " +
                "WHERE pi.id = ? AND pi.tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, item.getPurchaseItemId());
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String netContent = JdbcUtil.safeGetString(rs, "net_content");
                    String unitCode = JdbcUtil.safeGetString(rs, "unit_code");
                    return PharmacyQuantityUtil.effectiveStockMultiplier(
                            null, JdbcUtil.safeGetBigDecimal(rs, "unit_ratio"),
                            com.saitech.pos.model.Item.formatPackingDisplay(netContent, unitCode), unitCode);
                }
            }
        }
        return PharmacyQuantityUtil.effectiveStockMultiplier(null, item.getUnitRatio(), null, null);
    }

    private int calculateAdjustedPurchaseReturnUnits(Connection conn, int purchaseItemId, int tenantId,
                                                      String netContent, String unitCode) throws SQLException {
        String sql = "SELECT COALESCE(pri.quantity, 0) AS quantity, COALESCE(pri.loose_quantity, 0) AS loose_quantity, " +
                "COALESCE(pri.free_quantity, 0) AS free_quantity, COALESCE(pri.unit_ratio, 1) AS unit_ratio " +
                "FROM purchase_return_item pri " +
                "JOIN purchase_return pr ON pr.id = pri.return_id AND pr.tenant_id = pri.tenant_id " +
                "WHERE pri.purchase_item_id = ? AND pri.tenant_id = ?";
        int total = 0;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, purchaseItemId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    total += PharmacyQuantityUtil.computeStockUnits(
                            rs.getInt("quantity"), rs.getInt("free_quantity"), rs.getInt("loose_quantity"),
                            JdbcUtil.safeGetBigDecimal(rs, "unit_ratio"), netContent, unitCode);
                }
            }
        }
        return total;
    }

    private void applyPurchaseAdjustmentToInvoice(Connection conn, int purchaseId, BigDecimal adjustmentAmount) throws SQLException {
        if (purchaseId <= 0 || adjustmentAmount == null || adjustmentAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        String sql = "UPDATE purchase_invoice SET " +
                "balance_amount = GREATEST(COALESCE(balance_amount, 0) - ?, 0), " +
                "payment_status = CASE " +
                "    WHEN GREATEST(COALESCE(balance_amount, 0) - ?, 0) <= 0 THEN 'Paid' " +
                "    WHEN COALESCE(paid_amount, 0) > 0 THEN 'Partial' " +
                "    ELSE 'Pending' END " +
                "WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, adjustmentAmount);
            ps.setBigDecimal(2, adjustmentAmount);
            ps.setInt(3, purchaseId);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to apply purchase adjustment to invoice " + purchaseId);
            }
        }
    }

    private void syncVendorOutstandingBalance(Connection conn, int vendorId) throws SQLException {
        new VendorDAO().syncOutstandingBalance(conn, vendorId);
    }

    static String resolveDocumentType(PurchaseReturn pReturn) {
        if (pReturn != null && pReturn.getDocumentType() != null && !pReturn.getDocumentType().isBlank()) {
            return pReturn.getDocumentType().trim();
        }
        return pReturn != null && pReturn.isUpdateInventory() ? "Purchase Return" : "Debit Note";
    }

    static String resolveIssueType(PurchaseReturn pReturn) {
        if (pReturn != null && pReturn.getIssueType() != null && !pReturn.getIssueType().isBlank()) {
            return pReturn.getIssueType().trim();
        }
        return pReturn != null && pReturn.isUpdateInventory() ? "Physical Return" : "Supplier Claim";
    }

    static String resolveClaimStatus(PurchaseReturn pReturn) {
        if (pReturn != null && pReturn.getClaimStatus() != null && !pReturn.getClaimStatus().isBlank()) {
            return pReturn.getClaimStatus().trim();
        }
        return pReturn != null && pReturn.isUpdateInventory() ? "Processed" : "Open";
    }

    static boolean shouldApplyFinancialImpact(String documentType, String claimStatus, boolean updateInventory) {
        if (updateInventory || "Purchase Return".equalsIgnoreCase(documentType)) {
            return true;
        }
        return isClaimFinanciallySettled(claimStatus);
    }

    public static boolean isClaimFinanciallySettled(String claimStatus) {
        if (claimStatus == null || claimStatus.isBlank()) {
            return false;
        }
        String normalized = claimStatus.trim().toLowerCase();
        return "settled".equals(normalized) || "closed".equals(normalized) || "processed".equals(normalized);
    }

    public static String nextClaimStatus(String currentStatus) {
        if (currentStatus == null || currentStatus.isBlank()) {
            return "Open";
        }
        return switch (currentStatus.trim().toLowerCase()) {
            case "open" -> "Settled";
            case "settled" -> "Closed";
            default -> currentStatus;
        };
    }

    public PurchaseReturn getReturnById(Connection conn, int returnId) throws SQLException {
        String sql = "SELECT r.*, v.name as vendor_name, p.invoice_no as purchase_invoice_no " +
                     "FROM purchase_return r " +
                     "LEFT JOIN vendor v ON r.vendor_id = v.id AND v.tenant_id = r.tenant_id " +
                     "LEFT JOIN purchase_invoice p ON r.purchase_id = p.id AND p.tenant_id = r.tenant_id " +
                     "WHERE r.id = ? AND r.tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, returnId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    PurchaseReturn pr = mapResultSetToPurchaseReturn(rs);
                    pr.setItems(getReturnItems(conn, returnId));
                    return pr;
                }
            }
        }
        return null;
    }
}
