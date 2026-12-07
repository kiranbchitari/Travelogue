import { useQuery, useQueryClient } from '@tanstack/react-query'
import { createContext, useContext, type ReactNode } from 'react'
import { useUid } from './auth'
import { invalidate, upsertRows, usePeople, useTripRows } from './db'
import { ids } from './ids'
import { must, supabase } from './supabase'
import type { Category, Person, Role, Traveller, Trip, TripTraveller } from './types'
import { DEFAULT_CATEGORIES } from './types'

interface TripCtx {
  trip: Trip
  role: Role
  canEdit: boolean
  isOwner: boolean
  people: Person[]
  /** The trip's travellers in order, with names. */
  travellers: Traveller[]
  travellerName: (id: string | null | undefined) => string
}

const Ctx = createContext<TripCtx | null>(null)

export function TripProvider({ trip, children }: { trip: Trip; children: ReactNode }) {
  const uid = useUid()
  const people = (usePeople().data ?? []).filter((p) => p.trip_id === trip.id)
  const role: Role = people.find((p) => p.user_id === uid)?.role ?? (trip.owner_id === uid ? 'owner' : 'viewer')
  const links = useTripRows<TripTraveller>('trip_travellers', trip.id).data ?? []
  const all = useAllTravellers().data ?? []
  const byId = new Map(all.map((t) => [t.id, t]))
  const travellers = [...links]
    .sort((a, b) => a.sort_order - b.sort_order)
    .map((l) => byId.get(l.traveller_id))
    .filter((t): t is Traveller => !!t)
  const value: TripCtx = {
    trip,
    role,
    canEdit: role !== 'viewer',
    isOwner: role === 'owner',
    people,
    travellers,
    travellerName: (id) => (id ? byId.get(id)?.name ?? 'Someone' : '—'),
  }
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>
}

export function useTripCtx(): TripCtx {
  const c = useContext(Ctx)
  if (!c) throw new Error('useTripCtx outside a trip')
  return c
}

/** My own travellers and everyone named on trips I'm on (RLS decides which). */
export function useAllTravellers() {
  return useQuery({
    queryKey: ['travellers'],
    queryFn: async () => must(await supabase.from('travellers').select('*').eq('deleted', false).order('name')) as Traveller[],
  })
}

/** My expense categories; the phone's defaults until a phone has synced some. */
export function useCategories() {
  const uid = useUid()
  return useQuery({
    queryKey: ['expense_categories'],
    queryFn: async () => {
      const rows = must(
        await supabase.from('expense_categories').select('*').eq('deleted', false).order('sort_order'),
      ) as Category[]
      if (rows.length) return rows
      return DEFAULT_CATEGORIES.map((c) => ({ ...c, id: ids.category(uid, c.name) }))
    },
    enabled: !!uid,
  })
}

/**
 * The traveller with this name (ignoring case) that I can see, or a new one of mine, like the phone's
 * TripRepository.addTraveller. New ones get the id the phone would give them, so nothing doubles up.
 */
export async function travellerNamed(uid: string, name: string, known: Traveller[]): Promise<string> {
  const n = name.trim()
  const found = known.find((t) => t.name.trim().toLowerCase() === n.toLowerCase())
  if (found) return found.id
  const id = ids.traveller(uid, n)
  await upsertRows('travellers', [{ id, name: n, created_at: Date.now() }])
  return id
}

/** Makes the trip's traveller list exactly [names], in order. */
export async function setTripTravellers(uid: string, tripId: string, names: string[], known: Traveller[]) {
  const clean = names.map((n) => n.trim()).filter(Boolean)
  const unique = clean.filter((n, i) => clean.findIndex((m) => m.toLowerCase() === n.toLowerCase()) === i)
  const wanted: Record<string, unknown>[] = []
  for (const [i, n] of unique.entries()) {
    const travellerId = await travellerNamed(uid, n, known)
    wanted.push({ id: ids.tripTraveller(tripId, travellerId), trip_id: tripId, traveller_id: travellerId, sort_order: i })
  }
  const current = must(
    await supabase.from('trip_travellers').select('id').eq('trip_id', tripId).eq('deleted', false),
  ) as { id: string }[]
  const keep = new Set(wanted.map((w) => w.id))
  const gone = current.map((c) => c.id).filter((id) => !keep.has(id))
  if (gone.length) must(await supabase.from('trip_travellers').update({ deleted: true }).in('id', gone))
  await upsertRows('trip_travellers', wanted)
  return unique.length
}

export function useRefresh() {
  const qc = useQueryClient()
  return (...tables: string[]) => invalidate(qc, ...tables)
}
