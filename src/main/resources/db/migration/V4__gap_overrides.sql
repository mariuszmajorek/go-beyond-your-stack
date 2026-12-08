-- A person's manual changes to their gaps, at most one per skill. 'added' carries the target level the skill
-- should reach; 'removed' takes the skill out of the gaps. Kept apart from the goal so they survive goal changes.
CREATE TABLE profile_gap_overrides (
    profile_id   BIGINT   NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
    skill_id     INTEGER  NOT NULL,
    kind         TEXT     NOT NULL CHECK (kind IN ('added', 'removed')),
    target_level SMALLINT CHECK (target_level BETWEEN 1 AND 4),
    position     INTEGER  NOT NULL,
    PRIMARY KEY (profile_id, skill_id),
    CHECK ((kind = 'added') = (target_level IS NOT NULL))
);
