-- Platform features: more frameworks, monorepo root directory, Node.js version, deployment
-- protection, environment targets, branch and custom domains, deploy hooks and build cache.

-- ---------------------------------------------------------------- Projects
ALTER TABLE projects DROP CONSTRAINT ck_projects_framework;
ALTER TABLE projects ADD CONSTRAINT ck_projects_framework CHECK (framework IN (
    'STATIC', 'VITE', 'CREATE_REACT_APP', 'NEXTJS', 'NUXT', 'SVELTEKIT', 'ASTRO', 'GATSBY',
    'ANGULAR', 'VUE', 'DOCUSAURUS', 'ELEVENTY'));

-- Subdirectory of the repository that holds the app (monorepos). NULL means the repository root.
ALTER TABLE projects ADD COLUMN root_directory VARCHAR(255);

ALTER TABLE projects ADD COLUMN node_version VARCHAR(4) NOT NULL DEFAULT '22';
ALTER TABLE projects ADD CONSTRAINT ck_projects_node_version CHECK (node_version IN ('18', '20', '22', '24'));

-- Deployment protection: which hostnames ask for the password, and its BCrypt hash.
ALTER TABLE projects ADD COLUMN protection VARCHAR(20) NOT NULL DEFAULT 'NONE';
ALTER TABLE projects ADD COLUMN protection_password_hash VARCHAR(100);
ALTER TABLE projects ADD CONSTRAINT ck_projects_protection CHECK (
    protection IN ('NONE', 'PREVIEW', 'ALL')
    AND (protection = 'NONE' OR protection_password_hash IS NOT NULL));

-- ---------------------------------------------------------------- Environment variables
-- Which deployments receive the variable. A variable must target at least one environment.
ALTER TABLE environment_variables ADD COLUMN target_production BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE environment_variables ADD COLUMN target_preview BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE environment_variables ADD CONSTRAINT ck_environment_variables_target
    CHECK (target_production OR target_preview);

-- ---------------------------------------------------------------- Deployments
ALTER TABLE deployments DROP CONSTRAINT ck_deployments_trigger;
ALTER TABLE deployments ADD CONSTRAINT ck_deployments_trigger
    CHECK (trigger IN ('MANUAL', 'WEBHOOK', 'ROLLBACK', 'DEPLOY_HOOK', 'REDEPLOY'));

-- FALSE builds without the project's dependency cache ("Redeploy without cache").
ALTER TABLE deployments ADD COLUMN use_build_cache BOOLEAN NOT NULL DEFAULT TRUE;

-- ---------------------------------------------------------------- Domains
-- BRANCH: <project>-git-<branch>, always the newest ready deployment of that branch.
-- CUSTOM: a domain the user owns; follows production once its DNS ownership is verified.
ALTER TABLE domains DROP CONSTRAINT ck_domains_type;
ALTER TABLE domains ADD CONSTRAINT ck_domains_type CHECK (type IN ('DEPLOYMENT', 'PRODUCTION', 'BRANCH', 'CUSTOM'));

-- A custom domain can be added before the project has a production deployment.
ALTER TABLE domains ALTER COLUMN deployment_id DROP NOT NULL;
ALTER TABLE domains ADD CONSTRAINT ck_domains_deployment CHECK (type = 'CUSTOM' OR deployment_id IS NOT NULL);

ALTER TABLE domains ADD COLUMN branch VARCHAR(255);
ALTER TABLE domains ADD COLUMN verified BOOLEAN NOT NULL DEFAULT TRUE;
-- Random value the owner publishes as a DNS TXT record to prove control of a custom domain.
ALTER TABLE domains ADD COLUMN verification_token VARCHAR(64);
ALTER TABLE domains ADD COLUMN verified_at TIMESTAMPTZ;

-- One branch alias per branch and project.
CREATE UNIQUE INDEX uq_domains_branch ON domains (project_id, branch) WHERE type = 'BRANCH';

-- ---------------------------------------------------------------- Deploy hooks
CREATE TABLE deploy_hooks (
    id                UUID         PRIMARY KEY,
    project_id        UUID         NOT NULL REFERENCES projects (id) ON DELETE CASCADE,
    name              VARCHAR(100) NOT NULL,
    branch            VARCHAR(255) NOT NULL,
    -- The URL's secret is looked up by its SHA-256, and kept encrypted so the owner can view the URL.
    token_hash        VARCHAR(64)  NOT NULL,
    token_encrypted   TEXT         NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_triggered_at TIMESTAMPTZ,
    CONSTRAINT uq_deploy_hooks_token UNIQUE (token_hash)
);

CREATE INDEX idx_deploy_hooks_project ON deploy_hooks (project_id);
