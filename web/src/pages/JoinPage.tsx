import { useQuery } from '@tanstack/react-query'
import { useNavigate, useParams } from 'react-router-dom'
import { ActionButton, Empty, Spinner } from '../components/ui'
import { dateRange } from '../lib/format'
import { must, supabase } from '../lib/supabase'
import { useRefresh } from '../lib/trip'

interface LinkInfo {
  trip_id: string
  trip_name: string
  destination: string
  start_date: string
  end_date: string
  role: 'editor' | 'viewer'
  invited_by_name: string
  already_member: boolean
}

/** An invite link (`/join/<code>`), like the phone's Join screen. */
export default function JoinPage() {
  const { code = '' } = useParams()
  const navigate = useNavigate()
  const refresh = useRefresh()
  const info = useQuery({
    queryKey: ['invite_link', code],
    queryFn: async () => (must(await supabase.rpc('invite_link_info', { link: code })) as LinkInfo[])[0] ?? null,
  })
  if (info.isLoading) return <Spinner label="Checking the invite…" />
  const i = info.data
  if (!i) return <Empty icon="🔗" title="This invite link has expired or was turned off">Ask the trip's owner for a new one.</Empty>
  return (
    <div className="narrow">
      <div className="card join-card">
        <div className="big-emoji">🧳</div>
        <h1>{i.trip_name}</h1>
        <p className="muted">{[i.destination, dateRange(i.start_date, i.end_date)].filter(Boolean).join(' · ')}</p>
        <p>{i.invited_by_name || 'Someone'} invited you {i.role === 'viewer' ? 'to view this trip' : 'to plan this trip together'}.</p>
        {i.already_member ? (
          <button className="btn btn-primary" onClick={() => navigate(`/trips/${i.trip_id}`)}>You're already on it — open the trip</button>
        ) : (
          <ActionButton
            className="btn btn-primary"
            onClick={async () => {
              const tripId = must(await supabase.rpc('join_by_link', { link: code })) as string
              refresh('trips', 'trip_members')
              navigate(`/trips/${tripId}`)
            }}
          >
            Join trip
          </ActionButton>
        )}
      </div>
    </div>
  )
}
