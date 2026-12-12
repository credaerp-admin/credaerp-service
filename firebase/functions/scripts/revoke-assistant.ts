import { getApps, initializeApp, applicationDefault } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getFirestore } from "firebase-admin/firestore";

const storeId = process.env.STORE_ID?.trim() ?? "";
const assistantUid = process.env.ASSISTANT_UID?.trim() ?? "";

if (!/^[0-9a-f-]{36}$/i.test(storeId) || !assistantUid) {
  throw new Error("STORE_ID (UUID) and ASSISTANT_UID are required");
}

if (getApps().length === 0) initializeApp({ credential: applicationDefault() });

async function main() {
  const auth = getAuth();
  const db = getFirestore();
  const assistant = await auth.getUser(assistantUid);
  const memberRef = db.doc(`stores/${storeId}/members/${assistantUid}`);
  const member = await memberRef.get();
  if (!member.exists || member.get("role") !== "assistant") {
    throw new Error("Refusing to revoke a non-assistant membership");
  }

  // Firestore rules stop new reads/writes immediately. Revoking refresh
  // tokens also forces the device to authenticate again.
  await memberRef.set({ active: false }, { merge: true });
  await auth.revokeRefreshTokens(assistantUid);
  console.log(JSON.stringify({ storeId, assistantUid, revoked: true }));
}

main().catch((error: unknown) => {
  console.error(error);
  process.exitCode = 1;
});
