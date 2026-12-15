-- Completion of the remaining coding scope across phases (feature IDs in brackets). Every table here is used by a module
-- and covered by an integration test. Nothing here certifies content or turns on a real provider.

-- ---------------------------------------------------------------- learner study tools [LRN-05, LRN-06, LRN-09, LRN-10]
CREATE TABLE bookmarks (
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  item_type text NOT NULL CHECK (item_type IN ('LESSON','QUESTION')), item_id text NOT NULL,
  collection text CHECK (collection IS NULL OR char_length(collection) BETWEEN 1 AND 60),
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, item_type, item_id)
);
CREATE TABLE highlights (
  id bigserial PRIMARY KEY, user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  lesson_id text NOT NULL, lesson_version int NOT NULL, section_id text NOT NULL,
  excerpt text NOT NULL CHECK (char_length(excerpt) BETWEEN 1 AND 500),
  colour text NOT NULL DEFAULT 'YELLOW' CHECK (colour IN ('YELLOW','GREEN','BLUE','PINK')),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX highlights_user_lesson ON highlights (user_id, lesson_id);
CREATE TABLE private_notes (
  id bigserial PRIMARY KEY, user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  item_type text NOT NULL CHECK (item_type IN ('LESSON','QUESTION','GENERAL')), item_id text,
  body text NOT NULL CHECK (char_length(body) BETWEEN 1 AND 5000),
  created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK ((item_type = 'GENERAL') = (item_id IS NULL))
);
CREATE INDEX private_notes_user ON private_notes (user_id, updated_at DESC);
CREATE TABLE formula_notebook (
  id bigserial PRIMARY KEY, user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  subject text NOT NULL CHECK (subject IN ('PHYSICS','CHEMISTRY','BIOLOGY','MATHEMATICS')),
  title text NOT NULL CHECK (char_length(title) BETWEEN 1 AND 120), latex text NOT NULL CHECK (char_length(latex) BETWEEN 1 AND 1000),
  note text CHECK (note IS NULL OR char_length(note) <= 1000), source_lesson_id text,
  created_at timestamptz NOT NULL DEFAULT now()
);
-- spaced scheduling of lesson flashcards (SM-2 style; the rule version is recorded)
CREATE TABLE flashcard_reviews (
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE, lesson_id text NOT NULL, card_index int NOT NULL CHECK (card_index >= 0),
  ease numeric(4,2) NOT NULL DEFAULT 2.50, interval_days int NOT NULL DEFAULT 0, repetitions int NOT NULL DEFAULT 0,
  due_on date NOT NULL, last_grade int CHECK (last_grade BETWEEN 0 AND 5), reviews int NOT NULL DEFAULT 0, updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, lesson_id, card_index)
);
-- the daily practice set is fixed for the day once drawn, so refreshing the page does not change it
CREATE TABLE daily_sets (
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE, set_date date NOT NULL, question_ids jsonb NOT NULL, reasons jsonb NOT NULL,
  PRIMARY KEY (user_id, set_date)
);
-- alternate solution methods, reviewed by someone other than the author before learners see them
CREATE TABLE question_alt_solutions (
  id bigserial PRIMARY KEY, question_id text NOT NULL, question_version int NOT NULL,
  method_title text NOT NULL CHECK (char_length(method_title) BETWEEN 3 AND 120), body text NOT NULL CHECK (char_length(body) BETWEEN 10 AND 8000),
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','APPROVED')),
  author_id uuid NOT NULL REFERENCES users(id), reviewer_id uuid REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now(),
  FOREIGN KEY (question_id, question_version) REFERENCES question_versions(question_id, version),
  CHECK (status <> 'APPROVED' OR (reviewer_id IS NOT NULL AND reviewer_id <> author_id))
);
-- previous-year question metadata; shown to learners only when the item's rights are LICENSED (never assumed)
CREATE TABLE question_pyq (
  question_id text PRIMARY KEY, exam_code text NOT NULL CHECK (exam_code IN ('NEET_UG','JEE_MAIN_P1','JEE_ADVANCED')),
  exam_year int NOT NULL CHECK (exam_year BETWEEN 1990 AND 2100), paper text, rights_reference text NOT NULL CHECK (char_length(rights_reference) >= 5),
  recorded_by uuid NOT NULL REFERENCES users(id), recorded_at timestamptz NOT NULL DEFAULT now()
);
-- study mode / Pomodoro sessions (self-recorded effort, never a score)
CREATE TABLE study_sessions (
  id uuid PRIMARY KEY, user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE, tenant_id uuid NOT NULL REFERENCES tenants(id),
  mode text NOT NULL CHECK (mode IN ('FOCUS','POMODORO')), planned_minutes int NOT NULL CHECK (planned_minutes BETWEEN 5 AND 180),
  started_at timestamptz NOT NULL DEFAULT now(), ended_at timestamptz, focus_minutes int CHECK (focus_minutes BETWEEN 0 AND 600),
  interruptions int NOT NULL DEFAULT 0 CHECK (interruptions BETWEEN 0 AND 100), topic text
);
CREATE INDEX study_sessions_user ON study_sessions (user_id, started_at DESC);
-- opt-in, anonymised effort board inside one institute (alias only; minimum group size enforced by the server)
CREATE TABLE leaderboard_optin (
  user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, tenant_id uuid NOT NULL REFERENCES tenants(id),
  alias text NOT NULL CHECK (alias ~ '^[A-Za-z0-9 _-]{3,24}$'), opted_in_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, alias)
);

