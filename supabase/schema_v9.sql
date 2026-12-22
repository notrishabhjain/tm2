-- TaskMind schema v9 - edits made in two places at once (app 1.48)
--
-- Run this ONCE in the Supabase SQL editor, after schema.sql and schema_v2.sql
-- to schema_v8.sql. If you use the PM Workspace app in the same Supabase
-- project you do not need to: its own migration already contains this.
--
-- The phone and a browser (the web page, or PM) can change the same task
-- before they have heard from each other. Until now the later edit replaced
-- the whole task, so a new due date set in one place was lost to a new title
-- typed in the other. This keeps them apart, field by field:
--
--   web_changes  what browsers changed that the phone has not read yet, per
--                field: when, and the value the phone last sent
--   web_seen_at  sent by the phone with each push: how far it has read
--
-- With them the phone takes only the fields that really changed, and its next
-- push cannot undo an edit it has not seen. A phone from before 1.48 sends no
-- web_seen_at and syncs as it always did. Safe to run twice.

alter table public.tasks add column if not exists web_changes  jsonb not null default '{}'::jsonb;
alter table public.tasks add column if not exists web_seen_at timestamptz;

create or replace function public.tm_web_merge() returns trigger
language plpgsql set search_path = public as $$
declare
    v_fields constant text[] := array['title','notes','due_at','reminder_at','priority','status','tags',
                                      'recurrence_rule','area','planned_for','inbox','matter_id'];
    o  jsonb := to_jsonb(old);
    n  jsonb := to_jsonb(new);
    c  jsonb := coalesce(old.web_changes, '{}'::jsonb);
    keep jsonb := '{}'::jsonb;
    k  text;
begin
    if new.web_updated_at is not null and new.web_updated_at is distinct from old.web_updated_at then
        -- an edit from a browser: note each field it changed, and what the phone last sent for it
        foreach k in array v_fields loop
            if n ? k and (n -> k) is distinct from (o -> k) then
                c := c || jsonb_build_object(k, jsonb_build_object(
                    'at', new.web_updated_at, 'was', coalesce(c -> k -> 'was', o -> k)));
            end if;
        end loop;
    elsif new.web_seen_at is null then
        c := '{}'::jsonb;                       -- a phone from before this: it sends whole rows, as it always did
    else
        -- the phone's push: a browser edit it has not read yet is kept, everything else is the phone's
        for k in select jsonb_object_keys(c) loop
            if (c -> k ->> 'at')::timestamptz > new.web_seen_at then
                keep := keep || jsonb_build_object(k, o -> k);
            else
                c := c - k;
            end if;
        end loop;
        if keep <> '{}'::jsonb then new := jsonb_populate_record(new, keep); end if;
    end if;
    new.web_changes := c;
    return new;
end $$;

drop trigger if exists tm_web_merge on public.tasks;
create trigger tm_web_merge before update on public.tasks
    for each row execute function public.tm_web_merge();
