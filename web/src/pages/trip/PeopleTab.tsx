import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { ActionButton, Avatar, Chip, Section } from '../../components/ui'
import { useUid } from '../../lib/auth'
import { shortDate } from '../../lib/format'
import { must, supabase } from '../../lib/supabase'
import { useRefresh, useTripCtx } from '../../lib/trip'
import type { Role } from '../../lib/types'

const ROLE_LABEL: Record<Role, string> = { owner: 'Owner', editor: 'Can edit', viewer: 'View only' }
/** The page the phone shares; it opens the app, or offers it on Google Play. */
const phoneLink = (code: string) => `https://kiranbchitari.github.io/Travelogue/join.html?code=${code}`
const webLink = (code: string) => `${window.location.origin}/join/${code}`

interface Invite { id: string; email: string; role: Role; created_at: string }
interface InviteLink { code: string; role: Role; expires_at: string }

export default function PeopleTab() {
  const { trip, people, isOwner, travellers } = useTripCtx()
  const uid = useUid()
  const refresh = useRefresh()
  const [email, setEmail] = useState('')
  const [role, setRole] = useState<'editor' | 'viewer'>('editor')
  const [copied, setCopied] = useState('')

  const invites = useQuery({
    queryKey: ['trip_invites', trip.id],
    queryFn: async () => must(await supabase.from('trip_invites').select('id, email, role, created_at').eq('trip_id', trip.id).order('created_at')) as Invite[],
  })
  const links = useQuery({
    queryKey: ['trip_invite_links', trip.id],
    queryFn: async () =>
      must(await supabase.from('trip_invite_links').select('code, role, expires_at').eq('trip_id', trip.id).gt('expires_at', new Date().toISOString())) as InviteLink[],
    enabled: isOwner,
  })

  const copy = async (text: string) => {
    await navigator.clipboard.writeText(text)
    setCopied(text)
    setTimeout(() => setCopied(''), 2000)
  }

  return (
    <div className="narrow">
      <Section title={`On this trip (${people.length})`}>
        <div className="list">
          {people.map((p) => (
            <div key={p.user_id} className="list-row">
              <Avatar name={p.full_name || p.email} src={p.avatar_url} size={36} />
              <div className="grow">
                <strong>{p.full_name || p.email}{p.user_id === uid && ' (you)'}</strong>
                <div className="muted small">{[p.email, p.phone].filter(Boolean).join(' · ')}</div>
              </div>
              {isOwner && p.role !== 'owner' ? (
                <div className="row gap-s">
                  <select
                    value={p.role}
                    onChange={async (e) => {
                      try {
                        must(await supabase.rpc('set_member_role', { t: trip.id, member: p.user_id, new_role: e.target.value }))
                        refresh('trip_members')
                      } catch (err) {
                        alert(err instanceof Error ? err.message : String(err))
                      }
                    }}
                  >
                    <option value="editor">Can edit</option>
                    <option value="viewer">View only</option>
                  </select>
                  <ActionButton
                    className="link danger"
                    confirm={`Remove ${p.full_name || p.email} from this trip?`}
                    onClick={async () => {
                      must(await supabase.from('trip_members').delete().eq('trip_id', trip.id).eq('user_id', p.user_id))
                      refresh('trip_members')
                    }}
                  >
                    Remove
                  </ActionButton>
                </div>
              ) : (
                <Chip>{ROLE_LABEL[p.role]}</Chip>
              )}
            </div>
          ))}
        </div>
      </Section>

      {isOwner && (
        <Section title="Invite someone">
          <form
            className="row gap wrap"
            onSubmit={async (e) => {
              e.preventDefault()
              const addr = email.trim().toLowerCase()
              if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(addr)) return alert('Enter an email address')
              try {
                must(await supabase.from('trip_invites').insert({ trip_id: trip.id, email: addr, role, invited_by: uid }))
                setEmail('')
                refresh('trip_invites')
              } catch (err) {
                alert(err instanceof Error && err.message.includes('duplicate') ? 'That email is already invited.' : String(err))
              }
            }}
          >
            <input type="email" placeholder="Their Google email" value={email} onChange={(e) => setEmail(e.target.value)} className="grow" />
            <select value={role} onChange={(e) => setRole(e.target.value as 'editor' | 'viewer')}>
              <option value="editor">Can edit</option>
              <option value="viewer">View only</option>
            </select>
            <button className="btn btn-primary">Invite</button>
          </form>
          <p className="muted small">They'll see the invitation when they sign in with that Google account, in the app or here.</p>
          {(invites.data ?? []).length > 0 && (
            <div className="list">
              {invites.data!.map((i) => (
                <div key={i.id} className="row between small">
                  <span>✉️ {i.email} · {ROLE_LABEL[i.role]} · sent {shortDate(i.created_at)}</span>
                  <ActionButton className="link danger" onClick={async () => { must(await supabase.from('trip_invites').delete().eq('id', i.id)); refresh('trip_invites') }}>Cancel</ActionButton>
                </div>
              ))}
            </div>
          )}

          <h4 className="subhead">Invite links</h4>
          <p className="muted small">Anyone signed in with the link can join until it expires (14 days). Making a new link turns off the old one.</p>
          {(['editor', 'viewer'] as const).map((r) => {
            const link = links.data?.find((l) => l.role === r)
            return (
              <div key={r} className="card stack-s">
                <div className="row between">
                  <strong>{ROLE_LABEL[r]}</strong>
                  <div className="row gap-s">
                    <ActionButton
                      className="btn btn-small"
                      onClick={async () => {
                        const code = must(await supabase.rpc('create_invite_link', { t: trip.id, link_role: r })) as string
                        refresh('trip_invite_links')
                        await copy(phoneLink(code)).catch(() => undefined)
                      }}
                    >
                      {link ? 'New link' : 'Make a link'}
                    </ActionButton>
                    {link && (
                      <ActionButton className="link danger" onClick={async () => { must(await supabase.from('trip_invite_links').delete().eq('code', link.code)); refresh('trip_invite_links') }}>
                        Turn off
                      </ActionButton>
                    )}
                  </div>
                </div>
                {link && (
                  <>
                    <div className="row gap-s wrap small">
                      <code className="ellipsis">{phoneLink(link.code)}</code>
                      <button className="link" onClick={() => copy(phoneLink(link.code))}>{copied === phoneLink(link.code) ? 'Copied ✓' : 'Copy (opens the app)'}</button>
                      <button className="link" onClick={() => copy(webLink(link.code))}>{copied === webLink(link.code) ? 'Copied ✓' : 'Copy web link'}</button>
                    </div>
                    <span className="muted small">Expires {shortDate(link.expires_at)}</span>
                  </>
                )}
              </div>
            )
          })}
        </Section>
      )}

      <Section title="Travellers">
        <p className="muted small">The names used for who paid and for splits. Change them with Edit trip.</p>
        <div className="row gap-s wrap">{travellers.length ? travellers.map((t) => <Chip key={t.id}>{t.name}</Chip>) : <span className="muted">None yet</span>}</div>
      </Section>
    </div>
  )
}
