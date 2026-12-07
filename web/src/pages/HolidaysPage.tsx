import { useMemo, useState, type ReactNode } from 'react'
import { useNavigate } from 'react-router-dom'
import { ErrorNote, Modal, Spinner } from '../components/ui'
import { useUid } from '../lib/auth'
import { todayIso } from '../lib/format'
import {
  BREAK_LENGTHS, DEFAULT_MY_NAME, DEFAULT_PARTNER_NAME, MAX_LABEL, MAX_NAME, MAX_PEOPLE, MAX_RANGE_DAYS, MIN_BREAK_DAYS, MONTHS_BACK,
  MONTH_COUNT, addMonths, buildPlanner, epochDay, fmt, ideaDetail, ideaToMark, isoWeekday, lengthOfMonth, listNames, markFor, monthOf,
  newPersonId, orderedWeekdays, plusDays, removePerson, setDay, setDays, titleNames, useHolidayPrefs, useHolidayRows, weekdayShortName,
  youAll, type HolidayPerson, type HolidayPrefs, type HolidayRow, type PlannerState, type PublicHoliday, type SharedBreak,
} from '../lib/holidays'
import { useRefresh } from '../lib/trip'
import './holidays.css'

const NO_ROWS: HolidayRow[] = []
const MAX_BREAKS_SHOWN = 6
const HOLIDAYS_COLLAPSED = 5
const IDEAS_COLLAPSED = 4

/** Each person's colour, by their place in the list (the phone's chart slots 3, 7, 9, 5, 6, 4). */
const personColor = (i: number) => `var(--hol-p${i % MAX_PEOPLE})`

/**
 * Everyone's calendars on one grid (the phone's HolidayPlannerScreen): days off marked for each person,
 * stretches everyone has off as a warm band, and below it what the year ahead could hold.
 */
