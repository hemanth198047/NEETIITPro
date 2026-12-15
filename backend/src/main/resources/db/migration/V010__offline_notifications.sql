-- Phase 5: offline answers are labelled, devices and notification preferences, outbox with a development adapter.
ALTER TABLE practice_responses ADD COLUMN source text NOT NULL DEFAULT 'ONLINE' CHECK (source IN ('ONLINE','OFFLINE'));

CREATE TABLE devices (
  id uuid PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  user_id uuid NOT NULL REFERENCES users(id),
  platform text NOT NULL CHECK (platform IN ('ANDROID','IOS')),
  push_token text NOT NULL,
  app_version text,
  created_at timestamptz NOT NULL DEFAULT now(),
  last_seen_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (user_id, push_token)
);

CREATE TABLE notification_prefs (
  user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  revision_due boolean NOT NULL DEFAULT true,
  test_window boolean NOT NULL DEFAULT true,
  content_reports boolean NOT NULL DEFAULT true,
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE notification_outbox (
  id bigserial PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  user_id uuid NOT NULL REFERENCES users(id),
  category text NOT NULL CHECK (category IN ('REVISION_DUE','TEST_WINDOW','CONTENT_REPORT')),
  title text NOT NULL,
  body text NOT NULL,
  deliver_after timestamptz NOT NULL,
  -- LOGGED_DEV means the development adapter wrote a log line. It does NOT mean a phone received anything.
  status text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','LOGGED_DEV','SENT','SKIPPED_NO_DEVICE','SKIPPED_PREFERENCE','FAILED')),
  adapter text,
  dedupe_key text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  processed_at timestamptz,
  UNIQUE (user_id, dedupe_key)
);
CREATE INDEX notification_outbox_due ON notification_outbox (status, deliver_after);
