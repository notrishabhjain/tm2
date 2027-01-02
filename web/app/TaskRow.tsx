"use client";

import { useContext, useState } from "react";
import type { Priority, Task } from "@/lib/types";
import { isoToIstLocal, istLocalToIso, ownerPatch, patchTask } from "@/lib/mutations";
import { isWaitingOn } from "@/lib/relate";
import { personOf, where, who } from "@/lib/people";
import { due, fullDate, isOverdue, priorityLabel, todayKey } from "@/lib/format";
import { PersonContext, Icon, type Mutate, Badge, Fact } from "./parts";

const PRIORITIES: Priority[] = ["URGENT", "HIGH", "MEDIUM", "LOW"];

export function TaskRow({ task, mutate, onOpenPerson, underToday = false }: {
  task: Task;
  mutate: Mutate;
  onOpenPerson?: (name: string) => void;
  /** the heading above already says Today, so the row does not repeat it */
  underToday?: boolean;
}) {
  const fromContext = useContext(PersonContext);
  const openPerson = onOpenPerson ?? fromContext;
  const [open, setOpen] = useState(false);
  const [editing, setEditing] = useState(false);
  const completed = task.status === "COMPLETED" || task.status === "ARCHIVED";
  const overdue = !completed && isOverdue(task.due_at);
  // Only once the phone sends these columns (schema_v5.sql).
  const knowsToday = task.inbox !== undefined;
  const onToday = task.planned_for === todayKey();
  const theirs = isWaitingOn(task);
  const name = who(task);
  const captured = task.source_type !== "MANUAL";

  return (
    <div className={open ? "row-wrap open" : "row-wrap"}>
      <div className="row">
        <button
          className={completed ? "tick done" : "tick"}
          aria-label={completed ? `Reopen ${task.title}` : `Complete ${task.title}`}
          onClick={() => void mutate(() => patchTask(task.id, { status: completed ? "ACTIVE" : "COMPLETED" }))}
        >
          {completed && <Icon name="check" size={16} />}
        </button>
        <button
          className="body as-button"
          onClick={() => {
            setOpen((v) => !v);
            setEditing(false);
          }}
          aria-expanded={open}
        >
          <span className={completed ? "title done" : "title"}>{task.title}</span>
          <span className="sub">
            {task.due_at && <span className={overdue ? "late" : undefined}>{overdue ? `Overdue · ${due(task.due_at)}` : due(task.due_at)}</span>}
            {!completed && (task.priority === "URGENT" || task.priority === "HIGH") && <span className={task.priority === "URGENT" ? "pill bad" : "pill warn"}>{priorityLabel(task.priority)}</span>}
            {name && (
              <span
                className={personOf(task) ? "who link" : "who"}
                role={personOf(task) ? "link" : undefined}
                tabIndex={personOf(task) ? 0 : undefined}
                onClick={(e) => {
                  const p = personOf(task);
                  if (!p) return;
                  e.stopPropagation();
                  openPerson(p);
                }}
                onKeyDown={(e) => {
                  const p = personOf(task);
                  if (p && (e.key === "Enter" || e.key === " ")) {
                    e.preventDefault();
                    e.stopPropagation();
                    openPerson(p);
                  }
                }}
              >
                <Badge name={name} size={28} />
                {name}
              </span>
            )}
            {onToday && !completed && !underToday && <span className="pill accent">Today</span>}
            {theirs && <span className="pill"><Icon name="hourglass" size={16} />Waiting on</span>}
          </span>
        </button>
      </div>

      {open && !editing && (
        <div className="detail">
          {task.evidence && (
            <div className="quote">
              {(name || where(task)) && (
                <div className="quote-from">
                  {name && <Badge name={name} size={32} />}
                  {[name, where(task)].filter(Boolean).join(" · ")}
                </div>
              )}
              &ldquo;{task.evidence}&rdquo;
            </div>
          )}
          {task.notes && <p className="notes">{task.notes}</p>}
          {captured && !completed && (
            <div className="owner" role="group" aria-label="Whose move">
              <span>Whose move</span>
              <div className="segs">
              <button aria-pressed={!theirs} className={theirs ? "seg" : "seg on"} onClick={() => theirs && void mutate(() => patchTask(task.id, ownerPatch(task.tags, true)))}>
                Mine
              </button>
              <button aria-pressed={theirs} className={theirs ? "seg on" : "seg"} onClick={() => !theirs && void mutate(() => patchTask(task.id, ownerPatch(task.tags, false)))}>
                {personOf(task) ? `${personOf(task)!.split(" ")[0]}'s` : "Theirs"}
              </button>
              </div>
            </div>
          )}

          <div className="actions">
            <button className="btn" onClick={() => setEditing(true)}>
              Edit
            </button>
            {knowsToday && !completed && (
              <button className="btn" onClick={() => void mutate(() => patchTask(task.id, { planned_for: onToday ? null : todayKey(), inbox: false }))}>
                {onToday ? "Off today's list" : "On today's list"}
              </button>
            )}
            <button className="btn danger" onClick={() => void mutate(() => patchTask(task.id, { status: "DELETED" }))}>
              Delete
            </button>
          </div>
          <details className="more">
            <summary>More details</summary>
            <dl className="facts">
              <Fact label="Due" value={fullDate(task.due_at)} />
              <Fact label="Priority" value={priorityLabel(task.priority)} />
              {task.area && <Fact label="Category" value={task.area} />}
              {task.reminder_at && <Fact label="Reminder" value={fullDate(task.reminder_at)} />}
              {task.recurrence_rule && <Fact label="Repeats" value={task.recurrence_rule} />}
              {task.completed_at && <Fact label="Completed" value={fullDate(task.completed_at)} />}
              {task.confidence != null && <Fact label="Confidence" value={`${Math.round(task.confidence * 100)}%`} />}
              <Fact label="Created" value={fullDate(task.created_at)} />
            </dl>

          </details>
          <p className="hint">The full message or transcript stays on your phone and is not sent here.</p>
        </div>
      )}

      {open && editing && (
        <TaskForm
          task={task}
          onCancel={() => setEditing(false)}
          onSave={async (patch) => {
            await mutate(() => patchTask(task.id, patch));
            setEditing(false);
          }}
        />
      )}
    </div>
  );
}

