CREATE TABLE profiles (
    id          BIGSERIAL PRIMARY KEY,
    name        TEXT        NOT NULL CHECK (length(trim(name)) > 0),
    total_years INTEGER     CHECK (total_years >= 0),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE profile_skills (
    profile_id BIGINT   NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
    skill_id   INTEGER  NOT NULL,
    level      SMALLINT NOT NULL CHECK (level BETWEEN 0 AND 4),
    years      INTEGER  NOT NULL CHECK (years >= 0),
    position   INTEGER  NOT NULL,
    PRIMARY KEY (profile_id, skill_id)
);
