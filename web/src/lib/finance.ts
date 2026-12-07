import type { Expense, ExpenseSplit, Settlement } from './types'

/** Ports of the phone's domain/Finance.kt, so totals and balances agree on both. */

export const roundMoney = (x: number) => Math.round(x * 100) / 100
const EPS = 0.005

export class Converter {
  private rates: Map<string, number>
  constructor(readonly base: string, rates: { currency: string; rate: number }[]) {
    this.rates = new Map(rates.map((r) => [r.currency.toUpperCase(), r.rate]))
  }
  toBase(amount: number, currency: string): number | null {
    const c = currency.toUpperCase()
    if (c === this.base.toUpperCase()) return amount
    const r = this.rates.get(c)
    return r == null ? null : amount * r
  }
}

/** Equal split that always sums to [amount]; the remainder cent goes to the first people. */
export function equalShares(amount: number, people: string[]): Map<string, number> {
  const out = new Map<string, number>()
  if (people.length === 0) return out
  const cents = Math.round(amount * 100)
  const base = Math.floor(cents / people.length)
  let remainder = cents - base * people.length
  for (const p of people) {
    const extra = remainder > 0 ? 1 : 0
    if (remainder > 0) remainder--
    out.set(p, (base + extra) / 100)
  }
  return out
}

export interface Balance {
  travellerId: string
  paid: number
  share: number
  settledOut: number
  settledIn: number
  net: number
}

export function balances(
  travellerIds: string[],
  expenses: Expense[],
  splits: ExpenseSplit[],
  settlements: Settlement[],
  conv: Converter,
): Balance[] {
  const paid = new Map<string, number>()
  const share = new Map<string, number>()
  const add = (m: Map<string, number>, k: string, v: number) => m.set(k, (m.get(k) ?? 0) + v)
  const byExpense = new Map<string, ExpenseSplit[]>()
  for (const s of splits) byExpense.set(s.expense_id, [...(byExpense.get(s.expense_id) ?? []), s])
  for (const e of expenses) {
    if (e.split_type === 'NONE' || !e.paid_by_traveller_id) continue
    const rows = byExpense.get(e.id) ?? []
    if (rows.length === 0 || conv.toBase(e.amount, e.currency) == null) continue
    let credited = 0
    for (const s of rows) {
      const v = conv.toBase(s.amount, e.currency)
      if (v == null) continue
      const part = roundMoney(v)
      add(share, s.traveller_id, part)
      credited += part
    }
    add(paid, e.paid_by_traveller_id, credited)
  }
  const out = new Map<string, number>()
  const inn = new Map<string, number>()
  for (const s of settlements) {
    add(out, s.from_traveller_id, s.amount)
    add(inn, s.to_traveller_id, s.amount)
  }
  const all = [...new Set([...travellerIds, ...paid.keys(), ...share.keys(), ...out.keys(), ...inn.keys()])]
  return all.map((id) => {
    const b = { travellerId: id, paid: paid.get(id) ?? 0, share: share.get(id) ?? 0, settledOut: out.get(id) ?? 0, settledIn: inn.get(id) ?? 0 }
    return { ...b, net: roundMoney(b.paid - b.share + b.settledOut - b.settledIn) }
  })
}

export interface Transfer {
  from: string
  to: string
  amount: number
}

/** Greedy largest-first set of payments that clears every balance. */
export function suggestTransfers(list: Balance[]): Transfer[] {
  const debtors = list.filter((b) => b.net < -EPS).map((b) => ({ id: b.travellerId, v: -b.net })).sort((a, b) => b.v - a.v)
  const creditors = list.filter((b) => b.net > EPS).map((b) => ({ id: b.travellerId, v: b.net })).sort((a, b) => b.v - a.v)
  const result: Transfer[] = []
  let i = 0
  let j = 0
  while (i < debtors.length && j < creditors.length) {
    const amt = roundMoney(Math.min(debtors[i]!.v, creditors[j]!.v))
    if (amt > EPS) result.push({ from: debtors[i]!.id, to: creditors[j]!.id, amount: amt })
    debtors[i]!.v -= amt
    creditors[j]!.v -= amt
    if (debtors[i]!.v <= EPS) i++
    if (creditors[j]!.v <= EPS) j++
  }
  return result
}

