-- Phase 9: academic completeness and validated launch. Release gates, provenance, independent key checks, question
-- translations, sample audits, pilot feedback, syllabus sign-off. Nothing here marks content as reviewed by itself:
-- every "passed" state needs a named person different from the author, recorded with time.

CREATE TABLE launch_scope (
  exam_code text NOT NULL CHECK (exam_code IN ('NEET_UG','JEE_MAIN_P1','JEE_ADVANCED')),
  edition_year int NOT NULL,
  languages text[] NOT NULL,               -- every advertised language must be complete for the exam to pass
  PRIMARY KEY (exam_code, edition_year)
);
INSERT INTO launch_scope VALUES ('NEET_UG', 2027, '{en,hi,te}'), ('JEE_MAIN_P1', 2027, '{en,hi,te}'), ('JEE_ADVANCED', 2027, '{en,hi,te}');

CREATE TABLE launch_gates (
  id int PRIMARY KEY CHECK (id = 1),
  min_worked_examples int NOT NULL, min_questions int NOT NULL, min_mock_tests int NOT NULL,
  audit_sample_percent int NOT NULL, audit_max_substantive_per_100 numeric NOT NULL,
  pilot_min_learners int NOT NULL, pilot_max_unclear_percent int NOT NULL,
  agreed_by uuid REFERENCES users(id), agreed_at timestamptz, updated_at timestamptz NOT NULL DEFAULT now()
);
-- defaults from docs/CONTENT_PRODUCTION_PLAN.md section 5; PROPOSED until the owner agrees them on the Launch page
INSERT INTO launch_gates VALUES (1, 3, 10, 3, 10, 1, 20, 25, NULL, NULL, now());

CREATE TABLE content_sourcing (
  exam_code text NOT NULL, subject text NOT NULL,
  source text NOT NULL CHECK (source IN ('UNDECIDED','EDUCATORS','LICENSED','AI_DRAFT_EDUCATOR_REVIEW','MIXED')),
  note text, decided_by uuid REFERENCES users(id), decided_at timestamptz,
  PRIMARY KEY (exam_code, subject)
);
INSERT INTO content_sourcing(exam_code, subject, source) VALUES
  ('NEET_UG','PHYSICS','UNDECIDED'), ('NEET_UG','CHEMISTRY','UNDECIDED'), ('NEET_UG','BIOLOGY','UNDECIDED'),
  ('JEE_MAIN_P1','PHYSICS','UNDECIDED'), ('JEE_MAIN_P1','CHEMISTRY','UNDECIDED'), ('JEE_MAIN_P1','MATHEMATICS','UNDECIDED'),
  ('JEE_ADVANCED','PHYSICS','UNDECIDED'), ('JEE_ADVANCED','CHEMISTRY','UNDECIDED'), ('JEE_ADVANCED','MATHEMATICS','UNDECIDED');

-- where an item came from; AI drafts are labelled forever (the label survives review)
ALTER TABLE content_items ADD COLUMN provenance text NOT NULL DEFAULT 'EDUCATOR_ORIGINAL' CHECK (provenance IN ('EDUCATOR_ORIGINAL','LICENSED','AI_DRAFT','DEMO'));
UPDATE content_items SET provenance = 'DEMO' WHERE academic_status = 'DEMO_REVIEW_PENDING';

-- independent key check: the verifier answers WITHOUT seeing the key; the server compares
CREATE TABLE key_verifications (
  id bigserial PRIMARY KEY, question_id text NOT NULL, version int NOT NULL, verifier_id uuid NOT NULL REFERENCES users(id),
  submitted jsonb NOT NULL, matches boolean NOT NULL, note text, at timestamptz NOT NULL DEFAULT now(),
  FOREIGN KEY (question_id, version) REFERENCES question_versions(question_id, version)
);
CREATE INDEX key_verifications_q ON key_verifications (question_id, version, at DESC);

-- question translations, structure-locked to one English version (the answer key is never translated: it is shared)
CREATE TABLE question_translations (
  question_id text NOT NULL, language text NOT NULL REFERENCES languages(code), source_version int NOT NULL,
  stem text NOT NULL, options jsonb, hints jsonb NOT NULL DEFAULT '[]', solution text NOT NULL,
  status text NOT NULL CHECK (status IN ('DRAFT','APPROVED')), translator_id uuid NOT NULL REFERENCES users(id), reviewer_id uuid REFERENCES users(id),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (question_id, language),
  CHECK (status <> 'APPROVED' OR (reviewer_id IS NOT NULL AND reviewer_id <> translator_id))
);

-- sample audits: a random sample of a subject's published items; a batch is held when substantive errors exceed the gate
CREATE TABLE audit_batches (
  id uuid PRIMARY KEY, subject text NOT NULL, created_by uuid NOT NULL REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now(),
  population int NOT NULL, sample_size int NOT NULL, seed bigint NOT NULL,
  status text NOT NULL CHECK (status IN ('OPEN','PASSED','HELD')) DEFAULT 'OPEN', closed_at timestamptz
);
CREATE TABLE audit_items (
  batch_id uuid NOT NULL REFERENCES audit_batches(id), item_type text NOT NULL, item_id text NOT NULL, version int NOT NULL,
  outcome text CHECK (outcome IN ('OK','MINOR','SUBSTANTIVE')), note text, auditor_id uuid REFERENCES users(id), audited_at timestamptz,
  PRIMARY KEY (batch_id, item_type, item_id)
);

-- pilot evidence: learners say whether an item was clear (one current answer per person and item)
CREATE TABLE item_clarity (
  user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE, item_type text NOT NULL CHECK (item_type IN ('LESSON','QUESTION')), item_id text NOT NULL,
  version int NOT NULL, clear boolean NOT NULL, note text, at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, item_type, item_id)
);

-- syllabus sign-off: an imported map is checked node by node by a subject expert who did not import it
ALTER TABLE syllabus_nodes ADD COLUMN verified_by uuid REFERENCES users(id), ADD COLUMN verified_at timestamptz, ADD COLUMN imported_by uuid REFERENCES users(id);

-- evidence that cannot be computed by the software, recorded by the platform administrator with a link or note
CREATE TABLE launch_attestations (
  id bigserial PRIMARY KEY,
  kind text NOT NULL CHECK (kind IN ('BACKEND_TESTS','BROWSER_TESTS','MANUAL_ACCESSIBILITY','SECURITY_TEST','LEGAL_REVIEW','CA_TAX_REVIEW','PILOT_REPORT','DEVICE_TEST')),
  evidence text NOT NULL CHECK (length(evidence) >= 10), recorded_by uuid NOT NULL REFERENCES users(id), at timestamptz NOT NULL DEFAULT now()
);
