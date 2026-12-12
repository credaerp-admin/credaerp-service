package com.saitech.pos.service;

import com.saitech.pos.dao.RetailAssistantBillDAO;
import com.saitech.pos.dao.RetailAssistantCloudIdentityDAO;
import com.saitech.pos.model.RetailAssistantBill;
import com.saitech.pos.model.SaleInvoice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Pulls business-neutral provisional bills into the offline desktop database.
 *
 * <p>Cloud availability is optional. A failed pull leaves the local accounting
 * database untouched. Official invoice creation remains a separate owner
 * action; this coordinator only mirrors and advances queue state.</p>
 */
public class RetailAssistantSyncCoordinator {
    private static final Logger logger = LoggerFactory.getLogger(RetailAssistantSyncCoordinator.class);

    public record PullResult(int received, int imported, int skipped, int failed) {
    }

    private final RetailAssistantCloudClient cloudClient;
    private final RetailAssistantBillDAO billDAO;
    private final RetailAssistantCloudIdentityDAO identityDAO;

    public RetailAssistantSyncCoordinator(RetailAssistantCloudClient cloudClient) {
        this(cloudClient, new RetailAssistantBillDAO(), new RetailAssistantCloudIdentityDAO());
    }

    public RetailAssistantSyncCoordinator(RetailAssistantCloudClient cloudClient,
                                          RetailAssistantBillDAO billDAO,
                                          RetailAssistantCloudIdentityDAO identityDAO) {
        if (cloudClient == null || billDAO == null || identityDAO == null) {
            throw new IllegalArgumentException("Cloud client, bill DAO and identity DAO are required");
        }
        this.cloudClient = cloudClient;
        this.billDAO = billDAO;
        this.identityDAO = identityDAO;
    }

    public PullResult pullPending() throws RetailAssistantCloudException {
        UUID cloudTenantKey = identityDAO.getOrCreateActiveKey();
        List<RetailAssistantBill> remoteBills = cloudClient.listPending(cloudTenantKey);
        int imported = 0;
        int skipped = 0;
        int failed = 0;
        for (RetailAssistantBill bill : remoteBills) {
            if (bill == null || bill.getRequestId() == null) {
                failed++;
                continue;
            }
            try {
                if (billDAO.upsertImported(bill, cloudTenantKey)) imported++;
                else skipped++;
            } catch (RuntimeException ex) {
                failed++;
                logger.warn("Could not mirror assistant bill {}", bill.getRequestId(), ex);
            }
        }
        try {
            cloudClient.purgeCompleted(cloudTenantKey);
        } catch (RetailAssistantCloudException cleanupFailure) {
            // Queue cleanup must never prevent new pending bills from reaching
            // the owner. The next sync will retry the bounded purge.
            logger.info("Completed assistant queue cleanup deferred", cleanupFailure);
        }
        return new PullResult(remoteBills.size(), imported, skipped, failed);
    }

    /** Claims remotely first, then locally, so another desktop cannot process the same bill. */
    public boolean claim(UUID requestId) throws RetailAssistantCloudException {
        UUID cloudTenantKey = identityDAO.getOrCreateActiveKey();
        if (!cloudClient.claim(cloudTenantKey, requestId)) return false;
        if (billDAO.claim(requestId, LocalDateTime.now())) return true;

        // Do not leave a cloud bill stranded in CLAIMED when the local mirror
        // disappeared, was already claimed, or failed its conditional update.
        // The retry call is best-effort; the original local failure is still
        // returned to the caller so it can be diagnosed and retried safely.
        try {
            cloudClient.retry(cloudTenantKey, requestId);
        } catch (RetailAssistantCloudException compensationFailure) {
            logger.error("Could not release cloud claim for {} after local claim failed", requestId,
                    compensationFailure);
        }
        return false;
    }

