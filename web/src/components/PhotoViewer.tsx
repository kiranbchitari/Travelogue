import { useQuery } from '@tanstack/react-query'
import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { useUid } from '../lib/auth'
import { updateRow, usePeople, useTrips } from '../lib/db'
import { urlFor, useSignedUrls } from '../lib/media'
import { must, supabase } from '../lib/supabase'
import { useRefresh } from '../lib/trip'
import type { Photo } from '../lib/types'
import { deletePhotos } from './Attachments'
import { Modal } from './ui'

/**
 * The phone's photo viewer (ui/memories/PhotoViewerScreen.kt): one photo at a time over black, ‹ › and the
 * arrow keys to move, double-click to zoom. Editors get the heart, "Edit caption" and "Delete photo". The
 * list is fixed when it opens, so taking a heart off in Favourites doesn't make the photo jump away.
 */
export function PhotoViewer({ photos, startId, onClose }: { photos: Photo[]; startId: string; onClose: () => void }) {
  const [order] = useState(() => photos.map((p) => p.id))
  const [latest, setLatest] = useState(() => new Map(photos.map((p) => [p.id, p])))
  const [gone, setGone] = useState<Set<string>>(new Set())
  useEffect(() => {
    setLatest((m) => {
      const next = new Map(m)
      for (const p of photos) next.set(p.id, p)
      return next
    })
  }, [photos])
  const list = order.filter((id) => !gone.has(id)).map((id) => latest.get(id)!).filter(Boolean)
  const [index, setIndex] = useState(() => Math.max(0, order.indexOf(startId)))
  const i = Math.min(index, list.length - 1)
  const p = list[i]
  const [chrome, setChrome] = useState(true)
  const [zoom, setZoom] = useState<{ x: number; y: number } | null>(null)
  const [menu, setMenu] = useState(false)
  const [captioning, setCaptioning] = useState(false)
  const uid = useUid()
  const people = usePeople().data ?? []
  const trips = useTrips().data ?? []
  const refresh = useRefresh()
  const urls = useSignedUrls(list.slice(Math.max(0, i - 2), i + 3).map((x) => x.relative_path)).data
  const trip = trips.find((t) => t.id === p?.trip_id)
  const role = people.find((x) => x.trip_id === p?.trip_id && x.user_id === uid)?.role ?? (trip?.owner_id === uid ? 'owner' : 'viewer')
  const canEdit = role !== 'viewer'
  const source = usePhotoSource(p)

  useEffect(() => {
    if (list.length === 0) onClose()
  }, [list.length, onClose])
  useEffect(() => {
    const key = (e: KeyboardEvent) => {
      if (captioning) return
      if (e.key === 'Escape') onClose()
      if (e.key === 'ArrowRight') setIndex(Math.min(list.length - 1, i + 1))
      if (e.key === 'ArrowLeft') setIndex(Math.max(0, i - 1))
    }
    window.addEventListener('keydown', key)
    return () => window.removeEventListener('keydown', key)
  }, [i, list.length, onClose, captioning])
  useEffect(() => setZoom(null), [i])
  // Swipe on touch screens.
  const touch = useRef<number | null>(null)

  if (!p) return null
  const toggleFav = async () => {
    const next = { ...p, is_favourite: !p.is_favourite }
    setLatest((m) => new Map(m).set(p.id, next))
    await updateRow('trip_photos', p.id, { is_favourite: next.is_favourite })
    refresh('trip_photos')
  }

  return (
    <div
      className="viewer"
      onTouchStart={(e) => (touch.current = e.touches[0]!.clientX)}
      onTouchEnd={(e) => {
        if (touch.current == null || zoom) return
        const dx = e.changedTouches[0]!.clientX - touch.current
        if (dx < -50) setIndex(Math.min(list.length - 1, i + 1))
        if (dx > 50) setIndex(Math.max(0, i - 1))
        touch.current = null
      }}
    >
      <div className="viewer-stage" onClick={() => setChrome(!chrome)}>
        {urlFor(urls, p.relative_path) ? (
          <img
            key={p.id}
            src={urlFor(urls, p.relative_path)}
            alt={p.caption}
            className={zoom ? 'zoomed' : ''}
            style={zoom ? { transformOrigin: `${zoom.x}% ${zoom.y}%` } : undefined}
            onDoubleClick={(e) => {
              e.stopPropagation()
              const r = e.currentTarget.getBoundingClientRect()
              setZoom(zoom ? null : { x: ((e.clientX - r.left) / r.width) * 100, y: ((e.clientY - r.top) / r.height) * 100 })
            }}
          />
        ) : (
          <span className="spinner" />
        )}
      </div>
      {i > 0 && <button className="viewer-nav prev" aria-label="Previous photo" onClick={() => setIndex(i - 1)}>‹</button>}
      {i < list.length - 1 && <button className="viewer-nav next" aria-label="Next photo" onClick={() => setIndex(i + 1)}>›</button>}

      {chrome && (
        <>
          <div className="viewer-top">
            <button className="viewer-icon" aria-label="Close" onClick={onClose}>✕</button>
            <span className="viewer-count">{i + 1} / {list.length}</span>
            <span className="grow" />
            {canEdit && (
              <button
                className={`viewer-icon ${p.is_favourite ? 'fav' : ''}`}
                aria-label={p.is_favourite ? 'Remove from favourites' : 'Add to favourites'}
                title={p.is_favourite ? 'Remove from favourites' : 'Add to favourites'}
                onClick={toggleFav}
              >
                {p.is_favourite ? '♥' : '♡'}
              </button>
            )}
            {canEdit && (
              <div className="viewer-menu-wrap">
                <button className="viewer-icon" aria-label="More options" onClick={() => setMenu(!menu)}>⋮</button>
                {menu && (
                  <div className="menu" onMouseLeave={() => setMenu(false)}>
                    <button onClick={() => { setMenu(false); setCaptioning(true) }}>Edit caption</button>
                    <button
                      className="danger"
                      onClick={async () => {
                        setMenu(false)
                        if (!window.confirm('Delete this photo?\n\nIt will be permanently removed from every place it appears in the app, on every device.')) return
                        await deletePhotos([p])
                        setGone((g) => new Set(g).add(p.id))
                        refresh('trip_photos')
                      }}
                    >
                      Delete photo
                    </button>
                  </div>
                )}
              </div>
            )}
          </div>
          <div className="viewer-bottom">
            {p.caption ? (
              <p className="viewer-caption">{p.caption}</p>
            ) : (
              canEdit && <button className="link viewer-add" onClick={() => setCaptioning(true)}>Add a caption</button>
            )}
            <div className="viewer-meta">
              {new Date(p.taken_at).toLocaleString(undefined, { day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit' })}
              {trip && ` · ${trip.name}`}
            </div>
            {source && (
              <div className="viewer-meta">
                From:{' '}
                {source.to ? <Link to={source.to} onClick={onClose}>{source.label} ›</Link> : source.label}
              </div>
            )}
          </div>
        </>
      )}

      {captioning && <CaptionEditor photo={p} onClose={() => setCaptioning(false)} onSaved={(c) => setLatest((m) => new Map(m).set(p.id, { ...p, caption: c }))} />}
    </div>
  )
}

function CaptionEditor({ photo, onClose, onSaved }: { photo: Photo; onClose: () => void; onSaved: (c: string) => void }) {
  const [text, setText] = useState(photo.caption)
  const refresh = useRefresh()
  return (
    <Modal title="Caption" onClose={onClose}>
      <form
        className="form"
        onSubmit={async (e) => {
          e.preventDefault()
          const c = text.trim()
          await updateRow('trip_photos', photo.id, { caption: c })
          onSaved(c)
          refresh('trip_photos')
          onClose()
        }}
      >
        <textarea autoFocus rows={3} maxLength={500} placeholder="What was happening here?" value={text} onChange={(e) => setText(e.target.value)} />
        <div className="form-actions">
          <button type="button" className="btn btn-ghost" onClick={onClose}>Cancel</button>
          <button className="btn btn-primary">Save</button>
        </div>
      </form>
    </Modal>
  )
}

/** "Trip gallery", "Diary entry · Lunch in Gion", "Hotel · Ryokan", "Place · Fushimi Inari", "Itinerary". */
function usePhotoSource(p: Photo | undefined): { label: string; to?: string } | null {
  const table = p?.owner_type === 'DIARY' ? 'diary_entries' : p?.owner_type === 'HOTEL' ? 'hotels' : p?.owner_type === 'PLACE' ? 'places' : null
  const name = useQuery({
    queryKey: [table ?? 'none', 'name', p?.owner_id],
    queryFn: async () => {
      const col = table === 'diary_entries' ? 'title' : 'name'
      const rows = must(await supabase.from(table!).select(`id, ${col}`).eq('id', p!.owner_id!)) as unknown as Record<string, string>[]
      return rows[0]?.[col] ?? ''
    },
    enabled: !!table && !!p?.owner_id,
  }).data
  if (!p) return null
  const base = `/trips/${p.trip_id}`
  switch (p.owner_type) {
    case 'DIARY': return { label: `Diary entry${name ? ` · ${name}` : ''}`, to: p.owner_id ? `${base}/diary` : undefined }
    case 'HOTEL': return { label: `Hotel${name ? ` · ${name}` : ''}`, to: p.owner_id ? `${base}/hotels` : undefined }
    case 'PLACE': return { label: `Place${name ? ` · ${name}` : ''}`, to: p.owner_id ? `${base}/places` : undefined }
    case 'ACTIVITY': return { label: 'Itinerary' }
    default: return { label: 'Trip gallery' }
  }
}
