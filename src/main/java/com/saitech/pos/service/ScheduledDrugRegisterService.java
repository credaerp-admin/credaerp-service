package com.saitech.pos.service;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * ScheduledDrugRegisterService — Enterprise-grade statutory compliance engine.
 *
 * Automatically populates h1_dispensing_register and narcotics_register on every
 * sale, return, cancellation, and exchange event involving Schedule H, H1, or X drugs.
 *
 * LEGAL BASIS:
 *   - Drugs & Cosmetics Rules 1945, Rule 65  (Schedule X / Narcotics)
 *   - Drugs & Cosmetics Rules 1945, Rule 65-A (Schedule H1)
 *   - Schedule H (Rx-only) — mandatory dispensing log
 *
 * DESIGN CONTRACT:
 *   All write methods MUST be called inside the caller's JDBC transaction.
 *   If any register insertion fails, the caller's transaction MUST be rolled back,
 *   ensuring the operational sale/return and the register entry are always in sync.
 */
public class ScheduledDrugRegisterService {

    private static final Logger logger = LoggerFactory.getLogger(ScheduledDrugRegisterService.class);

    /** Schedules that require register population. */
    private static final Set<String> CONTROLLED_SCHEDULES = Set.of("H", "H1", "X");

    /** Schedules routed to narcotics_register. */
    private static final Set<String> NARCOTICS_SCHEDULES = Set.of("X");

    /** Legal retention periods by schedule (years). */
    private static final int RETENTION_H_YEARS  = 3; // ≥ 2 legally; 3 for safety
    private static final int RETENTION_H1_YEARS = 3;
    private static final int RETENTION_X_YEARS  = 5; // ≥ 2 legally; 5 for audit safety

