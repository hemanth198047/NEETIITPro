-- Phase 8: billing and entitlements, MFA and recovery, consent and erasure. Real payment/email/tax configuration are release dependencies.
ALTER TABLE tenants ADD COLUMN entitlement_enforced boolean NOT NULL DEFAULT false;   -- off: everything stays free (development, demos, pilots)

CREATE TABLE plans (id text PRIMARY KEY, name text NOT NULL, audience text NOT NULL CHECK (audience IN ('FREE','STUDENT','FAMILY','INSTITUTE')), price_minor int NOT NULL CHECK (price_minor >= 0), currency text NOT NULL DEFAULT 'INR', period_days int NOT NULL, seats int NOT NULL DEFAULT 1, active boolean NOT NULL DEFAULT true, description text);
-- PLACEHOLDER prices so the flow can be built and tested. The business must set real prices and tax treatment before launch.
INSERT INTO plans(id, name, audience, price_minor, period_days, seats, description) VALUES
  ('free', 'Free', 'FREE', 0, 36500, 1, 'Lessons, practice and tests with no extras'),
  ('student-monthly', 'Student monthly', 'STUDENT', 49900, 30, 1, 'Everything, billed every 30 days (placeholder price)'),
  ('student-yearly', 'Student yearly', 'STUDENT', 399900, 365, 1, 'Everything for a year (placeholder price)'),
  ('family-yearly', 'Family yearly', 'FAMILY', 699900, 365, 3, 'Up to three children (placeholder price)');

CREATE TABLE coupons (tenant_id uuid NOT NULL REFERENCES tenants(id), code text NOT NULL CHECK (code ~ '^[A-Z0-9_-]{3,32}$'), percent_off int CHECK (percent_off BETWEEN 1 AND 100), amount_off_minor int CHECK (amount_off_minor > 0), max_redemptions int, redeemed int NOT NULL DEFAULT 0,
  valid_until timestamptz, plan_id text REFERENCES plans(id), active boolean NOT NULL DEFAULT true, created_by uuid REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now(), CHECK ((percent_off IS NULL) <> (amount_off_minor IS NULL)), PRIMARY KEY (tenant_id, code)); -- a coupon belongs to one institute

CREATE TABLE subscriptions (id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), user_id uuid NOT NULL REFERENCES users(id), plan_id text NOT NULL REFERENCES plans(id),
  status text NOT NULL CHECK (status IN ('TRIAL','ACTIVE','CANCELLED','EXPIRED','REFUNDED')), source text NOT NULL CHECK (source IN ('TRIAL','PAYMENT','SCHOLARSHIP','INSTITUTE')),
  starts_at timestamptz NOT NULL, ends_at timestamptz NOT NULL, seats int NOT NULL DEFAULT 1, order_id uuid, created_at timestamptz NOT NULL DEFAULT now());
CREATE INDEX subscriptions_user ON subscriptions (user_id, ends_at);
CREATE TABLE subscription_members (subscription_id uuid NOT NULL REFERENCES subscriptions(id) ON DELETE CASCADE, student_id uuid NOT NULL REFERENCES users(id), PRIMARY KEY (subscription_id, student_id));

CREATE TABLE orders (id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), user_id uuid NOT NULL REFERENCES users(id), plan_id text NOT NULL REFERENCES plans(id), coupon_code text, amount_minor int NOT NULL, currency text NOT NULL,
  status text NOT NULL CHECK (status IN ('CREATED','PAID','FAILED','REFUNDED')), provider text NOT NULL, provider_ref text, member_ids jsonb NOT NULL DEFAULT '[]', idempotency_key text NOT NULL, created_at timestamptz NOT NULL DEFAULT now(), paid_at timestamptz, UNIQUE (user_id, idempotency_key));
CREATE SEQUENCE invoice_number_seq;
CREATE TABLE invoices (id uuid PRIMARY KEY, order_id uuid NOT NULL REFERENCES orders(id), number text NOT NULL UNIQUE, tenant_id uuid NOT NULL REFERENCES tenants(id), user_id uuid NOT NULL REFERENCES users(id), amount_minor int NOT NULL, tax_minor int NOT NULL DEFAULT 0, currency text NOT NULL, issued_at timestamptz NOT NULL DEFAULT now(), lines jsonb NOT NULL, tax_note text NOT NULL);
CREATE TABLE refunds (id uuid PRIMARY KEY, order_id uuid NOT NULL REFERENCES orders(id), amount_minor int NOT NULL, reason text NOT NULL, status text NOT NULL CHECK (status IN ('REQUESTED','APPROVED','PROCESSED','REJECTED')), requested_by uuid NOT NULL REFERENCES users(id), decided_by uuid REFERENCES users(id), note text, created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE webhook_events (provider text NOT NULL, event_id text NOT NULL, type text NOT NULL, received_at timestamptz NOT NULL DEFAULT now(), outcome text NOT NULL, PRIMARY KEY (provider, event_id));
CREATE TABLE scholarships (id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), student_id uuid NOT NULL REFERENCES users(id), granted_by uuid NOT NULL REFERENCES users(id), reason text NOT NULL, ends_at timestamptz NOT NULL, created_at timestamptz NOT NULL DEFAULT now());

CREATE TABLE password_resets (token_hash text PRIMARY KEY, user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE, expires_at timestamptz NOT NULL, used_at timestamptz, created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE security_events (id bigserial PRIMARY KEY, user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE, kind text NOT NULL, detail text, ip text, created_at timestamptz NOT NULL DEFAULT now());
CREATE INDEX security_events_user ON security_events (user_id, created_at DESC);
CREATE TABLE mfa_credentials (user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, secret_enc text NOT NULL, enabled_at timestamptz, backup_hashes jsonb NOT NULL DEFAULT '[]', last_step bigint NOT NULL DEFAULT 0);
CREATE TABLE mfa_challenges (token_hash text PRIMARY KEY, user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE, expires_at timestamptz NOT NULL, attempts int NOT NULL DEFAULT 0);
CREATE TABLE email_outbox (id bigserial PRIMARY KEY, to_email text NOT NULL, subject text NOT NULL, body text NOT NULL, status text NOT NULL DEFAULT 'LOGGED_DEV' CHECK (status IN ('LOGGED_DEV','SENT','FAILED')), created_at timestamptz NOT NULL DEFAULT now());

CREATE TABLE consents (id bigserial PRIMARY KEY, user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE, kind text NOT NULL CHECK (kind IN ('TERMS','PRIVACY','GUARDIAN','AI_HELPERS','MARKETING')), version text NOT NULL, granted boolean NOT NULL, granted_by uuid REFERENCES users(id), at timestamptz NOT NULL DEFAULT now());
CREATE INDEX consents_user ON consents (user_id, kind, at DESC);
CREATE TABLE deletion_requests (id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), user_id uuid NOT NULL, status text NOT NULL CHECK (status IN ('REQUESTED','COMPLETED','REJECTED')), reason text, requested_at timestamptz NOT NULL DEFAULT now(), decided_by uuid REFERENCES users(id), decided_at timestamptz);
