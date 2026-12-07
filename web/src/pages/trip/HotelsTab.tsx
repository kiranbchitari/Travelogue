import { useState } from 'react'
import { useNewFromUrl } from './TodayPage'
import { AttachedPhotos, deletePhotos } from '../../components/Attachments'
import { RecordForm, type FieldSpec } from '../../components/RecordForm'
import { ActionButton, Chip, Empty, Modal, Stars } from '../../components/ui'
import { addDays, softDelete, useTripRows } from '../../lib/db'
import { dateRange, money, nights } from '../../lib/format'
import { pick, saveTripRow } from '../../lib/rows'
import { useRefresh, useTripCtx } from '../../lib/trip'
import { PAYMENT_STATUS, type Hotel, type HotelReview, type Photo } from '../../lib/types'

const FIELDS: FieldSpec[] = [
  { key: 'name', label: 'Name', required: true, wide: true },
  { key: 'check_in', label: 'Check-in', type: 'date', required: true },
  { key: 'check_out', label: 'Check-out', type: 'date', required: true },
  { key: 'address', label: 'Address', wide: true },
  { key: 'room_type', label: 'Room type' },
  { key: 'phone', label: 'Phone' },
  { key: 'booking_platform', label: 'Booked on', placeholder: 'Booking.com, direct…' },
  { key: 'booking_reference', label: 'Booking reference' },
  { key: 'price_per_night', label: 'Price per night', type: 'number' },
  { key: 'total_price', label: 'Total price', type: 'number' },
  { key: 'currency', label: 'Currency', type: 'currency' },
  { key: 'payment_status', label: 'Payment', type: 'select', options: PAYMENT_STATUS },
  { key: 'amenities', label: 'Amenities', placeholder: 'Pool, Breakfast, Wi-Fi', hint: 'Separate with commas', wide: true },
]

const REVIEW_FIELDS: FieldSpec[] = [
  { key: 'overallRating', label: 'Overall', type: 'rating' },
  { key: 'cleanlinessRating', label: 'Cleanliness', type: 'rating' },
  { key: 'locationRating', label: 'Location', type: 'rating' },
  { key: 'serviceRating', label: 'Service', type: 'rating' },
  { key: 'valueRating', label: 'Value for money', type: 'rating' },
  { key: 'wouldStayAgain', label: 'Would stay again?', type: 'tristate' },
  { key: 'review', label: 'Review', type: 'textarea' },
  { key: 'pros', label: 'Pros', type: 'textarea' },
  { key: 'cons', label: 'Cons', type: 'textarea' },
]

const EMPTY_REVIEW: HotelReview = {
  overallRating: 0, cleanlinessRating: 0, locationRating: 0, serviceRating: 0, valueRating: 0,
  review: '', pros: '', cons: '', wouldStayAgain: null,
}

