import type { Session } from '@supabase/supabase-js'
import { createContext, useContext, useEffect, useRef, useState, type ReactNode } from 'react'
import { GOOGLE_CLIENT_ID } from './config'
import { supabase } from './supabase'

interface AuthState {
  session: Session | null
  loading: boolean
}

const AuthContext = createContext<AuthState>({ session: null, loading: true })

export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>({ session: null, loading: true })
  useEffect(() => {
    supabase.auth.getSession().then(({ data }) => setState({ session: data.session, loading: false }))
    const { data } = supabase.auth.onAuthStateChange((_e, session) => setState({ session, loading: false }))
    return () => data.subscription.unsubscribe()
  }, [])
  return <AuthContext.Provider value={state}>{children}</AuthContext.Provider>
}

export const useAuth = () => useContext(AuthContext)

export function useUid(): string {
  return useAuth().session?.user.id ?? ''
}

export function useMe() {
  const user = useAuth().session?.user
  const meta = (user?.user_metadata ?? {}) as Record<string, string>
  return {
    id: user?.id ?? '',
    email: user?.email ?? '',
    name: meta.full_name || meta.name || user?.email || '',
    avatar: meta.avatar_url || meta.picture || '',
  }
}

export const signOut = () => supabase.auth.signOut()

// ------------------------------------------------------------------------------------------------
// Google sign-in. Like the phone, the browser gets a Google ID token (Google Identity Services) and
// exchanges it with Supabase's signInWithIdToken, with a hashed nonce. No client secret is involved;
// the site's address only has to be an "Authorized JavaScript origin" of the Google web client.
// ------------------------------------------------------------------------------------------------

interface GoogleId {
  initialize(o: Record<string, unknown>): void
  renderButton(el: HTMLElement, o: Record<string, unknown>): void
}
declare global {
  interface Window {
    google?: { accounts: { id: GoogleId } }
  }
}

async function sha256Hex(text: string) {
  const buf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text))
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('')
}

// Google keeps one configuration per page, so it's set up once and every button shares it (and its nonce).
const errorListeners = new Set<(m: string) => void>()
let googleReady: Promise<GoogleId> | null = null

function google(): Promise<GoogleId> {
  googleReady ??= new Promise((resolve, reject) => {
    let tries = 0
    const wait = async () => {
      const gid = window.google?.accounts?.id
      if (!gid) {
        if (++tries > 100) {
          googleReady = null
          reject(new Error("Google sign-in didn't load. Check your connection or ad blocker."))
        } else setTimeout(wait, 100)
        return
      }
      const raw = crypto.randomUUID() + crypto.randomUUID()
      gid.initialize({
        client_id: GOOGLE_CLIENT_ID,
        nonce: await sha256Hex(raw),
        use_fedcm_for_prompt: true,
        callback: async ({ credential }: { credential: string }) => {
          const { error } = await supabase.auth.signInWithIdToken({ provider: 'google', token: credential, nonce: raw })
          if (error) errorListeners.forEach((l) => l(error.message))
        },
      })
      resolve(gid)
    }
    wait()
  })
  return googleReady
}

/**
 * Google's own sign-in button (its logo, wording and colours). [compact] is the small
 * "Sign in" version for a top bar.
 */
export function GoogleButton({
  onError, width = 280, compact,
}: { onError: (message: string) => void; width?: number; compact?: boolean }) {
  const ref = useRef<HTMLDivElement>(null)
  const [ready, setReady] = useState(false)

  useEffect(() => {
    let cancelled = false
    errorListeners.add(onError)
    google()
      .then((gid) => {
        if (cancelled || !ref.current) return
        gid.renderButton(
          ref.current,
          compact
            ? { theme: 'filled_black', size: 'medium', shape: 'pill', text: 'signin', logo_alignment: 'left' }
            : { theme: 'outline', size: 'large', shape: 'pill', text: 'continue_with', logo_alignment: 'left', width },
        )
        setReady(true)
      })
      .catch((e: Error) => onError(e.message))
    return () => {
      cancelled = true
      errorListeners.delete(onError)
    }
  }, [onError, width, compact])

  return (
    <div className={`google-button ${compact ? 'compact' : ''}`} style={compact ? undefined : { minWidth: Math.min(width, 280) }}>
      <div ref={ref} />
      {!ready && !compact && <span className="muted small">Loading Google sign-in…</span>}
    </div>
  )
}
