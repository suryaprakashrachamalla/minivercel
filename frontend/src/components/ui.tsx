import { useEffect, useRef, useState } from 'react'
import type { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode, SelectHTMLAttributes } from 'react'
import { Link } from 'react-router-dom'
import { Check, ChevronDown, Copy, LoaderCircle } from 'lucide-react'
import type { LucideIcon } from 'lucide-react'
import type { DeploymentStatus } from '../lib/api'
import { gradientFor } from '../lib/format'
import { useToast } from './toast'

/* ------------------------------------------------------------------ Buttons */

type Variant = 'primary' | 'secondary' | 'tertiary' | 'danger' | 'danger-solid'
type Size = 'sm' | 'md' | 'lg'

const variants: Record<Variant, string> = {
  primary: 'bg-fg text-bg border-fg hover:bg-fg/85',
  secondary: 'bg-raised text-fg border-border hover:bg-hover shadow-card',
  tertiary: 'bg-transparent text-fg border-transparent hover:bg-hover',
  danger: 'bg-raised text-danger border-border hover:bg-danger/10 hover:border-danger/40',
  'danger-solid': 'bg-danger text-white border-danger hover:bg-danger/85',
}

const sizes: Record<Size, string> = {
  sm: 'h-8 px-2.5 text-[13px] gap-1.5',
  md: 'h-9 px-3 text-sm gap-2',
  lg: 'h-10 px-4 text-sm gap-2',
}

export function buttonClass(variant: Variant = 'secondary', size: Size = 'md', extra = '') {
  return `inline-flex shrink-0 select-none items-center justify-center rounded-md border font-medium whitespace-nowrap transition-colors disabled:pointer-events-none disabled:opacity-50 ${variants[variant]} ${sizes[size]} ${extra}`
}

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: Variant
  size?: Size
  busy?: boolean
  icon?: LucideIcon
}

export function Button({ variant = 'secondary', size = 'md', busy = false, icon: Icon, className = '', children, disabled, ...rest }: ButtonProps) {
  return (
    <button {...rest} disabled={disabled || busy} aria-busy={busy || undefined} className={buttonClass(variant, size, className)}>
      {busy ? <Spinner /> : Icon && <Icon size={size === 'sm' ? 14 : 16} strokeWidth={2} />}
      {children}
    </button>
  )
}

/** A router link that looks like a button. */
export function ButtonLink({
  to,
  variant = 'secondary',
  size = 'md',
  icon: Icon,
  children,
  className = '',
}: {
  to: string
  variant?: Variant
  size?: Size
  icon?: LucideIcon
  children: ReactNode
  className?: string
}) {
  return (
    <Link to={to} className={buttonClass(variant, size, className)}>
      {Icon && <Icon size={size === 'sm' ? 14 : 16} />}
      {children}
    </Link>
  )
}

/** An external link (deployed site, GitHub) that looks like a button. */
export function ButtonAnchor({
  href,
  variant = 'secondary',
  size = 'md',
  icon: Icon,
  children,
  className = '',
}: {
  href: string
  variant?: Variant
  size?: Size
  icon?: LucideIcon
  children: ReactNode
  className?: string
}) {
  return (
    <a href={href} target="_blank" rel="noreferrer" className={buttonClass(variant, size, className)}>
      {Icon && <Icon size={size === 'sm' ? 14 : 16} />}
      {children}
    </a>
  )
}

export function Spinner({ size = 16, className = '' }: { size?: number; className?: string }) {
  return <LoaderCircle size={size} className={`animate-spin ${className}`} aria-label="Loading" />
}

/* ------------------------------------------------------------------- Inputs */

interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  label?: string
  hint?: ReactNode
  error?: string
  icon?: LucideIcon
  suffix?: ReactNode
}

