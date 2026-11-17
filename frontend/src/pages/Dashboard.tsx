import { Link } from 'react-router-dom'
import { DeploymentList } from '../components/DeploymentList'
import { Card, Empty, ErrorNote, Loading, PageHeader } from '../components/ui'
import { useAuth } from '../context/AuthContext'
import { api } from '../lib/api'
import { bytes } from '../lib/format'
import { useLoad } from '../lib/useLoad'

export function Dashboard() {
  const { user } = useAuth()
  // Refreshes every few seconds so running builds move through their states on their own.
  const { data, error, loading } = useLoad(() => api.dashboard(), [], 4000)

  if (loading) return <Loading />
  if (error || !data) return <ErrorNote message={error ?? 'Could not load the dashboard'} />

  const stats: [string, string][] = [
    ['Projects', String(data.projects)],
    ['Deployments', String(data.deployments)],
    ['Building now', String(data.activeDeployments)],
    ['Successful', String(data.successfulDeployments)],
    ['Failed', String(data.failedDeployments)],
    ['Storage used', bytes(data.storageBytes)],
  ]

  return (
    <>
      <PageHeader
        title="Overview"
        subtitle={`Signed in as ${user?.displayName}`}
        actions={
          <Link
            to="/projects/import"
            className="inline-flex h-9 items-center rounded-md border border-fg bg-fg px-3 text-sm font-medium text-bg hover:opacity-85"
          >
            Import project
          </Link>
        }
      />
      <div className="mb-8 grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
        {stats.map(([label, value]) => (
          <Card key={label} className="px-4 py-3">
            <div className="text-xs text-muted">{label}</div>
            <div className="mt-1 text-xl font-semibold tabular-nums">{value}</div>
          </Card>
        ))}
      </div>
      <h2 className="mb-3 text-sm font-medium text-muted">Recent deployments</h2>
      {data.recentDeployments.length === 0 ? (
        <Empty title="No deployments yet">
          <Link to="/projects/import" className="text-fg underline underline-offset-4">
            Import a GitHub repository
          </Link>{' '}
          to create your first one.
        </Empty>
      ) : (
        <DeploymentList deployments={data.recentDeployments} showProject />
      )}
    </>
  )
}
