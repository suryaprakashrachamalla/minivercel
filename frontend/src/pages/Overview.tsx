import { useState } from 'react'
import { Link } from 'react-router-dom'
import { ChevronDown, Ellipsis, ExternalLink, FolderGit2, GitBranch, LayoutGrid, List, Plus, Search, Settings } from 'lucide-react'
import { Menu } from '../components/Menu'
import { Button, ButtonLink, Card, Empty, ErrorNote, GithubIcon, Input, ProjectIcon, Skeleton, StatusDot, statusLabel } from '../components/ui'
import { api } from '../lib/api'
import type { DashboardData, Project } from '../lib/api'
import { bytes, host, timeAgo } from '../lib/format'
import { useLoad } from '../lib/useLoad'

function AddNew() {
  return (
    <Menu
      label="Add new"
      items={[{ label: 'Project', icon: FolderGit2, to: '/projects/import' }]}
      trigger={({ open, toggle, id }) => (
        <Button variant="primary" onClick={toggle} aria-haspopup="menu" aria-expanded={open} aria-controls={id}>
          Add New…
          <ChevronDown size={14} />
        </Button>
      )}
    />
  )
}

function UsageCard({ data }: { data: DashboardData | null }) {
  const rows: [string, string | undefined][] = [
    ['Projects', data?.projects.toString()],
    ['Deployments', data?.deployments.toString()],
    ['Building now', data?.activeDeployments.toString()],
    ['Successful', data?.successfulDeployments.toString()],
    ['Failed', data?.failedDeployments.toString()],
    ['Artifact storage', data ? bytes(data.storageBytes) : undefined],
  ]
  return (
    <Card>
      <div className="border-b border-border px-4 py-3">
        <h2 className="text-sm font-semibold">Usage</h2>
        <p className="text-xs text-muted">All time, across your projects</p>
      </div>
      <dl className="space-y-0.5 p-2">
        {rows.map(([label, value]) => (
          <div key={label} className="flex items-center justify-between rounded-md px-2 py-1.5 text-sm hover:bg-hover">
            <dt className="text-muted">{label}</dt>
            <dd className="font-medium tabular-nums">{value ?? <Skeleton className="h-4 w-8" />}</dd>
          </div>
        ))}
      </dl>
    </Card>
  )
}

function RecentActivity({ data }: { data: DashboardData | null }) {
  const recent = data?.recentDeployments.slice(0, 6) ?? []
  return (
    <div>
      <h2 className="mb-3 text-sm font-semibold">Recent Deployments</h2>
      {!data && <Skeleton className="h-40 w-full" />}
      {data && recent.length === 0 && <p className="text-sm text-muted">Nothing deployed yet.</p>}
      <ul className="space-y-1">
        {recent.map((deployment) => (
          <li key={deployment.id}>
            <Link to={`/deployments/${deployment.id}`} className="flex items-start gap-3 rounded-md p-2 hover:bg-hover">
              <StatusDot status={deployment.status} className="mt-1.5" />
              <div className="min-w-0 flex-1">
                <div className="truncate text-sm font-medium">{deployment.commitMessage ?? deployment.projectName}</div>
                <div className="truncate text-xs text-muted">
                  {deployment.projectName} · {statusLabel(deployment.status)} · {timeAgo(deployment.queuedAt)}
                </div>
              </div>
            </Link>
          </li>
        ))}
      </ul>
      {recent.length > 0 && (
        <Link to="/deployments" className="mt-2 inline-block px-2 text-sm text-muted hover:text-fg">
          View all →
        </Link>
      )}
    </div>
  )
}

