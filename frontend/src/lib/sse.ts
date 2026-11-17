import { tokenStore } from './api'
import type { DeploymentStatus, LogLine } from './api'

// The browser's built-in EventSource cannot send an Authorization header, so the stream is
// read with fetch() and the Server-Sent Events format is parsed by hand:
//
//   id: 12
//   event: log
//   data: {"seq":12,...}
//   <blank line ends the event>

interface Handlers {
  onLog: (line: LogLine) => void
  onStatus: (status: DeploymentStatus) => void
  /** Called when the server closes the stream or the connection drops. */
  onClose: (reason: 'ended' | 'error') => void
}

/** Opens the live log stream. Returns a function that stops it. */
export function streamDeploymentLogs(deploymentId: string, lastSeq: number, handlers: Handlers): () => void {
  const controller = new AbortController()

  void (async () => {
    try {
      const headers: Record<string, string> = { Accept: 'text/event-stream' }
      const token = tokenStore.get()
      if (token) headers.Authorization = `Bearer ${token}`
      // Tells the server which lines we already have, so a reconnect resumes instead of repeating.
      if (lastSeq > 0) headers['Last-Event-ID'] = String(lastSeq)

      const response = await fetch(`/api/deployments/${deploymentId}/logs/stream`, {
        headers,
        signal: controller.signal,
      })
      if (!response.ok || !response.body) {
        handlers.onClose('error')
        return
      }

      const reader = response.body.getReader()
      const decoder = new TextDecoder()
      let buffer = ''
      for (;;) {
        const { done, value } = await reader.read()
        if (done) break
        buffer += decoder.decode(value, { stream: true })
        let boundary = buffer.indexOf('\n\n')
        while (boundary >= 0) {
          dispatch(buffer.slice(0, boundary), handlers)
          buffer = buffer.slice(boundary + 2)
          boundary = buffer.indexOf('\n\n')
        }
      }
      handlers.onClose('ended')
    } catch {
      if (!controller.signal.aborted) handlers.onClose('error')
    }
  })()

  return () => controller.abort()
}

function dispatch(block: string, handlers: Handlers) {
  let event = 'message'
  const data: string[] = []
  for (const line of block.split('\n')) {
    if (line.startsWith('event:')) event = line.slice(6).trim()
    else if (line.startsWith('data:')) data.push(line.slice(5).replace(/^ /, ''))
  }
  const payload = data.join('\n')
  if (!payload) return
  if (event === 'log') {
    try {
      handlers.onLog(JSON.parse(payload) as LogLine)
    } catch {
      // A malformed event is skipped rather than breaking the stream.
    }
  } else if (event === 'status') {
    handlers.onStatus(payload as DeploymentStatus)
  }
}
