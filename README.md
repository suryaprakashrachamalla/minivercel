# MiniVercel

A small deployment platform inspired by Vercel. Connect a GitHub repository, click **Deploy**,
watch the real build log stream in, and get a URL that serves the built site.

Built with Java 21, Spring Boot 4, PostgreSQL, Redis, Docker, Nginx and React + TypeScript + Tailwind.

```
mdn/todo-react  ──Deploy──►  clone → npm ci → vite build → store  ──►  http://todo-k3x9.localhost:8088
```

## Status

All 14 phases are complete.

| Phase | Scope | State |
|---|---|---|
| 1 | Architecture and database design | Done |
| 2 | Spring Boot setup and PostgreSQL integration | Done |
| 3 | Authentication and JWT (register, login, logout with revocation) | Done |
| 4 | GitHub OAuth and repository integration | Done |
| 5 | Project management, framework detection, environment variables | Done |
| 6 | Asynchronous deployment orchestration (Redis Streams queue, retries, sweeper) | Done |
| 7 | Docker-based isolated build engine | Done |
| 8 | Build logs (SSE) and deployment status tracking | Done |
| 9 | Artifact storage (`StorageProvider`, local filesystem) | Done |
| 10 | Nginx routing and public deployment URLs | Done |
| 11 | GitHub webhooks and automatic deployments | Done |
| 12 | Deployment history and rollback | Done |
| 13 | Frontend integration | Done |
| 14 | Tests, Docker Compose, documentation | Done |

**Verified:** 107 automated tests pass, and `scripts/e2e.py` runs the acceptance test against the
full Docker stack: it imports two real public GitHub repositories (a plain HTML site and a Vite
React app), deploys them, follows the live log, fetches both URLs, and rolls production back.

## Quick start (full platform in Docker)

Requirements: Docker Desktop (running). Nothing else.

1. Copy the configuration template and fill in the three secrets:

   ```bash
   cp .env.example .env
   # DB_PASSWORD         any password
   # JWT_SECRET          openssl rand -hex 32
   # APP_ENCRYPTION_KEY  openssl rand -base64 32
   ```

2. Build and start everything:

   ```bash
   docker compose --profile app up -d --build
   ```

3. Open <http://localhost:8088>, create an account, click **Import project**, enter a public
   repository such as `mdn/beginner-html-site` or `mdn/todo-react`, and choose **Import and deploy**.

The deployment URL looks like `http://demo-site-k3x9abc.localhost:8088`. Browsers resolve every
`*.localhost` name to your own machine, so no DNS setup is needed.

GitHub sign-in, private repositories and automatic deploys on push need the optional GitHub setup
below. Public repositories work without it.

## GitHub setup (optional)

### OAuth App: sign in with GitHub, private repositories

1. On GitHub: **Settings → Developer settings → OAuth Apps → New OAuth App**.
2. Homepage URL: `http://localhost:8088`.
   Authorization callback URL: `http://localhost:8088/api/auth/github/callback`.
3. Put the client ID and a generated client secret in `.env` as `GITHUB_CLIENT_ID` and
   `GITHUB_CLIENT_SECRET`, then `docker compose --profile app up -d`.

The dashboard's **Settings** page then offers **Connect GitHub**, and the login page offers
**Continue with GitHub**.

### Webhooks: deploy automatically on every push

GitHub must be able to reach the API, which `localhost` is not. Install
[cloudflared](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/downloads/)
and run:

```bash
python scripts/tunnel.py
```

It opens a free Cloudflare quick tunnel to port 8088, writes the `https://….trycloudflare.com` URL
into `.env` as `PUBLIC_URL`, restarts the API and worker, and clears it again on Ctrl+C. The tunnel
sends requests with `Host: localhost`, because Nginx only routes the dashboard and `/api` for that
host; any other host is treated as a deployed site and answers 404. While it runs, the dashboard is
reachable by anyone with the URL. Quick-tunnel URLs change on every start, so re-import projects
afterwards, or use a named Cloudflare tunnel for a fixed hostname.

Projects imported while GitHub is connected and `PUBLIC_URL` is set get a push webhook with their
own secret. A push to the production branch builds a production deployment; a push to any other
branch builds a preview.

### Public URLs on a real domain, with HTTPS

Set `HOSTING_BASE_DOMAIN` to a domain you own with a wildcard DNS record (`*.example.com`) pointing
at the server, and terminate TLS in front of Nginx with a wildcard certificate (a cloud load
balancer, Caddy, or Cloudflare). Then set `HOSTING_SCHEME=https` and `HOSTING_PORT=443` so generated
URLs read `https://site-k3x9.example.com`. Nginx and the API need no other change.

