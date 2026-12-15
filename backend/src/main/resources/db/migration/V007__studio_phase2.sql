-- Phase 2: rights workflow, learner feedback/errata, localization scaffold, glossary.
ALTER TABLE content_items DROP CONSTRAINT IF EXISTS content_items_rights_status_check;
ALTER TABLE content_items ADD CONSTRAINT content_items_rights_status_check
  CHECK (rights_status IN ('ORIGINAL','LICENSED','UNRESOLVED','ATTESTED_PENDING_REVIEW','REJECTED'));
ALTER TABLE content_items ADD COLUMN rights_note text;
ALTER TABLE content_items ADD COLUMN source_note text;

CREATE TABLE content_feedback (
  id bigserial PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES tenants(id),
  user_id uuid NOT NULL REFERENCES users(id),
  item_type text NOT NULL CHECK (item_type IN ('LESSON','QUESTION')),
  item_id text NOT NULL,
  item_version int NOT NULL,
  category text NOT NULL CHECK (category IN ('INCORRECT_ANSWER','INCORRECT_EXPLANATION','UNCLEAR','TYPO','OTHER')),
  message text NOT NULL CHECK (char_length(message) BETWEEN 10 AND 2000),
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','ACKNOWLEDGED','FIXED','DISMISSED')),
  resolution_note text,
  resolved_by uuid REFERENCES users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  resolved_at timestamptz
);
CREATE INDEX content_feedback_item ON content_feedback (item_type, item_id, status);
CREATE INDEX content_feedback_user ON content_feedback (user_id, created_at);

CREATE TABLE languages (
  code text PRIMARY KEY,
  name text NOT NULL,
  native_name text NOT NULL,
  enabled boolean NOT NULL DEFAULT true
);
INSERT INTO languages(code, name, native_name) VALUES ('en','English','English'), ('hi','Hindi','हिन्दी'), ('te','Telugu','తెలుగు');

CREATE TABLE lesson_translations (
  lesson_id text NOT NULL,
  language text NOT NULL REFERENCES languages(code),
  source_version int NOT NULL,
  title text NOT NULL,
  body jsonb NOT NULL,
  origin text NOT NULL CHECK (origin IN ('HUMAN','MACHINE_ASSISTED')),
  status text NOT NULL CHECK (status IN ('DRAFT','IN_REVIEW','APPROVED')),
  translator_id uuid NOT NULL REFERENCES users(id),
  reviewer_id uuid REFERENCES users(id),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (lesson_id, language)
);

CREATE TABLE glossary_terms (
  id bigserial PRIMARY KEY,
  term_en text NOT NULL,
  language text NOT NULL REFERENCES languages(code),
  term_local text NOT NULL,
  note text,
  status text NOT NULL DEFAULT 'PROPOSED' CHECK (status IN ('PROPOSED','APPROVED')),
  created_by uuid NOT NULL REFERENCES users(id),
  approved_by uuid REFERENCES users(id),
  UNIQUE (term_en, language)
);
