# Retail Assistant Firebase Boundary

This directory contains the production Firestore rules for the single Firebase
project owned by CredaERP. It is a transport service, not the source of truth
for invoices or inventory.

The current Spark-compatible implementation uses direct Firebase Auth plus
Firestore client/REST access. Authentication and Firestore rules enforce the
store boundary; no service-account credential is shipped in either client.
The older Functions implementation remains optional reference code and is not
required for the production retail queue.

## Per-client provisioning

The Firebase project is shared, but a CredaERP installation is not a Firebase
tenant by database number. During provisioning, the desktop generates one UUID
the first time Retail Assistant Bills is opened and stores it in the desktop
database as `cloud_tenant_key`. Existing installations reuse the same row; a
restart or license renewal does not generate a new UUID. Use that exact UUID
as the Firebase store document ID and as the Store ID supplied to the
assistant. Never derive it from a business name, GSTIN, phone number, or the
local tenant id.

Use separate Firebase Auth UIDs for owner and assistant accounts. Create the
corresponding membership documents under the generated store UUID. The owner
membership must contain `role: "owner", active: true`; an assistant
membership must contain `role: "assistant", active: true` plus its registered
`deviceId`. Rotate/revoke the UID or membership when a phone is lost. Admin
SDK credentials belong only in the deployment environment, never in either
client.

The assistant submission payload contains the Store ID, request UUID, device
ID, customer details and item lines. Firestore rules compare the Store ID in
the document with the requested store path and compare the assistant UID and
device membership. The payload must never contain an invoice number,
completion status, stock mutation, tax posting or accounting journal.

Claims have a bounded recovery lease. The same owner can resume a claim after
a desktop restart, and another owner can recover a `CLAIMED`/`PROCESSING` bill
after the 15-minute lease expires. The official invoice request UUID remains
the final duplicate-invoice guard if both desktops were interrupted around the
same time.

Before deployment, pin reviewed dependency versions, enable App Check for the
mobile application, create the reviewed membership documents, and deploy from
a controlled operator identity. Do not commit a Firebase service-account JSON
file or put Admin SDK credentials in a client.

Run the rules through the Firebase Emulator Suite with at least two generated
store keys, two owners and two devices before deploying. The test matrix must
prove cross-store reads, creates, updates, deletes, device replay and status
forgery are denied.
