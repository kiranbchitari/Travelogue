import { describe, expect, it } from 'vitest'
import {
  allOff, buildPlanner, DEFAULT_HOLIDAY_PREFS, holidayId, holidaysForYear, ideaToMark, isoWeekday, leaveIdeas, plusYear,
  publicHolidaysBetween, sharedBreaks, type DaysOff, type HolidayRow,
} from './holidays'
import { derived } from './ids'

const weekend = (marked: string[] = []): DaysOff => ({ marked: new Set(marked), weeklyOff: [6, 7] })

describe('dates', () => {
  it('knows weekdays and leap years', () => {
    expect(isoWeekday('2026-11-08')).toBe(7) // a Sunday
    expect(isoWeekday('2026-11-09')).toBe(1)
    expect(plusYear('2028-02-29')).toBe('2029-02-28')
  })
})

describe('holiday ids', () => {
  it('use the phone sync engine parts', () => {
    expect(holidayId('u1', 'ME', '2026-11-08')).toBe(derived('u1', 'holiday', 'ME', '2026-11-08'))
  })
})

describe('Indian holidays', () => {
  it('lists the fixed and festival days of 2026', () => {
    const y = holidaysForYear(2026)
    expect(y).toHaveLength(17)
    expect(y.find((h) => h.date === '2026-11-08')?.name).toBe('Diwali')
  })
  it('joins two holidays on one day', () => {
    // 2027: Independence Day and Milad-un-Nabi are both on 15 Aug.
    expect(publicHolidaysBetween('2027-08-15', '2027-08-15').get('2027-08-15')?.name).toBe('Independence Day & Milad-un-Nabi')
  })
  it('only has the fixed four in years without a list', () => {
    expect(holidaysForYear(2030)).toHaveLength(4)
  })
})

describe('sharedBreaks', () => {
  it('finds a long weekend when a Friday is off for both', () => {
    // Fri 6 Nov 2026 + weekend.
    const breaks = sharedBreaks('2026-11-01', '2026-11-30', [weekend(['2026-11-06']), weekend(['2026-11-06'])], new Map([['2026-11-06', 'Leave']]))
    expect(breaks).toEqual([{ start: '2026-11-06', end: '2026-11-08', labels: ['Leave'], days: 3 }])
  })
  it('ignores ordinary weekends and needs everyone', () => {
    expect(sharedBreaks('2026-11-01', '2026-11-30', [weekend(['2026-11-06']), weekend()])).toEqual([])
    expect(allOff('2026-11-07', [])).toBe(false)
  })
})

describe('leaveIdeas', () => {
  it('suggests a day of leave next to a holiday', () => {
    // Diwali 2026 is Sunday 8 Nov; Guru Nanak Jayanti is Tue 24 Nov: take Mon 23 for 21–24 Nov.
    const ph = publicHolidaysBetween('2026-11-01', '2026-11-30')
    const ideas = leaveIdeas('2026-11-01', '2026-11-30', [weekend(), weekend()], ph)
    const gn = ideas.find((i) => i.end === '2026-11-24')
    expect(gn).toBeDefined()
    expect(gn!.start).toBe('2026-11-21')
    expect(gn!.leaveDays).toEqual(['2026-11-23'])
    expect([...ideaToMark(gn!).entries()]).toEqual([['2026-11-24', 'Guru Nanak Jayanti'], ['2026-11-23', 'Leave']])
    // Nothing overlaps.
    for (const a of ideas) for (const b of ideas) if (a !== b) expect(a.end < b.start || b.end < a.start).toBe(true)
  })
})

describe('buildPlanner', () => {
  it('ignores deleted rows and owners no longer in the planner', () => {
    const row = (owner: string, date: string, deleted = false): HolidayRow => ({ id: owner + date, owner, date, label: '', created_at: 0, deleted })
    const s = buildPlanner(
      [row('ME', '2026-11-06'), row('PARTNER', '2026-11-06'), row('GONE', '2026-11-09'), row('ME', '2026-11-09', true)],
      DEFAULT_HOLIDAY_PREFS,
      '2026-11-01',
    )
    expect(s.upcomingBreaks[0]).toMatchObject({ start: '2026-11-06', end: '2026-11-08' })
    expect(s.marks.has('GONE')).toBe(false)
    expect(s.insights.daysOff.get('ME')).toBe(1)
  })
})
