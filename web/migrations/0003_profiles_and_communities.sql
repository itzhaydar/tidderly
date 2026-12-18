ALTER TABLE users ADD COLUMN bio TEXT NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN website TEXT NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN avatar TEXT NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN country TEXT NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN gender TEXT NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN email_verified INTEGER NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN email_verification_required INTEGER NOT NULL DEFAULT 0;

CREATE TABLE verification_tokens (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL UNIQUE,
  sent_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);

CREATE TABLE community_suggestions (
  slug TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  description TEXT NOT NULL,
  author_id TEXT REFERENCES users(id) ON DELETE SET NULL,
  created_at INTEGER NOT NULL
);

CREATE TABLE community_suggestion_votes (
  slug TEXT NOT NULL REFERENCES community_suggestions(slug) ON DELETE CASCADE,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  PRIMARY KEY (slug, user_id)
);

CREATE TRIGGER create_community_after_vote AFTER INSERT ON community_suggestion_votes
WHEN (SELECT COUNT(*) FROM community_suggestion_votes WHERE slug = NEW.slug) >= 10
BEGIN
  INSERT OR IGNORE INTO communities (slug,name,description,theme)
    SELECT slug,name,description,'sky' FROM community_suggestions WHERE slug = NEW.slug;
END;
