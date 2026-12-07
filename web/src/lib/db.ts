import { useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import { must, supabase } from './supabase'
import { ids } from './ids'
import type { ItineraryDay, Person, Trip, TripTable } from './types'

/**
 * Data access shared by every screen. The web writes straight to the same Supabase tables the phone
 * syncs with, following the phone's rules (see app/.../data/sync/SyncEngine.kt):
 *  - rows are never hard-deleted, only marked `deleted` so phones learn about it on their next pull;
 *  - `modified_at`, `updated_by` and `created_by` are stamped by the server;
 *  - rows two devices could both create (days, travellers, rates, tags) use the phone's derived ids.
 */

const PAGE = 1000

/** Every live row of a trip table for one trip, all pages. */
export async function fetchTripRows<T>(table: TripTable, tripId: string): Promise<T[]> {
  const out: T[] = []
  for (let from = 0; ; from += PAGE) {
    const rows = must(
      await supabase.from(table).select('*').eq('trip_id', tripId).eq('deleted', false).range(from, from + PAGE - 1),
    ) as T[]
    out.push(...rows)
    if (rows.length < PAGE) return out
  }
}

export function useTripRows<T>(table: TripTable, tripId: string | undefined) {
  return useQuery({
    queryKey: [table, tripId],
    queryFn: () => fetchTripRows<T>(table, tripId!),
    enabled: !!tripId,
  })
}

/** Every live row of a table across all my trips (RLS keeps it to trips I'm on), all pages. */
export async function fetchAllRows<T>(table: string, order?: string): Promise<T[]> {
  const out: T[] = []
  for (let from = 0; ; from += PAGE) {
    let q = supabase.from(table).select('*').eq('deleted', false)
    if (order) q = q.order(order, { ascending: false })
    const rows = must(await q.order('id').range(from, from + PAGE - 1)) as T[]
    out.push(...rows)
    if (rows.length < PAGE) return out
  }
}

/** [fetchAllRows] as a query; it refreshes with the table, like [useTripRows]. */
export function useAllRows<T>(table: string, enabled = true) {
  return useQuery({
    queryKey: [table, 'all'],
    queryFn: () => fetchAllRows<T>(table),
    enabled,
  })
}

export function useTrips() {
  return useQuery({
    queryKey: ['trips'],
    queryFn: async () =>
      must(await supabase.from('trips').select('*').eq('deleted', false).order('start_date', { ascending: false })) as Trip[],
  })
}

export function useTrip(tripId: string | undefined) {
  return useQuery({
    queryKey: ['trips', tripId],
    queryFn: async () => {
      const rows = must(await supabase.from('trips').select('*').eq('id', tripId!).eq('deleted', false)) as Trip[]
      return rows[0] ?? null
    },
    enabled: !!tripId,
  })
}

/** Everyone on every trip I'm on (names, photos, roles). */
export function usePeople() {
  return useQuery({
    queryKey: ['trip_members'],
    queryFn: async () => must(await supabase.rpc('my_trip_people')) as Person[],
  })
}

export async function insertRows(table: string, rows: Record<string, unknown>[]) {
  if (rows.length === 0) return
  must(await supabase.from(table).insert(rows.map((r) => ({ ...r, deleted: false }))))
}

/** Inserts or brings back rows with fixed ids (derived ids, or a row being saved again). */
export async function upsertRows(table: string, rows: Record<string, unknown>[]) {
  if (rows.length === 0) return
  must(await supabase.from(table).upsert(rows.map((r) => ({ ...r, deleted: false })), { onConflict: 'id' }))
}

export async function updateRow(table: string, id: string, patch: Record<string, unknown>) {
  must(await supabase.from(table).update(patch).eq('id', id))
}

export async function softDelete(table: string, rowIds: string[]) {
  for (let i = 0; i < rowIds.length; i += 200) {
    must(await supabase.from(table).update({ deleted: true }).in('id', rowIds.slice(i, i + 200)))
  }
}

/** Soft-deletes the rows of [table] whose [column] is one of [values] (children of a deleted row). */
export async function softDeleteWhere(table: string, column: string, values: string[]) {
  if (values.length === 0) return
  must(await supabase.from(table).update({ deleted: true }).in(column, values).eq('deleted', false))
}

/**
 * A day row for every date of the trip, as the phone's TripRepository.ensureItineraryDays does. Days
 * that fall outside new dates go only when untouched (no title, notes or activities).
 */
export async function ensureItineraryDays(tripId: string, start: string, end: string) {
  if (end < start) return
  const days = must(await supabase.from('itinerary_days').select('*').eq('trip_id', tripId)) as ItineraryDay[]
  const acts = must(
    await supabase.from('itinerary_activities').select('day_id').eq('trip_id', tripId).eq('deleted', false),
  ) as { day_id: string }[]
  const used = new Set(acts.map((a) => a.day_id))
  const outside = days.filter(
    (d) => !d.deleted && (d.date < start || d.date > end) && !d.title.trim() && !d.notes.trim() && !used.has(d.id),
  )
  await softDelete('itinerary_days', outside.map((d) => d.id))

  const byDate = new Map(days.map((d) => [d.date, d]))
  const missing: Record<string, unknown>[] = []
  const revive: string[] = []
  for (let d = start, guard = 0; d <= end && guard < 366; d = addDays(d, 1), guard++) {
    const have = byDate.get(d)
    if (!have) missing.push({ id: ids.day(tripId, d), trip_id: tripId, date: d, title: '', notes: '' })
    else if (have.deleted) revive.push(have.id)
  }
  await upsertRows('itinerary_days', missing)
  if (revive.length) must(await supabase.from('itinerary_days').update({ deleted: false }).in('id', revive))
}

/** The day row for [date], made if the trip has none (an activity outside the trip's dates). */
export async function dayFor(tripId: string, date: string): Promise<string> {
  const found = must(
    await supabase.from('itinerary_days').select('id, deleted').eq('trip_id', tripId).eq('date', date),
  ) as { id: string; deleted: boolean }[]
  if (found[0]) {
    if (found[0].deleted) await updateRow('itinerary_days', found[0].id, { deleted: false })
    return found[0].id
  }
  const id = ids.day(tripId, date)
  await upsertRows('itinerary_days', [{ id, trip_id: tripId, date, title: '', notes: '' }])
  return id
}

export function addDays(iso: string, n: number): string {
  const d = new Date(iso + 'T00:00:00Z')
  d.setUTCDate(d.getUTCDate() + n)
  return d.toISOString().slice(0, 10)
}

/** Refreshes screens whenever anyone (a phone, another tab, a trip mate) changes a row. */
export function useLiveUpdates(enabled: boolean) {
  const qc = useQueryClient()
  useEffect(() => {
    if (!enabled) return
    const channel = supabase
      .channel('travelogue-web')
      .on('postgres_changes', { event: '*', schema: 'public' }, (payload) => invalidate(qc, payload.table))
      .subscribe()
    return () => {
      supabase.removeChannel(channel)
    }
  }, [enabled, qc])
}

export function invalidate(qc: QueryClient, ...tables: string[]) {
  for (const t of tables) qc.invalidateQueries({ queryKey: [t] })
  // Notifications are read from several tables at once.
  qc.invalidateQueries({ queryKey: ['activity'] })
}
