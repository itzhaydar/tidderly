import { mingleTransport } from './mingle-access.js';
import { getPublicProfile, privateColumns, saveProfile, validateProfile } from './profile-store.js';
import { getSuggestions, suggest, vote } from './community-suggestions.js';
export { MingleRoom } from './mingle-room.js';

const encoder = new TextEncoder();
const cookieName = 'tidderly_session';
const sessionLifetime = 14 * 24 * 60 * 60;


class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

function json(data, status = 200, headers = {}) {
  return Response.json(data, {
    status,
    headers: { 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff', ...headers }
  });
}

async function readJson(request, maxPayload = 16_384) {
  if (request.headers.get('Content-Type')?.split(';')[0].trim() !== 'application/json') {
    throw new ApiError(415, 'Send an application/json request.');
  }
  const reader = request.body?.getReader();
  if (!reader) throw new ApiError(400, 'Request body is required.');
  let size = 0;
  let value = '';
  const decoder = new TextDecoder();
  try {
    for (;;) {
      const part = await reader.read();
      if (part.done) break;
      size += part.value.byteLength;
      if (size > maxPayload) {
        await reader.cancel();
        throw new ApiError(413, 'Request is too large.');
      }
      value += decoder.decode(part.value, { stream: true });
    }
    const parsed = JSON.parse(value + decoder.decode());
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) throw new Error();
    return parsed;
  } catch (error) {
    if (error instanceof ApiError) throw error;
    throw new ApiError(400, 'Invalid JSON.');
  } finally {
    reader.releaseLock();
  }
}

function field(input, name, min, max) {
  const value = typeof input[name] === 'string' ? input[name].trim() : '';
  if (value.length < min || value.length > max) {
    throw new ApiError(400, `${name[0].toUpperCase() + name.slice(1)} must be ${min}–${max} characters.`);
  }
  return value;
}

const hex = bytes => Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('');
const random = size => hex(crypto.getRandomValues(new Uint8Array(size)));
const digest = async value => hex(new Uint8Array(await crypto.subtle.digest('SHA-256', encoder.encode(value))));
const now = () => Math.floor(Date.now() / 1000);