## Architecture

```mermaid
flowchart LR
    B[Browser] --> N[Nginx :8088]
    N -- "dashboard host: /" --> D[React dashboard<br/>static files]
    N -- "dashboard host: /api" --> A[API<br/>Spring Boot]
    N -- "*.localhost: auth_request" --> A
    N -- "*.localhost: files" --> S[(Artifact volume)]
    A <--> P[(PostgreSQL<br/>source of truth)]
    A -- "job ids (Redis Stream)<br/>log pub/sub" --- R[(Redis)]
    R --- W[Worker<br/>same codebase]
    W <--> P
    W -- "docker CLI" --> K[Docker engine]
    K --> C1[clone container<br/>git, has token]
    K --> C2[install/build containers<br/>untrusted code, sandboxed]
    W -- "tar stream" --> S
    G[GitHub] -- "webhook (HMAC signed)" --> N
```

- **Two processes, one codebase.** The `api` container serves HTTP and never runs a build. The
  `worker` container (`WORKER_ENABLED=true`) consumes the queue and is the only one with the Docker
  socket. Build containers themselves never get the socket.
- **Queue.** Deploy writes a `QUEUED` row, commits, then adds the id to a Redis Stream and returns
  `202` at once. PostgreSQL is the source of truth: each state change is a conditional `UPDATE`
  (`where status = ...`), so a duplicate message, a cancel racing a finish, or two workers can never
  corrupt state. A sweeper re-enqueues deployments stuck in `QUEUED` and recovers builds whose
  worker stopped sending heartbeats.
- **Retries.** Infrastructure errors (Docker down, network) retry up to 3 times. A failing build
  command is the repository's fault and fails at once.
- **Hosting.** Every deployment gets an immutable hostname; each project also has a production
  hostname. For any request to a deployed site, Nginx asks the API (`auth_request`) which artifact
  serves that `Host`, then serves the files itself with SPA fallback and correct MIME types.
  Promoting or rolling back changes one database row: instant, atomic, no file copies, no reload.

### Deployment pipeline

| Step | Status | Container | Network | Secrets visible |
|---|---|---|---|---|
| Record and enqueue, return `202` | `QUEUED` | none (API) | – | – |
| Fetch the exact commit | `CLONING` | `alpine/git` | yes | GitHub token only |
| Read `package.json`, detect framework | `CLONING` | `alpine/git`, read-only | no | none |
| `npm ci` / `npm install` / custom | `INSTALLING` | `node:22-alpine` | yes (registry) | project env vars |
| Build command | `BUILDING` | `node:22-alpine` | **no** | project env vars |
| Stream output dir as tar, validate, store | `UPLOADING` | `alpine/git`, read-only | no | none |
| Register hostnames, promote | `READY` | none (worker) | – | – |

Every build container: all Linux capabilities dropped, `no-new-privileges`, non-root user
`1000:1000`, read-only root filesystem, memory/CPU/PID limits, a wall-clock timeout, never
privileged, no Docker socket, no host directories. Steps share a per-deployment Docker volume,
which is deleted afterwards.

Artifact validation: only regular files are published (symlinks and devices are skipped), any path
with `..` or an absolute path fails the build, dotfiles such as `.env` are never published, and
size (200 MB) and file count (20,000) are capped. The output must contain `index.html`.

Framework detection: a `vite` dependency means `npm run build` → `dist`; `react-scripts` means
`npm run build` → `build`; no `package.json` means a static site published as it is. All three can
be overridden per project.

## Database

```mermaid
erDiagram
    USERS ||--o| GITHUB_ACCOUNTS : links
    USERS ||--o{ PROJECTS : owns
    PROJECTS ||--o{ DEPLOYMENTS : has
    PROJECTS ||--o{ ENVIRONMENT_VARIABLES : has
    PROJECTS ||--o{ DOMAINS : has
    PROJECTS ||--o{ WEBHOOK_DELIVERIES : receives
    DEPLOYMENTS ||--o{ DEPLOYMENT_LOGS : emits
    DEPLOYMENTS ||--o| DEPLOYMENT_ARTIFACTS : produces
    DEPLOYMENTS ||--o{ DOMAINS : "served at"
```

