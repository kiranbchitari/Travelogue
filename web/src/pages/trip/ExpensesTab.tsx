import { useEffect, useMemo, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { RecordForm, type FieldSpec, type Values } from '../../components/RecordForm'
import { ActionButton, Empty, Modal } from '../../components/ui'
import { useUid } from '../../lib/auth'
import { addDays, insertRows, softDelete, softDeleteWhere, useTripRows } from '../../lib/db'
import { Converter, equalShares, roundMoney, tripTotal } from '../../lib/finance'
import { argb, firstName, money, time, todayIso } from '../../lib/format'
import { newId } from '../../lib/ids'
import { removeFiles, uploadImage, urlFor, useSignedUrls } from '../../lib/media'
import { pick, saveTripRow } from '../../lib/rows'
import { plural } from '../../lib/summary'
import { useCategories, useRefresh, useTripCtx } from '../../lib/trip'
import {
  CATEGORY_EMOJI, PAYMENT_METHOD, SPLIT_TYPE, type Category, type CurrencyRate, type Expense, type ExpenseSplit, type Person,
} from '../../lib/types'
import '../money.css'

// ------------------------------------------------------------------------------------------------
// Pieces shared with the global Expenses page (the phone's ExpenseUi.kt).
// ------------------------------------------------------------------------------------------------

/** "Saturday, 1 August". */
export const longDay = (iso: string) =>
  new Date(iso + 'T00:00:00').toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'long' })

/** "Sat, 1 Aug". */
export const shortDay = (iso: string) =>
  new Date(iso + 'T00:00:00').toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short' })

export function DayHeader({ date, total }: { date: string; total?: string | null }) {
  return (
    <div className="money-day-head">
      <span>{longDay(date)}</span>
      {total && <span>{total}</span>}
    </div>
  )
}

/** Who added an expense on a shared trip ("added by Priya"), or null. */
export function addedBy(e: Expense, people: Person[], me: string): string | null {
  const mine = people.filter((p) => p.trip_id === e.trip_id)
  if (mine.length < 2 || !e.created_by || e.created_by === me) return null
  const p = mine.find((x) => x.user_id === e.created_by)
  return p ? `added by ${firstName(p.full_name || p.email)}` : null
}

/**
 * One expense: category badge, an optional overline (the trip on the global page), the title, a meta line,
 * and the original amount with the converted one under it ("≈ ₹1,240", or "No rate set").
 */
export function ExpenseRow({
  e, overline, payer, by, converted, target, onOpen, children,
}: {
  e: Expense
  overline?: string
  payer?: string | null
  by?: string | null
  /** The amount in [target], null when there is no rate. */
  converted: number | null
  target: string
  onOpen?: () => void
  children?: React.ReactNode
}) {
  const meta = [e.time && time(e.time), e.location, payer && `Paid by ${payer}`, by].filter(Boolean).join(' · ')
  const same = e.currency.toUpperCase() === target.toUpperCase()
  const body = (
    <>
      <span className="money-badge" style={{ background: argb(e.category_color) }}>{CATEGORY_EMOJI[e.category_icon ?? 'other'] ?? '•'}</span>
      <span className="money-row-main">
        {overline && <span className="money-row-over">{overline}</span>}
        <strong className="money-row-title">{e.title}</strong>
        {meta && <span className="money-row-meta">{meta}</span>}
        {children}
      </span>
      <span className="money-row-amount">
        <strong>{money(e.amount, e.currency.toUpperCase())}</strong>
        {!same && <span className={converted == null ? 'money-norate' : ''}>{converted == null ? 'No rate set' : `≈ ${money(converted, target)}`}</span>}
      </span>
    </>
  )
  // A div, not a button: rows can hold a receipt link.
  return onOpen ? (
    <div
      role="button"
      tabIndex={0}
      className="money-row money-row-open"
      onClick={onOpen}
      onKeyDown={(ev) => {
        if (ev.key === 'Enter' || ev.key === ' ') {
          ev.preventDefault()
          onOpen()
        }
      }}
    >
      {body}
    </div>
  ) : (
    <div className="money-row">{body}</div>
  )
}

// ------------------------------------------------------------------------------------------------
// The trip's Expenses tab (TripExpensesTab.kt).
// ------------------------------------------------------------------------------------------------

