-- MiniVercel schema. Build artifacts live in the storage provider; these tables hold metadata only.

CREATE TABLE users (
    id            UUID         PRIMARY KEY,
    email         VARCHAR(255) NOT NULL,
    -- NULL for accounts created through GitHub sign-in (no local password).
    password_hash VARCHAR(100),
    display_name  VARCHAR(100) NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER',
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_users_email UNIQUE (email),
    CONSTRAINT ck_users_email_lowercase CHECK (email = lower(email)),
    CONSTRAINT ck_users_role CHECK (role IN ('USER', 'ADMIN'))
);

CREATE TABLE github_accounts (
    id                     UUID         PRIMARY KEY,
    user_id                UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    github_user_id         BIGINT       NOT NULL,
    login                  VARCHAR(100) NOT NULL,
    -- AES-256-GCM ciphertext. The raw token never leaves the backend.
    access_token_encrypted TEXT         NOT NULL,
    scopes                 VARCHAR(255) NOT NULL,
    connected_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_github_accounts_user UNIQUE (user_id),
    CONSTRAINT uq_github_accounts_github_user UNIQUE (github_user_id)
);

CREATE TABLE projects (
    id                       UUID         PRIMARY KEY,
    owner_id                 UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name                     VARCHAR(100) NOT NULL,
    -- Becomes the production hostname label, so it is globally unique and DNS-safe.
    slug                     VARCHAR(48)  NOT NULL,
    github_repo_id           BIGINT       NOT NULL,
    repo_full_name           VARCHAR(255) NOT NULL,
    production_branch        VARCHAR(255) NOT NULL,
    framework                VARCHAR(20)  NOT NULL,
    install_command          VARCHAR(500),
    build_command            VARCHAR(500),
    output_directory         VARCHAR(255),
    github_webhook_id        BIGINT,
    webhook_secret_encrypted TEXT,
    production_deployment_id UUID,
    created_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_projects_owner_name UNIQUE (owner_id, name),
    CONSTRAINT uq_projects_slug UNIQUE (slug),
    CONSTRAINT ck_projects_slug_format CHECK (slug ~ '^[a-z0-9]([a-z0-9-]*[a-z0-9])?$'),
    CONSTRAINT ck_projects_framework CHECK (framework IN ('STATIC', 'VITE', 'CREATE_REACT_APP'))
);

-- Webhook lookup: which projects build from this repository?
CREATE INDEX idx_projects_github_repo ON projects (github_repo_id);

