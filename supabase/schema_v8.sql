-- TaskMind schema v8 - instant sync (app 1.45)
--
-- Puts the tables the phone listens to into Supabase Realtime's publication, so
-- a task made or ticked off in the PM app or the web page reaches the phone in
-- seconds instead of at its next scheduled check. Without this file everything
-- still works; the phone just relies on its timer (Settings > Web access >
-- Also check every) and on the Sync now button.
--
-- Safe to run twice.

do $$
declare t text;
begin
    if exists (select 1 from pg_publication where pubname = 'supabase_realtime') then
        foreach t in array array['tasks', 'web_new_tasks', 'review_items'] loop
            if to_regclass('public.' || t) is not null
               and not exists (select 1 from pg_publication_tables
                               where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = t) then
                execute format('alter publication supabase_realtime add table public.%I', t);
            end if;
        end loop;
    end if;
end $$;
