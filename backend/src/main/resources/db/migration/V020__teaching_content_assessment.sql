-- Update 7, batch 1: group-targeted and remedial assignments, linked passages, JEE Advanced paired papers,
-- CBT language choice and visited state, upload scanning results.

-- TCH-01: an assignment can target one group of its class; a group in use cannot be deleted (it would widen the audience).
ALTER TABLE test_assignments ADD COLUMN group_id uuid REFERENCES class_groups(id) ON DELETE RESTRICT;
ALTER TABLE test_assignments ADD CONSTRAINT test_assignments_group_needs_class CHECK (group_id IS NULL OR class_id IS NOT NULL);
ALTER TABLE test_assignments ADD COLUMN remedial_of uuid REFERENCES test_assignments(id) ON DELETE SET NULL;
CREATE INDEX test_assignments_group_idx ON test_assignments(group_id) WHERE group_id IS NOT NULL;

-- ASM-07: passages shared by several questions. Immutable once created (a question version pins what a student saw).
CREATE TABLE question_passages (
  id text PRIMARY KEY,
  tenant_id uuid REFERENCES tenants(id),
  subject text NOT NULL CHECK (subject IN ('PHYSICS','CHEMISTRY','BIOLOGY','MATHEMATICS')),
  title text NOT NULL CHECK (char_length(title) BETWEEN 3 AND 120),
  body text NOT NULL CHECK (char_length(body) BETWEEN 40 AND 8000),
  created_by uuid NOT NULL REFERENCES users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE question_versions ADD COLUMN passage_id text REFERENCES question_passages(id) ON DELETE RESTRICT;
CREATE INDEX question_versions_passage_idx ON question_versions(passage_id) WHERE passage_id IS NOT NULL;
CREATE TABLE passage_translations (
  passage_id text NOT NULL REFERENCES question_passages(id) ON DELETE CASCADE,
  language text NOT NULL CHECK (language IN ('hi','te')),
  title text NOT NULL CHECK (char_length(title) BETWEEN 3 AND 120),
  body text NOT NULL CHECK (char_length(body) BETWEEN 20 AND 8000),
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','APPROVED')),
  translator_id uuid NOT NULL REFERENCES users(id),
  reviewer_id uuid REFERENCES users(id),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (passage_id, language),
  CHECK (reviewer_id IS NULL OR reviewer_id <> translator_id)
);

-- ASM-07: JEE Advanced has two compulsory papers on one day; the result is their sum.
CREATE TABLE test_pairs (
  id text PRIMARY KEY,
  tenant_id uuid REFERENCES tenants(id),
  title text NOT NULL CHECK (char_length(title) BETWEEN 3 AND 120),
  paper1_test_id text NOT NULL REFERENCES tests(id),
  paper2_test_id text NOT NULL REFERENCES tests(id),
  created_by uuid NOT NULL REFERENCES users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (paper1_test_id <> paper2_test_id),
  UNIQUE (tenant_id, paper1_test_id), UNIQUE (tenant_id, paper2_test_id)
);

-- ASM-07 CBT: the paper language chosen on the instructions screen, and which questions were opened (NTA palette states).
ALTER TABLE test_attempts ADD COLUMN language text NOT NULL DEFAULT 'en' CHECK (language IN ('en','hi','te'));
CREATE TABLE attempt_visits (
  attempt_id uuid NOT NULL REFERENCES test_attempts(id) ON DELETE CASCADE,
  question_id text NOT NULL,
  first_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (attempt_id, question_id)
);

-- DBT-01: result of the malware scan for every stored upload (NOT_SCANNED when no scanner is configured).
ALTER TABLE assets ADD COLUMN scan_status text NOT NULL DEFAULT 'NOT_SCANNED' CHECK (scan_status IN ('NOT_SCANNED','CLEAN'));
ALTER TABLE doubt_attachments ADD COLUMN scan_status text NOT NULL DEFAULT 'NOT_SCANNED' CHECK (scan_status IN ('NOT_SCANNED','CLEAN'));
