import { md5 } from 'js-md5'

/**
 * Java's UUID.nameUUIDFromBytes("travelogue:" + parts.join("|")): the ids the phone gives rows that
 * two devices may create on their own (a trip's days, its travellers, rates, tags), so the web and the
 * phone land on the same server row instead of making duplicates. Must match SyncEngine.derived().
 */
export function derived(...parts: (string | null | undefined)[]): string {
  const text = 'travelogue:' + parts.map((p) => p ?? '').join('|')
  const bytes = md5.array(new TextEncoder().encode(text))
  bytes[6] = (bytes[6] & 0x0f) | 0x30
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = bytes.map((b) => b.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}

export const newId = () => crypto.randomUUID()

export const ids = {
  day: (tripId: string, date: string) => derived('day', tripId, date),
  traveller: (uid: string, name: string) => derived(uid, 'traveller', name.trim().toLowerCase()),
  category: (uid: string, name: string) => derived(uid, 'category', name.trim().toLowerCase()),
  tripTraveller: (tripId: string, travellerId: string) => derived('trip_traveller', tripId, travellerId),
  rate: (tripId: string, currency: string) => derived('rate', tripId, currency.toUpperCase()),
  entryTag: (entryId: string, tag: string) => derived('entry_tag', entryId, tag.toLowerCase()),
}
