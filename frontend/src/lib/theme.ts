import { useEffect, useState } from 'react'

export type Theme = 'system' | 'light' | 'dark'
const KEY = 'mv.theme'
const media = () => window.matchMedia('(prefers-color-scheme: dark)')

function storedTheme(): Theme {
  try {
    const value = localStorage.getItem(KEY)
    if (value === 'dark' || value === 'light' || value === 'system') return value
  } catch {
    // Storage blocked: fall back to the system setting.
  }
  return 'system'
}

function apply(theme: Theme) {
  const dark = theme === 'dark' || (theme === 'system' && media().matches)
  document.documentElement.classList.toggle('dark', dark)
}

export function applyStoredTheme() {
  apply(storedTheme())
}

/** Current theme choice and a setter; "system" follows the OS setting live. */
export function useTheme(): [Theme, (theme: Theme) => void] {
  const [theme, setTheme] = useState<Theme>(storedTheme)

  useEffect(() => {
    apply(theme)
    try {
      localStorage.setItem(KEY, theme)
    } catch {
      // Not persisted; the choice still applies for this visit.
    }
    if (theme !== 'system') return
    const query = media()
    const follow = () => apply('system')
    query.addEventListener('change', follow)
    return () => query.removeEventListener('change', follow)
  }, [theme])

  return [theme, setTheme]
}
