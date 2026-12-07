import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { addPhotos } from '../../components/Attachments'
import { Modal } from '../../components/ui'
import { addDays, updateRow, useTripRows } from '../../lib/db'
import { Converter } from '../../lib/finance'
import { money, nights, nowLocal, time, todayIso, tripDays } from '../../lib/format'
import { urlFor, useSignedUrls } from '../../lib/media'
import { useTripMode, useTripModeDeclined } from '../../lib/prefs'
import { saveTripRow } from '../../lib/rows'
import { nightsLabel, plural } from '../../lib/summary'
import { useRefresh, useTripCtx } from '../../lib/trip'
import type { Activity, CurrencyRate, DiaryEntry, Expense, Hotel, ItineraryDay, Photo, Place } from '../../lib/types'
import '../trip.css'

/**
 * A tab's "?new=1&date=YYYY-MM-DD": opens its new-record editor (Trip mode and the Overview link here),
 * then takes the parameters off the address.
 */
export function useNewFromUrl(open: (date: string | null) => void, ready = true) {
  const [params, setParams] = useSearchParams()
  useEffect(() => {
    if (!ready || params.get('new') !== '1') return
    const date = params.get('date')
    open(date && /^\d{4}-\d{2}-\d{2}$/.test(date) ? date : null)
    const next = new URLSearchParams(params)
    next.delete('new')
    next.delete('date')
    setParams(next, { replace: true })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [params, ready])
}

const clamp = (d: string, lo: string, hi: string) => (d < lo ? lo : d > hi ? hi : d)

/** "Monday, 4 August" */
const longDay = (iso: string) => new Date(iso + 'T00:00').toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'long' })
const shortDay = (iso: string) => new Date(iso + 'T00:00').toLocaleDateString(undefined, { day: 'numeric', month: 'short' })

