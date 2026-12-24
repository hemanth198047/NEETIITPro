-- Update 11: the seed now carries the complete syllabus trees (units, chapters, topics) for NEET-UG, JEE Main and JEE Advanced.
-- The earlier seed nodes used other ids (partial demo maps), so they are removed here and the seed loader adds the full trees.
-- Only seed-made nodes go: a profile that has an imported or expert-verified node is left alone.
CREATE TEMP TABLE old_seed_nodes ON COMMIT DROP AS
  SELECT n.id FROM syllabus_nodes n
  WHERE n.exam_profile_id IN ('NEET_UG-2026', 'JEE_MAIN_P1-2026', 'JEE_ADVANCED-2026')
    AND NOT EXISTS (SELECT 1 FROM syllabus_nodes k WHERE k.exam_profile_id = n.exam_profile_id
                    AND (k.imported_by IS NOT NULL OR k.verification = 'VERIFIED'));
DELETE FROM syllabus_concept_map WHERE syllabus_node_id IN (SELECT id FROM old_seed_nodes);
UPDATE syllabus_nodes SET parent_id = NULL WHERE id IN (SELECT id FROM old_seed_nodes);
DELETE FROM syllabus_nodes WHERE id IN (SELECT id FROM old_seed_nodes);
