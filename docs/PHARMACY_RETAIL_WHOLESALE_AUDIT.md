# Pharmacy and Retail/Wholesale Audit

Audit scope: pharmacy procurement and inventory, retail/clothing wholesale procurement and inventory, Smart Scan, mobile scanner integration, pricing, variants, stock, and operational controls.

## Executive conclusion

The desktop and mobile procurement paths are implemented in the current worktree: manual procurement supports pack-size and MRP overrides, Smart Scan exposes editable pack size/MRP, new items can be created from extracted invoice data, and mobile procurement supports capture/upload, review, item matching/creation, and purchase commit.

The requested end state is **not yet production-complete** because the remaining risk is operational validation rather than a missing application path. PostgreSQL migration/restore and concurrency rehearsals now pass through `V131`; real-device mobile UAT, production secret/transport hardening, and business sign-off remain open. Pharmacy behavior must be included in those gates and must remain isolated from retail pricing/printing changes.

## Verified strengths

- Manual procurement has editable pack size, MRP, PTR, discount, purchase rate, batch, expiry, and variant selection in `src/main/java/com/saitech/pos/controller/PurchaseController.java`.
- Smart Scan has editable pack size/MRP/rates, barcode-first matching, fuzzy-match blocking, duplicate invoice preflight, pharmacy batch/expiry preflight, and draft-item cleanup in `src/main/java/com/saitech/pos/controller/InvoiceReviewController.java`.
- Pharmacy AI prompting explicitly avoids inventing identifiers and extracts generic, manufacturer, barcode, schedule, batch, expiry, MRP, GST, and pack information in `src/main/java/com/saitech/pos/service/GeminiVisionClient.java`.
- Retail/clothing has size/color variants, wholesale pricing, quotations, advance orders, delivery challans, and retail analytics migrations.
- Barcode uniqueness is enforced across active parent items and variants per tenant in the database; item-form mobile barcode input is implemented through `ITEM_BARCODE_INPUT`.

The findings below are the original audit baseline. Their current implementation status is recorded in the follow-up section; unresolved release gates are listed at the end.

## Findings by severity

### P0 — original audit blockers (implemented; release validation remains)

1. **Mobile procurement workflow.** Implemented through the server-owned draft protocol, invoice capture/upload, extraction/review, line matching/creation, vendor selection, commit acknowledgements, offline retry, and idempotency handling. Remaining work is real-device and reconnect UAT.

### P1 — original findings (implemented in current worktree; verify in release gates)

2. **RESOLVED — Smart Scan auto-create bypasses the master-data permission boundary.** All single-item and batch auto-create paths now require `MASTER_DATA_EDIT` before any master record is saved.

3. **RESOLVED — Exact-name matching can override a new printed barcode.** Unknown barcodes remain `NEW`; batch auto-create also keeps same-name lines with different barcodes separate.

4. **RESOLVED — AI extraction has no confidence, provenance, or field-level review state.**
   - `InvoiceLineItem` stores values and one coarse status only; it does not store source text/image region, extraction confidence, or whether a value was user-edited.
   - Impact: low-confidence MRP, quantity, GST, pack, batch, and expiry values look identical to verified values.
   - Plan: add field provenance/confidence, visibly flag low-confidence values, require review for regulated pharmacy fields and financial totals, and preserve the source document/hash.

5. **RESOLVED — Auto-created retail items may be persisted unpriced and fail later.**
   - Retail invoices may legitimately have no MRP, but auto-create-all can save an item with zero selling/wholesale price; the sale path blocks unpriced items later.
   - Pharmacy HSN/tax/manufacturer validation is also enforced late by the item form or `PurchaseDAO`, not as a complete Smart Scan preflight.
   - Impact: the user sees “created” items but learns only at commit or sale that required data is incomplete.
   - Plan: show a per-line readiness state; block only fields required for committing stock, but clearly mark retail items as “Needs pricing”; validate HSN, tax, quantity, positive purchase rate, and pharmacy master fields before creation/commit.

