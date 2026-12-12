package com.saitech.pos.service;

import com.saitech.pos.dao.RetailAssistantBillDAO;
import com.saitech.pos.dao.RetailAssistantCloudIdentityDAO;
import com.saitech.pos.model.RetailAssistantBill;
import com.saitech.pos.model.SaleInvoice;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RetailAssistantSyncCoordinatorTest {
    @Test
    void releasesCloudClaimWhenLocalMirrorCannotClaim() throws Exception {
        RetailAssistantCloudClient cloud = mock(RetailAssistantCloudClient.class);
        RetailAssistantBillDAO bills = mock(RetailAssistantBillDAO.class);
        RetailAssistantCloudIdentityDAO identities = mock(RetailAssistantCloudIdentityDAO.class);
        UUID tenantKey = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        when(identities.getOrCreateActiveKey()).thenReturn(tenantKey);
        when(cloud.claim(tenantKey, requestId)).thenReturn(true);
        when(bills.claim(eq(requestId), any())).thenReturn(false);
        when(cloud.retry(tenantKey, requestId)).thenReturn(true);

        RetailAssistantSyncCoordinator coordinator =
                new RetailAssistantSyncCoordinator(cloud, bills, identities);

        assertFalse(coordinator.claim(requestId));
        verify(cloud).retry(tenantKey, requestId);
    }

    @Test
    void cloudAcknowledgementFailureDoesNotLoseLocalCompletion() throws Exception {
        RetailAssistantCloudClient cloud = mock(RetailAssistantCloudClient.class);
        RetailAssistantBillDAO bills = mock(RetailAssistantBillDAO.class);
        RetailAssistantCloudIdentityDAO identities = mock(RetailAssistantCloudIdentityDAO.class);
        UUID tenantKey = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        when(identities.getOrCreateActiveKey()).thenReturn(tenantKey);
        when(bills.markCompleted(requestId, 44, "SALE-44")).thenReturn(true);
        when(cloud.complete(tenantKey, requestId, 44, "SALE-44"))
                .thenThrow(new RetailAssistantCloudException("offline"));

        RetailAssistantSyncCoordinator coordinator = new RetailAssistantSyncCoordinator(cloud, bills, identities);

        assertThrows(RetailAssistantCloudException.class,
                () -> coordinator.acknowledgeCompleted(requestId, 44, "SALE-44"));
        verify(bills).markCompleted(requestId, 44, "SALE-44");
        verify(bills, never()).markCloudAcknowledged(requestId);
    }

    @Test
    void transientConversionFailureMovesRequestBackToRetry() throws Exception {
        RetailAssistantCloudClient cloud = mock(RetailAssistantCloudClient.class);
        RetailAssistantBillDAO bills = mock(RetailAssistantBillDAO.class);
        RetailAssistantCloudIdentityDAO identities = mock(RetailAssistantCloudIdentityDAO.class);
        RetailAssistantBillConversionService conversion = mock(RetailAssistantBillConversionService.class);
        UUID tenantKey = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        RetailAssistantBill bill = RetailAssistantBill.builder().requestId(requestId)
                .status(RetailAssistantBill.STATUS_PROCESSING).build();
        when(identities.getOrCreateActiveKey()).thenReturn(tenantKey);
        when(bills.findByRequestId(requestId)).thenReturn(bill);
        when(conversion.convert(any(), any())).thenThrow(new IllegalStateException("database unavailable"));
        when(bills.markRetry(eq(requestId), anyString())).thenReturn(true);
        when(cloud.retry(tenantKey, requestId)).thenReturn(true);

        RetailAssistantSyncCoordinator coordinator = new RetailAssistantSyncCoordinator(cloud, bills, identities);

        assertThrows(IllegalStateException.class,
                () -> coordinator.convertClaimed(requestId, null, conversion));
        verify(cloud).retry(tenantKey, requestId);
        verify(bills).markRetry(eq(requestId), anyString());
        verify(bills, never()).markRejected(any(), anyString());
    }

    @Test
    void compensatesRemoteRejectionWhenLocalMirrorCannotUpdate() throws Exception {
        RetailAssistantCloudClient cloud = mock(RetailAssistantCloudClient.class);
        RetailAssistantBillDAO bills = mock(RetailAssistantBillDAO.class);
        RetailAssistantCloudIdentityDAO identities = mock(RetailAssistantCloudIdentityDAO.class);
        UUID tenantKey = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        when(identities.getOrCreateActiveKey()).thenReturn(tenantKey);
        when(cloud.reject(tenantKey, requestId, "duplicate request")).thenReturn(true);
        when(bills.markRejected(requestId, "duplicate request")).thenReturn(false);
        when(cloud.retry(tenantKey, requestId)).thenReturn(true);

        RetailAssistantSyncCoordinator coordinator =
                new RetailAssistantSyncCoordinator(cloud, bills, identities);

        assertFalse(coordinator.reject(requestId, "duplicate request"));
        verify(cloud).retry(tenantKey, requestId);
    }
}
