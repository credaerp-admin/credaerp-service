# CredaERP Assistant (retail)

Production Flutter client for store assistants. It supports provisional retail
billing only: barcode scan, MRP, selling price, owner-approved discount,
customer details, and a secure pending outbox.

The app writes only its own pending queue document in Firestore and never
creates the statutory invoice. The owner's desktop application consumes the
queued request and creates the official invoice.

Provision the Firebase public configuration with the `--dart-define` values in
`firebase/DEPLOYMENT.md`. Store and device identity are not compiled into the
app. During provisioning, the owner gives the assistant the UUID shown by the
desktop as the Store ID. At login, the app signs in with Firebase
Authentication and reads only `stores/{storeId}/members/{firebaseUid}`. It
continues only when that document is an active assistant membership with a
registered device ID, then uses those values to scope the encrypted outbox and
direct queue writes.
This produces one reusable Android/iOS binary for all CredaERP stores.

The app rejects non-UUID Store IDs and immediately signs out an authenticated
Firebase account that is not registered for the entered store. The Store ID is
therefore a routing value, while Firebase membership and Firestore rules are
the authorization boundary.

The mobile flow is intentionally optimized for assisted retail checkout:

- customer details are optional and do not block a fast walk-in sale;
- barcode scanning is the primary product-entry action;
- MRP, selling price, and owner-approved discount are visible together;
- the bill remains clearly marked provisional until the owner converts it;
- the encrypted pending count and offline state are visible without exposing
  another store's data;
- the layout is constrained for tablets while remaining comfortable on phones.

```sh
flutter pub get
flutter analyze
flutter test
```

For production packaging, export the six `FIREBASE_*` public client variables
for CredaERP's single Firebase project and run `bash tool/build_release.sh
appbundle` or `bash tool/build_release.sh ipa`. The preflight rejects missing
configuration and App Check debug mode. Android release packaging also requires
`android/key.properties`; iOS requires a configured distribution profile.
The checked-in `ios/Podfile` is required for the Firebase, scanner, secure
storage, PDF, and native sharing plugins; run `pod install` through Flutter's
normal iOS build flow after installing CocoaPods on the build machine.

The release workflow is `.github/workflows/assistant-release.yml` and is
triggered by tags such as `assistant-v1.0.0`. It publishes signed Android APK
and AAB artifacts with checksums. This release flow is independent from the
CredaERP POS Scanner companion-app release and does not change its download
URL or pairing process.
