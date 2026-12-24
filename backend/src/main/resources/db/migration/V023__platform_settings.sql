-- Update 11: settings the platform admin edits on the Settings page. They override the same names in the env file.
-- Secrets (keys, passwords) are stored sealed with the installation's MFA_ENCRYPTION_KEY (AES-GCM), never in plain text.
CREATE TABLE platform_settings (
  key        text PRIMARY KEY CHECK (key ~ '^[A-Z][A-Z0-9_]{1,62}$'),
  value      text NOT NULL,
  secret     boolean NOT NULL DEFAULT false,
  updated_at timestamptz NOT NULL DEFAULT now(),
  updated_by uuid REFERENCES users(id) ON DELETE SET NULL
);
