// Google Identity Services token client. Scope: Drive appDataFolder (+ openid email to show the account).
import { GOOGLE_CLIENT_ID } from "../config.js";

const SCOPE = "https://www.googleapis.com/auth/drive.appdata openid email";
const GIS = "https://accounts.google.com/gsi/client";
const LS_EMAIL = "pantry.email";

/** Google's pop-up can't report back from a browser window opened inside another app: it stays blank after picking the account. */
export const SIGNIN_HINT = "If Google's page stays blank, open this site in your full browser instead of from inside another app.";

let client = null, gisPromise = null;
let accessToken = null, expiresAt = 0;
let pending = null; // in-flight token request
const listeners = new Set();

export const clientIdConfigured = () => !!GOOGLE_CLIENT_ID && GOOGLE_CLIENT_ID.trim().length > 0;
export const savedEmail = () => localStorage.getItem(LS_EMAIL) || "";
export const hasSession = () => !!savedEmail();
export const isTokenValid = () => !!accessToken && Date.now() < expiresAt - 60_000;
export const onAuthChange = (fn) => { listeners.add(fn); return () => listeners.delete(fn); };
const emit = () => listeners.forEach((f) => f());

function loadGis() {
  if (window.google?.accounts?.oauth2) return Promise.resolve();
  gisPromise ??= new Promise((resolve, reject) => {
    const s = document.createElement("script");
    s.src = GIS; s.async = true;
    s.onload = () => resolve();
    s.onerror = () => { gisPromise = null; reject(new Error("Could not load Google sign-in (offline?)")); };
    document.head.appendChild(s);
  });
  return gisPromise;
}

async function ensureClient() {
  if (!clientIdConfigured()) throw new Error("Google client id is not configured (see web/README.md)");
  await loadGis();
  if (client) return client;
  client = google.accounts.oauth2.initTokenClient({
    client_id: GOOGLE_CLIENT_ID,
    scope: SCOPE,
    callback: () => {}, // replaced per request
    error_callback: () => {},
  });
  return client;
}

/** prompt: "" = silent when possible, "select_account" / "consent" = interactive. Resolves to the access token. */
function request(prompt) {
  if (pending) return pending;
  pending = (async () => {
    const c = await ensureClient();
    return new Promise((resolve, reject) => {
      c.callback = async (resp) => {
        if (resp.error) { reject(Object.assign(new Error(resp.error_description || resp.error), { code: resp.error })); return; }
        accessToken = resp.access_token;
        expiresAt = Date.now() + (Number(resp.expires_in) || 3600) * 1000;
        try { await fetchEmail(); } catch { /* keep going without the email */ }
        emit();
        resolve(accessToken);
      };
      c.error_callback = (err) => reject(Object.assign(new Error(err?.message || err?.type || "Sign-in cancelled"), { code: err?.type || "error" }));
      const hint = savedEmail();
      c.requestAccessToken({ prompt, ...(hint ? { hint } : {}) });
    });
  })().finally(() => { pending = null; });
  return pending;
}

async function fetchEmail() {
  const r = await fetch("https://www.googleapis.com/oauth2/v3/userinfo", { headers: { Authorization: `Bearer ${accessToken}` } });
  if (!r.ok) return;
  const j = await r.json();
  if (j.email) localStorage.setItem(LS_EMAIL, j.email);
}

/** Interactive sign-in (must be called from a click handler). */
export async function signIn() { return request(hasSession() ? "" : "select_account"); }

export async function switchAccount() { return request("select_account"); }

export function signOut() {
  const t = accessToken;
  accessToken = null; expiresAt = 0;
  localStorage.removeItem(LS_EMAIL);
  try { if (t && window.google?.accounts?.oauth2) google.accounts.oauth2.revoke(t, () => {}); } catch { /* ignore */ }
  emit();
}

/** Token source for DriveClient: returns a valid token, silently re-authorising when it has expired. */
export const tokenSource = {
  async token() {
    if (isTokenValid()) return accessToken;
    if (!hasSession()) throw Object.assign(new Error("Sign in to sync"), { code: "signin_required" });
    try { return await request(""); }
    catch (e) { throw Object.assign(new Error("Sign in again to keep syncing"), { code: "signin_required", cause: e }); }
  },
  invalidate(token) { if (token === accessToken) { accessToken = null; expiresAt = 0; } },
};

/** Test hook: pretend a token was obtained. */
export function _setTokenForTests(t) { accessToken = t; expiresAt = Date.now() + 3600_000; }
