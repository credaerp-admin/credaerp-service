import { readFile } from "node:fs/promises";

const app = await readFile(new URL("../src/main.js", import.meta.url), "utf8");
const functions = await readFile(new URL("../../functions/src/index.ts", import.meta.url), "utf8");

const requiredAppTokens = [
  "submitRetailAssistantBill",
  "cloudTenantKey",
  "deviceId",
  "requestId",
  "indexedDB",
  "crypto.randomUUID",
];
for (const token of requiredAppTokens) {
  if (!app.includes(token)) throw new Error(`Assistant app contract missing: ${token}`);
}
if (/getFirestore|firebase\/firestore|from ["']firebase\/firestore/.test(app)) {
  throw new Error("Assistant app must not access Firestore directly");
}

const requiredServerTokens = [
  "enforceAppCheck: true",
  "requireStoreKey",
  "payloadHash",
  "claimedByUid",
  "localInvoiceId",
];
for (const token of requiredServerTokens) {
  if (!functions.includes(token)) throw new Error(`Function boundary missing: ${token}`);
}
console.log("Retail Assistant contract check passed");
