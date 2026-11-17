import { useEffect, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { ArrowLeft, ChevronDown, GitBranch, Globe, Lock, Minus, Plus, Search } from 'lucide-react'
import { useToast } from '../components/toast'
import { Button, Card, ErrorNote, GithubIcon, Input, Select, Skeleton, Spinner } from '../components/ui'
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

function Collapsible({ title, children }: { title: string; children: ReactNode }) {
  const [open, setOpen] = useState(false)
  return (
    <div className="overflow-hidden rounded-md border border-border">
      <button
        type="button"
        onClick={() => setOpen((value) => !value)}
        aria-expanded={open}
        className="flex h-12 w-full items-center gap-2 px-4 text-left text-sm font-medium hover:bg-hover"
      >
        <ChevronDown size={16} className={`text-muted transition-transform ${open ? '' : '-rotate-90'}`} />
        {title}
      </button>
      {open && <div className="space-y-4 border-t border-border px-4 py-4">{children}</div>}
    </div>
  )
}

type EnvRow = { key: string; value: string }

export function ImportProject() {
  const navigate = useNavigate()
  const toast = useToast()
  const connection = useLoad(() => api.githubConnection(), [])
  const [repos, setRepos] = useState<Repository[] | null>(null)
  const [reposError, setReposError] = useState<string | null>(null)
  const [filter, setFilter] = useState('')
  const [manual, setManual] = useState('')
  const [connecting, setConnecting] = useState(false)

  const [selected, setSelected] = useState<{ fullName: string; defaultBranch?: string; isPrivate?: boolean } | null>(null)
  const [branches, setBranches] = useState<string[]>([])
  const [name, setName] = useState('')
  const [branch, setBranch] = useState('')
  const [installCommand, setInstallCommand] = useState('')
  const [buildCommand, setBuildCommand] = useState('')
  const [outputDirectory, setOutputDirectory] = useState('')
  const [env, setEnv] = useState<EnvRow[]>([{ key: '', value: '' }])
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

  const connectGithub = async () => {
    setConnecting(true)
    try {
      const { authorizeUrl } = await api.githubConnect()
      window.location.assign(authorizeUrl)
    } catch (cause) {
      toast(cause instanceof Error ? cause.message : 'Could not connect GitHub', 'error')
      setConnecting(false)
    }
  }

  const choose = (fullName: string, defaultBranch?: string, isPrivate?: boolean) => {
    setSelected({ fullName, defaultBranch, isPrivate })
    setName(fullName.split('/')[1].toLowerCase().replace(/[^a-z0-9-]+/g, '-'))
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
      for (const row of env.filter((item) => item.key.trim())) {
        await api.putEnvVar(project.id, row.key.trim(), row.value)
      }
      const deployment = await api.deploy(project.id)
      navigate(`/deployments/${deployment.id}`)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Import failed')
      setBusy(false)
    }
  }

  if (selected) {
    return (
      <div className="mx-auto max-w-2xl">
        <button type="button" onClick={() => setSelected(null)} className="mb-6 inline-flex items-center gap-1.5 text-sm text-muted hover:text-fg">
          <ArrowLeft size={15} /> Back
        </button>
        <h1 className="mb-2 text-[32px] font-semibold tracking-tight">You&apos;re almost done.</h1>
        <p className="mb-8 text-muted">Configure the project, then deploy. Everything here can be changed later in Settings.</p>
        <Card className="overflow-hidden">
          <div className="border-b border-border bg-surface px-6 py-4">
            <div className="text-[13px] text-muted">Importing from GitHub</div>
            <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-1 text-sm">
              <span className="inline-flex items-center gap-2 font-medium">
                <GithubIcon size={16} />
                {selected.fullName}
                {selected.isPrivate && <Lock size={13} className="text-muted" />}
              </span>
              {branch && (
                <span className="inline-flex items-center gap-1 font-mono text-[13px] text-muted">
                  <GitBranch size={13} />
                  {branch}
                </span>
              )}
            </div>
          </div>
          <form onSubmit={submit} className="space-y-5 p-6">
            <Input label="Project Name" required maxLength={100} value={name} onChange={(e) => setName(e.target.value)} />
            <div className="grid gap-4 sm:grid-cols-2">
              <div>
                <span className="mb-1.5 block text-[13px] font-medium text-muted">Framework Preset</span>
                <div className="flex h-9 items-center rounded-md border border-border bg-surface px-3 text-sm text-muted">
                  Auto-detected from package.json
                </div>
              </div>
              {branches.length > 0 ? (
                <Select label="Production Branch" value={branch} onChange={(e) => setBranch(e.target.value)}>
                  {branches.map((item) => (
                    <option key={item} value={item}>
                      {item}
                    </option>
                  ))}
                </Select>
              ) : (
                <Input label="Production Branch" icon={GitBranch} value={branch} onChange={(e) => setBranch(e.target.value)} placeholder="Repository default" />
              )}
            </div>

            <Collapsible title="Build and Output Settings">
              <p className="text-[13px] text-muted">
                Leave empty to use what is detected: Vite builds to <code className="font-mono">dist</code>, Create React App to{' '}
                <code className="font-mono">build</code>, and plain HTML is published as it is.
              </p>
              <Input label="Install Command" placeholder="npm ci" value={installCommand} onChange={(e) => setInstallCommand(e.target.value)} className="font-mono" />
              <Input label="Build Command" placeholder="npm run build" value={buildCommand} onChange={(e) => setBuildCommand(e.target.value)} className="font-mono" />
              <Input label="Output Directory" placeholder="dist" value={outputDirectory} onChange={(e) => setOutputDirectory(e.target.value)} className="font-mono" />
            </Collapsible>

            <Collapsible title="Environment Variables">
              {env.map((row, index) => (
                <div key={index} className="grid grid-cols-[1fr_1fr_2.25rem] gap-2">
                  <Input
                    placeholder="EXAMPLE_NAME"
                    value={row.key}
                    onChange={(e) => setEnv((rows) => rows.map((r, i) => (i === index ? { ...r, key: e.target.value } : r)))}
                    className="font-mono"
                    aria-label={`Key ${index + 1}`}
                    autoComplete="off"
                  />
                  <Input
                    placeholder="Value"
                    type="password"
                    autoComplete="new-password"
                    value={row.value}
                    onChange={(e) => setEnv((rows) => rows.map((r, i) => (i === index ? { ...r, value: e.target.value } : r)))}
                    className="font-mono"
                    aria-label={`Value ${index + 1}`}
                  />
                  <Button
                    type="button"
                    variant="tertiary"
                    className="w-9 px-0"
                    aria-label="Remove variable"
                    disabled={env.length === 1}
                    onClick={() => setEnv((rows) => rows.filter((_, i) => i !== index))}
                  >
                    <Minus size={16} />
                  </Button>
                </div>
              ))}
              <Button type="button" size="sm" icon={Plus} onClick={() => setEnv((rows) => [...rows, { key: '', value: '' }])}>
                Add More
              </Button>
            </Collapsible>

            <ErrorNote message={error} />
            <Button type="submit" variant="primary" size="lg" busy={busy} className="w-full">
              Deploy
            </Button>
          </form>
        </Card>
      </div>
    )
  }

  const visible = (repos ?? []).filter((repo) => repo.fullName.toLowerCase().includes(filter.toLowerCase()))
  const manualRepo = parseRepo(manual)

  return (
    <>
      <h1 className="mb-2 text-[32px] font-semibold tracking-tight">Let&apos;s build something new.</h1>
      <p className="mb-10 text-muted">To deploy a new project, import an existing Git repository.</p>
      <div className="grid gap-6 lg:grid-cols-[minmax(0,1.35fr)_minmax(0,1fr)]">
        <Card className="p-6">
          <h2 className="mb-4 text-xl font-semibold tracking-tight">Import Git Repository</h2>
          {connection.loading && <Skeleton className="h-64" />}

          {connection.data && !connected && (
            <div className="flex flex-col items-center rounded-md border border-dashed border-border-strong px-6 py-12 text-center">
              {connection.data.oauthConfigured ? (
                <>
                  <p className="mb-5 max-w-xs text-sm text-muted">Connect GitHub to list your repositories, including private ones.</p>
                  <Button variant="primary" size="lg" busy={connecting} onClick={connectGithub}>
                    <GithubIcon size={16} />
                    Continue with GitHub
                  </Button>
                </>
              ) : (
                <p className="max-w-xs text-sm text-muted">
                  GitHub sign-in is not configured on this server. You can still import any public repository on the right.
                </p>
              )}
            </div>
          )}

          {connected && (
            <>
              <div className="mb-3 grid gap-2 sm:grid-cols-[12rem_1fr]">
                <div className="flex h-9 items-center gap-2 rounded-md border border-border bg-surface px-3 text-sm">
                  <GithubIcon size={15} />
                  <span className="truncate font-medium">{connection.data?.login}</span>
                </div>
                <Input icon={Search} placeholder="Search…" value={filter} onChange={(e) => setFilter(e.target.value)} aria-label="Search repositories" />
              </div>
              <ErrorNote message={reposError} />
              {!repos && !reposError && (
                <div className="flex justify-center py-12 text-muted">
                  <Spinner />
                </div>
              )}
              {repos && (
                <ul className="max-h-[28rem] divide-y divide-border overflow-auto rounded-md border border-border">
                  {visible.map((repo) => (
                    <li key={repo.id} className="flex items-center justify-between gap-3 px-4 py-3">
                      <div className="flex min-w-0 items-center gap-3">
                        <span className="grid h-8 w-8 shrink-0 place-items-center rounded-full border border-border bg-surface text-xs font-semibold">
                          {repo.name.charAt(0).toUpperCase()}
                        </span>
                        <div className="min-w-0">
                          <div className="flex items-center gap-1.5">
                            <span className="truncate text-sm font-medium">{repo.name}</span>
                            {repo.isPrivate && <Lock size={12} className="shrink-0 text-muted" />}
                          </div>
                          <div className="text-[13px] text-muted">{timeAgo(repo.pushedAt)}</div>
                        </div>
                      </div>
                      <Button variant="primary" size="sm" onClick={() => choose(repo.fullName, repo.defaultBranch, repo.isPrivate)}>
                        Import
                      </Button>
                    </li>
                  ))}
                  {visible.length === 0 && <li className="px-4 py-10 text-center text-sm text-muted">No repositories match.</li>}
                </ul>
              )}
            </>
          )}
        </Card>

        <div className="space-y-6">
          <Card className="p-6">
            <h2 className="mb-1 text-xl font-semibold tracking-tight">Import a Public Repository</h2>
            <p className="mb-4 text-sm text-muted">Paste a GitHub URL or enter owner/name.</p>
            <form
              onSubmit={(event) => {
                event.preventDefault()
                if (manualRepo) choose(manualRepo)
              }}
              className="flex gap-2"
            >
              <div className="flex-1">
                <Input icon={Globe} placeholder="https://github.com/owner/repo" value={manual} onChange={(e) => setManual(e.target.value)} aria-label="Repository" />
              </div>
              <Button type="submit" variant="primary" disabled={!manualRepo}>
                Continue
              </Button>
            </form>
          </Card>
          <Card className="p-6">
            <h2 className="mb-3 text-sm font-semibold">Try an example</h2>
            <ul className="space-y-1">
              {[
                ['mdn/beginner-html-site', 'Plain HTML and CSS'],
                ['mdn/todo-react', 'React app built with Vite'],
              ].map(([repo, description]) => (
                <li key={repo}>
                  <button
                    type="button"
                    onClick={() => choose(repo)}
                    className="flex w-full items-center justify-between gap-3 rounded-md px-2 py-2 text-left hover:bg-hover"
                  >
                    <span className="min-w-0">
                      <span className="block truncate font-mono text-[13px]">{repo}</span>
                      <span className="block text-[13px] text-muted">{description}</span>
                    </span>
                    <span className="text-[13px] text-muted">Import →</span>
                  </button>
                </li>
              ))}
            </ul>
          </Card>
          <p className="text-[13px] text-muted">
            Builds run in isolated containers. <Link to="/settings" className="underline underline-offset-4 hover:text-fg">Manage your GitHub connection</Link>.
          </p>
        </div>
      </div>
    </>
  )
}
