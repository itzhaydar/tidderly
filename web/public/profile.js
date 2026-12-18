import { countries, genders } from './profile-options.js';

const escape = text => String(text).replace(/[&<>"']/g, character => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[character]));
const names = new Intl.DisplayNames(['en'], { type: 'region' });
const regions = countries.map(code => [code, names.of(code)]).sort((a,b) => a[1].localeCompare(b[1]));
const option = (value, label, current) => `<option value="${escape(value)}" ${current === value ? 'selected' : ''}>${escape(label)}</option>`;

export function avatar(profile, size = '') {
  const source = profile.avatar;
  return source && /^data:image\/jpeg;base64,[A-Za-z0-9+/]+=*$/.test(source)
    ? `<img class="avatar ${size}" src="${source}" alt="">`
    : `<span class="avatar ${size}" aria-hidden="true">${escape(profile.username[0].toUpperCase())}</span>`;
}

export function profileCard(profile, isOwner) {
  const name = escape(profile.username);
  return `<section class="narrow profile-page">
    <div class="card profile-card"><div class="profile-cover"></div>
    <div class="profile-content">${avatar(profile, 'avatar-large')}<h1>@${name}</h1>
      ${profile.bio ? `<p class="profile-bio">${escape(profile.bio)}</p>` : ''}
      ${profile.website ? `<p><a class="profile-site" href="${escape(profile.website)}" target="_blank" rel="noopener noreferrer">${escape(profile.website)}</a></p>` : ''}
      <div class="row"><button class="button secondary" type="button" data-action="copy-profile" data-id="${name}">Copy profile link</button>
      ${isOwner ? '<a class="button primary" href="#account">Edit profile</a>' : ''}</div>
    </div></div></section>`;
}
export function accountPage(user, emailAvailable, focus) {
  const name = escape(user.username);
  const verify = user.email_verified ? '<span class="account-verified">Email verified</span>' : emailAvailable
    ? '<button class="button secondary" type="button" data-action="verify-email">Send verification email</button>' : '';
  return `<section class="narrow"><header class="page-heading"><h1>Edit profile</h1><p>Choose what you share with the Tidderly community.</p></header>
    <form class="card form box profile-form" data-form="profile">
      <div class="row profile-current">${avatar(user, 'avatar-large')}<div><h2>@${name}</h2><a href="#profile/${name}">View public profile</a></div></div>
      <label>Profile photo <span class="muted">Optional</span><input name="photo" type="file" accept="image/jpeg,image/png,image/webp"></label>
      ${user.avatar ? '<label class="checkbox"><input type="checkbox" name="removePhoto"> Remove current photo</label>' : ''}
      <label>Bio<textarea name="bio" rows="3" maxlength="280" placeholder="Tell people a little about yourself.">${escape(user.bio || '')}</textarea></label>
      <label>Website<input name="website" inputmode="url" maxlength="250" placeholder="example.com" value="${escape(user.website || '')}"></label>
      <fieldset id="mingle-profile"><legend>Mingle details</legend><p class="muted">These appear only to the person you match with in Mingle.</p>
        <label>Country<select name="country"><option value="">Choose a country</option>${regions.map(([code,label]) => option(code,label,user.country)).join('')}</select></label>
        <label>Gender<select name="gender"><option value="">Choose an option</option>${genders.map(value => option(value,value,user.gender)).join('')}</select></label>
      </fieldset>
      <p class="form-error" role="alert" hidden></p>
      <div class="row"><button class="button primary" type="submit">Save profile</button>${verify ? '<div class="email-action">'+verify+'</div>' : ''}</div>
    </form><div class="row account-footer"><button class="button secondary" type="button" data-action="signout">Sign out</button>
    ${focus === 'mingle' ? '<a href="#mingle">Back to Mingle</a>' : ''}</div></section>`;
}

export async function resizedAvatar(file) {
  if (file.size > 12 * 1024 * 1024) throw new Error('Choose an image under 12 MB.');
  if (!['image/jpeg','image/png','image/webp'].includes(file.type)) throw new Error('Choose a JPEG, PNG, or WebP photo.');
  const url = URL.createObjectURL(file);
  try {
    const image = new Image();
    image.src = url;
    await image.decode();
    const size = Math.min(image.naturalWidth, image.naturalHeight);
    if (!size) throw new Error('Could not read that photo.');
    const canvas = document.createElement('canvas');
    canvas.width = canvas.height = 192;
    const context = canvas.getContext('2d', { alpha: false });
    context.fillStyle = '#fff';
    context.fillRect(0, 0, 192, 192);
    context.drawImage(image, (image.naturalWidth - size) / 2, (image.naturalHeight - size) / 2, size, size, 0, 0, 192, 192);
    return canvas.toDataURL('image/jpeg', .85);
  } catch {
    throw new Error('Could not read that photo. Try another image.');
  } finally {
    URL.revokeObjectURL(url);
  }
}
