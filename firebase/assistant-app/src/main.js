import { initializeApp } from "firebase/app";
import { getAuth, onAuthStateChanged, signInWithEmailAndPassword, signOut } from "firebase/auth";
import { getFunctions, httpsCallable } from "firebase/functions";
import { initializeAppCheck, ReCaptchaEnterpriseProvider } from "firebase/app-check";
import "./style.css";

const env = import.meta.env;
const config = {
  apiKey: env.VITE_FIREBASE_API_KEY,
  authDomain: env.VITE_FIREBASE_AUTH_DOMAIN,
  projectId: env.VITE_FIREBASE_PROJECT_ID,
  storageBucket: env.VITE_FIREBASE_STORAGE_BUCKET,
  messagingSenderId: env.VITE_FIREBASE_MESSAGING_SENDER_ID,
  appId: env.VITE_FIREBASE_APP_ID,
};
const cloudTenantKey = env.VITE_CLOUD_TENANT_KEY || "";
const deviceId = env.VITE_DEVICE_ID || "";
const configured = Object.values(config).every(Boolean) && cloudTenantKey && deviceId;
const db = new LocalOutbox();
let auth;
let submitBill;
let currentLines = [];

document.querySelector("#app").innerHTML = `
  <div class="shell">
    <header class="no-print"><div><h1>CredaERP Assistant</h1><div class="muted">Retail provisional billing</div></div><button id="logout" class="secondary hidden">Sign out</button></header>
    <section id="setup" class="card hidden"><h2>Assistant is not configured</h2><p class="muted">This build is missing the Firebase project or provisioned store/device configuration. Do not enter a customer key manually.</p></section>
    <section id="login" class="card hidden">
      <h2>Assistant sign in</h2><p class="muted">Use the Firebase Assistant account provisioned for this device.</p>
      <form id="loginForm" class="grid"><label>Email<input id="email" type="email" autocomplete="username" required></label><label>Password<input id="password" type="password" autocomplete="current-password" required></label><button class="primary full">Sign in</button></form>
    </section>
    <section id="workspace" class="hidden">
      <div id="status" class="status no-print">Ready</div>
      <section class="card no-print"><h2>Customer</h2><div class="grid"><label>Name<input id="customerName" maxlength="150" autocomplete="name"></label><label>Mobile<input id="customerPhone" maxlength="30" inputmode="tel" autocomplete="tel"></label></div></section>
      <section class="card no-print"><h2>Add product</h2><div class="grid"><label>Barcode<input id="barcode" maxlength="120" inputmode="numeric" autocomplete="off"></label><label>Product name (optional)<input id="itemName" maxlength="200"></label><label>Quantity<input id="quantity" type="number" min="1" step="1" value="1"></label><label>MRP<input id="mrp" type="number" min="0" step="0.01" inputmode="decimal"></label><label>Selling price<input id="salePrice" type="number" min="0" step="0.01" inputmode="decimal"></label><label>Discount %<input id="discount" type="number" min="0" max="100" step="0.01" value="0"></label></div><div class="actions" style="margin-top:12px"><button id="scan" class="secondary">Use camera</button><button id="addLine" class="primary">Add product</button></div><video id="camera" class="hidden" playsinline style="width:100%;margin-top:10px;border-radius:12px"></video></section>
      <section class="card"><h2>Provisional bill</h2><div id="lines"><p class="muted">No products added.</p></div><div class="total"><span>Total</span><span id="total">Rs. 0.00</span></div><div class="actions no-print" style="margin-top:12px"><button id="print" class="secondary">Print / Save PDF</button><button id="clear" class="danger">Clear</button><button id="submit" class="primary" disabled>Send to owner</button></div></section>
      <section class="card no-print"><h2>Offline outbox</h2><p class="muted">Bills remain on this device until Firebase confirms receipt.</p><div id="outbox">0 pending</div><button id="flush" class="secondary" style="margin-top:8px">Retry pending</button></section>
    </section>
  </div>`;

const $ = (id) => document.getElementById(id);
const status = (message, error = false) => { $("status").textContent = message; $("status").className = `status${error ? " error" : ""}`; };