export default function HotelsTab() {
  const { trip, canEdit } = useTripCtx()
  const refresh = useRefresh()
  const rows = useTripRows<Hotel>('hotels', trip.id)
  const photos = useTripRows<Photo>('trip_photos', trip.id).data ?? []
  const [editing, setEditing] = useState<Hotel | 'new' | null>(null)
  const [newDate, setNewDate] = useState<string | null>(null)
  useNewFromUrl((date) => {
    if (!canEdit) return
    setNewDate(date)
    setEditing('new')
  })
  const [reviewing, setReviewing] = useState<Hotel | null>(null)
  const list = [...(rows.data ?? [])].sort((a, b) => a.check_in.localeCompare(b.check_in))
  const defaults = {
    name: '', check_in: trip.start_date, check_out: trip.end_date, address: '', room_type: '', phone: '',
    booking_platform: '', booking_reference: '', price_per_night: '', total_price: '', currency: trip.currency,
    payment_status: 'PAID', amenities: '',
  }

  return (
    <div>
      <div className="tab-head">
        <h2>Stays</h2>
        {canEdit && <button className="btn btn-primary" onClick={() => { setNewDate(null); setEditing('new') }}>+ Add stay</button>}
      </div>
      {rows.isSuccess && list.length === 0 && <Empty icon="🏨" title="No stays yet">Hotels, homestays and rentals, with a review once you've been.</Empty>}
      <div className="stack">
        {list.map((h) => {
          const r = { ...EMPTY_REVIEW, ...h.review }
          return (
            <div key={h.id} className="card">
              <div className="row between wrap">
                <div>
                  <strong className="card-title">{h.name}</strong>
                  <div className="muted small">{dateRange(h.check_in, h.check_out)} · {nights(h.check_in, h.check_out)} nights{h.room_type && ` · ${h.room_type}`}</div>
                </div>
                <div className="row gap-s">
                  {h.total_price > 0 && <strong>{money(h.total_price, h.currency)}</strong>}
                  <Chip tone={h.payment_status === 'PAID' ? 'green' : 'amber'}>{PAYMENT_STATUS[h.payment_status]}</Chip>
                </div>
              </div>
              {h.address && <div className="small">📍 {h.address}</div>}
              <div className="small muted">
                {[h.booking_platform && `Booked on ${h.booking_platform}`, h.booking_reference && `Ref ${h.booking_reference}`, h.phone && `☎ ${h.phone}`].filter(Boolean).join(' · ')}
              </div>
              {h.amenities && <div className="row gap-s wrap">{h.amenities.split(',').map((a) => a.trim()).filter(Boolean).map((a) => <Chip key={a}>{a}</Chip>)}</div>}
              {r.overallRating > 0 || r.review ? (
                <div className="review">
                  <Stars value={r.overallRating} />
                  {r.wouldStayAgain != null && <span className="small muted"> · {r.wouldStayAgain ? 'Would stay again' : "Wouldn't stay again"}</span>}
                  {r.review && <p className="small pre">{r.review}</p>}
                  {(r.pros || r.cons) && <p className="small">{r.pros && <>👍 {r.pros} </>}{r.cons && <>👎 {r.cons}</>}</p>}
                </div>
              ) : null}
              <AttachedPhotos owner="HOTEL" ownerId={h.id} takenAt={`${h.check_in}T12:00`} />
              {canEdit && (
                <div className="card-actions">
                  <button className="link" onClick={() => setEditing(h)}>Edit</button>
                  <button className="link" onClick={() => setReviewing(h)}>{r.overallRating ? 'Edit review' : 'Write a review'}</button>
                  <ActionButton
                    className="link danger"
                    confirm={`Delete ${h.name}?`}
                    onClick={async () => {
                      await softDelete('hotels', [h.id])
                      await deletePhotos(photos.filter((p) => p.owner_type === 'HOTEL' && p.owner_id === h.id))
                      refresh('hotels', 'trip_photos')
                    }}
                  >
                    Delete
                  </ActionButton>
                </div>
              )}
            </div>
          )
        })}
      </div>
      {editing && (
        <Modal title={editing === 'new' ? 'New stay' : 'Edit stay'} onClose={() => setEditing(null)} wide>
          <RecordForm
            fields={FIELDS}
            initial={pick(editing === 'new' ? null : editing, newDate ? { ...defaults, check_in: newDate, check_out: addDays(newDate, 1) } : defaults)}
            onCancel={() => setEditing(null)}
            validate={(v) => (String(v.check_out) < String(v.check_in) ? 'Check-out is before check-in' : null)}
            onSubmit={async (v) => {
              await saveTripRow('hotels', trip.id, editing === 'new' ? null : editing, { ...v, currency: String(v.currency || trip.currency) }, {
                created_at: Date.now(), review: EMPTY_REVIEW,
              })
              refresh('hotels')
              setEditing(null)
            }}
          />
        </Modal>
      )}
      {reviewing && (
        <Modal title={`Review · ${reviewing.name}`} onClose={() => setReviewing(null)} wide>
          <RecordForm
            fields={REVIEW_FIELDS}
            initial={{ ...EMPTY_REVIEW, ...reviewing.review }}
            onCancel={() => setReviewing(null)}
            onSubmit={async (v) => {
              const review = { ...EMPTY_REVIEW, ...reviewing.review, ...v }
              await saveTripRow('hotels', trip.id, reviewing, { review })
              refresh('hotels')
              setReviewing(null)
            }}
          />
        </Modal>
      )}
    </div>
  )
}