export default function HolidaysPage() {
  const uid = useUid()
  const rows = useHolidayRows()
  const [prefs, setPrefs] = useHolidayPrefs()
  const refresh = useRefresh()
  const navigate = useNavigate()
  const today = todayIso()
  const [leftOut, setLeftOut] = useState<Set<string>>(new Set())
  const [minDays, setMinDays] = useState(MIN_BREAK_DAYS)
  const [page, setPage] = useState(MONTHS_BACK)
  const [editingDay, setEditingDay] = useState<string | null>(null)
  const [showPrefs, setShowPrefs] = useState(false)
  const [allHolidays, setAllHolidays] = useState(false)
  const [allIdeas, setAllIdeas] = useState(false)

  const all: HolidayRow[] = rows.data ?? NO_ROWS
  const s = useMemo(() => buildPlanner(all, prefs, today, { leftOut, minDays }), [all, prefs, today, leftOut, minDays])
  const month = addMonths(s.firstMonth, page)
  const showMonth = (iso: string) => {
    const p = (Number(iso.slice(0, 4)) - Number(s.firstMonth.slice(0, 4))) * 12 + (Number(iso.slice(5, 7)) - Number(s.firstMonth.slice(5, 7)))
    setPage(Math.max(0, Math.min(MONTH_COUNT - 1, p)))
  }
  const run = async (work: () => Promise<unknown>) => {
    try {
      await work()
    } catch (e) {
      window.alert(e instanceof Error ? e.message : String(e))
    } finally {
      refresh('holidays')
    }
  }

  const toggleGoing = (person: HolidayPerson) => {
    const isGoing = s.going.some((p) => p.id === person.id)
    if (isGoing && s.going.length <= 2) return
    const out = new Set(s.people.map((p) => p.id).filter((id) => !s.going.some((g) => g.id === id)))
    if (isGoing) out.add(person.id)
    else out.delete(person.id)
    setLeftOut(out)
  }

  if (rows.isLoading) return <Spinner label="Opening the holiday planner…" />

  const markedThisMonth = [...new Set([...s.marks.values()].flatMap((m) => [...m.keys()]))].filter((d) => monthOf(d) === monthOf(month)).sort()
  const upcoming = s.upcomingBreaks.slice(0, MAX_BREAKS_SHOWN)
  const ideas = s.insights.ideas
  const holidays = s.upcomingPublicHolidays
  const you = youAll(s.going)

  return (
    <div className="hol">
      <div className="page-head">
        <div>
          <div className="overline">Time off</div>
          <h1 className="page-title">Holiday planner</h1>
          <p className="muted">{titleNames(s.people.map((p) => p.name))}</p>
        </div>
        <button className="btn" onClick={() => setShowPrefs(true)}>People and days off</button>
      </div>
      <ErrorNote error={rows.error} />

      <div className="hol-layout">
        <div className="hol-cal-col">
          <div className="card hol-cal">
            <MonthHeader
              month={month}
              s={s}
              showToday={page !== MONTHS_BACK}
              canBack={page > 0}
              canForward={page < MONTH_COUNT - 1}
              onPrevious={() => setPage(page - 1)}
              onNext={() => setPage(page + 1)}
              onToday={() => setPage(MONTHS_BACK)}
            />
            <MonthGrid month={month} s={s} onDay={setEditingDay} />
            <Legend s={s} />
          </div>
        </div>

        <div className="hol-lists">
          {markedThisMonth.length > 0 && (
            <HolSection title={`Marked in ${fmt.monthName(month)}`}>
              <div className="card hol-list">
                {markedThisMonth.map((d) => <MarkedDayRow key={d} date={d} s={s} onClick={() => setEditingDay(d)} />)}
              </div>
            </HolSection>
          )}

          <HolSection
            title="Time off together"
            subtitle={`Stretches of ${s.minDays} or more days ${s.going.length === s.people.length ? you : listNames(s.going.map((p) => p.name))} have off`}
          >
            <div className="filters hol-filters">
              {s.people.length > 2 && (
                <>
                  {s.people.map((p, i) => {
                    const going = s.going.some((g) => g.id === p.id)
                    return (
                      <button
                        key={p.id}
                        className={`filter ${going ? 'on' : ''}`}
                        aria-label={going ? `${p.name} is coming, tap to leave out` : `Include ${p.name}`}
                        onClick={() => toggleGoing(p)}
                      >
                        <span className="dot" style={{ background: personColor(i) }} /> {p.name}
                      </button>
                    )
                  })}
                  <span className="hol-divider" />
                </>
              )}
              {BREAK_LENGTHS.map((n) => (
                <button key={n} className={`filter ${s.minDays === n ? 'on' : ''}`} onClick={() => setMinDays(n)}>{n}+ days</button>
              ))}
            </div>
            <div className="card hol-list">
              {upcoming.length === 0 && (
                <p className="muted hol-empty">
                  {s.minDays > MIN_BREAK_DAYS
                    ? `No stretch of ${s.minDays} days or more yet. Try a shorter length, or look at the leave ideas below.`
                    : `Nothing yet. Tap a day on the calendar to mark who is off. When a day ${you} have off sits next to a weekend, the long weekend appears here.`}
                </p>
              )}
              {upcoming.map((b) => (
                <ActionRow
                  key={b.start}
                  title={fmt.range(b.start, b.end)}
                  detail={[fmt.days(b.days), ...b.labels].join(' · ')}
                  action="Plan trip"
                  onClick={() => showMonth(b.start)}
                  onAction={() => navigate(`/trips?new=1&start=${b.start > today ? b.start : today}&end=${b.end}`)}
                />
              ))}
            </div>
          </HolSection>

          <HolSection title="Insights" subtitle="The next 12 months at a glance">
            <Insights s={s} onDay={setEditingDay} onShow={showMonth} />
          </HolSection>

          {ideas.length > 0 && (
            <HolSection title="Leave ideas" subtitle="A little leave that opens up a long break">
              <div className="card hol-list">
                {(allIdeas ? ideas : ideas.slice(0, IDEAS_COLLAPSED)).map((idea) => (
                  <ActionRow
                    key={idea.start}
                    title={`${fmt.days(idea.days)} off · ${fmt.range(idea.start, idea.end)}`}
                    detail={ideaDetail(idea, you)}
                    action="Mark"
                    onClick={() => showMonth(idea.start)}
                    onAction={() => {
                      showMonth(idea.start)
                      return run(() => markFor(uid, all, s.going.map((p) => p.id), ideaToMark(idea)))
                    }}
                  />
                ))}
                {ideas.length > IDEAS_COLLAPSED && <ShowAll expanded={allIdeas} count={ideas.length} onToggle={() => setAllIdeas(!allIdeas)} />}
              </div>
            </HolSection>
          )}

          {holidays.length > 0 && (
            <HolSection title="Indian holidays" subtitle="Tap who gets each one off">
              <div className="card hol-list">
                {(allHolidays ? holidays : holidays.slice(0, HOLIDAYS_COLLAPSED)).map((h) => (
                  <PublicHolidayRow
                    key={h.date}
                    h={h}
                    s={s}
                    onShow={() => showMonth(h.date)}
                    onToggle={(p) => run(() => setDay(uid, all, p.id, h.date, !s.marked(p, h.date), h.name))}
                  />
                ))}
                {holidays.length > HOLIDAYS_COLLAPSED && <ShowAll expanded={allHolidays} count={holidays.length} onToggle={() => setAllHolidays(!allHolidays)} />}
              </div>
              <p className="small muted hol-foot">
                Central government holiday list. Eid, Muharram and Milad-un-Nabi follow the moon and can move by a day.
              </p>
            </HolSection>
          )}
        </div>
      </div>

      {editingDay && (
        <DayDialog
          date={editingDay}
          s={s}
          onClose={() => setEditingDay(null)}
          onSave={(until, mark, clear, label) =>
            run(async () => {
              await setDays(uid, all, editingDay, until, mark, clear, label)
              setEditingDay(null)
            })
          }
        />
      )}
      {showPrefs && (
        <PrefsDialog
          prefs={prefs}
          onClose={() => setShowPrefs(false)}
          onSave={(next) =>
            run(async () => {
              const kept = new Set(next.extras.map((p) => p.id))
              const removed = prefs.extras.filter((p) => !kept.has(p.id))
              setPrefs({
                ...next,
                myName: next.myName.trim() || DEFAULT_MY_NAME,
                partnerName: next.partnerName.trim() || DEFAULT_PARTNER_NAME,
              })
              setLeftOut(new Set())
              for (const p of removed) await removePerson(all, p.id)
              setShowPrefs(false)
            })
          }
        />
      )}
    </div>
  )
}

