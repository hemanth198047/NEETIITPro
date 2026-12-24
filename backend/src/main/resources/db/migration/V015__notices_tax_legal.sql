-- Phase 8 follow-up (owner's decisions): admission notices (BIZ-03), tax/GST settings and tax invoices, editable prices,
-- legal notice versions and guardian-consent enforcement for minors.

-- ---- admission notices: drafted by content authors, checked and published by a DIFFERENT approver, always with a source
CREATE TABLE admission_notices (
  id uuid PRIMARY KEY,
  exam text NOT NULL CHECK (exam IN ('NEET_UG','JEE_MAIN','JEE_ADVANCED','COUNSELLING','OTHER')),
  title text NOT NULL CHECK (length(title) BETWEEN 5 AND 160),
  body text NOT NULL CHECK (length(body) BETWEEN 10 AND 4000),
  key_dates jsonb NOT NULL DEFAULT '[]',          -- [{ "label": "...", "date": "YYYY-MM-DD" }], at least one
  source_url text NOT NULL CHECK (source_url ~ '^https://'),
  source_name text NOT NULL,
  official_source boolean NOT NULL,               -- decided by the server from the source's domain, never by the author
  status text NOT NULL CHECK (status IN ('DRAFT','PUBLISHED','WITHDRAWN','REJECTED')) DEFAULT 'DRAFT',
  created_by uuid NOT NULL REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now(),
  checked_by uuid REFERENCES users(id), source_checked_on date, published_at timestamptz,
  expires_at timestamptz,                          -- hidden from learners after this (default: 7 days after the last date)
  closed_by uuid REFERENCES users(id), closed_at timestamptz, closed_reason text,
  CHECK (status <> 'PUBLISHED' OR (checked_by IS NOT NULL AND checked_by <> created_by AND source_checked_on IS NOT NULL))
);
CREATE INDEX admission_notices_live ON admission_notices (status, expires_at);

-- ---- tax set-up, entered and confirmed by the platform admin after professional (CA) advice. Nothing is assumed:
-- NOT_CONFIGURED = documents are receipts that say tax is not set up, and checkout is refused outside development;
-- NOT_REGISTERED = the business confirmed it is not GST-registered: receipts without GST;
-- REGISTERED     = tax invoices with GSTIN, SAC code, rate and CGST+SGST or IGST by place of supply.
CREATE TABLE tax_settings (
  id int PRIMARY KEY CHECK (id = 1),
  mode text NOT NULL CHECK (mode IN ('NOT_CONFIGURED','NOT_REGISTERED','REGISTERED')),
  legal_name text, address text, gstin text, state_code text, sac_code text,
  rate_bp int CHECK (rate_bp BETWEEN 0 AND 2800),         -- basis points: 1800 = 18%
  prices_include_tax boolean NOT NULL DEFAULT true,
  confirmed_by uuid REFERENCES users(id), confirmed_at timestamptz, updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (mode <> 'REGISTERED' OR (gstin IS NOT NULL AND state_code IS NOT NULL AND sac_code IS NOT NULL AND rate_bp IS NOT NULL AND legal_name IS NOT NULL AND address IS NOT NULL))
);
INSERT INTO tax_settings(id, mode) VALUES (1, 'NOT_CONFIGURED');

-- real prices: each plan's price must be confirmed by the platform admin before it can be sold outside development
ALTER TABLE plans ADD COLUMN price_confirmed boolean NOT NULL DEFAULT false;
ALTER TABLE orders ADD COLUMN buyer_state text CHECK (buyer_state ~ '^[0-9]{2}$');   -- GST state code chosen at checkout (place of supply)

-- invoices now record exactly what kind of document was issued and the tax breakdown at that moment
ALTER TABLE invoices ADD COLUMN kind text NOT NULL DEFAULT 'RECEIPT' CHECK (kind IN ('RECEIPT','TAX_INVOICE'));
ALTER TABLE invoices ADD COLUMN taxable_minor int, ADD COLUMN cgst_minor int NOT NULL DEFAULT 0, ADD COLUMN sgst_minor int NOT NULL DEFAULT 0, ADD COLUMN igst_minor int NOT NULL DEFAULT 0;
ALTER TABLE invoices ADD COLUMN supplier jsonb, ADD COLUMN place_of_supply text, ADD COLUMN sac_code text, ADD COLUMN rate_bp int;

-- a refund of a paid order always gets a credit note that mirrors the original document
CREATE SEQUENCE credit_note_number_seq;
CREATE TABLE credit_notes (
  id uuid PRIMARY KEY, refund_id uuid NOT NULL UNIQUE REFERENCES refunds(id), invoice_id uuid NOT NULL REFERENCES invoices(id),
  number text NOT NULL UNIQUE, amount_minor int NOT NULL, taxable_minor int, cgst_minor int NOT NULL DEFAULT 0, sgst_minor int NOT NULL DEFAULT 0, igst_minor int NOT NULL DEFAULT 0,
  issued_at timestamptz NOT NULL DEFAULT now()
);

-- ---- legal notices: the platform admin publishes the reviewed texts (by link) with a version; consents refer to that version
CREATE TABLE legal_notices (
  id bigserial PRIMARY KEY, kind text NOT NULL CHECK (kind IN ('TERMS','PRIVACY','GUARDIAN')), version text NOT NULL CHECK (version ~ '^[A-Za-z0-9._-]{1,40}$'),
  url text NOT NULL CHECK (url ~ '^https://'), summary text NOT NULL, published_by uuid NOT NULL REFERENCES users(id), published_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (kind, version)
);

-- ---- minors: date of birth recorded by the institute admin; used only to decide whether guardian consent is needed
ALTER TABLE users ADD COLUMN date_of_birth date CHECK (date_of_birth > DATE '1900-01-01');
