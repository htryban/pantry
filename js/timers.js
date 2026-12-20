// In-page cooking timers: persisted in localStorage, ring with WebAudio + Notification + vibration.
import { h, icon } from "./util.js";
import { formatDuration } from "./view.js";

const LS = "pantry.timers";
let timers = [];
let tickHandle = null;
let audioCtx = null;
const listeners = new Set();

try { timers = JSON.parse(localStorage.getItem(LS) || "[]"); } catch { timers = []; }
const save = () => localStorage.setItem(LS, JSON.stringify(timers));
const emit = () => listeners.forEach((f) => f());
export const onTimers = (fn) => { listeners.add(fn); return () => listeners.delete(fn); };
export const activeTimers = () => timers;

export function startTimer(label, seconds) {
  // "unlock" audio inside the user gesture that started the timer
  try { audioCtx ??= new (window.AudioContext || window.webkitAudioContext)(); audioCtx.resume?.(); } catch { /* no audio */ }
  if ("Notification" in window && Notification.permission === "default") Notification.requestPermission().catch(() => {});
  timers.push({ id: Math.random().toString(36).slice(2), label, total: seconds, endAt: Date.now() + seconds * 1000, ringing: false });
  save(); ensureTick(); emit();
}
export function dismissTimer(id) { timers = timers.filter((t) => t.id !== id); save(); emit(); }
export function addMinute(id) { const t = timers.find((x) => x.id === id); if (t) { t.endAt = Math.max(Date.now(), t.endAt) + 60000; t.ringing = false; save(); ensureTick(); emit(); } }

function ensureTick() {
  if (tickHandle || !timers.length) return;
  tickHandle = setInterval(tick, 500);
}
function tick() {
  let changed = false;
  for (const t of timers) {
    if (!t.ringing && Date.now() >= t.endAt) { t.ringing = true; changed = true; ring(t); }
  }
  if (changed) save();
  if (!timers.length) { clearInterval(tickHandle); tickHandle = null; }
  emit();
}

function beepOnce(when) {
  if (!audioCtx) return;
  const o = audioCtx.createOscillator(), g = audioCtx.createGain();
  o.type = "sine"; o.frequency.value = 880;
  g.gain.setValueAtTime(0.0001, when); g.gain.exponentialRampToValueAtTime(0.4, when + 0.02); g.gain.exponentialRampToValueAtTime(0.0001, when + 0.3);
  o.connect(g).connect(audioCtx.destination); o.start(when); o.stop(when + 0.32);
}
function ring(t) {
  try { audioCtx ??= new (window.AudioContext || window.webkitAudioContext)(); audioCtx.resume?.(); const n = audioCtx.currentTime; for (let i = 0; i < 6; i++) beepOnce(n + i * 0.5); } catch { /* no audio */ }
  try { navigator.vibrate?.([300, 150, 300, 150, 300]); } catch { /* ignore */ }
  try { if ("Notification" in window && Notification.permission === "granted") new Notification("Timer done", { body: t.label, icon: "icons/icon-192.png", tag: t.id }); } catch { /* ignore */ }
}

/** Floating bar listing running timers; call once and append the returned node to the page. */
export function timerBar() {
  const bar = h("div", { class: "timer-bar", "aria-live": "polite" });
  const render = () => {
    bar.replaceChildren(...timers.map((t) => {
      const left = (t.endAt - Date.now()) / 1000;
      return h("div", { class: "timer-chip" + (t.ringing ? " ringing" : "") },
        icon("timer", 18),
        h("div", { class: "timer-info" }, h("b", {}, t.ringing ? "Done!" : formatDuration(Math.ceil(left))), h("span", {}, t.label)),
        t.ringing ? h("button", { class: "btn tiny", onClick: () => addMinute(t.id) }, "+1 min") : null,
        h("button", { class: "icon-btn small", "aria-label": "Dismiss timer", onClick: () => dismissTimer(t.id) }, icon("close", 18)));
    }));
    bar.hidden = timers.length === 0;
  };
  onTimers(render); render(); ensureTick();
  return bar;
}
