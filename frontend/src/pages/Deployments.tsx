import { useState } from 'react'
import { Rocket } from 'lucide-react'
import { DeploymentList } from '../components/DeploymentList'
import { ButtonLink, Empty, ErrorNote, PageHeader, Select, SkeletonList } from '../components/ui'
import { api } from '../lib/api'
import type { DeploymentStatus } from '../lib/api'
import { useLoad } from '../lib/useLoad'

const filters: Record<string, (status: DeploymentStatus) => boolean> = {
  all: () => true,
  ready: (status) => status === 'READY',
  building: (status) => !['READY', 'FAILED', 'CANCELLED'].includes(status),
  error: (status) => status === 'FAILED',
  canceled: (status) => status === 'CANCELLED',
}

/** Latest deployments across every project. */
export function Deployments() {
  const { data, error, loading, reload } = useLoad(() => api.dashboard(), [], 4000)
  const [filter, setFilter] = useState('all')
  const items = (data?.recentDeployments ?? []).filter((deployment) => filters[filter](deployment.status))

  return (
    <>
      <PageHeader
        title="Deployments"
        subtitle="The latest deployments across all of your projects."
        actions={
          <div className="w-40">
            <Select value={filter} onChange={(e) => setFilter(e.target.value)} aria-label="Filter by status">
              <option value="all">All Statuses</option>
              <option value="ready">Ready</option>
              <option value="building">Building</option>
              <option value="error">Error</option>
              <option value="canceled">Canceled</option>
            </Select>
          </div>
        }
      />
      {loading && <SkeletonList rows={5} />}
      <ErrorNote message={error} />
      {data && data.recentDeployments.length === 0 && (
        <Empty
          icon={Rocket}
          title="No deployments yet"
          action={
            <ButtonLink to="/projects/import" variant="primary">
              Import Project
            </ButtonLink>
          }
        >
          Import a repository and every deployment will show up here.
        </Empty>
      )}
      {data && data.recentDeployments.length > 0 && items.length === 0 && (
        <p className="py-10 text-center text-sm text-muted">No deployments with this status.</p>
      )}
      {items.length > 0 && <DeploymentList deployments={items} showProject onChanged={reload} />}
    </>
  )
}
