"use client";

import type { Task } from "@/lib/types";
import { patchTask } from "@/lib/mutations";
import { nudgeText, whatsappUrl } from "@/lib/nudge";
import { personOf, who } from "@/lib/people";
import { due, isOverdue } from "@/lib/format";
import { type Mutate, PageTitle, Empty } from "./parts";

/** What others owe you, each with Nudge and Received, as on the phone. */
export function WaitingTab({ waiting, mutate }: { waiting: Task[]; mutate: Mutate }) {
  const sorted = [...waiting].sort((a, b) => (a.due_at ?? "9999").localeCompare(b.due_at ?? "9999"));
  return (
    <>
      <PageTitle title="Waiting on others" />
      {sorted.length === 0 ? (
        <Empty title="Nobody owes you anything" body="When someone promises you something, it lands here so you know who to chase." />
      ) : (
        <div className="decide-list">
          {sorted.map((t) => {
            const name = personOf(t) ?? who(t);
            return (
              <article className="decide" key={t.id}>
                <h3>{t.title}</h3>
                <p className="decide-from">
                  <span>{name ? `From ${name}` : "Promised to you"}</span>
                  {t.due_at && <span className={isOverdue(t.due_at) ? "late" : undefined}>{due(t.due_at)}</span>}
                </p>
                <div className="decide-actions">
                  <a className="btn strong" href={whatsappUrl(nudgeText(t))} target="_blank" rel="noopener noreferrer">Nudge</a>
                  <button className="btn" onClick={() => void mutate(() => patchTask(t.id, { status: "COMPLETED" }))}>Received</button>
                </div>
              </article>
            );
          })}
        </div>
      )}
    </>
  );
}
