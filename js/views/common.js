import { h, icon } from "../util.js";
import { photoUrl } from "../store.js";

export function recipeImage(r, cls = "") {
  const src = photoUrl(r.photo) || r.imageUrl;
  if (src) return h("img", { class: "rimg " + cls, src, alt: "", loading: "lazy", referrerPolicy: "no-referrer", onError: (e) => { e.target.replaceWith(h("div", { class: "rimg ph " + cls }, icon("pot", 40))); } });
  return h("div", { class: "rimg ph " + cls }, icon("pot", 40));
}

export function stars(rating, onSet) {
  return h("span", { class: "stars", role: onSet ? "radiogroup" : "img", "aria-label": `${rating} of 5 stars` },
    [1, 2, 3, 4, 5].map((i) => {
      const el = icon(i <= rating ? "star" : "starO", 20);
      if (!onSet) return h("span", { class: i <= rating ? "on" : "" }, el);
      return h("button", { class: "icon-btn tiny" + (i <= rating ? " on" : ""), "aria-label": `${i} star${i > 1 ? "s" : ""}`, onClick: () => onSet(i === rating ? 0 : i) }, el);
    }));
}

export const SYSTEMS = [["ORIGINAL", "Original"], ["US", "US"], ["METRIC", "Metric"]];

export function segmented(options, value, onPick, label) {
  return h("div", { class: "segmented", role: "group", "aria-label": label },
    options.map(([v, l]) => h("button", { class: "seg" + (v === value ? " on" : ""), "aria-pressed": String(v === value), onClick: () => onPick(v) }, l)));
}