6. **RESOLVED IN APPLICATION/DATABASE DESIGN — Duplicate vendor invoice protection is not concurrency-safe.**
   - `PurchaseDAO.existsByVendorInvoiceNo(...)` is a preflight query, while the schema has no unique constraint for normalized `(tenant, vendor, vendor_invoice_no)`.
   - Impact: two terminals or retries can import the same vendor invoice concurrently.
   - Plan: add a partial functional unique index after data cleanup and handle the constraint violation as an idempotent duplicate response.
   - Follow-up: `V129` also closes the nullable-vendor case by indexing `COALESCE(vendor_id, 0)` and making the trigger/DAO use the same identity rule.

7. **RESOLVED — Smart Scan draft cleanup is process-lifetime only.**
   - Created item IDs are held in memory and cleaned on close or commit failure. A process crash, forced termination, or deleting one invoice while retaining another can leave orphan zero-stock items.
   - Plan: persist a procurement draft/session and ownership marker, or add a durable “created by scan draft” record with startup reconciliation and per-invoice cleanup.

8. **RESOLVED — Variant barcode/SKU uniqueness is not enforced.**
   - `item_variant` has lookup indexes but no tenant-scoped unique index for active barcode or SKU; `getVariantByBarcode` returns the first row.
   - Impact: a retail scan can resolve to the wrong size/color variant.
   - Plan: clean duplicates, add partial unique indexes for active `(tenant_id, barcode)` and `(tenant_id, sku)`, and return an ambiguity error instead of first-row selection.

9. **RESOLVED — Smart Scan commit performs database work on the JavaFX UI thread.**
   - `InvoiceReviewController.processAndCommitInvoices` performs vendor/item/purchase database operations synchronously.
   - Impact: large invoices or slow local PostgreSQL can make the application appear frozen and encourage force-closing, worsening draft leakage.
   - Plan: execute resolution and commit in a cancellable background task, disable controls, show progress, and marshal only UI updates to the FX thread.

### P2 — original findings (implemented or retained as verification work)

10. **RESOLVED FOR PROCUREMENT; INTENTIONAL POS BOUNDARY — Mobile procurement quantities are decimal-safe, while live POS sale quantities remain whole sellable units.**
    - Smart Procurement carries `decimalQuantity` through the mobile draft and converts it to canonical base units at commit; this is the path used for fabric, weight, and length-based stock intake.
    - The live scanner POS cart deliberately remains integer pack/piece based on both mobile and desktop sale models. Extending that protocol to fractional sales would require a separate sale-UOM/price-basis design and is not enabled implicitly, so pharmacy pack/loose semantics are not changed by this fix.

11. **RESOLVED — Invoice-source evidence is not durable.**
    - `InvoiceExtractedData` retains a local file path, but the purchase record does not persist the source document, hash, extraction version, or extracted-vs-edited values.
    - Impact: reconciliation, supplier disputes, and audit replay are weak after the source file is moved or deleted.
    - Plan: add encrypted/object/local evidence storage with retention policy and an extraction audit record.

12. **HARDENED — Retail variant stock has multiple representations.** Parent stock remains the aggregate, and `v_variant_stock_reconciliation` detects impossible negative unallocated stock without changing pharmacy stock writes.
    - Purchases update both parent item stock and variant stock; reporting has special variant aggregation logic, while other inventory screens can still expose parent and variant quantities separately.
    - Plan: define one authoritative stock model for variant items and add reconciliation checks for parent/variant totals.

13. **VERIFICATION OPEN — Coverage is mostly unit/service-level, not end-to-end.** Focused coverage now includes Smart Retail SKU printing, barcode-aware auto-create identity, decimal procurement, mobile commit recovery, and retail-assistant validation. A production-like invoice image/PDF → review → new item → purchase commit flow and real mobile procurement flow still require environment UAT.

