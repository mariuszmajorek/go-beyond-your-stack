ALTER TABLE step_evidence
    ADD COLUMN capstone_goal_id TEXT,
    ADD COLUMN capstone_evidence_id TEXT,
    ADD CHECK ((capstone_goal_id IS NULL) = (capstone_evidence_id IS NULL));
