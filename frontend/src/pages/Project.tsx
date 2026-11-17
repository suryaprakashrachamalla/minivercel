import { useState } from 'react'
import type { FormEvent } from 'react'
import { Link, NavLink, Outlet, useNavigate, useOutletContext, useParams } from 'react-router-dom'
import { DeploymentList } from '../components/DeploymentList'
import { Button, Card, Empty, ErrorNote, Input, Loading, PageHeader, StatusBadge, Tag } from '../components/ui'
import { api } from '../lib/api'
import type { Project } from '../lib/api'
import { frameworkLabel, shortSha, timeAgo } from '../lib/format'
import { useLoad } from '../lib/useLoad'

interface ProjectContext {
  project: Project
  reload: () => void
}

const useProject = () => useOutletContext<ProjectContext>()

const tab = ({ isActive }: { isActive: boolean }) =>
  `border-b-2 px-1 pb-2 text-sm ${isActive ? 'border-fg text-fg' : 'border-transparent text-muted hover:text-fg'}`

/** Shared header and tabs for every project page; loads the project once for all of them. */
export function ProjectLayout() {
  const { projectId = '' } = useParams()
  const navigate = useNavigate()
  const { data: project, error, loading, reload } = useLoad(() => api.project(projectId), [projectId], 4000)
  const [deployError, setDeployError] = useState<string | null>(null)
  const [deploying, setDeploying] = useState(false)

  if (loading) return <Loading />
  if (error || !project) return <ErrorNote message={error ?? 'Project not found'} />

  const deploy = async () => {
    setDeploying(true)
    setDeployError(null)
    try {
      const deployment = await api.deploy(project.id)
      navigate(`/deployments/${deployment.id}`)
    } catch (cause) {
      setDeployError(cause instanceof Error ? cause.message : 'Could not start the deployment')
      setDeploying(false)
    }
  }

  return (
    <>
      <PageHeader
        title={project.name}
        subtitle={
          <a href={`https://github.com/${project.repoFullName}`} target="_blank" rel="noreferrer" className="font-mono hover:text-fg">
            {project.repoFullName}
          </a>
        }
        actions={
          <>
            {project.productionUrl && (
              <a
                href={project.productionUrl}
                target="_blank"
                rel="noreferrer"
                className="inline-flex h-9 items-center rounded-md border border-border px-3 text-sm font-medium hover:bg-hover"
              >
                Visit
              </a>
            )}
            <Button variant="primary" onClick={deploy} busy={deploying}>
              Deploy
            </Button>
          </>
        }
      />
      <ErrorNote message={deployError} />
      <nav className="mb-6 flex gap-5 border-b border-border" aria-label="Project">
        <NavLink to="." end className={tab}>
          Overview
        </NavLink>
        <NavLink to="deployments" className={tab}>
          Deployments
        </NavLink>
        <NavLink to="env" className={tab}>
          Environment variables
        </NavLink>
        <NavLink to="settings" className={tab}>
          Settings
        </NavLink>
      </nav>
      <Outlet context={{ project, reload } satisfies ProjectContext} />
    </>
  )
}

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="grid grid-cols-[9rem_1fr] gap-3 px-4 py-2.5 text-sm">
      <dt className="text-muted">{label}</dt>
      <dd className="min-w-0 break-words">{children}</dd>
    </div>
  )
}