| Table | Purpose | Notable constraints |
|---|---|---|
| `users` | Accounts (password and/or GitHub) | unique lower-cased email |
| `github_accounts` | Linked GitHub identity, AES-256-GCM encrypted token | one per user; unique GitHub user id |
| `projects` | Imported repositories and build settings | unique `(owner_id, name)`; globally unique DNS-safe `slug` |
| `deployments` | One build: status, commit, timing, attempt | unique `url_slug`; index on `(project_id, queued_at)` |
| `deployment_logs` | Build output lines | unique `(deployment_id, sequence)` |
| `environment_variables` | Encrypted build-time variables | unique `(project_id, key)` |
| `deployment_artifacts` | Stored output: key, size, file count, SHA-256 | one per deployment |
| `domains` | Hostname → deployment (immutable and production) | unique `hostname` |
| `webhook_deliveries` | Processed GitHub deliveries | unique `delivery_id` (idempotency) |

Flyway owns the schema (`backend/src/main/resources/db/migration`); Hibernate only validates it.

## API

Interactive documentation: <http://localhost:8088/swagger-ui.html> (click **Authorize** and paste an
`accessToken`). Raw OpenAPI spec: `/v3/api-docs`. A ready Postman collection is in
[docs/MiniVercel.postman_collection.json](docs/MiniVercel.postman_collection.json); it stores the
token and ids between requests.

| Method | Path | Description |
|---|---|---|
| POST | `/api/auth/register` | Create an account, returns a JWT |
| POST | `/api/auth/login` | Returns a JWT |
| POST | `/api/auth/logout` | Revokes the current token |
| GET | `/api/auth/me` | Current user |
| GET | `/api/auth/github` | Sign in with GitHub (redirect) |
| GET | `/api/auth/github/callback` | OAuth callback (redirect) |
| POST | `/api/github/connect` | URL to connect GitHub to the signed-in account |
| GET / DELETE | `/api/github/connection` | Connection status / disconnect |
| GET | `/api/github/repositories` | Your repositories (needs a connection) |
| GET | `/api/github/repositories/{owner}/{repo}/branches` | Branches (public repos work without a connection) |
| POST / GET | `/api/projects` | Import a repository / list projects (paginated) |
| GET / PATCH / DELETE | `/api/projects/{id}` | Read / change build settings / delete with artifacts |
| GET / PUT | `/api/projects/{id}/env` | List names / set a variable (values are never returned) |
| DELETE | `/api/projects/{id}/env/{key}` | Remove a variable |
| POST | `/api/projects/{id}/deploy` | Queue a deployment, `202 Accepted`; optional `{"branch": ...}` |
| GET | `/api/projects/{id}/deployments` | Deployment history (paginated) |
| GET | `/api/deployments/{id}` | One deployment |
| GET | `/api/deployments/{id}/logs` | Stored logs, paginated by sequence (`after`, `limit`) |
| GET | `/api/deployments/{id}/logs/stream` | Live logs and status (Server-Sent Events, resumes from `Last-Event-ID`) |
| POST | `/api/deployments/{id}/cancel` | Cancel a queued or running deployment |
| POST | `/api/deployments/{id}/rollback` | Make an earlier successful deployment production again |
| GET | `/api/dashboard` | Counts and recent deployments |
| POST | `/api/webhooks/github` | GitHub push events (HMAC-verified) |

Errors use RFC 7807 problem details. Another user's resources answer `404`, never `403`, so ids
cannot be probed.

## Security summary

- Passwords: BCrypt. Sessions: HS256 JWT; logout puts the token id on a Redis denylist until expiry.
- GitHub OAuth `state` is random, stored in Redis for 10 minutes and single-use (CSRF defence). Sign
  in with GitHub only matches an existing account by a GitHub-**verified** email.
- GitHub tokens, webhook secrets and environment variables are encrypted at rest with AES-256-GCM.
  The GitHub token is never sent to the browser and never enters a container that runs repository code.
- Environment variable values are masked as `***` in build logs and never returned by the API.
- Webhooks: `X-Hub-Signature-256` is verified with a constant-time compare over the raw body, and
  `X-GitHub-Delivery` is unique in the database, so a redelivery never deploys twice.
- Every user-supplied value that reaches git or a container (repository, branch, output directory,
  commands) is validated; scripts receive values as environment variables, never spliced into shell
  text, and the docker CLI is invoked without a shell.
- Nginx only forwards `/api`, `/v3/api-docs` and `/swagger-ui` to the API; `/internal` and
  `/actuator` stay private.

## Development

Run the infrastructure in Docker and the apps from your IDE:

```bash
docker compose up -d --wait               # Postgres (5440) and Redis (6379) only

cd backend && ./mvnw spring-boot:run      # API + worker on :8081 (needs Docker for builds)

cd frontend && npm install && npm run dev # dashboard on :5173, proxies /api to :8081
```

Set `FRONTEND_URL=http://localhost:5173` in `.env` while developing this way. Builds run and
deployments reach `READY`, but deployed sites are served by Nginx, so open their URLs with the full
Docker stack.

