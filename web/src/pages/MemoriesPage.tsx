import { useState, type ReactNode } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { PhotoViewer } from '../components/PhotoViewer'
import { Empty, Spinner } from '../components/ui'
import { useAllRows, useTrips } from '../lib/db'
import { dateRange } from '../lib/format'
import { urlFor, useSignedUrls } from '../lib/media'
import { plural } from '../lib/summary'
import { MOOD, type DiaryEntry, type DiaryTag, type Photo, type Trip } from '../lib/types'
import './memories.css'

/**
 * The phone's Memories tab (ui/memories/MemoriesScreen.kt): every photo as a scrapbook by month, the
 * hearted ones, a gallery card per trip, and the latest diary entries.
 */

type Mode = 'moments' | 'favourites' | 'trips' | 'journal'

const byTakenDesc = (a: Photo, b: Photo) => b.taken_at.localeCompare(a.taken_at) || b.id.localeCompare(a.id)

export default function MemoriesPage() {
  const trips = useTrips()
  const photosQ = useAllRows<Photo>('trip_photos')
  const entries = useAllRows<DiaryEntry>('diary_entries').data ?? []
  const tags = useAllRows<DiaryTag>('diary_entry_tags').data ?? []
  const [mode, setMode] = useState<Mode>('moments')
  const [viewing, setViewing] = useState<{ list: Photo[]; id: string } | null>(null)
  const navigate = useNavigate()

  const tripList = trips.data ?? []
  const tripIds = new Set(tripList.map((t) => t.id))
  const photos = (photosQ.data ?? []).filter((p) => tripIds.has(p.trip_id)).sort(byTakenDesc)
  const favourites = photos.filter((p) => p.is_favourite)
  const diary = entries.filter((e) => tripIds.has(e.trip_id)).sort((a, b) => b.date_time.localeCompare(a.date_time))
  const galleries = galleryCards(tripList, photos)
  const withPhotos = galleries.filter((g) => g.photos.length > 0).length

  if (trips.isLoading || photosQ.isLoading) return <Spinner label="Gathering your memories…" />

  return (
    <div className="page mem-page">
      <div className="mem-head">
        <div className="overline">Your scrapbook</div>
        <h1 className="page-title">Memories</h1>
        <p className="muted">
          {plural(photos.length, 'photo')}  ·  {plural(diary.length, 'story', 'stories')}  ·  {plural(withPhotos, 'trip')}
        </p>
      </div>

      <div className="filters">
        {([['moments', 'Moments'], ['favourites', 'Favourites'], ['trips', 'Trips'], ['journal', 'Journal']] as const).map(([k, label]) => (
          <button key={k} className={`filter ${mode === k ? 'on' : ''}`} onClick={() => setMode(k)}>{label}</button>
        ))}
      </div>

      {mode === 'moments' &&
        (photos.length === 0 ? (
          <Empty icon="📷" title="No photographs yet">
            Photos you add to diary entries, hotels, places and trip galleries will gather here.
            {galleries[0] && (
              <div><button className="btn" onClick={() => navigate(`/trips/${galleries[0]!.trip.id}/gallery`)}>Open a trip gallery</button></div>
            )}
          </Empty>
        ) : (
          <MonthMosaics photos={photos} onOpen={(p) => setViewing({ list: photos, id: p.id })} />
        ))}

      {mode === 'favourites' &&
        (favourites.length === 0 ? (
          <Empty icon="♡" title="Nothing hearted yet">Open any photo and tap the heart to keep your best shots together here.</Empty>
        ) : (
          <>
            <p className="muted small mem-count">{plural(favourites.length, 'favourite')}</p>
            <Mosaic photos={favourites} onOpen={(p) => setViewing({ list: favourites, id: p.id })} />
          </>
        ))}

      {mode === 'trips' &&
        (galleries.length === 0 ? (
          <Empty icon="🧳" title="No trips yet">
            Create a trip and its photo gallery will appear here.
            <div><Link className="btn btn-primary" to="/trips?new=1">Create a trip</Link></div>
          </Empty>
        ) : (
          <div className="mem-galleries">{galleries.map((g) => <GalleryCard key={g.trip.id} {...g} />)}</div>
        ))}

      {mode === 'journal' &&
        (diary.length === 0 ? (
          <Empty icon="📔" title="No stories written yet">Open a trip and use the Diary tab to write your first entry.</Empty>
        ) : (
          <div className="mem-journal">
            {diary.slice(0, 60).map((e, i) => {
              const own = photos.filter((p) => p.owner_type === 'DIARY' && p.owner_id === e.id).sort((a, b) => a.taken_at.localeCompare(b.taken_at))
              const tripPhotos = photos.filter((p) => p.trip_id === e.trip_id).sort((a, b) => a.taken_at.localeCompare(b.taken_at))
              return (
                <DiaryEntryCard
                  key={e.id}
                  entry={e}
                  tripName={tripList.find((t) => t.id === e.trip_id)?.name}
                  photos={own}
                  tags={tags.filter((t) => t.entry_id === e.id).map((t) => t.tag_name)}
                  mirrored={i % 2 === 1}
                  to={`/trips/${e.trip_id}/diary`}
                  onOpenPhoto={(p) => setViewing({ list: tripPhotos, id: p.id })}
                />
              )
            })}
          </div>
        ))}

      {viewing && <PhotoViewer photos={viewing.list} startId={viewing.id} onClose={() => setViewing(null)} />}
    </div>
  )
}