export function ProjectOverview() {
  const { project } = useProject()
  const latest = project.latestDeployment

  return (
    <div className="grid gap-6 lg:grid-cols-2">
      <Card>
        <h2 className="border-b border-border px-4 py-3 font-medium">Production</h2>
        <dl className="divide-y divide-border">
          <Row label="URL">
            {project.productionUrl ? (
              <a href={project.productionUrl} target="_blank" rel="noreferrer" className="underline underline-offset-4">
                {project.productionUrl.replace(/^https?:\/\//, '')}
              </a>
            ) : (
              <span className="text-muted">Available after the first successful deployment</span>
            )}
          </Row>
          <Row label="Branch">
            <span className="font-mono">{project.productionBranch}</span>
          </Row>
          <Row label="Automatic deploys">
            {project.autoDeploy ? 'On: every push deploys' : <span className="text-muted">Off: deploy manually</span>}
          </Row>
        </dl>
      </Card>
      <Card>
        <h2 className="border-b border-border px-4 py-3 font-medium">Build</h2>
        <dl className="divide-y divide-border">
          <Row label="Framework">{frameworkLabel[project.framework]}</Row>
          <Row label="Install command">
            <span className="font-mono">{project.installCommand ?? (project.framework === 'STATIC' ? 'none' : 'npm ci / npm install')}</span>
          </Row>
          <Row label="Build command">
            <span className="font-mono">{project.effectiveBuildCommand ?? 'none'}</span>
          </Row>
          <Row label="Output directory">
            <span className="font-mono">{project.effectiveOutputDirectory}</span>
          </Row>
        </dl>
      </Card>
      <div className="lg:col-span-2">
        <h2 className="mb-3 text-sm font-medium text-muted">Latest deployment</h2>
        {latest ? (
          <Link to={`/deployments/${latest.id}`}>
            <Card className="flex flex-wrap items-center justify-between gap-4 p-4 hover:border-fg">
              <div className="min-w-0">
                <div className="flex items-center gap-3">
                  <StatusBadge status={latest.status} />
                  {latest.production && <Tag>Current</Tag>}
                </div>
                <div className="mt-1 truncate text-sm text-muted">
                  <span className="font-mono">
                    {latest.branch}
                    {latest.commitSha ? ` · ${shortSha(latest.commitSha)}` : ''}
                  </span>
                  {latest.commitMessage ? ` · ${latest.commitMessage}` : ''}
                </div>
              </div>
              <span className="text-sm text-muted">{timeAgo(latest.queuedAt)}</span>
            </Card>
          </Link>
        ) : (
          <Empty title="Not deployed yet">Press Deploy to build and publish this repository.</Empty>
        )}
      </div>
    </div>
  )
}

export function ProjectDeployments() {
  const { project } = useProject()
  const [page, setPage] = useState(0)
  const { data, error, loading } = useLoad(() => api.deployments(project.id, page), [project.id, page], 4000)

  if (loading) return <Loading />
  if (error || !data) return <ErrorNote message={error ?? 'Could not load deployments'} />
  if (data.totalItems === 0) return <Empty title="No deployments yet">Press Deploy to create the first one.</Empty>

  return (
    <>
      <DeploymentList deployments={data.items} />
      {data.totalPages > 1 && (
        <div className="mt-4 flex items-center justify-between text-sm text-muted">
          <span>
            Page {data.page + 1} of {data.totalPages} · {data.totalItems} deployments
          </span>
          <div className="flex gap-2">
            <Button onClick={() => setPage(page - 1)} disabled={page === 0}>
              Previous
            </Button>
            <Button onClick={() => setPage(page + 1)} disabled={page + 1 >= data.totalPages}>
              Next
            </Button>
          </div>
        </div>
      )}
    </>
  )
}

export function ProjectEnv() {
  const { project } = useProject()
  const { data, error, loading, reload } = useLoad(() => api.envVars(project.id), [project.id])
  const [key, setKey] = useState('')
  const [value, setValue] = useState('')
  const [formError, setFormError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const save = async (event: FormEvent) => {
    event.preventDefault()
    setBusy(true)
    setFormError(null)
    try {
      await api.putEnvVar(project.id, key.trim(), value)
      setKey('')
      setValue('')
      reload()
    } catch (cause) {
      setFormError(cause instanceof Error ? cause.message : 'Could not save the variable')
    } finally {
      setBusy(false)
    }
  }

  const remove = async (name: string) => {
    if (!window.confirm(`Delete ${name}? Builds will no longer receive it.`)) return
    try {
      await api.deleteEnvVar(project.id, name)
      reload()
    } catch (cause) {
      setFormError(cause instanceof Error ? cause.message : 'Could not delete the variable')
    }
  }

  return (
    <div className="max-w-3xl space-y-6">
      <Card className="p-5">
        <h2 className="font-medium">Add or replace a variable</h2>
        <p className="mt-1 text-sm text-muted">
          Values are encrypted, passed to the build, hidden in build logs, and never shown again. Saving an existing
          name replaces its value. Changes apply to the next deployment.
        </p>
        <form onSubmit={save} className="mt-4 grid gap-3 sm:grid-cols-[1fr_1.4fr_auto] sm:items-end">
          <Input label="Name" placeholder="VITE_API_URL" required value={key} onChange={(e) => setKey(e.target.value)} className="font-mono" />
          <Input label="Value" type="password" autoComplete="off" required value={value} onChange={(e) => setValue(e.target.value)} className="font-mono" />
          <Button type="submit" variant="primary" busy={busy}>
            Save
          </Button>
        </form>
        <div className="mt-3">
          <ErrorNote message={formError} />
        </div>
      </Card>
      {loading && <Loading />}
      <ErrorNote message={error} />
      {data && data.length === 0 && <Empty title="No environment variables" />}
      {data && data.length > 0 && (
        <Card className="divide-y divide-border">
          {data.map((variable) => (
            <div key={variable.id} className="flex items-center justify-between gap-4 px-4 py-3">
              <div className="min-w-0">
                <div className="truncate font-mono text-sm">{variable.key}</div>
                <div className="text-xs text-muted">Updated {timeAgo(variable.updatedAt)}</div>
              </div>
              <div className="flex shrink-0 items-center gap-3">
                <span className="font-mono text-sm text-muted" aria-label="Value hidden">
                  ••••••••
                </span>
                <Button variant="danger" onClick={() => remove(variable.key)}>
                  Delete
                </Button>
              </div>
            </div>
          ))}
        </Card>
      )}
    </div>
  )
}

export function ProjectSettingsTab() {
  const { project, reload } = useProject()
  const navigate = useNavigate()
  const [name, setName] = useState(project.name)
  const [branch, setBranch] = useState(project.productionBranch)
  const [installCommand, setInstallCommand] = useState(project.installCommand ?? '')
  const [buildCommand, setBuildCommand] = useState(project.buildCommand ?? '')
  const [outputDirectory, setOutputDirectory] = useState(project.outputDirectory ?? '')
  const [error, setError] = useState<string | null>(null)
  const [saved, setSaved] = useState(false)
  const [busy, setBusy] = useState(false)
  const [confirmName, setConfirmName] = useState('')

  const save = async (event: FormEvent) => {
    event.preventDefault()
    setBusy(true)
    setError(null)
    setSaved(false)
    try {
      await api.updateProject(project.id, { name, productionBranch: branch, installCommand, buildCommand, outputDirectory })
      setSaved(true)
      reload()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not save settings')
    } finally {
      setBusy(false)
    }
  }

  const remove = async () => {
    try {
      await api.deleteProject(project.id)
      navigate('/projects')
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not delete the project')
    }
  }

  return (
    <div className="max-w-2xl space-y-6">
      <Card className="p-5">
        <h2 className="mb-4 font-medium">Build and deployment</h2>
        <form onSubmit={save} className="space-y-4">
          <Input label="Project name" required maxLength={100} value={name} onChange={(e) => setName(e.target.value)} />
          <Input label="Production branch" required value={branch} onChange={(e) => setBranch(e.target.value)} className="font-mono" />
          <Input
            label="Install command"
            placeholder="Default: npm ci (or npm install without a lockfile)"
            value={installCommand}
            onChange={(e) => setInstallCommand(e.target.value)}
            className="font-mono"
          />
          <Input
            label="Build command"
            placeholder={`Default: ${project.framework === 'STATIC' ? 'none' : 'npm run build'}`}
            value={buildCommand}
            onChange={(e) => setBuildCommand(e.target.value)}
            className="font-mono"
          />
          <Input
            label="Output directory"
            placeholder={`Default: ${project.framework === 'VITE' ? 'dist' : project.framework === 'CREATE_REACT_APP' ? 'build' : '.'}`}
            value={outputDirectory}
            onChange={(e) => setOutputDirectory(e.target.value)}
            className="font-mono"
          />
          <ErrorNote message={error} />
          <div className="flex items-center gap-3">
            <Button type="submit" variant="primary" busy={busy}>
              Save
            </Button>
            {saved && <span className="text-sm text-success">Saved. Applies to the next deployment.</span>}
          </div>
        </form>
      </Card>
      <Card className="border-danger/40 p-5">
        <h2 className="font-medium text-danger">Delete project</h2>
        <p className="mt-1 text-sm text-muted">
          Removes the project, all its deployments, their URLs and stored files. This cannot be undone. Type{' '}
          <span className="font-mono text-fg">{project.name}</span> to confirm.
        </p>
        <div className="mt-3 flex gap-2">
          <Input value={confirmName} onChange={(e) => setConfirmName(e.target.value)} aria-label="Project name to confirm deletion" />
          <Button variant="danger" onClick={remove} disabled={confirmName !== project.name}>
            Delete
          </Button>
        </div>
      </Card>
    </div>
  )
}
