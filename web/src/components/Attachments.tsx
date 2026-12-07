import { useRef, useState } from 'react'
import { insertRows, softDelete, useTripRows } from '../lib/db'
import { fileSize, nowLocal } from '../lib/format'
import { newId } from '../lib/ids'
import { openDocument, removeFiles, uploadDocument, uploadImage, urlFor, useSignedUrls } from '../lib/media'
import { useRefresh, useTripCtx } from '../lib/trip'
import { PHOTO_FOLDER, type Photo, type PhotoOwner, type TripDocument } from '../lib/types'
import { Lightbox } from './Lightbox'

/** Uploads pictures as trip_photos rows, the way the phone's PhotoRepository adds them. */
export async function addPhotos(files: File[], tripId: string, owner: PhotoOwner, ownerId: string | null, takenAt?: string) {
  const rows: Record<string, unknown>[] = []
  for (const [i, file] of files.entries()) {
    const img = await uploadImage(file, tripId, PHOTO_FOLDER[owner])
    rows.push({
      id: newId(), trip_id: tripId, owner_type: owner, owner_id: ownerId, relative_path: img.path, caption: '',
      taken_at: (takenAt ?? fileTime(file)).slice(0, 16) + ':00', is_favourite: false, width: img.width, height: img.height,
      size_bytes: img.size, sort_order: i, created_at: Date.now(),
    })
  }
  await insertRows('trip_photos', rows)
}

function fileTime(file: File): string {
  if (!file.lastModified) return nowLocal()
  const d = new Date(file.lastModified)
  const off = d.getTimezoneOffset() * 60_000
  return new Date(d.getTime() - off).toISOString().slice(0, 16)
}

export async function deletePhotos(photos: Photo[]) {
  await softDelete('trip_photos', photos.map((p) => p.id))
  await removeFiles(photos.map((p) => p.relative_path))
}

/** Photos belonging to one hotel, place, diary entry or activity. */
export function AttachedPhotos({ owner, ownerId, takenAt }: { owner: PhotoOwner; ownerId: string; takenAt?: string }) {
  const { trip, canEdit } = useTripCtx()
  const refresh = useRefresh()
  const all = useTripRows<Photo>('trip_photos', trip.id).data ?? []
  const photos = all.filter((p) => p.owner_type === owner && p.owner_id === ownerId).sort((a, b) => a.sort_order - b.sort_order)
  const urls = useSignedUrls(photos.map((p) => p.relative_path)).data
  const [busy, setBusy] = useState(false)
  const [open, setOpen] = useState<number | null>(null)
  const input = useRef<HTMLInputElement>(null)

  if (!canEdit && photos.length === 0) return null
  return (
    <div className="attached">
      <div className="thumbs">
        {photos.map((p, i) => (
          <button key={p.id} className="thumb" onClick={() => setOpen(i)} style={{ backgroundImage: `url("${urlFor(urls, p.relative_path) ?? ''}")` }} />
        ))}
        {canEdit && (
          <button className="thumb thumb-add" disabled={busy} onClick={() => input.current?.click()}>
            {busy ? '…' : '+ Photo'}
          </button>
        )}
      </div>
      <input
        ref={input}
        type="file"
        accept="image/*"
        multiple
        hidden
        onChange={async (e) => {
          const files = [...(e.target.files ?? [])]
          e.target.value = ''
          if (!files.length) return
          setBusy(true)
          try {
            await addPhotos(files, trip.id, owner, ownerId, takenAt)
            refresh('trip_photos')
          } catch (err) {
            alert(err instanceof Error ? err.message : String(err))
          } finally {
            setBusy(false)
          }
        }}
      />
      {open != null && <Lightbox photos={photos} urls={urls} start={open} onClose={() => setOpen(null)} />}
    </div>
  )
}

/** Tickets and other files attached to a booking (or the trip). */
export function AttachedDocuments({ owner, ownerId }: { owner: 'BOOKING' | 'TRIP'; ownerId: string | null }) {
  const { trip, canEdit } = useTripCtx()
  const refresh = useRefresh()
  const docs = (useTripRows<TripDocument>('documents', trip.id).data ?? []).filter(
    (d) => d.owner_type === owner && (d.owner_id ?? null) === ownerId,
  )
  const [busy, setBusy] = useState(false)
  const input = useRef<HTMLInputElement>(null)

  if (!canEdit && docs.length === 0) return null
  return (
    <div className="attached">
      <div className="doc-list">
        {docs.map((d) => (
          <span key={d.id} className="doc">
            <button className="link" onClick={() => openDocument(d.relative_path, d.mime_type, d.file_name).catch((e) => alert(e.message))}>
              📎 {d.file_name || 'Document'}
            </button>
            <span className="muted small">{fileSize(d.size_bytes)}</span>
            {canEdit && (
              <button
                className="icon-btn small"
                aria-label="Remove document"
                onClick={async () => {
                  if (!confirm(`Remove ${d.file_name}?`)) return
                  await softDelete('documents', [d.id])
                  await removeFiles([d.relative_path])
                  refresh('documents')
                }}
              >
                ✕
              </button>
            )}
          </span>
        ))}
        {canEdit && (
          <button className="btn btn-small btn-ghost" disabled={busy} onClick={() => input.current?.click()}>
            {busy ? 'Uploading…' : '+ Attach file'}
          </button>
        )}
      </div>
      <input
        ref={input}
        type="file"
        multiple
        hidden
        onChange={async (e) => {
          const files = [...(e.target.files ?? [])]
          e.target.value = ''
          if (!files.length) return
          setBusy(true)
          try {
            const rows = []
            for (const f of files) {
              const doc = await uploadDocument(f, trip.id)
              rows.push({
                id: newId(), trip_id: trip.id, owner_type: owner, owner_id: ownerId, relative_path: doc.path,
                file_name: doc.fileName, mime_type: doc.mimeType, size_bytes: doc.size, created_at: Date.now(),
              })
            }
            await insertRows('documents', rows)
            refresh('documents')
          } catch (err) {
            alert(err instanceof Error ? err.message : String(err))
          } finally {
            setBusy(false)
          }
        }}
      />
    </div>
  )
}