export default function ExpensesTab() {
  const { trip, canEdit, travellers, travellerName, people } = useTripCtx()
  const me = useUid()
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  const expenses = useTripRows<Expense>('expenses', trip.id)
  const splits = useTripRows<ExpenseSplit>('expense_splits', trip.id).data ?? []
  const rates = useTripRows<CurrencyRate>('currency_rates', trip.id).data ?? []
  const categories = useCategories().data ?? []
  const [editing, setEditing] = useState<{ expense: Expense | null; date?: string } | null>(null)
  const [cat, setCat] = useState<string | null>(null)
  const [onDay, setOnDay] = useState<string | null>(null)
  const [who, setWho] = useState<string | null>(null)
  const [dayPicker, setDayPicker] = useState(false)
  const receipts = useSignedUrls((expenses.data ?? []).map((e) => e.receipt_path)).data

  const list = useMemo(
    () => [...(expenses.data ?? [])].sort((a, b) => b.date.localeCompare(a.date) || (b.time ?? '').localeCompare(a.time ?? '') || b.id.localeCompare(a.id)),
    [expenses.data],
  )

  // ?new=1[&date=…] and ?edit=<id> open the editor (from the global page, Trip mode, Overview).
  useEffect(() => {
    if (params.get('new') === '1') {
      if (canEdit) setEditing({ expense: null, date: params.get('date') ?? undefined })
      setParams({}, { replace: true })
    } else if (params.get('edit') && expenses.isSuccess) {
      const e = list.find((x) => x.id === params.get('edit'))
      if (e && canEdit) setEditing({ expense: e })
      setParams({}, { replace: true })
    }
  }, [params, expenses.isSuccess, list, canEdit, setParams])

  const conv = new Converter(trip.currency, rates)
  const { total, missing } = tripTotal(list, conv)
  const used = trip.budget > 0 ? total / trip.budget : 0
  const remaining = trip.budget - total
  const splitsOf = (id: string) => splits.filter((s) => s.expense_id === id)
  const matchesWho = (e: Expense) => !who || e.paid_by_traveller_id === who || (e.split_type !== 'NONE' && splitsOf(e.id).some((s) => s.traveller_id === who))
  const shown = list.filter((e) => (!cat || (e.category_name || 'Uncategorised') === cat) && (!onDay || e.date === onDay) && matchesWho(e))
  const filtered = !!(cat || onDay || who)

  // Categories used in this trip, in the order of my categories list.
  const usedCats = [...new Map(list.map((e) => [e.category_name || 'Uncategorised', e.category_color])).entries()]
    .sort((a, b) => {
      const ia = categories.findIndex((c) => c.name === a[0])
      const ib = categories.findIndex((c) => c.name === b[0])
      return (ia < 0 ? 999 : ia) - (ib < 0 ? 999 : ib) || a[0].localeCompare(b[0])
    })
  const expenseDays = new Set(list.map((e) => e.date))
  const allDays: string[] = []
  for (let d = trip.start_date; d <= trip.end_date && allDays.length < 120; d = addDays(d, 1)) allDays.push(d)
  for (const d of expenseDays) if (!allDays.includes(d)) allDays.push(d)
  allDays.sort()

  const byDate = new Map<string, Expense[]>()
  for (const e of shown) byDate.set(e.date, [...(byDate.get(e.date) ?? []), e])
  const sumOf = (items: Expense[]) => roundMoney(items.reduce((s, e) => s + (conv.toBase(e.amount, e.currency) ?? 0), 0))
  const moneyPage = `/trips/${trip.id}/money`

  return (
    <div className="money-tab">
      <div className="tab-head">
        <h2>Expenses</h2>
        {canEdit && <button className="btn btn-primary" onClick={() => setEditing({ expense: null })}>+ Expense</button>}
      </div>

      <Link to={moneyPage} className="money-card money-budget">
        <span className="overline">Spent so far</span>
        <span className="row between wrap">
          <strong className="money-big">{money(total, trip.currency)}</strong>
          <span className="muted">{plural(list.length, 'expense')}</span>
        </span>
        {trip.budget > 0 ? (
          <>
            <span className="money-progress"><span style={{ width: `${Math.min(100, used * 100)}%` }} className={remaining < 0 ? 'over' : ''} /></span>
            <span className="row between small">
              <span className="muted">{Math.round(used * 100)}% of {money(trip.budget, trip.currency)}</span>
              {remaining >= 0 ? <strong className="pos">{money(remaining, trip.currency)} left</strong> : <strong className="neg">{money(-remaining, trip.currency)} over</strong>}
            </span>
          </>
        ) : (
          <span className="muted small">No budget set for this trip</span>
        )}
        <span className="money-card-link">Financial summary &amp; splits →</span>
      </Link>

      {missing.size > 0 && (
        <button className="money-banner" onClick={() => navigate(moneyPage)}>
          Amounts in {[...missing.keys()].join(', ')} aren't in the totals yet. Tap to set a manual rate.
        </button>
      )}

      {expenses.isSuccess && list.length === 0 && (
        canEdit ? (
          <Empty icon="💸" title="No expenses yet">
            Log every coffee, cab and souvenir. Totals, splits and charts build themselves.
            <div><button className="btn btn-primary" onClick={() => setEditing({ expense: null })}>Add expense</button></div>
          </Empty>
        ) : (
          <Empty icon="💸" title="Nothing here yet">Expenses added to this trip will show up here.</Empty>
        )
      )}

      {list.length > 0 && (
        <div className="money-filters">
          <div className="filters">
            <button className={`filter ${!cat ? 'on' : ''}`} onClick={() => setCat(null)}>All</button>
            {usedCats.map(([name, color]) => (
              <button key={name} className={`filter ${cat === name ? 'on' : ''}`} onClick={() => setCat(cat === name ? null : name)}>
                <span className="dot" style={{ background: argb(color) }} />{name}
              </button>
            ))}
          </div>
          <div className="row gap-s wrap">
            <div className="menu-wrap">
              <button className={`filter ${onDay ? 'on' : ''}`} onClick={() => setDayPicker(!dayPicker)}>📅 {onDay ? shortDay(onDay) : 'All days'}</button>
              {dayPicker && (
                <div className="menu money-days" onMouseLeave={() => setDayPicker(false)}>
                  <strong className="money-days-title">Filter by day</strong>
                  <div className="money-days-grid">
                    <button className={`filter ${!onDay ? 'on' : ''}`} onClick={() => { setOnDay(null); setDayPicker(false) }}>All days</button>
                    {allDays.map((d) => (
                      <button key={d} className={`filter ${onDay === d ? 'on' : ''}`} onClick={() => { setOnDay(d); setDayPicker(false) }}>
                        {shortDay(d)}{expenseDays.has(d) && <span className="dot" style={{ background: 'var(--accent)' }} />}
                      </button>
                    ))}
                  </div>
                </div>
              )}
            </div>
            {travellers.length >= 2 && (
              <div className="filters">
                <button className={`filter ${!who ? 'on' : ''}`} onClick={() => setWho(null)}>Everyone</button>
                {travellers.map((t) => (
                  <button key={t.id} className={`filter ${who === t.id ? 'on' : ''}`} onClick={() => setWho(who === t.id ? null : t.id)}>{t.name}</button>
                ))}
              </div>
            )}
            {filtered && <button className="link" onClick={() => { setCat(null); setOnDay(null); setWho(null) }}>Clear filters</button>}
          </div>
          {filtered && <p className="muted small">{plural(shown.length, 'expense')} · {money(sumOf(shown), trip.currency)}</p>}
        </div>
      )}

      {filtered && shown.length === 0 && <p className="muted">Nothing matches these filters.</p>}

      {[...byDate.entries()].map(([d, items]) => {
        const dayTotal = sumOf(items)
        return (
          <section key={d} className="money-day">
            <DayHeader date={d} total={dayTotal > 0 ? money(dayTotal, trip.currency) : null} />
            <div className="money-list">
              {items.map((e) => {
                const rows = splitsOf(e.id)
                return (
                  <ExpenseRow
                    key={e.id}
                    e={e}
                    payer={e.paid_by_traveller_id ? travellerName(e.paid_by_traveller_id) : null}
                    by={addedBy(e, people, me)}
                    converted={conv.toBase(e.amount, e.currency)}
                    target={trip.currency}
                    onOpen={canEdit ? () => setEditing({ expense: e }) : undefined}
                  >
                    {e.split_type !== 'NONE' && rows.length > 0 && (
                      <span className="money-row-meta">
                        {SPLIT_TYPE[e.split_type]}: {rows.map((s) => `${travellerName(s.traveller_id)} ${money(s.amount, e.currency.toUpperCase())}`).join(' · ')}
                      </span>
                    )}
                    {e.receipt_path && urlFor(receipts, e.receipt_path) && (
                      <a className="link small" href={urlFor(receipts, e.receipt_path)} target="_blank" rel="noreferrer" onClick={(ev) => ev.stopPropagation()}>Receipt ↗</a>
                    )}
                  </ExpenseRow>
                )
              })}
            </div>
          </section>
        )
      })}

      {editing && (
        <ExpenseEditor
          expense={editing.expense}
          date={editing.date}
          splits={editing.expense ? splitsOf(editing.expense.id) : []}
          onClose={() => setEditing(null)}
        />
      )}
    </div>
  )
}

