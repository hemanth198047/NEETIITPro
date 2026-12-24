-- Update 7, batch 2: timetable and calendar blocks, scheduled plan items, email verification, AI authoring switch.

-- LRN-01/03: the hours a student usually studies, the weekly school/coaching timetable, one-off busy blocks, and times for plan items.
ALTER TABLE student_profiles ADD COLUMN study_from time, ADD COLUMN study_to time;
ALTER TABLE student_profiles ADD CONSTRAINT student_profiles_study_window CHECK ((study_from IS NULL) = (study_to IS NULL) AND (study_from IS NULL OR study_to > study_from));
CREATE TABLE timetable_entries (
  id uuid PRIMARY KEY,
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  day_of_week int NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
  starts time NOT NULL,
  ends time NOT NULL,
  kind text NOT NULL CHECK (kind IN ('SCHOOL','COACHING','TRAVEL','OTHER')),
  label text NOT NULL CHECK (char_length(label) BETWEEN 1 AND 60),
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (ends > starts)
);
CREATE INDEX timetable_entries_user_idx ON timetable_entries(user_id, day_of_week);
CREATE TABLE calendar_blocks (
  id uuid PRIMARY KEY,
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  on_date date NOT NULL,
  starts time NOT NULL,
  ends time NOT NULL,
  label text NOT NULL CHECK (char_length(label) BETWEEN 1 AND 60),
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (ends > starts)
);
CREATE INDEX calendar_blocks_user_idx ON calendar_blocks(user_id, on_date);
ALTER TABLE plan_items ADD COLUMN start_time time;   -- set only when the student pins the item to a time; otherwise placed automatically

-- ID-06: email address verification. Links are single use, kept only as a hash, and expire after 24 hours.
ALTER TABLE users ADD COLUMN email_verified_at timestamptz;
CREATE TABLE email_verifications (
  token_hash text PRIMARY KEY,
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  email text NOT NULL,
  expires_at timestamptz NOT NULL,
  used_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX email_verifications_user_idx ON email_verifications(user_id, created_at);
-- notification email goes only to verified addresses
ALTER TABLE notification_outbox DROP CONSTRAINT IF EXISTS notification_outbox_status_check;
ALTER TABLE notification_outbox ADD CONSTRAINT notification_outbox_status_check CHECK (status IN ('PENDING','SENDING','LOGGED_DEV','SENT','SKIPPED_NO_DEVICE','SKIPPED_PREFERENCE','SKIPPED_UNVERIFIED','FAILED'));

-- AI-02 (optional): AI drafts for content authors (translations, questions) are a separate switch, off by default.
ALTER TABLE ai_settings ADD COLUMN authoring boolean NOT NULL DEFAULT false;
ALTER TABLE ai_usage DROP CONSTRAINT IF EXISTS ai_usage_feature_check;
ALTER TABLE ai_usage ADD CONSTRAINT ai_usage_feature_check CHECK (feature IN ('TUTOR','DOUBT_ASSIST','PLAN_EXPLAIN','TRANSLATE_DRAFT','QUESTION_DRAFT'));
