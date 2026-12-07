import { useMemo, useState, type CSSProperties } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { Icon } from '../components/Icon'
import { TripEditor } from '../components/TripEditor'
import { Avatar, Empty, ErrorNote, Spinner } from '../components/ui'
import { useNewCounts } from '../lib/activity'
import { useAllRows, usePeople, useTrips } from '../lib/db'
import { dateRange, money, todayIso, tripDays } from '../lib/format'
import { urlFor, useSignedUrls } from '../lib/media'
import { compactMoney, daysLabel, isOngoing, isPast, moneyByTrip, phaseLabel, statusColor, type TripMoney } from '../lib/summary'
import type { CurrencyRate, Expense, Person, Trip } from '../lib/types'
import './home.css'

/** A trip's cover photo with its framing, or the phone's warm generated art when it has none. */
export function coverStyle(trip: Trip, cover: string | undefined, scrim = 'linear-gradient(to top, rgba(10,16,12,.82) 0%, rgba(10,16,12,.2) 60%, rgba(10,16,12,.08) 100%)'): CSSProperties {
  if (cover) {
    return {
      backgroundImage: `${scrim}, url("${cover}")`,
      backgroundSize: 'cover',
      backgroundPosition: `center, ${trip.cover_focus_x * 100}% ${trip.cover_focus_y * 100}%`,
    }
  }
  const hues = [[24, 150], [200, 140], [340, 40], [160, 30], [260, 190]]
  const h = hues[[...trip.id].reduce((s, c) => s + c.charCodeAt(0), 0) % hues.length]!
  return {
    backgroundImage: `${scrim}, linear-gradient(135deg, hsl(${h[0]} 55% 62%), hsl(${h[1]} 35% 45%))`,
    backgroundSize: 'cover',
  }
}

type Filter = 'ALL' | 'PLANNING' | 'UPCOMING' | 'ONGOING' | 'COMPLETED' | 'ARCHIVED'
const FILTERS: [Filter, string][] = [
  ['ALL', 'All'], ['PLANNING', 'Planning'], ['UPCOMING', 'Upcoming'], ['ONGOING', 'Ongoing'], ['COMPLETED', 'Completed'], ['ARCHIVED', 'Archived'],
]

function matches(t: Trip, f: Filter, today: string) {
  const dateOngoing = t.start_date <= today && today <= t.end_date
  switch (f) {
    case 'ALL': return !t.archived
    case 'ARCHIVED': return t.archived
    case 'COMPLETED': return !t.archived && isPast(t, today)
    case 'ONGOING': return !t.archived && !isPast(t, today) && (t.status === 'ONGOING' || dateOngoing)
    case 'UPCOMING': return !t.archived && !isPast(t, today) && t.status === 'UPCOMING' && !dateOngoing
    case 'PLANNING': return !t.archived && t.status === 'PLANNING' && !isPast(t, today)
  }
}

