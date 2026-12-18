export async function getSuggestions(db, user) {
  const { results } = await db.prepare(`
    SELECT s.slug, s.name, s.description, s.created_at,
      (SELECT COUNT(*) FROM community_suggestion_votes WHERE slug = s.slug) AS votes,
      EXISTS(SELECT 1 FROM community_suggestion_votes WHERE slug = s.slug AND user_id = ?) AS voted,
      EXISTS(SELECT 1 FROM communities WHERE slug = s.slug) AS created
    FROM community_suggestions s ORDER BY created, votes DESC, s.created_at DESC LIMIT 100
  `).bind(user.id).all();
  return results;
}

export async function suggest(db, user, name, description, timestamp) {
  const slug = name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
  if (slug.length < 3) return { status: 400, error: 'Include at least three letters or numbers in the community name.' };
  const result = await db.prepare(`
    INSERT OR IGNORE INTO community_suggestions
    SELECT ?, ?, ?, ?, ? WHERE NOT EXISTS (
      SELECT 1 FROM communities WHERE slug = ? OR name = ? COLLATE NOCASE
    )
  `).bind(slug, name, description, user.id, timestamp, slug, name).run();
  return result.meta.changes ? { status: 201, slug } : { status: 409, error: 'This community already exists or has been suggested.' };
}

export async function vote(db, user, slug) {
  const status = db.prepare(`
    SELECT (SELECT COUNT(*) FROM community_suggestion_votes WHERE slug = s.slug) AS votes,
      EXISTS(SELECT 1 FROM communities WHERE slug = s.slug) AS created
    FROM community_suggestions s WHERE slug = ?
  `).bind(slug);
  const [, data] = await db.batch([
    db.prepare(`
      INSERT OR IGNORE INTO community_suggestion_votes (slug,user_id)
      SELECT slug, ? FROM community_suggestions WHERE slug = ?
        AND NOT EXISTS (SELECT 1 FROM communities WHERE slug = ?)
    `).bind(user.id, slug, slug),
    status
  ]);
  return data.results[0];
}
