import { Link } from 'react-router-dom'
import type { Deployment } from '../lib/api'
import { duration, shortSha, timeAgo } from '../lib/format'
import { Card, StatusBadge, Tag } from './ui'

export function DeploymentList({ deployments, showProject = false }: { deployments: Deployment[]; showProject?: boolean }) {
  return (
    <Card className="divide-y divide-border">
      {deployments.map((deployment) => (
        <Link
          key={deployment.id}
          to={`/deployments/${deployment.id}`}
          className="grid grid-cols-1 gap-2 px-4 py-3 hover:bg-hover sm:grid-cols-[1.2fr_8rem_2fr_7rem] sm:items-center sm:gap-4"
        >
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <span className="truncate font-medium">
                {showProject ? deployment.projectName : shortSha(deployment.commitSha) || deployment.id.slice(0, 8)}
              </span>
              {deployment.production && <Tag>Current</Tag>}
            </div>
            <div className="mt-0.5 text-xs text-muted">{deployment.type === 'PRODUCTION' ? 'Production' : 'Preview'}</div>
          </div>
          <div>
            <StatusBadge status={deployment.status} />
            <div className="mt-0.5 text-xs text-muted">{duration(deployment.durationMs)}</div>
          </div>
          <div className="min-w-0">
            <div className="truncate font-mono text-xs">
              {deployment.branch}
              {showProject && deployment.commitSha ? ` · ${shortSha(deployment.commitSha)}` : ''}
            </div>
            <div className="mt-0.5 truncate text-xs text-muted">
              {deployment.commitMessage ?? (deployment.errorMessage && deployment.status !== 'READY' ? deployment.errorMessage : '—')}
            </div>
          </div>
          <div className="text-xs text-muted sm:text-right">
            {timeAgo(deployment.queuedAt)}
            {deployment.commitAuthor && <div className="mt-0.5 truncate">by {deployment.commitAuthor}</div>}
          </div>
        </Link>
      ))}
    </Card>
  )
}