/** The phone's Trips tab (ui/trips/TripsScreen.kt). */
export default function TripsPage() {
  const trips = useTrips()
  const people = usePeople().data ?? []
  const expenses = useAllRows<Expense>('expenses').data ?? []
  const rates = useAllRows<CurrencyRate>('currency_rates').data ?? []
  const newCounts = useNewCounts()
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  const [query, setQuery] = useState('')
  const [filter, setFilter] = useState<Filter>('ALL')
  const today = todayIso()
  const list = trips.data ?? []
  const totals = useMemo(() => moneyByTrip(list, expenses, rates), [list, expenses, rates])

  const shown = useMemo(() => {
    const q = query.trim().toLowerCase()
    const hits = list.filter(
      (t) => matches(t, filter, today) && (!q || [t.name, t.destination, t.country, t.description].some((s) => s.toLowerCase().includes(q))),
    )
    const ahead = hits.filter((t) => !isPast(t, today)).sort((a, b) => a.start_date.localeCompare(b.start_date))
    const past = hits.filter((t) => isPast(t, today)).sort((a, b) => b.end_date.localeCompare(a.end_date))
    return [...ahead, ...past]
  }, [list, filter, query, today])
  const covers = useSignedUrls(shown.map((t) => t.cover_path)).data

  const creating = params.get('new') === '1'
  const start = params.get('start')
  const end = params.get('end')
  const closeEditor = () => {
    params.delete('new')
    params.delete('start')
    params.delete('end')
    setParams(params, { replace: true })
  }

  return (
    <div className="trips">
      <header className="trips-head">
        <div>
          <div className="overline">{list.length === 1 ? '1 journey' : `${list.length} journeys`}</div>
          <h1 className="page-title">My Trips</h1>
        </div>
        <button className="btn btn-primary" onClick={() => setParams({ new: '1' })}>
          <Icon name="plus" size={18} /> New trip
        </button>
      </header>

      {trips.isLoading && <Spinner label="Loading trips…" />}
      <ErrorNote error={trips.error} />

      {trips.isSuccess && list.length === 0 ? (
        <Empty icon="🧳" title="No trips yet">
          Create your first trip, or sign in on your phone with the same Google account to bring your trips over.
          <div><button className="btn btn-primary" onClick={() => setParams({ new: '1' })}>Create a trip</button></div>
        </Empty>
      ) : (
        trips.isSuccess && (
          <>
            <div className="trips-search">
              <Icon name="search" size={18} />
              <input
                type="search"
                placeholder="Search trips, places, countries"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                aria-label="Search trips"
              />
              {query && <button className="icon-btn small" aria-label="Clear search" onClick={() => setQuery('')}>✕</button>}
            </div>
            <div className="filters">
              {FILTERS.map(([f, label]) => (
                <button key={f} className={`filter ${filter === f ? 'on' : ''}`} onClick={() => setFilter(f)}>{label}</button>
              ))}
            </div>

            {shown.length === 0 ? (
              query.trim() ? (
                <Empty icon="🔎" title={`Nothing matches “${query.trim()}”`}>Try a different name, destination or country.</Empty>
              ) : (
                <Empty icon="🗂️" title={`No ${FILTERS.find(([f]) => f === filter)![1].toLowerCase()} trips`}>Trips with this status will appear here.</Empty>
              )
            ) : (
              <div className="trips-grid">
                {shown.map((t) => (
                  <TripHeroCard
                    key={t.id}
                    trip={t}
                    cover={urlFor(covers, t.cover_path)}
                    members={people.filter((p) => p.trip_id === t.id)}
                    money={totals.get(t.id)}
                    fresh={newCounts.get(t.id) ?? 0}
                  />
                ))}
              </div>
            )}
          </>
        )
      )}

      {creating && (
        <TripEditor
          initialDates={start ? { start, end: end ?? start } : undefined}
          onClose={closeEditor}
          onSaved={(id) => navigate(`/trips/${id}`, { replace: true })}
        />
      )}
    </div>
  )
}

function TripHeroCard({ trip, cover, members, money: m, fresh }: { trip: Trip; cover?: string; members: Person[]; money?: TripMoney; fresh: number }) {
  const place = [trip.destination, trip.country].filter(Boolean).join(' · ')
  const total = m?.total ?? 0
  const used = trip.budget > 0 ? total / trip.budget : 0
  const live = isOngoing(trip)
  return (
    <Link to={`/trips/${trip.id}`} className="trips-card" style={coverStyle(trip, cover)}>
      <div className="trips-card-top">
        <span className="home-tag"><span className="home-dot" style={{ background: statusColor(trip) }} />{phaseLabel(trip)}</span>
        {trip.archived && <span className="home-tag">ARCHIVED</span>}
        {fresh > 0 && <span className="home-tag home-tag-new">{fresh > 99 ? '99+' : fresh} NEW</span>}
        <span className="grow" />
        {members.length > 1 && (
          <span className="avatar-stack">
            {members.slice(0, 4).map((p) => <Avatar key={p.user_id} name={p.full_name || p.email} src={p.avatar_url} size={28} />)}
          </span>
        )}
      </div>
      <div className="trips-card-bottom">
        {place && <div className="home-spot-over">{place.toUpperCase()}</div>}
        <h3 className="trips-card-name">{trip.name}</h3>
        <div className="row between trips-card-meta">
          <span>{dateRange(trip.start_date, trip.end_date)} · {daysLabel(tripDays(trip.start_date, trip.end_date))}</span>
          {total > 0 && <strong title={money(total, trip.currency)}>{compactMoney(total, trip.currency)}</strong>}
        </div>
        {trip.budget > 0 && (
          <div className="trips-budget">
            <div className="trips-budget-bar">
              <span style={{ width: `${Math.min(100, used * 100)}%` }} className={used > 1 ? 'over' : live ? 'live' : ''} />
            </div>
            <span className="small">of {compactMoney(trip.budget, trip.currency)} budget</span>
          </div>
        )}
      </div>
    </Link>
  )
}
