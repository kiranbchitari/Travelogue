import { useMemo, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { Icon } from '../components/Icon'
import { InvitationsCard } from '../components/Invitations'
import { PhotoViewer } from '../components/PhotoViewer'
import { TripEditor } from '../components/TripEditor'
import { Avatar, Spinner } from '../components/ui'
import { useNewCounts, useUnreadCount } from '../lib/activity'
import { useMe, useUid } from '../lib/auth'
import { useAllRows, usePeople, useTrips } from '../lib/db'
import { dateRange, firstName, nights, shortDate, todayIso, tripDays } from '../lib/format'
import { useNextTimeOff } from '../lib/holidays'
import { urlFor, useSignedUrls } from '../lib/media'
import { useTripMode, useTripModeDeclined } from '../lib/prefs'
import { countdown, daysLabel, isOngoing, isPast, statusColor, whereOf } from '../lib/summary'
import type { DiaryEntry, Person, Photo, Place, Trip } from '../lib/types'
import { coverStyle } from './TripsPage'
import './home.css'

/**
 * The phone's Home tab (ui/home/HomeScreen.kt, HomeStory.kt): not a dashboard but one story, built from the
 * trip that matters today.
 */

type Kind = 'NOW' | 'NEXT' | 'LAST'
type Step = 'ADD_TODAYS_PHOTOS' | 'ADD_PLACE' | 'SEE_PLAN' | 'RELIVE' | 'ADD_PHOTOS' | 'OPEN'
interface Spotlight {
  trip: Trip
  kind: Kind
  dayNumber: number
  daysAway: number
  step: Step
}

const STEP_LABEL: Record<Step, string> = {
  ADD_TODAYS_PHOTOS: "Add today's photos",
  ADD_PLACE: 'Add a place you want to see',
  SEE_PLAN: 'See the plan',
  RELIVE: 'Relive this trip',
  ADD_PHOTOS: 'Add your photos',
  OPEN: 'Open trip',
}

function stepPath(s: Spotlight) {
  const base = `/trips/${s.trip.id}`
  switch (s.step) {
    case 'ADD_TODAYS_PHOTOS':
    case 'ADD_PHOTOS':
      return `${base}/gallery`
    case 'ADD_PLACE':
      return `${base}/places?new=1`
    case 'SEE_PLAN':
      return `${base}/itinerary`
    case 'RELIVE':
      return `${base}/story`
    default:
      return base
  }
}

/** Days since 1970-01-01 for a local ISO date, like LocalDate.toEpochDay(). */
const epochDay = (iso: string) => {
  const [y, m, d] = iso.split('-').map(Number)
  return Math.floor(Date.UTC(y!, m! - 1, d!) / 86_400_000)
}
const floorMod = (a: number, n: number) => ((a % n) + n) % n

export default function HomePage() {
  const me = useMe()
  const uid = useUid()
  const navigate = useNavigate()
  const trips = useTrips()
  const people = usePeople().data ?? []
  const photos = useAllRows<Photo>('trip_photos').data ?? []
  const places = useAllRows<Place>('places').data ?? []
  const diary = useAllRows<DiaryEntry>('diary_entries').data ?? []
  const newCounts = useNewCounts()
  const unread = useUnreadCount()
  const [modeTrip, setModeTrip] = useTripMode()
  const [declined, setDeclined] = useTripModeDeclined()
  const [creating, setCreating] = useState(false)
  const [viewing, setViewing] = useState<{ list: Photo[]; id: string } | null>(null)
  const nextOff = useNextTimeOff()
  const today = todayIso()
  const list = trips.data ?? []

  const canEdit = (tripId: string) => {
    const mine = people.find((p) => p.trip_id === tripId && p.user_id === uid)
    return mine ? mine.role !== 'viewer' : true
  }
  const membersOf = (tripId: string) => people.filter((p) => p.trip_id === tripId)

  const spotlight = useMemo<Spotlight | null>(() => {
    const live = list.filter((t) => !t.archived)
    const now = live.filter((t) => isOngoing(t, today)).sort((a, b) => b.start_date.localeCompare(a.start_date))[0]
    if (now) {
      return { trip: now, kind: 'NOW', dayNumber: nights(now.start_date, today) + 1, daysAway: 0, step: canEdit(now.id) ? 'ADD_TODAYS_PHOTOS' : 'OPEN' }
    }
    const next = live.filter((t) => t.start_date > today && !isPast(t, today)).sort((a, b) => a.start_date.localeCompare(b.start_date))[0]
    if (next) {
      const hasPlaces = places.some((p) => p.trip_id === next.id)
      return { trip: next, kind: 'NEXT', dayNumber: 0, daysAway: nights(today, next.start_date), step: canEdit(next.id) && !hasPlaces ? 'ADD_PLACE' : 'SEE_PLAN' }
    }
    const last = live.filter((t) => isPast(t, today)).sort((a, b) => b.end_date.localeCompare(a.end_date))[0]
    if (last) {
      const stories = photos.filter((p) => p.trip_id === last.id).length + diary.filter((d) => d.trip_id === last.id).length
      return { trip: last, kind: 'LAST', dayNumber: 0, daysAway: 0, step: stories > 0 ? 'RELIVE' : canEdit(last.id) ? 'ADD_PHOTOS' : 'OPEN' }
    }
    return null
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [list, places, photos, diary, people, today])

  const offer = useMemo(() => {
    return list
      .filter((t) => !t.archived && isOngoing(t, today) && !declined.includes(t.id) && t.id !== modeTrip)
      .sort((a, b) => b.start_date.localeCompare(a.start_date))[0]
  }, [list, declined, modeTrip, today])

  const memory = useMemo(() => pickMemory(list, photos, today), [list, photos, today])
  const tripById = new Map(list.map((t) => [t.id, t]))
  const strip = useMemo(() => {
    if (!memory) return []
    const live = new Set(list.filter((t) => !t.archived).map((t) => t.id))
    const others = photos.filter((p) => live.has(p.trip_id) && p.id !== memory.photo.id)
    if (others.length < 2) return []
    return [...others].sort((a, b) => b.created_at - a.created_at || b.taken_at.localeCompare(a.taken_at)).slice(0, 10)
  }, [memory, photos, list])

  const others = useMemo(() => {
    const live = list.filter((t) => !t.archived && t.id !== spotlight?.trip.id)
    const ahead = live.filter((t) => !isPast(t, today)).sort((a, b) => a.start_date.localeCompare(b.start_date))
    const past = live.filter((t) => isPast(t, today)).sort((a, b) => b.end_date.localeCompare(a.end_date))
    return [...ahead, ...past].slice(0, 8)
  }, [list, spotlight, today])

  const covers = useSignedUrls([spotlight?.trip.cover_path, ...others.map((t) => t.cover_path)]).data
  const photoUrls = useSignedUrls([memory?.photo.relative_path, ...strip.map((p) => p.relative_path)]).data

  const hour = new Date().getHours()
  const hello = hour >= 5 && hour < 12 ? 'Good morning' : hour >= 12 && hour < 17 ? 'Good afternoon' : 'Good evening'
  const first = firstName(me.name)
  const title = first && first.length <= 14 ? `${hello}, ${first}.` : `${hello}.`
  const weekday = new Date().toLocaleDateString(undefined, { weekday: 'long' })
  const showHint = !memory && spotlight && !['ADD_PHOTOS', 'ADD_TODAYS_PHOTOS', 'OPEN'].includes(spotlight.step)

  return (
    <div className="home">
      <header className="home-greeting">
        <div>
          <div className="overline">{weekday}</div>
          <h1 className="page-title">{title}</h1>
          <p className="home-line">{storyLine(spotlight, list.length > 0)}</p>
        </div>
        <Link to="/notifications" className="home-bell" aria-label={unread ? `Notifications, ${unread} new` : 'Notifications'}>
          <Icon name="bell" />
          {unread > 0 && <span className="badge">{unread > 99 ? '99+' : unread}</span>}
        </Link>
      </header>

      {trips.isLoading && <Spinner label="Loading your trips…" />}

      <InvitationsCard />

      {offer && (
        <div className="card home-mode">
          <div className="overline home-mode-label">Trip mode</div>
          <h3>{offer.start_date === today ? `${offer.name} starts today` : `Day ${nights(offer.start_date, today) + 1} of ${offer.name}`}</h3>
          <p className="muted">Switch the app to this trip only? One page for the day you're on, until you leave.</p>
          <div className="row gap-s">
            <button
              className="btn btn-primary"
              onClick={() => {
                setModeTrip(offer.id)
                navigate(`/trips/${offer.id}/today`)
              }}
            >
              Start Trip mode
            </button>
            <button className="btn btn-ghost" onClick={() => setDeclined([...declined, offer.id])}>Not now</button>
          </div>
        </div>
      )}

      {trips.isSuccess && list.length === 0 && (
        <section className="home-first">
          <div className="home-first-art" aria-hidden="true">🧭</div>
          <h2>Every journey starts with a name.</h2>
          <p className="muted">Tell us where you're going. Plans, photos and everything else can come later.</p>
          <button className="btn btn-primary" onClick={() => setCreating(true)}>Plan your first trip</button>
        </section>
      )}

      {list.length > 0 && (
        <>
          {spotlight && (
            <SpotlightCard
              s={spotlight}
              cover={urlFor(covers, spotlight.trip.cover_path)}
              members={membersOf(spotlight.trip.id)}
              fresh={newCounts.get(spotlight.trip.id) ?? 0}
            />
          )}

          {memory && (
            <section className="home-section">
              <div className="home-section-head">
                <h2>{memory.yearsAgo > 0 ? 'On this day' : 'A memory for today'}</h2>
                <Link to="/memories" className="link">All memories</Link>
              </div>
              <button
                className="home-memory"
                style={urlFor(photoUrls, memory.photo.relative_path) ? { backgroundImage: `url("${urlFor(photoUrls, memory.photo.relative_path)}")` } : undefined}
                onClick={() => setViewing({ list: [memory.photo, ...strip], id: memory.photo.id })}
              >
                <span className="home-memory-text">
                  <strong>{memory.photo.caption || tripById.get(memory.photo.trip_id)?.name}</strong>
                  <span>{memorySubtitle(memory, tripById.get(memory.photo.trip_id))}</span>
                </span>
              </button>
              {strip.length > 0 && (
                <div className="home-strip">
                  {strip.map((p) => (
                    <button
                      key={p.id}
                      className="home-strip-item"
                      aria-label={p.caption || 'Photo'}
                      style={urlFor(photoUrls, p.relative_path) ? { backgroundImage: `url("${urlFor(photoUrls, p.relative_path)}")` } : undefined}
                      onClick={() => setViewing({ list: [memory.photo, ...strip], id: p.id })}
                    />
                  ))}
                </div>
              )}
            </section>
          )}

          {showHint && spotlight && (
            <Link to={`/trips/${spotlight.trip.id}/gallery`} className="card home-hint">
              <span className="home-hint-icon">📷</span>
              <span>
                <strong>Your memories will live here</strong>
                <span className="muted small">Add a few photos to {spotlight.trip.name} and one will greet you each day.</span>
              </span>
            </Link>
          )}

          {others.length > 0 && (
            <section className="home-section">
              <div className="home-section-head">
                <h2>Your other journeys</h2>
                <Link to="/trips" className="link">All trips</Link>
              </div>
              <div className="home-journeys">
                {others.map((t) => {
                  const cover = urlFor(covers, t.cover_path)
                  const fresh = newCounts.get(t.id) ?? 0
                  return (
                    <Link key={t.id} to={`/trips/${t.id}`} className="home-journey" style={coverStyle(t, cover)}>
                      {fresh > 0 && <span className="home-tag home-tag-new">{fresh > 99 ? '99+' : fresh} NEW</span>}
                      <span className="home-journey-text">
                        <span className="home-journey-label">{journeyLabel(t, today)}</span>
                        <strong>{t.name}</strong>
                      </span>
                    </Link>
                  )
                })}
              </div>
            </section>
          )}

          <section className="home-section home-dream">
            <h2>Dreaming of the next one?</h2>
            <div className="home-dream-grid">
              <button className="card home-dream-card" onClick={() => setCreating(true)}>
                <span className="home-dream-icon"><Icon name="plus" /></span>
                <span>
                  <strong>Plan a new trip</strong>
                  <span className="muted small">Give it a name now, fill in the rest later.</span>
                </span>
              </button>
              <Link to="/holidays" className="card home-dream-card">
                <span className="home-dream-icon"><Icon name="calendar" /></span>
                <span>
                  <strong>Holiday planner</strong>
                  <span className="muted small">
                    {nextOff
                      ? `Next time off together: ${dateRange(nextOff.start, nextOff.end)} · ${daysLabel(nextOff.days)}`
                      : "Mark your days off and your partner's to find time to travel together"}
                  </span>
                </span>
              </Link>
            </div>
          </section>
        </>
      )}

      {creating && <TripEditor onClose={() => setCreating(false)} onSaved={(id) => navigate(`/trips/${id}`)} />}
      {viewing && <PhotoViewer photos={viewing.list} startId={viewing.id} onClose={() => setViewing(null)} />}
    </div>
  )
}

function storyLine(s: Spotlight | null, hasTrips: boolean) {
  if (!s) return hasTrips ? 'Where to next?' : 'Where shall we go first?'
  const where = whereOf(s.trip)
  const days = tripDays(s.trip.start_date, s.trip.end_date)
  if (s.kind === 'NOW') return days === 1 ? `You're in ${where} today.` : `You're in ${where}. Day ${s.dayNumber} of ${days}.`
  if (s.kind === 'NEXT') {
    if (s.daysAway === 1) return `${where} is tomorrow.`
    if (s.daysAway <= 7) return `Only ${s.daysAway} days until ${where}.`
    if (s.daysAway < 60) return `${s.daysAway} days until ${where}.`
    return `${where} is on the horizon.`
  }
  return `Remember ${where}?`
}

function journeyLabel(t: Trip, today: string) {
  if (isOngoing(t, today)) return 'Happening now'
  if (isPast(t, today)) return new Date(t.start_date + 'T00:00:00').toLocaleDateString(undefined, { month: 'long', year: 'numeric' })
  return countdown(t.start_date, today)
}

function SpotlightCard({ s, cover, members, fresh }: { s: Spotlight; cover?: string; members: Person[]; fresh: number }) {
  const t = s.trip
  const tag = s.kind === 'NOW' ? 'Happening now' : s.kind === 'LAST' ? 'Your last trip' : s.daysAway === 1 ? 'Tomorrow' : s.daysAway < 60 ? `In ${s.daysAway} days` : 'Coming up'
  const place = [t.destination, t.country].filter(Boolean).join(' · ')
  return (
    <div className="home-spot" style={coverStyle(t, cover, 'linear-gradient(to top, rgba(10,16,12,.85) 0%, rgba(10,16,12,.25) 55%, rgba(10,16,12,.05) 100%)')}>
      <Link to={`/trips/${t.id}`} className="home-spot-link" aria-label={`Open ${t.name}`} />
      <div className="home-spot-top">
        <span className="home-tag"><span className="home-dot" style={{ background: statusColor(t) }} />{tag}</span>
        {fresh > 0 && <span className="home-tag home-tag-new">{fresh > 99 ? '99+' : fresh} NEW</span>}
        <span className="grow" />
        {members.length > 1 && (
          <span className="avatar-stack">
            {members.slice(0, 5).map((p) => <Avatar key={p.user_id} name={p.full_name || p.email} src={p.avatar_url} size={30} />)}
          </span>
        )}
      </div>
      <div className="home-spot-bottom">
        {place && <div className="home-spot-over">{place.toUpperCase()}</div>}
        <h2 className="home-spot-name">{t.name}</h2>
        <div className="home-spot-meta">{dateRange(t.start_date, t.end_date)} · {daysLabel(tripDays(t.start_date, t.end_date))}</div>
        <Link to={stepPath(s)} className="btn home-spot-step">{STEP_LABEL[s.step]} →</Link>
      </div>
    </div>
  )
}

interface Memory {
  photo: Photo
  yearsAgo: number
}

/** HomeStory.memory: "On this day" first, else one photo a day in turn, favourites every other day. */
function pickMemory(trips: Trip[], photos: Photo[], today: string): Memory | null {
  const live = new Set(trips.filter((t) => !t.archived).map((t) => t.id))
  const mine = photos.filter((p) => live.has(p.trip_id))
  if (mine.length === 0) return null
  const past = mine.filter((p) => p.taken_at.slice(0, 10) <= today)
  const pool = past.length ? past : mine
  const year = Number(today.slice(0, 4))
  const md = today.slice(5, 10)
  const onThisDay = pool
    .filter((p) => p.taken_at.slice(5, 10) === md && Number(p.taken_at.slice(0, 4)) < year)
    .sort((a, b) => Number(b.is_favourite) - Number(a.is_favourite) || a.id.localeCompare(b.id))[0]
  if (onThisDay) return { photo: onThisDay, yearsAgo: year - Number(onThisDay.taken_at.slice(0, 4)) }
  const sorted = [...pool].sort((a, b) => a.id.localeCompare(b.id))
  const favs = sorted.filter((p) => p.is_favourite)
  const day = epochDay(today)
  const from = favs.length && day % 2 === 0 ? favs : sorted
  return { photo: from[floorMod(day, from.length)]!, yearsAgo: 0 }
}

function memorySubtitle(m: Memory, trip: Trip | undefined) {
  const name = trip?.name ?? ''
  if (m.yearsAgo === 1) return `A year ago today · ${name}`
  if (m.yearsAgo > 1) return `${m.yearsAgo} years ago today · ${name}`
  const date = shortDate(m.photo.taken_at.slice(0, 10))
  return m.photo.caption ? `${name} · ${date}` : date
}
