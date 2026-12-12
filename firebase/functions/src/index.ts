import { getApps, initializeApp } from "firebase-admin/app";
import { FieldValue, Timestamp, getFirestore } from "firebase-admin/firestore";
import { HttpsError, onCall } from "firebase-functions/v2/https";
import { createHash } from "node:crypto";

if (getApps().length === 0) {
  initializeApp();
}

const db = getFirestore();
const MAX_LINES = 100;
const MAX_TEXT = 500;
const MAX_PRICE = 1_000_000_000;
const MAX_QUANTITY = 100_000;
const CLAIM_TIMEOUT_MS = 15 * 60 * 1000;
// TESTING RETENTION: keep this at 1 day for now. Change to 60 days before
// production rollout. Cleanup is triggered by the owner's queue refresh so
// this remains compatible with Firebase's no-cost usage target.
const RETAIL_ASSISTANT_RETENTION_DAYS = 1;
const RETAIL_ASSISTANT_RETENTION_MS = RETAIL_ASSISTANT_RETENTION_DAYS * 24 * 60 * 60 * 1000;

type BillLine = {
  itemId?: number;
  variantId?: number | null;
  barcode: string;
  itemName?: string;
  quantity: number;
  mrp: number;
  enteredSalePrice: number;
  discountPercent: number;
  discountAmount?: number;
  netAmount?: number;
};

type AssistantBill = {
  requestId: string;
  deviceId: string;
  assistantUserId?: string;
  customerName?: string;
  customerPhone?: string;
  subtotal: number;
  discountAmount: number;
  basketDiscountAmount?: number;
  netAmount: number;
  notes?: string;
  capturedAt?: string;
  lines: BillLine[];
};

function requireAuth(request: { auth?: { uid: string; token: Record<string, unknown> } | null }) {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication is required");
  }
  return request.auth;
}

function requireRole(request: { auth?: { uid: string; token: Record<string, unknown> } | null }, role: string) {
  const auth = requireAuth(request);
  if (auth.token.email_verified !== true) {
    throw new HttpsError("permission-denied", "A verified email account is required");
  }
  if (auth.token.role !== role) {
    throw new HttpsError("permission-denied", "This operation is not allowed for this role");
  }
  const storeId = auth.token.store_id;
  if (!claimsAllowRole(auth.token, role) || typeof storeId !== "string") {
    throw new HttpsError("permission-denied", "The account is not bound to a valid store");
  }
  return { auth, storeId };
}

export function claimsAllowRole(token: Record<string, unknown>, role: string): boolean {
  return token.email_verified === true
    && token.role === role
    && typeof token.store_id === "string"
    && /^[0-9a-f-]{36}$/i.test(token.store_id);
}

function requireStoreKey(request: { data?: unknown }, storeId: string): void {
  const data = (request.data ?? {}) as Record<string, unknown>;
  const supplied = stringValue(data.cloudTenantKey, 80);
  if (!storeKeyMatchesClaim(supplied, storeId)) {
    throw new HttpsError("permission-denied", "Cloud tenant identity does not match the authenticated store");
  }
}

export function storeKeyMatchesClaim(supplied: string, claimedStoreId: string): boolean {
  return /^[0-9a-f-]{36}$/i.test(supplied)
    && /^[0-9a-f-]{36}$/i.test(claimedStoreId)
    && supplied.toLowerCase() === claimedStoreId.toLowerCase();
}

