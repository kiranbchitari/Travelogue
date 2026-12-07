import { useEffect, useRef, useState } from 'react'
import { NavLink, Navigate, Route, Routes, useLocation, useNavigate, useParams } from 'react-router-dom'
import { TripEditor } from '../components/TripEditor'
import { ActionButton, Avatar, Chip, Empty, ErrorNote, Modal, Spinner } from '../components/ui'
import { useActivitySeen } from '../lib/activity'
import { fetchTripRows, updateRow, useTrip } from '../lib/db'
import { dateRange, tripDays } from '../lib/format'
import { useTripMode } from '../lib/prefs'
import { daysLabel, phaseLabel, statusColor } from '../lib/summary'
import { purgeTripFolder, urlFor, useSignedUrls } from '../lib/media'
import { must, supabase } from '../lib/supabase'
import { TripProvider, useRefresh, useTripCtx } from '../lib/trip'
import { TRIP_STATUS, type Trip, type TripStatus, type TripTable } from '../lib/types'
import './trip.css'
import BookingsTab from './trip/BookingsTab'
import ContactsTab from './trip/ContactsTab'
import DiaryTab from './trip/DiaryTab'
import ExpensesTab from './trip/ExpensesTab'
import HotelsTab from './trip/HotelsTab'
import ItineraryTab from './trip/ItineraryTab'
import OverviewTab, { seenBeforeVisit } from './trip/OverviewTab'
import PeopleTab from './trip/PeopleTab'
import FinancePage from './trip/FinancePage'
import GalleryPage from './trip/GalleryPage'
import PlacesTab from './trip/PlacesTab'
import RoutePage from './trip/RoutePage'
import StoryPage from './trip/StoryPage'
import TodayPage from './trip/TodayPage'

/** The phone's trip tabs in its order, then the screens it opens from them (gallery, story, people). */
const TABS = [
  ['overview', 'Overview'],
  ['itinerary', 'Itinerary'],
  ['expenses', 'Expenses'],
  ['places', 'Places'],
  ['hotels', 'Hotels'],
  ['bookings', 'Bookings'],
  ['contacts', 'Contacts'],
  ['diary', 'Diary'],
  ['gallery', 'Gallery'],
  ['story', 'Trip story'],
  ['people', 'People'],
] as const