function HolSection({ title, subtitle, children }: { title: string; subtitle?: string; children: ReactNode }) {
  return (
    <section className="hol-section">
      <h2 className="hol-section-title">{title}</h2>
      {subtitle && <p className="small muted hol-section-sub">{subtitle}</p>}
      {children}
    </section>
  )
}

// =============================================================================================
// Calendar
// =============================================================================================

function MonthHeader({
  month, s, showToday, canBack, canForward, onPrevious, onNext, onToday,
}: {
  month: string
  s: PlannerState
  showToday: boolean
  canBack: boolean
  canForward: boolean
  onPrevious: () => void
  onNext: () => void
  onToday: () => void
}) {
  const m = monthOf(month)
  const together = [...s.breakDays].filter((d) => monthOf(d) === m).length
  const holidays = [...s.publicHolidays.keys()].filter((d) => monthOf(d) === m).length
  const summary = [
    month.slice(0, 4),
    together > 0 ? `${fmt.days(together)} together` : null,
    holidays > 0 ? (holidays === 1 ? '1 holiday' : `${holidays} holidays`) : null,
  ].filter(Boolean).join(' · ')
  return (
    <div className="hol-month-head">
      <div className="row gap-s">
        <h2 className="grow">{fmt.monthName(month)}</h2>
        {showToday && <button className="hol-pill" onClick={onToday}>Today</button>}
        <button className="hol-circle" aria-label="Previous month" disabled={!canBack} onClick={onPrevious}>‹</button>
        <button className="hol-circle" aria-label="Next month" disabled={!canForward} onClick={onNext}>›</button>
      </div>
      <div className="small muted">{summary}</div>
    </div>
  )
}

