/**
 * How the app looks on this device: colour theme, text size, spacing, light or
 * dark. Kept on the device, because a phone and a desk screen want different
 * sizes. The values themselves are in styles/look.css.
 */
export const LOOK = {
  colour: [["plum", "Plum"], ["indigo", "Indigo"], ["blue", "Blue"], ["teal", "Teal"], ["green", "Green"], ["graphite", "Graphite"]],
  text: [["small", "Small"], ["medium", "Medium"], ["large", "Large"], ["xlarge", "Extra large"]],
  space: [["compact", "Compact"], ["roomy", "Roomy"]],
  theme: [["system", "Same as device"], ["light", "Light"], ["dark", "Dark"]],
} as const;
export type LookKey = keyof typeof LOOK;
export type Look = Record<LookKey, string>;

const DEFAULTS: Look = { colour: "plum", text: "medium", space: "compact", theme: "system" };
const KEY = "rj-look";

export function readLook(): Look {
  const look = { ...DEFAULTS };
  try {
    const saved = JSON.parse(localStorage.getItem(KEY) ?? "{}") as Partial<Look>;
    // a choice this version does not know falls back to the usual one
    for (const k of Object.keys(LOOK) as LookKey[]) if (LOOK[k].some(([id]) => id === saved[k])) look[k] = saved[k]!;
  } catch { /* storage is off: the usual look */ }
  return look;
}

/** Puts a look on the page, and the browser's own bar in the same colour. */
export function applyLook(look: Look) {
  const d = document.documentElement.dataset;
  d.colour = look.colour;
  d.text = look.text;
  d.space = look.space;
  d.theme = look.theme === "dark" || (look.theme === "system" && matchMedia("(prefers-color-scheme: dark)").matches) ? "dark" : "light";
  const bar = getComputedStyle(document.documentElement).getPropertyValue("--rj-surface").trim();
  document.querySelectorAll<HTMLMetaElement>('meta[name="theme-color"]').forEach((m) => { m.content = bar; });
}

export function setLook(change: Partial<Look>): Look {
  const look = { ...readLook(), ...change };
  try { localStorage.setItem(KEY, JSON.stringify(look)); } catch { /* it still applies until the page is closed */ }
  applyLook(look);
  return look;
}

/** Keeps the page in step with the device's light or dark, and with a change made in another tab. */
export function watchLook(): () => void {
  const again = () => applyLook(readLook());
  const dark = matchMedia("(prefers-color-scheme: dark)");
  const stored = (e: StorageEvent) => { if (e.key === KEY) again(); };
  again();
  dark.addEventListener("change", again);
  window.addEventListener("storage", stored);
  return () => { dark.removeEventListener("change", again); window.removeEventListener("storage", stored); };
}

/** Runs before the first paint, so nobody sees the wrong colours or sizes flash by. */
export const LOOK_SCRIPT = `try{var l=JSON.parse(localStorage.getItem("${KEY}")||"{}"),d=document.documentElement.dataset;if(l.colour)d.colour=l.colour;if(l.text)d.text=l.text;if(l.space)d.space=l.space;d.theme=l.theme==="dark"||((!l.theme||l.theme==="system")&&matchMedia("(prefers-color-scheme: dark)").matches)?"dark":"light"}catch(e){}`;
