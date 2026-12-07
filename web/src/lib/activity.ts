import { useQuery } from '@tanstack/react-query'
import { useUid } from './auth'
import { usePeople } from './db'
import { usePref } from './prefs'
import { must, supabase } from './supabase'
import type { Person } from './types'

/**
 * What trip mates added to shared trips: the phone's Notifications (data/sync/SharedTrips.kt). There's no
 * notifications table; the phone notices new rows while it syncs. The web asks the tables for rows someone
 * else created recently, and keeps what was seen in this browser, like the phone keeps it on the device.
 */

export const ACTIVITY_TABLES = [
  'trip_photos', 'places', 'diary_entries', 'expenses', 'hotels', 'bookings', 'itinerary_activities', 'documents',
] as const
export type ActivityTable = (typeof ACTIVITY_TABLES)[number] | 'joined'

export interface ActivityEntry {
  key: string
  tripId: string
  userId: string
  name: string
  avatar: string
  table: ActivityTable
  count: number
  at: number
}

const WINDOW_DAYS = 45
const MERGE_MS = 60 * 60 * 1000

const WORDS: Record<string, [string, string]> = {
  trip_photos: ['a photo', 'photos'],
  places: ['a place', 'places'],
  diary_entries: ['a diary entry', 'diary entries'],
  expenses: ['an expense', 'expenses'],
  hotels: ['a stay', 'stays'],
  bookings: ['a booking', 'bookings'],
  itinerary_activities: ['a plan', 'plans'],
  documents: ['a document', 'documents'],
}

/** "Priya added 3 photos", "Priya joined the trip". */
export function describeActivity(e: ActivityEntry) {
  const who = e.name || 'Someone'
  if (e.table === 'joined') return `${who} joined the trip`
  const [one, many] = WORDS[e.table] ?? ['an item', 'items']
  return `${who} added ${e.count === 1 ? one : `${e.count} ${many}`}`
}

/** Where tapping a line goes, inside the trip. */
export function activityPath(e: ActivityEntry) {
  const tab: Record<string, string> = {
    trip_photos: 'gallery', places: 'places', diary_entries: 'diary', expenses: 'expenses', hotels: 'hotels',
    bookings: 'bookings', documents: 'bookings', itinerary_activities: 'itinerary', joined: 'people',
  }
  return `/trips/${e.tripId}/${tab[e.table] ?? 'overview'}`
}

interface Row {
  id: string
  trip_id: string
  created_by: string | null
  created_at?: number
  modified_at: string
}

