"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import type { Session } from "@supabase/supabase-js";
import { isConfigured, supabase } from "@/lib/supabase";
import type { Matter, NewTask, ReviewItem, Task } from "@/lib/types";
import { addTask } from "@/lib/mutations";
import { initials } from "@/lib/people";
import TwinPanel from "./TwinPanel";
import { relative } from "@/lib/format";
import { TaskForm } from "./TaskRow";
import { NotConfigured, Login } from "./SignIn";
import type { IconName } from "./icons";
import { PersonContext, Icon, PageTitle } from "./parts";
import { TodayView } from "./TodayView";
import { PeopleView } from "./PeopleView";
import { TasksView } from "./TasksView";
import { LookPanel } from "./LookPanel";
import { watchLook } from "@/lib/look";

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
 * The same four places as the phone (v1.40): Today to decide and do, People
 * for who owes what, Ask for the Twin, Tasks for everything.
 */
type Tab = "today" | "people" | "ask" | "tasks";

const TABS: { id: Tab; label: string; icon: IconName }[] = [
  { id: "today", label: "Today", icon: "house" },
  { id: "people", label: "People", icon: "users" },
  { id: "ask", label: "Ask", icon: "sparkles" },
  { id: "tasks", label: "Tasks", icon: "square-check" },
];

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
  const [looking, setLooking] = useState(false);
  useEffect(() => watchLook(), []);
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
    <>
      <header className="top"><div className="bar">
        <span className="brand"><img src="/icon.svg" alt="" width={32} height={32} />TaskMind</span>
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
                <Icon name={t.icon} size={24} />
                {t.id === "today" && toDecide > 0 && <span className="count" aria-label={`${toDecide} to decide`}>{toDecide}</span>}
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
                <Icon name="refresh-cw" />
                Refresh
              </button>
              <button role="menuitem" onClick={() => { setMenu(false); setLooking(true); window.scrollTo(0, 0); }}>
                <Icon name="sliders-horizontal" />
                Look
              </button>
              <button role="menuitem" onClick={() => void supabase.auth.signOut({ scope: "local" })}>
                <Icon name="log-out" />
                Sign out
              </button>
            </div>
          )}
        </div>
      </div></header>
      <main className="shell">

      {error && <div className="error" role="alert"><Icon name="triangle-alert" /><span>{error}</span></div>}

      {looking && <LookPanel onClose={() => setLooking(false)} />}

      {adding && (
        <TaskForm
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
        <TasksView tasks={tasks} active={active} matters={matters} mutate={mutate} />
      )}

      {!adding && tab !== "ask" && (
        <button className="fab" onClick={() => setAdding(true)}>
          <Icon name="plus" size={24} />
          <span>New task</span>
        </button>
      )}

      <p className="foot">
        {lastSync ? `Phone last sent ${relative(lastSync)}. ` : ""}Changes here reach your phone on its next sync.
      </p>
      </main>
    </>
    </PersonContext.Provider>
  );
}
