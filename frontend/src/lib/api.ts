// Typed client for the MiniVercel REST API. Every screen gets its data through here.

const TOKEN_KEY = 'mv.token'

export const tokenStore = {
  get: (): string | null => localStorage.getItem(TOKEN_KEY),
  set: (token: string) => localStorage.setItem(TOKEN_KEY, token),
  clear: () => localStorage.removeItem(TOKEN_KEY),
}

export class ApiError extends Error {
  status: number
  fieldErrors: Record<string, string>

  constructor(status: number, message: string, fieldErrors: Record<string, string> = {}) {
    super(message)
    this.status = status
    this.fieldErrors = fieldErrors
  }
}

let onUnauthorized: () => void = () => {}
export function setUnauthorizedHandler(handler: () => void) {
  onUnauthorized = handler
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = {}
  const token = tokenStore.get()
  if (token) headers.Authorization = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'

  let response: Response
  try {
    response = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
  } catch {
    throw new ApiError(0, 'Cannot reach the server. Check that the API is running.')
  }

  if (response.status === 401 && token) {
    onUnauthorized()
  }
  if (!response.ok) {
    // Errors are RFC 7807 problem documents: { detail, errors? }
    let detail = `Request failed (${response.status})`
    let fieldErrors: Record<string, string> = {}
    try {
      const problem = await response.json()
      detail = problem.detail ?? problem.title ?? detail
      fieldErrors = problem.errors ?? {}
    } catch {
      // Not JSON; keep the generic message.
    }
    throw new ApiError(response.status, detail, fieldErrors)
  }
  if (response.status === 204) return undefined as T
  return (await response.json()) as T
}

export type DeploymentStatus =
  | 'QUEUED'
  | 'CLONING'
  | 'INSTALLING'
  | 'BUILDING'
  | 'UPLOADING'
  | 'READY'
  | 'FAILED'
  | 'CANCELLED'

export const TERMINAL: DeploymentStatus[] = ['READY', 'FAILED', 'CANCELLED']
export const isTerminal = (status: DeploymentStatus) => TERMINAL.includes(status)

export interface User {
  id: string
  email: string
  displayName: string
  role: string
  hasPassword: boolean
  createdAt: string
}

export interface AuthResponse {
  accessToken: string
  expiresAt: string
  user: User
}

export interface Deployment {
  id: string
  projectId: string
  projectName: string
  status: DeploymentStatus
  type: 'PRODUCTION' | 'PREVIEW'
  trigger: 'MANUAL' | 'WEBHOOK' | 'ROLLBACK'
  branch: string
  commitSha: string | null
  commitMessage: string | null
  commitAuthor: string | null
  url: string | null
  production: boolean
  attempt: number
  errorMessage: string | null
  queuedAt: string
  startedAt: string | null
  finishedAt: string | null
  durationMs: number | null
}

export interface Project {
  id: string
  name: string
  slug: string
  repoFullName: string
  productionBranch: string
  framework: 'STATIC' | 'VITE' | 'CREATE_REACT_APP'
  installCommand: string | null
  buildCommand: string | null
  outputDirectory: string | null
  effectiveBuildCommand: string | null
  effectiveOutputDirectory: string
  autoDeploy: boolean
  productionUrl: string | null
  productionDeploymentId: string | null
  latestDeployment: Deployment | null
  createdAt: string
  updatedAt: string
}

export interface Page<T> {
  items: T[]
  page: number
  size: number
  totalItems: number
  totalPages: number
}

export interface LogLine {
  seq: number
  stream: 'SYSTEM' | 'STDOUT' | 'STDERR'
  message: string
  at: string
}

export interface EnvVar {
  id: string
  key: string
  createdAt: string
  updatedAt: string
}

export interface Repository {
  id: number
  name: string
  fullName: string
  isPrivate: boolean
  defaultBranch: string
  description: string | null
  pushedAt: string | null
}

export interface GithubConnection {
  oauthConfigured: boolean
  connected: boolean
  login: string | null
  connectedAt: string | null
}

export interface DashboardData {
  projects: number
  deployments: number
  activeDeployments: number
  successfulDeployments: number
  failedDeployments: number
  storageBytes: number
  recentDeployments: Deployment[]
}

export interface ProjectSettings {
  name?: string
  productionBranch?: string
  installCommand?: string
  buildCommand?: string
  outputDirectory?: string
}

export const api = {
  register: (email: string, password: string, displayName: string) =>
    request<AuthResponse>('POST', '/api/auth/register', { email, password, displayName }),
  login: (email: string, password: string) => request<AuthResponse>('POST', '/api/auth/login', { email, password }),
  logout: () => request<void>('POST', '/api/auth/logout'),
  me: () => request<User>('GET', '/api/auth/me'),

  dashboard: () => request<DashboardData>('GET', '/api/dashboard'),

  projects: (page = 0, size = 50) => request<Page<Project>>('GET', `/api/projects?page=${page}&size=${size}`),
  project: (id: string) => request<Project>('GET', `/api/projects/${id}`),
  createProject: (body: { name: string; repoFullName: string } & ProjectSettings) =>
    request<Project>('POST', '/api/projects', body),
  updateProject: (id: string, body: ProjectSettings) => request<Project>('PATCH', `/api/projects/${id}`, body),
  deleteProject: (id: string) => request<void>('DELETE', `/api/projects/${id}`),

  deploy: (projectId: string, branch?: string) =>
    request<Deployment>('POST', `/api/projects/${projectId}/deploy`, branch ? { branch } : {}),
  deployments: (projectId: string, page = 0, size = 20) =>
    request<Page<Deployment>>('GET', `/api/projects/${projectId}/deployments?page=${page}&size=${size}`),
  deployment: (id: string) => request<Deployment>('GET', `/api/deployments/${id}`),
  cancel: (id: string) => request<Deployment>('POST', `/api/deployments/${id}/cancel`),
  rollback: (id: string) => request<Deployment>('POST', `/api/deployments/${id}/rollback`),

  envVars: (projectId: string) => request<EnvVar[]>('GET', `/api/projects/${projectId}/env`),
  putEnvVar: (projectId: string, key: string, value: string) =>
    request<EnvVar>('PUT', `/api/projects/${projectId}/env`, { key, value }),
  deleteEnvVar: (projectId: string, key: string) =>
    request<void>('DELETE', `/api/projects/${projectId}/env/${encodeURIComponent(key)}`),

  githubConnection: () => request<GithubConnection>('GET', '/api/github/connection'),
  githubConnect: () => request<{ authorizeUrl: string }>('POST', '/api/github/connect'),
  githubDisconnect: () => request<void>('DELETE', '/api/github/connection'),
  repositories: (page = 1) => request<Repository[]>('GET', `/api/github/repositories?page=${page}&perPage=50`),
  branches: (fullName: string) => request<string[]>('GET', `/api/github/repositories/${fullName}/branches`),
}
