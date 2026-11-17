import { Link, useNavigate } from 'react-router-dom'
import { Ban, Copy, Ellipsis, ExternalLink, GitBranch, GitCommitHorizontal, RotateCcw, ScanSearch, Undo2 } from 'lucide-react'
import { api, isTerminal } from '../lib/api'
import type { Deployment } from '../lib/api'
import { duration, elapsedSince, shortId, shortSha, timeAgo } from '../lib/format'
import { Menu } from './Menu'
import type { MenuItem } from './Menu'
import { useToast } from './toast'
import { Avatar, Badge, StatusDot, statusLabel } from './ui'

/** The "⋯" actions shared by deployment rows and the deployment page. */
export function useDeploymentActions(onChanged?: () => void) {
  const toast = useToast()
  const navigate = useNavigate()

  const run = async (work: () => Promise<unknown>, done: string) => {
    try {
      await work()
      toast(done)
      onChanged?.()
    } catch (cause) {
      toast(cause instanceof Error ? cause.message : 'Action failed', 'error')
    }
  }

  return (deployment: Deployment, { inspect = true }: { inspect?: boolean } = {}): MenuItem[] => {
    const items: MenuItem[] = []
    if (inspect) items.push({ label: 'Inspect Deployment', icon: ScanSearch, to: `/deployments/${deployment.id}` })
    if (deployment.url) {
      items.push({ label: 'Visit', icon: ExternalLink, href: deployment.url })
      items.push({
        label: 'Copy URL',
        icon: Copy,
        onSelect: () => {
          void navigator.clipboard.writeText(deployment.url!).then(() => toast('Copied to clipboard'))
        },
      })
    }
    items.push('separator')
    if (deployment.status === 'READY' && !deployment.production) {
      items.push({
        label: deployment.type === 'PRODUCTION' ? 'Instant Rollback' : 'Promote to Production',
        icon: Undo2,
        onSelect: () => void run(() => api.rollback(deployment.id), 'Production now serves this deployment'),
      })
    }
    items.push({
      label: 'Redeploy',
      icon: RotateCcw,
      onSelect: () =>
        void api
          .deploy(deployment.projectId, deployment.branch)
          .then((next) => {
            toast('Redeploy queued')
            navigate(`/deployments/${next.id}`)
          })
          .catch((cause: Error) => toast(cause.message, 'error')),
    })
    if (!isTerminal(deployment.status)) {
      items.push({
        label: 'Cancel Deployment',
        icon: Ban,
        danger: true,
        onSelect: () => void run(() => api.cancel(deployment.id), 'Deployment canceled'),
      })
    }
    return items
  }
}

export function EnvironmentLabel({ deployment }: { deployment: Deployment }) {
  return (
    <span className="inline-flex items-center gap-1.5 text-[13px] text-muted">
      {deployment.type === 'PRODUCTION' ? 'Production' : 'Preview'}
      {deployment.production && <Badge tone="blue">Current</Badge>}
    </span>
  )
}

export function DeploymentList({
  deployments,
  showProject = false,
  onChanged,
}: {
  deployments: Deployment[]
  showProject?: boolean
  onChanged?: () => void
}) {
  const actions = useDeploymentActions(onChanged)

  return (
    <div className="divide-y divide-border overflow-hidden rounded-lg border border-border bg-raised shadow-card">
      {deployments.map((deployment) => {
        const running = !isTerminal(deployment.status)
        return (
          <Link
            key={deployment.id}
            to={`/deployments/${deployment.id}`}
            className="group grid grid-cols-[1fr_auto] items-center gap-x-4 gap-y-2 px-4 py-3.5 transition-colors hover:bg-surface md:grid-cols-[minmax(0,1.1fr)_9rem_minmax(0,2fr)_7rem_2rem]"
          >
            <div className="min-w-0">
              <div className="truncate font-medium">
                {showProject ? deployment.projectName : shortId(deployment.id)}
              </div>
              <EnvironmentLabel deployment={deployment} />
            </div>

            <div className="order-3 col-span-2 flex items-center gap-2 md:order-none md:col-span-1">
              <StatusDot status={deployment.status} />
              <span className="text-sm font-medium">{statusLabel(deployment.status)}</span>
              <span className="text-[13px] text-muted">
                {running ? elapsedSince(deployment.startedAt ?? deployment.queuedAt) : duration(deployment.durationMs)}
              </span>
            </div>

            <div className="order-4 col-span-2 min-w-0 text-[13px] md:order-none md:col-span-1">
              <div className="flex min-w-0 items-center gap-1.5">
                <GitBranch size={14} className="shrink-0 text-muted" />
                <span className="truncate font-mono">{deployment.branch}</span>
              </div>
              <div className="mt-0.5 flex min-w-0 items-center gap-1.5 text-muted">
                <GitCommitHorizontal size={14} className="shrink-0" />
                {deployment.commitSha ? (
                  <>
                    <span className="shrink-0 font-mono">{shortSha(deployment.commitSha)}</span>
                    <span className="truncate">{deployment.commitMessage}</span>
                  </>
                ) : (
                  <span className="truncate">
                    {deployment.errorMessage && deployment.status === 'FAILED' ? deployment.errorMessage : 'Resolving commit…'}
                  </span>
                )}
              </div>
            </div>

            <div
              className="order-2 flex min-w-0 items-center justify-end gap-2 text-[13px] text-muted md:order-none"
              title={deployment.commitAuthor ? `by ${deployment.commitAuthor}` : undefined}
            >
              <span className="truncate whitespace-nowrap">{timeAgo(deployment.queuedAt)}</span>
              {deployment.commitAuthor && <Avatar name={deployment.commitAuthor} size={22} />}
            </div>

            <div className="hidden justify-end md:flex">
              <Menu
                label="Deployment actions"
                items={actions(deployment)}
                trigger={({ open, toggle, id }) => (
                  <button
                    type="button"
                    onClick={toggle}
                    aria-haspopup="menu"
                    aria-expanded={open}
                    aria-controls={id}
                    aria-label="Deployment actions"
                    className="grid h-8 w-8 place-items-center rounded-md text-muted hover:bg-hover hover:text-fg"
                  >
                    <Ellipsis size={16} />
                  </button>
                )}
              />
            </div>
          </Link>
        )
      })}
    </div>
  )
}
