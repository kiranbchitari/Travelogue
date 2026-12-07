import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { Avatar, Stars } from '../../components/ui'
import { activityPath, describeActivity, useActivity, useActivitySeen } from '../../lib/activity'
import { useUid } from '../../lib/auth'
import { useTripRows } from '../../lib/db'
import { Converter, tripTotal } from '../../lib/finance'
import { argb, dateRange, money, nights, todayIso, tripDays } from '../../lib/format'
import { useTripMode } from '../../lib/prefs'
import { ago, daysLabel, nightsLabel, phaseLabel, plural } from '../../lib/summary'
import { useTripCtx } from '../../lib/trip'
import {
  CATEGORY_EMOJI, MOOD, TRAVEL_TYPE, type CurrencyRate, type DiaryEntry, type Expense, type Hotel, type Photo, type Place,
} from '../../lib/types'
import '../trip.css'

/** When each trip's activity counted as seen before this visit opened it (set by TripPage). */
export const seenBeforeVisit = new Map<string, number>()

const ROLE_LABEL = { owner: 'Owner', editor: 'Can edit', viewer: 'Can view' } as const

/** The phone's Overview tab (ui/trips/detail/TripOverviewTab.kt), in its order. */
export default function OverviewTab() {
  const { trip, canEdit, people, travellers } = useTripCtx()
  const uid = useUid()
  const base = `/trips/${trip.id}`
  const expenses = useTripRows<Expense>('expenses', trip.id).data ?? []
  const rates = useTripRows<CurrencyRate>('currency_rates', trip.id).data ?? []
  const hotels = useTripRows<Hotel>('hotels', trip.id).data ?? []
  const places = useTripRows<Place>('places', trip.id).data ?? []
  const diary = useTripRows<DiaryEntry>('diary_entries', trip.id).data ?? []
  const photos = useTripRows<Photo>('trip_photos', trip.id).data ?? []
  const { total, missing } = tripTotal(expenses, new Converter(trip.currency, rates))
  const over = todayIso() > trip.end_date
  const shared = people.length > 1
  const days = tripDays(trip.start_date, trip.end_date)

  const modeCard = <TripModeCard />
  const sortedExpenses = [...expenses].sort((a, b) => b.date.localeCompare(a.date) || (b.time ?? '').localeCompare(a.time ?? '') || b.created_at - a.created_at)
  const sortedDiary = [...diary].sort((a, b) => b.date_time.localeCompare(a.date_time))
  const sortedHotels = [...hotels].sort((a, b) => a.check_in.localeCompare(b.check_in))
  const shownTravellers = travellers.length
  const extra = Math.max(0, trip.traveller_count - shownTravellers)

  return (
    <div className="ov">
      <div className="ov-main">
        {!over && modeCard}

        <Link to={`${base}/money`} className="card ov-budget">
          {trip.budget > 0 && <OvRing value={total / trip.budget} />}
          <div className="grow">
            <div className="overline">Total spent</div>
            <div className="ov-total">{money(total, trip.currency)}</div>
            <div className="small muted">
              {trip.budget <= 0
                ? `No budget set · ${plural(expenses.length, 'expense')}`
                : trip.budget - total >= 0
                  ? `${money(trip.budget - total, trip.currency)} left of ${money(trip.budget, trip.currency)}`
                  : <span className="neg">{money(total - trip.budget, trip.currency)} over budget</span>}
            </div>
            {missing.size > 0 && <div className="small ov-warn">Add a rate for {[...missing.keys()].join(', ')} to include it</div>}
          </div>
          <span className="ov-chevron">›</span>
        </Link>

        <div className="ov-tiles">
          <div className="ov-tile">
            <span className="overline">Duration</span>
            <strong>{daysLabel(days)}</strong>
            <span className="small muted">{phaseLabel(trip)}</span>
          </div>
          <Link to={`${base}/places`} className="ov-tile">
            <span className="overline">Places</span>
            <strong>{places.length}</strong>
            <span className="small muted">{places.filter((p) => p.visit_date && p.visit_date <= todayIso()).length} visited</span>
          </Link>
          <Link to={`${base}/gallery`} className="ov-tile">
            <span className="overline">Photos</span>
            <strong>{photos.length}</strong>
            <span className="small muted">{photos.filter((p) => p.is_favourite).length} favourites</span>
          </Link>
        </div>

        <div className="ov-links">
          <Link to={`${base}/money`} className="ov-link"><span className="ov-link-icon">💰</span><span><strong>Finances</strong><span className="small muted">Budget & splits</span></span></Link>
          <Link to={`${base}/story`} className="ov-link"><span className="ov-link-icon">📖</span><span><strong>Trip story</strong><span className="small muted">Timeline</span></span></Link>
          <Link to={`${base}/gallery`} className="ov-link"><span className="ov-link-icon">🖼️</span><span><strong>Gallery</strong><span className="small muted">All photos</span></span></Link>
        </div>

        {over && modeCard}

        {shared && <RecentActivity />}

        <section className="section">
          <div className="section-head">
            <div>
              <h3>From the diary</h3>
              {diary.length > 0 && <div className="small muted">{plural(diary.length, 'entry', 'entries')}</div>}
            </div>
            {diary.length > 0 && <Link className="link" to={`${base}/diary`}>Read all</Link>}
          </div>
          {sortedDiary.length === 0 ? (
            canEdit ? <EmptyLink to={`${base}/diary?new=1`} icon="📔" title="Write the first entry" sub="Moments you want to remember" /> : <p className="muted small">No diary entries yet.</p>
          ) : (
            <div className="stack-s">
              {sortedDiary.slice(0, 3).map((e) => (
                <Link key={e.id} to={`${base}/diary`} className="card ov-diary">
                  <div className="overline">
                    {new Date(e.date_time).toLocaleString(undefined, { weekday: 'short', day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })}
                    {e.mood && ` · ${MOOD[e.mood]?.split(' ')[0] ?? ''}`}
                  </div>
                  <strong className="serif ov-diary-title">{e.title}</strong>
                  {e.body && <p className="small ov-clamp3">{e.body}</p>}
                  {e.location && <span className="small muted">📍 {e.location}</span>}
                </Link>
              ))}
            </div>
          )}
        </section>

        <section className="section">
          <div className="section-head">
            <div>
              <h3>Recent expenses</h3>
              {expenses.length > 0 && <div className="small muted">{expenses.length} in total</div>}
            </div>
            {expenses.length > 0 && <Link className="link" to={`${base}/expenses`}>All expenses</Link>}
          </div>
          {sortedExpenses.length === 0 ? (
            canEdit ? <EmptyLink to={`${base}/expenses?new=1`} icon="💸" title="Record an expense" sub="Track spending and who paid" /> : <p className="muted small">No expenses yet.</p>
          ) : (
            <div className="ov-list">
              {sortedExpenses.slice(0, 5).map((e) => (
                <Link key={e.id} to={canEdit ? `${base}/expenses?edit=${e.id}` : `${base}/expenses`} className="ov-row">
                  <span className="cat-dot" style={{ background: argb(e.category_color) }}>{CATEGORY_EMOJI[e.category_icon ?? 'other'] ?? '•'}</span>
                  <span className="grow">
                    <strong className="ellipsis">{e.title}</strong>
                    <span className="small muted">{[e.category_name, new Date(e.date + 'T00:00').toLocaleDateString(undefined, { day: 'numeric', month: 'short' })].filter(Boolean).join(' · ')}</span>
                  </span>
                  <strong>{money(e.amount, e.currency)}</strong>
                </Link>
              ))}
            </div>
          )}
        </section>
      </div>

      <aside className="ov-side">
        {trip.description.trim() && (
          <section className="section">
            <div className="section-head"><h3>About this trip</h3></div>
            <p className="pre">{trip.description}</p>
          </section>
        )}

        <section className="section">
          <div className="section-head">
            <div>
              <h3>Travelling together</h3>
              <div className="small muted">{TRAVEL_TYPE[trip.travel_type] ?? trip.travel_type} · {plural(Math.max(trip.traveller_count, shownTravellers), 'traveller')}</div>
            </div>
            {shared && <Link className="link" to={`${base}/people`}>Manage</Link>}
          </div>
          {shared && (
            <div className="card ov-members">
              {people.map((p) => {
                const me = p.user_id === uid
                const name = me ? 'You' : p.full_name || p.email.split('@')[0] || 'Someone'
                return (
                  <div key={p.user_id} className="ov-member">
                    <Avatar name={p.full_name || p.email} src={p.avatar_url} size={34} />
                    <span className="grow">
                      <strong className="ellipsis">{name}</strong>
                      <span className="small muted">{ROLE_LABEL[p.role] ?? p.role}</span>
                    </span>
                    {!me && p.phone && <a className="btn btn-small btn-ghost" href={`tel:${p.phone.replace(/[^0-9+]/g, '')}`} title={`Call ${name}`}>📞 {p.phone}</a>}
                  </div>
                )
              })}
            </div>
          )}
          {shownTravellers + extra > 0 ? (
            <div className="ov-travellers">
              {travellers.map((t) => (
                <span key={t.id} className="ov-traveller"><Avatar name={t.name} size={40} /><span className="small">{t.name}</span></span>
              ))}
              {extra > 0 && <span className="ov-traveller"><span className="avatar avatar-letters ov-more">+{extra}</span><span className="small muted">more</span></span>}
            </div>
          ) : (
            <p className="muted small">{canEdit ? "Add travellers' names when editing the trip to split expenses." : 'No travellers added yet.'}</p>
          )}
        </section>

        <section className="section">
          <div className="section-head">
            <h3>Where we stayed</h3>
            {hotels.length > 0 && <Link className="link" to={`${base}/hotels`}>All stays</Link>}
          </div>
          {sortedHotels.length === 0 ? (
            canEdit ? <EmptyLink to={`${base}/hotels?new=1`} icon="🏨" title="Add a stay" sub="Hotels, homestays and reviews" /> : <p className="muted small">No stays yet.</p>
          ) : (
            <div className="ov-list">
              {sortedHotels.map((h) => (
                <Link key={h.id} to={`${base}/hotels`} className="ov-row">
                  <span className="ov-row-icon">🏨</span>
                  <span className="grow">
                    <strong className="ellipsis">{h.name}</strong>
                    <span className="small muted">{dateRange(h.check_in, h.check_out)} · {nightsLabel(nights(h.check_in, h.check_out))}</span>
                  </span>
                  {(h.review?.overallRating ?? 0) > 0 && <Stars value={h.review.overallRating ?? 0} size={13} />}
                </Link>
              ))}
            </div>
          )}
        </section>

        {trip.notes.trim() && (
          <section className="section">
            <div className="section-head"><h3>Notes</h3></div>
            <div className="ov-notes pre">{trip.notes}</div>
          </section>
        )}
      </aside>
    </div>
  )
}

