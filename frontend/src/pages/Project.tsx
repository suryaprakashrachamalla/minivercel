import { useState } from 'react'
import type { ClipboardEvent, FormEvent } from 'react'
import { Link, Outlet, useNavigate, useOutletContext, useParams } from 'react-router-dom'
import {
  ChevronDown,
  Ellipsis,
  ExternalLink,
  FileText,
  GitBranch,
  GitCommitHorizontal,
  Globe,
  KeyRound,
  Lock,
  Minus,
  Plus,
  Rocket,
  Search,
  Trash2,
} from 'lucide-react'
import { DeploymentList, useDeploymentActions } from '../components/DeploymentList'
import { Menu } from '../components/Menu'
import { Modal } from '../components/Modal'
import { useToast } from '../components/toast'
import {
  Avatar,
  Badge,
  Button,
  ButtonAnchor,
  ButtonLink,
  Card,
  CopyButton,
  Empty,
  ErrorNote,
  GithubIcon,
  Input,
  Loading,
  Section,
  Select,
  SitePreview,
  Skeleton,
  SkeletonList,
  StatusBadge,
} from '../components/ui'
import { api } from '../lib/api'
import type { Deployment, Project } from '../lib/api'
import { frameworkLabel, fullDate, host, shortSha, timeAgo } from '../lib/format'
import { useHeaderProject } from '../lib/header'
import { useLoad } from '../lib/useLoad'

interface ProjectContext {
  project: Project
  reload: () => void
}

const useProject = () => useOutletContext<ProjectContext>()

/** Loads the project once for every project tab and registers it with the top bar. */
export function ProjectLayout() {
  const { projectId = '' } = useParams()
  const { data: project, error, loading, reload } = useLoad(() => api.project(projectId), [projectId], 4000)
  useHeaderProject(project ? { id: project.id, name: project.name } : null)

  if (loading) return <Loading />
  if (error || !project) return <ErrorNote message={error ?? 'Project not found'} />
  return <Outlet context={{ project, reload } satisfies ProjectContext} />
}

/** Deploy the production branch, or any other branch as a preview. */
function DeployButton({ project }: { project: Project }) {
  const navigate = useNavigate()
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  const [branchOpen, setBranchOpen] = useState(false)
  const [branch, setBranch] = useState('')

  const deploy = async (target?: string) => {
    setBusy(true)
    try {
      const deployment = await api.deploy(project.id, target)
      toast(target && target !== project.productionBranch ? `Preview deployment of ${target} queued` : 'Deployment queued')
      navigate(`/deployments/${deployment.id}`)
    } catch (cause) {
      toast(cause instanceof Error ? cause.message : 'Could not start the deployment', 'error')
      setBusy(false)
    }
  }

  return (
    <>
      <div className="flex">
        <Button variant="primary" busy={busy} onClick={() => deploy()} icon={Rocket} className="rounded-r-none">
          Deploy
        </Button>
        <Menu
          label="Deploy options"
          items={[
            { label: `Deploy ${project.productionBranch} to Production`, icon: Rocket, onSelect: () => void deploy() },
            { label: 'Deploy a Branch as Preview…', icon: GitBranch, onSelect: () => setBranchOpen(true) },
          ]}
          trigger={({ open, toggle, id }) => (
            <Button
              variant="primary"
              onClick={toggle}
              aria-haspopup="menu"
              aria-expanded={open}
              aria-controls={id}
              aria-label="More deploy options"
              className="rounded-l-none border-l border-l-bg/20 px-2"
            >
              <ChevronDown size={14} />
            </Button>
          )}
        />
      </div>
      <Modal
        open={branchOpen}
        title="Create Preview Deployment"
        confirmLabel="Deploy"
        busy={busy}
        confirmDisabled={!branch.trim()}
        onClose={() => setBranchOpen(false)}
        onConfirm={() => deploy(branch.trim())}
      >
        <p className="mb-4">
          Builds the branch at its latest commit and gives it its own URL. Production stays on{' '}
          <span className="font-mono text-fg">{project.productionBranch}</span>.
        </p>
        <Input label="Branch" icon={GitBranch} placeholder="feature/new-header" value={branch} onChange={(e) => setBranch(e.target.value)} className="font-mono" />
      </Modal>
    </>
  )
}

