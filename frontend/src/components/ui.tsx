import type { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode } from 'react'
import type { DeploymentStatus } from '../lib/api'

type Variant = 'primary' | 'secondary' | 'danger' | 'ghost'

const variants: Record<Variant, string> = {
  primary: 'bg-fg text-bg border-fg hover:opacity-85',
  secondary: 'bg-bg text-fg border-border hover:bg-hover',
  danger: 'bg-bg text-danger border-border hover:bg-hover',
  ghost: 'bg-transparent text-muted border-transparent hover:text-fg hover:bg-hover',
}

export function Button({
  variant = 'secondary',
  busy = false,
  className = '',
  children,
  disabled,
  ...rest
}: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: Variant; busy?: boolean }) {
  return (
    <button
      {...rest}
      disabled={disabled || busy}
      className={`inline-flex h-9 items-center justify-center gap-2 rounded-md border px-3 text-sm font-medium transition-colors disabled:cursor-not-allowed disabled:opacity-50 ${variants[variant]} ${className}`}
    >
      {busy ? 'Working…' : children}
    </button>
  )
}

export function Input({
  label,
  hint,
  error,
  className = '',
  ...rest
}: InputHTMLAttributes<HTMLInputElement> & { label?: string; hint?: string; error?: string }) {
  return (
    <label className="block">
      {label && <span className="mb-1.5 block text-sm text-muted">{label}</span>}
      <input
        {...rest}
        className={`h-9 w-full rounded-md border bg-bg px-3 text-sm text-fg outline-none placeholder:text-muted focus:border-fg ${error ? 'border-danger' : 'border-border'} ${className}`}
      />
      {error ? (
        <span className="mt-1 block text-xs text-danger">{error}</span>
      ) : (
        hint && <span className="mt-1 block text-xs text-muted">{hint}</span>
      )}
    </label>
  )
}

export function Card({ children, className = '' }: { children: ReactNode; className?: string }) {
  return <div className={`rounded-lg border border-border bg-bg ${className}`}>{children}</div>
}

export function PageHeader({ title, subtitle, actions }: { title: string; subtitle?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-start justify-between gap-4">
      <div className="min-w-0">
        <h1 className="truncate text-2xl font-semibold tracking-tight">{title}</h1>
        {subtitle && <div className="mt-1 text-sm text-muted">{subtitle}</div>}
      </div>
      {actions && <div className="flex shrink-0 items-center gap-2">{actions}</div>}
    </div>
  )
}

export function ErrorNote({ message }: { message: string | null }) {
  if (!message) return null
  return (
    <div role="alert" className="rounded-md border border-danger/40 bg-danger/10 px-3 py-2 text-sm text-danger">
      {message}
    </div>
  )
}

export function Empty({ title, children }: { title: string; children?: ReactNode }) {
  return (
    <div className="rounded-lg border border-dashed border-border px-6 py-12 text-center">
      <p className="font-medium">{title}</p>
      {children && <div className="mt-2 text-sm text-muted">{children}</div>}
    </div>
  )
}

export function Loading() {
  return <p className="py-10 text-center text-sm text-muted">Loading…</p>
}

const statusStyle: Record<DeploymentStatus, { dot: string; label: string; live: boolean }> = {
  QUEUED: { dot: 'bg-muted', label: 'Queued', live: true },
  CLONING: { dot: 'bg-warning', label: 'Cloning', live: true },
  INSTALLING: { dot: 'bg-warning', label: 'Installing', live: true },
  BUILDING: { dot: 'bg-warning', label: 'Building', live: true },
  UPLOADING: { dot: 'bg-warning', label: 'Uploading', live: true },
  READY: { dot: 'bg-success', label: 'Ready', live: false },
  FAILED: { dot: 'bg-danger', label: 'Failed', live: false },
  CANCELLED: { dot: 'bg-muted', label: 'Cancelled', live: false },
}

export function StatusBadge({ status }: { status: DeploymentStatus }) {
  const style = statusStyle[status]
  return (
    <span className="inline-flex items-center gap-2 text-sm">
      <span className={`h-2 w-2 rounded-full ${style.dot} ${style.live ? 'mv-pulse' : ''}`} aria-hidden />
      {style.label}
    </span>
  )
}

export function Tag({ children }: { children: ReactNode }) {
  return (
    <span className="rounded-full border border-border px-2 py-0.5 text-xs text-muted">{children}</span>
  )
}
