package com.saitech.pos.service;

import com.saitech.pos.model.RetailAssistantBill;

import java.util.List;
import java.util.UUID;

/**
 * Transport boundary for the centrally owned Firebase project.
 *
 * <p>The desktop implementation will call trusted Firebase Functions using a
 * short-lived owner token. It must never contain a Firebase Admin credential
 * or query Firestore directly.</p>
 */
public interface RetailAssistantCloudClient {
    List<RetailAssistantBill> listPending(UUID cloudTenantKey) throws RetailAssistantCloudException;

    boolean claim(UUID cloudTenantKey, UUID requestId) throws RetailAssistantCloudException;

    boolean complete(UUID cloudTenantKey, UUID requestId, int localInvoiceId, String localInvoiceNo)
            throws RetailAssistantCloudException;

    boolean reject(UUID cloudTenantKey, UUID requestId, String reason) throws RetailAssistantCloudException;

    boolean retry(UUID cloudTenantKey, UUID requestId) throws RetailAssistantCloudException;

    /** Best-effort removal of completed queue payloads; the local ledger remains authoritative. */
    default int purgeCompleted(UUID cloudTenantKey) throws RetailAssistantCloudException {
        return 0;
    }
}
