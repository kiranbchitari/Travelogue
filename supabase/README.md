# Supabase backend

Travelogue has no server of its own. Supabase provides sign-in, the database, photo storage and
live updates, and Row Level Security decides who may read or change what. The app talks to
Supabase directly, and so does the web app in `web/` (same tables, same rules; see `web/README.md`).

| Piece | What it does |
|---|---|
| Auth | Google sign-in. The app gets an ID token from Credential Manager and exchanges it with `signInWithIdToken`. |
| Postgres | One table per Room table, with the same columns in snake_case, plus `created_by`, `updated_by`, `modified_at` and `deleted`. |
| Storage | Private bucket `trip-media`. Each file lives at `<trip uuid>/<folder>/<file>`. Photos are uploaded as WebP, at most 1600 px and about 150–300 KB. |
| Realtime | Every synced table is in the `supabase_realtime` publication. A change by anyone on a shared trip makes the other phones pull. |
| RLS | Trip tables: `is_trip_member(trip_id)`. Personal tables (travellers, categories, holidays): `user_id = auth.uid()`. The `anon` role gets nothing. |

## Project

- Project ref `gcjloletpkdxijlmyrej` (region Mumbai, Free plan: 500 MB database, 1 GB storage).
- `gradle.properties` holds the project URL, the publishable key and the Google **web** client id.
  These are public values and fine to commit: the data is protected by RLS, not by hiding the key.
- **Never** put the `service_role` or secret key, or the Google client secret, in the app or in git.

## Applying the schema

Run the files in `migrations/` in order (`0001_travelogue.sql`, `0002_collaboration_ux.sql`, then
`0003_profiles.sql`).
Each can be run more than once. Paste them into the Supabase SQL editor and run them, or use the CLI:

```bash
supabase db push --db-url "postgresql://postgres:<password>@db.gcjloletpkdxijlmyrej.supabase.co:5432/postgres"
```

## Google sign-in

1. Google Cloud project `travelogue-515513` has a **Web** OAuth client and **Android** OAuth clients
   (package `com.travelogue.app`, one per signing key: debug, upload and Play App Signing SHA-1).
2. In Supabase: Authentication → Sign In / Providers → Google, enabled with the web client id under
   "Client IDs". No client secret is needed for native ID-token sign-in. The app sends a hashed nonce.
3. A new signing key needs its SHA-1 added as another Android client, or sign-in fails with
   "no credentials".

## How sync works

- Room stays the app's store and works offline. SQLite triggers record every local change in
  `sync_rows` (stopped while the app applies server changes).
- A sync pushes waiting changes parent first (batches of 200, upsert on `id`), then pulls each
  table by `modified_at` (with a 30 s overlap), then downloads missing photos.
- Local ids are numbers; server ids are uuids. `sync_rows` maps one to the other.
- Conflicts: the last write wins for each row. Only a trip's owner can delete it; when anyone else
  deletes it, they leave the trip instead.
- Sample ("demo-") trips never leave the phone.

## Sharing a trip

The owner invites an email (`trip_invites`). When that person signs in with the same Google
email, `my_pending_invites()` shows the invite on their Home screen and `accept_invite()` adds
them to `trip_members`. Or the owner makes an invite link (`create_invite_link()`, a 10-character
code that lasts 14 days). The app shares `https://kiranbchitari.github.io/Travelogue/join.html?code=…`,
the page opens the app (`travelogue://join/<code>`), and `join_by_link()` adds the person.

Roles: `owner`, `editor` (adds and changes everything) and `viewer` (reads only). RLS uses
`is_trip_member()` for reading and `can_edit_trip()` for writing, in tables and in Storage. Only the
owner invites, changes roles (`set_member_role()`), removes people or deletes the trip; `leave_trip()`
lets anyone else leave. `delete_my_account()` removes the user and, by cascade, the trips they own.

The app also calls `my_trip_people()` on each sync (avatars, "Added by", roles, kept on the phone for
offline use) and `trip_gone_reason()` when a trip disappears, to tell the person whether they were
removed or the owner deleted it. After each sync the phone records what other people added (and who
joined or left) in a per-trip activity list with "new" badges, kept in `sync_state`. Notifications
about that, and about new email invitations, are made on the phone after a sync (also from an hourly
WorkManager job); there is no push service, so they can arrive up to an hour late.

## Profiles

`profiles` keeps what Google sends (`full_name`, `avatar_url`, updated on every sign-in) apart from what
the person chooses on the Profile screen (`display_name`, `phone`, `photo_url`), so signing in again never
overwrites their choices. People may update only those three columns of their own row (column grants
plus the "update self" policy). `shown_name()` and `shown_photo()` pick the chosen value, else Google's,
and every lookup the app uses (`my_trip_people()`, `trip_people()`, invites) goes through them.
`my_trip_people()` also returns `phone`, so people on a trip can call each other.

Profile photos are 512 px WebP squares in the public `avatars` bucket at `<user id>/<random>.webp`
(public like Google profile pictures, so they load without a token). Each person can write only their
own folder. The app deletes old photos when a new one is set and all of them before deleting the account.

## Watching the free plan

The organization's Usage page shows storage and database size. Photos average about 200 KB, so 1 GB holds
roughly 5,000 photos across all users. Documents (PDFs) are uploaded as they are, up to 25 MB.
