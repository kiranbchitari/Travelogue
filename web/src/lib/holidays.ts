import { useQuery } from '@tanstack/react-query'
import { useMemo } from 'react'
import { useUid } from './auth'
import { softDelete, upsertRows } from './db'
import { todayIso } from './format'
import { derived } from './ids'
import { usePref } from './prefs'
import { must, supabase } from './supabase'

/**
 * The holiday planner (the phone's domain/Holidays.kt, IndianHolidays.kt, HolidaysViewModel.kt and
 * HolidayRepository.kt). One `holidays` row is one day off for one person; weekly days off and the people
 * themselves are settings the phone keeps on the device, so here they live in this browser.
 */

// =============================================================================================
// Dates, as ISO "yyyy-MM-dd" strings
// =============================================================================================

const DAY_MS = 86_400_000
const utc = (iso: string) => new Date(iso + 'T00:00:00Z')
/** Days since 1970-01-01, like LocalDate.toEpochDay(). */
export const epochDay = (iso: string) => Math.round(utc(iso).getTime() / DAY_MS)
export const fromEpochDay = (n: number) => new Date(n * DAY_MS).toISOString().slice(0, 10)
export const plusDays = (iso: string, n: number) => fromEpochDay(epochDay(iso) + n)
/** ISO weekday: 1 = Monday … 7 = Sunday. */
export const isoWeekday = (iso: string) => utc(iso).getUTCDay() || 7
export const isoDate = (y: number, month: number, d: number) =>
  `${y}-${String(month).padStart(2, '0')}-${String(d).padStart(2, '0')}`
/** "yyyy-MM" of a date. */
export const monthOf = (iso: string) => iso.slice(0, 7)
/** The first day of the month [n] months after [iso]'s month. */
export function addMonths(iso: string, n: number) {
  const y = Number(iso.slice(0, 4))
  const m = Number(iso.slice(5, 7)) - 1 + n
  return isoDate(y + Math.floor(m / 12), ((m % 12) + 12) % 12 + 1, 1)
}
export function lengthOfMonth(iso: string) {
  const d = new Date(Date.UTC(Number(iso.slice(0, 4)), Number(iso.slice(5, 7)), 0))
  return d.getUTCDate()
}
export const endOfMonth = (iso: string) => iso.slice(0, 8) + String(lengthOfMonth(iso)).padStart(2, '0')
/** A year after [iso] (29 Feb becomes 28 Feb), like LocalDate.plusYears(1). */
export function plusYear(iso: string) {
  const y = Number(iso.slice(0, 4)) + 1
  const m = iso.slice(5, 7)
  const last = lengthOfMonth(`${y}-${m}-01`)
  return `${y}-${m}-${String(Math.min(Number(iso.slice(8, 10)), last)).padStart(2, '0')}`
}
/** Every date from [from] to [to], inclusive. */
export function datesFrom(from: string, to: string): string[] {
  const out: string[] = []
  for (let n = epochDay(from), end = epochDay(to); n <= end; n++) out.push(fromEpochDay(n))
  return out
}

const f = (iso: string, o: Intl.DateTimeFormatOptions) => utc(iso).toLocaleDateString(undefined, { ...o, timeZone: 'UTC' })

/** The phone's Fmt for planner dates. */
export const fmt = {
  dayMonth: (iso: string) => f(iso, { day: 'numeric', month: 'short' }),
  date: (iso: string) => f(iso, { day: 'numeric', month: 'short', year: 'numeric' }),
  /** "Tue, 4 Mar" */
  weekdayShort: (iso: string) => f(iso, { weekday: 'short', day: 'numeric', month: 'short' }),
  /** "Tuesday, 4 March" */
  weekday: (iso: string) => f(iso, { weekday: 'long', day: 'numeric', month: 'long' }),
  monthName: (iso: string) => f(iso, { month: 'long' }),
  weekdayName: (iso: string) => f(iso, { weekday: 'long' }),
  /** "12 – 18 Mar 2026", "28 Feb – 3 Mar 2026", "30 Dec 2025 – 2 Jan 2026" */
  range(start: string, end: string) {
    if (start === end) return fmt.date(start)
    if (start.slice(0, 4) !== end.slice(0, 4)) return `${fmt.date(start)} – ${fmt.date(end)}`
    if (start.slice(5, 7) !== end.slice(5, 7)) return `${fmt.dayMonth(start)} – ${fmt.date(end)}`
    return `${Number(start.slice(8, 10))} – ${fmt.date(end)}`
  },
  days: (n: number) => (n === 1 ? '1 day' : `${n} days`),
}

