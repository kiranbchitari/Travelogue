import { useState } from 'react'
import { AttachedPhotos, deletePhotos } from '../../components/Attachments'
import { RecordForm, type FieldSpec } from '../../components/RecordForm'
import { ActionButton, Chip, Empty, Modal, Stars } from '../../components/ui'
import { softDelete, useTripRows } from '../../lib/db'
import { day } from '../../lib/format'
import { coordsFromMapsUrl, pick, saveTripRow } from '../../lib/rows'
import { useRefresh, useTripCtx } from '../../lib/trip'
import { PLACE_CATEGORY, type Photo, type Place } from '../../lib/types'
import { useNewFromUrl } from './TodayPage'

const FIELDS: FieldSpec[] = [
  { key: 'name', label: 'Name', required: true, placeholder: 'e.g. Palolem Beach' },
  { key: 'category', label: 'Category', type: 'select', options: PLACE_CATEGORY },
  { key: 'visit_date', label: 'Visit date', type: 'date', nullable: true },
  { key: 'rating', label: 'Rating', type: 'rating' },
  { key: 'address', label: 'Address', placeholder: 'Street, area, city', wide: true },
  { key: 'maps_url', label: 'Google Maps link', placeholder: 'https://maps.app.goo.gl/…', wide: true, hint: 'Optional. Your phone puts the place on the trip map from this or the address.' },
  { key: 'description', label: 'Description', type: 'textarea', placeholder: 'What was it like?' },
  { key: 'notes', label: 'Notes', type: 'textarea', placeholder: 'Tips, best time to visit, what to order…' },
]
const DEFAULTS = { name: '', category: 'ATTRACTION', visit_date: '', rating: 0, address: '', maps_url: '', description: '', notes: '' }

export default function PlacesTab() {
  const { trip, canEdit } = useTripCtx()
  const refresh = useRefresh()
  const rows = useTripRows<Place>('places', trip.id)
  const photos = useTripRows<Photo>('trip_photos', trip.id).data ?? []
  const [editing, setEditing] = useState<Place | 'new' | null>(null)
  const [newDate, setNewDate] = useState<string | null>(null)
  useNewFromUrl((date) => {
    if (!canEdit) return
    setNewDate(date)
    setEditing('new')
  })
  const list = [...(rows.data ?? [])].sort((a, b) => (a.visit_date ?? '9999').localeCompare(b.visit_date ?? '9999') || a.name.localeCompare(b.name))

  return (
    <div>
      <div className="tab-head">
        <h2>Places</h2>
        {canEdit && <button className="btn btn-primary" onClick={() => { setNewDate(null); setEditing('new') }}>+ Add place</button>}
      </div>
      {rows.isSuccess && list.length === 0 && <Empty icon="📍" title="No places yet">Beaches, cafés, forts — places to go and places you've been.</Empty>}
      <div className="card-grid">
        {list.map((p) => (
          <div key={p.id} className="card">
            <div className="row between">
              <strong className="card-title">{p.name}</strong>
              <Chip>{PLACE_CATEGORY[p.category] ?? p.category}</Chip>
            </div>
            <div className="row gap-s small muted">
              {p.visit_date ? day(p.visit_date) : 'Not visited yet'}
              {p.rating > 0 && <Stars value={p.rating} size={14} />}
            </div>
            {p.address && <div className="small">📍 {p.address}</div>}
            {(p.maps_url || p.latitude != null) && (
              <a className="small" target="_blank" rel="noreferrer" href={p.maps_url || `https://www.google.com/maps/search/?api=1&query=${p.latitude},${p.longitude}`}>Open in Maps ↗</a>
            )}
            {p.description && <p className="small pre">{p.description}</p>}
            {p.notes && <p className="small muted pre">{p.notes}</p>}
            <AttachedPhotos owner="PLACE" ownerId={p.id} takenAt={p.visit_date ? `${p.visit_date}T12:00` : undefined} />
            {canEdit && (
              <div className="card-actions">
                <button className="link" onClick={() => setEditing(p)}>Edit</button>
                <ActionButton
                  className="link danger"
                  confirm={`Delete ${p.name}?`}
                  onClick={async () => {
                    await softDelete('places', [p.id])
                    await deletePhotos(photos.filter((x) => x.owner_type === 'PLACE' && x.owner_id === p.id))
                    refresh('places', 'trip_photos')
                  }}
                >
                  Delete
                </ActionButton>
              </div>
            )}
          </div>
        ))}
      </div>
      {editing && (
        <Modal title={editing === 'new' ? 'New place' : 'Edit place'} onClose={() => setEditing(null)} wide>
          <RecordForm
            fields={FIELDS}
            initial={pick(editing === 'new' ? null : editing, { ...DEFAULTS, visit_date: newDate ?? '' })}
            onCancel={() => setEditing(null)}
            onSubmit={async (v) => {
              const old = editing === 'new' ? null : editing
              const patch: Record<string, unknown> = { ...v }
              // Never ask for coordinates: take them from the map link, or let the phone find them.
              const fromLink = coordsFromMapsUrl(String(v.maps_url ?? ''))
              const moved = !old || old.address !== v.address || old.maps_url !== v.maps_url
              if (fromLink) Object.assign(patch, fromLink)
              else if (moved) Object.assign(patch, { latitude: null, longitude: null })
              await saveTripRow('places', trip.id, old, patch)
              refresh('places')
              setEditing(null)
            }}
          />
        </Modal>
      )}
    </div>
  )
}
