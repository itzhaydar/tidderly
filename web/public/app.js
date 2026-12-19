import { accountDeletionInfo, recoveryForm } from './account-security.js';
import { Mingle } from './mingle.js';
import { accountPage, avatar, profileCard, resizedAvatar } from './profile.js';

const root = document.querySelector('#app');
const notice = document.querySelector('#notice');
const symbols = {
  mic: '<rect x="9" y="3" width="6" height="12" rx="3"/><path d="M5 11v1a7 7 0 0 0 14 0v-1m-7 8v3m-3 0h6"/>',
  home: '<path d="m3 10 9-7 9 7v10h-6v-6H9v6H3z"/>',
  explore: '<circle cx="12" cy="12" r="9"/><path d="m15.5 8.5-2 5-5 2 2-5z"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  profile: '<circle cx="12" cy="8" r="3.5"/><path d="M5 21v-2a7 5 0 0 1 14 0v2"/>',
  arrow: '<path d="M5 12h14m-6-6 6 6-6 6"/>',
  back: '<path d="M19 12H5m6-6-6 6 6 6"/>',
  search: '<circle cx="10.5" cy="10.5" r="5.5"/><path d="m15 15 5 5"/>',
  up: '<path d="M12 19V5m-6 6 6-6 6 6"/>',
  chat: '<path d="M20 11.5a7.5 7.5 0 0 1-7.5 7.5H5l1.3-3A7.5 7.5 0 1 1 20 11.5Z"/>',
  layers: '<path d="m12 3 9 5-9 5-9-5zM3 12l9 5 9-5M3 16l9 5 9-5"/>',
  mountain: '<path d="m2 19 7-11 4 6 3-4 6 9z"/><circle cx="17" cy="5" r="2"/>',
  book: '<path d="M12 6v15M3 4h4a5 5 0 0 1 5 3 5 5 0 0 1 5-3h4v15h-4a5 5 0 0 0-5 2 5 5 0 0 0-5-2H3z"/>',
  grid: '<rect x="4" y="4" width="6" height="6" rx="1"/><rect x="14" y="4" width="6" height="6" rx="1"/><rect x="4" y="14" width="6" height="6" rx="1"/><rect x="14" y="14" width="6" height="6" rx="1"/>'
};
const icon = (name, size = 20) => `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${symbols[name]}</svg>`;
const escape = value => String(value).replace(/[&<>"']/g, char => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[char]));
const brand = '<a class="brand" href="#home"><img class="mark" src="/tidderly-mark.png" width="36" height="36" alt="">Tidderly</a>';
const communityIcon = c => {
  const tones = { lilac: 'layers', mint: 'mountain', peach: 'book', sky: 'grid' };
  const theme = Object.hasOwn(tones, c.theme) ? c.theme : 'sky';
  return `<span class="community-icon ${theme}">${icon(tones[theme], 19)}</span>`;
};
let user;
let communities = [];
let activeRequest = 0;
let noticeTimer;
let mingle;
const loader = '<div class="loading-state" role="status" aria-label="Loading Tidderly"><span class="spinner" aria-hidden="true"></span></div>';

function feedback(message) {
  clearTimeout(noticeTimer);
  notice.textContent = message;
  notice.classList.add('visible');
  noticeTimer = setTimeout(() => notice.classList.remove('visible'), 3700);
}

async function api(path, options = {}) {
  const response = await fetch('/api' + path, {
    credentials: 'same-origin',
    method: options.method || 'GET',
    ...(options.body && { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(options.body) })
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const error = new Error(data.error || 'Could not reach Tidderly. Try again.');
    error.status = response.status;
    throw error;
  }
  return data;
}

const navItems = [
  ['home', 'home', 'Home'], ['communities', 'explore', 'Communities'], ['compose', 'plus', 'Create'], ['mingle', 'mic', 'Mingle'], ['account', 'profile', 'Account']
];
function navigation(active) {
  return navItems.map(([route, symbol, label]) =>
    `<a href="#${route}" class="nav-item ${route === active ? 'active' : ''}" ${route === active ? 'aria-current="page"' : ''}>${icon(symbol)}<span>${label}</span></a>`
  ).join('');
}
function shell(content, active) {
  const joined = communities.filter(c => c.joined);
  root.innerHTML = `<aside class="sidebar">${brand}<nav aria-label="Main navigation">${navigation(active)}</nav>
    <div class="sidebar-section"><h2>Your communities</h2>${joined.length
      ? joined.map(c => `<a class="sidebar-community" href="#community/${escape(c.slug)}">${communityIcon(c)}${escape(c.name)}</a>`).join('')
      : '<a href="#communities">Find a community to join</a>'}</div></aside>
    <header class="mobile-header">${brand}<a class="account-avatar" href="#account" aria-label="Account">${avatar(user)}</a></header>
    <main id="main" class="main" tabindex="-1">${content}</main><nav class="bottom-nav" aria-label="Main navigation">${navigation(active)}</nav>`;
}
function auth(signup = false) {
  root.innerHTML = `<main class="auth-layout">
    <div class="auth-intro">${brand}<h1>Find your people.<br><span>Join the conversation.</span></h1><p>Explore your interests and get to know the people who share them.</p></div>
    <section class="card auth-card"><h2>${signup ? 'Create your account' : 'Welcome back'}</h2>
    <form data-form="${signup ? 'signup' : 'signin'}" class="form">
    <label>Username<input name="username" autocomplete="username" minlength="3" maxlength="24" required></label>
    ${signup ? '<label>Email<input type="email" name="email" autocomplete="email" maxlength="254" required></label>' : ''}
    <label>Password<input type="password" name="password" autocomplete="${signup ? 'new-password' : 'current-password'}" maxlength="128" ${signup ? 'minlength="12" aria-describedby="password-hint"' : ''} required></label>
    ${signup ? '<p id="password-hint" class="muted">Use at least 12 characters.</p>' : ''}
    <p class="form-error" role="alert" hidden></p><button class="button primary" type="submit">${signup ? 'Create account' : 'Sign in'}</button>
    </form>${signup ? '' : '<p class="auth-switch"><a href="#recover">Reset with a recovery code</a></p>'}<p class="auth-switch">${signup ? 'Already have an account? <a href="#signin">Sign in</a>' : 'New to Tidderly? <a href="#signup">Create an account</a>'}</p></section>
  </main>`;
}
function formatDate(epoch) {
  return new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric' }).format(epoch * 1000);
}
function postCard(post, detail = false) {
  const id = escape(post.id);
  return `<article class="card post" data-post="${id}" data-community="${escape(post.community_slug)}"><div class="post-meta">
    <a class="post-community" href="#community/${escape(post.community_slug)}">${communityIcon(post)}${escape(post.community_name)}</a>
    <span><a class="author-link" href="#profile/${escape(post.author)}">@${escape(post.author)}</a> · ${formatDate(post.created_at)}</span></div>
    ${detail ? `<h1>${escape(post.title)}</h1>` : `<h2><a href="#post/${id}">${escape(post.title)}</a></h2>`}
    <p class="post-body">${escape(post.body)}</p><div class="post-actions">
    <button class="button pill" type="button" data-action="vote" data-id="${id}" aria-label="Upvote" aria-pressed="${Boolean(post.voted)}">${icon('up', 16)}<span>${post.votes}</span></button>
    ${detail ? `<span class="button pill reply-label">${icon('chat', 16)} ${post.replies} ${post.replies === 1 ? 'reply' : 'replies'}</span>`
      : `<a class="button pill reply-label" href="#post/${id}">${icon('chat', 16)} ${post.replies} ${post.replies === 1 ? 'reply' : 'replies'}</a>`}${detail && user.username === post.author ? contentControls('post', post.id) : ''}</div></article>`;
}
function joinButton(c) {
  return `<button class="button secondary small" type="button" data-action="membership" data-id="${escape(c.slug)}" aria-pressed="${Boolean(c.joined)}"
    aria-label="${c.joined ? 'Leave' : 'Join'} ${escape(c.name)}">${c.joined ? 'Joined' : 'Join'}</button>`;
}
function communityCard(c) {
  return `<article class="card community-card" data-search="${escape((c.name + ' ' + c.description).toLowerCase())}">
    <div class="community-top">${communityIcon(c)}<span>${c.members} ${c.members === 1 ? 'member' : 'members'}</span></div>
    <h2><a href="#community/${escape(c.slug)}">${escape(c.name)}</a></h2><p>${escape(c.description)}</p>${joinButton(c)}</article>`;
}
const more = (kind, offset, context = '') => offset === null ? '' :
  `<button class="button secondary load-more" type="button" data-action="${kind}" data-offset="${offset}" data-context="${escape(context)}">Load more</button>`;
const empty = (title, desc, label = '', href = '') =>
  `<div class="card empty"><h2>${title}</h2><p>${desc}</p>${label ? `<a class="button primary" href="${href}">${label}</a>` : ''}</div>`;
function home(feed, page) {
  const suggestions = communities.filter(c => !c.joined);
  const following = feed === 'following';
  const mingleCard = `<article class="card post home-mingle">
    <span class="community-icon sky">${icon('mic', 19)}</span>
    <div><h2><a href="#mingle">Mingle</a></h2><p class="post-body">Meet someone new through a random voice conversation.</p>
      <a class="mingle-entry" href="#mingle">Start mingling ${icon('arrow', 15)}</a></div>
  </article>`;
  return `<div class="home-layout"><section>
    <div class="hero"><h1>Find your people.</h1><p>Join the conversation.</p><a class="button primary" href="#communities">Explore communities ${icon('arrow', 16)}</a>
    <div class="hero-art" aria-hidden="true"><span>${icon('chat', 38)}</span><span>···</span></div></div>
    <div class="feed-bar"><div class="tabs"><a class="${following ? '' : 'selected'}" href="#home" ${following ? '' : 'aria-current="page"'}>For you</a><a class="${following ? 'selected' : ''}" href="#home/following" ${following ? 'aria-current="page"' : ''}>Following</a></div>
    <a class="button secondary small" href="#compose">${icon('plus', 17)} New post</a></div>
    <div class="stack" id="post-list">${page.items.length ? postCard(page.items[0]) : ''}${mingleCard}
    ${page.items.length ? page.items.slice(1).map(post => postCard(post)).join('') : empty(
      following ? 'Your following feed is quiet' : 'Start the conversation',
      following ? 'Posts from your communities will appear here.' : 'Join a community and share the first post.',
      'Explore communities', '#communities'
    )}</div>${more('posts-more', page.next, following ? 'following' : '')}</section>
    <aside class="rail"><section class="card suggestions"><div class="section-top"><h2>Find your people</h2><a href="#communities">Explore</a></div>
      ${suggestions.length ? suggestions.map(c => `<div class="suggestion"><a href="#community/${escape(c.slug)}">${communityIcon(c)}<span>${escape(c.name)}</span></a>${joinButton(c)}</div>`).join('') : '<p class="muted">You’ve joined all available communities.</p>'}
    </section></aside></div>`;
}
function directory() {
  return `<header class="page-heading"><h1>Communities</h1><p>Find a place to talk about the things you love.</p><div class="row"><a class="button secondary small" href="#suggestions">Community suggestions</a></div></header>
    <label class="search">${icon('search', 18)}<input id="search" type="search" aria-label="Search communities" placeholder="Search communities"></label>
    <div class="community-grid">${communities.map(communityCard).join('')}</div><p id="no-results" class="muted" hidden>No communities match your search.</p>`;
}
function suggestionPage(items) {
  const form = `<form class="card box form" data-form="suggestion">
    <h2>Suggest a community</h2><label>Name<input name="name" minlength="3" maxlength="45" required></label>
    <label>What’s it about?<textarea name="description" rows="2" minlength="10" maxlength="260" required></textarea></label>
    <p class="form-error" role="alert" hidden></p><div><button type="submit" class="button primary">Submit suggestion</button></div></form>`;
  const cards = items.map(item => `<article class="card box suggestion-card">
    <h2>${item.created ? `<a href="#community/${escape(item.slug)}">${escape(item.name)}</a>` : escape(item.name)}</h2>
    <p>${escape(item.description)}</p><div class="row">
      ${item.created ? '<span class="suggestion-status">Created</span>' : `<button class="button secondary small" type="button" data-action="suggestion-vote" data-id="${escape(item.slug)}" ${item.voted ? 'disabled' : ''}>${item.voted ? 'Upvoted' : 'Upvote'}</button>`}
      <span class="muted">${item.votes} / 10 votes</span></div></article>`).join('');
  return `<section class="narrow"><a class="back" href="#communities">${icon('back',17)} All communities</a>
    <header class="page-heading"><h1>Community suggestions</h1><p>A suggestion becomes a community when 10 different people upvote it.</p></header>
    ${form}<div class="stack suggestion-list">${cards || empty('No suggestions yet','Share the first idea.')}</div></section>`;
}
function communityPage(c, page) {
  return `<section class="narrow"><a class="back" href="#communities">${icon('back', 17)} All communities</a>
    <header class="card page-heading community-heading">${communityIcon(c)}<h1>${escape(c.name)}</h1><p>${escape(c.description)}</p>
    <div class="row">${joinButton(c)}${c.joined ? `<a class="button primary small" href="#compose/${escape(c.slug)}">Create post</a>` : ''}<span class="muted">${c.members} ${c.members === 1 ? 'member' : 'members'}</span></div></header>
    <div class="stack" id="post-list">${page.items.length ? page.items.map(post => postCard(post)).join('') : empty('No posts yet', c.joined ? 'You can start the first discussion.' : 'Join this community to start a discussion.')}</div>
    ${more('posts-more', page.next, 'community:' + c.slug)}</section>`;
}
function compose(selected) {
  const joined = communities.filter(c => c.joined);
  return `<section class="narrow"><header class="page-heading"><h1>Create a post</h1><p>Start a conversation in a community.</p></header>
    ${joined.length ? `<form class="card form box" data-form="post">
      <label>Community<select name="community">${joined.map(c => `<option value="${escape(c.slug)}" ${c.slug === selected ? 'selected' : ''}>${escape(c.name)}</option>`).join('')}</select></label>
      <label>Title<input name="title" maxlength="120" required></label>
      <label>Post<textarea name="body" rows="6" maxlength="3000" required></textarea></label>
      <p class="form-error" role="alert" hidden></p><div class="row"><a class="button secondary" href="${selected && joined.some(c => c.slug === selected) ? '#community/' + escape(selected) : '#home'}">Cancel</a>
      <button class="button primary" type="submit">Publish post</button></div></form>`
      : empty('Join a community first', 'Choose where you want to post.', 'Explore communities', '#communities')}</section>`;
}
function contentControls(kind, id) {
  return `<button class="button secondary small" type="button" data-action="content-dialog" data-kind="${kind}" data-id="${escape(id)}">Edit ${kind}</button>
    <button class="button secondary small" type="button" data-action="content-dialog" data-kind="${kind}" data-id="${escape(id)}" data-remove="true">Delete ${kind}</button>`;
}

function replyCard(reply) {
  return `<article class="reply" data-reply="${escape(reply.id)}"><div><a class="author-link" href="#profile/${escape(reply.author)}">@${escape(reply.author)}</a><span> · ${formatDate(reply.created_at)}</span></div><p>${escape(reply.body)}</p>
  ${user.username === reply.author ? `<div class="row">${contentControls('reply', reply.id)}</div>` : ''}</article>`;
}

function openContentDialog(button) {
  const { kind, id, remove } = button.dataset;
  const post = root.querySelector('[data-post]');
  const reply = kind === 'reply' ? button.closest('[data-reply]') : null;
  const title = post.querySelector('h1').textContent;
  const body = reply ? reply.querySelector('p').textContent : post.querySelector('.post-body').textContent;
  const dialog = root.querySelector('#content-dialog');
  const route = '/posts/' + encodeURIComponent(post.dataset.post) + (reply ? '/replies/' + encodeURIComponent(id) : '');
  const heading = (remove ? 'Delete ' : 'Edit ') + kind;
  dialog.innerHTML = `<h2 id="content-dialog-title">${heading}</h2><form class="form" data-form="content"
    data-endpoint="${escape(route)}" data-method="${remove ? 'DELETE' : 'PATCH'}" data-after="${remove && !reply ? '#community/' + escape(post.dataset.community) : ''}">
    ${remove ? `<p class="muted">${reply ? 'This permanently deletes your reply.' : 'This permanently deletes your post and its replies.'}</p>` :
      `${reply ? '' : `<label>Title<input name="title" maxlength="120" value="${escape(title)}" required></label>`}
      <label>${reply ? 'Reply' : 'Post'}<textarea name="body" maxlength="${reply ? 1000 : 3000}" rows="4" required>${escape(body)}</textarea></label>`}
    <p class="form-error" role="alert" hidden></p><div class="row">
      <button class="button secondary" type="button" data-action="close-content-dialog">Cancel</button>
      <button class="button ${remove ? 'danger' : 'primary'}" type="submit">${remove ? heading : 'Save changes'}</button></div></form>`;
  dialog.showModal();
}

function thread(post, page) {
  const joined = communities.some(c => c.slug === post.community_slug && c.joined);
  return `<section class="narrow"><a class="back" href="#community/${escape(post.community_slug)}">${icon('back', 17)} ${escape(post.community_name)}</a>
    ${postCard(post, true)}<section class="card box replies"><h2>Replies</h2>
    ${joined && !user.bio ? '<p class="muted"><a href="#account">Add a bio</a> to reply.</p>'
      : joined ? `<form class="form reply-form" data-form="reply" data-id="${escape(post.id)}">
      <label>Write a reply<textarea name="body" rows="2" maxlength="1000" required></textarea></label>
      <p class="form-error" role="alert" hidden></p><button type="submit" class="button primary small">Send reply</button></form>`
      : `<p class="muted"><a href="#community/${escape(post.community_slug)}">Join this community</a> to reply.</p>`}
    <div id="reply-list">${page.items.length ? page.items.map(replyCard).join('') : '<p class="muted no-reply">No replies yet.</p>'}</div>
    ${more('replies-more', page.next, post.id)}</section><dialog class="card mingle-dialog" id="content-dialog" aria-labelledby="content-dialog-title"></dialog></section>`;
}

async function render() {
  const sequence = ++activeRequest;
  if (mingle) {
    mingle.destroy();
    mingle = null;
  }
  const [page, id] = (location.hash.slice(1) || 'home').split('/');
  if (page === 'delete-account' || (!user && page === 'recover')) {
    root.innerHTML = `<main class="public-profile">${brand}${page === 'delete-account' ? accountDeletionInfo : recoveryForm}</main>`;
    return;
  }
  if (!user && page === 'profile') {
    try {
      const { profile } = await api('/profiles/' + encodeURIComponent(id));
      if (sequence === activeRequest) root.innerHTML = `<main class="public-profile">${brand}${profileCard(profile, false)}</main>`;
    } catch (error) {
      if (sequence === activeRequest) root.innerHTML = '<main class="startup"><h1>Profile unavailable</h1><p>' + escape(error.message) + '</p><a href="#signin">Sign in</a></main>';
    }
    return;
  }
  if (!user) {
    auth(page === 'signup');
    return;
  }
  if (page === 'mingle') {
    if (!user.country || !user.gender) {
      shell(`<section class="narrow"><header class="page-heading"><h1>Mingle</h1><p>Meet someone new through a random voice conversation.</p></header>${empty(
        'Set up your Mingle details',
        'Choose your country and gender. Only those details are shown to your match.',
        'Go to your account', '#account/mingle'
      )}</section>`, 'mingle');
      return;
    }
    shell('', 'mingle');
    mingle = new Mingle(root.querySelector('#main'), api);
    return;
  }
  const active = ['community','suggestions'].includes(page) ? 'communities' : page === 'post' ? 'home' : page === 'profile' ? 'account' : page;
  const waiting = setTimeout(() => {
    if (sequence === activeRequest) shell(loader, active);
  }, 180);
  try {
    const pageQueries = {
      home: async () => home(id, await api(id === 'following' ? '/posts?feed=following' : '/posts')),
      communities: directory,
      suggestions: async () => suggestionPage((await api('/suggestions')).suggestions),
      profile: async () => {
        const { profile } = await api('/profiles/' + encodeURIComponent(id));
        return profileCard(profile, user.username === profile.username);
      },
      community: async () => {
        const [detail, results] = await Promise.all([api('/communities/' + encodeURIComponent(id)), api('/posts?community=' + encodeURIComponent(id))]);
        return communityPage(detail.community, results);
      },
      compose: () => compose(id),
      post: async () => {
        const endpoint = '/posts/' + encodeURIComponent(id);
        const [detail, replies] = await Promise.all([api(endpoint), api(endpoint + '/replies')]);
        return thread(detail.post, replies);
      },
      account: () => accountPage(user, id)
    };
    const content = Object.hasOwn(pageQueries, page)
      ? await pageQueries[page]() : page === 'signin' || page === 'signup'
        ? await pageQueries.home() : empty('Page not found', 'Go back to your feed.', 'Home', '#home');
    if (sequence !== activeRequest) return;
    shell(content, active);
  } catch (error) {
    if (sequence !== activeRequest) return;
    if (error.status === 401) return signedOut();
    shell(empty('Could not load this page', escape(error.message), 'Back to feed', '#home'), active);
  } finally {
    clearTimeout(waiting);
  }
}
function signedOut() {
  user = null;
  communities = [];
  if (location.hash === '#signin') render();
  else location.hash = 'signin';
}
async function loadCommunities() {
  communities = (await api('/communities')).communities;
}
root.addEventListener('input', event => {
  if (event.target.id !== 'search') return;
  const query = event.target.value.trim().toLowerCase();
  const cards = [...root.querySelectorAll('[data-search]')];
  for (const card of cards) card.hidden = !card.dataset.search.includes(query);
  root.querySelector('#no-results').hidden = cards.some(card => !card.hidden);
});
root.addEventListener('submit', async event => {
  const form = event.target;
  if (!form.dataset.form) return;
  event.preventDefault();
  const submit = form.querySelector('button[type=submit]');
  if (submit.disabled) return;
  submit.disabled = true;
  const errorBox = form.querySelector('.form-error');
  errorBox.hidden = true;
  const body = Object.fromEntries(new FormData(form));
  try {
    switch (form.dataset.form) {
      case 'signup':
      case 'signin': {
        const result = await api('/' + form.dataset.form, { method: 'POST', body });
        user = result.user;
        await loadCommunities();
        location.hash = 'home';
        break;
      }
      case 'recover': {
        await api('/recover', { method: 'POST', body });
        signedOut();
        feedback('Password reset. Sign in with your new password.');
        break;
      }
      case 'make-recovery': {
        const { code } = await api('/account/recovery', { method: 'POST', body });
        form.reset();
        form.querySelector('.recovery-value').textContent = code;
        form.querySelector('.recovery-result').hidden = false;
        break;
      }
      case 'delete-account': {
        await api('/account', { method: 'DELETE', body });
        signedOut();
        feedback('Your account was deleted.');
        break;
      }
      case 'content': {
        await api(form.dataset.endpoint, { method: form.dataset.method, ...(form.dataset.method === 'PATCH' && { body }) });
        form.closest('dialog').close();
        if (form.dataset.after) location.hash = form.dataset.after;
        else await render();
        feedback(form.dataset.method === 'PATCH' ? 'Changes saved' : 'Deleted');
        break;
      }
      case 'profile': {
        const { photo, removePhoto, ...fields } = body;
        const source = photo?.size ? await resizedAvatar(photo) : removePhoto ? '' : user.avatar;
        const result = await api('/profile', { method: 'PUT', body: { ...fields, avatar: source || '' } });
        user = result.user;
        await render();
        feedback('Profile saved');
        break;
      }
      case 'suggestion': {
        await api('/suggestions', { method: 'POST', body });
        await render();
        feedback('Community suggested');
        break;
      }
      case 'post': {
        const { id } = await api('/posts', { method: 'POST', body });
        location.hash = 'post/' + id;
        break;
      }
      case 'reply': {
        const { reply } = await api('/posts/' + encodeURIComponent(form.dataset.id) + '/replies', { method: 'POST', body });
        if (!form.isConnected) break;
        form.reset();
        root.querySelector('.no-reply')?.remove();
        const list = root.querySelector('#reply-list');
        if (!root.querySelector('[data-action="replies-more"]')) list.insertAdjacentHTML('beforeend', replyCard(reply));
        const label = root.querySelector('.reply-label');
        const count = Number.parseInt(label.textContent.trim(), 10) + 1;
        label.innerHTML = `${icon('chat', 16)} ${count} ${count === 1 ? 'reply' : 'replies'}`;
        feedback('Reply posted');
        break;
      }
    }
  } catch (error) {
    errorBox.textContent = error.message;
    errorBox.hidden = false;
  } finally {
    submit.disabled = false;
  }
});
root.addEventListener('click', async event => {
  const button = event.target.closest('[data-action]');
  if (!button || button.disabled) return;
  button.disabled = true;
  const { action, id, offset, context } = button.dataset;
  const pressed = button.getAttribute('aria-pressed') === 'true';
  try {
    if (action === 'signout') {
      await api('/signout', { method: 'POST' });
      signedOut();
    } else if (action === 'content-dialog') {
      openContentDialog(button);
    } else if (action === 'close-content-dialog') {
      button.closest('dialog').close();
    } else if (action === 'copy-recovery') {
      await navigator.clipboard.writeText(root.querySelector('.recovery-value').textContent);
      feedback('Recovery code copied');
    } else if (action === 'copy-profile') {
      const url = new URL('#profile/' + encodeURIComponent(id), location.href);
      await navigator.clipboard.writeText(url.href);
      feedback('Profile link copied');
    } else if (action === 'suggestion-vote') {
      const result = await api('/suggestions/' + encodeURIComponent(id) + '/vote', { method: 'PUT' });
      if (result.created) await loadCommunities();
      await render();
      feedback(result.created ? 'Community created' : 'Vote counted');
    } else if (action === 'membership') {
      const { joined } = await api('/communities/' + encodeURIComponent(id) + '/membership', { method: pressed ? 'DELETE' : 'PUT' });
      await loadCommunities();
      const query = root.querySelector('#search')?.value;
      await render();
      if (query && root.querySelector('#search')) {
        root.querySelector('#search').value = query;
        root.querySelector('#search').dispatchEvent(new Event('input', { bubbles: true }));
      }
      feedback(joined ? 'Community joined' : 'Community left');
    } else if (action === 'vote') {
      const { voted } = await api('/posts/' + encodeURIComponent(id) + '/vote', { method: pressed ? 'DELETE' : 'PUT' });
      const result = await api('/posts/' + encodeURIComponent(id));
      if (button.isConnected) {
        button.setAttribute('aria-pressed', String(voted));
        button.querySelector('span').textContent = result.post.votes;
      }
    } else {
      const params = new URLSearchParams({ offset });
      if (context === 'following') params.set('feed', 'following');
      if (context.startsWith('community:')) params.set('community', context.slice(10));
      const isReplies = action === 'replies-more';
      const endpoint = isReplies ? '/posts/' + encodeURIComponent(context) + '/replies' : '/posts';
      const result = await api(endpoint + '?' + params);
      if (!button.isConnected) return;
      const list = root.querySelector(isReplies ? '#reply-list' : '#post-list');
      list.insertAdjacentHTML('beforeend', result.items.map(item => isReplies ? replyCard(item) : postCard(item)).join(''));
      if (result.next === null) button.remove();
      else button.dataset.offset = result.next;
    }
  } catch (error) {
    if (error.status === 401) signedOut();
    else feedback(error.message);
  } finally {
    button.disabled = false;
  }
});
window.addEventListener('pagehide', () => mingle?.destroy());
window.addEventListener('pageshow', event => { if (event.persisted) render(); });
window.addEventListener('hashchange', async () => {
  window.scrollTo(0, 0);
  await render();
  root.querySelector('#main')?.focus({ preventScroll: true });
});
try {
  const session = await api('/session');
  user = session.user;
  if (user) await loadCommunities();
  await render();
} catch (error) {
  root.innerHTML = '<main class="startup"><h1>Tidderly</h1><p role="alert">' + escape(error.message) + '</p><a href="">Try again</a></main>';
}