CREATE TABLE deployments (
    id             UUID         PRIMARY KEY,
    project_id     UUID         NOT NULL REFERENCES projects (id) ON DELETE CASCADE,
    status         VARCHAR(20)  NOT NULL,
    type           VARCHAR(20)  NOT NULL,
    trigger        VARCHAR(20)  NOT NULL,
    branch         VARCHAR(255) NOT NULL,
    commit_sha     VARCHAR(40),
    commit_message VARCHAR(500),
    commit_author  VARCHAR(255),
    -- Hostname label of the immutable deployment URL, e.g. portfolio-a81d.
    url_slug       VARCHAR(63)  NOT NULL,
    attempt        INTEGER      NOT NULL DEFAULT 0,
    error_message  VARCHAR(1000),
    queued_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    started_at     TIMESTAMPTZ,
    finished_at    TIMESTAMPTZ,
    CONSTRAINT uq_deployments_url_slug UNIQUE (url_slug),
    CONSTRAINT ck_deployments_status CHECK (status IN
        ('QUEUED', 'CLONING', 'INSTALLING', 'BUILDING', 'UPLOADING', 'READY', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_deployments_type CHECK (type IN ('PRODUCTION', 'PREVIEW')),
    CONSTRAINT ck_deployments_trigger CHECK (trigger IN ('MANUAL', 'WEBHOOK', 'ROLLBACK'))
);

-- Deployment history, newest first.
CREATE INDEX idx_deployments_project_queued ON deployments (project_id, queued_at DESC);
-- Small index over in-flight deployments only: used by the sweeper and the one-build-per-project rule.
CREATE INDEX idx_deployments_active ON deployments (status, queued_at)
    WHERE status IN ('QUEUED', 'CLONING', 'INSTALLING', 'BUILDING', 'UPLOADING');

-- projects and deployments reference each other, so this foreign key is added after both exist.
ALTER TABLE projects
    ADD CONSTRAINT fk_projects_production_deployment
    FOREIGN KEY (production_deployment_id) REFERENCES deployments (id) ON DELETE SET NULL;

CREATE TABLE deployment_logs (
    id            BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    deployment_id UUID        NOT NULL REFERENCES deployments (id) ON DELETE CASCADE,
    -- Per-deployment line number. Doubles as the SSE event id so clients can resume.
    sequence      INTEGER     NOT NULL,
    stream        VARCHAR(10) NOT NULL,
    message       TEXT        NOT NULL,
    logged_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_deployment_logs_sequence UNIQUE (deployment_id, sequence),
    CONSTRAINT ck_deployment_logs_stream CHECK (stream IN ('SYSTEM', 'STDOUT', 'STDERR'))
);

CREATE TABLE environment_variables (
    id              UUID         PRIMARY KEY,
    project_id      UUID         NOT NULL REFERENCES projects (id) ON DELETE CASCADE,
    key             VARCHAR(255) NOT NULL,
    value_encrypted TEXT         NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_environment_variables_key UNIQUE (project_id, key),
    CONSTRAINT ck_environment_variables_key_format CHECK (key ~ '^[A-Za-z_][A-Za-z0-9_]*$')
);

CREATE TABLE domains (
    id            UUID         PRIMARY KEY,
    project_id    UUID         NOT NULL REFERENCES projects (id) ON DELETE CASCADE,
    -- The deployment this hostname currently serves. Rollback repoints it.
    deployment_id UUID         NOT NULL REFERENCES deployments (id) ON DELETE CASCADE,
    hostname      VARCHAR(255) NOT NULL,
    type          VARCHAR(20)  NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_domains_hostname UNIQUE (hostname),
    CONSTRAINT ck_domains_hostname_lowercase CHECK (hostname = lower(hostname)),
    CONSTRAINT ck_domains_type CHECK (type IN ('DEPLOYMENT', 'PRODUCTION'))
);

CREATE INDEX idx_domains_project ON domains (project_id);
CREATE INDEX idx_domains_deployment ON domains (deployment_id);

CREATE TABLE deployment_artifacts (
    id              UUID         PRIMARY KEY,
    deployment_id   UUID         NOT NULL REFERENCES deployments (id) ON DELETE CASCADE,
    -- Server-generated location inside the storage provider. Never derived from user input.
    storage_key     VARCHAR(255) NOT NULL,
    size_bytes      BIGINT       NOT NULL,
    file_count      INTEGER      NOT NULL,
    checksum_sha256 VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_deployment_artifacts_deployment UNIQUE (deployment_id),
    CONSTRAINT uq_deployment_artifacts_storage_key UNIQUE (storage_key),
    CONSTRAINT ck_deployment_artifacts_size CHECK (size_bytes >= 0 AND file_count >= 0)
);

CREATE TABLE webhook_deliveries (
    id            UUID         PRIMARY KEY,
    -- GitHub's X-GitHub-Delivery header. The unique constraint is what makes webhooks idempotent.
    delivery_id   VARCHAR(100) NOT NULL,
    project_id    UUID         REFERENCES projects (id) ON DELETE CASCADE,
    event         VARCHAR(50)  NOT NULL,
    status        VARCHAR(20)  NOT NULL,
    deployment_id UUID         REFERENCES deployments (id) ON DELETE SET NULL,
    received_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_webhook_deliveries_delivery UNIQUE (delivery_id),
    CONSTRAINT ck_webhook_deliveries_status CHECK (status IN ('PROCESSED', 'IGNORED', 'REJECTED'))
);

CREATE INDEX idx_webhook_deliveries_project ON webhook_deliveries (project_id, received_at DESC);
