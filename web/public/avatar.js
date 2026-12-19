import { defaultAvatarFor } from './profile-options.js';

export function illustratedAvatar({ gender, defaultAvatar } = {}, size = '') {
  const variant = ['sage', 'violet', 'amber', 'neutral'].includes(defaultAvatar)
    ? defaultAvatar : defaultAvatarFor(gender);
  return `<img class="avatar ${size}" src="/avatars/${variant}.png" width="128" height="128" alt="">`;
}
