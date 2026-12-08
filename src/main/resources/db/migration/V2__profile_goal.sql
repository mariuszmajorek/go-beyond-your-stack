-- The catalog goal a profile works towards (one at a time). Goal IDs come from goals.json, which ships
-- with the app, so there is no goals table to reference.
ALTER TABLE profiles ADD COLUMN goal_id TEXT;
