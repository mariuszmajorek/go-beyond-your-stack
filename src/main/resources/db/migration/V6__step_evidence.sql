CREATE TABLE step_evidence (
    profile_id BIGINT NOT NULL REFERENCES profiles(id) ON DELETE CASCADE,
    id TEXT NOT NULL,
    skill_id INTEGER NOT NULL,
    evidence_text TEXT NOT NULL,
    proposed_level SMALLINT CHECK (proposed_level BETWEEN 0 AND 4),
    reason TEXT,
    notice TEXT,
    accepted BOOLEAN,
    self_reported_level SMALLINT CHECK (self_reported_level BETWEEN 0 AND 4),
    position INTEGER NOT NULL,
    PRIMARY KEY (profile_id, id),
    CHECK (
        (proposed_level IS NOT NULL AND reason IS NOT NULL AND notice IS NULL AND self_reported_level IS NULL)
        OR (proposed_level IS NULL AND reason IS NULL AND notice IS NOT NULL AND accepted IS NULL)
    )
);
