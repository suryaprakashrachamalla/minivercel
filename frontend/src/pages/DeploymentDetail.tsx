import { useCallback, useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { Check, CircleX, Ellipsis, ExternalLink, GitBranch, GitCommitHorizontal, TriangleAlert, Undo2 } from 'lucide-react'
import { EnvironmentLabel, useDeploymentActions } from '../components/DeploymentList'
import { LogViewer } from '../components/LogViewer'
import { Menu } from '../components/Menu'
import { Modal } from '../components/Modal'
import { useToast } from '../components/toast'
import { Avatar, Button, ButtonAnchor, Card, CopyButton, ErrorNote, Loading, SitePreview, Spinner, StatusBadge } from '../components/ui'
import { api, isTerminal } from '../lib/api'
import type { Deployment, DeploymentStatus } from '../lib/api'
import { duration, elapsedSince, fullDate, host, shortId, shortSha, timeAgo } from '../lib/format'
import { useHeaderProject } from '../lib/header'
import { useLoad } from '../lib/useLoad'

const steps: { status: DeploymentStatus; label: string; detail: string }[] = [
  { status: 'QUEUED', label: 'Queued', detail: 'Waiting for a build slot' },
  { status: 'CLONING', label: 'Cloning', detail: 'Fetching the exact commit from GitHub' },
  { status: 'INSTALLING', label: 'Installing', detail: 'Installing dependencies in an isolated container' },
  { status: 'BUILDING', label: 'Building', detail: 'Running the build command with no network access' },
  { status: 'UPLOADING', label: 'Deploying', detail: 'Validating and storing the build output' },
  { status: 'READY', label: 'Assigning Domains', detail: 'Publishing the deployment URL' },
]

/** Which step a failure happened in, from the worker's error message (null when unknown). */
function failedStep(message: string | null): DeploymentStatus | null {
  if (!message) return null
  if (message.startsWith('Could not clone')) return 'CLONING'
  if (message.startsWith('Dependency installation')) return 'INSTALLING'
  if (message.startsWith('Build command')) return 'BUILDING'
  if (/^(Build output|Output directory)/.test(message)) return 'UPLOADING'
  return null
}

/**
 * Vertical pipeline: done steps get a check, the current one spins, and on failure the step
 * that failed is marked red with everything after it left grey.
 */
function Pipeline({ status, errorMessage }: { status: DeploymentStatus; errorMessage: string | null }) {
  const stopped = status === 'FAILED' || status === 'CANCELLED'
  const failedAt = status === 'FAILED' ? steps.findIndex((step) => step.status === failedStep(errorMessage)) : -1
  const reached = stopped ? failedAt : steps.findIndex((step) => step.status === status)
  return (
    <ol className="divide-y divide-border">
      {steps.map((step, index) => {
        const done = status === 'READY' || (reached >= 0 && index < reached)
        const current = !stopped && index === reached && status !== 'READY'
        const broken = stopped && index === failedAt
        return (
          <li key={step.status} className="flex items-center gap-3 px-4 py-3">
            <span
              className={`grid h-6 w-6 shrink-0 place-items-center rounded-full border ${
                done
                  ? 'border-success/30 bg-success/10 text-success'
                  : broken
                    ? 'border-danger/30 bg-danger/10 text-danger'
                    : current
                      ? 'border-warning/30 bg-warning/10 text-warning'
                      : 'border-border text-subtle'
              }`}
            >
              {done ? (
                <Check size={13} strokeWidth={3} />
              ) : broken ? (
                <CircleX size={13} />
              ) : current ? (
                <Spinner size={13} />
              ) : (
                <span className="h-1.5 w-1.5 rounded-full bg-current" />
              )}
            </span>
            <div className="min-w-0">
              <div className={`text-sm font-medium ${broken ? 'text-danger' : done || current ? 'text-fg' : 'text-subtle'}`}>{step.label}</div>
              <div className="truncate text-[13px] text-muted">{broken ? 'Failed here' : step.detail}</div>
            </div>
          </li>
        )
      })}
      {stopped && failedAt < 0 && (
        <li className="flex items-center gap-3 px-4 py-3">
          <span className="grid h-6 w-6 shrink-0 place-items-center rounded-full border border-danger/30 bg-danger/10 text-danger">
            <CircleX size={13} />
          </span>
          <span className="text-sm font-medium text-danger">{status === 'FAILED' ? 'Deployment failed' : 'Canceled'}</span>
        </li>
      )}
    </ol>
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

/** Re-renders every second while a build runs, so the elapsed time ticks. */
function useTicker(active: boolean) {
  const [, setTick] = useState(0)
  useEffect(() => {
    if (!active) return
    const timer = setInterval(() => setTick((value) => value + 1), 1000)
    return () => clearInterval(timer)
  }, [active])
}

export function DeploymentDetail() {
  const { deploymentId = '' } = useParams()
  const toast = useToast()
  const { data: deployment, error, loading, reload } = useLoad(() => api.deployment(deploymentId), [deploymentId])
  const [liveStatus, setLiveStatus] = useState<DeploymentStatus | null>(null)
  const [promoteOpen, setPromoteOpen] = useState(false)
  const [busy, setBusy] = useState(false)
  const actions = useDeploymentActions(reload)
  useHeaderProject(deployment ? { id: deployment.projectId, name: deployment.projectName } : null)

  // Status changes arrive on the log stream; reload the record so URL, commit and timing follow.
  const onStatus = useCallback(
    (status: DeploymentStatus) => {
      setLiveStatus(status)
      reload()
    },
    [reload],
  )

  const status: DeploymentStatus | null = deployment
    ? liveStatus && !isTerminal(deployment.status)
      ? liveStatus
      : deployment.status
    : null
  useTicker(status !== null && !isTerminal(status))

  if (loading) return <Loading />
  if (error || !deployment || !status) return <ErrorNote message={error ?? 'Deployment not found'} />

  const promote = async () => {
    setBusy(true)
    try {
      await api.rollback(deployment.id)
      toast('Production now serves this deployment')
      setPromoteOpen(false)
      reload()
    } catch (cause) {
      toast(cause instanceof Error ? cause.message : 'Could not promote', 'error')
    } finally {
      setBusy(false)
    }
  }

  const running = !isTerminal(status)

  return (
    <>
      <div className="mb-8 flex flex-wrap items-center justify-between gap-4">
        <div className="min-w-0">
          <h1 className="text-[28px] font-semibold tracking-tight">Deployment Details</h1>
          <p className="mt-1 truncate text-sm text-muted">
            <Link to={`/projects/${deployment.projectId}`} className="hover:text-fg">
              {deployment.projectName}
            </Link>{' '}
            · <span className="font-mono">{shortId(deployment.id)}</span>
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {deployment.status === 'READY' && !deployment.production && (
            <Button icon={Undo2} onClick={() => setPromoteOpen(true)}>
              {deployment.type === 'PRODUCTION' ? 'Instant Rollback' : 'Promote'}
            </Button>
          )}
          <Menu
            label="Deployment actions"
            items={actions(deployment, { inspect: false })}
            trigger={({ open, toggle, id }) => (
              <Button onClick={toggle} aria-haspopup="menu" aria-expanded={open} aria-controls={id} aria-label="More actions" className="w-9 px-0">
                <Ellipsis size={16} />
              </Button>
            )}
          />
          {deployment.url && (
            <ButtonAnchor href={deployment.url} variant="primary" icon={ExternalLink}>
              Visit
            </ButtonAnchor>
          )}
        </div>
      </div>

      {deployment.status === 'FAILED' && deployment.errorMessage && (
        <div role="alert" className="mb-6 flex items-start gap-3 rounded-lg border border-danger/30 bg-danger/10 px-4 py-3 text-sm">
          <TriangleAlert size={16} className="mt-0.5 shrink-0 text-danger" />
          <div>
            <div className="font-medium text-danger">The deployment failed</div>
            <div className="mt-0.5 text-fg">{deployment.errorMessage}</div>
          </div>
        </div>
      )}

      <Card className="overflow-hidden">
        <div className="grid md:grid-cols-[minmax(0,1fr)_minmax(0,1.3fr)]">
          <div className="border-b border-border p-4 md:border-b-0 md:border-r">
            {deployment.url ? (
              <a href={deployment.url} target="_blank" rel="noreferrer" className="block overflow-hidden rounded-md border border-border hover:opacity-90">
                <SitePreview url={deployment.url} className="aspect-[16/10]" />
              </a>
            ) : (
              <div className="mv-grid-bg grid aspect-[16/10] place-items-center rounded-md border border-dashed border-border-strong text-sm text-muted">
                {running ? (
                  <span className="inline-flex items-center gap-2">
                    <Spinner size={14} /> Building…
                  </span>
                ) : (
                  'No preview available'
                )}
              </div>
            )}
          </div>
          <Details deployment={deployment} status={status} />
        </div>
      </Card>

      <div className="mt-8 grid gap-6 lg:grid-cols-[18rem_minmax(0,1fr)]">
        <Card className="h-fit overflow-hidden">
          <h2 className="border-b border-border px-4 py-3 text-sm font-semibold">Deployment Steps</h2>
          <Pipeline status={status} errorMessage={deployment.errorMessage} />
        </Card>
        <div className="min-w-0">
          <h2 className="mb-3 flex items-center gap-2 text-sm font-semibold">
            Build Logs
            <span className="font-normal text-muted">
              {running ? elapsedSince(deployment.startedAt ?? deployment.queuedAt) : duration(deployment.durationMs)}
            </span>
          </h2>
          <LogViewer key={deployment.id} deploymentId={deployment.id} onStatus={onStatus} />
        </div>
      </div>

      <Modal
        open={promoteOpen}
        title={deployment.type === 'PRODUCTION' ? 'Instant Rollback' : 'Promote to Production'}
        confirmLabel={deployment.type === 'PRODUCTION' ? 'Roll Back' : 'Promote'}
        busy={busy}
        onClose={() => setPromoteOpen(false)}
        onConfirm={promote}
      >
        The production domain will serve this deployment
        {deployment.commitSha ? (
          <>
            {' '}
            (<span className="font-mono text-fg">{shortSha(deployment.commitSha)}</span> on <span className="font-mono text-fg">{deployment.branch}</span>)
          </>
        ) : null}{' '}
        immediately. Nothing is rebuilt, and you can switch back at any time.
      </Modal>
    </>
  )
}

function Details({ deployment, status }: { deployment: Deployment; status: DeploymentStatus }) {
  const running = !isTerminal(status)
  return (
    <dl className="grid content-start gap-5 p-6 sm:grid-cols-2">
      <Field label="Created">
        <span className="flex items-center gap-2" title={fullDate(deployment.queuedAt)}>
          {deployment.commitAuthor && <Avatar name={deployment.commitAuthor} size={18} />}
          <span className="truncate">
            {deployment.commitAuthor ?? (deployment.trigger === 'WEBHOOK' ? 'Git push' : 'Manual deploy')}
          </span>
          <span className="shrink-0 text-muted">{timeAgo(deployment.queuedAt)}</span>
        </span>
      </Field>
      <Field label="Status">
        <StatusBadge status={status} detail={deployment.attempt > 1 ? `attempt ${deployment.attempt}` : undefined} />
      </Field>
      <Field label="Duration">
        {running ? (
          <span className="tabular-nums">{elapsedSince(deployment.startedAt ?? deployment.queuedAt)}</span>
        ) : (
          <span className="tabular-nums">
            {duration(deployment.durationMs) || '—'} <span className="text-muted">({timeAgo(deployment.finishedAt)})</span>
          </span>
        )}
      </Field>
      <Field label="Environment">
        <EnvironmentLabel deployment={deployment} />
      </Field>
      <div className="sm:col-span-2">
        <Field label="Domains">
          {deployment.url ? (
            <span className="flex items-center gap-1">
              <a href={deployment.url} target="_blank" rel="noreferrer" className="inline-flex min-w-0 items-center gap-1 font-medium hover:underline">
                <span className="truncate">{host(deployment.url)}</span>
                <ExternalLink size={13} className="shrink-0 text-muted" />
              </a>
              <CopyButton value={deployment.url} label="Copy URL" />
            </span>
          ) : (
            <span className="text-muted">Assigned when the deployment is ready</span>
          )}
        </Field>
      </div>
      <div className="sm:col-span-2">
        <Field label="Source">
          <div className="space-y-1">
            <div className="flex items-center gap-1.5">
              <GitBranch size={14} className="text-muted" />
              <span className="font-mono">{deployment.branch}</span>
            </div>
            <div className="flex min-w-0 items-center gap-1.5">
              <GitCommitHorizontal size={14} className="shrink-0 text-muted" />
              {deployment.commitSha ? (
                <>
                  <span className="shrink-0 font-mono text-muted">{shortSha(deployment.commitSha)}</span>
                  <span className="truncate">{deployment.commitMessage}</span>
                </>
              ) : (
                <span className="text-muted">Resolved during clone</span>
              )}
            </div>
          </div>
        </Field>
      </div>
    </dl>
  )
}