/** The phone's Trip mode (ui/tripmode/TripModeScreen.kt): one page for the day you're on. */
export default function TodayPage() {
  const { trip, canEdit, travellerName } = useTripCtx()
  const [modeTrip, setModeTrip] = useTripMode()
  const [declined, setDeclined] = useTripModeDeclined()
  const navigate = useNavigate()
  const refresh = useRefresh()
  const on = modeTrip === trip.id
  const [today, setToday] = useState(todayIso())
  // Moves on at midnight.
  useEffect(() => {
    const t = setInterval(() => setToday(todayIso()), 60_000)
    return () => clearInterval(t)
  }, [])
  const [picked, setPicked] = useState<string | null>(null)
  const viewed = clamp(picked ?? today, trip.start_date, trip.end_date)
  const n = nights(trip.start_date, viewed) + 1
  const total = tripDays(trip.start_date, trip.end_date)
  const rel = viewed === today ? ' · today' : viewed === addDays(today, -1) ? ' · yesterday' : viewed === addDays(today, 1) ? ' · tomorrow' : ''
  const when = viewed === today ? 'today' : viewed > today ? 'future' : 'past'

  const days = useTripRows<ItineraryDay>('itinerary_days', trip.id).data ?? []
  const acts = useTripRows<Activity>('itinerary_activities', trip.id).data ?? []
  const places = useTripRows<Place>('places', trip.id).data ?? []
  const hotels = useTripRows<Hotel>('hotels', trip.id).data ?? []
  const expenses = useTripRows<Expense>('expenses', trip.id).data ?? []
  const photos = useTripRows<Photo>('trip_photos', trip.id).data ?? []
  const diary = useTripRows<DiaryEntry>('diary_entries', trip.id).data ?? []
  const rates = useTripRows<CurrencyRate>('currency_rates', trip.id).data ?? []
  const conv = new Converter(trip.currency, rates)

  const [leaving, setLeaving] = useState(false)
  const [checkIn, setCheckIn] = useState(false)
  const [planMenu, setPlanMenu] = useState(false)
  const [photoBusy, setPhotoBusy] = useState('')
  const photoInput = useRef<HTMLInputElement>(null)

  const dayRow = days.find((d) => d.date === viewed)
  const planned = dayRow
    ? acts.filter((a) => a.day_id === dayRow.id).sort((a, b) =>
      a.sort_order - b.sort_order || (a.start_time ?? '99').localeCompare(b.start_time ?? '99') || a.id.localeCompare(b.id))
    : []

  // ---- What was added on this day ----
  interface Item { key: string; time: string | null; icon: string; title: string; sub: string; amount?: string; thumbs?: Photo[]; to: string }
  const base = `/trips/${trip.id}`
  const items: Item[] = []
  for (const p of places.filter((p) => p.visit_date === viewed)) {
    const made = p.created_at > 0 ? new Date(p.created_at) : null
    const madeThatDay = made && todayIsoOf(made) === viewed
    const label = madeThatDay ? 'Checked in' : viewed > today ? 'To visit' : 'Visited'
    items.push({
      key: p.id, time: madeThatDay ? made.toTimeString().slice(0, 5) : null, icon: p.category === 'RESTAURANT' ? '🍽️' : '📍',
      title: p.name, sub: label + (p.category === 'RESTAURANT' ? ' · restaurant' : ''), to: `${base}/places`,
    })
  }
  for (const h of hotels.filter((h) => h.check_in === viewed)) {
    items.push({
      key: h.id, time: null, icon: '🏨', title: h.name,
      sub: `${viewed > today ? 'Stay begins' : 'Checked in'} · ${nightsLabel(nights(h.check_in, h.check_out))}`, to: `${base}/hotels`,
    })
  }
  const dayExpenses = expenses.filter((e) => e.date === viewed)
  for (const e of dayExpenses) {
    items.push({
      key: e.id, time: e.time?.slice(0, 5) ?? null, icon: '💸', title: e.title,
      sub: e.paid_by_traveller_id ? `Paid by ${travellerName(e.paid_by_traveller_id)}` : e.category_name || 'Expense',
      amount: money(e.amount, e.currency), to: `${base}/expenses${canEdit ? `?edit=${e.id}` : ''}`,
    })
  }
  const dayPhotos = photos.filter((p) => p.owner_type === 'GENERAL' && p.taken_at.slice(0, 10) === viewed).sort((a, b) => a.taken_at.localeCompare(b.taken_at))
  const groups: Photo[][] = []
  for (const p of dayPhotos) {
    const g = groups[groups.length - 1]
    const last = g?.[g.length - 1]
    if (g && last && Date.parse(p.taken_at) - Date.parse(last.taken_at) <= 30 * 60_000) g.push(p)
    else groups.push([p])
  }
  for (const g of groups) {
    items.push({
      key: g[0]!.id, time: g[0]!.taken_at.slice(11, 16), icon: '📷', title: plural(g.length, 'photo'),
      sub: g.find((p) => p.caption.trim())?.caption ?? '', thumbs: g.slice(0, 3), to: `${base}/gallery`,
    })
  }
  for (const d of diary.filter((d) => d.date_time.slice(0, 10) === viewed)) {
    items.push({
      key: d.id, time: d.date_time.slice(11, 16), icon: '📝', title: d.title.trim() || 'Note',
      sub: d.body.split('\n').find((l) => l.trim()) ?? '', to: `${base}/diary`,
    })
  }
  items.sort((a, b) => (a.time ?? '').localeCompare(b.time ?? ''))
  const thumbs = useSignedUrls(items.flatMap((i) => i.thumbs ?? []).map((p) => p.relative_path)).data

  // ---- Money ----
  let spentDay = 0
  let unconverted = 0
  for (const e of dayExpenses) {
    const v = conv.toBase(e.amount, e.currency)
    if (v == null) unconverted++
    else spentDay += v
  }
  let spentTrip = 0
  for (const e of expenses) spentTrip += conv.toBase(e.amount, e.currency) ?? 0
  const left = trip.budget > 0 ? trip.budget - spentTrip : null

  const leave = () => {
    if (todayIso() >= trip.start_date && todayIso() <= trip.end_date && !declined.includes(trip.id)) setDeclined([...declined, trip.id])
    setModeTrip(null)
    setLeaving(false)
    navigate(`/trips/${trip.id}/overview`)
  }

  return (
    <div className="tm">
      <div className="tm-top">
        {on ? (
          <button className="tm-pill" onClick={() => setLeaving(true)} aria-label="Leave Trip mode">TRIP MODE <span>✕</span></button>
        ) : (
          <>
            <Link className="link" to={`${base}/overview`}>‹ Back to the trip</Link>
            <button className="btn btn-small btn-primary" onClick={() => setModeTrip(trip.id)}>Start Trip mode</button>
          </>
        )}
      </div>
      <h1 className="tm-name">{trip.name}</h1>

      <div className="tm-daynav">
        <button className="icon-btn" aria-label="Previous day" disabled={viewed <= trip.start_date} onClick={() => setPicked(addDays(viewed, -1))}>‹</button>
        <div className="tm-day">
          <strong>Day {n} of {total}</strong>
          <span className="small muted">{longDay(viewed)}{rel}</span>
        </div>
        <button className="icon-btn" aria-label="Next day" disabled={viewed >= trip.end_date} onClick={() => setPicked(addDays(viewed, 1))}>›</button>
      </div>

      {canEdit ? (
        <div className="tm-tiles">
          <button className="tm-tile" onClick={() => setCheckIn(true)}><span>📍</span>Check in</button>
          <Link className="tm-tile" to={`${base}/expenses?new=1&date=${viewed}`}><span>💸</span>Expense</Link>
          <button className="tm-tile" disabled={!!photoBusy} onClick={() => photoInput.current?.click()}><span>📷</span>{photoBusy || 'Photo'}</button>
          <Link className="tm-tile" to={`${base}/diary?new=1&date=${viewed}`}><span>📝</span>Note</Link>
          <input
            ref={photoInput}
            type="file"
            accept="image/*"
            capture="environment"
            multiple
            hidden
            onChange={async (e) => {
              const files = [...(e.target.files ?? [])]
              e.target.value = ''
              if (!files.length) return
              setPhotoBusy(`Adding ${plural(files.length, 'photo')}…`)
              try {
                await addPhotos(files, trip.id, 'GENERAL', null, viewed === todayIso() ? nowLocal() : `${viewed}T12:00`)
              } catch (err) {
                window.alert(`Couldn't add photos: ${err instanceof Error ? err.message : String(err)}`)
              } finally {
                setPhotoBusy('')
                refresh('trip_photos')
              }
            }}
          />
        </div>
      ) : (
        <p className="muted small">You can look through this trip, but not add to it.</p>
      )}

      <section className="section">
        <div className="section-head"><h3>{when === 'today' ? 'Planned for today' : 'Planned for this day'}</h3></div>
        <div className="tm-list">
          {planned.map((a) => (
            <div key={a.id} className={`tm-row ${a.status === 'COMPLETED' ? 'done' : ''}`}>
              <button
                className={`tm-tick ${a.status === 'COMPLETED' ? 'on' : ''}`}
                disabled={!canEdit}
                aria-label={a.status === 'COMPLETED' ? 'Mark as not done' : 'Mark as done'}
                onClick={async () => {
                  await updateRow('itinerary_activities', a.id, { status: a.status === 'COMPLETED' ? 'PLANNED' : 'COMPLETED' })
                  refresh('itinerary_activities')
                }}
              >
                ✓
              </button>
              <Link to={`${base}/itinerary`} className="tm-row-body">
                {a.start_time && <span className="tm-time">{time(a.start_time)}</span>}
                <span className="grow">
                  <strong className="tm-act-name">{a.name}</strong>
                  {a.status === 'SKIPPED' && <span className="chip chip-grey">Skipped</span>}
                  {(a.location || a.estimated_cost != null) && (
                    <span className="small muted">{[a.location, a.estimated_cost != null && `about ${money(a.estimated_cost, trip.currency)}`].filter(Boolean).join(' · ')}</span>
                  )}
                </span>
              </Link>
            </div>
          ))}
          {canEdit ? (
            <div className="menu-wrap">
              <button className="tm-add" onClick={() => setPlanMenu(!planMenu)}>
                {planned.length ? '+ Add to the plan' : 'Nothing planned yet. Add something'}
              </button>
              {planMenu && (
                <div className="menu tm-plan-menu" onMouseLeave={() => setPlanMenu(false)}>
                  <div className="small muted tm-plan-head">For {new Date(viewed + 'T00:00').toLocaleDateString(undefined, { weekday: 'long' })}. What is it?</div>
                  <Link to={`${base}/itinerary?new=1&date=${viewed}`}><span>🎟️</span><span><strong>Something to do</strong><br /><span className="small muted">A tour, a meal, a ride</span></span></Link>
                  <Link to={`${base}/places?new=1&date=${viewed}`}><span>📍</span><span><strong>A place to visit</strong><br /><span className="small muted">Kept in the trip's places</span></span></Link>
                  <Link to={`${base}/hotels?new=1&date=${viewed}`}><span>🏨</span><span><strong>A hotel stay</strong><br /><span className="small muted">Checking in on this day</span></span></Link>
                </div>
              )}
            </div>
          ) : (
            planned.length === 0 && <p className="muted small">Nothing was planned for this day.</p>
          )}
        </div>
      </section>

      <section className="section">
        <div className="section-head"><h3>{when === 'today' ? 'Added today' : when === 'future' ? 'Also on this day' : 'Added that day'}</h3></div>
        {items.length === 0 ? (
          <p className="muted small">{canEdit ? 'Nothing yet. Check in, or add an expense, a photo or a note.' : 'Nothing was added on this day.'}</p>
        ) : (
          <div className="tm-list">
            {items.map((it) => (
              <Link key={it.key} to={it.to} className="tm-row tm-added">
                <span className="tm-time">{it.time ? time(it.time) : ''}</span>
                <span className="tm-badge">{it.icon}</span>
                <span className="grow">
                  <strong className="ellipsis">{it.title}</strong>
                  {it.sub && <span className="small muted ellipsis">{it.sub}</span>}
                  {it.thumbs && (
                    <span className="tm-thumbs">
                      {it.thumbs.map((p) => <span key={p.id} className="tm-thumb" style={{ backgroundImage: urlFor(thumbs, p.relative_path) ? `url("${urlFor(thumbs, p.relative_path)}")` : undefined }} />)}
                    </span>
                  )}
                </span>
                {it.amount && <strong>{it.amount}</strong>}
              </Link>
            ))}
          </div>
        )}
      </section>

      <div className="card tm-money">
        <div>
          <span className="overline">{when === 'today' ? 'Spent today' : 'Spent that day'}</span>
          <strong>{money(spentDay, trip.currency)}</strong>
        </div>
        <div>
          {left == null ? (
            <><span className="overline">Spent on this trip</span><strong>{money(spentTrip, trip.currency)}</strong></>
          ) : left >= 0 ? (
            <><span className="overline">Left in budget</span><strong>{money(left, trip.currency)}</strong></>
          ) : (
            <><span className="overline">Over budget by</span><strong className="neg">{money(-left, trip.currency)}</strong></>
          )}
        </div>
        {unconverted > 0 && <p className="small muted tm-money-note">{plural(unconverted, 'expense')} {unconverted === 1 ? 'is' : 'are'} in a currency with no rate set, and not counted.</p>}
      </div>

      {today > trip.end_date && on && (
        <button className="tm-ended" onClick={() => setLeaving(true)}>
          This trip ended on {shortDay(trip.end_date)}. <strong>Leave Trip mode</strong>
        </button>
      )}

      {leaving && (
        <Modal title="Leave Trip mode?" onClose={() => setLeaving(false)}>
          <p>The full app comes back: all your trips, expenses, memories and settings. Everything added here is already in the trip.</p>
          <div className="form-actions">
            <button className="btn btn-ghost" onClick={() => setLeaving(false)}>Stay on this trip</button>
            <button className="btn btn-primary" onClick={leave}>Leave Trip mode</button>
          </div>
        </Modal>
      )}
      {checkIn && <CheckInDialog day={viewed} onClose={() => setCheckIn(false)} />}
    </div>
  )
}

