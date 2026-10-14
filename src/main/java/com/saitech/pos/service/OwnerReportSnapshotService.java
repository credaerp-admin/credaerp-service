package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.OwnerReportDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.OwnerReportJob;
import com.saitech.pos.util.OwnerReportSettings;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.print.ReportPdfExporter;
import com.saitech.pos.util.print.ReportPrintDocument;
import java.io.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Creates immutable, date-bounded owner-report artifacts outside the UI thread. */
public class OwnerReportSnapshotService {
    private static final Logger log=LoggerFactory.getLogger(OwnerReportSnapshotService.class);
    private final OwnerReportDAO dao=new OwnerReportDAO();
    private static String money(BigDecimal n){ return String.format(Locale.ROOT,"%.2f",n==null?BigDecimal.ZERO:n); }

    public GeneratedSnapshot generate(OwnerReportJob job) throws Exception {
        Files.createDirectories(OwnerReportSettings.artifactDirectory());
        Path dir=OwnerReportSettings.artifactDirectory().resolve("tenant-"+job.tenantId()).resolve(job.businessDate().toString());
        Files.createDirectories(dir);
        List<List<String>> rows=new ArrayList<>();
        rows.add(List.of("SECTION","DETAIL","QUANTITY / COUNT","AMOUNT / TENDER"));
        try(Connection c=DatabaseUtil.getConnection()) {
            int t=job.tenantId(); Timestamp start=Timestamp.valueOf(job.periodStart()), end=Timestamp.valueOf(job.periodEnd());
            addSaleSummary(c,t,start,end,rows); addReturnSummary(c,t,start,end,rows);
            addPurchaseSummary(c,t,start,end,rows); addPaymentSummary(c,t,start,end,rows);
            addSalesDetails(c,t,start,end,rows); addTenderDetails(c,t,start,end,rows);
            addPurchaseDetails(c,t,start,end,rows); addReturnDetails(c,t,start,end,rows);
            addInventorySummary(c,t,rows); addControlSummary(c,t,rows);
        }
        CompanySettings settings=CompanySettingsDAO.getCachedSettings();
        String status=job.provisional()?"PROVISIONAL — DAY CLOSURE NOT COMPLETED":"FINAL";
        List<List<String>> pdfRows=new ArrayList<>();
        for(List<String> r:rows) if(!r.get(0).equals("SECTION")) pdfRows.add(r);
        ReportPrintDocument doc=new ReportPrintDocument("Owner Operations Report — "+status,
                "Easy daily view of purchases, sales, returns and stock alerts", "Owner Operations", "", "",
                job.businessDate()+" ("+job.periodStart()+" to "+job.periodEnd()+")", "Generated automatically; report status: "+status,
                "CredaERP", LocalDateTime.now(), "Business date "+job.businessDate(),
                List.of("Section","Details","Quantity / Count","Amount / Tender"), pdfRows);
        Path pdf=dir.resolve("owner-operations-"+job.businessDate()+"-"+job.id()+".pdf");
        ReportPdfExporter.export(doc,settings,pdf.toFile());
        String hash=sha256(pdf);
        dao.addArtifact(job.id(),"PDF",pdf.toString(),Files.size(pdf),hash,OwnerReportSettings.retentionDays());
        dao.markGenerated(job.id(),hash);
        return new GeneratedSnapshot(job, pdf, hash, status);
    }

