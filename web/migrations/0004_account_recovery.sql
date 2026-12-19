CREATE TABLE account_recovery (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  code_hash TEXT NOT NULL UNIQUE
);
CREATE INDEX posts_by_author ON posts(author_id);
CREATE INDEX replies_by_author ON replies(author_id);
