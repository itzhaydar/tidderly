import { countries, defaultAvatarFor, genders } from '../public/profile-options.js';

export const privateColumns = 'users.id, users.username, users.bio, users.website, users.avatar, users.country, users.gender';
export async function getPublicProfile(db, username) {
  const result = await db.prepare('SELECT username, bio, website, avatar, gender FROM users WHERE username = ?').bind(username).first();
  if (!result) return null;
  const { gender, ...profile } = result;
  return { ...profile, ...(!profile.avatar && { defaultAvatar: defaultAvatarFor(gender) }) };
}

export function validateProfile(input) {
  const limits = { bio: 280, website: 250, avatar: 100_000, country: 2, gender: 20 };
  const profile = {};
  for (const [key, max] of Object.entries(limits)) {
    if (typeof input[key] !== 'string' || input[key].trim().length > max) return { error: `Invalid ${key}.` };
    profile[key] = input[key].trim();
  }
  if (profile.country && !countries.includes(profile.country)) return { error: 'Choose a valid country.' };
  if (profile.gender && !genders.includes(profile.gender)) return { error: 'Choose a valid gender option.' };
  if (profile.avatar && !/^data:image\/jpeg;base64,[A-Za-z0-9+/]+={0,2}$/.test(profile.avatar)) return { error: 'Use a JPEG profile photo.' };
  if (profile.website) {
    try {
      const website = new URL(/^https?:\/\//i.test(profile.website) ? profile.website : 'https://' + profile.website);
      if (!['https:', 'http:'].includes(website.protocol) || website.username || website.password || !website.hostname.includes('.')) throw new Error();
      profile.website = website.href;
    } catch {
      return { error: 'Enter a valid website, such as example.com.' };
    }
  }
  return { profile };
}

export async function saveProfile(db, user, profile) {
  return db.prepare(`UPDATE users SET bio = ?, website = ?, avatar = ?, country = ?, gender = ?
    WHERE id = ? RETURNING id, username, bio, website, avatar, country, gender
  `).bind(profile.bio, profile.website, profile.avatar, profile.country, profile.gender, user.id).first();
}