// ---------------------------------------------------------------------------------------------
// Moments: months of mosaics
// ---------------------------------------------------------------------------------------------

function MonthMosaics({ photos, onOpen }: { photos: Photo[]; onOpen: (p: Photo) => void }) {
  const months = new Map<string, Photo[]>()
  for (const p of photos) {
    const k = p.taken_at.slice(0, 7)
    months.set(k, [...(months.get(k) ?? []), p])
  }
  return (
    <div className="mem-months">
      {[...months.entries()].map(([month, list]) => (
        <section key={month} className="mem-month">
          <div className="mem-month-head">
            <h2>{new Date(month + '-01T00:00:00').toLocaleDateString(undefined, { month: 'long', year: 'numeric' })}</h2>
            <span className="muted small">{plural(list.length, 'photo')}</span>
          </div>
          <Mosaic photos={list} onOpen={onOpen} />
        </section>
      ))}
    </div>
  )
}

type RowKind = 'BIG_LEFT' | 'TRIO' | 'PAIR' | 'BIG_RIGHT' | 'SINGLE'
const PATTERN: [RowKind, number][] = [['BIG_LEFT', 3], ['TRIO', 3], ['PAIR', 2], ['BIG_RIGHT', 3], ['TRIO', 3]]

/** The phone's scrapbook rows (PhotoLayouts.kt): big-left, trio, pair, big-right, trio, and round again. */
export function Mosaic({ photos, onOpen }: { photos: Photo[]; onOpen: (p: Photo) => void }) {
  const urls = useSignedUrls(photos.map((p) => p.relative_path)).data
  const rows: { kind: RowKind; items: Photo[] }[] = []
  let i = 0
  let step = 0
  while (i < photos.length) {
    let [kind, need] = PATTERN[step % PATTERN.length]!
    const left = photos.length - i
    if (left < need) [kind, need] = left === 2 ? ['PAIR', 2] : ['SINGLE', 1]
    rows.push({ kind, items: photos.slice(i, i + need) })
    i += need
    step++
  }
  const tile = (p: Photo, cls = '') => (
    <button key={p.id} className={`mem-tile ${cls}`} style={{ backgroundImage: bg(urlFor(urls, p.relative_path)) }} onClick={() => onOpen(p)} aria-label={p.caption || 'Photo'}>
      {p.is_favourite && <span className="mem-heart">♥</span>}
    </button>
  )
  return (
    <div className="mem-mosaic">
      {rows.map((r, n) => {
        if (r.kind === 'BIG_LEFT' || r.kind === 'BIG_RIGHT') {
          const [big, a, b] = r.items as [Photo, Photo, Photo]
          return (
            <div key={n} className={`mem-row mem-big ${r.kind === 'BIG_RIGHT' ? 'right' : ''}`}>
              {tile(big, 'mem-big-tile')}
              <div className="mem-stack">{tile(a)}{tile(b)}</div>
            </div>
          )
        }
        return <div key={n} className={`mem-row mem-${r.kind.toLowerCase()}`}>{r.items.map((p) => tile(p))}</div>
      })}
    </div>
  )
}

const bg = (url: string | undefined) => (url ? `url("${url}")` : undefined)

// ---------------------------------------------------------------------------------------------
// Collage and diary cards (also used by the trip story)
// ---------------------------------------------------------------------------------------------

/** Up to three photos: one wide, a 1.4 : 1 pair, or a big one with two stacked and "+N" on the last. */
export function PhotoCollage({ photos, mirrored, onOpen }: { photos: Photo[]; mirrored?: boolean; onOpen: (p: Photo) => void }) {
  const shown = photos.slice(0, 3)
  const urls = useSignedUrls(shown.map((p) => p.relative_path)).data
  if (shown.length === 0) return null
  const extra = photos.length - shown.length
  const tile = (p: Photo, cls: string, more = 0) => (
    <button key={p.id} className={`mem-collage-tile ${cls}`} style={{ backgroundImage: bg(urlFor(urls, p.relative_path)) }} onClick={(e) => { e.preventDefault(); e.stopPropagation(); onOpen(p) }} aria-label={p.caption || 'Photo'}>
      {more > 0 && <span className="mem-more">+{more}</span>}
    </button>
  )
  if (shown.length === 1) return <div className="mem-collage one">{tile(shown[0]!, '')}</div>
  if (shown.length === 2) return <div className={`mem-collage two ${mirrored ? 'mirrored' : ''}`}>{tile(shown[0]!, 'a')}{tile(shown[1]!, 'b')}</div>
  return (
    <div className={`mem-collage three ${mirrored ? 'mirrored' : ''}`}>
      {tile(shown[0]!, 'big')}
      <div className="mem-collage-stack">{tile(shown[1]!, '')}{tile(shown[2]!, '', extra)}</div>
    </div>
  )
}