async function loadActivity(uid: string, people: Person[]): Promise<ActivityEntry[]> {
  const shared = new Set<string>()
  const count = new Map<string, number>()
  for (const p of people) count.set(p.trip_id, (count.get(p.trip_id) ?? 0) + 1)
  for (const [t, n] of count) if (n > 1) shared.add(t)
  if (shared.size === 0) return []
  // Members stay listed on a deleted trip; nothing from it should count (the phone has removed it).
  const live = must(
    await supabase.from('trips').select('id').in('id', [...shared]).eq('deleted', false),
  ) as { id: string }[]
  const liveIds = new Set(live.map((t) => t.id))
  for (const t of [...shared]) if (!liveIds.has(t)) shared.delete(t)
  if (shared.size === 0) return []

  const since = new Date(Date.now() - WINDOW_DAYS * 86_400_000).toISOString()
  const who = new Map(people.map((p) => [`${p.trip_id}:${p.user_id}`, p]))
  const raw: Omit<ActivityEntry, 'key'>[] = []
  await Promise.all(
    ACTIVITY_TABLES.map(async (table) => {
      const cols = table === 'itinerary_activities' ? 'id, trip_id, created_by, modified_at' : 'id, trip_id, created_by, created_at, modified_at'
      const rows = must(
        await supabase.from(table).select(cols).eq('deleted', false).neq('created_by', uid).gte('modified_at', since)
          .in('trip_id', [...shared]).order('modified_at', { ascending: false }).limit(400),
      ) as unknown as Row[]
      for (const r of rows) {
        if (!r.created_by) continue
        const p = who.get(`${r.trip_id}:${r.created_by}`)
        const made = r.created_at && r.created_at > 0 ? r.created_at : Date.parse(r.modified_at)
        if (Date.now() - made > WINDOW_DAYS * 86_400_000) continue
        raw.push({ tripId: r.trip_id, userId: r.created_by, name: p?.full_name || p?.email?.split('@')[0] || 'Someone', avatar: p?.avatar_url ?? '', table, count: 1, at: made })
      }
    }),
  )
  for (const p of people) {
    if (p.user_id === uid || p.role === 'owner' || !shared.has(p.trip_id)) continue
    const at = Date.parse(p.joined_at)
    if (Date.now() - at < WINDOW_DAYS * 86_400_000) {
      raw.push({ tripId: p.trip_id, userId: p.user_id, name: p.full_name || p.email.split('@')[0] || 'Someone', avatar: p.avatar_url, table: 'joined', count: 1, at })
    }
  }

  // Same person, trip and kind of thing within an hour is one line, as on the phone.
  raw.sort((a, b) => a.at - b.at)
  const merged: Omit<ActivityEntry, 'key'>[] = []
  for (const e of raw) {
    let last: Omit<ActivityEntry, 'key'> | undefined
    for (let i = merged.length - 1; i >= 0 && !last; i--) {
      const m = merged[i]!
      if (m.tripId === e.tripId && m.userId === e.userId && m.table === e.table) last = m
    }
    if (last && e.table !== 'joined' && e.at - last.at <= MERGE_MS) {
      last.count += 1
      last.at = e.at
    } else merged.push({ ...e })
  }
  return merged
    .map((e) => ({ ...e, key: `${e.tripId}:${e.userId}:${e.table}:${e.at}` }))
    .sort((a, b) => b.at - a.at)
    .slice(0, 300)
}

export function useActivity() {
  const uid = useUid()
  const people = usePeople().data
  return useQuery({
    queryKey: ['activity', people?.length ?? 0],
    queryFn: () => loadActivity(uid, people ?? []),
    enabled: !!uid && !!people,
    staleTime: 60_000,
  })
}

/** When each trip's activity was last looked at, and lines opened one by one. */
export function useActivitySeen() {
  const [firstRun] = usePref<number>('activity_first_run', 0)
  const [seen, setSeen] = usePref<Record<string, number>>('activity_seen', {})
  const [read, setRead] = usePref<string[]>('activity_read', [])
  if (!firstRun) {
    // The first visit shows the last three days as new, not everything from weeks ago.
    queueMicrotask(() => localStorage.setItem('travelogue:activity_first_run', JSON.stringify(Date.now() - 3 * 86_400_000)))
  }
  const base = firstRun || Date.now() - 3 * 86_400_000
  const isNew = (e: ActivityEntry) => e.at > (seen[e.tripId] ?? base) && !read.includes(e.key)
  return {
    isNew,
    /** The moment before which a trip's activity counts as seen. */
    seenAt: (tripId: string) => seen[tripId] ?? base,
    markTripSeen: (tripId: string) => setSeen({ ...seen, [tripId]: Date.now() }),
    markAllSeen: (tripIds: string[]) => setSeen({ ...seen, ...Object.fromEntries(tripIds.map((t) => [t, Date.now()])) }),
    markRead: (key: string) => setRead([...read.slice(-300), key]),
  }
}

/** New lines per trip, for the "N NEW" tags. */
export function useNewCounts(): Map<string, number> {
  const all = useActivity().data ?? []
  const { isNew } = useActivitySeen()
  const out = new Map<string, number>()
  for (const e of all) if (isNew(e)) out.set(e.tripId, (out.get(e.tripId) ?? 0) + (e.table === 'joined' ? 1 : e.count))
  return out
}

/** The bell's number: new lines plus pending invitations. */
export function useUnreadCount(): number {
  const all = useActivity().data ?? []
  const { isNew } = useActivitySeen()
  const invites = useQuery({
    queryKey: ['trip_invites', 'mine'],
    queryFn: async () => must(await supabase.rpc('my_pending_invites')) as unknown[],
  }).data ?? []
  return all.filter(isNew).length + invites.length
}