async function passwordHash(password, salt) {
  const key = await crypto.subtle.importKey('raw', encoder.encode(password), 'PBKDF2', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits({
    name: 'PBKDF2', hash: 'SHA-256', salt: encoder.encode(salt), iterations: 100_000
  }, key, 256);
  return hex(new Uint8Array(bits));
}

function equalHash(a, b) {
  let difference = a.length ^ b.length;
  for (let i = 0; i < a.length; i++) difference |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return difference === 0;
}

function sessionToken(request) {
  return request.headers.get('Cookie')?.match(/(?:^|;\s*)tidderly_session=([a-f0-9]{64})(?:;|$)/)?.[1];
}

function cookie(token, age, request) {
  const secure = new URL(request.url).protocol === 'https:' ? '; Secure' : '';
  return `${cookieName}=${token}; Path=/; Max-Age=${age}; HttpOnly; SameSite=Lax${secure}`;
}

async function currentUser(request, db) {
  const token = sessionToken(request);
  if (!token) return null;
  return db.prepare(`
    SELECT ${privateColumns}
    FROM sessions JOIN users ON users.id = sessions.user_id
    WHERE sessions.token_hash = ? AND sessions.expires_at > ?
  `).bind(await digest(token), now()).first();
}

async function authLimit(db, key, limit) {
  const timestamp = now();
  const bucket = await digest(key);
  const row = await db.prepare(`
    INSERT INTO auth_limits (bucket, hits, expires_at) VALUES (?, 1, ?)
    ON CONFLICT(bucket) DO UPDATE SET
      hits = CASE WHEN expires_at <= ? THEN 1 ELSE MIN(hits + 1, ?) END,
      expires_at = CASE WHEN expires_at <= ? THEN excluded.expires_at ELSE expires_at END
    RETURNING hits
  `).bind(bucket, timestamp + 300, timestamp, limit + 1, timestamp).first();
  if (row.hits > limit) throw new ApiError(429, 'Too many attempts. Try again in a few minutes.');
}

async function authenticate(request, db, signup) {
  const data = await readJson(request);
  // Older clients may still have the email-based sign-in form open.
  const legacy = !signup && data.username === undefined && typeof data.email === 'string';
  const username = legacy ? '' : field(data, 'username', 3, 24).toLowerCase();
  if (!legacy && !/^[a-z0-9_]+$/.test(username)) throw new ApiError(400, 'Use letters, numbers, or underscores in your username.');
  const email = signup || legacy ? field(data, 'email', 3, 254).toLowerCase() : '';
  if ((signup || legacy) && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new ApiError(400, 'Enter a valid email address.');
  const password = typeof data.password === 'string' ? data.password : '';
  if (password.length < (signup ? 12 : 1) || password.length > 128) {
    throw new ApiError(400, signup ? 'Use a password between 12 and 128 characters.' : 'Enter your password.');
  }
  const ip = request.headers.get('CF-Connecting-IP') || 'local';
  if (signup) {
    await authLimit(db, 'signup:' + ip, 8);
  } else {
    await authLimit(db, 'signin-source:' + ip, 80);
    await authLimit(db, 'signin:' + (legacy ? email : username), 8);
  }
  const token = random(32);
  const tokenHash = await digest(token);
  const timestamp = now();
  const oldToken = sessionToken(request);
  const oldHash = oldToken ? await digest(oldToken) : '';
  let id;
  let verifiedHash;
  const writes = [];
  if (signup) {
    id = crypto.randomUUID();
    const salt = random(16);
    verifiedHash = await passwordHash(password, salt);
    writes.push(db.prepare(
      'INSERT INTO users (id, email, username, salt, password_hash) VALUES (?, ?, ?, ?, ?)'
    ).bind(id, email, username, salt, verifiedHash));
  } else {
    const record = await db.prepare('SELECT id, salt, password_hash FROM users WHERE ' + (legacy ? 'email' : 'username') + ' = ?')
      .bind(legacy ? email : username).first();
    const calculated = await passwordHash(password, record?.salt || '0'.repeat(32));
    if (legacy && (!record || !equalHash(calculated, record.password_hash))) throw new ApiError(401, 'Email or password is incorrect.');
    if (!record) throw new ApiError(401, 'Username does not exist.');
    if (!legacy && !equalHash(calculated, record.password_hash)) throw new ApiError(401, 'Incorrect password.');
    id = record.id;
    verifiedHash = record.password_hash;
  }
  writes.push(
    db.prepare('DELETE FROM sessions WHERE expires_at <= ?').bind(timestamp),
    db.prepare('DELETE FROM auth_limits WHERE expires_at <= ?').bind(timestamp),
    db.prepare('DELETE FROM sessions WHERE token_hash = ?').bind(oldHash),
    db.prepare(`INSERT INTO sessions (token_hash, user_id, expires_at)
      SELECT ?, id, ? FROM users WHERE id = ? AND password_hash = ?`).bind(tokenHash, timestamp + sessionLifetime, id, verifiedHash)
  );
  try {
    const result = await db.batch(writes);
    if (!result.at(-1).meta.changes) throw new ApiError(401, 'Your password changed. Sign in again.');
  } catch (error) {
    if (signup && String(error).includes('UNIQUE constraint failed: users.email')) throw new ApiError(409, 'Email already in use.');
    if (signup && String(error).includes('UNIQUE constraint failed: users.username')) throw new ApiError(409, 'Username taken.');
    throw error;
  }
  const user = await db.prepare(`SELECT ${privateColumns} FROM users WHERE id = ?`).bind(id).first();
  return json({ user }, signup ? 201 : 200, { 'Set-Cookie': cookie(token, sessionLifetime, request) });
}

function passwordInput(input, key, min) {
  const password = input[key];
  if (typeof password !== 'string' || password.length < min || password.length > 128) {
    throw new ApiError(400, min > 1 ? 'Use a password between 12 and 128 characters.' : 'Enter your password.');
  }
  return password;
}

async function requirePassword(db, user, input) {
  const password = passwordInput(input, 'password', 1);
  await authLimit(db, 'account-security:' + user.id, 8);
  const record = await db.prepare('SELECT salt, password_hash FROM users WHERE id = ?').bind(user.id).first();
  const hash = await passwordHash(password, record?.salt || '0'.repeat(32));
  if (!record || !equalHash(hash, record.password_hash)) throw new ApiError(403, 'Incorrect password.');
  await db.prepare('DELETE FROM auth_limits WHERE bucket = ?').bind(await digest('account-security:' + user.id)).run();
  return record.password_hash;
}

async function createRecovery(request, db, user) {
  const hash = await requirePassword(db, user, await readJson(request));
  const code = random(24);
  const result = await db.prepare(`
    INSERT INTO account_recovery (user_id, code_hash)
    SELECT id, ? FROM users WHERE id = ? AND password_hash = ?
    ON CONFLICT(user_id) DO UPDATE SET code_hash = excluded.code_hash
  `).bind(await digest(code), user.id, hash).run();
  if (!result.meta.changes) throw new ApiError(409, 'Your password changed. Try again.');
  return json({ code: code.toUpperCase().match(/.{8}/g).join('-') }, 201);
}

async function revokeMingle(env, userId) {
  try {
    await env.MINGLE.getByName('matchmaking').fetch(new Request('https://mingle.internal/revoke', {
      method: 'POST', headers: { 'X-Mingle-User': userId }
    }));
  } catch (error) {
    console.error('Could not close a Mingle socket after revoking sessions', error);
  }
}

async function recoverAccount(request, db, env) {
  const input = await readJson(request);
  const username = field(input, 'username', 3, 24).toLowerCase();
  const password = passwordInput(input, 'newPassword', 12);
  const code = typeof input.code === 'string' ? input.code.toLowerCase().replace(/[ -]/g, '') : '';
  await authLimit(db, 'recover-source:' + (request.headers.get('CF-Connecting-IP') || 'local'), 50);
  await authLimit(db, 'recover:' + username, 8);
  if (!/^[0-9a-f]{48}$/.test(code)) throw new ApiError(400, 'Enter the recovery code you saved.');
  const hash = await digest(code);
  const salt = random(16);
  const key = 'SELECT r.user_id FROM account_recovery r JOIN users u ON u.id = r.user_id WHERE r.code_hash = ? AND u.username = ?';
  const [changed] = await db.batch([
    db.prepare(`UPDATE users SET salt = ?, password_hash = ? WHERE id = (${key}) RETURNING id`)
      .bind(salt, await passwordHash(password, salt), hash, username),
    db.prepare(`DELETE FROM sessions WHERE user_id = (${key})`).bind(hash, username),
    db.prepare(`DELETE FROM mingle_tickets WHERE user_id = (${key})`).bind(hash, username),
    db.prepare(`DELETE FROM account_recovery WHERE user_id = (${key})`).bind(hash, username)
  ]);
  if (!changed.results[0]) throw new ApiError(400, 'Username or recovery code is incorrect.');
  await revokeMingle(env, changed.results[0].id);
  return json({ reset: true });
}

async function deleteAccount(request, db, user, env) {
  const input = await readJson(request);
  if (input.confirm !== user.username) throw new ApiError(400, 'Type your username to confirm deletion.');
  const hash = await requirePassword(db, user, input);
  const owner = 'SELECT id FROM users WHERE id = ? AND password_hash = ?';
  const result = await db.batch([
    db.prepare(`DELETE FROM replies WHERE author_id = (${owner})`).bind(user.id, hash),
    db.prepare(`DELETE FROM posts WHERE author_id = (${owner})`).bind(user.id, hash),
    db.prepare(`DELETE FROM community_suggestions WHERE author_id = (${owner})
      AND NOT EXISTS (SELECT 1 FROM communities c WHERE c.slug = community_suggestions.slug)`).bind(user.id, hash),
    db.prepare('DELETE FROM users WHERE id = ? AND password_hash = ?').bind(user.id, hash)
  ]);
  if (!result.at(-1).meta.changes) throw new ApiError(409, 'Your password changed. Try again.');
  await revokeMingle(env, user.id);
  return json({ user: null }, 200, { 'Set-Cookie': cookie('', 0, request) });
}

const communityColumns = `c.*,
  (SELECT COUNT(*) FROM memberships WHERE community_slug = c.slug) AS members,
  EXISTS(SELECT 1 FROM memberships WHERE community_slug = c.slug AND user_id = ?) AS joined`;
const postColumns = `p.id, p.title, p.body, p.created_at, u.username AS author,
  c.slug AS community_slug, c.name AS community_name, c.theme,
  (SELECT COUNT(*) FROM votes WHERE post_id = p.id) AS votes,
  (SELECT COUNT(*) FROM replies WHERE post_id = p.id) AS replies,
  EXISTS(SELECT 1 FROM votes WHERE post_id = p.id AND user_id = ?) AS voted`;
const postTables = 'FROM posts p JOIN users u ON u.id = p.author_id JOIN communities c ON c.slug = p.community_slug';

function pageOffset(url) {
  const value = url.searchParams.get('offset') || '0';
  if (!/^\d{1,7}$/.test(value)) throw new ApiError(400, 'Invalid page offset.');
  return Number(value);
}

function pageOf(rows, offset) {
  return { items: rows.slice(0, 20), next: rows.length > 20 ? offset + 20 : null };
}

async function posts(db, user, url) {
  const community = url.searchParams.get('community');
  const following = url.searchParams.get('feed') === 'following';
  const offset = pageOffset(url);
  const { results } = await db.prepare(`
    SELECT ${postColumns} ${postTables}
    WHERE (? IS NULL OR c.slug = ?) AND (? = 0 OR EXISTS (
      SELECT 1 FROM memberships WHERE community_slug = c.slug AND user_id = ?
    ))
    ORDER BY p.created_at DESC, p.id DESC LIMIT 21 OFFSET ?
  `).bind(user.id, community, community, Number(following), user.id, offset).all();
  return json(pageOf(results, offset));
}

async function createPost(request, db, user) {
  const data = await readJson(request);
  const community = field(data, 'community', 1, 50);
  const title = field(data, 'title', 1, 120);
  const body = field(data, 'body', 1, 3000);
  const id = crypto.randomUUID();
  const result = await db.prepare(`
    INSERT INTO posts (id, author_id, community_slug, title, body, created_at)
    SELECT ?, ?, community_slug, ?, ?, ? FROM memberships WHERE user_id = ? AND community_slug = ?
  `).bind(id, user.id, title, body, now(), user.id, community).run();
  if (!result.meta.changes) throw new ApiError(403, 'Join this community before posting.');
  return json({ id }, 201);
}

async function communityRoute(db, user, slug, action, method) {
  const community = await db.prepare(`SELECT ${communityColumns} FROM communities c WHERE c.slug = ?`).bind(user.id, slug).first();
  if (!community) throw new ApiError(404, 'Community not found.');
  if (!action && method === 'GET') return json({ community });
  if (action === 'membership' && method === 'PUT') {
    await db.prepare('INSERT OR IGNORE INTO memberships VALUES (?, ?)').bind(user.id, slug).run();
    return json({ joined: true });
  }
  if (action === 'membership' && method === 'DELETE') {
    await db.prepare('DELETE FROM memberships WHERE user_id = ? AND community_slug = ?').bind(user.id, slug).run();
    return json({ joined: false });
  }
  throw new ApiError(405, 'Method not allowed.');
}

async function postRoute(request, url, db, user, id, action, replyId) {
  const post = await db.prepare(`SELECT ${postColumns} ${postTables} WHERE p.id = ?`).bind(user.id, id).first();
  if (replyId && action !== 'replies') throw new ApiError(404, 'Page not found.');
  if (!post) throw new ApiError(404, 'Post not found.');
  const { method } = request;
  if (!action && method === 'GET') return json({ post });
  if (!action && (method === 'PATCH' || method === 'DELETE')) {
    if (post.author !== user.username) throw new ApiError(403, 'You can only change your own posts.');
    if (method === 'DELETE') {
      const result = await db.prepare('DELETE FROM posts WHERE id = ? AND author_id = ?').bind(id, user.id).run();
      if (!result.meta.changes) throw new ApiError(404, 'Post not found.');
      return json({ deleted: true });
    }
    const data = await readJson(request);
    const result = await db.prepare('UPDATE posts SET title = ?, body = ? WHERE id = ? AND author_id = ?')
      .bind(field(data, 'title', 1, 120), field(data, 'body', 1, 3000), id, user.id).run();
    if (!result.meta.changes) throw new ApiError(404, 'Post not found.');
    return json({ updated: true });
  }
  if (action === 'replies' && replyId) {
    if (method !== 'PATCH' && method !== 'DELETE') throw new ApiError(405, 'Method not allowed.');
    const reply = await db.prepare('SELECT author_id FROM replies WHERE id = ? AND post_id = ?').bind(replyId, id).first();
    if (!reply) throw new ApiError(404, 'Reply not found.');
    if (reply.author_id !== user.id) throw new ApiError(403, 'You can only change your own replies.');
    const result = method === 'DELETE'
      ? await db.prepare('DELETE FROM replies WHERE id = ? AND post_id = ? AND author_id = ?').bind(replyId, id, user.id).run()
      : await db.prepare('UPDATE replies SET body = ? WHERE id = ? AND post_id = ? AND author_id = ?')
        .bind(field(await readJson(request), 'body', 1, 1000), replyId, id, user.id).run();
    if (!result.meta.changes) throw new ApiError(404, 'Reply not found.');
    return json(method === 'DELETE' ? { deleted: true } : { updated: true });
  }

  if (action === 'replies' && method === 'GET') {
    const offset = pageOffset(url);
    const { results } = await db.prepare(`
      SELECT r.id, r.body, r.created_at, u.username AS author
      FROM replies r JOIN users u ON u.id = r.author_id
      WHERE r.post_id = ? ORDER BY r.created_at, r.id LIMIT 21 OFFSET ?
    `).bind(id, offset).all();
    return json(pageOf(results, offset));
  }
  if (action === 'replies' && method === 'POST') {
    if (!user.bio) throw new ApiError(403, 'Add a bio to your profile before replying.');
    const body = field(await readJson(request), 'body', 1, 1000);
    const reply = { id: crypto.randomUUID(), body, created_at: now(), author: user.username };
    const result = await db.prepare(`
      INSERT INTO replies (id, post_id, author_id, body, created_at)
      SELECT ?, ?, ?, ?, ? FROM memberships WHERE user_id = ? AND community_slug = ?
    `).bind(reply.id, id, user.id, body, reply.created_at, user.id, post.community_slug).run();
    if (!result.meta.changes) throw new ApiError(403, 'Join this community before replying.');
    return json({ reply }, 201);
  }
  if (action === 'vote' && ['PUT', 'DELETE'].includes(method)) {
    const sql = method === 'PUT' ? 'INSERT OR IGNORE INTO votes VALUES (?, ?)' : 'DELETE FROM votes WHERE post_id = ? AND user_id = ?';
    await db.prepare(sql).bind(id, user.id).run();
    return json({ voted: method === 'PUT' });
  }
  throw new ApiError(405, 'Method not allowed.');
}

async function mingleTicket(db, user, url, env) {
  if (!user.country || !user.gender) throw new ApiError(403, 'Choose your country and gender in your profile before using Mingle.');
  await authLimit(db, 'mingle-ticket:' + user.id, 30);
  let transport;
  try {
    transport = await mingleTransport(env);
  } catch (error) {
    console.error('Mingle TURN configuration failed', error);
    throw new ApiError(503, 'Mingle is temporarily unavailable. Try again shortly.');
  }
  const token = random(32);
  const timestamp = now();
  await db.batch([
    db.prepare('DELETE FROM mingle_tickets WHERE expires_at <= ?').bind(timestamp),
    db.prepare('INSERT OR REPLACE INTO mingle_tickets VALUES (?, ?, ?)').bind(user.id, await digest(token), timestamp + 45)
  ]);
  const socket = new URL('/api/mingle/socket', url.origin);
  socket.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
  socket.searchParams.set('ticket', token);
  return json({ socketUrl: socket.href, ...transport });
}

async function mingleSocket(request, url, db, env) {
  if (request.headers.get('Upgrade')?.toLowerCase() !== 'websocket') return json({ error: 'WebSocket required.' }, 426);
  const origin = request.headers.get('Origin');
  if (origin !== url.origin && origin !== env.APP_ORIGIN) throw new ApiError(403, 'Origin not allowed.');
  const token = url.searchParams.get('ticket');
  if (!/^[a-f0-9]{64}$/.test(token || '')) throw new ApiError(401, 'Invalid Mingle ticket.');
  const ticket = await db.prepare('DELETE FROM mingle_tickets WHERE token_hash = ? AND expires_at > ? RETURNING user_id')
    .bind(await digest(token), now()).first();
  if (!ticket) throw new ApiError(401, 'Mingle ticket expired.');
  const user = await db.prepare('SELECT country, gender FROM users WHERE id = ?').bind(ticket.user_id).first();
  if (!user?.country || !user.gender) throw new ApiError(403, 'Complete your Mingle profile first.');
  const headers = new Headers({ Upgrade: 'websocket', 'X-Mingle-User': ticket.user_id, 'X-Mingle-Country': user.country, 'X-Mingle-Gender': user.gender });
  return env.MINGLE.getByName('matchmaking').fetch(new Request('https://mingle.internal/socket', { headers }));
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const { pathname } = url;
    const { method } = request;
    const db = env.DB;
    try {
      if (method !== 'GET') {
        const origin = request.headers.get('Origin');
        if (origin !== url.origin && origin !== env.APP_ORIGIN) throw new ApiError(403, 'Origin not allowed.');
      }
      if (pathname === '/api/signup' && method === 'POST') return await authenticate(request, db, true);
      if (pathname === '/api/signin' && method === 'POST') return await authenticate(request, db, false);
      if (pathname === '/api/recover' && method === 'POST') return await recoverAccount(request, db, env);
      if (pathname === '/api/signout' && method === 'POST') {
        const token = sessionToken(request);
        if (token) await db.prepare('DELETE FROM sessions WHERE token_hash = ?').bind(await digest(token)).run();
        return json({ user: null }, 200, { 'Set-Cookie': cookie('', 0, request) });
      }
      if (pathname === '/api/mingle/socket' && method === 'GET') return await mingleSocket(request, url, db, env);
      const publicProfile = pathname.match(/^\/api\/profiles\/([a-z0-9_]{3,24})$/);
      if (publicProfile && method === 'GET') {
        const profile = await getPublicProfile(db, publicProfile[1]);
        if (!profile) throw new ApiError(404, 'Profile not found.');
        return json({ profile });
      }
      const user = await currentUser(request, db);
      if (pathname === '/api/session' && method === 'GET') return json({ user });
      if (!user) throw new ApiError(401, 'Sign in to continue.');
      if (pathname === '/api/account/recovery' && method === 'POST') return await createRecovery(request, db, user);
      if (pathname === '/api/account' && method === 'DELETE') return await deleteAccount(request, db, user, env);
      if (pathname === '/api/profile' && method === 'PUT') {
        const result = validateProfile(await readJson(request, 103_000));
        if (result.error) throw new ApiError(400, result.error);
        return json({ user: await saveProfile(db, user, result.profile) });
      }
      if (pathname === '/api/suggestions' && method === 'GET') return json({ suggestions: await getSuggestions(db, user) });
      if (pathname === '/api/suggestions' && method === 'POST') {
        const input = await readJson(request);
        const result = await suggest(db, user, field(input, 'name', 3, 45), field(input, 'description', 10, 260), now());
        return json(result, result.status);
      }
      const proposal = pathname.match(/^\/api\/suggestions\/([a-z0-9-]+)\/vote$/);
      if (proposal && method === 'PUT') {
        const result = await vote(db, user, proposal[1]);
        if (!result) throw new ApiError(404, 'Suggestion not found.');
        return json(result);
      }
      if (pathname === '/api/mingle/ticket' && method === 'POST') return await mingleTicket(db, user, url, env);
      if (pathname === '/api/communities' && method === 'GET') {
        const { results } = await db.prepare(`SELECT ${communityColumns} FROM communities c ORDER BY c.name`).bind(user.id).all();
        return json({ communities: results });
      }
      if (pathname === '/api/posts' && method === 'GET') return await posts(db, user, url);
      if (pathname === '/api/posts' && method === 'POST') return await createPost(request, db, user);
      const communityMatch = pathname.match(/^\/api\/communities\/([a-z0-9-]+)(?:\/(membership))?$/);
      if (communityMatch) return await communityRoute(db, user, communityMatch[1], communityMatch[2], method);
      const postMatch = pathname.match(/^\/api\/posts\/([a-f0-9-]+)(?:\/(replies|vote)(?:\/([a-f0-9-]+))?)?$/);
      if (postMatch) return await postRoute(request, url, db, user, postMatch[1], postMatch[2], postMatch[3]);
      throw new ApiError(404, 'Page not found.');
    } catch (error) {
      if (error instanceof ApiError) return json({ error: error.message }, error.status);
      console.error('Tidderly API request failed', error);
      return json({ error: 'Something went wrong. Try again.' }, 500);
    }
  }
};
