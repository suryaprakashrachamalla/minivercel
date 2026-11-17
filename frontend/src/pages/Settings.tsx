import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { Button, Card, ErrorNote, Loading, PageHeader } from '../components/ui'
import { useAuth } from '../context/AuthContext'
import { api } from '../lib/api'
import { timeAgo } from '../lib/format'
import { useLoad } from '../lib/useLoad'

const notices: Record<string, string> = {
  github_already_linked: 'That GitHub account is already connected to a different MiniVercel account.',
  github_failed: 'Connecting GitHub failed. Please try again.',
}

export function Settings() {
  const { user } = useAuth()
  const [params] = useSearchParams()
  const connection = useLoad(() => api.githubConnection(), [])
  const [error, setError] = useState<string | null>(notices[params.get('error') ?? ''] ?? null)
  const [busy, setBusy] = useState(false)

  const connect = async () => {
    setBusy(true)
    setError(null)
    try {
      // The API prepares the GitHub authorization URL; the browser then goes there.
      const { authorizeUrl } = await api.githubConnect()
      window.location.assign(authorizeUrl)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not start the GitHub connection')
      setBusy(false)
    }
  }

  const disconnect = async () => {
    if (!window.confirm('Disconnect GitHub? Automatic deploys stop and private repositories can no longer be built.')) return
    setBusy(true)
    setError(null)
    try {
      await api.githubDisconnect()
      connection.reload()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not disconnect GitHub')
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      <PageHeader title="Settings" />
      <div className="max-w-2xl space-y-6">
        <Card>
          <h2 className="border-b border-border px-4 py-3 font-medium">Account</h2>
          <dl className="divide-y divide-border text-sm">
            {(
              [
                ['Name', user?.displayName],
                ['Email', user?.email],
                ['Sign-in', user?.hasPassword ? 'Email and password' : 'GitHub'],
                ['Member since', user ? new Date(user.createdAt).toLocaleDateString() : ''],
              ] as const
            ).map(([label, value]) => (
              <div key={label} className="grid grid-cols-[9rem_1fr] gap-3 px-4 py-2.5">
                <dt className="text-muted">{label}</dt>
                <dd>{value}</dd>
              </div>
            ))}
          </dl>
        </Card>
        <Card className="p-5">
          <h2 className="font-medium">GitHub</h2>
          {params.get('github') === 'connected' && <p className="mt-2 text-sm text-success">GitHub connected.</p>}
          <div className="mt-2">
            <ErrorNote message={error} />
          </div>
          {connection.loading && <Loading />}
          {connection.data &&
            (connection.data.connected ? (
              <div className="mt-3 flex flex-wrap items-center justify-between gap-3">
                <p className="text-sm">
                  Connected as <span className="font-mono">{connection.data.login}</span>
                  <span className="text-muted"> · {timeAgo(connection.data.connectedAt)}</span>
                </p>
                <Button variant="danger" busy={busy} onClick={disconnect}>
                  Disconnect
                </Button>
              </div>
            ) : connection.data.oauthConfigured ? (
              <div className="mt-3">
                <p className="mb-3 text-sm text-muted">
                  Connect GitHub to import private repositories and deploy automatically on every push.
                </p>
                <Button variant="primary" busy={busy} onClick={connect}>
                  Connect GitHub
                </Button>
              </div>
            ) : (
              <p className="mt-3 text-sm text-muted">
                GitHub OAuth is not configured on this server. Set <code>GITHUB_CLIENT_ID</code> and{' '}
                <code>GITHUB_CLIENT_SECRET</code> in <code>.env</code> and restart. Public repositories can be imported
                without it.
              </p>
            ))}
        </Card>
      </div>
    </>
  )
}