function ProjectTitle({ project }: { project: Project }) {
  return (
    <div className="mb-8 flex flex-wrap items-center justify-between gap-4">
      <h1 className="truncate text-[28px] font-semibold tracking-tight">{project.name}</h1>
      <div className="flex flex-wrap items-center gap-2">
        <ButtonAnchor href={`https://github.com/${project.repoFullName}`}>
          <GithubIcon size={16} />
          Repository
        </ButtonAnchor>
        {project.productionUrl && (
          <ButtonAnchor href={project.productionUrl} icon={ExternalLink}>
            Visit
          </ButtonAnchor>
        )}
        <DeployButton project={project} />
      </div>
    </div>
  )
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="min-w-0">
      <dt className="mb-1 text-[13px] text-muted">{label}</dt>
      <dd className="min-w-0 text-sm">{children}</dd>
    </div>
  )
}

function ProductionCard({ project, deployment }: { project: Project; deployment: Deployment | null }) {
  const actions = useDeploymentActions()
  return (
    <Card className="overflow-hidden">
      <div className="grid md:grid-cols-[minmax(0,1fr)_minmax(0,1.15fr)]">
        <div className="border-b border-border p-4 md:border-b-0 md:border-r">
          {deployment?.url ? (
            <a href={deployment.url} target="_blank" rel="noreferrer" className="block overflow-hidden rounded-md border border-border transition-opacity hover:opacity-90">
              <SitePreview url={deployment.url} className="aspect-[16/10]" />
            </a>
          ) : (
            <div className="mv-grid-bg grid aspect-[16/10] place-items-center rounded-md border border-dashed border-border-strong text-sm text-muted">
              {project.latestDeployment ? 'No production deployment yet' : 'Deploy to see a preview'}
            </div>
          )}
        </div>
        <dl className="grid content-start gap-5 p-6">
          <Field label="Deployment">
            {deployment ? (
              <Link to={`/deployments/${deployment.id}`} className="break-all font-medium hover:underline">
                {host(deployment.url)}
              </Link>
            ) : (
              <span className="text-muted">—</span>
            )}
          </Field>
          <Field label="Domains">
            {project.productionUrl ? (
              <span className="flex items-center gap-1">
                <a href={project.productionUrl} target="_blank" rel="noreferrer" className="inline-flex min-w-0 items-center gap-1 font-medium hover:underline">
                  <span className="truncate">{host(project.productionUrl)}</span>
                  <ExternalLink size={13} className="shrink-0 text-muted" />
                </a>
                <CopyButton value={project.productionUrl} label="Copy domain" />
              </span>
            ) : (
              <span className="text-muted">Assigned after the first successful production deployment</span>
            )}
          </Field>
          <div className="grid grid-cols-2 gap-5">
            <Field label="Status">
              {deployment ? <StatusBadge status={deployment.status} /> : <span className="text-muted">—</span>}
            </Field>
            <Field label="Created">
              {deployment ? (
                <span className="flex items-center gap-2" title={fullDate(deployment.queuedAt)}>
                  {timeAgo(deployment.queuedAt)}
                  {deployment.commitAuthor && (
                    <>
                      <span className="text-muted">by</span>
                      <Avatar name={deployment.commitAuthor} size={18} />
                      <span className="truncate">{deployment.commitAuthor}</span>
                    </>
                  )}
                </span>
              ) : (
                <span className="text-muted">—</span>
              )}
            </Field>
          </div>
          <Field label="Source">
            {deployment ? (
              <div className="space-y-1">
                <div className="flex items-center gap-1.5">
                  <GitBranch size={14} className="text-muted" />
                  <span className="font-mono">{deployment.branch}</span>
                </div>
                <div className="flex min-w-0 items-center gap-1.5">
                  <GitCommitHorizontal size={14} className="shrink-0 text-muted" />
                  <span className="shrink-0 font-mono text-muted">{shortSha(deployment.commitSha)}</span>
                  <span className="truncate">{deployment.commitMessage}</span>
                </div>
              </div>
            ) : (
              <span className="text-muted">—</span>
            )}
          </Field>
        </dl>
      </div>
      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-border bg-surface px-4 py-2.5">
        <span className="text-[13px] text-muted">
          {project.autoDeploy
            ? `Every push to ${project.productionBranch} deploys to production automatically.`
            : 'Deploy with the Deploy button. Connect GitHub and a public URL to deploy on every push.'}
        </span>
        <div className="flex items-center gap-1">
          {deployment && (
            <ButtonLink to={`/deployments/${deployment.id}`} size="sm" variant="tertiary" icon={FileText}>
              Build Logs
            </ButtonLink>
          )}
          {deployment && (
            <Menu
              label="Production deployment actions"
              items={actions(deployment, { inspect: false })}
              trigger={({ open, toggle, id }) => (
                <Button size="sm" variant="tertiary" onClick={toggle} aria-haspopup="menu" aria-expanded={open} aria-controls={id} aria-label="More actions">
                  <Ellipsis size={15} />
                </Button>
              )}
            />
          )}
        </div>
      </div>
    </Card>
  )
}

