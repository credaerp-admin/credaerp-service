package com.saitech.pos.dao;

import com.saitech.pos.model.DeliveryChallan;
import com.saitech.pos.model.DeliveryChallanItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.SessionManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Data Access Object for the Delivery Challan module (Phase 6).
 *
 * <p>All methods operate within the current tenant context set by
 * {@link TenantContext} (RLS-enforced at DB level via V109 policy).</p>
 */
public class DeliveryChallanDAO {

    private static final Logger logger = LoggerFactory.getLogger(DeliveryChallanDAO.class);

    // ── Challan Number Generation ──────────────────────────────────────────

    /**
     * Returns the next sequential challan number for the current financial year.
     * Format: DC/{FY_START}-{FY_END_SHORT}/{seq:04d}
     * e.g.    DC/2024-25/0001
     *
     * Uses a per-tenant, per-FY PostgreSQL sequence created on demand.
     */
    public String getNextChallanNo() throws SQLException {
        int tenantId = TenantContext.getCurrentTenantId();
        int fyStart = getFyStartYear();
        String seqName = String.format("dc_seq_%d_%d", tenantId, fyStart);
        try (Connection conn = DatabaseUtil.getConnection();
             Statement st = conn.createStatement()) {
            // Create sequence on first use (idempotent)
            st.execute("CREATE SEQUENCE IF NOT EXISTS " + seqName + " START 1 INCREMENT 1 MINVALUE 1");
            try (ResultSet rs = st.executeQuery("SELECT nextval('" + seqName + "')")) {
                if (rs.next()) {
                    long seq = rs.getLong(1);
                    return String.format("DC/%d-%02d/%04d", fyStart, (fyStart + 1) % 100, seq);
                }
            }
        }
        throw new SQLException("Failed to generate challan number");
    }

    /** Returns the financial year start year for the current date (Indian FY: Apr–Mar). */
    private static int getFyStartYear() {
        java.time.LocalDate today = java.time.LocalDate.now();
        return today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;
    }

    // ── CRUD ───────────────────────────────────────────────────────────────