const moodEmoji = (m: DiaryEntry['mood']) => (m ? MOOD[m]?.split(' ')[0] : '')
const moodName = (m: DiaryEntry['mood']) => (m ? MOOD[m]?.split(' ').slice(1).join(' ') : '')

export function entryWhen(e: DiaryEntry) {
  const d = new Date(e.date_time)
  return `${d.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })} · ${d.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' })}`
}

export function DiaryEntryCard({
  entry, tripName, photos, tags, mirrored, to, onOpenPhoto, overline,
}: {
  entry: DiaryEntry
  tripName?: string
  photos: Photo[]
  tags: string[]
  mirrored?: boolean
  to: string
  onOpenPhoto: (p: Photo) => void
  overline?: ReactNode
}) {
  return (
    <Link to={to} className={`mem-entry ${photos.length ? 'has-photos' : ''} ${mirrored ? 'mirrored' : ''}`}>
      {photos.length > 0 && <PhotoCollage photos={photos} mirrored={mirrored} onOpen={onOpenPhoto} />}
      <div className="mem-entry-text">
        <div className="overline">{overline ?? [tripName, entryWhen(entry)].filter(Boolean).join(' · ')}</div>
        {entry.mood && <div className="mem-mood">{moodEmoji(entry.mood)} <span className="muted small">{moodName(entry.mood)}</span></div>}
        <h3>{entry.title || 'Untitled'}</h3>
        {entry.location && <div className="muted small">📍 {entry.location}</div>}
        {entry.body && <p className="mem-entry-body">{entry.body}</p>}
        {tags.length > 0 && <div className="row gap-s wrap">{tags.map((t) => <span key={t} className="chip">#{t}</span>)}</div>}
      </div>
    </Link>
  )
}

// ---------------------------------------------------------------------------------------------
// Trips: a gallery card per trip
// ---------------------------------------------------------------------------------------------

interface GalleryCardData {
  trip: Trip
  photos: Photo[]
}

function galleryCards(trips: Trip[], photos: Photo[]): GalleryCardData[] {
  return trips
    .map((trip) => ({ trip, photos: photos.filter((p) => p.trip_id === trip.id) }))
    .filter((g) => !(g.trip.archived && g.photos.length === 0))
    .sort((a, b) => Number(b.photos.length > 0) - Number(a.photos.length > 0) || b.trip.start_date.localeCompare(a.trip.start_date))
}

function GalleryCard({ trip, photos }: GalleryCardData) {
  const favs = photos.filter((p) => p.is_favourite)
  const coverPhoto = favs[0] ?? photos[0]
  const previews = [...favs, ...photos.filter((p) => !p.is_favourite)].slice(0, 3)
  const urls = useSignedUrls([trip.cover_path, coverPhoto?.relative_path, ...previews.map((p) => p.relative_path)]).data
  const cover = trip.cover_path ? urlFor(urls, trip.cover_path) : urlFor(urls, coverPhoto?.relative_path)
  const pos = trip.cover_path ? `${trip.cover_focus_x * 100}% ${trip.cover_focus_y * 100}%` : 'center'
  return (
    <Link to={`/trips/${trip.id}/gallery`} className="mem-gallery">
      <div className="mem-gallery-cover" style={{ backgroundImage: bg(cover), backgroundPosition: pos }}>
        <div className="mem-gallery-scrim">
          <div className="overline">{dateRange(trip.start_date, trip.end_date)}</div>
          <h3>{trip.name}</h3>
          <div className="small">{[trip.destination, trip.country].filter(Boolean).join(', ')}</div>
        </div>
      </div>
      <div className="mem-gallery-foot">
        <span className="small">{photos.length === 0 ? 'No photos yet' : plural(photos.length, 'photo')}</span>
        {favs.length > 0 && <span className="mem-fav-tag">♥ {favs.length}</span>}
        <span className="grow" />
        <span className="mem-previews">
          {previews.map((p) => <span key={p.id} style={{ backgroundImage: bg(urlFor(urls, p.relative_path)) }} />)}
        </span>
      </div>
    </Link>
  )
}