/** The fields of a task, for a new one and for editing one already there. */
export function TaskForm({
  task,
  onSave,
  onCancel,
}: {
  /** The task being edited; left out for a new one. */
  task?: Task;
  onSave: (input: { title: string; notes: string | null; due_at: string | null; priority: Priority }) => Promise<void>;
  onCancel: () => void;
}) {
  const [title, setTitle] = useState(task?.title ?? "");
  const [notes, setNotes] = useState(task?.notes ?? "");
  const [dueLocal, setDueLocal] = useState(task ? isoToIstLocal(task.due_at) : "");
  const [priority, setPriority] = useState<Priority>(task?.priority ?? "MEDIUM");
  const [busy, setBusy] = useState(false);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    if (!title.trim()) return;
    setBusy(true);
    await onSave({
      title: title.trim(),
      notes: notes.trim() || null,
      due_at: istLocalToIso(dueLocal),
      priority,
    });
    setBusy(false);
  }

  return (
    <form className={task ? "detail" : "new-task"} onSubmit={submit}>
      <label className="field">
        <span>{task ? "Title" : "New task"}</span>
        <input
          value={title}
          onChange={(e) => setTitle(e.target.value)}
          placeholder={task ? undefined : "What needs doing?"}
          autoFocus={!task}
          required
        />
      </label>
      <label className="field">
        <span>Notes</span>
        <textarea rows={task ? 3 : 2} value={notes} onChange={(e) => setNotes(e.target.value)} />
      </label>
      <div className="two-up">
        <label className="field">
          <span>Due (IST)</span>
          <input type="datetime-local" value={dueLocal} onChange={(e) => setDueLocal(e.target.value)} />
        </label>
        <label className="field">
          <span>Priority</span>
          <select value={priority} onChange={(e) => setPriority(e.target.value as Priority)}>
            {PRIORITIES.map((p) => (
              <option key={p} value={p}>
                {priorityLabel(p)}
              </option>
            ))}
          </select>
        </label>
      </div>
      <div className="actions">
        <button className="btn strong" type="submit" disabled={busy || !title.trim()}>
          {busy ? (task ? "Saving…" : "Adding…") : task ? "Save" : "Add"}
        </button>
        <button className="btn" type="button" onClick={onCancel}>
          Cancel
        </button>
        {task && dueLocal && (
          <button className="btn" type="button" onClick={() => setDueLocal("")}>
            Clear date
          </button>
        )}
      </div>
      <p className="hint">
        {task
          ? "Dates are read as IST, the same way your phone reads them."
          : "It appears on your phone at the next sync, and in this list until then."}
      </p>
    </form>
  );
}