function ProjectCard({ project, view }: { project: Project; view: 'grid' | 'list' }) {
  const latest = project.latestDeployment
  return (
    <Link
      to={`/projects/${project.id}`}
      className={`group block rounded-lg border border-border bg-raised p-4 shadow-card transition-all hover:border-border-strong hover:shadow-menu ${
        view === 'list' ? 'sm:flex sm:items-center sm:gap-6' : ''
      }`}
    >
      <div className={`flex items-start justify-between gap-3 ${view === 'list' ? 'sm:w-80 sm:shrink-0' : ''}`}>
        <div className="flex min-w-0 items-center gap-3">
          <ProjectIcon name={project.name} />
          <div className="min-w-0">
            <div className="truncate font-medium">{project.name}</div>
            <div className="truncate text-[13px] text-muted">{project.productionUrl ? host(project.productionUrl) : 'Not deployed'}</div>
          </div>
        </div>
        <Menu
          label="Project actions"
          items={[
            ...(project.productionUrl ? [{ label: 'Visit', icon: ExternalLink, href: project.productionUrl }] : []),
            { label: 'View Repository', icon: FolderGit2, href: `https://github.com/${project.repoFullName}` },
            { label: 'Settings', icon: Settings, to: `/projects/${project.id}/settings` },
          ]}
          trigger={({ open, toggle, id }) => (
            <button
              type="button"
              onClick={toggle}
              aria-haspopup="menu"
              aria-expanded={open}
              aria-controls={id}
              aria-label={`Actions for ${project.name}`}
              className="grid h-8 w-8 place-items-center rounded-md text-muted opacity-70 hover:bg-hover hover:text-fg group-hover:opacity-100"
            >
              <Ellipsis size={16} />
            </button>
          )}
        />
      </div>

      <div className={`min-w-0 ${view === 'list' ? 'mt-3 flex-1 sm:mt-0' : 'mt-4'}`}>
        <span className="inline-flex max-w-full items-center gap-1.5 rounded-full border border-border bg-surface px-2.5 py-0.5 text-[13px] font-medium">
          <GithubIcon size={14} />
          <span className="truncate">{project.repoFullName}</span>
        </span>
        {latest ? (
          <>
            <div className="mt-3 truncate text-sm">{latest.commitMessage ?? 'Deployment in progress'}</div>
            <div className="mt-1 flex items-center gap-1.5 text-[13px] text-muted">
              <StatusDot status={latest.status} className="scale-75" />
              {timeAgo(latest.queuedAt)} on
              <GitBranch size={13} />
              <span className="truncate font-mono">{latest.branch}</span>
            </div>
          </>
        ) : (
          <div className="mt-3 text-sm text-muted">No deployments yet</div>
        )}
      </div>
    </Link>
  )
}

export function Overview() {
  // Both refresh every few seconds, so running builds move through their states on their own.
  const projects = useLoad(() => api.projects(), [], 5000)
  const dashboard = useLoad(() => api.dashboard(), [], 5000)
  const [query, setQuery] = useState('')
  const [view, setView] = useState<'grid' | 'list'>('grid')

  const items = (projects.data?.items ?? []).filter((project) =>
    `${project.name} ${project.repoFullName}`.toLowerCase().includes(query.trim().toLowerCase()),
  )

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center gap-2">
        <div className="min-w-56 flex-1">
          <Input icon={Search} placeholder="Search Projects…" value={query} onChange={(e) => setQuery(e.target.value)} aria-label="Search projects" />
        </div>
        <div className="flex rounded-md border border-border bg-raised p-0.5 shadow-card" role="radiogroup" aria-label="Layout">
          {([['grid', LayoutGrid], ['list', List]] as const).map(([value, Icon]) => (
            <button
              key={value}
              type="button"
              role="radio"
              aria-checked={view === value}
              aria-label={`${value} view`}
              onClick={() => setView(value)}
              className={`grid h-7 w-8 place-items-center rounded ${view === value ? 'bg-hover text-fg' : 'text-subtle hover:text-fg'}`}
            >
              <Icon size={15} />
            </button>
          ))}
        </div>
        <AddNew />
      </div>

      <div className="grid gap-8 lg:grid-cols-[18rem_1fr]">
        <aside className="order-2 space-y-8 lg:order-none">
          <UsageCard data={dashboard.data} />
          <RecentActivity data={dashboard.data} />
        </aside>

        <section className="min-w-0">
          <h2 className="mb-3 text-sm font-semibold">Projects</h2>
          <ErrorNote message={projects.error} />
          {projects.loading && (
            <div className="grid gap-4 md:grid-cols-2">
              {[0, 1, 2, 3].map((i) => (
                <Skeleton key={i} className="h-40" />
              ))}
            </div>
          )}
          {projects.data && projects.data.items.length === 0 && (
            <Empty
              icon={FolderGit2}
              title="Deploy your first project"
              action={
                <ButtonLink to="/projects/import" variant="primary" icon={Plus}>
                  Import Git Repository
                </ButtonLink>
              }
            >
              Import a GitHub repository. Every push gets its own URL, and production updates in seconds.
            </Empty>
          )}
          {projects.data && projects.data.items.length > 0 && items.length === 0 && (
            <p className="py-10 text-center text-sm text-muted">No projects match “{query}”.</p>
          )}
          <div className={view === 'grid' ? 'grid gap-4 md:grid-cols-2' : 'space-y-3'}>
            {items.map((project) => (
              <ProjectCard key={project.id} project={project} view={view} />
            ))}
          </div>
        </section>
      </div>
    </div>
  )
}
