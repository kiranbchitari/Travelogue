import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Avatar, Empty, Modal, Spinner } from '../../components/ui'
import { useUid } from '../../lib/auth'
import { softDelete, updateRow, upsertRows } from '../../lib/db'
import { ids } from '../../lib/ids'
import { must, supabase } from '../../lib/supabase'
import { useAllTravellers, useRefresh } from '../../lib/trip'
import type { Traveller } from '../../lib/types'
import '../settings.css'

/** The phone's Travellers screen (ui/settings/ManageTravellersScreen.kt). */
export default function TravellersPage() {
  const uid = useUid()
  const refresh = useRefresh()
  const all = useAllTravellers()
  const mine = (all.data ?? []).filter((t) => t.user_id === uid).sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()))
  const tripCounts = useQuery({
    queryKey: ['trip_travellers', 'counts'],
    queryFn: async () => {
      const rows = must(await supabase.from('trip_travellers').select('traveller_id').eq('deleted', false)) as { traveller_id: string }[]
      const out = new Map<string, number>()
      for (const r of rows) out.set(r.traveller_id, (out.get(r.traveller_id) ?? 0) + 1)
      return out
    },
  }).data ?? new Map<string, number>()
  const [name, setName] = useState('')
  const [error, setError] = useState('')
  const [renaming, setRenaming] = useState<Traveller | null>(null)

  const onTrips = (t: Traveller) => tripCounts.get(t.id) ?? 0
  const tripsLabel = (n: number) => (n === 0 ? 'Not on any trip' : n === 1 ? 'On 1 trip' : `On ${n} trips`)

  return (
    <div className="page narrow set-page">
      <Link to="/settings" className="set-back">‹ Settings</Link>
      <div className="set-header">
        <h1 className="page-title">Travellers</h1>
        <p className="muted">
          People you travel with. Add them here or straight from a trip; they're shared across trips so expense splits stay consistent.
        </p>
      </div>

      <form
        className="set-card set-form-card"
        onSubmit={async (e) => {
          e.preventDefault()
          const n = name.trim()
          if (!n) return setError('Enter a name')
          if (mine.some((t) => t.name.trim().toLowerCase() === n.toLowerCase())) return setError('Already in your list')
          await upsertRows('travellers', [{ id: ids.traveller(uid, n), name: n, created_at: Date.now() }])
          setName('')
          refresh('travellers')
        }}
      >
        <label className="field">
          <span className="field-label">Add a traveller</span>
          <div className="row gap">
            <input className="grow" value={name} placeholder="Name" maxLength={60} onChange={(e) => { setName(e.target.value); setError('') }} />
            <button className="btn btn-primary">Add</button>
          </div>
          {error && <span className="small danger">{error}</span>}
        </label>
      </form>

      <section className="set-section">
        {all.isLoading ? <Spinner /> : mine.length === 0 ? (
          <Empty icon="🧑‍🤝‍🧑" title="No travellers yet">Add the people you travel with to split expenses and see who owes whom.</Empty>
        ) : (
          <div className="set-card">
            {mine.map((t) => (
              <div key={t.id} className="set-row set-row-link" role="button" tabIndex={0} onClick={() => setRenaming(t)} onKeyDown={(e) => e.key === 'Enter' && setRenaming(t)}>
                <Avatar name={t.name} size={38} />
                <span className="set-row-text">
                  <strong>{t.name}</strong>
                  <span className="muted small">{tripsLabel(onTrips(t))}</span>
                </span>
                <button
                  className="link danger"
                  onClick={async (e) => {
                    e.stopPropagation()
                    const n = onTrips(t)
                    if (n > 0) {
                      window.alert(`Delete ${t.name}?\n\n${t.name} is part of ${n === 1 ? '1 trip' : `${n} trips`}. Remove them from those trips first.`)
                      return
                    }
                    if (!window.confirm(`Delete ${t.name}?\n\nThey will be removed from your traveller list.`)) return
                    try {
                      // Like the phone: keep anyone still on a trip or named on money, so balances stay whole.
                      const used = await Promise.all([
                        supabase.from('trip_travellers').select('id', { count: 'exact', head: true }).eq('traveller_id', t.id).eq('deleted', false),
                        supabase.from('expenses').select('id', { count: 'exact', head: true }).eq('paid_by_traveller_id', t.id).eq('deleted', false),
                        supabase.from('expense_splits').select('id', { count: 'exact', head: true }).eq('traveller_id', t.id).eq('deleted', false),
                        supabase.from('settlements').select('id', { count: 'exact', head: true }).or(`from_traveller_id.eq.${t.id},to_traveller_id.eq.${t.id}`).eq('deleted', false),
                      ])
                      if (used.some((r) => (r.count ?? 0) > 0)) {
                        window.alert(`${t.name} is still on a trip or named in its expenses, so they can't be deleted`)
                        return
                      }
                      await softDelete('travellers', [t.id])
                      refresh('travellers', 'trip_travellers')
                    } catch (err) {
                      window.alert(err instanceof Error ? err.message : String(err))
                    }
                  }}
                >
                  Delete
                </button>
              </div>
            ))}
          </div>
        )}
      </section>

      {renaming && (
        <RenameDialog
          traveller={renaming}
          others={mine.filter((t) => t.id !== renaming.id)}
          onClose={() => setRenaming(null)}
          onSave={async (n) => {
            await updateRow('travellers', renaming.id, { name: n })
            refresh('travellers')
            setRenaming(null)
          }}
        />
      )}
    </div>
  )
}

function RenameDialog({
  traveller, others, onClose, onSave,
}: { traveller: Traveller; others: Traveller[]; onClose: () => void; onSave: (name: string) => Promise<void> }) {
  const [name, setName] = useState(traveller.name)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  return (
    <Modal title="Rename traveller" onClose={onClose}>
      <form
        className="form"
        onSubmit={async (e) => {
          e.preventDefault()
          const n = name.trim()
          if (!n) return setError('Enter a name')
          if (n === traveller.name) return onClose()
          if (others.some((t) => t.name.trim().toLowerCase() === n.toLowerCase())) return setError('Another traveller has this name')
          setBusy(true)
          try {
            await onSave(n)
          } catch (err) {
            setError(err instanceof Error ? err.message : String(err))
            setBusy(false)
          }
        }}
      >
        <label className="field">
          <span className="field-label">Name</span>
          <input autoFocus value={name} maxLength={60} onChange={(e) => { setName(e.target.value); setError('') }} />
          {error && <span className="small danger">{error}</span>}
        </label>
        <div className="form-actions">
          <button type="button" className="btn btn-ghost" onClick={onClose}>Cancel</button>
          <button className="btn btn-primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button>
        </div>
      </form>
    </Modal>
  )
}
