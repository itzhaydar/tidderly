CREATE TABLE mingle_tickets (
  user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  token_hash TEXT NOT NULL UNIQUE,
  expires_at INTEGER NOT NULL
);
CREATE INDEX mingle_tickets_expiry ON mingle_tickets(expires_at);

CREATE TABLE mingle_blocks (
  blocker_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  blocked_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (blocker_id, blocked_id),
  CHECK (blocker_id <> blocked_id)
);
CREATE INDEX mingle_blocks_reverse ON mingle_blocks(blocked_id, blocker_id);

CREATE TABLE mingle_reports (
  match_id TEXT NOT NULL,
  reporter_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  reported_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  reason TEXT NOT NULL CHECK (reason IN ('harassment', 'sexual-content', 'threats', 'spam', 'other')),
  details TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  PRIMARY KEY (match_id, reporter_id),
  CHECK (reporter_id <> reported_id)
);
