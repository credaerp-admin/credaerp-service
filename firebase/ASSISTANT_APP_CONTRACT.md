# CredaERP Assistant App Contract (Retail)

The mobile app is an untrusted capture client. It may keep an encrypted local
outbox while offline and writes only its own queue document in Firestore. It
never creates an official invoice.

## Submit payload

Create `stores/{storeId}/assistantBills/{requestId}` with the signed-in Auth ID
token and membership-validated store/device values:

```json
{
  "storeId": "provisioned-store-uuid",
  "assistantUserId": "firebase-auth-uid",
  "requestId": "new-uuid-per-provisional-bill",
  "deviceId": "registered-device-id",
  "customerName": "optional name",
  "customerPhone": "optional phone",
  "lines": [
    {
      "barcode": "8901234567890",
      "itemName": "optional display snapshot",
      "quantity": 2,
      "mrp": 699,
      "enteredSalePrice": 650,
      "discountPercent": 5
    }
  ],
  "notes": "optional owner-approved note"
}
```

The assistant enters the store ID at sign-in. Firestore rules independently
verify the assistant membership and device. The app should display the captured barcode/MRP and ask the assistant to enter
the sale price and any owner-approved discount. It should calculate and show a
provisional total. The owner desktop recalculates totals before official
invoicing. The app must treat a duplicate request as success
only when the same request UUID is being retried.

The app may render/share a PDF labelled **PROVISIONAL - NOT A TAX INVOICE**.
It must not display the document as paid, final, tax invoice, or receipt. The
official invoice number and payment mode are decided only on the owner desktop.

## Offline outbox rules

- Generate `requestId` once and preserve it across retries.
- Do not delete the local outbox item until Firestore returns success or an
  explicit duplicate response for the same payload.
- Retry only network/time-out failures; show validation and permission failures
  to the user.
- Never retry a changed payload under an existing request UUID.
- Do not cache another store's key, bill, customer, or product data.
