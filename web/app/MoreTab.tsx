"use client";

import { supabase } from "@/lib/supabase";
import type { IconName } from "./icons";
import { Icon, PageTitle } from "./parts";

export type MorePage = "people" | "ask" | "search" | "look";

/** More: everything that is not a task to pick up, in the phone's order. */
export function MoreTab({ email, onOpen, onRefresh }: { email: string; onOpen: (p: MorePage) => void; onRefresh: () => void }) {
  const row = (icon: IconName, title: string, line: string | null, onClick: () => void, chevron = true) => (
    <button className="row person" onClick={onClick}>
      <Icon name={icon} size={24} />
      <span className="body">
        <span className="title">{title}</span>
        {line && <span className="sub">{line}</span>}
      </span>
      {chevron && <Icon name="chevron-right" />}
    </button>
  );
  return (
    <>
      <PageTitle title="More" />
      <div className="list">
        {row("users", "People", "What you owe each other", () => onOpen("people"))}
        {row("sparkles", "Ask TaskMind", "Questions, plan my day", () => onOpen("ask"))}
        {row("search", "Search all tasks", null, () => onOpen("search"))}
        {row("sliders-horizontal", "Look", "Colour, text size, light or dark", () => onOpen("look"))}
      </div>
      <div className="list gap-top">
        {row("refresh-cw", "Refresh", "Check for anything new from your phone", onRefresh, false)}
        {row("log-out", "Sign out", email, () => void supabase.auth.signOut({ scope: "local" }), false)}
      </div>
      <p className="hint">Capture, AI and notification settings are on the phone, under More → Settings.</p>
    </>
  );
}