/** The weekday this browser's locale starts its week on (ISO number). */
export function firstDayOfWeek(): number {
  try {
    const loc = new Intl.Locale(navigator.language) as Intl.Locale & {
      getWeekInfo?: () => { firstDay: number }
      weekInfo?: { firstDay: number }
    }
    const info = loc.getWeekInfo?.() ?? loc.weekInfo
    if (info?.firstDay) return info.firstDay
  } catch {
    // Older browsers: Monday.
  }
  return 1
}

/** ISO weekdays in this locale's order. */
export const orderedWeekdays = () => {
  const first = firstDayOfWeek()
  return Array.from({ length: 7 }, (_, i) => ((first - 1 + i) % 7) + 1)
}

/** "Mon" for ISO weekday 1. 1 Jan 2024 was a Monday. */
export const weekdayShortName = (isoDay: number) => f(isoDate(2024, 1, isoDay), { weekday: 'short' })

// =============================================================================================
// India's public holidays (bundled, as on the phone)
// =============================================================================================

export interface PublicHoliday {
  date: string
  name: string
  emoji: string
}

type Entry = [month: number, day: number, name: string, emoji: string]

const FIXED: Entry[] = [
  [1, 26, 'Republic Day', '🇮🇳'],
  [8, 15, 'Independence Day', '🇮🇳'],
  [10, 2, 'Gandhi Jayanti', '🕊️'],
  [12, 25, 'Christmas', '🎄'],
]

const HOLI = '🎨'
const EID = '🌙'
const RAM_NAVAMI = '🏹'
const MAHAVIR = '🙏'
const GOOD_FRIDAY = '✝️'
const BUDDHA = '☸️'
const JANMASHTAMI = '🦚'
const DUSSEHRA = '🔥'
const DIWALI = '🪔'
const GURU_NANAK = '🙏'

/**
 * Central government (gazetted) festival holidays, from DoPT's office memoranda. Years not listed show the
 * four fixed holidays only. Id-ul-Fitr, Id-ul-Zuha, Muharram and Milad-un-Nabi can move by a day.
 */
const FESTIVALS: Record<number, Entry[]> = {
  2026: [
    [3, 4, 'Holi', HOLI],
    [3, 21, 'Id-ul-Fitr', EID],
    [3, 26, 'Ram Navami', RAM_NAVAMI],
    [3, 31, 'Mahavir Jayanti', MAHAVIR],
    [4, 3, 'Good Friday', GOOD_FRIDAY],
    [5, 1, 'Buddha Purnima', BUDDHA],
    [5, 27, 'Id-ul-Zuha (Bakrid)', EID],
    [6, 26, 'Muharram', EID],
    [8, 26, 'Milad-un-Nabi', EID],
    [9, 4, 'Janmashtami', JANMASHTAMI],
    [10, 20, 'Dussehra', DUSSEHRA],
    [11, 8, 'Diwali', DIWALI],
    [11, 24, 'Guru Nanak Jayanti', GURU_NANAK],
  ],
  2027: [
    [3, 10, 'Id-ul-Fitr', EID],
    [3, 23, 'Holi', HOLI],
    [3, 26, 'Good Friday', GOOD_FRIDAY],
    [4, 15, 'Ram Navami', RAM_NAVAMI],
    [4, 19, 'Mahavir Jayanti', MAHAVIR],
    [5, 17, 'Id-ul-Zuha (Bakrid)', EID],
    [5, 20, 'Buddha Purnima', BUDDHA],
    [6, 16, 'Muharram', EID],
    [8, 15, 'Milad-un-Nabi', EID],
    [8, 25, 'Janmashtami', JANMASHTAMI],
    [10, 9, 'Dussehra', DUSSEHRA],
    [10, 29, 'Diwali', DIWALI],
    [11, 14, 'Guru Nanak Jayanti', GURU_NANAK],
  ],
}