/** Always six rows, so every month is the same height; spare cells show the neighbouring months, faded. */
function MonthGrid({ month, s, onDay }: { month: string; s: PlannerState; onDay: (d: string) => void }) {
  const weekdays = orderedWeekdays()
  const lead = (isoWeekday(month) - weekdays[0]! + 7) % 7
  const cells = Array.from({ length: 42 }, (_, i) => plusDays(month, i - lead))
  return (
    <div className="hol-grid" role="grid">
      {weekdays.map((w) => <div key={w} className="hol-weekday">{weekdayShortName(w)}</div>)}
      {cells.map((d, i) =>
        monthOf(d) === monthOf(month)
          ? <DayCell key={d} date={d} column={i % 7} s={s} onClick={() => onDay(d)} />
          : <div key={d} className="hol-cell hol-outside"><span>{Number(d.slice(8, 10))}</span></div>,
      )}
    </div>
  )
}

function DayCell({ date, column, s, onClick }: { date: string; column: number; s: PlannerState; onClick: () => void }) {
  const marked = s.people.map((p, i) => ({ p, i })).filter(({ p }) => s.marked(p, date))
  const inBreak = s.breakDays.has(date)
  const holiday = s.publicHolidays.get(date)
  const isToday = date === s.today
  const disc = inBreak
    ? 'transparent'
    : s.allOff(date)
      ? 'var(--accent-soft)'
      : marked.length
        ? `color-mix(in srgb, ${personColor(marked[0]!.i)} 16%, transparent)`
        : 'transparent'
  const day = Number(date.slice(8, 10))
  const startsHere = column === 0 || day === 1 || !s.breakDays.has(plusDays(date, -1))
  const endsHere = column === 6 || day === lengthOfMonth(date) || !s.breakDays.has(plusDays(date, 1))
  const description = [
    fmt.weekday(date),
    holiday?.name,
    ...marked.map(({ p }) => `${p.name} off`),
    inBreak ? 'time off together' : null,
  ].filter(Boolean).join(', ')
  return (
    <div className="hol-cell">
      {inBreak && <span className={`hol-band ${startsHere ? 'start' : ''} ${endsHere ? 'end' : ''}`} />}
      <button className={`hol-disc ${date < s.today ? 'past' : ''}`} style={{ background: disc }} onClick={onClick} aria-label={description} title={description}>
        <span className={`hol-num ${isToday ? 'today' : ''}`}>{day}</span>
        <span className={`hol-dots ${marked.length > 4 ? 'crowded' : ''}`}>
          {marked.map(({ p, i }) => <span key={p.id} style={{ background: personColor(i) }} />)}
        </span>
      </button>
      {holiday && <span className="hol-emoji" aria-hidden="true">{holiday.emoji}</span>}
    </div>
  )
}

function Legend({ s }: { s: PlannerState }) {
  return (
    <div className="hol-legend">
      {s.people.map((p, i) => (
        <span key={p.id}><span className="hol-swatch" style={{ background: personColor(i) }} />{p.name}</span>
      ))}
      <span><span className="hol-swatch band" />Together {s.minDays}+ days</span>
      {s.prefs.showIndianHolidays && <span><span className="hol-swatch-emoji">🪔</span>Indian holiday</span>}
    </div>
  )
}

// =============================================================================================
// Lists
// =============================================================================================

function ShowAll({ expanded, count, onToggle }: { expanded: boolean; count: number; onToggle: () => void }) {
  return <button className="hol-show-all" onClick={onToggle}>{expanded ? 'SHOW FEWER' : `SHOW ALL ${count}`}</button>
}

