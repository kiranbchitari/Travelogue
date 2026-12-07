import { useEffect, useState } from 'react'
import { dateTime } from '../lib/format'
import { urlFor } from '../lib/media'
import type { Photo } from '../lib/types'

export function Lightbox({
  photos, urls, start, onClose,
}: { photos: Photo[]; urls?: Record<string, string>; start: number; onClose: () => void }) {
  const [i, setI] = useState(start)
  const p = photos[i]
  useEffect(() => {
    const key = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose()
      if (e.key === 'ArrowRight') setI((x) => Math.min(photos.length - 1, x + 1))
      if (e.key === 'ArrowLeft') setI((x) => Math.max(0, x - 1))
    }
    window.addEventListener('keydown', key)
    return () => window.removeEventListener('keydown', key)
  }, [photos.length, onClose])
  if (!p) return null
  return (
    <div className="lightbox" onClick={onClose}>
      <img src={urlFor(urls, p.relative_path)} alt={p.caption} onClick={(e) => e.stopPropagation()} />
      <div className="lightbox-bar" onClick={(e) => e.stopPropagation()}>
        <button className="icon-btn" disabled={i === 0} onClick={() => setI(i - 1)}>‹</button>
        <span>
          {p.caption && <strong>{p.caption} · </strong>}
          {dateTime(p.taken_at)} · {i + 1} / {photos.length}
        </span>
        <button className="icon-btn" disabled={i === photos.length - 1} onClick={() => setI(i + 1)}>›</button>
        <button className="icon-btn" onClick={onClose}>✕</button>
      </div>
    </div>
  )
}
