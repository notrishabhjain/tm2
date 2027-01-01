/**
 * The follow-up message for something owed to you: the phone's template draft
 * (`core/Nudge.kt`). It opens in WhatsApp for you to read and send; nothing is
 * sent from here.
 */
import { personOf } from "./people";
import type { Task } from "./types";

const HINGLISH =
  /\b(hai|hain|tha|thi|kar|karna|karunga|karungi|dunga|dungi|denge|bhej|bhejna|kal|aaj|parso|abhi|haan|nahi|nhi|bhai|ji|kya|kab|mein|main|hum|aap|tum|wala|wali|dena|lena|ho jayega|bata|batana)\b/gi;

function ago(at: string, now: Date): string {
  const ist = (d: Date) => Math.floor((d.getTime() + 5.5 * 3600_000) / 86_400_000);
  const days = ist(now) - ist(new Date(at));
  if (days <= 0) return "today";
  if (days === 1) return "yesterday";
  if (days < 7) return `${days} days ago`;
  return `on ${new Intl.DateTimeFormat("en-GB", { timeZone: "Asia/Kolkata", weekday: "short", day: "numeric", month: "short" }).format(new Date(at))}`;
}

export function nudgeText(task: Task, now = new Date()): string {
  const person = personOf(task);
  const hi = person ? `Hi ${person.split(" ")[0]}, ` : "Hi, ";
  const quote = task.evidence?.trim().replace(/^"+|"+$/g, "") || null;
  const when = ago(task.created_at, now);
  if (quote && (quote.match(HINGLISH)?.length ?? 0) >= 2) return `${hi}${when} aapne bola tha: "${quote}". Koi update? Thanks!`;
  return `${hi}just following up${quote ? ` on this from ${when}: "${quote}".` : `: ${task.title}.`} Any update?`;
}

export const whatsappUrl = (text: string) => `https://wa.me/?text=${encodeURIComponent(text)}`;
