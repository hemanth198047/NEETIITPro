import { execFileSync } from "node:child_process";

// Makes the suite re-runnable: clears learning state for the e2e student (student2@demo) and the parent link used in roles.spec.
// Dev-only: refuses unless E2E_DB_NAME is the local dev database.
export default async function globalSetup() {
  const db = process.env.E2E_DB_NAME ?? "neetiitpro";
  if (!["neetiitpro", "neetiitpro_test"].includes(db) || (process.env.APP_ENV ?? "dev") !== "dev") throw new Error(`Refusing to reset state in database '${db}'`);
  const sql = `
    DELETE FROM test_attempts WHERE user_id = 'b0000000-0000-0000-0000-000000000002';
    DELETE FROM practice_responses WHERE user_id = 'b0000000-0000-0000-0000-000000000002';
    DELETE FROM lesson_progress WHERE user_id = 'b0000000-0000-0000-0000-000000000002';
    DELETE FROM workflow_events WHERE item_type = 'QUESTION' AND item_id IN (SELECT item_id FROM content_items WHERE item_type = 'QUESTION' AND source_note = 'Own notes, e2e');
    DELETE FROM question_versions WHERE question_id IN (SELECT item_id FROM content_items WHERE item_type = 'QUESTION' AND source_note = 'Own notes, e2e');
    DELETE FROM content_items WHERE item_type = 'QUESTION' AND source_note = 'Own notes, e2e';
    DELETE FROM attempt_regrades WHERE attempt_id IN (SELECT id FROM test_attempts WHERE test_id IN (SELECT id FROM tests WHERE title LIKE 'E2E paper %'));
    DELETE FROM attempt_events WHERE attempt_id IN (SELECT id FROM test_attempts WHERE test_id IN (SELECT id FROM tests WHERE title LIKE 'E2E paper %'));
    DELETE FROM attempt_responses WHERE attempt_id IN (SELECT id FROM test_attempts WHERE test_id IN (SELECT id FROM tests WHERE title LIKE 'E2E paper %'));
    DELETE FROM attempt_items WHERE attempt_id IN (SELECT id FROM test_attempts WHERE test_id IN (SELECT id FROM tests WHERE title LIKE 'E2E paper %'));
    DELETE FROM test_attempts WHERE test_id IN (SELECT id FROM tests WHERE title LIKE 'E2E paper %');
    DELETE FROM test_assignments WHERE test_id IN (SELECT id FROM tests WHERE title LIKE 'E2E paper %');
    DELETE FROM tests WHERE title LIKE 'E2E paper %';
    DELETE FROM ai_cache;
    DELETE FROM ai_interactions WHERE user_id = 'b0000000-0000-0000-0000-000000000002';
    DELETE FROM ai_usage WHERE user_id = 'b0000000-0000-0000-0000-000000000002';
    DELETE FROM ai_user_prefs WHERE user_id = 'b0000000-0000-0000-0000-000000000002';
    UPDATE ai_settings SET enabled = false;
    DELETE FROM doubts WHERE student_id = 'b0000000-0000-0000-0000-000000000002';
    DELETE FROM class_sessions WHERE class_id IN (SELECT id FROM classes WHERE name LIKE 'E2E class %');
    DELETE FROM classes WHERE name LIKE 'E2E class %';
    DELETE FROM doubts WHERE title LIKE 'E2E doubt %';
    -- Phase 8 follow-up: credit notes first (they point at refunds and invoices), e2e notices, and the commercial settings back to "not configured"
    DELETE FROM credit_notes WHERE invoice_id IN (SELECT id FROM invoices WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%')));
    DELETE FROM admission_notices WHERE title LIKE 'E2E%';
    DELETE FROM legal_notices WHERE version LIKE 'e2e-%';
    UPDATE tax_settings SET mode = 'NOT_CONFIGURED', legal_name = NULL, address = NULL, gstin = NULL, state_code = NULL, sac_code = NULL, rate_bp = NULL, confirmed_by = NULL, confirmed_at = NULL WHERE id = 1;
    UPDATE plans SET price_confirmed = false, price_minor = CASE id WHEN 'student-monthly' THEN 49900 WHEN 'student-yearly' THEN 399900 WHEN 'family-yearly' THEN 699900 ELSE price_minor END;
    UPDATE users SET date_of_birth = NULL WHERE email LIKE 'e2e-%@demo.neetiitpro.local';
    -- Phase 8: billing and privacy rows of the throwaway accounts (and of accounts erased by the e2e run, whose email no longer matches)
    DELETE FROM subscription_members WHERE student_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM subscriptions WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%')) OR id IN (SELECT subscription_id FROM subscription_members WHERE student_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%')));
    DELETE FROM refunds WHERE order_id IN (SELECT id FROM orders WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%')));
    DELETE FROM invoices WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM orders WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM scholarships WHERE student_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM email_outbox WHERE to_email LIKE 'e2e-%@demo.neetiitpro.local';
    DELETE FROM security_events WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM mfa_challenges WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM mfa_credentials WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM password_resets WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM consents WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM sessions WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM user_roles WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local' OR id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%'));
    DELETE FROM users WHERE id IN (SELECT user_id FROM deletion_requests WHERE reason LIKE 'E2E%');
    DELETE FROM deletion_requests WHERE reason LIKE 'E2E%' OR user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local');
    UPDATE tenants SET entitlement_enforced = false;
    DELETE FROM staff_subjects WHERE user_id = 'b0000000-0000-0000-0000-000000000004'; -- the demo teacher starts every run answering no subject
    DELETE FROM meetings WHERE student_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local');
    DELETE FROM doubts WHERE student_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local');
    DELETE FROM attendance WHERE student_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local');
    DELETE FROM class_members WHERE student_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local');
    DELETE FROM sessions WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local');
    DELETE FROM user_roles WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local');
    DELETE FROM student_profiles WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local');
    DELETE FROM users WHERE email LIKE 'e2e-%@demo.neetiitpro.local';
    DELETE FROM plan_item_history WHERE plan_item_id IN (SELECT id FROM plan_items WHERE user_id = 'b0000000-0000-0000-0000-000000000002');
    DELETE FROM plan_items WHERE user_id = 'b0000000-0000-0000-0000-000000000002';
    DELETE FROM error_notebook WHERE user_id = 'b0000000-0000-0000-0000-000000000002';
    UPDATE student_profiles SET onboarded_at = NULL, accessibility = '{}'::jsonb WHERE user_id = 'b0000000-0000-0000-0000-000000000002';
    DELETE FROM content_feedback WHERE user_id = 'b0000000-0000-0000-0000-000000000002';
    DELETE FROM parent_links WHERE student_id = 'b0000000-0000-0000-0000-000000000002';`;
  execFileSync("psql", ["-h", "localhost", "-U", process.env.DB_USER ?? "neetiitpro", "-d", db, "-v", "ON_ERROR_STOP=1", "-q", "-c", sql],
    { env: { ...process.env, PGPASSWORD: process.env.DB_PASSWORD ?? "neetiitpro_dev_only" }, stdio: "inherit" });
}
