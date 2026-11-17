import { useEffect, useRef } from 'react'
import type { FormEvent, ReactNode } from 'react'
import { Button } from './ui'

/**
 * Centered dialog with a footer bar (Cancel + action). Escape or a click on the backdrop
 * closes it; focus moves into the dialog when it opens.
 */
export function Modal({
  open,
  title,
  children,
  confirmLabel,
  tone = 'default',
  busy = false,
  confirmDisabled = false,
  onConfirm,
  onClose,
}: {
  open: boolean
  title: string
  children: ReactNode
  confirmLabel: string
  tone?: 'default' | 'danger'
  busy?: boolean
  confirmDisabled?: boolean
  onConfirm: () => void
  onClose: () => void
}) {
  const panel = useRef<HTMLFormElement>(null)

  useEffect(() => {
    if (!open) return
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !busy) onClose()
    }
    document.addEventListener('keydown', onKey)
    const focusable = panel.current?.querySelector<HTMLElement>('input, select, textarea, button:not([disabled])')
    focusable?.focus()
    return () => document.removeEventListener('keydown', onKey)
  }, [open, busy, onClose])

  if (!open) return null

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (!confirmDisabled && !busy) onConfirm()
  }

  return (
    <div className="fixed inset-0 z-50 grid place-items-center bg-black/50 p-4 backdrop-blur-[2px]" onMouseDown={() => !busy && onClose()}>
      <form
        ref={panel}
        role="dialog"
        aria-modal="true"
        aria-label={title}
        onSubmit={submit}
        onMouseDown={(event) => event.stopPropagation()}
        className="mv-pop w-full max-w-md overflow-hidden rounded-xl border border-border bg-raised shadow-menu"
      >
        <div className="space-y-3 p-6">
          <h2 className="text-xl font-semibold tracking-tight">{title}</h2>
          <div className="text-sm text-muted">{children}</div>
        </div>
        <div className="flex justify-between gap-2 border-t border-border bg-surface px-6 py-3">
          <Button type="button" onClick={onClose} disabled={busy}>
            Cancel
          </Button>
          <Button type="submit" variant={tone === 'danger' ? 'danger-solid' : 'primary'} busy={busy} disabled={confirmDisabled}>
            {confirmLabel}
          </Button>
        </div>
      </form>
    </div>
  )
}
