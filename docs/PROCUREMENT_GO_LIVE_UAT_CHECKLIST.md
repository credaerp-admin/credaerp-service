# Procurement Go-Live UAT Checklist

Run this checklist on a production-like PostgreSQL database with one pharmacy tenant and one retail/apparel tenant. Record the operator, device, build, database backup ID, and result for every case.

## Pharmacy

- [ ] Manual procurement edits pack size, MRP, purchase rate, batch, and expiry; commit updates stock and pricing correctly.
- [ ] Desktop Smart Scan extracts an invoice, matches an existing medicine, and preserves edited MRP/pack size through commit.
- [ ] Mobile Smart Procurement captures a PDF/photo, shows the draft, allows line edits, creates a new medicine, and commits once.
- [ ] If OCR misses the vendor invoice number, edit it on mobile, save it, and commit successfully.
- [ ] Import the same vendor invoice twice without selecting a vendor; verify the second attempt is rejected/idempotently recovered rather than posting a second purchase.
- [ ] Pharmacy new-item creation blocks missing/invalid MRP, manufacturer, HSN, GST, batch, expiry, or purchase rate with actionable errors.
- [ ] Unknown barcode never reuses an unrelated same-name item; explicit user selection is required.
- [ ] Mobile camera scan in item-form mode places the barcode in the desktop Add New Item barcode field.
- [ ] Mobile Smart Procurement line editor scans a new item's barcode and saves it into the draft before Create item.

## Retail / Apparel / Wholesale

- [ ] Manual procurement accepts decimal quantities and pack sizes for MTR, KGS, and LTR without truncation.
- [ ] Mobile Smart Procurement preserves decimal quantities as base units and shows the correct stock/reporting quantity after commit.
- [ ] Confirm live POS scanner sales use whole sellable pack/piece units; do not use the POS cart for fractional MTR/KGS/LTR sales until a sale-UOM/price-basis feature is separately approved and implemented.
- [ ] Existing apparel variants match by barcode/SKU; ambiguous duplicate identities are rejected.
- [ ] New apparel item/variant creation preserves style, size, color, barcode/SKU, MRP, sale price, wholesale rate, and purchase rate, including invoices without printed MRP.
- [ ] Convert a retail and a wholesale advance order containing both variant-backed and batch-backed items; verify the held POS bill uses the matching sale/wholesale rate and its payment total remains correct.
- [ ] Select a wholesale customer while creating an advance order; verify the form estimate and saved order-line snapshot show wholesale pricing before conversion.
- [ ] Exchange a Smart/wholesale retail invoice and verify the replacement invoice keeps the original Smart layout and wholesale analytics channel.
- [ ] Force a replacement-sale validation failure during exchange and verify neither the return nor replacement sale commits; retry the exchange once and verify one return plus one sale only.
- [ ] Return a non-variant, non-batch retail item and verify the return is accepted, parent stock is restored, and no synthetic batch is created; verify pharmacy returns still require batch identity.
- [ ] Tap Create item repeatedly or from two paired devices; verify one parent item and one variant are created and the second response is idempotent.
- [ ] Retail items without printed MRP are clearly marked for pricing and cannot be sold until a valid selling price exists.
- [ ] Smart Scan commit shows line-specific errors for missing quantity, purchase rate/PTR, or new-item master fields before any purchase transaction begins.

## Resilience, security, and audit

