import { NavLink, Outlet, useNavigate } from 'react-router-dom'
import { useAuth } from '../context/AuthContext'
import { useTheme } from '../lib/theme'

const navLink = ({ isActive }: { isActive: boolean }) =>
  `border-b-2 px-1 pb-3 pt-1 text-sm transition-colors ${
    isActive ? 'border-fg text-fg' : 'border-transparent text-muted hover:text-fg'
  }`

export function Logo() {
  return (
    <span className="inline-flex items-center gap-2 font-semibold tracking-tight">
      <svg width="18" height="18" viewBox="0 0 24 24" aria-hidden>
        <rect x="3" y="3" width="18" height="18" rx="4" fill="currentColor" />
        <path d="M8 15.5 12 8l4 7.5" fill="none" stroke="var(--bg)" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
      </svg>
      MiniVercel
    </span>
  )
}

export function Layout() {
  const { user, signOut } = useAuth()
  const [theme, toggleTheme] = useTheme()
  const navigate = useNavigate()

  return (
    <div className="min-h-screen bg-surface">
      <header className="border-b border-border bg-bg">
        <div className="mx-auto max-w-6xl px-4 sm:px-6">
          <div className="flex h-14 items-center justify-between gap-4">
            <NavLink to="/" aria-label="MiniVercel home">
              <Logo />
            </NavLink>
            <div className="flex items-center gap-1 text-sm">
              <button
                onClick={toggleTheme}
                className="rounded-md px-2 py-1.5 text-muted hover:bg-hover hover:text-fg"
                aria-label={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
              >
                {theme === 'dark' ? 'Light' : 'Dark'}
              </button>
              <span className="hidden px-2 text-muted sm:inline">{user?.email}</span>
              <button
                onClick={async () => {
                  await signOut()
                  navigate('/login')
                }}
                className="rounded-md px-2 py-1.5 text-muted hover:bg-hover hover:text-fg"
              >
                Sign out
              </button>
            </div>
          </div>
          <nav className="-mb-px flex gap-5" aria-label="Main">
            <NavLink to="/" end className={navLink}>
              Overview
            </NavLink>
            <NavLink to="/projects" className={navLink}>
              Projects
            </NavLink>
            <NavLink to="/settings" className={navLink}>
              Settings
            </NavLink>
          </nav>
        </div>
      </header>
      <main className="mx-auto max-w-6xl px-4 py-8 sm:px-6">
        <Outlet />
      </main>
    </div>
  )
}
