import { useState } from 'react'
import { AttachedPhotos, deletePhotos } from '../../components/Attachments'
import { RecordForm, type FieldSpec } from '../../components/RecordForm'
import { ActionButton, Chip, Empty, Modal } from '../../components/ui'
import { softDelete, softDeleteWhere, upsertRows, useTripRows } from '../../lib/db'
import { dateTime, nowLocal, todayIso } from '../../lib/format'
import { ids } from '../../lib/ids'
import { pick, saveTripRow } from '../../lib/rows'
import { must, supabase } from '../../lib/supabase'
import { useRefresh, useTripCtx } from '../../lib/trip'
import { MOOD, type DiaryEntry, type DiaryTag, type Photo } from '../../lib/types'
import { useNewFromUrl } from './TodayPage'

const FIELDS: FieldSpec[] = [
  { key: 'title', label: 'Title', required: true, wide: true },
  { key: 'date_time', label: 'When', type: 'datetime', required: true },
  { key: 'mood', label: 'Mood', type: 'select', options: MOOD, nullable: true },
  { key: 'location', label: 'Where', wide: true },
  { key: 'body', label: 'Story', type: 'textarea' },
  { key: 'tags', label: 'Tags', placeholder: 'sunset, food, friends', hint: 'Separate with commas', wide: true },
]

export default function DiaryTab() {
  const { trip, canEdit } = useTripCtx()
  const refresh = useRefresh()
  const rows = useTripRows<DiaryEntry>('diary_entries', trip.id)
  const tags = useTripRows<DiaryTag>('diary_entry_tags', trip.id).data ?? []
  const photos = useTripRows<Photo>('trip_photos', trip.id).data ?? []
  const [editing, setEditing] = useState<DiaryEntry | 'new' | null>(null)
  const [newAt, setNewAt] = useState<string | null>(null)
  useNewFromUrl((date) => {
    if (!canEdit) return
    setNewAt(date ? (date === todayIso() ? nowLocal() : `${date}T20:00`) : null)
    setEditing('new')
  })
  const list = [...(rows.data ?? [])].sort((a, b) => b.date_time.localeCompare(a.date_time))
  const tagsOf = (id: string) => tags.filter((t) => t.entry_id === id).map((t) => t.tag_name)
  const start = nowLocal() > `${trip.end_date}T23:59` || nowLocal() < trip.start_date ? `${trip.start_date}T20:00` : nowLocal()

  return (
    <div>
      <div className="tab-head">
        <h2>Diary</h2>
        {canEdit && <button className="btn btn-primary" onClick={() => { setNewAt(null); setEditing('new') }}>+ New entry</button>}
      </div>
      {rows.isSuccess && list.length === 0 && <Empty icon="📔" title="No diary entries yet">Write the day down while it's fresh — it's much easier on a keyboard.</Empty>}
      <div className="stack">
        {list.map((e) => (
          <article key={e.id} className="card diary">
            <div className="row between wrap">
              <div>
                <h3 className="card-title serif">{e.title}</h3>
                <div className="muted small">{dateTime(e.date_time)}{e.location && ` · ${e.location}`}{e.mood && ` · ${MOOD[e.mood]}`}</div>
              </div>
            </div>
            {e.body && <p className="pre diary-body">{e.body}</p>}
            {tagsOf(e.id).length > 0 && <div className="row gap-s wrap">{tagsOf(e.id).map((t) => <Chip key={t}>#{t}</Chip>)}</div>}
            <AttachedPhotos owner="DIARY" ownerId={e.id} takenAt={e.date_time} />
            {canEdit && (
              <div className="card-actions">
                <button className="link" onClick={() => setEditing(e)}>Edit</button>
                <ActionButton
                  className="link danger"
                  confirm={`Delete "${e.title}"?`}
                  onClick={async () => {
                    await softDelete('diary_entries', [e.id])
                    await softDeleteWhere('diary_entry_tags', 'entry_id', [e.id])
                    await deletePhotos(photos.filter((p) => p.owner_type === 'DIARY' && p.owner_id === e.id))
                    refresh('diary_entries', 'diary_entry_tags', 'trip_photos')
                  }}
                >
                  Delete
                </ActionButton>
              </div>
            )}
          </article>
        ))}
      </div>
      {editing && (
        <Modal title={editing === 'new' ? 'New diary entry' : 'Edit entry'} onClose={() => setEditing(null)} wide>
          <RecordForm
            fields={FIELDS}
            initial={{
              ...pick(editing === 'new' ? null : editing, { title: '', date_time: newAt ?? start, mood: '', location: '', body: '' }),
              tags: editing === 'new' ? '' : tagsOf(editing.id).join(', '),
            }}
            onCancel={() => setEditing(null)}
            onSubmit={async (v) => {
              const { tags: tagText, ...entry } = v
              const old = editing === 'new' ? null : editing
              const now = Date.now()
              const id = await saveTripRow('diary_entries', trip.id, old, { ...entry, updated_at: now }, { created_at: now })
              await saveTags(trip.id, id, String(tagText ?? ''))
              refresh('diary_entries', 'diary_entry_tags')
              setEditing(null)
            }}
          />
          {editing === 'new' && <p className="muted small">Add photos from the entry once it's saved.</p>}
        </Modal>
      )}
    </div>
  )
}

/** Makes the entry's tags exactly the comma-separated names, with the phone's derived ids. */
async function saveTags(tripId: string, entryId: string, text: string) {
  const names = text.split(',').map((t) => t.trim().replace(/^#/, '')).filter(Boolean)
  const unique = names.filter((n, i) => names.findIndex((m) => m.toLowerCase() === n.toLowerCase()) === i)
  const wanted = unique.map((n) => ({ id: ids.entryTag(entryId, n), trip_id: tripId, entry_id: entryId, tag_name: n }))
  const current = must(await supabase.from('diary_entry_tags').select('id').eq('entry_id', entryId).eq('deleted', false)) as { id: string }[]
  const keep = new Set(wanted.map((w) => w.id))
  await softDelete('diary_entry_tags', current.map((c) => c.id).filter((i) => !keep.has(i)))
  await upsertRows('diary_entry_tags', wanted)
}
