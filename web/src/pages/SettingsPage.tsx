import { useQuery } from '@tanstack/react-query'
import { useEffect, useState, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { Avatar, Modal } from '../components/ui'
import { signOut, useMe, useUid } from '../lib/auth'
import { AVATARS } from '../lib/config'
import { fetchAllRows, softDelete, usePeople, useTrips } from '../lib/db'
import { purgeTripFolder } from '../lib/media'
import { useBrightness, useHomeCurrency, type Brightness } from '../lib/prefs'
import { must, supabase } from '../lib/supabase'
import type { Profile, Trip } from '../lib/types'
import './settings.css'

/** The phone's CommonCurrencies, in its order. */
export const COMMON_CURRENCIES = [
  'INR', 'USD', 'EUR', 'GBP', 'AED', 'THB', 'SGD', 'JPY', 'AUD', 'CAD', 'CHF', 'LKR', 'NPR', 'MYR', 'IDR', 'VND',
  'CNY', 'HKD', 'KRW', 'NZD', 'ZAR', 'SAR', 'QAR', 'TRY', 'MVR', 'BTN', 'PHP', 'EGP',
]

export function currencySymbol(code: string) {
  try {
    const part = new Intl.NumberFormat(undefined, { style: 'currency', currency: code, currencyDisplay: 'narrowSymbol' })
      .formatToParts(0).find((p) => p.type === 'currency')
    return part?.value ?? code
  } catch {
    return code
  }
}

/** Everything a person's data is spread over, for "Download my data". */
const ALL_TABLES = [
  'trips', 'trip_members', 'trip_invites', 'travellers', 'expense_categories', 'holidays', 'trip_travellers',
  'currency_rates', 'documents', 'expenses', 'expense_splits', 'settlements', 'hotels', 'itinerary_days',
  'itinerary_activities', 'places', 'bookings', 'contacts', 'diary_entries', 'diary_entry_tags', 'trip_photos',
]

export function useMyProfile() {
  const uid = useUid()
  return useQuery({
    queryKey: ['profiles', uid],
    queryFn: async () => (must(await supabase.from('profiles').select('*').eq('id', uid)) as Profile[])[0] ?? null,
    enabled: !!uid,
  })
}

export default function SettingsPage() {
  const [currency, setCurrency] = useHomeCurrency()
  return (
    <div className="page narrow set-page">
      <div className="set-header">
        <span className="overline">Your journal</span>
        <h1 className="page-title">Settings</h1>
      </div>

      <AccountSection />

      <SetSection title="Appearance">
        <BrightnessRow />
      </SetSection>

      <SetSection title="Preferences">
        <div className="set-card">
          <label className="set-row set-row-field">
            <span className="set-row-text">
              <strong>Default currency</strong>
              <span className="muted small">Home and Expenses show every trip in it</span>
            </span>
            <select value={currency} onChange={(e) => setCurrency(e.target.value)} className="set-select">
              {(COMMON_CURRENCIES.includes(currency) ? COMMON_CURRENCIES : [currency, ...COMMON_CURRENCIES]).map((c) => (
                <option key={c} value={c}>{c}  ·  {currencySymbol(c)}</option>
              ))}
            </select>
          </label>
          <NavRow to="/settings/travellers" icon="🧑‍🤝‍🧑" title="Travellers" sub="People you travel with" />
          <NavRow to="/settings/categories" icon="🏷️" title="Expense categories" sub="Default and custom categories" />
          <NavRow to="/settings/rates" icon="💱" title="Exchange rates" sub={`Bring every trip into ${currency}`} />
          <NavRow to="/holidays" icon="🗓️" title="Holiday planner" sub="Days off, yours and your travel partner's" />
        </div>
        <p className="muted small set-note">Brightness, default currency and exchange rates are saved in this browser only, like they're kept on your phone only.</p>
      </SetSection>

      <SetSection title="Your data">
        <div className="set-card">
          <DownloadRow />
        </div>
      </SetSection>

      <SetSection title="Danger zone">
        <div className="set-card">
          <DeleteEverythingRow />
        </div>
      </SetSection>

      <footer className="set-footer">
        <strong className="serif">Travelogue</strong>
        <span className="muted small">Works on the web and on Android · Synced to your account · No tracking</span>
      </footer>
    </div>
  )
}

function SetSection({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="set-section">
      <h2 className="group-title">{title}</h2>
      {children}
    </section>
  )
}

function NavRow({ to, icon, title, sub }: { to: string; icon: string; title: string; sub: string }) {
  return (
    <Link to={to} className="set-row set-row-link">
      <span className="set-row-icon">{icon}</span>
      <span className="set-row-text">
        <strong>{title}</strong>
        <span className="muted small">{sub}</span>
      </span>
      <span className="set-chevron">›</span>
    </Link>
  )
}

// ---------------------------------------------------------------- Account & sync

function AccountSection() {
  const me = useMe()
  const profile = useMyProfile().data
  const online = useOnline()
  const [signingOut, setSigningOut] = useState(false)
  const [deleting, setDeleting] = useState(false)
  const name = profile?.display_name || profile?.full_name || me.name || me.email.split('@')[0]
  const photo = profile?.photo_url || profile?.avatar_url || me.avatar
  const incomplete = !!profile && !profile.phone && !profile.photo_url && !profile.display_name
  return (
    <SetSection title="Account & sync">
      <div className="set-card">
        <Link to="/settings/profile" className="set-row set-row-link">
          <Avatar name={name} src={photo} size={48} />
          <span className="set-row-text">
            <strong>{name}</strong>
            <span className="muted small">{me.email}</span>
            {incomplete && <span className="small set-accent">Add a photo and phone number</span>}
          </span>
          <span className="set-chevron">›</span>
        </Link>
        <div className="set-row">
          <span className={`set-dot ${online ? 'on' : ''}`} />
          <span className="set-row-text">
            <strong>{online ? 'Live' : 'Offline'}</strong>
            <span className="muted small">
              {online
                ? 'Changes from your phone and trip mates appear here within seconds'
                : "You're offline. Changes can't be saved until you're back online."}
            </span>
          </span>
        </div>
        <button className="set-row set-row-link" onClick={() => setSigningOut(true)}>
          <span className="set-row-icon">↪</span>
          <span className="set-row-text">
            <strong>Sign out</strong>
            <span className="muted small">Your trips stay in your account and on your phone</span>
          </span>
        </button>
        <button className="set-row set-row-link" onClick={() => setDeleting(true)}>
          <span className="set-row-icon">🗑️</span>
          <span className="set-row-text">
            <strong className="danger">Delete account</strong>
            <span className="muted small">Removes your synced data from the cloud</span>
          </span>
        </button>
      </div>
      {signingOut && (
        <Modal title="Sign out?" onClose={() => setSigningOut(false)}>
          <p className="muted">Your trips stay in your account and keep syncing to your phone. Sign in again with the same Google account to see them here.</p>
          <div className="form-actions">
            <button className="btn btn-ghost" onClick={() => setSigningOut(false)}>Cancel</button>
            <button className="btn btn-primary" onClick={() => signOut()}>Sign out</button>
          </div>
        </Modal>
      )}
      {deleting && <DeleteAccountDialog onClose={() => setDeleting(false)} />}
    </SetSection>
  )
}

function useOnline() {
  const [online, setOnline] = useState(navigator.onLine)
  useEffect(() => {
    const on = () => setOnline(true)
    const off = () => setOnline(false)
    window.addEventListener('online', on)
    window.addEventListener('offline', off)
    return () => {
      window.removeEventListener('online', on)
      window.removeEventListener('offline', off)
    }
  }, [])
  return online
}

/** Trips I own that other people are on: deleting my account deletes them for everyone. */
function useOwnedShared(): { trips: Trip[]; loading: boolean } {
  const uid = useUid()
  const trips = useTrips()
  const people = usePeople()
  const owned = (trips.data ?? []).filter((t) => t.owner_id === uid)
  const shared = owned.filter((t) => (people.data ?? []).filter((p) => p.trip_id === t.id).length > 1)
  return { trips: shared, loading: trips.isLoading || people.isLoading }
}

function TypeDelete({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  return (
    <label className="field">
      <span className="field-label">Type DELETE to confirm</span>
      <input value={value} onChange={(e) => onChange(e.target.value)} autoComplete="off" placeholder="DELETE" />
    </label>
  )
}

function SharedList({ trips, loading }: { trips: Trip[]; loading: boolean }) {
  if (loading) return <p className="muted small">Checking your shared trips…</p>
  if (trips.length === 0) return null
  return (
    <div className="warn-note">
      {trips.length === 1
        ? 'This trip is shared with other people. It will be deleted for everyone on it:'
        : 'These trips are shared with other people. They will be deleted for everyone on them:'}
      <ul className="set-list">{trips.map((t) => <li key={t.id}><strong>{t.name}</strong></li>)}</ul>
    </div>
  )
}

function DeleteAccountDialog({ onClose }: { onClose: () => void }) {
  const uid = useUid()
  const trips = useTrips().data ?? []
  const shared = useOwnedShared()
  const [typed, setTyped] = useState('')
  const [busy, setBusy] = useState('')
  const [error, setError] = useState('')
  return (
    <Modal title="Delete your account?" onClose={busy ? () => undefined : onClose}>
      <div className="stack">
        <p>
          Your account, the trips you own and their photos are permanently deleted from the cloud. You'll leave the
          trips other people shared with you. This can't be undone.
        </p>
        <SharedList {...shared} />
        <p className="muted small">Trips already on your phone stay there, but stop syncing.</p>
        <TypeDelete value={typed} onChange={setTyped} />
        {error && <div className="error-note">{error}</div>}
        <div className="form-actions">
          <button className="btn btn-ghost" disabled={!!busy} onClick={onClose}>Cancel</button>
          <button
            className="btn btn-danger"
            disabled={typed.trim() !== 'DELETE' || !!busy || shared.loading}
            onClick={async () => {
              setError('')
              try {
                setBusy('Removing your photo…')
                const { data: files } = await supabase.storage.from(AVATARS).list(uid, { limit: 1000 })
                const keys = (files ?? []).filter((f) => f.id != null).map((f) => `${uid}/${f.name}`)
                if (keys.length) await supabase.storage.from(AVATARS).remove(keys)
                const owned = trips.filter((t) => t.owner_id === uid)
                for (const [i, t] of owned.entries()) {
                  setBusy(`Removing photos and documents (${i + 1} / ${owned.length})…`)
                  await purgeTripFolder(t.id).catch(() => undefined)
                }
                setBusy('Deleting your account…')
                must(await supabase.rpc('delete_my_account'))
                await signOut()
              } catch (e) {
                setError(`Couldn't delete your account: ${e instanceof Error ? e.message : String(e)}`)
                setBusy('')
              }
            }}
          >
            {busy || 'Delete account'}
          </button>
        </div>
      </div>
    </Modal>
  )
}

// ---------------------------------------------------------------- Appearance

const BRIGHTNESS: [Brightness, string][] = [['SYSTEM', 'System'], ['LIGHT', 'Light'], ['DARK', 'Dark']]

function BrightnessRow() {
  const [mode, setMode] = useBrightness()
  return (
    <div className="set-card">
      <div className="set-row set-row-field">
        <span className="set-row-text">
          <strong>Brightness</strong>
          <span className="muted small">{mode === 'SYSTEM' ? 'Follows your computer or phone' : mode === 'DARK' ? 'Always dark' : 'Always light'}</span>
        </span>
        <div className="set-pills" role="radiogroup" aria-label="Brightness">
          {BRIGHTNESS.map(([value, label]) => (
            <button key={value} role="radio" aria-checked={mode === value} className={`filter ${mode === value ? 'on' : ''}`} onClick={() => setMode(value)}>
              {label}
            </button>
          ))}
        </div>
      </div>
    </div>
  )
}

// ---------------------------------------------------------------- Your data

function DownloadRow() {
  const me = useMe()
  const [busy, setBusy] = useState('')
  return (
    <button
      className="set-row set-row-link"
      disabled={!!busy}
      onClick={async () => {
        try {
          const out: Record<string, unknown> = { exported_at: new Date().toISOString(), account: me.email }
          for (const [i, t] of ALL_TABLES.entries()) {
            setBusy(`Collecting ${t.replace(/_/g, ' ')} (${i + 1} / ${ALL_TABLES.length})…`)
            out[t] = t === 'trip_members' || t === 'trip_invites'
              ? must(await supabase.from(t).select('*'))
              : await fetchAllRows(t)
          }
          const profile = must(await supabase.from('profiles').select('*').eq('id', me.id))
          out.profile = (profile as unknown[])[0] ?? null
          const blob = new Blob([JSON.stringify(out, null, 2)], { type: 'application/json' })
          const url = URL.createObjectURL(blob)
          const a = document.createElement('a')
          a.href = url
          a.download = `travelogue-${new Date().toISOString().slice(0, 10)}.json`
          a.click()
          setTimeout(() => URL.revokeObjectURL(url), 60_000)
        } catch (e) {
          alert(`Couldn't collect your data: ${e instanceof Error ? e.message : String(e)}`)
        } finally {
          setBusy('')
        }
      }}
    >
      <span className="set-row-icon">⬇️</span>
      <span className="set-row-text">
        <strong>Download my data</strong>
        <span className="muted small">{busy || 'Every trip, expense, stay and note you can see, as a JSON file. Photos stay in the cloud.'}</span>
      </span>
    </button>
  )
}

// ---------------------------------------------------------------- Danger zone

function DeleteEverythingRow() {
  const [open, setOpen] = useState(false)
  return (
    <>
      <button className="set-row set-row-link" onClick={() => setOpen(true)}>
        <span className="set-row-icon">⚠️</span>
        <span className="set-row-text">
          <strong className="danger">Delete everything</strong>
          <span className="muted small">Every trip, photo and setting in your account</span>
        </span>
      </button>
      {open && <DeleteEverythingDialog onClose={() => setOpen(false)} />}
    </>
  )
}

function DeleteEverythingDialog({ onClose }: { onClose: () => void }) {
  const uid = useUid()
  const trips = useTrips().data ?? []
  const shared = useOwnedShared()
  const [typed, setTyped] = useState('')
  const [busy, setBusy] = useState('')
  const [error, setError] = useState('')
  return (
    <Modal title="Delete everything?" onClose={busy ? () => undefined : onClose}>
      <div className="stack">
        <p>
          Every trip you own is deleted with its expenses, stays, bookings, places, diary entries and photos, here and on
          your phone. You leave trips other people own; they stay for everyone else. Your travellers, expense categories
          and holidays go too. Your account stays.
        </p>
        <SharedList {...shared} />
        <p className="muted small">Consider downloading your data first.</p>
        <TypeDelete value={typed} onChange={setTyped} />
        {error && <div className="error-note">{error}</div>}
        <div className="form-actions">
          <button className="btn btn-ghost" disabled={!!busy} onClick={onClose}>Cancel</button>
          <button
            className="btn btn-danger"
            disabled={typed.trim() !== 'DELETE' || !!busy || shared.loading}
            onClick={async () => {
              setError('')
              try {
                const owned = trips.filter((t) => t.owner_id === uid)
                const others = trips.filter((t) => t.owner_id !== uid)
                for (const [i, t] of owned.entries()) {
                  setBusy(`Deleting trips (${i + 1} / ${owned.length})…`)
                  must(await supabase.from('trips').update({ deleted: true }).eq('id', t.id))
                  await purgeTripFolder(t.id).catch(() => undefined)
                }
                for (const t of others) {
                  setBusy(`Leaving ${t.name}…`)
                  must(await supabase.rpc('leave_trip', { t: t.id }))
                }
                setBusy('Clearing your lists…')
                for (const table of ['travellers', 'expense_categories', 'holidays']) {
                  const rows = (must(await supabase.from(table).select('id').eq('user_id', uid).eq('deleted', false)) as { id: string }[])
                  await softDelete(table, rows.map((r) => r.id))
                }
                window.location.assign('/')
              } catch (e) {
                setError(`Couldn't finish: ${e instanceof Error ? e.message : String(e)}`)
                setBusy('')
              }
            }}
          >
            {busy || 'Delete everything'}
          </button>
        </div>
      </div>
    </Modal>
  )
}
