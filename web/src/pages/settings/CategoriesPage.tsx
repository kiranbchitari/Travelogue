import { useState } from 'react'
import { Link } from 'react-router-dom'
import { Empty, Modal, Spinner } from '../../components/ui'
import { useUid } from '../../lib/auth'
import { softDelete, updateRow, upsertRows } from '../../lib/db'
import { argb } from '../../lib/format'
import { ids } from '../../lib/ids'
import { must, supabase } from '../../lib/supabase'
import { useCategories, useRefresh } from '../../lib/trip'
import { CATEGORY_EMOJI, DEFAULT_CATEGORIES, type Category } from '../../lib/types'
import '../settings.css'

/** The phone's category icon keys (core/designsystem/components/Icons.kt), drawn as emoji here. */
export const CATEGORY_ICONS: [string, string][] = [
  ['transport', '🚕'], ['hotel', '🏨'], ['food', '🍲'], ['restaurant', '🍽️'], ['activity', '🥾'], ['shopping', '🛍️'],
  ['ticket', '🎫'], ['fuel', '⛽'], ['parking', '🅿️'], ['medical', '💊'], ['flight', '✈️'], ['train', '🚆'],
  ['coffee', '☕'], ['drinks', '🍸'], ['gift', '🎁'], ['spa', '💆'], ['museum', '🏛️'], ['beach', '🏖️'],
  ['phone', '📱'], ['laundry', '🧺'], ['tips', '🤲'], ['other', '🏷️'],
]
const ICON_EMOJI: Record<string, string> = { ...CATEGORY_EMOJI, ...Object.fromEntries(CATEGORY_ICONS) }
export const categoryEmoji = (key: string | null | undefined) => ICON_EMOJI[key ?? 'other'] ?? '🏷️'

/** The phone's category colours (ARGB). The first is the default. */
const COLOURS = [
  0xffc5603c, 0xff2f5d62, 0xffc99a2e, 0xff7d8f5e, 0xff7a4e6b, 0xff52687d, 0xffd98b84, 0xffb79c7a, 0xff8c6a4f,
  0xff4e8a86, 0xffb3412e, 0xffa39a90,
]

export default function CategoriesPage() {
  const uid = useUid()
  const refresh = useRefresh()
  const cats = useCategories()
  const list = [...(cats.data ?? [])].sort((a, b) => a.sort_order - b.sort_order || a.name.localeCompare(b.name))
  const custom = list.filter((c) => !c.is_default)
  const defaults = list.filter((c) => c.is_default)
  const [editing, setEditing] = useState<Category | 'new' | null>(null)

  /** The phone's defaults go up first, so a first change doesn't hide them. */
  async function ensureSynced() {
    const rows = must(await supabase.from('expense_categories').select('id').eq('deleted', false).limit(1)) as { id: string }[]
    if (rows.length === 0) {
      await upsertRows('expense_categories', DEFAULT_CATEGORIES.map((c) => ({ ...c, id: ids.category(uid, c.name) })))
    }
  }

  const row = (c: Category) => (
    <div key={c.id} className="set-row set-row-link" role="button" tabIndex={0} onClick={() => setEditing(c)} onKeyDown={(e) => e.key === 'Enter' && setEditing(c)}>
      <span className="cat-dot" style={{ background: argb(c.color) }}>{categoryEmoji(c.icon_key)}</span>
      <span className="set-row-text"><strong>{c.name}</strong></span>
      {c.is_default ? (
        <span className="chip chip-grey">Default</span>
      ) : (
        <button
          className="link danger"
          onClick={async (e) => {
            e.stopPropagation()
            if (!window.confirm(`Delete “${c.name}”?\n\nExpenses in this category will become uncategorised. They are not deleted.`)) return
            await ensureSynced()
            await softDelete('expense_categories', [c.id])
            refresh('expense_categories')
          }}
        >
          Delete
        </button>
      )}
    </div>
  )

  return (
    <div className="page narrow set-page">
      <Link to="/settings" className="set-back">‹ Settings</Link>
      <div className="set-header row between">
        <h1 className="page-title">Expense categories</h1>
        <button className="btn btn-primary" onClick={() => setEditing('new')}>+ New category</button>
      </div>
      {cats.isLoading ? <Spinner /> : (
        <>
          <section className="set-section">
            <h2 className="group-title">Your categories</h2>
            {custom.length ? <div className="set-card">{custom.map(row)}</div> : (
              <p className="muted small">Create your own categories for things like tips, souvenirs or visas.</p>
            )}
          </section>
          <section className="set-section">
            <h2 className="group-title">Default categories</h2>
            {defaults.length ? <div className="set-card">{defaults.map(row)}</div> : <Empty icon="🏷️" title="No default categories" />}
          </section>
        </>
      )}
      {editing && (
        <CategoryEditor
          category={editing === 'new' ? null : editing}
          all={list}
          onClose={() => setEditing(null)}
          onSave={async (name, icon, color) => {
            await ensureSynced()
            if (editing === 'new') {
              await upsertRows('expense_categories', [{
                id: ids.category(uid, name), name, icon_key: icon, color, is_default: false,
                sort_order: Math.max(-1, ...list.map((c) => c.sort_order)) + 1,
              }])
            } else {
              await updateRow('expense_categories', editing.id, { name, icon_key: icon, color })
            }
            refresh('expense_categories')
            setEditing(null)
          }}
        />
      )}
    </div>
  )
}