const todayIsoOf = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`

type Where =
  | { state: 'finding' }
  | { state: 'found'; lat: number; lng: number; headline: string; region: string; address: string; suggestion: string }
  | { state: 'off' }
  | { state: 'failed' }

/** Where you are, found automatically: the browser's location, then OpenStreetMap's reverse geocoding. */
function useWhereAmI() {
  const [where, setWhere] = useState<Where>({ state: 'finding' })
  const [attempt, setAttempt] = useState(0)
  const waiters = useRef<((w: Where) => void)[]>([])
  useEffect(() => {
    let cancelled = false
    setWhere({ state: 'finding' })
    const done = (w: Where) => {
      if (cancelled) return
      setWhere(w)
      waiters.current.splice(0).forEach((f) => f(w))
    }
    if (!('geolocation' in navigator)) {
      done({ state: 'failed' })
      return
    }
    navigator.geolocation.getCurrentPosition(
      async (pos) => {
        const lat = pos.coords.latitude
        const lng = pos.coords.longitude
        let headline = ''
        let region = ''
        let address = ''
        let suggestion = ''
        try {
          const r = await fetch(`https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=18&addressdetails=1&lat=${lat}&lon=${lng}`, {
            headers: { 'Accept-Language': navigator.language },
          })
          const j = await r.json()
          const a = (j.address ?? {}) as Record<string, string>
          suggestion = j.name || a.amenity || a.tourism || a.shop || a.leisure || a.building || ''
          address = j.display_name ?? ''
          headline = suggestion || [a.road, a.suburb || a.neighbourhood].filter(Boolean).join(', ') || address.split(',')[0] || ''
          region = [a.city || a.town || a.village || a.county, a.state || a.country].filter(Boolean).join(', ')
        } catch {
          // The place still gets its position; only the name has to be typed.
        }
        done({ state: 'found', lat, lng, headline: headline || 'Your current location', region, address, suggestion })
      },
      (err) => done({ state: err.code === err.PERMISSION_DENIED ? 'off' : 'failed' }),
      { enableHighAccuracy: true, timeout: 12_000, maximumAge: 10 * 60_000 },
    )
    return () => {
      cancelled = true
    }
  }, [attempt])
  /** The position, waiting up to [ms] while it is still being found. */
  const settle = (ms: number) =>
    where.state !== 'finding'
      ? Promise.resolve(where)
      : new Promise<Where>((resolve) => {
        waiters.current.push(resolve)
        setTimeout(() => resolve({ state: 'failed' }), ms)
      })
  return { where, retry: () => setAttempt((a) => a + 1), settle }
}

function CheckInDialog({ day, onClose }: { day: string; onClose: () => void }) {
  const { trip } = useTripCtx()
  const refresh = useRefresh()
  const { where, retry, settle } = useWhereAmI()
  const [name, setName] = useState('')
  const [touched, setTouched] = useState(false)
  const [kind, setKind] = useState<'PLACE' | 'HOTEL' | 'RESTAURANT'>('PLACE')
  const [stay, setStay] = useState(1)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  useEffect(() => {
    if (!touched && where.state === 'found' && where.suggestion) setName(where.suggestion)
  }, [where, touched])
  const isToday = day === todayIso()
  const dayText = isToday ? `Today, ${shortDay(day)}` : new Date(day + 'T00:00').toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'short' })

  return (
    <Modal title="Check in" onClose={onClose}>
      <form
        className="form"
        onSubmit={async (e) => {
          e.preventDefault()
          const n = name.trim()
          if (!n) {
            setError('Give the place a name')
            return
          }
          setBusy(true)
          try {
            const w = await settle(6000)
            const found = w.state === 'found' ? w : null
            if (kind === 'HOTEL') {
              await saveTripRow('hotels', trip.id, null, {
                name: n, address: found?.address ?? '', check_in: day, check_out: addDays(day, stay), currency: trip.currency,
              }, { created_at: Date.now() })
              refresh('hotels')
            } else {
              await saveTripRow('places', trip.id, null, {
                name: n, address: found?.address ?? '', latitude: found?.lat ?? null, longitude: found?.lng ?? null,
                category: kind === 'RESTAURANT' ? 'RESTAURANT' : 'OTHER', visit_date: day,
              })
              refresh('places')
            }
            onClose()
          } catch (err) {
            setError(err instanceof Error ? err.message : String(err))
          } finally {
            setBusy(false)
          }
        }}
      >
        <p className="muted small">Adds where you are to {trip.name}.</p>
        <div className={`tm-where tm-where-${where.state}`}>
          {where.state === 'finding' && <><span className="spinner tm-spin" /> Finding where you are…</>}
          {where.state === 'found' && (
            <span>
              <strong>{where.headline}</strong>
              <span className="small muted">Found from your location{where.region && ` · ${where.region}`}</span>
            </span>
          )}
          {where.state === 'off' && (
            <span className="grow">
              <strong>Location is off for Travelogue</strong>
              <span className="small muted">Allow location for this site in your browser, then try again.</span>
            </span>
          )}
          {where.state === 'failed' && <strong className="grow">Couldn't find where you are</strong>}
          {(where.state === 'off' || where.state === 'failed') && <button type="button" className="btn btn-small" onClick={retry}>Try again</button>}
        </div>
        <label className="field">
          <span className="field-label">What is this place called?</span>
          <input value={name} maxLength={120} onChange={(e) => { setName(e.target.value); setTouched(true); setError('') }} />
        </label>
        <div className="field">
          <span className="field-label">It is a</span>
          <div className="filters">
            {(['PLACE', 'HOTEL', 'RESTAURANT'] as const).map((k) => (
              <button key={k} type="button" className={`filter ${kind === k ? 'on' : ''}`} onClick={() => setKind(k)}>
                {k === 'PLACE' ? 'Place' : k === 'HOTEL' ? 'Hotel' : 'Restaurant'}
              </button>
            ))}
          </div>
        </div>
        <div className="row gap wrap">
          <div className="tm-datebox">
            <span className="overline">{kind === 'HOTEL' ? 'Check-in' : 'Visited'}</span>
            <strong>{dayText}</strong>
          </div>
          {kind === 'HOTEL' && (
            <div className="tm-datebox">
              <span className="overline">Nights</span>
              <span className="row gap-s">
                <button type="button" className="icon-btn" disabled={stay <= 1} onClick={() => setStay(stay - 1)} aria-label="Fewer nights">−</button>
                <strong>{stay}</strong>
                <button type="button" className="icon-btn" disabled={stay >= 30} onClick={() => setStay(stay + 1)} aria-label="More nights">+</button>
              </span>
            </div>
          )}
        </div>
        {error && <div className="error-note">{error}</div>}
        <div className="form-actions">
          <button type="button" className="btn btn-ghost" onClick={onClose}>Cancel</button>
          <button className="btn btn-primary" disabled={busy}>{busy ? 'Checking in…' : 'Check in'}</button>
        </div>
      </form>
    </Modal>
  )
}
