package com.saitech.pos.service;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.dao.OwnerReportDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.OwnerReportSettings;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.Constants;
import java.time.*;
import java.util.concurrent.*;
import org.slf4j.Logger; import org.slf4j.LoggerFactory;

/** Five-minute safety net and startup catch-up for missed owner reports. */
public final class OwnerReportScheduler {
    private static final Logger log=LoggerFactory.getLogger(OwnerReportScheduler.class);
    private static ScheduledExecutorService executor;
    private OwnerReportScheduler(){}
    public static synchronized void start(){
        if(executor!=null&&!executor.isShutdown())return;
        if(!OwnerReportSettings.enabled()) { log.info("Owner reports disabled"); return; }
        executor=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"OwnerReportScheduler");t.setDaemon(true);return t;});
        final int tenantId = TenantContext.getCurrentTenantId();
        executor.scheduleWithFixedDelay(() -> tick(tenantId),10,5,TimeUnit.MINUTES); tick(tenantId);
    }
    private static void tick(int tenantId){
        try{ TenantContext.runWithTenant(tenantId,()->{
            enqueueSafetyNet(); OwnerReportWorker.processDue();
        }); }catch(Exception e){log.warn("Owner report scheduler tick failed: {}",e.getMessage());}
    }
    private static void enqueueSafetyNet(){
        LocalDate today=DayClosureDAO.getBusinessDate();
        LocalDate target=today.minusDays(1);
        LocalDateTime now=LocalDateTime.now();
        LocalDateTime cutoff=target.plusDays(1).atTime(OwnerReportSettings.reportHour(),OwnerReportSettings.reportMinute());
        if(now.isBefore(cutoff))return;
        CompanySettings s=new CompanySettingsDAO().loadSettings();
        LocalDateTime start=target.atTime(6,0), end=target.plusDays(1).atTime(5,59,59);
        try{OwnerReportDAO dao=new OwnerReportDAO();for(String r:OwnerReportSettings.recipients(s.getEmail()))dao.enqueue(target,start,end,null,"SCHEDULED_SAFETY_NET",r,true);}
        catch(Exception e){log.warn("Could not enqueue owner report safety-net: {}",e.getMessage());}
    }
    public static synchronized void stop(){if(executor!=null){executor.shutdownNow();executor=null;}}
}
