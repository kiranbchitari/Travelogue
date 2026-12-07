import { createClient } from '@supabase/supabase-js'
import { demoFetch, demoOn } from '../dev/demo'
import { SUPABASE_KEY, SUPABASE_URL } from './config'

// `npm run dev` only: the sample trip in dev/demo.ts, when switched on. Production builds drop this.
const devFetch = import.meta.env.DEV && demoOn() ? demoFetch : undefined

export const supabase = createClient(SUPABASE_URL, SUPABASE_KEY, {
  auth: { persistSession: true, autoRefreshToken: true, detectSessionInUrl: true },
  ...(devFetch ? { global: { fetch: devFetch } } : {}),
})

/** Throws the Supabase error so React Query and forms can show it. */
export function must<T>(res: { data: T; error: { message: string } | null }): T {
  if (res.error) throw new Error(res.error.message)
  return res.data
}
