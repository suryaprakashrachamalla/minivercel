import { useCallback, useEffect, useRef, useState } from 'react'

interface Loaded<T> {
  data: T | null
  error: string | null
  loading: boolean
  reload: () => void
}

/**
 * Loads data when the component mounts or `deps` change. With `pollMs`, keeps refreshing in
 * the background (used so lists pick up status changes of running deployments).
 */
export function useLoad<T>(loader: () => Promise<T>, deps: unknown[], pollMs?: number): Loaded<T> {
  const [data, setData] = useState<T | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  const loaderRef = useRef(loader)
  loaderRef.current = loader

  const run = useCallback((silent: boolean) => {
    let cancelled = false
    if (!silent) setLoading(true)
    loaderRef
      .current()
      .then((result) => {
        if (cancelled) return
        setData(result)
        setError(null)
      })
      .catch((cause: unknown) => {
        if (!cancelled && !silent) setError(cause instanceof Error ? cause.message : 'Something went wrong')
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
  }, [])

  useEffect(() => {
    const cancel = run(false)
    if (!pollMs) return cancel
    const timer = setInterval(() => run(true), pollMs)
    return () => {
      cancel()
      clearInterval(timer)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, pollMs, run])

  return { data, error, loading, reload: () => run(true) }
}