/** One entry per date, in date order; two holidays on one day are shown together ("A & B"). */
export function holidaysForYear(year: number): PublicHoliday[] {
  const byDate = new Map<string, Entry[]>()
  for (const e of [...FIXED, ...(FESTIVALS[year] ?? [])]) {
    const d = isoDate(year, e[0], e[1])
    byDate.set(d, [...(byDate.get(d) ?? []), e])
  }
  return [...byDate.entries()]
    .map(([date, es]) => ({ date, name: es.map((e) => e[2]).join(' & '), emoji: es[0]![3] }))
    .sort((a, b) => a.date.localeCompare(b.date))
}

/** Holidays from [from] to [to] inclusive, keyed by date. */
export function publicHolidaysBetween(from: string, to: string): Map<string, PublicHoliday> {
  const out = new Map<string, PublicHoliday>()
  for (let y = Number(from.slice(0, 4)); y <= Number(to.slice(0, 4)); y++) {
    for (const h of holidaysForYear(y)) if (h.date >= from && h.date <= to) out.set(h.date, h)
  }
  return out
}

// =============================================================================================
// People and their weekly days off (kept in this browser, like the phone keeps them on the device)
// =============================================================================================

export const ME = 'ME'
export const PARTNER = 'PARTNER'
export const MAX_PEOPLE = 6
export const MAX_NAME = 24
export const MAX_LABEL = 60
export const MAX_RANGE_DAYS = 366
export const MIN_BREAK_DAYS = 3
export const BREAK_LENGTHS = [MIN_BREAK_DAYS, 5, 7]
const WEEKEND = [6, 7]
export const DEFAULT_MY_NAME = 'Me'
export const DEFAULT_PARTNER_NAME = 'Wife'

export interface HolidayPerson {
  id: string
  name: string
  /** ISO weekdays this person never works. */
  weeklyOff: number[]
}

export interface HolidayPrefs {
  myName: string
  partnerName: string
  myWeeklyOff: number[]
  partnerWeeklyOff: number[]
  /** Show India's public holidays on the calendar and use them for leave ideas. */
  showIndianHolidays: boolean
  /** Anyone added beyond the first two, in the order they were added. */
  extras: HolidayPerson[]
}

export const DEFAULT_HOLIDAY_PREFS: HolidayPrefs = {
  myName: DEFAULT_MY_NAME,
  partnerName: DEFAULT_PARTNER_NAME,
  myWeeklyOff: WEEKEND,
  partnerWeeklyOff: WEEKEND,
  showIndianHolidays: true,
  extras: [],
}

/** Everyone in the planner: me, my partner, then anyone added. */
export function peopleOf(p: HolidayPrefs): HolidayPerson[] {
  return [
    { id: ME, name: p.myName, weeklyOff: p.myWeeklyOff },
    { id: PARTNER, name: p.partnerName, weeklyOff: p.partnerWeeklyOff },
    ...p.extras,
  ]
}

/** An added person's id: 8 characters, as the phone makes them. */
export const newPersonId = () => crypto.randomUUID().slice(0, 8)

export function useHolidayPrefs(): [HolidayPrefs, (p: HolidayPrefs) => void] {
  const [stored, set] = usePref<Partial<HolidayPrefs>>('holiday_prefs', DEFAULT_HOLIDAY_PREFS)
  const prefs = useMemo(() => ({ ...DEFAULT_HOLIDAY_PREFS, ...stored }), [stored])
  return [prefs, set]
}

// =============================================================================================
// Rows
// =============================================================================================

export interface HolidayRow {
  id: string
  owner: string
  date: string
  label: string
  created_at: number
  deleted: boolean
}

/** All my holiday rows, deleted ones too (writes reuse their ids). RLS keeps it to my own. */
export function useHolidayRows() {
  const uid = useUid()
  return useQuery({
    queryKey: ['holidays'],
    queryFn: async () => {
      const out: HolidayRow[] = []
      for (let from = 0; ; from += 1000) {
        const rows = must(
          await supabase.from('holidays').select('id, owner, date, label, created_at, deleted').order('id').range(from, from + 999),
        ) as HolidayRow[]
        out.push(...rows)
        if (rows.length < 1000) return out
      }
    },
    enabled: !!uid,
  })
}

/** The phone's id for a holiday row (SyncEngine: derived(uid, "holiday", owner, date)). */
export const holidayId = (uid: string, owner: string, date: string) => derived(uid, 'holiday', owner, date)

