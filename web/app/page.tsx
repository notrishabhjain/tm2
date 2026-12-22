"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";
import type { Session } from "@supabase/supabase-js";
import { isConfigured, missingConfig, supabase } from "@/lib/supabase";
import type { Matter, NewTask, Priority, ReviewItem, Task } from "@/lib/types";
import {
  addTask,
  cancelNewTask,
  decideReview,
  isoToIstLocal,
  istLocalToIso,
  ownerPatch,
  patchTask,
  type TaskPatch,
} from "@/lib/mutations";
import { bundles, isWaitingOn } from "@/lib/relate";
import { initials, meta, people, personOf, tone, where, who, type Person } from "@/lib/people";
import TwinPanel from "./TwinPanel";
import { due, fullDate, isOverdue, isToday, priorityLabel, relative, todayKey } from "@/lib/format";

const PRIORITIES: Priority[] = ["URGENT", "HIGH", "MEDIUM", "LOW"];

export default function Page() {
  const [session, setSession] = useState<Session | null>(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    if (!isConfigured) {
      setReady(true);
      return;
    }
    supabase.auth.getSession().then(({ data }) => {
      setSession(data.session);
      setReady(true);
    });
    const { data: sub } = supabase.auth.onAuthStateChange((_event, s) => setSession(s));
    return () => sub.subscription.unsubscribe();
  }, []);

  if (!isConfigured) return <NotConfigured />;
  if (!ready) return null;
  return session ? <Dashboard email={session.user.email ?? ""} /> : <Login />;
}

/**
 * Shown when the deployment has no Supabase settings.
 *
 * Named on screen rather than left in a build log: whoever opens this page is
 * the person who can go and set them, and "it is blank" is not a diagnosis.
 */
function NotConfigured() {
  return (
    <div className="login">
      <h1>Almost there</h1>
      <p className="sub">
        This deployment has no Supabase settings, so there is nothing for it to read.
      </p>
      <div className="error">
        Missing: {missingConfig.join(" and ")}
      </div>
      <p className="sub" style={{ marginTop: 20 }}>
        Add them in the Vercel project under <strong>Settings → Environment Variables</strong>, tick
        every environment (Production, Preview and Development), then redeploy. Both values are on
        the Supabase project&rsquo;s <strong>Settings → API</strong> page. Use the <strong>anon</strong>{" "}
        key, never <code>service_role</code>.
      </p>
    </div>
  );
}

/* -- login --------------------------------------------------------------- */

function Login() {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    const { error } = await supabase.auth.signInWithPassword({ email, password });
    if (error) setError(error.message);
    setBusy(false);
  }

  return (
    <div className="login">
      <h1>TaskMind</h1>
      <p className="sub">Sign in with the same account your phone is paired to.</p>
      <form onSubmit={submit}>
        <label className="field">
          <span>Email</span>
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoComplete="username" />
        </label>
        <label className="field">
          <span>Password</span>
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
            autoComplete="current-password"
          />
        </label>
        <button className="primary" type="submit" disabled={busy}>
          {busy ? "Signing in…" : "Sign in"}
        </button>
        {error && <div className="error">{error}</div>}
      </form>
    </div>
  );
}

/* -- dashboard ----------------------------------------------------------- */

/**
 * The same four places as the phone (v1.40): Today to decide and do, People
 * for who owes what, Ask for the Twin, Tasks for everything.
 */
type Tab = "today" | "people" | "ask" | "tasks";

/** Opens a person's page from anywhere a name is shown (v1.41). */
const PersonContext = createContext<(name: string) => void>(() => {});

