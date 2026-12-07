const moneyCache = new Map<string, Intl.NumberFormat>()

export function money(amount: number | null | undefined, currency: string): string {
  if (amount == null || Number.isNaN(amount)) return '—'
  let f = moneyCache.get(currency)
  if (!f) {
    try {
      f = new Intl.NumberFormat(undefined, { style: 'currency', currency, maximumFractionDigits: 2, minimumFractionDigits: 0 })
    } catch {
      f = new Intl.NumberFormat(undefined, { maximumFractionDigits: 2 })
    }
    moneyCache.set(currency, f)
  }
  return f.format(amount)
}

const asDate = (iso: string) => new Date(iso.length === 10 ? iso + 'T00:00:00' : iso)

/** "Mon, 5 Jan" (and the year when it isn't this one). */
export function day(iso: string | null | undefined): string {
  if (!iso) return ''
  const d = asDate(iso)
  const sameYear = d.getFullYear() === new Date().getFullYear()
  return d.toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short', ...(sameYear ? {} : { year: 'numeric' }) })
}

export function shortDate(iso: string | null | undefined): string {
  if (!iso) return ''
  return asDate(iso).toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })
}

export function dateRange(start: string, end: string): string {
  const a = asDate(start)
  const b = asDate(end)
  const opts: Intl.DateTimeFormatOptions = { day: 'numeric', month: 'short' }
  if (a.getFullYear() !== b.getFullYear()) return `${shortDate(start)} – ${shortDate(end)}`
  return `${a.toLocaleDateString(undefined, opts)} – ${b.toLocaleDateString(undefined, { ...opts, year: 'numeric' })}`
}

/** "09:30" from "09:30:00". */
export function time(t: string | null | undefined): string {
  if (!t) return ''
  const [h, m] = t.split(':')
  const d = new Date()
  d.setHours(Number(h), Number(m), 0, 0)
  return d.toLocaleTimeString(undefined, { hour: 'numeric', minute: '2-digit' })
}

export function dateTime(iso: string | null | undefined): string {
  if (!iso) return ''
  return `${day(iso.slice(0, 10))}, ${time(iso.slice(11, 16))}`
}

export function nights(checkIn: string, checkOut: string): number {
  return Math.max(0, Math.round((asDate(checkOut).getTime() - asDate(checkIn).getTime()) / 86_400_000))
}

export function tripDays(start: string, end: string): number {
  return nights(start, end) + 1
}

export const todayIso = () => {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

export const nowLocal = () => `${todayIso()}T${new Date().toTimeString().slice(0, 5)}`

/** The status the phone suggests from a trip's dates (TripRepository.statusFor). */
export function statusFor(start: string, end: string, today = todayIso()) {
  if (today > end) return 'COMPLETED' as const
  if (today >= start) return 'ONGOING' as const
  return 'UPCOMING' as const
}

export function fileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${Math.round(bytes / 1024)} KB`
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

/** An ARGB colour stored as a number (Compose Color) as CSS. */
export function argb(color: number | null | undefined): string {
  if (color == null) return '#a39a90'
  const rgb = Number(color) & 0xffffff
  return '#' + rgb.toString(16).padStart(6, '0')
}

export function initials(name: string): string {
  return name.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w[0]!.toUpperCase()).join('') || '?'
}

export function firstName(name: string): string {
  return name.split(/[\s@]+/)[0] || name
}
