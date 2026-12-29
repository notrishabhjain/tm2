"use client";

import { useEffect, useState } from "react";
import { LOOK, readLook, setLook, type Look, type LookKey } from "@/lib/look";
import { Icon } from "./parts";

const LABELS: [LookKey, string][] = [["colour", "Colour"], ["text", "Text size"], ["space", "Spacing"], ["theme", "Light or dark"]];

/** Every choice shows at once, on the page behind it, and is kept on this device. */
export function LookPanel({ onClose }: { onClose: () => void }) {
  const [look, set] = useState<Look | null>(null);
  useEffect(() => set(readLook()), []);
  if (!look) return null;
  return (
    <section className="look" aria-label="Look">
      <div className="look-head">
        <h2>Look</h2>
        <button className="btn" onClick={onClose}>Done</button>
      </div>
      <p>Changes show straight away and are kept on this device.</p>
      {LABELS.map(([key, label]) => (
        <fieldset key={key}>
          <legend>{label}</legend>
          <div className="chips">
            {LOOK[key].map(([id, word]) => (
              <label key={id} className={look[key] === id ? "chip-btn on" : "chip-btn"}>
                <input type="radio" name={`look-${key}`} value={id} checked={look[key] === id} onChange={() => set(setLook({ [key]: id }))} />
                {key === "colour" && <span className={`dot rj-dot-${id}`} aria-hidden="true" />}
                {word}
                {look[key] === id && <Icon name="check" size={18} />}
              </label>
            ))}
          </div>
        </fieldset>
      ))}
    </section>
  );
}
