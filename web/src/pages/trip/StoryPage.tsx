import { useState, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { PhotoViewer } from '../../components/PhotoViewer'
import RouteMap from '../../components/RouteMap'
import { Empty, Spinner, Stars } from '../../components/ui'
import { useTripRows } from '../../lib/db'
import { Converter } from '../../lib/finance'
import { argb, dateRange, money, nights, time, todayIso, tripDays } from '../../lib/format'
import { urlFor, useSignedUrls } from '../../lib/media'
import { buildStops, routeSummary, useRoadLegs } from '../../lib/route'
import { plural } from '../../lib/summary'
import { useTripCtx } from '../../lib/trip'
import {
  BOOKING_TYPE, CATEGORY_EMOJI, PLACE_CATEGORY, type Activity, type Booking, type CurrencyRate, type DiaryEntry, type DiaryTag,
  type Expense, type Hotel, type ItineraryDay, type Photo, type Place,
} from '../../lib/types'
import { DiaryEntryCard, PhotoCollage } from '../MemoriesPage'
import '../memories.css'
import { galleryOrder, storyDayHeader } from './GalleryPage'

/**
 * The trip told day by day (ui/memories/TripTimelineScreen.kt): diary entries, places visited, hotel
 * check-ins and check-outs, the plans that were done, journeys taken, loose photos and each day's
 * spending, woven onto one rail.
 */

type Event =
  | { kind: 'diary'; date: string; t: string; entry: DiaryEntry }
  | { kind: 'place'; date: string; t: string; place: Place }
  | { kind: 'checkin'; date: string; t: string; hotel: Hotel }
  | { kind: 'checkout'; date: string; t: string; hotel: Hotel }
  | { kind: 'activity'; date: string; t: string; act: Activity }
  | { kind: 'booking'; date: string | null; t: string; booking: Booking }
  | { kind: 'photos'; date: string; t: string; photos: Photo[] }
  | { kind: 'expenses'; date: string; t: string; items: Expense[] }

const ICON: Record<Event['kind'], [string, string]> = {
  diary: ['📔', '#7a4e6b'],
  place: ['📍', '#c5603c'],
  checkin: ['🏨', '#2f5d62'],
  checkout: ['🧳', '#52687d'],
  activity: ['✓', '#7d8f5e'],
  booking: ['🎫', '#4e8a86'],
  photos: ['📷', '#c99a2e'],
  expenses: ['💸', '#8c6a4f'],
}

const hm = (iso: string | null | undefined) => (iso && iso.length >= 16 ? iso.slice(11, 16) : '')

export default function StoryPage() {
  const { trip, canEdit } = useTripCtx()
  const today = todayIso()
  const diaryQ = useTripRows<DiaryEntry>('diary_entries', trip.id)
  const tags = useTripRows<DiaryTag>('diary_entry_tags', trip.id).data ?? []
  const places = useTripRows<Place>('places', trip.id).data ?? []
  const hotels = useTripRows<Hotel>('hotels', trip.id).data ?? []
  const days = useTripRows<ItineraryDay>('itinerary_days', trip.id).data ?? []
  const acts = useTripRows<Activity>('itinerary_activities', trip.id).data ?? []
  const bookings = useTripRows<Booking>('bookings', trip.id).data ?? []
  const expenses = useTripRows<Expense>('expenses', trip.id).data ?? []
  const rates = useTripRows<CurrencyRate>('currency_rates', trip.id).data ?? []
  const photosQ = useTripRows<Photo>('trip_photos', trip.id)
  const photos = [...(photosQ.data ?? [])].sort(galleryOrder)
  const diary = diaryQ.data ?? []
  const [viewing, setViewing] = useState<string | null>(null)
  const urls = useSignedUrls([trip.cover_path, ...acts.map((a) => a.photo_path)]).data
  const stops = buildStops(places, photos, today)
  const legs = useRoadLegs(stops)

  const ownPhotos = (type: Photo['owner_type'], id: string) => photos.filter((p) => p.owner_type === type && p.owner_id === id)
  const visited = places.filter((p) => p.visit_date && p.visit_date <= today)

  // ---- Weave the events ----
  const events: Event[] = []
  for (const e of diary) events.push({ kind: 'diary', date: e.date_time.slice(0, 10), t: hm(e.date_time), entry: e })
  for (const p of visited) events.push({ kind: 'place', date: p.visit_date!, t: '12:00', place: p })
  for (const h of hotels) {
    if (h.check_in <= today) events.push({ kind: 'checkin', date: h.check_in, t: '14:00', hotel: h })
    if (h.check_out > h.check_in && h.check_out <= today) events.push({ kind: 'checkout', date: h.check_out, t: '11:00', hotel: h })
  }
  const dayDate = new Map(days.map((d) => [d.id, d.date]))
  for (const a of acts) {
    const date = dayDate.get(a.day_id)
    if (a.status === 'COMPLETED' && date) events.push({ kind: 'activity', date, t: a.start_time?.slice(0, 5) || '12:30', act: a })
  }
  for (const b of bookings) {
    if (b.departure) {
      if (b.departure.slice(0, 10) <= today) events.push({ kind: 'booking', date: b.departure.slice(0, 10), t: hm(b.departure) || '08:00', booking: b })
    } else if (trip.start_date <= today) events.push({ kind: 'booking', date: null, t: '08:00', booking: b })
  }
  const loose = new Map<string, Photo[]>()
  for (const p of photos) {
    if (p.owner_type !== 'GENERAL' && p.owner_type !== 'ACTIVITY') continue
    const d = p.taken_at.slice(0, 10)
    loose.set(d, [...(loose.get(d) ?? []), p])
  }
  for (const [date, list] of loose) events.push({ kind: 'photos', date, t: hm(list[0]!.taken_at), photos: list })
  const spent = new Map<string, Expense[]>()
  for (const e of expenses) spent.set(e.date, [...(spent.get(e.date) ?? []), e])
  for (const [date, items] of spent) events.push({ kind: 'expenses', date, t: '99:99', items })

  const byDay = new Map<string, Event[]>()
  for (const e of events) {
    const k = e.date ?? ''
    byDay.set(k, [...(byDay.get(k) ?? []), e])
  }
  const dayKeys = [...byDay.keys()].filter(Boolean).sort()
  if (byDay.has('')) dayKeys.push('')
  for (const list of byDay.values()) list.sort((a, b) => a.t.localeCompare(b.t))

  const conv = new Converter(trip.currency, rates)
  const open = (p: Photo) => setViewing(p.id)
  const cover = urlFor(urls, trip.cover_path)
  const loading = diaryQ.isLoading || photosQ.isLoading
  let mirror = 0

  return (
    <div className="story-page">
      <div className="story-hero" style={cover ? { backgroundImage: `linear-gradient(to top, rgba(15,22,18,.85), rgba(15,22,18,.1)), url("${cover}")`, backgroundPosition: `${trip.cover_focus_x * 100}% ${trip.cover_focus_y * 100}%` } : undefined}>
        <div className="story-hero-top">
          <span className="grow" />
          <Link to={`/trips/${trip.id}/gallery`} className="btn btn-small">🖼️ Gallery</Link>
        </div>
        <div className="overline">A trip story</div>
        <h1>{trip.name}</h1>
        <div className="story-hero-meta">{[trip.destination, dateRange(trip.start_date, trip.end_date)].filter(Boolean).join('  ·  ')}</div>
        <div className="story-stats">
          <span><strong>{tripDays(trip.start_date, trip.end_date)}</strong> {tripDays(trip.start_date, trip.end_date) === 1 ? 'day' : 'days'}</span>
          <span><strong>{photos.length}</strong> photos</span>
          <span><strong>{diary.length}</strong> stories</span>
          <span><strong>{visited.length}</strong> places</span>
        </div>
      </div>

      {stops.length > 0 && (
        <Link to={`/trips/${trip.id}/route`} className="story-route">
          <RouteMap stops={stops} legs={legs} interactive={false} className="story-route-map" />
          <span className="story-route-pill">🗺️ {routeSummary(stops, legs)}</span>
          <span className="story-route-open" aria-hidden="true">⤢</span>
        </Link>
      )}

      {loading && <Spinner />}
      {!loading && events.length === 0 && (
        <Empty icon="📖" title="Your story starts here">
          Diary entries, places, hotel stays, the things you did, expenses and photos weave together here into a day-by-day story.
          {canEdit && <div><Link className="btn btn-primary" to={`/trips/${trip.id}/diary?new=1`}>Write a diary entry</Link></div>}
        </Empty>
      )}

      {dayKeys.map((k) => {
        const head = k ? storyDayHeader(k, trip) : { title: 'Along the way', sub: 'Undated moments' }
        return (
          <section key={k || 'undated'} className="story-day">
            <div className="story-day-head">
              <h2>{head.title}</h2>
              <div className="muted small">{head.sub}</div>
            </div>
            <ol className="story-rail">
              {byDay.get(k)!.map((e, i) => {
                const mirrored = mirror++ % 2 === 1
                return (
                  <li key={`${e.kind}-${i}`} className="story-event">
                    <span className="story-dot" style={{ background: ICON[e.kind][1] }}>{ICON[e.kind][0]}</span>
                    <div className="story-body">
                      <EventView event={e} trip={trip.id} mirrored={mirrored} ownPhotos={ownPhotos} tags={tags} conv={conv} currency={trip.currency} actUrl={(a) => urlFor(urls, a.photo_path)} onOpen={open} />
                    </div>
                  </li>
                )
              })}
            </ol>
          </section>
        )
      })}

      {events.length > 0 && (
        <div className="story-fin">
          <div className="story-fin-title">Fin.</div>
          <div className="muted small">Until the next journey</div>
        </div>
      )}

      {viewing && <PhotoViewer photos={photos} startId={viewing} onClose={() => setViewing(null)} />}
    </div>
  )
}

function EventView({
  event: e, trip, mirrored, ownPhotos, tags, conv, currency, actUrl, onOpen,
}: {
  event: Event
  trip: string
  mirrored: boolean
  ownPhotos: (type: Photo['owner_type'], id: string) => Photo[]
  tags: DiaryTag[]
  conv: Converter
  currency: string
  actUrl: (a: Activity) => string | undefined
  onOpen: (p: Photo) => void
}) {
  const base = `/trips/${trip}`
  switch (e.kind) {
    case 'diary':
      return (
        <>
          <div className="overline">Journal{e.t && ` · ${time(e.t)}`}</div>
          <DiaryEntryCard
            entry={e.entry}
            photos={ownPhotos('DIARY', e.entry.id)}
            tags={tags.filter((t) => t.entry_id === e.entry.id).map((t) => t.tag_name)}
            mirrored={mirrored}
            to={`${base}/diary`}
            onOpenPhoto={onOpen}
            overline={new Date(e.entry.date_time).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })}
          />
        </>
      )
    case 'place':
      return (
        <Card to={`${base}/places`} overline={`Visited · ${PLACE_CATEGORY[e.place.category] ?? 'Place'}`}>
          <h3>{e.place.name}</h3>
          {e.place.rating > 0 && <Stars value={e.place.rating} size={15} />}
          {e.place.description && <p className="story-clamp3">{e.place.description}</p>}
          <PhotoCollage photos={ownPhotos('PLACE', e.place.id)} mirrored={mirrored} onOpen={onOpen} />
        </Card>
      )
    case 'checkin': {
      const n = nights(e.hotel.check_in, e.hotel.check_out)
      const rating = e.hotel.review?.overallRating ?? 0
      return (
        <Card to={`${base}/hotels`} overline={`Checked in · ${plural(n, 'night')}`}>
          <h3>{e.hotel.name}</h3>
          {e.hotel.address && <div className="muted small">{e.hotel.address}</div>}
          {rating > 0 && <Stars value={rating} size={15} />}
          {e.hotel.review?.review && <p className="story-quote">“{e.hotel.review.review}”</p>}
          <PhotoCollage photos={ownPhotos('HOTEL', e.hotel.id)} mirrored={mirrored} onOpen={onOpen} />
        </Card>
      )
    }
    case 'checkout':
      return (
        <Link to={`${base}/hotels`} className="story-line">Checked out of <strong>{e.hotel.name}</strong></Link>
      )
    case 'activity': {
      const a = e.act
      const span = [a.start_time && time(a.start_time), a.end_time && time(a.end_time)].filter(Boolean).join(' – ')
      const img = actUrl(a)
      return (
        <Card to={`${base}/itinerary`} overline={`Itinerary${span ? ` · ${span}` : ''}`}>
          <h3>{a.name}</h3>
          {a.location && <div className="muted small">📍 {a.location}</div>}
          {a.description && <p className="story-clamp2">{a.description}</p>}
          {img && <img className="story-act-img" src={img} alt="" />}
        </Card>
      )
    }
    case 'booking': {
      const b = e.booking
      const t = hm(b.departure)
      return (
        <Card to={`${base}/bookings`} overline={`${BOOKING_TYPE[b.type] ?? 'Booking'}${t ? ` · ${time(t)}` : ''}`}>
          <h3>{b.title}</h3>
          {(b.from_place || b.to_place) && <div className="small">{[b.from_place, b.to_place].filter(Boolean).join('  →  ')}</div>}
          {(b.provider || b.reference) && <div className="muted small">{[b.provider, b.reference && `Ref ${b.reference}`].filter(Boolean).join(' · ')}</div>}
        </Card>
      )
    }
    case 'photos': {
      const caption = e.photos.find((p) => p.caption.trim())?.caption
      return (
        <div className="story-card">
          <div className="overline">{plural(e.photos.length, 'photo')}</div>
          <PhotoCollage photos={e.photos} mirrored={mirrored} onOpen={onOpen} />
          {caption && <p className="story-caption">{caption}</p>}
        </div>
      )
    }
    case 'expenses':
      return <SpendingEvent items={e.items} conv={conv} currency={currency} base={base} />
  }
}

