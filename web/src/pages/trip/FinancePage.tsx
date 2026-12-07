import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { Area, Bars, Donut, Ring } from '../../components/charts'
import { RecordForm, type FieldSpec } from '../../components/RecordForm'
import { ActionButton, Avatar, Empty, Modal } from '../../components/ui'
import { addDays, softDelete, upsertRows, useTripRows } from '../../lib/db'
import { balances, Converter, suggestTransfers, tripFinance } from '../../lib/finance'
import { argb, money, todayIso, tripDays } from '../../lib/format'
import { ids } from '../../lib/ids'
import { saveTripRow } from '../../lib/rows'
import { plural } from '../../lib/summary'
import { useRefresh, useTripCtx } from '../../lib/trip'
import type { CurrencyRate, Expense, ExpenseSplit, Settlement } from '../../lib/types'
import '../money.css'

/** The phone's "Financial summary" (TripFinanceScreen.kt): budget, charts, balances, payments and rates. */
export default function FinancePage() {
  const { trip, canEdit, travellers, travellerName } = useTripCtx()
  const refresh = useRefresh()
  const expenses = useTripRows<Expense>('expenses', trip.id)
  const splits = useTripRows<ExpenseSplit>('expense_splits', trip.id).data ?? []
  const settlements = useTripRows<Settlement>('settlements', trip.id).data ?? []
  const rates = useTripRows<CurrencyRate>('currency_rates', trip.id).data ?? []
  const [recording, setRecording] = useState(false)
  const list = expenses.data ?? []
  const cur = trip.currency
  const fmt = (v: number) => money(v, cur)
  const conv = new Converter(cur, rates)
  const today = todayIso()
  const f = tripFinance(trip, list, splits, conv, travellers.length, today)
  const bal = balances(travellers.map((t) => t.id), list, splits, settlements, conv).sort((a, b) => b.net - a.net)
  const transfers = suggestTransfers(bal)
  const base = `/trips/${trip.id}`

  // Daily bars: the trip's days (up to 62) plus any spending days outside them.
  const dayTotals = new Map(f.byDay)
  const barDays: string[] = []
  for (let d = trip.start_date; d <= trip.end_date && barDays.length < 62; d = addDays(d, 1)) barDays.push(d)
  for (const [d] of f.byDay) if (!barDays.includes(d)) barDays.push(d)
  barDays.sort()
  const short = barDays.length <= 10
  const bars = barDays.map((d) => {
    const dt = new Date(d + 'T00:00:00')
    return {
      label: short ? dt.toLocaleDateString(undefined, { weekday: 'short' }) : String(dt.getDate()),
      title: dt.toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short' }),
      value: dayTotals.get(d) ?? 0,
    }
  })
  const biggest = [...f.byDay].sort((a, b) => b[1] - a[1])[0]
  let running = 0
  const cumulative = f.byDay.map(([d, v]) => {
    running += v
    const label = new Date(d + 'T00:00:00').toLocaleDateString(undefined, { day: 'numeric', month: 'short' })
    return { label, title: label, value: running }
  })
  const maxPerson = Math.max(...f.byPerson.map(([, v]) => v), 0)
  const foreign = [...new Set(list.map((e) => e.currency.toUpperCase()))].filter((c) => c !== cur.toUpperCase()).sort()
  const hasSplits = list.some((e) => e.split_type !== 'NONE' && splits.some((s) => s.expense_id === e.id))

  return (
    <div className="money-page">
      <Link to={`${base}/expenses`} className="money-back">← Expenses</Link>
      <div className="tab-head">
        <div>
          <h2>Financial summary</h2>
          <span className="muted small">{trip.name}</span>
        </div>
        {canEdit && <Link className="btn btn-primary" to={`${base}/expenses?new=1`}>+ Add expense</Link>}
      </div>

      <div className="money-card money-hero">
        <Ring
          used={trip.budget > 0 ? f.budgetUsed : null}
          label={trip.budget > 0 ? `${Math.round(f.budgetUsed * 100)}%` : '—'}
          caption={trip.budget > 0 ? 'of budget' : 'no budget'}
        />
        <div className="money-hero-figures">
          <div><span className="overline">Spent</span><strong className="money-big">{fmt(f.total)}</strong></div>
          <div><span className="overline">Planned budget</span><strong>{trip.budget > 0 ? fmt(trip.budget) : 'Not set'}</strong></div>
          {trip.budget > 0 && (
            <div>
              <span className="overline">{f.remaining >= 0 ? 'Remaining' : 'Over budget'}</span>
              <strong className={f.remaining >= 0 ? 'pos' : 'neg'}>{fmt(Math.abs(f.remaining))}</strong>
            </div>
          )}
        </div>
      </div>

      {f.unconverted.size > 0 && (
        <p className="money-amber">
          Not in totals: {[...f.unconverted].map(([c, a]) => money(a, c)).join(' · ')}. Add a manual rate below to include them.
        </p>
      )}

      {expenses.isSuccess && list.length === 0 ? (
        <Empty icon="📊" title="No spending to analyse yet">
          {canEdit ? 'Add a few expenses and this page fills with charts, splits and balances.' : 'Once expenses are added, this page fills with charts, splits and balances.'}
          {canEdit && <div><Link className="btn btn-primary" to={`${base}/expenses?new=1`}>Add expense</Link></div>}
        </Empty>
      ) : (
        <>
          <div className="money-tiles">
            <div className="money-tile"><span className="overline">Cost per person</span><strong>{fmt(f.costPerPerson)}</strong></div>
            <div className="money-tile"><span className="overline">Average per day</span><strong>{fmt(f.averageDaily)}</strong></div>
            <div className="money-tile">
              <span className="overline">Highest expense</span>
              <strong>{f.highest ? fmt(f.highest.value) : '—'}</strong>
              {f.highest && <span className="muted small ellipsis">{f.highest.expense.title}</span>}
            </div>
            <div className="money-tile">
              <span className="overline">Expenses logged</span>
              <strong>{f.expenseCount}</strong>
              <span className="muted small">{plural(tripDays(trip.start_date, trip.end_date), 'day')}</span>
            </div>
          </div>

          <div className="money-grid">
            <section className="money-card">
              <h3>Essentials</h3>
              {([['Accommodation', f.essentials.accommodation, '#7a4e6b'], ['Transportation', f.essentials.transport, '#2f5d62'], ['Food & dining', f.essentials.food, '#c5603c']] as const).map(([label, v, color]) => (
                <div key={label} className="money-meter">
                  <div className="row between small"><span>{label}</span><strong>{fmt(v)}</strong></div>
                  <div className="money-progress thin"><span style={{ width: `${f.total > 0 ? (v / f.total) * 100 : 0}%`, background: color }} /></div>
                </div>
              ))}
            </section>

            {f.byCategory.some((c) => c.total > 0) && (
              <section className="money-card">
                <h3>By category</h3>
                <Donut slices={f.byCategory.map((c) => ({ label: c.name, value: c.total, color: c.name === 'Uncategorised' ? '#a39a90' : argb(c.color) }))} format={fmt} />
              </section>
            )}
          </div>

          {f.byDay.length > 0 && (
            <section className="money-card">
              <h3>Daily spending</h3>
              {biggest && (
                <span className="muted small">
                  Biggest day: {new Date(biggest[0] + 'T00:00:00').toLocaleDateString(undefined, { day: 'numeric', month: 'short' })} · {fmt(biggest[1])}
                </span>
              )}
              <Bars bars={bars} format={fmt} />
            </section>
          )}

          {f.byDay.length >= 2 && (
            <section className="money-card">
              <h3>Spending over the trip</h3>
              <span className="muted small">Cumulative total, tap to inspect a day</span>
              <Area points={cumulative} format={fmt} />
            </section>
          )}

          {f.byPerson.length > 0 && (
            <section className="money-card">
              <h3>Individual spending</h3>
              <span className="muted small">What each person's share of the spending came to</span>
              {f.byPerson.map(([id, v]) => (
                <div key={id} className="money-person">
                  <Avatar name={travellerName(id)} size={30} />
                  <div className="grow">
                    <div className="row between small"><span>{travellerName(id)}</span><strong>{fmt(v)}</strong></div>
                    <div className="money-progress thin"><span style={{ width: `${maxPerson > 0 ? (v / maxPerson) * 100 : 0}%` }} /></div>
                  </div>
                </div>
              ))}
            </section>
          )}
        </>
      )}

      {travellers.length >= 2 && (
        <section className="money-card">
          <div className="row between wrap">
            <div>
              <h3>Balances</h3>
              <span className="muted small">From split expenses and recorded payments</span>
            </div>
            {canEdit && <button className="btn btn-small btn-ghost" onClick={() => setRecording(true)}>+ Record a payment</button>}
          </div>
          {!hasSplits && settlements.length === 0 ? (
            <p className="muted small">
              No shared expenses yet. Choose “Split equally” or “Custom split” when adding an expense to track who owes whom.
            </p>
          ) : (
            <>
              {bal.map((b) => (
                <div key={b.travellerId} className="money-balance">
                  <Avatar name={travellerName(b.travellerId)} size={30} />
                  <div className="grow">
                    <strong>{travellerName(b.travellerId)}</strong>
                    <div className="muted small">Paid {fmt(b.paid)} · Share {fmt(b.share)}</div>
                  </div>
                  {b.net > 0.004 ? (
                    <div className="money-net pos"><strong>+{fmt(b.net)}</strong><span>gets back</span></div>
                  ) : b.net < -0.004 ? (
                    <div className="money-net neg"><strong>{fmt(b.net)}</strong><span>owes</span></div>
                  ) : (
                    <div className="money-net muted"><strong>Settled</strong></div>
                  )}
                </div>
              ))}
              <h4 className="subhead">Who owes whom</h4>
              {transfers.length === 0 ? (
                <p className="muted small">Everyone is settled up.</p>
              ) : (
                transfers.map((t) => (
                  <div key={t.from + t.to} className="money-transfer">
                    <span className="grow">{travellerName(t.from)} → {travellerName(t.to)}</span>
                    <strong>{fmt(t.amount)}</strong>
                    {canEdit && (
                      <ActionButton
                        className="btn btn-small"
                        confirm={`Mark as paid?\n\n${travellerName(t.from)} paid ${travellerName(t.to)} ${fmt(t.amount)}. This records a settlement and updates balances.`}
                        onClick={async () => {
                          await saveTripRow('settlements', trip.id, null, {
                            from_traveller_id: t.from, to_traveller_id: t.to, amount: t.amount, date: todayIso(), note: '',
                          })
                          refresh('settlements')
                        }}
                      >
                        Mark as paid
                      </ActionButton>
                    )}
                  </div>
                ))
              )}
            </>
          )}
        </section>
      )}

      {settlements.length > 0 && (
        <section className="money-card">
          <h3>Payments recorded</h3>
          {[...settlements].sort((a, b) => b.date.localeCompare(a.date) || b.id.localeCompare(a.id)).map((s) => (
            <div key={s.id} className="money-transfer">
              <span className="money-shake">🤝</span>
              <span className="grow">
                {travellerName(s.from_traveller_id)} paid {travellerName(s.to_traveller_id)}
                <span className="muted small"> · {new Date(s.date + 'T00:00:00').toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })}{s.note && ` · ${s.note}`}</span>
              </span>
              <strong>{fmt(s.amount)}</strong>
              {canEdit && (
                <ActionButton
                  className="icon-btn small"
                  title="Remove payment"
                  confirm={'Remove this payment?\n\nThe balances will go back to how they were before it was recorded.'}
                  onClick={async () => {
                    await softDelete('settlements', [s.id])
                    refresh('settlements')
                  }}
                >
                  🗑
                </ActionButton>
              )}
            </div>
          ))}
        </section>
      )}

      {foreign.length > 0 && (
        <section className="money-card">
          <h3>Currencies</h3>
          <span className="muted small">Manual conversion rates into {cur}. Amounts without a rate are left out of totals.</span>
          {foreign.map((c) => (
            <CurrencyRow key={c} code={c} expenses={list.filter((e) => e.currency.toUpperCase() === c)} rate={rates.find((r) => r.currency.toUpperCase() === c)} />
          ))}
          <p className="muted small">Rates are entered by you; nothing is looked up online.</p>
        </section>
      )}

      {recording && <SettlementEditor onClose={() => setRecording(false)} />}
    </div>
  )
}