type Mode = 'set' | 'ifAbsent' | 'ifAbsentFill'
interface Op {
  owner: string
  date: string
  label: string
  mode: Mode
}

const keyOf = (owner: string, date: string) => `${owner}|${date}`

/**
 * Applies marks and clears the way the phone's Room DAO does: `set` upserts with the label, `ifAbsent`
 * inserts only when the day isn't marked, `ifAbsentFill` also names an unnamed mark. A day marked before and
 * then cleared gets its old row back, so devices keep agreeing on one row per person and day.
 */
async function apply(uid: string, rows: HolidayRow[], ops: Op[], clear: HolidayRow[]) {
  const index = new Map<string, HolidayRow>()
  for (const r of rows) {
    const k = keyOf(r.owner, r.date)
    const have = index.get(k)
    if (!have || (have.deleted && !r.deleted)) index.set(k, r)
  }
  const cleared = new Set(clear.map((r) => r.id))
  const upserts = new Map<string, Record<string, unknown>>()
  for (const op of ops) {
    const label = op.label.trim().slice(0, MAX_LABEL)
    const have = index.get(keyOf(op.owner, op.date))
    const live = have && !have.deleted && !cleared.has(have.id)
    if (live) {
      const relabel = (op.mode === 'set' && have.label !== label) || (op.mode === 'ifAbsentFill' && !have.label.trim() && label)
      if (relabel) upserts.set(have.id, { id: have.id, owner: op.owner, date: op.date, label, created_at: have.created_at })
    } else {
      const id = have?.id ?? holidayId(uid, op.owner, op.date)
      upserts.set(id, { id, owner: op.owner, date: op.date, label, created_at: Date.now() })
    }
  }
  const stillCleared = clear.filter((r) => !upserts.has(r.id))
  await softDelete('holidays', stillCleared.map((r) => r.id))
  await upsertRows('holidays', [...upserts.values()])
}

const liveRows = (rows: HolidayRow[]) => rows.filter((r) => !r.deleted)

/**
 * The day sheet's Save, for every day from [start] to [end]: people in [mark] get the days off, people in
 * [clear] lose any mark, nobody else is touched. Only [start] is renamed to [label]; later days that were
 * already marked keep their own name and only gain [label] if they had none.
 */
export async function setDays(
  uid: string, rows: HolidayRow[], start: string, end: string, mark: Set<string>, clear: Set<string>, label: string,
) {
  if (end < start || epochDay(end) - epochDay(start) >= MAX_RANGE_DAYS) throw new Error('Pick a stretch of up to a year')
  const toClear = liveRows(rows).filter((r) => clear.has(r.owner) && !mark.has(r.owner) && r.date >= start && r.date <= end)
  const ops: Op[] = []
  const later = datesFrom(start, end).slice(1)
  for (const owner of mark) {
    ops.push({ owner, date: start, label, mode: 'set' })
    for (const d of later) ops.push({ owner, date: d, label, mode: 'ifAbsentFill' })
  }
  await apply(uid, rows, ops, toClear)
}

/** Marks or clears one day for one person, leaving everyone else alone. */
export async function setDay(uid: string, rows: HolidayRow[], owner: string, date: string, off: boolean, label: string) {
  if (off) await apply(uid, rows, [{ owner, date, label, mode: 'set' }], [])
  else await apply(uid, rows, [], liveRows(rows).filter((r) => r.owner === owner && r.date === date))
}

/** Marks each day (date → name) off for every one of [owners], keeping marks already there. */
export async function markFor(uid: string, rows: HolidayRow[], owners: string[], days: Map<string, string>) {
  const ops: Op[] = []
  for (const [date, label] of days) for (const owner of owners) ops.push({ owner, date, label, mode: 'ifAbsent' })
  await apply(uid, rows, ops, [])
}

/** Forgets every day marked for someone removed from the planner. */
export async function removePerson(rows: HolidayRow[], owner: string) {
  await softDelete('holidays', liveRows(rows).filter((r) => r.owner === owner).map((r) => r.id))
}

// =============================================================================================
// The planner (HolidayPlanner)
// =============================================================================================

/** One person's time off: the days marked for them and the weekdays they never work. */
export interface DaysOff {
  marked: Set<string>
  weeklyOff: number[]
}

