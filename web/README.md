# Travelogue web

The Travelogue app in a browser, for adding trip details from a laptop. It uses the same Supabase
project as the Android app (`../supabase`), so anything added here reaches the phone on its next sync
(within seconds when the phone is open, thanks to Realtime) and the other way round.

There is no server of its own: it's a static React app that talks to Supabase directly, with Row Level
Security deciding what each person can read and change — exactly like the phone.

Live at **https://travelogue-gray.vercel.app** (Vercel project `travelogue`, Root Directory `web`).

## What it does

- Google sign-in with the same account as the phone; trips you own and trips shared with you
- Create, edit, archive and delete trips (cover photo, travellers, budget, currency)
- Itinerary: a day per date, activities with times, costs, status, photo and reordering
- Expenses: categories, who paid, equal or custom splits, receipts, balances, "settle up" and payments,
  manual exchange rates (nothing is looked up online — same rules as the phone)
- Stays (with reviews and photos), bookings (with PDFs/tickets attached), places, contacts
- Diary entries with mood, tags and photos; a photo gallery with favourites and captions
- Sharing: invite by email, invite links, roles (owner / can edit / view only), leave or remove people
- Your travellers, expense categories and profile (name and phone your trip mates see)

Not on the web (phone only): Trip mode and location check-ins, the route map, the trip story,
the holiday planner, notifications, Drive backups, and sample trips.

## Run it

```bash
cd web
npm install
npm run dev        # http://localhost:5173
npm run dev:phone  # also on your Wi-Fi, to open from a phone (see below)
npm test           # unit tests (id derivation matches the phone, split and balance maths)
npm run build      # type-check and build into dist/
```

On a phone, the app works at any width: forms open full screen with Save always in reach. `npm run
dev:phone` prints a `http://192.168.…:5173` address to open on a phone on the same Wi-Fi. That's
good for checking the layout, but Google only allows sign-in on `localhost` or `https` addresses, so
sign in from a phone on the deployed Vercel site.

## One-time setup: Google sign-in

The web signs in the way the phone does: Google gives the browser an ID token and Supabase checks it
(`signInWithIdToken`, with a nonce). No client secret is needed, but Google only hands out tokens on
addresses it knows:

1. Google Cloud console → project `travelogue-515513` → APIs & Services → Credentials → the **Web**
   OAuth client (the one whose id is in `src/lib/config.ts`).
2. Under **Authorized JavaScript origins** add:
   - `http://localhost` and `http://localhost:5173` (for `npm run dev`)
   - `https://travelogue-gray.vercel.app` (Vercel), and any custom domain you add later
3. Save. It can take a few minutes to apply.

Supabase needs no change: its Google provider already accepts this web client id.

## Deploy to Vercel

1. Vercel → Add New → Project → import this GitHub repository.
2. Set **Root Directory** to `web`. Vercel reads `web/vercel.json` (Vite, `npm run build`, output `dist`,
   and a rewrite so links like `/trips/<id>/expenses` load the app).
3. No environment variables are required. The Supabase URL, publishable key and Google web client id
   are public values already in `src/lib/config.ts`; to point at another project, set
   `VITE_SUPABASE_URL`, `VITE_SUPABASE_KEY` and `VITE_GOOGLE_CLIENT_ID` (see `.env.example`).
4. Deploy, then add the deployment's address to the Google web client's JavaScript origins (above).

To deploy by hand with the Vercel CLI, run it from the **repository root**, not from `web/`: with Root
Directory set to `web`, Vercel looks for `web` inside the folder it uploads. The root `.vercelignore` sends
only `web/`, never the Android app or its signing files.

```bash
npx vercel@latest deploy --prod
```

Never put the Supabase `service_role`/secret key or the Google client secret in this app or in Vercel.

## How it stays in step with the phone

The phone keeps its own Room database and syncs it (`app/.../data/sync/SyncEngine.kt`); the web reads
and writes the same Supabase rows, following the phone's rules:

- **Deletes are soft**: rows get `deleted = true` so phones remove them on their next pull. Removing a
  trip as its owner deletes it for everyone (and its files); anyone else leaves it instead.
- **Same ids for the same things**: rows two devices might both create — a trip's days, travellers,
  trip–traveller links, exchange rates, diary tags, default categories — use the phone's derived ids
  (`UUID.nameUUIDFromBytes("travelogue:" + parts)`, see `src/lib/ids.ts` and its test), so nothing
  doubles up.
- **Files**: photos are shrunk to WebP (JPEG on Safari), at most 1600 px, and stored in the private
  `trip-media` bucket at `<trip id>/<folder>/<file>`; rows keep the phone's path form
  `media/<trip id>/<folder>/<file>`. Documents go up byte for byte; ones the phone gzipped are unpacked
  on download.
- **Expenses** carry their category's name, icon and colour, as on the phone, because categories
  belong to each person.
- **Places** never ask for coordinates: they come from a Google Maps link when there is one, otherwise
  the phone looks the place up.
- **Live updates**: the web listens to Supabase Realtime and refreshes whatever changed.

## Layout

| Path | What lives there |
|---|---|
| `src/lib` | Supabase client, auth, data access (`db.ts`), ids, media, finance (ported from `domain/Finance.kt`), formatting, row types |
| `src/components` | Generic form (`RecordForm`), trip editor, attachments (photos/documents), lightbox, small UI pieces |
| `src/pages` | Sign-in, Home (trips and invitations), Join link, Settings, and the trip page with one file per tab in `pages/trip` |
