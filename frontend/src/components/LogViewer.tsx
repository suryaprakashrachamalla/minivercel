import { useEffect, useMemo, useRef, useState } from 'react'
import { ArrowDown, CircleX, Clock, Search, TriangleAlert } from 'lucide-react'
import type { DeploymentStatus, LogLine } from '../lib/api'
import { isTerminal } from '../lib/api'
import { clock } from '../lib/format'
import { streamDeploymentLogs } from '../lib/sse'
import { CopyButton, Spinner } from './ui'

interface Props {
  deploymentId: string
  /** Reports every status change the stream delivers, so the page header updates without polling. */
  onStatus: (status: DeploymentStatus) => void
}

type Level = 'error' | 'warning' | 'info'
type Filter = 'all' | 'error' | 'warning'

function levelOf(line: LogLine): Level {
  if (line.stream === 'SYSTEM') return line.message.startsWith('Error') ? 'error' : 'info'
  if (/\b(error|ERR!|failed|fatal)\b/i.test(line.message)) return 'error'
  if (/\b(warn(ing)?|deprecated)\b/i.test(line.message)) return 'warning'
  return 'info'
}

/**
 * Live build output. Lines arrive over Server-Sent Events from the real build; if the
 * connection drops mid-build it reconnects and resumes after the last line it has.
 */
