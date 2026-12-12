# CredaERP Assistant App

This directory is a deprecated PWA prototype and is not the production mobile
client. The production retail Assistant is
`firebase/assistant_flutter`, which uses the Spark-compatible direct Firestore
membership contract. Do not build or distribute this PWA: it targets the old
Callable Functions/custom-claims contract and is retained only for historical
reference.

## Provisioned build

The old prototype expects a separate Functions/custom-claims deployment and
is intentionally not covered by the current Spark deployment runbook.

```sh
npm ci
npm run build
```

The release builder must use Node 18 or newer. Node 16 is unsupported by the
Firebase Web SDK and Vite toolchain.

Deploy the generated `dist` directory using the approved CredaERP hosting
process. Do not add a service-account credential or Firebase Admin SDK to this
package.

The local IndexedDB outbox preserves one UUID per provisional bill and removes
it only after the callable Function confirms receipt. Validation/permission
errors are marked for operator attention; network failures remain retryable.
The printable view is explicitly marked **PROVISIONAL - NOT A TAX INVOICE**.
