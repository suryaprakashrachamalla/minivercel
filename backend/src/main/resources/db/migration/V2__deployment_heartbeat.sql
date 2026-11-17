-- The worker touches heartbeat_at while it owns a deployment. The sweeper uses it to find
-- deployments whose worker died mid-build, so they can be retried or failed instead of hanging.
ALTER TABLE deployments ADD COLUMN heartbeat_at TIMESTAMPTZ;
