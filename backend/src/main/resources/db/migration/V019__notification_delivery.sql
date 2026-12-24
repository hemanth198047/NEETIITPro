-- Background delivery: a row is claimed (SENDING) before anything is sent, so two runs never send it twice,
-- and a failed send is retried a few times before it is marked FAILED.
ALTER TABLE notification_outbox DROP CONSTRAINT IF EXISTS notification_outbox_status_check;
ALTER TABLE notification_outbox ADD CONSTRAINT notification_outbox_status_check CHECK (status IN ('PENDING','SENDING','LOGGED_DEV','SENT','SKIPPED_NO_DEVICE','SKIPPED_PREFERENCE','FAILED'));
ALTER TABLE notification_outbox ADD COLUMN attempts int NOT NULL DEFAULT 0;
ALTER TABLE notification_outbox ADD COLUMN claimed_at timestamptz;
