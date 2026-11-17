import { useState } from 'react'
import { Link, NavLink, Outlet, useNavigate } from 'react-router-dom'
import { BookOpen, ChevronRight, LogOut, Monitor, Moon, Plus, Settings, Sun } from 'lucide-react'
import { useAuth } from '../context/AuthContext'
import { HeaderContext } from '../lib/header'
import type { HeaderProject } from '../lib/header'
import { useTheme } from '../lib/theme'
import type { Theme } from '../lib/theme'
import { Avatar, Logo } from './ui'
import { Menu } from './Menu'

const tabClass = ({ isActive }: { isActive: boolean }) =>
  `relative flex h-12 items-center px-3 text-sm transition-colors after:absolute after:inset-x-2 after:bottom-0 after:h-0.5 after:rounded-full ${
    isActive ? 'text-fg after:bg-fg' : 'text-muted hover:text-fg after:bg-transparent'
  }`

function Tab({ to, end, children }: { to: string; end?: boolean; children: string }) {
  return (
    <NavLink to={to} end={end} className={tabClass}>
      <span className="rounded-md px-1 py-1 hover:bg-hover">{children}</span>
    </NavLink>
  )
}

function ThemeSwitch() {
  const [theme, setTheme] = useTheme()
  const options: [Theme, typeof Sun, string][] = [
    ['system', Monitor, 'System'],
    ['light', Sun, 'Light'],
    ['dark', Moon, 'Dark'],
  ]
  return (
    <div className="flex items-center justify-between gap-3 text-sm">
      <span className="text-muted">Theme</span>
      <div className="flex rounded-full border border-border p-0.5" role="radiogroup" aria-label="Theme">
        {options.map(([value, Icon, label]) => (
          <button
            key={value}
            type="button"
            role="radio"
            aria-checked={theme === value}
            aria-label={label}
            title={label}
            onClick={() => setTheme(value)}
            className={`grid h-7 w-7 place-items-center rounded-full transition-colors ${
              theme === value ? 'bg-hover text-fg' : 'text-subtle hover:text-fg'
            }`}
          >
            <Icon size={14} />
          </button>
        ))}
      </div>
    </div>
  )
}

/** App frame: sticky top bar with breadcrumb, context tabs and the account menu. */
export function Layout() {
  const { user, signOut } = useAuth()
  const navigate = useNavigate()
  const [project, setProject] = useState<HeaderProject | null>(null)
  const name = user?.displayName ?? 'You'

  return (
    <HeaderContext.Provider value={setProject}>
      <div className="min-h-screen bg-surface">
        <header className="sticky top-0 z-30 border-b border-border bg-bg/80 backdrop-blur-md">
          <div className="mx-auto max-w-[1200px] px-4 sm:px-6">
            <div className="flex h-16 items-center justify-between gap-4">
              <nav className="flex min-w-0 items-center gap-1 text-sm" aria-label="Breadcrumb">
                <Link to="/" aria-label="MiniVercel home" className="mr-2 shrink-0">
                  <Logo withName={false} />
                </Link>
                <Slash />
                <Link to="/" className="flex min-w-0 items-center gap-2 rounded-md px-1.5 py-1 hover:bg-hover">
                  <Avatar name={name} size={20} />
                  <span className="truncate font-medium">{name}&apos;s projects</span>
                </Link>
                {project && (
                  <>
                    <Slash />
                    <Link to={`/projects/${project.id}`} className="truncate rounded-md px-1.5 py-1 font-medium hover:bg-hover">
                      {project.name}
                    </Link>
                  </>
                )}
              </nav>

              <div className="flex shrink-0 items-center gap-2">
                <a
                  href="/swagger-ui.html"
                  target="_blank"
                  rel="noreferrer"
                  className="hidden h-8 items-center gap-1.5 rounded-md px-2.5 text-sm text-muted hover:bg-hover hover:text-fg sm:inline-flex"
                >
                  <BookOpen size={15} />
                  API Docs
                </a>
                <Menu
                  label="Account"
                  items={[
                    { label: 'Dashboard', icon: ChevronRight, to: '/' },
                    { label: 'Account Settings', icon: Settings, to: '/settings' },
                    { label: 'Import Project', icon: Plus, to: '/projects/import' },
                    'separator',
                    {
                      label: 'Log Out',
                      icon: LogOut,
                      onSelect: async () => {
                        await signOut()
                        navigate('/login')
                      },
                    },
                  ]}
                  header={
                    <div className="space-y-3">
                      <div className="min-w-0">
                        <div className="truncate text-sm font-medium">{name}</div>
                        <div className="truncate text-xs text-muted">{user?.email}</div>
                      </div>
                      <ThemeSwitch />
                    </div>
                  }
                  trigger={({ open, toggle, id }) => (
                    <button
                      type="button"
                      onClick={toggle}
                      aria-haspopup="menu"
                      aria-expanded={open}
                      aria-controls={id}
                      aria-label="Account menu"
                      className="rounded-full"
                    >
                      <Avatar name={name} size={32} />
                    </button>
                  )}
                />
              </div>
            </div>

            <nav className="-mb-px flex gap-1 overflow-x-auto" aria-label={project ? 'Project' : 'Main'}>
              {project ? (
                <>
                  <Tab to={`/projects/${project.id}`} end>
                    Project
                  </Tab>
                  <Tab to={`/projects/${project.id}/deployments`}>Deployments</Tab>
                  <Tab to={`/projects/${project.id}/env`}>Environment Variables</Tab>
                  <Tab to={`/projects/${project.id}/settings`}>Settings</Tab>
                </>
              ) : (
                <>
                  <Tab to="/" end>
                    Overview
                  </Tab>
                  <Tab to="/deployments">Deployments</Tab>
                  <Tab to="/settings">Settings</Tab>
                </>
              )}
            </nav>
          </div>
        </header>
        <main className="mx-auto max-w-[1200px] px-4 py-10 sm:px-6">
          <Outlet />
        </main>
      </div>
    </HeaderContext.Provider>
  )
}

function Slash() {
  return (
    <svg width="16" height="16" viewBox="0 0 16 16" className="shrink-0 text-border-strong" aria-hidden>
      <path d="M10.5 2 5.5 14" stroke="currentColor" strokeWidth="1.2" strokeLinecap="round" />
    </svg>
  )
}