- [ ] Disconnect mobile after upload; reconnect; verify exactly one durable draft and no duplicate scan.
- [ ] Queue two offline invoices; verify the second upload waits until the first draft is committed or discarded and does not replace it.
- [ ] Restart the desktop after draft creation; reconnect mobile; edit, create, and commit the recovered draft exactly once.
- [ ] Repeat the restart test after the upload acknowledgement has been received and the phone's offline queue is empty; verify pairing reopens the durable draft instead of requiring a duplicate upload.
- [ ] Repeat commit and verify idempotent acknowledgement without a second purchase or stock movement.
- [ ] Verify duplicate vendor-invoice handling when the vendor is not yet matched: two concurrent imports must produce one winner and one actionable duplicate rejection.
- [ ] Test cashier, purchaser, and master-data roles; verify every draft operation is denied when unauthorized.
- [ ] Expire or invalidate the tenant license in a test environment; verify mobile procurement upload, review, item creation, vendor selection, cancel, and commit are denied server-side.
- [ ] Pair two authorized devices; verify device B cannot edit, create an item, change vendor, cancel, or commit device A's active procurement draft.
- [ ] Verify LAN discovery exposes only the desktop endpoint; pair with the current QR/manual PIN and confirm stale saved PINs are cleared.
- [ ] Pair the release mobile build and verify the protocol-version handshake succeeds; deliberately use an incompatible advertised version and confirm pairing is rejected before catalog/procurement traffic.
- [ ] Verify the scanner operates only on the approved isolated LAN/firewall posture, or complete WSS/TLS certificate and device trust validation before enabling it.
- [ ] If WSS is enabled, configure `scanner.websocket.tls.enabled=true`, a protected `scanner.websocket.tls.keystore`/password, verify the certificate SAN matches the desktop address, and pair again through the regenerated QR code.
- [ ] Run `SCANNER_TLS_ENABLED=true SCANNER_TLS_KEYSTORE=/secure/scanner.p12 SCANNER_TLS_KEYSTORE_PASSWORD='(secret)' scripts/scanner_transport_preflight.sh`, or explicitly acknowledge the approved trusted-LAN posture with `SCANNER_TRUSTED_LAN_ACK=I_UNDERSTAND_TRUSTED_LAN`.
- [ ] On a production Android build, verify the selected transport on the real device; prefer WSS because the app does not globally enable cleartext traffic. On iOS, accept the local-network permission and verify UDP discovery plus pairing.
- [ ] On iOS, verify the camera permission prompt appears and barcode/invoice capture works after permission is granted.
- [ ] Verify source hash, evidence path, user-edited fields, provenance, and committed purchase ID are present in the draft audit record.
- [ ] Run `scripts/procurement_go_live_preflight.sh` and attach its output to the release record.
- [ ] Confirm the preflight reports restricted procurement-evidence permissions; if the deployment deliberately uses another access-control mechanism, document it and set `REQUIRE_EVIDENCE_RESTRICTIONS=0` only with security-owner approval.
- [ ] Run the full `scripts/go_live_certify.sh` database gate with the production-like tenant and attach the PASS/FAIL evidence.
- [x] Take a backup, restore it to an isolated database, run the full preflight against the restored database, and verify procurement drafts/evidence references are usable. Attach the rehearsal archive/checksum to the release record.
- [ ] Run `RUN_BACKUP_RESTORE_REHEARSAL=1 scripts/procurement_go_live_preflight.sh`; retain the dump checksum, archive listing, isolated restore name, and PASS output.
- [x] For production backup policy, run `TENANT_ID=<tenant> REQUIRE_RECENT_BACKUP=1 MAX_BACKUP_AGE_HOURS=24 scripts/procurement_go_live_preflight.sh` and retain the verified-backup result.
- [ ] Confirm the release workflow's procurement-source-gates job passes before accepting desktop installers.
- [ ] Confirm the mobile iOS validation workflow passes on macOS with full Xcode; complete Apple signing/provisioning separately before iOS distribution.
- [ ] Run the mobile repository's `scripts/build_release.sh` with the protected upload key; archive the signed APK checksum and verify installation on a real device.
- [ ] If image-invoice OCR is part of the release, run `TENANT_ID=<tenant> REQUIRE_GEMINI_API_KEY=1 scripts/procurement_go_live_preflight.sh` and retain the passing credential check; otherwise document the approved manual/PDF-only operating mode.
- [ ] For encrypted application secrets, run with `REQUIRE_CREDAERP_PEPPER=1` and confirm protected `CREDAERP_PEPPER` or `CREDAERP_PEPPER_FILE` injection is present before migrating/saving Gemini credentials.
- [ ] If using a local protected pepper file, provision it once with `CREDAERP_PEPPER_FILE=/secure/credaerp/keystore scripts/provision_credaerp_pepper.sh`; never overwrite or commit the generated file.
- [ ] For production release, run with `REQUIRE_MONITORING_ACK=1 GO_LIVE_MONITORING_ACK=I_UNDERSTAND_MONITORING_IS_CONFIGURED` only after monitoring, alert routing, and on-call ownership are verified.

## Sign-off

- Pharmacy owner: ____________________  Date: __________
- Retail/apparel owner: _______________  Date: __________
- Operations/finance: __________________  Date: __________
- Technology/release owner: ____________  Date: __________
