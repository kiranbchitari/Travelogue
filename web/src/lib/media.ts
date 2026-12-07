import { useQuery } from '@tanstack/react-query'
import { BUCKET } from './config'
import { must, supabase } from './supabase'
import { newId } from './ids'
import { demoImage } from '../dev/demo'

/**
 * Photos and documents live in the private `trip-media` bucket at `<trip id>/<folder>/<file>`, and rows
 * store the phone's local path for them, `media/<trip id>/<folder>/<file>` (SyncEngine.storageKey).
 */
export const storageKey = (path: string) => (path.startsWith('media/') ? path.slice('media/'.length) : path)
const localPath = (key: string) => `media/${key}`

const MAX_EDGE = 1600
const MAX_DOC_BYTES = 25 * 1024 * 1024

export interface StoredImage {
  path: string
  width: number
  height: number
  size: number
}

/** Shrinks a picture like the phone does before upload (WebP, at most 1600 px) and stores it. */
export async function uploadImage(file: File, tripId: string, folder: string): Promise<StoredImage> {
  const bitmap = await createImageBitmap(file).catch(() => null)
  if (!bitmap) throw new Error(`${file.name} isn't a picture this browser can read`)
  const scale = Math.min(1, MAX_EDGE / Math.max(bitmap.width, bitmap.height))
  const width = Math.max(1, Math.round(bitmap.width * scale))
  const height = Math.max(1, Math.round(bitmap.height * scale))
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  canvas.getContext('2d')!.drawImage(bitmap, 0, 0, width, height)
  bitmap.close()
  let blob = await toBlob(canvas, 'image/webp', 0.82)
  // Safari can't encode WebP and quietly hands back a PNG: use JPEG there instead.
  if (blob.type !== 'image/webp') blob = await toBlob(canvas, 'image/jpeg', 0.85)
  const ext = blob.type === 'image/webp' ? 'webp' : 'jpg'
  const key = `${tripId}/${folder}/${newId()}.${ext}`
  must(await supabase.storage.from(BUCKET).upload(key, blob, { contentType: blob.type, upsert: true }))
  return { path: localPath(key), width, height, size: blob.size }
}

function toBlob(canvas: HTMLCanvasElement, type: string, quality: number): Promise<Blob> {
  return new Promise((resolve, reject) =>
    canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('Could not encode the picture'))), type, quality),
  )
}

export interface StoredDocument {
  path: string
  fileName: string
  mimeType: string
  size: number
}

/** Stores a ticket or other document byte for byte. */
export async function uploadDocument(file: File, tripId: string): Promise<StoredDocument> {
  if (file.size > MAX_DOC_BYTES) throw new Error(`${file.name} is larger than 25 MB`)
  const fromName = file.name.includes('.') ? file.name.split('.').pop()!.toLowerCase() : ''
  const ext = /^[a-z0-9]{1,8}$/.test(fromName) ? fromName : 'bin'
  const key = `${tripId}/documents/${newId()}.${ext}`
  const mimeType = file.type || 'application/octet-stream'
  must(await supabase.storage.from(BUCKET).upload(key, file, { contentType: mimeType, upsert: true }))
  return { path: localPath(key), fileName: file.name, mimeType, size: file.size }
}

export async function removeFiles(paths: (string | null | undefined)[]) {
  const keys = paths.filter((p): p is string => !!p).map(storageKey)
  if (keys.length) await supabase.storage.from(BUCKET).remove(keys)
}

/** Every file of a trip, for when its owner deletes it (SyncEngine.purgeTripFolder). */
export async function purgeTripFolder(tripId: string) {
  const bucket = supabase.storage.from(BUCKET)
  const keys: string[] = []
  const { data: top } = await bucket.list(tripId, { limit: 1000 })
  for (const item of top ?? []) {
    if (item.id == null) {
      const { data: inner } = await bucket.list(`${tripId}/${item.name}`, { limit: 1000 })
      for (const f of inner ?? []) if (f.id != null) keys.push(`${tripId}/${item.name}/${f.name}`)
    } else keys.push(`${tripId}/${item.name}`)
  }
  for (let i = 0; i < keys.length; i += 100) await bucket.remove(keys.slice(i, i + 100))
}

/** Short-lived links for showing private photos, fetched together and cached for most of their life. */
export function useSignedUrls(paths: (string | null | undefined)[]) {
  const keys = [...new Set(paths.filter((p): p is string => !!p).map(storageKey))].sort()
  return useQuery({
    queryKey: ['signed', keys],
    queryFn: async () => {
      const map: Record<string, string> = {}
      if (import.meta.env.DEV) for (const k of keys) if (demoImage(k)) map[k] = demoImage(k)!
      for (let i = 0; i < keys.length; i += 100) {
        const { data } = await supabase.storage.from(BUCKET).createSignedUrls(keys.slice(i, i + 100), 3600)
        for (const d of data ?? []) if (d.signedUrl && d.path) map[d.path] = d.signedUrl
      }
      return map
    },
    enabled: keys.length > 0,
    staleTime: 50 * 60 * 1000,
    gcTime: 55 * 60 * 1000,
  })
}

export function urlFor(map: Record<string, string> | undefined, path: string | null | undefined) {
  return path && map ? map[storageKey(path)] : undefined
}

// The phone gzips documents that shrink (FilePacking.kt): "TLGZ" + 0x01 then the gzip stream.
const MAGIC = [0x54, 0x4c, 0x47, 0x5a, 0x01]

/** Downloads a document, unpacks it if the phone packed it, and opens it in a new tab. */
export async function openDocument(path: string, mimeType: string, fileName: string) {
  const blob = must(await supabase.storage.from(BUCKET).download(storageKey(path))) as Blob
  let bytes = new Uint8Array(await blob.arrayBuffer())
  if (MAGIC.every((b, i) => bytes[i] === b)) {
    const stream = new Blob([bytes.slice(MAGIC.length)]).stream().pipeThrough(new DecompressionStream('gzip'))
    bytes = new Uint8Array(await new Response(stream).arrayBuffer())
  }
  const url = URL.createObjectURL(new Blob([bytes], { type: mimeType || 'application/octet-stream' }))
  const viewable = /^(image\/|application\/pdf|text\/)/.test(mimeType)
  if (viewable) {
    window.open(url, '_blank', 'noopener')
  } else {
    const a = document.createElement('a')
    a.href = url
    a.download = fileName || 'document'
    a.click()
  }
  setTimeout(() => URL.revokeObjectURL(url), 60_000)
}