const isOffFor = (d: DaysOff, date: string) => d.marked.has(date) || d.weeklyOff.includes(isoWeekday(date))

/** True when every one of [people] is off on [date]. Nobody at all is never "everyone". */
export const allOff = (date: string, people: DaysOff[]) => people.length > 0 && people.every((p) => isOffFor(p, date))

/** A run of consecutive days that everyone has off. */
export interface SharedBreak {
  start: string
  end: string
  labels: string[]
  days: number
}

const span = (start: string, end: string) => epochDay(end) - epochDay(start) + 1

/**
 * Every run of at least [minDays] days between [from] and [to] on which all [people] are off, through a
 * marked day or a weekly day off, named by the labels of the marked days in it.
 */
export function sharedBreaks(
  from: string, to: string, people: DaysOff[], labels: Map<string, string> = new Map(), minDays = MIN_BREAK_DAYS,
): SharedBreak[] {
  const out: SharedBreak[] = []
  let runStart: string | null = null
  const close = (last: string) => {
    const start = runStart
    runStart = null
    if (!start || span(start, last) < minDays) return
    const names: string[] = []
    for (const d of datesFrom(start, last)) {
      const n = labels.get(d)?.trim()
      if (n && !names.some((x) => x.toLowerCase() === n.toLowerCase())) names.push(n)
    }
    out.push({ start, end: last, labels: names, days: span(start, last) })
  }
  for (let n = epochDay(from), end = epochDay(to); n <= end; n++) {
    const day = fromEpochDay(n)
    if (allOff(day, people)) runStart ??= day
    else close(fromEpochDay(n - 1))
  }
  close(to)
  return out
}

/** A stretch everyone could have off by taking [leaveDays] as leave; [holidays] still need marking. */
export interface LeaveIdea {
  start: string
  end: string
  leaveDays: string[]
  holidays: PublicHoliday[]
  days: number
}

export const LEAVE_LABEL = 'Leave'
const MAX_LEAVE_DAYS = 2
const MIN_DAYS_FOR_LEAVE = [3, 4, 5]

/** Every day that still has to be marked for the idea to happen, with a name for it. */
export function ideaToMark(idea: LeaveIdea): Map<string, string> {
  const out = new Map<string, string>()
  for (const h of idea.holidays) out.set(h.date, h.name)
  for (const d of idea.leaveDays) out.set(d, LEAVE_LABEL)
  return out
}

/**
 * Leave that opens up long breaks between [from] and [to]. Public holidays count as days everyone could have
 * off; runs of such days one or two working days apart are joined and those days become the leave. Ideas
 * needing nothing marked are already breaks and are dropped. The best non-overlapping ones (most days off
 * beyond the leave spent, then longest) come back in date order.
 */
export function leaveIdeas(
  from: string, to: string, people: DaysOff[], publicHolidays: Map<string, PublicHoliday>, max = 12,
): LeaveIdea[] {
  if (people.length === 0) return []
  const everyoneOff = (d: string) => allOff(d, people)
  const runs: [string, string][] = []
  let runStart: string | null = null
  for (let n = epochDay(from), end = epochDay(to); n <= end; n++) {
    const day = fromEpochDay(n)
    const free = everyoneOff(day) || publicHolidays.has(day)
    if (free && runStart == null) runStart = day
    if (!free && runStart != null) {
      runs.push([runStart, fromEpochDay(n - 1)])
      runStart = null
    }
  }
  if (runStart != null) runs.push([runStart, to])

  const candidates: LeaveIdea[] = []
  for (let i = 0; i < runs.length; i++) {
    const leave: string[] = []
    let j = i
    for (;;) {
      const start = runs[i]![0]
      const end = runs[j]![1]
      const length = span(start, end)
      const unmarked = datesFrom(start, end)
        .filter((d) => !leave.includes(d) && !everyoneOff(d))
        .map((d) => publicHolidays.get(d))
        .filter((h): h is PublicHoliday => !!h)
      if (length >= MIN_DAYS_FOR_LEAVE[leave.length]! && (leave.length > 0 || unmarked.length > 0)) {
        candidates.push({ start, end, leaveDays: [...leave], holidays: unmarked, days: length })
      }
      const next = runs[j + 1]
      if (!next) break
      const gap = epochDay(next[0]) - epochDay(end) - 1 > 0 ? datesFrom(plusDays(end, 1), plusDays(next[0], -1)) : []
      if (leave.length + gap.length > MAX_LEAVE_DAYS) break
      leave.push(...gap)
      j++
    }
  }

  const picked: LeaveIdea[] = []
  candidates
    .sort((a, b) => (b.days - b.leaveDays.length) - (a.days - a.leaveDays.length) || b.days - a.days || a.start.localeCompare(b.start))
    .forEach((c) => {
      if (picked.length < max && !picked.some((p) => !(c.end < p.start) && !(c.start > p.end))) picked.push(c)
    })
  return picked.sort((a, b) => a.start.localeCompare(b.start))
}

