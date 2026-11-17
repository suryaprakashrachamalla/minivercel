import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { Button, Card, ErrorNote, Input, Loading, PageHeader, Tag } from '../components/ui'
import { api } from '../lib/api'
import type { Repository } from '../lib/api'
import { timeAgo } from '../lib/format'
import { useLoad } from '../lib/useLoad'

/** Accepts "owner/name" or a full github.com URL. */
function parseRepo(input: string): string | null {
  const cleaned = input
    .trim()
    .replace(/^https?:\/\/github\.com\//i, '')
    .replace(/\.git$/i, '')
    .replace(/\/+$/, '')
  return /^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(cleaned) ? cleaned : null
}

export function ImportProject() {
  const navigate = useNavigate()
  const connection = useLoad(() => api.githubConnection(), [])
  const [repos, setRepos] = useState<Repository[] | null>(null)
  const [reposError, setReposError] = useState<string | null>(null)
  const [filter, setFilter] = useState('')
  const [manual, setManual] = useState('')

  const [selected, setSelected] = useState<{ fullName: string; defaultBranch?: string } | null>(null)
  const [branches, setBranches] = useState<string[]>([])
  const [name, setName] = useState('')
  const [branch, setBranch] = useState('')
  const [installCommand, setInstallCommand] = useState('')
  const [buildCommand, setBuildCommand] = useState('')
  const [outputDirectory, setOutputDirectory] = useState('')
  const [deployNow, setDeployNow] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const connected = connection.data?.connected ?? false

  useEffect(() => {
    if (!connected) return
    api
      .repositories()
      .then(setRepos)
      .catch((cause: Error) => setReposError(cause.message))
  }, [connected])

  const choose = (fullName: string, defaultBranch?: string) => {
    setSelected({ fullName, defaultBranch })
    setName(fullName.split('/')[1])
    setBranch(defaultBranch ?? '')
    setBranches([])
    setError(null)
    api
      .branches(fullName)
      .then((list) => {
        setBranches(list)
        if (!defaultBranch && list.length > 0) setBranch(list.includes('main') ? 'main' : list[0])
      })
      .catch((cause: Error) => setError(`Could not read the repository: ${cause.message}`))
  }

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (!selected) return
    setBusy(true)
    setError(null)
    try {
      const project = await api.createProject({
        name,
        repoFullName: selected.fullName,
        productionBranch: branch || undefined,
        installCommand: installCommand || undefined,
        buildCommand: buildCommand || undefined,
        outputDirectory: outputDirectory || undefined,
      })
      if (deployNow) {
        const deployment = await api.deploy(project.id)
        navigate(`/deployments/${deployment.id}`)
      } else {
        navigate(`/projects/${project.id}`)
      }
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Import failed')
      setBusy(false)
    }
  }

  if (selected) {
    return (
      <>
        <PageHeader title="Configure project" subtitle={<span className="font-mono">{selected.fullName}</span>} />
        <Card className="max-w-2xl p-6">
          <form onSubmit={submit} className="space-y-4">
            <Input label="Project name" required maxLength={100} value={name} onChange={(e) => setName(e.target.value)} />
            <label className="block">
              <span className="mb-1.5 block text-sm text-muted">Production branch</span>
              {branches.length > 0 ? (
                <select
                  value={branch}
                  onChange={(e) => setBranch(e.target.value)}
                  className="h-9 w-full rounded-md border border-border bg-bg px-3 text-sm outline-none focus:border-fg"
                >
                  {branches.map((item) => (
                    <option key={item} value={item}>
                      {item}
                    </option>
                  ))}
                </select>
              ) : (
                <Input value={branch} onChange={(e) => setBranch(e.target.value)} placeholder="Repository default" />
              )}
            </label>
            <details className="rounded-md border border-border px-4 py-3">
              <summary className="cursor-pointer text-sm">Build settings (optional)</summary>
              <p className="mt-2 text-xs text-muted">
                Leave blank to use what is detected from package.json: Vite builds to <code>dist</code>, Create React
                App to <code>build</code>, and plain HTML is published as it is.
              </p>
              <div className="mt-3 space-y-3">
                <Input label="Install command" placeholder="npm ci" value={installCommand} onChange={(e) => setInstallCommand(e.target.value)} />
                <Input label="Build command" placeholder="npm run build" value={buildCommand} onChange={(e) => setBuildCommand(e.target.value)} />
                <Input label="Output directory" placeholder="dist" value={outputDirectory} onChange={(e) => setOutputDirectory(e.target.value)} />
              </div>
            </details>
            <label className="flex items-center gap-2 text-sm">
              <input type="checkbox" checked={deployNow} onChange={(e) => setDeployNow(e.target.checked)} />
              Deploy immediately after import
            </label>
            <ErrorNote message={error} />
            <div className="flex gap-2">
              <Button type="submit" variant="primary" busy={busy}>
                {deployNow ? 'Import and deploy' : 'Import'}
              </Button>
              <Button type="button" onClick={() => setSelected(null)} disabled={busy}>
                Back
              </Button>
            </div>
          </form>
        </Card>
      </>
    )
  }

  const visible = (repos ?? []).filter((repo) => repo.fullName.toLowerCase().includes(filter.toLowerCase()))
  const manualRepo = parseRepo(manual)

  return (
    <>
      <PageHeader title="Import project" subtitle="Choose the GitHub repository to deploy." />
      <div className="grid gap-6 lg:grid-cols-[1.4fr_1fr]">
        <Card className="p-5">
          <h2 className="mb-3 font-medium">Your repositories</h2>
          {connection.loading && <Loading />}
          {connection.data && !connected && (
            <p className="text-sm text-muted">
              {connection.data.oauthConfigured ? (
                <>
                  Connect GitHub in{' '}
                  <Link to="/settings" className="text-fg underline underline-offset-4">
                    Settings
                  </Link>{' '}
                  to list your repositories, including private ones.
                </>
              ) : (
                'GitHub sign-in is not configured on this server. You can still import any public repository.'
              )}
            </p>
          )}
          {connected && (
            <>
              <Input placeholder="Filter repositories" value={filter} onChange={(e) => setFilter(e.target.value)} />
              <ErrorNote message={reposError} />
              {!repos && !reposError && <Loading />}
              <ul className="mt-3 max-h-[26rem] divide-y divide-border overflow-auto rounded-md border border-border">
                {visible.map((repo) => (
                  <li key={repo.id} className="flex items-center justify-between gap-3 px-3 py-2.5">
                    <div className="min-w-0">
                      <div className="flex items-center gap-2">
                        <span className="truncate font-mono text-sm">{repo.fullName}</span>
                        {repo.isPrivate && <Tag>Private</Tag>}
                      </div>
                      <div className="text-xs text-muted">Updated {timeAgo(repo.pushedAt)}</div>
                    </div>
                    <Button onClick={() => choose(repo.fullName, repo.defaultBranch)}>Import</Button>
                  </li>
                ))}
                {repos && visible.length === 0 && <li className="px-3 py-6 text-center text-sm text-muted">No repositories match.</li>}
              </ul>
            </>
          )}
        </Card>
        <Card className="h-fit p-5">
          <h2 className="mb-1 font-medium">Public repository</h2>
          <p className="mb-3 text-sm text-muted">Any public GitHub repository can be imported by name or URL.</p>
          <form
            onSubmit={(event) => {
              event.preventDefault()
              if (manualRepo) choose(manualRepo)
            }}
            className="space-y-3"
          >
            <Input placeholder="owner/repository" value={manual} onChange={(e) => setManual(e.target.value)} />
            <Button type="submit" disabled={!manualRepo}>
              Continue
            </Button>
          </form>
        </Card>
      </div>
    </>
  )
}
