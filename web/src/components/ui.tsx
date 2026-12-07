import { useEffect, useRef, useState, type ReactNode } from 'react'
import { initials } from '../lib/format'

export function Modal({
  title, onClose, children, wide,
}: { title: string; onClose: () => void; children: ReactNode; wide?: boolean }) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const d = ref.current
    if (d && !d.open) d.showModal()
  }, [])
  return (
    <dialog
      ref={ref}
      className={`modal ${wide ? 'modal-wide' : ''}`}
      onCancel={(e) => {
        e.preventDefault()
        onClose()
      }}
      onMouseDown={(e) => {
        if (e.target === ref.current) onClose()
      }}
    >
      <div className="modal-head">
        <h2>{title}</h2>
        <button className="icon-btn" onClick={onClose} aria-label="Close">✕</button>
      </div>
      <div className="modal-body">{children}</div>
    </dialog>
  )
}

export function Empty({ icon, title, children }: { icon: string; title: string; children?: ReactNode }) {
  return (
    <div className="empty">
      <div className="empty-icon">{icon}</div>
      <h3>{title}</h3>
      {children && <div className="muted">{children}</div>}
    </div>
  )
}

export function Avatar({ name, src, size = 32 }: { name: string; src?: string | null; size?: number }) {
  const [broken, setBroken] = useState(false)
  const style = { width: size, height: size, fontSize: size * 0.4 }
  if (src && !broken) {
    return <img className="avatar" src={src} alt={name} style={style} referrerPolicy="no-referrer" onError={() => setBroken(true)} />
  }
  return <span className="avatar avatar-letters" style={style} title={name}>{initials(name)}</span>
}

export function Stars({ value, onChange, size = 18 }: { value: number; onChange?: (v: number) => void; size?: number }) {
  return (
    <span className="stars" style={{ fontSize: size }}>
      {[1, 2, 3, 4, 5].map((n) => (
        <button
          key={n}
          type="button"
          className={n <= value ? 'on' : ''}
          disabled={!onChange}
          onClick={() => onChange?.(n === value ? 0 : n)}
          aria-label={`${n} star${n > 1 ? 's' : ''}`}
        >
          ★
        </button>
      ))}
    </span>
  )
}

export function Spinner({ label }: { label?: string }) {
  return (
    <div className="spinner-wrap">
      <span className="spinner" />
      {label && <span className="muted">{label}</span>}
    </div>
  )
}

export function ErrorNote({ error }: { error: unknown }) {
  if (!error) return null
  const message = error instanceof Error ? error.message : String(error)
  return <div className="error-note">{message}</div>
}

/** A button that runs an async action, shows progress, and reports failures. */
export function ActionButton({
  onClick, children, className = 'btn', confirm, disabled, title,
}: {
  onClick: () => Promise<unknown> | unknown
  children: ReactNode
  className?: string
  confirm?: string
  disabled?: boolean
  title?: string
}) {
  const [busy, setBusy] = useState(false)
  return (
    <button
      type="button"
      className={className}
      disabled={busy || disabled}
      title={title}
      onClick={async () => {
        if (confirm && !window.confirm(confirm)) return
        setBusy(true)
        try {
          await onClick()
        } catch (e) {
          window.alert(e instanceof Error ? e.message : String(e))
        } finally {
          setBusy(false)
        }
      }}
    >
      {busy ? '…' : children}
    </button>
  )
}

export function Chip({ children, tone }: { children: ReactNode; tone?: 'green' | 'amber' | 'red' | 'blue' | 'grey' }) {
  return <span className={`chip ${tone ? 'chip-' + tone : ''}`}>{children}</span>
}

export function Section({ title, action, children }: { title: string; action?: ReactNode; children: ReactNode }) {
  return (
    <section className="section">
      <div className="section-head">
        <h3>{title}</h3>
        {action}
      </div>
      {children}
    </section>
  )
}
