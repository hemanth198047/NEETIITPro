-- Phase 3: teacher-built tests, scheduled assignments (windows), delayed solutions, audited regrading.
ALTER TABLE tests ADD COLUMN assigned_only boolean NOT NULL DEFAULT false;   -- teacher-built tests are reachable only through an assignment
ALTER TABLE tests ADD COLUMN created_by uuid REFERENCES users(id);
ALTER TABLE tests ADD COLUMN blueprint jsonb;                                -- the constraints the assembler was given (audit/repeatability)

CREATE TABLE test_assignments (
  id uuid PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  test_id text NOT NULL REFERENCES tests(id),
  created_by uuid NOT NULL REFERENCES users(id),
  opens_at timestamptz NOT NULL,
  closes_at timestamptz NOT NULL,
  solution_release text NOT NULL CHECK (solution_release IN ('AFTER_SUBMIT','AFTER_WINDOW')),
  note text,
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (closes_at > opens_at)
);
CREATE INDEX test_assignments_tenant_test ON test_assignments (tenant_id, test_id);

ALTER TABLE test_attempts ADD COLUMN assignment_id uuid REFERENCES test_assignments(id);
-- one scored attempt per student per assignment, enforced by the database
CREATE UNIQUE INDEX one_attempt_per_assignment ON test_attempts (assignment_id, user_id) WHERE assignment_id IS NOT NULL;

CREATE TABLE attempt_regrades (
  id bigserial PRIMARY KEY,
  attempt_id uuid NOT NULL REFERENCES test_attempts(id),
  question_id text NOT NULL,
  from_version int NOT NULL,
  to_version int NOT NULL,
  old_score numeric(10,2) NOT NULL,
  new_score numeric(10,2) NOT NULL,
  reason text NOT NULL CHECK (char_length(reason) >= 10),
  actor_id uuid NOT NULL REFERENCES users(id),
  at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX attempt_regrades_attempt ON attempt_regrades (attempt_id);
