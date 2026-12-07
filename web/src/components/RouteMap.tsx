import { useEffect, useRef, useState } from 'react'
import type { Map as MlMap, Marker, StyleSpecification } from 'maplibre-gl'
import { curve, type Leg, type Stop } from '../lib/route'

/**
 * The route on a map (MapLibre GL with OpenFreeMap tiles, like the phone's RouteMap.kt): a line along the
 * roads where one is known and a soft curve elsewhere, and a numbered marker per stop. MapLibre is loaded
 * only when a map is shown, so the rest of the app stays light.
 */

const STYLE_LIGHT = 'https://tiles.openfreemap.org/styles/positron'
const STYLE_DARK = 'https://tiles.openfreemap.org/styles/dark'

function isDark() {
  const forced = document.documentElement.dataset.theme
  if (forced) return forced === 'dark'
  return window.matchMedia('(prefers-color-scheme: dark)').matches
}

/** A plain background for when the tiles can't be reached. */
const blank = (dark: boolean): StyleSpecification => ({
  version: 8,
  sources: {},
  layers: [{ id: 'bg', type: 'background', paint: { 'background-color': dark ? '#1a2620' : '#efe8dd' } }],
})

function lineData(legs: Leg[]) {
  return {
    type: 'FeatureCollection' as const,
    features: legs.map((l, i) => ({
      type: 'Feature' as const,
      properties: { road: l.road ? 1 : 0 },
      geometry: { type: 'LineString' as const, coordinates: l.road ?? curve(l.from, l.to, i) },
    })),
  }
}

export default function RouteMap({
  stops, legs, interactive = true, selected, onSelect, className,
}: {
  stops: Stop[]
  legs: Leg[]
  interactive?: boolean
  selected?: number | null
  onSelect?: (n: number | null) => void
  className?: string
}) {
  const box = useRef<HTMLDivElement>(null)
  const map = useRef<MlMap | null>(null)
  const markers = useRef<Marker[]>([])
  const [ready, setReady] = useState(false)
  // Bumped whenever a style (re)loads: a new style drops the route's line, which then has to be added again.
  const [styleGen, setStyleGen] = useState(0)
  const [failed, setFailed] = useState(false)
  const select = useRef(onSelect)
  select.current = onSelect

  // Make the map once.
  useEffect(() => {
    let alive = true
    let made: MlMap | null = null
    ;(async () => {
      const [ml, worker] = await Promise.all([
        import('maplibre-gl'),
        // MapLibre looks for its worker next to its own file, which bundlers move: point it at the copy Vite serves.
        import('maplibre-gl/dist/maplibre-gl-worker.mjs?url'),
        import('maplibre-gl/dist/maplibre-gl.css'),
      ])
      ml.setWorkerUrl(worker.default)
      if (!alive || !box.current) return
      const dark = isDark()
      const m = new ml.Map({
        container: box.current,
        style: dark ? STYLE_DARK : STYLE_LIGHT,
        center: stops[0] ? [stops[0].lng, stops[0].lat] : [0, 20],
        zoom: 3,
        interactive,
        attributionControl: { compact: true, customAttribution: '© OpenMapTiles © OpenStreetMap' },
      })
      made = m
      let loaded = false
      m.on('error', () => {
        // Tiles unreachable before the style came in: carry on over a plain background.
        if (!loaded) {
          loaded = true
          m.setStyle(blank(dark))
        }
      })
      m.on('load', () => {
        loaded = true
        if (alive) setReady(true)
      })
      m.on('style.load', () => {
        if (!alive) return
        setReady(true)
        setStyleGen((g) => g + 1)
      })
      if (interactive) m.addControl(new ml.NavigationControl({ showCompass: false }), 'top-right')
      map.current = m
    })().catch(() => alive && setFailed(true))
    return () => {
      alive = false
      markers.current.forEach((m) => m.remove())
      markers.current = []
      made?.remove()
      map.current = null
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [interactive])

  // Lines, markers and the view, whenever the route changes.
  useEffect(() => {
    const m = map.current
    if (!m || !ready) return
    let cancelled = false
    ;(async () => {
      const ml = await import('maplibre-gl')
      if (cancelled) return
      const data = lineData(legs)
      const drawLine = () => {
        if (cancelled) return
        const src = m.getSource('route') as { setData?: (d: unknown) => void } | undefined
        if (src?.setData) {
          src.setData(data)
          return
        }
        m.addSource('route', { type: 'geojson', data })
        m.addLayer({
          id: 'route-road', type: 'line', source: 'route', filter: ['==', ['get', 'road'], 1],
          layout: { 'line-cap': 'round', 'line-join': 'round' },
          paint: { 'line-color': '#c5603c', 'line-width': 3.5, 'line-opacity': 0.9 },
        })
        m.addLayer({
          id: 'route-air', type: 'line', source: 'route', filter: ['==', ['get', 'road'], 0],
          layout: { 'line-cap': 'round' },
          paint: { 'line-color': '#c5603c', 'line-width': 2.5, 'line-dasharray': [1.5, 1.5], 'line-opacity': 0.85 },
        })
      }
      // The style can be in but its tiles still coming; sources can only be added once it settles.
      if (m.isStyleLoaded()) drawLine()
      else m.once('idle', drawLine)
      markers.current.forEach((x) => x.remove())
      markers.current = stops.map((s) => {
        const el = document.createElement('button')
        el.type = 'button'
        el.className = `route-marker${selected === s.n ? ' on' : ''}`
        el.textContent = String(s.n)
        el.title = s.name
        el.addEventListener('click', (e) => {
          e.stopPropagation()
          select.current?.(selected === s.n ? null : s.n)
        })
        return new ml.Marker({ element: el }).setLngLat([s.lng, s.lat]).addTo(m)
      })
    })()
    return () => {
      cancelled = true
    }
  }, [ready, styleGen, legs, stops, selected])

  // Fit the whole route once it's known (and again when the stops change).
  const sig = stops.map((s) => `${s.lat},${s.lng}`).join(';')
  useEffect(() => {
    const m = map.current
    if (!m || !ready || stops.length === 0) return
    // The box may have changed size since the map was made (styles arriving late): measure it again first.
    m.resize()
    if (stops.length === 1) {
      m.jumpTo({ center: [stops[0]!.lng, stops[0]!.lat], zoom: 11 })
      return
    }
    const lngs = stops.map((s) => s.lng)
    const lats = stops.map((s) => s.lat)
    m.fitBounds([[Math.min(...lngs), Math.min(...lats)], [Math.max(...lngs), Math.max(...lats)]], { padding: interactive ? 60 : 48, maxZoom: 12, duration: 0 })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ready, sig])

  // Fly to a stop picked in the list.
  useEffect(() => {
    const m = map.current
    const s = stops.find((x) => x.n === selected)
    if (m && ready && s && interactive) m.easeTo({ center: [s.lng, s.lat], zoom: Math.max(m.getZoom(), 10) })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [selected])

  return (
    <div className={`route-map ${className ?? ''}`} onClick={() => interactive && select.current?.(null)}>
      <div ref={box} className="route-map-canvas" />
      {failed && <div className="route-map-fallback muted small">The map couldn't load.</div>}
    </div>
  )
}
