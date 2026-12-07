import { useQuery } from '@tanstack/react-query'
import { useNavigate } from 'react-router-dom'
import { dateRange } from '../lib/format'
import { must, supabase } from '../lib/supabase'
import { useRefresh } from '../lib/trip'
import type { PendingInvite } from '../lib/types'
import { ActionButton, Chip } from './ui'

export function usePendingInvites() {
  return useQuery({
    queryKey: ['trip_invites', 'mine'],
    queryFn: async () => must(await supabase.rpc('my_pending_invites')) as PendingInvite[],
  })
}

/** The phone's InvitationsCard (ui/account/InvitesUi.kt): one card per invitation sent to my email. */
export function InvitationsCard() {
  const refresh = useRefresh()
  const navigate = useNavigate()
  const invites = usePendingInvites().data ?? []
  if (invites.length === 0) return null
  return (
    <div className="home-invites">
      {invites.map((i) => (
        <div key={i.id} className="card home-invite">
          <div className="grow">
            <div className="overline">{i.invited_by_name || i.invited_by_email} invited you</div>
            <h3>{i.trip_name}</h3>
            <div className="muted small row gap-s wrap">
              <span>{[i.destination, dateRange(i.start_date, i.end_date)].filter(Boolean).join(' · ')}</span>
              {i.role === 'viewer' && <Chip>Can view</Chip>}
            </div>
          </div>
          <div className="row gap-s">
            <ActionButton
              className="btn btn-ghost"
              confirm={`Decline the invitation to ${i.trip_name}?`}
              onClick={async () => {
                must(await supabase.from('trip_invites').delete().eq('id', i.id))
                refresh('trip_invites')
              }}
            >
              Decline
            </ActionButton>
            <ActionButton
              className="btn btn-primary"
              onClick={async () => {
                const tripId = must(await supabase.rpc('accept_invite', { invite_id: i.id })) as string
                refresh('trip_invites', 'trips', 'trip_members')
                navigate(`/trips/${tripId}`)
              }}
            >
              Join trip
            </ActionButton>
          </div>
        </div>
      ))}
    </div>
  )
}
