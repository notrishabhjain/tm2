-- TaskMind schema v10 - people, and whose promise a maybe is (app 1.50)
--
-- Run this ONCE in the Supabase SQL editor, after schema.sql and schema_v2.sql
-- to schema_v9.sql. If you use the PM Workspace app in the same Supabase
-- project you do not need to: its own migration already contains this.
--
--   people             the name and number of people your tasks came from, so
--                      a follow-up can be opened in WhatsApp from the browser.
--                      Only people on a task you still have; nobody else from
--                      your contacts
--   review_items.tags  "waiting-on" or "promised" on a maybe, so saying yes to
--                      it keeps whose promise it is
--
-- The phone checks for both before each sync and sends nothing here until they
-- exist. Safe to run twice.

create table if not exists public.people (
    -- made by the phone from the account and the name, so pushing again updates it
    id          text primary key,
    owner       uuid not null default auth.uid() references auth.users (id) on delete cascade,
    name        text not null,
    phone       text,
    updated_at  timestamptz not null,
    synced_at   timestamptz not null default now()
);

create index if not exists people_owner_idx on public.people (owner, name);

alter table public.people enable row level security;

drop policy if exists people_owner_all on public.people;
create policy people_owner_all
    on public.people
    for all
    using      (auth.uid() = owner)
    with check (auth.uid() = owner);

drop trigger if exists people_touch_synced_at on public.people;
create trigger people_touch_synced_at
    before insert or update on public.people
    for each row execute function public.touch_synced_at();

alter table public.review_items
    add column if not exists tags text[] not null default '{}';