function Card({ to, overline, children }: { to: string; overline: string; children: ReactNode }) {
  return (
    <Link to={to} className="story-card story-link">
      <div className="overline">{overline}</div>
      {children}
    </Link>
  )
}

function SpendingEvent({ items, conv, currency, base }: { items: Expense[]; conv: Converter; currency: string; base: string }) {
  const [open, setOpen] = useState(false)
  let total = 0
  let missing = 0
  for (const e of items) {
    const v = conv.toBase(e.amount, e.currency)
    if (v == null) missing++
    else total += v
  }
  const sorted = [...items].sort((a, b) => (a.time ?? '').localeCompare(b.time ?? '') || a.id.localeCompare(b.id))
  return (
    <div className="story-card">
      <button className="story-spend" onClick={() => setOpen(!open)} aria-expanded={open}>
        <div>
          <div className="overline">Spending</div>
          <div>Spent <strong>{money(total, currency)}</strong> on {plural(items.length, 'item')}</div>
          {missing > 0 && <div className="muted small">{missing} in other currencies not included</div>}
        </div>
        <span className="muted">{open ? '▴' : '▾'}</span>
      </button>
      {open && (
        <div className="story-spend-list">
          {sorted.map((e) => (
            <Link key={e.id} to={`${base}/expenses?edit=${e.id}`} className="story-spend-row">
              <span className="cat-dot" style={{ background: argb(e.category_color) }}>{CATEGORY_EMOJI[e.category_icon ?? 'other'] ?? '•'}</span>
              <span className="grow">
                <span className="ellipsis">{e.title}</span>
                <span className="muted small">{[e.category_name || 'Uncategorised', e.time && time(e.time)].filter(Boolean).join(' · ')}</span>
              </span>
              <strong className="small">{money(e.amount, e.currency)}</strong>
            </Link>
          ))}
        </div>
      )}
    </div>
  )
}
