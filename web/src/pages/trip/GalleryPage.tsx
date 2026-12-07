import { useRef, useState } from 'react'
import { addPhotos } from '../../components/Attachments'
import { PhotoViewer } from '../../components/PhotoViewer'
import { Empty, Spinner } from '../../components/ui'
import { useTripRows } from '../../lib/db'
import { nights, nowLocal } from '../../lib/format'
import { urlFor, useSignedUrls } from '../../lib/media'
import { isOngoing, plural } from '../../lib/summary'
import { useRefresh, useTripCtx } from '../../lib/trip'
import type { Photo, PhotoOwner, Trip } from '../../lib/types'
import '../memories.css'

/** The phone's trip gallery (ui/memories/TripGalleryScreen.kt). */

type Filter = 'ALL' | 'FAV' | 'DIARY' | 'HOTEL' | 'PLACE' | 'GALLERY'
const FILTERS: [Filter, string][] = [
  ['ALL', 'All'], ['FAV', 'Favourites'], ['DIARY', 'Diary'], ['HOTEL', 'Hotels'], ['PLACE', 'Places'], ['GALLERY', 'Gallery'],
]

const matches = (p: Photo, f: Filter) => {
  switch (f) {
    case 'ALL': return true
    case 'FAV': return p.is_favourite
    case 'GALLERY': return p.owner_type === 'GENERAL' || p.owner_type === 'ACTIVITY'
    default: return p.owner_type === (f as PhotoOwner)
  }
}

export const galleryOrder = (a: Photo, b: Photo) => a.taken_at.localeCompare(b.taken_at) || a.sort_order - b.sort_order || a.id.localeCompare(b.id)

/** "Day 3" with "Wednesday, 5 August" under it inside the trip; just the date outside it. */
export function storyDayHeader(date: string, trip: Trip): { title: string; sub: string } {
  const d = new Date(date + 'T00:00:00')
  const long = d.toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'long' })
  if (date >= trip.start_date && date <= trip.end_date) return { title: `Day ${nights(trip.start_date, date) + 1}`, sub: long }
  return { title: d.toLocaleDateString(undefined, { day: 'numeric', month: 'short' }), sub: `${long} · ${d.getFullYear()}` }
}

export default function GalleryPage() {
  const { trip, canEdit, people } = useTripCtx()
  const refresh = useRefresh()
  const rows = useTripRows<Photo>('trip_photos', trip.id)
  const [filter, setFilter] = useState<Filter>('ALL')
  const [adding, setAdding] = useState(0)
  const [viewing, setViewing] = useState<string | null>(null)
  const input = useRef<HTMLInputElement>(null)
  const shared = people.length >= 2

  const all = [...(rows.data ?? [])].sort(galleryOrder)
  const list = all.filter((p) => matches(p, filter))
  const urls = useSignedUrls(list.map((p) => p.relative_path)).data
  const byDay = new Map<string, Photo[]>()
  for (const p of list) byDay.set(p.taken_at.slice(0, 10), [...(byDay.get(p.taken_at.slice(0, 10)) ?? []), p])

  const add = async (files: File[]) => {
    if (files.length === 0) return
    // As on the phone: photos added during the trip are "now"; otherwise they sit on its first day.
    const takenAt = isOngoing(trip) ? nowLocal() : `${trip.start_date}T12:00`
    setAdding(files.length)
    try {
      for (let i = 0; i < files.length; i += 4) await addPhotos(files.slice(i, i + 4), trip.id, 'GENERAL', null, takenAt)
    } catch (err) {
      alert(`Couldn't add photos: ${err instanceof Error ? err.message : String(err)}`)
    } finally {
      setAdding(0)
      refresh('trip_photos')
    }
  }

  return (
    <div className="gal-page">
      <div className="tab-head">
        <div>
          <h2>Gallery</h2>
          <div className="muted small">{trip.name} · {plural(all.length, 'photo')}</div>
        </div>
        {canEdit && (
          <button className="btn btn-primary" disabled={adding > 0} onClick={() => input.current?.click()}>
            {adding > 0 ? `Adding ${adding}…` : '+ Add photos'}
          </button>
        )}
      </div>
      <input
        ref={input}
        type="file"
        accept="image/*"
        multiple
        hidden
        onChange={(e) => {
          const files = [...(e.target.files ?? [])]
          e.target.value = ''
          add(files)
        }}
      />

      {all.length > 0 && (
        <div className="filters">
          {FILTERS.map(([k, label]) => (
            <button key={k} className={`filter ${filter === k ? 'on' : ''}`} onClick={() => setFilter(k)}>{label}</button>
          ))}
        </div>
      )}

      {rows.isLoading && <Spinner />}
      {rows.isSuccess && list.length === 0 && (
        filter !== 'ALL' ? (
          <Empty icon="🖼️" title="Nothing here">No {FILTERS.find((f) => f[0] === filter)![1].toLowerCase()} photos for this trip yet.</Empty>
        ) : canEdit ? (
          <Empty icon="🖼️" title="An empty album">
            Add the photographs that tell this trip's story.{' '}
            {shared ? 'Everyone on the trip will see them.' : "They're kept safely in your account."}
            <div><button className="btn btn-primary" onClick={() => input.current?.click()}>Add photos</button></div>
          </Empty>
        ) : (
          <Empty icon="🖼️" title="No photos yet">Photos added to this trip will show up here.</Empty>
        )
      )}

      {[...byDay.entries()].map(([date, photos]) => {
        const head = storyDayHeader(date, trip)
        return (
          <section key={date} className="gal-day">
            <div className="gal-day-head">
              <div>
                <h3>{head.title}</h3>
                <div className="muted small">{head.sub}</div>
              </div>
              <span className="muted small">{plural(photos.length, 'photo')}</span>
            </div>
            <div className="gal-grid">
              {photos.map((p) => (
                <button
                  key={p.id}
                  className="gal-tile"
                  style={{ backgroundImage: urlFor(urls, p.relative_path) ? `url("${urlFor(urls, p.relative_path)}")` : undefined }}
                  onClick={() => setViewing(p.id)}
                  aria-label={p.caption || 'Photo'}
                >
                  {p.is_favourite && <span className="mem-heart">♥</span>}
                </button>
              ))}
            </div>
          </section>
        )
      })}

      {all.length > 0 && (
        <p className="muted small gal-foot">
          {shared ? 'Photos are shared with everyone on this trip.' : 'Photos are stored privately in your account.'}
        </p>
      )}

      {viewing && <PhotoViewer photos={list} startId={viewing} onClose={() => setViewing(null)} />}
    </div>
  )
}