export function validateBill(input: unknown): AssistantBill {
  if (!input || typeof input !== "object") {
    throw new HttpsError("invalid-argument", "Bill payload is required");
  }
  const value = input as Record<string, unknown>;
  const requestId = stringValue(value.requestId, 80);
  const deviceId = stringValue(value.deviceId, 120);
  const lines = value.lines;
  if (!/^[0-9a-f-]{36}$/i.test(requestId)) {
    throw new HttpsError("invalid-argument", "requestId must be a UUID");
  }
  if (!deviceId || !Array.isArray(lines) || lines.length === 0 || lines.length > MAX_LINES) {
    throw new HttpsError("invalid-argument", "A device and between 1 and 100 lines are required");
  }

  const normalizedLines = lines.map((raw) => {
    if (!raw || typeof raw !== "object") {
      throw new HttpsError("invalid-argument", "Invalid bill line");
    }
    const line = raw as Record<string, unknown>;
    const normalized: BillLine = {
      itemId: integerValue(line.itemId, 0),
      variantId: integerValue(line.variantId, 0) || null,
      barcode: stringValue(line.barcode, 120),
      itemName: stringValue(line.itemName, 200),
      quantity: numberValue(line.quantity),
      mrp: numberValue(line.mrp),
      enteredSalePrice: numberValue(line.enteredSalePrice),
      discountPercent: numberValue(line.discountPercent),
      discountAmount: 0,
      netAmount: 0,
    };
    if (!normalized.barcode || !Number.isInteger(normalized.quantity) || normalized.quantity <= 0 || normalized.quantity > MAX_QUANTITY
        || normalized.mrp <= 0 || normalized.mrp > MAX_PRICE
        || normalized.enteredSalePrice <= 0 || normalized.enteredSalePrice > normalized.mrp
        || normalized.enteredSalePrice > MAX_PRICE
        || normalized.discountPercent < 0 || normalized.discountPercent > 100) {
      throw new HttpsError("invalid-argument", "Invalid barcode, quantity, price, or discount");
    }
    const gross = roundMoney(normalized.enteredSalePrice * normalized.quantity);
    normalized.discountAmount = roundMoney(gross * normalized.discountPercent / 100);
    normalized.netAmount = roundMoney(gross - normalized.discountAmount);
    return normalized;
  });

  const subtotal = roundMoney(normalizedLines.reduce((sum, line) =>
    sum + line.enteredSalePrice * line.quantity, 0));
  const discountAmount = roundMoney(normalizedLines.reduce((sum, line) =>
    sum + (line.discountAmount ?? 0), 0));
  const basketDiscountAmount = roundMoney(numberValue(value.basketDiscountAmount, 0));
  if (basketDiscountAmount < 0 || basketDiscountAmount > subtotal - discountAmount) {
    throw new HttpsError("invalid-argument", "Whole bill discount cannot exceed the bill total after line discounts");
  }
  const netAmount = roundMoney(subtotal - discountAmount - basketDiscountAmount);
  const customerPhone = stringValue(value.customerPhone, 30);
  if (customerPhone && !/^[0-9+()\- ]{7,20}$/.test(customerPhone)) {
    throw new HttpsError("invalid-argument", "Customer mobile number is invalid");
  }

  return {
    requestId,
    deviceId,
    assistantUserId: stringValue(value.assistantUserId, 120),
    customerName: stringValue(value.customerName, 150),
    customerPhone,
    subtotal,
    discountAmount: roundMoney(discountAmount + basketDiscountAmount),
    basketDiscountAmount,
    netAmount,
    notes: stringValue(value.notes, MAX_TEXT),
    capturedAt: stringValue(value.capturedAt, 80),
    lines: normalizedLines,
  };
}

function roundMoney(value: number): number {
  return Math.round((value + Number.EPSILON) * 100) / 100;
}

function payloadHash(bill: AssistantBill): string {
  return createHash("sha256").update(JSON.stringify(bill)).digest("hex");
}

function stringValue(value: unknown, max: number): string {
  return typeof value === "string" ? value.trim().slice(0, max) : "";
}

function numberValue(value: unknown, fallback?: number): number {
  if (value === undefined && fallback !== undefined) return fallback;
  if (typeof value !== "number" || !Number.isFinite(value)) {
    throw new HttpsError("invalid-argument", "Numeric fields must be finite numbers");
  }
  return value;
}

function integerValue(value: unknown, fallback: number): number {
  if (value === undefined || value === null) return fallback;
  if (typeof value !== "number" || !Number.isInteger(value) || value < 0) {
    throw new HttpsError("invalid-argument", "Identifier fields must be non-negative integers");
  }
  return value;
}

function billRef(storeId: string, requestId: string) {
  return db.collection("stores").doc(storeId).collection("assistantBills").doc(requestId);
}

async function purgeExpiredRetailAssistantBills(storeId: string): Promise<number> {
  const cutoff = Timestamp.fromMillis(Date.now() - RETAIL_ASSISTANT_RETENTION_MS);
  const collection = db.collection("stores").doc(storeId).collection("assistantBills");
  let deleted = 0;
  // Loop in bounded batches so a busy store is eventually cleaned without
  // exceeding Firestore's 500-operation batch limit.
  while (true) {
    const snapshot = await collection.where("createdAt", "<", cutoff).limit(450).get();
    if (snapshot.empty) break;
    const batch = db.batch();
    snapshot.docs.forEach((doc) => batch.delete(doc.ref));
    await batch.commit();
    deleted += snapshot.size;
    if (snapshot.size < 450) break;
  }
  return deleted;
}

function timestampString(value: unknown): string | null {
  if (typeof value === "string") return value;
  if (value && typeof (value as { toDate?: () => Date }).toDate === "function") {
    return (value as { toDate: () => Date }).toDate().toISOString();
  }
  return null;
}

