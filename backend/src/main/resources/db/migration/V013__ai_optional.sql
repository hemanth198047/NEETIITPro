-- Phase 7: optional AI. Everything here is OFF by default and the product works without it.
CREATE TABLE ai_settings (
  tenant_id uuid PRIMARY KEY REFERENCES tenants(id),
  enabled boolean NOT NULL DEFAULT false,
  tutor boolean NOT NULL DEFAULT true,
  doubt_assist boolean NOT NULL DEFAULT true,
  plan_explain boolean NOT NULL DEFAULT true,
  daily_user_limit int NOT NULL DEFAULT 30 CHECK (daily_user_limit BETWEEN 1 AND 500),
  monthly_budget_micros bigint NOT NULL DEFAULT 5000000 CHECK (monthly_budget_micros >= 0),   -- in millionths of the cost unit
  updated_by uuid REFERENCES users(id),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE ai_user_prefs (user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, enabled boolean NOT NULL DEFAULT true, updated_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE ai_usage (
  id bigserial PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), user_id uuid NOT NULL REFERENCES users(id),
  feature text NOT NULL CHECK (feature IN ('TUTOR','DOUBT_ASSIST','PLAN_EXPLAIN')), provider text NOT NULL, model text,
  status text NOT NULL CHECK (status IN ('OK','CACHED','ABSTAINED','BLOCKED_BY_GUARD','FALLBACK_ERROR','FALLBACK_BUDGET','RATE_LIMITED','REFUSED')),
  input_tokens int NOT NULL DEFAULT 0, output_tokens int NOT NULL DEFAULT 0, cost_micros bigint NOT NULL DEFAULT 0, latency_ms int NOT NULL DEFAULT 0,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ai_usage_tenant_time ON ai_usage (tenant_id, created_at);
CREATE INDEX ai_usage_user_time ON ai_usage (user_id, created_at);
CREATE TABLE ai_interactions (
  id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), user_id uuid NOT NULL REFERENCES users(id),
  feature text NOT NULL, ref_type text, ref_id text, mode text NOT NULL, response jsonb NOT NULL,
  flagged boolean NOT NULL DEFAULT false, flag_reason text, escalated_doubt_id uuid, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ai_interactions_user ON ai_interactions (user_id, ref_type, ref_id, created_at);
CREATE TABLE ai_cache (key text PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), response jsonb NOT NULL, created_at timestamptz NOT NULL DEFAULT now());