export function Input({ label, hint, error, icon: Icon, suffix, className = '', ...rest }: InputProps) {
  return (
    <label className="block min-w-0">
      {label && <span className="mb-1.5 block text-[13px] font-medium text-muted">{label}</span>}
      <span
        className={`flex h-9 items-center gap-2 rounded-md border bg-raised px-3 transition-shadow focus-within:border-border-strong focus-within:shadow-[0_0_0_3px_var(--ring)] ${
          error ? 'border-danger' : 'border-border'
        }`}
      >
        {Icon && <Icon size={16} className="shrink-0 text-subtle" />}
        <input
          {...rest}
          className={`h-full w-full min-w-0 bg-transparent text-sm text-fg outline-none placeholder:text-subtle focus-visible:shadow-none ${className}`}
        />
        {suffix}
      </span>
      {error ? (
        <span className="mt-1.5 block text-xs text-danger">{error}</span>
      ) : (
        hint && <span className="mt-1.5 block text-xs text-muted">{hint}</span>
      )}
    </label>
  )
}

export function Select({ label, children, className = '', ...rest }: SelectHTMLAttributes<HTMLSelectElement> & { label?: string }) {
  return (
    <label className="block min-w-0">
      {label && <span className="mb-1.5 block text-[13px] font-medium text-muted">{label}</span>}
      <span className="relative block">
        <select
          {...rest}
          className={`h-9 w-full appearance-none rounded-md border border-border bg-raised pl-3 pr-9 text-sm text-fg outline-none focus:border-border-strong focus:shadow-[0_0_0_3px_var(--ring)] ${className}`}
        >
          {children}
        </select>
        <ChevronDown size={16} className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-subtle" />
      </span>
    </label>
  )
}

/* ----------------------------------------------------------- Surfaces, text */

export function Card({ children, className = '' }: { children: ReactNode; className?: string }) {
  return <div className={`rounded-lg border border-border bg-raised shadow-card ${className}`}>{children}</div>
}

/**
 * Settings-style section: title, description and content, with a footer bar holding a hint
 * on the left and the action on the right.
 */
export function Section({
  title,
  description,
  children,
  footer,
  action,
  tone = 'default',
}: {
  title: string
  description?: ReactNode
  children?: ReactNode
  footer?: ReactNode
  action?: ReactNode
  tone?: 'default' | 'danger'
}) {
  const danger = tone === 'danger'
  return (
    <section className={`overflow-hidden rounded-lg border bg-raised shadow-card ${danger ? 'border-danger/40' : 'border-border'}`}>
      <div className="space-y-3 p-6">
        <h2 className="text-xl font-semibold tracking-tight">{title}</h2>
        {description && <div className="text-sm text-muted">{description}</div>}
        {children && <div className="pt-1">{children}</div>}
      </div>
      {(footer || action) && (
        <div
          className={`flex min-h-14 flex-wrap items-center justify-between gap-3 border-t px-6 py-3 text-sm text-muted ${
            danger ? 'border-danger/40 bg-danger/5' : 'border-border bg-surface'
          }`}
        >
          <div className="min-w-0">{footer}</div>
          {action}
        </div>
      )}
    </section>
  )
}

export function PageHeader({ title, subtitle, actions }: { title: ReactNode; subtitle?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="mb-8 flex flex-wrap items-center justify-between gap-4">
      <div className="min-w-0">
        <h1 className="truncate text-[28px] font-semibold leading-tight tracking-tight">{title}</h1>
        {subtitle && <div className="mt-1 text-sm text-muted">{subtitle}</div>}
      </div>
      {actions && <div className="flex shrink-0 flex-wrap items-center gap-2">{actions}</div>}
    </div>
  )
}

export function ErrorNote({ message }: { message: string | null }) {
  if (!message) return null
  return (
    <div role="alert" className="rounded-md border border-danger/30 bg-danger/10 px-3 py-2 text-sm text-danger">
      {message}
    </div>
  )
}

export function Empty({ icon: Icon, title, children, action }: { icon?: LucideIcon; title: string; children?: ReactNode; action?: ReactNode }) {
  return (
    <div className="flex flex-col items-center rounded-lg border border-dashed border-border-strong px-6 py-14 text-center">
      {Icon && (
        <div className="mb-4 grid h-12 w-12 place-items-center rounded-full border border-border bg-raised shadow-card">
          <Icon size={20} className="text-muted" />
        </div>
      )}
      <p className="font-medium">{title}</p>
      {children && <div className="mt-1.5 max-w-sm text-sm text-muted">{children}</div>}
      {action && <div className="mt-5">{action}</div>}
    </div>
  )
}

