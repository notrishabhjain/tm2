/**
 * Who a task is with, where it was heard, and the face for each person.
 *
 * Ports of the phone's `AlertCopy` and `Initials` (v1.39), so a person has the
 * same name, initials and badge colour on the web as on the phone.
 */
import type { Task } from "./types";
import { due, isOverdue } from "./format";
import { isWaitingOn } from "./relate";

const CALL_PREFIX = "call with ";

/** "Priya Sharma", "Rahul in Vendors", or null when the source names nobody. */
export function who(task: Pick<Task, "source_type" | "source_label">): string | null {
  const label = (task.source_label ?? "").trim();
  if (!label || task.source_type === "MANUAL") return null;
  if (task.source_type === "CALL" || label.toLowerCase().startsWith(CALL_PREFIX)) {
    let name = label.toLowerCase().startsWith(CALL_PREFIX) ? label.slice(CALL_PREFIX.length) : label;
    const cut = name.lastIndexOf(" - ");
    if (cut >= 0) name = name.slice(0, cut);
    return usable(name.trim());
  }
  const head = label.includes(" - ") ? label.slice(0, label.lastIndexOf(" - ")) : label;
  const at = head.indexOf(" in ");
  const person = usable((at >= 0 ? head.slice(0, at) : head).trim());
  const group = at >= 0 ? usable(head.slice(at + 4).trim()) : null;
  if (person && group) return `${person} in ${group}`;
  return person ?? group;
}

/** Only the person, and only for a one-to-one source: who owes or is owed. */
export function personOf(task: Pick<Task, "source_type" | "source_label">): string | null {
  const name = who(task);
  if (!name || name.includes(" in ")) return null;
  return name;
}

function usable(name: string): string | null {
  if (name.length < 2 || name.length > 40) return null;
  const lower = name.toLowerCase();
  if (lower === "unknown" || lower === "unknown number") return null;
  if (/^[+\d][\d\s-]{6,}$/.test(name)) return null;
  return name;
}

const APPS: Record<string, string> = {
  "com.whatsapp": "WhatsApp",
  "com.whatsapp.w4b": "WhatsApp Business",
  "com.google.android.apps.messaging": "Messages",
  "com.android.mms": "Messages",
  "com.samsung.android.messaging": "Messages",
  "com.google.android.gm": "Gmail",
  "org.telegram.messenger": "Telegram",
  "com.slack": "Slack",
  "com.microsoft.teams": "Teams",
};

/** "WhatsApp", "Call", "Email", or null. */
export function where(task: Pick<Task, "source_type" | "source_app">): string | null {
  if (task.source_type === "CALL") return "Call";
  if (task.source_type === "EMAIL") return "Email";
  if (task.source_type === "MANUAL") return null;
  return task.source_app ? APPS[task.source_app] ?? null : null;
}

/** "Today 17:00 · Priya on WhatsApp": the line under a task's title. */
export function meta(task: Task): string {
  const parts: string[] = [];
  if (task.due_at) parts.push(isOverdue(task.due_at) ? `Overdue · ${due(task.due_at)}` : due(task.due_at));
  const w = who(task);
  const src = where(task);
  if (task.source_type === "CALL" && w) parts.push(`call with ${w}`);
  else if (w && src) parts.push(`${w} on ${src}`);
  else if (w) parts.push(w);
  else if (src) parts.push(src);
  const line = parts.join(" · ");
  return line.charAt(0).toUpperCase() + line.slice(1);
}

const HONORIFICS = new Set(["ji", "sir", "madam", "mam", "bhai", "bhaiya", "didi", "sahab", "saab", "mr", "mrs", "ms", "dr"]);

/** "Priya Sharma" -> "PS", "Sharma Ji" -> "S". */
export function initials(name: string): string {
  const words = name
    .trim()
    .split(/[^\p{L}\p{N}]+/u)
    .filter((w) => w && !HONORIFICS.has(w.toLowerCase()));
  if (words.length === 0) return "?";
  if (words.every((w) => /^\d+$/.test(w))) return "#";
  const letters = words.filter((w) => /^\p{L}/u.test(w));
  if (letters.length === 0) return "#";
  const first = letters[0].charAt(0).toUpperCase();
  const last = letters.length > 1 ? letters[letters.length - 1].charAt(0).toUpperCase() : "";
  return first + last;
}

/** Java's String.hashCode, so a name gets the same colour as on the phone. */
function javaHash(text: string): number {
  let h = 0;
  for (let i = 0; i < text.length; i++) h = (Math.imul(31, h) + text.charCodeAt(i)) | 0;
  return h;
}

/** Which of six badge colours a name gets. */
export function tone(name: string): number {
  const h = javaHash(name.trim().toLowerCase());
  return ((h % 6) + 6) % 6;
}

export interface Person {
  name: string;
  youOwe: Task[];
  theyOwe: Task[];
}

/** Everyone with something open, busiest first. */
export function people(active: Task[]): Person[] {
  const byName = new Map<string, Person>();
  for (const t of active) {
    const name = personOf(t);
    if (!name) continue;
    const key = name.toLowerCase();
    const p = byName.get(key) ?? { name, youOwe: [], theyOwe: [] };
    (isWaitingOn(t) ? p.theyOwe : p.youOwe).push(t);
    byName.set(key, p);
  }
  return [...byName.values()].sort(
    (a, b) => b.youOwe.length + b.theyOwe.length - (a.youOwe.length + a.theyOwe.length) || a.name.localeCompare(b.name),
  );
}