const TABS: { id: Tab; label: string; icon: string }[] = [
  {
    id: "today",
    label: "Today",
    icon: "M12 3v2M12 19v2M5.6 5.6l1.4 1.4M17 17l1.4 1.4M3 12h2M19 12h2M5.6 18.4L7 17M17 7l1.4-1.4M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8z",
  },
  {
    id: "people",
    label: "People",
    icon: "M9 11a3.5 3.5 0 1 0 0-7a3.5 3.5 0 1 0 0 7zM2.5 20c0-3.3 2.9-5.5 6.5-5.5s6.5 2.2 6.5 5.5M16 4.3a3.5 3.5 0 0 1 0 6.4M18 14.8c2.1.7 3.5 2.6 3.5 5.2",
  },
  {
    id: "ask",
    label: "Ask",
    icon: "M12 3l1.8 4.7L18.5 9.5l-4.7 1.8L12 16l-1.8-4.7L5.5 9.5l4.7-1.8zM18.5 15l.9 2.1 2.1.9-2.1.9-.9 2.1-.9-2.1-2.1-.9 2.1-.9z",
  },
  { id: "tasks", label: "Tasks", icon: "M9 6h11M9 12h11M9 18h11M4 6l1 1 2-2M4 12l1 1 2-2M4 18l1 1 2-2" },
];

function Icon({ d, size = 22 }: { d: string; size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={2} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d={d} />
    </svg>
  );
}

const dayLine = new Intl.DateTimeFormat("en-GB", { timeZone: "Asia/Kolkata", weekday: "long", day: "numeric", month: "long" });

