/**
 * DEVELOPMENT ONLY: a sample trip for checking screens on `npm run dev` without touching real data.
 * Turn it on with `localStorage.setItem('travelogue:demo', 'true')` and reload; turn it off by removing
 * the key. Reads of the real account still go to Supabase, and the sample trip's rows are added to the
 * answers. Writes that touch the sample trip are dropped here and never reach the server. Production
 * builds never include this file (see lib/supabase.ts).
 */

const T = '00000000-0000-4000-8000-00000000d001'
const PRIYA = '00000000-0000-4000-8000-00000000d0aa'
const id = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`

export const DEMO_TRIP_ID = T
export const demoOn = () => typeof localStorage !== 'undefined' && localStorage.getItem('travelogue:demo') === 'true'

const iso = (offset: number) => {
  const d = new Date()
  d.setDate(d.getDate() + offset)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function myUid(): string {
  for (const k of Object.keys(localStorage)) {
    if (k.startsWith('sb-') && k.endsWith('-auth-token')) {
      try {
        return JSON.parse(localStorage.getItem(k)!).user.id
      } catch {
        /* ignore */
      }
    }
  }
  return ''
}

function rows(): Record<string, Record<string, unknown>[]> {
  const me = myUid()
  const now = Date.now()
  const at = (dayOffset: number, hhmm: string) => `${iso(dayOffset)}T${hhmm}:00`
  const mod = (h: number) => new Date(now - h * 3600_000).toISOString()
  const base = (n: number, by = me, hoursAgo = 48) => ({ id: id(n), trip_id: T, deleted: false, created_by: by, updated_by: by, modified_at: mod(hoursAgo) })
  const cat = (name: string, icon: string, color: number) => ({ category_name: name, category_icon: icon, category_color: color })
  const kiran = id(901)
  const priya = id(902)
  const days = Array.from({ length: 8 }, (_, i) => ({ ...base(100 + i), date: iso(i - 3), title: i === 0 ? 'Arrival' : '', notes: '' }))
  return {
    trips: [{
      id: T, owner_id: me, name: 'Kyoto in Winter (sample)', destination: 'Kyoto', country: 'Japan', start_date: iso(-3), end_date: iso(4),
      traveller_count: 2, description: 'Temples, tea houses and a day trip to Osaka.', cover_path: 'media/demo/cover.svg', cover_focus_x: 0.5,
      cover_focus_y: 0.5, cover_zoom: 1, status: 'ONGOING', budget: 150000, currency: 'INR', travel_type: 'FRIENDS',
      notes: 'Carry cash for small shrines. Rail pass activates on day 2.', archived: false, created_at: now - 30 * 86400_000,
      updated_at: now, deleted: false, created_by: me, modified_at: mod(1),
    }],
    travellers: [
      { id: kiran, user_id: me, name: 'Kiran', created_at: now, deleted: false },
      { id: priya, user_id: me, name: 'Priya', created_at: now, deleted: false },
    ],
    trip_travellers: [
      { ...base(911), traveller_id: kiran, sort_order: 0 },
      { ...base(912), traveller_id: priya, sort_order: 1 },
    ],
    currency_rates: [{ ...base(920), currency: 'JPY', rate: 0.56 }],
    expenses: [
      { ...base(201), title: 'Shinkansen to Kyoto', amount: 28000, currency: 'JPY', ...cat('Transportation', 'transport', 0xff2f5d62), date: iso(-3), time: '09:10:00', location: 'Tokyo Station', paid_by_traveller_id: kiran, payment_method: 'CARD', description: '', receipt_path: null, notes: '', split_type: 'EQUAL', created_at: now },
      { ...base(202, PRIYA, 3), title: 'Ramen at Ichiran', amount: 2400, currency: 'JPY', ...cat('Restaurants', 'restaurant', 0xffd98b84), date: iso(-2), time: '13:00:00', location: 'Gion', paid_by_traveller_id: priya, payment_method: 'CASH', description: '', receipt_path: null, notes: '', split_type: 'EQUAL', created_at: now - 3 * 3600_000 },
      { ...base(203), title: 'Ryokan deposit', amount: 32000, currency: 'INR', ...cat('Hotel / Accommodation', 'hotel', 0xff7a4e6b), date: iso(-3), time: null, location: '', paid_by_traveller_id: kiran, payment_method: 'UPI', description: '', receipt_path: null, notes: '', split_type: 'EQUAL', created_at: now },
      { ...base(204), title: 'Fushimi Inari snacks', amount: 1500, currency: 'JPY', ...cat('Food', 'food', 0xffc5603c), date: iso(-1), time: '11:30:00', location: 'Fushimi', paid_by_traveller_id: kiran, payment_method: 'CASH', description: '', receipt_path: null, notes: '', split_type: 'NONE', created_at: now },
      { ...base(205), title: 'Tea ceremony', amount: 9000, currency: 'JPY', ...cat('Activities', 'activity', 0xff7d8f5e), date: iso(0), time: '15:00:00', location: 'Higashiyama', paid_by_traveller_id: priya, payment_method: 'CARD', description: '', receipt_path: null, notes: '', split_type: 'EQUAL', created_at: now },
      { ...base(206), title: 'Souvenirs', amount: 40, currency: 'USD', ...cat('Shopping', 'shopping', 0xffc99a2e), date: iso(0), time: '18:00:00', location: 'Nishiki Market', paid_by_traveller_id: kiran, payment_method: 'CARD', description: '', receipt_path: null, notes: '', split_type: 'NONE', created_at: now },
    ],
    expense_splits: [
      ...[201, 202, 203, 205].flatMap((e, i) => {
        const amt = [28000, 2400, 32000, 9000][i]! / 2
        return [{ ...base(300 + i * 2), expense_id: id(e), traveller_id: kiran, amount: amt }, { ...base(301 + i * 2), expense_id: id(e), traveller_id: priya, amount: amt }]
      }),
    ],
    settlements: [{ ...base(320), from_traveller_id: priya, to_traveller_id: kiran, amount: 5000, date: iso(-1), note: '', created_at: now }],
    hotels: [
      { ...base(401), name: 'Ryokan Sakura', address: 'Higashiyama, Kyoto', check_in: iso(-3), check_out: iso(1), room_type: 'Tatami suite', booking_reference: 'RS-2291', booking_platform: 'Booking.com', phone: '+81 75 000 0000', price_per_night: 16000, total_price: 64000, currency: 'INR', payment_status: 'PARTIALLY_PAID', amenities: 'Onsen, breakfast', review: { overallRating: 5, review: 'Quiet, kind staff, perfect breakfast.' }, created_at: now },
      { ...base(402), name: 'Osaka Bay Hotel', address: 'Minato, Osaka', check_in: iso(1), check_out: iso(4), room_type: 'Double', booking_reference: 'OB-77', booking_platform: 'Agoda', phone: '', price_per_night: 9000, total_price: 27000, currency: 'INR', payment_status: 'PENDING', amenities: '', review: {}, created_at: now },
    ],
    itinerary_days: days,
    itinerary_activities: [
      { ...base(501), day_id: days[0]!.id, name: 'Check in and walk Gion', location: 'Gion', start_time: '17:00:00', end_time: '19:00:00', description: '', estimated_cost: null, actual_cost: null, status: 'COMPLETED', photo_path: null, notes: '', sort_order: 0 },
      { ...base(502), day_id: days[2]!.id, name: 'Fushimi Inari at sunrise', location: 'Fushimi', start_time: '06:30:00', end_time: '10:00:00', description: 'Go early to beat the crowds.', estimated_cost: 0, actual_cost: null, status: 'COMPLETED', photo_path: null, notes: '', sort_order: 0 },
      { ...base(503), day_id: days[3]!.id, name: 'Kiyomizu-dera', location: 'Higashiyama', start_time: '09:00:00', end_time: '11:00:00', description: '', estimated_cost: 400, actual_cost: null, status: 'PLANNED', photo_path: null, notes: '', sort_order: 0 },
      { ...base(504, PRIYA, 2), day_id: days[3]!.id, name: 'Tea ceremony', location: 'Higashiyama', start_time: '15:00:00', end_time: '16:00:00', description: '', estimated_cost: 4500, actual_cost: null, status: 'PLANNED', photo_path: null, notes: '', sort_order: 1 },
      { ...base(505), day_id: days[5]!.id, name: 'Day trip to Osaka Castle', location: 'Osaka', start_time: '10:00:00', end_time: null, description: '', estimated_cost: null, actual_cost: null, status: 'PLANNED', photo_path: null, notes: '', sort_order: 0 },
    ],
    places: [
      { ...base(601), name: 'Fushimi Inari Taisha', address: 'Fushimi, Kyoto', maps_url: '', latitude: 34.9671, longitude: 135.7727, category: 'HISTORICAL', visit_date: iso(-1), description: 'Thousands of vermilion gates up the mountain.', rating: 5, notes: '', created_at: now },
      { ...base(602), name: 'Kiyomizu-dera', address: 'Higashiyama, Kyoto', maps_url: '', latitude: 34.9949, longitude: 135.785, category: 'ATTRACTION', visit_date: iso(-2), description: 'Wooden stage over the valley.', rating: 4, notes: '', created_at: now },
      { ...base(603), name: 'Yasaka Shrine', address: 'Gion, Kyoto', maps_url: '', latitude: 35.0037, longitude: 135.7786, category: 'HISTORICAL', visit_date: iso(-2), description: '', rating: 4, notes: '', created_at: now + 1 },
      { ...base(604, PRIYA, 1), name: 'Nara Park', address: 'Nara', maps_url: '', latitude: 34.685, longitude: 135.843, category: 'NATURE', visit_date: iso(0), description: 'Deer everywhere.', rating: 5, notes: '', created_at: now },
      { ...base(605), name: 'Osaka Castle', address: 'Chuo, Osaka', maps_url: '', latitude: 34.6873, longitude: 135.5262, category: 'HISTORICAL', visit_date: iso(2), description: '', rating: 0, notes: '', created_at: now },
    ],
    bookings: [
      { ...base(701), title: 'Flight BLR → NRT', type: 'FLIGHT', provider: 'ANA', reference: 'NH828', from_place: 'Bengaluru', to_place: 'Tokyo Narita', departure: at(-4, '23:40'), arrival: at(-3, '07:15'), amount: 52000, currency: 'INR', payment_status: 'PAID', notes: '', created_at: now },
      { ...base(702), title: 'Haruka to Kansai airport', type: 'TRAIN', provider: 'JR West', reference: 'HK-19', from_place: 'Osaka', to_place: 'Kansai Airport', departure: at(4, '08:05'), arrival: at(4, '09:20'), amount: 3600, currency: 'JPY', payment_status: 'PENDING', notes: '', created_at: now },
    ],
    contacts: [{ ...base(801), name: 'Ryokan front desk', type: 'HOTEL_RECEPTION', phone: '+81 75 000 0000', whatsapp: '', address: 'Higashiyama', associated_with: 'Ryokan Sakura', description: '', notes: '', created_at: now }],
    diary_entries: [
      { ...base(851), title: 'A thousand gates', body: 'We started before sunrise and had the upper paths almost to ourselves. The light through the torii was unreal.', date_time: at(-1, '10:30'), location: 'Fushimi Inari', mood: 'AMAZED', created_at: now, updated_at: now },
      { ...base(852, PRIYA, 2), title: 'Rain in Gion', body: 'Lanterns reflected in the wet stone. Found a tiny bar with six seats.', date_time: at(-2, '21:00'), location: 'Gion', mood: 'CALM', created_at: now - 2 * 3600_000, updated_at: now },
    ],
    diary_entry_tags: [{ ...base(861), entry_id: id(851), tag_name: 'temples' }, { ...base(862), entry_id: id(851), tag_name: 'sunrise' }],
    trip_photos: [
      ...[0, 1, 2, 3, 4, 5].map((n) => ({ ...base(1001 + n, n < 2 ? PRIYA : me, n < 2 ? 1 : 30), owner_type: 'GENERAL', owner_id: null, relative_path: `media/demo/p${n}.svg`, caption: n === 0 ? 'Morning in Gion' : '', taken_at: at(n % 3 - 2, `${String(8 + n).padStart(2, "0")}:15`), is_favourite: n % 2 === 0, width: 1200, height: 800, size_bytes: 1, sort_order: n, created_at: now - n * 1000 })),
      { ...base(1010), owner_type: 'DIARY', owner_id: id(851), relative_path: 'media/demo/p6.svg', caption: 'Upper gates', taken_at: at(-1, '07:40'), is_favourite: true, width: 1200, height: 800, size_bytes: 1, sort_order: 0, created_at: now },
      { ...base(1011), owner_type: 'PLACE', owner_id: id(601), relative_path: 'media/demo/p7.svg', caption: '', taken_at: at(-1, '08:20'), is_favourite: false, width: 1200, height: 800, size_bytes: 1, sort_order: 0, created_at: now },
      { ...base(1012), owner_type: 'HOTEL', owner_id: id(401), relative_path: 'media/demo/p8.svg', caption: 'Our room', taken_at: at(-3, '16:00'), is_favourite: false, width: 1200, height: 800, size_bytes: 1, sort_order: 0, created_at: now },
    ],
    documents: [],
  }
}

function people() {
  const me = myUid()
  return [
    { trip_id: T, user_id: me, role: 'owner', email: '', full_name: 'You', avatar_url: '', phone: '', joined_at: new Date(Date.now() - 20 * 86400_000).toISOString() },
    { trip_id: T, user_id: PRIYA, role: 'editor', email: 'priya@example.com', full_name: 'Priya', avatar_url: '', phone: '+91 98765 43210', joined_at: new Date(Date.now() - 5 * 3600_000).toISOString() },
  ]
}

/** Keeps the rows that pass PostgREST's eq / neq / in / gte / lte filters in [params]; other filters pass. */
function filter(list: Record<string, unknown>[], params: URLSearchParams) {
  return list.filter((r) => {
    for (const [col, expr] of params) {
      if (['select', 'order', 'limit', 'offset', 'on_conflict', 'columns'].includes(col)) continue
      const dot = expr.indexOf('.')
      const op = expr.slice(0, dot)
      const val = expr.slice(dot + 1)
      const v = r[col]
      const s = v == null ? 'null' : String(v)
      if (op === 'eq' && s !== val) return false
      if (op === 'neq' && s === val) return false
      if (op === 'in' && !val.replace(/^\(|\)$/g, '').split(',').map((x) => x.replace(/"/g, '')).includes(s)) return false
      if (op === 'gte' && s < val) return false
      if (op === 'lte' && s > val) return false
    }
    return true
  })
}

const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } })

/** The fetch Supabase uses while the demo is on. */
export const demoFetch: typeof fetch = async (input, init) => {
  const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url)
  const method = (init?.method ?? 'GET').toUpperCase()
  const m = url.pathname.match(/\/rest\/v1\/(rpc\/)?([a-z_]+)$/)
  if (!m) return fetch(input, init)
  const [, rpc, name] = m
  const body = typeof init?.body === 'string' ? init.body : ''

  if (method !== 'GET' && !rpc) {
    // Writes that touch the sample trip stay here.
    if (url.search.includes(T) || body.includes(T) || /0000-4000-8000-0000000/.test(url.search + body)) {
      return new Response(null, { status: 204 })
    }
    return fetch(input, init)
  }

  const real = await fetch(input, init)
  if (!real.ok) return real
  const data = await real.clone().json().catch(() => null)
  if (!Array.isArray(data)) return real
  let extra: Record<string, unknown>[] = []
  if (rpc && name === 'my_trip_people') extra = people()
  else if (!rpc) extra = filter(rows()[name!] ?? [], url.searchParams)
  return json([...data, ...extra])
}

/** Coloured stand-ins for the sample trip's photos. */
export function demoImage(key: string): string | undefined {
  if (!key.startsWith('demo/')) return undefined
  const n = Number(key.replace(/\D/g, '')) || 0
  const hues = [18, 200, 340, 140, 40, 260, 12, 170, 300, 90]
  const h = hues[n % hues.length]
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="800"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="hsl(${h},70%,72%)"/><stop offset="1" stop-color="hsl(${(h + 60) % 360},55%,38%)"/></linearGradient></defs><rect width="1200" height="800" fill="url(#g)"/><circle cx="900" cy="230" r="110" fill="hsla(45,100%,92%,.75)"/><path d="M0 640 L300 420 L520 600 L760 380 L1200 700 L1200 800 L0 800Z" fill="hsla(${h},40%,20%,.55)"/></svg>`
  return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg)
}
