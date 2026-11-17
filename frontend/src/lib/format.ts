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

export function bytes(value: number): string {
  if (value < 1024) return `${value} B`
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} kB`
  if (value < 1024 * 1024 * 1024) return `${(value / (1024 * 1024)).toFixed(1)} MB`
  return `${(value / (1024 * 1024 * 1024)).toFixed(2)} GB`
}

export function shortSha(sha: string | null): string {
  return sha ? sha.slice(0, 7) : ''
}

export function clock(iso: string): string {
  return new Date(iso).toLocaleTimeString([], { hour12: false })
}

export const frameworkLabel: Record<string, string> = {
  STATIC: 'Static',
  VITE: 'Vite',
  CREATE_REACT_APP: 'Create React App',
}
