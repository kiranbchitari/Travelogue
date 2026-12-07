import { useState } from 'react'
import { AttachedDocuments } from '../../components/Attachments'
import { RecordForm, type FieldSpec } from '../../components/RecordForm'
import { ActionButton, Chip, Empty, Modal } from '../../components/ui'
import { softDelete, softDeleteWhere, useTripRows } from '../../lib/db'
import { dateTime, money } from '../../lib/format'
import { removeFiles } from '../../lib/media'
import { pick, saveTripRow } from '../../lib/rows'
import { useRefresh, useTripCtx } from '../../lib/trip'
import { BOOKING_EMOJI, BOOKING_TYPE, PAYMENT_STATUS, type Booking, type TripDocument } from '../../lib/types'

const FIELDS: FieldSpec[] = [
  { key: 'title', label: 'Title', required: true, placeholder: 'e.g. Mumbai → Goa flight', wide: true },
  { key: 'type', label: 'Type', type: 'select', options: BOOKING_TYPE },
  { key: 'provider', label: 'Provider', placeholder: 'Airline, operator, website' },
  { key: 'reference', label: 'Booking reference / PNR' },
  { key: 'payment_status', label: 'Payment', type: 'select', options: PAYMENT_STATUS },
  { key: 'from_place', label: 'From' },
  { key: 'to_place', label: 'To' },
  { key: 'departure', label: 'Departure', type: 'datetime' },
  { key: 'arrival', label: 'Arrival', type: 'datetime' },
  { key: 'amount', label: 'Amount', type: 'number' },
  { key: 'currency', label: 'Currency', type: 'currency' },
  { key: 'notes', label: 'Notes', type: 'textarea' },
]

export default function BookingsTab() {
  const { trip, canEdit } = useTripCtx()
  const refresh = useRefresh()
  const rows = useTripRows<Booking>('bookings', trip.id)
  const docs = useTripRows<TripDocument>('documents', trip.id).data ?? []
  const [editing, setEditing] = useState<Booking | 'new' | null>(null)
  const list = [...(rows.data ?? [])].sort((a, b) => (a.departure ?? '9999').localeCompare(b.departure ?? '9999'))
  const defaults = {
    title: '', type: 'FLIGHT', provider: '', reference: '', payment_status: 'PAID', from_place: '', to_place: '',
    departure: '', arrival: '', amount: '', currency: trip.currency, notes: '',
  }

  return (
    <div>
      <div className="tab-head">
        <h2>Bookings</h2>
        {canEdit && <button className="btn btn-primary" onClick={() => setEditing('new')}>+ Add booking</button>}
      </div>
      {rows.isSuccess && list.length === 0 && <Empty icon="🎫" title="No bookings yet">Flights, trains, buses, ferries and tickets, with the PDFs attached.</Empty>}
      <div className="stack">
        {list.map((b) => (
          <div key={b.id} className="card">
            <div className="row between wrap">
              <div className="row gap-s">
                <span className="big-emoji">{BOOKING_EMOJI[b.type] ?? '📄'}</span>
                <div>
                  <strong>{b.title}</strong>
                  <div className="muted small">
                    {[BOOKING_TYPE[b.type], b.provider, b.reference && `Ref ${b.reference}`].filter(Boolean).join(' · ')}
                  </div>
                </div>
              </div>
              <div className="row gap-s">
                {b.amount > 0 && <strong>{money(b.amount, b.currency)}</strong>}
                <Chip tone={b.payment_status === 'PAID' ? 'green' : b.payment_status === 'REFUNDED' ? 'grey' : 'amber'}>{PAYMENT_STATUS[b.payment_status]}</Chip>
              </div>
            </div>
            {(b.from_place || b.to_place || b.departure) && (
              <div className="route">
                <div><div className="small muted">From</div>{b.from_place || '—'}<div className="small">{dateTime(b.departure)}</div></div>
                <span className="route-arrow">→</span>
                <div><div className="small muted">To</div>{b.to_place || '—'}<div className="small">{dateTime(b.arrival)}</div></div>
              </div>
            )}
            {b.notes && <p className="small pre">{b.notes}</p>}
            <AttachedDocuments owner="BOOKING" ownerId={b.id} />
            {canEdit && (
              <div className="card-actions">
                <button className="link" onClick={() => setEditing(b)}>Edit</button>
                <ActionButton
                  className="link danger"
                  confirm={`Delete ${b.title} and its attachments?`}
                  onClick={async () => {
                    const mine = docs.filter((d) => d.owner_type === 'BOOKING' && d.owner_id === b.id)
                    await softDelete('bookings', [b.id])
                    await softDeleteWhere('documents', 'id', mine.map((d) => d.id))
                    await removeFiles(mine.map((d) => d.relative_path))
                    refresh('bookings', 'documents')
                  }}
                >
                  Delete
                </ActionButton>
              </div>
            )}
          </div>
        ))}
      </div>
      <h3 className="subhead">Trip documents</h3>
      <p className="muted small">Visas, insurance, passports — anything not tied to one booking.</p>
      <AttachedDocuments owner="TRIP" ownerId={null} />
      {editing && (
        <Modal title={editing === 'new' ? 'New booking' : 'Edit booking'} onClose={() => setEditing(null)} wide>
          <RecordForm
            fields={FIELDS}
            initial={pick(editing === 'new' ? null : editing, defaults)}
            onCancel={() => setEditing(null)}
            onSubmit={async (v) => {
              await saveTripRow('bookings', trip.id, editing === 'new' ? null : editing, { ...v, currency: String(v.currency || trip.currency) })
              refresh('bookings')
              setEditing(null)
            }}
          />
          {editing !== 'new' && <p className="muted small">Attach tickets from the booking's card.</p>}
        </Modal>
      )}
    </div>
  )
}