function symbolOf(currency: string) {
  try {
    return new Intl.NumberFormat(undefined, { style: 'currency', currency, currencyDisplay: 'narrowSymbol' }).formatToParts(0).find((p) => p.type === 'currency')?.value ?? currency
  } catch {
    return currency
  }
}

function CurrencyRow({ code, expenses, rate }: { code: string; expenses: Expense[]; rate?: CurrencyRate }) {
  const { trip, canEdit } = useTripCtx()
  const refresh = useRefresh()
  const [value, setValue] = useState(rate ? String(rate.rate) : '')
  // Rates load after the page; show the saved one once it arrives (or changes on another device).
  useEffect(() => setValue(rate ? String(rate.rate) : ''), [rate?.rate])
  const [note, setNote] = useState<{ text: string; bad?: boolean } | null>(null)
  const spent = expenses.reduce((a, e) => a + e.amount, 0)
  const blank = value.trim() === ''
  return (
    <div className="money-currency">
      <div className="row between wrap">
        <strong>{code}</strong>
        {rate && <span className="chip chip-green">Rate set</span>}
      </div>
      <span className="small">
        {money(spent, code)} spent ·{' '}
        {rate ? <>≈ {money(spent * rate.rate, trip.currency)}</> : <span className="money-norate">not in totals</span>}
      </span>
      {canEdit && (
        <form
          className="money-rate-form"
          onSubmit={async (e) => {
            e.preventDefault()
            if (blank && rate) {
              await softDelete('currency_rates', [rate.id])
              refresh('currency_rates')
              setNote({ text: 'Rate removed' })
              return
            }
            const r = Number(value)
            if (!(r > 0)) {
              setNote({ text: 'Enter a rate above zero', bad: true })
              return
            }
            await upsertRows('currency_rates', [{ id: rate?.id ?? ids.rate(trip.id, code), trip_id: trip.id, currency: code, rate: r }])
            refresh('currency_rates')
            setNote({ text: 'Rate saved' })
          }}
        >
          <label className="money-rate-field">
            <span>1 {code} =</span>
            <span className="money-prefix">{symbolOf(trip.currency)}</span>
            <input type="number" step="any" min="0" placeholder="0.00" value={value} onChange={(e) => { setValue(e.target.value); setNote(null) }} />
          </label>
          <button className="btn btn-small">{blank && rate ? 'Remove' : 'Save'}</button>
          {note && <span className={`small ${note.bad ? 'neg' : 'pos'}`}>{note.text}</span>}
        </form>
      )}
    </div>
  )
}

