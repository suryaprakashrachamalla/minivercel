import { useEffect, useId, useRef, useState } from 'react'
import type { ReactNode } from 'react'
import { useNavigate } from 'react-router-dom'
import type { LucideIcon } from 'lucide-react'

export type MenuItem =
  | {
      label: string
      icon?: LucideIcon
      danger?: boolean
      disabled?: boolean
      /** Internal route, external URL (opens a new tab), or an action. */
      to?: string
      href?: string
      onSelect?: () => void
    }
  | 'separator'

/**
 * Dropdown menu. Closes on outside click, Escape, or after choosing; arrow keys move between
 * items. Clicks inside never bubble to a surrounding row link.
 */
export function Menu({
  trigger,
  items,
  align = 'right',
  header,
  label,
}: {
  trigger: (props: { open: boolean; toggle: () => void; id: string }) => ReactNode
  items: MenuItem[]
  align?: 'left' | 'right'
  header?: ReactNode
  label: string
}) {
  const [open, setOpen] = useState(false)
  const root = useRef<HTMLDivElement>(null)
  const list = useRef<HTMLDivElement>(null)
  const navigate = useNavigate()
  const id = useId()

  useEffect(() => {
    if (!open) return
    const onDown = (event: MouseEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false)
    }
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpen(false)
    }
    document.addEventListener('mousedown', onDown)
    document.addEventListener('keydown', onKey)
    list.current?.querySelector<HTMLElement>('[role=menuitem]:not([disabled])')?.focus()
    return () => {
      document.removeEventListener('mousedown', onDown)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])

  const choose = (item: Exclude<MenuItem, 'separator'>) => {
    setOpen(false)
    if (item.onSelect) item.onSelect()
    else if (item.to) navigate(item.to)
    else if (item.href) window.open(item.href, '_blank', 'noopener,noreferrer')
  }

  const moveFocus = (event: React.KeyboardEvent) => {
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return
    event.preventDefault()
    const entries = Array.from(list.current?.querySelectorAll<HTMLElement>('[role=menuitem]:not([disabled])') ?? [])
    const index = entries.indexOf(document.activeElement as HTMLElement)
    const next = event.key === 'ArrowDown' ? (index + 1) % entries.length : (index - 1 + entries.length) % entries.length
    entries[next]?.focus()
  }

  return (
    <div
      ref={root}
      className="relative"
      onClick={(event) => {
        event.preventDefault()
        event.stopPropagation()
      }}
    >
      {trigger({ open, toggle: () => setOpen((value) => !value), id })}
      {open && (
        <div
          ref={list}
          id={id}
          role="menu"
          aria-label={label}
          onKeyDown={moveFocus}
          className={`mv-pop absolute top-full z-40 mt-2 min-w-52 overflow-hidden rounded-xl border border-border bg-raised p-1.5 shadow-menu ${
            align === 'right' ? 'right-0 origin-top-right' : 'left-0 origin-top-left'
          }`}
        >
          {header && <div className="border-b border-border px-2.5 pb-2.5 pt-1.5 mb-1.5">{header}</div>}
          {items.map((item, index) =>
            item === 'separator' ? (
              <div key={`sep-${index}`} className="my-1.5 h-px bg-border" />
            ) : (
              <button
                key={item.label}
                type="button"
                role="menuitem"
                disabled={item.disabled}
                onClick={() => choose(item)}
                className={`flex h-9 w-full items-center gap-2.5 rounded-md px-2.5 text-left text-sm outline-none transition-colors hover:bg-hover focus:bg-hover focus-visible:shadow-none disabled:opacity-40 ${
                  item.danger ? 'text-danger' : 'text-fg'
                }`}
              >
                {item.icon && <item.icon size={15} className={item.danger ? '' : 'text-muted'} />}
                {item.label}
              </button>
            ),
          )}
        </div>
      )}
    </div>
  )
}
