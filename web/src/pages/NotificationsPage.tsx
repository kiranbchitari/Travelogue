import { useNavigate } from 'react-router-dom'
import { InvitationsCard, usePendingInvites } from '../components/Invitations'
import { Avatar, Empty, Spinner } from '../components/ui'
import { activityPath, describeActivity, useActivity, useActivitySeen, type ActivityEntry } from '../lib/activity'
import { useTrips } from '../lib/db'
import { ago } from '../lib/summary'
import './home.css'

/**
 * The phone's Notifications (ui/notifications/NotificationsScreen.kt): invitations, then what trip mates
 * added to shared trips, newest first.
 */
export default function NotificationsPage() {
  const activity = useActivity()
  const trips = useTrips().data ?? []
  const invites = usePendingInvites().data ?? []
  const { isNew, markAllSeen, markRead } = useActivitySeen()
  const navigate = useNavigate()
  const names = new Map(trips.map((t) => [t.id, t.name]))
  const lines = (activity.data ?? []).filter((e) => names.has(e.tripId)).slice(0, 100)
  const fresh = lines.filter(isNew)
  const earlier = lines.filter((e) => !isNew(e))
  const count = fresh.length + invites.length

  const open = (e: ActivityEntry) => {
    markRead(e.key)
    navigate(activityPath(e))
  }
  const row = (e: ActivityEntry) => (
    <button key={e.key} className={`notif-line ${isNew(e) ? 'new' : ''}`} onClick={() => open(e)}>
      <Avatar name={e.name} src={e.avatar} size={40} />
      <span className="grow">
        <strong>{describeActivity(e)}</strong>
        <span className="muted small">{names.get(e.tripId)} · {ago(e.at)}</span>
      </span>
      {isNew(e) && <span className="notif-dot" aria-label="New" />}
    </button>
  )

  return (
    <div className="notif narrow">
      <header className="trips-head">
        <div>
          <h1 className="page-title">Notifications</h1>
          {count > 0 && <div className="muted">{count} new</div>}
        </div>
        {fresh.length > 0 && (
          <button className="btn btn-ghost" onClick={() => markAllSeen([...new Set(lines.map((e) => e.tripId))])}>Mark all read</button>
        )}
      </header>

      <InvitationsCard />

      {activity.isLoading && <Spinner label="Looking for news…" />}

      {activity.isSuccess && lines.length === 0 && invites.length === 0 && (
        <Empty icon="🔔" title="Nothing new yet">
          When someone invites you to a trip, or adds photos, places or expenses to one you share, it shows up here.
        </Empty>
      )}

      {fresh.length > 0 && (
        <section className="home-section">
          <h2 className="group-title">New</h2>
          <div className="notif-list">{fresh.map(row)}</div>
        </section>
      )}
      {earlier.length > 0 && (
        <section className="home-section">
          <h2 className="group-title">{fresh.length > 0 ? 'Earlier' : 'Recent'}</h2>
          <div className="notif-list">{earlier.map(row)}</div>
        </section>
      )}
    </div>
  )
}
