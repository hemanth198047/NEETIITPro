-- Learning engine (26 Dec 2026): skills and misconceptions that questions are tagged with, so a student's wrong answers can be
-- turned into a diagnosis ("you are mixing up X; fix Y first"), and the error notebook can tell fixed mistakes from open ones.
CREATE TABLE skills (
  code text PRIMARY KEY CHECK (code ~ '^[A-Z][A-Z0-9_]*(\.[A-Z0-9_]+)+$'),
  concept_code text NOT NULL REFERENCES concepts(code),
  title text NOT NULL,
  learn_lesson_id text,          -- where this skill is taught (concept builder lesson) and the section within it
  learn_section text,
  ordinal int NOT NULL DEFAULT 0
);
CREATE TABLE misconceptions (
  code text PRIMARY KEY CHECK (code ~ '^[A-Z][A-Z0-9_]*(\.[A-Z0-9_]+)+$'),
  concept_code text NOT NULL REFERENCES concepts(code),
  skill_code text REFERENCES skills(code),
  title text NOT NULL,           -- what the student believes, in plain words
  fix text NOT NULL,             -- the correct idea, in one or two sentences
  learn_lesson_id text,
  learn_section text
);
ALTER TABLE question_versions ADD COLUMN skills text[] NOT NULL DEFAULT '{}';
ALTER TABLE question_versions ADD COLUMN diagnostic boolean NOT NULL DEFAULT false;
CREATE INDEX question_versions_skills ON question_versions USING gin (skills);

-- The existing error notebook (V009) is the mistake journal: wrong answers arrive automatically; resolved_at is set when the student
-- later answers the same question correctly in practice, so "redo my mistakes" can serve the open ones.
ALTER TABLE error_notebook ADD COLUMN resolved_at timestamptz;
CREATE INDEX error_notebook_open ON error_notebook (user_id, created_at DESC) WHERE resolved_at IS NULL;