export function ProjectOverview() {
  const { project, reload } = useProject()
  const production = useLoad(
    () => (project.productionDeploymentId ? api.deployment(project.productionDeploymentId) : Promise.resolve(null)),
    [project.productionDeploymentId],
  )
  const recent = useLoad(() => api.deployments(project.id, 0, 5), [project.id], 4000)

  return (
    <>
      <ProjectTitle project={project} />
      <h2 className="mb-3 text-sm font-semibold">Production Deployment</h2>
      {production.loading ? <Skeleton className="h-80" /> : <ProductionCard project={project} deployment={production.data} />}

      <div className="mt-10 grid gap-6 lg:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
        <div className="min-w-0">
          <div className="mb-3 flex items-center justify-between">
            <h2 className="text-sm font-semibold">Recent Deployments</h2>
            <Link to="deployments" className="text-sm text-muted hover:text-fg">
              View all →
            </Link>
          </div>
          {recent.loading && <SkeletonList rows={3} />}
          {recent.data && recent.data.items.length === 0 && (
            <Empty icon={Rocket} title="No deployments yet">
              Press Deploy to build {project.repoFullName} and publish it.
            </Empty>
          )}
          {recent.data && recent.data.items.length > 0 && <DeploymentList deployments={recent.data.items} onChanged={reload} />}
        </div>
        <Card className="h-fit">
          <h2 className="border-b border-border px-4 py-3 text-sm font-semibold">Build Settings</h2>
          <dl className="space-y-4 p-4 text-sm">
            <Field label="Framework">{frameworkLabel[project.framework]}</Field>
            <Field label="Install Command">
              <code className="font-mono text-[13px]">
                {project.installCommand ?? (project.framework === 'STATIC' ? 'None' : 'npm ci / npm install')}
              </code>
            </Field>
            <Field label="Build Command">
              <code className="font-mono text-[13px]">{project.effectiveBuildCommand ?? 'None'}</code>
            </Field>
            <Field label="Output Directory">
              <code className="font-mono text-[13px]">{project.effectiveOutputDirectory}</code>
            </Field>
          </dl>
          <div className="border-t border-border px-4 py-2.5">
            <Link to="settings" className="text-[13px] text-muted hover:text-fg">
              Edit in Settings →
            </Link>
          </div>
        </Card>
      </div>
    </>
  )
}