function ActionRow({
  title, detail, action, onClick, onAction,
}: { title: string; detail: string; action: string; onClick: () => void; onAction: () => unknown }) {
  const [busy, setBusy] = useState(false)
  return (
    <div className="hol-row" role="button" tabIndex={0} onClick={onClick} onKeyDown={(e) => e.key === 'Enter' && onClick()}>
      <div className="grow">
        <strong>{title}</strong>
        <div className="small muted">{detail}</div>
      </div>
      <button
        className="hol-pill"
        disabled={busy}
        onClick={async (e) => {
          e.stopPropagation()
          setBusy(true)
          try {
            await onAction()
          } finally {
            setBusy(false)
          }
        }}
      >
        {busy ? '…' : action}
      </button>
    </div>
  )
}

function MarkedDayRow({ date, s, onClick }: { date: string; s: PlannerState; onClick: () => void }) {
  const label = s.label(date)
  const marked = s.people.map((p, i) => ({ p, i })).filter(({ p }) => s.marked(p, date))
  return (
    <div className="hol-row" role="button" tabIndex={0} onClick={onClick} onKeyDown={(e) => e.key === 'Enter' && onClick()}>
      <div className="grow">
        <strong>{fmt.weekdayShort(date)}</strong>
        {label && <div className="small muted">{label}</div>}
      </div>
      <div className="row gap-s">
        {marked.map(({ p, i }) =>
          marked.length > 2
            ? <span key={p.id} className="hol-initial" style={{ background: personColor(i) }} title={p.name}>{initialOf(p.name)}</span>
            : <span key={p.id} className="hol-tag" style={{ color: personColor(i), background: `color-mix(in srgb, ${personColor(i)} 14%, transparent)` }}>{p.name}</span>,
        )}
      </div>
    </div>
  )
}

const initialOf = (name: string) => name.trim().slice(0, 1).toUpperCase() || '?'

function PersonToggle({ name, index, on, tinted, onClick }: { name: string; index: number; on: boolean; tinted: boolean; onClick: () => void }) {
  const color = personColor(index)
  return (
    <button
      className={`hol-toggle ${on ? 'on' : ''}`}
      style={{ background: on ? color : 'transparent', borderColor: on ? color : undefined, color: on ? '#fff' : tinted ? color : undefined }}
      aria-label={on ? `${name} is off, tap to clear` : `Mark ${name} off`}
      title={on ? `${name} is off, tap to clear` : `Mark ${name} off`}
      onClick={(e) => {
        e.stopPropagation()
        onClick()
      }}
    >
      {initialOf(name)}
    </button>
  )
}

function PublicHolidayRow({
  h, s, onShow, onToggle,
}: { h: PublicHoliday; s: PlannerState; onShow: () => void; onToggle: (p: HolidayPerson) => void }) {
  const onSharedWeekend = s.going.every((p) => p.weeklyOff.includes(isoWeekday(h.date)))
  const beside = s.people.length <= 3
  const toggles = (
    <div className="row gap-s">
      {s.people.map((p, i) => (
        <PersonToggle key={p.id} name={p.name} index={i} on={s.marked(p, h.date)} tinted={s.people.length > 2} onClick={() => onToggle(p)} />
      ))}
    </div>
  )
  return (
    <div className="hol-row hol-holiday" role="button" tabIndex={0} onClick={onShow} onKeyDown={(e) => e.key === 'Enter' && onShow()}>
      <div className="row gap grow">
        <span className="hol-emoji-badge">{h.emoji}</span>
        <div className="grow">
          <strong>{h.name}</strong>
          <div className="small muted">
            {fmt.weekdayShort(h.date)}
            {h.date.slice(0, 4) !== s.today.slice(0, 4) && ` ${h.date.slice(0, 4)}`}
            {onSharedWeekend && ' · already a day off'}
          </div>
        </div>
        {beside && toggles}
      </div>
      {!beside && <div className="hol-toggles-below">{toggles}</div>}
    </div>
  )
}

