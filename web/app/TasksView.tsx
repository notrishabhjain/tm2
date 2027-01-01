"use client";

import { useCallback, useMemo, useState } from "react";
import type { Matter, ReviewItem, Task } from "@/lib/types";
import { decideReview, patchTask } from "@/lib/mutations";
import { bundles, isWaitingOn } from "@/lib/relate";
import { due, fullDate, isOverdue, isToday } from "@/lib/format";
import { TaskRow } from "./TaskRow";
import { type Mutate, Icon, PageTitle, Section, Empty, Fact } from "./parts";

type View = "agenda" | "all" | "waiting" | "done";

export function TasksView({
  tasks,
  active,
  matters,
  mutate,
}: {
  tasks: Task[];
  active: Task[];
  matters: Matter[];
  mutate: Mutate;
}) {
  const [view, setView] = useState<View>("agenda");
  const [search, setSearch] = useState("");
  const [tag, setTag] = useState<string | null>(null);
  const [area, setArea] = useState<string | null>(null);
  const [showFilters, setShowFilters] = useState(false);
  const [related, setRelated] = useState(false);
  // On by default, as on the phone; with no matters it changes nothing.
  const [byMatter, setByMatter] = useState(true);

  /**
   * Search covers everything a task can be recognised by: the notes, the
   * quote, the source label, and both kinds of tag.
   */
  const matches = useCallback(
    (t: Task) => {
      const q = search.trim().toLowerCase();
      // `?? []` throughout: before schema_v3.sql the column is absent.
      const auto = t.auto_tags ?? [];
      if (area && (t.area ?? null) !== area) return false;
      if (tag && !auto.some((x) => x.toLowerCase() === tag.toLowerCase()) && !t.tags.some((x) => x.toLowerCase() === tag.toLowerCase())) {
        return false;
      }
      if (!q) return true;
      return (
        t.title.toLowerCase().includes(q) ||
        (t.notes ?? "").toLowerCase().includes(q) ||
        (t.evidence ?? "").toLowerCase().includes(q) ||
        (t.source_label ?? "").toLowerCase().includes(q) ||
        auto.some((x) => x.toLowerCase().includes(q)) ||
        t.tags.some((x) => x.toLowerCase().includes(q))
      );
    },
    [search, tag, area],
  );

  const visible = useMemo(() => active.filter(matches), [active, matches]);
  const done = useMemo(
    () =>
      tasks
        .filter((t) => (t.status === "COMPLETED" || t.status === "ARCHIVED") && matches(t))
        .sort((a, b) => (b.completed_at ?? "").localeCompare(a.completed_at ?? "")),
    [tasks, matches],
  );
  const areas = useMemo(() => {
    const names = new Set<string>();
    for (const t of active) if (t.area) names.add(t.area);
    return [...names].sort();
  }, [active]);

  /** The tag row, commonest first, from what this view can show. */
  const tagCloud = useMemo(() => {
    const counts = new Map<string, number>();
    for (const t of view === "done" ? done : active) for (const x of t.auto_tags ?? []) counts.set(x, (counts.get(x) ?? 0) + 1);
    const ranked = [...counts.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).map(([v]) => v);
    const shown = ranked.slice(0, 14);
    if (tag && !shown.some((x) => x.toLowerCase() === tag.toLowerCase())) {
      const pinned = ranked.find((x) => x.toLowerCase() === tag.toLowerCase());
      if (pinned) return [pinned, ...shown.slice(0, 13)];
    }
    return shown;
  }, [active, done, view, tag]);

  const mine = useMemo(() => visible.filter((t) => !isWaitingOn(t)), [visible]);
  const waiting = useMemo(() => visible.filter((t) => isWaitingOn(t)), [visible]);
  const groups = useMemo(() => {
    const overdue = mine.filter((t) => isOverdue(t.due_at));
    const today = mine.filter((t) => !isOverdue(t.due_at) && isToday(t.due_at));
    const upcoming = mine.filter((t) => t.due_at && !isOverdue(t.due_at) && !isToday(t.due_at));
    const undated = mine.filter((t) => !t.due_at);
    return { overdue, today, upcoming, undated };
  }, [mine]);
  const grouped = useMemo(() => (related ? bundles(mine) : null), [mine, related]);

  // Tasks by matter, matters with the soonest due work first.
  const filed = useMemo(() => {
    if (!byMatter || related || matters.length === 0) return null;
    const known = new Map(matters.map((m) => [m.id, m]));
    const byId = new Map<string, Task[]>();
    for (const t of mine) {
      const id = t.matter_id ?? null;
      if (id && known.has(id)) byId.set(id, [...(byId.get(id) ?? []), t]);
    }
    if (byId.size === 0) return null;
    const soonest = (ts: Task[]) => ts.reduce((min, t) => (t.due_at && t.due_at < min ? t.due_at : min), "￿");
    const list = [...byId.entries()]
      .map(([id, ts]) => ({ matter: known.get(id)!, tasks: ts }))
      .sort((a, b) => soonest(a.tasks).localeCompare(soonest(b.tasks)) || a.matter.name.localeCompare(b.matter.name));
    return { list, taken: new Set(list.flatMap((g) => g.tasks.map((t) => t.id))) };
  }, [mine, byMatter, related, matters]);
  const keep = (ts: Task[]) => (filed ? ts.filter((t) => !filed.taken.has(t.id)) : ts);

  const VIEWS: { id: View; label: string; count: number }[] = [
    { id: "agenda", label: "Agenda", count: mine.length },
    { id: "all", label: "All", count: visible.length },
    { id: "waiting", label: "Waiting on", count: waiting.length },
    { id: "done", label: "Done", count: done.length },
  ];

  return (
    <>
      <PageTitle title="All tasks" />
      <div className="search-box">
      <Icon name="search" />
      <input
        type="search"
        value={search}
        onChange={(e) => setSearch(e.target.value)}
        placeholder="Search titles, notes, quotes, people, tags…"
        aria-label="Search tasks"
      />
      </div>
      <div className="views">
        <div className="segs" role="tablist" aria-label="Which tasks">
        {VIEWS.map((v) => (
          <button key={v.id} role="tab" aria-selected={view === v.id} className={view === v.id ? "seg on" : "seg"} onClick={() => setView(v.id)}>
            {v.label}
            {v.count > 0 && <span className="n">{v.count}</span>}
          </button>
        ))}
        </div>
        <button aria-expanded={showFilters} className={showFilters || tag || area ? "chip-btn on" : "chip-btn"} onClick={() => setShowFilters((v) => !v)}>
          {tag ? `Filter: ${tag}` : area ? `Category: ${area}` : "Filter"}
        </button>
      </div>
      {showFilters && (
        <div className="filters">
          <div className="chips">
            {matters.length > 0 && (
              <button className={byMatter && !related ? "chip-btn on" : "chip-btn"} onClick={() => { setByMatter((v) => !v); setRelated(false); }}>
                By matter
              </button>
            )}
            <button className={related ? "chip-btn on" : "chip-btn"} onClick={() => setRelated((v) => !v)}>
              Group related
            </button>
            {areas.map((a) => (
              <button key={a} className={area === a ? "chip-btn on" : "chip-btn"} onClick={() => setArea(area === a ? null : a)}>
                {a}
              </button>
            ))}
          </div>
          {tagCloud.length > 0 && (
            <div className="chips">
              {tagCloud.map((t) => (
                <button
                  key={t}
                  className={tag?.toLowerCase() === t.toLowerCase() ? "chip-btn on" : "chip-btn"}
                  onClick={() => setTag(tag?.toLowerCase() === t.toLowerCase() ? null : t)}
                >
                  {t}
                </button>
              ))}
            </div>
          )}
        </div>
      )}

      {view === "done" ? (
        done.length === 0 ? (
          <Empty title="Nothing done yet" body="Tasks you tick off appear here, newest first." />
        ) : (
          <Group title="Done" items={done} mutate={mutate} />
        )
      ) : view === "waiting" ? (
        waiting.length === 0 ? (
          <Empty title="Nobody owes you anything" body="When someone promises you something, it lands here so you know who to chase." />
        ) : (
          <Group title="Waiting on" items={waiting} mutate={mutate} />
        )
      ) : view === "all" ? (
        visible.length === 0 ? (
          <Empty title="Nothing here" body={search || tag || area ? "Nothing matches. Clear the search or filter." : "Add a task, or let your phone find them."} />
        ) : (
          <Group title="All" items={visible} mutate={mutate} />
        )
      ) : mine.length === 0 ? (
        <Empty title="Nothing on" body={search || tag || area ? "Nothing matches. Clear the search or filter." : "Overdue, today and upcoming tasks appear here."} />
      ) : grouped ? (
        <>
          {grouped.bundles.map((b) => (
            <Group
              key={b.key}
              title={b.label}
              subtitle={b.reason}
              items={b.tasks}
              mutate={mutate}
              onCompleteAll={() =>
                void mutate(() => Promise.all(b.tasks.map((t) => patchTask(t.id, { status: "COMPLETED" }))).then(() => undefined))
              }
            />
          ))}
          <Group title={grouped.bundles.length ? "On their own" : "Tasks"} items={grouped.loose} mutate={mutate} />
        </>
      ) : (
        <>
          {filed?.list.map((g) => (
            <Group key={g.matter.id} title={g.matter.name} subtitle={g.matter.summary} items={g.tasks} mutate={mutate} />
          ))}
          <Group title="Overdue" alert items={keep(groups.overdue)} mutate={mutate} />
          <Group title="Today" items={keep(groups.today)} mutate={mutate} />
          <Group title="Upcoming" items={keep(groups.upcoming)} mutate={mutate} />
          <Group title="No date" items={keep(groups.undated)} mutate={mutate} />
        </>
      )}
    </>
  );
}