function isStaleClaim(value: unknown): boolean {
  if (!value || typeof (value as { toMillis?: () => number }).toMillis !== "function") return false;
  return Date.now() - (value as { toMillis: () => number }).toMillis() > CLAIM_TIMEOUT_MS;
}

export const submitRetailAssistantBill = onCall({ enforceAppCheck: true }, async (request) => {
  const { auth, storeId } = requireRole(request, "assistant");
  requireStoreKey(request, storeId);
  const bill = validateBill(request.data);
  if (auth.token.device_id !== bill.deviceId) {
    throw new HttpsError("permission-denied", "Device is not registered for this account");
  }
  if (bill.assistantUserId && bill.assistantUserId !== auth.uid) {
    throw new HttpsError("permission-denied", "Assistant identity does not match the authenticated user");
  }
  bill.assistantUserId = auth.uid;

  const ref = billRef(storeId, bill.requestId);
  const hash = payloadHash(bill);
  const result = await db.runTransaction(async (tx) => {
    const existing = await tx.get(ref);
    if (existing.exists) {
      const existingHash = existing.get("payloadHash") as string | undefined;
      if (existingHash && existingHash !== hash) {
        throw new HttpsError("already-exists", "requestId was already used for different bill data");
      }
      return { requestId: bill.requestId, status: existing.get("status") as string, duplicate: true };
    }
    tx.create(ref, {
      ...bill,
      storeId,
      status: "PENDING",
      createdByUid: auth.uid,
      serverReceivedAt: FieldValue.serverTimestamp(),
      version: 1,
      payloadHash: hash,
    });
    return { requestId: bill.requestId, status: "PENDING", duplicate: false };
  });
  return result;
});

export const listRetailAssistantBills = onCall(async (request) => {
  const { storeId } = requireRole(request, "owner");
  requireStoreKey(request, storeId);
  await purgeExpiredRetailAssistantBills(storeId);
  const snapshot = await db.collection("stores").doc(storeId).collection("assistantBills")
    .where("status", "in", ["PENDING", "RETRY", "CLAIMED", "PROCESSING"]).limit(200).get();
  return snapshot.docs.filter((doc) => {
    const status = doc.get("status") as string;
    return ["PENDING", "RETRY"].includes(status) || isStaleClaim(doc.get("claimedAt"));
  }).slice(0, 100).map((doc) => {
    const data = doc.data();
    return { id: doc.id, ...data, capturedAt: timestampString(data.capturedAt) };
  });
});

export const claimRetailAssistantBill = onCall(async (request) => {
  const { auth, storeId } = requireRole(request, "owner");
  requireStoreKey(request, storeId);
  const requestId = stringValue((request.data as Record<string, unknown> | undefined)?.requestId, 80);
  if (!/^[0-9a-f-]{36}$/i.test(requestId)) throw new HttpsError("invalid-argument", "requestId must be a UUID");
  const ref = billRef(storeId, requestId);
  const claimed = await db.runTransaction(async (tx) => {
    const snapshot = await tx.get(ref);
    if (!snapshot.exists) return false;
    const status = snapshot.get("status") as string;
    // A desktop may crash after the cloud claim but before conversion. The
    // same authenticated owner can safely resume; invoice idempotency protects
    // the accounting side if the crash happened after the local commit.
    if (["CLAIMED", "PROCESSING"].includes(status)
        && snapshot.get("claimedByUid") === auth.uid) return true;
    const stale = ["CLAIMED", "PROCESSING"].includes(status) && isStaleClaim(snapshot.get("claimedAt"));
    if (!["PENDING", "RETRY"].includes(status) && !stale) return false;
    tx.update(ref, { status: "CLAIMED", claimedByUid: auth.uid, claimedAt: FieldValue.serverTimestamp(), version: FieldValue.increment(1) });
    return true;
  });
  return { requestId, claimed };
});

