import { createContext, useCallback, useContext, useMemo, useState } from 'react'
import type { ReactNode } from 'react'
import { CircleCheck, CircleX } from 'lucide-react'

type Kind = 'success' | 'error'
type Notify = (message: string, kind?: Kind) => void

interface Toast {
  id: number
  message: string
  kind: Kind
}

const ToastContext = createContext<Notify>(() => {})

let nextId = 1

/** Small confirmations ("Copied", "Deployment promoted") in the bottom-right corner. */
export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([])

  const notify = useCallback<Notify>((message, kind = 'success') => {
    const id = nextId++
    setToasts((current) => [...current.slice(-2), { id, message, kind }])
    setTimeout(() => setToasts((current) => current.filter((toast) => toast.id !== id)), 3200)
  }, [])

  const value = useMemo(() => notify, [notify])

  return (
    <ToastContext.Provider value={value}>
      {children}
      <div className="pointer-events-none fixed bottom-4 right-4 z-50 flex w-[min(22rem,calc(100vw-2rem))] flex-col gap-2" aria-live="polite">
        {toasts.map((toast) => (
          <div
            key={toast.id}
            className="mv-toast pointer-events-auto flex items-center gap-2.5 rounded-lg border border-border bg-raised px-4 py-3 text-sm shadow-menu"
          >
            {toast.kind === 'success' ? (
              <CircleCheck size={16} className="shrink-0 text-success" />
            ) : (
              <CircleX size={16} className="shrink-0 text-danger" />
            )}
            {toast.message}
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  )
}

export function useToast(): Notify {
  return useContext(ToastContext)
}
