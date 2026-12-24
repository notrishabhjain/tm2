"use client";

import { useMemo } from "react";
import type { Task } from "@/lib/types";
import { people, tone, type Person } from "@/lib/people";
import { TaskRow } from "./TaskRow";
import { type Mutate, PageTitle, Section, Badge, Empty } from "./parts";

export function PeopleView({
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