export function ProjectDeployments() {
  const { project, reload } = useProject()
  const [page, setPage] = useState(0)
  const [environment, setEnvironment] = useState('all')
  const [branchQuery, setBranchQuery] = useState('')
  const { data, error, loading, reload: reloadList } = useLoad(() => api.deployments(project.id, page), [project.id, page], 4000)

  const items = (data?.items ?? []).filter(
    (deployment) =>
      (environment === 'all' || deployment.type === environment) &&
      deployment.branch.toLowerCase().includes(branchQuery.trim().toLowerCase()),
  )

  return (
    <>
      <PageTitle title="Deployments" subtitle="Every build of this project, with the commit it came from." project={project} />
      <div className="mb-4 flex flex-wrap gap-2">
        <div className="min-w-56 flex-1">
          <Input icon={Search} placeholder="Filter by branch…" value={branchQuery} onChange={(e) => setBranchQuery(e.target.value)} aria-label="Filter by branch" />
        </div>
        <div className="w-48">
          <Select value={environment} onChange={(e) => setEnvironment(e.target.value)} aria-label="Environment">
            <option value="all">All Environments</option>
            <option value="PRODUCTION">Production</option>
            <option value="PREVIEW">Preview</option>
          </Select>
        </div>
      </div>
      {loading && <SkeletonList rows={5} />}
      <ErrorNote message={error} />
      {data && data.totalItems === 0 && (
        <Empty icon={Rocket} title="No deployments yet">
          Press Deploy to create the first one.
        </Empty>
      )}
      {data && data.totalItems > 0 && items.length === 0 && <p className="py-10 text-center text-sm text-muted">No deployments match.</p>}
      {items.length > 0 && (
        <DeploymentList
          deployments={items}
          onChanged={() => {
            reload()
            reloadList()
          }}
        />
      )}
      {data && data.totalPages > 1 && (
        <div className="mt-4 flex items-center justify-between text-sm text-muted">
          <span>
            Page {data.page + 1} of {data.totalPages} · {data.totalItems} deployments
          </span>
          <div className="flex gap-2">
            <Button size="sm" onClick={() => setPage(page - 1)} disabled={page === 0}>
              Previous
            </Button>
            <Button size="sm" onClick={() => setPage(page + 1)} disabled={page + 1 >= data.totalPages}>
              Next
            </Button>
          </div>
        </div>
      )}
    </>
  )
}

function PageTitle({ title, subtitle, project }: { title: string; subtitle: string; project: Project }) {
  return (
    <div className="mb-8 flex flex-wrap items-end justify-between gap-4">
      <div>
        <h1 className="text-[28px] font-semibold tracking-tight">{title}</h1>
        <p className="mt-1 text-sm text-muted">{subtitle}</p>
      </div>
      <DeployButton project={project} />
    </div>
  )
}