// =============================================================================================
// Insights
// =============================================================================================

function Insights({ s, onDay, onShow }: { s: PlannerState; onDay: (d: string) => void; onShow: (d: string) => void }) {
  const i = s.insights
  const next = i.nextBreak
  const longest = i.longestBreak
  const two = s.going.length === 2
  const lines: ReactNode[] = []
  const describe = (b: SharedBreak, withDays: boolean) =>
    [fmt.range(b.start, b.end), ...(withDays ? [fmt.days(b.days)] : []), ...b.labels].join(' · ')

  if (i.markedDays === 0) {
    lines.push(
      <Insight key="start" emoji="👋" title="Start with the holidays you already know">
        {s.prefs.showIndianHolidays
          ? 'Tap the round buttons beside each Indian holiday below, or any day on the calendar.'
          : 'Tap any day on the calendar to mark who is off.'}
      </Insight>,
    )
  }
  if (next) {
    const wait = epochDay(next.start) - epochDay(s.today)
    lines.push(
      <Insight
        key="next"
        emoji="🧳"
        title={wait <= 0 ? `You are ${s.going.length > 2 ? 'all' : 'both'} off right now` : wait === 1 ? 'Time off together starts tomorrow' : `Next time off together in ${wait} days`}
        onClick={() => onShow(next.start)}
      >
        {describe(next, true)}
      </Insight>,
    )
  } else if (i.markedDays > 0) {
    lines.push(
      <Insight key="none" emoji="🧩" title="No long break together yet">
        Your days off do not line up into {s.minDays} days in a row. The leave ideas below can help.
      </Insight>,
    )
  }
  if (longest && longest !== next) {
    lines.push(
      <Insight key="longest" emoji="🏆" title={`Longest stretch together: ${fmt.days(longest.days)}`} onClick={() => onShow(longest.start)}>
        {describe(longest, false)}
      </Insight>,
    )
  }
  const first = i.partDays[0]
  if (first) {
    const n = i.partDays.length
    lines.push(
      <Insight
        key="part"
        emoji="🙋"
        title={two ? (n === 1 ? '1 day only one of you has off' : `${n} days only one of you has off`) : n === 1 ? '1 day not all of you have off' : `${n} days not all of you have off`}
        onClick={() => onDay(first.date)}
      >
        {two
          ? `Next is ${fmt.weekdayShort(first.date)}, when only ${first.off[0]?.name ?? ''} is off. Tap to change it.`
          : `Next is ${fmt.weekdayShort(first.date)}, when ${listNames(first.working.map((p) => p.name))} ${first.working.length === 1 ? 'is' : 'are'} not off. Tap to change it.`}
      </Insight>,
    )
  }
  if (i.weekendHolidays.length > 0) {
    const n = i.weekendHolidays.length
    lines.push(
      <Insight key="weekend" emoji="😴" title={n === 1 ? '1 holiday lands on your weekend' : `${n} holidays land on your weekend`}>
        {listNames(i.weekendHolidays.map((h) => h.name))} fall on a day {youAll(s.going)} already have off, so they add no extra time.
      </Insight>,
    )
  }

  return (
    <div className="card hol-insights">
      <div className="hol-figures">
        {s.people.map((p, idx) => (
          <div key={p.id} className="hol-figure">
            <strong style={{ color: personColor(idx) }}>{i.daysOff.get(p.id) ?? 0}</strong>
            <span className="overline">{p.name} off</span>
          </div>
        ))}
        <div className="hol-figure">
          <strong className="hol-gold">{i.daysTogether}</strong>
          <span className="overline">Together</span>
        </div>
      </div>
      <div className="hol-insight-lines">{lines}</div>
    </div>
  )
}