function Group({
  title,
  items,
  mutate,
  alert = false,
  onCompleteAll,
  subtitle,
}: {
  title: string;
  items: Task[];
  mutate: Mutate;
  alert?: boolean;
  /** For a matter or a bundle: one line on what holds it together. */
  subtitle?: string | null;
  /** For a bundle: tick everything in it off at once. */
  onCompleteAll?: () => void;
}) {
  if (items.length === 0) return null;
  return (
    <Section
      title={title}
      note={`${items.length}`}
      alert={alert}
      action={onCompleteAll && <button className="link" onClick={onCompleteAll}>Complete all</button>}
    >
      {subtitle && <p className="quiet">{subtitle}</p>}
      <div className="list">
        {items.map((t) => (
          <TaskRow key={t.id} task={t} mutate={mutate} />
        ))}
      </div>
    </Section>
  );
}

export function ReviewRow({ item, mutate }: { item: ReviewItem; mutate: Mutate }) {
  const [open, setOpen] = useState(false);
  const decided = item.web_decision;

  return (
    <div className={open ? "row-wrap open" : "row-wrap"}>
      <div className="row no-tick">
        <button className="body as-button" onClick={() => setOpen((v) => !v)} aria-expanded={open}>
          <span className="title">{item.title}</span>
          <span className="sub">
            {item.due_at && <span>{due(item.due_at)}</span>}
            {item.source_label && <span>{item.source_label}</span>}
            {item.confidence != null && (
              <span className="pill">{Math.round(item.confidence * 100)}% sure</span>
            )}
            {decided && (
              <span className="pill">
                <Icon name="hourglass" size={16} />
                {decided === "APPROVED" ? "Approved" : "Rejected"}, waiting for your phone
              </span>
            )}
          </span>
        </button>
      </div>

      {open && (
        <div className="detail">
          {item.evidence && <div className="quote">“{item.evidence}”</div>}
          {item.reasoning && <p className="reasoning">{item.reasoning}</p>}
          <dl className="facts">
            <Fact label="Happened" value={fullDate(item.occurred_at)} />
            <Fact label="Source" value={item.source_type.toLowerCase()} />
            {item.source_app && <Fact label="App" value={item.source_app} />}
            {item.inference_origin && <Fact label="Engine" value={item.inference_origin} />}
          </dl>

          {decided ? (
            <div className="actions">
              <button className="btn" onClick={() => void mutate(() => decideReview(item.id, decided))}>
                Still waiting, leave as {decided === "APPROVED" ? "approved" : "rejected"}
              </button>
              <button
                className="btn"
                onClick={() =>
                  void mutate(() => decideReview(item.id, decided === "APPROVED" ? "REJECTED" : "APPROVED"))
                }
              >
                Change to {decided === "APPROVED" ? "reject" : "approve"}
              </button>
            </div>
          ) : (
            <div className="actions">
              <button className="btn strong" onClick={() => void mutate(() => decideReview(item.id, "APPROVED"))}>
                Approve
              </button>
              <button className="btn danger" onClick={() => void mutate(() => decideReview(item.id, "REJECTED"))}>
                Reject
              </button>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
