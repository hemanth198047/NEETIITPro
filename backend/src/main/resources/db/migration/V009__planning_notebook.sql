-- Phase 4: study profile extras, daily plan with override history, error notebook.
ALTER TABLE student_profiles ADD COLUMN goal_note text;
ALTER TABLE student_profiles ADD COLUMN study_days_per_week int NOT NULL DEFAULT 6 CHECK (study_days_per_week BETWEEN 1 AND 7);
ALTER TABLE student_profiles ADD COLUMN target_exam_date date;             -- entered by the student; never assumed from an official calendar
ALTER TABLE student_profiles ADD COLUMN quiet_start time;
ALTER TABLE student_profiles ADD COLUMN quiet_end time;
ALTER TABLE student_profiles ADD COLUMN accessibility jsonb NOT NULL DEFAULT '{}';
ALTER TABLE student_profiles ADD COLUMN onboarded_at timestamptz;

CREATE TABLE plan_items (
  id bigserial PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  user_id uuid NOT NULL REFERENCES users(id),
  plan_date date NOT NULL,
  kind text NOT NULL CHECK (kind IN ('REVISION','REPAIR','LESSON','TEST')),
  ref text NOT NULL,
  title text NOT NULL,
  minutes int NOT NULL CHECK (minutes BETWEEN 5 AND 240),
  status text NOT NULL DEFAULT 'PLANNED' CHECK (status IN ('PLANNED','DONE','SKIPPED','MOVED')),
  why text NOT NULL,
  algorithm_version text NOT NULL,
  override_reason text,
  overridden_by uuid REFERENCES users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (user_id, plan_date, kind, ref)
);
CREATE INDEX plan_items_user_date ON plan_items (user_id, plan_date);

CREATE TABLE plan_item_history (
  id bigserial PRIMARY KEY,
  plan_item_id bigint NOT NULL REFERENCES plan_items(id) ON DELETE CASCADE,
  actor_id uuid NOT NULL REFERENCES users(id),
  actor_role text NOT NULL,
  action text NOT NULL,
  reason text,
  at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE error_notebook (
  id bigserial PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  user_id uuid NOT NULL REFERENCES users(id),
  source text NOT NULL CHECK (source IN ('PRACTICE','TEST')),
  source_ref text NOT NULL,
  question_id text NOT NULL,
  question_version int NOT NULL,
  concept_code text,
  outcome text NOT NULL,
  suggested_cause text CHECK (suggested_cause IN ('KNOWLEDGE_GAP','MISCONCEPTION','CALCULATION','READING','TIME_PRESSURE','GUESSING')),
  cause text CHECK (cause IN ('KNOWLEDGE_GAP','MISCONCEPTION','CALCULATION','READING','TIME_PRESSURE','GUESSING')),   -- the student's own classification
  note text,
  created_at timestamptz NOT NULL DEFAULT now(),
  reviewed_at timestamptz,
  UNIQUE (user_id, source, source_ref, question_id)
);
