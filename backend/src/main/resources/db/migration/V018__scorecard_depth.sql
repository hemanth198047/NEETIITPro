-- ASM-05: deeper scorecards. Confidence per test answer (self-report, kept separate from evidence)
-- and the student's own tag for why an answer went wrong.
ALTER TABLE attempt_responses ADD COLUMN confidence text CHECK (confidence IN ('LOW','MEDIUM','HIGH'));

CREATE TABLE attempt_error_causes (
  attempt_id uuid NOT NULL REFERENCES test_attempts(id) ON DELETE CASCADE,
  question_id text NOT NULL,
  cause text NOT NULL CHECK (cause IN ('CONCEPT_GAP','CALCULATION','MISREAD','TIME_PRESSURE','GUESSED','CARELESS','OTHER')),
  note text CHECK (note IS NULL OR length(note) <= 500),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (attempt_id, question_id)
);