/** A payment between two travellers, typed in by hand. */
function SettlementEditor({ onClose }: { onClose: () => void }) {
  const { trip, travellers } = useTripCtx()
  const refresh = useRefresh()
  const options = Object.fromEntries(travellers.map((t) => [t.id, t.name]))
  const fields: FieldSpec[] = [
    { key: 'from_traveller_id', label: 'Who paid', type: 'select', options, required: true },
    { key: 'to_traveller_id', label: 'To whom', type: 'select', options, required: true },
    { key: 'amount', label: `Amount (${trip.currency})`, type: 'number', required: true },
    { key: 'date', label: 'Date', type: 'date', required: true },
    { key: 'note', label: 'Note', wide: true },
  ]
  return (
    <Modal title="Record a payment" onClose={onClose}>
      <RecordForm
        fields={fields}
        initial={{ from_traveller_id: travellers[0]?.id ?? '', to_traveller_id: travellers[1]?.id ?? '', amount: '', date: todayIso(), note: '' }}
        onCancel={onClose}
        validate={(v) => (v.from_traveller_id === v.to_traveller_id ? 'Choose two different people' : !(Number(v.amount) > 0) ? 'Enter an amount' : null)}
        onSubmit={async (v) => {
          await saveTripRow('settlements', trip.id, null, v)
          refresh('settlements')
          onClose()
        }}
      />
    </Modal>
  )
}