function Insight({ emoji, title, children, onClick }: { emoji: string; title: string; children: ReactNode; onClick?: () => void }) {
  return (
    <div
      className={`hol-insight ${onClick ? 'clickable' : ''}`}
      role={onClick ? 'button' : undefined}
      tabIndex={onClick ? 0 : undefined}
      onClick={onClick}
      onKeyDown={(e) => onClick && e.key === 'Enter' && onClick()}
    >
      <span className="hol-insight-emoji">{emoji}</span>
      <div className="grow">
        <strong>{title}</strong>
        <div className="small muted">{children}</div>
      </div>
    </div>
  )
}

// =============================================================================================
// Dialogs
// =============================================================================================

/** Marks one day, or a stretch starting on it, as off for any of the people in the planner. */
function DayDialog({
  date, s, onClose, onSave,
}: {
  date: string
  s: PlannerState
  onClose: () => void
  onSave: (until: string, mark: Set<string>, clear: Set<string>, label: string) => Promise<unknown>
}) {
  const holiday = s.publicHolidays.get(date)
  // How the day stood when it opened: only a switch turned off clears anything.
  const [wasOff] = useState(() => new Set(s.people.filter((p) => s.marked(p, date)).map((p) => p.id)))
  const [off, setOff] = useState(() => new Set(wasOff))
  const [label, setLabel] = useState(() => s.label(date) || (holiday?.name ?? '').slice(0, MAX_LABEL))
  const [until, setUntil] = useState('')
  const [busy, setBusy] = useState(false)
  const untilError = until
    ? until < date
      ? `Pick ${fmt.dayMonth(date)} or a later day`
      : epochDay(until) - epochDay(date) >= MAX_RANGE_DAYS
        ? 'Pick a stretch of up to a year'
        : null
    : null
  const weekdayName = fmt.weekdayName(date)

  return (
    <Modal title={fmt.weekday(date)} onClose={onClose}>
      <form
        className="form"
        onSubmit={async (e) => {
          e.preventDefault()
          if (untilError) return
          setBusy(true)
          try {
            await onSave(until || date, off, new Set([...wasOff].filter((id) => !off.has(id))), label)
          } finally {
            setBusy(false)
          }
        }}
      >
        {holiday && <p className="muted">{holiday.emoji}  {holiday.name} · Indian public holiday</p>}
        <div className="overline">Who is off?</div>
        <div className="hol-switches">
          {s.people.map((p, i) => (
            <label key={p.id} className="hol-switch-row">
              <span className="hol-swatch" style={{ background: personColor(i) }} />
              <span className="grow">
                <strong>{p.name}</strong>
                {p.weeklyOff.includes(isoWeekday(date)) && <span className="small muted"> · Already off every {weekdayName}</span>}
              </span>
              <input
                type="checkbox"
                className="hol-switch"
                checked={off.has(p.id)}
                onChange={(e) => {
                  const next = new Set(off)
                  if (e.target.checked) next.add(p.id)
                  else next.delete(p.id)
                  setOff(next)
                }}
              />
            </label>
          ))}
        </div>
        <label className="field">
          <span className="field-label">Name (optional)</span>
          <input value={label} maxLength={MAX_LABEL} placeholder="Diwali, annual leave…" onChange={(e) => setLabel(e.target.value.slice(0, MAX_LABEL))} />
        </label>
        <label className="field">
          <span className="field-label">Until (optional)</span>
          <div className="row gap-s">
            <input type="date" value={until} min={date} onChange={(e) => setUntil(e.target.value)} aria-invalid={!!untilError} />
            {until && <button type="button" className="btn btn-ghost btn-small" onClick={() => setUntil('')}>Clear</button>}
          </div>
          {untilError ? <span className="field-hint danger">{untilError}</span> : !until && <span className="field-hint">Just this day</span>}
        </label>
        <div className="form-actions">
          <button type="button" className="btn btn-ghost" onClick={onClose}>Cancel</button>
          <button className="btn btn-primary" disabled={!!untilError || busy}>{busy ? 'Saving…' : 'Save'}</button>
        </div>
      </form>
    </Modal>
  )
}