/** Total in the trip currency, and the amounts left out because they have no rate. */
export function tripTotal(expenses: Expense[], conv: Converter) {
  let total = 0
  const missing = new Map<string, number>()
  for (const e of expenses) {
    const v = conv.toBase(e.amount, e.currency)
    if (v == null) missing.set(e.currency, (missing.get(e.currency) ?? 0) + e.amount)
    else total += v
  }
  return { total: roundMoney(total), missing }
}

// ------------------------------------------------------------------------------------------------
// Home currency (the global Expenses tab): HomeConverter in domain/Finance.kt.
// ------------------------------------------------------------------------------------------------

export interface PairRate {
  from: string
  to: string
  rate: number
}

/**
 * Brings any expense into the home currency (Settings → Default currency):
 *  1. already in home: as is;
 *  2. into the trip's currency with the trip's own rate, then the trip currency into home with the
 *     Settings rate, or else by dividing by the trip's own rate for the home currency;
 *  3. a Settings rate straight from the expense's currency into home;
 *  4. otherwise null (left out of totals).
 */
export class HomeConverter {
  readonly home: string
  private toHome = new Map<string, number>()
  private tripConv = new Map<string, Converter>()
  private tripHomeRate = new Map<string, number>()
  private tripCurrency = new Map<string, string>()

  constructor(
    home: string,
    settings: PairRate[],
    trips: { id: string; currency: string }[],
    tripRates: { trip_id: string; currency: string; rate: number }[],
  ) {
    this.home = home.toUpperCase()
    for (const r of settings) {
      if (!(r.rate > 0)) continue
      if (r.to.toUpperCase() === this.home) this.toHome.set(r.from.toUpperCase(), r.rate)
    }
    for (const r of settings) {
      if (!(r.rate > 0)) continue
      const from = r.from.toUpperCase()
      const to = r.to.toUpperCase()
      if (from === this.home && !this.toHome.has(to)) this.toHome.set(to, 1 / r.rate)
    }
    for (const t of trips) {
      const own = tripRates.filter((r) => r.trip_id === t.id)
      this.tripConv.set(t.id, new Converter(t.currency, own))
      this.tripCurrency.set(t.id, t.currency.toUpperCase())
      const h = own.find((r) => r.currency.toUpperCase() === this.home)
      if (h && h.rate > 0) this.tripHomeRate.set(t.id, h.rate)
    }
  }

  /** The Settings rate of 1 [currency] in home, if any. */
  settingsRate(currency: string): number | null {
    return this.toHome.get(currency.toUpperCase()) ?? null
  }

  convert(amount: number, currency: string, tripId: string): number | null {
    const c = currency.toUpperCase()
    if (c === this.home) return amount
    const conv = this.tripConv.get(tripId)
    const inTrip = conv ? conv.toBase(amount, c) : null
    if (inTrip != null) {
      const tc = this.tripCurrency.get(tripId)!
      if (tc === this.home) return inTrip
      const s = this.toHome.get(tc)
      if (s != null) return inTrip * s
      const own = this.tripHomeRate.get(tripId)
      if (own != null) return inTrip / own
    }
    const direct = this.toHome.get(c)
    if (direct != null) return amount * direct
    return null
  }
}

// ------------------------------------------------------------------------------------------------
// One trip's analysis (Analytics.tripFinance).
// ------------------------------------------------------------------------------------------------

export interface CategoryTotal {
  name: string
  icon: string | null
  color: number | null
  total: number
  count: number
}

export interface TripFinance {
  total: number
  /** Original amounts per currency that have no rate (left out of [total]). */
  unconverted: Map<string, number>
  expenseCount: number
  byCategory: CategoryTotal[]
  /** [date, total] ascending. */
  byDay: [string, number][]
  /** [travellerId, total] descending. */
  byPerson: [string, number][]
  highest: { expense: Expense; value: number } | null
  averageDaily: number
  costPerPerson: number
  essentials: { accommodation: number; transport: number; food: number }
  remaining: number
  budgetUsed: number
}