    private void addSaleSummary(Connection c,int t,Timestamp s,Timestamp e,List<List<String>> r)throws SQLException{
        one(c,"SELECT COUNT(*),COALESCE(SUM(net_amount),0),COALESCE(SUM(cgst_amount+sgst_amount+igst_amount),0) FROM sales_invoice WHERE tenant_id=? AND invoice_date BETWEEN ? AND ? AND COALESCE(status,'Active') <> 'Cancelled'",t,s,e,"SALES","Invoices",r,0);
        one(c,"SELECT COUNT(*),COALESCE(SUM(net_amount),0) FROM sales_invoice WHERE tenant_id=? AND invoice_date BETWEEN ? AND ? AND COALESCE(status,'Active') <> 'Cancelled'",t,s,e,"SALES","Gross value",r,1);
    }
    private void addReturnSummary(Connection c,int t,Timestamp s,Timestamp e,List<List<String>> r)throws SQLException{
        one(c,"SELECT COUNT(*),COALESCE(SUM(net_amount),0),COALESCE(SUM(refund_amount),0) FROM sales_return WHERE tenant_id=? AND return_date BETWEEN ? AND ?",t,s,e,"RETURNS","Returns",r,0);
    }
    private void addPurchaseSummary(Connection c,int t,Timestamp s,Timestamp e,List<List<String>> r)throws SQLException{
        one(c,"SELECT COUNT(*),COALESCE(SUM(total_amount),0) FROM purchase_invoice WHERE tenant_id=? AND invoice_date BETWEEN ? AND ?",t,s,e,"PROCUREMENT","Purchase invoices",r,0);
        one(c,"SELECT COUNT(*),COALESCE(SUM(total_amount),0) FROM purchase_return WHERE tenant_id=? AND return_date BETWEEN ? AND ? AND COALESCE(financial_impact_applied,FALSE)=TRUE",t,s,e,"PROCUREMENT","Purchase returns",r,0);
    }
    private void addPaymentSummary(Connection c,int t,Timestamp s,Timestamp e,List<List<String>> r)throws SQLException{
        one(c,"SELECT COUNT(*),COALESCE(SUM(amount),0) FROM customer_payment WHERE tenant_id=? AND created_at BETWEEN ? AND ?",t,s,e,"PAYMENTS","Customer collections",r,0);
        one(c,"SELECT COUNT(*),COALESCE(SUM(amount),0) FROM vendor_payment WHERE tenant_id=? AND created_at BETWEEN ? AND ?",t,s,e,"PAYMENTS","Vendor payments",r,0);
    }
    private void addSalesDetails(Connection c,int t,Timestamp s,Timestamp e,List<List<String>> r)throws SQLException{
        query(c,"SELECT COALESCE(i.name,'Unknown item'), SUM(si.quantity+COALESCE(si.free_quantity,0)), SUM(si.net_amount) FROM sales_item si JOIN sales_invoice inv ON inv.id=si.sales_id AND inv.tenant_id=si.tenant_id LEFT JOIN item i ON i.id=si.item_id AND i.tenant_id=si.tenant_id WHERE si.tenant_id=? AND inv.invoice_date BETWEEN ? AND ? AND COALESCE(inv.status,'Active') <> 'Cancelled' GROUP BY i.name ORDER BY SUM(si.net_amount) DESC",t,s,e,"SALES","Medicines/products sold",r);
    }
    private void addTenderDetails(Connection c,int t,Timestamp s,Timestamp e,List<List<String>> r)throws SQLException{
        query(c,"SELECT COALESCE(p.payment_mode,inv.payment_mode,'Other'), COUNT(DISTINCT inv.id), SUM(COALESCE(p.amount,inv.net_amount)) FROM sales_invoice inv LEFT JOIN sales_invoice_payment p ON p.sales_invoice_id=inv.id AND p.tenant_id=inv.tenant_id WHERE inv.tenant_id=? AND inv.invoice_date BETWEEN ? AND ? AND COALESCE(inv.status,'Active') <> 'Cancelled' GROUP BY COALESCE(p.payment_mode,inv.payment_mode,'Other') ORDER BY 3 DESC",t,s,e,"SALES","Sale tender split",r);
    }
    private void addPurchaseDetails(Connection c,int t,Timestamp s,Timestamp e,List<List<String>> r)throws SQLException{
        query(c,"SELECT COALESCE(v.name,'Unknown supplier')||' / '||COALESCE(pi.item_name,i.name,'Unknown item'), SUM(pi.quantity+COALESCE(pi.free_quantity,0)), SUM(pi.net_amount) FROM purchase_item pi JOIN purchase_invoice p ON p.id=pi.purchase_id AND p.tenant_id=pi.tenant_id LEFT JOIN item i ON i.id=pi.item_id AND i.tenant_id=pi.tenant_id LEFT JOIN vendor v ON v.id=p.vendor_id AND v.tenant_id=p.tenant_id WHERE pi.tenant_id=? AND p.invoice_date BETWEEN ? AND ? GROUP BY v.name,COALESCE(pi.item_name,i.name) ORDER BY 3 DESC",t,s,e,"PROCUREMENT","Supplier / medicine procured",r);
    }
    private void addReturnDetails(Connection c,int t,Timestamp s,Timestamp e,List<List<String>> r)throws SQLException{
        query(c,"SELECT COALESCE(i.name,'Unknown item'), SUM((sri.quantity+COALESCE(sri.free_quantity,0))*COALESCE(sri.unit_ratio,1)+COALESCE(sri.loose_quantity,0)), SUM(sri.net_amount) FROM sales_return_item sri JOIN sales_return sr ON sr.id=sri.return_id AND sr.tenant_id=sri.tenant_id LEFT JOIN item i ON i.id=sri.item_id AND i.tenant_id=sri.tenant_id WHERE sri.tenant_id=? AND sr.return_date BETWEEN ? AND ? GROUP BY i.name ORDER BY 3 DESC",t,s,e,"RETURNS","Medicines/products returned",r);
        query(c,"SELECT COALESCE(refund_mode,'Not specified'), COUNT(*), SUM(COALESCE(refund_amount,net_amount)) FROM sales_return WHERE tenant_id=? AND return_date BETWEEN ? AND ? GROUP BY refund_mode ORDER BY 3 DESC",t,s,e,"RETURNS","Return refund split",r);
    }
    private void addInventorySummary(Connection c,int t,List<List<String>> r)throws SQLException{
        one(c,"SELECT COUNT(*),COALESCE(SUM(quantity * purchase_rate),0) FROM item_batch WHERE tenant_id=? AND quantity > 0",t,"INVENTORY","Closing stock",r,0);
        query(c,"SELECT name,current_stock,reorder_level,0 FROM item WHERE tenant_id=? AND is_active=true AND COALESCE(current_stock,0)<=COALESCE(reorder_level,0) ORDER BY current_stock,name",t,"INVENTORY","Low stock / out of stock",r);
        query(c,"SELECT i.name||' (batch '||COALESCE(b.batch_no,'-')||')',b.quantity,0,b.expiry_date FROM item_batch b JOIN item i ON i.id=b.item_id AND i.tenant_id=b.tenant_id WHERE b.tenant_id=? AND b.quantity>0 AND b.expiry_date<=CURRENT_DATE+INTERVAL '90 days' ORDER BY b.expiry_date",t,"INVENTORY","Expiry watch (next 90 days)",r);
    }
    private void addControlSummary(Connection c,int t,List<List<String>> r)throws SQLException{
        one(c,"SELECT COUNT(*) FROM gl_posting_failure WHERE tenant_id=? AND resolved=false",t,"CONTROLS","Unresolved GL failures",r,0);
        one(c,"SELECT COUNT(*) FROM audit_log WHERE tenant_id=? AND created_at >= CURRENT_DATE",t,"CONTROLS","Audit events today",r,0);
        one(c,"SELECT COUNT(*) FROM held_sale WHERE tenant_id=?",t,"CONTROLS","Held sales",r,0);
    }
    private void one(Connection c,String sql,int t,Timestamp s,Timestamp e,String section,String metric,List<List<String>> r,int ignored)throws SQLException{
        try(PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,t);p.setTimestamp(2,s);p.setTimestamp(3,e);try(ResultSet x=p.executeQuery()){if(x.next()) r.add(List.of(section,metric,formatValues(x)));}}
    }
    private void one(Connection c,String sql,int t,String section,String metric,List<List<String>> r,int ignored)throws SQLException{
        try(PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,t);try(ResultSet x=p.executeQuery()){if(x.next()) r.add(List.of(section,metric,formatValues(x)));}}
    }
    private void query(Connection c,String sql,int t,Timestamp s,Timestamp e,String section,String metric,List<List<String>> r)throws SQLException{
        try(PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,t);p.setTimestamp(2,s);p.setTimestamp(3,e);try(ResultSet x=p.executeQuery()){while(x.next())r.add(row(section,metric,x));}}
    }
    private void query(Connection c,String sql,int t,String section,String metric,List<List<String>> r)throws SQLException{
        try(PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,t);try(ResultSet x=p.executeQuery()){while(x.next())r.add(row(section,metric,x));}}
    }
    private List<String> row(String section,String metric,ResultSet x)throws SQLException{
        int n=x.getMetaData().getColumnCount();
        String detail=String.valueOf(x.getObject(1));
        String quantity=n>1?String.valueOf(x.getObject(2)):"";
        String amount=n>2?String.valueOf(x.getObject(3)):"";
        if(n>3) amount += " | " + String.valueOf(x.getObject(4));
        return List.of(section,metric+": "+detail,quantity,amount);
    }
    private String formatValues(ResultSet x)throws SQLException{StringBuilder b=new StringBuilder();for(int i=1;i<=x.getMetaData().getColumnCount();i++){if(i>1)b.append(" | ");Object v=x.getObject(i);b.append(v instanceof BigDecimal?money((BigDecimal)v):String.valueOf(v));}return b.toString();}
    private static String sha256(Path p)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");try(InputStream in=Files.newInputStream(p)){byte[] b=new byte[8192];int n;while((n=in.read(b))>0)d.update(b,0,n);}StringBuilder s=new StringBuilder();for(byte b:d.digest())s.append(String.format("%02x",b));return s.toString();}
    public record GeneratedSnapshot(OwnerReportJob job,Path pdf,String hash,String status){}
}
