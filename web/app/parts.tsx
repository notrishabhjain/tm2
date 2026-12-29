"use client";

import { createContext } from "react";
import { initials, tone } from "@/lib/people";
import { ICONS, type IconName } from "./icons";

/** Opens a person's page from anywhere a name is shown (v1.41). */
export const PersonContext = createContext<(name: string) => void>(() => {});

/** A line icon. Always decoration: the words beside it, or the button's label, say what it means. */
export function Icon({ name, size = 20 }: { name: IconName; size?: number }) {
  return (
    <svg
      className="icon" width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={1.8}
      strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" dangerouslySetInnerHTML={{ __html: ICONS[name] }}
    />
  );
}

/** The six category colours, in the phone's order, so a person looks the same in both. */
const HUES = ["vermilion", "blue", "bronze", "indigo", "green", "rose"];

export type Mutate = (fn: () => Promise<void>) => Promise<void>;

export function PageTitle({ title, line }: { title: string; line?: string }) {
  return (
    <div className="page-title">
      <h1>{title}</h1>
      {line && <p className="page-line">{line}</p>}
    </div>
  );
}

export function Section({
  title,
  note,
  action,
  alert = false,
  children,
}: {
  title: string;
  note?: string | null;
  action?: React.ReactNode;
  alert?: boolean;
  children: React.ReactNode;
}) {
  return (
    <section className="section">
      <div className={alert ? "section-head alert" : "section-head"}>
        <h2>{title}</h2>
        {note && <span className="section-note">{note}</span>}
        <span className="spacer" />
        {action}
      </div>
      {children}
    </section>
  );
}

export function Badge({ name, size = 32 }: { name: string; size?: number }) {
  return (
    <span className={`face rj-hue-${HUES[tone(name)]}`} style={{ width: size, height: size, fontSize: `max(var(--rj-t-s), ${Math.round(size * 0.38)}px)` }} aria-hidden="true">
      {initials(name)}
    </span>
  );
}

export function Empty({ title, body }: { title: string; body: string }) {
  return (
    <div className="empty">
      <strong>{title}</strong>
      {body}
    </div>
  );
}

export function Fact({ label, value }: { label: string; value: string }) {
  return (
    <div className="fact">
      <dt>{label}</dt>
      <dd>{value}</dd>
    </div>
  );
}
