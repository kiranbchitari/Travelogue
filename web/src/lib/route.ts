import { useEffect, useState } from 'react'
import type { Photo, Place } from './types'

/**
 * A trip's route, as the phone draws it (domain/TripRoute.kt, data/location/RoadRoutes.kt): the places
 * visited so far with a location, in visit order, with neighbours merged into one numbered stop, and
 * the roads between stops from OSRM where a believable one is found (straight curves otherwise).
 */

export interface LngLat {
  lat: number
  lng: number
}

export interface Stop extends LngLat {
  n: number
  name: string
  places: Place[]
  firstDate: string
  lastDate: string
  photos: number
}

export interface Leg {
  from: Stop
  to: Stop
  /** Straight-line distance. */
  straightKm: number
  /** Road distance and shape ([lng, lat] pairs), when a believable road was found. */
  roadKm?: number
  road?: [number, number][]
}

const R = 6371

export function haversine(a: LngLat, b: LngLat): number {
  const rad = Math.PI / 180
  const dLat = (b.lat - a.lat) * rad
  const dLng = (b.lng - a.lng) * rad
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(a.lat * rad) * Math.cos(b.lat * rad) * Math.sin(dLng / 2) ** 2
  return 2 * R * Math.asin(Math.min(1, Math.sqrt(h)))
}

const validPoint = (lat: number | null, lng: number | null): boolean =>
  lat != null && lng != null && Number.isFinite(lat) && Number.isFinite(lng) &&
  lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180 && !(lat === 0 && lng === 0)

/** Visited places (visit date on or before today) that have a valid location, in visit order. */
export function routePlaces(places: Place[], today: string): Place[] {
  return places
    .filter((p) => p.visit_date && p.visit_date <= today && validPoint(p.latitude, p.longitude))
    .sort((a, b) => a.visit_date!.localeCompare(b.visit_date!) || a.created_at - b.created_at || a.id.localeCompare(b.id))
}

export function buildStops(places: Place[], photos: Photo[], today: string): Stop[] {
  const pts = routePlaces(places, today)
  if (pts.length === 0) return []
  const lats = pts.map((p) => p.latitude!)
  const lngs = pts.map((p) => p.longitude!)
  const spread = haversine({ lat: Math.min(...lats), lng: Math.min(...lngs) }, { lat: Math.max(...lats), lng: Math.max(...lngs) })
  const mergeKm = Math.max(1.5, spread * 0.1)
  const photoCount = new Map<string, number>()
  for (const ph of photos) if (ph.owner_type === 'PLACE' && ph.owner_id) photoCount.set(ph.owner_id, (photoCount.get(ph.owner_id) ?? 0) + 1)

  const stops: Stop[] = []
  for (const p of pts) {
    const here = { lat: p.latitude!, lng: p.longitude! }
    const cur = stops[stops.length - 1]
    if (cur && haversine(cur, here) <= mergeKm) {
      cur.places.push(p)
      cur.lastDate = p.visit_date!
      cur.photos += photoCount.get(p.id) ?? 0
    } else {
      stops.push({ n: stops.length + 1, ...here, name: p.name, places: [p], firstDate: p.visit_date!, lastDate: p.visit_date!, photos: photoCount.get(p.id) ?? 0 })
    }
  }
  return stops
}

export function legsOf(stops: Stop[]): Leg[] {
  const out: Leg[] = []
  for (let i = 1; i < stops.length; i++) out.push({ from: stops[i - 1]!, to: stops[i]!, straightKm: haversine(stops[i - 1]!, stops[i]!) })
  return out
}

export const legKm = (l: Leg) => l.roadKm ?? l.straightKm
export const totalKm = (legs: Leg[]) => legs.reduce((s, l) => s + legKm(l), 0)

/** "under 1 km", "4.5 km", "1,240 km". */
export function kmText(km: number): string {
  if (km < 1) return 'under 1 km'
  if (km < 100) return `${km.toFixed(1).replace(/\.0$/, '')} km`
  return `${Math.round(km).toLocaleString()} km`
}

/** "1 stop", "4 stops · 312 km". */
export function routeSummary(stops: Stop[], legs: Leg[]): string {
  const s = stops.length === 1 ? '1 stop' : `${stops.length} stops`
  const km = totalKm(legs)
  return stops.length >= 2 && km >= 1 ? `${s} · ${kmText(km)}` : s
}

/** Which of the three notes goes under the stop list. */
export function distanceNote(legs: Leg[]): string {
  const roads = legs.filter((l) => l.road).length
  if (roads === 0) return "Distances are straight lines between stops, not the roads taken."
  if (roads === legs.length) return 'Distances follow the roads between stops.'
  return 'Distances follow the roads where one was found. The other legs are straight lines.'
}

/** A gentle curve for a leg without a road, bending one way then the other along the trip. */
export function curve(a: LngLat, b: LngLat, index: number, steps = 24): [number, number][] {
  const bend = index % 2 === 0 ? 0.13 : -0.13
  const mx = (a.lng + b.lng) / 2
  const my = (a.lat + b.lat) / 2
  const dx = b.lng - a.lng
  const dy = b.lat - a.lat
  const cx = mx - dy * bend
  const cy = my + dx * bend
  const out: [number, number][] = []
  for (let i = 0; i <= steps; i++) {
    const t = i / steps
    const u = 1 - t
    out.push([u * u * a.lng + 2 * u * t * cx + t * t * b.lng, u * u * a.lat + 2 * u * t * cy + t * t * b.lat])
  }
  return out
}

