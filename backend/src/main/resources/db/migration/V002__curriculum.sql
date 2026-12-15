-- Curriculum, sources and exam-profile registry (CUR-01..CUR-06, SRC-01..SRC-03)
CREATE TABLE sources (
  id text PRIMARY KEY,
  title text NOT NULL,
  url text,
  publisher text NOT NULL,
  exam_code text,
  edition_year int,
  retrieved_on date,
  sha256 text,                       -- NULL when the binary could not be downloaded for hashing
  retrieval_status text NOT NULL CHECK (retrieval_status IN ('RETRIEVED','RETRIEVED_PARTIAL','NOT_RETRIEVED')),
  verification_status text NOT NULL CHECK (verification_status IN ('VERIFIED_OFFICIAL','PARTIAL_OFFICIAL','UNVERIFIED','SECONDARY_ONLY')),
  extraction_notes text,
  human_reviewer text,               -- NULL until a named human approves
  human_reviewed_on date
);
CREATE TABLE exam_profiles (
  id text PRIMARY KEY,               -- e.g. JEE_ADVANCED-2026
  exam_code text NOT NULL CHECK (exam_code IN ('NEET_UG','JEE_MAIN_P1','JEE_ADVANCED')),
  edition_year int NOT NULL,
  status text NOT NULL CHECK (status IN ('DRAFT','VERIFIED')),
  label text NOT NULL,               -- always shows the year; never implies next year's rules
  rules jsonb NOT NULL,
  rules_sha256 text NOT NULL,        -- snapshot hash; attempts store the snapshot itself
  source_ids text[] NOT NULL DEFAULT '{}',
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (exam_code, edition_year)
);
CREATE TABLE concepts (
  code text PRIMARY KEY,             -- platform concept graph, shared across exams
  subject text NOT NULL CHECK (subject IN ('PHYSICS','CHEMISTRY','BIOLOGY','MATHEMATICS')),
  title text NOT NULL
);
CREATE TABLE concept_prerequisites (
  concept_code text NOT NULL REFERENCES concepts(code),
  prerequisite_code text NOT NULL REFERENCES concepts(code),
  PRIMARY KEY (concept_code, prerequisite_code),
  CHECK (concept_code <> prerequisite_code)
);
CREATE TABLE syllabus_nodes (
  id text PRIMARY KEY,
  exam_profile_id text NOT NULL REFERENCES exam_profiles(id),
  parent_id text REFERENCES syllabus_nodes(id),
  level text NOT NULL CHECK (level IN ('SUBJECT','UNIT','CHAPTER','SECTION','TOPIC','CONCEPT','OBJECTIVE')),
  subject text NOT NULL,
  title text NOT NULL,
  ordinal int NOT NULL,
  verification text NOT NULL CHECK (verification IN ('VERIFIED','UNVERIFIED_PARTIAL')),
  source_id text REFERENCES sources(id)
);
CREATE INDEX syllabus_profile_idx ON syllabus_nodes(exam_profile_id);
CREATE TABLE syllabus_concept_map (
  syllabus_node_id text NOT NULL REFERENCES syllabus_nodes(id),
  concept_code text NOT NULL REFERENCES concepts(code),
  PRIMARY KEY (syllabus_node_id, concept_code)
);