// =============================================================================================
// The planner's state (HolidaysViewModel.build)
// =============================================================================================

/** The calendar spans a year back and three years ahead. */
export const MONTHS_BACK = 12
export const MONTH_COUNT = 48

/** A marked day that some of the people going have off and others don't. */
export interface PartDay {
  date: string
  off: HolidayPerson[]
  working: HolidayPerson[]
}

export interface PlannerInsights {
  /** Marked days ahead for each person, by id. */
  daysOff: Map<string, number>
  breaks: SharedBreak[]
  daysTogether: number
  partDays: PartDay[]
  weekendHolidays: PublicHoliday[]
  ideas: LeaveIdea[]
  markedDays: number
  nextBreak: SharedBreak | null
  longestBreak: SharedBreak | null
}

export interface PlanFilter {
  leftOut: Set<string>
  minDays: number
}

export const DEFAULT_FILTER: PlanFilter = { leftOut: new Set(), minDays: MIN_BREAK_DAYS }

export interface PlannerState {
  today: string
  prefs: HolidayPrefs
  people: HolidayPerson[]
  /** Each person's marked days (date → row), by person id. */
  marks: Map<string, Map<string, HolidayRow>>
  /** Who "together" means: everyone, unless the filter leaves some out. */
  going: HolidayPerson[]
  minDays: number
  breaks: SharedBreak[]
  breakDays: Set<string>
  publicHolidays: Map<string, PublicHoliday>
  insights: PlannerInsights
  firstMonth: string
  upcomingBreaks: SharedBreak[]
  upcomingPublicHolidays: PublicHoliday[]
  isOff: (person: HolidayPerson, date: string) => boolean
  /** True when everyone going is off, through a marked day or a weekly day off. */
  allOff: (date: string) => boolean
  /** The first name anyone gave the day. */
  label: (date: string) => string
  marked: (person: HolidayPerson, date: string) => boolean
}

