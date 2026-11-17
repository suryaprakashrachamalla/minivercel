import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { Unplug } from 'lucide-react'
import { Modal } from '../components/Modal'
import { useToast } from '../components/toast'
import { Avatar, Badge, Button, ErrorNote, GithubIcon, Section, Skeleton } from '../components/ui'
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
  const toast = useToast()
  const [params] = useSearchParams()
  const connection = useLoad(() => api.githubConnection(), [])
  const [error, setError] = useState<string | null>(notices[params.get('error') ?? ''] ?? null)
  const [busy, setBusy] = useState(false)
  const [disconnectOpen, setDisconnectOpen] = useState(false)
  const justConnected = params.get('github') === 'connected'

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
    setBusy(true)
    try {
      await api.githubDisconnect()
      toast('GitHub disconnected')
      setDisconnectOpen(false)
      connection.reload()
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Could not disconnect GitHub')
    } finally {
      setBusy(false)
    }
  }

  const name = user?.displayName ?? ''

  return (
    <div className="grid gap-10 lg:grid-cols-[14rem_1fr]">
      <nav className="space-y-1 text-sm lg:sticky lg:top-36 lg:h-fit" aria-label="Settings sections">
        {[
          ['#general', 'General'],
          ['#git', 'Git Connection'],
        ].map(([href, label]) => (
          <a key={href} href={href} className="block rounded-md px-3 py-2 text-muted hover:bg-hover hover:text-fg">
            {label}
          </a>
        ))}
      </nav>

      <div className="max-w-3xl space-y-6">
        <h1 className="text-[28px] font-semibold tracking-tight">Account Settings</h1>
        <ErrorNote message={error} />

        <div id="general" className="scroll-mt-36">
          <Section
            title="Your Account"
            description="Your name and email as shown on deployments you create."
            footer={`Member since ${user ? new Date(user.createdAt).toLocaleDateString() : ''}`}
          >
            <div className="flex items-center gap-4">
              <Avatar name={name || '?'} size={56} />
              <div className="min-w-0">
                <div className="truncate text-base font-medium">{name}</div>
                <div className="truncate text-sm text-muted">{user?.email}</div>
                <div className="mt-1.5">
                  <Badge>{user?.hasPassword ? 'Email and password' : 'Signed in with GitHub'}</Badge>
                </div>
              </div>
            </div>
          </Section>
        </div>

        <div id="git" className="scroll-mt-36">
          <Section
            title="Git Connection"
            description="Connect GitHub to import private repositories and deploy automatically on every push. The access token is encrypted and never sent to your browser."
            footer={
              connection.data?.connected
                ? `Connected ${timeAgo(connection.data.connectedAt)}`
                : connection.data && !connection.data.oauthConfigured
                  ? 'Set GITHUB_CLIENT_ID and GITHUB_CLIENT_SECRET in .env to enable this.'
                  : 'Public repositories can be imported without a connection.'
            }
            action={
              connection.data?.connected ? (
                <Button size="sm" variant="danger" icon={Unplug} onClick={() => setDisconnectOpen(true)}>
                  Disconnect
                </Button>
              ) : connection.data?.oauthConfigured ? (
                <Button size="sm" variant="primary" busy={busy} onClick={connect}>
                  <GithubIcon size={14} />
                  Connect GitHub
                </Button>
              ) : undefined
            }
          >
            {connection.loading && <Skeleton className="h-14" />}
            {connection.data && (
              <div className="flex items-center justify-between gap-3 rounded-md border border-border px-4 py-3">
                <span className="inline-flex min-w-0 items-center gap-3">
                  <GithubIcon size={20} />
                  <span className="min-w-0">
                    <span className="block text-sm font-medium">GitHub</span>
                    <span className="block truncate text-[13px] text-muted">
                      {connection.data.connected ? connection.data.login : 'Not connected'}
                    </span>
                  </span>
                </span>
                {connection.data.connected && <Badge tone="green">{justConnected ? 'Just connected' : 'Connected'}</Badge>}
              </div>
            )}
          </Section>
        </div>
      </div>

      <Modal
        open={disconnectOpen}
        title="Disconnect GitHub"
        tone="danger"
        confirmLabel="Disconnect"
        busy={busy}
        onClose={() => setDisconnectOpen(false)}
        onConfirm={disconnect}
      >
        Automatic deployments stop, their webhooks are removed from GitHub, and private repositories can no longer be built until you
        reconnect.
      </Modal>
    </div>
  )
}
