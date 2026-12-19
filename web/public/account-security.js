export const recoveryForm = `<section class="card auth-card standalone-card"><h1>Reset your password</h1>
  <p class="muted">Use the recovery code you saved in your account. Contacting us cannot replace a lost recovery code.</p>
  <form data-form="recover" class="form">
    <label>Username<input name="username" autocomplete="username" minlength="3" maxlength="24" required></label>
    <label>Recovery code<input name="code" autocomplete="off" spellcheck="false" maxlength="64" required></label>
    <label>New password<input name="newPassword" type="password" autocomplete="new-password" minlength="12" maxlength="128" required></label>
    <p class="form-error" role="alert" hidden></p><button class="button primary" type="submit">Reset password</button>
  </form><p class="auth-switch"><a href="#signin">Back to sign in</a></p></section>`;

export const accountDeletionInfo = `<section class="card auth-card standalone-card"><h1>Delete your Tidderly account</h1>
  <p class="muted">Sign in and open Account → Account security → Delete account. Confirm your username and password.</p>
  <p>Deleting your account removes your profile, posts, replies, votes, and memberships. Replies on your deleted posts are also removed. Communities already created stay available.</p>
  <a class="button primary" href="#account">Open Account</a></section>`;

export function accountSecurity(profile, escape) {
  return `<section class="card box security-settings" id="account-security"><h2>Account security</h2>
    <details><summary>Recovery code</summary><p class="muted">Save a code before you lose access. Generating a new one replaces your previous code. Each code works once.</p>
    <form class="form" data-form="make-recovery">
      <label>Current password<input name="password" type="password" autocomplete="current-password" maxlength="128" required></label>
      <p class="form-error" role="alert" hidden></p><button class="button secondary" type="submit">Generate recovery code</button>
      <div class="recovery-result" role="status" hidden><p>Save this code in a password manager. It’s shown once.</p>
        <code class="recovery-value"></code><button class="button secondary small" type="button" data-action="copy-recovery">Copy recovery code</button></div>
    </form></details>
    <details id="delete-account"><summary>Delete account</summary>
      <p class="muted">This permanently deletes your account, your posts and replies, and replies on your deleted posts. Communities already created stay available.</p>
      <form class="form" data-form="delete-account">
        <label>Type @${escape(profile.username)} without the @<input name="confirm" autocomplete="off" maxlength="24" required></label>
        <label>Current password<input name="password" type="password" autocomplete="current-password" maxlength="128" required></label>
        <p class="form-error" role="alert" hidden></p><button class="button danger" type="submit">Permanently delete account</button>
      </form></details>
    </section>`;
}