## Release gates

### Gate A — safe desktop release

- Enforce authorization on every item/brand/manufacturer/variant creation path.
- Add strict Smart Scan readiness/preflight with actionable per-line errors.
- Add database-enforced duplicate invoice and variant barcode/SKU constraints.
- Persist or reconcile Smart Scan drafts after crash/partial completion.
- Move Smart Scan resolution/commit off the JavaFX thread.

### Gate B — mobile procurement beta

- Define versioned WebSocket/API contracts and server-owned draft IDs.
- Support invoice capture/upload, extraction status, line review, match/create, and commit acknowledgements.
- Add offline queue/retry semantics with idempotency keys; never duplicate stock on reconnect.
- Apply role/tenant/license checks server-side for every draft operation.

### Gate C — production hardening

- Add confidence/provenance and source-document retention.
- Verify decimal UOM, pack-price basis, MRP, wholesale price, and variant stock through real fixtures.
- Execute PostgreSQL migration rehearsal, backup/restore, concurrency, and UAT for pharmacy and clothing wholesale.

## Verification performed

- Direct JDK 25 compilation with the configured Lombok processor passed after Maven stalled during dependency resolution. A runtime-only executable JAR was assembled from the compiled classes and cached production dependencies; manifest, Java 21 class version, V131 migration presence, and ZIP integrity checks pass. Re-run the standard Maven package in CI before publishing the artifact.
- Current Flutter analysis/tests and APK packaging pass with elevated cache access. No Android/iOS device or emulator is attached to this workstation; real-device, environment-hardening, and business-sign-off gates remain open.
- A fresh isolated PostgreSQL 17.11 rehearsal now applies and restores through `V131`; the restored database passes the full procurement preflight with zero duplicate identities, zero registry drift, and zero variant-stock mismatches.
- The same isolated database also passed deterministic concurrent duplicate-invoice and duplicate-variant identity probes, each producing exactly one winner and one PostgreSQL rejection; the post-probe preflight remained clean.
- Migration numbering is statically unique through `V131`. The source database passes the full image-OCR-enabled preflight with Gemini configuration, verified backup freshness, monitoring acknowledgement, restricted evidence permissions, and zero identity/stock violations; real-device, production secret/transport, and business-sign-off gates remain open.

## Implementation follow-up

The following audit items are now implemented in the current worktree:

- Desktop Smart Scan and mobile procurement support manual pack size, decimal quantities, MRP, purchase rate, vendor selection, line review, new-item creation, and commit acknowledgements.
- Mobile procurement supports camera/file invoice capture, offline upload queueing, reconnect retry, server-side permissions, durable draft payloads, source evidence paths and SHA-256 hashes, and request-key idempotency across reconnects/restarts.
- Smart Scan no longer exact-name reuses an unknown barcode, and ambiguous variant barcode/SKU matches are rejected rather than selecting the first row.
- Pharmacy new-item creation requires positive MRP, manufacturer, HSN, and GST; retail/clothing lines can remain unpriced but are still subject to purchase/stock validation.
- Smart Scan commit work is off the JavaFX UI thread; extraction confidence/provenance and user-edited state are retained in the draft payload.
- Flyway migrations `V114`–`V116` add durable drafts, identity guards, source evidence metadata, and retry idempotency. The current release baseline includes the later retail assistant, variant reconciliation, invoice idempotency, tenant-safe queue constraints, concurrency identity guarantees, tenant-reassignment repair, complete later-table tenant hardening through `V128`, and unknown-vendor invoice concurrency protection in `V129`.
- Mobile decimal UOM quantities are converted to canonical base units during procurement commit, so fractional meters, kilograms, and liters are not truncated into integer stock.
- Smart Retail PDF/HTML invoices now print the actual variant SKU, falling back to variant or parent barcode; the batch number is no longer mislabeled as SKU.
- Smart Scan auto-create uses barcode-aware identity keys, so same-name apparel lines with different unknown barcodes are not merged.
- Runtime parent-item and variant barcode/SKU lookups now use the same trimmed, case-insensitive identity normalization as the database guards; duplicate matches remain rejected instead of selecting the first row.
- Business Chat’s barcode product lookup uses the same identity normalization, preventing a retail/pharmacy item from being reported as missing only because the entered barcode differs in case or surrounding whitespace.
- Advance-order conversion now resolves retail or wholesale pricing for both variant-backed and batch-backed clothing items before creating the held POS bill; pharmacy batch MRP conversion remains unchanged.
- The advance-order form now uses the selected wholesale customer's rate for its live estimate and saved order-line price snapshot; pharmacy estimates still use pharmacy MRP/pack logic.
- Smart Scan commit now performs actionable per-line preflight for positive quantity and purchase rate/PTR, requires HSN for new masters, and requires MRP/manufacturer/GST for new pharmacy medicines before opening the purchase transaction; retail zero-MRP intake remains allowed.
- Exchange-generated invoices now preserve the original billing-mode and sales-channel snapshots, so a Smart or wholesale exchange is not printed/reported as a normal retail sale.
- Exchange persistence is now connection-scoped: the return/credit note, replacement sale, and scheduled-drug register entries commit or roll back as one unit, so a failed replacement sale cannot leave an orphaned completed return.
- Sales returns now accept non-variant parent items in retail/clothing/general verticals without requiring a fabricated batch reference; pharmacy and other batch-tracked verticals still require a real batch or variant identity, and batchless retail returns restore parent stock directly.
- Remote POS checkout now persists `NORMAL` billing mode plus `RETAIL`/`WHOLESALE` channel snapshots instead of the unsupported `RETAIL`/`WHOLESALE` billing values and generic `POS` channel.
- Discarded draft evidence is cleaned by a configurable daily retention task (`procurement.evidence.discarded.retention.days`, default 30 days); committed evidence is retained for audit.
- Mobile commit recovery now rehydrates drafts after a server restart and persists the committed purchase ID, preventing a recovered draft from posting stock twice.
- Pairing now replays the latest tenant-scoped non-terminal procurement draft for that device, covering the case where the mobile upload was already acknowledged and removed from the phone's retry queue before the desktop restarted.
- Mobile procurement draft mutations now require both the server-side procurement role and durable device ownership; a paired device cannot edit, create, vendor-select, cancel, or commit another device's active draft by UUID.
- Mobile procurement handlers now also require a valid core POS license server-side; role permission alone cannot operate procurement when the license is expired, invalid, or product-mismatched.
- Concurrent retail-assistant conversions recover the winning official invoice after a unique-key race, so the losing retry returns idempotently without repeating stock or ledger work.
- Paired mobile `PROCUREMENT_CREATE_ITEM` requests for the same draft line are serialized and become idempotent after the first request links the created item/variant.
- Duplicate mobile invoice uploads for one device/request key are serialized and rehydrate the first durable draft instead of rescanning or storing a second evidence file.
- `scripts/procurement_go_live_preflight.sh` provides a non-destructive deployment check for schema version, procurement guard triggers, duplicate identity data, evidence-directory permissions, and backup-tool availability.
- The procurement preflight accepts `DATABASE_URL`, requires successful Flyway version `V131` or later, and fails quickly on unreachable PostgreSQL endpoints.
- The release workflow now blocks macOS and Windows installer builds until migration numbering, executable preflight scripts, V131 certification references, and barcode-registry gates pass.
- The SQL go-live certification gate now requires Flyway `V131` and checks procurement draft/evidence schema, the registry plus all four identity guards, duplicate identity data, variant-stock reconciliation, tenant-security hardening, and tenant-safe forensic balance checks before certification.
- `scripts/procurement_backup_restore_rehearsal.sh` now performs a non-destructive custom-format backup, archive validation, isolated restore, restored `V131`/procurement-schema check, and the full procurement preflight against the restored database; it fails closed when the deployment PostgreSQL tools are unavailable.
- Evidence storage is now configurable through `procurement.evidence.dir` or `PROCUREMENT_EVIDENCE_DIR`, and concurrent mobile commit requests for one draft are serialized.
- The isolated PostgreSQL rehearsal now restores through V131 and runs the full restored-database preflight. The source database also passes the image-OCR-enabled preflight with verified backup freshness and monitoring acknowledgement. The dedicated V129 unknown-vendor invoice race produced exactly one winner and one PostgreSQL rejection; the post-probe preflight remained clean.
- V131 fixes forensic customer/vendor balance drift false positives by comparing against non-negative outstanding balances and tenant-scoping ledger joins; the full certification gate now passes under `arogyapos_app` with 43 PASS, 3 WARN, 0 FAIL, and no forensic blockers. The remaining local WARN rows cover enterprise observability extensions and WAL archiving, which require DBA/host configuration rather than application code.
- The actual Java backup path was also exercised against the isolated database: `BackupManager` created a custom-format archive, logged `SUCCESS`, and `BackupVerificationService` recorded checksum and `verified_at`; the final retail certification passed at score 90 with four infrastructure warnings.
- LAN discovery no longer broadcasts the pairing PIN over UDP; it publishes only the desktop endpoint, while QR/manual pairing supplies the PIN. The scanner now supports optional fail-closed WSS using a PKCS12/JKS keystore configured through `scanner.websocket.tls.*`; the mobile QR carries the secure-transport flag. Existing `ws://` deployments remain supported only on an approved isolated LAN.
- A temporary SAN-enabled PKCS12 certificate was used to start and stop the WSS scanner server; the runtime SSL factory was confirmed, and missing-keystore startup was confirmed to refuse the scanner instead of falling back to plaintext.
- The current non-UI procurement/retail regression evidence includes passing `AdvanceOrderFormControllerTest` (3 tests), `PurchaseRetailAlignmentTest` (12 tests), `RemoteBillingSessionServiceTest` (5 tests), `GarmentWholesaleWorkflowTest` (4 tests), `RetailInvoiceDocumentTest` (2 tests), and the previously passing retail-assistant sync test; JavaFX printer tests require a display and were not counted as passed in this headless environment. Re-run these after the final deployment build.
- Retained mobile invoice evidence is written with owner-only permissions where supported, and mobile commit rejects drafts without a vendor invoice number.
- Mobile now exposes a durable vendor-invoice-number edit when OCR misses it, and queued offline uploads wait behind the active draft instead of replacing it.
- Mobile apparel item creation now preserves OCR style/size/color/SKU/barcode data as an `item_variant`; repeated create-item requests return the existing identity instead of creating duplicate stock masters.
- Mobile Smart Procurement now includes an inline camera scanner on each new-item line, writes the barcode into the draft, and persists it before item creation.
- The mobile release repository contains a fail-closed signed-build script, key template, and GitHub release workflow that requires protected keystore secrets and verifies the APK signature; a production-signed APK still requires the configured release secrets and real-device installation evidence.
- The deployment preflight was syntax-checked and intentionally fails closed unless PostgreSQL client tools are on `PATH`; run it in the deployment environment with `PG_BIN` configured.
- The deployment preflight now also fails closed when an existing procurement-evidence directory is group/world accessible; a documented security-owner exception is required to disable that check.
- The deployment preflight can now fail closed on missing tenant Gemini credentials with `REQUIRE_GEMINI_API_KEY=1`, while keeping manual/PDF-only deployments available when image OCR is intentionally out of scope.
- The deployment preflight can now require a tenant-scoped, checksum-verified successful backup within a configured age using `REQUIRE_RECENT_BACKUP=1`.
- Gemini API keys now use versioned encrypted-at-rest storage with backward-compatible plaintext reads; existing plaintext values migrate when Company Profile settings are saved. Production should inject `CREDAERP_PEPPER` through protected environment/keystore configuration.
- The deployment preflight can require that secret pepper injection with `REQUIRE_CREDAERP_PEPPER=1`, preventing production from silently falling back to the built-in compatibility pepper.
- `scripts/provision_credaerp_pepper.sh` now provisions a random owner-only pepper without overwriting an existing secret; preflight also rejects group/world-readable pepper files.
- The deployment preflight can require an explicit release-owner monitoring acknowledgement with `REQUIRE_MONITORING_ACK=1`, making alerting/on-call verification a visible release gate.
- `scripts/scanner_transport_preflight.sh` now fails closed unless WSS keystore validation passes or the operator explicitly acknowledges the trusted-LAN `ws://` posture; it can also verify a supplied mobile APK signature.
- iOS now declares the local-network usage permission and local ATS allowance needed for discovery/pairing. Android intentionally does not enable app-wide cleartext traffic; production Android validation must use WSS or explicitly prove the approved trusted-LAN behavior on the target OS/device.
- iOS now also declares the camera usage permission required for barcode scanning and supplier-invoice capture.
- The mobile signed-build script now verifies the release merged manifest contains camera permission and does not enable app-wide cleartext traffic before signature verification.
- The mobile signed-build script also compares the APK certificate fingerprint with the configured upload keystore, preventing a valid-but-wrong-key or debug-signed artifact from being published.
- The Android release workflow applies the same certificate, camera-permission, and cleartext-policy checks before publishing the APK.
- The mobile iOS project now includes the standard Flutter `ios/Podfile`; unsigned iOS compilation remains unverified on this workstation because only Command Line Tools are installed and `xcodebuild` requires full Xcode.
- The mobile repository now includes a macOS iOS validation workflow that runs analysis, tests, and an unsigned release build on every main-branch/PR validation; Apple signing remains a distribution gate.
- The desktop release workflow now runs the barcode-identity, pharmacy/retail pricing, decimal-UOM, pack-size, procurement-rule, and encrypted-credential migration regression suite before any macOS or Windows installer job.
- The release regression gate now also runs advance-order form pricing, remote POS channel snapshots, garment wholesale conversion, retail invoice rendering, pharmacy quantity, and product-resolution tests so the current retail fixes are exercised before installer builds.
- Desktop/mobile scanner pairing now negotiates protocol version 2; current clients reject an incompatible advertised desktop before catalog or procurement traffic, while older desktops that omit the field remain backward-compatible.
- Mobile protocol compatibility now has executable coverage for current, mismatched, and legacy desktop handshake payloads; the mobile suite passes 9 tests.

The following remain mandatory before declaring either business production-ready:

- Execute real-device mobile UAT over the supported network for pharmacy, retail, and clothing/wholesale invoices, including offline/reconnect and duplicate retry scenarios.
- Decide and enforce the production mobile transport posture: trusted isolated LAN with firewall rules, or WSS with a certificate whose SAN covers the desktop address, protected keystore/password injection, and real-device certificate validation. Plain `ws://` on an untrusted/shared network is not a go-live configuration.
- Rehearse backup/restore and migration rollback/forward procedures on a production-like database; verify the configured evidence directory is backed up, access-controlled, and has a retention policy.
- Validate operator-facing duplicate-invoice/variant handling with representative business fixtures and obtain owner sign-off.
- Validate tenant, role, license, tax, batch/expiry, MRP, decimal-UOM, pack-price-basis, and variant-stock behavior with representative business fixtures and obtain owner sign-off.
- Complete deployment checks for mobile app version compatibility, WebSocket reachability/TLS or trusted LAN configuration, Gemini/API credentials, printer/label/barcode hardware, and monitoring/alerting.