function ExpenseEditor({
  expense, splits, onClose, date,
}: { expense: Expense | null; splits: ExpenseSplit[]; onClose: () => void; date?: string }) {
  const { trip, travellers } = useTripCtx()
  const categories: Category[] = useCategories().data ?? []
  const refresh = useRefresh()
  const [receipt, setReceipt] = useState<File | null>(null)
  const [removeReceipt, setRemoveReceipt] = useState(false)
  const [who, setWho] = useState<string[]>(splits.length ? splits.map((s) => s.traveller_id) : travellers.map((t) => t.id))
  const [custom, setCustom] = useState<Record<string, string>>(Object.fromEntries(splits.map((s) => [s.traveller_id, String(s.amount)])))
  const catOptions: Record<string, string> = Object.fromEntries(categories.map((c) => [c.name, `${CATEGORY_EMOJI[c.icon_key] ?? ''} ${c.name}`]))
  if (expense?.category_name && !catOptions[expense.category_name]) catOptions[expense.category_name] = expense.category_name
  const travellerOptions = Object.fromEntries(travellers.map((t) => [t.id, t.name]))

  const fields: FieldSpec[] = [
    { key: 'title', label: 'What for', required: true, wide: true },
    { key: 'amount', label: 'Amount', type: 'number', required: true },
    { key: 'currency', label: 'Currency', type: 'currency', required: true },
    { key: 'date', label: 'Date', type: 'date', required: true },
    { key: 'time', label: 'Time', type: 'time' },
    { key: 'category', label: 'Category', type: 'select', options: catOptions, nullable: true },
    { key: 'payment_method', label: 'Paid with', type: 'select', options: PAYMENT_METHOD },
    { key: 'paid_by_traveller_id', label: 'Paid by', type: 'select', options: travellerOptions, nullable: true },
    { key: 'split_type', label: 'Split', type: 'select', options: SPLIT_TYPE },
    { key: 'location', label: 'Where', wide: true },
    { key: 'description', label: 'Description', type: 'textarea' },
    { key: 'notes', label: 'Notes', type: 'textarea' },
  ]
  const today = todayIso()
  const defaultDate = date ?? (today >= trip.start_date && today <= trip.end_date ? today : trip.start_date)

  const shares = (v: Values): Map<string, number> => {
    if (v.split_type === 'EQUAL') return equalShares(Number(v.amount) || 0, travellers.map((t) => t.id).filter((id) => who.includes(id)))
    if (v.split_type === 'CUSTOM') return new Map(Object.entries(custom).filter(([, a]) => Number(a) > 0).map(([id, a]) => [id, Number(a)]))
    return new Map()
  }

  return (
    <Modal title={expense ? 'Edit expense' : 'New expense'} onClose={onClose} wide>
      <RecordForm
        fields={fields}
        initial={{
          ...pick(expense, {
            title: '', amount: '', currency: trip.currency, date: defaultDate, time: '', payment_method: 'CASH',
            paid_by_traveller_id: travellers[0]?.id ?? '', split_type: 'NONE', location: '', description: '', notes: '',
          }),
          category: expense ? expense.category_name ?? '' : categories[0]?.name ?? '',
        }}
        onCancel={onClose}
        validate={(v) => {
          if (!(Number(v.amount) > 0)) return 'Enter an amount above zero'
          if (v.split_type !== 'NONE' && !v.paid_by_traveller_id) return 'Choose who paid, to split it'
          if (v.split_type === 'EQUAL' && shares(v).size === 0) return 'Choose who shares it'
          if (v.split_type === 'CUSTOM') {
            const sum = [...shares(v).values()].reduce((a, b) => a + b, 0)
            if (Math.abs(sum - Number(v.amount)) > 0.01) return `The shares add up to ${roundMoney(sum)}, not ${v.amount}`
          }
          return null
        }}
        extra={(v) => (
          <>
            {v.split_type !== 'NONE' && travellers.length === 0 && (
              <div className="warn-note">Add travellers to the trip (Edit trip) to split expenses.</div>
            )}
            {v.split_type !== 'NONE' && travellers.length > 0 && (
              <div className="field field-wide">
                <span className="field-label">{v.split_type === 'EQUAL' ? 'Shared by' : 'Shares'}</span>
                <div className="split-grid">
                  {travellers.map((t) => (
                    <label key={t.id} className="split-row">
                      {v.split_type === 'EQUAL' ? (
                        <>
                          <input type="checkbox" checked={who.includes(t.id)} onChange={(e) => setWho(e.target.checked ? [...who, t.id] : who.filter((x) => x !== t.id))} />
                          <span>{t.name}</span>
                          <span className="muted small">{shares(v).has(t.id) ? money(shares(v).get(t.id)!, String(v.currency || trip.currency)) : ''}</span>
                        </>
                      ) : (
                        <>
                          <span>{t.name}</span>
                          <input type="number" step="any" value={custom[t.id] ?? ''} onChange={(e) => setCustom({ ...custom, [t.id]: e.target.value })} />
                        </>
                      )}
                    </label>
                  ))}
                </div>
              </div>
            )}
            {expense && (
              <div className="field field-wide">
                <ActionButton
                  className="link danger money-delete"
                  confirm={`Delete “${expense.title}”?`}
                  onClick={async () => {
                    await softDelete('expenses', [expense.id])
                    await softDeleteWhere('expense_splits', 'expense_id', [expense.id])
                    await removeFiles([expense.receipt_path])
                    refresh('expenses', 'expense_splits')
                    onClose()
                  }}
                >
                  Delete this expense
                </ActionButton>
              </div>
            )}
            <div className="field field-wide">
              <span className="field-label">Receipt photo</span>
              <div className="row gap">
                <input type="file" accept="image/*" onChange={(e) => { setReceipt(e.target.files?.[0] ?? null); setRemoveReceipt(false) }} />
                {expense?.receipt_path && !receipt && (
                  <label className="row gap-s small"><input type="checkbox" checked={removeReceipt} onChange={(e) => setRemoveReceipt(e.target.checked)} /> Remove the current receipt</label>
                )}
              </div>
            </div>
          </>
        )}
        onSubmit={async (v) => {
          const { category, ...rest } = v
          const cat = categories.find((c) => c.name === category)
          const row: Record<string, unknown> = {
            ...rest,
            currency: String(v.currency).toUpperCase(),
            paid_by_traveller_id: v.paid_by_traveller_id || null,
            category_name: category ? String(category) : null,
            category_icon: cat?.icon_key ?? (category ? expense?.category_icon ?? 'other' : null),
            category_color: cat?.color ?? (category ? expense?.category_color ?? null : null),
          }
          if (receipt) row.receipt_path = (await uploadImage(receipt, trip.id, 'receipts')).path
          else if (removeReceipt) row.receipt_path = null
          const id = await saveTripRow('expenses', trip.id, expense, row)
          if ((receipt || removeReceipt) && expense?.receipt_path) await removeFiles([expense.receipt_path])
          // Splits are replaced whole, as the phone does.
          await softDelete('expense_splits', splits.map((s) => s.id))
          await insertRows(
            'expense_splits',
            [...shares(v)].map(([travellerId, amount]) => ({ id: newId(), trip_id: trip.id, expense_id: id, traveller_id: travellerId, amount })),
          )
          refresh('expenses', 'expense_splits')
          onClose()
        }}
      />
    </Modal>
  )
}
