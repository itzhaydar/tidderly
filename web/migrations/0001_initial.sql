CREATE TABLE users (
  id TEXT PRIMARY KEY,
  email TEXT NOT NULL UNIQUE,
  username TEXT NOT NULL UNIQUE,
  salt TEXT NOT NULL,
  password_hash TEXT NOT NULL
);

CREATE TABLE sessions (
  token_hash TEXT PRIMARY KEY,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  expires_at INTEGER NOT NULL
);
CREATE INDEX sessions_expiry ON sessions(expires_at);

CREATE TABLE auth_limits (
  bucket TEXT PRIMARY KEY,
  hits INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);
CREATE INDEX auth_limits_expiry ON auth_limits(expires_at);

CREATE TABLE communities (
  slug TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  description TEXT NOT NULL,
  theme TEXT NOT NULL
);
CREATE TABLE memberships (
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  community_slug TEXT NOT NULL REFERENCES communities(slug) ON DELETE CASCADE,
  PRIMARY KEY (user_id, community_slug)
);
CREATE INDEX memberships_community ON memberships(community_slug);

CREATE TABLE posts (
  id TEXT PRIMARY KEY,
  author_id TEXT NOT NULL REFERENCES users(id),
  community_slug TEXT NOT NULL REFERENCES communities(slug),
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX posts_recent ON posts(created_at DESC, id DESC);
CREATE INDEX posts_community_recent ON posts(community_slug, created_at DESC, id DESC);

CREATE TABLE replies (
  id TEXT PRIMARY KEY,
  post_id TEXT NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
  author_id TEXT NOT NULL REFERENCES users(id),
  body TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE INDEX replies_post_recent ON replies(post_id, created_at, id);

CREATE TABLE votes (
  post_id TEXT NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  PRIMARY KEY (post_id, user_id)
);

INSERT INTO communities (slug, name, description, theme) VALUES
  ('design', 'Design', 'Share your work, swap feedback, and talk about the details.', 'lilac'),
  ('weekend-club', 'Weekend Club', 'Slow mornings, little adventures, and everything in between.', 'mint'),
  ('reading-room', 'The Reading Room', 'Book recommendations, reading updates, and thoughtful discussion.', 'peach'),
  ('side-projects', 'Side Projects', 'Share what you’re building and find people to build with.', 'sky');
