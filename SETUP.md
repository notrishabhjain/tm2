# Web access — setting it up

This turns your phone's tasks into a private web page you can open on a laptop.

You need two free accounts: **Supabase** (holds the data) and **Vercel** (serves
the page). Neither costs anything at this size, and no card is required.

Nothing syncs until you finish this. Until then the app behaves exactly as it
does today, with everything on the device.

**Time:** about 15 minutes, all of it in a browser.

---

## What gets sent, and what does not

**Sent:** task titles, dates, priority, notes, tags, the contact or app a task
came from, and the short evidence quote that justified it.

**Not sent:** the full text of your messages, and call transcripts. There is no
column for them in the database, so this cannot start happening by accident.

---

## 1. Create the Supabase project

1. Go to **supabase.com**, sign up, and create a **New project**.
2. Name it anything. Set a database password and save it somewhere — you will
   not need it again for this, but losing it is annoying later.
3. Pick the region closest to you (**Mumbai / ap-south-1** for India).
4. Wait for it to finish setting up — a couple of minutes.

## 2. Create the schema

1. In the project, open **SQL Editor** in the left sidebar.
2. Open `supabase/schema.sql` from this repository, copy the whole file.
3. Paste it into the editor and press **Run**.
4. Do the same with `supabase/schema_v2.sql` — the columns that let you edit
   from the browser.
5. And `supabase/schema_v3.sql` — the column that carries the automatic tags.
6. And `supabase/schema_v4.sql` — matters, so the web app can list tasks by
   matter with the phone's one-line summary. Optional: sync works without it,
   and the phone starts sending matters on its own once it is there.
7. And `supabase/schema_v5.sql` — Today, the Inbox and areas, so the web page
   shows what is on today's list, lets you send Inbox items to Today, Later or
   Drop, and filters by area. Optional in the same way: the phone sends these
   only once the columns exist, and re-sends every task once when they appear.
8. And `supabase/schema_v6.sql` — the Twin on the web page.
9. And `supabase/schema_v7.sql` — where a browser-typed task came from. Needed
   only if you also use the PM Workspace app (the `pm` repository): it lets
   that app link the tasks it sends here to the tasks the phone makes from
   them. Optional like the others; the phone (1.44 or later) sends it only
   once the column exists.
10. And `supabase/schema_v8.sql` — instant sync. It switches on Supabase Realtime
   for the task tables, so a task made or ticked off in the PM app or the web page
   reaches the phone in seconds. Optional: without it the phone still syncs on
   its timer (every 10 minutes by default) and on **Sync now**.
11. And `supabase/schema_v9.sql` — edits made in two places at once. The phone and a
   browser can change different parts of the same task before they sync, and both
   changes are kept. **Skip this one if you use the PM Workspace app** in the same
   project: its own update already contains it. Needs phone version 1.48.
12. And `supabase/schema_v10.sql` — the names and numbers of the people your tasks
   came from, and whose promise a maybe is. **Skip this one too if you use PM
   Workspace.** Optional: the phone (1.50 or later) sends them only once there is
   a place for them.

You should see "Success. No rows returned" each time. If you get an error, fix
it and run the whole file again — every statement in all of these files is safe to
run twice.

> **Already set this up?** Run only the files you have not run yet, in order.
> Each one adds to what is there and changes nothing you already have. Run them
> **before** deploying the matching web build: the page copes with a column
> that is not there yet, but it cannot show you tags that do not exist.

## 3. Create your login

1. Open **Authentication → Users** in the sidebar.
2. **Add user → Create new user**.
3. Enter an email and a password. Tick **Auto Confirm User** so you do not have
   to click a confirmation email.

This is the one account. Both the phone and the browser sign in as it.

## 4. Copy the two values you need

Open **Project Settings → API** (or **Data API**) and copy:

- **Project URL** — looks like `https://abcdefghijkl.supabase.co`
- **anon** / **publishable** key — a long string starting `eyJ...`

> The anon key is *meant* to be public; it ships inside every Supabase web
> app's JavaScript. Row-level security is what actually protects your rows, and
> the schema turns it on for both tables.
>
> Do **not** use the `service_role` key anywhere. It bypasses row-level
> security completely.

## 5. Put the web page online

1. Push this repository to GitHub if it is not already there.
2. Go to **vercel.com**, sign in with GitHub, and **Add New → Project**.
3. Import this repository.
4. Set **Root Directory** to `web`. This matters — the repository root is the
   Android app, and Vercel will fail to build if you point it there.
5. Under **Environment Variables**, add both:

   | Name | Value |
   |---|---|
   | `NEXT_PUBLIC_SUPABASE_URL` | the Project URL from step 4 |
   | `NEXT_PUBLIC_SUPABASE_ANON_KEY` | the anon key from step 4 |

   **Tick every environment — Production, Preview and Development.** Vercel
   defaults to Production only, and preview deployments then come up with no
   settings at all. The page says which variable is missing when that happens,
   but it is easier to just tick all three now.

6. **Deploy.**

When it finishes you get a URL like `taskmind-xyz.vercel.app`. Open it — you
should see a sign-in box. Sign in with the account from step 3. It will be
empty, which is correct; the phone has not sent anything yet.

