import { insertRows, updateRow } from './db'
import { newId } from './ids'

/** Saves a form for a trip table: an update for an existing row, else a new row of the trip. */
export async function saveTripRow(
  table: string,
  tripId: string,
  existing: { id: string } | null | undefined,
  values: Record<string, unknown>,
  /** Columns only a new row gets (created_at and the like). */
  onCreate: Record<string, unknown> = { created_at: Date.now() },
): Promise<string> {
  const { id: _ignored, ...patch } = values
  void _ignored
  if (existing) {
    await updateRow(table, existing.id, patch)
    return existing.id
  }
  const id = newId()
  await insertRows(table, [{ ...patch, ...onCreate, id, trip_id: tripId }])
  return id
}

/** Picks only [keys] from a row, for a form's starting values. */
export function pick<T extends object>(row: T | null | undefined, defaults: Record<string, unknown>): Record<string, unknown> {
  if (!row) return { ...defaults }
  const out: Record<string, unknown> = {}
  for (const k of Object.keys(defaults)) {
    const v = (row as Record<string, unknown>)[k]
    // A stored null (no time, nobody paid) shows as empty, not as the default for a new row.
    out[k] = v === undefined ? defaults[k] : v === null ? '' : v
  }
  return out
}

/** Coordinates in a Google Maps link ("@15.1,73.9" or "q=15.1,73.9"), like the phone's MapLinks. */
export function coordsFromMapsUrl(url: string): { latitude: number; longitude: number } | null {
  const m = url.match(/@(-?\d{1,2}\.\d+),(-?\d{1,3}\.\d+)/) ?? url.match(/[?&](?:q|query|ll|destination)=(-?\d{1,2}\.\d+),\s*(-?\d{1,3}\.\d+)/)
  if (!m) return null
  const latitude = Number(m[1])
  const longitude = Number(m[2])
  if (Math.abs(latitude) > 90 || Math.abs(longitude) > 180) return null
  return { latitude, longitude }
}
