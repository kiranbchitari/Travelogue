import { useMemo, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { Bars, Donut } from '../components/charts'
import { Empty, Spinner } from '../components/ui'
import { useUid } from '../lib/auth'
import { useAllRows, usePeople, useTrips } from '../lib/db'
import { HomeConverter } from '../lib/finance'
import { argb, money, todayIso } from '../lib/format'
import { useHomeCurrency, useSettingsRates } from '../lib/prefs'
import { plural } from '../lib/summary'
import { useAllTravellers } from '../lib/trip'
import type { CurrencyRate, Expense, ExpenseSplit, TripTraveller } from '../lib/types'
import { addedBy, DayHeader, ExpenseRow } from './trip/ExpensesTab'
import './money.css'

type Range = 'MONTH' | 'QUARTER' | 'YEAR' | 'ALL' | 'CUSTOM'
const RANGES: [Range, string][] = [['MONTH', 'This month'], ['QUARTER', 'Last 3 months'], ['YEAR', 'This year'], ['ALL', 'All time'], ['CUSTOM', 'Custom']]
const UNCATEGORISED = 'Uncategorised'

const pad = (n: number) => String(n).padStart(2, '0')
const iso = (y: number, m: number, d: number) => `${y}-${pad(m)}-${pad(d)}`
const lastDay = (y: number, m: number) => new Date(y, m, 0).getDate()

/** The bounds of a preset range, inclusive (null = open). */
function bounds(range: Range, from: string, to: string): [string | null, string | null] {
  const now = new Date()
  const y = now.getFullYear()
  const m = now.getMonth() + 1
  switch (range) {
    case 'MONTH': return [iso(y, m, 1), iso(y, m, lastDay(y, m))]
    case 'QUARTER': {
      const s = new Date(y, m - 3, 1)
      return [iso(s.getFullYear(), s.getMonth() + 1, 1), iso(y, m, lastDay(y, m))]
    }
    case 'YEAR': return [iso(y, 1, 1), iso(y, 12, 31)]
    case 'CUSTOM': return [from || null, to || null]
    default: return [null, null]
  }
}

/** Every expense across all trips, in the home currency (the phone's Expenses tab). */
export default function ExpensesPage() {
  const me = useUid()
  const navigate = useNavigate()
  const [home] = useHomeCurrency()
  const [settingsRates] = useSettingsRates()
  const trips = useTrips()
  const expenses = useAllRows<Expense>('expenses')
  const rates = useAllRows<CurrencyRate>('currency_rates').data ?? []
  const splits = useAllRows<ExpenseSplit>('expense_splits').data ?? []
  const links = useAllRows<TripTraveller>('trip_travellers').data ?? []
  const travellers = useAllTravellers().data ?? []
  const people = usePeople().data ?? []

  const [tripId, setTripId] = useState<string | null>(null)
  const [range, setRange] = useState<Range>('ALL')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [cat, setCat] = useState<string | null>(null)
  const [who, setWho] = useState<string | null>(null)

  const tripList = trips.data ?? []
  const tripById = new Map(tripList.map((t) => [t.id, t]))
  const conv = useMemo(() => new HomeConverter(home, settingsRates, tripList, rates), [home, settingsRates, tripList, rates])
  const all = useMemo(
    () => [...(expenses.data ?? [])].filter((e) => tripById.has(e.trip_id))
      .sort((a, b) => b.date.localeCompare(a.date) || (b.time ?? '').localeCompare(a.time ?? '') || b.id.localeCompare(a.id)),
    [expenses.data, trips.data],
  )
  const splitsBy = useMemo(() => {
    const m = new Map<string, ExpenseSplit[]>()
    for (const s of splits) m.set(s.expense_id, [...(m.get(s.expense_id) ?? []), s])
    return m
  }, [splits])

  if (trips.isLoading || expenses.isLoading) return <Spinner label="Gathering expenses…" />

  const nameOf = (id: string | null) => (id ? travellers.find((t) => t.id === id)?.name ?? 'Someone' : null)
  const [lo, hi] = bounds(range, from, to)
  const badRange = range === 'CUSTOM' && !!from && !!to && to < from
  const matchesWho = (e: Expense) =>
    !who || e.paid_by_traveller_id === who || (e.split_type !== 'NONE' && (splitsBy.get(e.id) ?? []).some((s) => s.traveller_id === who))
  const base = all.filter((e) => (!tripId || e.trip_id === tripId) && (!lo || e.date >= lo) && (!hi || e.date <= hi) && matchesWho(e))
  const shown = base.filter((e) => !cat || (e.category_name || UNCATEGORISED) === cat)

  // Category chips: only those in the expenses the other filters leave (and the one picked).
  const catColors = new Map<string, number | null>()
  for (const e of base) catColors.set(e.category_name || UNCATEGORISED, e.category_color)
  if (cat && !catColors.has(cat)) catColors.set(cat, null)

  // Traveller chips: those on the picked trip, or on any trip.
  const onTrips = new Set(links.filter((l) => !tripId || l.trip_id === tripId).map((l) => l.traveller_id))
  const whoOptions = travellers.filter((t) => onTrips.has(t.id))

  let total = 0
  const missing = new Map<string, number>()
  const value = new Map<string, number | null>()
  for (const e of shown) {
    const v = conv.convert(e.amount, e.currency, e.trip_id)
    value.set(e.id, v)
    if (v == null) missing.set(e.currency.toUpperCase(), (missing.get(e.currency.toUpperCase()) ?? 0) + e.amount)
    else total += v
  }
  const fmt = (v: number) => money(v, home)
  const filtered = tripId != null || range !== 'ALL' || cat != null || who != null

  // Where it went.
  const cats = new Map<string, { value: number; color: string }>()
  for (const e of shown) {
    const v = value.get(e.id)
    if (v == null || v <= 0) continue
    const k = e.category_name || UNCATEGORISED
    const c = cats.get(k) ?? { value: 0, color: k === UNCATEGORISED ? '#a39a90' : argb(e.category_color) }
    c.value += v
    cats.set(k, c)
  }
  const slices = [...cats].map(([label, c]) => ({ label, ...c })).sort((a, b) => b.value - a.value)
  const tripCurrencies = new Set(shown.map((e) => tripById.get(e.trip_id)?.currency.toUpperCase()))

  // Daily (one month) or monthly bars.
  const converted = shown.filter((e) => value.get(e.id) != null)
  const months = [...new Set(converted.map((e) => e.date.slice(0, 7)))].sort()
  const dayMode = range === 'MONTH' || months.length === 1
  let bars: { label: string; title: string; value: number }[] = []
  if (dayMode) {
    const month = range === 'MONTH' ? todayIso().slice(0, 7) : months[0]
    if (month) {
      const [y, m] = month.split('-').map(Number) as [number, number]
      const perDay = new Map<number, number>()
      for (const e of converted) if (e.date.startsWith(month)) perDay.set(Number(e.date.slice(8)), (perDay.get(Number(e.date.slice(8))) ?? 0) + value.get(e.id)!)
      bars = Array.from({ length: lastDay(y, m) }, (_, i) => ({
        label: String(i + 1),
        title: new Date(y, m - 1, i + 1).toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short' }),
        value: perDay.get(i + 1) ?? 0,
      }))
    }
  } else if (months.length > 0) {
    const perMonth = new Map<string, number>()
    for (const e of converted) perMonth.set(e.date.slice(0, 7), (perMonth.get(e.date.slice(0, 7)) ?? 0) + value.get(e.id)!)
    const [fy, fm] = months[0]!.split('-').map(Number) as [number, number]
    const [ly, lm] = months[months.length - 1]!.split('-').map(Number) as [number, number]
    const keys: string[] = []
    for (let y = fy, m = fm; y < ly || (y === ly && m <= lm); m === 12 ? (y++, (m = 1)) : m++) keys.push(`${y}-${pad(m)}`)
    const last = keys.slice(-12)
    const multiYear = new Set(last.map((k) => k.slice(0, 4))).size > 1
    bars = last.map((k) => {
      const d = new Date(Number(k.slice(0, 4)), Number(k.slice(5)) - 1, 1)
      const short = d.toLocaleDateString(undefined, { month: 'short' })
      return {
        label: multiYear && d.getMonth() === 0 ? `${short} ’${k.slice(2, 4)}` : short,
        title: d.toLocaleDateString(undefined, { month: 'long', year: 'numeric' }),
        value: perMonth.get(k) ?? 0,
      }
    })
  }

  // Month → day → expense.
  const byMonth = new Map<string, Map<string, Expense[]>>()
  for (const e of shown) {
    const m = byMonth.get(e.date.slice(0, 7)) ?? new Map<string, Expense[]>()
    m.set(e.date, [...(m.get(e.date) ?? []), e])
    byMonth.set(e.date.slice(0, 7), m)
  }
  const sum = (list: Expense[]) => list.reduce((a, e) => a + (value.get(e.id) ?? 0), 0)

  const reset = () => {
    setTripId(null)
    setRange('ALL')
    setFrom('')
    setTo('')
    setCat(null)
    setWho(null)
  }

  return (
    <div className="money-page">
      <div className="page-head">
        <div>
          <span className="overline">Across all trips</span>
          <h1 className="page-title">Expenses</h1>
        </div>
      </div>

      {tripList.length === 0 ? (
        <Empty icon="🧳" title="No trips yet">
          Create your first trip and every expense you log will be gathered here with charts and totals.
          <div><Link className="btn btn-primary" to="/trips?new=1">Create a trip</Link></div>
        </Empty>
      ) : all.length === 0 ? (
        <Empty icon="💸" title="Nothing spent yet">
          Add expenses from inside a trip. They'll appear here across all your travels.
          <div><Link className="btn btn-primary" to={`/trips/${tripList[0]!.id}/expenses?new=1`}>Add an expense</Link></div>
        </Empty>
      ) : (
        <>
          <div className="money-filters">
            <div className="filters">
              <button className={`filter ${!tripId ? 'on' : ''}`} onClick={() => { setTripId(null); setWho(null) }}>All trips</button>
              {tripList.map((t) => (
                <button key={t.id} className={`filter ${tripId === t.id ? 'on' : ''}`} onClick={() => { setTripId(t.id); setWho(null) }}>{t.name}</button>
              ))}
            </div>
            <div className="filters">
              {RANGES.map(([r, label]) => (
                <button key={r} className={`filter ${range === r ? 'on' : ''}`} onClick={() => setRange(r)}>{label}</button>
              ))}
            </div>
            {range === 'CUSTOM' && (
              <div className="money-custom">
                <label className="field">
                  <span className="field-label">From</span>
                  <span className="row gap-s">
                    <input type="date" value={from} onChange={(e) => setFrom(e.target.value)} />
                    {from && <button className="icon-btn small" aria-label="Clear From" onClick={() => setFrom('')}>✕</button>}
                  </span>
                  {badRange ? <span className="small neg">After end</span> : !from && <span className="field-hint">Any</span>}
                </label>
                <label className="field">
                  <span className="field-label">To</span>
                  <span className="row gap-s">
                    <input type="date" value={to} onChange={(e) => setTo(e.target.value)} />
                    {to && <button className="icon-btn small" aria-label="Clear To" onClick={() => setTo('')}>✕</button>}
                  </span>
                  {!to && <span className="field-hint">Any</span>}
                </label>
              </div>
            )}
            <div className="filters">
              <button className={`filter ${!cat ? 'on' : ''}`} onClick={() => setCat(null)}>All categories</button>
              {[...catColors].map(([name, color]) => (
                <button key={name} className={`filter ${cat === name ? 'on' : ''}`} onClick={() => setCat(cat === name ? null : name)}>
                  <span className="dot" style={{ background: name === UNCATEGORISED ? '#a39a90' : argb(color) }} />{name}
                </button>
              ))}
            </div>
            {whoOptions.length >= 2 && (
              <div className="filters">
                <button className={`filter ${!who ? 'on' : ''}`} onClick={() => setWho(null)}>Everyone</button>
                {whoOptions.map((t) => (
                  <button key={t.id} className={`filter ${who === t.id ? 'on' : ''}`} onClick={() => setWho(who === t.id ? null : t.id)}>{t.name}</button>
                ))}
              </div>
            )}
            {filtered && <button className="link" onClick={reset}>Reset filters</button>}
          </div>

          <div className="money-card money-total">
            <div className="row between wrap">
              <div>
                <span className="overline">Total spent</span>
                <strong className="money-big">{fmt(total)}</strong>
              </div>
              <div className="money-total-side">
                <strong>{plural(shown.length, 'expense')}</strong>
                <span className="muted small">Every trip, in {home}</span>
              </div>
            </div>
            {missing.size > 0 && (
              <div className="money-missing">
                <span className="small">Not included yet — no exchange rate into {home}:</span>
                {[...missing].sort((a, b) => b[1] - a[1]).map(([c, a]) => (
                  <div key={c} className="row between small"><span>{c}</span><span>{money(a, c)}</span></div>
                ))}
                <Link to="/settings/rates" className="link small">Set exchange rates →</Link>
              </div>
            )}
          </div>

          {shown.length === 0 ? (
            <Empty icon="🔍" title="No matching expenses">
              Try a different trip, category or date range.
              <div><button className="btn" onClick={reset}>Clear filters</button></div>
            </Empty>
          ) : (
            <>
              <div className="money-grid">
                {slices.length > 0 && (
                  <section className="money-card">
                    <h3>Where it went</h3>
                    {tripCurrencies.size > 1 && <span className="muted small">All trips, converted to {home}</span>}
                    <Donut slices={slices} format={fmt} />
                  </section>
                )}
                {bars.length > 1 && (
                  <section className="money-card">
                    <h3>{dayMode ? 'Daily spending' : 'Monthly spending'}</h3>
                    <span className="muted small">Tap a bar to see the amount</span>
                    <Bars bars={bars} format={fmt} />
                  </section>
                )}
              </div>

              {[...byMonth].map(([month, days]) => {
                const monthTotal = sum([...days.values()].flat())
                return (
                  <section key={month} className="money-month">
                    <div className="money-month-head">
                      <h3>{new Date(month + '-01T00:00:00').toLocaleDateString(undefined, { month: 'long', year: 'numeric' })}</h3>
                      {monthTotal > 0 && <strong>{fmt(monthTotal)}</strong>}
                    </div>
                    {[...days].map(([d, items]) => {
                      const dayTotal = sum(items)
                      return (
                        <div key={d} className="money-day">
                          <DayHeader date={d} total={dayTotal > 0 ? fmt(dayTotal) : null} />
                          <div className="money-list">
                            {items.map((e) => (
                              <ExpenseRow
                                key={e.id}
                                e={e}
                                overline={tripById.get(e.trip_id)?.name}
                                payer={nameOf(e.paid_by_traveller_id)}
                                by={addedBy(e, people, me)}
                                converted={value.get(e.id) ?? null}
                                target={home}
                                onOpen={() => navigate(`/trips/${e.trip_id}/expenses?edit=${e.id}`)}
                              />
                            ))}
                          </div>
                        </div>
                      )
                    })}
                  </section>
                )
              })}
            </>
          )}
        </>
      )}
    </div>
  )
}