    /**
     * Saves a new Delivery Challan header + items in a single transaction.
     * @return generated challan ID, or 0 on failure.
     */
    public int saveChallan(DeliveryChallan challan) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int id = insertChallanHeader(conn, challan);
                if (id > 0) {
                    challan.setId(id);
                    if (challan.getItems() != null) {
                        int sortOrder = 0;
                        for (DeliveryChallanItem item : challan.getItems()) {
                            item.setChallanId(id);
                            item.setSortOrder(++sortOrder);
                            insertChallanItem(conn, item, TenantContext.getCurrentTenantId());
                        }
                    }
                    conn.commit();
                    logger.info("Saved DeliveryChallan id={}, challanNo={}", id, challan.getChallanNo());
                    return id;
                }
                conn.rollback();
                return 0;
            } catch (Exception ex) {
                logger.error("Error saving DeliveryChallan", ex);
                conn.rollback();
                return 0;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException ex) {
            logger.error("DB connection error saving DeliveryChallan", ex);
            return 0;
        }
    }

    private int insertChallanHeader(Connection conn, DeliveryChallan ch) throws SQLException {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = """
            INSERT INTO delivery_challan
              (tenant_id, challan_no, challan_date, challan_type,
               customer_id, customer_name, customer_gstin, ship_to_address,
               transporter_name, vehicle_no, lr_no, dispatch_through,
               status, gst_treatment, place_of_supply,
               total_qty, total_value, notes, created_by)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            RETURNING id
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int i = 1;
            ps.setInt(i++, tenantId);
            ps.setString(i++, ch.getChallanNo());
            ps.setDate(i++, Date.valueOf(ch.getChallanDate() != null ? ch.getChallanDate() : LocalDate.now()));
            ps.setString(i++, ch.getChallanType() != null ? ch.getChallanType() : "APPROVAL");
            setNullableInt(ps, i++, ch.getCustomerId());
            ps.setString(i++, nvl(ch.getCustomerName()));
            ps.setString(i++, ch.getCustomerGstin());
            ps.setString(i++, ch.getShipToAddress());
            ps.setString(i++, ch.getTransporterName());
            ps.setString(i++, ch.getVehicleNo());
            ps.setString(i++, ch.getLrNo());
            ps.setString(i++, ch.getDispatchThrough());
            ps.setString(i++, ch.getStatus() != null ? ch.getStatus() : "DRAFT");
            ps.setString(i++, ch.getGstTreatment());
            ps.setString(i++, ch.getPlaceOfSupply());
            ps.setBigDecimal(i++, ch.getTotalQty() != null ? ch.getTotalQty() : BigDecimal.ZERO);
            ps.setBigDecimal(i++, ch.getTotalValue() != null ? ch.getTotalValue() : BigDecimal.ZERO);
            ps.setString(i++, ch.getNotes());
            com.saitech.pos.model.User __cu = SessionManager.getCurrentUser();
            ps.setString(i++, __cu != null ? nvl(__cu.getUsername(), "system") : "system");
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private void insertChallanItem(Connection conn, DeliveryChallanItem it, int tenantId) throws SQLException {
        String sql = """
            INSERT INTO delivery_challan_item
              (challan_id, tenant_id, item_id, variant_id,
               item_name, variant_name, barcode, hsn_code,
               qty, unit_code, rate, amount, tax_percent,
               invoiced_qty, returned_qty, sort_order)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int i = 1;
            ps.setInt(i++, it.getChallanId());
            ps.setInt(i++, tenantId);
            ps.setInt(i++, it.getItemId());
            setNullableInt(ps, i++, it.getVariantId());
            ps.setString(i++, nvl(it.getItemName()));
            ps.setString(i++, it.getVariantName());
            ps.setString(i++, it.getBarcode());
            ps.setString(i++, it.getHsnCode());
            ps.setBigDecimal(i++, it.getQty() != null ? it.getQty() : BigDecimal.ONE);
            ps.setString(i++, nvl(it.getUnitCode(), "PCS"));
            ps.setBigDecimal(i++, it.getRate() != null ? it.getRate() : BigDecimal.ZERO);
            ps.setBigDecimal(i++, it.getAmount() != null ? it.getAmount() : BigDecimal.ZERO);
            ps.setBigDecimal(i++, it.getTaxPercent() != null ? it.getTaxPercent() : BigDecimal.ZERO);
            ps.setBigDecimal(i++, BigDecimal.ZERO);
            ps.setBigDecimal(i++, BigDecimal.ZERO);
            ps.setInt(i++, it.getSortOrder());
            ps.executeUpdate();
        }
    }

    // ── Queries ────────────────────────────────────────────────────────────

    /**
     * Returns all challans for the current tenant, ordered by date descending.
     */
    public List<DeliveryChallan> getAllChallans() {
        int tenantId = TenantContext.getCurrentTenantId();
        List<DeliveryChallan> list = new ArrayList<>();
        String sql = """
            SELECT id, challan_no, challan_date, challan_type,
                   customer_id, customer_name, customer_gstin, ship_to_address,
                   transporter_name, vehicle_no, lr_no, dispatch_through,
                   status, sale_id, gst_treatment, place_of_supply,
                   total_qty, total_value, notes, created_by,
                   created_at, updated_at, printed_at
              FROM delivery_challan
             WHERE tenant_id = ?
             ORDER BY challan_date DESC, id DESC
            """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) list.add(mapHeader(rs));
            }
        } catch (SQLException ex) {
            logger.error("Error listing delivery challans", ex);
        }
        return list;
    }

    /**
     * Loads a single challan by ID including all its items.
     */
    public DeliveryChallan getChallanById(int id) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = """
            SELECT id, challan_no, challan_date, challan_type,
                   customer_id, customer_name, customer_gstin, ship_to_address,
                   transporter_name, vehicle_no, lr_no, dispatch_through,
                   status, sale_id, gst_treatment, place_of_supply,
                   total_qty, total_value, notes, created_by,
                   created_at, updated_at, printed_at
              FROM delivery_challan
             WHERE tenant_id = ? AND id = ?
            """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    DeliveryChallan dc = mapHeader(rs);
                    dc.setItems(getItemsByChallanId(conn, id, tenantId));
                    return dc;
                }
            }
        } catch (SQLException ex) {
            logger.error("Error loading delivery challan id={}", id, ex);
        }
        return null;
    }

    private List<DeliveryChallanItem> getItemsByChallanId(Connection conn, int challanId, int tenantId)
            throws SQLException {
        List<DeliveryChallanItem> items = new ArrayList<>();
        String sql = """
            SELECT id, challan_id, item_id, variant_id,
                   item_name, variant_name, barcode, hsn_code,
                   qty, unit_code, rate, amount, tax_percent,
                   invoiced_qty, returned_qty, sort_order
              FROM delivery_challan_item
             WHERE challan_id = ? AND tenant_id = ?
             ORDER BY sort_order
            """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, challanId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) items.add(mapItem(rs));
            }
        }
        return items;
    }

    // ── Status Updates ─────────────────────────────────────────────────────

    /**
     * Updates the status of a challan (e.g. DRAFT → DISPATCHED).
     */
    public boolean updateStatus(int challanId, String newStatus) {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE delivery_challan SET status = ?, updated_at = NOW() WHERE id = ? AND tenant_id = ?")) {
            ps.setString(1, newStatus);
            ps.setInt(2, challanId);
            ps.setInt(3, tenantId);
            int rows = ps.executeUpdate();
            logger.info("DeliveryChallan id={} status → {}", challanId, newStatus);
            return rows > 0;
        } catch (SQLException ex) {
            logger.error("Error updating delivery challan status id={}", challanId, ex);
            return false;
        }
    }

    /**
     * Records a print timestamp on the challan.
     */
    public void markPrinted(int challanId) {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE delivery_challan SET printed_at = NOW(), updated_at = NOW() WHERE id = ? AND tenant_id = ?")) {
            ps.setInt(1, challanId);
            ps.setInt(2, tenantId);
            ps.executeUpdate();
        } catch (SQLException ex) {
            logger.error("Error marking challan printed id={}", challanId, ex);
        }
    }

    /**
     * Links a challan to a sale invoice and marks it INVOICED.
     */
    public boolean linkToSale(int challanId, int saleId) {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement("""
                 UPDATE delivery_challan
                    SET sale_id = ?, status = 'INVOICED', updated_at = NOW()
                  WHERE id = ? AND tenant_id = ?
                 """)) {
            ps.setInt(1, saleId);
            ps.setInt(2, challanId);
            ps.setInt(3, tenantId);
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            logger.error("Error linking challan id={} to sale id={}", challanId, saleId, ex);
            return false;
        }
    }

    /**
     * Resolves a sales_invoice.id by its invoice_no for the current tenant.
     * Returns null if no matching active invoice exists.
     */
    public Integer findSaleIdByInvoiceNo(String invoiceNo) {
        if (invoiceNo == null || invoiceNo.isBlank()) return null;
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement("""
                 SELECT id FROM sales_invoice
                  WHERE UPPER(invoice_no) = UPPER(?) AND tenant_id = ?
                    AND UPPER(COALESCE(status, 'ACTIVE')) != 'CANCELLED'
                  LIMIT 1
                 """)) {
            ps.setString(1, invoiceNo.trim());
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : null;
            }
        } catch (SQLException ex) {
            logger.error("Error finding sale invoice by no={}", invoiceNo, ex);
            return null;
        }
    }

    /**
     * Returns total un-invoiced, un-returned units currently out on DISPATCHED /
     * PARTIALLY_INVOICED delivery challans for a given item (and optional variant).
     */
    public BigDecimal getCommittedApprovalQty(int itemId, Integer variantId) {
        int tenantId = TenantContext.getCurrentTenantId();
        boolean filterVariant = variantId != null && variantId > 0;
        String sql = "SELECT COALESCE(SUM(GREATEST(dci.qty - dci.invoiced_qty - dci.returned_qty, 0)), 0) " +
                     "FROM delivery_challan_item dci " +
                     "JOIN delivery_challan dc ON dci.challan_id = dc.id AND dci.tenant_id = dc.tenant_id " +
                     "WHERE dci.tenant_id = ? AND dci.item_id = ? " +
                     (filterVariant ? "AND dci.variant_id = ? " : "") +
                     "AND dc.status IN ('DISPATCHED', 'PARTIALLY_INVOICED')";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, itemId);
            if (filterVariant) {
                ps.setInt(3, variantId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBigDecimal(1) != null ? rs.getBigDecimal(1) : BigDecimal.ZERO;
            }
        } catch (SQLException ex) {
            logger.error("Error computing committed approval qty for itemId={}", itemId, ex);
            return BigDecimal.ZERO;
        }
    }

    /**
     * Returns total units currently out on DISPATCHED / PARTIALLY_INVOICED challans across all items.
     */
    public BigDecimal getTotalDispatchedApprovalQty() {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT COALESCE(SUM(GREATEST(dci.qty - dci.invoiced_qty - dci.returned_qty, 0)), 0) " +
                     "FROM delivery_challan_item dci " +
                     "JOIN delivery_challan dc ON dci.challan_id = dc.id AND dci.tenant_id = dc.tenant_id " +
                     "WHERE dci.tenant_id = ? AND dc.status IN ('DISPATCHED', 'PARTIALLY_INVOICED')";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBigDecimal(1) != null ? rs.getBigDecimal(1) : BigDecimal.ZERO;
            }
        } catch (SQLException ex) {
            logger.error("Error computing total dispatched approval qty", ex);
            return BigDecimal.ZERO;
        }
    }

    // ── Mappers ────────────────────────────────────────────────────────────

    private DeliveryChallan mapHeader(ResultSet rs) throws SQLException {
        DeliveryChallan dc = new DeliveryChallan();
        dc.setId(rs.getInt("id"));
        dc.setChallanNo(rs.getString("challan_no"));
        java.sql.Date d = rs.getDate("challan_date");
        dc.setChallanDate(d != null ? d.toLocalDate() : LocalDate.now());
        dc.setChallanType(rs.getString("challan_type"));
        int custId = rs.getInt("customer_id");
        dc.setCustomerId(rs.wasNull() ? null : custId);
        dc.setCustomerName(rs.getString("customer_name"));
        dc.setCustomerGstin(rs.getString("customer_gstin"));
        dc.setShipToAddress(rs.getString("ship_to_address"));
        dc.setTransporterName(rs.getString("transporter_name"));
        dc.setVehicleNo(rs.getString("vehicle_no"));
        dc.setLrNo(rs.getString("lr_no"));
        dc.setDispatchThrough(rs.getString("dispatch_through"));
        dc.setStatus(rs.getString("status"));
        int saleId = rs.getInt("sale_id");
        dc.setSaleId(rs.wasNull() ? null : saleId);
        dc.setGstTreatment(rs.getString("gst_treatment"));
        dc.setPlaceOfSupply(rs.getString("place_of_supply"));
        dc.setTotalQty(rs.getBigDecimal("total_qty"));
        dc.setTotalValue(rs.getBigDecimal("total_value"));
        dc.setNotes(rs.getString("notes"));
        dc.setCreatedBy(rs.getString("created_by"));
        Timestamp ca = rs.getTimestamp("created_at");
        dc.setCreatedAt(ca != null ? ca.toLocalDateTime() : null);
        Timestamp ua = rs.getTimestamp("updated_at");
        dc.setUpdatedAt(ua != null ? ua.toLocalDateTime() : null);
        Timestamp pa = rs.getTimestamp("printed_at");
        dc.setPrintedAt(pa != null ? pa.toLocalDateTime() : null);
        dc.setItems(new ArrayList<>());
        return dc;
    }

    private DeliveryChallanItem mapItem(ResultSet rs) throws SQLException {
        DeliveryChallanItem it = new DeliveryChallanItem();
        it.setId(rs.getInt("id"));
        it.setChallanId(rs.getInt("challan_id"));
        it.setItemId(rs.getInt("item_id"));
        int varId = rs.getInt("variant_id");
        it.setVariantId(rs.wasNull() ? null : varId);
        it.setItemName(rs.getString("item_name"));
        it.setVariantName(rs.getString("variant_name"));
        it.setBarcode(rs.getString("barcode"));
        it.setHsnCode(rs.getString("hsn_code"));
        it.setQty(rs.getBigDecimal("qty"));
        it.setUnitCode(rs.getString("unit_code"));
        it.setRate(rs.getBigDecimal("rate"));
        it.setAmount(rs.getBigDecimal("amount"));
        it.setTaxPercent(rs.getBigDecimal("tax_percent"));
        it.setInvoicedQty(rs.getBigDecimal("invoiced_qty"));
        it.setReturnedQty(rs.getBigDecimal("returned_qty"));
        it.setSortOrder(rs.getInt("sort_order"));
        return it;
    }

    // ── Utility helpers ────────────────────────────────────────────────────

    private static void setNullableInt(PreparedStatement ps, int idx, Integer val) throws SQLException {
        if (val != null && val > 0) ps.setInt(idx, val);
        else ps.setNull(idx, Types.INTEGER);
    }

    private static String nvl(String s) {
        return s != null ? s : "";
    }

    private static String nvl(String s, String defaultVal) {
        return (s != null && !s.isBlank()) ? s : defaultVal;
    }
}
