package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.OwnerReportDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.OwnerReportJob;
import com.saitech.pos.util.OwnerReportSettings;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger; import org.slf4j.LoggerFactory;

/** Processes the PostgreSQL outbox. SMTP failures never affect POS transactions. */
public final class OwnerReportWorker {
    private static final Logger log=LoggerFactory.getLogger(OwnerReportWorker.class);
    private static final AtomicBoolean running=new AtomicBoolean(false);
    private static final OwnerReportDAO dao=new OwnerReportDAO();
    private OwnerReportWorker(){}
    public static void processDue(){
        if(!OwnerReportSettings.enabled() || !running.compareAndSet(false,true))return;
        try{
            for(OwnerReportJob job:dao.claimDue(2)) process(job);
        }catch(Exception e){log.warn("Owner report outbox poll failed: {}",e.getMessage());}
        finally{running.set(false);}
    }
    private static void process(OwnerReportJob job){
        int attempt=job.retryCount()+1;
        try{
            OwnerReportSnapshotService.GeneratedSnapshot g=new OwnerReportSnapshotService().generate(job); dao.markSending(job.id());
            String subject=(job.provisional()?"PROVISIONAL":"FINAL")+" Owner Operations Report — "+job.businessDate();
            String body="Your daily operations report for "+job.businessDate()+" is attached as a PDF.\n\nStatus: "+g.status()+"\n\nIt includes purchases, sales, tender-wise collections, returns, expiry alerts, and low/out-of-stock items.";
            new SmtpEmailTransport().send("owner-report-"+job.tenantId()+"-"+job.businessDate()+"-"+job.provisional(),job.recipient(),subject,body,List.of(g.pdf()));
            dao.recordAttempt(job.id(),attempt,"SENT",null,"SMTP accepted message"); dao.markSent(job.id());
        }catch(SmtpEmailTransport.PermanentEmailException e){ fail(job,attempt,"PERMANENT",e); }
        catch(Exception e){ fail(job,attempt,"RETRYABLE",e); }
    }
    private static void fail(OwnerReportJob j,int attempt,String code,Exception e){
        try{String msg=safe(e.getMessage());dao.recordAttempt(j.id(),attempt,"FAILED",code,msg);if("PERMANENT".equals(code)||attempt>=12)dao.markFailed(j.id(),msg);else dao.markRetry(j.id(),attempt,LocalDateTime.now().plus(OwnerReportSettings.retryDelay(attempt)),msg);}catch(Exception x){log.error("Could not persist owner report failure job={}",j.id(),x);}}
    private static String safe(String s){if(s==null)return "unknown error";return s.length()>500?s.substring(0,500):s;}
}
