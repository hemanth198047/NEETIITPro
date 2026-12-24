-- Practice, assessment and progress (PRC-*, ASM-*, PRG-*)
CREATE TABLE practice_responses (
  id uuid PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  user_id uuid NOT NULL REFERENCES users(id),
  question_id text NOT NULL,
  question_version int NOT NULL,
  answer jsonb,
  is_correct boolean,
  outcome text NOT NULL,
  slow boolean NOT NULL,
  confidence text CHECK (confidence IN ('LOW','MEDIUM','HIGH')),
  hints_used int NOT NULL DEFAULT 0,
  time_ms int,
  client_event_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (user_id, client_event_id),
  FOREIGN KEY (question_id, question_version) REFERENCES question_versions(question_id, version)
);
CREATE INDEX practice_user_idx ON practice_responses(user_id, created_at);
CREATE TABLE tests (
  id text PRIMARY KEY,
  tenant_id uuid REFERENCES tenants(id),
  title text NOT NULL,
  label text NOT NULL,                    -- e.g. "Practice scheme - not an official simulation"
  exam_profile_id text REFERENCES exam_profiles(id),
  scheme jsonb NOT NULL,
  duration_sec int NOT NULL CHECK (duration_sec > 0),
  question_ids jsonb NOT NULL,
  solution_release text NOT NULL CHECK (solution_release IN ('AFTER_SUBMIT','AFTER_WINDOW')),
  demo boolean NOT NULL DEFAULT false
);
CREATE TABLE test_attempts (
  id uuid PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  user_id uuid NOT NULL REFERENCES users(id),
  test_id text NOT NULL REFERENCES tests(id),
  status text NOT NULL CHECK (status IN ('IN_PROGRESS','SUBMITTED','AUTO_SUBMITTED')),
  started_at timestamptz NOT NULL,
  deadline_at timestamptz NOT NULL,
  submitted_at timestamptz,
  scheme_snapshot jsonb NOT NULL,
  scheme_sha256 text NOT NULL,
  score numeric(10,2),
  max_score numeric(10,2),
  result jsonb,
  row_version int NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX one_active_attempt ON test_attempts(user_id, test_id) WHERE status = 'IN_PROGRESS';
CREATE TABLE attempt_items (
  attempt_id uuid NOT NULL REFERENCES test_attempts(id) ON DELETE CASCADE,
  position int NOT NULL,
  question_id text NOT NULL,
  question_version int NOT NULL,
  PRIMARY KEY (attempt_id, position),
  UNIQUE (attempt_id, question_id),
  FOREIGN KEY (question_id, question_version) REFERENCES question_versions(question_id, version)
);
CREATE TABLE attempt_responses (
  attempt_id uuid NOT NULL REFERENCES test_attempts(id) ON DELETE CASCADE,
  question_id text NOT NULL,
  answer jsonb,
  marked_for_review boolean NOT NULL DEFAULT false,
  client_seq bigint NOT NULL DEFAULT 0,   -- last-writer-by-client-sequence wins (out-of-order retries are ignored)
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (attempt_id, question_id)
);
CREATE TABLE attempt_events (
  id bigserial PRIMARY KEY,
  attempt_id uuid NOT NULL REFERENCES test_attempts(id) ON DELETE CASCADE,
  event_type text NOT NULL,
  payload jsonb,
  client_event_id uuid,
  server_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (attempt_id, client_event_id)
);
CREATE TABLE lesson_progress (
  user_id uuid NOT NULL REFERENCES users(id),
  lesson_id text NOT NULL,
  lesson_version int NOT NULL,
  status text NOT NULL CHECK (status IN ('OPENED','READ','RECALL_CHECKED')),
  recall_correct boolean,
  self_rating int CHECK (self_rating BETWEEN 1 AND 5),  -- self-report kept separate from evidence
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, lesson_id)
);
