import { useEffect, useRef, useState } from 'react'
import type { DeploymentStatus, LogLine } from '../lib/api'
import { isTerminal } from '../lib/api'
import { clock } from '../lib/format'
import { streamDeploymentLogs } from '../lib/sse'

interface Props {
  deploymentId: string
  /** Reports every status change the stream delivers, so the page header updates without polling. */
  onStatus: (status: DeploymentStatus) => void
}

/**
 * Live build output. Lines arrive over Server-Sent Events from the real build; if the
 * connection drops mid-build it reconnects and resumes after the last line it has.
 */
export function LogViewer({ deploymentId, onStatus }: Props) {
  const [lines, setLines] = useState<LogLine[]>([])
  const [connection, setConnection] = useState<'connecting' | 'live' | 'reconnecting' | 'closed'>('connecting')
  const [follow, setFollow] = useState(true)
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

  useEffect(() => {
    if (follow && box.current) box.current.scrollTop = box.current.scrollHeight
  }, [lines, follow])

  const label = { connecting: 'Connecting…', live: 'Live', reconnecting: 'Reconnecting…', closed: 'Complete' }[connection]

  return (
    <div className="overflow-hidden rounded-lg border border-border">
      <div className="flex items-center justify-between border-b border-border bg-bg px-4 py-2 text-xs text-muted">
        <span className="inline-flex items-center gap-2">
          <span
            className={`h-1.5 w-1.5 rounded-full ${connection === 'live' ? 'mv-pulse bg-success' : 'bg-muted'}`}
            aria-hidden
          />
          Build logs · {label} · {lines.length} lines
        </span>
        <label className="inline-flex cursor-pointer items-center gap-2">
          <input type="checkbox" checked={follow} onChange={(event) => setFollow(event.target.checked)} />
          Follow output
        </label>
      </div>
      <div
        ref={box}
        role="log"
        aria-live="off"
        className="h-[28rem] overflow-auto bg-log px-4 py-3 font-mono text-xs leading-5"
        onWheel={(event) => {
          if (event.deltaY < 0) setFollow(false)
        }}
      >
        {lines.length === 0 && <p className="text-muted">Waiting for output…</p>}
        {lines.map((line) => (
          <div key={line.seq} className="flex gap-3 whitespace-pre-wrap break-all">
            <span className="shrink-0 select-none text-muted">{clock(line.at)}</span>
            <span className={lineClass(line)}>{line.message || ' '}</span>
          </div>
        ))}
      </div>
    </div>
  )
}

function lineClass(line: LogLine): string {
  if (line.stream === 'SYSTEM') {
    if (line.message.startsWith('Error')) return 'font-semibold text-danger'
    if (line.message.startsWith('Deployment ready')) return 'font-semibold text-success'
    return 'font-semibold text-info'
  }
  return /\b(error|ERR!|failed)\b/i.test(line.message) ? 'text-danger' : 'text-fg'
}