    // ─────────────────────────────────────────────────────────────────────────
    // 1. PRE-SALE VALIDATION
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Validates that an invoice supplying controlled drugs carries all legally
     * mandatory fields. Returns a list of blocking error messages.
     * Empty list = validation passed.
     *
     * @param invoice The sale invoice being processed.
     * @return List of human-readable errors to surface to the operator UI.
     */
    public static List<String> validatePreSale(SaleInvoice invoice) {
        List<String> errors = new ArrayList<>();

        if (invoice == null || invoice.getItems() == null) return errors;

        for (SaleItem item : invoice.getItems()) {
            String schedule = normalizeSchedule(item.getDrugScheduleName());
            if (!CONTROLLED_SCHEDULES.contains(schedule)) continue;

            String prefix = "[" + item.getItemName() + " — Sch." + schedule + "] ";

            if (item.getItemId() <= 0) {
                errors.add(prefix + "Item identity is mandatory for controlled drug dispensing.");
            }

            // Batch number — mandatory for ALL controlled schedules
            if (isBlank(item.getBatchNo())) {
                errors.add(prefix + "Batch number is mandatory for controlled drug dispensing.");
            }

            // Doctor name — mandatory for H, H1, X
            if (isBlank(invoice.getDoctorName())) {
                errors.add(prefix + "Prescribing doctor name is mandatory.");
            }

            if ("H1".equals(schedule) || "X".equals(schedule)) {
                // Patient details — mandatory for H1 and X
                if (isBlank(invoice.getPatientName())) {
                    errors.add(prefix + "Patient name is mandatory for Schedule " + schedule + " dispensing.");
                }
                if (isBlank(invoice.getCustomerAddress())) {
                    errors.add(prefix + "Patient address is mandatory for Schedule " + schedule + " dispensing.");
                }
                // Prescription fields — mandatory for H1 and X
                if (isBlank(invoice.getRxNumber())) {
                    errors.add(prefix + "Prescription (Rx) number is mandatory for Schedule " + schedule + " dispensing.");
                }
                if (invoice.getPrescriptionDate() == null) {
                    errors.add(prefix + "Prescription date is mandatory for Schedule " + schedule + " dispensing.");
                } else if (invoice.getPrescriptionDate().isAfter(LocalDate.now())) {
                    errors.add(prefix + "Prescription date cannot be a future date.");
                }
                // Doctor registration — mandatory for H1 and X
                if (isBlank(invoice.getDoctorRegistrationNo())) {
                    errors.add(prefix + "Doctor MCI registration number is mandatory for Schedule " + schedule + " dispensing.");
                }

                if (!isBlank(invoice.getRxNumber()) && !isBlank(invoice.getPatientName())) {
                    validatePrescriptionEvidenceAndRefillGuard(invoice, item, schedule, prefix, errors);
                }
            }
        }
        return errors;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. SALE — POST REGISTER ENTRIES
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Inserts register entries for all controlled-drug line items in a completed sale.
     * Must be called INSIDE the sale transaction, AFTER the invoice ID is confirmed.
     *
     * @param conn      The active transactional connection.
     * @param invoice   The fully populated SaleInvoice (with items and prescription fields).
     * @param invoiceId The generated sale invoice ID.
     */
    public static void postSaleEntries(Connection conn, SaleInvoice invoice, int invoiceId) throws SQLException {
        if (invoice == null || invoice.getItems() == null) return;
        int tenantId = TenantContext.getCurrentTenantId();

        for (SaleItem item : invoice.getItems()) {
            String schedule = normalizeSchedule(item.getDrugScheduleName());
            if (!CONTROLLED_SCHEDULES.contains(schedule)) continue;

            String auditRef = "SALE:" + invoiceId;
            LocalDate retainedUntil = computeRetention(schedule);

            if (NARCOTICS_SCHEDULES.contains(schedule)) {
                insertNarcoticsEntry(conn, tenantId, invoice, invoiceId, item, "SALE", null, item.getQuantity(), auditRef, retainedUntil);
            } else {
                insertH1Entry(conn, tenantId, invoice, invoiceId, item, "SALE", null, item.getQuantity(), auditRef, retainedUntil);
            }
            if ("H1".equals(schedule) || "X".equals(schedule)) {
                upsertDispenseGuard(conn, tenantId, invoice, invoiceId, item, schedule);
            }

            logger.info("Schedule {} register entry created for item='{}' batch='{}' invoice={}",
                    schedule, item.getItemName(), item.getBatchNo(), invoiceId);
        }

        new AuditDAO().log(conn, "h1_dispensing_register", invoiceId, "INSERT",
                "Statutory register auto-populated for invoice " + invoice.getInvoiceNo());
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. RETURN — POST COUNTER-ENTRIES (negative quantity_net)
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Inserts reversal counter-entries in the registers when a sale return is processed.
     * Original entries are preserved (immutable). Counter-entry quantity_net is negative.
     *
     * @param conn      The active transactional connection.
     * @param ret       The SaleReturn being processed.
     * @param returnId  The generated return ID.
     */
    public static void postReturnReversal(Connection conn, SaleReturn ret, int returnId) throws SQLException {
        if (ret == null || ret.getItems() == null) return;
        int tenantId = TenantContext.getCurrentTenantId();

        // Fetch original invoice's prescription metadata
        SaleInvoice original = fetchPrescriptionMetadata(conn, ret.getSalesId(), tenantId);
        if (original == null) {
            logger.warn("Could not fetch original invoice {} for return reversal register entries.", ret.getSalesId());
            return;
        }

        for (SaleReturnItem retItem : ret.getItems()) {
            String schedule = fetchItemSchedule(conn, retItem.getItemId(), tenantId);
            if (!CONTROLLED_SCHEDULES.contains(schedule)) continue;

            // Build a minimal SaleItem from the return item for re-use of insert helpers
            SaleItem proxy = new SaleItem();
            proxy.setItemId(retItem.getItemId());
            proxy.setItemName(retItem.getItemName() != null ? retItem.getItemName() : "Unknown");
            proxy.setBatchNo(retItem.getBatchNo());
            proxy.setQuantity(retItem.getQuantity());
            proxy.setDrugScheduleName(schedule);

            String auditRef = "RETURN:" + returnId + "←SALE:" + ret.getSalesId();
            LocalDate retainedUntil = computeRetention(schedule);
            int negativeQty = -Math.abs(retItem.getQuantity()); // negative for returns

            if (NARCOTICS_SCHEDULES.contains(schedule)) {
                insertNarcoticsEntry(conn, tenantId, original, ret.getSalesId(), proxy,
                        "RETURN", returnId, negativeQty, auditRef, retainedUntil);
            } else {
                insertH1Entry(conn, tenantId, original, ret.getSalesId(), proxy,
                        "RETURN", returnId, negativeQty, auditRef, retainedUntil);
            }

            logger.info("Schedule {} RETURN counter-entry created for item='{}' returnId={}",
                    schedule, proxy.getItemName(), returnId);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. CANCELLATION — SOFT-VOID ORIGINAL ENTRIES
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Soft-voids all Active register entries for a cancelled invoice.
     * Original rows are marked Voided; a VOID counter-entry is appended for traceability.
     * Physical deletion is blocked at the DB level.
     *
     * @param conn      The active transactional connection.
     * @param invoiceId The invoice being cancelled.
     * @param reason    The cancellation reason.
     * @param userId    The user performing the cancellation.
     */
    public static void postCancellationVoid(Connection conn, int invoiceId, String reason, int userId) throws SQLException {
        int tenantId = TenantContext.getCurrentTenantId();
        String auditRef = "VOID:CANCEL:" + invoiceId;

        // FORENSIC DESIGN NOTE:
        // Registers (h1_dispensing_register, narcotics_register) are protected by the
        // fn_prevent_all_mutation() DB trigger (V46). ALL updates and deletes are blocked
        // at the PostgreSQL level. We therefore NEVER mutate original rows.
        // Instead, we append VOID counter-entries (negative quantity) for full traceability.
        // The original 'Active' row is permanently preserved as the immutable dispensing record.

        // Append VOID counter-entry for H1 entries (if any exist for this invoice)
        int h1Count = countActiveRegisterRows(conn, "h1_dispensing_register", invoiceId, tenantId);
        if (h1Count > 0) {
            appendVoidCounterEntry(conn, tenantId, invoiceId, "H1", reason, userId, auditRef);
            logger.info("Appended VOID counter-entries for {} H1 register rows of cancelled invoice {}", h1Count, invoiceId);
        }

        // Append VOID counter-entry for narcotics entries (if any exist for this invoice)
        int nrCount = countActiveRegisterRows(conn, "narcotics_register", invoiceId, tenantId);
        if (nrCount > 0) {
            appendVoidCounterEntry(conn, tenantId, invoiceId, "X", reason, userId, auditRef);
            logger.info("Appended VOID counter-entries for {} narcotics register rows of cancelled invoice {}", nrCount, invoiceId);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 5. EXCHANGE — VOID OLD + POST NEW ENTRIES
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Handles register entries for a sale exchange:
     * 1. Voids register entries from the original invoice.
     * 2. Posts new entries for the replacement invoice.
     *
     * @param conn              The active transactional connection.
     * @param newInvoice        The replacement invoice.
     * @param newInvoiceId      The new invoice ID.
     * @param originalInvoiceId The original invoice ID being exchanged.
     * @param userId            The user performing the exchange.
     */
    public static void postExchangeEntries(Connection conn, SaleInvoice newInvoice,
                                           int newInvoiceId, int originalInvoiceId, int userId) throws SQLException {
        // Step 1: Void original register entries
        postCancellationVoid(conn, originalInvoiceId,
                "Exchange: replaced by invoice " + newInvoiceId, userId);

        // Step 2: Post new register entries for replacement invoice
        // Mark audit_ref to trace exchange linkage
        if (newInvoice != null && newInvoice.getItems() != null) {
            int tenantId = TenantContext.getCurrentTenantId();
            for (SaleItem item : newInvoice.getItems()) {
                String schedule = normalizeSchedule(item.getDrugScheduleName());
                if (!CONTROLLED_SCHEDULES.contains(schedule)) continue;

                String auditRef = "EXCHANGE:" + originalInvoiceId + "→" + newInvoiceId;
                LocalDate retainedUntil = computeRetention(schedule);

                if (NARCOTICS_SCHEDULES.contains(schedule)) {
                    insertNarcoticsEntry(conn, tenantId, newInvoice, newInvoiceId, item,
                            "EXCHANGE", originalInvoiceId, item.getQuantity(), auditRef, retainedUntil);
                } else {
                    insertH1Entry(conn, tenantId, newInvoice, newInvoiceId, item,
                            "EXCHANGE", originalInvoiceId, item.getQuantity(), auditRef, retainedUntil);
                }
                logger.info("Schedule {} EXCHANGE entry posted for new invoice={} item='{}'",
                        schedule, newInvoiceId, item.getItemName());
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // PRIVATE HELPERS — INSERT INTO h1_dispensing_register
    // ─────────────────────────────────────────────────────────────────────────

    private static void insertH1Entry(Connection conn, int tenantId, SaleInvoice invoice,
                                       int invoiceId, SaleItem item, String eventType,
                                       Integer sourceReturnId, int quantityNet,
                                       String auditRef, LocalDate retainedUntil) throws SQLException {
        String sql = "INSERT INTO h1_dispensing_register (" +
                "sale_invoice_id, item_id, item_name, batch_no, quantity, quantity_net, " +
                "customer_id, customer_name, customer_phone, customer_address, " +
                "doctor_name, doctor_registration_no, " +
                "rx_number, prescription_date, patient_name, patient_age, patient_gender, " +
                "drug_schedule_name, event_type, source_return_id, " +
                "audit_ref, retained_until, record_status, " +
                "dispensed_by, dispensed_at, tenant_id" +
                ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'Active',?,NOW(),?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            setNullableInt(ps, 2, item.getItemId() > 0 ? item.getItemId() : null);
            ps.setString(3, item.getItemName());
            ps.setString(4, item.getBatchNo());
            ps.setInt(5, Math.abs(quantityNet));
            ps.setInt(6, quantityNet);
            setNullableInt(ps, 7, invoice.getCustomerId() > 0 ? invoice.getCustomerId() : null);
            ps.setString(8, firstNonNull(invoice.getPatientName(), invoice.getCustomerName()));
            ps.setString(9, invoice.getCustomerPhone());
            ps.setString(10, invoice.getCustomerAddress());
            ps.setString(11, invoice.getDoctorName());
            ps.setString(12, invoice.getDoctorRegistrationNo());
            ps.setString(13, invoice.getRxNumber());
            setNullableDate(ps, 14, invoice.getPrescriptionDate());
            ps.setString(15, invoice.getPatientName());
            setNullableInt(ps, 16, invoice.getPatientAge() > 0 ? invoice.getPatientAge() : null);
            ps.setString(17, invoice.getPatientGender());
            ps.setString(18, normalizeSchedule(item.getDrugScheduleName()));
            ps.setString(19, eventType);
            setNullableInt(ps, 20, sourceReturnId);
            ps.setString(21, auditRef);
            ps.setDate(22, Date.valueOf(retainedUntil));
            ps.setInt(23, invoice.getCreatedBy());
            ps.setInt(24, tenantId);
            ps.executeUpdate();
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // PRIVATE HELPERS — INSERT INTO narcotics_register
    // ─────────────────────────────────────────────────────────────────────────

    private static void insertNarcoticsEntry(Connection conn, int tenantId, SaleInvoice invoice,
                                              int invoiceId, SaleItem item, String eventType,
                                              Integer sourceReturnId, int quantityNet,
                                              String auditRef, LocalDate retainedUntil) throws SQLException {
        String sql = "INSERT INTO narcotics_register (" +
                "sale_invoice_id, item_id, item_name, batch_no, quantity, quantity_net, " +
                "customer_id, customer_name, customer_address, " +
                "doctor_name, doctor_registration_no, doctor_address, prescription_date, " +
                "rx_number, patient_name, patient_age, patient_gender, " +
                "drug_schedule_name, event_type, source_return_id, " +
                "audit_ref, retained_until, record_status, " +
                "dispensed_by, dispensed_at, tenant_id" +
                ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'Active',?,NOW(),?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            setNullableInt(ps, 2, item.getItemId() > 0 ? item.getItemId() : null);
            ps.setString(3, item.getItemName());
            ps.setString(4, item.getBatchNo());
            ps.setInt(5, Math.abs(quantityNet));
            ps.setInt(6, quantityNet);
            setNullableInt(ps, 7, invoice.getCustomerId() > 0 ? invoice.getCustomerId() : null);
            ps.setString(8, firstNonNull(invoice.getPatientName(), invoice.getCustomerName()));
            ps.setString(9, invoice.getCustomerAddress());
            ps.setString(10, invoice.getDoctorName());
            ps.setString(11, invoice.getDoctorRegistrationNo());
            ps.setString(12, invoice.getDoctorAddress());
            setNullableDate(ps, 13, invoice.getPrescriptionDate());
            ps.setString(14, invoice.getRxNumber());
            ps.setString(15, invoice.getPatientName());
            setNullableInt(ps, 16, invoice.getPatientAge() > 0 ? invoice.getPatientAge() : null);
            ps.setString(17, invoice.getPatientGender());
            ps.setString(18, "X");
            ps.setString(19, eventType);
            setNullableInt(ps, 20, sourceReturnId);
            ps.setString(21, auditRef);
            ps.setDate(22, Date.valueOf(retainedUntil));
            ps.setInt(23, invoice.getCreatedBy());
            ps.setInt(24, tenantId);
            ps.executeUpdate();
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // PRIVATE HELPERS — VOID COUNTER-ENTRY APPEND
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Appends a VOID counter-entry row (negative quantity_net) for each Active
     * register row belonging to the given invoice. The original row is NEVER mutated
     * (immutability guarantee enforced by PostgreSQL trigger fn_prevent_all_mutation).
     * The VOID counter-entry makes the net dispensed quantity zero for accounting purposes.
     */
    private static void appendVoidCounterEntry(Connection conn, int tenantId, int invoiceId,
                                               String scheduleName, String reason,
                                               int userId, String auditRef) throws SQLException {
        if (NARCOTICS_SCHEDULES.contains(scheduleName)) {
            // Insert one VOID counter-row per original Active narcotics row
            String sql = "INSERT INTO narcotics_register " +
                    "(sale_invoice_id, item_id, item_name, batch_no, quantity, quantity_net, " +
                    "drug_schedule_name, event_type, audit_ref, retained_until, " +
                    "record_status, void_reason, voided_at, dispensed_by, dispensed_at, tenant_id) " +
                    "SELECT sale_invoice_id, item_id, item_name, batch_no, quantity, -quantity, " +
                    "drug_schedule_name, 'VOID', ?, " +
                    "CURRENT_DATE + INTERVAL '5 years', 'Active', ?, NOW(), ?, NOW(), ? " +
                    "FROM narcotics_register " +
                    "WHERE sale_invoice_id = ? AND tenant_id = ? AND record_status = 'Active' " +
                    "AND event_type NOT IN ('VOID','RETURN')";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, auditRef);
                ps.setString(2, reason);
                ps.setInt(3, userId);
                ps.setInt(4, tenantId);
                ps.setInt(5, invoiceId);
                ps.setInt(6, tenantId);
                ps.executeUpdate();
            }
        } else {
            // Insert one VOID counter-row per original Active H1 row
            String sql = "INSERT INTO h1_dispensing_register " +
                    "(sale_invoice_id, item_id, item_name, batch_no, quantity, quantity_net, " +
                    "drug_schedule_name, event_type, audit_ref, retained_until, " +
                    "record_status, void_reason, voided_at, dispensed_by, dispensed_at, tenant_id) " +
                    "SELECT sale_invoice_id, item_id, item_name, batch_no, quantity, -quantity, " +
                    "drug_schedule_name, 'VOID', ?, " +
                    "CURRENT_DATE + INTERVAL '3 years', 'Active', ?, NOW(), ?, NOW(), ? " +
                    "FROM h1_dispensing_register " +
                    "WHERE sale_invoice_id = ? AND tenant_id = ? AND record_status = 'Active' " +
                    "AND event_type NOT IN ('VOID','RETURN')";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, auditRef);
                ps.setString(2, reason);
                ps.setInt(3, userId);
                ps.setInt(4, tenantId);
                ps.setInt(5, invoiceId);
                ps.setInt(6, tenantId);
                ps.executeUpdate();
            }
        }
    }

    /** Counts Active (non-voided, non-returned) register rows for a given invoice. */
    private static int countActiveRegisterRows(Connection conn, String tableName, int invoiceId, int tenantId) throws SQLException {
        // tableName is always a controlled literal from within this class — safe
        String sql = "SELECT COUNT(*) FROM " + tableName +
                " WHERE sale_invoice_id = ? AND tenant_id = ? AND record_status = 'Active'" +
                " AND event_type NOT IN ('VOID','RETURN')";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // PRIVATE HELPERS — DATA RESOLUTION
    // ─────────────────────────────────────────────────────────────────────────

    /** Fetches prescription metadata from the original sales_invoice for return processing. */
    private static SaleInvoice fetchPrescriptionMetadata(Connection conn, int invoiceId, int tenantId) throws SQLException {
        String sql = "SELECT s.customer_id, c.name as customer_name, c.phone as customer_phone, c.address as customer_address, " +
                "s.doctor_name, d.registration_no as doctor_registration_no, s.rx_number, s.prescription_date, " +
                "s.patient_name, s.patient_age, s.patient_gender, s.created_by " +
                "FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id AND s.tenant_id = c.tenant_id " +
                "LEFT JOIN doctor d ON s.doctor_id = d.id " +
                "WHERE s.id = ? AND s.tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    SaleInvoice inv = new SaleInvoice();
                    inv.setId(invoiceId);
                    inv.setCustomerId(rs.getInt("customer_id"));
                    inv.setCustomerName(JdbcUtil.safeGetString(rs, "customer_name"));
                    inv.setCustomerPhone(JdbcUtil.safeGetString(rs, "customer_phone"));
                    inv.setCustomerAddress(JdbcUtil.safeGetString(rs, "customer_address"));
                    inv.setDoctorName(JdbcUtil.safeGetString(rs, "doctor_name"));
                    inv.setDoctorRegistrationNo(JdbcUtil.safeGetString(rs, "doctor_registration_no"));
                    inv.setRxNumber(JdbcUtil.safeGetString(rs, "rx_number"));
                    inv.setPrescriptionDate(JdbcUtil.safeGetLocalDate(rs, "prescription_date"));
                    inv.setPatientName(JdbcUtil.safeGetString(rs, "patient_name"));
                    inv.setPatientAge(rs.getInt("patient_age"));
                    inv.setPatientGender(JdbcUtil.safeGetString(rs, "patient_gender"));
                    inv.setCreatedBy(rs.getInt("created_by"));
                    return inv;
                }
            }
        }
        return null;
    }

    /** Looks up the drug schedule name for a given item_id from item master. */
    private static String fetchItemSchedule(Connection conn, int itemId, int tenantId) throws SQLException {
        if (itemId <= 0) return "";
        String sql = "SELECT ds.name FROM item i " +
                "JOIN drug_schedule ds ON ds.id = i.drug_schedule_id AND ds.tenant_id = i.tenant_id " +
                "WHERE i.id = ? AND i.tenant_id = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return normalizeSchedule(rs.getString("name"));
            }
        }
        return "";
    }

    /** Normalises schedule name to upper-case trimmed form. */
    private static String normalizeSchedule(String raw) {
        if (raw == null || raw.isBlank()) return "";
        return raw.trim().toUpperCase();
    }

    private static LocalDate computeRetention(String schedule) {
        int years = switch (schedule) {
            case "X"  -> RETENTION_X_YEARS;
            case "H1" -> RETENTION_H1_YEARS;
            default   -> RETENTION_H_YEARS;
        };
        return LocalDate.now().plusYears(years);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String firstNonNull(String a, String b) {
        return (a != null && !a.isBlank()) ? a : b;
    }

    private static void setNullableInt(PreparedStatement ps, int idx, Integer val) throws SQLException {
        if (val != null) ps.setInt(idx, val);
        else ps.setNull(idx, java.sql.Types.INTEGER);
    }

    private static void setNullableDate(PreparedStatement ps, int idx, LocalDate date) throws SQLException {
        if (date != null) ps.setDate(idx, Date.valueOf(date));
        else ps.setNull(idx, java.sql.Types.DATE);
    }

    private static void validatePrescriptionEvidenceAndRefillGuard(SaleInvoice invoice, SaleItem item,
                                                                    String schedule, String prefix,
                                                                    List<String> errors) {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection()) {
            if (!hasPrescriptionAttachment(conn, tenantId, schedule, invoice)) {
                errors.add(prefix + "Hashed prescription attachment is mandatory before Schedule " + schedule + " dispensing.");
            }
            if (item.getItemId() > 0 && refillLimitReached(conn, tenantId, schedule, invoice, item)) {
                errors.add(prefix + "Duplicate/refill limit reached for this Rx, patient, and medicine.");
            }
        } catch (SQLException e) {
            logger.error("Controlled drug pre-sale validation failed", e);
            errors.add(prefix + "Controlled-drug compliance validation failed; sale is blocked until evidence store is available.");
        }
    }

    private static boolean hasPrescriptionAttachment(Connection conn, int tenantId, String schedule,
                                                     SaleInvoice invoice) throws SQLException {
        String sql = """
                SELECT 1
                FROM prescription_attachment
                WHERE tenant_id = ?
                  AND schedule_code = ?
                  AND rx_number = ?
                  AND lower(trim(patient_name)) = ?
                LIMIT 1
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, schedule);
            ps.setString(3, invoice.getRxNumber());
            ps.setString(4, normalizePatientKey(invoice));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static boolean refillLimitReached(Connection conn, int tenantId, String schedule,
                                              SaleInvoice invoice, SaleItem item) throws SQLException {
        String sql = """
                SELECT dispense_count, max_refills
                FROM controlled_drug_dispense_guard
                WHERE tenant_id = ?
                  AND schedule_code = ?
                  AND rx_number = ?
                  AND patient_key = ?
                  AND item_id = ?
                  AND status = 'ACTIVE'
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, schedule);
            ps.setString(3, invoice.getRxNumber());
            ps.setString(4, normalizePatientKey(invoice));
            ps.setInt(5, item.getItemId());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt("dispense_count") >= rs.getInt("max_refills") + 1;
            }
        }
    }

