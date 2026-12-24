"use client";

import { createContext } from "react";
import { initials, tone } from "@/lib/people";

/** Opens a person's page from anywhere a name is shown (v1.41). */
export const PersonContext = createContext<(name: string) => void>(() => {});

export function Icon({ d, size = 22 }: { d: string; size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={2} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d={d} />
    </svg>
  );
}

export type Mutate = (fn: () => Promise<void>) => Promise<void>;

export function PageTitle({ title, line }: { title: string; line?: string }) {
  return (
    <div className="page-title">
      {line && <p className="page-line">{line}</p>}
      <h1>{title}</h1>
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
    <span className={`face tone-${tone(name)}`} style={{ width: size, height: size, fontSize: Math.round(size * 0.38) }} aria-hidden="true">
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

/* -- Today ---------------------------------------------------------------- */

export function Fact({ label, value }: { label: string; value: string }) {
  return (
    <div className="fact">
      <dt>{label}</dt>
      <dd>{value}</dd>
    </div>
  );
}
