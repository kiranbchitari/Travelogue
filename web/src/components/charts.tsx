import { useState } from 'react'

/**
 * Small SVG charts for the money screens, drawn the way the phone draws them: a donut with a total in the
 * middle, bars you can tap for the amount, a running-total area, and the budget ring. No chart library.
 */

export interface Slice {
  label: string
  value: number
  color: string
}

const TAU = Math.PI * 2

function arc(cx: number, cy: number, r: number, a0: number, a1: number) {
  const large = a1 - a0 > Math.PI ? 1 : 0
  const x0 = cx + r * Math.sin(a0)
  const y0 = cy - r * Math.cos(a0)
  const x1 = cx + r * Math.sin(a1)
  const y1 = cy - r * Math.cos(a1)
  return `M ${x0} ${y0} A ${r} ${r} 0 ${large} 1 ${x1} ${y1}`
}

/** Slices with a centre label ("Total" and the amount, or the picked slice); the legend picks too. */
export function Donut({ slices, format, centreLabel = 'Total' }: { slices: Slice[]; format: (v: number) => string; centreLabel?: string }) {
  const [picked, setPicked] = useState<number | null>(null)
  const list = slices.filter((s) => s.value > 0)
  const total = list.reduce((a, s) => a + s.value, 0)
  if (total <= 0) return null
  const size = 200
  const r = 78
  const stroke = 26
  let a = 0
  const sel = picked != null ? list[picked] : undefined
  return (
    <div className="chart-donut">
      <svg viewBox={`0 0 ${size} ${size}`} width={size} height={size} role="img" aria-label="Spending by category">
        <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke="var(--chip)" strokeWidth={stroke} />
        {list.map((s, i) => {
          const a0 = a
          const a1 = a + (s.value / total) * TAU
          a = a1
          const d = list.length === 1 ? undefined : arc(size / 2, size / 2, r, a0 + 0.012, Math.max(a0 + 0.013, a1 - 0.012))
          const common = {
            fill: 'none', stroke: s.color, strokeWidth: picked === i ? stroke + 6 : stroke, opacity: picked == null || picked === i ? 1 : 0.35,
            style: { cursor: 'pointer', transition: 'stroke-width .15s, opacity .15s' } as const,
            onClick: () => setPicked(picked === i ? null : i),
          }
          return list.length === 1
            ? <circle key={s.label} cx={size / 2} cy={size / 2} r={r} {...common} />
            : <path key={s.label} d={d} {...common}><title>{`${s.label}: ${format(s.value)}`}</title></path>
        })}
        <text x="50%" y="46%" textAnchor="middle" className="chart-centre-label">{sel ? sel.label : centreLabel}</text>
        <text x="50%" y="58%" textAnchor="middle" className="chart-centre-value">{format(sel ? sel.value : total)}</text>
      </svg>
      <ul className="chart-legend">
        {list.map((s, i) => (
          <li key={s.label}>
            <button className={picked === i ? 'on' : ''} onClick={() => setPicked(picked === i ? null : i)}>
              <span className="dot" style={{ background: s.color }} />
              <span className="grow ellipsis">{s.label}</span>
              <span className="muted">{Math.round((s.value / total) * 100)}%</span>
              <strong>{format(s.value)}</strong>
            </button>
          </li>
        ))}
      </ul>
    </div>
  )
}

export interface Bar {
  label: string
  value: number
  /** Longer name shown when the bar is picked ("Sat, 1 Aug"). */
  title?: string
}

/** Columns; hovering or tapping one shows its amount above the chart. */
export function Bars({ bars, format, height = 150 }: { bars: Bar[]; format: (v: number) => string; height?: number }) {
  const [picked, setPicked] = useState<number | null>(null)
  const max = Math.max(...bars.map((b) => b.value), 0)
  const sel = picked != null ? bars[picked] : undefined
  // Thin out the labels when there are many bars.
  const every = bars.length > 16 ? Math.ceil(bars.length / 10) : 1
  return (
    <div className="chart-bars">
      <div className="chart-readout">{sel ? <><strong>{format(sel.value)}</strong> <span className="muted">{sel.title ?? sel.label}</span></> : <span className="muted">&nbsp;</span>}</div>
      <div className="chart-bars-row" style={{ height }} onMouseLeave={() => setPicked(null)}>
        {bars.map((b, i) => (
          <button
            key={i}
            className={`chart-bar ${picked === i ? 'on' : ''}`}
            onMouseEnter={() => setPicked(i)}
            onClick={() => setPicked(picked === i ? null : i)}
            aria-label={`${b.title ?? b.label}: ${format(b.value)}`}
          >
            <span style={{ height: max > 0 ? `${Math.max(b.value > 0 ? 2 : 0, (b.value / max) * 100)}%` : 0 }} />
          </button>
        ))}
      </div>
      <div className="chart-labels">
        {bars.map((b, i) => <span key={i}>{i % every === 0 ? b.label : ''}</span>)}
      </div>
    </div>
  )
}

