-- A goal the person described in their own words, mapped onto the skill graph by Claude and applied after review:
-- its name here, its required skills in profile_goal_requirements. A profile has one goal at a time, so a catalog
-- goal (goal_id) and a free-text goal never coexist.
ALTER TABLE profiles ADD COLUMN free_text_goal_name TEXT;
ALTER TABLE profiles ADD CONSTRAINT profiles_one_goal CHECK (goal_id IS NULL OR free_text_goal_name IS NULL);

CREATE TABLE profile_goal_requirements (
    profile_id   BIGINT   NOT NULL REFERENCES profiles (id) ON DELETE CASCADE,
    skill_id     INTEGER  NOT NULL,
    target_level SMALLINT NOT NULL CHECK (target_level BETWEEN 1 AND 4),
    position     INTEGER  NOT NULL,
    PRIMARY KEY (profile_id, skill_id)
);
