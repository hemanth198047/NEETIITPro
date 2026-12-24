-- Identity & tenancy (feature IDs: ID-01..ID-06, TEN-01)
CREATE TABLE tenants (
  id uuid PRIMARY KEY,
  slug text NOT NULL UNIQUE,
  name text NOT NULL,
  demo_content_enabled boolean NOT NULL DEFAULT false, -- may students see agent-authored demo content?
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE users (
  id uuid PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  email text NOT NULL UNIQUE,
  display_name text NOT NULL,
  password_hash text NOT NULL,
  status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','DISABLED')),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX users_tenant_idx ON users(tenant_id);
CREATE TABLE user_roles (
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  role text NOT NULL CHECK (role IN ('STUDENT','PARENT','TEACHER','CONTENT_AUTHOR','CONTENT_REVIEWER','CONTENT_APPROVER','INSTITUTE_ADMIN','PLATFORM_ADMIN')),
  PRIMARY KEY (user_id, role)
);
CREATE TABLE sessions (
  token_hash text PRIMARY KEY,              -- SHA-256 of opaque token; raw token never stored
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL,
  revoked_at timestamptz
);
CREATE INDEX sessions_user_idx ON sessions(user_id);
CREATE TABLE student_profiles (
  user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  exam_track text NOT NULL CHECK (exam_track IN ('NEET_UG','JEE_MAIN_P1','JEE_ADVANCED','NEET_AND_JEE')),
  target_year int NOT NULL,
  class_level text NOT NULL CHECK (class_level IN ('CLASS_11','CLASS_12','DROP_YEAR')),
  preferred_language text NOT NULL DEFAULT 'en',
  weekly_study_hours int CHECK (weekly_study_hours BETWEEN 1 AND 80)
);
CREATE TABLE parent_links (
  id uuid PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  parent_id uuid NOT NULL REFERENCES users(id),
  student_id uuid NOT NULL REFERENCES users(id),
  status text NOT NULL CHECK (status IN ('PENDING','APPROVED','REJECTED','REVOKED')),
  requested_at timestamptz NOT NULL DEFAULT now(),
  decided_at timestamptz,
  UNIQUE (parent_id, student_id)
);
CREATE TABLE audit_log (
  id bigserial PRIMARY KEY,
  tenant_id uuid,
  actor_id uuid,
  action text NOT NULL,
  target_type text,
  target_id text,
  details jsonb,
  at timestamptz NOT NULL DEFAULT now()
);