-- ---------------------------------------------------------------- parents [PAR-02]
CREATE TABLE sharing_settings (
  student_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  share_progress boolean NOT NULL DEFAULT true, share_tests boolean NOT NULL DEFAULT true,
  share_attendance boolean NOT NULL DEFAULT true, share_study_time boolean NOT NULL DEFAULT false,
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------- teachers [TCH-01]
CREATE TABLE class_groups (id uuid PRIMARY KEY, class_id uuid NOT NULL REFERENCES classes(id) ON DELETE CASCADE, name text NOT NULL CHECK (char_length(name) BETWEEN 1 AND 60), created_at timestamptz NOT NULL DEFAULT now(), UNIQUE (class_id, name));
CREATE TABLE class_group_members (group_id uuid NOT NULL REFERENCES class_groups(id) ON DELETE CASCADE, student_id uuid NOT NULL REFERENCES users(id), PRIMARY KEY (group_id, student_id));
CREATE TABLE rubrics (
  id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), created_by uuid NOT NULL REFERENCES users(id),
  title text NOT NULL CHECK (char_length(title) BETWEEN 3 AND 120), criteria jsonb NOT NULL, max_points numeric(8,2) NOT NULL, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE rubric_scores (
  id uuid PRIMARY KEY, rubric_id uuid NOT NULL REFERENCES rubrics(id), class_id uuid NOT NULL REFERENCES classes(id), student_id uuid NOT NULL REFERENCES users(id),
  work_title text NOT NULL CHECK (char_length(work_title) BETWEEN 3 AND 120), scores jsonb NOT NULL, total numeric(8,2) NOT NULL,
  feedback text CHECK (feedback IS NULL OR char_length(feedback) <= 4000), scored_by uuid NOT NULL REFERENCES users(id), scored_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE office_hours (
  id uuid PRIMARY KEY, class_id uuid NOT NULL REFERENCES classes(id), teacher_id uuid NOT NULL REFERENCES users(id),
  starts_at timestamptz NOT NULL, minutes int NOT NULL CHECK (minutes BETWEEN 10 AND 180), capacity int NOT NULL CHECK (capacity BETWEEN 1 AND 50),
  place text NOT NULL CHECK (char_length(place) BETWEEN 3 AND 300), cancelled boolean NOT NULL DEFAULT false, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE office_hour_bookings (slot_id uuid NOT NULL REFERENCES office_hours(id) ON DELETE CASCADE, student_id uuid NOT NULL REFERENCES users(id), topic text CHECK (topic IS NULL OR char_length(topic) <= 300), booked_at timestamptz NOT NULL DEFAULT now(), PRIMARY KEY (slot_id, student_id));
-- curriculum planner: which concepts a class covers in which week
CREATE TABLE class_topic_plan (
  id bigserial PRIMARY KEY, class_id uuid NOT NULL REFERENCES classes(id) ON DELETE CASCADE, week_start date NOT NULL,
  concept_code text NOT NULL REFERENCES concepts(code), note text CHECK (note IS NULL OR char_length(note) <= 500),
  created_by uuid NOT NULL REFERENCES users(id), UNIQUE (class_id, week_start, concept_code)
);

-- ---------------------------------------------------------------- assessment [ASM-08, ASM-09]
CREATE TABLE assignment_accommodations (
  assignment_id uuid NOT NULL REFERENCES test_assignments(id) ON DELETE CASCADE, student_id uuid NOT NULL REFERENCES users(id),
  extra_time_percent int NOT NULL CHECK (extra_time_percent BETWEEN 0 AND 100), note text NOT NULL CHECK (char_length(note) BETWEEN 5 AND 300),
  granted_by uuid NOT NULL REFERENCES users(id), granted_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (assignment_id, student_id)
);
-- paper (OMR-style) answers typed in by a teacher; they count only after the student confirms them
CREATE TABLE omr_entries (
  id uuid PRIMARY KEY, assignment_id uuid NOT NULL REFERENCES test_assignments(id), student_id uuid NOT NULL REFERENCES users(id),
  entered_by uuid NOT NULL REFERENCES users(id), answers jsonb NOT NULL,
  status text NOT NULL DEFAULT 'PENDING_STUDENT' CHECK (status IN ('PENDING_STUDENT','CONFIRMED','DISPUTED')),
  student_note text, attempt_id uuid REFERENCES test_attempts(id), created_at timestamptz NOT NULL DEFAULT now(), decided_at timestamptz,
  UNIQUE (assignment_id, student_id)
);
-- dropped questions and multiple-correct keys, as an official answer-key notice may require
CREATE TABLE question_key_policies (
  test_id text NOT NULL REFERENCES tests(id), question_id text NOT NULL,
  policy text NOT NULL CHECK (policy IN ('DROP_AWARD_ALL','DROP_EXCLUDE','ACCEPT_ANY_OF')), extra_keys jsonb,
  reason text NOT NULL CHECK (char_length(reason) >= 10), actor_id uuid NOT NULL REFERENCES users(id), at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (test_id, question_id),
  CHECK ((policy = 'ACCEPT_ANY_OF') = (extra_keys IS NOT NULL))
);

-- ---------------------------------------------------------------- explainable planning [PRG-02]
ALTER TABLE plan_items ADD COLUMN evidence jsonb;   -- snapshot of the inputs the rule used when it made the item

-- ---------------------------------------------------------------- community [DBT-01]
CREATE TABLE community_posts (
  id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), author_id uuid NOT NULL REFERENCES users(id),
  subject text NOT NULL CHECK (subject IN ('PHYSICS','CHEMISTRY','BIOLOGY','MATHEMATICS','GENERAL')),
  title text NOT NULL CHECK (char_length(title) BETWEEN 5 AND 140), body text NOT NULL CHECK (char_length(body) BETWEEN 10 AND 4000),
  status text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PUBLISHED','HIDDEN','REJECTED')),
  moderated_by uuid REFERENCES users(id), moderated_at timestamptz, moderation_note text, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX community_posts_tenant ON community_posts (tenant_id, status, created_at DESC);
CREATE TABLE community_replies (
  id uuid PRIMARY KEY, post_id uuid NOT NULL REFERENCES community_posts(id) ON DELETE CASCADE, author_id uuid NOT NULL REFERENCES users(id),
  body text NOT NULL CHECK (char_length(body) BETWEEN 2 AND 4000),
  status text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PUBLISHED','HIDDEN','REJECTED')),
  moderated_by uuid REFERENCES users(id), moderated_at timestamptz, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE community_reports (
  id bigserial PRIMARY KEY, target_type text NOT NULL CHECK (target_type IN ('POST','REPLY')), target_id uuid NOT NULL,
  reporter_id uuid NOT NULL REFERENCES users(id), reason text NOT NULL CHECK (char_length(reason) BETWEEN 5 AND 500),
  resolved boolean NOT NULL DEFAULT false, created_at timestamptz NOT NULL DEFAULT now(), UNIQUE (target_type, target_id, reporter_id)
);

-- ---------------------------------------------------------------- operations consoles [BIZ-01]
CREATE TABLE announcements (
  id uuid PRIMARY KEY, tenant_id uuid REFERENCES tenants(id),   -- NULL = every institute (platform admin only)
  title text NOT NULL CHECK (char_length(title) BETWEEN 3 AND 120), body text NOT NULL CHECK (char_length(body) BETWEEN 3 AND 2000),
  audience text[] NOT NULL, starts_at timestamptz NOT NULL, ends_at timestamptz NOT NULL CHECK (ends_at > starts_at),
  created_by uuid NOT NULL REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now(), withdrawn boolean NOT NULL DEFAULT false
);
CREATE TABLE feature_flags (
  key text PRIMARY KEY CHECK (key ~ '^[a-z][a-z0-9_.]{2,60}$'), enabled boolean NOT NULL, description text NOT NULL,
  updated_by uuid REFERENCES users(id), updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE feature_flag_overrides (key text NOT NULL REFERENCES feature_flags(key) ON DELETE CASCADE, tenant_id uuid NOT NULL REFERENCES tenants(id), enabled boolean NOT NULL, PRIMARY KEY (key, tenant_id));
INSERT INTO feature_flags(key, enabled, description) VALUES
  ('community.enabled', true, 'Moderated student community inside each institute'),
  ('leaderboard.enabled', false, 'Opt-in anonymised weekly effort board (needs at least 5 participants to show)'),
  ('study_timer.enabled', true, 'Focus and Pomodoro study timer');
CREATE TABLE support_tickets (
  id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), user_id uuid NOT NULL REFERENCES users(id),
  category text NOT NULL CHECK (category IN ('ACCOUNT','CONTENT','BILLING','TECHNICAL','PRIVACY','OTHER')),
  subject text NOT NULL CHECK (char_length(subject) BETWEEN 5 AND 140), status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','ANSWERED','CLOSED')),
  created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE ticket_messages (id bigserial PRIMARY KEY, ticket_id uuid NOT NULL REFERENCES support_tickets(id) ON DELETE CASCADE, author_id uuid NOT NULL REFERENCES users(id), staff boolean NOT NULL, body text NOT NULL CHECK (char_length(body) BETWEEN 2 AND 4000), at timestamptz NOT NULL DEFAULT now());

-- ---------------------------------------------------------------- institutes [TEN-02]
CREATE TABLE campuses (id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), name text NOT NULL CHECK (char_length(name) BETWEEN 2 AND 80), city text, created_at timestamptz NOT NULL DEFAULT now(), UNIQUE (tenant_id, name));
ALTER TABLE classes ADD COLUMN campus_id uuid REFERENCES campuses(id);
-- integration API keys: only a hash is stored; the key is shown once; read-only scopes
CREATE TABLE api_keys (
  id uuid PRIMARY KEY, tenant_id uuid NOT NULL REFERENCES tenants(id), name text NOT NULL CHECK (char_length(name) BETWEEN 3 AND 60),
  prefix text NOT NULL UNIQUE, key_hash text NOT NULL, scopes text[] NOT NULL,
  created_by uuid NOT NULL REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now(), last_used_at timestamptz, revoked_at timestamptz
);

-- ---------------------------------------------------------------- media and assets [CNT-06, CNT-08]
CREATE TABLE assets (
  id uuid PRIMARY KEY, tenant_id uuid REFERENCES tenants(id),      -- NULL = platform content
  kind text NOT NULL CHECK (kind IN ('IMAGE','CAPTIONS','AUDIO','DOCUMENT','LOGO')), mime text NOT NULL, size_bytes int NOT NULL CHECK (size_bytes BETWEEN 1 AND 15728640),
  sha256 text NOT NULL, bytes bytea NOT NULL, alt_text text, rights_note text NOT NULL CHECK (char_length(rights_note) >= 5),
  uploaded_by uuid NOT NULL REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (kind NOT IN ('IMAGE','LOGO') OR (alt_text IS NOT NULL AND char_length(alt_text) BETWEEN 3 AND 300))
);
CREATE INDEX assets_sha ON assets (sha256);
ALTER TABLE tenants ADD COLUMN logo_asset_id uuid REFERENCES assets(id);

-- ---------------------------------------------------------------- source monitoring [CUR-07]
CREATE TABLE source_checks (
  id bigserial PRIMARY KEY, source_id text NOT NULL REFERENCES sources(id), checked_at timestamptz NOT NULL DEFAULT now(),
  outcome text NOT NULL CHECK (outcome IN ('UNCHANGED','CHANGED','FAILED','FIRST_HASH')), new_sha256 text, size_bytes int, detail text,
  acknowledged_by uuid REFERENCES users(id), acknowledged_at timestamptz, decision text CHECK (decision IN ('REIMPORT_NEEDED','NO_SYLLABUS_CHANGE'))
);

-- ---------------------------------------------------------------- interface translations [CNT-09]
CREATE TABLE ui_strings (
  key text NOT NULL CHECK (key ~ '^[a-z][a-zA-Z0-9_.]{1,80}$'), language text NOT NULL REFERENCES languages(code),
  text text NOT NULL CHECK (char_length(text) BETWEEN 1 AND 500), status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','APPROVED')),
  translator_id uuid NOT NULL REFERENCES users(id), reviewer_id uuid REFERENCES users(id), updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (key, language), CHECK (status <> 'APPROVED' OR (reviewer_id IS NOT NULL AND reviewer_id <> translator_id))
);

-- ---------------------------------------------------------------- notification channels [NOT-01, PAR-02]
ALTER TABLE notification_outbox DROP CONSTRAINT IF EXISTS notification_outbox_category_check;
ALTER TABLE notification_outbox ADD CONSTRAINT notification_outbox_category_check CHECK (category IN ('REVISION_DUE','TEST_WINDOW','CONTENT_REPORT','WEEKLY_SUMMARY','ANNOUNCEMENT','OFFICE_HOURS','SUPPORT'));
ALTER TABLE notification_outbox ADD COLUMN channel text NOT NULL DEFAULT 'PUSH' CHECK (channel IN ('PUSH','EMAIL','SMS'));
ALTER TABLE notification_prefs ADD COLUMN weekly_summary boolean NOT NULL DEFAULT true, ADD COLUMN email_enabled boolean NOT NULL DEFAULT true, ADD COLUMN sms_enabled boolean NOT NULL DEFAULT false;
ALTER TABLE users ADD COLUMN phone text CHECK (phone IS NULL OR phone ~ '^\+[1-9][0-9]{7,14}$');   -- E.164; SMS only after explicit opt-in
ALTER TABLE devices DROP CONSTRAINT IF EXISTS devices_platform_check;
ALTER TABLE devices ADD CONSTRAINT devices_platform_check CHECK (platform IN ('ANDROID','IOS','EXPO'));