export const completeRetailAssistantBill = onCall(async (request) => {
  const { auth, storeId } = requireRole(request, "owner");
  requireStoreKey(request, storeId);
  const data = (request.data ?? {}) as Record<string, unknown>;
  const requestId = stringValue(data.requestId, 80);
  const invoiceNo = stringValue(data.localInvoiceNo, 80);
  const localInvoiceId = integerValue(data.localInvoiceId, 0);
  if (!/^[0-9a-f-]{36}$/i.test(requestId) || !invoiceNo || localInvoiceId <= 0) {
    throw new HttpsError("invalid-argument", "A request id and official local invoice reference are required");
  }
  const ref = billRef(storeId, requestId);
  await db.runTransaction(async (tx) => {
    const snapshot = await tx.get(ref);
    if (!snapshot.exists) throw new HttpsError("not-found", "Provisional bill was not found");
    const status = snapshot.get("status") as string;
    if (status === "COMPLETED") {
      if (snapshot.get("localInvoiceId") !== localInvoiceId || snapshot.get("localInvoiceNo") !== invoiceNo) {
        throw new HttpsError("already-exists", "This request is already linked to a different invoice");
      }
      return;
    }
    if (!["CLAIMED", "PROCESSING"].includes(status)) {
      throw new HttpsError("failed-precondition", "Bill is not claimed for completion");
    }
    if (snapshot.get("claimedByUid") !== auth.uid) {
      throw new HttpsError("permission-denied", "Only the owner who claimed this bill can complete it");
    }
    tx.update(ref, {
      status: "COMPLETED",
      localInvoiceId,
      localInvoiceNo: invoiceNo,
      completedByUid: auth.uid,
      completedAt: FieldValue.serverTimestamp(),
      version: FieldValue.increment(1),
    });
  });
  return { requestId, status: "COMPLETED", localInvoiceId, localInvoiceNo: invoiceNo };
});

export const rejectRetailAssistantBill = onCall(async (request) => {
  const { auth, storeId } = requireRole(request, "owner");
  requireStoreKey(request, storeId);
  const data = (request.data ?? {}) as Record<string, unknown>;
  const requestId = stringValue(data.requestId, 80);
  const reason = stringValue(data.reason, MAX_TEXT);
  if (!/^[0-9a-f-]{36}$/i.test(requestId) || !reason) {
    throw new HttpsError("invalid-argument", "A request id and rejection reason are required");
  }
  const ref = billRef(storeId, requestId);
  await db.runTransaction(async (tx) => {
    const snapshot = await tx.get(ref);
    if (!snapshot.exists) throw new HttpsError("not-found", "Provisional bill was not found");
    const status = snapshot.get("status") as string;
    if (status === "REJECTED") return;
    if (!["PENDING", "CLAIMED", "PROCESSING", "RETRY"].includes(status)) {
      throw new HttpsError("failed-precondition", "Bill cannot be rejected in its current state");
    }
    if (["CLAIMED", "PROCESSING"].includes(status) && snapshot.get("claimedByUid") !== auth.uid) {
      throw new HttpsError("permission-denied", "Only the owner who claimed this bill can reject it");
    }
    tx.update(ref, {
      status: "REJECTED",
      rejectionReason: reason,
      rejectedByUid: auth.uid,
      rejectedAt: FieldValue.serverTimestamp(),
      version: FieldValue.increment(1),
    });
  });
  return { requestId, status: "REJECTED" };
});

export const retryRetailAssistantBill = onCall(async (request) => {
  const { auth, storeId } = requireRole(request, "owner");
  requireStoreKey(request, storeId);
  const requestId = stringValue((request.data as Record<string, unknown> | undefined)?.requestId, 80);
  if (!/^[0-9a-f-]{36}$/i.test(requestId)) throw new HttpsError("invalid-argument", "requestId must be a UUID");
  const ref = billRef(storeId, requestId);
  await db.runTransaction(async (tx) => {
    const snapshot = await tx.get(ref);
    if (!snapshot.exists) throw new HttpsError("not-found", "Provisional bill was not found");
    const status = snapshot.get("status") as string;
    if (status === "RETRY") return;
    if (!["REJECTED", "PROCESSING", "CLAIMED"].includes(status)) {
      throw new HttpsError("failed-precondition", "Bill cannot be retried in its current state");
    }
    if (["CLAIMED", "PROCESSING"].includes(status) && snapshot.get("claimedByUid") !== auth.uid) {
      throw new HttpsError("permission-denied", "Only the owner who claimed this bill can retry it");
    }
    tx.update(ref, {
      status: "RETRY",
      retryRequestedByUid: auth.uid,
      retryRequestedAt: FieldValue.serverTimestamp(),
      version: FieldValue.increment(1),
    });
  });
  return { requestId, status: "RETRY" };
});

/**
 * Removes only completed queue payloads for the authenticated owner's store.
 * The desktop database retains the official invoice and assistant request UUID
 * for permanent audit/idempotency; Firestore is deliberately not the ledger.
 */
export const purgeCompletedRetailAssistantBills = onCall(async (request) => {
  const { storeId } = requireRole(request, "owner");
  requireStoreKey(request, storeId);
  return { deleted: await purgeExpiredRetailAssistantBills(storeId) };
});