function EmptyLink({ to, icon, title, sub }: { to: string; icon: string; title: string; sub: string }) {
  return (
    <Link to={to} className="ov-empty">
      <span className="ov-row-icon">{icon}</span>
      <span className="grow"><strong>{title}</strong><span className="small muted">{sub}</span></span>
      <span className="ov-chevron">+</span>
    </Link>
  )
}

/** The budget ring: share of the budget spent, red once it's over. */
function OvRing({ value }: { value: number }) {
  const r = 30
  const c = 2 * Math.PI * r
  const shown = Math.min(1, Math.max(0, value))
  const pct = Math.round(value * 100)
  const bad = value > 1
  return (
    <div className="ov-ring" aria-label={`${pct}% of budget`}>
      <svg width="76" height="76" viewBox="0 0 76 76">
        <circle cx="38" cy="38" r={r} fill="none" stroke="var(--chip)" strokeWidth="8" />
        <circle
          cx="38" cy="38" r={r} fill="none" stroke={bad ? 'var(--danger)' : 'var(--accent)'} strokeWidth="8" strokeLinecap="round"
          strokeDasharray={`${c * shown} ${c}`} transform="rotate(-90 38 38)"
        />
      </svg>
      <span className="ov-ring-text">
        <strong className={bad ? 'neg' : ''}>{pct}%</strong>
        <span>of budget</span>
      </span>
    </div>
  )
}

