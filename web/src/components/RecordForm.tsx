import { useState, type FormEvent, type ReactNode } from 'react'
import { CURRENCIES } from '../lib/types'
import { ErrorNote, Stars } from './ui'

/** One input in a [RecordForm]. Values are kept as the strings, numbers and booleans the row stores. */
export interface FieldSpec {
  key: string
  label: string
  type?: 'text' | 'textarea' | 'date' | 'time' | 'datetime' | 'number' | 'select' | 'currency' | 'rating' | 'checkbox' | 'tristate'
  options?: Record<string, string>
  placeholder?: string
  required?: boolean
  /** Takes the whole row of the two-column grid. */
  wide?: boolean
  /** Empty means null rather than "" (optional dates, times and numbers). */
  nullable?: boolean
  hint?: string
}

export type Values = Record<string, unknown>

export function RecordForm({
  fields, initial, onSubmit, onCancel, submitLabel = 'Save', extra, validate,
}: {
  fields: FieldSpec[]
  initial: Values
  onSubmit: (v: Values) => Promise<void>
  onCancel: () => void
  submitLabel?: string
  /** Anything else to show under the fields (attachments, splits…), given the live values. */
  extra?: (v: Values, set: (k: string, val: unknown) => void) => ReactNode
  validate?: (v: Values) => string | null
}) {
  const [values, setValues] = useState<Values>(initial)
  const [error, setError] = useState<unknown>(null)
  const [busy, setBusy] = useState(false)
  const set = (k: string, val: unknown) => setValues((v) => ({ ...v, [k]: val }))

  async function submit(e: FormEvent) {
    e.preventDefault()
    for (const f of fields) {
      if (f.required && (values[f.key] == null || String(values[f.key]).trim() === '')) {
        setError(new Error(`${f.label} is required`))
        return
      }
    }
    const problem = validate?.(values)
    if (problem) {
      setError(new Error(problem))
      return
    }
    setBusy(true)
    setError(null)
    try {
      await onSubmit(clean(fields, values))
    } catch (err) {
      setError(err)
      setBusy(false)
    }
  }

  return (
    <form className="form" onSubmit={submit}>
      <div className="form-grid">
        {fields.map((f) => (
          <label key={f.key} className={`field ${f.wide || f.type === 'textarea' ? 'field-wide' : ''}`}>
            <span className="field-label">
              {f.label}
              {f.required && <span className="req"> *</span>}
            </span>
            <Input f={f} value={values[f.key]} onChange={(v) => set(f.key, v)} />
            {f.hint && <span className="field-hint">{f.hint}</span>}
          </label>
        ))}
      </div>
      {extra?.(values, set)}
      <ErrorNote error={error} />
      <div className="form-actions">
        <button type="button" className="btn btn-ghost" onClick={onCancel}>Cancel</button>
        <button type="submit" className="btn btn-primary" disabled={busy}>{busy ? 'Saving…' : submitLabel}</button>
      </div>
    </form>
  )
}

function Input({ f, value, onChange }: { f: FieldSpec; value: unknown; onChange: (v: unknown) => void }) {
  const s = value == null ? '' : String(value)
  switch (f.type) {
    case 'textarea':
      return <textarea value={s} placeholder={f.placeholder} rows={4} onChange={(e) => onChange(e.target.value)} />
    case 'date':
      return <input type="date" value={s} onChange={(e) => onChange(e.target.value)} />
    case 'time':
      return <input type="time" value={s.slice(0, 5)} onChange={(e) => onChange(e.target.value)} />
    case 'datetime':
      return <input type="datetime-local" value={s.slice(0, 16)} onChange={(e) => onChange(e.target.value)} />
    case 'number':
      return (
        <input type="number" step="any" inputMode="decimal" value={s} placeholder={f.placeholder} onChange={(e) => onChange(e.target.value)} />
      )
    case 'select':
      return (
        <select value={s} onChange={(e) => onChange(e.target.value)}>
          {f.nullable && <option value="">—</option>}
          {Object.entries(f.options ?? {}).map(([k, label]) => <option key={k} value={k}>{label}</option>)}
        </select>
      )
    case 'currency':
      return (
        <>
          <input list="currencies" value={s} maxLength={3} onChange={(e) => onChange(e.target.value.toUpperCase())} />
          <datalist id="currencies">{CURRENCIES.map((c) => <option key={c} value={c} />)}</datalist>
        </>
      )
    case 'rating':
      return <Stars value={Number(value) || 0} onChange={onChange} size={22} />
    case 'checkbox':
      return <input type="checkbox" checked={!!value} onChange={(e) => onChange(e.target.checked)} />
    case 'tristate':
      return (
        <select value={value == null ? '' : value ? 'yes' : 'no'} onChange={(e) => onChange(e.target.value === '' ? null : e.target.value === 'yes')}>
          <option value="">Not answered</option>
          <option value="yes">Yes</option>
          <option value="no">No</option>
        </select>
      )
    default:
      return <input type="text" value={s} placeholder={f.placeholder} onChange={(e) => onChange(e.target.value)} />
  }
}

/** Turns form strings into what the columns hold. */
function clean(fields: FieldSpec[], values: Values): Values {
  const out: Values = { ...values }
  for (const f of fields) {
    const v = values[f.key]
    const blank = v == null || String(v).trim() === ''
    switch (f.type) {
      case 'number':
        out[f.key] = blank ? (f.nullable ? null : 0) : Number(v)
        break
      case 'time':
        out[f.key] = blank ? null : String(v).slice(0, 5) + ':00'
        break
      case 'datetime':
        out[f.key] = blank ? null : String(v).slice(0, 16) + ':00'
        break
      case 'date':
      case 'select':
        out[f.key] = blank ? (f.nullable ? null : '') : v
        break
      case 'text':
      case 'textarea':
      case undefined:
        out[f.key] = blank ? '' : String(v).trim()
        break
    }
  }
  return out
}
