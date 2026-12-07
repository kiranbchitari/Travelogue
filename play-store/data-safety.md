# Play Console: Data safety answers for 1.2 (sign-in, sync and sharing)

Version 1.2 adds optional Google sign-in with Supabase sync and trip sharing, so the Data safety form
must change before this version is published. These are the suggested answers. Submit them yourself in
Play Console → App content → Data safety.

## Overview questions
- **Does your app collect or share any of the required user data types?** Yes.
- **Is all of the user data collected by your app encrypted in transit?** Yes (HTTPS to Supabase and Google).
- **Do you provide a way for users to request that their data is deleted?** Yes.
  - In the app: Settings › Delete account.
  - On the web: https://kiranbchitari.github.io/Travelogue/privacy.html#delete-account
    (also the **Delete account URL** Play asks for, because the app lets people create an account).

## Data types (all: collected, not shared, optional, for app functionality and account management)
"Optional" means it is only collected when the user signs in. Data that people share with their own trip
companions at their own request is not "sharing" under Play's definitions. Supabase is a service provider
that processes data on the app's behalf, which isn't sharing either.

| Category | Data type | Why |
|---|---|---|
| Personal info | Name | Shown to people on shared trips (Google's, or one the user types) |
| Personal info | Phone number | Optional, typed on the Profile screen; shown to people on shared trips |
| Personal info | Email address | Sign-in, and inviting people by email |
| Personal info | User IDs | Account id for sync |
| Photos and videos | Photos | Trip photos sync and are shared with trip members; optional profile photo |
| Files and docs | Files and docs | Trip documents (tickets, bookings) sync |
| Financial info | Other financial info | Trip expenses and who paid |
| App activity | Other user-generated content | Trips, plans, places, diary entries, notes |
| Personal info | Other info | Names and phone numbers of travel contacts typed into a trip |

For each one, answer:
- **Collected:** yes. **Shared:** no.
- **Processed ephemerally:** no.
- **Required or optional:** optional (the app works fully without signing in).
- **Purposes:** App functionality and Account management. Not analytics, ads or personalisation.

## Not collected
Location, contacts from the address book, calendar, messages, audio, health, web browsing, device ids,
crash logs and diagnostics. The app has no analytics or ads SDKs.

## Other listing changes
- The store description should mention optional sign-in, sync across devices and shared trips. Today it
  says everything stays on the phone.
- New permissions in this version: ACCESS_NETWORK_STATE (sync when back online, Wi-Fi-only photos) and
  POST_NOTIFICATIONS (notifications about shared trips, asked only when someone shares a trip).
- The privacy policy at docs/privacy.html has been updated (effective 6 December 2026). Publish the site
  before releasing the app.
