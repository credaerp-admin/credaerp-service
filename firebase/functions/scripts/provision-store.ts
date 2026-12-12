import { getApps, initializeApp, applicationDefault } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getFirestore } from "firebase-admin/firestore";

const uuid = process.env.STORE_ID?.trim() ?? "";
const ownerUid = process.env.OWNER_UID?.trim() ?? "";
const assistantUid = process.env.ASSISTANT_UID?.trim() ?? "";
const deviceId = process.env.DEVICE_ID?.trim() ?? "";
const licenseSubject = process.env.LICENSE_SUBJECT?.trim() ?? "";
const licenseKeyDigest = process.env.LICENSE_KEY_DIGEST?.trim() ?? "";

if (!/^[0-9a-f-]{36}$/i.test(uuid) || !ownerUid || !assistantUid || !deviceId || !licenseSubject
    || ownerUid === assistantUid || !/^[A-Za-z0-9._:-]{8,120}$/.test(deviceId)) {
  throw new Error("STORE_ID, OWNER_UID, ASSISTANT_UID, DEVICE_ID and LICENSE_SUBJECT are required");
}

if (getApps().length === 0) initializeApp({ credential: applicationDefault() });

async function main() {
  const auth = getAuth();
  const db = getFirestore();
  const owner = await auth.getUser(ownerUid);
  const assistant = await auth.getUser(assistantUid);
  if (owner.disabled || assistant.disabled) {
    throw new Error("Owner and assistant Firebase accounts must be enabled");
  }
  if (!owner.emailVerified || !assistant.emailVerified) {
    throw new Error("Owner and assistant Firebase accounts must have verified email addresses");
  }
  const storeRef = db.doc(`stores/${uuid}`);
  const existingStore = await storeRef.get();
  const existingSubject = existingStore.get("licenseSubject");
  if (existingSubject && existingSubject !== licenseSubject) {
    throw new Error(`Refusing to rebind store ${uuid} to a different license subject`);
  }
  await storeRef.set({
    licenseSubject,
    ...(licenseKeyDigest ? { licenseKeyDigest } : {}),
    status: "ACTIVE",
  }, { merge: true });
  const ownerRef = storeRef.collection("members").doc(ownerUid);
  const assistantRef = storeRef.collection("members").doc(assistantUid);
  const existingOwner = await ownerRef.get();
  const existingAssistant = await assistantRef.get();
  if (existingOwner.exists && existingOwner.get("role") !== "owner") {
    throw new Error(`Refusing to change existing member ${ownerUid} to owner`);
  }
  if (existingAssistant.exists && existingAssistant.get("role") !== "assistant") {
    throw new Error(`Refusing to change existing member ${assistantUid} to assistant`);
  }
  await ownerRef.set({ role: "owner", active: true }, { merge: true });
  await assistantRef.set({ role: "assistant", active: true, deviceId }, { merge: true });
  console.log(JSON.stringify({ storeId: uuid, ownerUid, assistantUid, deviceId }));
}

main().catch((error: unknown) => {
  console.error(error);
  process.exitCode = 1;
});
