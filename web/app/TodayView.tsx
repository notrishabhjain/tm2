"use client";

import { useMemo, useState } from "react";
import type { NewTask, ReviewItem, Task } from "@/lib/types";
import { cancelNewTask, decideReview, ownerPatch, patchTask } from "@/lib/mutations";
import { isWaitingOn } from "@/lib/relate";
import { meta, personOf, where, who } from "@/lib/people";
import { due, isOverdue, isToday, relative, todayKey } from "@/lib/format";
import { TaskRow } from "./TaskRow";
import { type Mutate, Icon, PageTitle, Section, Badge } from "./parts";
import { ReviewRow } from "./TasksView";

const dayLine = new Intl.DateTimeFormat("en-GB", { timeZone: "Asia/Kolkata", weekday: "long", day: "numeric", month: "long" });

export function TodayView({
  inbox,
  active,
  reviews,
  queued,
  lastSync,
  mutate,
  onSeeWaiting,
  onOpenPerson,
  onRefresh,
}: {
  inbox: Task[];
  active: Task[];
  reviews: ReviewItem[];
  queued: NewTask[];
  lastSync: string | null;
  mutate: Mutate;
  onSeeWaiting: () => void;
  onOpenPerson: (name: string) => void;
  onRefresh: () => void;
}) {
  const [allDecide, setAllDecide] = useState(false);
  const today = todayKey();
  const waiting = useMemo(
    () => active.filter((t) => isWaitingOn(t)).sort((a, b) => (a.due_at ?? "￿").localeCompare(b.due_at ?? "￿")),
    [active],
  );
  // Your day: what you put on today's list, then anything of yours due
  // today or already late.
  const day = useMemo(() => {
    const mine = active.filter((t) => !isWaitingOn(t));
    const planned = mine.filter((t) => t.planned_for === today);
    const plannedIds = new Set(planned.map((t) => t.id));
    const pressing = mine
      .filter((t) => !plannedIds.has(t.id) && (isOverdue(t.due_at) || isToday(t.due_at)))
      .sort((a, b) => (a.due_at ?? "").localeCompare(b.due_at ?? ""));
    return [...planned, ...pressing];
  }, [active, today]);
  const stale = !lastSync || Date.now() - new Date(lastSync).getTime() > 6 * 60 * 60 * 1000;
  const decide = allDecide ? inbox : inbox.slice(0, 1);
  const undecided = reviews.filter((r) => !r.web_decision);
  const decided = reviews.filter((r) => r.web_decision);
  const maybes = allDecide ? undecided : undecided.slice(0, inbox.length ? 1 : 3);
  const count = inbox.length + undecided.length;
  const hidden = count - decide.length - maybes.length;

  return (
    <>
      <PageTitle title="Today" line={dayLine.format(new Date())} />
      <button className={stale ? "pulse warn" : "pulse"} onClick={onRefresh} title="Check again now">
        <Icon name={stale ? "triangle-alert" : "smartphone"} />
        {lastSync ? `Phone last sent ${relative(lastSync)}` : "Your phone has not sent anything yet"}
        {stale && ". Open TaskMind on the phone to sync."}
      </button>

      {count > 0 && (
        <Section
          title="To decide"
          note={`${count}`}
          action={
            (allDecide || hidden > 0) && (
              <button className="link" onClick={() => setAllDecide((v) => !v)}>
                {allDecide ? "Show less" : "See all"}
              </button>
            )
          }
        >
          {inbox.length > 0 && <div className="decide-list">
            {decide.map((t) => (
              <DecideCard key={t.id} task={t} mutate={mutate} onOpenPerson={onOpenPerson} />
            ))}
          </div>}
          {maybes.map((item) => (
            <MaybeCard key={item.id} item={item} mutate={mutate} />
          ))}
        </Section>
      )}

      <Section title="Your day" note={day.length ? `${day.length} left` : null}>
        {day.length === 0 ? (
          <p className="quiet">Nothing planned or due today. Put tasks on today&rsquo;s list from Tasks, or from the phone.</p>
        ) : (
          <div className="list">
            {day.map((t) => (
              <TaskRow key={t.id} task={t} mutate={mutate} onOpenPerson={onOpenPerson} />
            ))}
          </div>
        )}
      </Section>

      {waiting.length > 0 && (
        <Section
          title="Waiting on"
          note={`${waiting.length}`}
          action={waiting.length > 3 && <button className="link" onClick={onSeeWaiting}>See all</button>}
        >
          <div className="list">
            {waiting.slice(0, 3).map((t) => (
              <WaitingCard key={t.id} task={t} mutate={mutate} onOpenPerson={onOpenPerson} />
            ))}
          </div>
        </Section>
      )}

      {queued.length + decided.length > 0 && (
        <Section title="Waiting for your phone" note={`${queued.length + decided.length}`}>
          <div className="list">
            {decided.map((item) => (
              <ReviewRow key={item.id} item={item} mutate={mutate} />
            ))}
            {queued.map((q) => (
              <div className="row static" key={q.id}>
                <span className="body">
                  <span className="title">{q.title}</span>
                  <span className="sub">{due(q.due_at)} · not on your phone yet</span>
                </span>
                <button className="link" onClick={() => void mutate(() => cancelNewTask(q.id))}>
                  Cancel
                </button>
              </div>
            ))}
          </div>
        </Section>
      )}
    </>
  );
}

