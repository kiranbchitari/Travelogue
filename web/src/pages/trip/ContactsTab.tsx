import { useState } from 'react'
import { RecordForm, type FieldSpec } from '../../components/RecordForm'
import { ActionButton, Chip, Empty, Modal } from '../../components/ui'
import { softDelete, useTripRows } from '../../lib/db'
import { pick, saveTripRow } from '../../lib/rows'
import { useRefresh, useTripCtx } from '../../lib/trip'
import { CONTACT_TYPE, type Contact } from '../../lib/types'

const FIELDS: FieldSpec[] = [
  { key: 'name', label: 'Name', required: true },
  { key: 'type', label: 'Type', type: 'select', options: CONTACT_TYPE },
  { key: 'phone', label: 'Phone', placeholder: '+91 …' },
  { key: 'whatsapp', label: 'WhatsApp', placeholder: 'If different from the phone' },
  { key: 'associated_with', label: 'Associated with', placeholder: 'Hotel, tour, booking…' },
  { key: 'address', label: 'Address' },
  { key: 'description', label: 'Description', type: 'textarea' },
  { key: 'notes', label: 'Notes', type: 'textarea' },
]
const DEFAULTS = { name: '', type: 'OTHER', phone: '', whatsapp: '', associated_with: '', address: '', description: '', notes: '' }

const digits = (s: string) => s.replace(/[^\d+]/g, '')

export default function ContactsTab() {
  const { trip, canEdit } = useTripCtx()
  const refresh = useRefresh()
  const rows = useTripRows<Contact>('contacts', trip.id)
  const [editing, setEditing] = useState<Contact | 'new' | null>(null)
  const list = [...(rows.data ?? [])].sort((a, b) => a.name.localeCompare(b.name))

  return (
    <div>
      <div className="tab-head">
        <h2>Contacts</h2>
        {canEdit && <button className="btn btn-primary" onClick={() => setEditing('new')}>+ Add contact</button>}
      </div>
      {rows.isSuccess && list.length === 0 && <Empty icon="📇" title="No contacts yet">Drivers, guides, hotel desks — keep their numbers here.</Empty>}
      <div className="card-grid">
        {list.map((c) => (
          <div key={c.id} className="card">
            <div className="row between">
              <strong>{c.name}</strong>
              <Chip>{CONTACT_TYPE[c.type] ?? c.type}</Chip>
            </div>
            {c.associated_with && <div className="muted small">{c.associated_with}</div>}
            <div className="row gap-s wrap">
              {c.phone && <a className="btn btn-small" href={`tel:${digits(c.phone)}`}>📞 {c.phone}</a>}
              {(c.whatsapp || c.phone) && (
                <a className="btn btn-small" target="_blank" rel="noreferrer" href={`https://wa.me/${digits(c.whatsapp || c.phone).replace('+', '')}`}>WhatsApp</a>
              )}
            </div>
            {c.address && <div className="small">{c.address}</div>}
            {c.description && <p className="small pre">{c.description}</p>}
            {c.notes && <p className="small muted pre">{c.notes}</p>}
            {canEdit && (
              <div className="card-actions">
                <button className="link" onClick={() => setEditing(c)}>Edit</button>
                <ActionButton className="link danger" confirm={`Delete ${c.name}?`} onClick={async () => { await softDelete('contacts', [c.id]); refresh('contacts') }}>Delete</ActionButton>
              </div>
            )}
          </div>
        ))}
      </div>
      {editing && (
        <Modal title={editing === 'new' ? 'New contact' : 'Edit contact'} onClose={() => setEditing(null)} wide>
          <RecordForm
            fields={FIELDS}
            initial={pick(editing === 'new' ? null : editing, DEFAULTS)}
            onCancel={() => setEditing(null)}
            onSubmit={async (v) => {
              await saveTripRow('contacts', trip.id, editing === 'new' ? null : editing, v)
              refresh('contacts')
              setEditing(null)
            }}
          />
        </Modal>
      )}
    </div>
  )
}
