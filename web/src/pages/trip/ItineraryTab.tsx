import { useState } from 'react'
import { RecordForm, type FieldSpec } from '../../components/RecordForm'
import { ActionButton, Chip, Empty, Modal } from '../../components/ui'
import { dayFor, ensureItineraryDays, softDelete, updateRow, useTripRows } from '../../lib/db'
import { day, money, nights, time, todayIso } from '../../lib/format'
import { removeFiles, uploadImage, urlFor, useSignedUrls } from '../../lib/media'
import { pick, saveTripRow } from '../../lib/rows'
import { useRefresh, useTripCtx } from '../../lib/trip'
import { ACTIVITY_STATUS, type Activity, type ItineraryDay } from '../../lib/types'
import { useNewFromUrl } from './TodayPage'

const DAY_FIELDS: FieldSpec[] = [
  { key: 'title', label: 'Title', placeholder: 'e.g. North Goa beaches', wide: true },
  { key: 'notes', label: 'Notes', type: 'textarea' },
]

export default function ItineraryTab() {
  const { trip, canEdit } = useTripCtx()
  const refresh = useRefresh()
  const days = useTripRows<ItineraryDay>('itinerary_days', trip.id)
  const acts = useTripRows<Activity>('itinerary_activities', trip.id).data ?? []
  const [editDay, setEditDay] = useState<ItineraryDay | null>(null)
  const [editAct, setEditAct] = useState<{ act: Activity | null; dayId: string } | null>(null)
  const list = [...(days.data ?? [])].sort((a, b) => a.date.localeCompare(b.date))
  const photos = useSignedUrls(acts.map((a) => a.photo_path)).data
  const ofDay = (id: string) =>
    acts.filter((a) => a.day_id === id).sort((a, b) => a.sort_order - b.sort_order || (a.start_time ?? '').localeCompare(b.start_time ?? ''))

  // "?new=1&date=…" from Trip mode: a new activity on that day, making the trip's days first if needed.
  useNewFromUrl(async (date) => {
    if (!canEdit) return
    const today = todayIso()
    const target = date ?? (today < trip.start_date ? trip.start_date : today > trip.end_date ? trip.end_date : today)
    let id = list.find((d) => d.date === target)?.id
    if (!id) {
      if (list.length === 0) await ensureItineraryDays(trip.id, trip.start_date, trip.end_date)
      id = await dayFor(trip.id, target)
      refresh('itinerary_days')
    }
    setEditAct({ act: null, dayId: id })
  }, days.isSuccess)

  async function move(a: Activity, dir: -1 | 1) {
    const same = ofDay(a.day_id)
    const i = same.findIndex((x) => x.id === a.id)
    const j = i + dir
    if (j < 0 || j >= same.length) return
    const reordered = [...same]
    ;[reordered[i], reordered[j]] = [reordered[j]!, reordered[i]!]
    await Promise.all(reordered.map((x, k) => (x.sort_order === k ? null : updateRow('itinerary_activities', x.id, { sort_order: k }))))
    refresh('itinerary_activities')
  }

  return (
    <div>
      <div className="tab-head">
        <h2>Itinerary</h2>
      </div>
      {days.isSuccess && list.length === 0 && (
        <Empty icon="🗓️" title="No days yet">
          {canEdit && (
            <ActionButton className="btn" onClick={async () => { await ensureItineraryDays(trip.id, trip.start_date, trip.end_date); refresh('itinerary_days') }}>
              Make a day for each date of the trip
            </ActionButton>
          )}
        </Empty>
      )}
      <div className="timeline">
        {list.map((d) => {
          const n = nights(trip.start_date, d.date) + 1
          const inTrip = d.date >= trip.start_date && d.date <= trip.end_date
          const items = ofDay(d.id)
          const spent = items.reduce((s, a) => s + (a.actual_cost ?? 0), 0)
          return (
            <section key={d.id} className="day">
              <div className="day-head">
                <div>
                  <div className="day-label">{inTrip ? `Day ${n}` : 'Outside the trip'}</div>
                  <h3>{day(d.date)}{d.title && <span className="day-title"> · {d.title}</span>}</h3>
                  {d.notes && <p className="small muted pre">{d.notes}</p>}
                </div>
                <div className="row gap-s">
                  {spent > 0 && <span className="small muted">{money(spent, trip.currency)} spent</span>}
                  {canEdit && <button className="link" onClick={() => setEditDay(d)}>Edit day</button>}
                  {canEdit && <button className="btn btn-small" onClick={() => setEditAct({ act: null, dayId: d.id })}>+ Activity</button>}
                </div>
              </div>
              {items.length === 0 && <div className="muted small day-empty">Nothing planned.</div>}
              <ol className="activities">
                {items.map((a, i) => (
                  <li key={a.id} className={`activity status-${a.status.toLowerCase()}`}>
                    <div className="activity-time">{a.start_time ? time(a.start_time) : ''}{a.end_time && <><br /><span className="muted">{time(a.end_time)}</span></>}</div>
                    <div className="activity-body">
                      <div className="row between wrap">
                        <strong>{a.name}</strong>
                        <div className="row gap-s">
                          {a.status !== 'PLANNED' && <Chip tone={a.status === 'COMPLETED' ? 'green' : 'grey'}>{ACTIVITY_STATUS[a.status]}</Chip>}
                          {(a.actual_cost ?? a.estimated_cost) != null && (
                            <span className="small">{money(a.actual_cost ?? a.estimated_cost!, trip.currency)}{a.actual_cost == null && ' est.'}</span>
                          )}
                        </div>
                      </div>
                      {a.location && <div className="small muted">📍 {a.location}</div>}
                      {a.description && <p className="small pre">{a.description}</p>}
                      {a.notes && <p className="small muted pre">{a.notes}</p>}
                      {a.photo_path && urlFor(photos, a.photo_path) && <img className="activity-photo" src={urlFor(photos, a.photo_path)} alt="" />}
                      {canEdit && (
                        <div className="card-actions">
                          {a.status !== 'COMPLETED' && (
                            <ActionButton className="link" onClick={async () => { await updateRow('itinerary_activities', a.id, { status: 'COMPLETED' }); refresh('itinerary_activities') }}>Mark done</ActionButton>
                          )}
                          <button className="link" onClick={() => setEditAct({ act: a, dayId: d.id })}>Edit</button>
                          <button className="link" disabled={i === 0} onClick={() => move(a, -1)}>↑</button>
                          <button className="link" disabled={i === items.length - 1} onClick={() => move(a, 1)}>↓</button>
                          <ActionButton
                            className="link danger"
                            confirm={`Delete ${a.name}?`}
                            onClick={async () => { await softDelete('itinerary_activities', [a.id]); await removeFiles([a.photo_path]); refresh('itinerary_activities') }}
                          >
                            Delete
                          </ActionButton>
                        </div>
                      )}
                    </div>
                  </li>
                ))}
              </ol>
            </section>
          )
        })}
      </div>

      {editDay && (
        <Modal title={`Edit ${day(editDay.date)}`} onClose={() => setEditDay(null)}>
          <RecordForm
            fields={DAY_FIELDS}
            initial={pick(editDay, { title: '', notes: '' })}
            onCancel={() => setEditDay(null)}
            onSubmit={async (v) => { await updateRow('itinerary_days', editDay.id, v); refresh('itinerary_days'); setEditDay(null) }}
          />
        </Modal>
      )}
      {editAct && <ActivityEditor days={list} act={editAct.act} dayId={editAct.dayId} count={ofDay(editAct.dayId).length} onClose={() => setEditAct(null)} />}
    </div>
  )
}