### Ports

| Service | Host port | Setting |
|---|---|---|
| Nginx (dashboard, API, deployed sites) | 8088 | `HOSTING_PORT` |
| API (IDE mode) | 8081 | `SERVER_PORT` |
| PostgreSQL | 5440 | `POSTGRES_PORT` (and `DB_URL`) |
| Redis | 6379 | `REDIS_PORT` |

The defaults avoid 5432 and 8080, which are often taken by a local Postgres or web server.

## Tests

```bash
cd backend
./mvnw test
```

107 tests. Integration tests start their own throwaway PostgreSQL and Redis (Testcontainers), so
they need Docker running but not the Compose stack. Docker builds are replaced by a scriptable fake
(`FakeContainerRuntime`), so the real pipeline, state machine, storage and routing code runs without
pulling Node images. GitHub is mocked with Mockito and `MockRestServiceServer`.

| Area | Test class |
|---|---|
| Authentication, BCrypt, logout revocation | `AuthIntegrationTest` |
| Project ownership, input validation, env var secrecy | `ProjectIntegrationTest` |
| GitHub OAuth (state/CSRF, connect, sign in), REST client | `GithubIntegrationTest`, `GithubClientTest` |
| Deployment creation, queue, cancel, history, routing, rollback | `DeploymentApiIntegrationTest` |
| Job processing, build failures, timeouts, retries, sandbox settings, secret masking, artifact validation | `DeploymentPipelineIntegrationTest` |
| Live logs over SSE, resume with `Last-Event-ID` | `LogStreamIntegrationTest` |
| Webhook signatures, idempotency, push filtering | `WebhookIntegrationTest` |
| Encryption, HMAC, storage traversal, log masking, slugs, detection | unit tests |
| Schema constraints | `SchemaIntegrationTest` |

### End-to-end acceptance test

With the full stack running (`docker compose --profile app up -d --build`):

```bash
python scripts/e2e.py                        # default: mdn/beginner-html-site and mdn/todo-react
python scripts/e2e.py owner/repo owner/repo2 # any public repositories
```

It registers a user, imports each repository, deploys it, prints the live build log from the SSE
stream, checks that the deployment URL and the production URL serve HTML (including an SPA route),
rolls production back to an earlier deployment, and checks that a second user gets `404`.

> On Windows, command-line tools such as `curl` and Python do not resolve `*.localhost` (browsers
> do). The script handles this; with curl use `curl -H "Host: site-k3x9.localhost" http://127.0.0.1:8088/`.

## Layout

```
backend/                        Spring Boot application (com.minivercel)
  auth/ user/ security/         registration, login, JWT, token denylist
  github/                       OAuth flow, GitHub REST client, linked accounts
  project/                      projects, framework detection, input validation
  envvar/                       encrypted environment variables
  deployment/                   records, history, cancel, rollback, SSE log streaming
  queue/                        Redis Stream producer
  worker/                       queue consumer, pipeline, state machine, log writer
  build/                        Docker build engine, container runtime, artifact extraction
  storage/                      StorageProvider + local filesystem implementation
  hosting/                      hostname → artifact mapping (Nginx auth_request target)
  webhook/                      GitHub push webhooks
  dashboard/ common/ config/ crypto/
  src/main/resources/db/migration/   Flyway SQL migrations
frontend/                       React + TypeScript + Tailwind dashboard
  src/pages/                    Login, Dashboard, Projects, Import, Project (overview,
                                deployments, env, settings), DeploymentDetail, Settings
  src/components/               Layout, LogViewer (live SSE logs), DeploymentList, UI kit
  src/lib/                      typed API client, SSE reader, formatting, theme
  src/context/                  authentication state
nginx/                          edge config: dashboard, /api proxy, wildcard site hosting
docs/                           Postman collection
scripts/e2e.py                  end-to-end acceptance test
docker-compose.yml              Postgres, Redis, API, worker, Nginx
.env.example                    configuration template
```

## Troubleshooting

- **Build fails with "Could not pull image"**: the worker pulls `alpine/git` and `node:22-alpine` on
  first use; check that Docker can reach Docker Hub.
- **Worker cannot reach Docker on Linux**: set `DOCKER_GID` in `.env` to the group that owns the
  socket (`stat -c %g /var/run/docker.sock`).
- **"GitHub OAuth is not configured"**: set `GITHUB_CLIENT_ID` and `GITHUB_CLIENT_SECRET`, or import
  public repositories by name.
- **Changed `APP_ENCRYPTION_KEY`**: stored GitHub tokens and environment variables can no longer
  be decrypted; reconnect GitHub and re-enter the variables.
