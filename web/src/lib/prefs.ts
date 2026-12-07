import { useSyncExternalStore } from 'react'

/**
 * Settings the phone keeps on the device only (DataStore), kept in this browser's localStorage: the home
 * currency, Settings exchange rates, brightness, Trip mode, what was already seen in Notifications, and the
 * holiday planner's people. Every component using a key re-renders when it changes, in any tab.
 */

const PREFIX = 'travelogue:'
const listeners = new Set<() => void>()
const cache = new Map<string, { raw: string | null; value: unknown }>()

function read<T>(key: string, fallback: T): T {
  const raw = localStorage.getItem(PREFIX + key)
  const hit = cache.get(key)
  if (hit && hit.raw === raw) return (hit.value ?? fallback) as T
  let value: unknown = undefined
  if (raw != null) {
    try {
      value = JSON.parse(raw)
    } catch {
      value = undefined
    }
  }
  cache.set(key, { raw, value })
  return (value ?? fallback) as T
}

export function getPref<T>(key: string, fallback: T): T {
  return read(key, fallback)
}

export function setPref<T>(key: string, value: T | undefined) {
  if (value === undefined) localStorage.removeItem(PREFIX + key)
  else localStorage.setItem(PREFIX + key, JSON.stringify(value))
  listeners.forEach((l) => l())
}

function subscribe(l: () => void) {
  listeners.add(l)
  const onStorage = (e: StorageEvent) => {
    if (!e.key || e.key.startsWith(PREFIX)) l()
  }
  window.addEventListener('storage', onStorage)
  return () => {
    listeners.delete(l)
    window.removeEventListener('storage', onStorage)
  }
}

export function usePref<T>(key: string, fallback: T): [T, (v: T | undefined) => void] {
  const value = useSyncExternalStore(subscribe, () => read(key, fallback))
  return [value, (v) => setPref(key, v)]
}

// ---- Keys shared by several screens ----

/** "Default currency" in Settings (the phone's default is INR). */
export const useHomeCurrency = () => usePref<string>('default_currency', 'INR')

export interface SettingsRate {
  from: string
  to: string
  rate: number
}
/** Settings → Exchange rates: 1 `from` = `rate` `to`, typed in by the user. */
export const useSettingsRates = () => usePref<SettingsRate[]>('exchange_rates', [])

export type Brightness = 'SYSTEM' | 'LIGHT' | 'DARK'
export const useBrightness = () => usePref<Brightness>('theme_mode', 'SYSTEM')

/** Trip mode: the one trip the app is narrowed to (uuid), and trips where the offer was turned down. */
export const useTripMode = () => usePref<string | null>('trip_mode_trip', null)
export const useTripModeDeclined = () => usePref<string[]>('trip_mode_declined', [])