if (!configured) {
  $("setup").classList.remove("hidden");
} else {
  const app = initializeApp(config);
  auth = getAuth(app);
  const functions = getFunctions(app);
  submitBill = httpsCallable(functions, "submitRetailAssistantBill");
  const siteKey = env.VITE_FIREBASE_APPCHECK_SITE_KEY;
  if (siteKey) {
    initializeAppCheck(app, { provider: new ReCaptchaEnterpriseProvider(siteKey), isTokenAutoRefreshEnabled: true });
  }
  if ("serviceWorker" in navigator) navigator.serviceWorker.register("/sw.js").catch(() => {});
  bindAuth();
}

function bindAuth() {
  onAuthStateChanged(auth, async (user) => {
    if (!user) {
      $("login").classList.remove("hidden"); $("workspace").classList.add("hidden"); $("logout").classList.add("hidden"); return;
    }
    $("login").classList.add("hidden"); $("workspace").classList.remove("hidden"); $("logout").classList.remove("hidden");
    status(navigator.onLine ? "Online — ready" : "Offline — bills will be queued locally");
    await refreshOutbox();
  });
  $("loginForm").addEventListener("submit", async (event) => {
    event.preventDefault();
    try { await signInWithEmailAndPassword(auth, $("email").value.trim(), $("password").value); $("password").value = ""; }
    catch (error) { status("Sign in failed: " + readableError(error), true); }
  });
  $("logout").addEventListener("click", () => signOut(auth));
  window.addEventListener("online", () => { status("Online — retrying outbox"); flushOutbox(); });
  window.addEventListener("offline", () => status("Offline — bills will be queued locally"));
  bindBillActions();
}

function bindBillActions() {
  $("addLine").addEventListener("click", addLine);
  $("clear").addEventListener("click", () => { currentLines = []; renderLines(); });
  $("print").addEventListener("click", () => window.print());
  $("submit").addEventListener("click", queueAndFlush);
  $("flush").addEventListener("click", flushOutbox);
  $("scan").addEventListener("click", startScanner);
}

function addLine() {
  const barcode = $("barcode").value.trim();
  const itemName = $("itemName").value.trim();
  const quantity = Number($("quantity").value);
  const mrp = Number($("mrp").value);
  const enteredSalePrice = Number($("salePrice").value);
  const discountPercent = Number($("discount").value || 0);
  if (!barcode || !Number.isInteger(quantity) || quantity <= 0 || !Number.isFinite(mrp) || mrp <= 0
      || !Number.isFinite(enteredSalePrice) || enteredSalePrice <= 0 || enteredSalePrice > mrp
      || !Number.isFinite(discountPercent) || discountPercent < 0 || discountPercent > 100) {
    status("Enter a barcode, valid quantity, MRP, selling price and discount.", true); return;
  }
  currentLines.push({ barcode, itemName, quantity, mrp, enteredSalePrice, discountPercent });
  ["barcode", "itemName", "mrp", "salePrice"].forEach((id) => $(id).value = "");
  $("quantity").value = "1"; $("discount").value = "0"; renderLines();
}

function renderLines() {
  const target = $("lines");
  if (!currentLines.length) target.innerHTML = "<p class='muted'>No products added.</p>";
  else target.innerHTML = currentLines.map((line, index) => {
    const gross = line.enteredSalePrice * line.quantity;
    const amount = gross - gross * line.discountPercent / 100;
    return `<div class="line"><div><strong>${escapeHtml(line.itemName || "Product")}</strong><small>${escapeHtml(line.barcode)} · Qty ${line.quantity} · MRP Rs. ${money(line.mrp)} · Sale Rs. ${money(line.enteredSalePrice)} · Discount ${money(line.discountPercent)}%</small></div><div><strong>Rs. ${money(amount)}</strong><button class="danger no-print" data-remove="${index}" aria-label="Remove product">×</button></div></div>`;
  }).join("");
  target.querySelectorAll("[data-remove]").forEach((button) => button.addEventListener("click", () => { currentLines.splice(Number(button.dataset.remove), 1); renderLines(); }));
  const total = currentLines.reduce((sum, line) => sum + line.enteredSalePrice * line.quantity * (1 - line.discountPercent / 100), 0);
  $("total").textContent = `Rs. ${money(total)}`; $("submit").disabled = currentLines.length === 0;
}