/** A running total over the days; tap or hover to read a day. */
export function Area({ points, format, height = 150 }: { points: Bar[]; format: (v: number) => string; height?: number }) {
  const [picked, setPicked] = useState<number | null>(null)
  if (points.length < 2) return null
  const w = 600
  const h = height
  const max = Math.max(...points.map((p) => p.value), 1)
  const x = (i: number) => (i / (points.length - 1)) * (w - 16) + 8
  const y = (v: number) => h - 8 - (v / max) * (h - 24)
  const line = points.map((p, i) => `${i ? 'L' : 'M'} ${x(i)} ${y(p.value)}`).join(' ')
  const area = `${line} L ${x(points.length - 1)} ${h} L ${x(0)} ${h} Z`
  const sel = picked != null ? points[picked] : undefined
  const every = points.length > 8 ? Math.ceil(points.length / 6) : 1
  return (
    <div className="chart-area">
      <div className="chart-readout">{sel ? <><strong>{format(sel.value)}</strong> <span className="muted">by {sel.title ?? sel.label}</span></> : <span className="muted">&nbsp;</span>}</div>
      <svg
        viewBox={`0 0 ${w} ${h}`}
        preserveAspectRatio="none"
        width="100%"
        height={h}
        onMouseLeave={() => setPicked(null)}
        onMouseMove={(e) => {
          const r = e.currentTarget.getBoundingClientRect()
          setPicked(Math.round(((e.clientX - r.left) / r.width) * (points.length - 1)))
        }}
        onClick={(e) => {
          const r = e.currentTarget.getBoundingClientRect()
          setPicked(Math.round(((e.clientX - r.left) / r.width) * (points.length - 1)))
        }}
      >
        <defs>
          <linearGradient id="money-area-fill" x1="0" x2="0" y1="0" y2="1">
            <stop offset="0" stopColor="var(--accent)" stopOpacity="0.35" />
            <stop offset="1" stopColor="var(--accent)" stopOpacity="0.02" />
          </linearGradient>
        </defs>
        <path d={area} fill="url(#money-area-fill)" />
        <path d={line} fill="none" stroke="var(--accent)" strokeWidth={2.5} vectorEffect="non-scaling-stroke" />
        {picked != null && sel && (
          <>
            <line x1={x(picked)} x2={x(picked)} y1={0} y2={h} stroke="var(--text-3)" strokeDasharray="4 4" vectorEffect="non-scaling-stroke" />
            <circle cx={x(picked)} cy={y(sel.value)} r={5} fill="var(--accent)" />
          </>
        )}
      </svg>
      <div className="chart-labels">
        {points.map((p, i) => <span key={i}>{i % every === 0 ? p.label : ''}</span>)}
      </div>
    </div>
  )
}

/** The budget ring: [used] of 1, red when over. */
export function Ring({ used, label, caption, size = 120 }: { used: number | null; label: string; caption: string; size?: number }) {
  const r = size / 2 - 10
  const c = TAU * r
  const over = used != null && used > 1
  return (
    <div className="chart-ring" style={{ width: size, height: size }}>
      <svg viewBox={`0 0 ${size} ${size}`} width={size} height={size}>
        <circle cx={size / 2} cy={size / 2} r={r} fill="none" stroke="var(--chip)" strokeWidth={10} />
        {used != null && used > 0 && (
          <circle
            cx={size / 2} cy={size / 2} r={r} fill="none" strokeWidth={10} strokeLinecap="round"
            stroke={over ? 'var(--danger)' : 'var(--accent)'}
            strokeDasharray={`${Math.min(1, used) * c} ${c}`}
            transform={`rotate(-90 ${size / 2} ${size / 2})`}
          />
        )}
      </svg>
      <div className="chart-ring-text">
        <strong className={over ? 'neg' : ''}>{label}</strong>
        <span>{caption}</span>
      </div>
    </div>
  )
}
