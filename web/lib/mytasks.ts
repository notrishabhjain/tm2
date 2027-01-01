/**
 * Where one of your confirmed tasks shows on the Tasks tab: a port of the
 * phone's `core/MyTasks.kt` (v1.55), so both show it in the same place.
 */
import { todayKey } from "./format";
import type { Task } from "./types";

export const SECTIONS = ["Late", "Today", "Tomorrow", "This week", "Later", "No date"] as const;
export type Section = (typeof SECTIONS)[number];
export const TODAY_SECTIONS: Section[] = ["Late", "Today"];
export const UPCOMING_SECTIONS: Section[] = ["Tomorrow", "This week", "Later", "No date"];

const DAY = 24 * 60 * 60 * 1000;

export function sectionOf(dueAt: string | null, plannedFor: string | null | undefined, now = new Date()): Section {
  const today = todayKey(now);
  const startOfToday = new Date(`${today}T00:00:00+05:30`).getTime();
  const endOfToday = startOfToday + DAY - 1;
  const due = dueAt ? new Date(dueAt).getTime() : null;
  // Chosen for today, or for an earlier day and still open.
  const chosen = !!plannedFor && plannedFor <= today;
  if (due !== null && due < startOfToday) return "Late";
  if (chosen || (due !== null && due <= endOfToday)) return "Today";
  if (due === null) return "No date";
  if (due <= endOfToday + DAY) return "Tomorrow";
  if (due <= endOfToday + 7 * DAY) return "This week";
  return "Later";
}

const RANK = { URGENT: 0, HIGH: 1, MEDIUM: 2, LOW: 3 } as const;

/** Each section's tasks: soonest first, then the more pressing. */
export function mySections(tasks: Task[], now = new Date()): Record<Section, Task[]> {
  const out = Object.fromEntries(SECTIONS.map((s) => [s, [] as Task[]])) as Record<Section, Task[]>;
  for (const t of tasks) out[sectionOf(t.due_at, t.planned_for, now)].push(t);
  const time = (t: Task) => (t.due_at ? new Date(t.due_at).getTime() : Number.MAX_SAFE_INTEGER);
  for (const list of Object.values(out)) list.sort((a, b) => time(a) - time(b) || RANK[a.priority] - RANK[b.priority]);
  return out;
}