## 6. Pair the phone

1. Open TaskMind → **Settings → Web access**.
2. Paste the **Project URL** and the **anon key**.
3. Enter the email and password from step 3.
4. Tap **Connect**.

It signs in and immediately pushes everything, then tells you how many tasks it
sent. Refresh the web page and they should be there.

---

## Finding things

Both the app and the web page search across the **title, the notes, the
evidence quote, who it came from, and the tags** — so looking for "Sharma" or
"whatsapp" or "invoice" finds the task even when none of those words are in its
title.

### The tags nobody has to type

Every task gets tags worked out from where it came from:

| Tag | What it is |
|---|---|
| `Sharma Ji` | who sent the message, or who the call was with |
| `Project Alpha` | the group chat, when it was one |
| `WhatsApp` | the app it arrived through |
| `call` / `message` / `manual` | how it arrived |
| `payment`, `meeting`, `document`, `send`, `follow-up`, `call-back` | roughly what sort of thing it is |

The last row is worked out from the words in the task and the quote behind it,
in English, Hindi and Hinglish — "paise bhej dena" and "भुगतान करना है" both
come out as `payment`.

These are **worked out, not stored**, which means they apply to every task you
already have, not only new ones. It also means they are only as good as the
rules: if something is tagged oddly, or a category you want is missing, say so
and the rules change — and every existing task re-tags itself.

Tap a tag under the view chips to filter by it; tap it again to clear.

## What you can do from the browser

- **Tick a task off**, or reopen it.
- **Edit** the title, notes, due date and priority.
- **Archive or delete.**
- **Approve or reject** a review item.
- **Add a task.** It shows as "not on your phone yet" until the phone picks it
  up, because the phone is what actually creates it.
- **Decide on the Inbox** (with `schema_v5.sql`): send a captured item to
  **Today**, keep it for **Later**, or **Drop** it - and put any task on or off
  today's list. Filter by area.

With `schema_v8.sql`, changes reach the phone within seconds. Without it they
arrive on the phone's next check, which you choose in **Settings → Web access →
Also check every** (5, 10, 15, 30 or 60 minutes), or when you press **Sync now**.
The page marks anything still waiting, so you are never guessing.

### If you edit the same task in both places

The later edit wins, and the other one is gone. There is no merge and no
warning. For one person with a phone and a laptop that is almost always what
you want, but it is worth knowing: if you change a task's date on your phone
and then change it again in the browser a minute later, the browser's version
is the one that survives.

### Why approving does not create the task immediately

Everything that creates a task on your phone goes through one piece of code, on
purpose — it is what stops duplicates and keeps the evidence attached. The
browser cannot reach into that, so it records your decision and the phone
carries it out. Same for tasks you add here.

## After that

The phone pushes the moment a task changes, checks for browser and PM changes
on the timer you chose (default 10 minutes), and listens for instant changes
when `schema_v8.sql` is in place. It works on mobile data and Wi-Fi alike. The
web page re-reads itself every minute while it is open.

**Settings → Web access** on the phone shows when it last sent something and
what happened. Three controls there:

- **Keep the web page up to date** — the master switch. Off means nothing more
  is sent; what is already on the server stays there.
- **Also check every** — how often the phone looks for changes on its own.
- **Sync now** — pushes and pulls immediately and reports the result on screen
  (the same button sits at the top of the Tasks screen).
- **Start over** — forgets what it has already sent and what it has already
  read, then does both again from scratch. Use this if the two sides disagree
  and you cannot see why. It cannot lose anything: re-sending overwrites with
  what the phone has, and re-reading skips any edit the phone has since
  changed.
- **Disconnect** — forgets the account on this phone and stops sending.

## If something goes wrong

**"No such table — has schema.sql been run?"**
Step 2 did not complete. Run the whole file again in the SQL editor.

**"Not signed in, or the key is wrong."**
The anon key is wrong or truncated — it is long, so check you copied all of it.
If the key is right, check the user from step 3 actually exists under
Authentication → Users.

**The web page is empty but the phone says it sent tasks.**
Check the browser is signed in as the *same* account the phone is paired to.
Row-level security means another account sees nothing at all rather than an
error.

**The Vercel build fails.**
Nearly always the Root Directory is not set to `web`.

**The page loads and says "Almost there".**
That deployment has no Supabase settings. The message names the missing
variable. Most often it is a preview deployment and the variables were added
for Production only — see the note in step 5.

**An edit in the browser never shows up on the phone.**
Open the app and leave it — that is when it syncs. Then check **Settings → Web
access**; the last result line says what it did. If it says
"No such table" or names a missing column, `schema_v2.sql` has not been run.

**A task added in the browser is stuck on "not on your phone yet".**
Same cause: the phone has not synced. It is not lost — the row stays until the
phone picks it up.

---

## Deleting everything

In Supabase, **SQL Editor**, run:

```sql
drop table if exists public.people;
drop table if exists public.web_new_tasks;
drop table if exists public.tasks;
drop table if exists public.review_items;
```

Then tap **Disconnect** in the app. Your phone keeps every task; only the
mirror is gone.
