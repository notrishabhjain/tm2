-- TaskMind web sync, part seven: where a browser-typed task came from (v1.44).
--
-- Run this ONCE in the Supabase SQL editor, after schema.sql and schema_v2.sql
-- to schema_v6.sql. Idempotent, like the others.
--
-- One nullable column on tasks:
--   web_origin_id  the id of the web_new_tasks row the phone made this task
--                  from, or null for every task that did not come from there
--
-- Anything that queues a task through web_new_tasks under an id of its own -
-- the PM Workspace app does - can then find the task the phone made from it,
-- instead of guessing by title. The phone sends the column once per such
-- task, in a batch of its own, and only after it has seen the column exists,
-- so sync keeps working before this script is run. Nothing else writes it.

alter table public.tasks
    add column if not exists web_origin_id text;

create index if not exists tasks_web_origin_idx
    on public.tasks (owner, web_origin_id)
    where web_origin_id is not null;