function TripModeCard() {
  const { trip } = useTripCtx()
  const [modeTrip, setModeTrip] = useTripMode()
  const navigate = useNavigate()
  const on = modeTrip === trip.id
  return (
    <div className="card ov-mode">
      <span className="ov-mode-icon">🧭</span>
      <div className="grow">
        <strong>{on ? 'This trip only is on' : 'Show only this trip'}</strong>
        <div className="small muted">One page for the day you're on. The rest of the app hides until you leave.</div>
      </div>
      {on ? (
        <div className="row gap-s">
          <Link className="btn btn-small" to={`/trips/${trip.id}/today`}>Open</Link>
          <button className="btn btn-small btn-ghost" onClick={() => setModeTrip(null)}>Leave</button>
        </div>
      ) : (
        <button className="btn btn-small btn-primary" onClick={() => { setModeTrip(trip.id); navigate(`/trips/${trip.id}/today`) }}>Start</button>
      )}
    </div>
  )
}

function RecentActivity() {
  const { trip } = useTripCtx()
  const all = (useActivity().data ?? []).filter((e) => e.tripId === trip.id)
  const { seenAt, markRead } = useActivitySeen()
  const [readHere, setReadHere] = useState<Set<string>>(new Set())
  const [showAll, setShowAll] = useState(false)
  if (all.length === 0) return null
  const since = seenBeforeVisit.get(trip.id) ?? seenAt(trip.id)
  const isNew = (key: string, at: number) => at > since && !readHere.has(key)
  const newCount = all.filter((e) => isNew(e.key, e.at)).length
  const shown = all.slice(0, showAll ? 50 : 4)
  return (
    <section className="section">
      <div className="section-head">
        <div>
          <h3>Recent activity</h3>
          {newCount > 0 && <div className="small muted">{newCount} new since you last looked</div>}
        </div>
        {all.length > 4 && <button className="link" onClick={() => setShowAll(!showAll)}>{showAll ? 'Show less' : 'Show all'}</button>}
      </div>
      <div className="ov-list">
        {shown.map((e) => (
          <Link
            key={e.key}
            to={activityPath(e)}
            className="ov-row"
            onClick={() => {
              markRead(e.key)
              setReadHere((s) => new Set(s).add(e.key))
            }}
          >
            <Avatar name={e.name} src={e.avatar} size={30} />
            <span className="grow">
              <span className="ellipsis">{describeActivity(e)}</span>
              <span className="small muted">{ago(e.at)}</span>
            </span>
            {isNew(e.key, e.at) && <span className="ov-new-dot" aria-label="New" />}
          </Link>
        ))}
      </div>
    </section>
  )
}
