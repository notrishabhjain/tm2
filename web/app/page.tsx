"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import type { Session } from "@supabase/supabase-js";
import { isConfigured, supabase } from "@/lib/supabase";
import type { Matter, NewTask, ReviewItem, Task } from "@/lib/types";
import { addTask } from "@/lib/mutations";
import { isWaitingOn } from "@/lib/relate";
import TwinPanel from "./TwinPanel";
import { relative } from "@/lib/format";
import { TaskForm } from "./TaskRow";
import { NotConfigured, Login } from "./SignIn";
import type { IconName } from "./icons";
import { PersonContext, Icon, PageTitle } from "./parts";
import { TasksTab } from "./TasksTab";
import { ConfirmTab, MAYBE_DONE } from "./ConfirmTab";
import { WaitingTab } from "./WaitingTab";
import { MoreTab, type MorePage } from "./MoreTab";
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
 * The same four places as the phone (v1.55): what you said yes to, what needs
 * your yes, what others owe you, and everything else.
 */
type Tab = "tasks" | "confirm" | "waiting" | "more";

const TABS: { id: Tab; label: string; icon: IconName }[] = [
  { id: "tasks", label: "Tasks", icon: "square-check" },
  { id: "confirm", label: "Confirm", icon: "circle-check" },
  { id: "waiting", label: "Waiting", icon: "hourglass" },
  { id: "more", label: "More", icon: "menu" },
];

function Dashboard({ email }: { email: string }) {
  const [tab, setTab] = useState<Tab>("tasks");
  const [page, setPage] = useState<MorePage | null>(null);
  const [tasks, setTasks] = useState<Task[]>([]);
  const [reviews, setReviews] = useState<ReviewItem[]>([]);
  const [queued, setQueued] = useState<NewTask[]>([]);
  const [matters, setMatters] = useState<Matter[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [adding, setAdding] = useState(false);
  useEffect(() => watchLook(), []);
  // v1.41: a person's name anywhere on the page opens their page.
  const [person, setPerson] = useState<string | null>(null);
  const openPerson = useCallback((name: string) => {
    setPerson(name);
    setTab("more");
    setPage("people");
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

  const mine = useMemo(() => active.filter((t) => !isWaitingOn(t)), [active]);
  const waiting = useMemo(() => active.filter((t) => isWaitingOn(t)), [active]);
  const finished = useMemo(() => active.filter((t) => t.tags.includes(MAYBE_DONE)), [active]);
  const done = useMemo(
    () => tasks.filter((t) => (t.status === "COMPLETED" || t.status === "ARCHIVED") && !t.parent_task_id)
      .sort((a, b) => (b.completed_at ?? "").localeCompare(a.completed_at ?? "")),
    [tasks],
  );

  // One number on Confirm, here and on the phone.
  const toConfirm = inbox.length + reviews.filter((r) => !r.web_decision).length + finished.length;

  const lastSync = useMemo(() => {
    const stamps = [...tasks, ...reviews].map((r) => r.synced_at).filter(Boolean);
    return stamps.length ? stamps.reduce((a, b) => (a > b ? a : b)) : null;
  }, [tasks, reviews]);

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
                setPage(null);
                setAdding(false);
                window.scrollTo(0, 0);
              }}
            >
              <span className="tab-pill">
                <Icon name={t.icon} size={24} />
                {t.id === "confirm" && toConfirm > 0 && <span className="count" aria-label={`${toConfirm} to confirm`}>{toConfirm}</span>}
              </span>
              <span className="tab-label">{t.label}</span>
            </button>
          ))}
        </nav>
      </div></header>
      <main className="shell">

      {error && <div className="error" role="alert"><Icon name="triangle-alert" /><span>{error}</span></div>}

      {tab === "tasks" && !loading && (!lastSync || Date.now() - new Date(lastSync).getTime() > 6 * 60 * 60 * 1000) && (
        <button className="pulse warn" onClick={() => void load()} title="Check again now">
          <Icon name="triangle-alert" />
          {lastSync ? `Phone last sent ${relative(lastSync)}` : "Your phone has not sent anything yet"}. Open TaskMind on the phone to sync.
        </button>
      )}

      {adding && (
        <TaskForm
          onCancel={() => setAdding(false)}
          onSave={async (input) => {
            await mutate(() => addTask(input));
            setAdding(false);
          }}
        />
      )}

      {tab === "more" && page && (
        <button className="link back" onClick={() => (page === "people" && person ? setPerson(null) : setPage(null))}>
          <Icon name="chevron-left" />
          {page === "people" && person ? "All people" : "More"}
        </button>
      )}

      {loading && tab !== "more" ? (
        <div className="empty">Loading…</div>
      ) : tab === "tasks" ? (
        <TasksTab mine={mine} done={done} queued={queued} mutate={mutate} />
      ) : tab === "confirm" ? (
        <ConfirmTab fresh={inbox} finished={finished} reviews={reviews} mutate={mutate} />
      ) : tab === "waiting" ? (
        <WaitingTab waiting={waiting} mutate={mutate} />
      ) : page === "people" ? (
        <PeopleView active={active} mutate={mutate} open={person} onOpen={setPerson} />
      ) : page === "ask" ? (
        <>
          <PageTitle title="Ask TaskMind" line="Your phone answers, with the messages it used." />
          <TwinPanel />
        </>
      ) : page === "search" ? (
        <TasksView tasks={tasks} active={active} matters={matters} mutate={mutate} />
      ) : page === "look" ? (
        <LookPanel onClose={() => setPage(null)} />
      ) : (
        <MoreTab email={email} onOpen={(p) => { setPerson(null); setPage(p); window.scrollTo(0, 0); }} onRefresh={() => void load()} />
      )}

      {!adding && tab === "tasks" && (
        <button className="fab" onClick={() => { setAdding(true); window.scrollTo(0, 0); }}>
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
