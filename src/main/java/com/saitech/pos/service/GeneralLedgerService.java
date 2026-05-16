package com.saitech.pos.service;

import com.saitech.pos.dao.GlAccountDAO;
import com.saitech.pos.dao.GlVoucherDAO;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.util.SalePaymentUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Double-entry postings (Tally-style) — failures are isolated with a savepoint so core POS/Purchase commits succeed.
 */
public final class GeneralLedgerService {
    private static final Logger logger = LoggerFactory.getLogger(GeneralLedgerService.class);

    private GeneralLedgerService() {
    }

    private static int currentUserId() {
        try {
            return SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1;
        } catch (Exception e) {
            return 1;
        }
    }

    private static int aid(Map<String, Integer> m, String code) {
        Integer id = m.get(code);
        return id != null ? id : -1;
    }

    private static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    public static void tryPostSaleVoucher(Connection conn, SaleInvoice inv, int invoiceId, String invoiceNo) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_sale");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            if (acc.isEmpty() || aid(acc, "SALES_DOM") <= 0) {
                conn.releaseSavepoint(sp);
                return;
            }

            List<GlVoucherDAO.GlLine> lines = new ArrayList<>();
            BigDecimal taxable = z(inv.getTaxableAmount());
            BigDecimal cgst = z(inv.getCgstAmount());
            BigDecimal sgst = z(inv.getSgstAmount());
            BigDecimal igst = z(inv.getIgstAmount());
            BigDecimal bal = z(inv.getBalanceAmount());

            for (SalePayment p : SalePaymentUtil.normalize(inv.getPayments())) {
                if (p == null || p.getAmount() == null || p.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                String mode = p.getPaymentMode() != null ? p.getPaymentMode() : "";
                if ("Credit".equalsIgnoreCase(mode)) {
                    continue;
                }
                int cashBank = "Cash".equalsIgnoreCase(mode) ? aid(acc, "CASH") : aid(acc, "BANK");
                if (cashBank > 0) {
                    lines.add(new GlVoucherDAO.GlLine(cashBank, p.getAmount(), BigDecimal.ZERO, "Sale " + invoiceNo + " " + mode));
                }
            }
            if (bal.compareTo(BigDecimal.ZERO) > 0 && inv.getCustomerId() > 0) {
                int ar = aid(acc, "AR_TRADE");
                if (ar > 0) {
                    lines.add(new GlVoucherDAO.GlLine(ar, bal, BigDecimal.ZERO, "Sale on credit " + invoiceNo));
                }
            }

            int sales = aid(acc, "SALES_DOM");
            if (sales > 0 && taxable.compareTo(BigDecimal.ZERO) > 0) {
                lines.add(new GlVoucherDAO.GlLine(sales, BigDecimal.ZERO, taxable, "Taxable sales " + invoiceNo));
            }
            if (cgst.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_CGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, cgst, "Output CGST"));
            }
            if (sgst.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_SGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, sgst, "Output SGST"));
            }
            if (igst.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_IGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, igst, "Output IGST"));
            }

            BigDecimal cess = BigDecimal.ZERO;
            if (inv.getItems() != null) {
                for (var it : inv.getItems()) {
                    if (it.getCessAmount() != null) {
                        cess = cess.add(it.getCessAmount());
                    }
                }
            }
            if (cess.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_CESS");
                if (a > 0) {
                    lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, cess, "Output CESS"));
                }
            }

            BigDecimal tdr = BigDecimal.ZERO;
            BigDecimal tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            BigDecimal diff = tdr.subtract(tcr);
            if (diff.abs().compareTo(BigDecimal.ZERO) > 0 && diff.abs().compareTo(new BigDecimal("0.05")) <= 0) {
                int rnd = aid(acc, "ROUND_OFF");
                if (rnd > 0) {
                    if (diff.compareTo(BigDecimal.ZERO) > 0) {
                        lines.add(new GlVoucherDAO.GlLine(rnd, BigDecimal.ZERO, diff, "Round-off"));
                    } else {
                        lines.add(new GlVoucherDAO.GlLine(rnd, diff.abs(), BigDecimal.ZERO, "Round-off"));
                    }
                }
            }
            tdr = BigDecimal.ZERO;
            tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            if (tdr.subtract(tcr).abs().compareTo(new BigDecimal("0.0001")) > 0) {
                logger.warn("GL sale voucher still unbalanced {} vs {} for {} — skipping", tdr, tcr, invoiceNo);
                conn.rollback(sp);
                return;
            }

            new GlVoucherDAO().insertVoucherIfAbsent(conn, tenantId, inv.getInvoiceDate().toLocalDate(), "SALE",
                    "Sales invoice " + invoiceNo, "SALE", invoiceId, invoiceNo, currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) {
                    conn.rollback(sp);
                }
            } catch (SQLException ex) {
                logger.error("GL savepoint rollback failed", ex);
            }
            logger.warn("GL sale posting skipped for {}: {}", invoiceNo, e.getMessage());
        }
    }

    public static void tryPostSaleReturnVoucher(Connection conn, SaleReturn sr, int returnId, String returnNo) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_sale_ret");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            if (acc.isEmpty()) {
                conn.releaseSavepoint(sp);
                return;
            }
            LocalDate d = sr.getReturnDate() != null ? sr.getReturnDate().toLocalDate() : LocalDate.now();
            BigDecimal taxable = z(sr.getNetAmount()).subtract(z(sr.getTaxAmount()));
            if (taxable.compareTo(BigDecimal.ZERO) < 0) {
                taxable = BigDecimal.ZERO;
            }
            List<GlVoucherDAO.GlLine> lines = new ArrayList<>();
            int sales = aid(acc, "SALES_DOM");
            if (sales > 0) {
                lines.add(new GlVoucherDAO.GlLine(sales, taxable.max(BigDecimal.ZERO), BigDecimal.ZERO, "Return reversal"));
            }
            if (z(sr.getCgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_CGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(sr.getCgstAmount()), BigDecimal.ZERO, "Output CGST reversal"));
            }
            if (z(sr.getSgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_SGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(sr.getSgstAmount()), BigDecimal.ZERO, "Output SGST reversal"));
            }
            if (z(sr.getIgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_IGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(sr.getIgstAmount()), BigDecimal.ZERO, "Output IGST reversal"));
            }
            BigDecimal cessRet = BigDecimal.ZERO;
            if (sr.getItems() != null) {
                for (var it : sr.getItems()) {
                    if (it.getCessAmount() != null) {
                        cessRet = cessRet.add(z(it.getCessAmount()));
                    }
                }
            }
            if (cessRet.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_CESS");
                if (a > 0) {
                    lines.add(new GlVoucherDAO.GlLine(a, cessRet, BigDecimal.ZERO, "Output CESS reversal"));
                }
            }
            int crAcct = aid(acc, "AR_TRADE");
            if (crAcct <= 0) {
                crAcct = aid(acc, "CASH");
            }
            lines.add(new GlVoucherDAO.GlLine(crAcct, BigDecimal.ZERO, z(sr.getNetAmount()), "Credit customer / refund"));

            BigDecimal tdr = BigDecimal.ZERO;
            BigDecimal tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            BigDecimal diff = tdr.subtract(tcr);
            if (diff.abs().compareTo(BigDecimal.ZERO) > 0 && diff.abs().compareTo(new BigDecimal("0.05")) <= 0) {
                int rnd = aid(acc, "ROUND_OFF");
                if (rnd > 0) {
                    if (diff.compareTo(BigDecimal.ZERO) > 0) {
                        lines.add(new GlVoucherDAO.GlLine(rnd, BigDecimal.ZERO, diff, "Round-off"));
                    } else {
                        lines.add(new GlVoucherDAO.GlLine(rnd, diff.abs(), BigDecimal.ZERO, "Round-off"));
                    }
                }
            }
            tdr = BigDecimal.ZERO;
            tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            if (tdr.subtract(tcr).abs().compareTo(new BigDecimal("0.0001")) > 0) {
                logger.warn("GL sale return unbalanced {} vs {} — skipping", tdr, tcr);
                conn.rollback(sp);
                return;
            }

            GlVoucherDAO vdao = new GlVoucherDAO();
            vdao.insertVoucherIfAbsent(conn, tenantId, d, "SALE_RETURN", "Sales return " + returnNo,
                    "SALE_RETURN", returnId, returnNo, currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
            }
            logger.warn("GL sale return skipped: {}", e.getMessage());
        }
    }

    public static void tryPostPurchaseVoucher(Connection conn, PurchaseInvoice inv, int invoiceId) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_pur");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            if (acc.isEmpty()) {
                conn.releaseSavepoint(sp);
                return;
            }
            LocalDate d = inv.getInvoiceDate();
            BigDecimal net = z(inv.getNetAmount());
            BigDecimal tax = z(inv.getTaxAmount());
            BigDecimal other = z(inv.getOtherCharges());
            BigDecimal base = net.subtract(tax).subtract(other);
            if (base.compareTo(BigDecimal.ZERO) < 0) {
                base = BigDecimal.ZERO;
            }
            List<GlVoucherDAO.GlLine> lines = new ArrayList<>();
            int pur = aid(acc, "PURCHASES");
            if (pur > 0 && base.compareTo(BigDecimal.ZERO) > 0) {
                lines.add(new GlVoucherDAO.GlLine(pur, base, BigDecimal.ZERO, "Purchase " + inv.getInvoiceNo()));
            }
            if (z(inv.getCgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_IN_CGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(inv.getCgstAmount()), BigDecimal.ZERO, "ITC CGST"));
            }
            if (z(inv.getSgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_IN_SGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(inv.getSgstAmount()), BigDecimal.ZERO, "ITC SGST"));
            }
            if (z(inv.getIgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_IN_IGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(inv.getIgstAmount()), BigDecimal.ZERO, "ITC IGST"));
            }
            BigDecimal cessIn = BigDecimal.ZERO;
            if (inv.getItems() != null) {
                for (var it : inv.getItems()) {
                    if (it.getCessAmount() != null) {
                        cessIn = cessIn.add(z(it.getCessAmount()));
                    }
                }
            }
            if (cessIn.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_IN_CESS");
                if (a > 0) {
                    lines.add(new GlVoucherDAO.GlLine(a, cessIn, BigDecimal.ZERO, "ITC CESS"));
                }
            }
            if (other.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "OTHER_PURCHASE_CHARGES");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, other, BigDecimal.ZERO, "Other charges"));
            }
            int ap = aid(acc, "AP_TRADE");
            if (ap > 0) {
                lines.add(new GlVoucherDAO.GlLine(ap, BigDecimal.ZERO, net, "Vendor payable"));
            }
            GlVoucherDAO vdao = new GlVoucherDAO();
            vdao.insertVoucherIfAbsent(conn, tenantId, d, "PURCHASE", "Purchase " + inv.getInvoiceNo(),
                    "PURCHASE", invoiceId, inv.getInvoiceNo(), currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
            }
            logger.warn("GL purchase skipped: {}", e.getMessage());
        }
    }

    public static void tryPostPurchaseReturnVoucher(Connection conn, PurchaseReturn pr, int returnId) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_pur_ret");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            if (acc.isEmpty()) {
                conn.releaseSavepoint(sp);
                return;
            }
            LocalDate d = pr.getReturnDate() != null ? pr.getReturnDate().toLocalDate() : LocalDate.now();
            BigDecimal net = z(pr.getNetAmount());
            BigDecimal tax = z(pr.getTaxAmount());
            BigDecimal base = net.subtract(tax);
            if (base.compareTo(BigDecimal.ZERO) < 0) base = BigDecimal.ZERO;
            List<GlVoucherDAO.GlLine> lines = new ArrayList<>();
            int ap = aid(acc, "AP_TRADE");
            if (ap > 0) {
                lines.add(new GlVoucherDAO.GlLine(ap, net, BigDecimal.ZERO, "Reduce payable"));
            }
            int pur = aid(acc, "PURCHASES");
            if (pur > 0) {
                lines.add(new GlVoucherDAO.GlLine(pur, BigDecimal.ZERO, base, "Purchase reversal"));
            }
            if (z(pr.getCgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_IN_CGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, z(pr.getCgstAmount()), "ITC reversal"));
            }
            if (z(pr.getSgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_IN_SGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, z(pr.getSgstAmount()), "ITC reversal"));
            }
            if (z(pr.getIgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_IN_IGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, z(pr.getIgstAmount()), "ITC reversal"));
            }
            BigDecimal cessRev = BigDecimal.ZERO;
            if (pr.getItems() != null) {
                for (var it : pr.getItems()) {
                    if (it.getCessAmount() != null) {
                        cessRev = cessRev.add(z(it.getCessAmount()));
                    }
                }
            }
            if (cessRev.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_IN_CESS");
                if (a > 0) {
                    lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, cessRev, "ITC CESS reversal"));
                }
            }
            GlVoucherDAO vdao = new GlVoucherDAO();
            vdao.insertVoucherIfAbsent(conn, tenantId, d, "PURCHASE_RETURN", "Purchase return " + pr.getReturnNo(),
                    "PURCHASE_RETURN", returnId, pr.getReturnNo(), currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
            }
            logger.warn("GL purchase return skipped: {}", e.getMessage());
        }
    }

    public static void tryPostCustomerPaymentVoucher(Connection conn, int paymentId, LocalDate paymentDate,
                                                     BigDecimal amount, String receiptNo) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_cust_pay");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            int cash = aid(acc, "CASH");
            int ar = aid(acc, "AR_TRADE");
            if (cash <= 0 || ar <= 0 || amount.compareTo(BigDecimal.ZERO) <= 0) {
                conn.releaseSavepoint(sp);
                return;
            }
            List<GlVoucherDAO.GlLine> lines = List.of(
                    new GlVoucherDAO.GlLine(cash, amount, BigDecimal.ZERO, "Receipt " + receiptNo),
                    new GlVoucherDAO.GlLine(ar, BigDecimal.ZERO, amount, "Customer receipt")
            );
            new GlVoucherDAO().insertVoucherIfAbsent(conn, tenantId, paymentDate, "RECEIPT",
                    "Customer payment " + receiptNo, "CUSTOMER_PAYMENT", paymentId, receiptNo, currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
            }
            logger.warn("GL customer payment skipped: {}", e.getMessage());
        }
    }

    public static void tryPostVendorPaymentVoucher(Connection conn, int paymentId, LocalDate paymentDate,
                                                   BigDecimal amount, String mode) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_ven_pay");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            int bank = "Cash".equalsIgnoreCase(mode) ? aid(acc, "CASH") : aid(acc, "BANK");
            int ap = aid(acc, "AP_TRADE");
            if (bank <= 0 || ap <= 0 || amount.compareTo(BigDecimal.ZERO) <= 0) {
                conn.releaseSavepoint(sp);
                return;
            }
            List<GlVoucherDAO.GlLine> lines = List.of(
                    new GlVoucherDAO.GlLine(ap, amount, BigDecimal.ZERO, "Vendor payment"),
                    new GlVoucherDAO.GlLine(bank, BigDecimal.ZERO, amount, "Payment " + mode)
            );
            new GlVoucherDAO().insertVoucherIfAbsent(conn, tenantId, paymentDate, "PAYMENT",
                    "Vendor payment", "VENDOR_PAYMENT", paymentId, "VPAY-" + paymentId, currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
            }
            logger.warn("GL vendor payment skipped: {}", e.getMessage());
        }
    }
}
