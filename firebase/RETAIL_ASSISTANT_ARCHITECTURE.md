# CredaERP Retail Assistant architecture

## Decision

The Android/iOS Assistant is a Flutter client. It is not a second POS and it
does not write invoices, stock, GST, or accounting entries. It captures a
provisional retail request and submits it to the one Firebase project owned by
CredaERP. The existing desktop application remains the offline-first,
single-tenant accounting system of record.

One Firebase project is safe for all CredaERP customers because every store is
given a new, random `cloud_tenant_key` UUID. That UUID is copied into the
desktop tenant's local identity row and into the Firestore store document and
membership paths:

| Boundary | Required scope | Enforcement |
| --- | --- | --- |
| Flutter outbox | store + registered device | encrypted key namespace containing both identifiers |
| Assistant Auth | one assistant, one store, one device | Firebase UID plus active membership document |
| Owner Auth | one owner, one store | Firebase UID plus active membership document |
| Firestore | store-scoped direct access | membership-aware rules validate every read/write |
| Desktop SQL | original local tenant | every queue/header/line/invoice query uses `TenantContext` and tenant keys |

The client-supplied Store ID is a routing value, never authorization by itself.
Authorization comes from Firebase Auth plus the membership document checked by
Firestore rules. A client cannot choose a different store path, complete
another store's request, or read another store's queue.

The Flutter binary is generic. It contains only public Firebase project
configuration. The assistant enters the Store ID at login; Firebase UID and
membership verification provide the actual store/device binding. No
customer-specific APK/IPA is required.

## End-to-end flow

1. The assistant scans a barcode and enters the MRP, selling price, quantity,
   and any owner-approved discount.
2. The app stores the request in encrypted local storage with one UUID that is
   never regenerated during retries.
3. Firebase Authentication and Firestore rules authenticate the assistant and
   validate the store/device membership before the app writes one
   `stores/{storeId}/assistantBills/{requestId}` document.
4. The owner desktop authenticates as the owner, pulls only its store's
   pending queue, and mirrors it into the tenant-scoped local database.
5. The desktop claims the request before conversion. The owner selects or
   creates the customer/payment decision and the existing `SaleService` creates
   the official invoice.
6. The official invoice stores the assistant request UUID under a unique
   tenant-scoped index. A retry after a desktop crash therefore returns the
   existing invoice instead of posting stock or accounting twice.
7. The desktop acknowledges completion. The cloud payload is retained for a
   bounded period for acknowledgement recovery, then purged only within the
   authenticated store scope. The desktop remains the permanent audit store.

## Failure and recovery rules

- Offline assistant: the encrypted outbox remains pending and retries on
  reconnect/app resume; no invoice is implied.
- Invalid product, changed MRP, or invalid owner decision: the desktop rejects
  the provisional request and records the reason.
- Network failure after local invoice commit: the local row remains completed
  and only the cloud acknowledgement is retried; `SaleService` is not rerun.
- Owner desktop crash during conversion: cloud claim timeout plus invoice
  UUID idempotency permits safe recovery.
- Lost assistant device: disable its Firebase Auth UID or set its store
  membership `active` field to `false`; the old device can no longer submit.
- Firebase outage: the desktop and its official accounting database remain
  usable; only assistant queue synchronization is unavailable.

## Deliberate non-goals

The Assistant does not maintain stock, issue statutory/tax invoices, calculate
final GST from untrusted client totals, or share a global product/customer
database with other stores. Pharmacy workflows, batch/expiry, and medicine
regulatory data are outside this retail phase.
