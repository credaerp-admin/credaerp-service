import assert from "node:assert/strict";
import { claimsAllowRole, storeKeyMatchesClaim, validateBill } from "../lib/src/index.js";

const storeA = "11111111-1111-4111-8111-111111111111";
const storeB = "22222222-2222-4222-8222-222222222222";
assert.equal(storeKeyMatchesClaim(storeA, storeA), true);
assert.equal(storeKeyMatchesClaim(storeA, storeB), false);
assert.equal(storeKeyMatchesClaim("not-a-uuid", storeA), false);
assert.equal(claimsAllowRole({ role: "assistant", store_id: storeA, email_verified: true }, "assistant"), true);
assert.equal(claimsAllowRole({ role: "assistant", store_id: storeA, email_verified: false }, "assistant"), false);
assert.equal(claimsAllowRole({ role: "owner", store_id: storeA, email_verified: true }, "assistant"), false);
assert.equal(claimsAllowRole({ role: "assistant", store_id: "wrong", email_verified: true }, "assistant"), false);
assert.equal(claimsAllowRole({ role: "assistant", store_id: storeA, email_verified: true, device_id: "device-a" }, "assistant"), true);
assert.equal(claimsAllowRole({ role: "assistant", store_id: storeA, email_verified: true, device_id: "device-b" }, "owner"), false);

const bill = validateBill({
  requestId: "123e4567-e89b-12d3-a456-426614174000",
  deviceId: "device-1",
  lines: [{ barcode: "8901", quantity: 2, mrp: 1000, enteredSalePrice: 900, discountPercent: 10 }],
});

assert.equal(bill.subtotal, 1800);
assert.equal(bill.discountAmount, 180);
assert.equal(bill.netAmount, 1620);
assert.equal(bill.lines[0].netAmount, 1620);

assert.throws(() => validateBill({
  requestId: "123e4567-e89b-12d3-a456-426614174000",
  deviceId: "device-1",
  lines: [{ barcode: "8901", quantity: 1, mrp: 100, enteredSalePrice: 101, discountPercent: 0 }],
}), (error) => error?.code === "invalid-argument");

assert.throws(() => validateBill({
  requestId: "123e4567-e89b-12d3-a456-426614174000",
  deviceId: "device-1",
  lines: [{ barcode: "8901", quantity: 100001, mrp: 100, enteredSalePrice: 100, discountPercent: 0 }],
}), (error) => error?.code === "invalid-argument");

assert.throws(() => validateBill({
  requestId: "123e4567-e89b-12d3-a456-426614174000",
  deviceId: "device-1",
  customerPhone: "not-a-phone",
  lines: [{ barcode: "8901", quantity: 1, mrp: 100, enteredSalePrice: 100, discountPercent: 0 }],
}), (error) => error?.code === "invalid-argument");

console.log("Retail Assistant Functions contract checks passed");
