import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Empty, Spinner } from '../../components/ui'
import { useAllRows, useTrips } from '../../lib/db'
import { HomeConverter, withPairRate } from '../../lib/finance'
import { money } from '../../lib/format'
import { useHomeCurrency, useSettingsRates } from '../../lib/prefs'
import type { CurrencyRate, Expense, Trip } from '../../lib/types'
import '../money.css'

function symbolOf(currency: string) {
  try {
    return new Intl.NumberFormat(undefined, { style: 'currency', currency, currencyDisplay: 'narrowSymbol' }).formatToParts(0).find((p) => p.type === 'currency')?.value ?? currency
  } catch {
    return currency
  }
}

const tidy = (n: number) => String(Number(n.toPrecision(6)))

/**
 * Settings → Exchange rates (ExchangeRatesScreen.kt): rates into the home currency that fill the gaps the
 * trips' own rates leave, so Home and the Expenses page can show every trip in one currency.
 */
export default function RatesPage() {
  const [home] = useHomeCurrency()
  const [settings, setSettings] = useSettingsRates()
  const trips = useTrips()
  const expenses = useAllRows<Expense>('expenses')
  const rates = useAllRows<CurrencyRate>('currency_rates').data ?? []
  if (trips.isLoading || expenses.isLoading) return <Spinner label="Loading rates…" />

  const tripList = trips.data ?? []
  const tripById = new Map(tripList.map((t) => [t.id, t]))
  const list = (expenses.data ?? []).filter((e) => tripById.has(e.trip_id))
  const conv = new HomeConverter(home, settings, tripList, rates)
  const H = home.toUpperCase()

  const codes = [...new Set([...tripList.map((t) => t.currency.toUpperCase()), ...list.map((e) => e.currency.toUpperCase())])].filter((c) => c !== H)
  const rows = codes.map((c) => {
    let count = 0
    let amount = 0
    for (const e of list) {
      const ec = e.currency.toUpperCase()
      const tc = tripById.get(e.trip_id)!.currency.toUpperCase()
      if ((ec === c || tc === c) && conv.convert(e.amount, e.currency, e.trip_id) == null) {
        count++
        if (ec === c) amount += e.amount
      }
    }
    return { code: c, count, amount }
  })
  rows.sort((a, b) => b.count - a.count || a.code.localeCompare(b.code))

  return (
    <div className="money-page narrow">
      <Link to="/settings" className="money-back">← Settings</Link>
      <div className="page-head">
        <div>
          <h1 className="page-title">Exchange rates</h1>
          <span className="muted">Into {home} · <Link to="/settings">change the default currency</Link></span>
        </div>
      </div>
      <p className="muted">
        Home and the Expenses tab show every trip in {home}. Each trip's own rates are used first; these rates fill the
        gaps. You type them in — nothing is looked up online.
      </p>
      <p className="muted small">These rates are kept in this browser, like the phone keeps its own on the phone.</p>

      {rows.length === 0 ? (
        <Empty icon="💱" title={`Everything is in ${home}`}>
          When a trip or expense uses another currency, it will appear here so you can set a rate.
        </Empty>
      ) : (
        <div className="money-list">
          {rows.map((r) => (
            <RateRow
              key={`${r.code}-${home}`}
              code={r.code}
              home={H}
              count={r.count}
              amount={r.amount}
              saved={settings.find((s) => s.from.toUpperCase() === r.code && s.to.toUpperCase() === H)?.rate ?? null}
              suggestion={suggest(r.code, H, tripList, rates)}
              onSave={(rate) => setSettings(withPairRate(settings, r.code, H, rate))}
            />
          ))}
        </div>
      )}
    </div>
  )
}

/** A rate the trips already know: a home-currency trip's rate for [code], or 1/rate from a [code] trip. */
function suggest(code: string, home: string, trips: Trip[], rates: CurrencyRate[]): { rate: number; trip: string } | null {
  for (const t of trips) {
    if (t.currency.toUpperCase() !== home) continue
    const r = rates.find((x) => x.trip_id === t.id && x.currency.toUpperCase() === code)
    if (r && r.rate > 0) return { rate: r.rate, trip: t.name }
  }
  for (const t of trips) {
    if (t.currency.toUpperCase() !== code) continue
    const r = rates.find((x) => x.trip_id === t.id && x.currency.toUpperCase() === home)
    if (r && r.rate > 0) return { rate: 1 / r.rate, trip: t.name }
  }
  return null
}

function RateRow({
  code, home, count, amount, saved, suggestion, onSave,
}: {
  code: string
  home: string
  count: number
  amount: number
  saved: number | null
  suggestion: { rate: number; trip: string } | null
  onSave: (rate: number | null) => void
}) {
  const [value, setValue] = useState(saved != null ? tidy(saved) : '')
  const [note, setNote] = useState<{ text: string; bad?: boolean } | null>(null)
  const tag = saved != null ? <span className="chip chip-green">Rate set</span> : count > 0 ? <span className="chip chip-amber">Needed</span> : <span className="chip chip-grey">Covered by trips</span>
  return (
    <div className="money-card money-currency">
      <div className="row between wrap">
        <span><strong>{code}</strong> <span className="muted">{symbolOf(code)}</span></span>
        {tag}
      </div>
      {count > 0 && (
        <span className="small money-norate">
          {count} {count === 1 ? "expense isn't" : "expenses aren't"} in your totals yet{amount > 0 ? ` (${money(amount, code)})` : ''}
        </span>
      )}
      <form
        className="money-rate-form"
        onSubmit={(e) => {
          e.preventDefault()
          const r = Number(value)
          if (!(r > 0)) {
            setNote({ text: 'Enter a rate above zero', bad: true })
            return
          }
          onSave(r)
          setNote({ text: 'Saved' })
        }}
      >
        <label className="money-rate-field">
          <span>1 {code} =</span>
          <input type="number" step="any" min="0" placeholder={`Rate in ${home}`} value={value} onChange={(e) => { setValue(e.target.value); setNote(null) }} />
          <span className="muted">{home}</span>
        </label>
        {saved != null && (
          <button type="button" className="btn btn-small btn-ghost" onClick={() => { onSave(null); setValue(''); setNote({ text: 'Removed' }) }}>Remove</button>
        )}
        <button className="btn btn-small btn-primary">Save</button>
        {note && <span className={`small ${note.bad ? 'neg' : 'pos'}`}>{note.text}</span>}
      </form>
      {suggestion && tidy(suggestion.rate) !== value && (
        <button className="link small money-suggest" onClick={() => { setValue(tidy(suggestion.rate)); setNote(null) }}>
          Use {tidy(suggestion.rate)} from {suggestion.trip}
        </button>
      )}
    </div>
  )
}