async function queueAndFlush() {
  if (!currentLines.length) return;
  const bill = { requestId: crypto.randomUUID(), cloudTenantKey, deviceId, customerName: $("customerName").value.trim(), customerPhone: $("customerPhone").value.trim(), lines: currentLines.map((line) => ({ ...line })) };
  await db.put(bill); currentLines = []; renderLines(); await refreshOutbox(); await flushOutbox();
}

async function flushOutbox() {
  if (!auth?.currentUser || !navigator.onLine || !submitBill) { await refreshOutbox(); return; }
  const items = await db.all();
  for (const bill of items) {
    if (bill.blocked) continue;
    try {
      await submitBill(bill); await db.remove(bill.requestId);
    } catch (error) {
      const code = error?.code || "";
      if (code.includes("invalid-argument") || code.includes("permission-denied") || code.includes("failed-precondition")) {
        await db.markBlocked(bill.requestId, readableError(error));
        status("A queued bill needs correction or account support: " + readableError(error), true);
        break;
      }
      status("Network unavailable; bill remains queued."); break;
    }
  }
  await refreshOutbox();
}

async function refreshOutbox() {
  const items = await db.all(); $("outbox").textContent = `${items.length} pending${items.some((item) => item.blocked) ? " · action required" : ""}`;
}

async function startScanner() {
  const video = $("camera");
  if (!("BarcodeDetector" in window) || !navigator.mediaDevices?.getUserMedia) { status("Camera scanning is not supported; type the barcode instead.", true); return; }
  try {
    const detector = new BarcodeDetector({ formats: ["ean_13", "ean_8", "code_128", "upc_a", "upc_e"] });
    const stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: "environment" } } });
    video.srcObject = stream; video.classList.remove("hidden"); await video.play();
    const scan = async () => {
      if (video.classList.contains("hidden")) return;
      const codes = await detector.detect(video);
      if (codes[0]?.rawValue) { $("barcode").value = codes[0].rawValue; stopScanner(); status("Barcode captured; enter price and quantity."); return; }
      requestAnimationFrame(scan);
    }; scan();
  } catch (error) { status("Could not start camera: " + readableError(error), true); stopScanner(); }
}
function stopScanner() { const video = $("camera"); const stream = video.srcObject; stream?.getTracks().forEach((track) => track.stop()); video.srcObject = null; video.classList.add("hidden"); }
function money(value) { return Number(value || 0).toFixed(2); }
function escapeHtml(value) { return String(value).replace(/[&<>'"]/g, (char) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", "'": "&#39;", '"': "&quot;" }[char])); }
function readableError(error) { return error?.message || error?.code || "unknown error"; }

class LocalOutbox {
  constructor() { this.ready = new Promise((resolve, reject) => { const request = indexedDB.open("credaerp-assistant", 1); request.onupgradeneeded = () => request.result.createObjectStore("outbox", { keyPath: "requestId" }); request.onsuccess = () => resolve(request.result); request.onerror = () => reject(request.error); }); }
  async transaction(mode, action) { const database = await this.ready; return new Promise((resolve, reject) => { const tx = database.transaction("outbox", mode); const result = action(tx.objectStore("outbox")); tx.oncomplete = () => resolve(result); tx.onerror = () => reject(tx.error); }); }
  put(value) { return this.transaction("readwrite", (store) => store.put(value)); }
  remove(key) { return this.transaction("readwrite", (store) => store.delete(key)); }
  all() { return this.transaction("readonly", (store) => { const request = store.getAll(); return new Promise((resolve, reject) => { request.onsuccess = () => resolve(request.result); request.onerror = () => reject(request.error); }); }); }
  async markBlocked(key, error) { const items = await this.all(); const item = items.find((value) => value.requestId === key); if (item) { item.blocked = true; item.error = error; await this.put(item); } }
}
