"use client";

import { useMemo, useState } from "react";
import type { NewTask, Task } from "@/lib/types";
import { cancelNewTask } from "@/lib/mutations";
import { mySections, TODAY_SECTIONS, UPCOMING_SECTIONS } from "@/lib/mytasks";
import { due } from "@/lib/format";
import { TaskRow } from "./TaskRow";
import { type Mutate, PageTitle, Section, Empty } from "./parts";

type View = "today" | "upcoming" | "done";

/**
 * Tasks: what you have said yes to, the same three views as on the phone.
 * What needs your yes is on Confirm, what others owe you is on Waiting.
 */
export function TasksTab({ mine, done, queued, mutate }: { mine: Task[]; done: Task[]; queued: NewTask[]; mutate: Mutate }) {
  const [view, setView] = useState<View>("today");
  const sections = useMemo(() => mySections(mine), [mine]);
  const count = (keys: typeof TODAY_SECTIONS) => keys.reduce((n, k) => n + sections[k].length, 0);
  const shown = view === "today" ? TODAY_SECTIONS : UPCOMING_SECTIONS;
  const views: [View, string, number][] = [["today", "Today", count(TODAY_SECTIONS)], ["upcoming", "Upcoming", count(UPCOMING_SECTIONS)], ["done", "Done", 0]];

  return (
    <>
      <PageTitle title="My tasks" />
      <div className="segs" role="tablist" aria-label="Which tasks">
        {views.map(([id, label, n]) => (
          <button key={id} role="tab" aria-selected={view === id} className={view === id ? "seg on" : "seg"} onClick={() => setView(id)}>
            {label}
            {n > 0 && <span className="n">{n}</span>}
          </button>
        ))}
      </div>

      {view === "done" ? (
        done.length === 0 ? (
          <Empty title="Nothing done yet" body="Tasks you tick off appear here, newest first." />
        ) : (
          <div className="list gap-top">
            {done.slice(0, 100).map((t) => <TaskRow key={t.id} task={t} mutate={mutate} />)}
          </div>
        )
      ) : (
        <>
          {shown.map((name) =>
            sections[name].length ? (
              <Section key={name} title={name} note={`${sections[name].length}`} alert={name === "Late"}>
                <div className="list">
                  {sections[name].map((t) => <TaskRow key={t.id} task={t} mutate={mutate} underToday={name === "Today"} />)}
                </div>
              </Section>
            ) : null,
          )}
          {count(shown) === 0 && (
            <Empty title={view === "today" ? "Nothing due today" : "Nothing coming up"} body={view === "today" ? "Upcoming holds the rest." : "Tasks with a later date, or none, appear here."} />
          )}
        </>
      )}

      {queued.length > 0 && view !== "done" && (
        <Section title="On the way to your phone" note={`${queued.length}`}>
          <div className="list">
            {queued.map((q) => (
              <div className="row static" key={q.id}>
                <span className="body">
                  <span className="title">{q.title}</span>
                  <span className="sub">{due(q.due_at)}</span>
                </span>
                <button className="link" onClick={() => void mutate(() => cancelNewTask(q.id))}>Cancel</button>
              </div>
            ))}
          </div>
        </Section>
      )}
    </>
  );
}
