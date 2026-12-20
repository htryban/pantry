import { h, icon, toast } from "../util.js";
import * as store from "../store.js";
import { RecipeView } from "../view.js";
import { startTimer } from "../timers.js";
import { headerText } from "../food.js";

export function cookView(root, { id, query }) {
  const r = store.getRecipe(id);
  if (!r) { location.hash = "#/"; return; }
  const factor = parseFloat(query.get("f")) || 1;
  const system = ["ORIGINAL", "US", "METRIC"].includes(query.get("s")) ? query.get("s") : "ORIGINAL";
  const view = new RecipeView(r, factor, system);

  // pages: prep, one per non-header step, done
  const stepIdx = view.steps.map((s, i) => (s.isHeader ? -1 : i)).filter((i) => i >= 0);
  const section = []; let cur = "";
  view.steps.forEach((s) => { if (s.isHeader) { cur = s.text; section.push(""); } else section.push(cur); });
  const total = stepIdx.length + 2;
  let page = 0;

  const track = h("div", { class: "cook-track", tabIndex: 0, "aria-label": "Recipe steps" });
  const bar = h("div", { class: "cook-progress" }, h("div", {}));
  const label = h("div", { class: "cook-label" });
  const back = h("button", { class: "btn outlined big", onClick: () => go(page - 1) }, icon("back", 20), "Back");
  const next = h("button", { class: "btn filled big", onClick: () => (page >= total - 1 ? exit() : go(page + 1)) });
  const exit = () => { location.hash = "#/recipe/" + id; };

  const prepPage = () => {
    const checks = store.getChecks(id);
    return h("div", { class: "cook-page" }, h("div", { class: "cook-inner" },
      h("h1", {}, "Get ready"), h("p", { class: "hint" }, "Check off what you've got out. Swipe left to start."),
      h("ul", { class: "ingredients big" }, view.scaled.map((p, i) => {
        if (p.isHeader) return h("li", { class: "ing-header" }, h("h3", {}, headerText(p.raw)));
        return h("li", {}, h("label", { class: "ing" + (checks.has(i) ? " done" : "") },
          h("input", { type: "checkbox", checked: checks.has(i), onChange: (e) => { store.setChecked(id, i, e.target.checked); e.target.closest("label").classList.toggle("done", e.target.checked); } }),
          h("span", {}, view.ingredientTexts[i])));
      }))));
  };
  const stepPage = (si) => {
    const s = view.steps[si];
    const fullIdx = view.annotated(si), partIdx = view.partial(si);
    return h("div", { class: "cook-page" }, h("div", { class: "cook-inner" },
      section[si] ? h("h3", { class: "cook-section" }, section[si]) : null,
      h("p", { class: "cook-step" }, s.segments.map((seg) =>
        seg.type === "amount" ? h("span", { class: "amt" }, seg.text)
          : seg.type === "timer" ? h("span", {}, seg.text) : seg.text)),
      s.timers.length ? h("div", { class: "row" }, s.timers.map((t) => {
        const secs = Math.max(t.maxSeconds, t.minSeconds);
        return h("button", { class: "btn tonal big", onClick: () => { startTimer(`${r.name} · ${t.label}`, secs); toast(`Timer started: ${t.label}`); } }, icon("timer", 20), `Timer ${t.label}`);
      })) : null,
      fullIdx.length || partIdx.length ? h("div", { class: "use-card" }, h("h4", {}, "You'll use"),
        h("ul", {}, [
          ...fullIdx.map((i) => h("li", {}, view.ingredientTexts[i])),
          ...partIdx.map((i) => h("li", { class: "partial" }, h("span", { class: "part-tag" }, "Part of: "), view.ingredientTexts[i])),
        ])) : null));
  };
  const donePage = () => h("div", { class: "cook-page" }, h("div", { class: "cook-inner center" }, icon("check", 96), h("h1", {}, "All done!"), h("p", {}, `Enjoy your ${r.name}.`)));

  track.append(prepPage(), ...stepIdx.map(stepPage), donePage());
  root.append(h("div", { class: "cook" },
    h("header", { class: "cook-top" },
      h("button", { class: "icon-btn", "aria-label": "Exit cooking mode", onClick: exit }, icon("close")),
      h("div", { class: "cook-title" }, h("b", {}, r.name), label)),
    bar, track, h("footer", { class: "cook-bottom" }, back, next)));

  function update() {
    label.textContent = page === 0 ? "Ingredients prep" : page === total - 1 ? "Done" : `Step ${page} of ${stepIdx.length}`;
    bar.firstChild.style.width = (total > 1 ? (page / (total - 1)) * 100 : 100) + "%";
    back.disabled = page === 0;
    next.replaceChildren(...(page >= total - 1 ? ["Finish"] : [page === 0 ? "Start" : "Next", icon("forward", 20)]));
    [...track.children].forEach((p, i) => p.toggleAttribute("inert", i !== page));
  }
  function go(n, smooth = true) {
    page = Math.max(0, Math.min(total - 1, n));
    track.scrollTo({ left: page * track.clientWidth, behavior: smooth ? "smooth" : "instant" });
    update();
  }
  let settle;
  track.addEventListener("scroll", () => {
    clearTimeout(settle);
    settle = setTimeout(() => { const n = Math.round(track.scrollLeft / Math.max(1, track.clientWidth)); if (n !== page) { page = n; update(); } }, 80);
  }, { passive: true });
  const onKey = (e) => {
    if (e.target.closest?.("input,textarea,select")) return;
    if (e.key === "ArrowRight" || e.key === " " || e.key === "PageDown") { e.preventDefault(); go(page + 1); }
    else if (e.key === "ArrowLeft" || e.key === "PageUp") { e.preventDefault(); go(page - 1); }
    else if (e.key === "Escape") exit();
  };
  document.addEventListener("keydown", onKey);
  const onResize = () => go(page, false);
  window.addEventListener("resize", onResize);

  // keep the screen on
  let lock = null, alive = true;
  const acquire = async () => { try { if (alive && "wakeLock" in navigator && document.visibilityState === "visible") lock = await navigator.wakeLock.request("screen"); } catch { /* denied */ } };
  const onVis = () => { if (document.visibilityState === "visible") acquire(); };
  document.addEventListener("visibilitychange", onVis);
  acquire();
  document.body.classList.add("cooking");
  update();
  requestAnimationFrame(() => go(0, false));

  return () => {
    alive = false;
    document.removeEventListener("keydown", onKey); document.removeEventListener("visibilitychange", onVis); window.removeEventListener("resize", onResize);
    document.body.classList.remove("cooking");
    try { lock?.release(); } catch { /* ignore */ }
  };
}
