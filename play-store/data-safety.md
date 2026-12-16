# Play Console: Data safety answers for 1.2.0 (sign-in, sync, sharing and location)

Version 1.2.0 requires Google sign-in (the app opens on a sign-in page), adds Supabase sync and trip
sharing, and uses the phone's location when asked (Trip mode check-in and "Use my current location"), so the Data safety form
must change before this version is published. These are the suggested answers. Submit them yourself in
Play Console → App content → Data safety.

## Overview questions
- **Does your app collect or share any of the required user data types?** Yes.
- **Is all of the user data collected by your app encrypted in transit?** Yes (HTTPS to Supabase and Google).
- **Do you provide a way for users to request that their data is deleted?** Yes.
  - In the app: Settings › Delete account.
  - On the web: https://kiranbchitari.github.io/Travelogue/privacy.html#delete-account
    (also the **Delete account URL** Play asks for, because the app lets people create an account).

## Data types (all: collected, not shared, for app functionality and account management)
Signing in is required, so account data and synced trips are "required". Only the phone number, the
profile photo and location are optional. Data that people share with their own trip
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
| Location | Precise location | Only when the user taps "Use my current location" or checks in (Trip mode): the exact position and its address are saved on the place, stay, expense or note, and sync with the trip |

For each one, answer:
- **Collected:** yes. **Shared:** no.
- **Processed ephemerally:** no.
- **Required or optional:** required, except Phone number and the profile photo (optional, Profile screen)
  and Precise location (optional: the app works without the permission, and asks only when the user taps a
  location button).
- **Purposes:** App functionality and Account management (location: App functionality only). Not analytics,
  ads or personalisation.

Don't tick Approximate location separately: the app asks for both coarse and fine, and what it saves is the
position it was given. If the user grants only approximate location, that is still covered by this answer.

## Not collected
Background location (it is never asked for), contacts from the address book, calendar, messages, audio, health, web browsing, device ids,
crash logs and diagnostics. The app has no analytics or ads SDKs.

## Other listing changes
- The store description should mention Google sign-in, sync across devices and shared trips.
- **App access** (Play Console → App content → App access): the app needs a sign-in, but any Google
  account works and no special credentials are needed. Say so, with the steps "Open the app and tap
  Sign in with Google", so reviewers know how to get in.
- New permissions in this version: ACCESS_NETWORK_STATE (sync when back online, Wi-Fi-only photos),
  POST_NOTIFICATIONS (notifications about shared trips, asked only when someone shares a trip), and
  ACCESS_FINE_LOCATION / ACCESS_COARSE_LOCATION (foreground only, asked when a check-in or "Use my current
  location" is opened). Foreground location needs no Play declaration form; there is no background location.

## Other services the app talks to (not "sharing", but named in the privacy policy)
- **Route map:** the positions of a trip's places go to an OSRM routing server
  (routing.openstreetmap.de by default) to draw the route along roads, and map tiles come from OpenFreeMap.
  Neither gets an account id, name or anything else about the user. Play treats sending data to a service
  for the app's own function as collection, which the Location row above already covers.
- **Addresses:** the phone's own Android geocoder turns a position into an address, and a place's name
  and address into a position.
- **Map links:** a short Google Maps link (maps.app.goo.gl) is opened once to read the position inside it.
- The privacy policy at docs/privacy.html has been updated for location and maps (effective 16 December 2026). Publish the site
  before releasing the app.
