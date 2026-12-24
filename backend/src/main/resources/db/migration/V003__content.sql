-- Content items with immutable versions and a review workflow (CNT-01..CNT-08)
CREATE TABLE content_items (
  item_type text NOT NULL CHECK (item_type IN ('LESSON','QUESTION','FIGURE')),
  item_id text NOT NULL,
  tenant_id uuid REFERENCES tenants(id),       -- NULL = global platform content
  subject text NOT NULL,
  concept_code text REFERENCES concepts(code),
  latest_version int NOT NULL,
  published_version int,                       -- version students see (if any)
  workflow_state text NOT NULL CHECK (workflow_state IN ('DRAFT','IN_REVIEW','CHANGES_REQUESTED','APPROVED','PUBLISHED','PUBLISHED_DEMO','RETIRED')),
  academic_status text NOT NULL CHECK (academic_status IN ('DEMO_REVIEW_PENDING','HUMAN_REVIEWED','NOT_REVIEWED')),
  author_id uuid REFERENCES users(id),
  author_label text NOT NULL,
  license text NOT NULL,
  rights_status text NOT NULL CHECK (rights_status IN ('ORIGINAL','LICENSED','UNRESOLVED')),
  row_version int NOT NULL DEFAULT 0,          -- optimistic concurrency
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (item_type, item_id)
);
CREATE TABLE lesson_versions (
  lesson_id text NOT NULL,
  version int NOT NULL,
  language text NOT NULL DEFAULT 'en',
  title text NOT NULL,
  body jsonb NOT NULL,
  content_sha256 text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (lesson_id, version)
);
CREATE TABLE question_versions (
  question_id text NOT NULL,
  version int NOT NULL,
  qtype text NOT NULL CHECK (qtype IN ('SINGLE','MULTI','NUMERIC')),
  stem text NOT NULL,
  options jsonb,                 -- [{id,text,whyWrong}]
  answer_key jsonb NOT NULL,     -- never sent to clients before release
  hints jsonb NOT NULL DEFAULT '[]',
  solution text NOT NULL,
  difficulty int NOT NULL CHECK (difficulty BETWEEN 1 AND 5),
  expected_time_sec int NOT NULL,
  cognitive_level text NOT NULL,
  content_sha256 text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (question_id, version)
);
CREATE TABLE figures (
  figure_id text PRIMARY KEY,
  title text NOT NULL,
  svg text NOT NULL,
  alt_text text NOT NULL,
  caption text NOT NULL,
  units_note text,
  attribution text NOT NULL,
  license text NOT NULL,
  generator text NOT NULL        -- provenance: script that produced the exact SVG
);
CREATE TABLE workflow_events (
  id bigserial PRIMARY KEY,
  item_type text NOT NULL,
  item_id text NOT NULL,
  version int NOT NULL,
  from_state text NOT NULL,
  to_state text NOT NULL,
  actor_id uuid REFERENCES users(id),
  comment text,
  at timestamptz NOT NULL DEFAULT now()
);