const ESSENTIALS = {
  accommodation: ['hotel'],
  transport: ['transport', 'fuel', 'parking'],
  food: ['food', 'restaurant'],
}

const dayMs = 86_400_000
const isoDays = (a: string, b: string) => Math.round((Date.parse(b + 'T00:00:00Z') - Date.parse(a + 'T00:00:00Z')) / dayMs)

export function tripFinance(
  trip: { start_date: string; end_date: string; budget: number; traveller_count: number },
  expenses: Expense[],
  splits: ExpenseSplit[],
  conv: Converter,
  travellerCount: number,
  today: string,
): TripFinance {
  let total = 0
  const unconverted = new Map<string, number>()
  const cats = new Map<string, CategoryTotal>()
  const days = new Map<string, number>()
  const people = new Map<string, number>()
  const essentials = { accommodation: 0, transport: 0, food: 0 }
  let highest: { expense: Expense; value: number } | null = null
  const byExpense = new Map<string, ExpenseSplit[]>()
  for (const s of splits) byExpense.set(s.expense_id, [...(byExpense.get(s.expense_id) ?? []), s])

  for (const e of expenses) {
    const v = conv.toBase(e.amount, e.currency)
    if (v == null) {
      const c = e.currency.toUpperCase()
      unconverted.set(c, (unconverted.get(c) ?? 0) + e.amount)
      continue
    }
    total += v
    const key = e.category_name || 'Uncategorised'
    const cat = cats.get(key) ?? { name: key, icon: e.category_icon, color: e.category_color, total: 0, count: 0 }
    cat.total += v
    cat.count++
    cats.set(key, cat)
    days.set(e.date, (days.get(e.date) ?? 0) + v)
    const rows = byExpense.get(e.id) ?? []
    if (e.split_type !== 'NONE' && rows.length > 0) {
      const factor = e.amount ? v / e.amount : 0
      for (const s of rows) people.set(s.traveller_id, (people.get(s.traveller_id) ?? 0) + s.amount * factor)
    } else if (e.paid_by_traveller_id) {
      people.set(e.paid_by_traveller_id, (people.get(e.paid_by_traveller_id) ?? 0) + v)
    }
    if (!highest || v > highest.value) highest = { expense: e, value: v }
    const icon = e.category_icon ?? ''
    if (ESSENTIALS.accommodation.includes(icon)) essentials.accommodation += v
    if (ESSENTIALS.transport.includes(icon)) essentials.transport += v
    if (ESSENTIALS.food.includes(icon)) essentials.food += v
  }

  const tripLength = Math.max(1, isoDays(trip.start_date, trip.end_date) + 1)
  const elapsed = today < trip.start_date || today > trip.end_date ? tripLength : Math.max(1, isoDays(trip.start_date, today) + 1)
  const remaining = trip.budget - total
  return {
    total: roundMoney(total),
    unconverted,
    expenseCount: expenses.length,
    byCategory: [...cats.values()].sort((a, b) => b.total - a.total),
    byDay: [...days.entries()].sort((a, b) => a[0].localeCompare(b[0])),
    byPerson: [...people.entries()].sort((a, b) => b[1] - a[1]),
    highest,
    averageDaily: total / elapsed,
    costPerPerson: total / Math.max(trip.traveller_count, travellerCount, 1),
    essentials,
    remaining,
    budgetUsed: trip.budget > 0 ? total / trip.budget : 0,
  }
}

/**
 * Settings rates with one pair set (and its inverse dropped), as the phone's setExchangeRate does. A null
 * or non-positive rate removes the pair.
 */
export function withPairRate(list: PairRate[], from: string, to: string, rate: number | null): PairRate[] {
  const f = from.toUpperCase()
  const t = to.toUpperCase()
  const rest = list.filter((r) => !((r.from.toUpperCase() === f && r.to.toUpperCase() === t) || (r.from.toUpperCase() === t && r.to.toUpperCase() === f)))
  return rate != null && rate > 0 ? [...rest, { from: f, to: t, rate }] : rest
}