// ---- Roads (OSRM) ----

const ROUTING = 'https://routing.openstreetmap.de/routed-car'
const CACHE = 'travelogue:road:'
const RETRY_MS = 5 * 60 * 1000
const MAX_LEG_KM = 1500

type Cached = { km: number; coords: [number, number][] } | { none: true } | { failedAt: number }

const key = (a: LngLat, b: LngLat) => `${CACHE}${a.lat.toFixed(5)},${a.lng.toFixed(5)};${b.lat.toFixed(5)},${b.lng.toFixed(5)}`

function readCache(a: LngLat, b: LngLat): Cached | null {
  try {
    const raw = localStorage.getItem(key(a, b))
    return raw ? (JSON.parse(raw) as Cached) : null
  } catch {
    return null
  }
}

function writeCache(a: LngLat, b: LngLat, v: Cached) {
  try {
    localStorage.setItem(key(a, b), JSON.stringify(v))
  } catch {
    // Storage full: the road is just fetched again next time.
  }
}

/** Google's polyline format with 6 decimals, as [lng, lat] pairs. */
function decodePolyline6(str: string): [number, number][] {
  const out: [number, number][] = []
  let index = 0
  let lat = 0
  let lng = 0
  while (index < str.length) {
    for (const which of [0, 1]) {
      let result = 0
      let shift = 0
      let b: number
      do {
        b = str.charCodeAt(index++) - 63
        result |= (b & 0x1f) << shift
        shift += 5
      } while (b >= 0x20)
      const d = result & 1 ? ~(result >> 1) : result >> 1
      if (which === 0) lat += d
      else lng += d
    }
    out.push([lng / 1e6, lat / 1e6])
  }
  return out
}

// One request at a time, about one a second (the public server's fair use).
let queue: Promise<unknown> = Promise.resolve()
const wait = (ms: number) => new Promise((r) => setTimeout(r, ms))

async function fetchRoad(a: LngLat, b: LngLat): Promise<Cached> {
  const straight = haversine(a, b)
  const url = `${ROUTING}/route/v1/driving/${a.lng},${a.lat};${b.lng},${b.lat}?overview=full&geometries=polyline6`
  const res = await fetch(url)
  if (!res.ok && res.status !== 400) throw new Error(`Routing failed (${res.status})`)
  const body = (await res.json()) as {
    code: string
    routes?: { distance: number; geometry: string }[]
    waypoints?: { location: [number, number] }[]
  }
  if (body.code === 'NoRoute' || body.code === 'NoSegment') return { none: true }
  if (body.code !== 'Ok' || !body.routes?.[0]) throw new Error(`Routing failed (${body.code})`)
  const route = body.routes[0]
  const km = route.distance / 1000
  const ends = body.waypoints ?? []
  const snapOk = (i: number, p: LngLat) => {
    const loc = ends[i]?.location
    return !!loc && haversine({ lng: loc[0], lat: loc[1] }, p) <= Math.max(5, straight * 0.1)
  }
  const believable = snapOk(0, a) && snapOk(1, b) && km >= 0.7 * straight && km <= 4 * straight + 20
  if (!believable) return { none: true }
  return { km, coords: decodePolyline6(route.geometry) }
}

async function roadFor(a: LngLat, b: LngLat): Promise<Cached> {
  const cached = readCache(a, b)
  if (cached && !('failedAt' in cached)) return cached
  if (cached && 'failedAt' in cached && Date.now() - cached.failedAt < RETRY_MS) return cached
  if (haversine(a, b) > MAX_LEG_KM) return { none: true } // flown, not driven
  const job = queue.then(async () => {
    let v: Cached
    try {
      v = await fetchRoad(a, b)
    } catch {
      v = { failedAt: Date.now() }
    }
    writeCache(a, b, v)
    await wait(1100)
    return v
  })
  queue = job.catch(() => undefined)
  return job
}

/** The legs between [stops], filled in with roads as they arrive. */
export function useRoadLegs(stops: Stop[]): Leg[] {
  const sig = stops.map((s) => `${s.lat.toFixed(5)},${s.lng.toFixed(5)}`).join(';')
  // Legs are kept with the stops they were made for: while the stops change (data still loading), the
  // straight legs of the new stops are used, never the old list.
  const [state, setState] = useState<{ sig: string; legs: Leg[] }>(() => ({ sig, legs: withCached(legsOf(stops)) }))
  useEffect(() => {
    let alive = true
    const base = withCached(legsOf(stops))
    setState({ sig, legs: base })
    ;(async () => {
      for (let i = 0; i < base.length; i++) {
        const l = base[i]!
        if (l.road) continue
        const v = await roadFor(l.from, l.to)
        if (!alive) return
        if ('coords' in v) {
          setState((cur) => (cur.sig !== sig ? cur : { sig, legs: cur.legs.map((x, j) => (j === i ? { ...x, road: v.coords, roadKm: v.km } : x)) }))
        }
      }
    })()
    return () => {
      alive = false
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [sig])
  return state.sig === sig ? state.legs : withCached(legsOf(stops))
}

function withCached(legs: Leg[]): Leg[] {
  return legs.map((l) => {
    const c = readCache(l.from, l.to)
    return c && 'coords' in c ? { ...l, road: c.coords, roadKm: c.km } : l
  })
}
