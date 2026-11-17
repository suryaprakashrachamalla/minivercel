export function timeAgo(iso: string | null): string {
  if (!iso) return ''
  const seconds = Math.max(0, Math.round((Date.now() - new Date(iso).getTime()) / 1000))
  if (seconds < 45) return 'just now'
  if (seconds < 3600) return `${Math.round(seconds / 60)}m ago`
  if (seconds < 86400) return `${Math.round(seconds / 3600)}h ago`
  if (seconds < 86400 * 30) return `${Math.round(seconds / 86400)}d ago`
  return new Date(iso).toLocaleDateString()
}

export function duration(ms: number | null): string {
  if (ms === null) return ''
  const seconds = Math.round(ms / 1000)
  return seconds < 60 ? `${seconds}s` : `${Math.floor(seconds / 60)}m ${seconds % 60}s`
}

/** Live elapsed time for a build that is still running. */
export function elapsedSince(iso: string | null): string {
  if (!iso) return ''
  return duration(Date.now() - new Date(iso).getTime())
}

export function bytes(value: number): string {
  if (value < 1024) return `${value} B`
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} kB`
  if (value < 1024 * 1024 * 1024) return `${(value / (1024 * 1024)).toFixed(1)} MB`
  return `${(value / (1024 * 1024 * 1024)).toFixed(2)} GB`
}

/** Compact deployment id for display, e.g. "dc02630e4". */
export function shortId(id: string): string {
  return id.replace(/-/g, '').slice(0, 9)
}

export function shortSha(sha: string | null): string {
  return sha ? sha.slice(0, 7) : ''
}

export function clock(iso: string): string {
  return new Date(iso).toLocaleTimeString([], { hour12: false })
}

export function fullDate(iso: string | null): string {
  return iso ? new Date(iso).toLocaleString() : ''
}

/** "https://site-abc.localhost:8088" -> "site-abc.localhost:8088" */
export function host(url: string | null): string {
  return url ? url.replace(/^https?:\/\//, '').replace(/\/$/, '') : ''
}

export const frameworkLabel: Record<string, string> = {
  STATIC: 'Other',
  VITE: 'Vite',
  CREATE_REACT_APP: 'Create React App',
}

/** Stable gradient for an avatar, derived from a name. */
export function gradientFor(seed: string): string {
  let hash = 0
  for (let i = 0; i < seed.length; i++) hash = (hash * 31 + seed.charCodeAt(i)) | 0
  const a = Math.abs(hash) % 360
  const b = (a + 50 + (Math.abs(hash >> 8) % 80)) % 360
  return `linear-gradient(135deg, hsl(${a} 85% 60%), hsl(${b} 85% 55%))`
}
