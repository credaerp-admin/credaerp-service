# Retail Assistant Security and Tenant Isolation

## Deployment model

CredaERP remains offline-first and single-tenant on each desktop. Firestore is
one centrally owned project used only as a transport queue. It is not the
accounting database and it must not be treated as a shared client-readable
database.

Each installation receives a generated `cloud_tenant_key` stored in the local
CredaERP database. It is never derived from the business name, GSTIN, database
tenant number, phone number, or an assistant-entered value.

Recommended document path:

```text
/stores/{cloudTenantKey}/assistantBills/{requestId}
```

The client must not be allowed to choose `{cloudTenantKey}` freely. A
trusted API or Firebase Callable Function must derive it from the authenticated
store/device binding. The desktop and assistant app should use short-lived
Firebase Auth tokens or a trusted API session; no Firebase Admin/service-account
credential may be embedded in either client.

## Required invariants

1. Every request has a UUID `requestId`; retries are idempotent.
2. Every request is bound to exactly one generated cloud tenant key and one
   registered device.
3. Assistant clients may create provisional bills only. They may not set
   `COMPLETED`, `localInvoiceId`, `localInvoiceNo`, or accounting fields.
4. Only an authenticated owner desktop session may claim, reject, or complete a
   bill.
5. A completed record is retained as an audit tombstone or archived under the
   same store namespace; it is not immediately deleted.
6. The desktop always scopes SQL through `TenantContext`; cloud identity never
   widens the local SQL scope.
7. Product, price, discount, inventory and tax values are revalidated locally
   before official invoice creation.
8. The official invoice stores the provisional `requestId` under the active
   tenant with a unique constraint, so a desktop crash/retry cannot deduct
   stock twice.
9. Cloud acknowledgement is durable and retried separately; a failed network
   acknowledgement never reruns the accounting transaction.

## Firestore rules direction

Rules should deny all access by default and permit only a server-issued claim
such as `store_id == storeId` and a device claim matching the registered
device. Rules must reject client writes to status, completion, invoice, and
owner-only fields. Owner completion should happen through a trusted backend
operation or a desktop-authenticated endpoint with server-side validation.

Before production, deploy rules in a separate Firebase project and run an
automated matrix proving that two stores cannot read, create, update, or delete
each other's documents. The same matrix must cover revoked devices and replayed
request IDs.

The operator provisioning and deployment procedure is documented in
`firebase/DEPLOYMENT.md`; it uses one CredaERP project and per-installation
UUID claims rather than creating a Firebase project per customer.

## Data retention

Store only the structured provisional payload required for conversion. Generate
the provisional PDF locally on the assistant where possible. Remove or archive
completed payloads according to the approved retention policy, while retaining
the request ID, hash, completion result and invoice reference for audit.