    private static void upsertDispenseGuard(Connection conn, int tenantId, SaleInvoice invoice,
                                            int invoiceId, SaleItem item, String schedule) throws SQLException {
        String sql = """
                INSERT INTO controlled_drug_dispense_guard
                    (tenant_id, schedule_code, rx_number, patient_key, doctor_reg_no,
                     item_id, first_invoice_id, last_invoice_id, dispense_count,
                     quantity_total, max_refills, last_dispensed_at, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, ?, 0, CURRENT_TIMESTAMP, 'ACTIVE')
                ON CONFLICT (tenant_id, schedule_code, rx_number, patient_key, item_id)
                DO UPDATE SET
                    last_invoice_id = EXCLUDED.last_invoice_id,
                    dispense_count = controlled_drug_dispense_guard.dispense_count + 1,
                    quantity_total = controlled_drug_dispense_guard.quantity_total + EXCLUDED.quantity_total,
                    doctor_reg_no = COALESCE(EXCLUDED.doctor_reg_no, controlled_drug_dispense_guard.doctor_reg_no),
                    last_dispensed_at = CURRENT_TIMESTAMP
                WHERE controlled_drug_dispense_guard.dispense_count < controlled_drug_dispense_guard.max_refills + 1
                  AND controlled_drug_dispense_guard.status = 'ACTIVE'
                RETURNING dispense_count
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, schedule);
            ps.setString(3, invoice.getRxNumber());
            ps.setString(4, normalizePatientKey(invoice));
            ps.setString(5, invoice.getDoctorRegistrationNo());
            ps.setInt(6, item.getItemId());
            ps.setInt(7, invoiceId);
            ps.setInt(8, invoiceId);
            ps.setInt(9, Math.max(item.getTotalPieces(), item.getQuantity()));
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Duplicate/refill limit reached for RX " + invoice.getRxNumber()
                            + ", schedule " + schedule + ", item " + item.getItemId());
                }
            }
        }
    }

    private static String normalizePatientKey(SaleInvoice invoice) {
        String patient = firstNonNull(invoice.getPatientName(), invoice.getCustomerName());
        return patient == null ? "" : patient.trim().toLowerCase();
    }
}