export function LogViewer({ deploymentId, onStatus }: Props) {
  const [lines, setLines] = useState<LogLine[]>([])
  const [connection, setConnection] = useState<'connecting' | 'live' | 'reconnecting' | 'closed'>('connecting')
  const [follow, setFollow] = useState(true)
  const [query, setQuery] = useState('')
  const [filter, setFilter] = useState<Filter>('all')
  const [timestamps, setTimestamps] = useState(true)
  const box = useRef<HTMLDivElement>(null)
  const onStatusRef = useRef(onStatus)
  useEffect(() => {
    onStatusRef.current = onStatus
  }, [onStatus])

  // The parent keys this component by deployment id, so each deployment starts with fresh state.
  useEffect(() => {
    let lastSeq = 0
    let finished = false
    let stop: () => void = () => {}
    let retry: ReturnType<typeof setTimeout> | undefined
    let disposed = false

    const connect = () => {
      stop = streamDeploymentLogs(deploymentId, lastSeq, {
        onLog: (line) => {
          if (line.seq <= lastSeq) return
          lastSeq = line.seq
          setConnection('live')
          setLines((current) => [...current, line])
        },
        onStatus: (status) => {
          setConnection('live')
          if (isTerminal(status)) finished = true
          onStatusRef.current(status)
        },
        onClose: () => {
          if (disposed) return
          if (finished) {
            setConnection('closed')
            return
          }
          setConnection('reconnecting')
          retry = setTimeout(connect, 2000)
        },
      })
    }
    connect()

    return () => {
      disposed = true
      clearTimeout(retry)
      stop()
    }
  }, [deploymentId])

  const levels = useMemo(() => lines.map(levelOf), [lines])
  const errors = levels.filter((level) => level === 'error').length
  const warnings = levels.filter((level) => level === 'warning').length

  const visible = useMemo(() => {
    const needle = query.trim().toLowerCase()
    return lines.filter(
      (line, index) =>
        (filter === 'all' || levels[index] === filter) && (!needle || line.message.toLowerCase().includes(needle)),
    )
  }, [lines, levels, query, filter])

  useEffect(() => {
    if (follow && box.current) box.current.scrollTop = box.current.scrollHeight
  }, [visible, follow])

  const chip = (value: Filter, label: string, count: number, Icon?: typeof CircleX, tone = '') => (
    <button
      type="button"
      onClick={() => setFilter(filter === value ? 'all' : value)}
      aria-pressed={filter === value}
      className={`inline-flex h-7 items-center gap-1.5 rounded-md border px-2 text-xs transition-colors ${
        filter === value ? 'border-border-strong bg-hover text-fg' : 'border-transparent text-muted hover:bg-hover'
      }`}
    >
      {Icon && <Icon size={13} className={count > 0 ? tone : ''} />}
      {count} {label}
    </button>
  )

  return (
    <div className="overflow-hidden rounded-lg border border-border bg-raised shadow-card">
      <div className="flex flex-wrap items-center gap-2 border-b border-border px-3 py-2">
        <label className="flex h-8 min-w-48 flex-1 items-center gap-2 rounded-md border border-border bg-bg px-2.5 focus-within:border-border-strong">
          <Search size={14} className="text-subtle" />
          <input
            value={query}
            onChange={(event) => setQuery(event.target.value)}
            placeholder="Find in logs"
            aria-label="Find in logs"
            className="w-full bg-transparent text-sm outline-none placeholder:text-subtle focus-visible:shadow-none"
          />
        </label>
        <div className="flex items-center gap-1">
          {chip('error', errors === 1 ? 'error' : 'errors', errors, CircleX, 'text-danger')}
          {chip('warning', warnings === 1 ? 'warning' : 'warnings', warnings, TriangleAlert, 'text-warning')}
          <button
            type="button"
            onClick={() => setTimestamps((value) => !value)}
            aria-pressed={timestamps}
            title="Show timestamps"
            aria-label="Show timestamps"
            className={`grid h-7 w-7 place-items-center rounded-md ${timestamps ? 'bg-hover text-fg' : 'text-muted hover:bg-hover'}`}
          >
            <Clock size={14} />
          </button>
          <CopyButton value={lines.map((line) => line.message).join('\n')} label="Copy logs" />
        </div>
      </div>

      <div className="relative">
        <div
          ref={box}
          role="log"
          aria-live="off"
          className="h-[30rem] overflow-auto bg-log py-2 font-mono text-[12.5px] leading-6"
          onScroll={(event) => {
            const el = event.currentTarget
            setFollow(el.scrollHeight - el.scrollTop - el.clientHeight < 24)
          }}
        >
          {lines.length === 0 && (
            <div className="flex items-center gap-2 px-4 py-2 text-muted">
              <Spinner size={14} /> Waiting for build output…
            </div>
          )}
          {visible.map((line) => {
            const level = levelOf(line)
            return (
              <div
                key={line.seq}
                className={`flex gap-4 px-4 hover:bg-hover ${
                  level === 'error' ? 'bg-danger/5 text-danger' : level === 'warning' ? 'bg-warning/5 text-warning' : ''
                }`}
              >
                {timestamps && <span className="shrink-0 select-none text-subtle tabular-nums">{clock(line.at)}</span>}
                <span
                  className={`min-w-0 whitespace-pre-wrap break-all ${
                    line.stream === 'SYSTEM' && level === 'info' ? 'font-medium text-fg' : level === 'info' ? 'text-muted' : ''
                  } ${line.message.startsWith('Deployment ready') ? 'text-success' : ''}`}
                >
                  {line.message || ' '}
                </span>
              </div>
            )
          })}
          {lines.length > 0 && visible.length === 0 && <p className="px-4 py-2 text-muted">No lines match.</p>}
        </div>
        {!follow && (
          <button
            type="button"
            onClick={() => setFollow(true)}
            className="absolute bottom-3 right-4 inline-flex h-8 items-center gap-1.5 rounded-full border border-border bg-raised px-3 text-xs font-medium shadow-menu hover:bg-hover"
          >
            <ArrowDown size={13} /> Jump to latest
          </button>
        )}
      </div>

      <div className="flex items-center justify-between border-t border-border px-4 py-2 text-xs text-muted">
        <span className="inline-flex items-center gap-2">
          <span
            className={`h-1.5 w-1.5 rounded-full ${
              connection === 'live' ? 'mv-pulse bg-success' : connection === 'closed' ? 'bg-subtle' : 'bg-warning'
            }`}
            aria-hidden
          />
          {{ connecting: 'Connecting…', live: 'Streaming', reconnecting: 'Reconnecting…', closed: 'Build finished' }[connection]}
        </span>
        <span className="tabular-nums">{lines.length} lines</span>
      </div>
    </div>
  )
}
