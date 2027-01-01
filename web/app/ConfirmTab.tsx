"use client";

import type { ReviewItem, Task } from "@/lib/types";
import { decideReview, ownerPatch, patchTask } from "@/lib/mutations";
import { isWaitingOn } from "@/lib/relate";
import { where, who } from "@/lib/people";
import { due, isOverdue, relative } from "@/lib/format";
import { ReviewRow } from "./TasksView";
import { type Mutate, PageTitle, Section, Empty } from "./parts";

/** The tag the phone puts on a task a message suggests is already done. */
export const MAYBE_DONE = "maybe-done";

/**
 * Everything that needs your yes or no, the same three groups as on the phone:
 * new tasks, the ones it was not sure of, and the ones that look finished.
 */
export function ConfirmTab({ fresh, finished, reviews, mutate }: { fresh: Task[]; finished: Task[]; reviews: ReviewItem[]; mutate: Mutate }) {
  const unsure = reviews.filter((r) => !r.web_decision);
  const decided = reviews.filter((r) => r.web_decision);
  const all = (fns: (() => Promise<void>)[]) => void mutate(async () => { for (const fn of fns) await fn(); });

  return (
    <>
      <PageTitle title="To confirm" />
      {fresh.length + unsure.length + finished.length === 0 && (
        <Empty title="Nothing to confirm" body="New tasks from your phone show up here." />
      )}

      {fresh.length > 0 && (
        <Section
          title="New tasks"
          note={`${fresh.length}`}
          action={fresh.length > 1 && <button className="link" onClick={() => all(fresh.map((t) => () => patchTask(t.id, { inbox: false })))}>Yes to all new</button>}
        >
          <div className="decide-list">
            {fresh.map((t) => {
              const theirs = isWaitingOn(t);
              return (
                <Card key={t.id} title={t.title} quote={t.evidence} due={t.due_at} from={[who(t), where(t), relative(t.created_at)]}>
                  <button className="btn strong" onClick={() => void mutate(() => patchTask(t.id, { inbox: false }))}>
                    {theirs ? "Yes, I am waiting" : "Yes, add"}
                  </button>
                  <button className="btn" onClick={() => void mutate(() => patchTask(t.id, { status: "DELETED" }))}>No</button>
                  <button className="btn quiet" onClick={() => void mutate(() => patchTask(t.id, ownerPatch(t.tags, theirs)))}>
                    {theirs ? "It is mine" : "Theirs, I am waiting"}
                  </button>
                </Card>
              );
            })}
          </div>
        </Section>
      )}

      {unsure.length > 0 && (
        <Section
          title="Not sure these are tasks"
          note={`${unsure.length}`}
          action={unsure.length > 1 && <button className="link" onClick={() => all(unsure.map((r) => () => decideReview(r.id, "REJECTED")))}>No to all</button>}
        >
          <div className="decide-list">
            {unsure.map((r) => (
              <Card key={r.id} title={r.title} quote={r.evidence} due={r.due_at} from={[r.source_label, relative(r.occurred_at)]}>
                <button className="btn strong" onClick={() => void mutate(() => decideReview(r.id, "APPROVED"))}>Yes, add</button>
                <button className="btn" onClick={() => void mutate(() => decideReview(r.id, "REJECTED"))}>No</button>
              </Card>
            ))}
          </div>
        </Section>
      )}

      {finished.length > 0 && (
        <Section title="Looks done" note={`${finished.length}`}>
          <div className="decide-list">
            {finished.map((t) => (
              <Card key={t.id} title={t.title} quote={lastQuote(t.notes)} due={null} from={[who(t)]}>
                <button className="btn strong" onClick={() => void mutate(() => patchTask(t.id, { status: "COMPLETED" }))}>Mark done</button>
                <button className="btn" onClick={() => void mutate(() => patchTask(t.id, { tags: t.tags.filter((x) => x !== MAYBE_DONE) }))}>Still open</button>
              </Card>
            ))}
          </div>
        </Section>
      )}

      {decided.length > 0 && (
        <Section title="Waiting for your phone" note={`${decided.length}`}>
          <div className="list">
            {decided.map((item) => <ReviewRow key={item.id} item={item} mutate={mutate} />)}
          </div>
        </Section>
      )}
    </>
  );
}

function Card({ title, quote, due: dueAt, from, children }: {
  title: string;
  quote: string | null;
  due: string | null;
  from: (string | null)[];
  children: React.ReactNode;
}) {
  const line = from.filter(Boolean).join(" · ");
  return (
    <article className="decide">
      <h3>{title}</h3>
      {quote && <p className="said">&ldquo;{quote}&rdquo;</p>}
      {(line || dueAt) && (
        <p className="decide-from">
          {line && <span>{line}</span>}
          {dueAt && <span className={isOverdue(dueAt) ? "late" : undefined}>Due {due(dueAt)}</span>}
        </p>
      )}
      <div className="decide-actions">{children}</div>
    </article>
  );
}

/** The words behind "looks done": the phone's note line ending "maybe done?". */
function lastQuote(notes: string | null): string | null {
  const line = (notes ?? "").split("\n").reverse().find((l) => l.trimEnd().endsWith("maybe done?"));
  return line?.match(/: "(.*)" - maybe done\?\s*$/)?.[1] ?? null;
}
