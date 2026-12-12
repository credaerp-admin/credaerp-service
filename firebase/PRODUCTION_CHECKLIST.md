# Retail Assistant production checklist

This checklist is for the CredaERP operator who owns the single Firebase
project. It is intentionally separate from the customer-facing app.

## One-time Firebase project setup

- [ ] Use a Firebase project owned by the CredaERP organization.
- [ ] Enable Email/Password Authentication; keep Anonymous Authentication
      disabled.
- [ ] Set Firebase Auth password policy and enable multi-factor authentication
      for CredaERP operator accounts.
- [ ] Register the Android package and iOS bundle ID as Firebase apps.
- [ ] Register Android Play Integrity and Apple DeviceCheck/App Attest in App
      Check before release.
- [ ] Deploy only the reviewed Firestore rules and indexes; keep the project on
      Spark and do not deploy Functions.
- [ ] Restrict the public Web API key in Google Cloud API-key settings to the
      required Firebase Identity Toolkit APIs and the registered app origins/
      applications.
- [ ] Enable billing, alerting, audit logs, and a Firestore backup/retention
      policy appropriate for the CredaERP project.

## New store enrollment

1. Create the owner and assistant Firebase Auth users in the CredaERP project,
   verify both email addresses, and record their UIDs; do not put passwords in
   scripts or source control.
2. Open that store's local CredaERP desktop and select **Assistant provisional
   bills**. The screen creates one random store UUID in the local tenant
   database and exposes a **Copy** action.
3. In Firestore, create `stores/{STORE_ID}/members/{OWNER_UID}` with
      `role: owner, active: true`, and an assistant membership with
      `role: assistant, active: true, deviceId: ...`.

   Prefer `functions/scripts/provision-store.ts` from a controlled operator
   environment. It also verifies the license subject before updating an
   existing store binding.

   ```sh
   stores/{STORE_ID}/members/{ASSISTANT_UID}
   ```

4. Sign out and back in on the assistant app, entering the store ID. The
   generic APK/IPA is reused; no tenant-specific build is required.
5. In the desktop, configure the Firebase project ID and Web API key,
   sign in as the owner, and verify that the queue is empty for a new store.
6. Submit one test provisional bill from the assistant. Confirm that it
   appears only in the matching desktop tenant, convert it once, and verify
   the official invoice contains the assistant request UUID.
7. Repeat the test with a second store before broad rollout and confirm that
   neither desktop can list, claim, complete, or see the other store's bill.

## Lost device or staff change

- [ ] Disable the Firebase Auth user and set its membership `active` field to
      `false` immediately.
- [ ] Provision a new assistant UID and a new `deviceId`; do not reuse the
      old device identity.
- [ ] Do not reuse a store UUID for a different business.
- [ ] Re-run the two-store isolation test after any claim or deployment change.

## Release gates

- [ ] Android release keystore is held outside source control and release APK
      is signed with it.
- [ ] iOS distribution certificate, provisioning profile, and App Store/MDM
      signing are configured in the macOS CI environment.
- [ ] Physical Android test: login, scan, offline capture, reconnect, PDF
      share, owner conversion, retry after network loss.
- [ ] Physical iOS test: the same flow, plus camera permissions and native
      share sheet.
- [ ] Confirm provisional PDFs are labelled `NOT A TAX INVOICE` and no mobile
      flow can create an official invoice.