export function Skeleton({ className = '' }: { className?: string }) {
  return <div className={`mv-skeleton rounded-md ${className}`} aria-hidden />
}

/** Placeholder rows while a list loads. */
export function SkeletonList({ rows = 4 }: { rows?: number }) {
  return (
    <div className="divide-y divide-border rounded-lg border border-border bg-raised shadow-card" aria-busy>
      {Array.from({ length: rows }, (_, i) => (
        <div key={i} className="flex items-center gap-4 px-4 py-4">
          <Skeleton className="h-8 w-8 rounded-full" />
          <div className="flex-1 space-y-2">
            <Skeleton className="h-3.5 w-1/3" />
            <Skeleton className="h-3 w-1/2" />
          </div>
          <Skeleton className="h-3 w-16" />
        </div>
      ))}
    </div>
  )
}

export function Loading() {
  return (
    <div className="flex justify-center py-16 text-muted">
      <Spinner size={20} />
    </div>
  )
}

/* ------------------------------------------------------------ Badges, status */

type Tone = 'gray' | 'green' | 'amber' | 'red' | 'blue'

const tones: Record<Tone, string> = {
  gray: 'bg-hover text-muted border-border',
  green: 'bg-success/10 text-success border-success/25',
  amber: 'bg-warning/10 text-warning border-warning/25',
  red: 'bg-danger/10 text-danger border-danger/25',
  blue: 'bg-info/10 text-info border-info/25',
}

export function Badge({ tone = 'gray', children, className = '' }: { tone?: Tone; children: ReactNode; className?: string }) {
  return (
    <span className={`inline-flex h-5 items-center gap-1 rounded-full border px-2 text-[11px] font-medium whitespace-nowrap ${tones[tone]} ${className}`}>
      {children}
    </span>
  )
}

const statusStyle: Record<DeploymentStatus, { dot: string; label: string; live: boolean }> = {
  QUEUED: { dot: 'bg-subtle', label: 'Queued', live: true },
  CLONING: { dot: 'bg-warning', label: 'Building', live: true },
  INSTALLING: { dot: 'bg-warning', label: 'Building', live: true },
  BUILDING: { dot: 'bg-warning', label: 'Building', live: true },
  UPLOADING: { dot: 'bg-warning', label: 'Deploying', live: true },
  READY: { dot: 'bg-success', label: 'Ready', live: false },
  FAILED: { dot: 'bg-danger', label: 'Error', live: false },
  CANCELLED: { dot: 'bg-subtle', label: 'Canceled', live: false },
}

export function StatusDot({ status, className = '' }: { status: DeploymentStatus; className?: string }) {
  const style = statusStyle[status]
  return (
    <span className={`relative inline-flex h-2.5 w-2.5 shrink-0 ${className}`} aria-hidden>
      {style.live && <span className={`absolute inset-0 animate-ping rounded-full opacity-60 ${style.dot}`} />}
      <span className={`relative h-2.5 w-2.5 rounded-full ${style.dot}`} />
    </span>
  )
}

export function StatusBadge({ status, detail }: { status: DeploymentStatus; detail?: ReactNode }) {
  return (
    <span className="inline-flex items-center gap-2 text-sm">
      <StatusDot status={status} />
      <span className="font-medium">{statusStyle[status].label}</span>
      {detail && <span className="text-muted">{detail}</span>}
    </span>
  )
}

export const statusLabel = (status: DeploymentStatus) => statusStyle[status].label

/* ------------------------------------------------------------ Misc widgets */

export function Avatar({ name, size = 28, className = '' }: { name: string; size?: number; className?: string }) {
  return (
    <span
      className={`inline-grid shrink-0 place-items-center rounded-full font-semibold text-white ring-1 ring-border ${className}`}
      style={{ width: size, height: size, background: gradientFor(name), fontSize: Math.max(10, size * 0.4) }}
      aria-hidden
    >
      {name.trim().charAt(0).toUpperCase()}
    </span>
  )
}