function ActivityEditor({
  days, act, dayId, count, onClose,
}: { days: ItineraryDay[]; act: Activity | null; dayId: string; count: number; onClose: () => void }) {
  const { trip } = useTripCtx()
  const refresh = useRefresh()
  const [photo, setPhoto] = useState<File | null>(null)
  const fields: FieldSpec[] = [
    { key: 'name', label: 'Activity', required: true, wide: true },
    { key: 'day_id', label: 'Day', type: 'select', options: Object.fromEntries(days.map((d) => [d.id, day(d.date)])) },
    { key: 'status', label: 'Status', type: 'select', options: ACTIVITY_STATUS },
    { key: 'start_time', label: 'Starts', type: 'time' },
    { key: 'end_time', label: 'Ends', type: 'time' },
    { key: 'location', label: 'Location', wide: true },
    { key: 'estimated_cost', label: `Estimated cost (${trip.currency})`, type: 'number', nullable: true },
    { key: 'actual_cost', label: `Actual cost (${trip.currency})`, type: 'number', nullable: true },
    { key: 'description', label: 'Description', type: 'textarea' },
    { key: 'notes', label: 'Notes', type: 'textarea' },
  ]
  return (
    <Modal title={act ? 'Edit activity' : 'New activity'} onClose={onClose} wide>
      <RecordForm
        fields={fields}
        initial={pick(act, {
          name: '', day_id: dayId, status: 'PLANNED', start_time: '', end_time: '', location: '',
          estimated_cost: '', actual_cost: '', description: '', notes: '',
        })}
        onCancel={onClose}
        extra={() => (
          <label className="field field-wide">
            <span className="field-label">{act?.photo_path ? 'Replace photo' : 'Photo'}</span>
            <input type="file" accept="image/*" onChange={(e) => setPhoto(e.target.files?.[0] ?? null)} />
          </label>
        )}
        onSubmit={async (v) => {
          const patch: Record<string, unknown> = { ...v }
          if (photo) patch.photo_path = (await uploadImage(photo, trip.id, 'activities')).path
          const movedDay = act && act.day_id !== v.day_id
          await saveTripRow('itinerary_activities', trip.id, act, movedDay ? { ...patch, sort_order: 999 } : patch, { sort_order: count })
          if (photo && act?.photo_path) await removeFiles([act.photo_path])
          refresh('itinerary_activities')
          onClose()
        }}
      />
    </Modal>
  )
}