/** Parses pasted .env content: KEY=value lines, comments and blank lines ignored, quotes removed. */
function parseDotenv(text: string): { key: string; value: string }[] {
  return text
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line && !line.startsWith('#') && line.includes('='))
    .map((line) => {
      const index = line.indexOf('=')
      const key = line.slice(0, index).replace(/^export\s+/, '').trim()
      const value = line.slice(index + 1).trim().replace(/^(['"])(.*)\1$/, '$2')
      return { key, value }
    })
}

type Row = { key: string; value: string }

export function ProjectEnv() {
  const { project } = useProject()
  const toast = useToast()
  const { data, error, loading, reload } = useLoad(() => api.envVars(project.id), [project.id])
  const [rows, setRows] = useState<Row[]>([{ key: '', value: '' }])
  const [formError, setFormError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [filter, setFilter] = useState('')
  const [toDelete, setToDelete] = useState<string | null>(null)
  const [deleting, setDeleting] = useState(false)

  const update = (index: number, patch: Partial<Row>) =>
    setRows((current) => current.map((row, i) => (i === index ? { ...row, ...patch } : row)))

  // Pasting a whole .env file into a Key field fills one row per variable.
  // A single "KEY=value" fills both fields of that row.
  const onPaste = (index: number, event: ClipboardEvent<HTMLInputElement>) => {
    const parsed = parseDotenv(event.clipboardData.getData('text'))
    if (parsed.length === 0) return // plain text: normal paste
    event.preventDefault()
    setRows((current) => [...current.slice(0, index), ...parsed, ...current.slice(index + 1)])
    if (parsed.length > 1) toast(`Added ${parsed.length} variables from pasted .env`)
  }

  const save = async (event: FormEvent) => {
    event.preventDefault()
    const filled = rows.filter((row) => row.key.trim())
    if (filled.length === 0) return
    setBusy(true)
    setFormError(null)
    try {
      for (const row of filled) {
        await api.putEnvVar(project.id, row.key.trim(), row.value)
      }
      setRows([{ key: '', value: '' }])
      toast(filled.length === 1 ? `Saved ${filled[0].key.trim()}` : `Saved ${filled.length} variables`)
      reload()
    } catch (cause) {
      setFormError(cause instanceof Error ? cause.message : 'Could not save the variables')
    } finally {
      setBusy(false)
    }
  }

  const remove = async () => {
    if (!toDelete) return
    setDeleting(true)
    try {
      await api.deleteEnvVar(project.id, toDelete)
      toast(`Removed ${toDelete}`)
      setToDelete(null)
      reload()
    } catch (cause) {
      toast(cause instanceof Error ? cause.message : 'Could not delete the variable', 'error')
    } finally {
      setDeleting(false)
    }
  }

  const visible = (data ?? []).filter((variable) => variable.key.toLowerCase().includes(filter.trim().toLowerCase()))

  return (
    <>
      <PageTitle title="Environment Variables" subtitle="Encrypted values injected into every build." project={project} />
      <form onSubmit={save} className="space-y-6">
        <Section
          title="Add Environment Variables"
          description={
            <>
              Values are encrypted at rest, passed to the install and build steps, masked as <code className="font-mono">***</code> in build
              logs, and never shown again. A change applies to the next deployment. Tip: paste a whole <code className="font-mono">.env</code>{' '}
              file into a Key field.
            </>
          }
          footer={<span>Saving an existing key replaces its value.</span>}
          action={
            <Button type="submit" variant="primary" busy={busy} disabled={!rows.some((row) => row.key.trim())}>
              Save
            </Button>
          }
        >
          <div className="space-y-2">
            <div className="hidden grid-cols-[1fr_1.4fr_2.25rem] gap-2 text-[13px] font-medium text-muted sm:grid">
              <span>Key</span>
              <span>Value</span>
            </div>
            {rows.map((row, index) => (
              <div key={index} className="grid grid-cols-[1fr_2.25rem] gap-2 sm:grid-cols-[1fr_1.4fr_2.25rem]">
                <Input
                  placeholder="e.g. CLIENT_KEY"
                  value={row.key}
                  onChange={(e) => update(index, { key: e.target.value })}
                  onPaste={(e) => onPaste(index, e)}
                  className="font-mono"
                  aria-label={`Key ${index + 1}`}
                  autoComplete="off"
                />
                <div className="col-start-1 row-start-2 sm:col-start-auto sm:row-start-auto">
                  <Input
                    placeholder="Value"
                    type="password"
                    autoComplete="new-password"
                    value={row.value}
                    onChange={(e) => update(index, { value: e.target.value })}
                    className="font-mono"
                    aria-label={`Value ${index + 1}`}
                  />
                </div>
                <Button
                  type="button"
                  variant="tertiary"
                  className="w-9 px-0"
                  aria-label="Remove row"
                  disabled={rows.length === 1}
                  onClick={() => setRows((current) => current.filter((_, i) => i !== index))}
                >
                  <Minus size={16} />
                </Button>
              </div>
            ))}
            <Button type="button" size="sm" icon={Plus} onClick={() => setRows((current) => [...current, { key: '', value: '' }])}>
              Add Another
            </Button>
            <ErrorNote message={formError} />
          </div>
        </Section>
      </form>

      <div className="mt-10">
        <div className="mb-3 flex flex-wrap items-center gap-2">
          <div className="min-w-56 flex-1">
            <Input icon={Search} placeholder="Search…" value={filter} onChange={(e) => setFilter(e.target.value)} aria-label="Search variables" />
          </div>
        </div>
        {loading && <SkeletonList rows={3} />}
        <ErrorNote message={error} />
        {data && data.length === 0 && (
          <Empty icon={KeyRound} title="No Environment Variables Added">
            Add API keys or configuration your build needs, such as <code className="font-mono">VITE_API_URL</code>.
          </Empty>
        )}
        {visible.length > 0 && (
          <div className="divide-y divide-border overflow-hidden rounded-lg border border-border bg-raised shadow-card">
            {visible.map((variable) => (
              <div key={variable.id} className="flex items-center gap-4 px-4 py-3.5">
                <div className="grid h-8 w-8 shrink-0 place-items-center rounded-full border border-border bg-surface">
                  <Lock size={14} className="text-muted" />
                </div>
                <div className="min-w-0 flex-1">
                  <div className="truncate font-mono text-sm font-medium">{variable.key}</div>
                  <div className="text-[13px] text-muted">All Environments</div>
                </div>
                <span className="hidden font-mono text-sm tracking-widest text-subtle sm:inline" aria-label="Value hidden">
                  ••••••••••
                </span>
                <Badge className="hidden md:inline-flex">Encrypted</Badge>
                <span className="hidden whitespace-nowrap text-right text-[13px] text-muted lg:inline">Updated {timeAgo(variable.updatedAt)}</span>
                <Menu
                  label={`Actions for ${variable.key}`}
                  items={[
                    { label: 'Edit Value', icon: KeyRound, onSelect: () => setRows([{ key: variable.key, value: '' }]) },
                    { label: 'Remove', icon: Trash2, danger: true, onSelect: () => setToDelete(variable.key) },
                  ]}
                  trigger={({ open, toggle, id }) => (
                    <button
                      type="button"
                      onClick={toggle}
                      aria-haspopup="menu"
                      aria-expanded={open}
                      aria-controls={id}
                      aria-label={`Actions for ${variable.key}`}
                      className="grid h-8 w-8 place-items-center rounded-md text-muted hover:bg-hover hover:text-fg"
                    >
                      <Ellipsis size={16} />
                    </button>
                  )}
                />
              </div>
            ))}
          </div>
        )}
      </div>

      <Modal
        open={toDelete !== null}
        title="Remove Environment Variable"
        confirmLabel="Remove"
        tone="danger"
        busy={deleting}
        onClose={() => setToDelete(null)}
        onConfirm={remove}
      >
        <span className="font-mono text-fg">{toDelete}</span> will no longer be available to new builds. Existing deployments are not
        affected.
      </Modal>
    </>
  )
}

export function ProjectSettingsTab() {
  const { project, reload } = useProject()
  const navigate = useNavigate()
  const toast = useToast()
  const [name, setName] = useState(project.name)
  const [branch, setBranch] = useState(project.productionBranch)
  const [installCommand, setInstallCommand] = useState(project.installCommand ?? '')
  const [buildCommand, setBuildCommand] = useState(project.buildCommand ?? '')
  const [outputDirectory, setOutputDirectory] = useState(project.outputDirectory ?? '')
  const [busy, setBusy] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [deleteOpen, setDeleteOpen] = useState(false)
  const [confirmName, setConfirmName] = useState('')

  const save = (section: string, body: Parameters<typeof api.updateProject>[1]) => async (event: FormEvent) => {
    event.preventDefault()
    setBusy(section)
    setError(null)
    try {
      await api.updateProject(project.id, body)
      toast('Settings saved')
      reload()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not save settings')
    } finally {
      setBusy(null)
    }
  }

  const remove = async () => {
    setBusy('delete')
    try {
      await api.deleteProject(project.id)
      toast(`Deleted ${project.name}`)
      navigate('/')
    } catch (cause) {
      toast(cause instanceof Error ? cause.message : 'Could not delete the project', 'error')
      setBusy(null)
    }
  }

  const defaults = {
    install: project.framework === 'STATIC' ? 'None' : 'npm ci (npm install without a lockfile)',
    build: project.framework === 'STATIC' ? 'None' : 'npm run build',
    output: project.framework === 'VITE' ? 'dist' : project.framework === 'CREATE_REACT_APP' ? 'build' : '.',
  }

  return (
    <>
      <h1 className="mb-8 text-[28px] font-semibold tracking-tight">Project Settings</h1>
      <div className="max-w-3xl space-y-6">
        <ErrorNote message={error} />

        <form onSubmit={save('name', { name })}>
          <Section
            title="Project Name"
            description="Used to identify your project on the dashboard. The public URL stays the same."
            footer="Please use 100 characters at maximum."
            action={
              <Button type="submit" variant="primary" size="sm" busy={busy === 'name'} disabled={!name.trim() || name === project.name}>
                Save
              </Button>
            }
          >
            <Input required maxLength={100} value={name} onChange={(e) => setName(e.target.value)} aria-label="Project name" />
          </Section>
        </form>

        <form onSubmit={save('build', { installCommand, buildCommand, outputDirectory })}>
          <Section
            title="Build & Development Settings"
            description={
              <>
                Detected framework: <span className="font-medium text-fg">{frameworkLabel[project.framework]}</span>. Leave a field empty
                to use the framework default.
              </>
            }
            footer="Changes apply to the next deployment."
            action={
              <Button type="submit" variant="primary" size="sm" busy={busy === 'build'}>
                Save
              </Button>
            }
          >
            <div className="space-y-4">
              <Input label="Install Command" placeholder={defaults.install} value={installCommand} onChange={(e) => setInstallCommand(e.target.value)} className="font-mono" />
              <Input label="Build Command" placeholder={defaults.build} value={buildCommand} onChange={(e) => setBuildCommand(e.target.value)} className="font-mono" />
              <Input label="Output Directory" placeholder={defaults.output} value={outputDirectory} onChange={(e) => setOutputDirectory(e.target.value)} className="font-mono" />
            </div>
          </Section>
        </form>

        <form onSubmit={save('git', { productionBranch: branch })}>
          <Section
            title="Git"
            description="Pushes to the production branch update the production domain; other branches create preview deployments."
            footer={
              project.autoDeploy ? (
                <span className="inline-flex items-center gap-1.5 text-success">
                  <Globe size={14} /> Automatic deployments are on.
                </span>
              ) : (
                'Automatic deployments need a connected GitHub account and PUBLIC_URL when the project is imported.'
              )
            }
            action={
              <Button type="submit" variant="primary" size="sm" busy={busy === 'git'} disabled={!branch.trim() || branch === project.productionBranch}>
                Save
              </Button>
            }
          >
            <div className="space-y-4">
              <div className="flex items-center justify-between gap-3 rounded-md border border-border bg-surface px-3 py-2.5">
                <span className="inline-flex min-w-0 items-center gap-2 text-sm">
                  <GithubIcon size={16} />
                  <span className="truncate font-medium">{project.repoFullName}</span>
                </span>
                <span className="text-[13px] text-muted">Connected {timeAgo(project.createdAt)}</span>
              </div>
              <Input label="Production Branch" icon={GitBranch} required value={branch} onChange={(e) => setBranch(e.target.value)} className="font-mono" />
            </div>
          </Section>
        </form>

        <Section
          title="Delete Project"
          tone="danger"
          description="Permanently removes this project, all of its deployments, their URLs and stored build output. This cannot be undone."
          action={
            <Button variant="danger-solid" size="sm" icon={Trash2} onClick={() => setDeleteOpen(true)}>
              Delete
            </Button>
          }
        />
      </div>

      <Modal
        open={deleteOpen}
        title="Delete Project"
        tone="danger"
        confirmLabel="Delete"
        busy={busy === 'delete'}
        confirmDisabled={confirmName !== project.name}
        onClose={() => {
          setDeleteOpen(false)
          setConfirmName('')
        }}
        onConfirm={remove}
      >
        <p className="mb-4">
          This deletes <span className="font-medium text-fg">{project.name}</span>, every deployment and its URL. Type the project name to confirm.
        </p>
        <Input value={confirmName} onChange={(e) => setConfirmName(e.target.value)} placeholder={project.name} aria-label="Project name" />
      </Modal>
    </>
  )
}
