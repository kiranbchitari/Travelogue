import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { Avatar, Spinner } from '../../components/ui'
import { useMe, useUid } from '../../lib/auth'
import { AVATARS } from '../../lib/config'
import { must, supabase } from '../../lib/supabase'
import { useRefresh } from '../../lib/trip'
import { useMyProfile } from '../SettingsPage'
import '../settings.css'

/**
 * The phone's Profile screen (ui/account/ProfileScreen.kt): how trip mates see you. The photo goes to the
 * public `avatars` bucket at `<uid>/<uuid>.webp` like the phone's ProfileRepository.
 */
export default function ProfilePage() {
  const me = useMe()
  const uid = useUid()
  const refresh = useRefresh()
  const navigate = useNavigate()
  const profile = useMyProfile()
  const p = profile.data
  const googleName = p?.full_name || me.name
  const [name, setName] = useState('')
  const [phone, setPhone] = useState('')
  const [loaded, setLoaded] = useState(false)
  const [nameError, setNameError] = useState('')
  const [phoneError, setPhoneError] = useState('')
  const [saveError, setSaveError] = useState('')
  const [saving, setSaving] = useState(false)
  const [photoBusy, setPhotoBusy] = useState(false)
  const [note, setNote] = useState('')
  const file = useRef<HTMLInputElement>(null)

  useEffect(() => {
    if (p && !loaded) {
      setName(p.display_name || p.full_name || '')
      setPhone(p.phone || '')
      setLoaded(true)
    }
  }, [p, loaded])

  if (profile.isLoading) return <Spinner label="Loading your profile…" />

  const customPhoto = p?.photo_url || ''
  const googlePhoto = p?.avatar_url || me.avatar
  const shown = customPhoto || googlePhoto
  const after = () => refresh('profiles', 'trip_members')

  async function upload(f: File) {
    setPhotoBusy(true)
    setNote('')
    try {
      const blob = await squareAvatar(f)
      const ext = blob.type === 'image/webp' ? 'webp' : 'jpg'
      const key = `${uid}/${crypto.randomUUID()}.${ext}`
      must(await supabase.storage.from(AVATARS).upload(key, blob, { contentType: blob.type, upsert: false }))
      const url = supabase.storage.from(AVATARS).getPublicUrl(key).data.publicUrl
      must(await supabase.from('profiles').update({ photo_url: url }).eq('id', uid))
      await removeOld(customPhoto)
      after()
      setNote('Profile photo updated')
    } catch {
      setNote("Couldn't upload the photo. Try again.")
    } finally {
      setPhotoBusy(false)
    }
  }

  async function clearPhoto() {
    setPhotoBusy(true)
    setNote('')
    try {
      must(await supabase.from('profiles').update({ photo_url: '' }).eq('id', uid))
      await removeOld(customPhoto)
      after()
    } catch {
      setNote("Couldn't remove the photo. Check your connection.")
    } finally {
      setPhotoBusy(false)
    }
  }

  async function save() {
    const n = name.trim()
    const ph = phone.trim()
    const ne = n.length > 60 ? 'Keep it under 60 characters' : ''
    const pe = phoneProblem(ph)
    setNameError(ne)
    setPhoneError(pe)
    if (ne || pe) return
    setSaving(true)
    setSaveError('')
    try {
      must(await supabase.from('profiles').update({ display_name: n === googleName ? '' : n, phone: ph }).eq('id', uid))
      after()
      navigate('/settings')
    } catch {
      setSaveError("Couldn't save your profile. Check your connection and try again.")
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="page narrow set-page">
      <Link to="/settings" className="set-back">‹ Settings</Link>
      <div className="set-header">
        <h1 className="page-title">Profile</h1>
        <p className="muted">How fellow travellers see you</p>
      </div>

      <div className="set-card set-photo-card">
        <button className="set-photo" onClick={() => file.current?.click()} disabled={photoBusy} aria-label={shown ? 'Change photo' : 'Add photo'}>
          <Avatar name={name || googleName || me.email} src={shown} size={120} />
          <span className="set-photo-badge">📷</span>
        </button>
        <div className="row gap-s wrap set-photo-actions">
          <button className="btn" disabled={photoBusy} onClick={() => file.current?.click()}>
            {photoBusy ? 'Working…' : shown ? 'Change photo' : 'Add photo'}
          </button>
          {customPhoto && (
            <button className="btn btn-ghost" disabled={photoBusy} onClick={clearPhoto}>
              {googlePhoto ? 'Use Google photo' : 'Remove photo'}
            </button>
          )}
        </div>
        {note && <p className="small muted">{note}</p>}
        <input
          ref={file}
          type="file"
          accept="image/*"
          hidden
          onChange={(e) => {
            const f = e.target.files?.[0]
            e.target.value = ''
            if (f) upload(f)
          }}
        />
      </div>

      <form
        className="form"
        onSubmit={(e) => {
          e.preventDefault()
          save()
        }}
      >
        <section className="set-section">
          <h2 className="group-title">About you</h2>
          <div className="set-card set-form-card">
            <label className="field">
              <span className="field-label">Name</span>
              <input value={name} placeholder={googleName || 'Your name'} onChange={(e) => setName(e.target.value)} />
              {nameError ? <span className="small danger">{nameError}</span> : (
                <span className="field-hint">Shown to people on your shared trips, on invites and next to what you add.</span>
              )}
            </label>
          </div>
        </section>

        <section className="set-section">
          <h2 className="group-title">Contact</h2>
          <div className="set-card set-form-card">
            <label className="field">
              <span className="field-label">Phone number</span>
              <input type="tel" value={phone} placeholder="+91 98765 43210" onChange={(e) => setPhone(e.target.value)} />
              {phoneError ? <span className="small danger">{phoneError}</span> : (
                <span className="field-hint">Optional. People on your shared trips can see it, so they can call or message you on the road.</span>
              )}
            </label>
            <div className="field">
              <span className="field-label">Email</span>
              <span>{p?.email || me.email}</span>
              <span className="field-hint">From your Google account</span>
            </div>
          </div>
        </section>

        {saveError && <div className="error-note">{saveError}</div>}
        <div className="form-actions">
          <button className="btn btn-primary" disabled={saving}>{saving ? 'Saving…' : 'Save changes'}</button>
        </div>
      </form>
    </div>
  )
}

/** The phone's phone-number checks (ProfileScreen). */
function phoneProblem(phone: string): string {
  if (!phone) return ''
  if (!/^[0-9+() .-]*$/.test(phone) || (phone.lastIndexOf('+') > 0)) return 'Use digits, spaces and an optional + only'
  if (phone.length > 24) return "That's too long for a phone number"
  const digits = phone.replace(/\D/g, '').length
  if (digits < 7 || digits > 15) return "That doesn't look like a full phone number"
  return ''
}

/** Deletes a previous custom photo of ours from the avatars bucket. */
async function removeOld(url: string) {
  const marker = `/object/public/${AVATARS}/`
  const at = url.indexOf(marker)
  if (at < 0) return
  const key = decodeURIComponent(url.slice(at + marker.length).split('?')[0]!)
  await supabase.storage.from(AVATARS).remove([key]).catch(() => undefined)
}

/** Centre-crops to a square of at most 512 px, WebP 85 (JPEG where the browser can't make WebP). */
async function squareAvatar(f: File): Promise<Blob> {
  const bitmap = await createImageBitmap(f)
  const side = Math.min(bitmap.width, bitmap.height)
  const out = Math.min(512, side)
  const canvas = document.createElement('canvas')
  canvas.width = out
  canvas.height = out
  canvas.getContext('2d')!.drawImage(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side, 0, 0, out, out)
  bitmap.close()
  const blob = (type: string, q: number) =>
    new Promise<Blob>((res, rej) => canvas.toBlob((b) => (b ? res(b) : rej(new Error('encode'))), type, q))
  let b = await blob('image/webp', 0.85)
  if (b.type !== 'image/webp') b = await blob('image/jpeg', 0.85)
  return b
}