export function buildPlanner(rows: HolidayRow[], prefs: HolidayPrefs, today: string, filter: PlanFilter = DEFAULT_FILTER): PlannerState {
  const firstMonth = addMonths(today, -MONTHS_BACK)
  const rangeStart = firstMonth
  const rangeEnd = endOfMonth(addMonths(firstMonth, MONTH_COUNT - 1))
  const people = peopleOf(prefs)
  // Days marked for someone no longer in the planner are ignored.
  const marks = new Map<string, Map<string, HolidayRow>>(people.map((p) => [p.id, new Map()]))
  for (const r of rows) if (!r.deleted) marks.get(r.owner)?.set(r.date, r)
  const days = (p: HolidayPerson) => marks.get(p.id)!
  const goingFiltered = people.filter((p) => !filter.leftOut.has(p.id))
  // "Together" takes at least two people; a filter leaving fewer falls back to everyone.
  const going = goingFiltered.length >= 2 ? goingFiltered : people
  const goingDays: DaysOff[] = going.map((p) => ({ marked: new Set(days(p).keys()), weeklyOff: p.weeklyOff }))
  const isOff = (p: HolidayPerson, d: string) => days(p).has(d) || p.weeklyOff.includes(isoWeekday(d))

  const labels = new Map<string, string>()
  for (const p of people) for (const h of days(p).values()) if (h.label.trim() && !labels.has(h.date)) labels.set(h.date, h.label)
  const breaks = sharedBreaks(rangeStart, rangeEnd, goingDays, labels, filter.minDays)
  const breakDays = new Set<string>()
  for (const b of breaks) for (const d of datesFrom(b.start, b.end)) breakDays.add(d)
  const publicHolidays = prefs.showIndianHolidays ? publicHolidaysBetween(rangeStart, rangeEnd) : new Map<string, PublicHoliday>()

  // Insights look one year ahead.
  const horizon = plusDays(plusYear(today), -1)
  const ahead = (d: string) => d >= today && d <= horizon
  const goingMarked = [...new Set(going.flatMap((p) => [...days(p).keys()]))].filter(ahead).sort()
  const partDays: PartDay[] = []
  for (const d of goingMarked) {
    const off = going.filter((p) => isOff(p, d))
    const working = going.filter((p) => !isOff(p, d))
    if (working.length) partDays.push({ date: d, off, working })
  }
  const breaksAhead = breaks.filter((b) => b.end >= today && b.start <= horizon)
  const daysOff = new Map(people.map((p) => [p.id, [...days(p).keys()].filter(ahead).length]))
  const insights: PlannerInsights = {
    daysOff,
    breaks: breaksAhead,
    daysTogether: breaksAhead.reduce((s, b) => s + span(b.start > today ? b.start : today, b.end < horizon ? b.end : horizon), 0),
    partDays,
    weekendHolidays: [...publicHolidays.values()]
      .filter((h) => ahead(h.date) && going.every((p) => p.weeklyOff.includes(isoWeekday(h.date))))
      .sort((a, b) => a.date.localeCompare(b.date)),
    ideas: leaveIdeas(today, horizon, goingDays, publicHolidays).filter((i) => i.days >= filter.minDays),
    markedDays: [...daysOff.values()].reduce((a, b) => a + b, 0),
    nextBreak: breaksAhead[0] ?? null,
    longestBreak: breaksAhead.reduce<SharedBreak | null>((m, b) => (!m || b.days > m.days ? b : m), null),
  }
  const yearOn = plusYear(today)
  return {
    today, prefs, people, marks, going, minDays: filter.minDays, breaks, breakDays, publicHolidays, insights, firstMonth,
    upcomingBreaks: breaks.filter((b) => b.end >= today),
    upcomingPublicHolidays: [...publicHolidays.values()].filter((h) => h.date >= today && h.date < yearOn).sort((a, b) => a.date.localeCompare(b.date)),
    isOff,
    allOff: (d) => going.every((p) => isOff(p, d)),
    label: (d) => {
      for (const p of people) {
        const l = days(p).get(d)?.label
        if (l?.trim()) return l
      }
      return ''
    },
    marked: (p, d) => days(p).has(d),
  }
}

/** The next stretch of three or more days everyone in the planner has off (the Home card's line). */
export function useNextTimeOff(): { start: string; end: string; days: number } | null {
  const rows = useHolidayRows().data
  const [prefs] = useHolidayPrefs()
  const today = todayIso()
  return useMemo(() => {
    if (!rows) return null
    const next = buildPlanner(rows, prefs, today).upcomingBreaks[0]
    return next ? { start: next.start, end: next.end, days: next.days } : null
  }, [rows, prefs, today])
}

// =============================================================================================
// Wording
// =============================================================================================

/** "you both" for two people, "you all" for more. */
export const youAll = (going: HolidayPerson[]) => (going.length > 2 ? 'you all' : 'you both')

export function listNames(names: string[]): string {
  if (names.length === 0) return ''
  if (names.length === 1) return names[0]!
  if (names.length === 2) return `${names[0]} and ${names[1]}`
  return `${names[0]}, ${names[1]} and ${names.length - 2} more`
}

/** "Kiran & Asha", "Kiran, Asha & Mum". */
export function titleNames(names: string[]): string {
  if (names.length <= 2) return names.join(' & ')
  if (names.length === 3) return `${names[0]}, ${names[1]} & ${names[2]}`
  return `${names[0]}, ${names[1]} & ${names.length - 2} more`
}

export function ideaDetail(idea: LeaveIdea, you: string): string {
  const holidays = listNames(idea.holidays.map((h) => h.name))
  const leave = idea.leaveDays.map(fmt.weekdayShort).join(' and ')
  if (idea.leaveDays.length === 0) return `No leave needed if ${you} get ${holidays} off`
  if (!holidays) return `Take ${leave} as leave`
  return `Take ${leave} as leave, with ${holidays} off`
}
