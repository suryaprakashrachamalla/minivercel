import { useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { Link, Navigate, useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { Lock, Mail, User } from 'lucide-react'
import { Button, ErrorNote, GithubIcon, Input, Logo, buttonClass } from '../components/ui'
import { useAuth } from '../context/AuthContext'
import { ApiError, api } from '../lib/api'

const oauthErrors: Record<string, string> = {
  github_state: 'The GitHub sign-in expired or was already used. Please try again.',
  github_failed: 'GitHub sign-in failed. Please try again.',
}

function AuthShell({ title, children, footer }: { title: string; children: ReactNode; footer: ReactNode }) {
  return (
    <div className="mv-grid-bg flex min-h-screen flex-col bg-bg">
      <header className="flex h-16 items-center px-6">
        <Link to="/" aria-label="MiniVercel home">
          <Logo />
        </Link>
      </header>
      <main className="flex flex-1 items-center justify-center px-4 pb-16">
        <div className="w-full max-w-[22rem]">
          <h1 className="mb-8 text-center text-[32px] font-semibold leading-tight tracking-tight">{title}</h1>
          {children}
        </div>
      </main>
      <footer className="border-t border-border bg-bg py-6 text-center text-sm text-muted">{footer}</footer>
    </div>
  )
}

function GithubButton({ label }: { label: string }) {
  // A real navigation, not fetch: the server answers with a redirect to GitHub.
  return (
    <a href="/api/auth/github" className={buttonClass('primary', 'lg', 'h-12 w-full text-[15px]')}>
      <GithubIcon size={18} />
      {label}
    </a>
  )
}

function Divider() {
  return (
    <div className="my-6 flex items-center gap-3 text-xs uppercase tracking-wider text-subtle">
      <span className="h-px flex-1 bg-border" />
      or
      <span className="h-px flex-1 bg-border" />
    </div>
  )
}

export function Login() {
  const { user, signIn } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [params] = useSearchParams()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(oauthErrors[params.get('error') ?? ''] ?? null)
  const [busy, setBusy] = useState(false)

  if (user) return <Navigate to="/" replace />

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      signIn(await api.login(email, password))
      navigate((location.state as { from?: string } | null)?.from ?? '/', { replace: true })
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Sign-in failed')
    } finally {
      setBusy(false)
    }
  }

  return (
    <AuthShell
      title="Log in to MiniVercel"
      footer={
        <>
          Don&apos;t have an account?{' '}
          <Link to="/register" className="font-medium text-info hover:underline">
            Sign Up
          </Link>
        </>
      }
    >
      <GithubButton label="Continue with GitHub" />
      <Divider />
      <form onSubmit={submit} className="space-y-3">
        <Input icon={Mail} type="email" placeholder="Email Address" aria-label="Email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
        <Input
          icon={Lock}
          type="password"
          placeholder="Password"
          aria-label="Password"
          autoComplete="current-password"
          required
          value={password}
          onChange={(e) => setPassword(e.target.value)}
        />
        <ErrorNote message={error} />
        <Button type="submit" variant="secondary" size="lg" busy={busy} className="h-12 w-full text-[15px]">
          Continue with Email
        </Button>
      </form>
    </AuthShell>
  )
}

export function Register() {
  const { user, signIn } = useAuth()
  const navigate = useNavigate()
  const [displayName, setDisplayName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState(false)

  if (user) return <Navigate to="/" replace />

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    setBusy(true)
    setError(null)
    setFieldErrors({})
    try {
      signIn(await api.register(email, password, displayName))
      navigate('/', { replace: true })
    } catch (cause) {
      if (cause instanceof ApiError) setFieldErrors(cause.fieldErrors)
      setError(cause instanceof Error ? cause.message : 'Registration failed')
    } finally {
      setBusy(false)
    }
  }

  return (
    <AuthShell
      title="Create your MiniVercel account"
      footer={
        <>
          Already have an account?{' '}
          <Link to="/login" className="font-medium text-info hover:underline">
            Log In
          </Link>
        </>
      }
    >
      <GithubButton label="Continue with GitHub" />
      <Divider />
      <form onSubmit={submit} className="space-y-3">
        <Input
          icon={User}
          placeholder="Your Name"
          aria-label="Name"
          autoComplete="name"
          required
          maxLength={100}
          value={displayName}
          onChange={(e) => setDisplayName(e.target.value)}
          error={fieldErrors.displayName}
        />
        <Input
          icon={Mail}
          type="email"
          placeholder="Email Address"
          aria-label="Email"
          autoComplete="email"
          required
          value={email}
          onChange={(e) => setEmail(e.target.value)}
          error={fieldErrors.email}
        />
        <Input
          icon={Lock}
          type="password"
          placeholder="Password (at least 8 characters)"
          aria-label="Password"
          autoComplete="new-password"
          required
          minLength={8}
          maxLength={72}
          value={password}
          onChange={(e) => setPassword(e.target.value)}
          error={fieldErrors.password}
        />
        <ErrorNote message={error} />
        <Button type="submit" variant="secondary" size="lg" busy={busy} className="h-12 w-full text-[15px]">
          Sign Up with Email
        </Button>
      </form>
    </AuthShell>
  )
}