export default function TripPage() {
  const { tripId } = useParams()
  const trip = useTrip(tripId)
  const tabs = useRef<HTMLElement>(null)
  const { pathname } = useLocation()
  const onToday = pathname.endsWith('/today')
  const seen = useActivitySeen()
  // Opening a trip marks what trip mates added as seen; the Overview still shows what was new before.
  useEffect(() => {
    if (!tripId) return
    seenBeforeVisit.set(tripId, seen.seenAt(tripId))
    seen.markTripSeen(tripId)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [tripId])
  // On a phone the tab strip scrolls sideways: keep the open tab in view.
  useEffect(() => {
    tabs.current?.querySelector('.active')?.scrollIntoView({ block: 'nearest', inline: 'center' })
  }, [pathname, trip.data])
  if (trip.isLoading) return <Spinner label="Loading trip…" />
  if (trip.error) return <ErrorNote error={trip.error} />
  if (!trip.data) {
    return (
      <Empty icon="🗺️" title="This trip isn't available">
        It may have been deleted, or you're no longer on it.
      </Empty>
    )
  }
  return (
    <TripProvider trip={trip.data}>
      {!onToday && <TripHeader />}
      {!onToday && (
        <nav className="tabs" ref={tabs}>
          {TABS.map(([path, label]) => (
            <NavLink key={path} to={`/trips/${trip.data!.id}/${path}`} className="tab">{label}</NavLink>
          ))}
        </nav>
      )}
      <div className="tab-body">
        <Routes>
          <Route index element={<Navigate to={`/trips/${trip.data.id}/overview`} replace />} />
          <Route path="overview" element={<OverviewTab />} />
          <Route path="itinerary" element={<ItineraryTab />} />
          <Route path="expenses" element={<ExpensesTab />} />
          <Route path="hotels" element={<HotelsTab />} />
          <Route path="bookings" element={<BookingsTab />} />
          <Route path="places" element={<PlacesTab />} />
          <Route path="diary" element={<DiaryTab />} />
          <Route path="gallery" element={<GalleryPage />} />
          <Route path="photos" element={<Navigate to={`/trips/${trip.data.id}/gallery`} replace />} />
          <Route path="story" element={<StoryPage />} />
          <Route path="route" element={<RoutePage />} />
          <Route path="money" element={<FinancePage />} />
          <Route path="today" element={<TodayPage />} />
          <Route path="contacts" element={<ContactsTab />} />
          <Route path="people" element={<PeopleTab />} />
        </Routes>
      </div>
    </TripProvider>
  )
}

function TripHeader() {
  const { trip, canEdit, isOwner, people, travellers, role } = useTripCtx()
  const cover = urlFor(useSignedUrls([trip.cover_path]).data, trip.cover_path)
  const [editing, setEditing] = useState(false)
  const [statusOpen, setStatusOpen] = useState(false)
  const [menu, setMenu] = useState(false)
  const [modeTrip, setModeTrip] = useTripMode()
  const refresh = useRefresh()
  const navigate = useNavigate()
  const inMode = modeTrip === trip.id
  const phase = phaseLabel(trip)
  const statusText = TRIP_STATUS[trip.status] ?? trip.status
  const where = [trip.destination, trip.country].filter(Boolean).join(', ')
  const menuRef = useRef<HTMLDivElement>(null)
  useEffect(() => {
    if (!menu) return
    const close = (e: MouseEvent) => {
      if (!menuRef.current?.contains(e.target as Node)) setMenu(false)
    }
    document.addEventListener('mousedown', close)
    return () => document.removeEventListener('mousedown', close)
  }, [menu])
  const act = (f: () => unknown) => () => {
    setMenu(false)
    f()
  }
  const run = async (f: () => Promise<unknown>) => {
    try {
      await f()
    } catch (e) {
      window.alert(e instanceof Error ? e.message : String(e))
    }
  }

  return (
    <div
      className={`trip-hero ${cover ? 'has-cover' : ''}`}
      style={cover ? { backgroundImage: `linear-gradient(to top, rgba(15,22,18,.82), rgba(15,22,18,.15)), url("${cover}")`, backgroundPosition: `${trip.cover_focus_x * 100}% ${trip.cover_focus_y * 100}%` } : undefined}
    >
      <div className="trip-hero-text">
        <div className="row gap-s wrap">
          <Chip><span className="trip-dot" style={{ background: statusColor(trip) }} />{statusText}</Chip>
          {phase !== statusText && phase !== 'Completed' && <Chip>{phase}</Chip>}
          {trip.archived && <Chip>Archived</Chip>}
          {role === 'viewer' && <Chip>View only</Chip>}
          {inMode && <Chip tone="green">Trip mode</Chip>}
        </div>
        <h1>{trip.name}</h1>
        <div className="trip-hero-meta">
          {where && <>{where} · </>}
          {dateRange(trip.start_date, trip.end_date)} · {daysLabel(tripDays(trip.start_date, trip.end_date))}
        </div>
        {people.length > 1 && (
          <div className="avatar-stack">
            {people.map((p) => <Avatar key={p.user_id} name={p.full_name || p.email} src={p.avatar_url} size={28} />)}
          </div>
        )}
      </div>
      <div className="trip-hero-actions">
        {canEdit && <button className="btn" onClick={() => setEditing(true)}>Edit trip</button>}
        <div className="menu-wrap" ref={menuRef}>
          <button className="btn trip-more" aria-label="Trip options" aria-expanded={menu} onClick={() => setMenu(!menu)}>⋮</button>
          {menu && (
            <div className="menu" role="menu">
              {inMode ? (
                <button onClick={act(() => setModeTrip(null))}>Leave Trip mode</button>
              ) : (
                <button onClick={act(() => { setModeTrip(trip.id); navigate(`/trips/${trip.id}/today`) })}>Start Trip mode</button>
              )}
              {canEdit && <button onClick={act(() => setEditing(true))}>Edit trip</button>}
              <button onClick={act(() => navigate(`/trips/${trip.id}/people`))}>Share trip</button>
              {canEdit && <button onClick={act(() => setStatusOpen(true))}>Change status</button>}
              {canEdit && (
                <button
                  onClick={act(() => run(async () => {
                    await updateRow('trips', trip.id, { archived: !trip.archived, updated_at: Date.now() })
                    refresh('trips')
                  }))}
                >
                  {trip.archived ? 'Unarchive' : 'Archive'}
                </button>
              )}
              <button onClick={act(() => run(() => downloadTrip(trip)))}>Download trip data</button>
              <hr />
              {isOwner ? (
                <button
                  className="danger"
                  onClick={act(() => {
                    if (!window.confirm(`Delete “${trip.name}”?\n\nThis permanently removes the trip with all its expenses, stays, bookings, places, contacts, diary entries and photos, for everyone on it and on every device. Download its data first if you want a copy.`)) return
                    run(async () => {
                      must(await supabase.from('trips').update({ deleted: true }).eq('id', trip.id))
                      await purgeTripFolder(trip.id).catch(() => undefined)
                      if (inMode) setModeTrip(null)
                      refresh('trips')
                      navigate('/trips')
                    })
                  })}
                >
                  Delete trip
                </button>
              ) : (
                <button
                  className="danger"
                  onClick={act(() => {
                    if (!window.confirm(`Leave “${trip.name}”?\n\nThe trip and its photos come off your devices. It stays for everyone else on it, and the owner can invite you again.`)) return
                    run(async () => {
                      must(await supabase.rpc('leave_trip', { t: trip.id }))
                      if (inMode) setModeTrip(null)
                      refresh('trips', 'trip_members')
                      navigate('/trips')
                    })
                  })}
                >
                  Leave trip
                </button>
              )}
            </div>
          )}
        </div>
      </div>
      {editing && <TripEditor trip={trip} travellers={travellers} onClose={() => setEditing(false)} />}
      {statusOpen && (
        <Modal title="Trip status" onClose={() => setStatusOpen(false)}>
          <div className="trip-status-list">
            {(Object.keys(TRIP_STATUS) as TripStatus[]).map((s) => (
              <ActionButton
                key={s}
                className={`trip-status-option ${trip.status === s ? 'on' : ''}`}
                onClick={async () => {
                  if (s !== trip.status) await updateRow('trips', trip.id, { status: s, updated_at: Date.now() })
                  refresh('trips')
                  setStatusOpen(false)
                }}
              >
                <span>{TRIP_STATUS[s]}</span>
                {trip.status === s && <span aria-label="Current status">✓</span>}
              </ActionButton>
            ))}
          </div>
        </Modal>
      )}
    </div>
  )
}

const TRIP_TABLES: TripTable[] = [
  'trip_travellers', 'currency_rates', 'itinerary_days', 'itinerary_activities', 'expenses', 'expense_splits', 'settlements',
  'hotels', 'places', 'bookings', 'documents', 'contacts', 'diary_entries', 'diary_entry_tags', 'trip_photos',
]

/** The trip and every row of it as one JSON file (the web's stand-in for the phone's "Export as ZIP"). */
async function downloadTrip(trip: Trip) {
  const tables: Record<string, unknown[]> = {}
  for (const t of TRIP_TABLES) tables[t] = await fetchTripRows(t, trip.id)
  const data = { app: 'Travelogue', exported_at: new Date().toISOString(), trip, ...tables }
  const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = `${trip.name.replace(/[^\p{L}\p{N} _-]+/gu, '').trim() || 'trip'}.json`
  a.click()
  setTimeout(() => URL.revokeObjectURL(a.href), 1000)
}
