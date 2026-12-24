-- Phase 6: classes and attendance, live-class sessions, doubts, family meetings, institute administration.
ALTER TABLE tenants ADD COLUMN seat_limit int CHECK (seat_limit IS NULL OR seat_limit >= 0);   -- NULL = no limit
ALTER TABLE tenants ADD COLUMN display_title text;
ALTER TABLE tenants ADD COLUMN brand_color text CHECK (brand_color IS NULL OR brand_color ~ '^#[0-9a-fA-F]{6}$');
ALTER TABLE users ADD COLUMN must_change_password boolean NOT NULL DEFAULT false;

CREATE TABLE classes (
  id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), name text NOT NULL CHECK (char_length(name) BETWEEN 2 AND 80),
  campus text, academic_year text, archived boolean NOT NULL DEFAULT false, created_by uuid NOT NULL REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, name)
);
CREATE TABLE class_teachers (class_id uuid NOT NULL REFERENCES classes(id) ON DELETE CASCADE, teacher_id uuid NOT NULL REFERENCES users(id), PRIMARY KEY (class_id, teacher_id));
CREATE TABLE class_members (class_id uuid NOT NULL REFERENCES classes(id) ON DELETE CASCADE, student_id uuid NOT NULL REFERENCES users(id), joined_at timestamptz NOT NULL DEFAULT now(), PRIMARY KEY (class_id, student_id));
ALTER TABLE test_assignments ADD COLUMN class_id uuid REFERENCES classes(id);   -- NULL = institute-wide (institute admins only)

CREATE TABLE class_sessions (
  id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), class_id uuid NOT NULL REFERENCES classes(id),
  title text NOT NULL, starts_at timestamptz NOT NULL, ends_at timestamptz NOT NULL CHECK (ends_at > starts_at),
  provider text NOT NULL DEFAULT 'MANUAL_LINK', join_url text, replay_url text, captions_available boolean NOT NULL DEFAULT false, replay_visible boolean NOT NULL DEFAULT false,
  status text NOT NULL DEFAULT 'SCHEDULED' CHECK (status IN ('SCHEDULED','CANCELLED')), created_by uuid NOT NULL REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE attendance (
  session_id uuid NOT NULL REFERENCES class_sessions(id) ON DELETE CASCADE, student_id uuid NOT NULL REFERENCES users(id),
  status text NOT NULL CHECK (status IN ('PRESENT','ABSENT','LATE','EXCUSED')), note text, marked_by uuid NOT NULL REFERENCES users(id), marked_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (session_id, student_id)
);

CREATE TABLE staff_subjects (user_id uuid NOT NULL REFERENCES users(id), subject text NOT NULL CHECK (subject IN ('PHYSICS','CHEMISTRY','BIOLOGY','MATHEMATICS')), PRIMARY KEY (user_id, subject));

CREATE TABLE doubts (
  id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), student_id uuid NOT NULL REFERENCES users(id),
  subject text NOT NULL CHECK (subject IN ('PHYSICS','CHEMISTRY','BIOLOGY','MATHEMATICS')), concept_code text, title text NOT NULL CHECK (char_length(title) BETWEEN 5 AND 140),
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','ANSWERED','RESOLVED','ESCALATED')), assigned_to uuid REFERENCES users(id),
  due_at timestamptz NOT NULL, first_response_at timestamptz, helpful boolean, escalated_at timestamptz, resolved_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX doubts_tenant_status ON doubts (tenant_id, status, due_at);
CREATE TABLE doubt_messages (
  id bigserial PRIMARY KEY, doubt_id uuid NOT NULL REFERENCES doubts(id) ON DELETE CASCADE, author_id uuid NOT NULL REFERENCES users(id),
  author_role text NOT NULL CHECK (author_role IN ('STUDENT','STAFF')), body text NOT NULL CHECK (char_length(body) BETWEEN 1 AND 4000),
  hidden boolean NOT NULL DEFAULT false, hidden_by uuid REFERENCES users(id), hidden_reason text, reported boolean NOT NULL DEFAULT false, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE doubt_attachments (
  id uuid PRIMARY KEY, doubt_id uuid NOT NULL REFERENCES doubts(id) ON DELETE CASCADE, message_id bigint REFERENCES doubt_messages(id) ON DELETE CASCADE,
  content_type text NOT NULL CHECK (content_type IN ('image/png','image/jpeg')), size_bytes int NOT NULL, data bytea NOT NULL, created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE meetings (
  id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), parent_id uuid NOT NULL REFERENCES users(id), student_id uuid NOT NULL REFERENCES users(id), teacher_id uuid NOT NULL REFERENCES users(id),
  topic text NOT NULL CHECK (char_length(topic) BETWEEN 5 AND 200), status text NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED','PROPOSED','CONFIRMED','DECLINED','CANCELLED','COMPLETED')),
  proposed_at timestamptz, created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now()
);
