-- The learning path's steps, in order. Stored (not recomputed on read) so each step's state can be tracked.
CREATE TABLE path_steps (
    profile_id   BIGINT   NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
    skill_id     INTEGER  NOT NULL,
    from_level   SMALLINT NOT NULL CHECK (from_level BETWEEN 0 AND 4),
    target_level SMALLINT NOT NULL CHECK (target_level BETWEEN 1 AND 4),
    state        TEXT     NOT NULL CHECK (state IN ('open', 'done', 'dropped')),
    position     INTEGER  NOT NULL,
    PRIMARY KEY (profile_id, skill_id)
);
