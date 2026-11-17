import { useCallback, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { LogViewer } from '../components/LogViewer'
import { Button, Card, ErrorNote, Loading, PageHeader, StatusBadge, Tag } from '../components/ui'
import { api, isTerminal } from '../lib/api'
import type { DeploymentStatus } from '../lib/api'
import { duration, shortSha, timeAgo } from '../lib/format'
import { useLoad } from '../lib/useLoad'

const steps: { status: DeploymentStatus; label: string }[] = [
  { status: 'QUEUED', label: 'Queued' },
  { status: 'CLONING', label: 'Clone' },
  { status: 'INSTALLING', label: 'Install' },
  { status: 'BUILDING', label: 'Build' },
  { status: 'UPLOADING', label: 'Upload' },
  { status: 'READY', label: 'Ready' },
]

function Progress({ status }: { status: DeploymentStatus }) {
  const reached = steps.findIndex((step) => step.status === status)
  return (
    <ol className="flex flex-wrap gap-x-2 gap-y-1 text-xs">
      {steps.map((step, index) => {
        const done = status === 'READY' || (reached >= 0 && index < reached)
        const current = index === reached && status !== 'READY'
        return (
          <li
            key={step.status}
            className={`rounded-full border px-2.5 py-1 ${
              done ? 'border-success/50 text-success' : current ? 'border-warning text-warning' : 'border-border text-muted'
            }`}
          >
            {step.label}
          </li>
        )
      })}
    </ol>
  )
}

export function DeploymentDetail() {
  const { deploymentId = '' } = useParams()
  const { data: deployment, error, loading, reload } = useLoad(() => api.deployment(deploymentId), [deploymentId])
  const [liveStatus, setLiveStatus] = useState<DeploymentStatus | null>(null)
  const [actionError, setActionError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  // Status changes arrive on the log stream; reload the record so URL, commit and timing follow.
  const onStatus = useCallback(
    (status: DeploymentStatus) => {
      setLiveStatus(status)
      reload()
    },
    [reload],
  )

  if (loading) return <Loading />
  if (error || !deployment) return <ErrorNote message={error ?? 'Deployment not found'} />

  const status = liveStatus && !isTerminal(deployment.status) ? liveStatus : deployment.status

  const act = async (action: () => Promise<unknown>) => {
    setBusy(true)
    setActionError(null)
    try {
      await action()
      reload()
    } catch (cause) {
      setActionError(cause instanceof Error ? cause.message : 'Action failed')
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <PageHeader
        title="Deployment"
        subtitle={
          <>
            <Link to={`/projects/${deployment.projectId}`} className="hover:text-fg">
              {deployment.projectName}
            </Link>{' '}
            · queued {timeAgo(deployment.queuedAt)}
          </>
        }
        actions={
          <>
            {!isTerminal(status) && (
              <Button variant="danger" busy={busy} onClick={() => act(() => api.cancel(deployment.id))}>
                Cancel
              </Button>
            )}
            {deployment.status === 'READY' && !deployment.production && (
              <Button
                busy={busy}
                onClick={() => {
                  if (window.confirm('Make this deployment the production deployment?')) {
                    void act(() => api.rollback(deployment.id))
                  }
                }}
              >
                Promote to production
              </Button>
            )}
            {deployment.url && (
              <a
                href={deployment.url}
                target="_blank"
                rel="noreferrer"
                className="inline-flex h-9 items-center rounded-md border border-fg bg-fg px-3 text-sm font-medium text-bg hover:opacity-85"
              >
                Visit
              </a>
            )}
          </>
        }
      />
      <ErrorNote message={actionError} />
      <Card className="mb-6 mt-2">
        <div className="flex flex-wrap items-center justify-between gap-4 border-b border-border px-4 py-3">
          <div className="flex items-center gap-3">
            <StatusBadge status={status} />
            <Tag>{deployment.type === 'PRODUCTION' ? 'Production' : 'Preview'}</Tag>
            {deployment.production && <Tag>Current</Tag>}
          </div>
          {status !== 'FAILED' && status !== 'CANCELLED' && <Progress status={status} />}
        </div>
        <dl className="grid gap-x-8 gap-y-3 px-4 py-4 text-sm sm:grid-cols-2">
          <div>
            <dt className="text-xs text-muted">URL</dt>
            <dd className="mt-0.5 break-all">
              {deployment.url ? (
                <a href={deployment.url} target="_blank" rel="noreferrer" className="underline underline-offset-4">
                  {deployment.url}
                </a>
              ) : (
                <span className="text-muted">Assigned when the deployment is ready</span>
              )}
            </dd>
          </div>
          <div>
            <dt className="text-xs text-muted">Source</dt>
            <dd className="mt-0.5 font-mono">
              {deployment.branch}
              {deployment.commitSha ? ` · ${shortSha(deployment.commitSha)}` : ''}
            </dd>
          </div>
          <div>
            <dt className="text-xs text-muted">Commit</dt>
            <dd className="mt-0.5">
              {deployment.commitMessage ?? <span className="text-muted">Resolved during clone</span>}
              {deployment.commitAuthor && <span className="text-muted"> · {deployment.commitAuthor}</span>}
            </dd>
          </div>
          <div>
            <dt className="text-xs text-muted">Build</dt>
            <dd className="mt-0.5">
              {deployment.durationMs !== null ? duration(deployment.durationMs) : <span className="text-muted">In progress</span>}
              <span className="text-muted">
                {' '}
                · {deployment.trigger === 'WEBHOOK' ? 'Git push' : 'Manual'}
                {deployment.attempt > 1 ? ` · attempt ${deployment.attempt}` : ''}
              </span>
            </dd>
          </div>
        </dl>
        {deployment.errorMessage && deployment.status !== 'READY' && (
          <div className="border-t border-border px-4 py-3 text-sm text-danger">{deployment.errorMessage}</div>
        )}
      </Card>
      <LogViewer key={deployment.id} deploymentId={deployment.id} onStatus={onStatus} />
    </>
  )
}
