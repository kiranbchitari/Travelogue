import { addDays } from './db'
import { Converter } from './finance'
import { nights, todayIso, tripDays } from './format'
import type { CurrencyRate, Expense, Trip } from './types'

/**
 * The phone's trip wording (ui/trips/TripSummary.kt, core/util/Format.kt), shared by Home, Trips and the
 * trip screen.
 */

export const daysLabel = (n: number) => (n === 1 ? '1 day' : `${n} days`)
export const nightsLabel = (n: number) => (n === 1 ? '1 night' : `${n} nights`)
export const plural = (n: number, one: string, many = one + 's') => `${n} ${n === 1 ? one : many}`

export function isPast(trip: Trip, today = todayIso()) {
  return trip.status === 'COMPLETED' || trip.end_date < today
}

export function isOngoing(trip: Trip, today = todayIso()) {
  return !isPast(trip, today) && trip.start_date <= today && today <= trip.end_date
}

/** Days from [from] to [to] (both ISO dates). */
export const daysBetween = (from: string, to: string) => nights(from, to) * (to >= from ? 1 : -1)

/** "Today", "Tomorrow", "In 12 days", "In 3 months", "Started". */
export function countdown(start: string, today = todayIso()) {
  const d = start >= today ? nights(today, start) : -1
  if (d < 0) return 'Started'
  if (d === 0) return 'Today'
  if (d === 1) return 'Tomorrow'
  if (d < 60) return `In ${d} days`
  return `In ${Math.floor(d / 30)} months`
}

/** "Completed", "Day 3 of 9", "Planning · In 12 days", "In 12 days". */
export function phaseLabel(trip: Trip, today = todayIso()) {
  if (isPast(trip, today)) return 'Completed'
  if (isOngoing(trip, today)) return `Day ${nights(trip.start_date, today) + 1} of ${tripDays(trip.start_date, trip.end_date)}`
  if (trip.status === 'PLANNING') return `Planning · ${countdown(trip.start_date, today)}`
  return countdown(trip.start_date, today)
}

/** The colour of a trip's status dot. */
export function statusColor(trip: Trip, today = todayIso()) {
  if (isPast(trip, today)) return '#a39a90'
  if (isOngoing(trip, today)) return '#2a6548'
  if (trip.status === 'PLANNING') return '#c99a2e'
  return '#52687d'
}

/** "Kyoto", or the trip name when no destination is set. */
export const whereOf = (trip: Trip) => trip.destination.trim() || trip.name

/** Every date from [start] to [end] (at most [max]). */
export function datesBetween(start: string, end: string, max = 400): string[] {
  const out: string[] = []
  for (let d = start; d <= end && out.length < max; d = addDays(d, 1)) out.push(d)
  return out
}

export interface TripMoney {
  total: number
  /** Currencies without a rate into the trip's currency (left out of [total]). */
  missing: Map<string, number>
  count: number
}

/** Each trip's spending in its own currency (the phone's trip total). */
export function moneyByTrip(trips: Trip[], expenses: Expense[], rates: CurrencyRate[]): Map<string, TripMoney> {
  const out = new Map<string, TripMoney>()
  const conv = new Map(trips.map((t) => [t.id, new Converter(t.currency, rates.filter((r) => r.trip_id === t.id))]))
  for (const t of trips) out.set(t.id, { total: 0, missing: new Map(), count: 0 })
  for (const e of expenses) {
    const m = out.get(e.trip_id)
    const c = conv.get(e.trip_id)
    if (!m || !c) continue
    m.count++
    const v = c.toBase(e.amount, e.currency)
    if (v == null) m.missing.set(e.currency.toUpperCase(), (m.missing.get(e.currency.toUpperCase()) ?? 0) + e.amount)
    else m.total += v
  }
  return out
}

/** "₹12.4k" style short amounts for cards. */
export function compactMoney(amount: number, currency: string) {
  try {
    return new Intl.NumberFormat(undefined, { style: 'currency', currency, notation: 'compact', maximumFractionDigits: 1 }).format(amount)
  } catch {
    return `${currency} ${Math.round(amount)}`
  }
}

/** "just now", "5 minutes ago", "3 hours ago", "2 days ago", or the date. */
export function ago(ms: number, now = Date.now()) {
  const s = Math.max(0, Math.round((now - ms) / 1000))
  if (s < 60) return 'just now'
  const m = Math.round(s / 60)
  if (m < 60) return m === 1 ? '1 minute ago' : `${m} minutes ago`
  const h = Math.round(m / 60)
  if (h < 24) return h === 1 ? '1 hour ago' : `${h} hours ago`
  const d = Math.round(h / 24)
  if (d < 7) return d === 1 ? 'yesterday' : `${d} days ago`
  return new Date(ms).toLocaleDateString(undefined, { day: 'numeric', month: 'short' })
}
