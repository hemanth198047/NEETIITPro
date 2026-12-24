-- 'VERIFIED' must mean a named human approved the node. Extracted-from-official-text-but-unreviewed is a separate, weaker state.
ALTER TABLE syllabus_nodes DROP CONSTRAINT IF EXISTS syllabus_nodes_verification_check;
ALTER TABLE syllabus_nodes ADD CONSTRAINT syllabus_nodes_verification_check
  CHECK (verification IN ('VERIFIED','EXTRACTED_PENDING_REVIEW','UNVERIFIED_PARTIAL'));
-- Nothing has been human-reviewed yet: downgrade any existing VERIFIED node accordingly.
UPDATE syllabus_nodes SET verification = 'EXTRACTED_PENDING_REVIEW' WHERE verification = 'VERIFIED';