/** The newest captured task: who said it, their words, and the decision. */
function DecideCard({ task, mutate, onOpenPerson }: { task: Task; mutate: Mutate; onOpenPerson: (name: string) => void }) {
  const name = who(task);
  const person = personOf(task);
  const src = where(task);
  const theirs = isWaitingOn(task);
  const unclear = (task.notes ?? "").toLowerCase().includes("unclear who does this");
  return (
    <article className="decide">
      <div className="decide-from">
        {name && (
          <button className="person-link" disabled={!person} onClick={() => person && onOpenPerson(person)}>
            <Badge name={name} size={32} />
            <strong>{name}</strong>
          </button>
        )}
        <span>{[src, relative(task.created_at)].filter(Boolean).join(" · ")}</span>
      </div>
      <h3>{task.title}</h3>
      {task.evidence && <p className="said">&ldquo;{task.evidence}&rdquo;</p>}
      <div className="pills">
        {task.due_at && <span className={isOverdue(task.due_at) ? "pill bad" : "pill"}>{isOverdue(task.due_at) ? "Overdue, was due" : "Due"} {due(task.due_at).toLowerCase()}</span>}
        {theirs && <span className="pill"><Icon name="hourglass" size={16} />They do it</span>}
        {unclear && <span className="pill warn"><Icon name="triangle-alert" size={16} />Not sure who does it</span>}
      </div>
      <div className="decide-actions">
        <button className="btn strong" onClick={() => void mutate(() => patchTask(task.id, { inbox: false }))}>
          {theirs ? "Keep" : "Add to list"}
        </button>
        <button className="btn" onClick={() => void mutate(() => patchTask(task.id, { inbox: false, planned_for: todayKey() }))}>
          Today
        </button>
        <button className="btn" onClick={() => void mutate(() => patchTask(task.id, ownerPatch(task.tags, theirs)))}>
          {theirs ? "Mine" : "Theirs"}
        </button>
        <button className="btn quiet" onClick={() => void mutate(() => patchTask(task.id, { status: "DELETED" }))}>
          Not a task
        </button>
      </div>
    </article>
  );
}

/** Something the phone was not sure is a task, with the words it came from. */
function MaybeCard({ item, mutate }: { item: ReviewItem; mutate: Mutate }) {
  return (
    <article className="decide" style={{ marginTop: 12 }}>
      <div className="decide-from">
        <strong>Is this a task?</strong>
        <span>{[item.source_label, relative(item.occurred_at)].filter(Boolean).join(" · ")}</span>
      </div>
      <h3>{item.title}</h3>
      {item.evidence && <p className="said">&ldquo;{item.evidence}&rdquo;</p>}
      {item.due_at && (
        <div className="pills">
          <span className={isOverdue(item.due_at) ? "pill bad" : "pill"}>{isOverdue(item.due_at) ? "Overdue, was due" : "Due"} {due(item.due_at).toLowerCase()}</span>
        </div>
      )}
      <div className="decide-actions">
        <button className="btn strong" onClick={() => void mutate(() => decideReview(item.id, "APPROVED"))}>
          Add to list
        </button>
        <button className="btn quiet" onClick={() => void mutate(() => decideReview(item.id, "REJECTED"))}>
          Not a task
        </button>
      </div>
    </article>
  );
}

/** A promise owed to you. */
function WaitingCard({ task, mutate, onOpenPerson }: { task: Task; mutate: Mutate; onOpenPerson: (name: string) => void }) {
  const name = personOf(task) ?? who(task);
  const person = personOf(task);
  return (
    <div className="row static">
      {name && (
        <button className="person-link" disabled={!person} onClick={() => person && onOpenPerson(person)} aria-label={`Open ${name}`}>
          <Badge name={name} size={40} />
        </button>
      )}
      <div className="body">
        <span className="title">{task.title}</span>
        <span className="sub">{meta(task) || "Promised to you"}</span>
      </div>
      <button className="btn" onClick={() => void mutate(() => patchTask(task.id, { status: "COMPLETED" }))}>
        Done
      </button>
    </div>
  );
}