/** Everyone in the planner, their weekly days off and the public holiday layer; nothing changes until Save. */
function PrefsDialog({ prefs, onClose, onSave }: { prefs: HolidayPrefs; onClose: () => void; onSave: (p: HolidayPrefs) => Promise<unknown> }) {
  const [people, setPeople] = useState<HolidayPerson[]>(() => [
    { id: 'ME', name: prefs.myName, weeklyOff: prefs.myWeeklyOff },
    { id: 'PARTNER', name: prefs.partnerName, weeklyOff: prefs.partnerWeeklyOff },
    ...prefs.extras,
  ])
  const [indian, setIndian] = useState(prefs.showIndianHolidays)
  const [busy, setBusy] = useState(false)
  const removed = prefs.extras.filter((old) => !people.some((p) => p.id === old.id))
  const weekdays = orderedWeekdays()
  const update = (i: number, change: Partial<HolidayPerson>) => setPeople(people.map((p, at) => (at === i ? { ...p, ...change } : p)))

  return (
    <Modal title="People and days off" onClose={onClose}>
      <form
        className="form"
        onSubmit={async (e) => {
          e.preventDefault()
          const named = people.map((p, i) => ({ ...p, name: p.name.trim() || (i >= 2 ? `Person ${i + 1}` : p.name.trim()) }))
          setBusy(true)
          try {
            await onSave({
              myName: named[0]!.name,
              partnerName: named[1]!.name,
              myWeeklyOff: named[0]!.weeklyOff,
              partnerWeeklyOff: named[1]!.weeklyOff,
              showIndianHolidays: indian,
              extras: named.slice(2),
            })
          } finally {
            setBusy(false)
          }
        }}
      >
        {people.map((p, i) => (
          <div key={p.id} className="hol-person">
            {i >= 2 && (
              <div className="row gap-s">
                <span className="hol-swatch" style={{ background: personColor(i) }} />
                <span className="overline grow">Person {i + 1}</span>
                <button type="button" className="hol-pill" onClick={() => setPeople(people.filter((_, at) => at !== i))}>Remove</button>
              </div>
            )}
            <label className="field">
              <span className="field-label">{i === 0 ? 'Your name' : i === 1 ? "Partner's name" : 'Name'}</span>
              <input value={p.name} maxLength={MAX_NAME} autoCapitalize="words" onChange={(e) => update(i, { name: e.target.value.slice(0, MAX_NAME) })} />
            </label>
            <div className="overline">{i === 0 ? 'Your weekly days off' : 'Their weekly days off'}</div>
            <div className="hol-weekpills">
              {weekdays.map((w) => {
                const on = p.weeklyOff.includes(w)
                return (
                  <button
                    key={w}
                    type="button"
                    className={on ? 'on' : ''}
                    aria-pressed={on}
                    onClick={() => update(i, { weeklyOff: on ? p.weeklyOff.filter((x) => x !== w) : [...p.weeklyOff, w].sort() })}
                  >
                    {weekdayShortName(w)}
                  </button>
                )
              })}
            </div>
          </div>
        ))}
        {people.length < MAX_PEOPLE && (
          <button type="button" className="btn" onClick={() => setPeople([...people, { id: newPersonId(), name: '', weeklyOff: [6, 7] }])}>
            + Add person
          </button>
        )}
        <label className="hol-switch-row">
          <span className="grow">
            <strong>Indian public holidays</strong>
            <div className="small muted">Show them on the calendar and in leave ideas</div>
          </span>
          <input type="checkbox" className="hol-switch" checked={indian} onChange={(e) => setIndian(e.target.checked)} />
        </label>
        {removed.length > 0 && (
          <p className="small danger">Saving removes {listNames(removed.map((p) => p.name || 'them'))} and the days off marked for them.</p>
        )}
        <div className="form-actions">
          <button type="button" className="btn btn-ghost" onClick={onClose}>Cancel</button>
          <button className="btn btn-primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button>
        </div>
      </form>
    </Modal>
  )
}