function Dashboard({ email }: { email: string }) {
  const [tab, setTab] = useState<Tab>("today");
  const [tasks, setTasks] = useState<Task[]>([]);
  const [reviews, setReviews] = useState<ReviewItem[]>([]);
  const [queued, setQueued] = useState<NewTask[]>([]);
  const [matters, setMatters] = useState<Matter[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [adding, setAdding] = useState(false);
  const [menu, setMenu] = useState(false);
  // v1.41: a person's name anywhere on the page opens their page.
  const [person, setPerson] = useState<string | null>(null);
  const openPerson = useCallback((name: string) => {
    setPerson(name);
    setTab("people");
  }, []);

  const load = useCallback(async () => {
    const [t, r, q] = await Promise.all([
      supabase.from("tasks").select("*").neq("status", "DELETED").order("due_at", { nullsFirst: false }),
      supabase.from("review_items").select("*").order("created_at", { ascending: false }),
      supabase.from("web_new_tasks").select("*").order("created_at", { ascending: true }),
    ]);
    // Matters are read on their own, and a failure is not an error: before
    // schema_v4.sql has been run the table does not exist.
    const m = await supabase.from("matters").select("*").order("name");
    setMatters(m.error ? [] : (m.data as Matter[]));
    const failed = t.error ?? r.error ?? q.error;
    if (failed) {
      setError(failed.message);
    } else {
      setError(null);
      setTasks(t.data as Task[]);
      setReviews(r.data as ReviewItem[]);
      setQueued(q.data as NewTask[]);
    }
    setLoading(false);
  }, []);

  useEffect(() => {
    void load();
    // The phone pushes on its own schedule, so poll quietly rather than let
    // the page go stale while it is being looked at.
    const timer = setInterval(() => void load(), 60_000);
    return () => clearInterval(timer);
  }, [load]);

  /**
   * Runs a write, then re-reads. Deliberately not optimistic: a write that
   * fails silently and leaves the screen looking right is the one failure
   * that would make this page untrustworthy.
   */
  const mutate = useCallback(
    async (fn: () => Promise<void>) => {
      try {
        setError(null);
        await fn();
      } catch (e) {
        setError(e instanceof Error ? e.message : "That change did not save.");
      }
      await load();
    },
    [load],
  );

  const allActive = useMemo(() => tasks.filter((t) => t.status === "ACTIVE" && !t.parent_task_id), [tasks]);
  const inbox = useMemo(
    () => allActive.filter((t) => t.inbox === true).sort((a, b) => b.created_at.localeCompare(a.created_at)),
    [allActive],
  );
  const active = useMemo(() => allActive.filter((t) => t.inbox !== true), [allActive]);

  // One number for "to decide", here and on the phone: new tasks and the unsure ones.
  const toDecide = inbox.length + reviews.filter((r) => !r.web_decision).length;

  const lastSync = useMemo(() => {
    const stamps = [...tasks, ...reviews].map((r) => r.synced_at).filter(Boolean);
    return stamps.length ? stamps.reduce((a, b) => (a > b ? a : b)) : null;
  }, [tasks, reviews]);

  const initialsOf = initials(email.split("@")[0].replace(/[._-]+/g, " "));

  return (
    <PersonContext.Provider value={openPerson}>
    <div className="shell">
      <header className="top">
        <span className="brand">TaskMind</span>
        <nav className="tabs" aria-label="Main">
          {TABS.map((t) => (
            <button
              key={t.id}
              className="tab"
              aria-current={tab === t.id ? "page" : undefined}
              onClick={() => {
                setTab(t.id);
                if (t.id === "people") setPerson(null);
              }}
            >
              <span className="tab-pill">
                <Icon d={t.icon} />
                {t.id === "today" && toDecide > 0 && <span className="badge-dot">{toDecide}</span>}
              </span>
              <span className="tab-label">{t.label}</span>
            </button>
          ))}
        </nav>
        <div className="spacer" />
        <div className="me">
          <button className="avatar" aria-label="Account" aria-expanded={menu} onClick={() => setMenu((v) => !v)}>
            {initialsOf}
          </button>
          {menu && (
            <div className="menu" role="menu">
              <div className="menu-who">{email}</div>
              <button role="menuitem" onClick={() => { setMenu(false); void load(); }}>
                Refresh
              </button>
              <button role="menuitem" onClick={() => void supabase.auth.signOut({ scope: "local" })}>
                Sign out
              </button>
            </div>
          )}
        </div>
      </header>

      {error && <div className="error">{error}</div>}

      {adding && (
        <NewTaskForm
          onCancel={() => setAdding(false)}
          onSave={async (input) => {
            await mutate(() => addTask(input));
            setAdding(false);
          }}
        />
      )}

      {loading && tab !== "ask" ? (
        <div className="empty">Loading…</div>
      ) : tab === "today" ? (
        <TodayView
          inbox={inbox}
          active={active}
          reviews={reviews}
          queued={queued}
          lastSync={lastSync}
          mutate={mutate}
          onSeeWaiting={() => setTab("tasks")}
          onOpenPerson={openPerson}
          onRefresh={() => void load()}
        />
      ) : tab === "people" ? (
        <PeopleView active={active} mutate={mutate} open={person} onOpen={setPerson} />
      ) : tab === "ask" ? (
        <>
          <PageTitle title="Ask" line="Your Twin answers from your phone, with the messages it used." />
          <TwinPanel />
        </>
      ) : (
        <TasksView tasks={tasks} active={active} matters={matters} mutate={mutate} onOpenPerson={openPerson} />
      )}

      {!adding && tab !== "ask" && (
        <button className="fab" onClick={() => setAdding(true)}>
          <Icon d="M12 5v14M5 12h14" />
          New
        </button>
      )}

      <p className="foot">
        {lastSync ? `Phone last sent ${relative(lastSync)}. ` : ""}Changes here reach your phone on its next sync.
      </p>
    </div>
    </PersonContext.Provider>
  );
}

/* -- pieces -------------------------------------------------------------- */

type Mutate = (fn: () => Promise<void>) => Promise<void>;

function PageTitle({ title, line }: { title: string; line?: string }) {
  return (
    <div className="page-title">
      {line && <p className="page-line">{line}</p>}
      <h1>{title}</h1>
    </div>
  );
}

function Section({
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

function Badge({ name, size = 32 }: { name: string; size?: number }) {
  return (
    <span className={`face tone-${tone(name)}`} style={{ width: size, height: size, fontSize: Math.round(size * 0.38) }} aria-hidden="true">
      {initials(name)}
    </span>
  );
}

function Empty({ title, body }: { title: string; body: string }) {
  return (
    <div className="empty">
      <strong>{title}</strong>
      {body}
    </div>
  );
}

/* -- Today ---------------------------------------------------------------- */

function TodayView({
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
        <span className="dot" />
        {lastSync ? `Phone last sent ${relative(lastSync)}` : "Your phone has not sent anything yet"}
        {stale && " - open TaskMind on the phone to sync"}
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
          {inbox.length > 0 && <div className={allDecide ? "decide-list" : "decide-stack"} data-behind={Math.min(inbox.length - 1, 2)}>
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
          {waiting.slice(0, 3).map((t) => (
            <WaitingCard key={t.id} task={t} mutate={mutate} onOpenPerson={onOpenPerson} />
          ))}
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
            <Badge name={name} size={28} />
            <strong>{name}</strong>
          </button>
        )}
        <span>{[src, relative(task.created_at)].filter(Boolean).join(" · ")}</span>
      </div>
      <h3>{task.title}</h3>
      {task.evidence && <p className="said">&ldquo;{task.evidence}&rdquo;</p>}
      <div className="pills">
        {task.due_at && <span className={isOverdue(task.due_at) ? "pill danger" : "pill"}>Due {due(task.due_at).toLowerCase()}</span>}
        {theirs && <span className="pill amber">They do it</span>}
        {unclear && <span className="pill amber">Not sure who does it</span>}
      </div>
      <div className="decide-actions">
        <button className="btn strong" onClick={() => void mutate(() => patchTask(task.id, { inbox: false }))}>
          {theirs ? "Keep" : "Add to list"}
        </button>
        <button className="btn tonal" onClick={() => void mutate(() => patchTask(task.id, { inbox: false, planned_for: todayKey() }))}>
          Today
        </button>
        <button className="btn tonal" onClick={() => void mutate(() => patchTask(task.id, ownerPatch(task.tags, theirs)))}>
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
          <span className={isOverdue(item.due_at) ? "pill danger" : "pill"}>Due {due(item.due_at).toLowerCase()}</span>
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

/** A promise owed to you, in amber. */
function WaitingCard({ task, mutate, onOpenPerson }: { task: Task; mutate: Mutate; onOpenPerson: (name: string) => void }) {
  const name = personOf(task) ?? who(task);
  const person = personOf(task);
  return (
    <div className="waiting">
      {name && (
        <button className="person-link" disabled={!person} onClick={() => person && onOpenPerson(person)} aria-label={`Open ${name}`}>
          <Badge name={name} size={36} />
        </button>
      )}
      <div className="body">
        <span className="title">{task.title}</span>
        <span className="sub">{meta(task) || "Promised to you"}</span>
      </div>
      <button className="btn amber" onClick={() => void mutate(() => patchTask(task.id, { status: "COMPLETED" }))}>
        Done
      </button>
    </div>
  );
}

/* -- People --------------------------------------------------------------- */

function PeopleView({
  active,
  mutate,
  open,
  onOpen,
}: {
  active: Task[];
  mutate: Mutate;
  open: string | null;
  onOpen: (name: string | null) => void;
}) {
  const list = useMemo(() => people(active), [active]);
  const picked = list.find((p) => p.name.toLowerCase() === (open ?? "").toLowerCase()) ?? null;
  const setOpen = onOpen;

  return (
    <>
      <PageTitle title="People" line="Who you owe, and who owes you" />
      {picked ? (
        <PersonPage person={picked} mutate={mutate} onBack={() => setOpen(null)} />
      ) : list.length === 0 ? (
        <Empty
          title="Nobody yet"
          body="When a message, call or email leaves something open between you and someone, they appear here."
        />
      ) : (
        <div className="list">
          {list.map((p) => (
            <button className="row person" key={p.name} onClick={() => setOpen(p.name)}>
              <Badge name={p.name} size={40} />
              <span className="body">
                <span className="title">{p.name}</span>
                <span className="sub">{[...p.youOwe, ...p.theyOwe].map((t) => t.title).slice(0, 1).join("")}</span>
              </span>
              <span className="pills end">
                {p.youOwe.length > 0 && <span className="pill green">You owe {p.youOwe.length}</span>}
                {p.theyOwe.length > 0 && <span className="pill amber">Owes you {p.theyOwe.length}</span>}
              </span>
            </button>
          ))}
        </div>
      )}
    </>
  );
}

function PersonPage({ person, mutate, onBack }: { person: Person; mutate: Mutate; onBack: () => void }) {
  return (
    <div className="person-page">
      <div className={`person-head tone-${tone(person.name)}`}>
        <button className="link back" onClick={onBack}>
          ← People
        </button>
        <div className="person-id">
          <Badge name={person.name} size={64} />
          <h2>{person.name}</h2>
        </div>
      </div>
      <div className="tiles">
        <div className="tile green">
          <strong>{person.youOwe.length}</strong>
          You owe them
        </div>
        <div className="tile amber">
          <strong>{person.theyOwe.length}</strong>
          They owe you
        </div>
      </div>
      {person.youOwe.length > 0 && (
        <Section title="You owe">
          <div className="list">
            {person.youOwe.map((t) => (
              <TaskRow key={t.id} task={t} mutate={mutate} />
            ))}
          </div>
        </Section>
      )}
      {person.theyOwe.length > 0 && (
        <Section title="They owe you">
          <div className="list">
            {person.theyOwe.map((t) => (
              <TaskRow key={t.id} task={t} mutate={mutate} />
            ))}
          </div>
        </Section>
      )}
      <p className="hint">Your chats and call recordings stay on your phone; open their page there to see them.</p>
    </div>
  );
}

/* -- Tasks ---------------------------------------------------------------- */

type View = "agenda" | "all" | "waiting" | "done";

function TasksView({
  tasks,
  active,
  matters,
  mutate,
  onOpenPerson,
}: {
  tasks: Task[];
  active: Task[];
  matters: Matter[];
  mutate: Mutate;
  onOpenPerson: (name: string) => void;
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
      <PageTitle title="Tasks" />
      <input
        className="search"
        type="search"
        value={search}
        onChange={(e) => setSearch(e.target.value)}
        placeholder="Search titles, notes, quotes, people, tags…"
        aria-label="Search tasks"
      />
      <div className="chips" role="tablist">
        {VIEWS.map((v) => (
          <button key={v.id} role="tab" aria-selected={view === v.id} className={view === v.id ? "chip-btn on" : "chip-btn"} onClick={() => setView(v.id)}>
            {v.label}
            {v.count > 0 && <span className="n">{v.count}</span>}
          </button>
        ))}
        <span className="spacer" />
        <button className={showFilters || tag || area ? "chip-btn on" : "chip-btn"} onClick={() => setShowFilters((v) => !v)}>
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

function TaskRow({ task, mutate, onOpenPerson }: { task: Task; mutate: Mutate; onOpenPerson?: (name: string) => void }) {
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
          className={`tick ${completed ? "done" : ""} ${overdue ? "late" : ""} p-${task.priority}`}
          aria-label={completed ? `Reopen ${task.title}` : `Complete ${task.title}`}
          onClick={() => void mutate(() => patchTask(task.id, { status: completed ? "ACTIVE" : "COMPLETED" }))}
        >
          {completed && <Icon d="M5 12l5 5 9-10" size={14} />}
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
          <span className={overdue ? "sub late" : "sub"}>
            {task.due_at && <span>{due(task.due_at)}</span>}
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
                <Badge name={name} size={18} />
                {name}
              </span>
            )}
            {onToday && !completed && <span className="pill green small">Today</span>}
            {theirs && <span className="pill amber small">Waiting on</span>}
          </span>
        </button>
      </div>

      {open && !editing && (
        <div className="detail">
          {task.evidence && (
            <div className="quote">
              {(name || where(task)) && (
                <div className="quote-from">
                  {name && <Badge name={name} size={24} />}
                  {[name, where(task)].filter(Boolean).join(" · ")}
                </div>
              )}
              &ldquo;{task.evidence}&rdquo;
            </div>
          )}
          {task.notes && <p className="notes">{task.notes}</p>}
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

          {captured && !completed && (
            <div className="owner" role="group" aria-label="Whose move">
              <span>Whose move</span>
              <button className={theirs ? "seg" : "seg on"} onClick={() => theirs && void mutate(() => patchTask(task.id, ownerPatch(task.tags, true)))}>
                Mine
              </button>
              <button className={theirs ? "seg on" : "seg"} onClick={() => !theirs && void mutate(() => patchTask(task.id, ownerPatch(task.tags, false)))}>
                {personOf(task) ? `${personOf(task)!.split(" ")[0]}'s` : "Theirs"}
              </button>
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
          <p className="hint">The full message or transcript stays on your phone and is not sent here.</p>
        </div>
      )}

      {open && editing && (
        <TaskEditor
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

function TaskEditor({
  task,
  onSave,
  onCancel,
}: {
  task: Task;
  onSave: (patch: TaskPatch) => Promise<void>;
  onCancel: () => void;
}) {
  const [title, setTitle] = useState(task.title);
  const [notes, setNotes] = useState(task.notes ?? "");
  const [dueLocal, setDueLocal] = useState(isoToIstLocal(task.due_at));
  const [priority, setPriority] = useState<Priority>(task.priority);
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
    <form className="detail editor" onSubmit={submit}>
      <label className="field">
        <span>Title</span>
        <input value={title} onChange={(e) => setTitle(e.target.value)} required />
      </label>
      <label className="field">
        <span>Notes</span>
        <textarea rows={3} value={notes} onChange={(e) => setNotes(e.target.value)} />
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
          {busy ? "Saving…" : "Save"}
        </button>
        <button className="btn" type="button" onClick={onCancel}>
          Cancel
        </button>
        {dueLocal && (
          <button className="btn" type="button" onClick={() => setDueLocal("")}>
            Clear date
          </button>
        )}
      </div>
      <p className="hint">Dates are read as IST, the same way your phone reads them.</p>
    </form>
  );
}

function NewTaskForm({
  onSave,
  onCancel,
}: {
  onSave: (input: { title: string; notes: string | null; due_at: string | null; priority: Priority }) => Promise<void>;
  onCancel: () => void;
}) {
  const [title, setTitle] = useState("");
  const [notes, setNotes] = useState("");
  const [dueLocal, setDueLocal] = useState("");
  const [priority, setPriority] = useState<Priority>("MEDIUM");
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
    <form className="new-task" onSubmit={submit}>
      <label className="field">
        <span>New task</span>
        <input
          value={title}
          onChange={(e) => setTitle(e.target.value)}
          placeholder="What needs doing?"
          autoFocus
          required
        />
      </label>
      <label className="field">
        <span>Notes</span>
        <textarea rows={2} value={notes} onChange={(e) => setNotes(e.target.value)} />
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
          {busy ? "Adding…" : "Add"}
        </button>
        <button className="btn" type="button" onClick={onCancel}>
          Cancel
        </button>
      </div>
      <p className="hint">It appears on your phone at the next sync, and in this list until then.</p>
    </form>
  );
}

function ReviewRow({ item, mutate }: { item: ReviewItem; mutate: Mutate }) {
  const [open, setOpen] = useState(false);
  const decided = item.web_decision;

  return (
    <div className={open ? "row-wrap open" : "row-wrap"}>
      <div className="row">
        <button className="body as-button" onClick={() => setOpen((v) => !v)} aria-expanded={open}>
          <span className="title">{item.title}</span>
          <span className="sub">
            {item.due_at && <span>{due(item.due_at)}</span>}
            {item.source_label && <span>{item.source_label}</span>}
            {item.confidence != null && (
              <span className="pill small">{Math.round(item.confidence * 100)}% sure</span>
            )}
            {decided && (
              <span className="pill amber small">
                {decided === "APPROVED" ? "approved" : "rejected"} — waiting for your phone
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
                Still waiting — leave as {decided === "APPROVED" ? "approved" : "rejected"}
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

function Fact({ label, value }: { label: string; value: string }) {
  return (
    <div className="fact">
      <dt>{label}</dt>
      <dd>{value}</dd>
    </div>
  );
}