    /**
     * A local invoice is marked before the remote acknowledgement. If the
     * network fails, the completed local row remains available for a later
     * acknowledgement retry and is never re-invoiced.
     */
    public boolean acknowledgeCompleted(UUID requestId, int localInvoiceId, String localInvoiceNo)
            throws RetailAssistantCloudException {
        UUID cloudTenantKey = identityDAO.getOrCreateActiveKey();
        if (!billDAO.markCompleted(requestId, localInvoiceId, localInvoiceNo)) return false;
        boolean acknowledged = cloudClient.complete(cloudTenantKey, requestId, localInvoiceId, localInvoiceNo);
        if (acknowledged) billDAO.markCloudAcknowledged(requestId);
        return acknowledged;
    }

    /** Retries only cloud acknowledgements; it never re-runs SaleService. */
    public int retryCompletedCloudAcknowledgements(int limit) throws RetailAssistantCloudException {
        UUID cloudTenantKey = identityDAO.getOrCreateActiveKey();
        int acknowledged = 0;
        for (RetailAssistantBill bill : billDAO.findCompletedNeedingCloudAck(limit)) {
            if (bill.getLocalInvoiceId() != null && cloudClient.complete(cloudTenantKey, bill.getRequestId(),
                    bill.getLocalInvoiceId(), bill.getLocalInvoiceNo())) {
                if (billDAO.markCloudAcknowledged(bill.getRequestId())) acknowledged++;
            }
        }
        return acknowledged;
    }

    public boolean reject(UUID requestId, String reason) throws RetailAssistantCloudException {
        UUID cloudTenantKey = identityDAO.getOrCreateActiveKey();
        // Make the remote queue terminal first. If the local mirror cannot
        // follow, compensate by reopening the remote request so it cannot
        // disappear from the owner's actionable queue.
        if (!cloudClient.reject(cloudTenantKey, requestId, reason)) return false;
        if (billDAO.markRejected(requestId, reason)) return true;
        try {
            cloudClient.retry(cloudTenantKey, requestId);
        } catch (RetailAssistantCloudException compensationFailure) {
            logger.error("Could not compensate remote rejection for {}", requestId, compensationFailure);
        }
        return false;
    }

    public boolean retry(UUID requestId) throws RetailAssistantCloudException {
        UUID cloudTenantKey = identityDAO.getOrCreateActiveKey();
        if (!billDAO.markRetry(requestId, "Owner requested retry")) return false;
        return cloudClient.retry(cloudTenantKey, requestId);
    }

    /**
     * Converts an already claimed request through the official SaleService.
     * Business/catalog/payment failures become a permanent rejection; database
     * or other unexpected failures remain retryable. The invoice carries the
     * request UUID, so a crash after commit is safe to retry.
     */
    public SaleInvoice convertClaimed(UUID requestId,
                                      RetailAssistantConversionDecision decision,
                                      RetailAssistantBillConversionService conversionService)
            throws RetailAssistantCloudException {
        RetailAssistantBill bill = billDAO.findByRequestId(requestId);
        if (bill == null) throw new IllegalArgumentException("Assistant bill is not present locally");
        if (RetailAssistantBill.STATUS_COMPLETED.equals(bill.getStatus())) {
            throw new IllegalStateException("Assistant bill is already completed");
        }
        if (RetailAssistantBill.STATUS_CLAIMED.equals(bill.getStatus()) && !billDAO.markProcessing(requestId)) {
            throw new IllegalStateException("Assistant bill could not be moved to processing");
        }
        if (!RetailAssistantBill.STATUS_PROCESSING.equals(bill.getStatus())
                && !RetailAssistantBill.STATUS_CLAIMED.equals(bill.getStatus())) {
            throw new IllegalStateException("Assistant bill must be claimed before conversion");
        }
        try {
            SaleInvoice invoice = conversionService.convert(bill, decision);
            if (!acknowledgeCompleted(requestId, invoice.getId(), invoice.getInvoiceNo())) {
                throw new RetailAssistantCloudException("Official invoice created but queue acknowledgement failed");
            }
            return invoice;
        } catch (IllegalArgumentException | SecurityException businessFailure) {
            reject(requestId, businessFailure.getMessage());
            throw businessFailure;
        } catch (RuntimeException transientFailure) {
            retry(requestId);
            throw transientFailure;
        }
    }
}
