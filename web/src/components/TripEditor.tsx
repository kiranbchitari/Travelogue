import { useState } from 'react'
import { useUid } from '../lib/auth'
import { ensureItineraryDays, insertRows, updateRow } from '../lib/db'
import { statusFor, todayIso } from '../lib/format'
import { newId } from '../lib/ids'
import { removeFiles, uploadImage } from '../lib/media'
import { pick } from '../lib/rows'
import { setTripTravellers, useAllTravellers, useRefresh } from '../lib/trip'
import { TRAVEL_TYPE, TRIP_STATUS, type Traveller, type Trip } from '../lib/types'
import { RecordForm, type FieldSpec } from './RecordForm'
import { Modal } from './ui'

const FIELDS: FieldSpec[] = [
  { key: 'name', label: 'Trip name', required: true, placeholder: 'e.g. Goa with college friends', wide: true },
  { key: 'destination', label: 'Destination', placeholder: 'City or region' },
  { key: 'country', label: 'Country' },
  { key: 'start_date', label: 'Start date', type: 'date', required: true },
  { key: 'end_date', label: 'End date', type: 'date', required: true },
  { key: 'travel_type', label: 'Travel type', type: 'select', options: TRAVEL_TYPE },
  { key: 'status', label: 'Status', type: 'select', options: TRIP_STATUS },
  { key: 'currency', label: 'Currency', type: 'currency', required: true },
  { key: 'budget', label: 'Budget', type: 'number', placeholder: '0' },
  { key: 'description', label: 'Description', type: 'textarea' },
  { key: 'notes', label: 'Notes', type: 'textarea' },
]

/** Creates or edits a trip the way the phone's TripRepository.save does. */
export function TripEditor({
  trip, travellers, onClose, onSaved, initialDates,
}: {
  trip?: Trip
  travellers?: Traveller[]
  onClose: () => void
  onSaved?: (id: string) => void
  /** Dates a new trip starts with (from the holiday planner's "Plan trip"). */
  initialDates?: { start: string; end: string }
}) {
  const uid = useUid()
  const known = useAllTravellers().data ?? []
  const refresh = useRefresh()
  const [names, setNames] = useState<string[]>(travellers?.map((t) => t.name) ?? [])
  const [cover, setCover] = useState<File | null>(null)
  const [removeCover, setRemoveCover] = useState(false)
  const today = todayIso()

  const initial = pick(trip, {
    name: '', destination: '', country: '', start_date: initialDates?.start ?? today, end_date: initialDates?.end ?? initialDates?.start ?? today,
    travel_type: 'PERSONAL', status: initialDates ? statusFor(initialDates.start, initialDates.end) : 'UPCOMING', currency: 'INR', budget: '', description: '', notes: '',
  })

  return (
    <Modal title={trip ? 'Edit trip' : 'New trip'} onClose={onClose} wide>
      <RecordForm
        fields={FIELDS}
        initial={initial}
        submitLabel={trip ? 'Save trip' : 'Create trip'}
        onCancel={onClose}
        validate={(v) => (String(v.end_date) < String(v.start_date) ? 'The trip ends before it starts' : null)}
        extra={(v, set) => (
          <>
            <TravellerNames names={names} setNames={setNames} />
            <div className="field field-wide">
              <span className="field-label">Cover photo</span>
              <div className="row gap">
                <input type="file" accept="image/*" onChange={(e) => { setCover(e.target.files?.[0] ?? null); setRemoveCover(false) }} />
                {trip?.cover_path && !cover && (
                  <label className="row gap-s small">
                    <input type="checkbox" checked={removeCover} onChange={(e) => setRemoveCover(e.target.checked)} /> Remove the current cover
                  </label>
                )}
              </div>
            </div>
            {!trip && v.start_date && v.end_date && String(v.status) !== statusFor(String(v.start_date), String(v.end_date)) && (
              <button type="button" className="link small" onClick={() => set('status', statusFor(String(v.start_date), String(v.end_date)))}>
                Set status from the dates ({TRIP_STATUS[statusFor(String(v.start_date), String(v.end_date))]})
              </button>
            )}
          </>
        )}
        onSubmit={async (v) => {
          const id = trip?.id ?? newId()
          const now = Date.now()
          const row = {
            name: v.name, destination: v.destination, country: v.country, start_date: v.start_date, end_date: v.end_date,
            travel_type: v.travel_type, status: v.status, currency: String(v.currency || 'INR').toUpperCase(),
            budget: v.budget ?? 0, description: v.description, notes: v.notes, updated_at: now,
            traveller_count: Math.max(trip?.traveller_count ?? 1, names.filter((n) => n.trim()).length, 1),
          }
          if (trip) await updateRow('trips', id, row)
          // The trip has to exist before its folder in Storage accepts files.
          else await insertRows('trips', [{ ...row, id, owner_id: uid, created_at: now, archived: false }])

          if (cover) {
            const img = await uploadImage(cover, id, 'cover')
            await updateRow('trips', id, { cover_path: img.path, cover_focus_x: 0.5, cover_focus_y: 0.5, cover_zoom: 1 })
            if (trip?.cover_path) await removeFiles([trip.cover_path])
          } else if (removeCover && trip?.cover_path) {
            await updateRow('trips', id, { cover_path: null, cover_focus_x: 0.5, cover_focus_y: 0.5, cover_zoom: 1 })
            await removeFiles([trip.cover_path])
          }
          await setTripTravellers(uid, id, names, known)
          await ensureItineraryDays(id, String(v.start_date), String(v.end_date))
          refresh('trips', 'trip_travellers', 'travellers', 'itinerary_days', 'trip_members')
          onSaved?.(id)
          onClose()
        }}
      />
    </Modal>
  )
}

/** Names of the people travelling, as chips; new names become travellers on save. */
export function TravellerNames({ names, setNames }: { names: string[]; setNames: (n: string[]) => void }) {
  const [draft, setDraft] = useState('')
  const known = useAllTravellers().data ?? []
  const add = () => {
    const n = draft.trim()
    if (n && !names.some((m) => m.toLowerCase() === n.toLowerCase())) setNames([...names, n])
    setDraft('')
  }
  return (
    <div className="field field-wide">
      <span className="field-label">Travellers</span>
      <div className="chips-input">
        {names.map((n) => (
          <span key={n} className="chip">
            {n}
            <button type="button" onClick={() => setNames(names.filter((m) => m !== n))} aria-label={`Remove ${n}`}>✕</button>
          </span>
        ))}
        <input
          list="known-travellers"
          value={draft}
          placeholder="Add a name and press Enter"
          onChange={(e) => setDraft(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' || e.key === ',') {
              e.preventDefault()
              add()
            }
          }}
          onBlur={add}
        />
        <datalist id="known-travellers">{known.map((t) => <option key={t.id} value={t.name} />)}</datalist>
      </div>
      <span className="field-hint">Used for who paid and for splitting expenses.</span>
    </div>
  )
}