/** Square project icon: first letter on a soft tile, like a site favicon placeholder. */
export function ProjectIcon({ name, size = 32 }: { name: string; size?: number }) {
  return (
    <span
      className="inline-grid shrink-0 place-items-center rounded-full border border-border bg-surface font-semibold text-fg"
      style={{ width: size, height: size, fontSize: size * 0.42 }}
      aria-hidden
    >
      {name.trim().charAt(0).toUpperCase()}
    </span>
  )
}

export function CopyButton({ value, label = 'Copy', className = '' }: { value: string; label?: string; className?: string }) {
  const [copied, setCopied] = useState(false)
  const toast = useToast()
  return (
    <button
      type="button"
      title={label}
      aria-label={label}
      onClick={async (event) => {
        event.preventDefault()
        event.stopPropagation()
        try {
          await navigator.clipboard.writeText(value)
          setCopied(true)
          toast('Copied to clipboard')
          setTimeout(() => setCopied(false), 1500)
        } catch {
          toast('Copy failed', 'error')
        }
      }}
      className={`inline-grid h-7 w-7 shrink-0 place-items-center rounded-md text-muted transition-colors hover:bg-hover hover:text-fg ${className}`}
    >
      {copied ? <Check size={14} className="text-success" /> : <Copy size={14} />}
    </button>
  )
}

export function Kbd({ children }: { children: ReactNode }) {
  return (
    <kbd className="inline-flex h-5 min-w-5 items-center justify-center rounded border border-border bg-surface px-1 font-sans text-[11px] text-muted">
      {children}
    </kbd>
  )
}

export function GithubIcon({ size = 16, className = '' }: { size?: number; className?: string }) {
  return (
    <svg width={size} height={size} viewBox="0 0 16 16" fill="currentColor" className={className} aria-hidden>
      <path d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27.68 0 1.36.09 2 .27 1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.013 8.013 0 0016 8c0-4.42-3.58-8-8-8z" />
    </svg>
  )
}

export function Logo({ withName = true }: { withName?: boolean }) {
  return (
    <span className="inline-flex items-center gap-2 font-semibold tracking-tight">
      <svg width="22" height="22" viewBox="0 0 24 24" aria-hidden>
        <rect x="2" y="2" width="20" height="20" rx="6" fill="currentColor" />
        <path d="M7.5 15.5 12 7.5l4.5 8" fill="none" stroke="var(--bg)" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" />
        <circle cx="12" cy="15.5" r="1.3" fill="var(--bg)" />
      </svg>
      {withName && <span className="text-[15px]">MiniVercel</span>}
    </span>
  )
}

/**
 * A live, scaled-down view of a deployed site. Scripts may run (single-page apps need them),
 * but the frame gets a unique origin, so it can never touch the dashboard.
 */
export function SitePreview({ url, className = '' }: { url: string | null; className?: string }) {
  const [visible, setVisible] = useState(false)
  const box = useRef<HTMLDivElement>(null)

  // Only load the frame once it scrolls into view; a grid of projects stays cheap.
  useEffect(() => {
    if (!box.current || !url) return
    const observer = new IntersectionObserver(([entry]) => {
      if (entry.isIntersecting) {
        setVisible(true)
        observer.disconnect()
      }
    })
    observer.observe(box.current)
    return () => observer.disconnect()
  }, [url])

  return (
    <div ref={box} className={`relative overflow-hidden bg-surface ${className}`}>
      {url && visible ? (
        <iframe
          src={url}
          title="Site preview"
          tabIndex={-1}
          sandbox="allow-scripts"
          loading="lazy"
          className="pointer-events-none absolute left-0 top-0 h-[400%] w-[400%] origin-top-left scale-25 border-0 bg-white"
        />
      ) : (
        <div className="mv-grid-bg absolute inset-0" />
      )}
    </div>
  )
}
