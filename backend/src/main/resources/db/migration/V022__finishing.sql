-- Update 8: machine-read text of doubt photos for teachers, and the students' AI language-help switch.
ALTER TABLE doubt_attachments ADD COLUMN ocr_text text, ADD COLUMN ocr_at timestamptz;
ALTER TABLE ai_settings ADD COLUMN language_help boolean NOT NULL DEFAULT false;
ALTER TABLE ai_usage DROP CONSTRAINT IF EXISTS ai_usage_feature_check;
ALTER TABLE ai_usage ADD CONSTRAINT ai_usage_feature_check CHECK (feature IN ('TUTOR','DOUBT_ASSIST','PLAN_EXPLAIN','TRANSLATE_DRAFT','QUESTION_DRAFT','LANGUAGE_HELP'));
