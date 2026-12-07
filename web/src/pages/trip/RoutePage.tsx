import { useState } from 'react'
import { Link } from 'react-router-dom'
import RouteMap from '../../components/RouteMap'
import { Empty, Spinner } from '../../components/ui'
import { useTripRows } from '../../lib/db'
import { dateRange, todayIso } from '../../lib/format'
import { buildStops, distanceNote, kmText, legKm, routeSummary, useRoadLegs } from '../../lib/route'
import { plural } from '../../lib/summary'
import { useTripCtx } from '../../lib/trip'
import type { Photo, Place } from '../../lib/types'
import '../memories.css'

/** The trip's route on a map (ui/map/TripRouteScreen.kt). */
export default function RoutePage() {
  const { trip } = useTripCtx()
  const placesQ = useTripRows<Place>('places', trip.id)
  const photos = useTripRows<Photo>('trip_photos', trip.id).data ?? []
  const stops = buildStops(placesQ.data ?? [], photos, todayIso())
  const legs = useRoadLegs(stops)
  const [selected, setSelected] = useState<number | null>(null)

  const back = (
    <Link to={`/trips/${trip.id}/story`} className="route-back">‹ Trip story</Link>
  )
  if (placesQ.isLoading) return <Spinner />
  if (stops.length === 0) {
    return (
      <div>
        {back}
        <Empty icon="🗺️" title="No route yet">
          Places you've visited appear here once they have a visit date and a location.
          <div><Link className="btn" to={`/trips/${trip.id}/places`}>Go to places</Link></div>
        </Empty>
      </div>
    )
  }

  const day = (d: string) => new Date(d + 'T00:00:00').toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short' })
  const first = stops[0]!.firstDate
  const last = stops[stops.length - 1]!.lastDate

  return (
    <div className="route-page">
      {back}
      <div className="route-layout">
        <RouteMap stops={stops} legs={legs} selected={selected} onSelect={setSelected} className="route-big-map" />
        <aside className="route-sheet">
          <h2>The route</h2>
          <div className="muted small">{routeSummary(stops, legs)} · {first === last ? day(first) : dateRange(first, last)}</div>
          <ol className="route-stops">
            {stops.map((s, i) => {
              const extra = s.places.length - 1
              const open = selected === s.n
              return (
                <li key={s.n} className={open ? 'on' : ''}>
                  <button className="route-stop" onClick={() => setSelected(open ? null : s.n)} aria-expanded={open}>
                    <span className="route-num">{s.n}</span>
                    <span className="grow">
                      <strong>{s.name}</strong>
                      {extra > 0 && <span className="muted small"> +{extra} nearby</span>}
                      <span className="muted small route-stop-meta">
                        {s.firstDate === s.lastDate ? day(s.firstDate) : `${day(s.firstDate)} – ${day(s.lastDate)}`}
                        {s.photos > 0 && ` · ${plural(s.photos, 'photo')}`}
                      </span>
                    </span>
                    {i > 0 && <span className="muted small route-km">{kmText(legKm(legs[i - 1]!))}</span>}
                  </button>
                  {open && (
                    <ul className="route-places">
                      {s.places.map((p) => (
                        <li key={p.id}><Link to={`/trips/${trip.id}/places`}>📍 {p.name}</Link></li>
                      ))}
                    </ul>
                  )}
                </li>
              )
            })}
          </ol>
          {stops.length >= 2 && <p className="muted small">{distanceNote(legs)}</p>}
          {legs.some((l) => l.road) && (
            <a className="small" href="https://www.openstreetmap.org/fixthemap" target="_blank" rel="noreferrer">Road looks wrong? Fix it on OpenStreetMap</a>
          )}
          <p className="route-credit">Map © OpenMapTiles © OpenStreetMap contributors · Roads by OSRM</p>
        </aside>
      </div>
    </div>
  )
}