function CategoryEditor({
  category, all, onClose, onSave,
}: {
  category: Category | null
  all: Category[]
  onClose: () => void
  onSave: (name: string, icon: string, color: number) => Promise<void>
}) {
  const [name, setName] = useState(category?.name ?? '')
  const [icon, setIcon] = useState(category?.icon_key ?? 'other')
  const [color, setColor] = useState<number>(Number(category?.color ?? COLOURS[0]))
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  return (
    <Modal title={category ? 'Edit category' : 'New category'} onClose={onClose}>
      <form
        className="form"
        onSubmit={async (e) => {
          e.preventDefault()
          const n = name.trim()
          if (!n) return setError('Give the category a name')
          if (all.some((c) => c.id !== category?.id && c.name.trim().toLowerCase() === n.toLowerCase())) {
            return setError('A category with this name already exists')
          }
          setBusy(true)
          try {
            await onSave(n, icon, color)
          } catch (err) {
            setError(err instanceof Error ? err.message : String(err))
            setBusy(false)
          }
        }}
      >
        <div className="row gap">
          <span className="cat-dot set-cat-preview" style={{ background: argb(color) }}>{categoryEmoji(icon)}</span>
          <label className="field grow">
            <span className="field-label">Name</span>
            <input autoFocus value={name} placeholder="e.g. Souvenirs" maxLength={40} onChange={(e) => { setName(e.target.value); setError('') }} />
            {error && <span className="small danger">{error}</span>}
          </label>
        </div>
        <div className="field">
          <span className="field-label">Icon</span>
          <div className="set-icon-grid">
            {CATEGORY_ICONS.map(([key, emoji]) => (
              <button type="button" key={key} title={key} aria-label={key} className={`set-icon ${icon === key ? 'on' : ''}`} onClick={() => setIcon(key)}>
                {emoji}
              </button>
            ))}
          </div>
        </div>
        <div className="field">
          <span className="field-label">Colour</span>
          <div className="set-colour-grid">
            {COLOURS.map((c) => (
              <button
                type="button"
                key={c}
                aria-label={argb(c)}
                className={`set-colour ${(color & 0xffffff) === (c & 0xffffff) ? 'on' : ''}`}
                style={{ background: argb(c) }}
                onClick={() => setColor(c)}
              />
            ))}
          </div>
        </div>
        <div className="form-actions">
          <button type="button" className="btn btn-ghost" onClick={onClose}>Cancel</button>
          <button className="btn btn-primary" disabled={busy}>{busy ? 'Saving…' : 'Save'}</button>
        </div>
      </form>
    </Modal>
  )
}
