import { Link } from 'react-router-dom'
import { Card, Empty, ErrorNote, Loading, PageHeader, StatusBadge } from '../components/ui'
import { api } from '../lib/api'
import { frameworkLabel, timeAgo } from '../lib/format'
import { useLoad } from '../lib/useLoad'

export function Projects() {
  const { data, error, loading } = useLoad(() => api.projects(), [], 5000)

  return (
    <>
      <PageHeader
        title="Projects"
        actions={
          <Link
            to="/projects/import"
            className="inline-flex h-9 items-center rounded-md border border-fg bg-fg px-3 text-sm font-medium text-bg hover:opacity-85"
          >
            Import project
          </Link>
        }
      />
      {loading && <Loading />}
      <ErrorNote message={error} />
      {data && data.items.length === 0 && (
        <Empty title="No projects yet">Import a GitHub repository to deploy it.</Empty>
      )}
      {data && data.items.length > 0 && (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {data.items.map((project) => (
            <Link key={project.id} to={`/projects/${project.id}`}>
              <Card className="h-full p-4 transition-colors hover:border-fg">
                <div className="flex items-start justify-between gap-3">
                  <div className="min-w-0">
                    <div className="truncate font-medium">{project.name}</div>
                    <div className="mt-0.5 truncate font-mono text-xs text-muted">{project.repoFullName}</div>
                  </div>
                  <span className="shrink-0 rounded-full border border-border px-2 py-0.5 text-xs text-muted">
                    {frameworkLabel[project.framework]}
                  </span>
                </div>
                <div className="mt-4 text-sm">
                  {project.latestDeployment ? (
                    <div className="flex items-center justify-between gap-3">
                      <StatusBadge status={project.latestDeployment.status} />
                      <span className="text-xs text-muted">{timeAgo(project.latestDeployment.queuedAt)}</span>
                    </div>
                  ) : (
                    <span className="text-muted">Not deployed yet</span>
                  )}
                </div>
                <div className="mt-2 truncate text-xs text-muted">
                  {project.productionUrl ? project.productionUrl.replace(/^https?:\/\//, '') : 'No production URL yet'}
                </div>
              </Card>
            </Link>
          ))}
        </div>
      )}
    </>
  )
}
